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
        val selector = selectorFor { DecoderMode.AUTO }

        internal fun <T> takeCompleted(pending: CompletableFuture<T?>?, release: (T) -> Unit): T? {
            if (pending == null) return null
            if (pending.isDone) return pending.getNow(null)
            pending.thenAcceptAsync { value -> value?.let(release) }
            return null
        }

        fun selectorFor(modeProvider: () -> DecoderMode) = MediaCodecSelector { mime, secure, tunneling ->
            val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (!mime.startsWith("video/")) return@MediaCodecSelector codecs
            val filtered = when (modeProvider()) {
                DecoderMode.AUTO -> codecs
                DecoderMode.HW_PLUS -> codecs.filter { it.hardwareAccelerated }
                DecoderMode.SW -> codecs.filter { !it.hardwareAccelerated }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !secure && !tunneling) {
                filtered.sortedByDescending {
                    it.hardwareAccelerated && it.capabilities?.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency) == true
                }
            } else filtered
        }
    }

    private var pending: CompletableFuture<MediaCodec?>? = null
    private var pendingMime: String? = null
    private var finished = false

    fun start(format: Format, mode: DecoderMode = DecoderMode.AUTO) {
        if (format.drmInitData == null) format.sampleMimeType?.let { start(it, mode) }
    }

    @Synchronized
    fun start(mime: String, mode: DecoderMode = DecoderMode.AUTO) {
        if (finished || (pending != null && mime == pendingMime)) return
        pending?.thenAcceptAsync { it?.release() }
        val result = CompletableFuture<MediaCodec?>()
        pending = result
        pendingMime = mime
        thread(name = "Decoder allocation: $mime") {
            val codec = try {
                val info = selectorFor { mode }.getDecoderInfos(mime, false, false).firstOrNull()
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
        val codec = takeCompleted(detach()) { it.release() } ?: return null
        if (codec.name == name) return codec
        codec.release()
        return null
    }

    fun close() {
        detach()?.thenAcceptAsync { it?.release() }
    }
}
