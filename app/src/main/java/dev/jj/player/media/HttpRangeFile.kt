package dev.jj.player.media

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.DataInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

/** A finite HTTP representation. VLC and the preview have independent cursors over the same pages. */
internal class HttpRangeFile private constructor(
    val uri: Uri,
    private val userAgent: String?,
    private val first: Page
) {
    private data class Page(val bytes: ByteArray, val size: Long, val validator: String?)
    private val size = first.size
    private val pages = LinkedHashMap<Long, FutureTask<Page>>(32, 0.75f, true)

    @Volatile
    var failed = false
        private set

    private fun page(start: Long): Page {
        if (start == 0L) return first
        val task = synchronized(pages) {
            pages.getOrPut(start) {
                if (pages.size >= MAX_PAGES) pages.remove(pages.keys.first())
                FutureTask { fetch(uri, userAgent, start, size, first.validator) }
            }
        }
        // FutureTask runs the download once even if both readers miss on the same page.
        task.run()
        return try {
            task.get()
        } catch (e: ExecutionException) {
            synchronized(pages) { pages.remove(start, task) }
            throw IOException("Range read failed", e.cause)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Range read interrupted", e)
        }
    }

    internal fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (failed) throw IOException("HTTP input unavailable")
        if (length == 0) return 0
        if (position >= size) return -1
        val count = minOf(length.toLong(), size - position).toInt()
        var copied = 0
        while (copied < count) {
            val at = position + copied
            val inPage = (at % PAGE_BYTES).toInt()
            val data = page(at - inPage).bytes
            val n = minOf(count - copied, data.size - inPage)
            data.copyInto(buffer, offset + copied, inPage, inPage + n)
            copied += n
        }
        return count
    }

    fun openDescriptor(context: Context): ParcelFileDescriptor {
        val thread = HandlerThread("VLC range reader").apply { start() }
        val readAhead = Executors.newSingleThreadExecutor()
        val fetching = AtomicBoolean()
        val callback = object : ProxyFileDescriptorCallback() {
            private var previousEnd = -1L
            private var prefetchedPage = -1L
            override fun onGetSize() = size
            override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
                val count = read(offset, data, 0, size).coerceAtLeast(0)
                val end = offset + count
                val nextPage = end - end % PAGE_BYTES + PAGE_BYTES
                // Overlap the next HTTP round trip with consumption of this page. Random
                // preview reads never start read-ahead, and seeks cannot queue stale downloads.
                if (offset == previousEnd && nextPage != prefetchedPage && end % PAGE_BYTES >= PAGE_BYTES / 2 &&
                    nextPage < this@HttpRangeFile.size && fetching.compareAndSet(false, true)
                ) {
                    prefetchedPage = nextPage
                    readAhead.execute {
                        try {
                            page(nextPage)
                        } catch (_: IOException) {
                            // A demand read can retry this page.
                        } finally {
                            fetching.set(false)
                        }
                    }
                }
                previousEnd = end
                count
            } catch (e: IOException) {
                failed = true
                throw ErrnoException("read", OsConstants.EIO, e)
            }

            override fun onRelease() {
                readAhead.shutdownNow()
                thread.quitSafely()
            }
        }
        try {
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(thread.looper)
            )
        } catch (e: Exception) {
            readAhead.shutdownNow()
            thread.quitSafely()
            throw e
        }
    }

    @OptIn(UnstableApi::class)
    fun dataSourceFactory() = DataSource.Factory {
        object : BaseDataSource(true) {
            private var position = 0L
            private var remaining = 0L
            private var opened = false

            override fun open(dataSpec: DataSpec): Long {
                transferInitializing(dataSpec)
                if (dataSpec.uri != this@HttpRangeFile.uri || dataSpec.position > size) throw IOException("Invalid range")
                position = dataSpec.position
                remaining = size - position
                if (dataSpec.length != C.LENGTH_UNSET.toLong()) remaining = minOf(remaining, dataSpec.length)
                opened = true
                transferStarted(dataSpec)
                return remaining
            }

            override fun getUri(): Uri? = if (opened) this@HttpRangeFile.uri else null

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                if (remaining == 0L) return C.RESULT_END_OF_INPUT
                val n = this@HttpRangeFile.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
                position += n
                remaining -= n
                bytesTransferred(n)
                return n
            }

            override fun close() {
                if (opened) transferEnded()
                opened = false
            }
        }
    }

    companion object {
        private const val PAGE_BYTES = 512 * 1024
        private const val MAX_PAGES = 32
        private val contentRange = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
        private val containers = setOf("mp4", "m4v", "mov", "mkv", "webm")

        fun isCandidate(uri: Uri): Boolean = (uri.scheme == "http" || uri.scheme == "https") &&
            uri.userInfo == null && uri.lastPathSegment?.substringAfterLast('.')?.lowercase() in containers

        fun open(uri: Uri, userAgent: String?): HttpRangeFile? {
            if (!isCandidate(uri)) return null
            return try {
                HttpRangeFile(uri, userAgent, fetch(uri, userAgent, 0, null, null))
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                // HttpURLConnection may reject a caller-provided URL or User-Agent.
                null
            } catch (_: SecurityException) {
                null
            }
        }

        private fun fetch(uri: Uri, userAgent: String?, start: Long, size: Long?, validator: String?): Page {
            val end = start + minOf(PAGE_BYTES.toLong(), (size ?: Long.MAX_VALUE) - start) - 1
            val connection = URL(uri.toString()).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = if (size == null) 1500 else 3000
                connection.readTimeout = if (size == null) 1500 else 3000
                connection.setRequestProperty("Range", "bytes=$start-$end")
                connection.setRequestProperty("Accept-Encoding", "identity")
                userAgent?.let { connection.setRequestProperty("User-Agent", it) }
                validator?.let { connection.setRequestProperty("If-Range", it) }
                if (connection.responseCode != HttpURLConnection.HTTP_PARTIAL) throw IOException("Range unavailable")
                val range = contentRange.matchEntire(connection.getHeaderField("Content-Range").orEmpty())
                    ?: throw IOException("Missing content range")
                val total = range.groupValues[3].toLongOrNull() ?: throw IOException("Unknown length")
                val last = minOf(end, total - 1)
                val encoding = connection.contentEncoding
                if (total <= start || range.groupValues[1].toLongOrNull() != start ||
                    range.groupValues[2].toLongOrNull() != last || (size != null && total != size) ||
                    (encoding != null && !encoding.equals("identity", true))
                ) throw IOException("Unexpected HTTP representation")
                val tag = connection.getHeaderField("ETag")?.takeUnless { it.startsWith("W/") }
                    ?: connection.getHeaderField("Last-Modified")
                if (validator != null && tag != null && tag != validator) throw IOException("HTTP file changed")
                val bytes = ByteArray((last - start + 1).toInt())
                DataInputStream(connection.inputStream).use { it.readFully(bytes) }
                return Page(bytes, total, tag)
            } finally {
                connection.disconnect()
            }
        }
    }
}
