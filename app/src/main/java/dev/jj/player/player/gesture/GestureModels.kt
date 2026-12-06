package dev.jj.player.player.gesture

enum class PrecisionLevel(val label: String, val multiplier: Float, val stepIndex: Int) {
    NORMAL("×1", 1.0f, 1),
    FINE("1/2배속", 0.5f, 2),
    ULTRA_FINE("1/4배속", 0.25f, 3)
}

enum class DoubleTapZone {
    LEFT,
    CENTER,
    RIGHT
}

enum class HapticCue {
    STEP,
    BOUNDARY
}

sealed interface GestureHudState {
    data class Seek(val startPositionMs: Long, val targetMs: Long) : GestureHudState

    data class Brightness(
        val level: Float // -1f = auto, 0f..1f = manual
    ) : GestureHudState

    data class Volume(
        val level: Float // 0f..2f
    ) : GestureHudState

    data class DoubleTapSeek(
        val zone: DoubleTapZone,
        val accumulatedDeltaMs: Long
    ) : GestureHudState

    data class LongPressSpeed(
        val rate: Float
    ) : GestureHudState

    data class Zoom(
        val scale: Float
    ) : GestureHudState
}

data class PlaybackSnapshot(
    val positionMs: Long,
    val durationMs: Long,
    val playbackRate: Float,
    val brightnessLevel: Float,
    val volumeLevel: Float,
    val zoomScale: Float,
    val panX: Float,
    val panY: Float
)

data class DoubleTapSeekResult(val positionMs: Long, val needsExactCommit: Boolean = false)

interface GestureCallback {
    fun onToggleOverlay()
    fun onRevertOverlayToggle()
    fun onTogglePlayPause()
    fun onLockedTap()
    fun onSeekStart()
    fun onSeekPreview(targetMs: Long, precision: PrecisionLevel): Long
    fun onSeekCommit(targetMs: Long)
    fun onSeekCancel(startPositionMs: Long)
    fun onDoubleTapSeek(targetMs: Long): Long
    fun onDoubleTapSeek(targetMs: Long, chaining: Boolean): DoubleTapSeekResult =
        DoubleTapSeekResult(onDoubleTapSeek(targetMs))
    fun onDoubleTapChainEnd(targetMs: Long) = Unit
    fun onVerticalGestureStart()
    fun onBrightnessChanged(level: Float)
    fun onVolumeChanged(level: Float)
    fun onRateOverrideStart(rate: Float)
    fun onRateOverrideEnd(restoreRate: Float)
    fun onZoomPanChanged(scale: Float, panX: Float, panY: Float)
    fun onHudChanged(hud: GestureHudState?)
    fun onHaptic(cue: HapticCue)
}
