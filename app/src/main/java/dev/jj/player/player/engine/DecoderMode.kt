package dev.jj.player.player.engine

import org.videolan.libvlc.interfaces.IMedia

/**
 * MX Player-style decoder selection mapped to libVLC Media options.
 */
enum class DecoderMode(val label: String) {
    AUTO("자동"),
    HW_PLUS("HW+"),
    HW_DECODE_ONLY("HW"),
    SW("SW");

    fun next(): DecoderMode = when (this) {
        AUTO -> HW_PLUS
        HW_PLUS -> HW_DECODE_ONLY
        HW_DECODE_ONLY -> SW
        SW -> AUTO
    }

    fun applyTo(media: IMedia) {
        when (this) {
            AUTO -> {
                media.setHWDecoderEnabled(true, true)
            }
            HW_PLUS -> {
                media.setHWDecoderEnabled(true, true)
            }
            HW_DECODE_ONLY -> {
                media.setHWDecoderEnabled(true, true)
                media.addOption(":no-mediacodec-dr")
                media.addOption(":no-omxil-dr")
            }
            SW -> {
                media.setHWDecoderEnabled(false, false)
            }
        }
    }

    companion object {
        fun fromMxDecodeMode(code: Int): DecoderMode? = when (code) {
            1 -> HW_DECODE_ONLY
            2 -> SW
            4 -> HW_PLUS
            else -> null
        }

        fun fromNameOrDefault(name: String?): DecoderMode {
            return entries.firstOrNull { it.name == name } ?: AUTO
        }
    }
}
