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
    private var lastMoveMs = 0L
    private var rapidMotion = false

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
        displayedMs: Long? = null, precedingSyncMs: Long? = null, nowMs: Long = 0L
    ) {
        if (!isActive) return
        val previous = fingerPositionMs
        if (!snap && previous == targetMs) return
        fingerPositionMs = targetMs
        if (targetMs != previous) {
            val elapsedMs = (nowMs - lastMoveMs).coerceAtLeast(1L)
            rapidMotion = previous != null && abs(targetMs - previous) > 3 * elapsedMs
            lastMoveMs = nowMs
        }
        // Bound the amount of preroll after a sync sample. Small pictures are
        // cheaper to decode, especially when the codec can continue forward.
        val forward = previous != null && targetMs > previous
        val prerollMs = when {
            !forward -> 60L
            lowResolution -> 320L
            else -> 160L
        }
        val position = when {
            snap || previous == null || syncMs == null -> syncMs ?: targetMs
            displayedMs == null -> targetMs.coerceIn(syncMs, syncMs + prerollMs)
            forward && precedingSyncMs != null && displayedMs + 1 >= precedingSyncMs && displayedMs < targetMs -> {
                val step = minOf(targetMs, displayedMs + if (lowResolution) 480L else 240L)
                if (abs(targetMs - syncMs) < targetMs - step) syncMs else step
            }
            else -> syncMs
        }
        // Keep the submitted frame when switching strategies would reverse motion.
        val submitted = lastPreview?.first
        if (!snap && previous != null && submitted != null &&
            ((forward && position < submitted) || (targetMs < previous && position > submitted))
        ) return
        preview(position, fast = syncMs == null || position == syncMs)
    }

    fun settle() {
        rapidMotion = false
        fingerPositionMs?.let { preview(it, fast = false) }
    }

    fun cancelResume() {
        if (isActive) resumeAfterScrub = false
    }

    fun commit(
        positionMs: Long, syncMs: Long? = null, displayedMs: Long? = null,
        nowMs: Long = 0L, currentMs: Long? = null
    ) {
        // Exiting scrub mode drains Media3's pending slot. Replace a stale drag
        // target before the drain so that decoder work goes toward the release.
        val fast = syncMs != null && (syncMs == positionMs ||
            (willResume && rapidMotion && nowMs - lastMoveMs < 140 && abs(syncMs - positionMs) <= 2_900))
        val target = if (fast) requireNotNull(syncMs) else positionMs
        // The player position can reflect a queued seek before the codec produces it.
        // Reuse a rendered frame only when the pending request agrees with it.
        val submitted = lastPreview
        val pendingMs = submitted?.first ?: currentMs
        val tolerance = if (willResume) 32L else 0L
        val canReuse = pendingMs != null && displayedMs != null &&
            abs(pendingMs - target) <= tolerance && abs(displayedMs - target) <= tolerance &&
            (submitted?.second != true || syncMs == submitted.first) &&
            (fast || pendingMs == positionMs)
        if (!canReuse) preview(target, fast)
        end()
    }

    fun end(finalPositionMs: Long? = null, resumePlayback: Boolean = true) {
        val shouldResume = resumeAfterScrub ?: return
        resumeAfterScrub = null
        fingerPositionMs = null
        rapidMotion = false
        lastPreview = null
        setScrubbing(false)
        // Submit the exact final position after Media3 drains its queued preview seek.
        finalPositionMs?.let { seek(it, false) }
        if (resumePlayback && shouldResume) play()
    }
}
