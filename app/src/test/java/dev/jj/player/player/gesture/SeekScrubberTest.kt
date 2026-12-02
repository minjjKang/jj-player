package dev.jj.player.player.gesture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekScrubberTest {
    @Test
    fun `drag pauses once and resumes without submitting an unshown target`() = runBlocking {
        val actions = mutableListOf<String>()
        var playing = true
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { 80 },
            setVolumePercent = { actions += "volume $it" },
            seekExactly = { actions += "seek $it" },
            isPlaying = { playing },
            pausePlayback = {
                playing = false
                actions += "pause"
            },
            resumePlayback = { actions += "resume" },
            nowMs = { 0L }
        )
        scrubber.onStart(isLocalMedia = true)
        scrubber.onUpdate(20_013L)
        scrubber.onUpdate(24_500L)
        scrubber.onCommit(24_500L)

        assertEquals(listOf("volume 0", "pause", "seek 20013", "volume 80", "resume"), actions)
    }

    @Test
    fun `only the latest queued exact preview is shown while holding on a paused video`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val preview = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            localPreviewIntervalMs = 30L,
            getVolumePercent = { 100 },
            setVolumePercent = {},
            seekExactly = {
                seeks += it
                if (seeks.size == 2) preview.complete(Unit)
            },
            isPlaying = { false },
            pausePlayback = { error("Already paused") },
            resumePlayback = { error("A paused video stays paused") }
        )
        scrubber.onStart(isLocalMedia = true)
        scrubber.onUpdate(20_013L)
        scrubber.onUpdate(22_027L)
        scrubber.onUpdate(24_044L)
        withTimeout(2_000L) { preview.await() }
        scrubber.onCommit(24_044L)

        assertEquals(listOf(20_013L, 24_044L), seeks)
    }

    @Test
    fun `a timeline tap and reverting a swipe both seek exactly`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { 0 },
            setVolumePercent = { error("Already muted") },
            seekExactly = { seeks += it },
            isPlaying = { false },
            pausePlayback = { error("Already paused") },
            resumePlayback = { error("A paused video stays paused") }
        )
        scrubber.onStart(isLocalMedia = false)
        scrubber.onCommit(45_000L)
        scrubber.onStart(isLocalMedia = false)
        scrubber.onUpdate(10_321L)
        scrubber.onRevert(45_000L)

        assertEquals(listOf(45_000L, 10_321L, 45_000L), seeks)
    }
}
