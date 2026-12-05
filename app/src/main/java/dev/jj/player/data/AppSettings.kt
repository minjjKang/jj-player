package dev.jj.player.data

import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DEFAULT_NETWORK_CACHING_MS
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.OrientationMode
import dev.jj.player.player.engine.VideoOutputMode
import dev.jj.player.player.engine.VlcEngineConfig
import dev.jj.player.player.gesture.GestureConfig
import dev.jj.player.player.gesture.SwipeSeekRatio
import kotlinx.serialization.Serializable

@Serializable
enum class ResumeMode(val label: String) {
    ASK("묻기"),
    ALWAYS("항상 이어서 보기"),
    NEVER("처음부터")
}

@Serializable
enum class EndBehavior(val label: String) {
    CLOSE("닫기"),
    NEXT("다음 파일 재생"),
    REPEAT_ONE("현재 영상 반복")
}

@Serializable
enum class AppThemeMode(val label: String) {
    DARK("어두운 테마"),
    LIGHT("밝은 테마"),
    SYSTEM("시스템 설정")
}

@Serializable
data class AppSettings(
    // Decoder
    val defaultDecoderMode: String = DecoderMode.AUTO.name,
    val rememberPerFileState: Boolean = true,
    val autoSwFallback: Boolean = true,
    val deblockingLevel: Int = 0, // 0..4
    val frameSkip: Boolean = false,
    val dav1dThreads: Int = 0,
    val videoOutputMode: String = VideoOutputMode.AUTO.name,

    val audioLanguage: String = "",
    val subtitleLanguage: String = "",

    // Audio
    val enableVolumeBoost: Boolean = true,
    val maxBoostPercent: Int = 200, // 100..200
    val audioTimeStretch: Boolean = true,

    // Gesture
    val enableSwipeSeek: Boolean = true,
    val swipeSeekRatio: SwipeSeekRatio = SwipeSeekRatio.ONE_TO_ONE,
    val fastScrubPlayback: Boolean = false,
    val enableBrightnessGesture: Boolean = true,
    val enableVolumeGesture: Boolean = true,
    val enableDoubleTapGesture: Boolean = true,
    val enableLongPressSpeed: Boolean = true,
    val enablePinchZoom: Boolean = true,
    val enableHaptics: Boolean = true,
    val asymmetricSeekPrecision: Boolean = false,
    val doubleTapSeekSeconds: Int = 10, // 5..60
    val longPressSpeed: Float = 2.0f, // 1.25..3.0

    // Subtitle
    val autoLoadSubtitles: Boolean = true,
    val fallbackEncoding: String = "MS949",
    val preferredSmiClass: String = "KRCC",
    val subtitleRelFontSize: Int = 16, // 10..32 (smaller = larger in VLC freetype-rel-fontsize)
    val subtitleColor: Int = 0xffffff,
    val subtitleFontKey: String = "",
    val subtitleFontFamily: String = "",
    val subtitleBold: Boolean = false,
    val subtitleOutlineThickness: Int = 4, // 0..8
    val subtitleBackgroundOpacity: Int = 0, // 0..255

    // Playback
    val resumeMode: ResumeMode = ResumeMode.ASK,
    val endBehavior: EndBehavior = EndBehavior.CLOSE,
    val backgroundPlayback: Boolean = false,
    val autoEnterPip: Boolean = false,
    val pipPromptAnswered: Boolean = false,
    val defaultAspectMode: String = AspectMode.FIT.name,
    val defaultOrientationMode: String = OrientationMode.SENSOR.name,
    val overlayAutoHideSeconds: Int = 3, // 1..10
    val keepScreenOn: Boolean = true,
    val useCutoutArea: Boolean = true,

    // Network & Advanced
    val networkCachingMs: Int = DEFAULT_NETWORK_CACHING_MS, // 200..10000
    val userAgent: String = "",
    val extraLibVlcOptions: String = "",
    val verboseLogs: Boolean = false,

    // Appearance
    val appTheme: AppThemeMode = AppThemeMode.DARK
) {
    fun sanitized(): AppSettings = copy(
        defaultDecoderMode = DecoderMode.fromNameOrDefault(defaultDecoderMode).name,
        deblockingLevel = deblockingLevel.coerceIn(0, 4),
        dav1dThreads = dav1dThreads.takeIf { it in 0..16 } ?: 0,
        videoOutputMode = VideoOutputMode.fromNameOrDefault(videoOutputMode).name,
        maxBoostPercent = maxBoostPercent.coerceIn(100, 200),
        doubleTapSeekSeconds = doubleTapSeekSeconds.coerceIn(5, 60),
        longPressSpeed = longPressSpeed.coerceIn(1.25f, 3.0f),
        fallbackEncoding = fallbackEncoding.ifBlank { "MS949" },
        preferredSmiClass = preferredSmiClass.ifBlank { "KRCC" },
        subtitleColor = subtitleColor.takeIf { it in 0..0xffffff } ?: 0xffffff,
        subtitleRelFontSize = subtitleRelFontSize.coerceIn(10, 32),
        subtitleOutlineThickness = subtitleOutlineThickness.coerceIn(0, 8),
        subtitleBackgroundOpacity = subtitleBackgroundOpacity.coerceIn(0, 255),
        defaultAspectMode = AspectMode.fromNameOrDefault(defaultAspectMode).name,
        defaultOrientationMode = OrientationMode.entries
            .firstOrNull { it.name == defaultOrientationMode }?.name
            ?: OrientationMode.SENSOR.name,
        overlayAutoHideSeconds = overlayAutoHideSeconds.coerceIn(1, 10),
        networkCachingMs = networkCachingMs.coerceIn(200, 10_000)
    )

    fun toGestureConfig(): GestureConfig {
        val clean = sanitized()
        return GestureConfig(
            enableSwipeSeek = clean.enableSwipeSeek,
            swipeSeekRatio = clean.swipeSeekRatio,
            enableBrightness = clean.enableBrightnessGesture,
            enableVolume = clean.enableVolumeGesture,
            enableDoubleTap = clean.enableDoubleTapGesture,
            enableLongPressSpeed = clean.enableLongPressSpeed,
            enablePinchZoom = clean.enablePinchZoom,
            enableHaptics = clean.enableHaptics,
            enableVolumeBoost = clean.enableVolumeBoost,
            maxBoostLevel = clean.maxBoostPercent / 100f,
            asymmetricPrecision = clean.asymmetricSeekPrecision,
            doubleTapSeekMs = clean.doubleTapSeekSeconds * 1000L,
            longPressSpeed = clean.longPressSpeed
        )
    }

    fun toVlcEngineConfig(keystorePath: String?, filesDir: java.io.File): VlcEngineConfig {
        val clean = sanitized()
        return VlcEngineConfig(
            networkCachingMs = clean.networkCachingMs,
            audioLanguage = clean.audioLanguage,
            subtitleLanguage = clean.subtitleLanguage,
            timeStretch = clean.audioTimeStretch,
            verboseLogs = clean.verboseLogs,
            keystorePath = keystorePath,
            deblockingLevel = clean.deblockingLevel,
            frameSkip = clean.frameSkip,
            dav1dThreads = clean.dav1dThreads,
            videoOutputMode = VideoOutputMode.fromNameOrDefault(clean.videoOutputMode),
            subtitleColor = clean.subtitleColor,
            subtitleFontDirectory = dev.jj.player.subtitle.SubtitleFont.file(filesDir, clean.subtitleFontKey)?.parent,
            subtitleEncoding = clean.fallbackEncoding,
            subtitleRelFontSize = clean.subtitleRelFontSize,
            subtitleBold = clean.subtitleBold,
            subtitleOutlineThickness = clean.subtitleOutlineThickness,
            subtitleBackgroundOpacity = clean.subtitleBackgroundOpacity,
            userAgent = clean.userAgent,
            extraOptions = clean.extraLibVlcOptions
        )
    }
}
