package dev.jj.player.player.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekScrubberTest {

    @Test
    fun `throttles fast previews to 120ms, uses exact on fine local scrub, and restores playback`() {
        var fakeTime = 1_000L
        var volume = 120
        var playing = true
        var pauseCalls = 0
        var resumeCalls = 0
        val seeks = mutableListOf<Pair<Long, Boolean>>()

        val scrubber = SeekScrubber(
            localFastIntervalMs = 120L,
            localExactIntervalMs = 250L,
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { pos, fast -> seeks += pos to fast },
            isPlaying = { playing },
            pausePlayback = {
                playing = false
                pauseCalls++
            },
            resumePlayback = {
                playing = true
                resumeCalls++
            },
            nowMs = { fakeTime }
        )

        scrubber.onStart(previewEnabled = true, isLocalMedia = true)
        assertEquals(0, volume)

        scrubber.onUpdate(10_000L, PrecisionLevel.NORMAL) // t=1000 -> sent (fast=true)
        fakeTime = 1_050L
        scrubber.onUpdate(15_000L, PrecisionLevel.NORMAL) // t=1050 -> throttled
        fakeTime = 1_150L
        scrubber.onUpdate(20_000L, PrecisionLevel.NORMAL) // t=1150 -> sent (fast=true)
        fakeTime = 1_450L
        scrubber.onUpdate(20_500L, PrecisionLevel.FINE) // exact local scrub pauses playback
        assertFalse(playing)
        assertEquals(1, pauseCalls)

        scrubber.onCommit(21_000L) // exact seek + restore volume + resume
        assertEquals(
            listOf(10_000L to true, 20_000L to true, 20_500L to false, 21_000L to false),
            seeks
        )
        assertTrue(playing)
        assertEquals(1, resumeCalls)
        assertEquals(120, volume)
    }

    @Test
    fun `keeps network previews fast-only at 400ms throttle even on fine precision`() {
        var fakeTime = 5_000L
        var volume = 100
        var playing = true
        var pauseCalls = 0
        val seeks = mutableListOf<Pair<Long, Boolean>>()

        val scrubber = SeekScrubber(
            networkFastIntervalMs = 400L,
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { pos, fast -> seeks += pos to fast },
            isPlaying = { playing },
            pausePlayback = {
                playing = false
                pauseCalls++
            },
            nowMs = { fakeTime }
        )

        scrubber.onStart(previewEnabled = true, isLocalMedia = false)
        assertEquals(0, volume)

        scrubber.onUpdate(30_000L, PrecisionLevel.NORMAL) // sent fast=true
        fakeTime = 5_200L
        scrubber.onUpdate(35_000L, PrecisionLevel.NORMAL) // throttled (<400ms)
        fakeTime = 5_450L
        scrubber.onUpdate(36_000L, PrecisionLevel.FINE) // network stays fast=true, no pause
        assertTrue(playing)
        assertEquals(0, pauseCalls)

        scrubber.onCommit(36_500L) // exact only on commit
        assertEquals(
            listOf(30_000L to true, 36_000L to true, 36_500L to false),
            seeks
        )
        assertEquals(100, volume)
    }

    @Test
    fun `commits without preview seeks or muting when the video surface is not used for preview`() {
        var volume = 100
        val previews = mutableListOf<Long>()
        val commits = mutableListOf<Long>()

        val scrubber = SeekScrubber(
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { pos, _ -> previews += pos },
            nowMs = { 5_000L },
            commitSeek = { target, _ -> commits += target }
        )

        scrubber.onStart(previewEnabled = false, isLocalMedia = false)
        assertEquals(100, volume)
        scrubber.onUpdate(30_000L, PrecisionLevel.NORMAL)
        scrubber.onCommit(45_000L)

        assertTrue(previews.isEmpty())
        assertEquals(listOf(45_000L), commits)
        assertEquals(100, volume)
    }

    @Test
    fun `restores volume and playback when real time seeking is interrupted`() {
        var volume = 100
        var playing = true
        val commits = mutableListOf<Long>()
        val scrubber = SeekScrubber(
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { _, _ -> },
            isPlaying = { playing },
            pausePlayback = { playing = false },
            resumePlayback = { playing = true },
            nowMs = { 5_000L },
            commitSeek = { target, _ -> commits += target }
        )

        scrubber.onStart(previewEnabled = true, isLocalMedia = true)
        scrubber.onUpdate(30_000L, PrecisionLevel.FINE)
        assertEquals(0, volume)
        assertFalse(playing)

        scrubber.onCancel()
        scrubber.onCommit(45_000L)

        assertEquals(100, volume)
        assertTrue(playing)
        assertTrue(commits.isEmpty())
    }

    @Test
    fun `AV1 previews stay on keyframes while the commit honors requested precision`() {
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            getVolumePercent = { 100 },
            setVolumePercent = {},
            performSeek = { target, fast -> seeks += target to fast },
            isPlaying = { true },
            pausePlayback = { error("Keyframe preview must not pause playback") },
            nowMs = { 1_000L }
        )

        scrubber.onStart(previewEnabled = true, isLocalMedia = true, keyframesOnly = true)
        scrubber.onUpdate(20_500L, PrecisionLevel.FINE)
        scrubber.onCommit(21_000L)
        scrubber.onStart(previewEnabled = false, isLocalMedia = true, keyframesOnly = true)
        scrubber.onCommit(30_000L, fast = true)

        assertEquals(listOf(20_500L to true, 21_000L to false, 30_000L to true), seeks)
    }
}
