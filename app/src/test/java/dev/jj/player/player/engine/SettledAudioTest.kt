package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SettledAudioTest {
    private val modes = mutableListOf<Boolean>()
    private var plays = 0
    private val playback = ScrubPlayback({}, { plays++ }, modes::add) { _, _ -> }

    @Test fun restoreOnlyAfterTheStationaryExactPreviewThenResumeOnce() {
        playback.begin(true)
        playback.move(1000, 900, false)
        playback.prepareAudioIfSettled(1000, 20)
        playback.settle()
        playback.prepareAudioIfSettled(900, 20)
        assertEquals(listOf(true), modes)
        playback.prepareAudioIfSettled(1016, 20)
        playback.prepareAudioIfSettled(1016, 20)
        assertEquals(0, plays)
        playback.commit(1000, 900, 1016)
        assertEquals(listOf(true, false), modes)
        assertEquals(1, plays)
    }

    @Test fun renewedMotionReentersScrubbingBeforePreview() {
        playback.begin(true)
        playback.move(1000, 900, false)
        playback.settle()
        playback.prepareAudioIfSettled(1000, 20)
        playback.move(2000, 1800, false)
        playback.prepareAudioIfSettled(1000, 20)
        playback.end(resumePlayback = false)
        assertEquals(listOf(true, false, true, false), modes)
        assertEquals(0, plays)
    }

    @Test fun pausedGestureNeverPreparesOrStartsPlayback() {
        playback.begin(false)
        playback.move(1000, 900, false)
        playback.settle()
        playback.prepareAudioIfSettled(1000, 20)
        assertEquals(listOf(true), modes)
        playback.end()
        assertEquals(0, plays)
    }
}
