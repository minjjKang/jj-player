package dev.jj.player.player.engine

/** Serializes seeks on the player's main thread while keeping only the latest pending target. */
internal class LoopbackSeekScheduler(
    private val seekTimeoutMs: Long,
    private val bufferingTimeoutMs: Long,
    private val seek: (positionMs: Long, fast: Boolean) -> Boolean,
    private val isPaused: () -> Boolean,
    private val postTimeout: (Runnable, Long) -> Unit,
    private val cancelTimeout: (Runnable) -> Unit
) {
    private data class Request(val positionMs: Long, val fast: Boolean)

    private var inFlight: Request? = null
    private var pending: Request? = null
    private var sawBuffering = false
    private val timeout = Runnable(::finishSeek)

    val requestedPositionMs: Long? get() = (pending ?: inFlight)?.positionMs

    fun request(positionMs: Long, fast: Boolean = false) {
        val target = Request(positionMs, fast)
        if (inFlight != null) {
            pending = target.takeUnless { it == inFlight }
        } else if (seek(positionMs, fast)) {
            inFlight = target
            postTimeout(timeout, seekTimeoutMs)
        }
    }

    fun onBuffering(percent: Float) {
        if (inFlight == null) return
        if (percent < 100f) {
            if (!sawBuffering) {
                sawBuffering = true
                // Extend the deadline once for a confirmed buffering cycle.
                // A stalled input might never send its completion event.
                if (!isPaused()) rearmTimeout(bufferingTimeoutMs)
            }
        } else if (percent >= 100f && sawBuffering) {
            finishSeek()
        }
    }

    fun onPaused() {
        if (sawBuffering) rearmTimeout(seekTimeoutMs)
    }

    fun flushPending() {
        if (pending != null) finishSeek()
    }

    private fun rearmTimeout(delayMs: Long) {
        cancelTimeout(timeout)
        postTimeout(timeout, delayMs)
    }

    fun clear() {
        pending = null
        inFlight = null
        sawBuffering = false
        cancelTimeout(timeout)
    }

    private fun finishSeek() {
        val target = pending
        clear()
        if (target != null) request(target.positionMs, target.fast)
    }
}
