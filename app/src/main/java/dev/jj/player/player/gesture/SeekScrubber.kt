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
    private val showIndependentPreview: (positionMs: Long, snapped: Boolean) -> Boolean = { _, _ -> false },
    private val onPreviewSettled: (Long) -> Unit = {},
    private val seekSyncFrame: ((Long) -> Unit)? = null,
    private val nearestKeyframeMs: (Long) -> Long? = { null },
    private val beginPreview: () -> Unit = {}
) {
    private var useSyncFrames = false
    private var submittedExact = false
    private var active = false
    private var isLocalMedia = false
    private var prepareDuringDrag = false
    private var prepareFirstTarget = false
    private var intervalMs = localIntervalMs
    private var submittedMs: Long? = null
    private var pendingMs: Long? = null
    private var pendingExact = false
    private var lastInputMs: Long? = null
    private var displayedMs = 0L
    private var independentTargetMs: Long? = null
    private var independentSnapped = false
    private var settleAtMs = 0L
    private var submittedAtMs = 0L
    private var submittedGeneration: Long? = null
    private var dispatchJob: Job? = null
    private var pauseJob: Job? = null

    fun onStart(
        isLocalMedia: Boolean,
        highResolution: Boolean = false,
        prepareDuringDrag: Boolean = isLocalMedia,
        prepareFirstTarget: Boolean = false
    ) {
        onCancel()
        active = true
        this.isLocalMedia = isLocalMedia
        this.prepareDuringDrag = prepareDuringDrag
        this.prepareFirstTarget = prepareFirstTarget
        useSyncFrames = (isLocalMedia || prepareDuringDrag) && highResolution && seekSyncFrame != null
        // Give long GOPs time to produce a picture. A ready decoder still dispatches immediately.
        intervalMs = when {
            useSyncFrames -> if (isLocalMedia) 100L else localIntervalMs
            highResolution && decoderReadyCount() != null -> maxOf(localIntervalMs, 1_000L)
            else -> localIntervalMs
        }
        beginPreview()
        if (prepareFirstTarget) {
            // Keep audio and the video clock running for a tap. Pause on movement or hold.
            pauseJob = scope.launch {
                delay(100)
                pauseJob = null
                pauseForPreview()
            }
        } else {
            pauseForPreview()
        }
    }

    /** Returns the position to show on the seek bar and gesture HUD. */
    fun onUpdate(positionMs: Long): Long {
        if (!active) return positionMs
        val keyframe = nearestKeyframeMs(positionMs)
        val targetMs = keyframe ?: positionMs
        val snapped = keyframe != null
        if (pauseJob != null && lastInputMs != null && lastInputMs != positionMs) {
            pauseJob?.cancel()
            pauseJob = null
            pauseForPreview()
        }
        lastInputMs = positionMs
        displayedMs = targetMs
        if (prepareFirstTarget) {
            // A stationary slider tap can start the final seek at DOWN and reuse it at UP.
            prepareFirstTarget = false
            submit(targetMs, exact = true)
        }
        if (independentTargetMs == targetMs && independentSnapped == snapped) return targetMs
        if (showIndependentPreview(targetMs, snapped)) {
            if (independentTargetMs == null) {
                dispatchJob?.cancel()
                dispatchJob = null
            }
            independentTargetMs = targetMs
            independentSnapped = snapped
            if (prepareDuringDrag) preparePlayback(targetMs, snapped)
            return targetMs
        }
        if (independentTargetMs != null) {
            dispatchJob?.cancel()
            dispatchJob = null
            independentTargetMs = null
        }
        if (!isLocalMedia && !prepareDuringDrag) return targetMs
        pendingExact = snapped || !useSyncFrames
        pendingMs = targetMs.takeUnless { it == submittedMs && (!pendingExact || submittedExact) }
        if (pendingMs == null || dispatchJob?.isActive == true) return targetMs
        val remaining = intervalMs - (nowMs() - submittedAtMs)
        if (submittedMs == null || remaining <= 0L ||
            (submittedGeneration != null && decoderReadyCount() != submittedGeneration)
        ) {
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
        return targetMs
    }

    private fun preparePlayback(targetMs: Long, snapped: Boolean) {
        val now = nowMs()
        if (snapped && isLocalMedia && targetMs != submittedMs && (submittedMs == null || now - submittedAtMs >= 100L ||
                (submittedGeneration != null && decoderReadyCount() != submittedGeneration))) {
            submit(targetMs, exact = true)
        }
        pendingMs = targetMs
        val dwellMs = if (isLocalMedia) 40L else 120L
        settleAtMs = now + dwellMs
        if (dispatchJob?.isActive == true) return
        dispatchJob = scope.launch {
            var remaining = dwellMs
            do {
                delay(remaining)
                remaining = settleAtMs - nowMs()
            } while (remaining > 0)
            val settled = pendingMs ?: return@launch
            if (settled != submittedMs || !submittedExact) dispatchLatest(exact = true) else pendingMs = null
            onPreviewSettled(settled)
        }
    }

    private fun dispatchLatest(exact: Boolean = pendingExact) {
        val target = pendingMs ?: return
        pendingMs = null
        submit(target, exact)
    }

    private fun submit(target: Long, exact: Boolean) {
        submittedAtMs = nowMs()
        submittedGeneration = decoderReadyCount()
        submittedMs = target
        submittedExact = exact
        if (exact) seekExactly(target) else seekSyncFrame?.invoke(target)
    }

    fun onCommit(positionMs: Long) {
        if (!active) return
        // A newly loaded index must not move a stationary thumb at release.
        finishAt(if (positionMs == lastInputMs) displayedMs else nearestKeyframeMs(positionMs) ?: positionMs)
    }

    fun onRevert(startPositionMs: Long) {
        if (!active) return
        if (submittedMs != null) finishAt(startPositionMs) else onCancel()
    }

    private fun finishAt(targetMs: Long) {
        try {
            if (!submittedExact || submittedMs != targetMs) seekExactly(targetMs)
        } finally {
            onCancel()
        }
    }

    fun onCancel() {
        if (!active) return
        active = false
        pauseJob?.cancel()
        pauseJob = null
        dispatchJob?.cancel()
        dispatchJob = null
        pendingMs = null
        submittedMs = null
        submittedExact = false
        lastInputMs = null
        independentTargetMs = null
        resumeAfterPreview()
    }
}
