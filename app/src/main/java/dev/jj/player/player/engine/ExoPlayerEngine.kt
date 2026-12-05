package dev.jj.player.player.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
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
import androidx.media3.ui.PlayerView
import dev.jj.player.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

/** Primary playback for the local-file comparison in the isolated debug app. */
@OptIn(UnstableApi::class)
internal class ExoPlayerEngine(private val context: Context, config: VlcEngineConfig) : PlayerEngine {
    private val player = ExoPlayer.Builder(context).build()
    private val mutableState = MutableStateFlow(PlayerState())
    override val state = mutableState.asStateFlow()
    override val activeDialog = MutableStateFlow<ActiveVlcDialog?>(null).asStateFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var view: PlayerView? = null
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
                mutableState.update { it.copy(errorMessage = error.message ?: error.errorCodeName) }
            }
            override fun onEvents(player: Player, events: Player.Events) = publish()
            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.groups.isEmpty()) return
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
                bufferingPct = if (player.playbackState == Player.STATE_BUFFERING) player.bufferedPercentage.toFloat() else 100f,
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
        stop()
        preferredAudio = preferredAudioTrackId
        preferredText = preferredSubtitleTrackId
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, preferredSubtitleTrackId == -1).build()
        mutableState.value = PlayerState(uri = uri, title = title, aspectMode = aspectMode, playbackRate = playbackRate,
            requestedDecoderMode = decoderMode, subtitlesExplicitlyDisabled = preferredSubtitleTrackId == -1)
        applyAspect()
        player.setMediaItem(MediaItem.fromUri(uri), startPositionMs.coerceAtLeast(0))
        player.setPlaybackSpeed(playbackRate)
        player.setSeekParameters(SeekParameters.EXACT)
        player.prepare()
        player.play()
        handler.post(tick)
    }

    override fun attachVideoLayout(layout: VLCVideoLayout) {
        if (view?.parent === layout) return
        detachVideoLayout()
        view = PlayerView(layout.context).apply {
            useController = false
            isFocusable = false
            this.player = this@ExoPlayerEngine.player
            layout.addView(this, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        applyAspect()
    }

    override fun detachVideoLayout() {
        view?.let {
            it.player = null
            (it.parent as? ViewGroup)?.removeView(it)
        }
        view = null
    }

    override fun onBackground(keepAudioPlaying: Boolean) {
        resumeOnForeground = !keepAudioPlaying && (player.playWhenReady || resumeAfterScrub)
        if (keepAudioPlaying) resumeAfterSeekPreview() else pause()
        detachVideoLayout()
    }

    override fun onForeground(layout: VLCVideoLayout) {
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
        view?.resizeMode = when (state.value.aspectMode) {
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
        player.volume = percent.coerceIn(0, 100) / 100f
        if (percent > 100) unsupported()
    }
    override fun getSoftwareVolume() = (player.volume * 100).roundToInt()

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
    private fun unsupported() {
        mutableState.update { it.copy(fallbackNotice = context.getString(R.string.exo_experiment_limitation)) }
    }
    override fun setDecoderMode(mode: DecoderMode) { if (mode != DecoderMode.AUTO) unsupported() }
    override fun setSubtitleDelayUs(delayUs: Long) { if (delayUs != 0L) unsupported() }
    override fun setAudioDelayUs(delayUs: Long) { if (delayUs != 0L) unsupported() }
    override fun addExternalSubtitle(uri: Uri, select: Boolean, sourceUri: Uri?) = unsupported()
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
