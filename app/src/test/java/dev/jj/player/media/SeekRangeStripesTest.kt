package dev.jj.player.media

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class SeekRangeStripesTest {
    @Test fun coldGopUsesTwoSharedStripesAndDemandCanReverseWhileBothAreBlocked() {
        val page = HttpPageCache.PAGE_SIZE
        val size = 256 * page
        val starts = ConcurrentLinkedQueue<Int>()
        val blocked = CountDownLatch(2)
        val release = CountDownLatch(1)
        val origin = URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                val bounds by lazy { getRequestProperty("Range").removePrefix("bytes=").split('-').map(String::toInt) }
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds[0]}-${bounds[1]}/$size" else null

                override fun getInputStream(): java.io.InputStream {
                    val first = bounds[0] / page
                    starts.add(first)
                    if (first == 32 || first == 64) {
                        blocked.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                    }
                    return ByteArray(bounds[1] - bounds[0] + 1) { (first + it / page).toByte() }.inputStream()
                }
            }
        })
        val reader = Executors.newSingleThreadExecutor()
        try {
            HttpPageCache(origin, null, progressiveReadAhead = true).use { cache ->
                cache.page(0)
                // The header request may still own one of the readers as its first page arrives.
                repeat(50) {
                    cache.warmSeekRange(32L * page, 96L * page - 1)
                    if (blocked.await(10, TimeUnit.MILLISECONDS)) return@repeat
                }
                assertEquals(0L, blocked.count)
                val reversal = reader.submit<Byte> { cache.page(200)[0] }
                assertEquals(200.toByte(), reversal.get(2, TimeUnit.SECONDS))
                release.countDown()
                assertEquals(95.toByte(), cache.page(95)[0])
                assertEquals(1, starts.count { it == 32 })
                assertEquals(1, starts.count { it == 64 })
            }
        } finally {
            release.countDown()
            reader.shutdownNow()
        }
    }
}
