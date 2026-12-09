package dev.jj.player.player.engine

internal object SeekDecoderPolicy {
    const val BURST_RATE = 1024f
    const val SOFTWARE_LATE_DROP_THRESHOLD_US = -120_000L
    const val SOFTWARE_FAST_PLAYBACK_DROP_THRESHOLD_US = -450_000L

    fun measuredBurst(measured: Float?): Float =
        measured?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(BURST_RATE) ?: 0f

    fun steadyRate(media3Rate: Float, unset: Float, frameRate: Float, speed: Float): Float =
        if (media3Rate == unset) (frameRate.takeIf { it > 0f } ?: 30f) * speed else media3Rate

    fun hardwareRate(media3Rate: Float, unset: Float, frameRate: Float, speed: Float): Float {
        val estimate = if (frameRate <= 0f && speed > 1f) 60f else frameRate
        return steadyRate(media3Rate, unset, estimate, speed)
    }

    fun boostedRate(steady: Float, ceiling: Float, burst: Boolean): Float =
        maxOf(steady, ceiling, if (burst) BURST_RATE else 0f)

    /** Software decoders already spent CPU decoding the output buffer; dropping it early turns ~55fps into ~9fps. */
    fun shouldDropSoftwareOutput(earlyUs: Long, isLastBuffer: Boolean, playbackSpeed: Float = 1f): Boolean {
        val thresholdUs = if (playbackSpeed > 1.05f) {
            SOFTWARE_FAST_PLAYBACK_DROP_THRESHOLD_US
        } else {
            SOFTWARE_LATE_DROP_THRESHOLD_US
        }
        return !isLastBuffer && earlyUs < thresholdUs
    }
}

/** Protect only the beginning of the new presentation timeline. Preroll is still disposable. */
internal class SeekJoinFrames {
    private var targetUs = 0L
    private var endUs = 0L
    private var remaining = 0

    fun reset(positionUs: Long, fps: Float) {
        targetUs = positionUs
        endUs = positionUs + (4_000_000 / (fps.takeIf { it > 0f } ?: 30f)).toLong().coerceAtMost(250_000)
        remaining = 4
    }

    fun protectInput(ptsUs: Long) = remaining > 0 && ptsUs in targetUs..endUs
    fun protectOutput(earlyUs: Long) = remaining > 0 && earlyUs >= -200_000L

    fun rendered() {
        if (remaining > 0) remaining--
    }
}
