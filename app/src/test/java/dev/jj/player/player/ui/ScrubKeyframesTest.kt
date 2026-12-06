package dev.jj.player.player.ui

import android.net.Uri
import dev.jj.player.media.HttpPageCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScrubKeyframesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `MP4 and Matroska snap to actual sync samples on the selected video track`() = runBlocking {
        // Both fixtures contain two 4 fps video tracks with different, irregular keyframes.
        for (name in listOf("irregular.mp4", "irregular.mkv")) {
            val file = folder.newFile(name)
            javaClass.getResourceAsStream("/seek/$name")!!.use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val frames = ScrubKeyframes()
            frames.loadIfNeeded(RuntimeEnvironment.getApplication(), Uri.fromFile(file), null, null)
            assertEquals(name, 0L, frames.nearestMs(375))
            assertEquals(name, 750L, frames.nearestMs(376))
            assertEquals(name, 750L, frames.nearestMs(1_625))
            assertEquals(name, 2_500L, frames.nearestMs(1_626))
            assertEquals(name, 2_500L, frames.nearestMs(4_000))
            assertEquals(name, 1_500L, frames.nearestMs(1_626, videoTrack = 1))
            assertNull(frames.nearestMs(1_626, videoTrack = 2))
        }
    }

    @Test
    fun `initial GOP is available inside the first seekable map callback`() = runBlocking {
        for (extension in listOf("mp4", "mkv")) {
            val file = folder.newFile("irregular.$extension")
            javaClass.getResourceAsStream("/seek/${file.name}")!!.use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val warmed = mutableListOf<LongRange>()
            val frames = ScrubKeyframes(onSeekMap = { index ->
                warmed.add(requireNotNull(index.seekRange(1_626L, fast = false)))
            })
            repeat(2) { frames.loadIfNeeded(RuntimeEnvironment.getApplication(), Uri.fromFile(file), null, null) }
            val range = warmed.single()
            assertTrue(range.first in 0L until file.length())
            // Matroska can map both sync samples into the same cluster.
            assertTrue(range.last >= range.first)
            assertEquals(frames.seekRange(1_626L, fast = false), range)
        }
    }

    @Test
    fun `seek range covers both sync offsets for exact seeks and one for fast seeks`() = runBlocking {
        val frames = ScrubKeyframes()
        val targetMs = 1_626L
        assertNull(frames.seekRange(targetMs, fast = false))
        val file = folder.newFile("irregular.mp4")
        javaClass.getResourceAsStream("/seek/irregular.mp4")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        frames.loadIfNeeded(RuntimeEnvironment.getApplication(), Uri.fromFile(file), null, null)

        val preceding = requireNotNull(frames.seekOffset(targetMs, fast = false))
        val following = requireNotNull(frames.seekOffset(targetMs, fast = true))
        assertTrue(following > preceding)
        assertEquals(preceding..following, frames.seekRange(targetMs, fast = false))
        assertEquals(following..following, frames.seekRange(targetMs, fast = true))

        val lastGop = requireNotNull(frames.seekRange(4_000L, fast = false))
        assertEquals(requireNotNull(frames.seekOffset(4_000L, fast = false)), lastGop.first)
        assertEquals(HttpPageCache.MAX_SEEK_RANGE_BYTES.toLong(), lastGop.last - lastGop.first + 1L)
    }

    @Test
    fun `an HTTP index at the end of an MP4 uses range reads and the media headers`() = runBlocking {
        val original = javaClass.getResourceAsStream("/seek/irregular.mp4")!!.use { it.readBytes() }
        var moov = 0
        while (String(original, moov + 4, 4, Charsets.US_ASCII) != "moov") {
            moov += ByteBuffer.wrap(original, moov, 4).int
        }
        val padding = ByteBuffer.allocate(512 * 1024).apply {
            putInt(capacity())
            put("free".toByteArray(Charsets.US_ASCII))
        }.array()
        val content = original.copyOfRange(0, moov) + padding + original.copyOfRange(moov, original.size)
        val executor = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 5_000
                val requests = executor.submit {
                    for (start in listOf(0, moov + padding.size)) {
                        server.accept().use { socket ->
                            val reader = socket.getInputStream().bufferedReader()
                            val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                            assertTrue("user agent missing", headers.any { it.equals("User-Agent: test-player", true) })
                            assertTrue("referer missing", headers.any { it.equals("Referer: https://example.test/", true) })
                            val response = if (start == 0) "200 OK" else {
                                assertTrue("range missing", headers.any { it.equals("Range: bytes=$start-", true) })
                                "206 Partial Content\r\nContent-Range: bytes $start-${content.lastIndex}/${content.size}"
                            }
                            val out = socket.getOutputStream()
                            val fields = "Content-Length: ${content.size - start}\r\nConnection: close\r\n\r\n"
                            out.write("HTTP/1.1 $response\r\n$fields".toByteArray())
                            try {
                                out.write(content, start, content.size - start)
                            } catch (e: SocketException) {
                                if (start != 0) throw e // The reader skips the padding by closing the first response.
                            }
                        }
                    }
                }
                val frames = ScrubKeyframes()
                val uri = Uri.parse("http://127.0.0.1:${server.localPort}/video")
                frames.loadIfNeeded(RuntimeEnvironment.getApplication(), uri, "test-player", "https://example.test/")
                requests.get(5, TimeUnit.SECONDS)
                assertEquals(2_500L, frames.nearestMs(2_100))
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
