package dev.jj.player.subtitle

data class SamiCue(
    val startMs: Long,
    val endMs: Long,
    val className: String,
    val assText: String
)

data class SamiParseResult(
    val availableClasses: List<String>,
    val selectedClass: String,
    val cues: List<SamiCue>
)

object SamiParser {

    private val syncRegex = Regex("""<SYNC\s+[^>]*Start\s*=\s*["']?(-?\d+)["']?[^>]*>""", RegexOption.IGNORE_CASE)
    private val pClassRegex = Regex("""<P\b[^>]*\bClass\s*=\s*["']?([A-Za-z0-9_-]+)["']?[^>]*>""", RegexOption.IGNORE_CASE)
    private val brRegex = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val fontColorRegex = Regex("""<font\b[^>]*\bcolor\s*=\s*["']?([^"'\s>]+)["']?[^>]*>""", RegexOption.IGNORE_CASE)
    private val fontOpenRegex = Regex("""<font\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val fontCloseRegex = Regex("""</font>""", RegexOption.IGNORE_CASE)
    private val boldOpenRegex = Regex("""<b\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val boldCloseRegex = Regex("""</b>""", RegexOption.IGNORE_CASE)
    private val italicOpenRegex = Regex("""<i\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val italicCloseRegex = Regex("""</i>""", RegexOption.IGNORE_CASE)
    private val underlineOpenRegex = Regex("""<u\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val underlineCloseRegex = Regex("""</u>""", RegexOption.IGNORE_CASE)
    private val anyTagRegex = Regex("""<[^>]+>""")
    private val numericEntityRegex = Regex("""&#(x?[0-9a-fA-F]+);""")

    private val namedColors = mapOf(
        "white" to "FFFFFF",
        "black" to "000000",
        "red" to "FF0000",
        "green" to "008000",
        "lime" to "00FF00",
        "blue" to "0000FF",
        "yellow" to "FFFF00",
        "cyan" to "00FFFF",
        "aqua" to "00FFFF",
        "magenta" to "FF00FF",
        "orange" to "FFA500",
        "gray" to "808080",
        "grey" to "808080"
    )

    fun parse(
        rawText: String,
        preferredClass: String? = null,
        preferredClassOrder: List<String> = listOf("KRCC", "KO", "KOR", "ENCC")
    ): SamiParseResult {
        val bodyContent = extractBody(rawText)
        val matches = syncRegex.findAll(bodyContent).toList()
        if (matches.isEmpty()) {
            return SamiParseResult(emptyList(), "", emptyList())
        }

        val rawCuesByClass = linkedMapOf<String, MutableList<RawCue>>()

        for (i in matches.indices) {
            val match = matches[i]
            val startMs = match.groupValues[1].toLongOrNull()?.coerceAtLeast(0L) ?: continue
            val blockStart = match.range.last + 1
            val blockEnd = if (i + 1 < matches.size) matches[i + 1].range.first else bodyContent.length
            val block = bodyContent.substring(blockStart, blockEnd)

            val pMatches = pClassRegex.findAll(block).toList()
            if (pMatches.isEmpty()) {
                val converted = convertHtmlToAss(block)
                rawCuesByClass.getOrPut("DEFAULT") { mutableListOf() }
                    .add(RawCue(startMs, "DEFAULT", converted))
            } else {
                for (pIdx in pMatches.indices) {
                    val pMatch = pMatches[pIdx]
                    val className = pMatch.groupValues[1].uppercase()
                    val textStart = pMatch.range.last + 1
                    val textEnd = if (pIdx + 1 < pMatches.size) pMatches[pIdx + 1].range.first else block.length
                    val segment = block.substring(textStart, textEnd)
                    val converted = convertHtmlToAss(segment)
                    rawCuesByClass.getOrPut(className) { mutableListOf() }
                        .add(RawCue(startMs, className, converted))
                }
            }
        }

        val availableClasses = rawCuesByClass.keys.toList()
        if (availableClasses.isEmpty()) {
            return SamiParseResult(emptyList(), "", emptyList())
        }

        val selectedClass = selectClass(availableClasses, preferredClass, preferredClassOrder)
        val selectedRaw = rawCuesByClass[selectedClass].orEmpty().sortedBy { it.startMs }

        val cues = mutableListOf<SamiCue>()
        for (i in selectedRaw.indices) {
            val current = selectedRaw[i]
            if (current.assText.isBlank()) continue
            val nextStart = if (i + 1 < selectedRaw.size) selectedRaw[i + 1].startMs else current.startMs + 5_000L
            val endMs = nextStart.coerceAtLeast(current.startMs + 100L)
            cues += SamiCue(
                startMs = current.startMs,
                endMs = endMs,
                className = current.className,
                assText = current.assText
            )
        }

        return SamiParseResult(
            availableClasses = availableClasses,
            selectedClass = selectedClass,
            cues = cues
        )
    }

    private fun extractBody(rawText: String): String {
        val bodyStart = rawText.indexOf("<BODY", ignoreCase = true)
        val trimmedStart = if (bodyStart >= 0) {
            val gt = rawText.indexOf('>', bodyStart)
            if (gt >= 0) rawText.substring(gt + 1) else rawText
        } else {
            rawText
        }
        val bodyEnd = trimmedStart.indexOf("</BODY", ignoreCase = true)
        return if (bodyEnd >= 0) trimmedStart.substring(0, bodyEnd) else trimmedStart
    }

    private fun selectClass(
        available: List<String>,
        explicit: String?,
        preferredOrder: List<String>
    ): String {
        if (!explicit.isNullOrBlank()) {
            available.firstOrNull { it.equals(explicit, ignoreCase = true) }?.let { return it }
        }
        for (pref in preferredOrder) {
            available.firstOrNull { it.equals(pref, ignoreCase = true) }?.let { return it }
        }
        return available.first()
    }

    internal fun convertHtmlToAss(html: String): String {
        var text = html
            .replace("\r\n", " ")
            .replace("\n", " ")
            .replace("\r", " ")

        text = brRegex.replace(text) { "\\N" }
        text = boldOpenRegex.replace(text) { "{\\b1}" }
        text = boldCloseRegex.replace(text) { "{\\b0}" }
        text = italicOpenRegex.replace(text) { "{\\i1}" }
        text = italicCloseRegex.replace(text) { "{\\i0}" }
        text = underlineOpenRegex.replace(text) { "{\\u1}" }
        text = underlineCloseRegex.replace(text) { "{\\u0}" }

        text = fontColorRegex.replace(text) { match ->
            val assBgr = toAssBgr(match.groupValues[1])
            if (assBgr != null) "{\\c&H$assBgr&}" else ""
        }
        text = fontOpenRegex.replace(text, "")
        text = fontCloseRegex.replace(text) { "{\\c}" }

        text = anyTagRegex.replace(text, "")
        text = decodeHtmlEntities(text)

        // Collapse multiple spaces while preserving \N line breaks
        return text
            .split("\\N")
            .joinToString("\\N") { line ->
                line.replace(Regex("\\s+"), " ").trim()
            }
            .trim()
    }

    private fun toAssBgr(colorRaw: String): String? {
        val cleaned = colorRaw.trim().lowercase()
        val rgbHex = when {
            cleaned.startsWith("#") && cleaned.length == 7 -> cleaned.substring(1)
            cleaned.startsWith("#") && cleaned.length == 4 -> {
                "${cleaned[1]}${cleaned[1]}${cleaned[2]}${cleaned[2]}${cleaned[3]}${cleaned[3]}"
            }
            cleaned.length == 6 && cleaned.all { it in '0'..'9' || it in 'a'..'f' } -> cleaned
            else -> namedColors[cleaned]
        } ?: return null

        val r = rgbHex.substring(0, 2).uppercase()
        val g = rgbHex.substring(2, 4).uppercase()
        val b = rgbHex.substring(4, 6).uppercase()
        return "$b$g$r"
    }

    private fun decodeHtmlEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)

        out = numericEntityRegex.replace(out) { match ->
            val token = match.groupValues[1]
            val code = if (token.startsWith("x", ignoreCase = true)) {
                token.substring(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (code != null && code in 1..0xFFFF) code.toChar().toString() else ""
        }
        return out
    }

    private data class RawCue(
        val startMs: Long,
        val className: String,
        val assText: String
    )
}
