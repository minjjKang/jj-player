package dev.jj.player.subtitle.ass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssParserTest {
    @Test
    fun parsesScriptResolutionAndCompleteAssStyles() {
        val dialogues = AssParser().parseScript(
            """
            [Script Info]
            PlayResX: 1280
            PlayResY: 720
            ScaledBorderAndShadow: yes
            WrapStyle: 3
            [V4+ Styles]
            Format: Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,OutlineColour,BackColour,Bold,Italic,Underline,StrikeOut,ScaleX,ScaleY,Spacing,Angle,BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV
            Style: Default,Example Face,48,&H40332211,&H00665544,&H20776655,&H80AA9988,-1,-1,-1,-1,120,90,1.5,-12,1,2.5,4,8,10,20,30
            Style: Box,Other Face,32,&HFFFFFF,&HFFFFFF,&H000000,&H000000,0,0,0,0,100,100,0,0,3,1,1,2,0,0,0
            Style: Fill,Other Face,32,&HFFFFFF,&HFFFFFF,&H000000,&H000000,0,0,0,0,100,100,0,0,4,1,1,2,0,0,0
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 4,0:00:01.05,0:00:03.50,Default,,0,25,0,,First, with comma
            Dialogue: 0,0:00:02.00,0:00:03.00,Box,,0,0,0,,Box
            Dialogue: 0,0:00:02.00,0:00:03.00,Fill,,0,0,0,,Fill
            """.trimIndent()
        )

        val first = dialogues.first()
        assertEquals(AssScript(1280f, 720f, true, 3), first.script)
        assertEquals(1_050_000L, first.startUs)
        assertEquals(3_500_000L, first.endUs)
        assertEquals(4, first.layer)
        assertEquals(8, first.alignment)
        assertEquals(AssMargins(10f, 25f, 30f), first.margins)
        val run = first.runs.single()
        assertEquals("First, with comma", run.text)
        assertEquals(
            AssStyle(
                font = "Example Face",
                size = 48f,
                primary = 0xbf112233.toInt(),
                secondary = 0xff445566.toInt(),
                outlineColor = 0xdf556677.toInt(),
                shadowColor = 0x7f8899aa,
                weight = 700,
                italic = true,
                underline = true,
                strikeout = true,
                scaleX = 1.2f,
                scaleY = 0.9f,
                spacing = 1.5f,
                angle = -12f,
                borderStyle = 1,
                outlineX = 2.5f,
                outlineY = 2.5f,
                shadowX = 4f,
                shadowY = 4f,
                alignment = 8,
                margins = AssMargins(10f, 20f, 30f)
            ),
            run.style
        )
        assertEquals(listOf(1, 3, 4), dialogues.map { it.runs.single().style.borderStyle })
    }

    @Test
    fun mapsSsaV4DecimalColorsAlphaAndLegacyAlignments() {
        val cues = AssParser().parseScript(
            """
            [Script Info]
            PlayResY: 480
            ScaledBorderAndShadow: no
            [V4 Styles]
            Format: Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,TertiaryColour,BackColour,Bold,Italic,BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV,AlphaLevel,Encoding
            Style: Legacy,Legacy Face,32,255,65280,0,16711680,-1,-1,3,3,5,10,11,12,13,64,1
            [Events]
            Format: Marked,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text
            Dialogue: Marked=0,0:00:01.00,0:00:02.00,Legacy,,0,0,0,,Legacy line
            """.trimIndent()
        )
        val cue = cues.single()
        val style = cue.runs.single().style
        assertEquals(AssScript(640f, 480f, false, 0), cue.script)
        assertEquals("Legacy Face", style.font)
        assertEquals(0xbfff0000.toInt(), style.primary)
        assertEquals(0xbf00ff00.toInt(), style.secondary)
        assertEquals(0xbf0000ff.toInt(), style.outlineColor)
        assertEquals(0x7f0000ff, style.shadowColor)
        assertEquals(700, style.weight)
        assertTrue(style.italic)
        assertFalse(style.underline)
        assertFalse(style.strikeout)
        assertEquals(3, style.borderStyle)
        assertEquals(3f, style.outlineX, 0f)
        assertEquals(5f, style.shadowY, 0f)
        assertEquals(5, cue.alignment)
        assertEquals(AssMargins(11f, 12f, 13f), cue.margins)
        assertEquals(listOf(1, 2, 3, 7, 8, 9, 4, 5, 6), listOf(1, 2, 3, 5, 6, 7, 9, 10, 11).map(::legacyAlignment))
        assertNull(legacyAlignment(99))
    }

    @Test
    fun appliesAndResetsSegmentFontsWeightsSizesAndDecorations() {
        val base = AssStyle(font = "Base Font", size = 20f, weight = 700)
        val named = AssStyle(name = "Named", font = "Named Font", size = 44f, italic = true)
        val runs = AssOverrides(base, 0) { if (it == "Named") named else null }.parse(
            """{\fnOverride Font\fs40\b0\i1\u1\s1}A{\fs+2\b600}B{\fn\fs-1\b1\i0\u0\s0}C{\fs}D{\rNamed}E{\r}F"""
        )
        assertEquals(listOf("A", "B", "C", "D", "E", "F"), runs.map(AssRun::text))
        assertEquals(
            base.copy(font = "Override Font", size = 40f, weight = 400, italic = true, underline = true, strikeout = true),
            runs[0].style
        )
        assertEquals(48f, runs[1].style.size, 0.001f)
        assertEquals(600, runs[1].style.weight)
        assertEquals(base.font, runs[2].style.font)
        assertEquals(43.2f, runs[2].style.size, 0.001f)
        assertEquals(base, runs[3].style)
        assertEquals(named, runs[4].style)
        assertEquals(base, runs[5].style)
    }

    @Test
    fun appliesColorAlphaStrokeShadowScalingSpacingAndRotationPerRun() {
        val base = AssStyle()
        val runs = AssOverrides(base, 0) { null }.parse(
            """{\c&H0000FF&\3c&H00FF00&\4c&HFF0000&\alpha&H20&\bord3\shad4\fscx125\fscy80\fsp2.5\frz15}A{\1c&HFFFFFF&\1a&H00&\3a&HFF&\4a&H80&\xbord6\ybord2\xshad-3\yshad1\fr-5}B{\c\3c\4c\alpha}C"""
        )
        val first = runs[0].style
        assertEquals(
            base.copy(
                primary = 0xdfff0000.toInt(), secondary = 0xdfffff00.toInt(),
                outlineColor = 0xdf00ff00.toInt(), shadowColor = 0xdf0000ff.toInt(),
                outlineX = 3f, outlineY = 3f, shadowX = 4f, shadowY = 4f,
                scaleX = 1.25f, scaleY = 0.8f, spacing = 2.5f, angle = 15f
            ),
            first
        )
        val second = runs[1].style
        assertEquals(
            first.copy(
                primary = -1, outlineColor = 0x0000ff00, shadowColor = 0x7f0000ff,
                outlineX = 6f, outlineY = 2f, shadowX = -3f, shadowY = 1f, angle = -5f
            ),
            second
        )
        assertEquals(
            second.copy(
                primary = base.primary, secondary = base.secondary,
                outlineColor = base.outlineColor, shadowColor = base.shadowColor
            ),
            runs[2].style
        )
    }

    @Test
    fun handlesPositionMovementEscapesAndUnsupportedOverrides() {
        val positioned = AssOverrides(AssStyle(), 2) { null }
        val runs = positioned.parse(
            """{\an8\pos(-10,20.5)\t(0,500,\clip(1,2,3,4)\b1\fs99)\clip(0,0,100,100)\blur4\be2\fad(100,200)\i1}first\Nsecond\nthird\h\{ok\}{\p1}m 0 0 l 10 10{\p0}end"""
        )
        val only = runs.single()
        assertEquals("first\nsecond\nthird\u00a0{ok}end", only.text)
        assertEquals(AssStyle(italic = true), only.style)
        assertEquals(8, positioned.alignment)
        assertEquals(AssPosition(-10f, 20.5f), positioned.position)

        val moving = AssOverrides(AssStyle(), 0) { null }
        assertEquals("left right", moving.parse("""{\a11\move(0,10,40,60,100,500)}left\nright""").single().text)
        assertEquals(6, moving.alignment)
        val position = requireNotNull(moving.position)
        assertTrue(position.moves)
        assertEquals(AssPosition(0f, 10f, 40f, 60f, 100, 500), position)
        assertEquals(0f, position.fractionAt(50, 1000), 0f)
        assertEquals(0.5f, position.fractionAt(300, 1000), 0f)
        assertEquals(1f, position.fractionAt(750, 1000), 0f)
        assertEquals(0.25f, AssPosition(0f, 0f, 10f, 10f).fractionAt(250, 1000), 0f)
    }
}
