package dev.jj.player.player.engine

import android.net.Uri
import kotlinx.coroutines.flow.StateFlow

interface PlayerEngine {
    val state: StateFlow<PlayerState>
    val activeDialog: StateFlow<ActiveVlcDialog?>
    fun decoderReadyCount(): Long?
    fun previewGeneration(): Long? = null
    fun currentPositionMs(): Long

    fun attachVideoLayout(layout: PlaybackVideoLayout)
    fun detachVideoLayout()
    fun onBackground(keepAudioPlaying: Boolean)
    fun onForeground(layout: PlaybackVideoLayout)

    fun open(
        uri: Uri,
        title: String,
        startPositionMs: Long = 0L,
        decoderMode: DecoderMode = DecoderMode.AUTO,
        aspectMode: AspectMode = AspectMode.FIT,
        playbackRate: Float = 1f,
        subtitleUris: List<Uri> = emptyList(),
        subtitleLabels: List<String> = emptyList(),
        selectFirstSubtitle: Boolean = true,
        preferredAudioTrackId: Int? = null,
        preferredSubtitleTrackId: Int? = null,
        spuDelayUs: Long = 0L,
        audioDelayUs: Long = 0L,
        externalSubtitleUri: Uri? = null,
        httpUserAgent: String? = null,
        httpReferer: String? = null,
        subtitleSourceUris: List<Uri> = emptyList(),
        autoPlay: Boolean = true
    )

    fun play()
    fun pause()
    fun stop()
    fun togglePlayPause()
    /** Returns whether playback should resume after this gesture. */
    fun pauseForSeekPreview(): Boolean
    fun resumeAfterSeekPreview()

    fun seekTo(positionMs: Long, fast: Boolean = false)
    fun nearestKeyframeMs(positionMs: Long): Long? = null
    fun setAbRepeat(startMs: Long?, endMs: Long?) = Unit
    fun seekBy(deltaMs: Long)
    fun stepNextFrameApprox()

    fun setDecoderMode(mode: DecoderMode)
    fun setAspectMode(mode: AspectMode)
    fun setRate(rate: Float)
    fun setSoftwareVolume(percent: Int)
    fun getSoftwareVolume(): Int
    fun isLocalMedia(): Boolean

    fun selectAudioTrack(trackId: Int)
    fun selectSubtitleTrack(trackId: Int)
    fun selectVideoTrack(trackId: Int)
    fun addExternalSubtitle(uri: Uri, select: Boolean = true, sourceUri: Uri? = uri, label: String? = null)
    fun setSubtitleDelayUs(delayUs: Long)
    fun setAudioDelayUs(delayUs: Long)

    fun clearError()
    fun clearFallbackNotice()
    fun retryCurrent()

    fun submitLoginDialog(username: String, password: String, store: Boolean)
    fun postQuestionDialogAction(which: Int)
    fun dismissVlcDialog()

    fun release()
}
