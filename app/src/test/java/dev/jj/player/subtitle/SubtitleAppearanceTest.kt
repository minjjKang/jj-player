package dev.jj.player.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAppearanceTest {
    @Test
    fun convertsOrdinarySubRipWithFontAndColor() {
        val cues = requireNotNull(SrtCues.parse("1\r\n00:00:01,234 --> 00:00:03,000\r\n한글\r\n<i>자막</i>"))
        assertEquals(1234L, cues.single().startMs)
        assertEquals(3000L, cues.single().endMs)
        val script = AssWriter.write(cues, family = "Example Family", color = 0xffff00)
        assertTrue(script.contains("Default,Example Family,44,&H0000FFFF"))
        assertTrue(script.contains("한글\\N{\\i1}자막{\\i0}"))
    }

    @Test
    fun retainsOriginalWhenConversionWouldDropCues() {
        assertNull(SrtCues.parse("00:00:00,000 --> 00:00:01,000\nfirst\n\nunrecognized"))
        assertNull(SubtitleFont.readFamily(ByteArray(12)))
    }
}
