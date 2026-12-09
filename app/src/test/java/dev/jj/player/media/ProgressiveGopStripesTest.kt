package dev.jj.player.media

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressiveGopStripesTest {
    @Test fun threeSharedRangesPublishLeadPageAndLeaveOneReaderForDemand() {
        val page = HttpPageCache.PAGE_SIZE
        val stripes = ConcurrentLinkedQueue<IntRange>()
        val waiting = CountDownLatch(3)
        val release = CountDownLatch(1)
        val origin = URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                val bounds by lazy { getRequestProperty("Range").removePrefix("bytes=").split('-').map(String::toInt) }
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds[0]}-${bounds[1]}/${200 * page}" else null

                override fun getInputStream(): java.io.InputStream {
                    val first = bounds[0] / page
                    val last = bounds[1] / page
                    if (first in 32..95) stripes.add(first..last)
                    return object : java.io.InputStream() {
                        var index = first
                        override fun read(): Int = error("Expected a page read")
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (index in 32..95 && index == maxOf(33, first)) {
                                waiting.countDown()
                                check(release.await(5, TimeUnit.SECONDS))
                            }
                            b.fill(index++.toByte(), off, off + len)
                            return len
                        }
                    }
                }
            }
        })
        val reader = Executors.newSingleThreadExecutor()
        try {
            HttpPageCache(origin, null, progressiveReadAhead = true).use { cache ->
                cache.page(0)
                try {
                    cache.warmSeekRange(32L * page, 96L * page - 1)
                    assertTrue(waiting.await(3, TimeUnit.SECONDS))
                    cache.warmSeekRange(32L * page, 96L * page - 1)
                    assertEquals(listOf(32..43, 44..63, 64..95), stripes.sortedBy { it.first })
                    assertEquals(32.toByte(), reader.submit<Byte> { cache.page(32)[0] }.get(1, TimeUnit.SECONDS))
                    assertEquals(150.toByte(), reader.submit<Byte> { cache.page(150)[0] }.get(1, TimeUnit.SECONDS))
                } finally {
                    release.countDown()
                }
                assertEquals(95.toByte(), cache.page(95)[0])
            }
        } finally {
            reader.shutdownNow()
        }
    }
}
