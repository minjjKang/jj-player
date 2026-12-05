package dev.jj.player.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HttpPrefetchTest {
    @Test
    fun randomDemandCompletesWhileSpeculativeRangeIsStalled() {
        val page = HttpPageCache.PAGE_SIZE
        val size = 16 * page
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        val url = URL(null, "http://test.invalid/media", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val range get() = getRequestProperty("Range").removePrefix("bytes=").split('-')
                private val start get() = range.first().toInt()
                private val end get() = range.last().toInt().coerceAtMost(size - 1)
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = 206
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes $start-$end/$size" else null

                override fun getInputStream(): java.io.InputStream {
                    if (start == 2 * page) {
                        started.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                    }
                    if (start == 12 * page) assertEquals(start + page - 1, end)
                    return ByteArray(end - start + 1) { ((start + it) / page).toByte() }.inputStream()
                }
            }
        })
        try {
            HttpPageCache(url, null).use { cache ->
                cache.page(0)
                cache.prefetch(listOf(2L * page))
                assertTrue(started.await(3, TimeUnit.SECONDS))
                try {
                    val demand = worker.submit<ByteArray> { cache.page(12) }
                    assertArrayEquals(ByteArray(page) { 12 }, demand.get(3, TimeUnit.SECONDS))
                } finally {
                    release.countDown()
                }
            }
        } finally {
            worker.shutdownNow()
        }
    }
}
