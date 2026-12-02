package dev.jj.player.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LoopbackSeekSchedulerTest {
    private val seeks = mutableListOf<Long>()
    private val fastSeeks = mutableListOf<Boolean>()
    private var timer: Pair<Runnable, Long>? = null
    private var paused = false
    private var seekAccepted = true
    private val scheduler = LoopbackSeekScheduler(
        seekTimeoutMs = 2_000L,
        bufferingTimeoutMs = 5_000L,
        seek = { positionMs, fast ->
            seeks += positionMs
            fastSeeks += fast
            seekAccepted
        },
        isPaused = { paused },
        postTimeout = { callback, delayMs ->
            check(timer == null)
            timer = callback to delayMs
        },
        cancelTimeout = { if (timer?.first === it) timer = null }
    )

    @Test
    fun `only the latest target is sent when the current seek finishes buffering`() {
        scheduler.request(120_019L)
        scheduler.request(27_100L)
        // A completion notification from before the seek may still be queued.
        scheduler.onBuffering(100f)
        assertEquals(listOf(120_019L), seeks)

        scheduler.onBuffering(0f)
        scheduler.request(300_007L)
        scheduler.onBuffering(90f)
        assertEquals(listOf(120_019L), seeks)

        scheduler.onBuffering(100f)
        assertEquals(listOf(120_019L, 300_007L), seeks)
        scheduler.onBuffering(0f)
        scheduler.onBuffering(100f)
        assertNull(scheduler.requestedPositionMs)
        assertNull(timer)
    }

    @Test
    fun `relative seeks can build on the in-flight and latest pending targets`() {
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        // Position callbacks can still report the old playback position here.
        scheduler.request(checkNotNull(scheduler.requestedPositionMs) + 10_000L)
        scheduler.request(checkNotNull(scheduler.requestedPositionMs) + 10_000L)
        scheduler.request(checkNotNull(scheduler.requestedPositionMs) - 5_000L)
        scheduler.onBuffering(100f)

        assertEquals(listOf(120_019L, 135_019L), seeks)
    }

    @Test
    fun `returning to the in-flight target discards the superseded pending seek`() {
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        scheduler.request(27_100L)
        scheduler.request(120_019L)
        scheduler.onBuffering(100f)

        assertEquals(listOf(120_019L), seeks)
    }

    @Test
    fun `the latest target is sent if no buffering events arrive`() {
        scheduler.request(120_019L)
        scheduler.request(27_100L)
        assertEquals(2_000L, timer?.second)
        expireTimeout()

        assertEquals(listOf(120_019L, 27_100L), seeks)
    }

    @Test
    fun `confirmed buffering extends the timeout once and a stall eventually dispatches`() {
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        val bufferingTimer = checkNotNull(timer)
        assertEquals(5_000L, bufferingTimer.second)
        scheduler.request(27_100L)
        scheduler.onBuffering(50f)
        assertSame(bufferingTimer, timer)

        expireTimeout()

        assertEquals(listOf(120_019L, 27_100L), seeks)
    }

    @Test
    fun `an already paused input can apply the pending seek even if buffering never completes`() {
        paused = true
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        scheduler.request(27_100L)
        assertEquals(2_000L, timer?.second)
        expireTimeout()

        assertEquals(listOf(120_019L, 27_100L), seeks)
    }

    @Test
    fun `pausing during buffering switches to the shorter timeout`() {
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        scheduler.request(27_100L)
        assertEquals(5_000L, timer?.second)

        paused = true
        scheduler.onPaused()
        assertEquals(2_000L, timer?.second)
        expireTimeout()
        assertEquals(listOf(120_019L, 27_100L), seeks)
    }

    @Test
    fun `clearing an input discards its pending target and cancels the timeout`() {
        scheduler.request(120_019L)
        scheduler.onBuffering(0f)
        scheduler.request(27_100L)
        scheduler.clear()
        assertNull(timer)
        assertNull(scheduler.requestedPositionMs)

        scheduler.onBuffering(100f)
        scheduler.request(40_000L)
        assertEquals(listOf(120_019L, 40_000L), seeks)
    }

    @Test
    fun `a rejected seek does not defer the next request`() {
        seekAccepted = false
        scheduler.request(120_019L)
        assertNull(timer)
        assertNull(scheduler.requestedPositionMs)

        seekAccepted = true
        scheduler.request(27_100L)
        assertEquals(listOf(120_019L, 27_100L), seeks)
    }

    private fun expireTimeout() {
        val callback = checkNotNull(timer).first
        timer = null
        callback.run()
    }

    @Test
    fun `an exact correction at the same position follows a queued sync frame seek`() {
        scheduler.request(100L)
        scheduler.request(900L, fast = true)
        expireTimeout()
        scheduler.request(900L)
        expireTimeout()
        assertEquals(listOf(100L, 900L, 900L), seeks)
        assertEquals(listOf(false, true, false), fastSeeks)
    }
}
