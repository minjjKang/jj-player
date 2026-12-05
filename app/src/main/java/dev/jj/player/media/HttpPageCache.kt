package dev.jj.player.media

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** A single representation, scoped to one media open. Offsets are absolute file offsets. */
internal class HttpPageCache(private val url: URL, private val userAgent: String?, private val referer: String? = null) : Closeable {
    private val pages = object : LinkedHashMap<Long, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > 384
    }
    // Protect seek entry points from the sequential playback window (48 MiB + 16 MiB).
    private val anchors = object : LinkedHashMap<Long, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > 128
    }
    private val loading = mutableMapOf<Long, CompletableFuture<ByteArray>>()
    private val lock = Object()
    private val readers = Executors.newFixedThreadPool(3)
    private val background = Executors.newFixedThreadPool(2)
    private var demandReads = 0
    private var demandRanges = 0
    private var lastDemand = -1L
    private var closed = false
    private var validatorHeader: String? = null
    private var validator: String? = null

    @Volatile
    var length = -1L
        private set

    fun warmFirstPage() {
        synchronized(lock) {
            if (!closed && length < 0 && 0L !in loading) request(0, false)
        }
    }

    fun page(index: Long): ByteArray {
        val task = synchronized(lock) {
            if (closed) throw IOException("Media closed")
            val sequential = index == lastDemand + 1 && index != 0L
            lastDemand = index
            (anchors[index] ?: pages[index])?.let { return it }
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
    private fun request(first: Long, sequential: Boolean): CompletableFuture<ByteArray> {
        val result = CompletableFuture<ByteArray>()
        loading[first] = result
        var last = first
        val maxPages = if (sequential) 4 else 1
        val finalPage = (length - 1) / PAGE_SIZE
        while (last < finalPage && last - first + 1 < maxPages &&
            !anchors.containsKey(last + 1) && !pages.containsKey(last + 1) && !loading.containsKey(last + 1)
        ) {
            loading[++last] = CompletableFuture()
        }
        demandRanges++
        readers.execute {
            try {
                fetchPages(first, last)
            } catch (failure: Exception) {
                synchronized(lock) {
                    for (index in first..last) loading.remove(index)?.completeExceptionally(failure)
                }
            } finally {
                synchronized(lock) {
                    demandRanges--
                    if (demandRanges == 0) lock.notifyAll()
                }
            }
        }
        return result
    }

    /** Workers pin at most two adjacent pages. Demand can join an already reserved range. */
    fun prefetch(offsets: List<Long>) = synchronized(lock) {
        if (closed || length <= 0) return
        for (first in offsets.map { it / PAGE_SIZE }.distinct()) {
            background.execute {
                val range = synchronized(lock) {
                    try {
                        while (!closed && (demandReads > 0 || demandRanges > 0)) lock.wait()
                    } catch (_: InterruptedException) {
                        return@execute
                    }
                    if (closed) return@execute
                    val last = minOf(first + 1, (length - 1) / PAGE_SIZE)
                    for (index in first..last) pages[index]?.let { anchors[index] = it }
                    val missing = (first..last).filter { it !in anchors && it !in loading }
                    if (missing.isEmpty()) return@execute
                    missing.forEach { loading[it] = CompletableFuture() }
                    missing.first()..missing.last()
                }
                try {
                    fetchPages(range.first, range.last, pin = true)
                } catch (failure: Exception) {
                    synchronized(lock) {
                        for (index in range) loading.remove(index)?.completeExceptionally(failure)
                    }
                }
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

    private fun fetchPages(firstPage: Long, lastPage: Long, pin: Boolean = false) {
        val start = firstPage * PAGE_SIZE
        val lastOffset = lastPage * PAGE_SIZE
        val end = lastOffset + minOf(PAGE_SIZE - 1L, Long.MAX_VALUE - lastOffset)
        val http = url.openConnection() as HttpURLConnection
        try {
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.connectTimeout = 3000
            http.readTimeout = 5000
            http.setRequestProperty("Range", "bytes=$start-$end")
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
            if (start > last || match.groupValues[1].toLongOrNull() != start ||
                match.groupValues[2].toLongOrNull() != last || (length >= 0 && total != length)
            ) throw IOException("Unexpected byte range")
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
                for (index in firstPage..lastPage) {
                    val bytes = ByteArray(minOf(PAGE_SIZE.toLong(), total - index * PAGE_SIZE).toInt())
                    input.readFully(bytes)
                    synchronized(lock) {
                        if (closed) throw IOException("Media closed")
                        if (pin) anchors[index] = bytes else pages[index] = bytes
                        loading.remove(index)?.complete(bytes)
                        if (loading.isEmpty()) lock.notifyAll()
                    }
                }
            }
        } catch (failure: Exception) {
            http.disconnect()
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
        private val RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    }
}
