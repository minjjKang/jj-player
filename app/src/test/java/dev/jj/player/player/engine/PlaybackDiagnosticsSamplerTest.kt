package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDiagnosticsSamplerTest {
    private val sampler = PlaybackDiagnosticsSampler()

    @Test
    fun sustainedLossRequiresThreeConsecutiveStableWindows() {
        assertNull(sample(0, 0, 0).displayedFps)
        val first = sample(1, 26, 4)
        assertEquals(26.0, first.displayedFps)
        assertEquals(30.0, first.decodedCountPerSecond)
        assertEquals(150.0, first.processCpuPercent)
        assertFalse(first.sustainedFrameLoss)
        assertFalse(sample(2, 52, 8).sustainedFrameLoss)
        assertTrue(sample(3, 78, 12).sustainedFrameLoss)

        val buffering = sample(4, 78, 32, stable = false)
        assertFalse(buffering.sustainedFrameLoss)
        assertNull(buffering.displayedFps)
        assertNull(sample(5, 104, 36).displayedFps)
        assertFalse(sample(6, 130, 40).sustainedFrameLoss)
    }

    @Test
    fun resetCountersDoNotReportNegativeFpsOrCarryOverLoss() {
        sample(0, 26, 4)
        sample(1, 52, 8)
        sample(2, 78, 12)
        val reset = sample(3, 0, 0)
        assertNull(reset.decodedCountPerSecond)
        assertNull(reset.displayedFps)
        assertNull(reset.frameCounts?.lossPercent)
        assertFalse(sample(4, 26, 4).sustainedFrameLoss)
    }

    @Test
    fun detectsLowOutputWithoutCountedLossWhenSourceFpsIsKnown() {
        sample(0, 0, 0, expectedFps = 30.0)
        assertFalse(sample(1, 20, 0, expectedFps = 30.0).sustainedLowOutput)
        assertFalse(sample(2, 40, 0, expectedFps = 30.0).sustainedLowOutput)
        val slow = sample(3, 60, 0, expectedFps = 30.0)
        assertTrue(slow.sustainedLowOutput)
        assertFalse(slow.sustainedFrameLoss)
        assertFalse(sample(4, 80, 0).sustainedLowOutput)
    }

    private fun sample(
        second: Long,
        displayed: Int,
        lost: Int,
        stable: Boolean = true,
        expectedFps: Double? = null
    ) = sampler.sample(
        timeMs = second * 1_000,
        cpuMs = second * 1_500,
        frames = VideoFrameCounts(displayed + lost, displayed, lost),
        modules = ActiveVideoModules(decoder = "dav1d"),
        thermalStatus = 0,
        stablePlayback = stable,
        expectedOutputFps = expectedFps
    )
}
