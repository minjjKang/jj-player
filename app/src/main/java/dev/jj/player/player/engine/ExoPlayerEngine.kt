package dev.jj.player.player.engine

import android.content.Context
import android.media.AudioTrack
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jj.player.media.CachedVideoDataSource
import dev.jj.player.media.HttpPageCache
import dev.jj.player.player.ui.ScrubKeyframes
import java.net.URL
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
internal class ExoPlayerEngine(
    private val context: Context,
    private val config: VlcEngineConfig,
    val cachedProgressive: Boolean
) : PlayerEngine {
    companion object {
        fun createPageCache(uri: Uri, agent: String?, referer: String?): HttpPageCache? {
            val extension = uri.lastPathSegment?.substringAfterLast('.')?.lowercase()
            if (uri.scheme !in setOf("http", "https") || uri.userInfo != null ||
                extension !in setOf("mp4", "m4v", "mov", "mkv", "webm")
            ) return null
            return HttpPageCache(URL(uri.toString()), agent, referer, progressiveReadAhead = true)
        }
    }

    private val renderers = object : DefaultRenderersFactory(context) {
        override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory {
            val factory = super.getCodecAdapterFactory()
            return MediaCodecAdapter.Factory { config ->
                val format = config.mediaFormat
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && config.surface != null &&
                    config.codecInfo.capabilities?.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency) == true
                ) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && config.surface != null &&
                    config.codecInfo.hardwareAccelerated && !format.containsKey(MediaFormat.KEY_OPERATING_RATE)
                ) {
                    val width = config.format.width
                    val height = config.format.height
                    val caps = config.codecInfo.capabilities?.videoCapabilities
                    if (width > 0 && height > 0 && caps?.isSizeSupported(width, height) == true) {
                        val rate = caps.getSupportedFrameRatesFor(width, height).upper.coerceAtMost(120.0)
                        if (rate > config.format.frameRate.coerceAtLeast(0f)) {
                            format.setFloat(MediaFormat.KEY_OPERATING_RATE, rate.toFloat())
                            try {
                                return@Factory factory.createAdapter(config)
                            } catch (_: IllegalArgumentException) {
                                format.removeKey(MediaFormat.KEY_OPERATING_RATE)
                            } catch (_: android.media.MediaCodec.CodecException) {
                                format.removeKey(MediaFormat.KEY_OPERATING_RATE)
                            }
                        }
                    }
                }
                factory.createAdapter(config)
            }
        }

        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enablePlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enablePlaybackParams)
                .setAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context)
                    .setAudioTrackBufferSizeProvider(DefaultAudioTrackBufferSizeProvider.Builder()
                        .setTargetPcmBufferDurationUs(50_000)
                        .build())
                    .build())
                .build()
    }
    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(1_000, if (cachedProgressive) 4_000 else 25_000, 16, 32)
        .setTargetBufferBytes((if (cachedProgressive) 6 else 12) * 1024 * 1024)
        .setBackBuffer(60_000, true)
        .build()
    private val player = ExoPlayer.Builder(context, renderers)
        .setLoadControl(loadControl)
        .build()
    private val mutableState = MutableStateFlow(PlayerState())
    override val state = mutableState.asStateFlow()
    override val activeDialog = MutableStateFlow<ActiveVlcDialog?>(null).asStateFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var host: PlaybackVideoLayout? = null
    private var output: PlaybackVideoLayout.PrimarySurface? = null
    // Assigned immediately before open on the main looper, consumed by that open only.
    internal var primedCache: HttpPageCache? = null
    private var cache: HttpPageCache? = null
    private lateinit var keyframes: ScrubKeyframes
    val firstFrame = MutableStateFlow(false)
    private var prefetched = false
    private data class Sidecars(val uris: List<Uri>, val selectFirst: Boolean, val source: Uri)
    private var discoveredSidecars: Sidecars? = null
    private var fallback: ((DecoderMode, (PlayerEngine) -> Unit) -> Unit)? = null
    private var anchorMs: Long? = null
    private var lastTarget: Long? = null
    private var lastInputMs = 0L
    private var lastStep = 0L
    private var submittedGeneration: Long? = null
    private var submittedAtMs = 0L
    private var dragging = false
    private var volumePercent = 100
    private var resumeOnForeground = false
    private var resumeAfterScrub = false
    private var decoderName: String? = null
    private val sampler = PlaybackDiagnosticsSampler()
    private var lastSampleMs = 0L
    private var preferredAudio: Int? = null
    private var preferredText: Int? = null

    private val tick = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, 250)
        }
    }

    init {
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
                Log.w("JJExoPlayback", "Switching decoder after ${error.errorCodeName}", error)
                requestFallback()
            }
            override fun onCues(cueGroup: CueGroup) {
                output?.showCues(cueGroup.cues)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) = updateVideoSize(videoSize)
            override fun onRenderedFirstFrame() {
                firstFrame.value = true
                if (!prefetched && cache != null) {
                    val offsets = keyframes.sampleOffsets()
                    if (offsets.isNotEmpty()) {
                        prefetched = true
                        cache?.prefetch(offsets)
                    }
                }
            }
            override fun onEvents(player: Player, events: Player.Events) = publish()
            override fun onTracksChanged(tracks: Tracks) {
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
                if (listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO).any { tracks.containsType(it) && !tracks.isTypeSupported(it) }) {
                    requestFallback()
                    return
                }
                preferredAudio?.let { selectAudioTrack(it) }
                preferredText?.let { selectSubtitleTrack(it) }
                preferredAudio = null
                preferredText = null
                mutableState.update {
                    it.copy(
                        audioTracks = trackInfo(C.TRACK_TYPE_AUDIO),
                        subtitleTracks = trackInfo(C.TRACK_TYPE_TEXT),
                        videoTracks = trackInfo(C.TRACK_TYPE_VIDEO)
                    )
                }
            }
        })
    }

    private fun publish() {
        if (state.value.uri == null) return
        val format = player.videoFormat
        val now = SystemClock.elapsedRealtime()
        var diagnostics = state.value.diagnostics
        if (now - lastSampleMs >= 1_000) {
            lastSampleMs = now
            val counts = player.videoDecoderCounters?.let {
                it.ensureUpdated()
                VideoFrameCounts(it.queuedInputBufferCount, it.renderedOutputBufferCount, it.droppedBufferCount)
            }
            diagnostics = sampler.sample(now, android.os.Process.getElapsedCpuTime(), counts,
                ActiveVideoModules(decoderName, "ExoPlayer / SurfaceView"), null,
                player.isPlaying, format?.frameRate?.takeIf { it > 0 }?.toDouble())
        }
        mutableState.update {
            it.copy(
                isPlaying = player.isPlaying, positionMs = currentPositionMs(),
                durationMs = player.duration.coerceAtLeast(0), isSeekable = player.isCurrentMediaItemSeekable,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                ended = player.playbackState == Player.STATE_ENDED, diagnostics = diagnostics,
                videoMeta = format?.let { f -> VideoTrackMeta(f.sampleMimeType, f.width, f.height,
                    (f.frameRate * 1000).roundToInt(), 1000) }
            )
        }
    }

    override fun open(
        uri: Uri, title: String, startPositionMs: Long, decoderMode: DecoderMode, aspectMode: AspectMode,
        playbackRate: Float, subtitleUris: List<Uri>, selectFirstSubtitle: Boolean, preferredAudioTrackId: Int?,
        preferredSubtitleTrackId: Int?, spuDelayUs: Long, audioDelayUs: Long, externalSubtitleUri: Uri?,
        httpUserAgent: String?, httpReferer: String?
    ) {
        if (state.value.uri != null) stop()
        preferredAudio = preferredAudioTrackId
        preferredText = preferredSubtitleTrackId
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, preferredSubtitleTrackId == -1).build()
        mutableState.value = PlayerState(uri = uri, title = title, aspectMode = aspectMode, playbackRate = playbackRate,
            requestedDecoderMode = decoderMode, subtitlesExplicitlyDisabled = preferredSubtitleTrackId == -1)
        applyAspect()
        val agent = httpUserAgent ?: config.userAgent.ifBlank { null }
        val http = DefaultHttpDataSource.Factory().setUserAgent(agent)
        if (httpReferer != null) http.setDefaultRequestProperties(mapOf("Referer" to httpReferer))
        val extension = uri.lastPathSegment?.substringAfterLast('.')?.lowercase()
        val pages = primedCache ?: createPageCache(uri, agent, httpReferer)
        primedCache = null
        cache = pages
        val source = if (pages == null) DefaultDataSource.Factory(context, http)
            else DataSource.Factory { CachedVideoDataSource(pages) }
        keyframes = if (extension in setOf("mp4", "m4v", "mov")) {
            ScrubKeyframes(ExtractorsFactory {
                val subtitles = DefaultSubtitleParserFactory()
                arrayOf(Mp4Extractor(subtitles), FragmentedMp4Extractor(subtitles))
            })
        } else ScrubKeyframes()
        val item = MediaItem.fromUri(uri)
        val media = if (extension in setOf("mp4", "m4v", "mov", "mkv", "webm")) {
            ProgressiveMediaSource.Factory(source, keyframes)
                .setContinueLoadingCheckIntervalBytes(64 * 1024)
                .createMediaSource(item)
        } else DefaultMediaSourceFactory(source, keyframes).createMediaSource(item)
        fallback = { mode, apply ->
            val position = currentPositionMs()
            val current = state.value
            val resume = if (dragging) resumeAfterScrub else player.playWhenReady
            val layout = host
            val volume = volumePercent
            val subtitles = discoveredSidecars
            val vlc = PlaybackEngines.acquire(context, config, false)
            layout?.let(vlc::attachVideoLayout)
            vlc.open(uri, title, position, mode, current.aspectMode, current.playbackRate,
                subtitleUris = subtitles?.uris.orEmpty(),
                selectFirstSubtitle = subtitles?.selectFirst ?: true,
                externalSubtitleUri = subtitles?.source,
                preferredSubtitleTrackId = if (current.subtitlesExplicitlyDisabled) -1 else null,
                httpUserAgent = httpUserAgent, httpReferer = httpReferer)
            vlc.setSoftwareVolume(volume)
            apply(vlc)
            if (!resume) vlc.pause()
        }
        player.setMediaSource(media, startPositionMs.coerceAtLeast(0))
        player.setPlaybackSpeed(playbackRate)
        player.setSeekParameters(SeekParameters.EXACT)
        player.prepare()
        player.play()
        handler.post(tick)
    }

    override fun attachVideoLayout(layout: PlaybackVideoLayout) {
        if (host === layout) return
        detachVideoLayout()
        host = layout
        val surface = layout.preparePrimary()
        output = surface
        player.setVideoSurfaceView(surface.video)
        surface.showCues(player.currentCues.cues)
        updateVideoSize(player.videoSize)
        applyAspect()
    }

    private fun updateVideoSize(size: VideoSize) {
        output?.frame?.setAspectRatio(if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 0f)
    }

    override fun detachVideoLayout() {
        output?.let { player.clearVideoSurfaceView(it.video) }
        host?.removePrimary()
        output = null
        host = null
    }

    override fun onBackground(keepAudioPlaying: Boolean) {
        resumeOnForeground = !keepAudioPlaying && (player.playWhenReady || resumeAfterScrub)
        endScrub()
        if (keepAudioPlaying) resumeAfterSeekPreview() else pause()
        detachVideoLayout()
    }

    override fun onForeground(layout: PlaybackVideoLayout) {
        attachVideoLayout(layout)
        if (resumeOnForeground) play()
        resumeOnForeground = false
    }

    override fun currentPositionMs() = player.currentPosition.coerceAtLeast(0L)
    override fun decoderReadyCount() = player.videoDecoderCounters?.let {
        it.ensureUpdated()
        it.renderedOutputBufferCount.toLong()
    }
    override fun previewGeneration() = decoderReadyCount()
    override fun play() = player.play()
    override fun pause() {
        resumeAfterScrub = false
        player.pause()
    }
    override fun togglePlayPause() = if (player.playWhenReady) pause() else play()
    override fun pauseForSeekPreview(): Boolean {
        resumeAfterScrub = resumeAfterScrub || player.playWhenReady
        player.pause()
        return resumeAfterScrub
    }
    override fun resumeAfterSeekPreview() {
        if (resumeAfterScrub) play()
        resumeAfterScrub = false
    }
    override fun seekTo(positionMs: Long, fast: Boolean) {
        player.setSeekParameters(if (fast) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
        player.seekTo(positionMs.coerceAtLeast(0L))
    }
    fun beginScrub() {
        endScrub()
        resumeAfterScrub = player.playWhenReady
    }

    fun scrubTo(target: Long, precise: Boolean, snap: Boolean, commit: Boolean = false): Long {
        val previous = lastTarget
        val now = SystemClock.elapsedRealtime()
        val interval = now - lastInputMs
        val step = target - (previous ?: target)
        if (!commit && step != 0L && !dragging) {
            dragging = true
            cache?.scrubbing = true
            player.volume = 0f
            player.play()
        }
        val continuing = !precise && !snap && !commit && interval in 4..80 &&
            ((step > 0 && lastStep > 0) || (step < 0 && lastStep < 0))
        val lead = if (continuing) (step * 64 / interval).coerceIn(-3_000, 3_000) else 0L
        val predicted = (target + lead).coerceIn(0, state.value.durationMs)
        val nearest = keyframes.nearestMs(predicted)
        val sync = nearest?.takeIf { snap || (!precise && abs(it - predicted) <= 3_000) }
        val next = sync ?: target
        val ready = !dragging || commit || decoderReadyCount() != submittedGeneration || now - submittedAtMs >= 64
        if (ready && next != anchorMs) {
            seekTo(next, fast = !precise && (sync != null || nearest == null))
            anchorMs = next
            submittedAtMs = now
            submittedGeneration = decoderReadyCount()
        }
        lastTarget = target
        lastInputMs = now
        lastStep = step
        return if (snap) next else target
    }

    fun endScrub() {
        if (dragging) {
            cache?.scrubbing = false
            player.volume = volumePercent / 100f
            if (!resumeAfterScrub) player.pause()
        }
        dragging = false
        anchorMs = null
        lastTarget = null
        lastStep = 0L
        resumeAfterScrub = false
    }

    override fun seekBy(deltaMs: Long) = seekTo(currentPositionMs() + deltaMs)
    override fun stepNextFrameApprox() {
        pause()
        seekBy((1000 / (state.value.videoMeta?.sourceFps ?: 30.0)).toLong().coerceAtLeast(1))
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
    override fun isLocalMedia() = state.value.uri?.scheme in setOf("file", "content")
    override fun setSoftwareVolume(percent: Int) {
        if (percent > 100) {
            requestFallback { it.setSoftwareVolume(percent) }
        } else {
            volumePercent = percent.coerceAtLeast(0)
            if (!dragging) player.volume = volumePercent / 100f
        }
    }
    override fun getSoftwareVolume() = volumePercent

    private fun tracks(type: Int) = player.currentTracks.groups.filter { it.type == type }
        .flatMap { group -> (0 until group.length).map { index -> group to index } }

    private fun trackInfo(type: Int) = tracks(type).mapIndexed { id, (group, index) ->
        val format = group.getTrackFormat(index)
        TrackInfo(id, format.label ?: format.language ?: format.sampleMimeType.orEmpty(), group.isTrackSelected(index))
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
    override fun selectAudioTrack(trackId: Int) = select(C.TRACK_TYPE_AUDIO, trackId)
    override fun selectVideoTrack(trackId: Int) = select(C.TRACK_TYPE_VIDEO, trackId)
    override fun selectSubtitleTrack(trackId: Int) {
        select(C.TRACK_TYPE_TEXT, trackId)
        mutableState.update { it.copy(subtitlesExplicitlyDisabled = trackId < 0) }
    }
    fun openDiscoveredSubtitles(uris: List<Uri>, selectFirst: Boolean, source: Uri) {
        discoveredSidecars = Sidecars(uris, selectFirst, source)
        fallback?.invoke(DecoderMode.AUTO) {}
    }

    private fun requestFallback(mode: DecoderMode = DecoderMode.AUTO, apply: (PlayerEngine) -> Unit = {}) {
        val transfer = fallback ?: return
        // Leave the Media3 callback before releasing its player.
        handler.post {
            if (fallback === transfer && PlaybackEngines.engine.value === this) transfer(mode, apply)
        }
    }
    override fun setDecoderMode(mode: DecoderMode) { if (mode != DecoderMode.AUTO) requestFallback(mode) }
    override fun setSubtitleDelayUs(delayUs: Long) { if (delayUs != 0L) requestFallback { it.setSubtitleDelayUs(delayUs) } }
    override fun setAudioDelayUs(delayUs: Long) { if (delayUs != 0L) requestFallback { it.setAudioDelayUs(delayUs) } }
    override fun addExternalSubtitle(uri: Uri, select: Boolean, sourceUri: Uri?) =
        requestFallback { it.addExternalSubtitle(uri, select, sourceUri) }

    override fun clearError() { mutableState.update { it.copy(errorMessage = null) } }
    override fun clearFallbackNotice() { mutableState.update { it.copy(fallbackNotice = null) } }
    override fun retryCurrent() {
        clearError()
        player.prepare()
        play()
    }
    override fun submitLoginDialog(username: String, password: String, store: Boolean) = Unit
    override fun postQuestionDialogAction(which: Int) = Unit
    override fun dismissVlcDialog() = Unit

    override fun stop() {
        fallback = null
        discoveredSidecars = null
        endScrub()
        cache?.close()
        cache = null
        firstFrame.value = false
        prefetched = false
        handler.removeCallbacks(tick)
        mutableState.value = PlayerState()
        resumeOnForeground = false
        resumeAfterScrub = false
        player.stop()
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
