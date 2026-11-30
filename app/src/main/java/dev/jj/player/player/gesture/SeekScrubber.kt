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
    private val commitSeek: (Long) -> Unit = { performSeek(it, false) }
) {
    private var active = false
    private var previewEnabled = false
    private var isLocalMedia = true
    private var pausedForPrecision = false
    private var savedVolumePercent = 100
    private var lastPreviewSentAtMs = 0L
    private var lastSentTargetMs = -1L

    fun onStart(previewEnabled: Boolean, isLocalMedia: Boolean) {
        onCancel()
        active = true
        this.previewEnabled = previewEnabled
        this.isLocalMedia = isLocalMedia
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
        val useExact = isLocalMedia && (precision == PrecisionLevel.FINE || precision == PrecisionLevel.ULTRA_FINE)
        if (useExact && !pausedForPrecision && isPlaying()) {
            pausePlayback()
            pausedForPrecision = true
        }
        val interval = if (useExact) {
            localExactIntervalMs
        } else if (isLocalMedia) {
            localFastIntervalMs
        } else {
            networkFastIntervalMs
        }
        val now = nowMs()
        if (now - lastPreviewSentAtMs < interval) return
        if (targetMs == lastSentTargetMs) return
        lastPreviewSentAtMs = now
        lastSentTargetMs = targetMs
        performSeek(targetMs, !useExact)
    }

    fun onCommit(finalTargetMs: Long) {
        if (!active) return
        try {
            commitSeek(finalTargetMs)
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
