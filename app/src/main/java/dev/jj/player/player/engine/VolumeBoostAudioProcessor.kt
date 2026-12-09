package dev.jj.player.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
internal class VolumeBoostAudioProcessor private constructor(private val pcm: PcmScaler) : AudioProcessor by pcm {
    constructor() : this(PcmScaler())

    var gain: Float
        get() = pcm.gain
        set(value) { pcm.gain = value }

    // Negotiate the PCM format once. Gain can change between writes on an already-open AudioTrack.
    override fun isActive() = pcm.isActive && gain != 1f

    override fun flush(streamMetadata: AudioProcessor.StreamMetadata) = pcm.flush(streamMetadata)

    @Deprecated("Use flush(StreamMetadata)")
    override fun flush() = flush(AudioProcessor.StreamMetadata.DEFAULT)
}

@OptIn(UnstableApi::class)
private class PcmScaler : BaseAudioProcessor() {
    @Volatile
    var gain: Float = 1f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        val factor = gain
        if (factor <= 1.0001f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                var pos = inputBuffer.position()
                val limit = inputBuffer.limit()
                while (pos + 1 < limit) {
                    val sample = inputBuffer.getShort(pos).toInt()
                    val scaled = (sample * factor).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(scaled.toShort())
                    pos += 2
                }
                inputBuffer.position(pos)
            }
            C.ENCODING_PCM_FLOAT -> {
                var pos = inputBuffer.position()
                val limit = inputBuffer.limit()
                while (pos + 3 < limit) {
                    val sample = inputBuffer.getFloat(pos)
                    val scaled = (sample * factor).coerceIn(-1f, 1f)
                    out.putFloat(scaled)
                    pos += 4
                }
                inputBuffer.position(pos)
            }
            else -> out.put(inputBuffer)
        }
        out.flip()
    }
}
