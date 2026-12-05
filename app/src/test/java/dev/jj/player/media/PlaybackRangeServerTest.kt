package dev.jj.player.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PlaybackRangeServerTest {
    @Test
    fun vlcAndPreviewSharePagesAcrossUnalignedAndSuffixRanges() {
        val page = HttpPageCache.PAGE_SIZE
        val media = ByteArray(page + 37) { (it * 13).toByte() }
        val reads = AtomicInteger()
        val url = origin(media, reads, supportsRange = true)
        checkNotNull(PlaybackRangeServer.open(url, null, "mp4")).use { session ->
            val endpoint = URL(session.playbackUrl)
            val lastPage = ByteArray(37)
            assertEquals(37, session.cache.read(page.toLong(), lastPage, 0, lastPage.size))
            for (range in listOf("bytes=${page - 7}-", "bytes=-44")) {
                val client = endpoint.openConnection() as HttpURLConnection
                client.setRequestProperty("Range", range)
                try {
                    assertEquals(206, client.responseCode)
                    assertArrayEquals(media.takeLast(44).toByteArray(), client.inputStream.use { it.readBytes() })
                } finally {
                    client.disconnect()
                }
            }
            assertEquals(2, reads.get())
        }
    }

    @Test
    fun serverIgnoringRangeUsesNativePlayback() {
        val url = origin(ByteArray(1), AtomicInteger(), supportsRange = false)
        assertNull(PlaybackRangeServer.open(url, null, "mp4"))
    }

    @Test
    fun sequentialReadsShareABoundedUpstreamRange() {
        val page = HttpPageCache.PAGE_SIZE
        val bytes = ByteArray(4 * page + 10) { (it / page).toByte() }
        val reads = AtomicInteger()
        HttpPageCache(origin(bytes, reads, true), null).use { cache ->
            for (index in 0..4) {
                val actual = cache.page(index.toLong())
                assertEquals(index.toByte(), actual.first())
                assertEquals(if (index == 4) 10 else page, actual.size)
            }
            assertEquals(2, reads.get())
        }
    }

    @Test
    fun concurrentPageReadsIssueOneRangeRequest() {
        val entered = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val reads = AtomicInteger()
        val bytes = ByteArray(100) { it.toByte() }
        val url = origin(bytes, reads, true) {
            entered.countDown()
            check(unblock.await(3, TimeUnit.SECONDS))
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            HttpPageCache(url, null).use { cache ->
                val first = workers.submit<ByteArray> { cache.page(0) }
                check(entered.await(3, TimeUnit.SECONDS))
                val second = workers.submit<ByteArray> { cache.page(0) }
                unblock.countDown()
                assertArrayEquals(bytes, first.get(3, TimeUnit.SECONDS))
                assertArrayEquals(bytes, second.get(3, TimeUnit.SECONDS))
                assertEquals(1, reads.get())
            }
        } finally {
            unblock.countDown()
            workers.shutdownNow()
        }
    }

    private fun origin(media: ByteArray, reads: AtomicInteger, supportsRange: Boolean, onRead: () -> Unit = {}): URL =
        URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val range get() = getRequestProperty("Range").removePrefix("bytes=").split('-')
                private val first get() = range.first().toInt()
                private val last get() = minOf(range.last().toInt(), media.lastIndex)
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy() = false
                override fun getResponseCode() = if (supportsRange) 206 else 200
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes $first-$last/${media.size}" else null
                override fun getInputStream() = media.inputStream(first, last - first + 1).also {
                    reads.incrementAndGet()
                    onRead()
                }
            }
        })
}
