package dev.jj.player.player.gesture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekScrubberTest {
    @Test
    fun `keyframe playback requires a moving normal precision release`() = runBlocking {
        val exact = mutableListOf<Long>()
        val sync = mutableListOf<Long>()
        var now = 0L
        val scrubber = SeekScrubber(this, { true }, {}, exact::add, nowMs = { now }, seekSyncFrame = sync::add)
        fun move(allowFast: Boolean = true, precision: PrecisionLevel = PrecisionLevel.NORMAL) {
            scrubber.onStart(isLocalMedia = false, allowFastRelease = allowFast)
            scrubber.onUpdate(1_000)
            now += 16
            scrubber.onUpdate(2_000, precision)
        }
        move()
        scrubber.onCommit(2_100)
        move()
        now += 100
        scrubber.onCommit(2_200)
        move(precision = PrecisionLevel.FINE)
        scrubber.onCommit(2_300)
        move(allowFast = false)
        scrubber.onCommit(2_400)
        move()
        scrubber.onCommit(2_500, PrecisionLevel.ULTRA_FINE)
        scrubber.onStart(isLocalMedia = false, allowFastRelease = true)
        scrubber.onUpdate(4_000)
        scrubber.onCommit(4_000)
        assertEquals(listOf(2_100L), sync)
        assertEquals(listOf(2_200L, 2_300L, 2_400L, 2_500L, 4_000L), exact)
    }

    @Test
    fun `input timestamps preserve a quick release even when the UI thread runs late`() = runBlocking {
        val exact = mutableListOf<Long>()
        val sync = mutableListOf<Long>()
        var playing = true
        var eventTime = 0L
        val scrubber = SeekScrubber(this, { playing }, {}, exact::add, nowMs = { 10_000L },
            inputTimeMs = { eventTime }, seekSyncFrame = sync::add)
        fun drag() {
            scrubber.onStart(isLocalMedia = false, allowFastRelease = true)
            scrubber.onUpdate(100L)
            eventTime += 16
            scrubber.onUpdate(2_000L)
            eventTime += 16
            scrubber.onUpdate(2_001L)
        }
        drag()
        scrubber.onCommit(2_002L)
        drag()
        scrubber.onCommit(2_003L, atBoundary = true)
        playing = false
        drag()
        scrubber.onCommit(2_004L)
        assertEquals(listOf(2_002L), sync)
        assertEquals(listOf(2_003L, 2_004L), exact)
    }

    @Test
    fun `fast release reuses the prepared sync sample while a held release refines it`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val settled = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            pauseForPreview = { true },
            resumeAfterPreview = {},
            seekExactly = seeks::add,
            seekSyncFrame = { error("Indexed target should be known") },
            nearestKeyframeMs = { 6_000L },
            showIndependentPreview = { true },
            onPreviewSettled = { settled.complete(Unit) }
        )
        fun drag() {
            scrubber.onStart(isLocalMedia = true, allowFastRelease = true)
            scrubber.onUpdate(5_000L)
            scrubber.onUpdate(6_300L)
            scrubber.onUpdate(6_600L)
        }
        drag()
        scrubber.onCommit(6_800L)
        assertEquals(listOf(6_000L), seeks)
        drag()
        withTimeout(2_000) { settled.await() }
        scrubber.onCommit(6_600L)
        assertEquals(listOf(6_000L, 6_000L, 6_600L), seeks)
    }

    @Test
    fun `direct HTTP prepares only the held position and reuses it on release`() = runBlocking {
        val exact = mutableListOf<Long>()
        val settled = CompletableDeferred<Long>()
        val scrubber = SeekScrubber(this, { true }, {}, exact::add, showIndependentPreview = { true },
            onPreviewSettled = { settled.complete(it) })
        scrubber.onStart(isLocalMedia = false, prepareDuringDrag = true)
        scrubber.onUpdate(2_000)
        scrubber.onUpdate(9_000)
        assertEquals(emptyList<Long>(), exact)
        assertEquals(9_000L, withTimeout(2_000) { settled.await() })
        scrubber.onCommit(9_000)
        assertEquals(listOf(9_000L), exact)
    }

    @Test
    fun `local HD previews seek to sync frames and release refines the same target`() = runBlocking {
        val previews = mutableListOf<Long>()
        val exact = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, { true }, {}, exact::add, seekSyncFrame = previews::add)
        scrubber.onStart(isLocalMedia = true, highResolution = true)
        scrubber.onUpdate(18_000L)
        scrubber.onCommit(18_000L)
        assertEquals(listOf(18_000L), previews)
        assertEquals(listOf(18_000L), exact)
    }

    @Test
    fun `an unfinished HD decode survives the normal preview timeout`() = runBlocking {
        var now = 0L
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, { true }, {}, seeks::add, decoderReadyCount = { 7L }, nowMs = { now })
        scrubber.onStart(isLocalMedia = true, highResolution = true)
        scrubber.onUpdate(12_000L)
        now = 300L
        scrubber.onUpdate(15_000L)
        assertEquals(listOf(12_000L), seeks)
        scrubber.onCommit(16_000L)
        assertEquals(listOf(12_000L, 16_000L), seeks)
    }

    @Test
    fun `a held network preview seeks playback only on release`() = runBlocking {
        val events = mutableListOf<String>()
        val scrubber = SeekScrubber(
            scope = this,
            pauseForPreview = { true },
            resumeAfterPreview = { events += "resume" },
            seekExactly = { events += "seek $it" },
            showIndependentPreview = {
                events += "preview $it"
                true
            },
            onPreviewSettled = { events += "settle $it" }
        )
        scrubber.onStart(false)
        scrubber.onUpdate(9000L)
        scrubber.onUpdate(8000L)
        scrubber.onUpdate(8000L)
        delay(160L)
        assertEquals(listOf("preview 9000", "preview 8000"), events)
        scrubber.onCommit(7900L)
        assertEquals(listOf("preview 9000", "preview 8000", "seek 7900", "resume"), events)
    }

    @Test
    fun `a prepared exact position survives a held release`() = runBlocking {
        val prepared = CompletableDeferred<Unit>()
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, { true }, {}, {
            seeks += it
            prepared.complete(Unit)
        }, showIndependentPreview = { true })
        scrubber.onStart(true)
        scrubber.onUpdate(4400L)
        withTimeout(2000L) { prepared.await() }
        scrubber.onCommit(4400L)
        assertEquals(listOf(4400L), seeks)
    }

    @Test
    fun `failed preview falls back immediately and cancel restores the starting position`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val scrubber = SeekScrubber(this, { true }, {}, seeks::add, showIndependentPreview = { it < 5000L })
        scrubber.onStart(true)
        scrubber.onUpdate(4000L)
        scrubber.onUpdate(6000L)
        assertEquals(listOf(6000L), seeks)
        scrubber.onRevert(1000L)
        assertEquals(listOf(6000L, 1000L), seeks)
    }

    @Test
    fun `release submits the finger position immediately before resuming`() = runBlocking {
        for (local in listOf(false, true)) {
            val events = mutableListOf<String>()
            val scrubber = SeekScrubber(
                scope = this,
                pauseForPreview = {
                    events += "pause"
                    true
                },
                resumeAfterPreview = { events += "resume" },
                seekExactly = { events += "seek $it" },
                nowMs = { 0L },
                seekSyncFrame = { events += "sync $it" }
            )
            scrubber.onStart(isLocalMedia = local, highResolution = !local)
            scrubber.onUpdate(10_000L)
            scrubber.onUpdate(20_000L)
            scrubber.onCommit(21_000L)
            scrubber.onCancel()
            val expected = if (local) listOf("pause", "seek 10000", "seek 21000", "resume")
                else listOf("pause", "seek 21000", "resume")
            assertEquals(expected, events)
        }
    }

    @Test
    fun `only the latest move is previewed and a held frame is reused on release`() = runBlocking {
        val seeks = mutableListOf<Long>()
        val arrived = CompletableDeferred<Unit>()
        val scrubber = SeekScrubber(
            scope = this,
            pauseForPreview = { true },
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
            pauseForPreview = { true },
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
        val scrubber = SeekScrubber(this, { true }, {}, seeks::add, nowMs = { 0L })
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
        val scrubber = SeekScrubber(this, { true }, {}, seeks::add)
        scrubber.onStart(false)
        scrubber.onUpdate(44_444L)
        scrubber.onCommit(44_444L)
        scrubber.onStart(true)
        scrubber.onCommit(55_555L)
        assertEquals(listOf(44_444L, 55_555L), seeks)
    }
}
