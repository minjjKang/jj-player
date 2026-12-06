package dev.jj.player.player.engine

import kotlin.math.abs

internal class ScrubPlayback(
    private val pause: () -> Unit,
    private val play: () -> Unit,
    private val setScrubbing: (Boolean) -> Unit,
    private val seek: (Long, Boolean) -> Unit
) {
    private var resumeAfterScrub: Boolean? = null
    private var lastPreview: Pair<Long, Boolean>? = null
    private var fingerPositionMs: Long? = null
    private var movedAtMs: Long? = null
    private var lastRapidMoveMs: Long? = null

    val isActive get() = resumeAfterScrub != null
    val willResume get() = resumeAfterScrub == true

    fun begin(wasPlaying: Boolean) {
        if (isActive) return
        resumeAfterScrub = wasPlaying
        pause()
        setScrubbing(true)
    }

    fun preview(targetMs: Long, fast: Boolean) {
        if (!isActive) return
        val preview = targetMs to fast
        if (lastPreview == preview) return
        lastPreview = preview
        seek(targetMs, fast)
    }

    fun move(
        targetMs: Long, syncMs: Long?, snap: Boolean, lowResolution: Boolean = false,
        displayedMs: Long? = null, precedingSyncMs: Long? = null,
        nowMs: Long? = null, onIncrementalSeek: (() -> Unit)? = null
    ) {
        if (!isActive) return
        val previous = fingerPositionMs
        if (!snap && previous == targetMs) return
        if (previous != targetMs) {
            val elapsed = movedAtMs?.let { last -> nowMs?.minus(last) }
            if (previous != null && elapsed != null && elapsed in 0L..120L &&
                abs(targetMs - previous) >= 4 * elapsed.coerceAtLeast(1)
            ) lastRapidMoveMs = nowMs
            movedAtMs = nowMs
        }
        fingerPositionMs = targetMs
        val forward = (previous ?: displayedMs)?.let { targetMs > it } == true
        val forwardBudgetMs = if (lowResolution) 480L else 240L
        val position = when {
            snap || syncMs == null -> syncMs ?: targetMs
            displayedMs == null && previous != null -> {
                // Before the first output timestamp, bound preroll from the known sync point.
                val budget = if (!forward) 60L else if (lowResolution) 320L else 160L
                targetMs.coerceIn(syncMs, syncMs + budget)
            }
            forward && displayedMs != null && precedingSyncMs != null &&
                displayedMs + 1 >= precedingSyncMs && displayedMs < targetMs &&
                (previous != null || targetMs - displayedMs <= forwardBudgetMs) -> {
                val step = minOf(targetMs, displayedMs + forwardBudgetMs)
                if (abs(targetMs - syncMs) < targetMs - step) syncMs else step
            }
            else -> syncMs
        }
        // Keep the submitted frame when switching strategies would reverse motion.
        val submitted = lastPreview?.first
        if (!snap && previous != null && submitted != null &&
            ((forward && position < submitted) || (targetMs < previous && position > submitted))
        ) return
        val fast = syncMs == null || position == syncMs
        if (!fast && displayedMs != null) onIncrementalSeek?.invoke()
        preview(position, fast)
    }

    fun settle() {
        lastRapidMoveMs = null
        fingerPositionMs?.let { preview(it, fast = false) }
    }

    fun cancelResume() {
        if (isActive) resumeAfterScrub = false
    }

    fun commit(
        positionMs: Long, syncMs: Long? = null, displayedMs: Long? = null,
        nowMs: Long? = null, currentMs: Long? = null
    ) {
        // Exiting scrub mode drains Media3's pending slot. Replace a stale drag
        // target before the drain so that decoder work goes toward the release.
        // currentPosition alone may already reflect a seek still queued behind the decoder.
        val near = (positionMs - 40L)..(positionMs + 40L)
        val submitted = lastPreview?.first
        val alreadyThere = displayedMs != null && displayedMs in near && currentMs != null && currentMs in near &&
            (submitted == null || submitted in near) && (lastPreview?.second != true || (syncMs != null && syncMs in near))
        // A tiny final touch delta should not turn a fling into a long exact preroll.
        val age = lastRapidMoveMs?.let { last -> nowMs?.minus(last) }
        val fastRelease = willResume && age != null && age in 0L until 80L
        // An exact request for the same target may still be draining; preserve that work.
        val atExactTarget = currentMs == positionMs && (submitted == null || submitted == positionMs) &&
            (lastPreview?.second != true || syncMs == positionMs)
        if (!(alreadyThere && (fastRelease || atExactTarget)) && lastPreview != (positionMs to false)) {
            if (syncMs != null && (syncMs == positionMs || (fastRelease && abs(positionMs - syncMs) <= 3_000L))) {
                preview(syncMs, fast = true)
            } else {
                preview(positionMs, fast = false)
            }
        }
        end()
    }

    fun end(finalPositionMs: Long? = null, resumePlayback: Boolean = true) {
        val shouldResume = resumeAfterScrub ?: return
        resumeAfterScrub = null
        fingerPositionMs = null
        movedAtMs = null
        lastRapidMoveMs = null
        lastPreview = null
        setScrubbing(false)
        // Submit the exact final position after Media3 drains its queued preview seek.
        finalPositionMs?.let { seek(it, false) }
        if (resumePlayback && shouldResume) play()
    }
}
