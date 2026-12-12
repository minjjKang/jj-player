package dev.jj.player.player.engine

import android.app.Application
import android.os.Handler
import android.os.Looper
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackTickerTest {
    private val handler = Handler(Looper.getMainLooper())

    @Test
    fun hiddenControlsNeedNoLocalPlaybackTicksAndVisibleControlsStillRefreshWhilePaused() {
        var ticks = 0
        val ticker = PlaybackTicker(handler) { ticks++ }
        ticker.update(hudVisible = false, playing = true, cached = false, recovering = false)
        advance(60_000)
        assertEquals(0, ticks)

        ticker.update(hudVisible = true, playing = true, cached = false, recovering = false)
        advance(200)
        ticker.update(hudVisible = true, playing = false, cached = false, recovering = false)
        advance(800)
        assertEquals(4, ticks)

        ticker.update(hudVisible = false, playing = false, cached = false, recovering = false)
        advance(1_000)
        assertEquals(4, ticks)
    }

    @Test
    fun cachePrefetchKeepsTickingUntilPausedOrStopped() {
        var ticks = 0
        val ticker = PlaybackTicker(handler) { ticks++ }
        ticker.update(hudVisible = false, playing = true, cached = true, recovering = false)
        advance(500)
        ticker.update(hudVisible = false, playing = false, cached = true, recovering = false)
        advance(500)
        assertEquals(2, ticks)

        ticker.update(hudVisible = false, playing = true, cached = true, recovering = false)
        advance(250)
        ticker.stop()
        advance(1_000)
        assertEquals(3, ticks)
    }

    @Test
    fun uncachedStreamTicksUntilPlaybackReplenishesRetryBudget() {
        val recovery = NetworkReadRecovery()
        recovery.nextAttempt(40_000L)
        var ticks = 0
        lateinit var ticker: PlaybackTicker
        ticker = PlaybackTicker(handler) {
            ticks++
            recovery.onPlaybackTime(40_000L + ticks * 250L)
            ticker.update(hudVisible = false, playing = true, cached = false, recovering = recovery.inProgress)
        }
        ticker.update(hudVisible = false, playing = true, cached = false, recovering = recovery.inProgress)
        advance(10_000)
        assertFalse(recovery.inProgress)
        assertEquals(20, ticks)
    }

    private fun advance(milliseconds: Long) {
        shadowOf(handler.looper).idleFor(milliseconds, TimeUnit.MILLISECONDS)
    }
}
