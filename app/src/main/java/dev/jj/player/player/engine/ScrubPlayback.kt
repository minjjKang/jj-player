package dev.jj.player.player.engine

internal class ScrubPlayback(
    private val pause: () -> Unit,
    private val play: () -> Unit,
    private val setScrubbing: (Boolean) -> Unit,
    private val seek: (Long, Boolean) -> Unit
) {
    private var resumeAfterScrub: Boolean? = null
    private var lastPreview: Pair<Long, Boolean>? = null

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

    fun cancelResume() {
        if (isActive) resumeAfterScrub = false
    }

    fun end(finalPositionMs: Long? = null, resumePlayback: Boolean = true) {
        val shouldResume = resumeAfterScrub ?: return
        resumeAfterScrub = null
        lastPreview = null
        setScrubbing(false)
        // Submit the exact final position after Media3 drains its queued preview seek.
        finalPositionMs?.let { seek(it, false) }
        if (resumePlayback && shouldResume) play()
    }
}
