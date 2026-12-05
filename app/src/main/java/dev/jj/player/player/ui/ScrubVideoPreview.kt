package dev.jj.player.player.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jj.player.media.CachedVideoDataSource
import dev.jj.player.media.HttpPageCache
import dev.jj.player.media.UriResolver
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.PlayerState
import kotlin.math.abs
import kotlin.math.roundToInt

/** Decodes drag previews without interrupting the VLC audio and playback session on every move. */
// Constructed by the Compose video layer with its media URI.
@SuppressLint("ViewConstructor")
@OptIn(UnstableApi::class)
internal class ScrubVideoPreview(
    context: Context,
    private val uri: Uri,
    private val userAgent: String?,
    private val keyframes: ScrubKeyframes,
    private val cache: HttpPageCache? = null
) :
    FrameLayout(context) {
    private var rendered = false
    private val hlsPlaylist = isHttpPlaylist(uri)
    private val network = uri.scheme == "http" || uri.scheme == "https"
    val onDevice = UriResolver.isOnDeviceStorage(uri)
    private var player: ExoPlayer? = null
    private var texture: TextureView? = null
    private var videoSize = VideoSize.UNKNOWN
    private var failed = false
    private var dragging = false
    private data class OutputFrame(val positionMs: Long, val atMs: Long)

    @Volatile
    private var lastOutput: OutputFrame? = null
    private var correctedOutput: OutputFrame? = null
    private var networkLeadMs = 160L
    private var handoff: Runnable? = null
    private val idleRelease = Runnable { if (!dragging && handoff == null) release() }
    private var lastInputMs = 0L
    private var lastPositionMs = 0L
    private var lastStepMs = 0L
    private var requestedMs: Long? = null
    private var toleranceUs = 0L
    private var advancing = false

    var aspectMode = AspectMode.FIT
        set(value) {
            if (field != value) {
                field = value
                sizeVideo()
            }
        }

    init {
        setBackgroundColor(Color.BLACK)
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private val available get() = !failed && isAttachedToWindow && windowVisibility == VISIBLE

    fun warm(positionMs: Long) {
        removeCallbacks(idleRelease)
        if (!available || player != null) return
        if (network && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) return
        open(positionMs)
    }

    fun cool() {
        removeCallbacks(idleRelease)
        if (!onDevice && player != null) postDelayed(idleRelease, 30_000)
    }

    fun showFrame(positionMs: Long, snapped: Boolean, precise: Boolean): Boolean {
        if (!available) return false
        removeCallbacks(idleRelease)
        cancelHandoff()
        val now = SystemClock.uptimeMillis()
        val elapsedMs = now - lastInputMs
        val stepMs = positionMs - lastPositionMs
        // Extrapolate only while the finger continues in the same direction.
        val continuing = !snapped && !precise && dragging && elapsedMs in 5..80 &&
            ((stepMs > 0 && lastStepMs > 0) || (stepMs < 0 && lastStepMs < 0))
        val output = lastOutput
        if (!continuing) {
            networkLeadMs = 160L
            correctedOutput = output
        } else if (network && output != null && output !== correctedOutput) {
            // Measure how far behind the finger the picture was when it arrived, in wall time.
            val ageMs = now - output.atMs
            val lagMs = (positionMs - output.positionMs).toDouble() * elapsedMs / stepMs - ageMs
            networkLeadMs = (networkLeadMs + (lagMs.coerceIn(-160.0, 160.0) / 2).toLong()).coerceIn(0, 350)
            correctedOutput = output
        }
        val frameWaitMs = if (network) networkLeadMs else (now - (output?.atMs ?: 0L)).coerceIn(25, 200)
        val maxLeadMs = if (network) 8_000L else 2_000L
        val leadMs = if (continuing && abs(stepMs) < 1_500) {
            (stepMs * frameWaitMs / elapsedMs).coerceIn(-maxLeadMs, maxLeadMs)
        } else {
            0L
        }
        lastInputMs = now
        lastPositionMs = positionMs
        lastStepMs = stepMs
        dragging = true
        val decoder = player ?: return open(positionMs, precise)
        val duration = decoder.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val predictedMs = (positionMs + leadMs).coerceIn(0, duration)
        val speed = if (elapsedMs > 0) stepMs.toFloat() / elapsedMs else 0f
        if (continuing && speed >= 2f && output != null) {
            val sync = keyframes.nearestMs(predictedMs)
            if (sync != null) {
                // Between sync samples a running decoder can display the following real frames
                // without starting a new long-GOP seek for every pointer event.
                if (!advancing) {
                    advancing = true
                    decoder.setScrubbingModeEnabled(false)
                    decoder.setPlaybackSpeed(speed.coerceIn(2f, 4f))
                    decoder.play()
                }
                if (sync > output.positionMs + 250 || output.positionMs > predictedMs + 1_000) {
                    seek(decoder, sync, 1_000L)
                }
                return true
            }
        }
        stopAdvancing()
        // Small forward steps can reuse the running decoder instead of repeating a sync picture.
        val incremental = continuing && stepMs > 0 && output != null &&
            predictedMs - output.positionMs in 1..1_500
        val syncMs = when {
            precise || incremental -> null
            snapped -> positionMs
            else -> keyframes.nearestMs(predictedMs)
        }
        val targetMs = syncMs ?: predictedMs
        if (rendered && (alpha > 0f || requestedMs == targetMs)) alpha = 1f
        val allowedErrorUs = when {
            precise || incremental -> 0L
            syncMs == null -> Long.MAX_VALUE
            else -> 1_000L
        }
        seek(decoder, targetMs, allowedErrorUs)
        return true
    }

    private fun seek(decoder: ExoPlayer, positionMs: Long, allowedErrorUs: Long) {
        if (requestedMs == positionMs && toleranceUs == allowedErrorUs) return
        if (toleranceUs != allowedErrorUs) {
            toleranceUs = allowedErrorUs
            decoder.setSeekParameters(SeekParameters(allowedErrorUs, allowedErrorUs))
        }
        requestedMs = positionMs
        decoder.seekTo(positionMs)
    }

    private fun stopAdvancing() {
        if (!advancing) return
        advancing = false
        player?.let {
            it.pause()
            it.setPlaybackSpeed(1f)
            it.setScrubbingModeEnabled(true)
        }
        requestedMs = null
    }

    private fun open(positionMs: Long, precise: Boolean = false): Boolean {
        try {
            val output = TextureView(context)
            texture = output
            addView(output, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
            val load = DefaultLoadControl.Builder()
                .setBufferDurationsMs(100, 500, 50, 100)
                .setTargetBufferBytes(2 * 1024 * 1024)
                .build()
            val http = DefaultHttpDataSource.Factory().setUserAgent(userAgent)
            val upstream = when {
                cache != null -> DataSource.Factory { CachedVideoDataSource(cache) }
                network && !hlsPlaylist -> DataSource.Factory { PreviewHttpDataSource(http.createDataSource()) }
                else -> http
            }
            val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, upstream), keyframes)
            val decoder = ExoPlayer.Builder(context).setMediaSourceFactory(sources).setLoadControl(load).build()
            player = decoder
            decoder.volume = 0f
            decoder.setVideoFrameMetadataListener { timeUs, _, _, _ ->
                lastOutput = OutputFrame(timeUs / 1_000L, SystemClock.uptimeMillis())
                post { if (player === decoder && (dragging || handoff != null) && rendered) alpha = 1f }
            }
            decoder.trackSelectionParameters = decoder.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setMaxVideoSize(960, 540)
                .build()
            decoder.setScrubbingModeEnabled(true)
            toleranceUs = if (precise) 0L else Long.MAX_VALUE
            decoder.setSeekParameters(SeekParameters(toleranceUs, toleranceUs))
            requestedMs = positionMs
            decoder.addListener(object : Player.Listener {
                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    if (player === decoder && decoder.isCurrentMediaItemLive) disable()
                }

                override fun onTracksChanged(tracks: Tracks) {
                    if (hlsPlaylist && player === decoder && tracks.groups.isNotEmpty() &&
                        !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                    ) disable()
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    if (player !== decoder) return
                    val transfer = decoder.videoFormat?.colorInfo?.colorTransfer
                    if (transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG) {
                        disable()
                        return
                    }
                    videoSize = size
                    sizeVideo()
                }

                override fun onRenderedFirstFrame() {
                    if (player === decoder) {
                        rendered = true
                        if (dragging || handoff != null) alpha = 1f
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (player === decoder) disable()
                }
            })
            decoder.setVideoTextureView(output)
            decoder.setMediaItem(MediaItem.fromUri(uri), positionMs)
            decoder.prepare()
            return true
        } catch (failure: RuntimeException) {
            android.util.Log.d("ScrubVideoPreview", "Preview unavailable: ${failure.javaClass.simpleName}")
            disable()
            return false
        }
    }

    fun finishWhenReady(ready: () -> Boolean) {
        stopAdvancing()
        cancelHandoff()
        val hasPreview = dragging && player != null
        dragging = false
        cool()
        if (!hasPreview) return
        val deadline = SystemClock.uptimeMillis() + 1_800
        val check = object : Runnable {
            override fun run() {
                if (ready() || SystemClock.uptimeMillis() >= deadline) {
                    alpha = 0f
                    handoff = null
                } else {
                    postOnAnimation(this)
                }
            }
        }
        handoff = check
        check.run()
    }

    private fun disable() {
        failed = true
        release()
    }

    private fun cancelHandoff() {
        handoff?.let(::removeCallbacks)
        handoff = null
    }

    private fun release() {
        removeCallbacks(idleRelease)
        cancelHandoff()
        dragging = false
        advancing = false
        alpha = 0f
        val decoder = player
        player = null
        rendered = false
        decoder?.release()
        texture?.let(::removeView)
        texture = null
        requestedMs = null
        lastOutput = null
        videoSize = VideoSize.UNKNOWN
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) release()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sizeVideo()
    }

    private fun sizeVideo() {
        val output = texture ?: return
        if (width <= 0 || height <= 0 || videoSize.width <= 0 || videoSize.height <= 0) return
        val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        val fitWidth = width.toFloat() / height < ratio
        val layout = output.layoutParams as LayoutParams
        when {
            aspectMode == AspectMode.STRETCH -> {
                layout.width = width
                layout.height = height
            }
            fitWidth == (aspectMode == AspectMode.FIT) -> {
                layout.width = width
                layout.height = (width / ratio).roundToInt().coerceAtLeast(1)
            }
            else -> {
                layout.height = height
                layout.width = (height * ratio).roundToInt().coerceAtLeast(1)
            }
        }
        output.layoutParams = layout
    }

    companion object {
        private fun isHttpPlaylist(uri: Uri): Boolean = (uri.scheme == "http" || uri.scheme == "https") &&
            uri.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true

        fun sourceFor(state: PlayerState, referrer: String?, extraVlcOptions: String): Uri? {
            val uri = state.uri ?: return null
            val metadataMayBePending = isHttpPlaylist(uri) || uri.scheme == "content"
            val video = state.videoMeta
            val longSide = video?.let { maxOf(it.width, it.height) } ?: 0
            val videoTracks = state.videoTracks.count { it.id >= 0 }
            // LibVLC may expose a VOD playlist's seekable timeline before resolving its video metadata.
            val network = uri.scheme == "http" || uri.scheme == "https"
            if (!state.isSeekable || state.durationMs <= 0 || (!network && longSide in 1 until 1920) ||
                (longSide == 0 && !metadataMayBePending) ||
                (state.requestedDecoderMode != DecoderMode.AUTO && state.requestedDecoderMode != DecoderMode.HW_PLUS) || extraVlcOptions.isNotBlank() ||
                videoTracks > 1 || (videoTracks == 0 && !metadataMayBePending) ||
                state.subtitleTracks.any { it.id >= 0 && it.isSelected }
            ) return null
            return when (uri.scheme) {
                "file", "content" -> uri
                "http", "https" -> uri.takeIf {
                    it.userInfo == null && referrer.isNullOrBlank()
                }
                else -> null
            }
        }
    }
}
