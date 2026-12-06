package dev.jj.player.subtitle

import android.net.Uri
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkSubtitleResolverTest {
    private lateinit var server: ServerSocket
    private lateinit var worker: Thread
    private val stem = "방금 전의 남자친구 01"
    private val directory get() = "http://127.0.0.1:${server.localPort}/Share/"
    private fun uri(name: String) = Uri.parse(directory).buildUpon().appendPath(name).build()

    @Before fun start() {
        server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    }

    @After fun stop() {
        server.close()
        worker.join(2500)
    }

    private fun serve(handler: (Exchange) -> Unit) {
        worker = thread(name = "Subtitle HTTP fixture", isDaemon = true) {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: java.net.SocketException) {
                    break
                }
                client.use { socket ->
                    socket.soTimeout = 2000
                    val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val request = reader.readLine()?.split(' ') ?: return@use
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine()?.takeIf { it.isNotEmpty() } ?: break
                        headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                    }
                    handler(Exchange(socket, request[0], Uri.parse(request[1]), headers))
                }
            }
        }
    }

    private class Exchange(val socket: Socket, val method: String, val uri: Uri, val headers: Map<String, String>) {
        fun reply(status: Int, body: String = "", type: String = "text/plain", length: Int? = null) {
            val bytes = body.encodeToByteArray()
            val header = "HTTP/1.1 $status Fixture\r\nContent-Length: ${length ?: bytes.size}\r\n" +
                "Content-Type: $type\r\nConnection: close\r\n\r\n"
            val output = socket.getOutputStream()
            output.write(header.toByteArray(Charsets.US_ASCII))
            if (method != "HEAD" && bytes.isNotEmpty()) output.write(bytes)
        }
    }

    @Test fun directProbesRankSubtitlesAndValidateRangedResponses() {
        val requests = ConcurrentLinkedQueue<String>()
        serve { exchange ->
            val name = exchange.uri.path.orEmpty().substringAfterLast('/')
            requests.add("${exchange.method} $name ${exchange.headers["range"]}")
            when {
                exchange.headers["user-agent"] != "JJTest" ||
                    exchange.headers["referer"] != directory -> exchange.reply(403)
                name == "$stem.ko.ass" && exchange.method == "HEAD" -> exchange.reply(405)
                name in setOf("$stem.ass", "$stem.ko.ass", "$stem.srt") -> exchange.reply(
                    if (exchange.method == "GET") 206 else 200, "[Script Info]"
                )
                name == "$stem.ko.ssa" -> exchange.reply(200, "  <!DOCTYPE html><html>missing")
                name == "$stem.ko.smi" -> exchange.reply(200, "Missing", "text/html")
                else -> exchange.reply(404)
            }
        }
        val result = NetworkSubtitleResolver.findMatchingSubtitles(uri("$stem.mkv"), "ko", "JJTest", directory)
        assertEquals(listOf("$stem.ko.ass", "$stem.ass", "$stem.srt"), result.subtitles.map { it.lastPathSegment })
        assertTrue(requests.contains("HEAD $stem.ko.ass null"))
        assertTrue(requests.contains("GET $stem.ko.ass bytes=0-511"))
    }

    @Test fun directoryHrefsFindTaggedSubtitlesAndFontsOnlyInTheVideoDirectory() {
        val name = "특집 [01] 100%"
        val subtitle = uri("$name.korean.ass")
        val font = uri("헤드라인 [Bold].ttf")
        serve { exchange ->
            when (exchange.uri.path.orEmpty()) {
                "/Share/" -> exchange.reply(200, """
                    <a href="${subtitle.encodedPath}">Korean</a>
                    <a href="${subtitle.encodedPath}">Duplicate</a>
                    <d:href>${font.encodedPath}</d:href>
                    <a href="../other/stray.ttf">parent</a>
                    <a href="https://example.com/Share/foreign.ttf">foreign</a>
                    <a href="unrelated.ass">unrelated</a>
                """.trimIndent(), "text/html")
                subtitle.path -> exchange.reply(200, "[Script Info]")
                else -> exchange.reply(404)
            }
        }
        val result = NetworkSubtitleResolver.findMatchingSubtitles(uri("$name.mkv"), "")
        assertEquals(listOf(subtitle), result.subtitles)
        assertEquals(listOf(font), result.fonts)
    }

    @Test fun preparesHttpAssWithHeadersAndRejectsHtmlAndOversizedBodies() {
        val subtitle = uri("$stem.ass")
        val script = "[Script Info]\nTitle: $stem"
        serve { exchange ->
            when {
                exchange.headers["user-agent"] != "JJTest" ||
                    exchange.headers["referer"] != directory -> exchange.reply(403)
                exchange.uri.path.orEmpty() == subtitle.path -> exchange.reply(200, script)
                exchange.uri.path.orEmpty().endsWith("too-big.ass") -> exchange.reply(200, length = 17 * 1024 * 1024)
                else -> exchange.reply(200, "<html>File missing</html>")
            }
        }
        fun prepare(uri: Uri) = SubtitlePreprocessor.prepare(
            RuntimeEnvironment.getApplication(), uri, httpUserAgent = "JJTest", httpReferer = directory
        )
        val result = requireNotNull(prepare(subtitle))
        assertEquals("$stem.ass", result.displayName)
        assertEquals(script, File(requireNotNull(result.playbackUri.path)).readText())
        assertNull(prepare(uri("missing.ass")))
        assertNull(prepare(uri("too-big.ass")))
    }
}
