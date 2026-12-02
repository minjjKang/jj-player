package dev.jj.player.player.engine

internal class NetworkReadRecovery {
    data class Attempt(val number: Int, val positionMs: Long) {
        fun delayMs(isLoopbackHttp: Boolean): Long = when {
            // Give a loopback proxy time to recover from an upstream connection timeout.
            isLoopbackHttp && number == 2 -> 2_500L
            isLoopbackHttp && number == 3 -> 6_000L
            else -> 600L
        }
    }

    private var attempts = 0
    private var resumePositionMs: Long? = null
    val inProgress: Boolean get() = resumePositionMs != null

    fun resumePosition(positionMs: Long, durationMs: Long): Long {
        val target = maxOf(positionMs, resumePositionMs ?: 0L)
        // Seeking exactly to the reported end would immediately finish the new input.
        return if (durationMs > 0L && target >= durationMs) {
            (durationMs - 1_000L).coerceAtLeast(0L)
        } else {
            target
        }
    }

    fun nextAttempt(positionMs: Long): Attempt? {
        if (attempts >= MAX_ATTEMPTS) return null
        resumePositionMs = positionMs
        attempts += 1
        return Attempt(attempts, positionMs)
    }

    fun onSeek(positionMs: Long) {
        if (inProgress) resumePositionMs = positionMs
    }

    fun onPlaybackTime(positionMs: Long) {
        val resume = resumePositionMs ?: return
        if (positionMs - resume >= 5_000L) reset()
    }

    fun startManualRetry(positionMs: Long) {
        reset()
        resumePositionMs = positionMs
    }

    fun reset() {
        attempts = 0
        resumePositionMs = null
    }

    companion object {
        const val MAX_ATTEMPTS = 3

        fun shouldReconnectOnEnd(
            isNetwork: Boolean,
            recentHttpSampleFailure: Boolean,
            interruptedReopen: Boolean,
            positionMs: Long,
            durationMs: Long
        ): Boolean {
            val prematureEof = durationMs > 10_000L && positionMs > 0L && durationMs - positionMs > 5_000L
            return isNetwork && (recentHttpSampleFailure || interruptedReopen || prematureEof)
        }

        fun shouldReconnectAfterStartupFailure(
            isHttp: Boolean,
            host: String?,
            hasPlayed: Boolean,
            durationMs: Long,
            interactivePromptShown: Boolean
        ): Boolean = isHttp && !hasPlayed && durationMs == 0L &&
            !interactivePromptShown && isLoopbackHost(host)

        fun isLoopbackHost(host: String?): Boolean {
            if (host.equals("localhost", ignoreCase = true) || host == "::1" || host == "[::1]") {
                return true
            }
            val parts = host?.split('.') ?: return false
            return parts.size == 4 && parts.first() == "127" && parts.drop(1).all { octet ->
                octet.all { it in '0'..'9' } && octet.toIntOrNull() in 0..255
            }
        }
    }
}
