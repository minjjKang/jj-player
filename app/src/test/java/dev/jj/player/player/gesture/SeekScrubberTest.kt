package dev.jj.player.player.gesture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekScrubberTest {

    @Test
    fun `releasing a normal swipe keeps the current preview and cancels queued seeks`() = runBlocking {
        var volume = 100
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { target, fast -> seeks += target to fast },
            nowMs = { 0L }
        )

        for (isLocalMedia in listOf(true, false)) {
            scrubber.onStart(isLocalMedia)
            assertEquals(0, volume)
            scrubber.onUpdate(20_000L)
            scrubber.onUpdate(25_000L)
            scrubber.onCommit(25_000L)
            assertEquals(100, volume)
        }
        assertEquals(listOf(20_000L to true, 20_000L to true), seeks)
    }

    @Test
    fun `holding a swipe applies only the latest throttled preview`() = runBlocking {
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val preview = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            localFastIntervalMs = 10L,
            getVolumePercent = { 100 },
            setVolumePercent = {},
            performSeek = { target, fast ->
                seeks += target to fast
                if (seeks.size == 2) preview.complete(Unit)
            },
            nowMs = { 0L }
        )

        scrubber.onStart(isLocalMedia = true)
        scrubber.onUpdate(20_000L)
        scrubber.onUpdate(25_000L)
        scrubber.onUpdate(30_000L)
        withTimeout(2_000L) { preview.await() }
        scrubber.onCommit(30_000L)

        assertEquals(listOf(20_000L to true, 30_000L to true), seeks)
    }

    @Test
    fun `local fine preview is exact and releasing restores playback without seeking again`() = runBlocking {
        var volume = 120
        var playing = true
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { target, fast -> seeks += target to fast },
            isPlaying = { playing },
            pausePlayback = { playing = false },
            resumePlayback = { playing = true }
        )

        scrubber.onStart(isLocalMedia = true)
        scrubber.onUpdate(20_500L, PrecisionLevel.FINE)
        assertFalse(playing)
        scrubber.onCommit(20_500L, PrecisionLevel.FINE)

        assertEquals(listOf(20_500L to false), seeks)
        assertEquals(120, volume)
        assertTrue(playing)
    }

    @Test
    fun `network and AV1 fine scrubs use fast previews and an exact final seek`() = runBlocking {
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { 100 },
            setVolumePercent = {},
            performSeek = { target, fast -> seeks += target to fast },
            isPlaying = { true },
            pausePlayback = { error("Fast previews must keep playing") }
        )

        scrubber.onStart(isLocalMedia = false)
        scrubber.onUpdate(20_500L, PrecisionLevel.FINE)
        scrubber.onCommit(21_000L, PrecisionLevel.FINE)
        scrubber.onStart(isLocalMedia = true, keyframesOnly = true)
        scrubber.onUpdate(30_500L, PrecisionLevel.FINE)
        scrubber.onCommit(30_500L, PrecisionLevel.FINE)

        assertEquals(listOf(20_500L to true, 21_000L to false, 30_500L to true, 30_500L to false), seeks)
    }

    @Test
    fun `tapping the seek bar with no preview still seeks to the selected position`() = runBlocking {
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { 100 },
            setVolumePercent = {},
            performSeek = { target, fast -> seeks += target to fast }
        )

        scrubber.onStart(isLocalMedia = false)
        scrubber.onCommit(45_000L)
        scrubber.onStart(isLocalMedia = true, keyframesOnly = true)
        scrubber.onCommit(30_000L)

        assertEquals(listOf(45_000L to false, 30_000L to true), seeks)
    }

    @Test
    fun `cancelling a swipe seeks back to its starting position and restores volume`() = runBlocking {
        var volume = 100
        val seeks = mutableListOf<Pair<Long, Boolean>>()
        val scrubber = SeekScrubber(
            scope = this,
            getVolumePercent = { volume },
            setVolumePercent = { volume = it },
            performSeek = { target, fast -> seeks += target to fast }
        )

        scrubber.onStart(isLocalMedia = true, keyframesOnly = true)
        scrubber.onUpdate(25_000L)
        scrubber.onRevert(10_000L)
        scrubber.onCommit(30_000L)

        assertEquals(listOf(25_000L to true, 10_000L to false), seeks)
        assertEquals(100, volume)
    }
}
