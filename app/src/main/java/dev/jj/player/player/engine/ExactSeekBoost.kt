package dev.jj.player.player.engine

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/** UI requests can overtake a playback-thread reset or frame release. */
internal class ExactSeekBoost {
    class Request(val targetMs: Long, val deadlineMs: Long)
    private val pending = AtomicReference<Request?>()
    val deadlineMs get() = pending.get()?.deadlineMs ?: 0L

    fun start(targetMs: Long, nowMs: Long) {
        pending.set(Request(targetMs, nowMs + 4_000))
    }

    fun onReset(positionMs: Long): Request? = pending.get()?.takeIf { abs(it.targetMs - positionMs) <= 1 }

    fun onFrame(request: Request?, ptsMs: Long, frameDurationMs: Long) {
        if (request != null && abs(request.targetMs - ptsMs) <= frameDurationMs) pending.compareAndSet(request, null)
    }

    fun clear() = pending.set(null)
}
