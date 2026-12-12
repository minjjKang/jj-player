package dev.jj.player.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTimeTest {
    @Test
    fun formatsDurationForPlayerAndLauncher() {
        assertEquals("00:00", formatPlaybackDuration(-5_000L))
        assertEquals("00:00", formatPlaybackDuration(0L))
        assertEquals("05:09", formatPlaybackDuration(309_000L))
        assertEquals("59:59", formatPlaybackDuration(3_599_999L))
        assertEquals("1:00:00", formatPlaybackDuration(3_600_000L))
        assertEquals("1:12:30", formatPlaybackDuration(4_350_000L))
        assertEquals("100:01:09", formatPlaybackDuration(360_069_999L))
    }

    @Test
    fun validatesTimeAgainstMediaLength() {
        val length = 7_200_000L
        assertEquals(4_350_000L, parsePlaybackTime("1:12:30", length))
        assertEquals(4_350_000L, parsePlaybackTime("72:30", length))
        assertEquals(length, parsePlaybackTime("2:00:00", length))
        for (input in listOf("2:00:01", "1:60", "-1:00", "1::5", "9223372036854775807:00")) {
            assertNull(parsePlaybackTime(input, length))
        }
        assertNull(parsePlaybackTime("0:00", 0))
    }
}
