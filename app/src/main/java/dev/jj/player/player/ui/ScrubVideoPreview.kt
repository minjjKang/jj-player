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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.PlayerState
import kotlin.math.abs
import kotlin.math.roundToInt

/** Decodes drag previews without interrupting the VLC audio and playback session on every move. */
// Constructed by the Compose video layer with its media URI.
@SuppressLint("ViewConstructor")
@OptIn(UnstableApi::class)
internal class ScrubVideoPreview(context: Context, private val uri: Uri, private val userAgent: String?) :
    FrameLayout(context) {
    private var rendered = false
    private val hlsPlaylist = isHttpPlaylist(uri)
    private var player: ExoPlayer? = null
    private var texture: TextureView? = null
    private var videoSize = VideoSize.UNKNOWN
    private var failed = false
    private var dragging = false
    @Volatile
    private var lastOutputMs = 0L
    private var handoff: Runnable? = null
    private var lastInputMs = 0L
    private var lastPositionMs = 0L
    private var lastStepMs = 0L
    private var requestedMs: Long? = null
    private var toleranceUs = 0L
    private var stopped = false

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
        if (!available || player != null) return
        val network = uri.scheme == "http" || uri.scheme == "https"
        if (network && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) return
        open(positionMs, warm = true)
    }

    fun cool() {
        if (!dragging && handoff == null) release()
    }

    fun showFrame(positionMs: Long): Boolean {
        if (!available) return false
        cancelHandoff()
        val now = SystemClock.uptimeMillis()
        val elapsedMs = now - lastInputMs
        val stepMs = positionMs - lastPositionMs
        // Bound both the lead and the seek tolerance in finger travel time. A reversal starts exact.
        val continuing = dragging && elapsedMs in 5..80 &&
            ((stepMs > 0 && lastStepMs > 0) || (stepMs < 0 && lastStepMs < 0))
        val leadMs = if (continuing && abs(stepMs) < 1_500) {
            (stepMs * 70 / elapsedMs).coerceIn(-1_600, 1_600)
        } else {
            0L
        }
        val frameWaitMs = (now - lastOutputMs).coerceIn(60, 240)
        val toleranceMs = if (continuing) {
            (abs(stepMs).coerceAtMost(4_000) * frameWaitMs / elapsedMs).coerceAtMost(3_000)
        } else if (!dragging && abs(positionMs - (requestedMs ?: positionMs)) > 1_000) {
            3_000L
        } else {
            0L
        }
        lastInputMs = now
        lastPositionMs = positionMs
        lastStepMs = stepMs
        dragging = true
        if (rendered) alpha = 1f
        val decoder = player ?: return open(positionMs, warm = false)
        val duration = decoder.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val windowUs = toleranceMs / 100 * 100_000
        seek(decoder, (positionMs + leadMs).coerceIn(0, duration), windowUs)
        if (stopped) {
            stopped = false
            decoder.prepare()
        }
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

    private fun open(positionMs: Long, warm: Boolean): Boolean {
        try {
            val output = TextureView(context)
            texture = output
            addView(output, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
            val load = DefaultLoadControl.Builder()
                .setBufferDurationsMs(1_000, 6_000, 100, 100)
                .setBackBuffer(8_000, true)
                .setTargetBufferBytes(16 * 1024 * 1024)
                .build()
            val http = DefaultHttpDataSource.Factory().setUserAgent(userAgent)
            val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))
            val decoder = ExoPlayer.Builder(context).setMediaSourceFactory(sources).setLoadControl(load).build()
            player = decoder
            decoder.volume = 0f
            decoder.setVideoFrameMetadataListener { _, _, _, _ -> lastOutputMs = SystemClock.uptimeMillis() }
            decoder.trackSelectionParameters = decoder.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setMaxVideoSize(960, 540)
                .build()
            decoder.setScrubbingModeEnabled(true)
            decoder.setSeekParameters(if (warm) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
            toleranceUs = if (warm) -1 else 0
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
                        if (dragging) alpha = 1f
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

    fun freeze() {
        if (!dragging) return
        if (!stopped) {
            player?.stop()
            stopped = true
        }
    }

    fun finishWhenReady(ready: () -> Boolean) {
        freeze()
        cancelHandoff()
        val showing = alpha > 0f
        dragging = false
        if (!showing) {
            release()
            return
        }
        val deadline = SystemClock.uptimeMillis() + 1_800
        val check = object : Runnable {
            override fun run() {
                if (ready() || SystemClock.uptimeMillis() >= deadline) {
                    alpha = 0f
                    // Give the compositor a refresh before release can block the UI thread.
                    handoff = Runnable { release() }.also { postDelayed(it, 32) }
                } else {
                    postOnAnimation(this)
                }
            }
        }
        handoff = check
        postOnAnimation(check)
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
        cancelHandoff()
        dragging = false
        alpha = 0f
        val decoder = player
        player = null
        rendered = false
        decoder?.release()
        texture?.let(::removeView)
        texture = null
        requestedMs = null
        stopped = false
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
            if (!state.isSeekable || state.durationMs <= 0 || longSide in 1 until 1920 ||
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
