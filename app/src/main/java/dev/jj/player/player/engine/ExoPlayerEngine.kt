package dev.jj.player.player.engine

import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlaybackException
import android.content.Context
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.VideoCapabilities
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.exoplayer.mediacodec.SynchronousMediaCodecAdapter
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jj.player.BuildConfig
import dev.jj.player.R
import dev.jj.player.media.CachedVideoDataSource
import dev.jj.player.media.HttpPageCache
import dev.jj.player.player.ui.ScrubKeyframes
import dev.jj.player.subtitle.ass.AssFontResolver
import dev.jj.player.subtitle.ass.AssMedia3Parser
import dev.jj.player.subtitle.ass.EmbeddedAssExtractorOutput
import dev.jj.player.subtitle.ass.LibassRenderWorker
import dev.jj.player.subtitle.ass.NonAssSubtitleParserFactory
import java.io.File
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

@OptIn(UnstableApi::class, ExperimentalApi::class)
internal class ExoPlayerEngine(
    private val context: Context,
    private val config: PlaybackEngineConfig
) : PlayerEngine {
    companion object {
        private const val MP4_DEPENDENCY_FLAGS = Mp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES or
            Mp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES_H265
        private const val FRAGMENTED_DEPENDENCY_FLAGS = FragmentedMp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES or
            FragmentedMp4Extractor.FLAG_READ_WITHIN_GOP_SAMPLE_DEPENDENCIES_H265

        private val playingSeekParameters = ScrubbingModeParameters.Builder()
            .setDisabledTrackTypes(emptySet())
            .setAllowSkippingMediaCodecFlush(false)
            .build()

        private class BuiltPlayer(val player: ExoPlayer, val meter: PlaybackBandwidthMeter, val renderers: PlaybackRenderers)
        private var warming: FutureTask<BuiltPlayer>? = null
        private var constructionFinished: CompletableDeferred<Unit>? = null

        // Main-looper callers share one construction until it is claimed or expires.
        fun warmPlayer(context: Context): Deferred<Unit> {
            constructionFinished?.let { return it }
            val task = FutureTask {
                val renderers = PlaybackRenderers(context.applicationContext)
                if (Build.VERSION.SDK_INT < 31) {
                    renderers.videoWarmup = DecoderWarmup().apply { start(MimeTypes.VIDEO_H264) }
                    renderers.audioWarmup = DecoderWarmup().apply { start(MimeTypes.AUDIO_AAC) }
                }
                buildPlayer(context.applicationContext, renderers)
            }
            val finished = CompletableDeferred<Unit>()
            constructionFinished = finished
            warming = task
            thread(name = "Playback construction") {
                task.run()
                finished.complete(Unit)
                Handler(Looper.getMainLooper()).postDelayed({
                    if (warming === task) {
                        warming = null
                        constructionFinished = null
                        runCatching { task.get() }.getOrNull()?.player?.release()
                    }
                }, 5_000)
            }
            return finished
        }

        private fun takePlayer(context: Context): BuiltPlayer {
            val task = warming
            warming = null
            constructionFinished = null
            return task?.let { runCatching { it.get() }.getOrNull() } ?: buildPlayer(context)
        }

        fun createPageCache(uri: Uri, agent: String?, referer: String?, manifestMimeType: String? = null): HttpPageCache? {
            val extension = uri.lastPathSegment?.substringAfterLast('.')?.lowercase()
            if (manifestMimeType != null || uri.scheme !in setOf("http", "https") || uri.userInfo != null ||
                extension !in setOf("mp4", "m4v", "mov", "mkv", "webm")
            ) return null
            return HttpPageCache(
                URL(uri.toString()),
                agent,
                referer,
                progressiveReadAhead = true,
                loopback = NetworkReadRecovery.isLoopbackHost(uri.host)
            )
        }
        @OptIn(ExperimentalApi::class)
        private fun buildPlayer(context: Context, renderers: PlaybackRenderers = PlaybackRenderers(context)): BuiltPlayer {
            val loadControl = object : DefaultLoadControl(
                DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
                5_000, 5_000, 25_000, 25_000, 16, 16, 500, 500,
                C.LENGTH_UNSET, false, false, 60_000, true, emptyMap()
            ) {
                private var cached = false
                override fun calculateTargetBufferBytes(
                    parameters: LoadControl.Parameters, selections: Array<out ExoTrackSelection?>
                ): Int {
                    cached = parameters.mediaSourceIsCached()
                    return (if (cached) 24 else 48) * 1024 * 1024
                }

                override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
                    if (cached && parameters.bufferedDurationUs >= 6_000_000) return false
                    return super.shouldContinueLoading(parameters)
                }

                private val window = androidx.media3.common.Timeline.Window()

                private fun LoadControl.Parameters.mediaSourceIsCached(): Boolean {
                    val index = timeline.getIndexOfPeriod(mediaPeriodId.periodUid)
                    if (index == C.INDEX_UNSET) return false
                    val period = timeline.getPeriod(index, scratchPeriod)
                    return timeline.getWindow(period.windowIndex, window).mediaItem.localConfiguration?.tag === CachedMedia
                }
                private val scratchPeriod = androidx.media3.common.Timeline.Period()
            }
            val meter = PlaybackBandwidthMeter(context)
            val player = ExoPlayer.Builder(context, renderers)
                .setBandwidthMeter(meter)
                .setUseLazyPreparation(false)
                .setUsePlatformDiagnostics(false)
                .setLooper(Looper.getMainLooper())
                .setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(), false)
                .experimentalSetDynamicSchedulingEnabled(true)
                .setScrubbingModeParameters(ScrubbingModeParameters.Builder()
                    .setDisabledTrackTypes(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT, C.TRACK_TYPE_METADATA))
                    .build())
                .setLoadControl(loadControl)
                .build()
            return BuiltPlayer(player, meter, renderers)
        }
    }

    private object CachedMedia

    @OptIn(UnstableApi::class, ExperimentalApi::class)
    private class PlaybackRenderers(context: Context) : DefaultRenderersFactory(context) {
        @Volatile var decoderMode: DecoderMode = DecoderMode.AUTO
        @Volatile var subtitleDelayUs: Long = 0L
        @Volatile var audioDelayUs: Long = 0L
        val startupBoost = StartupDecodeBoost()
        @Volatile var fastPollUntilMs = 0L
        val exactSeekBoost = ExactSeekBoost(SystemClock::elapsedRealtime)
        private var rateHintRejectedBy: String? = null
        // Reset and frame callbacks both run on the playback thread.
        var resetRequest: ExactSeekBoost.Request? = null
        var retainScrubAudio = false
        var seekAudioProvider: SeekAudioOutputProvider? = null
        @Volatile var volumeGain = 1f

        init {
            setMediaCodecSelector(DecoderWarmup.selectorFor { decoderMode })
            setEnableDecoderFallback(true)
        }

        override fun buildVideoRenderers(
            context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean, eventHandler: Handler, eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>
        ) {
            val builder = MediaCodecVideoRenderer.Builder(context)
                .setMediaCodecSelector(mediaCodecSelector)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                .setEnableDecoderFallback(enableDecoderFallback)
                .setEventHandler(eventHandler)
                .setEventListener(eventListener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                .experimentalSetParseAv1SampleDependencies(true)
            if (Build.VERSION.SDK_INT >= 34) {
                builder.experimentalSetEnableMediaCodecBufferDecodeOnlyFlag(true)
            }
            val primary = PlaybackVideoRenderer(builder)
            out.add(primary)
            if (decoderMode != DecoderMode.HW_PLUS && FfmpegLibrary.isAvailable()) {
                val software = FfmpegVideoRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener,
                    MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                if (decoderMode == DecoderMode.SW) {
                    out.add(out.lastIndex, software)
                } else {
                    out.add(FallbackVideoRenderer(software, primary.capabilities))
                }
            }
        }

        @OptIn(UnstableApi::class, ExperimentalApi::class)
        private inner class PlaybackVideoRenderer(builder: MediaCodecVideoRenderer.Builder) :
            MediaCodecVideoRenderer(builder) {
            private var operatingRateBoosted = false
            private var capsHintRejectedBy: String? = null
            private var configuredBurst = 0f
            private val joinFrames = SeekJoinFrames()
            private var continuedFromUs = Long.MIN_VALUE
            private var inputMime: String? = null
            private var highestTemporalId = -1

            override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
                val format = requireNotNull(formatHolder.format)
                inputMime = format.sampleMimeType
                highestTemporalId = if (inputMime == MimeTypes.VIDEO_H265) {
                    AnnexBPreroll.highestTemporalId(format.maxSubLayers, format.initializationData)
                } else -1
                return super.onInputFormatChanged(formatHolder)
            }

            override fun shouldDiscardDecoderInputBuffer(buffer: DecoderInputBuffer): Boolean {
                if (joinFrames.protectInput(buffer.timeUs)) return false
                val data = buffer.data
                val preroll = buffer.timeUs < lastResetPositionUs
                val softwareFast = !preroll && codecInfo?.hardwareAccelerated == false && playbackSpeed > 1.05f
                if (!buffer.notDependedOn() && data != null && (preroll || softwareFast) &&
                    (inputMime == MimeTypes.VIDEO_H264 || inputMime == MimeTypes.VIDEO_H265) &&
                    !buffer.isEndOfStream && !buffer.isLastSample && !buffer.isKeyFrame &&
                    !buffer.isEncrypted && !buffer.hasSupplementalData() && !hasReadStreamToEnd() &&
                    streamEndPositionUs != C.TIME_UNSET &&
                    streamEndPositionUs - (buffer.timeUs - outputStreamOffsetUs) > 100_000L &&
                    AnnexBPreroll.disposable(data, inputMime == MimeTypes.VIDEO_H265, highestTemporalId)
                ) {
                    buffer.addFlag(C.BUFFER_FLAG_NOT_DEPENDED_ON)
                }
                return super.shouldDiscardDecoderInputBuffer(buffer)
            }

            override fun getDurationToProgressUs(
                positionUs: Long,
                elapsedRealtimeUs: Long,
                codecRegisteredOnBufferAvailableListener: Boolean
            ): Long {
                val delay = super.getDurationToProgressUs(
                    positionUs, elapsedRealtimeUs, codecRegisteredOnBufferAvailableListener
                )
                val nowMs = elapsedRealtimeUs / 1_000L
                if (operatingRateBoosted && codec != null && !startupBoost.active(nowMs, exactSeekBoost.rateDeadlineMs)) {
                    return 0L // The last frame of the join may have been released inside super.render().
                }
                if (!codecRegisteredOnBufferAvailableListener && startupBoost.active(nowMs, 0L)) {
                    return minOf(delay, 1_000L)
                }
                return exactSeekBoost.progressDelayUs(
                    delay, nowMs, codecRegisteredOnBufferAvailableListener, fastPollUntilMs
                )
            }

            override fun getCodecOperatingRateV23(
                targetPlaybackSpeed: Float,
                format: Format,
                streamFormats: Array<out Format>
            ): Float {
                val media3Rate = super.getCodecOperatingRateV23(targetPlaybackSpeed, format, streamFormats)
                val info = codecInfo
                if (info != null && !info.hardwareAccelerated) return media3Rate
                val base = SeekDecoderPolicy.hardwareRate(
                    media3Rate, CODEC_OPERATING_RATE_UNSET, format.frameRate, targetPlaybackSpeed
                )
                if (codec == null) {
                    configuredBurst = 0f
                    if ((Build.VERSION.SDK_INT in 31..35 || (Build.VERSION.SDK_INT >= 36 && exactSeekBoost.hasRequest)) &&
                        info != null && info.hardwareAccelerated &&
                        info.name.startsWith("c2.") && !info.secure && !configuration.tunneling &&
                        format.drmInitData == null &&
                        info.name != rateHintRejectedBy && info.name != capsHintRejectedBy
                    ) {
                        // Negotiate the vendor-measured ceiling in configure(), where rejection is synchronous.
                        configuredBurst = measuredRate(info.capabilities?.videoCapabilities, format)
                    }
                    operatingRateBoosted = configuredBurst > base
                    return maxOf(base, configuredBurst)
                }
                // Media3 can recalculate the rate itself on a format, speed, or scrub-mode change.
                if (!operatingRateBoosted) return base
                val caps = info?.takeIf { it.hardwareAccelerated && it.name != capsHintRejectedBy }
                    ?.capabilities?.videoCapabilities
                val width = format.width
                val height = format.height
                if (width <= 0 || height <= 0 || caps == null) return base
                val boosted = try {
                    caps.getSupportedFrameRatesFor(width, height).upper.toFloat()
                } catch (_: IllegalArgumentException) {
                    return base
                }
                if (boosted <= 0f) return base
                if (info?.name == rateHintRejectedBy) return maxOf(base, boosted)
                val measured = if (configuredBurst > 0f) minOf(configuredBurst, measuredRate(caps, format)) else 0f
                return SeekDecoderPolicy.boostedRate(base, maxOf(boosted, measured), Build.VERSION.SDK_INT >= 36)
            }

            override fun onCodecInitialized(
                name: String, configuration: MediaCodecAdapter.Configuration,
                initializedTimestampMs: Long, initializationDurationMs: Long
            ) {
                super.onCodecInitialized(name, configuration, initializedTimestampMs, initializationDurationMs)
                if (configuredBurst > 0f) {
                    val format = configuration.mediaFormat
                    configuredBurst = if (format.containsKey(MediaFormat.KEY_OPERATING_RATE)) {
                        val applied = runCatching { format.getFloat(MediaFormat.KEY_OPERATING_RATE) }.getOrNull() ?: 0f
                        minOf(configuredBurst, applied)
                    } else 0f
                    if (configuredBurst == 0f || Build.VERSION.SDK_INT >= 36) operatingRateBoosted = false
                }
            }

            private fun measuredRate(caps: VideoCapabilities?, format: Format): Float {
                if (caps == null || format.width <= 0 || format.height <= 0) return 0f
                return try {
                    val measured = caps.getAchievableFrameRatesFor(format.width, format.height)
                    SeekDecoderPolicy.measuredBurst(measured?.upper?.toFloat())
                } catch (_: IllegalArgumentException) {
                    0f
                }
            }

            override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
                super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
                continuedFromUs = if (sampleStreamIsResetToKeyFrame) Long.MIN_VALUE else positionUs
                joinFrames.reset(positionUs, codecInputFormat?.frameRate ?: -1f)
                resetRequest = exactSeekBoost.onReset((positionUs - streamOffsetUs) / 1_000)
            }

            override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                val boost = startupBoost.active(elapsedRealtimeUs / 1_000L, exactSeekBoost.rateDeadlineMs)
                if (codec != null && boost != operatingRateBoosted) {
                    operatingRateBoosted = boost
                    try {
                        updateCodecOperatingRate()
                    } catch (failure: RuntimeException) {
                        if (!boost || !failure.isCodecHintRejection()) throw failure
                        rateHintRejectedBy = codecInfo?.name
                        try {
                            updateCodecOperatingRate()
                        } catch (retry: RuntimeException) {
                            if (!retry.isCodecHintRejection()) throw retry
                            capsHintRejectedBy = codecInfo?.name
                        }
                    }
                }
                super.render(positionUs, elapsedRealtimeUs)
            }

            override fun processOutputBuffer(
                positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?,
                bufferIndex: Int, bufferFlags: Int, sampleCount: Int, bufferPresentationTimeUs: Long,
                isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format
            ): Boolean {
                // A buffer already dequeued before a continuation carries its old decode-only flag.
                return super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex,
                    bufferFlags, sampleCount, bufferPresentationTimeUs,
                    isDecodeOnlyBuffer || bufferPresentationTimeUs < continuedFromUs, isLastBuffer, format)
            }

            override fun shouldDropOutputBuffer(earlyUs: Long, elapsedRealtimeUs: Long, isLastBuffer: Boolean): Boolean {
                if (joinFrames.protectOutput(earlyUs)) return false
                val info = codecInfo
                if (info != null && !info.hardwareAccelerated) {
                    return SeekDecoderPolicy.shouldDropSoftwareOutput(earlyUs, isLastBuffer, playbackSpeed)
                }
                return super.shouldDropOutputBuffer(earlyUs, elapsedRealtimeUs, isLastBuffer)
            }

            override fun renderOutputBufferV21(codec: MediaCodecAdapter, index: Int, presentationTimeUs: Long, releaseTimeNs: Long) {
                super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs)
                joinFrames.rendered()
            }

            override fun onDisabled() {
                super.onDisabled()
                exactSeekBoost.clear(resetRequest)
                resetRequest = null
                operatingRateBoosted = false
            }

            override fun onReset() {
                super.onReset()
                exactSeekBoost.clear(resetRequest)
                resetRequest = null
                operatingRateBoosted = false
            }
        }

        private fun RuntimeException.isCodecHintRejection() =
            this is IllegalArgumentException || this is android.media.MediaCodec.CodecException

        @Volatile var videoWarmup: DecoderWarmup? = null
        @Volatile var audioWarmup: DecoderWarmup? = null

        // Our flat SurfaceView has no camera-motion or timed metadata consumer.
        override fun buildCameraMotionRenderers(context: Context, extensionRendererMode: Int, out: ArrayList<Renderer>) = Unit
        override fun buildMetadataRenderers(
            context: Context, output: MetadataOutput, outputLooper: Looper, extensionRendererMode: Int,
            out: ArrayList<Renderer>
        ) = Unit

        override fun buildTextRenderers(
            context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int,
            out: ArrayList<Renderer>
        ) {
            val base = ArrayList<Renderer>()
            super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, base)
            base.forEach { renderer ->
                out.add(DelayedTextRenderer(renderer) { subtitleDelayUs })
            }
        }

        override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory {
            val defaultFactory = super.getCodecAdapterFactory()
            return MediaCodecAdapter.Factory { config ->
                val isVideo = config.mediaFormat.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                val reservation = if (isVideo) videoWarmup else audioWarmup
                val allocated = if (config.crypto == null) reservation?.take(config.codecInfo.name) else null
                val factory = if (allocated == null) defaultFactory else object : SynchronousMediaCodecAdapter.Factory() {
                    private var initial: android.media.MediaCodec? = allocated
                    override fun createCodec(configuration: MediaCodecAdapter.Configuration): android.media.MediaCodec {
                        return initial?.also { initial = null } ?: super.createCodec(configuration)
                    }
                }
                val format = config.mediaFormat
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !isVideo ||
                    !config.codecInfo.hardwareAccelerated
                ) return@Factory factory.createAdapter(config)

                val lowLatency = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    config.codecInfo.capabilities?.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency) == true
                if (lowLatency) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 0)
                val setPriority = !format.containsKey(MediaFormat.KEY_PRIORITY)
                if (setPriority) format.setInteger(MediaFormat.KEY_PRIORITY, 0)
                try {
                    return@Factory factory.createAdapter(config)
                } catch (error: RuntimeException) {
                    if (error !is IllegalArgumentException && error !is android.media.MediaCodec.CodecException) throw error
                    Log.w("JJExoPlayback", "Decoder rejected latency hints", error)
                }
                if (format.containsKey(MediaFormat.KEY_OPERATING_RATE)) {
                    rateHintRejectedBy = config.codecInfo.name
                    format.removeKey(MediaFormat.KEY_OPERATING_RATE)
                }
                if (lowLatency) format.removeKey(MediaFormat.KEY_LOW_LATENCY)
                if (setPriority) format.removeKey(MediaFormat.KEY_PRIORITY)
                factory.createAdapter(config)
            }
        }

        override fun buildAudioRenderers(
            context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: Handler,
            eventListener: AudioRendererEventListener, out: ArrayList<Renderer>
        ) {
            if (extensionRendererMode == EXTENSION_RENDERER_MODE_OFF) {
                out.add(PlaybackAudioRenderer(context, getCodecAdapterFactory(), mediaCodecSelector,
                    enableDecoderFallback, eventHandler, eventListener, audioSink))
            } else {
                super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector,
                    enableDecoderFallback, audioSink, eventHandler, eventListener, out)
            }
            if (FfmpegLibrary.isAvailable()) out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
        }

        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enablePlaybackParams: Boolean): AudioSink {
            val provider = SeekAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context)
                .setAudioOffloadSupportProvider { _, _ -> AudioOffloadSupport.DEFAULT_UNSUPPORTED }
                .setAudioTrackBufferSizeProvider(DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(40_000)
                    .setMaxPcmBufferDurationUs(100_000)
                    .setPcmBufferMultiplicationFactor(1)
                    .build())
                .setAudioTrackBuilderModifier { builder, output ->
                    if (!output.isOffload && !output.isTunneling &&
                        androidx.media3.common.util.Util.isEncodingLinearPcm(output.encoding)
                    ) {
                        builder.setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    }
                }
                .build()) { volumeGain }
            seekAudioProvider = provider
            val sink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enablePlaybackParams)
                .setAudioOutputProvider(provider)
                .build()
            return object : ForwardingAudioSink(sink) {
                override fun handleBuffer(
                    buffer: ByteBuffer,
                    presentationTimeUs: Long,
                    encodedAccessUnitCount: Int
                ): Boolean {
                    val delay = audioDelayUs
                    val shifted = if (delay == 0L || presentationTimeUs == C.TIME_UNSET) {
                        presentationTimeUs
                    } else {
                        (presentationTimeUs + delay).coerceAtLeast(0L)
                    }
                    return sink.handleBuffer(buffer, shifted, encodedAccessUnitCount)
                }

                override fun flush() {
                    provider.resettingPosition = true
                    try {
                        sink.flush()
                    } finally {
                        provider.resettingPosition = false
                    }
                }

                override fun reset() {
                    provider.resettingPosition = retainScrubAudio
                    try {
                        if (!provider.resettingPosition) provider.discardSpare()
                        sink.reset()
                    } finally {
                        provider.resettingPosition = false
                    }
                }
            }
        }
    }
    private var built = takePlayer(context)
    private val player get() = built.player
    private val mutableState = MutableStateFlow(PlayerState())
    override val state = mutableState.asStateFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var host: PlaybackVideoLayout? = null
    private var output: PlaybackVideoLayout.PrimarySurface? = null
    // Assigned immediately before open on the main looper, consumed by that open only.
    internal var primedCache: HttpPageCache? = null
    private var cache: HttpPageCache? = null
    private lateinit var keyframes: ScrubKeyframes
    val firstFrame = MutableStateFlow(false)
    private var prefetched = false
    private val skipPrefetch = SkipPrefetch()
    private var skipDeltaMs = 10_000L
    private var abRepeat: Pair<Long, Long>? = null
    private var abLoopMessage: PlayerMessage? = null
    private var frameStepScrubbing = false
    private val finishFrameStep = Runnable { endFrameStepScrub() }
    private data class ExternalSubtitle(val playbackUri: Uri, val sourceUri: Uri?, val label: String, val mimeType: String)
    private var networkFontUris: List<Uri>? = null
    private var externalSubtitles: List<ExternalSubtitle> = emptyList()
    private var deferredSubtitles: List<ExternalSubtitle> = emptyList()
    private var pendingSelectExternalSubtitle = false
    private var activeSubtitleDataSource: DataSource.Factory? = null
    private var activeVideoSourceBuilder: ((Boolean, Long) -> MediaSource)? = null
    private val subtitleParserFactory = DefaultSubtitleParserFactory()
    private var assFonts: AssFontResolver? = null
    private var nativeAss: LibassRenderWorker? = null
    private var selectedAssKey: String? = null
    private var awaitingResumeChoice = false
    private val networkRecovery = NetworkReadRecovery()
    private var swAttempted = false
    private var failurePositionMs: Long? = null
    private val reconnect = Runnable { reloadMediaSourcePreservingPosition(forceDecoderReinit = true) }
    private val startAnchorPrefetch = Runnable {
        val pages = cache ?: return@Runnable
        if (prefetched || scrubPlayback.isActive || !player.isPlaying) return@Runnable
        val offsets = keyframes.sampleOffsets()
        if (offsets.isNotEmpty()) {
            prefetched = true
            pages.prefetch(offsets)
        }
    }
    private var retryWithoutPageCache: (() -> Unit)? = null
    private val scrubPlayback = ScrubPlayback(
        pause = { player.pause() },
        play = { player.play() },
        setScrubbing = { enabled ->
            if (enabled) {
                built.renderers.fastPollUntilMs = Long.MAX_VALUE
            } else {
                built.renderers.fastPollUntilMs = if (built.renderers.exactSeekBoost.hasRequest) 0L
                    else SystemClock.elapsedRealtime() + 450
                handler.removeCallbacks(settleScrub)
            }
            if (Build.VERSION.SDK_INT >= 35) {
                output?.frame?.requestedFrameRate = if (enabled) View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                    else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
            }
            val renderers = built.renderers
            player.createMessage { _, _ -> renderers.retainScrubAudio = enabled }.send()
            cache?.scrubbing = enabled
            player.setScrubbingModeEnabled(enabled)
        },
        seek = ::seekTo
    )
    @Volatile private var awaitingSettledFrame = false
    private val settleScrub: Runnable = Runnable {
        scrubPlayback.settle()
        awaitingSettledFrame = scrubPlayback.settledTargetMs != null
        prepareSettledAudio()
    }

    private fun prepareSettledAudio() {
        if (!awaitingSettledFrame) return
        val frame = scrubFrame ?: return
        val fps = player.videoFormat?.frameRate?.takeIf { it > 0 } ?: 30f
        scrubPlayback.prepareAudioIfSettled(frame.positionMs, (1_000 / fps).toLong() + 1)
        awaitingSettledFrame = scrubPlayback.settledTargetMs != null && player.isScrubbingModeEnabled
    }
    private var volumePercent = 100
    @Volatile private var benchScrubbing = false
    @Volatile private var liveFrameMs = C.TIME_UNSET
    private data class ScrubFrame(val positionMs: Long, val timeMs: Long)
    @Volatile private var scrubFrame: ScrubFrame? = null
    private var observedFrame: ScrubFrame? = null
    @Volatile private var benchAwaitingResume = false
    @Volatile private var benchSeekSeq = 0
    @Volatile private var benchPostFramesRemaining = 0
    private var resumeOnForeground = false
    private val playbackRequested get() = if (scrubPlayback.isActive) scrubPlayback.willResume else player.playWhenReady
    private var decoderName: String? = null
    private val sampler = PlaybackDiagnosticsSampler()
    private var lastSampleMs = 0L
    private var liveHudVisible = false
    private var preferredAudio: Int? = null
    private var preferredText: Int? = null

    fun setLiveHudVisible(visible: Boolean) {
        if (liveHudVisible == visible) return
        liveHudVisible = visible
        if (visible) publish()
    }

    private val tick = object : Runnable {
        override fun run() {
            publish(periodic = true)
            val pages = cache
            if (pages != null && !scrubPlayback.isActive && player.isPlaying) {
                val ranges = skipPrefetch.ranges(currentPositionMs(), player.duration, skipDeltaMs) { target ->
                    keyframes.seekRange(target, fast = false)
                }
                if (ranges.isNotEmpty()) pages.prefetchRanges(ranges)
            }
            handler.postDelayed(this, 250)
        }
    }

    private val resyncSeek = Runnable {
        if (state.value.uri != null && player.playbackState != Player.STATE_IDLE && !scrubPlayback.isActive) {
            seekTo(currentPositionMs(), fast = false)
        }
    }

    init { bindPlayer() }

    private fun bindPlayer() {
        val renderers = built.renderers
        player.setVideoFrameMetadataListener { presentationTimeUs, releaseTimeNs, format, _ ->
            val ptsMs = presentationTimeUs / 1_000L
            renderers.exactSeekBoost.onFrame(renderers.resetRequest, ptsMs,
                (1_000f / (format.frameRate.takeIf { it > 0 } ?: 30f)).toLong() + 1,
                joiningPlayback = renderers.fastPollUntilMs != Long.MAX_VALUE)
            liveFrameMs = ptsMs
            if (built.renderers.fastPollUntilMs == Long.MAX_VALUE) {
                scrubFrame = ScrubFrame(ptsMs, SystemClock.elapsedRealtime())
                if (awaitingSettledFrame) handler.post { prepareSettledAudio() }
            }
            if (BuildConfig.DEBUG) {
                val now = SystemClock.elapsedRealtime()
                if (benchScrubbing) {
                    Log.d("JJScrubBench", "frame pts=$ptsMs t=$now")
                } else {
                    if (benchAwaitingResume) {
                        benchAwaitingResume = false
                        Log.d("JJScrubBench", "resumed pts=$ptsMs t=$now")
                    }
                    if (benchPostFramesRemaining > 0) {
                        benchPostFramesRemaining--
                        val releaseLeadMs = (releaseTimeNs - System.nanoTime()) / 1_000_000L
                        Log.d("JJSeekStartBench", "frame seq=$benchSeekSeq pts=$ptsMs t=$now rel=$releaseLeadMs")
                    }
                }
            }
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(config.audioLanguage.ifBlank { null })
            .setPreferredTextLanguage(config.subtitleLanguage.ifBlank { null })
            .build()
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String,
                initializedTimestampMs: Long, initializationDurationMs: Long
            ) {
                this@ExoPlayerEngine.decoderName = decoderName
                Log.i("JJExoPlayback", "Primary video decoder: $decoderName")
            }
        })
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                failurePositionMs = recoveryPosition()
                val retry = retryWithoutPageCache
                if (retry != null && error.errorCode in setOf(
                        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                    )
                ) {
                    retryWithoutPageCache = null
                    Log.w("JJExoPlayback", "Retrying HTTP playback without page cache after ${error.errorCodeName}", error)
                    retry()
                    return
                }
                val rendererError = error as? ExoPlaybackException
                val video = rendererError?.rendererFormat?.sampleMimeType?.let(MimeTypes::isVideo)
                    ?: (rendererError?.rendererName?.contains("Video", ignoreCase = true) == true)
                if (video && PlaybackRecovery.isDecoderError(error.errorCode) && switchToSoftware()) return
                val uri = state.value.uri
                if (uri?.scheme in setOf("http", "https", "rtsp") && PlaybackRecovery.isTransientIo(error)) {
                    val position = networkRecovery.resumePosition(recoveryPosition(), state.value.durationMs)
                    val attempt = networkRecovery.nextAttempt(position)
                    val loopback = NetworkReadRecovery.isLoopbackHost(uri?.host)
                    if (attempt != null) {
                        failurePositionMs = attempt.positionMs
                        mutableState.update { it.copy(isPlaying = false, isBuffering = true, positionMs = attempt.positionMs) }
                        notice(R.string.network_playback_reconnecting, attempt.number, NetworkReadRecovery.MAX_ATTEMPTS)
                        handler.removeCallbacks(reconnect)
                        handler.postDelayed(reconnect, attempt.delayMs(loopback))
                        return
                    }
                    if (loopback) {
                        fail(context.getString(R.string.loopback_stream_interrupted, error.errorCodeName))
                        return
                    }
                }
                fail(context.getString(R.string.playback_failure, error.errorCodeName))
            }
            override fun onCues(cueGroup: CueGroup) {
                if (!state.value.subtitlesExplicitlyDisabled) output?.showCues(cueGroup.cues)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                output?.requestAssFrame()
                if (BuildConfig.DEBUG && benchPostFramesRemaining > 0) {
                    Log.d(
                        "JJSeekStartBench",
                        "state seq=$benchSeekSeq playing=$isPlaying state=${player.playbackState} pos=${player.currentPosition} t=${SystemClock.elapsedRealtime()}"
                    )
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (BuildConfig.DEBUG && benchPostFramesRemaining > 0) {
                    Log.d(
                        "JJSeekStartBench",
                        "state seq=$benchSeekSeq playing=${player.isPlaying} state=$playbackState pos=${player.currentPosition} t=${SystemClock.elapsedRealtime()}"
                    )
                }
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                output?.invalidateAssPosition()
                skipPrefetch.resetPosition()
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) = updateVideoSize(videoSize)
            override fun onRenderedFirstFrame() {
                built.renderers.startupBoost.finish()
                if (!firstFrame.value) abRepeat?.let { warmSeekGop(it.first) }
                firstFrame.value = true
                val isLoopback = NetworkReadRecovery.isLoopbackHost(state.value.uri?.host)
                if (!prefetched && cache != null && !isLoopback) {
                    // Defer full-file anchor prefetch so initial playback and SW decode stabilize first.
                    handler.removeCallbacks(startAnchorPrefetch)
                    handler.postDelayed(startAnchorPrefetch, 2_500L)
                }
            }
            override fun onEvents(player: Player, events: Player.Events) = publish()
            override fun onTracksChanged(tracks: Tracks) {
                routeAss(ExoSubtitleSupport.selectedAssKey(tracks, state.value.subtitlesExplicitlyDisabled))
                if (tracks.groups.isEmpty()) return
                val video = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                if (video != null) {
                    val selected = (0 until video.length).firstOrNull(video::isTrackSelected)
                    val format = selected?.let(video::getTrackFormat)
                    if (format != null && format.width > 0 && format.height > 0) {
                        val ratio = format.width * format.pixelWidthHeightRatio / format.height
                        output?.frame?.setAspectRatio(if (format.rotationDegrees % 180 == 0) ratio else 1f / ratio)
                    }
                }
                if (tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) {
                    if (built.renderers.decoderMode == DecoderMode.HW_PLUS && switchToSoftware()) return
                    fail(context.getString(R.string.unsupported_video))
                    return
                }
                if (tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                    if (!tracks.containsType(C.TRACK_TYPE_VIDEO)) {
                        fail(context.getString(R.string.unsupported_audio))
                        return
                    }
                    notice(R.string.unsupported_audio)
                }
                preferredAudio?.let { selectAudioTrack(it) }
                preferredText?.let { selectSubtitleTrack(it) }
                if (pendingSelectExternalSubtitle && preferredText == null && !state.value.subtitlesExplicitlyDisabled) {
                    val extIndex = tracks(C.TRACK_TYPE_TEXT).indexOfFirst { (group, index) ->
                        group.getTrackFormat(index).id?.startsWith("ext:") == true
                    }
                    if (extIndex >= 0) {
                        pendingSelectExternalSubtitle = false
                        selectSubtitleTrack(extIndex)
                    }
                }
                preferredAudio = null
                preferredText = null
                mutableState.update {
                    it.copy(
                        audioTracks = trackInfo(C.TRACK_TYPE_AUDIO),
                        subtitleTracks = subtitleTrackInfo(),
                        videoTracks = trackInfo(C.TRACK_TYPE_VIDEO)
                    )
                }
            }
        })
    }

    private fun publish(periodic: Boolean = false) {
        if (state.value.uri == null || failurePositionMs != null) return
        val livePosMs = currentPositionMs()
        if (player.isPlaying) networkRecovery.onPlaybackTime(livePosMs)
        if (periodic && !liveHudVisible) return
        val format = player.videoFormat
        val now = SystemClock.elapsedRealtime()
        var diagnostics = state.value.diagnostics
        if (liveHudVisible && now - lastSampleMs >= 1_000) {
            lastSampleMs = now
            val counts = player.videoDecoderCounters?.let {
                it.ensureUpdated()
                VideoFrameCounts(it.queuedInputBufferCount, it.renderedOutputBufferCount, it.droppedBufferCount)
            }
            diagnostics = sampler.sample(now, android.os.Process.getElapsedCpuTime(), counts,
                ActiveVideoModules(decoderName, "ExoPlayer / SurfaceView"), null,
                player.isPlaying, format?.frameRate?.takeIf { it > 0 }?.toDouble())
        }
        val duration = player.duration.coerceAtLeast(0)
        val playing = player.isPlaying
        val seekable = player.isCurrentMediaItemSeekable
        val buffering = player.playbackState == Player.STATE_BUFFERING
        val ended = !scrubPlayback.isActive && player.playbackState == Player.STATE_ENDED
        val meta = format?.let { f -> VideoTrackMeta(f.sampleMimeType, f.width, f.height,
            (f.frameRate * 1000).roundToInt(), 1000) }
        mutableState.update {
            it.copy(
                isPlaying = playing,
                positionMs = if (liveHudVisible || !playing) livePosMs else it.positionMs,
                durationMs = duration, isSeekable = seekable,
                isBuffering = buffering,
                ended = ended, diagnostics = diagnostics,
                videoMeta = meta
            )
        }
    }

    override fun open(
        uri: Uri, title: String, startPositionMs: Long, decoderMode: DecoderMode, aspectMode: AspectMode,
        playbackRate: Float, subtitleUris: List<Uri>, subtitleLabels: List<String>, selectFirstSubtitle: Boolean,
        preferredAudioTrackId: Int?, preferredSubtitleTrackId: Int?, spuDelayUs: Long, audioDelayUs: Long,
        externalSubtitleUri: Uri?, httpUserAgent: String?, httpReferer: String?, subtitleSourceUris: List<Uri>, autoPlay: Boolean,
        manifestMimeType: String?
    ) {
        if (state.value.uri != null) stop()
        setAbRepeat(null, null)
        networkFontUris = null
        assFonts = AssFontResolver(config.subtitleFontDirectory?.let { File(it, "font.ttf") }, uri) {
            output?.invalidateAssFonts()
        }
        output?.let(::configureAssOverlay)
        configureDecoder(decoderMode)
        built.renderers.subtitleDelayUs = spuDelayUs
        built.renderers.audioDelayUs = audioDelayUs
        built.renderers.volumeGain = if (volumePercent > 100) volumePercent / 100f else 1f
        preferredAudio = preferredAudioTrackId
        preferredText = preferredSubtitleTrackId
        externalSubtitles = parseExternalSubtitles(subtitleUris, subtitleLabels, externalSubtitleUri, subtitleSourceUris)
        pendingSelectExternalSubtitle = externalSubtitles.isNotEmpty() && selectFirstSubtitle && preferredSubtitleTrackId != -1
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, preferredSubtitleTrackId == -1).build()
        mutableState.value = PlayerState(uri = uri, title = title, aspectMode = aspectMode, playbackRate = playbackRate,
            requestedDecoderMode = decoderMode, subtitlesExplicitlyDisabled = preferredSubtitleTrackId == -1,
            positionMs = startPositionMs, spuDelayUs = spuDelayUs, audioDelayUs = audioDelayUs,
            externalSubtitleUri = if (subtitleUris.isEmpty()) externalSubtitleUri else externalSubtitles.firstOrNull()?.sourceUri)
        if (externalSubtitles.size < subtitleUris.size) notice(R.string.unsupported_subtitles)
        applyAspect()
        val agent = httpUserAgent ?: config.userAgent.ifBlank { null }
        val http = DefaultHttpDataSource.Factory().setUserAgent(agent)
        if (httpReferer != null) http.setDefaultRequestProperties(mapOf("Referer" to httpReferer))
        val extension = uri.lastPathSegment?.substringAfterLast('.')?.lowercase()
        val pages = primedCache ?: createPageCache(uri, agent, httpReferer, manifestMimeType)?.also { it.warmFirstPage() }
        primedCache = null
        cache = pages
        val directDataSource = DefaultDataSource.Factory(context, http)
        activeSubtitleDataSource = directDataSource
        Log.d("JJStartup", "Opening media")
        val videoWarmup = if (Build.VERSION.SDK_INT < 31) built.renderers.videoWarmup ?: DecoderWarmup() else null
        val audioWarmup = if (Build.VERSION.SDK_INT < 31) built.renderers.audioWarmup ?: DecoderWarmup() else null
        built.renderers.videoWarmup = videoWarmup
        built.renderers.audioWarmup = audioWarmup
        val onTrackFormat: (Int, Format) -> Unit = { type, format ->
            if (type == C.TRACK_TYPE_AUDIO) {
                audioWarmup?.start(format)
            } else {
                videoWarmup?.start(format, built.renderers.decoderMode)
                if (format.width > 0 && format.height > 0) {
                    handler.post {
                        if (state.value.uri == uri && !firstFrame.value && player.videoFormat == null) {
                            val ratio = format.width * format.pixelWidthHeightRatio / format.height
                            output?.frame?.setAspectRatio(if (format.rotationDegrees % 180 == 0) ratio else 1f / ratio)
                        }
                    }
                }
            }
        }
        fun newKeyframes(worker: LibassRenderWorker, onMap: ((ScrubKeyframes) -> Unit)?) = when (extension) {
            "mp4", "m4v", "mov" -> ScrubKeyframes(ExtractorsFactory {
                val subtitles = DefaultSubtitleParserFactory()
                arrayOf(
                    Mp4Extractor(subtitles, MP4_DEPENDENCY_FLAGS),
                    FragmentedMp4Extractor(subtitles, FRAGMENTED_DEPENDENCY_FLAGS)
                )
            }, onInitialTrackFormat = onTrackFormat, onSeekMap = onMap)
            "mkv", "webm" -> ScrubKeyframes(ExtractorsFactory {
                arrayOf<androidx.media3.extractor.Extractor>(MatroskaExtractor(NonAssSubtitleParserFactory))
            }, { EmbeddedAssExtractorOutput(it, worker) }, onTrackFormat, onMap)
            else -> ScrubKeyframes(
                DefaultExtractorsFactory().setSubtitleParserFactory(NonAssSubtitleParserFactory)
                    .setMp4ExtractorFlags(MP4_DEPENDENCY_FLAGS)
                    .setFragmentedMp4ExtractorFlags(FRAGMENTED_DEPENDENCY_FLAGS),
                { EmbeddedAssExtractorOutput(it, worker) },
                onTrackFormat, onMap
            )
        }
        val videoBuilder: (Boolean, Long) -> MediaSource = { useCache, position ->
            val currentPages = if (useCache) cache else null
            closeNativeAss()
            val worker = LibassRenderWorker(context.applicationContext, uri,
                externalSubtitles.flatMap { listOfNotNull(it.playbackUri, it.sourceUri) },
                config.subtitleFontDirectory?.let(::File), networkFontUris, agent, httpReferer) {
                output?.nativeTrack(nativeAss, selectedAssKey)
            }
            nativeAss = worker
            keyframes = newKeyframes(worker, if (currentPages != null && position > 0L) {
                { index ->
                    index.seekRange(position, fast = false)?.let { range ->
                        currentPages.warmSeekRange(range.first, range.last, startup = true)
                    }
                }
            } else null)
            val source = if (currentPages == null) directDataSource
                else DataSource.Factory { CachedVideoDataSource(currentPages) }
            val item = MediaItem.Builder().setUri(uri).setMimeType(manifestMimeType).setTag(if (currentPages != null) CachedMedia else null).build()
            if (uri.scheme != "rtsp" && manifestMimeType == null && extension in setOf("mp4", "m4v", "mov", "mkv", "webm")) {
                ProgressiveMediaSource.Factory(source, keyframes)
                    .setContinueLoadingCheckIntervalBytes(512 * 1024)
                    .createMediaSource(item)
            } else {
                built.meter.enableEstimates()
                DefaultMediaSourceFactory(source, keyframes).createMediaSource(item)
            }
        }
        activeVideoSourceBuilder = videoBuilder
        val media = wrapWithSubtitles(videoBuilder(pages != null, startPositionMs))
        retryWithoutPageCache = if (pages != null) {
            {
                cache?.close()
                cache = null
                val position = recoveryPosition()
                failurePositionMs = null
                val directMedia = wrapWithSubtitles(videoBuilder(false, position))
                player.setMediaSource(directMedia, position)
                boostStartup(position)
                abRepeat?.let { setAbRepeat(it.first, it.second) }
                player.prepare()
            }
        } else null
        player.volume = volumePercent.coerceAtMost(100) / 100f
        player.setMediaSource(media, startPositionMs.coerceAtLeast(0))
        player.setPlaybackSpeed(playbackRate)
        player.setSeekParameters(SeekParameters.EXACT)
        player.playWhenReady = autoPlay
        boostStartup(startPositionMs)
        player.prepare()
        handler.post(tick)
    }

    private fun parseExternalSubtitles(
        uris: List<Uri>,
        labels: List<String>,
        sourceUri: Uri?,
        sources: List<Uri>
    ): List<ExternalSubtitle> {
        if (uris.isEmpty()) return emptyList()
        return uris.mapIndexedNotNull { index, subUri ->
            val mime = ExoSubtitleSupport.mimeTypeFor(subUri) ?: return@mapIndexedNotNull null
            val source = sources.getOrNull(index) ?: sourceUri.takeIf { index == 0 } ?: subUri
            val label = ExoSubtitleSupport.labelFor(subUri, source, labels.getOrNull(index), index)
            ExternalSubtitle(subUri, source, label, mime)
        }
    }

    private fun wrapWithSubtitles(videoSource: MediaSource): MediaSource {
        if (externalSubtitles.isEmpty()) return videoSource
        val dataSource = activeSubtitleDataSource ?: return videoSource
        val worker = nativeAss
        val subtitleSources = externalSubtitles.mapIndexed { index, sub ->
            val format = Format.Builder()
                .setId("ext:$index")
                .setSampleMimeType(sub.mimeType)
                .setLabel(sub.label)
                .setSelectionFlags(if (index == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
            val extractors = ExtractorsFactory {
                val parser = if (sub.mimeType == MimeTypes.TEXT_SSA) {
                    AssMedia3Parser(sub.sourceUri?.toString(), onScript = { worker?.script("ext:$index", it) })
                } else {
                    OverlappingSubtitleParser(subtitleParserFactory.create(format))
                }
                arrayOf(DelayedSubtitleExtractor(parser, format) { built.renderers.subtitleDelayUs })
            }
            ProgressiveMediaSource.Factory(dataSource, extractors)
                .createMediaSource(MediaItem.fromUri(sub.playbackUri))
        }
        return MergingMediaSource(videoSource, *subtitleSources.toTypedArray())
    }

    private fun boostStartup(positionMs: Long) {
        built.renderers.startupBoost.start(positionMs, SystemClock.elapsedRealtime())
    }

    private fun reloadMediaSourcePreservingPosition(forceDecoderReinit: Boolean = false) {
        val builder = activeVideoSourceBuilder ?: return
        if (state.value.uri == null || (failurePositionMs != null && !forceDecoderReinit)) return
        val position = recoveryPosition()
        failurePositionMs = null
        preferredAudio = state.value.audioTracks.firstOrNull { it.isSelected }?.id ?: preferredAudio
        if (position > 0L) warmSeekGop(position)
        val media = wrapWithSubtitles(builder(cache != null, position))
        if (forceDecoderReinit) player.stop()
        player.setMediaSource(media, position)
        boostStartup(position)
        abRepeat?.let { setAbRepeat(it.first, it.second) }
        player.prepare()
    }

    override fun attachVideoLayout(layout: PlaybackVideoLayout) {
        if (host === layout) return
        detachVideoLayout()
        host = layout
        val surface = layout.preparePrimary()
        surface.applySubtitleStyle(config)
        configureAssOverlay(surface)
        output = surface
        player.setVideoSurfaceView(surface.video)
        if (!state.value.subtitlesExplicitlyDisabled) surface.showCues(player.currentCues.cues)
        surface.nativeTrack(nativeAss, selectedAssKey)
        updateVideoSize(player.videoSize)
        applyAspect()
    }

    private fun configureAssOverlay(surface: PlaybackVideoLayout.PrimarySurface) {
        surface.configureAss(
            assFonts,
            { player.currentPosition * 1_000 - built.renderers.subtitleDelayUs },
            { player.isPlaying }
        )
    }

    private fun updateVideoSize(size: VideoSize) {
        output?.storageSize(size.width, size.height)
        output?.frame?.setAspectRatio(if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 0f)
    }

    override fun detachVideoLayout() {
        output?.let { player.clearVideoSurfaceView(it.video) }
        host?.removePrimary()
        output = null
        host = null
    }

    private fun routeAss(key: String?) {
        if (key != selectedAssKey) output?.showCues(emptyList())
        selectedAssKey = key
        nativeAss?.select(key)
        output?.nativeTrack(nativeAss, key)
    }

    private fun closeNativeAss() {
        output?.showCues(emptyList())
        routeAss(null)
        nativeAss?.close()
        nativeAss = null
    }

    override fun onBackground(keepAudioPlaying: Boolean) {
        endFrameStepScrub()
        val wasPlaying = playbackRequested
        scrubPlayback.end(resumePlayback = keepAudioPlaying)
        if (!keepAudioPlaying) {
            pause()
            resumeOnForeground = wasPlaying &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        }
        detachVideoLayout()
    }

    override fun onForeground(layout: PlaybackVideoLayout) {
        attachVideoLayout(layout)
        if (resumeOnForeground) play()
        resumeOnForeground = false
    }

    override fun currentPositionMs() = failurePositionMs ?: player.currentPosition.coerceAtLeast(0L)

    fun holdForResumeChoice() {
        awaitingResumeChoice = true
    }

    fun acceptResumeChoice(fromBeginning: Boolean) {
        awaitingResumeChoice = false
        if (fromBeginning) seekTo(0L)
        play()
    }

    override fun play() {
        if (awaitingResumeChoice) return
        endFrameStepScrub()
        if (!scrubPlayback.isActive) player.play()
    }
    override fun pause() {
        resumeOnForeground = false
        scrubPlayback.cancelResume()
        player.pause()
    }
    override fun togglePlayPause() = if (playbackRequested) pause() else play()
    override fun seekTo(positionMs: Long, fast: Boolean) {
        if (awaitingResumeChoice) return
        val target = positionMs.coerceAtLeast(0L)
        networkRecovery.onSeek(target)
        if (failurePositionMs != null) {
            failurePositionMs = target
            mutableState.update { it.copy(positionMs = target) }
        }
        val current = currentPositionMs()
        val currentSync = if (!fast && !scrubPlayback.isActive && target > current) {
            videoSyncSamples(current)?.precedingMs
        } else {
            null
        }
        val sameGop = currentSync != null && videoSyncSamples(target)?.precedingMs == currentSync
        val continuePlaying = sameGop && player.isPlaying && !player.isScrubbingModeEnabled
        if (sameGop && !player.playWhenReady) {
            warmSeekGop(target)
            beginFrameStepScrub()
        } else {
            endFrameStepScrub()
            if (fast) {
                cache?.let { pages -> keyframes.seekOffset(target, fast)?.let(pages::warmSeek) }
            } else {
                warmSeekGop(target)
            }
        }
        if (continuePlaying) {
            val previous = player.scrubbingModeParameters
            player.setScrubbingModeParameters(playingSeekParameters)
            player.setScrubbingModeEnabled(true)
            try {
                seekPlayerTo(target, false)
            } finally {
                player.setScrubbingModeEnabled(false)
                player.setScrubbingModeParameters(previous)
            }
        } else {
            seekPlayerTo(target, fast)
        }
        if (!fast && !scrubPlayback.isActive) {
            val pages = cache
            val duration = player.duration
            if (pages != null && duration > 0L && skipDeltaMs > 0L) {
                val nextTarget = if (target > current) {
                    minOf(target, duration - skipDeltaMs) + skipDeltaMs
                } else {
                    (target - skipDeltaMs).coerceIn(0L, duration)
                }
                keyframes.seekRange(nextTarget, fast = false)?.let { pages.prefetchRanges(listOf(it)) }
            }
        }
    }

    private val localSeekReadAhead = LocalSeekReadAhead()

    fun warmSeekTarget(positionMs: Long) {
        if (!::keyframes.isInitialized || scrubPlayback.isActive) return
        if (cache != null) {
            warmSeekGop(positionMs)
        } else {
            val uri = state.value.uri ?: return
            val range = keyframes.seekRange(positionMs, fast = false) ?: return
            when (uri.scheme) {
                "file" -> uri.path?.let { localSeekReadAhead.warm(File(it), range) }
                "content" -> localSeekReadAhead.warm(context.contentResolver, uri, range)
            }
        }
    }

    private fun warmSeekGop(positionMs: Long, finalTarget: Boolean = false) {
        val pages = cache ?: return
        val range = keyframes.seekRange(positionMs, fast = false) ?: return
        if (range.first == range.last) {
            pages.warmSeek(range.first)
        } else {
            pages.warmSeekRange(range.first, range.last, finalTarget = finalTarget)
        }
    }

    private fun seekPlayerTo(positionMs: Long, fast: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (fast) {
            built.renderers.fastPollUntilMs = maxOf(built.renderers.fastPollUntilMs, now + 450L)
            built.renderers.exactSeekBoost.clear()
        } else {
            if (built.renderers.fastPollUntilMs != Long.MAX_VALUE) built.renderers.fastPollUntilMs = 0L
            built.renderers.exactSeekBoost.start(positionMs, now)
        }
        val clamped = positionMs.coerceAtLeast(0L)
        if (BuildConfig.DEBUG && !scrubPlayback.isActive) {
            val seq = ++benchSeekSeq
            benchPostFramesRemaining = 12
            Log.d(
                "JJSeekStartBench",
                "seek seq=$seq kind=direct target=$clamped fast=$fast playing=${player.playWhenReady} t=$now"
            )
        }
        val parameters = if (fast) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT
        if (player.seekParameters != parameters) player.setSeekParameters(parameters)
        player.seekTo(clamped)
    }
    fun beginScrub() {
        localSeekReadAhead.cancel()
        endFrameStepScrub()
        if (BuildConfig.DEBUG) {
            benchScrubbing = true
            benchAwaitingResume = false
            Log.d("JJScrubBench", "begin t=${SystemClock.elapsedRealtime()}")
        }
        if (!scrubPlayback.isActive) {
            scrubFrame = null
            observedFrame = null
            built.renderers.fastPollUntilMs = Long.MAX_VALUE
            scrubPlayback.begin(player.playWhenReady)
        }
    }

    fun scrubTo(target: Long, snap: Boolean): Long {
        if (!scrubPlayback.isActive) return target
        val now = SystemClock.elapsedRealtime()
        val playback = state.value
        val video = playback.videoMeta
        val lowResolution = video != null && video.width in 1..1280 && video.height in 1..720
        val frame = scrubFrame
        if (frame != null && frame !== observedFrame) {
            val fps = video?.sourceFps?.takeIf { it > 0 } ?: 30.0
            scrubPlayback.observeFrame(frame.positionMs, frame.timeMs, (1_000 / fps).toLong() + 1, lowResolution)
            observedFrame = frame
        }
        val aim = if (snap) target else scrubPlayback.predictedPosition(target, now, playback.durationMs, lowResolution)
        val samples = videoSyncSamples(aim)
        val sync = samples?.nearestMs
        val position = if (snap) sync ?: target else target
        if (BuildConfig.DEBUG) {
            Log.d("JJScrubBench", "input target=$position t=${SystemClock.elapsedRealtime()}")
        }
        // Media3 coalesces seeks while decoding and retains the most recent requested position.
        scrubPlayback.move(target, sync, snap, lowResolution, liveFrameMs.takeUnless { it == C.TIME_UNSET },
            samples?.precedingMs, now, if (samples == null) target else aim, samples?.followingMs)
        handler.removeCallbacks(settleScrub)
        if (!snap) handler.postDelayed(settleScrub, scrubPlayback.settleDelayMs)
        return position
    }

    fun endScrub(target: Long, snap: Boolean = false) {
        if (!scrubPlayback.isActive) return
        val samples = videoSyncSamples(target)
        val sync = samples?.nearestMs
        val position = if (snap) sync ?: target else target
        if (BuildConfig.DEBUG) {
            val endNow = SystemClock.elapsedRealtime()
            benchScrubbing = false
            benchAwaitingResume = scrubPlayback.willResume
            Log.d("JJScrubBench", "end target=$position t=$endNow")
            if (scrubPlayback.willResume) {
                val seq = ++benchSeekSeq
                benchPostFramesRemaining = 12
                Log.d(
                    "JJSeekStartBench",
                    "seek seq=$seq kind=scrub_end target=$position fast=$snap playing=true t=$endNow"
                )
            }
        }
        awaitingSettledFrame = false
        scrubPlayback.commit(position, sync, liveFrameMs.takeUnless { it == C.TIME_UNSET },
            SystemClock.elapsedRealtime(), currentPositionMs(), samples?.precedingMs, samples?.followingMs) { chosen ->
            // Reserve the release range before commit exits scrub mode and wakes background readers.
            if (!snap) warmSeekGop(chosen, finalTarget = true)
        }
    }

    private fun videoSyncSamples(targetMs: Long): ScrubKeyframes.SyncSamples? {
        val track = state.value.videoTracks.firstOrNull { it.isSelected } ?: return null
        return keyframes.samples(targetMs, track.id)
    }


    fun setSkipPrefetchDeltaMs(deltaMs: Long) {
        if (skipDeltaMs == deltaMs) return
        skipDeltaMs = deltaMs
        skipPrefetch.resetPosition()
    }

    override fun setAbRepeat(startMs: Long?, endMs: Long?) {
        abLoopMessage?.cancel()
        abLoopMessage = null
        abRepeat = null
        if (startMs == null || endMs == null || startMs < 0L || endMs <= startMs ||
            player.mediaItemCount == 0
        ) return

        val interval = startMs to endMs
        abRepeat = interval
        warmSeekGop(startMs)
        abLoopMessage = player.createMessage { _, _ ->
            if (abRepeat === interval && player.playWhenReady && !scrubPlayback.isActive) {
                seekTo(startMs, fast = false)
            }
        }.setPosition(endMs).setDeleteAfterDelivery(false).setLooper(handler.looper).send()

        if (player.isPlaying && currentPositionMs() >= endMs) seekTo(startMs, fast = false)
    }

    override fun seekBy(deltaMs: Long) = seekTo(currentPositionMs() + deltaMs)

    override fun stepNextFrameApprox() {
        val wasPaused = !player.playWhenReady
        pause()
        val current = currentPositionMs()
        val fps = state.value.videoMeta?.sourceFps ?: 30.0
        val frameMs = (1_000 / fps).toLong().coerceAtLeast(1)
        val target = current + frameMs
        val currentSync = if (wasPaused && !scrubPlayback.isActive) videoSyncSamples(current)?.precedingMs else null
        if (target > current && currentSync != null && videoSyncSamples(target)?.precedingMs == currentSync
        ) {
            beginFrameStepScrub()
            seekPlayerTo(target, fast = false)
        } else {
            seekTo(target, fast = false)
        }
    }

    private fun beginFrameStepScrub() {
        if (!frameStepScrubbing) {
            frameStepScrubbing = true
            player.setScrubbingModeEnabled(true)
        }
        handler.removeCallbacks(finishFrameStep)
        handler.postDelayed(finishFrameStep, 350L)
    }

    private fun endFrameStepScrub() {
        if (!frameStepScrubbing) return
        frameStepScrubbing = false
        handler.removeCallbacks(finishFrameStep)
        player.setScrubbingModeEnabled(false)
    }
    override fun setAspectMode(mode: AspectMode) {
        mutableState.update { it.copy(aspectMode = mode) }
        applyAspect()
    }
    private fun applyAspect() {
        output?.frame?.resizeMode = when (state.value.aspectMode) {
            AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
    }
    override fun setRate(rate: Float) {
        player.setPlaybackSpeed(rate)
        mutableState.update { it.copy(playbackRate = rate) }
    }
    override fun setSoftwareVolume(percent: Int) {
        volumePercent = percent.coerceIn(0, 200)
        built.renderers.volumeGain = if (volumePercent > 100) volumePercent / 100f else 1f
        player.volume = volumePercent.coerceAtMost(100) / 100f
    }
    override fun getSoftwareVolume() = volumePercent

    private fun tracks(type: Int) = player.currentTracks.groups.filter { it.type == type }
        .flatMap { group -> (0 until group.length).map { index -> group to index } }

    private fun trackInfo(type: Int) = tracks(type).mapIndexed { id, (group, index) ->
        val format = group.getTrackFormat(index)
        TrackInfo(id, format.label ?: format.language ?: format.sampleMimeType.orEmpty(), group.isTrackSelected(index))
    }

    private fun subtitleTrackInfo(): List<TrackInfo> {
        val items = tracks(C.TRACK_TYPE_TEXT)
        if (items.isEmpty() && deferredSubtitles.isEmpty()) return emptyList()
        val hasSelected = items.any { (group, index) -> group.isTrackSelected(index) }
        val offSelected = state.value.subtitlesExplicitlyDisabled || !hasSelected
        return buildList {
            add(TrackInfo(-1, context.getString(R.string.subtitle_off), offSelected))
            items.forEachIndexed { id, (group, index) ->
                val format = group.getTrackFormat(index)
                add(TrackInfo(id, format.label ?: format.language ?: format.sampleMimeType.orEmpty(), group.isTrackSelected(index)))
            }
            deferredSubtitles.forEachIndexed { index, sub ->
                add(TrackInfo(items.size + index, sub.label, false))
            }
        }
    }

    private fun select(type: Int, id: Int) {
        val selection = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
            .setTrackTypeDisabled(type, id < 0)
        if (id >= 0) {
            val (group, index) = tracks(type).getOrNull(id) ?: return
            selection.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        }
        player.trackSelectionParameters = selection.build()
    }
    override fun selectAudioTrack(trackId: Int) {
        val target = tracks(C.TRACK_TYPE_AUDIO).getOrNull(trackId)
        if (target != null && !target.first.isTrackSupported(target.second)) {
            notice(R.string.unsupported_audio)
            return
        }
        select(C.TRACK_TYPE_AUDIO, trackId)
    }
    override fun selectVideoTrack(trackId: Int) = select(C.TRACK_TYPE_VIDEO, trackId)
    override fun selectSubtitleTrack(trackId: Int) {
        if (deferredSubtitles.isNotEmpty()) {
            val index = trackId - tracks(C.TRACK_TYPE_TEXT).size
            if (index in deferredSubtitles.indices) {
                val sub = deferredSubtitles[index]
                externalSubtitles = externalSubtitles + deferredSubtitles
                deferredSubtitles = emptyList()
                preferredText = trackId
                mutableState.update { it.copy(subtitlesExplicitlyDisabled = false, externalSubtitleUri = sub.sourceUri) }
                reloadMediaSourcePreservingPosition()
                return
            }
        }
        pendingSelectExternalSubtitle = false
        select(C.TRACK_TYPE_TEXT, trackId)
        if (trackId < 0) output?.showCues(emptyList())
        mutableState.update {
            it.copy(
                subtitlesExplicitlyDisabled = trackId < 0,
                subtitleTracks = subtitleTrackInfo()
            )
        }
        routeAss(ExoSubtitleSupport.selectedAssKey(player.currentTracks, trackId < 0))
    }
    fun openDiscoveredSubtitles(
        uris: List<Uri>, selectFirst: Boolean, source: Uri,
        labels: List<String> = emptyList(), sources: List<Uri> = emptyList(), fonts: List<Uri>? = null,
        preferredSubtitleId: Int? = null
    ) {
        networkFontUris = fonts
        val parsed = parseExternalSubtitles(uris, labels, source, sources)
        if (parsed.size < uris.size) notice(R.string.unsupported_subtitles)
        if (parsed.isEmpty()) return
        val shouldSelect = selectFirst && !state.value.subtitlesExplicitlyDisabled
        val embeddedTrackCount = tracks(C.TRACK_TYPE_TEXT).size
        val selectDiscovered = !state.value.subtitlesExplicitlyDisabled && if (preferredSubtitleId == null) {
            shouldSelect
        } else {
            preferredSubtitleId - embeddedTrackCount in parsed.indices
        }
        if (!selectDiscovered) {
            deferredSubtitles = parsed.filter { sub -> externalSubtitles.none { it.sourceUri == sub.sourceUri } }
            mutableState.update { it.copy(subtitleTracks = subtitleTrackInfo()) }
            return
        }
        externalSubtitles = parsed
        deferredSubtitles = emptyList()
        preferredText = preferredSubtitleId
        pendingSelectExternalSubtitle = shouldSelect
        mutableState.update { it.copy(externalSubtitleUri = parsed.first().sourceUri) }
        reloadMediaSourcePreservingPosition()
    }

    private fun recoveryPosition(): Long =
        failurePositionMs ?: player.currentPosition.takeIf { it > 0 } ?: state.value.positionMs

    private fun notice(resource: Int, vararg args: Any) {
        mutableState.update { it.copy(fallbackNotice = context.getString(resource, *args)) }
    }

    private fun fail(message: String) {
        failurePositionMs = recoveryPosition()
        player.stop()
        mutableState.update {
            it.copy(isPlaying = false, isBuffering = false, positionMs = currentPositionMs(), errorMessage = message)
        }
    }

    private var switchPending = false
    private val switchDecoder = Runnable {
        switchPending = false
        setDecoderMode(DecoderMode.SW)
    }

    private fun switchToSoftware(): Boolean {
        if (switchPending) return true
        if (!PlaybackRecovery.canSwitchToSoftware(config.autoSwFallback, built.renderers.decoderMode, swAttempted)) return false
        switchPending = true
        swAttempted = true
        failurePositionMs = recoveryPosition()
        notice(R.string.decoder_sw_recovery)
        handler.post(switchDecoder)
        return true
    }

    private fun configureDecoder(mode: DecoderMode) {
        val previous = built.renderers
        if (previous.decoderMode == mode) return
        // Renderer membership and codec capabilities are established at player construction.
        val params = player.trackSelectionParameters
        val speed = player.playbackParameters
        val volume = player.volume
        val resume = player.playWhenReady
        abLoopMessage?.cancel()
        abLoopMessage = null
        previous.videoWarmup?.close()
        previous.audioWarmup?.close()
        player.release()
        val renderers = PlaybackRenderers(context).apply {
            decoderMode = mode
            subtitleDelayUs = previous.subtitleDelayUs
            audioDelayUs = previous.audioDelayUs
            volumeGain = previous.volumeGain
        }
        built = buildPlayer(context, renderers)
        decoderName = null
        bindPlayer()
        player.trackSelectionParameters = params
        player.playbackParameters = speed
        player.volume = volume
        player.playWhenReady = resume
        player.setSeekParameters(SeekParameters.EXACT)
        output?.let { player.setVideoSurfaceView(it.video) }
    }

    override fun setDecoderMode(mode: DecoderMode) {
        if (mode == state.value.requestedDecoderMode) return
        failurePositionMs = recoveryPosition()
        configureDecoder(mode)
        mutableState.update { it.copy(requestedDecoderMode = mode, errorMessage = null) }
        reloadMediaSourcePreservingPosition(forceDecoderReinit = true)
    }
    override fun setSubtitleDelayUs(delayUs: Long) {
        if (built.renderers.subtitleDelayUs == delayUs && state.value.spuDelayUs == delayUs) return
        built.renderers.subtitleDelayUs = delayUs
        output?.invalidateAssPosition()
        mutableState.update { it.copy(spuDelayUs = delayUs) }
        handler.removeCallbacks(resyncSeek)
        handler.postDelayed(resyncSeek, 120)
    }
    override fun setAudioDelayUs(delayUs: Long) {
        if (built.renderers.audioDelayUs == delayUs && state.value.audioDelayUs == delayUs) return
        built.renderers.audioDelayUs = delayUs
        mutableState.update { it.copy(audioDelayUs = delayUs) }
        handler.removeCallbacks(resyncSeek)
        handler.postDelayed(resyncSeek, 120)
    }
    override fun addExternalSubtitle(uri: Uri, select: Boolean, sourceUri: Uri?, label: String?) {
        val mime = ExoSubtitleSupport.mimeTypeFor(uri)
        if (mime == null) {
            notice(R.string.unsupported_subtitles)
            return
        }
        val effectiveSource = sourceUri ?: uri
        val next = ExternalSubtitle(
            playbackUri = uri,
            sourceUri = effectiveSource,
            label = ExoSubtitleSupport.labelFor(uri, effectiveSource, label),
            mimeType = mime
        )
        externalSubtitles = listOf(next) + (externalSubtitles + deferredSubtitles).filterNot {
            it.playbackUri == uri || (it.sourceUri != null && it.sourceUri == effectiveSource)
        }
        deferredSubtitles = emptyList()
        if (select) {
            preferredText = null
            pendingSelectExternalSubtitle = true
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .build()
        }
        mutableState.update {
            it.copy(
                externalSubtitleUri = effectiveSource,
                subtitlesExplicitlyDisabled = if (select) false else it.subtitlesExplicitlyDisabled
            )
        }
        reloadMediaSourcePreservingPosition()
    }

    override fun clearError() { mutableState.update { it.copy(errorMessage = null) } }
    override fun clearFallbackNotice() { mutableState.update { it.copy(fallbackNotice = null) } }
    override fun retryCurrent() {
        handler.removeCallbacks(reconnect)
        swAttempted = false
        networkRecovery.startManualRetry(recoveryPosition())
        clearError()
        reloadMediaSourcePreservingPosition(forceDecoderReinit = true)
        play()
    }

    override fun stop() {
        localSeekReadAhead.cancel()
        handler.removeCallbacks(startAnchorPrefetch)
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(switchDecoder)
        switchPending = false
        failurePositionMs = null
        networkRecovery.reset()
        swAttempted = false
        setAbRepeat(null, null)
        endFrameStepScrub()
        closeNativeAss()
        assFonts?.close()
        assFonts = null
        output?.let {
            configureAssOverlay(it)
            it.showCues(emptyList())
        }
        built.renderers.videoWarmup?.close()
        built.renderers.audioWarmup?.close()
        built.renderers.videoWarmup = null
        built.renderers.audioWarmup = null
        awaitingResumeChoice = false
        built.renderers.startupBoost.finish()
        retryWithoutPageCache = null
        deferredSubtitles = emptyList()
        externalSubtitles = emptyList()
        pendingSelectExternalSubtitle = false
        activeSubtitleDataSource = null
        activeVideoSourceBuilder = null
        built.renderers.subtitleDelayUs = 0L
        built.renderers.audioDelayUs = 0L
        awaitingSettledFrame = false
        scrubPlayback.end(resumePlayback = false)
        liveFrameMs = C.TIME_UNSET
        built.renderers.fastPollUntilMs = 0L
        built.renderers.exactSeekBoost.clear()
        cache?.close()
        cache = null
        firstFrame.value = false
        prefetched = false
        skipPrefetch.clear()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(resyncSeek)
        mutableState.value = PlayerState()
        resumeOnForeground = false
        player.stop()
        val renderers = built.renderers
        player.createMessage { _, _ -> renderers.seekAudioProvider?.discardSpare() }.send()
        player.clearMediaItems()
        sampler.reset()
        decoderName = null
        lastSampleMs = 0
    }
    override fun release() {
        stop()
        detachVideoLayout()
        player.release()
    }
}
