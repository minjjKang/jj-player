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
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val showIndependentPreview: (Long) -> Boolean = { false },
    private val onPreviewSettled: (Long) -> Unit = {},
    private val seekSyncFrame: ((Long) -> Unit)? = null
) {
    private var useSyncFrames = false
    private var submittedExact = false
    private var active = false
    private var isLocalMedia = false
    private var intervalMs = localIntervalMs
    private var submittedMs: Long? = null
    private var pendingMs: Long? = null
    private var independentTargetMs: Long? = null
    private var submittedAtMs = 0L
    private var submittedGeneration: Long? = null
    private var dispatchJob: Job? = null

    fun onStart(isLocalMedia: Boolean, highResolution: Boolean = false) {
        onCancel()
        active = true
        this.isLocalMedia = isLocalMedia
        useSyncFrames = isLocalMedia && highResolution && seekSyncFrame != null
        // Give long GOPs time to produce a picture. A ready decoder still dispatches immediately.
        intervalMs = when {
            useSyncFrames -> 100L
            highResolution && decoderReadyCount() != null -> maxOf(localIntervalMs, 1_000L)
            else -> localIntervalMs
        }
        pauseForPreview()
    }

    fun onUpdate(targetMs: Long) {
        if (!active) return
        if (independentTargetMs == targetMs) return
        if (showIndependentPreview(targetMs)) {
            independentTargetMs = targetMs
            // Keep network playback reads undisturbed until the final seek.
            if (!isLocalMedia) return
            dispatchJob?.cancel()
            pendingMs = targetMs
            // Let playback take over the exact frame when the finger dwells.
            dispatchJob = scope.launch {
                delay(80)
                if (targetMs != submittedMs || !submittedExact) dispatchLatest(exact = true) else pendingMs = null
                onPreviewSettled(targetMs)
            }
            return
        }
        if (independentTargetMs != null) {
            dispatchJob?.cancel()
            dispatchJob = null
            independentTargetMs = null
        }
        if (!isLocalMedia) return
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

    private fun dispatchLatest(exact: Boolean = !useSyncFrames) {
        val target = pendingMs ?: return
        pendingMs = null
        submittedAtMs = nowMs()
        submittedGeneration = decoderReadyCount()
        submittedMs = target
        submittedExact = exact
        if (exact) seekExactly(target) else seekSyncFrame?.invoke(target)
    }

    fun onCommit(finalTargetMs: Long) {
        if (!active) return
        try {
            if (!submittedExact || submittedMs != finalTargetMs) seekExactly(finalTargetMs)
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
        submittedExact = false
        independentTargetMs = null
        resumeAfterPreview()
    }
}
