package dev.jj.player.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLStreamHandler
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HttpPageCacheTest {
    @Test
    fun releaseWarmsFullRangeBeforeBackgroundReadersResume() {
        val page = HttpPageCache.PAGE_SIZE
        val finalRange = CountDownLatch(1)
        val finishRange = CountDownLatch(1)
        val background = CountDownLatch(1)
        val origin = rangeOrigin(80 * page) { bounds ->
            if (bounds == (8 * page until 72 * page)) {
                finalRange.countDown()
                check(finishRange.await(5, TimeUnit.SECONDS))
            }
            if (bounds.first == 76 * page) background.countDown()
        }
        HttpPageCache(origin, null, progressiveReadAhead = true, loopback = true).use { cache ->
            cache.page(0)
            cache.scrubbing = true
            cache.prefetch(listOf(76L * page))
            try {
                cache.warmSeekRange(8L * page, 72L * page - 1, finalTarget = true)
                cache.scrubbing = false
                assertTrue(finalRange.await(3, TimeUnit.SECONDS))
                assertFalse(background.await(100, TimeUnit.MILLISECONDS))
            } finally {
                finishRange.countDown()
            }
            assertTrue(background.await(3, TimeUnit.SECONDS))
        }
    }

    @Test
    fun scrubbingPausesBackgroundTrafficButAllowsSeekAndDemandReads() {
        val page = HttpPageCache.PAGE_SIZE
        val firstPrefetch = CountDownLatch(1)
        val bothPrefetches = CountDownLatch(2)
        val origin = rangeOrigin(24 * page) { bounds ->
            if (bounds.first == 4 * page || bounds.first == 12 * page) {
                firstPrefetch.countDown()
                bothPrefetches.countDown()
            }
        }
        HttpPageCache(origin, null, progressiveReadAhead = true).use { cache ->
            cache.page(0)
            cache.scrubbing = true
            cache.prefetch(listOf(4L * page))
            cache.prefetchRanges(listOf(12L * page until 16L * page))

            cache.warmSeekRange(8L * page, 12L * page - 1)
            assertEquals(page, cache.page(11).size)
            assertEquals(page, cache.page(20).size)
            assertFalse(firstPrefetch.await(100, TimeUnit.MILLISECONDS))

            cache.scrubbing = false
            assertTrue(bothPrefetches.await(3, TimeUnit.SECONDS))
        }
    }

    @Test
    fun startupGopRemainsQueuedWhenAllReadersAreBusy() {
        val page = HttpPageCache.PAGE_SIZE
        val busy = CountDownLatch(3)
        val release = CountDownLatch(1)
        val gop = CountDownLatch(1)
        val origin = rangeOrigin(16 * page) { bounds ->
            if (bounds.first in page until 4 * page) {
                busy.countDown()
                check(release.await(5, TimeUnit.SECONDS))
            }
            if (bounds == (8 * page until 12 * page)) gop.countDown()
        }
        HttpPageCache(origin, null).use { cache ->
            cache.page(0)
            try {
                for (i in 1..3) cache.warmSeekRange(i.toLong() * page, i.toLong() * page, startup = true)
                assertTrue(busy.await(5, TimeUnit.SECONDS))
                cache.warmSeekRange(8L * page, 12L * page - 1, startup = true)
            } finally {
                release.countDown()
            }
            assertTrue(gop.await(5, TimeUnit.SECONDS))
            assertEquals(page, cache.page(11).size)
        }
    }

    @Test
    fun warmupAndTwoParallelSeekRangesAreSharedByReaders() {
        val page = HttpPageCache.PAGE_SIZE
        val size = page * 8
        val requests = ConcurrentLinkedQueue<IntRange>()
        val seekRequests = CountDownLatch(2)
        val release = CountDownLatch(1)
        val workers = Executors.newSingleThreadExecutor()
        val origin = URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val bounds by lazy {
                    getRequestProperty("Range").removePrefix("bytes=").split('-').map(String::toInt)
                }
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = error("A successful range should allow connection reuse")
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds[0]}-${bounds[1]}/$size" else null
                override fun getInputStream(): java.io.InputStream {
                    val (start, end) = bounds
                    requests.add(start..end)
                    if (start > 0) {
                        seekRequests.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                    }
                    return ByteArray(end - start + 1) { ((start + it) / page).toByte() }.inputStream()
                }
            }
        })
        try {
            HttpPageCache(origin, null).use { cache ->
                cache.warmFirstPage()
                cache.warmFirstPage()
                assertEquals(0.toByte(), cache.page(0).first())
                assertEquals(size.toLong(), cache.length)
                cache.prefetch(listOf(5L * page, 2L * page))
                assertTrue(seekRequests.await(5, TimeUnit.SECONDS))
                val demand = workers.submit<ByteArray> { cache.page(6) }
                release.countDown()
                assertEquals(6.toByte(), demand.get(5, TimeUnit.SECONDS).first())
                assertEquals(3.toByte(), cache.page(3).first())
                assertEquals(listOf(0 until page, 2 * page until 4 * page, 5 * page until 7 * page),
                    requests.sortedBy { it.first })
            }
        } finally {
            release.countDown()
            workers.shutdownNow()
        }
    }

    @Test
    fun warmSeekRangeCoalescesPagesCapsRequestsAndClampsAtEof() {
        val page = HttpPageCache.PAGE_SIZE
        val size = 35 * page + 17
        val requests = ConcurrentLinkedQueue<IntRange>()
        val origin = URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val bounds by lazy {
                    val (start, end) = getRequestProperty("Range").removePrefix("bytes=").split('-')
                    start.toInt()..end.toInt()
                }

                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds.first}-${bounds.last}/$size" else null

                override fun getInputStream(): java.io.InputStream {
                    requests.add(bounds)
                    return ByteArray(bounds.last - bounds.first + 1).inputStream()
                }
            }
        })
        HttpPageCache(origin, null).use { cache ->
            cache.warmSeekRange(0, Long.MAX_VALUE) // Length is unknown until the first response.
            cache.page(0)
            cache.warmSeekRange(-1, size.toLong())
            cache.warmSeekRange(2L * page, page.toLong())
            cache.warmSeekRange(size.toLong(), Long.MAX_VALUE)
            cache.warmSeekRange(2L * page + 1, Long.MAX_VALUE)
            cache.warmSeekRange(2L * page, 33L * page)
            assertEquals(page, cache.page(33).size)
            assertEquals(listOf(0 until page, 2 * page until 34 * page), requests.toList())

            cache.warmSeekRange(34L * page, Long.MAX_VALUE)
            assertEquals(17, cache.page(35).size)
            assertEquals(listOf(0 until page, 2 * page until 34 * page, 34 * page until size), requests.toList())
        }
    }

    @Test
    fun prefetchRangesCoalesceMissingPagesAroundCachedPagesAndAnchors() {
        val page = HttpPageCache.PAGE_SIZE
        val anchorStarted = CountDownLatch(1)
        val tailStarted = CountDownLatch(1)
        val requests = ConcurrentLinkedQueue<IntRange>()
        val origin = rangeOrigin(8 * page) { bounds ->
            requests.add(bounds)
            if (bounds.first == 2 * page) anchorStarted.countDown()
            if (bounds.first == 4 * page && bounds.last == 7 * page - 1) tailStarted.countDown()
        }
        HttpPageCache(origin, null).use { cache ->
            cache.page(0)
            cache.prefetch(listOf(2L * page))
            assertTrue(anchorStarted.await(5, TimeUnit.SECONDS))
            assertEquals(page, cache.page(3).size)

            val range = -17L until 7L * page
            cache.prefetchRanges(listOf(range, range))
            assertTrue(tailStarted.await(5, TimeUnit.SECONDS))
            assertEquals(page, cache.page(1).size)
            assertEquals(page, cache.page(6).size)
            assertEquals(
                listOf(0 until page, page until 2 * page, 2 * page until 4 * page, 4 * page until 7 * page),
                requests.sortedBy { it.first }
            )
        }
    }

    @Test
    fun prefetchRangesCapBytesClampToEofAndEvictFromPlaybackWindow() {
        val page = HttpPageCache.PAGE_SIZE
        val size = 39 * page + 17
        val gopStarted = CountDownLatch(1)
        val eofStarted = CountDownLatch(1)
        val requests = ConcurrentLinkedQueue<IntRange>()
        val origin = rangeOrigin(size) { bounds ->
            requests.add(bounds)
            if (bounds == (2 * page until 34 * page)) gopStarted.countDown()
            if (bounds == (39 * page until size)) eofStarted.countDown()
        }
        HttpPageCache(origin, null, windowPages = 32).use { cache ->
            cache.page(0)
            cache.prefetchRanges(listOf(2L * page + 1..Long.MAX_VALUE))
            assertTrue(gopStarted.await(5, TimeUnit.SECONDS))
            assertEquals(page, cache.page(33).size)

            cache.prefetchRanges(listOf(39L * page..Long.MAX_VALUE))
            assertTrue(eofStarted.await(5, TimeUnit.SECONDS))
            assertEquals(17, cache.page(39).size)
            assertEquals(page, cache.page(2).size)
            assertEquals(
                listOf(0 until page, 2 * page until 34 * page, 39 * page until size, 2 * page until 3 * page),
                requests.toList()
            )
        }
    }

    private fun rangeOrigin(size: Int, onRequest: (IntRange) -> Unit): URL =
        URL(null, "http://media.invalid/video", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val bounds by lazy {
                    val (start, end) = getRequestProperty("Range").removePrefix("bytes=").split('-')
                    start.toInt()..end.toInt()
                }

                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds.first}-${bounds.last}/$size" else null

                override fun getInputStream(): java.io.InputStream {
                    onRequest(bounds)
                    return ByteArray(bounds.last - bounds.first + 1).inputStream()
                }
            }
        })

    @Test
    fun tailRangeIsClampedToKnownMediaLength() {
        val page = HttpPageCache.PAGE_SIZE
        val tailBytes = 57_311
        val size = page * 10 + tailBytes
        val requestedEnds = ConcurrentLinkedQueue<Int>()
        val origin = URL(null, "http://media.invalid/video.mkv", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val bounds by lazy {
                    getRequestProperty("Range").removePrefix("bytes=").split('-').map(String::toInt)
                }
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String): String? {
                    if (name != "Content-Range") return null
                    // Mirror NanoHTTPD/Solid Explorer: echoing an unclamped end causes failure if not clamped.
                    return "bytes ${bounds[0]}-${bounds[1]}/$size"
                }
                override fun getInputStream(): java.io.InputStream {
                    val (start, end) = bounds
                    requestedEnds.add(end)
                    val available = minOf(end, size - 1) - start + 1
                    return ByteArray(available) { ((start + it) % 251).toByte() }.inputStream()
                }
            }
        })
        HttpPageCache(origin, null, progressiveReadAhead = true).use { cache ->
            assertEquals(page, cache.page(0).size)
            assertEquals(size.toLong(), cache.length)
            val tail = cache.page(10)
            assertEquals(tailBytes, tail.size)
            assertTrue("Expected tail range end to be clamped to ${size - 1}, got $requestedEnds",
                requestedEnds.contains(size - 1))
            assertTrue("Expected no out-of-bounds range end after length is known, got $requestedEnds",
                requestedEnds.all { it <= size - 1 })
        }
    }

    @Test
    fun transientStreamTruncationRetriesRemainingPagesOnFreshConnection() {
        val page = HttpPageCache.PAGE_SIZE
        val size = page * 4
        val attempts = ConcurrentLinkedQueue<Pair<IntRange, String?>>()
        var failedOnce = false
        val origin = URL(null, "http://127.0.0.1:57871/video.mkv", object : URLStreamHandler() {
            override fun openConnection(url: URL) = object : HttpURLConnection(url) {
                private val bounds by lazy {
                    val (start, end) = getRequestProperty("Range").removePrefix("bytes=").split('-')
                    start.toInt()..end.toInt()
                }
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
                override fun getResponseCode() = HTTP_PARTIAL
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes ${bounds.first}-${bounds.last}/$size" else null
                override fun getInputStream(): java.io.InputStream {
                    attempts.add(bounds to getRequestProperty("Connection"))
                    val full = ByteArray(bounds.last - bounds.first + 1) { ((bounds.first + it) / page).toByte() }
                    if (!failedOnce && bounds.first == 0 && bounds.last >= page) {
                        failedOnce = true
                        return object : java.io.InputStream() {
                            private var pos = 0
                            override fun read(): Int {
                                if (pos >= page + 16) throw java.net.ProtocolException("unexpected end of stream")
                                return full[pos++].toInt() and 0xff
                            }
                            override fun read(b: ByteArray, off: Int, len: Int): Int {
                                if (pos >= page + 16) throw java.net.ProtocolException("unexpected end of stream")
                                val count = minOf(len, page + 16 - pos)
                                full.copyInto(b, off, pos, pos + count)
                                pos += count
                                return count
                            }
                        }
                    }
                    return full.inputStream()
                }
            }
        })
        HttpPageCache(origin, null, progressiveReadAhead = true, loopback = true).use { cache ->
            assertEquals(0.toByte(), cache.page(0).first())
            assertEquals(1.toByte(), cache.page(1).first())
            assertEquals(3.toByte(), cache.page(3).first())
            val list = attempts.toList()
            assertEquals(2, list.size)
            assertEquals(0 until 4 * page, list[0].first)
            assertEquals(null, list[0].second)
            assertEquals(page until 4 * page, list[1].first)
            assertEquals("close", list[1].second)
        }
    }
}
