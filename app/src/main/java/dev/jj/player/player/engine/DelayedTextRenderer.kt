package dev.jj.player.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer

@OptIn(UnstableApi::class)
internal class DelayedTextRenderer(
    delegate: Renderer,
    private val delayUsProvider: () -> Long
) : ForwardingRenderer(delegate) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val delayUs = delayUsProvider()
        super.render(if (delayUs == 0L) positionUs else positionUs - delayUs, elapsedRealtimeUs)
    }

    override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
        val delayUs = delayUsProvider()
        super.resetPosition(if (delayUs == 0L) positionUs else positionUs - delayUs, sampleStreamIsResetToKeyFrame)
    }

    override fun getReadingPositionUs(): Long {
        val pos = super.getReadingPositionUs()
        val delayUs = delayUsProvider()
        return if (delayUs == 0L || pos == C.TIME_END_OF_SOURCE) pos else pos + delayUs
    }
}
