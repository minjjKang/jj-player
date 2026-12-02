package dev.jj.player.player.engine

/** Serializes seeks on the player's main thread while keeping only the latest pending target. */
internal class LoopbackSeekScheduler(
    private val seekTimeoutMs: Long,
    private val bufferingTimeoutMs: Long,
    private val seek: (positionMs: Long) -> Boolean,
    private val isPaused: () -> Boolean,
    private val postTimeout: (Runnable, Long) -> Unit,
    private val cancelTimeout: (Runnable) -> Unit
) {
    private var inFlightTargetMs: Long? = null
    private var pendingTargetMs: Long? = null
    private var sawBuffering = false
    private val timeout = Runnable(::finishSeek)

    val requestedPositionMs: Long? get() = pendingTargetMs ?: inFlightTargetMs

    fun request(positionMs: Long) {
        val inFlight = inFlightTargetMs
        if (inFlight != null) {
            pendingTargetMs = positionMs.takeUnless { it == inFlight }
        } else if (seek(positionMs)) {
            inFlightTargetMs = positionMs
            postTimeout(timeout, seekTimeoutMs)
        }
    }

    fun onBuffering(percent: Float) {
        if (inFlightTargetMs == null) return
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

    private fun rearmTimeout(delayMs: Long) {
        cancelTimeout(timeout)
        postTimeout(timeout, delayMs)
    }

    fun clear() {
        pendingTargetMs = null
        inFlightTargetMs = null
        sawBuffering = false
        cancelTimeout(timeout)
    }

    private fun finishSeek() {
        val target = pendingTargetMs
        clear()
        target?.let(::request)
    }
}
