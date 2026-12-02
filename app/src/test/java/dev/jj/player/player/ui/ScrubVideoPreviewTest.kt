package dev.jj.player.player.ui

import android.net.Uri
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScrubVideoPreviewTest {
    @Test
    fun `a seekable HLS playlist can preview while VLC resolves its video dimensions`() {
        val uri = Uri.parse("https://example.test/clip/index.m3u8")
        val state = PlayerState(uri = uri, isSeekable = true, durationMs = 64_000)
        assertEquals(uri, ScrubVideoPreview.sourceFor(state, null, ""))
        assertNull(ScrubVideoPreview.sourceFor(state.copy(isSeekable = false), null, ""))
        assertNull(ScrubVideoPreview.sourceFor(state.copy(requestedDecoderMode = DecoderMode.SW), null, ""))
        assertNull(ScrubVideoPreview.sourceFor(state.copy(uri = Uri.parse("https://example.test/clip.mp4")), null, ""))
    }
}
