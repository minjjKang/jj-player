package dev.jj.player.player.engine

import android.os.Handler

/** Player events deliver state transitions even when nothing needs periodic position updates. */
internal class PlaybackTicker(private val handler: Handler, private val onTick: () -> Unit) : Runnable {
    private var running = false

    fun update(hudVisible: Boolean, playing: Boolean, cached: Boolean, recovering: Boolean) {
        val needed = hudVisible || (playing && (cached || recovering))
        if (needed == running) return
        if (!needed) return stop()
        running = true
        handler.postDelayed(this, 250L)
    }

    override fun run() {
        // A listener can stop or restart the timer synchronously from inside onTick.
        handler.postDelayed(this, 250L)
        onTick()
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(this)
    }
}
