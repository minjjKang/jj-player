package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubMotionTest {
    private val seeks = mutableListOf<Pair<Long, Boolean>>()
    private val scrub = ScrubPlayback({}, {}, {}, { target, fast -> seeks += target to fast })

    @Test
    fun forwardStepsUseRenderedProgressAndReversalsAndGopChangesUseSync() {
        scrub.begin(true)
        scrub.move(1_000, 1_000, false, displayedMs = 0, precedingSyncMs = 1_000)
        scrub.move(1_500, 1_000, false, displayedMs = 1_100, precedingSyncMs = 1_000)
        scrub.move(4_200, 4_000, false, displayedMs = 1_340, precedingSyncMs = 4_000)
        scrub.move(3_100, 3_000, false, displayedMs = 4_000, precedingSyncMs = 3_000)
        assertEquals(listOf(1_000L to true, 1_340L to false, 4_000L to true, 3_000L to true), seeks)
    }

    @Test
    fun rapidReleaseReusesNearbySyncButDwellAndDistantSyncCommitExactly() {
        fun drag() {
            scrub.begin(true)
            scrub.move(1_000, 0, false, nowMs = 100)
            scrub.move(4_000, 6_000, false, nowMs = 120)
        }
        drag()
        scrub.commit(4_000, 6_000, displayedMs = 6_000, nowMs = 125)
        assertEquals(listOf(0L to true, 6_000L to true), seeks)

        seeks.clear()
        drag()
        scrub.settle()
        scrub.commit(4_000, 6_000, displayedMs = 6_000, nowMs = 265)
        assertEquals(listOf(0L to true, 6_000L to true, 4_000L to false), seeks)

        seeks.clear()
        scrub.begin(true)
        scrub.move(1_000, 0, false, nowMs = 100)
        scrub.move(4_000, 7_500, false, nowMs = 120)
        scrub.commit(4_000, 7_500, displayedMs = 7_500, nowMs = 125)
        assertEquals(listOf(0L to true, 7_500L to true, 4_000L to false), seeks)
    }

    @Test
    fun unchangedReleaseNeedsNoSeekButAQueuedSeekMustBeReplaced() {
        scrub.begin(true)
        scrub.commit(500, displayedMs = 490, currentMs = 500)
        assertEquals(emptyList<Pair<Long, Boolean>>(), seeks)
        scrub.begin(true)
        scrub.preview(2_000, true)
        scrub.commit(500, displayedMs = 500, currentMs = 2_000)
        assertEquals(listOf(2_000L to true, 500L to false), seeks)
    }

    @Test
    fun rapidMotionDeduplicatesSyncSamplesAndCommitsTheFingerPosition() {
        scrub.begin(true)
        scrub.move(4_100, 6_000, false)
        scrub.move(5_000, 6_000, false)
        scrub.move(9_900, 12_000, false)
        scrub.move(4_500, 6_000, false)
        scrub.commit(4_500)
        assertEquals(listOf(6_000L to true, 12_000L to true, 6_000L to true, 4_500L to false), seeks)
    }

    @Test
    fun smallForwardStepNearSyncIsPreciseButLongPrerollWaitsForDwell() {
        scrub.begin(false)
        scrub.move(6_000, 6_000, false)
        scrub.move(6_040, 6_000, false)
        scrub.move(6_040, 6_000, false)
        scrub.move(7_600, 6_000, false)
        scrub.move(7_640, 6_000, false)
        scrub.settle()
        scrub.commit(7_640)
        scrub.settle()
        assertEquals(listOf(6_000L to true, 6_040L to false, 6_160L to false, 7_640L to false), seeks)
    }

    @Test
    fun smallPicturesAllowMorePrerollForwardThanBackward() {
        scrub.begin(false)
        scrub.move(6_000, 6_000, false, lowResolution = true)
        scrub.move(7_200, 6_000, false, lowResolution = true)
        scrub.move(7_100, 6_000, false, lowResolution = true)
        scrub.move(6_400, 6_000, false, lowResolution = true)
        assertEquals(listOf(6_000L to true, 6_320L to false, 6_060L to false), seeks)
    }

    @Test
    fun missingIndexUsesClosestSyncAndSnapKeepsSmallStepsOnKeyframes() {
        scrub.begin(true)
        scrub.move(100, null, false)
        scrub.move(110, 100, true)
        scrub.move(120, 100, true)
        scrub.commit(100)
        assertEquals(listOf(100L to true, 100L to false), seeks)
    }
}
