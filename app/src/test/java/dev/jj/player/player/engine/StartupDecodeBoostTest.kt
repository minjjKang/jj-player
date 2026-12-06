package dev.jj.player.player.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupDecodeBoostTest {
    @Test
    fun onlyMidstreamStartsBoostAndExpiryIsBounded() {
        val boost = StartupDecodeBoost()
        boost.start(positionMs = 0L, nowMs = 100L)
        assertFalse(boost.active(100L, 0L))
        boost.start(positionMs = 1L, nowMs = 100L)
        assertTrue(boost.active(100L, 0L))
        assertFalse(boost.active(3_100L, 0L))
    }

    @Test
    fun firstFrameEndsStartupBoostAndPreservesOverlappingScrubDeadline() {
        val boost = StartupDecodeBoost()
        boost.start(positionMs = 60_000L, nowMs = 100L)
        boost.finish()
        assertFalse(boost.active(101L, 0L))
        assertTrue(boost.active(101L, Long.MAX_VALUE))
        assertFalse(boost.active(200L, 200L))
    }
}
