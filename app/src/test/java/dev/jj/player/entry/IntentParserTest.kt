package dev.jj.player.entry

import android.content.Intent
import android.net.Uri
import dev.jj.player.player.engine.DecoderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntentParserTest {

    @Test
    fun `keeps DASH MIME for extensionless HTTP manifests`() {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/live"), "application/dash+xml")
        assertEquals("application/dash+xml", IntentParser.parse(intent)?.manifestMimeType)
    }

    @Test
    fun `parses VIEW intent with MX extras`() {
        val videoUri = Uri.parse("content://media/external/video/media/42")
        val subUri = Uri.parse("content://media/external/file/99")
        val intent = Intent(Intent.ACTION_VIEW, videoUri).apply {
            putExtra("title", "Sample MKV")
            putExtra("position", 125_000)
            putExtra("decode_mode", 4)
            putExtra("subs", arrayOf(subUri))
        }

        val req = IntentParser.parse(intent)
        assertNotNull(req)
        req!!
        assertEquals(videoUri, req.uri)
        assertEquals("Sample MKV", req.title)
        assertEquals(125_000L, req.startPositionMs)
        assertEquals(DecoderMode.HW_PLUS, req.decoderMode)
        assertEquals(listOf(subUri), req.subtitleUris)
    }

    @Test
    fun `reads subtitle lists string arrays and single values`() {
        val video = Uri.parse("http://127.0.0.1/video.mkv")
        val sub = Uri.parse("http://127.0.0.1/video.ko.ass")
        val second = Uri.parse("http://127.0.0.1/video.srt")
        fun parse(extras: Intent.() -> Unit) = IntentParser.parse(Intent(Intent.ACTION_VIEW, video).apply(extras))?.subtitleUris
        assertEquals(listOf(sub, second), parse { putParcelableArrayListExtra("subs", arrayListOf(sub, second)) })
        assertEquals(listOf(sub, second), parse { putExtra("subs", arrayOf(sub.toString(), second.toString())) })
        assertEquals(listOf(sub), parse { putExtra("subs", sub) })
        assertEquals(listOf(sub), parse { putExtra("subs", sub.toString()) })
    }

    @Test
    fun `parses VIEW intent with long position and from_start override`() {
        val videoUri = Uri.parse("rtsp://nas.local/movies/test.mkv")
        val intent = Intent(Intent.ACTION_VIEW, videoUri).apply {
            putExtra("position", 90_000L)
            putExtra("from_start", true)
            putExtra("subtitles_location", "file:///sdcard/Movies/test.smi")
        }

        val req = IntentParser.parse(intent)
        assertNotNull(req)
        req!!
        assertEquals(videoUri, req.uri)
        assertEquals(0L, req.startPositionMs)
        assertEquals(listOf(Uri.parse("file:///sdcard/Movies/test.smi")), req.subtitleUris)
    }

    @Test
    fun `parses SEND intent with stream URL embedded in text`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Watch this: https://example.com/live/stream.m3u8")
        }

        val req = IntentParser.parse(intent)
        assertNotNull(req)
        assertEquals(Uri.parse("https://example.com/live/stream.m3u8"), req?.uri)
    }

    @Test
    fun `parses video_list return_result and HTTP headers`() {
        val u1 = Uri.parse("https://cdn.example.com/1.mp4")
        val u2 = Uri.parse("https://cdn.example.com/2.mp4")
        val intent = Intent(Intent.ACTION_VIEW, u2).apply {
            putExtra("video_list", arrayOf(u1, u2))
            putExtra("video_list.name", arrayOf("Ep 1", "Ep 2"))
            putExtra("return_result", true)
            putExtra("headers", arrayOf("User-Agent", "JJAgent/1.0", "Referer", "https://ref.example.com"))
        }

        val req = IntentParser.parse(intent)
        assertNotNull(req)
        req!!
        assertEquals(listOf(u1, u2), req.playlistUris)
        assertEquals(listOf("Ep 1", "Ep 2"), req.playlistTitles)
        assertEquals(true, req.returnResult)
        assertEquals("JJAgent/1.0", req.httpUserAgent)
        assertEquals("https://ref.example.com", req.httpReferer)
    }

    @Test
    fun `returns null when intent has no playable URI`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "just plain text without link")
        }

        assertNull(IntentParser.parse(intent))
    }
}
