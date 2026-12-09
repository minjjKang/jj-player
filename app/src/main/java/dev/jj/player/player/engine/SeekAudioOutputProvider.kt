package dev.jj.player.player.engine

import android.media.AudioTrack
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.common.util.Clock
import java.nio.ByteBuffer

/** Playback-thread owned. A renderer position reset can reuse the same PCM mixer input. */
@OptIn(UnstableApi::class)
internal class SeekAudioOutputProvider(
    private val provider: AudioTrackAudioOutputProvider,
    private val gain: () -> Float
) :
    AudioOutputProvider by provider {
    private var spare: AudioTrackAudioOutput? = null
    private var spareConfig: AudioOutputProvider.OutputConfig? = null
    var resettingPosition = false

    override fun setClock(clock: Clock) = provider.setClock(clock)
    override fun hasPendingReleases() = provider.hasPendingReleases()

    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val cached = spare
        spare = null
        val output = if (cached != null && config == spareConfig) cached else {
            cached?.release()
            createOutput(config)
        }
        if (config.isOffload || config.isTunneling || !Util.isEncodingLinearPcm(config.encoding)) return output
        if (Build.VERSION.SDK_INT >= 31 && cached !== output) {
            val track = output.audioTrack
            try {
                val threshold = minOf(track.startThresholdInFrames, (track.sampleRate / 100).coerceAtLeast(1))
                val actual = track.setStartThresholdInFrames(threshold)
                Log.d("JJExoPlayback", "PCM ${track.sampleRate} Hz, ${track.bufferSizeInFrames} frames, start $actual")
            } catch (_: IllegalStateException) {
                // Some output routes do not support a custom start threshold.
            }
        }
        return object : ForwardingAudioOutput(output) {
            private val listeners = mutableSetOf<AudioOutput.Listener>()

            private val boost = VolumeBoostAudioProcessor().apply {
                configure(AudioFormat(config.sampleRate, Integer.bitCount(config.channelMask), config.encoding))
                flush(StreamMetadata.DEFAULT)
            }
            private var pendingWrite: ByteBuffer? = null

            override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                // Media3 requires retries to use the same buffer, including across a gain change.
                val pcm = pendingWrite ?: run {
                    boost.gain = gain()
                    if (boost.isActive && buffer.hasRemaining()) {
                        val start = buffer.position()
                        boost.queueInput(buffer)
                        buffer.position(start)
                        boost.output
                    } else buffer
                }
                val before = pcm.position()
                val complete = output.write(pcm, encodedAccessUnitCount, presentationTimeUs)
                if (pcm !== buffer) buffer.position(buffer.position() + pcm.position() - before)
                pendingWrite = if (complete) null else pcm
                return complete
            }

            override fun flush() {
                pendingWrite = null
                output.flush()
            }

            override fun addListener(listener: AudioOutput.Listener) {
                listeners.add(listener)
                output.addListener(listener)
            }

            override fun removeListener(listener: AudioOutput.Listener) {
                listeners.remove(listener)
                output.removeListener(listener)
            }

            override fun release() {
                if (!resettingPosition || output.isStalled || output.audioTrack.state != AudioTrack.STATE_INITIALIZED) {
                    output.release()
                    return
                }
                output.pause()
                output.flush()
                listeners.forEach {
                    output.removeListener(it)
                    it.onReleased()
                }
                spare?.release()
                spare = output
                spareConfig = config
            }
        }
    }

    private fun createOutput(config: AudioOutputProvider.OutputConfig): AudioTrackAudioOutput {
        if (Build.VERSION.SDK_INT >= 31 && !config.isOffload && !config.isTunneling &&
            !config.usePlaybackParameters && Util.isEncodingLinearPcm(config.encoding)
        ) {
            val frameBytes = Util.getPcmFrameSize(config.encoding, Integer.bitCount(config.channelMask))
            val bytes = (config.sampleRate / 10) * frameBytes
            if (bytes in 1 until config.bufferSize) {
                // Request an interactive streaming buffer. AudioFlinger can enlarge it for
                // the route. Retry the negotiated size if this device rejects the request.
                try {
                    val output = provider.getAudioOutput(config.buildUpon().setBufferSize(bytes).build())
                    val track = output.audioTrack
                    // Keep the active ring consistent with the size used by Media3's
                    // latency estimator, even when the mixer allocates extra capacity.
                    if (track.bufferSizeInFrames > bytes / frameBytes) track.setBufferSizeInFrames(bytes / frameBytes)
                    return output
                } catch (_: AudioOutputProvider.InitializationException) {
                    // Retry below.
                }
            }
        }
        return provider.getAudioOutput(config)
    }

    fun discardSpare() {
        spare?.release()
        spare = null
        spareConfig = null
    }

    override fun release() {
        discardSpare()
        provider.release()
    }
}
