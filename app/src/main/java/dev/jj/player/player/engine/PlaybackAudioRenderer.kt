package dev.jj.player.player.engine

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

@OptIn(UnstableApi::class)
internal class PlaybackAudioRenderer(
    context: Context, factory: MediaCodecAdapter.Factory, selector: MediaCodecSelector,
    fallback: Boolean, handler: Handler, listener: AudioRendererEventListener, sink: AudioSink
) : MediaCodecAudioRenderer(context, factory, selector, fallback, handler, listener, sink) {
    override fun supportsResetPositionWithoutKeyFrameReset(positionUs: Long): Boolean {
        val format = codecInputFormat ?: return false
        return codec != null && !isBypassEnabled && format.drmInitData == null &&
            !isEnded && !hasReadStreamToEnd() &&
            canContinue(format.sampleMimeType, readingPositionUs, positionUs)
    }

    override fun skipSource(positionUs: Long): Int {
        // BaseRenderer tries this before onPositionReset(false). Leave enough compressed
        // audio for decoder overlap and Opus preroll. The reset floor stays at the target.
        val skipToUs = if (codec != null && positionUs == lastResetPositionUs) positionUs - PREROLL_US else positionUs
        return super.skipSource(skipToUs)
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        // Even if skipData found no buffered keyframe, discard any dequeued PCM carrying
        // the old decode-only flag. MediaCodecAudioRenderer also flushes the AudioSink.
        super.onPositionReset(positionUs, joining, true)
    }

    companion object {
        private const val PREROLL_US = 100_000L

        fun canContinue(mime: String?, readUs: Long, targetUs: Long): Boolean =
            (mime == MimeTypes.AUDIO_AAC || mime == MimeTypes.AUDIO_OPUS) &&
                readUs != C.TIME_END_OF_SOURCE && readUs != C.TIME_UNSET && targetUs - PREROLL_US > readUs
    }
}
