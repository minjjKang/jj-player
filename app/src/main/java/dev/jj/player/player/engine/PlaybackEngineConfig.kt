package dev.jj.player.player.engine

data class PlaybackEngineConfig(
    val autoSwFallback: Boolean = true,
    val audioLanguage: String = "",
    val subtitleLanguage: String = "",
    val subtitleRelFontSize: Int = 16,
    val subtitleColor: Int = 0xffffff,
    val subtitleFontDirectory: String? = null,
    val subtitleBold: Boolean = false,
    val subtitleOutlineThickness: Int = 4,
    val subtitleBackgroundOpacity: Int = 0,
    val userAgent: String = "",
)
