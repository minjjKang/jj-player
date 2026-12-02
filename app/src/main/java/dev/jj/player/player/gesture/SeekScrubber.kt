package dev.jj.player.player.gesture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SeekScrubber(
    private val scope: CoroutineScope,
    private val localPreviewIntervalMs: Long = 150L,
    private val networkPreviewIntervalMs: Long = 400L,
    private val getVolumePercent: () -> Int,
    private val setVolumePercent: (Int) -> Unit,
    private val seekExactly: (Long) -> Unit,
    private val isPlaying: () -> Boolean,
    private val pausePlayback: () -> Unit,
    private val resumePlayback: () -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private var active = false
    private var previewIntervalMs = localPreviewIntervalMs
    private var resumeAfterPreview = false
    private var savedVolumePercent = 100
    private var lastPreviewSentAtMs = 0L
    private var lastPreviewMs: Long? = null
    private var previewStarted = false
    private var pendingPreview: Job? = null

    fun onStart(isLocalMedia: Boolean) {
        onCancel()
        active = true
        previewIntervalMs = if (isLocalMedia) localPreviewIntervalMs else networkPreviewIntervalMs
        savedVolumePercent = getVolumePercent()
    }

    fun onUpdate(targetMs: Long) {
        if (!active) return
        cancelPendingPreview()
        if (targetMs == lastPreviewMs) return

        if (!previewStarted) {
            previewStarted = true
            if (savedVolumePercent > 0) setVolumePercent(0)
            resumeAfterPreview = isPlaying()
            if (resumeAfterPreview) pausePlayback()
        }
        val waitMs = waitForPreview()
        if (waitMs <= 0L) {
            showPreview(targetMs)
        } else {
            pendingPreview = scope.launch {
                var remainingMs = waitMs
                while (remainingMs > 0L) {
                    delay(remainingMs)
                    remainingMs = waitForPreview()
                }
                pendingPreview = null
                showPreview(targetMs)
            }
        }
    }

    private fun waitForPreview(): Long {
        if (lastPreviewMs == null) {
            return if (resumeAfterPreview && isPlaying()) 20L else 0L
        }
        return previewIntervalMs - (nowMs() - lastPreviewSentAtMs)
    }

    private fun showPreview(targetMs: Long) {
        lastPreviewSentAtMs = nowMs()
        lastPreviewMs = targetMs
        seekExactly(targetMs)
    }

    fun onCommit(finalTargetMs: Long) {
        if (!active) return
        try {
            if (!previewStarted) {
                seekExactly(finalTargetMs)
            }
        } finally {
            onCancel()
        }
    }

    fun onRevert(startPositionMs: Long) {
        if (!active) return
        try {
            if (lastPreviewMs != null) seekExactly(startPositionMs)
        } finally {
            onCancel()
        }
    }

    fun onCancel() {
        if (!active) return
        active = false
        cancelPendingPreview()
        if (previewStarted && savedVolumePercent > 0) setVolumePercent(savedVolumePercent)
        previewStarted = false
        lastPreviewMs = null
        if (resumeAfterPreview) {
            resumeAfterPreview = false
            resumePlayback()
        }
    }

    private fun cancelPendingPreview() {
        pendingPreview?.cancel()
        pendingPreview = null
    }
}
