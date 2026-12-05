package dev.jj.player.media

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressivePageCacheTest {
    @Test
    fun shortWarmupResponseSharesBothPagesAndStopsAtEof() {
        val page = HttpPageCache.PAGE_SIZE
        val media = ByteArray(page + 1).apply { this[lastIndex] = 17 }
        val requests = ConcurrentLinkedQueue<String>()
        val origin = URL(null, "http://example.invalid/movie", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes 0-${media.lastIndex}/${media.size}" else null
                override fun getInputStream() = media.inputStream().also {
                    requests.add(getRequestProperty("Range"))
                }
            }
        })
        HttpPageCache(origin, null, progressiveReadAhead = true).use { cache ->
            cache.warmFirstPage()
            assertEquals(page, cache.page(0).size)
            assertEquals(17.toByte(), cache.page(1).single())
            assertEquals(-1, cache.read(media.size.toLong(), ByteArray(1), 0, 1))
        }
        assertEquals(listOf("bytes=0-${4 * page - 1}"), requests.toList())
    }
}
