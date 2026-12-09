package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrubMotionTest {
    @Test
    fun rapidLongGopReleaseWarmsAndReusesOnlyTheDisplayedSyncPreview() {
        fun release(displayed: Long, preview: Long, target: Long = 37_083): Long {
            seeks.clear()
            scrub.begin(true)
            scrub.move(30_000, 30_000, true, nowMs = 100)
            scrub.move(target, preview, true, nowMs = 120)
            var warmed = -1L
            scrub.commit(target, 40_000, displayed, 125, precedingSyncMs = 30_000, followingSyncMs = 40_000) {
                warmed = it
            }
            return warmed
        }
        assertEquals(40_000L, release(40_010, 40_000))
        assertEquals(listOf(30_000L to true, 40_000L to true), seeks)
        assertEquals(37_083L, release(39_900, 40_000))
        assertEquals(37_083L to false, seeks.last())
        assertEquals(37_083L, release(40_000, 30_000))
        assertEquals(37_083L to false, seeks.last())
        assertEquals(35_499L, release(40_000, 40_000, 35_499))
        assertEquals(35_499L to false, seeks.last())
    }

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

    @Test
    fun backwardDragSubmitsDistinctIntermediateFramesAcrossOneLongGop() {
        scrub.begin(false)
        scrub.move(12_000, 12_000, false)
        for (target in listOf(11_400L, 10_400L, 10_000L, 9_300L, 8_000L, 7_400L)) {
            val nearest = if (target > 9_000) 12_000L else 6_000L
            scrub.move(target, nearest, false, true, seeks.last().first, 6_000, followingSyncMs = 12_000)
        }
        assertEquals(6, seeks.size)
        assertTrue(seeks.zipWithNext().all { (before, after) -> after.first < before.first })
        assertTrue(seeks.drop(1).all { !it.second })
        assertEquals(7_400L, seeks.last().first)
    }

    @Test
    fun matchedReverseFrameLatencyControlsNextGopBudgetDespiteQueuedMoves() {
        fun crossGop(latency: Long): Long {
            scrub.begin(false)
            scrub.move(8_850, 9_000, false, nowMs = 100)
            scrub.move(7_400, 6_000, false, displayedMs = 9_000, precedingSyncMs = 6_000, nowMs = 110)
            scrub.move(6_900, 6_000, false, displayedMs = 9_000, precedingSyncMs = 6_000, nowMs = 120)
            scrub.observeFrame(7_198, 110 + latency, 34, lowResolution = false)
            scrub.move(1_400, 0, false, displayedMs = 7_198, precedingSyncMs = 0, nowMs = 250)
            scrub.end()
            return seeks.last().first
        }
        assertEquals(1_400L, crossGop(20))
        assertEquals(660L, crossGop(105))
    }

    @Test
    fun leadUsesMeasuredLatencyAndDropsOnReversalDwellAndRelease() {
        scrub.begin(true)
        scrub.move(1_000, null, false, nowMs = 100)
        scrub.move(1_200, null, false, nowMs = 110)
        scrub.observeFrame(1_200, 140, 34, false)
        assertEquals(2_600L, scrub.predictedPosition(2_000, 150, 8_000, false))
        assertEquals(2_200L, scrub.predictedPosition(2_000, 150, 2_200, false))
        assertEquals(1_100L, scrub.predictedPosition(1_100, 150, 8_000, false))
        scrub.move(2_000, 0, false, displayedMs = 1_200, precedingSyncMs = 0, nowMs = 150, aimMs = 2_600)
        scrub.settle()
        assertEquals(2_000L to false, seeks.last())
        assertEquals(2_100L, scrub.predictedPosition(2_100, 160, 8_000, false))
        scrub.commit(2_000, syncMs = 0, displayedMs = 2_000, nowMs = 165)
        assertEquals(2_000L to false, seeks.last())
    }

    @Test
    fun reversePredictionClampsAtStartAndNeverSubmitsAForwardSync() {
        scrub.begin(true)
        scrub.move(4_000, 6_000, false, displayedMs = 4_100, precedingSyncMs = 0, nowMs = 100)
        assertTrue(seeks.isEmpty())
        scrub.move(3_700, 6_000, false, displayedMs = 4_100, precedingSyncMs = 0, nowMs = 110)
        assertEquals(0L, scrub.predictedPosition(700, 120, 8_000, false))
        scrub.move(700, 0, false, displayedMs = 4_100, precedingSyncMs = 0, nowMs = 120, aimMs = 0)
        assertEquals(0L to true, seeks.last())
        scrub.commit(700)
        assertEquals(700L to false, seeks.last())
    }

    @Test
    fun firstMoveContinuesFromDisplayedFrameAndReleaseKeepsItsExactSeek() {
        scrub.begin(true)
        scrub.move(4_100, 6_000, false, displayedMs = 4_000, precedingSyncMs = 0, nowMs = 100)
        scrub.move(4_200, 6_000, false, displayedMs = 4_100, precedingSyncMs = 0, nowMs = 110)
        scrub.commit(4_200, syncMs = 6_000, displayedMs = 4_100, nowMs = 115)
        assertEquals(listOf(4_100L to false, 4_200L to false), seeks)
    }
}
