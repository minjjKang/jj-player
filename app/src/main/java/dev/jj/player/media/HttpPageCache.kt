package dev.jj.player.media

import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketException
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** A single representation, scoped to one media open. Offsets are absolute file offsets. */
internal class HttpPageCache(
    private val url: URL,
    private val userAgent: String?,
    private val referer: String? = null,
    private val progressiveReadAhead: Boolean = false,
    private val windowPages: Int = if (progressiveReadAhead) 256 else 384,
    private val loopback: Boolean = false
) : Closeable {
    private val anchorPages = if (progressiveReadAhead) 4 else 2
    private val randomReadPages = if (progressiveReadAhead) 4 else 1
    private val sequentialReadPages = if (progressiveReadAhead) 8 else 4
    private val maxSeekConcurrency = if (loopback) 2 else 3
    private val anchorCapacity = 64 * anchorPages
    private val pages = object : LinkedHashMap<Long, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > windowPages
    }
    // Split the same 64 MiB limit between the playback window and seek entry points.
    private val anchors = object : LinkedHashMap<Long, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > anchorCapacity
    }
    private val loading = mutableMapOf<Long, CompletableFuture<ByteArray>>()
    private val requestedAnchors = mutableSetOf<Long>()
    private val lock = Object()
    private val readers = Executors.newFixedThreadPool(if (loopback) 2 else if (progressiveReadAhead) 4 else 3)
    private val background = Executors.newFixedThreadPool(if (loopback) 1 else if (progressiveReadAhead) 3 else 2)
    private var demandReads = 0
    private var demandRanges = 0
    private var seekRanges = 0
    private var lastDemand = -1L
    private var closed = false
    private var validatorHeader: String? = null
    private var validator: String? = null

    @Volatile
    var scrubbing = false
        set(value) {
            synchronized(lock) {
                field = value
                if (!value) lock.notifyAll()
            }
        }

    @Volatile
    var length = -1L
        private set

    fun warmFirstPage() {
        synchronized(lock) {
            if (!closed && length < 0 && 0L !in loading) request(0, false)
        }
    }

    fun warmSeek(offset: Long) {
        synchronized(lock) {
            if (closed || offset !in 0 until length || demandRanges >= maxSeekConcurrency) return
            val first = offset / PAGE_SIZE
            val end = minOf(first + randomReadPages - 1, (length - 1) / PAGE_SIZE)
            val missing = (first..end).firstOrNull { it !in anchors && it !in pages && it !in loading }
            if (missing != null) request(missing, false)
        }
    }

    /** Warm an inclusive GOP range without blocking the caller or duplicating in-flight pages. */
    fun warmSeekRange(startOffset: Long, endOffset: Long, startup: Boolean = false, finalTarget: Boolean = false) {
        synchronized(lock) {
            if (closed || startOffset !in 0 until length || endOffset < startOffset) return
            val first = startOffset / PAGE_SIZE
            // A container may expose only a cluster offset. Prime a normal random-read window there.
            val endPage = if (startup && startOffset == endOffset) first + randomReadPages - 1 else endOffset / PAGE_SIZE
            val budget = if (progressiveReadAhead && (!scrubbing || finalTarget)) MAX_SEEK_RANGE_PAGES else PREFETCH_PAGES
            val last = minOf(endPage, first + budget - 1, (length - 1) / PAGE_SIZE)
            val count = (last - first + 1).toInt()
            val striped = progressiveReadAhead && !loopback && count > PREFETCH_PAGES
            val lead = minOf(12, count / 3)
            // Align the rear stripe to a sequential read window. Repeated warms keep the
            // same boundaries even as the extractor consumes pages from the lead.
            val rear = ((count + lead) / 2 / sequentialReadPages) * sequentialReadPages
            var cursor = first
            // Playback needs the startup GOP even if all readers are still fetching headers.
            // Reserving it now lets the extractor join the same bounded request when it seeks.
            while (cursor <= last && (startup || (if (striped) seekRanges else demandRanges) < maxSeekConcurrency)) {
                if (!isPageAvailable(cursor)) {
                    val limit = when {
                        striped && cursor < first + lead -> first + lead
                        striped && cursor < first + rear -> first + rear
                        else -> last + 1
                    }
                    request(cursor, sequential = false, maxPages = (limit - cursor).toInt(), seekRange = true)
                }
                cursor++
            }
        }
    }

    private fun isPageAvailable(index: Long) = index in anchors || index in pages || index in loading

    fun page(index: Long): ByteArray {
        val task = synchronized(lock) {
            if (closed) throw IOException("Media closed")
            val newPage = index != lastDemand
            val sequential = index == lastDemand + 1 && index != 0L
            lastDemand = index
            val cached = anchors[index] ?: pages[index]
            if (progressiveReadAhead && !scrubbing && newPage && demandRanges < 2 && (cached != null || index in loading)) {
                // Start the next range while the reader consumes the tail of this one.
                // Leave capacity for a discontinuous seek.
                val end = minOf(index + anchorPages, (length - 1) / PAGE_SIZE)
                val missing = (index + 1..end).firstOrNull { it !in pages && it !in anchors && it !in loading }
                if (missing != null) request(missing, sequential)
            }
            if (cached != null) return cached
            demandReads++
            loading[index] ?: request(index, sequential)
        }
        try {
            return task.get()
        } catch (failure: ExecutionException) {
            throw IOException("Could not load media range", failure.cause)
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Range read interrupted", failure)
        } finally {
            synchronized(lock) {
                demandReads--
                if (demandReads == 0) lock.notifyAll()
            }
        }
    }

    /** Called under the cache lock. Reserve adjacent missing pages before starting upstream IO. */
    private fun request(
        first: Long,
        sequential: Boolean,
        maxPages: Int = if (sequential && !scrubbing) sequentialReadPages else randomReadPages,
        seekRange: Boolean = false
    ): CompletableFuture<ByteArray> {
        val result = CompletableFuture<ByteArray>()
        loading[first] = result
        var last = first
        val finalPage = if (length < 0) first + maxPages - 1 else (length - 1) / PAGE_SIZE
        while (last < finalPage && last - first + 1 < maxPages && !isPageAvailable(last + 1)) {
            loading[++last] = CompletableFuture()
        }
        demandRanges++
        if (seekRange) seekRanges++
        readers.execute {
            try {
                fetchPagesWithRetry(first, last)
            } catch (failure: Exception) {
                synchronized(lock) {
                    for (index in first..last) loading.remove(index)?.completeExceptionally(failure)
                }
            } finally {
                synchronized(lock) {
                    demandRanges--
                    if (seekRange) seekRanges--
                    if (demandRanges == 0) lock.notifyAll()
                }
            }
        }
        return result
    }

    /** Demand can join a reserved range as soon as its individual page arrives. */
    fun prefetch(offsets: List<Long>) = synchronized(lock) {
        if (closed || length <= 0) return
        for (first in offsets.map { it / PAGE_SIZE }.distinct().take(64)) {
            val last = minOf(first + anchorPages - 1, (length - 1) / PAGE_SIZE)
            requestedAnchors.addAll(first..last)
            prefetchPages(first, last, pin = true)
        }
    }

    /** Warm inclusive GOP byte ranges in the playback window. */
    fun prefetchRanges(ranges: List<LongRange>) = synchronized(lock) {
        if (closed || length <= 0) return
        val lastPage = (length - 1) / PAGE_SIZE
        for (range in ranges.take(MAX_PREFETCH_RANGES)) {
            if (range.isEmpty() || range.last < 0L || range.first >= length) continue
            val first = range.first.coerceAtLeast(0L) / PAGE_SIZE
            val last = minOf(range.last / PAGE_SIZE, first + PREFETCH_PAGES - 1, lastPage)
            prefetchPages(first, last, pin = false)
        }
    }

    /** Called under the cache lock to enqueue work before the executor can close. */
    private fun prefetchPages(first: Long, last: Long, pin: Boolean) {
        background.execute {
            var cursor = first
            while (cursor <= last) {
                val range = synchronized(lock) {
                    try {
                        // A gap between drag previews is not idle bandwidth. Only resume
                        // queued background work after the user settles or releases.
                        while (!closed && (scrubbing || demandReads > 0 || demandRanges > 0)) lock.wait()
                    } catch (_: InterruptedException) {
                        return@execute
                    }
                    if (closed) return@execute
                    if (pin) {
                        for (index in cursor..last) pages.remove(index)?.let { anchors[index] = it }
                    }
                    while (cursor <= last && isPageAvailable(cursor)) cursor++
                    if (cursor > last) return@execute
                    var end = cursor
                    loading[end] = CompletableFuture()
                    while (end < last && !isPageAvailable(end + 1)) {
                        loading[++end] = CompletableFuture()
                    }
                    cursor..end
                }
                try {
                    fetchPagesWithRetry(range.first, range.last, allowAnchors = pin)
                } catch (failure: Exception) {
                    synchronized(lock) {
                        for (index in range) loading.remove(index)?.completeExceptionally(failure)
                    }
                }
                cursor = range.last + 1
            }
        }
    }

    fun read(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (position >= length) return -1
        val bytes = page(position / PAGE_SIZE)
        val start = (position % PAGE_SIZE).toInt()
        val size = minOf(count, bytes.size - start)
        bytes.copyInto(buffer, offset, start, start + size)
        return size
    }

    private fun fetchPagesWithRetry(firstPage: Long, lastPage: Long, allowAnchors: Boolean = true) {
        var nextPage = firstPage
        var retried = false
        while (nextPage <= lastPage) {
            try {
                nextPage = fetchPages(nextPage, lastPage, allowAnchors, forceFreshConnection = retried)
            } catch (failure: Exception) {
                if (retried || closed || !isTransientStreamError(failure)) throw failure
                retried = true
                synchronized(lock) {
                    while (nextPage <= lastPage && nextPage !in loading) nextPage++
                }
            }
        }
    }

    private fun isTransientStreamError(error: Exception) =
        error is ProtocolException || error is EOFException || error is SocketException

    private fun fetchPages(
        firstPage: Long,
        lastPage: Long,
        allowAnchors: Boolean = true,
        forceFreshConnection: Boolean = false
    ): Long {
        val start = firstPage * PAGE_SIZE
        val lastOffset = lastPage * PAGE_SIZE
        val rawEnd = lastOffset + minOf(PAGE_SIZE - 1L, Long.MAX_VALUE - lastOffset)
        val knownLength = length
        val end = if (knownLength > 0) minOf(rawEnd, knownLength - 1) else rawEnd
        if (start > end) throw IOException("Position past end of media")
        val http = url.openConnection() as HttpURLConnection
        var nextPage = firstPage
        try {
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.connectTimeout = 5000
            http.readTimeout = 10000
            http.setRequestProperty("Range", "bytes=$start-$end")
            if (forceFreshConnection) http.setRequestProperty("Connection", "close")
            referer?.let { http.setRequestProperty("Referer", it) }
            http.setRequestProperty("Accept-Encoding", "identity")
            userAgent?.let { http.setRequestProperty("User-Agent", it) }
            validator?.let { http.setRequestProperty("If-Range", it) }
            if (http.responseCode != HttpURLConnection.HTTP_PARTIAL) throw IOException("Range unavailable")
            if (http.contentEncoding?.equals("identity", ignoreCase = true) == false) {
                throw IOException("Encoded media range")
            }
            validatorHeader?.let { header ->
                val current = http.getHeaderField(header)
                if (current != null && current != validator) throw IOException("Media changed")
            }
            val match = RANGE.matchEntire(http.getHeaderField("Content-Range").orEmpty())
                ?: throw IOException("Missing byte range")
            val total = match.groupValues[3].toLongOrNull() ?: throw IOException("Unknown length")
            val last = minOf(end, total - 1)
            val respStart = match.groupValues[1].toLongOrNull()
            val respEnd = match.groupValues[2].toLongOrNull()
            // Some embedded HTTP proxies (e.g. NanoHTTPD) echo an unclamped upper bound on
            // the first probe when length was unknown, or return an open-ended range up to EOF.
            val validEnd = respEnd != null &&
                (respEnd == last || (respEnd in last until total) || (respEnd == end && end >= total))
            if (start > last || respStart != start || !validEnd || (length >= 0 && total != length)) {
                throw IOException("Unexpected byte range")
            }
            if (length < 0) {
                validatorHeader = when {
                    http.getHeaderField("ETag")?.startsWith('"') == true -> "ETag"
                    http.getHeaderField("Last-Modified") != null -> "Last-Modified"
                    else -> null
                }
                validator = validatorHeader?.let(http::getHeaderField)
                length = total
            }
            DataInputStream(http.inputStream).use { input ->
                val receivedLastPage = last / PAGE_SIZE
                for (index in firstPage..receivedLastPage) {
                    val bytes = ByteArray(minOf(PAGE_SIZE.toLong(), total - index * PAGE_SIZE).toInt())
                    input.readFully(bytes)
                    synchronized(lock) {
                        if (closed) throw IOException("Media closed")
                        if (allowAnchors && index in requestedAnchors) anchors[index] = bytes else pages[index] = bytes
                        loading.remove(index)?.complete(bytes)
                        if (loading.isEmpty()) lock.notifyAll()
                    }
                    nextPage = index + 1
                }
                synchronized(lock) {
                    for (index in receivedLastPage + 1..lastPage) {
                        loading.remove(index)?.completeExceptionally(IOException("Position past end of media"))
                    }
                }
            }
            if (respEnd != last || forceFreshConnection) http.disconnect()
            return lastPage + 1
        } catch (failure: Exception) {
            http.disconnect()
            if (nextPage > firstPage && isTransientStreamError(failure)) {
                // Keep progress by rethrowing with partially completed pages already cached;
                // the caller resumes from the first page still present in loading.
                synchronized(lock) {
                    var pending = nextPage
                    while (pending <= lastPage && pending !in loading) pending++
                    if (pending > lastPage) return lastPage + 1
                }
            }
            throw failure
        }
    }

    override fun close() = synchronized(lock) {
        closed = true
        background.shutdownNow()
        readers.shutdownNow()
        loading.values.forEach { it.completeExceptionally(IOException("Media closed")) }
        loading.clear()
        lock.notifyAll()
        pages.clear()
        anchors.clear()
    }

    companion object {
        const val PAGE_SIZE = 128 * 1024
        private const val MAX_PREFETCH_RANGES = 8
        private const val PREFETCH_PAGES = 32
        private const val MAX_SEEK_RANGE_PAGES = 200
        const val MAX_SEEK_RANGE_BYTES = MAX_SEEK_RANGE_PAGES * PAGE_SIZE
        private val RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    }
}
