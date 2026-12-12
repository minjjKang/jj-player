package dev.jj.player.player.ui

import android.net.Uri
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.PlayerState

// Progress, diagnostics and track lists are read directly by the views that display them.
internal data class PlayerControlsState(
    val uri: Uri?,
    val title: String,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val isSeekable: Boolean,
    val durationMs: Long,
    val playbackRate: Float,
    val requestedDecoderMode: DecoderMode,
    val audioOnly: Boolean,
    val hasVideo: Boolean,
    val hasSubtitleTracks: Boolean,
    val subtitleActive: Boolean,
    val errorMessage: String?
)

internal fun PlayerState.controls() = PlayerControlsState(
    uri = uri,
    title = title,
    isPlaying = isPlaying,
    isBuffering = isBuffering,
    isSeekable = isSeekable,
    durationMs = durationMs,
    playbackRate = playbackRate,
    requestedDecoderMode = requestedDecoderMode,
    audioOnly = audioTracks.isNotEmpty() && videoTracks.isEmpty(),
    hasVideo = videoMeta != null || videoTracks.any { it.id >= 0 },
    hasSubtitleTracks = subtitleTracks.any { it.id >= 0 },
    subtitleActive = subtitleTracks.any { it.isSelected && it.id >= 0 },
    errorMessage = errorMessage
)
