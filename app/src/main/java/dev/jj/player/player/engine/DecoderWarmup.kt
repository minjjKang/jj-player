package dev.jj.player.player.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

/** Allocates a clear decoder while the extractor publishes the tracks.
 * The renderer still owns codec selection, configuration, start, and output surface. */
@OptIn(UnstableApi::class)
internal class DecoderWarmup {
    companion object {
        val selector = MediaCodecSelector { mime, secure, tunneling ->
            val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !secure && !tunneling && mime.startsWith("video/")) {
                codecs.sortedByDescending {
                    it.hardwareAccelerated && it.capabilities?.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency) == true
                }
            } else codecs
        }
    }

    private var pending: CompletableFuture<MediaCodec?>? = null
    private var pendingMime: String? = null
    private var finished = false

    fun start(format: Format) {
        if (format.drmInitData == null) format.sampleMimeType?.let(::start)
    }

    @Synchronized
    fun start(mime: String) {
        if (finished || (pending != null && mime == pendingMime)) return
        pending?.thenAcceptAsync { it?.release() }
        val result = CompletableFuture<MediaCodec?>()
        pending = result
        pendingMime = mime
        thread(name = "Decoder allocation: $mime") {
            val codec = try {
                val info = selector.getDecoderInfos(mime, false, false).firstOrNull()
                info?.let { MediaCodec.createByCodecName(it.name) }
            } catch (_: Exception) {
                null
            }
            result.complete(codec)
            // An unselected track (for example, HDMI audio passthrough) needs no decoder.
            Handler(Looper.getMainLooper()).postDelayed({
                synchronized(this) {
                    if (pending === result) {
                        pending = null
                        result.thenAcceptAsync { it?.release() }
                    }
                }
            }, 1_500)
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
