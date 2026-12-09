package dev.jj.player.player.engine

import org.junit.Assert.*
import org.junit.Test

class ExactSeekBoostTest {
    @Test fun activeScrubAndReplacementSeeksDoNotInheritTheJoinWindow() {
        val boost = ExactSeekBoost { 200 }
        boost.start(1_000, 100)
        boost.onFrame(boost.onReset(1_000), 1_000, 17, joiningPlayback = false)
        assertEquals(0L, boost.rateDeadlineMs)

        boost.start(1_000, 150)
        val old = boost.onReset(1_000)
        boost.onFrame(old, 1_000, 17)
        boost.start(2_000, 210)
        boost.clear(old)
        boost.onFrame(old, 1_017, 17)
        assertEquals(4_210L, boost.rateDeadlineMs)
        boost.onFrame(boost.onReset(2_000), 2_000, 17)
        assertNull(boost.onReset(3_000))
        assertEquals(0L, boost.rateDeadlineMs)
    }

    @Test fun callbackPrerollAndAudioJoinHaveSeparatePollingAndRateWindows() {
        val boost = ExactSeekBoost { 200 }
        boost.start(1_000, 100)
        val reset = boost.onReset(1_000)
        assertEquals(10_000L, boost.progressDelayUs(10_000L, 150, callbacks = true, fastPollUntilMs = 500))
        assertEquals(1_000L, boost.progressDelayUs(10_000L, 150, callbacks = false, fastPollUntilMs = 0))
        assertEquals(1_000L, boost.progressDelayUs(10_000L, 150, callbacks = true, fastPollUntilMs = Long.MAX_VALUE))
        boost.onFrame(reset, 1_000, 17)
        assertEquals(450L, boost.rateDeadlineMs)
        assertEquals(1_000L, boost.progressDelayUs(10_000L, 210, callbacks = true, fastPollUntilMs = 0))
        boost.onFrame(reset, 1_017, 17)
        boost.onFrame(reset, 1_034, 17)
        assertEquals(10_000L, boost.progressDelayUs(10_000L, 240, callbacks = true, fastPollUntilMs = 0))
        assertEquals(450L, boost.rateDeadlineMs)
        boost.onFrame(reset, 1_051, 17)
        assertEquals(0L, boost.rateDeadlineMs)
    }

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
