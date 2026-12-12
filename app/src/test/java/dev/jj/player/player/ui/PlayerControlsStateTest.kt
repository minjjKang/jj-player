package dev.jj.player.player.ui

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import dev.jj.player.player.engine.PlaybackDiagnostics
import dev.jj.player.player.engine.PlayerState
import dev.jj.player.player.engine.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerControlsStateTest {
    @Test
    fun oneMinuteOfProgressDoesNotNotifyControlsButPausingDoes() {
        val playback = mutableStateOf(PlayerState(isPlaying = true, durationMs = 120_000L))
        val controls = derivedStateOf { playback.value.controls() }
        var changes = 0
        val observer = SnapshotStateObserver { it() }
        observer.start()
        try {
            observer.observeReads(Unit, { changes++ }) { controls.value }
            for (tick in 1..240) {
                Snapshot.withMutableSnapshot {
                    playback.value = playback.value.copy(positionMs = tick * 250L)
                }
            }
            assertEquals(0, changes)
            Snapshot.withMutableSnapshot { playback.value = playback.value.copy(isPlaying = false) }
            assertEquals(1, changes)
        } finally {
            observer.stop()
            observer.clear()
        }
    }

    @Test
    fun progressAndDiagnosticsDoNotInvalidateControls() {
        val playing = PlayerState(isPlaying = true, isSeekable = true, durationMs = 60_000L)
        val tick = playing.copy(
            positionMs = 10_250L,
            diagnostics = PlaybackDiagnostics(displayedFps = 24.0),
            fastSeekLatencyMs = 70L
        )
        assertEquals(playing.controls(), tick.controls())
        assertNotEquals(playing.controls(), tick.copy(isPlaying = false).controls())
        assertNotEquals(playing.controls(), tick.copy(isBuffering = true).controls())
        assertNotEquals(playing.controls(), tick.copy(durationMs = 90_000L).controls())
    }

    @Test
    fun subtitleButtonDistinguishesMissingTracksFromDisabledTracks() {
        val off = TrackInfo(-1, "Off", true)
        val available = TrackInfo(0, "English", false)
        assertFalse(PlayerState().controls().hasSubtitleTracks)
        assertFalse(PlayerState(subtitleTracks = listOf(off)).controls().hasSubtitleTracks)
        val disabled = PlayerState(subtitleTracks = listOf(off, available)).controls()
        assertTrue(disabled.hasSubtitleTracks)
        assertFalse(disabled.subtitleActive)
    }

    @Test
    fun trackChangesAffectControlsOnlyWhenTheirPresentationChanges() {
        val track = TrackInfo(1, "track", true)
        val audio = PlayerState(audioTracks = listOf(track))
        assertTrue(audio.controls().audioOnly)
        val video = audio.copy(videoTracks = listOf(track), subtitleTracks = listOf(track))
        assertTrue(video.controls().hasVideo)
        assertTrue(video.controls().subtitleActive)
        assertEquals(video.controls(), video.copy(audioTracks = listOf(track.copy(id = 2))).controls())
        assertNotEquals(video.controls(), video.copy(subtitleTracks = listOf(track.copy(id = -1))).controls())
    }
}
