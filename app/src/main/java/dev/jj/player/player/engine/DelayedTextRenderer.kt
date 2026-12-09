package dev.jj.player.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.SampleStream

@OptIn(UnstableApi::class)
internal class DelayedTextRenderer(
    delegate: Renderer,
    private val delayUsProvider: () -> Long
) : ForwardingRenderer(delegate) {
    private var renderedStream: SampleStream? = null
    private var renderedPositionUs = C.TIME_UNSET

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val delayUs = delayUsProvider()
        super.render(if (delayUs == 0L) positionUs else positionUs - delayUs, elapsedRealtimeUs)
        renderedStream = if (delayUs == 0L) stream else null
        renderedPositionUs = positionUs
    }

    override fun supportsResetPositionWithoutKeyFrameReset(positionUs: Long): Boolean =
        renderedStream != null && renderedStream === stream && positionUs > renderedPositionUs &&
            delayUsProvider() == 0L && !hasReadStreamToEnd() && !isEnded

    override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
        if (!sampleStreamIsResetToKeyFrame && supportsResetPositionWithoutKeyFrameReset(positionUs)) {
            // No period seek took place. TextRenderer.render advances the existing cue
            // timeline, including cues spanning the target that a reset would clear.
            renderedPositionUs = positionUs
            return
        }
        renderedStream = null
        val delayUs = delayUsProvider()
        super.resetPosition(if (delayUs == 0L) positionUs else positionUs - delayUs, sampleStreamIsResetToKeyFrame)
    }

    override fun getReadingPositionUs(): Long {
        val pos = super.getReadingPositionUs()
        val delayUs = delayUsProvider()
        return if (delayUs == 0L || pos == C.TIME_END_OF_SOURCE) pos else pos + delayUs
    }
}
