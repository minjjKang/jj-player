package dev.jj.player.subtitle.ass

internal class AssOverrides(
    private val dialogueStyle: AssStyle,
    private val wrapStyle: Int,
    private val findStyle: (String) -> AssStyle?
) {
    private var resetStyle = dialogueStyle
    private var style = dialogueStyle
    private var drawing = false
    private var explicitAlignment: Int? = null
    val alignment: Int get() = explicitAlignment ?: dialogueStyle.alignment
    var position: AssPosition? = null
        private set

    fun parse(text: String): List<AssRun> {
        val buffer = StringBuilder()
        val runs = mutableListOf<AssRun>()
        fun flush() {
            if (buffer.isEmpty()) return
            val last = runs.lastOrNull()
            if (last?.style == style) {
                runs[runs.lastIndex] = last.copy(text = last.text + buffer)
            } else {
                runs += AssRun(buffer.toString(), style)
            }
            buffer.clear()
        }

        var index = 0
        while (index < text.length) {
            val char = text[index++]
            if (char == '\\' && index < text.length) {
                val escaped = when (text[index]) {
                    'N' -> '\n'
                    'n' -> if (wrapStyle == 2) '\n' else ' '
                    'h' -> '\u00a0'
                    '{', '}' -> text[index]
                    else -> null
                }
                if (escaped != null) {
                    if (!drawing) buffer.append(escaped)
                    index++
                    continue
                }
            }
            if (char == '{') {
                val end = text.indexOf('}', index)
                if (end >= 0) {
                    flush()
                    applyBlock(text.substring(index, end))
                    index = end + 1
                    continue
                }
            }
            if (!drawing) buffer.append(char)
        }
        flush()
        return runs
    }

    private fun applyBlock(block: String) {
        var start = block.indexOf('\\')
        while (start >= 0 && start < block.length) {
            var end = start + 1
            var depth = 0
            while (end < block.length) {
                when (block[end]) {
                    '(' -> depth++
                    ')' -> if (depth > 0) depth--
                    '\\' -> if (depth == 0) break
                }
                end++
            }
            applyTag(block.substring(start + 1, end).trim())
            start = end
        }
    }

    private fun applyTag(tag: String) {
        val name = tags.firstOrNull { candidate ->
            if (!tag.startsWith(candidate)) return@firstOrNull false
            val next = tag.getOrNull(candidate.length)
            candidate == "fn" || candidate == "r" || next == null || !next.isLetter()
        } ?: return
        val value = tag.drop(name.length).trim()
        val number = value.number()
        fun numeric(default: Float, minimum: Float = 0f) =
            if (value.isEmpty()) default else number?.coerceAtLeast(minimum)
        fun signed(default: Float) = if (value.isEmpty()) default else number
        fun flag(default: Boolean) = if (value.isEmpty()) default else number?.let { it != 0f }
        fun color(current: Int, default: Int): Int {
            val bits = assHex(value)?.toInt()
            val rgb = when {
                value.isEmpty() -> default
                bits != null -> ((bits and 0xff) shl 16) or (bits and 0xff00) or ((bits ushr 16) and 0xff)
                else -> return current
            }
            return (current and 0xff000000.toInt()) or (rgb and 0xffffff)
        }
        fun alpha(current: Int, default: Int): Int = when {
            value.isEmpty() -> (current and 0xffffff) or (default and 0xff000000.toInt())
            else -> assHex(value)?.let { withAlpha(current, (it and 0xff).toInt()) } ?: current
        }
        when (name) {
            "fn" -> style = style.copy(font = value.ifEmpty { resetStyle.font })
            "fs" -> {
                val size = when {
                    value.isEmpty() || number == 0f -> resetStyle.size
                    number == null -> style.size
                    value.startsWith('+') || value.startsWith('-') -> style.size * (1 + number / 10)
                    else -> number
                }
                style = style.copy(size = size.coerceIn(1f, 100_000f))
            }
            "b" -> {
                val weight = when (number?.toInt()) {
                    0 -> 400
                    1, -1 -> 700
                    in 100..900 -> number!!.toInt()
                    else -> if (value.isEmpty()) resetStyle.weight else style.weight
                }
                style = style.copy(weight = weight)
            }
            "i" -> flag(resetStyle.italic)?.let { style = style.copy(italic = it) }
            "u" -> flag(resetStyle.underline)?.let { style = style.copy(underline = it) }
            "s" -> flag(resetStyle.strikeout)?.let { style = style.copy(strikeout = it) }
            "c", "1c" -> style = style.copy(primary = color(style.primary, resetStyle.primary))
            "3c" -> style = style.copy(outlineColor = color(style.outlineColor, resetStyle.outlineColor))
            "4c" -> style = style.copy(shadowColor = color(style.shadowColor, resetStyle.shadowColor))
            "alpha" -> style = style.copy(
                primary = alpha(style.primary, resetStyle.primary),
                secondary = alpha(style.secondary, resetStyle.secondary),
                outlineColor = alpha(style.outlineColor, resetStyle.outlineColor),
                shadowColor = alpha(style.shadowColor, resetStyle.shadowColor)
            )
            "1a" -> style = style.copy(primary = alpha(style.primary, resetStyle.primary))
            "3a" -> style = style.copy(outlineColor = alpha(style.outlineColor, resetStyle.outlineColor))
            "4a" -> style = style.copy(shadowColor = alpha(style.shadowColor, resetStyle.shadowColor))
            "bord" -> numeric(resetStyle.outlineX)?.let { style = style.copy(outlineX = it, outlineY = it) }
            "xbord" -> numeric(resetStyle.outlineX)?.let { style = style.copy(outlineX = it) }
            "ybord" -> numeric(resetStyle.outlineY)?.let { style = style.copy(outlineY = it) }
            "shad" -> numeric(resetStyle.shadowX)?.let { style = style.copy(shadowX = it, shadowY = it) }
            "xshad" -> signed(resetStyle.shadowX)?.let { style = style.copy(shadowX = it) }
            "yshad" -> signed(resetStyle.shadowY)?.let { style = style.copy(shadowY = it) }
            "fscx" -> numeric(resetStyle.scaleX * 100)?.let { style = style.copy(scaleX = it / 100) }
            "fscy" -> numeric(resetStyle.scaleY * 100)?.let { style = style.copy(scaleY = it / 100) }
            "fsp" -> signed(resetStyle.spacing)?.let { style = style.copy(spacing = it) }
            "frz", "fr" -> signed(resetStyle.angle)?.let { style = style.copy(angle = it) }
            "an" -> if (explicitAlignment == null && number != null && number.toInt() in 1..9) {
                explicitAlignment = number.toInt()
            }
            "a" -> if (explicitAlignment == null && number != null) explicitAlignment = legacyAlignment(number.toInt())
            "pos", "move" -> if (position == null) position = parsePosition(name, value)
            "r" -> {
                resetStyle = findStyle(value) ?: dialogueStyle
                style = resetStyle
            }
            "p" -> if (number != null) drawing = number >= 1f
        }
    }

    private fun parsePosition(name: String, value: String): AssPosition? {
        if (!value.startsWith('(') || !value.endsWith(')')) return null
        val args = value.substring(1, value.length - 1).split(',').map { it.number() ?: return null }
        return when {
            name == "pos" && args.size == 2 -> AssPosition(args[0], args[1])
            name == "move" && (args.size == 4 || args.size == 6) -> AssPosition(
                args[0], args[1], args[2], args[3],
                args.getOrNull(4)?.toLong() ?: 0L, args.getOrNull(5)?.toLong()
            )
            else -> null
        }
    }

    companion object {
        private val tags = listOf(
            "alpha", "xbord", "ybord", "xshad", "yshad", "fscx", "fscy", "bord", "shad",
            "move", "pos", "fsp", "frz", "fn", "fs", "fr", "an", "1c", "3c", "4c",
            "1a", "3a", "4a", "a", "b", "c", "i", "u", "s", "r", "p"
        )
    }
}
