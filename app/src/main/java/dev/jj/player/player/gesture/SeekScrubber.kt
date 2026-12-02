package dev.jj.player.player.gesture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SeekScrubber(
    private val scope: CoroutineScope,
    private val pauseForPreview: () -> Unit,
    private val resumeAfterPreview: () -> Unit,
    private val seekExactly: (Long) -> Unit,
    private val decoderReadyCount: () -> Long? = { null },
    private val localIntervalMs: Long = 250L,
    private val networkIntervalMs: Long = 400L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private var active = false
    private var intervalMs = localIntervalMs
    private var submittedMs: Long? = null
    private var pendingMs: Long? = null
    private var submittedAtMs = 0L
    private var submittedGeneration: Long? = null
    private var dispatchJob: Job? = null

    fun onStart(isLocalMedia: Boolean) {
        onCancel()
        active = true
        intervalMs = if (isLocalMedia) localIntervalMs else networkIntervalMs
        pauseForPreview()
    }

    fun onUpdate(targetMs: Long) {
        if (!active) return
        pendingMs = targetMs.takeUnless { it == submittedMs }
        if (pendingMs == null || dispatchJob?.isActive == true) return
        val remaining = intervalMs - (nowMs() - submittedAtMs)
        if (submittedMs == null || remaining <= 0L) {
            dispatchLatest()
        } else {
            dispatchJob = scope.launch {
                if (submittedGeneration == null) {
                    delay(remaining)
                } else {
                    do {
                        delay(16)
                    } while (pendingMs != null && decoderReadyCount() == submittedGeneration &&
                        nowMs() - submittedAtMs < intervalMs)
                }
                dispatchLatest()
            }
        }
    }

    private fun dispatchLatest() {
        val target = pendingMs ?: return
        pendingMs = null
        submittedAtMs = nowMs()
        submittedGeneration = decoderReadyCount()
        submittedMs = target
        seekExactly(target)
    }

    fun onCommit(finalTargetMs: Long) {
        if (!active) return
        try {
            if (submittedMs != finalTargetMs) seekExactly(finalTargetMs)
        } finally {
            onCancel()
        }
    }

    fun onRevert(startPositionMs: Long) {
        if (!active) return
        if (submittedMs != null) onCommit(startPositionMs) else onCancel()
    }

    fun onCancel() {
        if (!active) return
        active = false
        dispatchJob?.cancel()
        dispatchJob = null
        pendingMs = null
        submittedMs = null
        resumeAfterPreview()
    }
}
