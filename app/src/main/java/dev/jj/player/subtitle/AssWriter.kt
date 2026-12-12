package dev.jj.player.subtitle

import java.util.Locale

object AssWriter {

    fun write(
        cues: List<SamiCue>,
        title: String = "JJ Player SMI",
        family: String = "Noto Sans KR",
        color: Int = 0xffffff,
        fontSize: Int = 44,
        bold: Boolean = false,
        outline: Int = 2,
        backgroundOpacity: Int = 0
    ): String = buildString {
        val bgr = ((color and 0xff) shl 16) or (color and 0xff00) or ((color ushr 16) and 0xff)
        val primary = String.format(Locale.ROOT, "&H00%06X", bgr)
        val opacity = backgroundOpacity.coerceIn(0, 255)
        // libass style 4 draws the BackColour box independently of the glyph outline.
        val borderStyle = if (opacity > 0) 4 else 1
        val backColor = String.format(Locale.ROOT, "&H%02X000000", if (opacity > 0) 255 - opacity else 128)
        val shadow = when {
            opacity > 0 -> 2 // Box padding in style 4.
            outline > 0 -> 1
            else -> 0
        }
        appendLine("[Script Info]")
        appendLine("Title: $title")
        appendLine("ScriptType: v4.00+")
        appendLine("WrapStyle: 0")
        appendLine("ScaledBorderAndShadow: yes")
        appendLine("PlayResX: 1280")
        appendLine("PlayResY: 720")
        appendLine()
        appendLine("[V4+ Styles]")
        appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        appendLine("Style: Default,$family,$fontSize,$primary,&H000000FF,&H00000000,$backColor,${if (bold) -1 else 0},0,0,0,100,100,0,0,$borderStyle,$outline,$shadow,2,20,20,34,1")
        appendLine()
        appendLine("[Events]")
        appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")
        for (cue in cues) {
            append("Dialogue: 0,")
            appendAssTimestamp(cue.startMs)
            append(',')
            appendAssTimestamp(cue.endMs)
            append(",Default,,0,0,0,,")
            appendLine(cue.assText)
        }
    }

    fun formatAssTimestamp(ms: Long): String = buildString { appendAssTimestamp(ms) }

    private fun StringBuilder.appendAssTimestamp(ms: Long) {
        val centis = ms.coerceAtLeast(0L) / 10
        append(centis / 360_000)
        append(':')
        appendTwoDigits(centis / 6000 % 60)
        append(':')
        appendTwoDigits(centis / 100 % 60)
        append('.')
        appendTwoDigits(centis % 100)
    }

    private fun StringBuilder.appendTwoDigits(value: Long) {
        if (value < 10) append('0')
        append(value)
    }
}
