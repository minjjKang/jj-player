package dev.jj.player.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SamiParserTest {

    private val sampleSmi = """
        <SAMI>
        <BODY>
        <SYNC Start=500><P Class=KRCC><font color="#FFD54F">노란 한글 1</font><br>두 번째 줄
        <SYNC Start=500><P Class=ENCC>English line 1
        <SYNC Start=3000><P Class=KRCC><b>굵게</b> &amp; &nbsp; 공백
        <SYNC Start=3000><P Class=ENCC>Bold line
        <SYNC Start=5500><P Class=KRCC>&nbsp;
        </BODY>
        </SAMI>
    """.trimIndent()

    @Test
    fun `selects KRCC by default, converts colors and line breaks, and closes on nbsp`() {
        val parsed = SamiParser.parse(sampleSmi)
        assertEquals(listOf("KRCC", "ENCC"), parsed.availableClasses)
        assertEquals("KRCC", parsed.selectedClass)
        assertEquals(2, parsed.cues.size)

        val first = parsed.cues[0]
        assertEquals(500L, first.startMs)
        assertEquals(3000L, first.endMs)
        // #FFD54F (RGB) -> ASS BGR = 4FD5FF
        assertEquals("{\\c&H4FD5FF&}노란 한글 1{\\c}\\N두 번째 줄", first.assText)

        val second = parsed.cues[1]
        assertEquals(3000L, second.startMs)
        assertEquals(5500L, second.endMs)
        assertEquals("{\\b1}굵게{\\b0} & 공백", second.assText)
    }

    @Test
    fun `allows explicit class switch to ENCC and writes valid ASS`() {
        val parsed = SamiParser.parse(sampleSmi, preferredClass = "ENCC")
        assertEquals("ENCC", parsed.selectedClass)
        assertEquals(2, parsed.cues.size)
        assertEquals("English line 1", parsed.cues[0].assText)

        val ass = AssWriter.write(parsed.cues, "Test")
        assertTrue(ass.contains("[Events]"))
        assertTrue(ass.contains("Dialogue: 0,0:00:00.50,0:00:03.00,Default,,0,0,0,,English line 1"))
    }

    @Test
    fun indexesMultipleLanguagesPerSyncAndKeepsClearCuesAsTimingBoundaries() {
        val text = """
            <SYNC Start=2000><P Class=ENCC>Second<P Class=krcc>&nbsp;
            <SYNC Start=-1>untagged
            <SYNC Start=500><P Class=KRCC>  하나   둘\N 셋  <P Class=ENCC>First
            <SYNC Start=999999999999999999999><P Class=KRCC>invalid
            <SYNC Start=2500><P Class=ENCC>&nbsp;
        """.trimIndent()
        val korean = SamiParser.parse(text)
        assertEquals(listOf("ENCC", "KRCC", "DEFAULT"), korean.availableClasses)
        assertEquals(listOf(SamiCue(500, 2000, "KRCC", "하나 둘\\N셋")), korean.cues)
        assertEquals(
            listOf(SamiCue(500, 2000, "ENCC", "First"), SamiCue(2000, 2500, "ENCC", "Second")),
            SamiParser.parse(text, "encc").cues
        )
        assertEquals(listOf(SamiCue(0, 5000, "DEFAULT", "untagged")), SamiParser.parse(text, "DEFAULT").cues)
    }

    @Test
    fun assTimestampsTruncateMillisecondsAndAllowLongDurations() {
        assertEquals("0:00:00.00", AssWriter.formatAssTimestamp(-10))
        assertEquals("0:00:00.09", AssWriter.formatAssTimestamp(99))
        assertEquals("0:59:59.99", AssWriter.formatAssTimestamp(3_599_999))
        assertEquals("10:01:02.03", AssWriter.formatAssTimestamp(36_062_030))
    }
}
