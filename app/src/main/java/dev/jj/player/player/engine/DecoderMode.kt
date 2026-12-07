package dev.jj.player.player.engine

enum class DecoderMode(val label: String) {
    AUTO("자동"),
    HW_PLUS("HW+"),
    SW("SW");

    fun next(): DecoderMode = when (this) {
        AUTO -> HW_PLUS
        HW_PLUS -> SW
        SW -> AUTO
    }

    companion object {
        fun fromMxDecodeMode(code: Int): DecoderMode? = when (code) {
            1, 4 -> HW_PLUS
            2 -> SW
            else -> null
        }

        fun fromNameOrDefault(name: String?): DecoderMode {
            if (name == "HW_DECODE_ONLY") return HW_PLUS
            return entries.firstOrNull { it.name == name } ?: AUTO
        }
    }
}
