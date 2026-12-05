package dev.jj.player.player.engine

import android.media.MediaCodec
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

/** Allocates a clear decoder while the extractor publishes the tracks.
 * The renderer still owns codec selection, configuration, start, and output surface. */
@OptIn(UnstableApi::class)
internal class DecoderWarmup {
    private var pending: CompletableFuture<MediaCodec?>? = null
    private var finished = false

    @Synchronized
    fun start(format: Format) {
        val mime = format.sampleMimeType ?: return
        if (finished || pending != null || format.drmInitData != null) return
        val result = CompletableFuture<MediaCodec?>()
        pending = result
        thread(name = "Decoder allocation: $mime") {
            val codec = try {
                val info = MediaCodecUtil.getDecoderInfo(mime, false, false)
                info?.let { MediaCodec.createByCodecName(it.name) }
            } catch (_: Exception) {
                null
            }
            result.complete(codec)
            // An unselected track (for example, HDMI audio passthrough) needs no decoder.
            if (codec != null) Handler(Looper.getMainLooper()).postDelayed({ close() }, 1_500)
        }
    }

    @Synchronized
    private fun detach(): CompletableFuture<MediaCodec?>? {
        finished = true
        return pending.also { pending = null }
    }

    fun take(name: String): MediaCodec? {
        val codec = detach()?.join() ?: return null
        if (codec.name == name) return codec
        codec.release()
        return null
    }

    fun close() {
        detach()?.thenAcceptAsync { it?.release() }
    }
}
