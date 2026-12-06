package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ScrubMotionTest {
    private val seeks = mutableListOf<Pair<Long, Boolean>>()
    private val scrub = ScrubPlayback({}, {}, {}, { target, fast -> seeks += target to fast })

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
