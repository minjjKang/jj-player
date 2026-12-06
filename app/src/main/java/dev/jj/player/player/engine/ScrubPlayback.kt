package dev.jj.player.player.engine

internal class ScrubPlayback(
    private val pause: () -> Unit,
    private val play: () -> Unit,
    private val setScrubbing: (Boolean) -> Unit,
    private val seek: (Long, Boolean) -> Unit
) {
    private var resumeAfterScrub: Boolean? = null
    private var lastPreview: Pair<Long, Boolean>? = null
    private var fingerPositionMs: Long? = null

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

    fun move(targetMs: Long, syncMs: Long?, snap: Boolean, lowResolution: Boolean = false) {
        if (!isActive) return
        val previous = fingerPositionMs
        if (!snap && previous == targetMs) return
        fingerPositionMs = targetMs
        // Bound the amount of preroll after a sync sample. Small pictures are
        // cheaper to decode, especially when the codec can continue forward.
        val forward = previous != null && targetMs > previous
        val prerollMs = when {
            !forward -> 60L
            lowResolution -> 320L
            else -> 160L
        }
        val position = if (!snap && previous != null && syncMs != null && targetMs > syncMs) {
            minOf(targetMs, syncMs + prerollMs)
        } else syncMs ?: targetMs
        // Keep the submitted frame when switching strategies would reverse motion.
        val submitted = lastPreview?.first
        if (!snap && previous != null && submitted != null &&
            ((forward && position < submitted) || (targetMs < previous && position > submitted))
        ) return
        preview(position, fast = syncMs == null || position == syncMs)
    }

    fun settle() {
        fingerPositionMs?.let { preview(it, fast = false) }
    }

    fun cancelResume() {
        if (isActive) resumeAfterScrub = false
    }

    fun commit(positionMs: Long) {
        // Exiting scrub mode drains Media3's pending slot. Replace a stale drag
        // target before the drain so that decoder work goes toward the release.
        preview(positionMs, fast = false)
        end()
    }

    fun end(finalPositionMs: Long? = null, resumePlayback: Boolean = true) {
        val shouldResume = resumeAfterScrub ?: return
        resumeAfterScrub = null
        fingerPositionMs = null
        lastPreview = null
        setScrubbing(false)
        // Submit the exact final position after Media3 drains its queued preview seek.
        finalPositionMs?.let { seek(it, false) }
        if (resumePlayback && shouldResume) play()
    }
}
