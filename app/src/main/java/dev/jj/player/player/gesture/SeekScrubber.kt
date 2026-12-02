package dev.jj.player.player.gesture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

class SeekScrubber(
    private val scope: CoroutineScope,
    private val pauseForPreview: () -> Boolean,
    private val resumeAfterPreview: () -> Unit,
    private val seekExactly: (Long) -> Unit,
    private val decoderReadyCount: () -> Long? = { null },
    private val localIntervalMs: Long = 250L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val showIndependentPreview: (Long) -> Boolean = { false },
    private val onPreviewSettled: (Long) -> Unit = {},
    private val seekSyncFrame: ((Long) -> Unit)? = null,
    private val nearestKeyframeMs: (Long) -> Long? = { null },
    private val inputTimeMs: () -> Long = nowMs
) {
    private var useSyncFrames = false
    private var submittedExact = false
    private var active = false
    private var isLocalMedia = false
    private var prepareDuringDrag = false
    private var allowFastRelease = false
    private var lastMoveTargetMs: Long? = null
    private var lastMoveAtMs = 0L
    private var lastFastMoveMs: Long? = null
    private var intervalMs = localIntervalMs
    private var submittedMs: Long? = null
    private var pendingMs: Long? = null
    private var independentTargetMs: Long? = null
    private var settleAtMs = 0L
    private var submittedAtMs = 0L
    private var submittedGeneration: Long? = null
    private var dispatchJob: Job? = null

    fun onStart(
        isLocalMedia: Boolean,
        highResolution: Boolean = false,
        prepareDuringDrag: Boolean = isLocalMedia,
        allowFastRelease: Boolean = false
    ) {
        onCancel()
        active = true
        this.isLocalMedia = isLocalMedia
        this.prepareDuringDrag = prepareDuringDrag
        lastMoveTargetMs = null
        lastFastMoveMs = null
        useSyncFrames = isLocalMedia && highResolution && seekSyncFrame != null
        // Give long GOPs time to produce a picture. A ready decoder still dispatches immediately.
        intervalMs = when {
            useSyncFrames -> 100L
            highResolution && decoderReadyCount() != null -> maxOf(localIntervalMs, 1_000L)
            else -> localIntervalMs
        }
        this.allowFastRelease = pauseForPreview() && allowFastRelease
    }

    fun onUpdate(targetMs: Long, precision: PrecisionLevel = PrecisionLevel.NORMAL) {
        if (!active) return
        recordMotion(targetMs, precision)
        if (independentTargetMs == targetMs) return
        if (showIndependentPreview(targetMs)) {
            if (independentTargetMs == null) {
                dispatchJob?.cancel()
                dispatchJob = null
            }
            independentTargetMs = targetMs
            if (!prepareDuringDrag) return
            preparePlayback(targetMs)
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
    }

    private fun recordMotion(targetMs: Long, precision: PrecisionLevel) {
        if (precision != PrecisionLevel.NORMAL) allowFastRelease = false
        if (!allowFastRelease || targetMs == lastMoveTargetMs) return
        val now = inputTimeMs()
        val elapsed = (now - lastMoveAtMs).coerceAtLeast(1L)
        val previous = lastMoveTargetMs
        if (previous != null && elapsed <= 250L && abs(targetMs - previous) >= 4 * elapsed) lastFastMoveMs = now
        lastMoveTargetMs = targetMs
        lastMoveAtMs = now
    }

    private fun isFastDrag(): Boolean = allowFastRelease && lastFastMoveMs?.let {
        inputTimeMs() - it < FAST_RELEASE_WINDOW_MS
    } == true

    private fun preparePlayback(targetMs: Long) {
        val now = nowMs()
        val fast = isFastDrag()
        if (fast && isLocalMedia && (submittedMs == null || now - submittedAtMs >= 100L ||
                (submittedGeneration != null && decoderReadyCount() != submittedGeneration))) {
            val keyframe = nearestKeyframeMs(targetMs)
            if (keyframe != null && keyframe != submittedMs) submit(keyframe, exact = true)
        }
        pendingMs = targetMs
        val dwellMs = when {
            !isLocalMedia -> 120L
            fast -> FAST_RELEASE_WINDOW_MS
            else -> 40L
        }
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

    private fun dispatchLatest(exact: Boolean = !useSyncFrames) {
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

    fun onCommit(
        finalTargetMs: Long,
        precision: PrecisionLevel = PrecisionLevel.NORMAL,
        atBoundary: Boolean = false
    ) {
        if (!active) return
        try {
            if (submittedExact && submittedMs == finalTargetMs) return
            val fast = !atBoundary && precision == PrecisionLevel.NORMAL && seekSyncFrame != null && isFastDrag()
            if (fast) {
                val keyframe = nearestKeyframeMs(finalTargetMs)
                if (keyframe != null) {
                    if (keyframe != submittedMs || !submittedExact) seekExactly(keyframe)
                } else if (submittedMs != finalTargetMs) {
                    seekSyncFrame?.invoke(finalTargetMs)
                }
            } else {
                seekExactly(finalTargetMs)
            }
        } finally {
            onCancel()
        }
    }

    fun onRevert(startPositionMs: Long) {
        if (!active) return
        allowFastRelease = false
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

    private companion object {
        const val FAST_RELEASE_WINDOW_MS = 80L
    }
}
