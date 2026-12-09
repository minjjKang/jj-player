package dev.jj.player.player.engine

import org.junit.Assert.*
import org.junit.Test

class ExactSeekBoostTest {
    @Test fun matchingFrameEndsBoostAfterLongPreroll() {
        val boost = ExactSeekBoost()
        boost.start(8_500, 100)
        assertEquals(4_100L, boost.deadlineMs)
        assertNull(boost.onReset(2_000))
        val reset = boost.onReset(8_500)
        boost.onFrame(reset, 8_450, 17)
        assertEquals(4_100L, boost.deadlineMs)
        boost.onFrame(reset, 8_512, 17)
        assertEquals(0L, boost.deadlineMs)
    }

    @Test fun staleFramesCannotRetireAReplacementRequestEvenForTheSamePts() {
        val boost = ExactSeekBoost()
        boost.start(100, 300)
        val stale = boost.onReset(100)
        boost.start(100, 400)
        boost.onFrame(stale, 100, 1)
        boost.onFrame(null, 100, 1)
        assertEquals(4_400L, boost.deadlineMs)
        boost.clear()
        boost.onFrame(stale, 100, 1)
        assertNull(boost.onReset(100))
        assertEquals(0L, boost.deadlineMs)
    }
}
