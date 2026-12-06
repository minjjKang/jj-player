package dev.jj.player.subtitle

// Only convert conventional SubRip when a custom font needs the ASS renderer.
// Unrecognized layouts remain in their original format for libVLC to interpret.
internal object SrtCues {
    private val timing = Regex("""(\d{1,4}):([0-5]\d):([0-5]\d)[,.](\d{3})\s+-->\s+(\d{1,4}):([0-5]\d):([0-5]\d)[,.](\d{3})""")

    fun parse(text: String): List<SamiCue>? {
        val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
        val cues = mutableListOf<SamiCue>()
        for (block in normalized.split(Regex("""\n[ \t]*\n+"""))) {
            val lines = block.lines()
            val i = if (lines.first().trim().toIntOrNull() != null) 1 else 0
            if (i + 1 >= lines.size) return null
            val match = timing.matchEntire(lines[i].trim()) ?: return null
            fun timestamp(start: Int): Long {
                val fields = match.groupValues
                return fields[start].toLong() * 3_600_000 + fields[start + 1].toLong() * 60_000 +
                    fields[start + 2].toLong() * 1000 + fields[start + 3].toLong()
            }
            val body = SamiParser.convertHtmlToAss(lines.drop(i + 1).joinToString("<br>"))
            cues += SamiCue(timestamp(1), timestamp(5), "", body)
        }
        return cues
    }
}
