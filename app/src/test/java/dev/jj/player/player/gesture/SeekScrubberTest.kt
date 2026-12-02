package dev.jj.player.player.gesture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekScrubberTest {
    @Test
    fun `release submits the finger position immediately before resuming`() = runBlocking {
        for (local in listOf(false, true)) {
            val events = mutableListOf<String>()
            val scrubber = SeekScrubber(
                scope = this,
                pauseForPreview = { events += "pause" },
                resumeAfterPreview = { events += "resume" },
                seekExactly = { events += "seek $it" },
                nowMs = { 0L }
            )
            scrubber.onStart(local)
            scrubber.onUpdate(10_000L)
            scrubber.onUpdate(20_000L)
            scrubber.onCommit(21_000L)
            scrubber.onCancel()
            assertEquals(listOf("pause", "seek 10000", "seek 21000", "resume"), events)
        }
    }

    @Test
    fun `only the latest move is previewed and a held frame is reused on release`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val arrived = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            pauseForPreview = {},
            resumeAfterPreview = {},
            seekExactly = {
                seeks += it
                if (it == 19_000L) arrived.complete(Unit)
            },
            localIntervalMs = 10L
        )
        scrubber.onStart(true)
        scrubber.onUpdate(20_000L)
        scrubber.onUpdate(21_000L)
        scrubber.onUpdate(19_000L)
        withTimeout(2_000L) { arrived.await() }
        scrubber.onCommit(19_000L)
        assertEquals(listOf(20_000L, 19_000L), seeks)
    }

    @Test
    fun `decoder readiness releases just the latest request before the timeout`() = runBlocking {
        val seeks = mutableListOf<Long>()
        var readyCount = 4L
        val arrived = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            pauseForPreview = {},
            resumeAfterPreview = {},
            seekExactly = {
                seeks += it
                if (it == 30_000L) arrived.complete(Unit)
            },
            decoderReadyCount = { readyCount },
            localIntervalMs = 60_000L
        )
        scrubber.onStart(true)
        scrubber.onUpdate(10_000L)
        scrubber.onUpdate(20_000L)
        scrubber.onUpdate(30_000L)
        assertEquals(listOf(10_000L), seeks)
        readyCount++
        withTimeout(2_000L) { arrived.await() }
        scrubber.onCommit(30_000L)
        assertEquals(listOf(10_000L, 30_000L), seeks)
    }

    @Test
    fun `reversing to the submitted target cancels stale work across gestures`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, {}, {}, seeks::add, nowMs = { 0L })
        scrubber.onStart(true)
        scrubber.onUpdate(10_000L)
        scrubber.onUpdate(12_000L)
        scrubber.onUpdate(10_000L)
        scrubber.onCommit(10_000L)
        scrubber.onStart(true)
        scrubber.onUpdate(40_000L)
        scrubber.onRevert(10_000L)
        scrubber.onCommit(80_000L)
        assertEquals(listOf(10_000L, 40_000L, 10_000L), seeks)
    }

    @Test
    fun `tap seeks exactly once with or without a down preview`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, {}, {}, seeks::add)
        scrubber.onStart(false)
        scrubber.onUpdate(44_444L)
        scrubber.onCommit(44_444L)
        scrubber.onStart(true)
        scrubber.onCommit(55_555L)
        assertEquals(listOf(44_444L, 55_555L), seeks)
    }
}
