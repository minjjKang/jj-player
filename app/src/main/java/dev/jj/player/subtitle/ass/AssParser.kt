package dev.jj.player.subtitle.ass

import java.util.Locale

internal class AssParser(private val fontSource: String? = null) {
    private var script = AssScript()
    private val styles = mutableMapOf<String, AssStyle>()

    fun parseScript(text: String): List<AssDialogue> {
        var section = ""
        var styleFormat: List<String>? = null
        var eventFormat: List<String>? = null
        var width: Float? = null
        var height: Float? = null
        var scaled = false
        var wrap = 0
        val events = mutableListOf<Pair<List<String>, String>>()
        for (rawLine in text.removePrefix("\uFEFF").lineSequence()) {
            val line = rawLine.trimStart()
            if (line.startsWith('[') && line.trimEnd().endsWith(']')) {
                section = line.trimEnd().lowercase(Locale.ROOT)
                styleFormat = null
                continue
            }
            val colon = line.indexOf(':')
            if (colon < 0 || line.startsWith(';')) continue
            val key = line.substring(0, colon).trim().lowercase(Locale.ROOT)
            val value = line.substring(colon + 1).trimStart()
            when (section) {
                "[script info]" -> when (key) {
                    "playresx" -> width = value.number()?.takeIf { it > 0 }
                    "playresy" -> height = value.number()?.takeIf { it > 0 }
                    "scaledborderandshadow" -> scaled = value.trim().equals("yes", true)
                    "wrapstyle" -> wrap = value.trim().toIntOrNull()?.takeIf { it in 0..3 } ?: 0
                }
                "[v4+ styles]", "[v4 styles]" -> {
                    val legacy = section == "[v4 styles]"
                    when (key) {
                        "format" -> styleFormat = format(value)
                        "style" -> parseStyle(
                            styleFormat ?: if (legacy) ssaStyleFormat else assStyleFormat,
                            value,
                            legacy
                        )
                    }
                }
                "[events]" -> when (key) {
                    "format" -> eventFormat = format(value)
                    "dialogue" -> events += (eventFormat ?: eventFields) to value
                }
            }
        }
        script = AssScript(
            width ?: height?.let { if (it == 1024f) 1280f else it * 4 / 3 } ?: 384f,
            height ?: width?.let { if (it == 1280f) 1024f else it * 3 / 4 } ?: 288f,
            scaled,
            wrap
        )
        return events.mapNotNull { (columns, value) -> dialogue(columns, value) }
    }

    fun parseMatroska(
        sample: String,
        sampleTimeUs: Long,
        columns: List<String>,
        packetDurationUs: Long? = null
    ): AssDialogue? {
        val packet = sample.substringBefore('\u0000').trimStart()
        // Media3 prefixes packets with relative start/end timecodes. Raw Matroska packets
        // start with ReadOrder and carry their timing separately.
        val duration = packetDurationUs?.takeIf { it > 0 } ?: untimedPacketDurationUs
        return if (packet.startsWith("Dialogue:", ignoreCase = true)) {
            dialogue(columns, packet.substringAfter(':').trimStart(), sampleTimeUs, duration)
        } else {
            dialogue(packetFields, packet, sampleTimeUs, duration)
        }
    }

    private fun parseStyle(columns: List<String>, value: String, legacy: Boolean) {
        val fields = columns.zip(value.split(',').map(String::trim)).toMap()
        val name = fields["name"]?.trimStart('*')?.takeIf(String::isNotEmpty) ?: return
        val defaults = AssStyle()
        fun number(key: String, default: Float) = fields[key]?.number() ?: default
        fun flag(key: String) = number(key, 0f) != 0f
        val alpha = number("alphalevel", 0f).toInt()
        fun color(key: String, default: Int, legacyAlpha: Int = alpha) =
            fields[key]?.let { parseColor(it, default, if (legacy) legacyAlpha else null) } ?: default
        val outline = number("outline", defaults.outlineX).coerceAtLeast(0f)
        val shadow = number("shadow", defaults.shadowX).coerceAtLeast(0f)
        val back = color("backcolour", defaults.shadowColor, 128)
        styles[name.lowercase(Locale.ROOT)] = AssStyle(
            name = name,
            font = fields["fontname"]?.takeIf(String::isNotEmpty) ?: defaults.font,
            size = number("fontsize", defaults.size).coerceAtLeast(1f),
            primary = color("primarycolour", defaults.primary),
            secondary = color("secondarycolour", defaults.secondary),
            outlineColor = if (legacy) withAlpha(back, alpha) else color("outlinecolour", defaults.outlineColor),
            shadowColor = back,
            weight = if (flag("bold")) 700 else 400,
            italic = flag("italic"),
            underline = flag("underline"),
            strikeout = flag("strikeout"),
            scaleX = number("scalex", 100f).coerceAtLeast(0f) / 100,
            scaleY = number("scaley", 100f).coerceAtLeast(0f) / 100,
            spacing = number("spacing", 0f),
            angle = number("angle", 0f),
            borderStyle = number("borderstyle", 1f).toInt(),
            outlineX = outline,
            outlineY = outline,
            shadowX = shadow,
            shadowY = shadow,
            alignment = fields["alignment"]?.toIntOrNull()?.let {
                if (legacy) legacyAlignment(it) else it.takeIf { n -> n in 1..9 }
            } ?: defaults.alignment,
            margins = AssMargins(
                number("marginl", defaults.margins.left).coerceAtLeast(0f),
                number("marginr", defaults.margins.right).coerceAtLeast(0f),
                number("marginv", defaults.margins.vertical).coerceAtLeast(0f)
            )
        )
    }

    private fun dialogue(
        columns: List<String>,
        value: String,
        sampleTimeUs: Long = 0,
        packetDurationUs: Long? = null
    ): AssDialogue? {
        val textIndex = columns.indexOf("text")
        if (textIndex < 0) return null
        val values = splitEvent(value, textIndex, columns.size) ?: return null
        val fields = columns.zip(values).toMap()
        val start = if ("start" in fields) timeUs(fields["start"]) ?: return null else 0
        val encodedEnd = timeUs(fields["end"])
        val end = when {
            // The extractor rounds the block duration down to centiseconds. Preserve a
            // non-empty cue for the smallest representable interval if it rounded to zero.
            encodedEnd == 0L && start == 0L && packetDurationUs != null -> minOf(packetDurationUs, 10_000L)
            encodedEnd != null -> encodedEnd
            packetDurationUs != null -> start + packetDurationUs
            else -> return null
        }
        if (end <= start) return null
        val base = style(fields["style"]) ?: styles["default"] ?: AssStyle()
        val overrides = AssOverrides(base, script.wrapStyle, ::style)
        val runs = overrides.parse(values[textIndex])
        if (runs.none { it.text.isNotBlank() }) return null
        fun margin(key: String, default: Float) =
            fields[key]?.number()?.takeIf { it > 0 } ?: default
        return AssDialogue(
            script, runs, sampleTimeUs + start, sampleTimeUs + end,
            fields["layer"]?.trim()?.toIntOrNull() ?: 0,
            overrides.alignment,
            AssMargins(
                margin("marginl", base.margins.left),
                margin("marginr", base.margins.right),
                margin("marginv", base.margins.vertical)
            ),
            overrides.position, fontSource
        )
    }

    private fun style(name: String?) = name?.trim()?.trimStart('*')?.lowercase(Locale.ROOT)?.let(styles::get)

    private fun splitEvent(value: String, textIndex: Int, count: Int): List<String>? {
        val fields = MutableList(count) { "" }
        var left = 0
        var right = value.length
        for (index in 0 until textIndex) {
            val comma = value.indexOf(',', left)
            if (comma < 0) return null
            fields[index] = value.substring(left, comma)
            left = comma + 1
        }
        for (index in count - 1 downTo textIndex + 1) {
            val comma = value.lastIndexOf(',', right - 1)
            if (comma < left) return null
            fields[index] = value.substring(comma + 1, right)
            right = comma
        }
        fields[textIndex] = value.substring(left, right)
        return fields
    }

    companion object {
        // Media3's merging cue resolver needs a finite duration for every sample.
        private const val untimedPacketDurationUs = 3_000_000L
        private val timecode = Regex("""(\d{1,6}):([0-5]?\d):([0-5]?\d)[.:](\d{1,2})""")
        private val eventFields = format("Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text")
        private val packetFields = format("ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text")
        private val assStyleFormat = format(
            "Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,OutlineColour,BackColour,Bold,Italic," +
                "Underline,StrikeOut,ScaleX,ScaleY,Spacing,Angle,BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV,Encoding"
        )
        private val ssaStyleFormat = format(
            "Name,Fontname,Fontsize,PrimaryColour,SecondaryColour,TertiaryColour,BackColour,Bold,Italic," +
                "BorderStyle,Outline,Shadow,Alignment,MarginL,MarginR,MarginV,AlphaLevel,Encoding"
        )

        internal fun format(value: String) = value.split(',').map { it.trim().lowercase(Locale.ROOT) }

        internal fun timeUs(value: String?): Long? {
            val match = timecode.matchEntire(value?.trim() ?: return null) ?: return null
            val (h, m, s, cs) = match.destructured
            return (h.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1_000_000 + cs.toLong() * 10_000
        }
    }
}

internal fun legacyAlignment(value: Int): Int? = when (value) {
    in 1..3 -> value
    in 5..7 -> value + 2
    in 9..11 -> value - 5
    4 -> 6
    8 -> 3
    else -> null
}

internal fun String.number(): Float? = trim().toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(-100_000f, 100_000f)

internal fun assHex(value: String): Long? {
    val trimmed = value.trim().trimEnd('&')
    return if (trimmed.startsWith("&H", ignoreCase = true)) {
        trimmed.drop(2).toLongOrNull(16)
    } else {
        trimmed.toLongOrNull()
    }
}

internal fun withAlpha(color: Int, assAlpha: Int): Int =
    (color and 0x00ffffff) or ((255 - assAlpha.coerceIn(0, 255)) shl 24)

private fun parseColor(value: String, fallback: Int, legacyAlpha: Int?): Int {
    val bits = assHex(value)?.toInt() ?: return fallback
    val rgb = ((bits and 0xff) shl 16) or (bits and 0xff00) or ((bits ushr 16) and 0xff)
    return withAlpha(rgb, legacyAlpha ?: (bits ushr 24))
}
