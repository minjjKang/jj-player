package dev.jj.player.player.engine

import android.net.Uri

data class PlayerState(
    val uri: Uri? = null,
    val title: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val isSeekable: Boolean = false,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1f,
    val requestedDecoderMode: DecoderMode = DecoderMode.AUTO,
    val diagnostics: PlaybackDiagnostics = PlaybackDiagnostics(),
    val fallbackNotice: String? = null,
    val aspectMode: AspectMode = AspectMode.FIT,
    val videoMeta: VideoTrackMeta? = null,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitlesExplicitlyDisabled: Boolean = false,
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val videoTracks: List<TrackInfo> = emptyList(),
    val spuDelayUs: Long = 0L,
    val audioDelayUs: Long = 0L,
    val externalSubtitleUri: Uri? = null,
    val errorMessage: String? = null,
    val ended: Boolean = false,
    val fastSeekLatencyMs: Long = -1L
)
