package dev.jj.player.player.engine

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** UI requests can overtake a playback-thread reset or frame release. */
internal class ExactSeekBoost(private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    class Request(val targetMs: Long, val deadlineMs: Long) {
        // Only the playback thread reads or changes the join phase.
        var joinUntilMs = 0L
        var frames = 0
    }
    private val pending = AtomicReference<Request?>()
    val hasRequest get() = pending.get() != null
    val deadlineMs get() = pending.get()?.takeIf { it.frames == 0 }?.deadlineMs ?: 0L
    val rateDeadlineMs get() = pending.get()?.let { if (it.frames == 0) it.deadlineMs else it.joinUntilMs } ?: 0L

    fun start(targetMs: Long, nowMs: Long) {
        pending.set(Request(targetMs, nowMs + 4_000))
    }

    fun onReset(positionMs: Long): Request? {
        val request = pending.get() ?: return null
        if (request.frames == 0) return request.takeIf { abs(it.targetMs - positionMs) <= 1 }
        clear(request)
        return null
    }

    fun onFrame(request: Request?, ptsMs: Long, frameDurationMs: Long, joiningPlayback: Boolean = true) {
        if (request == null || pending.get() !== request) return
        if (request.frames == 0) {
            if (abs(request.targetMs - ptsMs) > frameDurationMs) return
            val now = clockMs()
            if (!joiningPlayback || now >= request.deadlineMs) {
                clear(request)
                return
            }
            request.joinUntilMs = now + 250
        }
        if (++request.frames >= 4) clear(request)
    }

    fun progressDelayUs(delayUs: Long, nowMs: Long, callbacks: Boolean, fastPollUntilMs: Long): Long {
        if (fastPollUntilMs == Long.MAX_VALUE) return minOf(delayUs, 1_000L)
        val request = pending.get()
        if (request != null) {
            if (request.frames == 0 && nowMs < request.deadlineMs) {
                return if (callbacks) delayUs else minOf(delayUs, 1_000L)
            }
            if (nowMs < request.joinUntilMs) {
                // Once frame three is scheduled, wake only for Media3 or for rate teardown.
                return if (request.frames < 3) minOf(delayUs, 1_000L)
                else minOf(delayUs, (request.joinUntilMs - nowMs) * 1_000)
            }
            clear(request)
        }
        return if (nowMs < fastPollUntilMs) minOf(delayUs, 1_000L) else delayUs
    }

    fun clear(request: Request?) = pending.compareAndSet(request, null)
    fun clear() = pending.set(null)
}
