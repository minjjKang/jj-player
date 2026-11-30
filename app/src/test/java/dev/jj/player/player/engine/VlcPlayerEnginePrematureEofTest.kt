package dev.jj.player.player.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VlcPlayerEnginePrematureEofTest {

    @Test
    fun `detects premature network EOF well before duration ends`() {
        assertTrue(VlcPlayerEngine.isPrematureEof(positionMs = 45_000L, durationMs = 600_000L))
        assertTrue(VlcPlayerEngine.isPrematureEof(positionMs = 1_000L, durationMs = 30_000L))
    }

    @Test
    fun `does not treat normal near-end EOF or short clips as premature`() {
        assertFalse(VlcPlayerEngine.isPrematureEof(positionMs = 597_000L, durationMs = 600_000L))
        assertFalse(VlcPlayerEngine.isPrematureEof(positionMs = 5_000L, durationMs = 10_000L))
        assertFalse(VlcPlayerEngine.isPrematureEof(positionMs = 0L, durationMs = 60_000L))
    }
}
