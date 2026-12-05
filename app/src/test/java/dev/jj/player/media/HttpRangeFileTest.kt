package dev.jj.player.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URI
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(UnstableApi::class)
class HttpRangeFileTest {
    private lateinit var server: ServerSocket
    private lateinit var worker: Thread
    private lateinit var uri: Uri
    private val media = ByteArray(1_300_009) { ((it * 31) xor (it ushr 13)).toByte() }
    private val reads = Collections.synchronizedList(mutableListOf<LongRange>())
    @Volatile private var serveRanges = true
    @Volatile private var tag = "\"one\""

    @Before
    fun start() {
        server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        val address = URI("http", null, server.inetAddress.hostAddress, server.localPort, "/movie.mp4", null, null)
        uri = Uri.parse(address.toString())
        worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (e: SocketException) {
                    if (server.isClosed) break else throw e
                }
                client.use {
                    val headers = it.getInputStream().bufferedReader().lineSequence().takeWhile(String::isNotEmpty).toList()
                    val out = it.getOutputStream()
                    if (!serveRanges) {
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        return@use
                    }
                    val range = headers.single { h -> h.startsWith("Range:", true) }.substringAfter("bytes=")
                    val (start, end) = range.split('-').map(String::toLong)
                    val last = end.coerceAtMost(media.lastIndex.toLong())
                    reads.add(start..last)
                    val length = (last - start + 1).toInt()
                    val header = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$last/${media.size}\r\n" +
                        "Content-Length: $length\r\nETag: $tag\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray())
                    out.write(media, start.toInt(), length)
                }
            }
        }
    }

    @After
    fun stop() {
        server.close()
        worker.join(2000)
    }

    @Test
    fun playbackAndPreviewShareBoundedPagesWithIndependentCursors() {
        val file = requireNotNull(HttpRangeFile.open(uri, null))
        val boundary = reads.single().last + 1
        val preview = file.dataSourceFactory().createDataSource()
        val spec = DataSpec.Builder().setUri(uri).setPosition(boundary - 5).setLength(12).build()
        assertEquals(12L, preview.open(spec))
        try {
            val buffer = ByteArray(12)
            val direct = ByteArray(4)
            assertEquals(7, preview.read(buffer, 0, 7))
            assertEquals(4, file.read(boundary + 20, direct, 0, 4))
            assertEquals(5, preview.read(buffer, 7, 5))
            assertArrayEquals(media.copyOfRange(boundary.toInt() - 5, boundary.toInt() + 7), buffer)
            assertArrayEquals(media.copyOfRange(boundary.toInt() + 20, boundary.toInt() + 24), direct)
            assertEquals(C.RESULT_END_OF_INPUT, preview.read(buffer, 0, 1))
            assertEquals(2, reads.size)
            assertEquals(1, file.read(media.lastIndex.toLong(), direct, 0, 4))
            assertEquals(media.last(), direct.first())
            assertEquals(-1, file.read(media.size.toLong(), direct, 0, 4))
        } finally {
            preview.close()
        }
    }

    @Test
    fun concurrentCacheMissesFetchOnePage() {
        val file = requireNotNull(HttpRangeFile.open(uri, null))
        val start = reads.single().last + 1
        val pool = Executors.newFixedThreadPool(2)
        val gate = CountDownLatch(2)
        try {
            val results = (0..1).map { offset ->
                pool.submit<Byte> {
                    gate.countDown()
                    check(gate.await(5, TimeUnit.SECONDS))
                    val data = ByteArray(1)
                    file.read(start + offset, data, 0, 1)
                    data.single()
                }
            }
            results.forEachIndexed { offset, result ->
                assertEquals(media[start.toInt() + offset], result.get(5, TimeUnit.SECONDS))
            }
            assertEquals(2, reads.size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun serversWithoutRangesKeepNativePlayback() {
        serveRanges = false
        assertNull(HttpRangeFile.open(uri, null))
    }

    @Test
    fun aChangedRepresentationCannotBeSplicedOntoCachedPages() {
        val file = HttpRangeFile.open(uri, null)
        assertNotNull(file)
        tag = "\"two\""
        assertThrows(IOException::class.java) {
            file!!.read(media.lastIndex.toLong(), ByteArray(1), 0, 1)
        }
    }
}
