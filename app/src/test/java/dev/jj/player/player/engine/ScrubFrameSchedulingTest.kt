package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubFrameSchedulingTest {
    private val seeks = mutableListOf<Pair<Long, Boolean>>()
    private val scrub = ScrubPlayback({}, {}, {}, { target, fast -> seeks += target to fast })

    @Test
    fun previewSizeAccountsForKeyframeCountAndSourceDimensions() {
        val budget = 48L * 1024 * 1024
        assertEquals(480, scrubKeyframeHeight(3840, 2160, 12, budget))
        assertEquals(376, scrubKeyframeHeight(3840, 2160, 25, budget))
        assertEquals(180, scrubKeyframeHeight(1920, 1080, 150, budget))
        assertEquals(569, scrubKeyframeHeight(1080, 1920, 20, budget / 8))
        assertEquals(120, scrubKeyframeHeight(160, 120, 25, budget))
    }

    @Test
    fun firstForwardInputCanAdvanceFromTheLiveFrame() {
        scrub.begin(true)
        scrub.move(6_800, 6_000, false, displayedMs = 6_620, precedingSyncMs = 6_000)
        assertEquals(listOf(6_800L to false), seeks)
        scrub.end()
        scrub.begin(true)
        scrub.move(6_800, 6_000, false, displayedMs = 6_100, precedingSyncMs = 6_000)
        assertEquals(6_000L to true, seeks.last())
    }

    @Test
    fun smallFinalTouchDeltaDoesNotDiscardRecentFastMotion() {
        scrub.begin(true)
        scrub.move(1_000, 0, false, nowMs = 100)
        scrub.move(4_000, 6_000, false, nowMs = 120)
        scrub.move(4_001, 6_000, false, nowMs = 135)
        scrub.commit(4_001, 6_000, displayedMs = 6_000, currentMs = 6_000, nowMs = 150)
        assertEquals(listOf(0L to true, 6_000L to true), seeks)
    }

    @Test
    fun warmupCoversTheTimelineBeforeIncreasingDensity() {
        val times = scrubSampleTimes(150_000, 80)
        assertEquals(setOf(0L, 37_500L, 75_000L, 112_500L, 150_000L), times.take(5).toSet())
        assertEquals(80, times.distinct().size)
        assertEquals((0L..25L).toSet(), times.map { (it + 3_000L) / 6_000L }.toSet())
    }

    @Test
    fun warmupIncludesClusteredSyncSamplesBeforeRefiningTheTimeline() {
        val keys = listOf(0L, 5_001L, 5_040L, 5_092L, 10_000L, 144_000L)
        fun nearest(target: Long) = keys.minBy { kotlin.math.abs(it - target) }
        assertEquals(keys.toSet(), scrubSyncTimes(149_999, 32, ::nearest).toSet())
        assertEquals(4, scrubSyncTimes(149_999, 4, ::nearest).distinct().size)
        assertEquals(scrubSampleTimes(100, 8), scrubSyncTimes(100, 8) { null })
    }

    @Test
    fun decodedLookupUsesActualTimestampsAndAnInclusiveWindow() {
        val frames = java.util.TreeMap<Long, String>()
        assertEquals(null, frames.nearestFrame(0, 6_500))
        frames[500L] = "first"
        frames[6_500L] = "second"
        assertEquals("first", frames.nearestFrame(3_500, 3_000))
        assertEquals("second", frames.nearestFrame(3_501, 3_000))
        assertEquals("second", frames.nearestFrame(13_000, 6_500))
        assertEquals(null, frames.nearestFrame(13_001, 6_500))
    }

    @Test
    fun forwardStepsReuseDisplayedGopAndCrossingsAndReversalsSnap() {
        var incremental = 0
        scrub.begin(true)
        scrub.move(6_100, 6_000, false, displayedMs = 800, precedingSyncMs = 6_000)
        scrub.move(6_200, 6_000, false, displayedMs = 6_000, precedingSyncMs = 6_000) { incremental++ }
        scrub.move(6_900, 6_000, false, displayedMs = 6_200, precedingSyncMs = 6_000) { incremental++ }
        scrub.move(12_050, 12_000, false, displayedMs = 6_440, precedingSyncMs = 12_000)
        scrub.move(6_300, 6_000, false, displayedMs = 12_000, precedingSyncMs = 6_000)
        assertEquals(2, incremental)
        assertEquals(listOf(6_000L to true, 6_200L to false, 6_440L to false, 12_000L to true, 6_000L to true), seeks)
    }

    @Test
    fun releaseReusesNearbyOutputOnlyWhenThePendingSeekAlsoAgrees() {
        scrub.begin(true)
        scrub.preview(6_000, true)
        scrub.commit(6_000, displayedMs = 6_015, currentMs = 6_000, syncMs = 6_000)
        assertEquals(listOf(6_000L to true), seeks)

        seeks.clear()
        scrub.begin(true)
        scrub.preview(12_000, true)
        scrub.commit(6_100, displayedMs = 6_101, currentMs = 6_100, syncMs = 6_000)
        assertEquals(listOf(12_000L to true, 6_100L to false), seeks)
    }

    @Test
    fun pausedReleaseAwayFromTheSyncSampleIsExact() {
        scrub.begin(false)
        scrub.preview(6_000, true)
        scrub.commit(6_015, displayedMs = 6_000, currentMs = 6_000, syncMs = 6_000)
        assertEquals(listOf(6_000L to true, 6_015L to false), seeks)
    }

    @Test
    fun fastReleaseReusesSyncOnlyInsideTheReleaseErrorBudget() {
        fun release(target: Long, now: Long): Pair<Long, Boolean> {
            scrub.begin(true)
            scrub.move(1_000, 0, false, nowMs = 200)
            scrub.move(target, 6_000, false, displayedMs = 0, nowMs = 216)
            scrub.commit(target, displayedMs = 6_000, currentMs = 6_000, syncMs = 6_000, nowMs = now)
            return seeks.last()
        }
        assertEquals(6_000L to true, release(8_998, 220))
        assertEquals(9_001L to false, release(9_001, 220))
        assertEquals(8_998L to false, release(8_998, 350))
    }
}
