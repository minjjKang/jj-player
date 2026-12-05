package dev.jj.player.player.engine

enum class VideoOutputMode(val label: String) {
    AUTO("자동"),
    OPENGL("OpenGL ES2"),
    ANDROID_DISPLAY("Android Display");

    companion object {
        fun fromNameOrDefault(name: String?): VideoOutputMode {
            return entries.firstOrNull { it.name == name } ?: AUTO
        }
    }
}

const val DEFAULT_NETWORK_CACHING_MS = 1_500

data class VlcEngineConfig(
    val networkCachingMs: Int = DEFAULT_NETWORK_CACHING_MS,
    val audioLanguage: String = "",
    val subtitleLanguage: String = "",
    val timeStretch: Boolean = true,
    val verboseLogs: Boolean = false,
    val keystorePath: String? = null,
    val deblockingLevel: Int = 0,
    val frameSkip: Boolean = false,
    val dav1dThreads: Int = 0,
    val videoOutputMode: VideoOutputMode = VideoOutputMode.AUTO,
    val subtitleEncoding: String = "MS949",
    val subtitleRelFontSize: Int = 16,
    val subtitleColor: Int = 0xffffff,
    val subtitleFontDirectory: String? = null,
    val subtitleBold: Boolean = false,
    val subtitleOutlineThickness: Int = 4,
    val subtitleBackgroundOpacity: Int = 0,
    val userAgent: String = "",
    val extraOptions: String = ""
)

object VlcOptionsBuilder {
    val trackLanguages = listOf("ko", "en", "ja", "zh", "fr", "de", "es")

    fun build(config: VlcEngineConfig = VlcEngineConfig()): ArrayList<String> {
        val options = arrayListOf<String>()
        if (config.audioLanguage in trackLanguages) options.add("--audio-language=${config.audioLanguage},any")
        if (config.subtitleLanguage in trackLanguages) options.add("--sub-language=${config.subtitleLanguage}")
        options.add(if (config.timeStretch) "--audio-time-stretch" else "--no-audio-time-stretch")
        options.add("--audio-resampler")
        options.add("soxr")

        options.add("--avcodec-skiploopfilter")
        options.add(config.deblockingLevel.coerceIn(0, 4).toString())
        options.add("--avcodec-skip-frame")
        options.add(if (config.frameSkip) "2" else "0")
        options.add("--avcodec-skip-idct")
        options.add(if (config.frameSkip) "2" else "0")

        if (config.dav1dThreads in 1..16) {
            options.add("--dav1d-thread-frames=${config.dav1dThreads}")
        }

        when (config.videoOutputMode) {
            VideoOutputMode.AUTO -> Unit
            VideoOutputMode.OPENGL -> options.add("--vout=gles2,none")
            VideoOutputMode.ANDROID_DISPLAY -> options.add("--vout=android_display,none")
        }

        if (config.subtitleEncoding.isNotBlank()) {
            options.add("--subsdec-encoding")
            options.add(config.subtitleEncoding)
        }
        options.add("--freetype-rel-fontsize=${config.subtitleRelFontSize.coerceIn(10, 32)}")
        options.add("--freetype-color=${config.subtitleColor}")
        config.subtitleFontDirectory?.let { options.add("--ssa-fontsdir=$it") }
        if (config.subtitleBold) {
            options.add("--freetype-bold")
        }
        options.add("--freetype-outline-thickness=${config.subtitleOutlineThickness.coerceIn(0, 8)}")
        options.add("--freetype-background-opacity=${config.subtitleBackgroundOpacity.coerceIn(0, 255)}")

        if (config.networkCachingMs > 0) {
            options.add("--network-caching=${config.networkCachingMs}")
        }
        options.add("--http-reconnect")
        if (config.userAgent.isNotBlank()) {
            options.add("--http-user-agent=${config.userAgent.trim()}")
        }

        options.add("--no-sub-autodetect-file")
        options.add("--keystore")
        options.add("file_crypt,none")
        if (!config.keystorePath.isNullOrBlank()) {
            options.add("--keystore-file")
            options.add(config.keystorePath)
        }
        options.add(if (config.verboseLogs) "-vv" else "-v")

        if (config.extraOptions.isNotBlank()) {
            config.extraOptions
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .forEach { options.add(it) }
        }
        return options
    }
}
