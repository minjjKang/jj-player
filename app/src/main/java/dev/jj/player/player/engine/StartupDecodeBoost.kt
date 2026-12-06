package dev.jj.player.player.engine

/** Shared between the application looper and the video renderer's playback thread. */
internal class StartupDecodeBoost {
    @Volatile private var untilMs = 0L

    fun start(positionMs: Long, nowMs: Long) {
        untilMs = if (positionMs > 0L) nowMs + 3_000L else 0L
    }

    fun finish() {
        untilMs = 0L
    }

    fun active(nowMs: Long, seekDeadlineMs: Long) = nowMs < maxOf(untilMs, seekDeadlineMs)
}
