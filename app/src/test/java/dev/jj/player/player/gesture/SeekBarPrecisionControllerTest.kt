package dev.jj.player.player.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekBarPrecisionControllerTest {

    @Test
    fun `switches 1x to half to quarter precision upward, returns downward, and never jumps`() {
        val ctrl = SeekBarPrecisionController()
        // barWidth = 1000px, density = 1f, duration = 100_000ms
        val startMs = ctrl.onDown(x = 200f, y = 200f, barWidthPx = 1000f, density = 1f, durationMs = 100_000L)
        assertEquals(20_000L, startMs)
        assertEquals(PrecisionLevel.NORMAL, ctrl.currentPrecision)

        // Move right +100px at 1x -> 20_000 + 10% = 30_000ms
        val move1 = ctrl.onMove(x = 300f, y = 137f)
        assertEquals(30_000L, move1.targetMs)
        assertEquals(PrecisionLevel.NORMAL, move1.precision)
        assertFalse(move1.precisionChanged)

        // Move up to 64dp -> FINE (1/2배속 = 0.5x), no jump
        val moveUp1 = ctrl.onMove(x = 300f, y = 136f)
        assertEquals(30_000L, moveUp1.targetMs)
        assertEquals(PrecisionLevel.FINE, moveUp1.precision)
        assertEquals("1/2배속", moveUp1.precision.label)
        assertTrue(moveUp1.precisionChanged)

        // Move right +100px at 0.5x -> 30_000 + 5% = 35_000ms
        val move2 = ctrl.onMove(x = 400f, y = 77f)
        assertEquals(35_000L, move2.targetMs)
        assertFalse(move2.precisionChanged)

        // Move up to 124dp -> ULTRA_FINE (1/4배속 = 0.25x), no jump
        val moveUp2 = ctrl.onMove(x = 400f, y = 76f)
        assertEquals(35_000L, moveUp2.targetMs)
        assertEquals(PrecisionLevel.ULTRA_FINE, moveUp2.precision)
        assertEquals("1/4배속", moveUp2.precision.label)
        assertTrue(moveUp2.precisionChanged)

        // Move right +200px at 0.25x -> 35_000 + 20% * 0.25 = 40_000ms
        val move3 = ctrl.onMove(x = 600f, y = 76f)
        assertEquals(40_000L, move3.targetMs)

        // Move back down to bar level -> returns to NORMAL (1x) without jump
        val moveDown = ctrl.onMove(x = 600f, y = 200f)
        assertEquals(40_000L, moveDown.targetMs)
        assertEquals(PrecisionLevel.NORMAL, moveDown.precision)
        assertTrue(moveDown.precisionChanged)
    }

    @Test
    fun `holds each precision level during small downward movements near its threshold`() {
        val ctrl = SeekBarPrecisionController()
        val density = 2f
        val downY = 300f
        ctrl.onDown(x = 200f, y = downY, barWidthPx = 1000f, density = density, durationMs = 100_000L)

        fun moveUpBy(offsetDp: Int) = ctrl.onMove(x = 200f, y = downY - offsetDp * density)

        assertEquals(PrecisionLevel.FINE, moveUpBy(64).precision)
        assertFalse(moveUpBy(52).precisionChanged)
        assertEquals(PrecisionLevel.NORMAL, moveUpBy(51).precision)
        assertFalse(moveUpBy(63).precisionChanged)

        assertEquals(PrecisionLevel.ULTRA_FINE, moveUpBy(124).precision)
        assertFalse(moveUpBy(112).precisionChanged)
        assertEquals(PrecisionLevel.FINE, moveUpBy(111).precision)
        assertFalse(moveUpBy(123).precisionChanged)
    }
}
