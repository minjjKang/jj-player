package dev.jj.player.player.gesture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SeekScrubber(
    private val scope: CoroutineScope,
    private val localFastIntervalMs: Long = 120L,
    private val networkFastIntervalMs: Long = 400L,
    private val localExactIntervalMs: Long = 250L,
    private val getVolumePercent: () -> Int,
    private val setVolumePercent: (Int) -> Unit,
    private val performSeek: (targetMs: Long, fast: Boolean) -> Unit,
    private val isPlaying: () -> Boolean = { false },
    private val pausePlayback: () -> Unit = {},
    private val resumePlayback: () -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private data class SeekRequest(val targetMs: Long, val fast: Boolean)

    private var active = false
    private var isLocalMedia = true
    private var keyframesOnly = false
    private var pausedForPrecision = false
    private var savedVolumePercent = 100
    private var lastPreviewSentAtMs = 0L
    private var lastPreview: SeekRequest? = null
    private var pendingPreview: Job? = null

    fun onStart(isLocalMedia: Boolean, keyframesOnly: Boolean = false) {
        onCancel()
        active = true
        this.isLocalMedia = isLocalMedia
        this.keyframesOnly = keyframesOnly
        savedVolumePercent = getVolumePercent()
        if (savedVolumePercent > 0) setVolumePercent(0)
    }

    fun onUpdate(targetMs: Long, precision: PrecisionLevel = PrecisionLevel.NORMAL) {
        if (!active) return
        val useExact = !keyframesOnly && isLocalMedia && precision != PrecisionLevel.NORMAL
        val request = SeekRequest(targetMs, fast = !useExact)
        cancelPendingPreview()
        if (request == lastPreview) return

        val interval = when {
            !isLocalMedia -> networkFastIntervalMs
            keyframesOnly -> maxOf(localFastIntervalMs, localExactIntervalMs)
            useExact -> localExactIntervalMs
            else -> localFastIntervalMs
        }
        val waitMs = if (lastPreview == null) 0L else interval - (nowMs() - lastPreviewSentAtMs)
        if (waitMs <= 0L) {
            sendPreview(request)
        } else {
            pendingPreview = scope.launch {
                delay(waitMs)
                pendingPreview = null
                sendPreview(request)
            }
        }
    }

    private fun sendPreview(request: SeekRequest) {
        if (!request.fast && !pausedForPrecision && isPlaying()) {
            pausePlayback()
            pausedForPrecision = true
        }
        lastPreviewSentAtMs = nowMs()
        lastPreview = request
        performSeek(request.targetMs, request.fast)
    }

    fun onCommit(finalTargetMs: Long, precision: PrecisionLevel = PrecisionLevel.NORMAL) {
        if (!active) return
        try {
            if (lastPreview == null) {
                val fast = keyframesOnly && isLocalMedia && precision == PrecisionLevel.NORMAL
                performSeek(finalTargetMs, fast)
            } else if (precision != PrecisionLevel.NORMAL && lastPreview != SeekRequest(finalTargetMs, fast = false)) {
                // The precision modes promise the selected timestamp, even after a fast preview.
                performSeek(finalTargetMs, false)
            }
        } finally {
            onCancel()
        }
    }

    fun onRevert(startPositionMs: Long) {
        if (!active) return
        try {
            if (lastPreview != null) performSeek(startPositionMs, false)
        } finally {
            onCancel()
        }
    }

    fun onCancel() {
        if (!active) return
        active = false
        cancelPendingPreview()
        lastPreview = null
        setVolumePercent(savedVolumePercent)
        if (pausedForPrecision) {
            pausedForPrecision = false
            resumePlayback()
        }
    }

    private fun cancelPendingPreview() {
        pendingPreview?.cancel()
        pendingPreview = null
    }
}
