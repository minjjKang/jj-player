package dev.jj.player.player.gesture

class SeekScrubber(
    private val localFastIntervalMs: Long = 120L,
    private val networkFastIntervalMs: Long = 400L,
    private val localExactIntervalMs: Long = 250L,
    private val getVolumePercent: () -> Int,
    private val setVolumePercent: (Int) -> Unit,
    private val performSeek: (targetMs: Long, fast: Boolean) -> Unit,
    private val isPlaying: () -> Boolean = { false },
    private val pausePlayback: () -> Unit = {},
    private val resumePlayback: () -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val commitSeek: (targetMs: Long, fast: Boolean) -> Unit = performSeek
) {
    private var active = false
    private var previewEnabled = false
    private var isLocalMedia = true
    private var keyframesOnly = false
    private var pausedForPrecision = false
    private var savedVolumePercent = 100
    private var lastPreviewSentAtMs = 0L
    private var lastSentTargetMs = -1L

    fun onStart(previewEnabled: Boolean, isLocalMedia: Boolean, keyframesOnly: Boolean = false) {
        onCancel()
        active = true
        this.previewEnabled = previewEnabled
        this.isLocalMedia = isLocalMedia
        this.keyframesOnly = keyframesOnly
        pausedForPrecision = false
        lastPreviewSentAtMs = 0L
        lastSentTargetMs = -1L
        if (previewEnabled) {
            savedVolumePercent = getVolumePercent()
            if (savedVolumePercent > 0) {
                setVolumePercent(0)
            }
        }
    }

    fun onUpdate(targetMs: Long, precision: PrecisionLevel = PrecisionLevel.NORMAL) {
        if (!active || !previewEnabled) return
        val useExact = !keyframesOnly && isLocalMedia &&
            (precision == PrecisionLevel.FINE || precision == PrecisionLevel.ULTRA_FINE)
        val interval = when {
            !isLocalMedia -> networkFastIntervalMs
            keyframesOnly -> maxOf(localFastIntervalMs, localExactIntervalMs)
            useExact -> localExactIntervalMs
            else -> localFastIntervalMs
        }
        val now = nowMs()
        if (now - lastPreviewSentAtMs < interval) return
        if (targetMs == lastSentTargetMs) return
        if (useExact && !pausedForPrecision && isPlaying()) {
            pausePlayback()
            pausedForPrecision = true
        }
        lastPreviewSentAtMs = now
        lastSentTargetMs = targetMs
        performSeek(targetMs, !useExact)
    }

    fun onCommit(finalTargetMs: Long, fast: Boolean = false) {
        if (!active) return
        try {
            commitSeek(finalTargetMs, fast)
        } finally {
            onCancel()
        }
    }

    fun onCancel() {
        if (!active) return
        active = false
        if (previewEnabled) {
            setVolumePercent(savedVolumePercent)
        }
        if (pausedForPrecision) {
            resumePlayback()
        }
    }
}
