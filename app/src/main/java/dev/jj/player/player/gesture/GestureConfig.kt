package dev.jj.player.player.gesture

import kotlinx.serialization.Serializable

@Serializable
enum class SwipeSeekRatio(val numerator: Int, val denominator: Int) {
    ONE_TO_ONE(1, 1),
    TWO_TO_ONE(2, 1),
    FOUR_TO_ONE(4, 1),
    EIGHT_TO_ONE(8, 1),
    ONE_TO_TWO(1, 2),
    ONE_TO_FOUR(1, 4),
    ONE_TO_EIGHT(1, 8);

    val multiplier: Float
        get() = numerator.toFloat() / denominator
}

data class GestureConfig(
    val enableSwipeSeek: Boolean = true,
    val swipeSeekRatio: SwipeSeekRatio = SwipeSeekRatio.ONE_TO_ONE,
    val enableBrightness: Boolean = true,
    val enableVolume: Boolean = true,
    val enableDoubleTap: Boolean = true,
    val enableLongPressSpeed: Boolean = true,
    val enablePinchZoom: Boolean = true,
    val enableHaptics: Boolean = true,
    val enableVolumeBoost: Boolean = true,
    val maxBoostLevel: Float = 2.0f,
    val topDeadZoneDp: Float = 40f,
    val bottomDeadZoneDp: Float = 48f,
    val edgeDeadZoneDp: Float = 16f,
    val leftZoneEndRatio: Float = 0.45f,
    val rightZoneStartRatio: Float = 0.55f,
    val touchSlopDp: Float = 12f,
    val directionBias: Float = 1.5f,
    val l1OffsetDp: Float = 48f,
    val l2OffsetDp: Float = 112f,
    val asymmetricPrecision: Boolean = false,
    val verticalFullRangeRatio: Float = 0.40f,
    val doubleTapTimeoutMs: Long = 200L,
    val doubleTapAccumulateMs: Long = 600L,
    val doubleTapSeekMs: Long = 10_000L,
    val doubleTapLeftRatio: Float = 0.35f,
    val doubleTapRightRatio: Float = 0.65f,
    val longPressTimeoutMs: Long = 400L,
    val longPressSpeed: Float = 2.0f,
    val minZoom: Float = 1.0f,
    val maxZoom: Float = 4.0f
)
