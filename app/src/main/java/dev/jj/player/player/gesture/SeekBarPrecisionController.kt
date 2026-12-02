package dev.jj.player.player.gesture

private const val PRECISION_HYSTERESIS_DP = 12f

internal fun seekDeltaMs(
    deltaPx: Float,
    barWidthPx: Float,
    durationMs: Long,
    precision: PrecisionLevel
): Long = (deltaPx / barWidthPx * durationMs * precision.multiplier).toLong()

data class SeekBarDragUpdate(
    val targetMs: Long,
    val precision: PrecisionLevel,
    val precisionChanged: Boolean
)

/**
 * Handles seek-bar dragging with upward vertical-offset precision control:
 * - Default (normal): 1.0x
 * - Drag up >= l1OffsetDp (64dp): 0.5x ("1/2배속")
 * - Drag up >= l2OffsetDp (124dp): 0.25x ("1/4배속")
 * Each level stays active until the drag moves below its entry threshold minus the hysteresis.
 * Re-anchoring on precision changes prevents jumps in the target position.
 */
class SeekBarPrecisionController(
    private val l1OffsetDp: Float = 64f,
    private val l2OffsetDp: Float = 124f
) {
    private var barWidthPx = 1f
    private var density = 1f
    private var durationMs = 0L
    private var downY = 0f
    private var anchorX = 0f
    private var anchorTimeMs = 0L

    var currentTargetMs: Long = 0L
        private set

    var currentPrecision: PrecisionLevel = PrecisionLevel.NORMAL
        private set

    fun onDown(
        x: Float,
        y: Float,
        barWidthPx: Float,
        density: Float,
        durationMs: Long
    ): Long {
        this.barWidthPx = barWidthPx.coerceAtLeast(1f)
        this.density = density.coerceAtLeast(0.5f)
        this.durationMs = durationMs.coerceAtLeast(0L)
        this.downY = y
        this.anchorX = x
        val ratio = (x / this.barWidthPx).coerceIn(0f, 1f)
        val initial = (ratio * this.durationMs).toLong().coerceIn(0L, this.durationMs)
        this.anchorTimeMs = initial
        this.currentTargetMs = initial
        this.currentPrecision = PrecisionLevel.NORMAL
        return initial
    }

    fun onMove(x: Float, y: Float): SeekBarDragUpdate {
        val nextPrecision = resolvePrecision(y)
        val changed = nextPrecision != currentPrecision
        if (changed) {
            // Re-anchor at boundary so the target position never jumps discontinuously.
            anchorTimeMs = currentTargetMs
            anchorX = x
            currentPrecision = nextPrecision
        }
        val deltaMs = seekDeltaMs(x - anchorX, barWidthPx, durationMs, currentPrecision)
        val nextTarget = (anchorTimeMs + deltaMs).coerceIn(0L, durationMs)
        currentTargetMs = nextTarget
        return SeekBarDragUpdate(
            targetMs = nextTarget,
            precision = currentPrecision,
            precisionChanged = changed
        )
    }

    private fun resolvePrecision(y: Float): PrecisionLevel {
        val upOffsetDp = (downY - y) / density
        val fineThresholdDp = if (currentPrecision == PrecisionLevel.NORMAL) {
            l1OffsetDp
        } else {
            l1OffsetDp - PRECISION_HYSTERESIS_DP
        }
        val ultraFineThresholdDp = if (currentPrecision == PrecisionLevel.ULTRA_FINE) {
            l2OffsetDp - PRECISION_HYSTERESIS_DP
        } else {
            l2OffsetDp
        }
        return when {
            upOffsetDp >= ultraFineThresholdDp -> PrecisionLevel.ULTRA_FINE
            upOffsetDp >= fineThresholdDp -> PrecisionLevel.FINE
            else -> PrecisionLevel.NORMAL
        }
    }
}
