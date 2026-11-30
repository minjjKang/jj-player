package dev.jj.player.player.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File

class VlcPlayerEngine(
    context: Context,
    config: VlcEngineConfig = VlcEngineConfig(
        keystorePath = File(context.getDir("keystore", Context.MODE_PRIVATE), "file").absolutePath
    )
) : PlayerEngine, MediaPlayer.EventListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dialogHandler = VlcDialogHandler()
    private val libVlc = LibVLC(appContext, VlcOptionsBuilder.build(config))
    private val mediaPlayer = MediaPlayer(libVlc).apply {
        setEventListener(this@VlcPlayerEngine)
    }

    private val codecReport: DeviceCodecReport by lazy { DeviceCodecInspector.inspect() }

    private var videoLayout: VLCVideoLayout? = null
    private var attachedToViews = false
    @Volatile
    private var released = false
    private var currentPfd: ParcelFileDescriptor? = null

    private var pendingSeekMs = 0L
    private var pendingSubtitleUris: List<Uri> = emptyList()
    private var pendingAudioTrackId: Int? = null
    private var pendingSubtitleTrackId: Int? = null
    private var pendingSpuDelayUs = 0L
    private var pendingAudioDelayUs = 0L
    private var pendingHttpUserAgent: String? = null
    private var pendingHttpReferer: String? = null
    private var swFallbackAttemptedForCurrentOpen = false
    private var currentDecoderMode = DecoderMode.AUTO
    private var backgrounded = false
    private var backgroundKeepAudio = false
    private var backgroundResumePositionMs = 0L
    private var backgroundWasPlaying = false
    private var savedVideoTrackId: Int? = null
    private var pauseOncePlaying = false
    private var networkReconnectAttempts = 0
    private var lastReconnectPosMs = -1L

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    override val activeDialog: StateFlow<ActiveVlcDialog?> = dialogHandler.activeDialog

    init {
        Dialog.setCallbacks(libVlc, dialogHandler)
    }

    override fun attachVideoLayout(layout: VLCVideoLayout) {
        if (released) return
        if (videoLayout === layout && attachedToViews) return
        if (attachedToViews) {
            runCatching { mediaPlayer.detachViews() }
            attachedToViews = false
        }
        videoLayout = layout
        runCatching {
            mediaPlayer.attachViews(layout, null, true, false)
            attachedToViews = true
            applyScaleType(_state.value.aspectMode)
            if (mediaPlayer.hasMedia()) {
                mediaPlayer.updateVideoSurfaces()
            }
        }
    }

    override fun detachVideoLayout() {
        if (attachedToViews) {
            runCatching { mediaPlayer.detachViews() }
            attachedToViews = false
        }
        videoLayout = null
    }

    override fun onBackground(keepAudioPlaying: Boolean) {
        if (released || _state.value.uri == null) {
            detachVideoLayout()
            return
        }
        backgrounded = true
        backgroundKeepAudio = keepAudioPlaying
        backgroundWasPlaying = _state.value.isPlaying || runCatching { mediaPlayer.isPlaying }.getOrDefault(false)
        backgroundResumePositionMs = runCatching { mediaPlayer.time }.getOrDefault(0L)
            .coerceAtLeast(_state.value.positionMs)

        if (keepAudioPlaying) {
            savedVideoTrackId = runCatching { mediaPlayer.videoTrack }.getOrNull()?.takeIf { it >= 0 }
            runCatching { mediaPlayer.videoTrack = -1 }
            detachVideoLayout()
        } else {
            pauseOncePlaying = false
            runCatching { mediaPlayer.stop() }
            closeCurrentPfd()
            detachVideoLayout()
            _state.update {
                it.copy(
                    isPlaying = false,
                    positionMs = backgroundResumePositionMs,
                    ended = false
                )
            }
        }
    }

    override fun onForeground(layout: VLCVideoLayout) {
        if (released) return
        attachVideoLayout(layout)
        if (!backgrounded) return

        val keepAudio = backgroundKeepAudio
        val resumePos = backgroundResumePositionMs
        val wasPlaying = backgroundWasPlaying
        val restoreTrack = savedVideoTrackId
        backgrounded = false
        savedVideoTrackId = null

        if (keepAudio && runCatching { mediaPlayer.hasMedia() }.getOrDefault(false)) {
            val trackId = restoreTrack ?: runCatching {
                mediaPlayer.videoTracks?.firstOrNull { it.id >= 0 }?.id
            }.getOrNull()
            if (trackId != null) {
                runCatching { mediaPlayer.videoTrack = trackId }
            }
            runCatching { mediaPlayer.updateVideoSurfaces() }
            return
        }

        val current = _state.value
        val uri = current.uri ?: return
        pauseOncePlaying = !wasPlaying
        reopenCurrent(
            decoderMode = currentDecoderMode,
            resumePosMs = resumePos,
            fallbackNotice = null
        )
    }

    private fun reopenCurrent(
        decoderMode: DecoderMode,
        resumePosMs: Long,
        fallbackNotice: String?
    ) {
        val current = _state.value
        val uri = current.uri ?: return
        openInternal(
            uri = uri,
            title = current.title,
            startPositionMs = resumePosMs,
            decoderMode = decoderMode,
            aspectMode = current.aspectMode,
            playbackRate = current.playbackRate,
            subtitleUris = pendingSubtitleUris,
            preferredAudioTrackId = current.audioTracks.firstOrNull { it.isSelected }?.id ?: pendingAudioTrackId,
            preferredSubtitleTrackId = current.subtitleTracks.firstOrNull { it.isSelected }?.id ?: pendingSubtitleTrackId,
            spuDelayUs = current.spuDelayUs,
            audioDelayUs = current.audioDelayUs,
            externalSubtitleUri = current.externalSubtitleUri,
            httpUserAgent = pendingHttpUserAgent,
            httpReferer = pendingHttpReferer,
            fallbackNotice = fallbackNotice
        )
    }

    override fun open(
        uri: Uri,
        title: String,
        startPositionMs: Long,
        decoderMode: DecoderMode,
        aspectMode: AspectMode,
        playbackRate: Float,
        subtitleUris: List<Uri>,
        preferredAudioTrackId: Int?,
        preferredSubtitleTrackId: Int?,
        spuDelayUs: Long,
        audioDelayUs: Long,
        externalSubtitleUri: Uri?,
        httpUserAgent: String?,
        httpReferer: String?
    ) {
        swFallbackAttemptedForCurrentOpen = false
        networkReconnectAttempts = 0
        lastReconnectPosMs = -1L
        pauseOncePlaying = false
        openInternal(
            uri = uri,
            title = title,
            startPositionMs = startPositionMs,
            decoderMode = decoderMode,
            aspectMode = aspectMode,
            playbackRate = playbackRate,
            subtitleUris = subtitleUris,
            preferredAudioTrackId = preferredAudioTrackId,
            preferredSubtitleTrackId = preferredSubtitleTrackId,
            spuDelayUs = spuDelayUs,
            audioDelayUs = audioDelayUs,
            externalSubtitleUri = externalSubtitleUri,
            httpUserAgent = httpUserAgent,
            httpReferer = httpReferer,
            fallbackNotice = null
        )
    }

    private fun openInternal(
        uri: Uri,
        title: String,
        startPositionMs: Long,
        decoderMode: DecoderMode,
        aspectMode: AspectMode,
        playbackRate: Float,
        subtitleUris: List<Uri>,
        preferredAudioTrackId: Int?,
        preferredSubtitleTrackId: Int?,
        spuDelayUs: Long,
        audioDelayUs: Long,
        externalSubtitleUri: Uri?,
        httpUserAgent: String?,
        httpReferer: String?,
        fallbackNotice: String?
    ) {
        if (released) return
        backgrounded = false
        runCatching { mediaPlayer.stop() }
        closeCurrentPfd()

        currentDecoderMode = decoderMode
        pendingSeekMs = startPositionMs.coerceAtLeast(0L)
        pendingSubtitleUris = subtitleUris
        pendingAudioTrackId = preferredAudioTrackId
        pendingSubtitleTrackId = preferredSubtitleTrackId
        pendingSpuDelayUs = spuDelayUs
        pendingAudioDelayUs = audioDelayUs
        pendingHttpUserAgent = httpUserAgent
        pendingHttpReferer = httpReferer

        _state.update {
            it.copy(
                uri = uri,
                title = title,
                isPlaying = false,
                bufferingPct = 0f,
                positionMs = pendingSeekMs,
                playbackRate = playbackRate,
                requestedDecoderMode = decoderMode,
                effectiveDecoderLabel = decoderMode.label,
                fallbackNotice = fallbackNotice,
                aspectMode = aspectMode,
                videoMeta = null,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                videoTracks = emptyList(),
                spuDelayUs = spuDelayUs,
                audioDelayUs = audioDelayUs,
                externalSubtitleUri = externalSubtitleUri,
                errorMessage = null,
                ended = false
            )
        }

        val media = createMedia(uri) ?: run {
            _state.update { it.copy(errorMessage = "URI를 열 수 없습니다: $uri") }
            return
        }

        decoderMode.applyTo(media)
        if (!httpUserAgent.isNullOrBlank()) {
            media.addOption(":http-user-agent=$httpUserAgent")
        }
        if (!httpReferer.isNullOrBlank()) {
            media.addOption(":http-referrer=$httpReferer")
        }
        mediaPlayer.media = media
        media.release()

        mediaPlayer.rate = playbackRate
        val layout = videoLayout
        if (layout != null && !attachedToViews) {
            runCatching {
                mediaPlayer.attachViews(layout, null, true, false)
                attachedToViews = true
            }
        }
        applyScaleType(aspectMode)

        subtitleUris.forEachIndexed { index, subUri ->
            mediaPlayer.addSlave(IMedia.Slave.Type.Subtitle, subUri, index == 0 && preferredSubtitleTrackId == null)
        }
        mediaPlayer.play()
    }

    private fun createMedia(uri: Uri): Media? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val pfd = runCatching { appContext.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (pfd != null) {
                currentPfd = pfd
                return Media(libVlc, pfd.fileDescriptor)
            }
        }
        return runCatching { Media(libVlc, uri) }.getOrNull()
    }

    private fun closeCurrentPfd() {
        runCatching { currentPfd?.close() }
        currentPfd = null
    }

    override fun play() {
        if (released) return
        runCatching {
            if (!mediaPlayer.isPlaying) {
                mediaPlayer.play()
            }
        }
    }

    override fun pause() {
        if (released) return
        runCatching {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            }
        }
    }

    override fun stop() {
        if (released) return
        backgrounded = false
        runCatching { mediaPlayer.stop() }
        closeCurrentPfd()
        _state.update { it.copy(isPlaying = false) }
    }

    override fun togglePlayPause() {
        if (released) return
        if (runCatching { mediaPlayer.isPlaying }.getOrDefault(false)) pause() else play()
    }

    override fun seekTo(positionMs: Long, fast: Boolean) {
        if (released) return
        if (!runCatching { mediaPlayer.hasMedia() }.getOrDefault(false)) return
        val duration = _state.value.durationMs
        val clamped = positionMs.coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
        val startedNs = if (fast) SystemClock.elapsedRealtimeNanos() else 0L
        val seekOk = runCatching { mediaPlayer.setTime(clamped, fast) }.isSuccess
        if (!seekOk) return
        val latency = if (fast) (SystemClock.elapsedRealtimeNanos() - startedNs) / 1_000_000L else _state.value.fastSeekLatencyMs
        _state.update {
            it.copy(
                positionMs = clamped,
                fastSeekLatencyMs = latency
            )
        }
    }

    override fun seekBy(deltaMs: Long) {
        seekTo(_state.value.positionMs + deltaMs, fast = false)
    }

    override fun stepNextFrameApprox() {
        val meta = _state.value.videoMeta
        val frameMs = if (meta != null && meta.frameRateNum > 0 && meta.frameRateDen > 0) {
            ((1000L * meta.frameRateDen) / meta.frameRateNum).coerceIn(10L, 100L)
        } else {
            33L
        }
        pause()
        seekBy(frameMs)
    }

    override fun setDecoderMode(mode: DecoderMode) {
        val current = _state.value
        if (current.uri == null) return
        val resumeAt = runCatching { mediaPlayer.time }.getOrDefault(0L).coerceAtLeast(current.positionMs)
        swFallbackAttemptedForCurrentOpen = false
        reopenCurrent(decoderMode = mode, resumePosMs = resumeAt, fallbackNotice = null)
    }

    override fun setAspectMode(mode: AspectMode) {
        applyScaleType(mode)
        _state.update { it.copy(aspectMode = mode) }
    }

    private fun applyScaleType(mode: AspectMode) {
        if (released) return
        runCatching {
            mediaPlayer.videoScale = when (mode) {
                AspectMode.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
                AspectMode.FILL -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                AspectMode.STRETCH -> MediaPlayer.ScaleType.SURFACE_FILL
            }
        }
    }

    override fun setRate(rate: Float) {
        if (released) return
        val clamped = rate.coerceIn(0.25f, 4.0f)
        runCatching { mediaPlayer.rate = clamped }
        _state.update { it.copy(playbackRate = clamped) }
    }

    override fun setSoftwareVolume(percent: Int) {
        mediaPlayer.volume = percent.coerceIn(0, 200)
    }

    override fun getSoftwareVolume(): Int {
        return mediaPlayer.volume.coerceIn(0, 200)
    }

    override fun isLocalMedia(): Boolean {
        val scheme = _state.value.uri?.scheme?.lowercase() ?: return false
        return scheme == "file" || scheme == "content"
    }

    override fun selectAudioTrack(trackId: Int) {
        mediaPlayer.audioTrack = trackId
        refreshTracks()
    }

    override fun selectSubtitleTrack(trackId: Int) {
        mediaPlayer.spuTrack = trackId
        refreshTracks()
    }

    override fun selectVideoTrack(trackId: Int) {
        mediaPlayer.videoTrack = trackId
        refreshTracks()
    }

    override fun addExternalSubtitle(uri: Uri, select: Boolean, sourceUri: Uri?) {
        pendingSubtitleUris = listOf(uri)
        mediaPlayer.addSlave(IMedia.Slave.Type.Subtitle, uri, select)
        _state.update { it.copy(externalSubtitleUri = sourceUri ?: uri) }
    }

    override fun setSubtitleDelayUs(delayUs: Long) {
        pendingSpuDelayUs = delayUs
        mediaPlayer.setSpuDelay(delayUs)
        _state.update { it.copy(spuDelayUs = delayUs) }
    }

    override fun setAudioDelayUs(delayUs: Long) {
        pendingAudioDelayUs = delayUs
        mediaPlayer.setAudioDelay(delayUs)
        _state.update { it.copy(audioDelayUs = delayUs) }
    }

    override fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    override fun clearFallbackNotice() {
        _state.update { it.copy(fallbackNotice = null) }
    }

    override fun retryCurrent() {
        if (released || _state.value.uri == null) return
        networkReconnectAttempts = 0
        lastReconnectPosMs = -1L
        val pos = _state.value.positionMs
        _state.update { it.copy(errorMessage = null) }
        reopenCurrent(decoderMode = currentDecoderMode, resumePosMs = pos, fallbackNotice = null)
    }

    override fun submitLoginDialog(username: String, password: String, store: Boolean) {
        dialogHandler.submitLogin(username, password, store)
    }

    override fun postQuestionDialogAction(which: Int) {
        dialogHandler.postQuestionAction(which)
    }

    override fun dismissVlcDialog() {
        dialogHandler.dismissCurrent()
    }

    override fun release() {
        if (released) return
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { mediaPlayer.setEventListener(null) }
        detachVideoLayout()
        runCatching { mediaPlayer.stop() }
        runCatching { mediaPlayer.release() }
        closeCurrentPfd()
        runCatching { Dialog.setCallbacks(libVlc, null) }
        runCatching { libVlc.release() }
    }

    private fun refreshTracks() {
        val selectedAudio = mediaPlayer.audioTrack
        val selectedSpu = mediaPlayer.spuTrack
        val selectedVideo = mediaPlayer.videoTrack

        val audioTracks = mediaPlayer.audioTracks?.map {
            TrackInfo(id = it.id, name = it.name, isSelected = it.id == selectedAudio)
        }.orEmpty()

        val subtitleTracks = mediaPlayer.spuTracks?.map {
            TrackInfo(id = it.id, name = it.name, isSelected = it.id == selectedSpu)
        }.orEmpty()

        val videoTracks = mediaPlayer.videoTracks?.map {
            TrackInfo(id = it.id, name = it.name, isSelected = it.id == selectedVideo)
        }.orEmpty()

        val vTrack = mediaPlayer.currentVideoTrack
        val meta = vTrack?.let {
            VideoTrackMeta(
                codec = it.codec,
                width = it.width,
                height = it.height,
                frameRateNum = it.frameRateNum,
                frameRateDen = it.frameRateDen
            )
        }

        val effectiveLabel = computeEffectiveDecoderLabel(currentDecoderMode, meta?.codec)

        _state.update {
            it.copy(
                videoMeta = meta,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                videoTracks = videoTracks,
                effectiveDecoderLabel = effectiveLabel
            )
        }
    }

    private fun computeEffectiveDecoderLabel(mode: DecoderMode, codecFourCc: String?): String {
        if (mode == DecoderMode.SW) return DecoderMode.SW.label
        val mime = mapCodecToMime(codecFourCc) ?: return mode.label
        val hasHw = codecReport.entriesByMime[mime]?.any { it.isHardware } == true
        return if (hasHw) mode.label else "SW (기기 미지원)"
    }

    private fun mapCodecToMime(codec: String?): String? {
        val lower = codec?.lowercase() ?: return null
        return when {
            lower.contains("h264") || lower.contains("avc") -> "video/avc"
            lower.contains("hevc") || lower.contains("h265") || lower.contains("hvc1") -> "video/hevc"
            lower.contains("av01") || lower.contains("av1") -> "video/av01"
            lower.contains("vp9") || lower.contains("vp09") -> "video/x-vnd.on2.vp9"
            lower.contains("mp2v") || lower.contains("mpeg") -> "video/mpeg2"
            else -> null
        }
    }

    override fun onEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                _state.update { it.copy(bufferingPct = 0f, ended = false) }
            }
            MediaPlayer.Event.Buffering -> {
                _state.update { it.copy(bufferingPct = event.buffering) }
            }
            MediaPlayer.Event.Playing -> {
                val length = mediaPlayer.length.coerceAtLeast(0L)
                if (pendingSeekMs > 0L) {
                    val target = pendingSeekMs
                    pendingSeekMs = 0L
                    mediaPlayer.setTime(target, false)
                }
                pendingAudioTrackId?.let { desiredAudio ->
                    pendingAudioTrackId = null
                    if (mediaPlayer.audioTracks?.any { it.id == desiredAudio } == true) {
                        mediaPlayer.audioTrack = desiredAudio
                    }
                }
                pendingSubtitleTrackId?.let { desiredSub ->
                    pendingSubtitleTrackId = null
                    if (mediaPlayer.spuTracks?.any { it.id == desiredSub } == true) {
                        mediaPlayer.spuTrack = desiredSub
                    }
                }
                if (pendingSpuDelayUs != 0L) {
                    mediaPlayer.setSpuDelay(pendingSpuDelayUs)
                }
                if (pendingAudioDelayUs != 0L) {
                    mediaPlayer.setAudioDelay(pendingAudioDelayUs)
                }
                _state.update {
                    it.copy(
                        isPlaying = true,
                        bufferingPct = 100f,
                        durationMs = length,
                        ended = false
                    )
                }
                refreshTracks()
                if (pauseOncePlaying) {
                    pauseOncePlaying = false
                    mainHandler.postDelayed({
                        if (!released) pause()
                    }, 150L)
                }
            }
            MediaPlayer.Event.Paused -> {
                _state.update { it.copy(isPlaying = false) }
            }
            MediaPlayer.Event.Stopped -> {
                _state.update { it.copy(isPlaying = false) }
            }
            MediaPlayer.Event.EndReached -> {
                val current = _state.value
                if (!isLocalMedia() && isPrematureEof(current.positionMs, current.durationMs) && current.uri != null) {
                    if (networkReconnectAttempts < MAX_NETWORK_RECONNECT_ATTEMPTS) {
                        networkReconnectAttempts += 1
                        val attempt = networkReconnectAttempts
                        val resumePos = current.positionMs
                        lastReconnectPosMs = resumePos
                        _state.update { it.copy(isPlaying = false, ended = false) }
                        mainHandler.postDelayed({
                            if (!released && _state.value.uri == current.uri) {
                                reopenCurrent(
                                    decoderMode = currentDecoderMode,
                                    resumePosMs = resumePos,
                                    fallbackNotice = "네트워크 재연결 중... ($attempt/$MAX_NETWORK_RECONNECT_ATTEMPTS)"
                                )
                            }
                        }, RECONNECT_DELAY_MS)
                    } else {
                        _state.update {
                            it.copy(
                                isPlaying = false,
                                ended = false,
                                errorMessage = "네트워크 연결이 끊어졌습니다. 다시 시도해 주세요."
                            )
                        }
                    }
                } else {
                    _state.update { it.copy(isPlaying = false, ended = true) }
                }
            }
            MediaPlayer.Event.TimeChanged -> {
                val pos = event.timeChanged.coerceAtLeast(0L)
                if (networkReconnectAttempts > 0 && lastReconnectPosMs >= 0L && pos - lastReconnectPosMs >= 5_000L) {
                    networkReconnectAttempts = 0
                    lastReconnectPosMs = -1L
                }
                _state.update { it.copy(positionMs = pos) }
            }
            MediaPlayer.Event.LengthChanged -> {
                _state.update { it.copy(durationMs = event.lengthChanged.coerceAtLeast(0L)) }
            }
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESSelected -> {
                refreshTracks()
            }
            MediaPlayer.Event.EncounteredError -> {
                val current = _state.value
                if (currentDecoderMode != DecoderMode.SW && !swFallbackAttemptedForCurrentOpen && current.uri != null) {
                    swFallbackAttemptedForCurrentOpen = true
                    // libVLC forbids synchronous stop/re-open inside its native event callback.
                    mainHandler.post {
                        if (!released && _state.value.uri == current.uri) {
                            reopenCurrent(
                                decoderMode = DecoderMode.SW,
                                resumePosMs = current.positionMs,
                                fallbackNotice = "HW 디코더 실패 → SW로 전환됨"
                            )
                        }
                    }
                } else {
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            errorMessage = "재생 오류 (${currentDecoderMode.label} 모드). 다른 디코더 모드로 전환해 보세요."
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_NETWORK_RECONNECT_ATTEMPTS = 3
        private const val RECONNECT_DELAY_MS = 600L

        fun isPrematureEof(positionMs: Long, durationMs: Long): Boolean {
            return durationMs > 10_000L && positionMs > 0L && (durationMs - positionMs) > 5_000L
        }
    }
}
