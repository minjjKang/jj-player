package dev.jj.player.player.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dev.jj.player.R
import dev.jj.player.media.HttpRangeFile
import dev.jj.player.media.UriResolver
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
    private val config: VlcEngineConfig = VlcEngineConfig(
        keystorePath = File(context.getDir("keystore", Context.MODE_PRIVATE), "file").absolutePath
    )
) : PlayerEngine, MediaPlayer.EventListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dialogHandler = VlcDialogHandler()
    private val vlcOptions = VlcOptionsBuilder.build(config)
    private val libVlc = LibVLC(appContext, vlcOptions)
    private val vlcDiagnostics = VlcDiagnostics(libVlc, vlcOptions)
    private val diagnosticSampler = PlaybackDiagnosticsSampler()
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val mediaPlayer = MediaPlayer(libVlc).apply {
        setEventListener(this@VlcPlayerEngine)
    }

    private var videoLayout: VLCVideoLayout? = null
    private var attachedToViews = false
    @Volatile
    private var released = false
    private var currentPfd: ParcelFileDescriptor? = null
    internal var rangeFile: HttpRangeFile? = null
        private set
    internal var nextRangeFile: HttpRangeFile? = null

    private var pendingSeekMs = 0L
    private var mediaHasInitialStartTime = false
    private var selectFirstExternalSubtitle = true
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
    private var resumeAfterScrub = false
    private val networkRecovery = NetworkReadRecovery()
    private val loopbackSeekScheduler = LoopbackSeekScheduler(
        seekTimeoutMs = maxOf(1_000L, config.networkCachingMs + 500L),
        bufferingTimeoutMs = maxOf(5_000L, config.networkCachingMs + 2_000L),
        seek = ::performSeek,
        isPaused = { mediaPlayer.playerState == IMedia.State.Paused },
        postTimeout = { callback, delayMs -> mainHandler.postDelayed(callback, delayMs) },
        cancelTimeout = { mainHandler.removeCallbacks(it) }
    )
    private var pendingReopen: Runnable? = null
    private var inputTerminated = false
    private var hasPlayedCurrentInput = false
    private var recoveringNetworkInput = false
    private var selectedVideoTrack = -1
    private var diagnosticsStableAfterMs = 0L
    private val diagnosticTick = object : Runnable {
        override fun run() {
            if (released || !_state.value.isPlaying) return
            sampleDiagnostics()
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    override val activeDialog: StateFlow<ActiveVlcDialog?> = dialogHandler.activeDialog
    override fun decoderReadyCount(): Long? = vlcDiagnostics.decoderReadyCount()
    override fun previewGeneration(): Long? = vlcDiagnostics.previewGeneration()

    override fun currentPositionMs(): Long =
        if (released) _state.value.positionMs
        else runCatching { mediaPlayer.time }.getOrNull()?.takeIf { it >= 0L } ?: _state.value.positionMs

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
        loopbackSeekScheduler.clear()
        if (attachedToViews) {
            runCatching { mediaPlayer.detachViews() }
            attachedToViews = false
        }
        videoLayout = null
        resetDiagnosticWindow()
    }

    override fun onBackground(keepAudioPlaying: Boolean) {
        if (released || _state.value.uri == null) {
            detachVideoLayout()
            return
        }
        if (keepAudioPlaying) resumeAfterSeekPreview()
        resumeAfterScrub = false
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
            cancelPendingReopen()
            inputTerminated = true
            runCatching { mediaPlayer.stop() }
            stopDiagnostics(clearModules = true)
            closeCurrentPfd()
            detachVideoLayout()
            _state.update {
                it.copy(
                    isPlaying = false,
                    isSeekable = false,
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
        fallbackNotice: String?,
        recoveringNetwork: Boolean = false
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
            preferredSubtitleTrackId = if (current.subtitlesExplicitlyDisabled) -1 else
                current.subtitleTracks.firstOrNull { it.isSelected && it.id >= 0 }?.id ?: pendingSubtitleTrackId,
            spuDelayUs = current.spuDelayUs,
            audioDelayUs = current.audioDelayUs,
            externalSubtitleUri = current.externalSubtitleUri,
            httpUserAgent = pendingHttpUserAgent,
            httpReferer = pendingHttpReferer,
            fallbackNotice = fallbackNotice,
            recoveringNetwork = recoveringNetwork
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
        selectFirstSubtitle: Boolean,
        preferredAudioTrackId: Int?,
        preferredSubtitleTrackId: Int?,
        spuDelayUs: Long,
        audioDelayUs: Long,
        externalSubtitleUri: Uri?,
        httpUserAgent: String?,
        httpReferer: String?
    ) {
        selectFirstExternalSubtitle = selectFirstSubtitle
        rangeFile = nextRangeFile?.takeIf { it.uri == uri }
        nextRangeFile = null
        swFallbackAttemptedForCurrentOpen = false
        networkRecovery.reset()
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
        fallbackNotice: String?,
        recoveringNetwork: Boolean = false
    ) {
        if (released) return
        resumeAfterScrub = false
        loopbackSeekScheduler.clear()
        cancelPendingReopen()
        if (!recoveringNetwork) backgrounded = false
        runCatching { mediaPlayer.stop() }
        // LibVLC queues its Java callbacks on the main thread. Discard events from the old input.
        mediaPlayer.setEventListener(this)
        dialogHandler.resetInteractivePromptHistory()
        inputTerminated = false
        hasPlayedCurrentInput = false
        recoveringNetworkInput = recoveringNetwork
        closeCurrentPfd()
        mainHandler.removeCallbacks(diagnosticTick)
        vlcDiagnostics.reset()
        diagnosticSampler.reset()
        selectedVideoTrack = -1
        diagnosticsStableAfterMs = 0L

        currentDecoderMode = decoderMode
        val initialPositionMs = startPositionMs.coerceAtLeast(0L)
        pendingSeekMs = initialPositionMs
        mediaHasInitialStartTime = false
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
                isSeekable = false,
                bufferingPct = 0f,
                positionMs = initialPositionMs,
                durationMs = 0L,
                playbackRate = playbackRate,
                requestedDecoderMode = decoderMode,
                diagnostics = PlaybackDiagnostics(),
                fallbackNotice = fallbackNotice,
                aspectMode = aspectMode,
                videoMeta = null,
                audioTracks = emptyList(),
                subtitlesExplicitlyDisabled = preferredSubtitleTrackId == -1,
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
            if (recoveringNetwork) {
                inputTerminated = true
                reconnectAfterReadFailure()
            } else {
                _state.update { it.copy(errorMessage = "URI를 열 수 없습니다: $uri") }
            }
            return
        }

        decoderMode.applyTo(media)
        if (config.extraOptions.isBlank()) {
            if (rangeFile != null || UriResolver.isOnDeviceStorage(uri)) {
                media.addOption(":file-caching=50")
            } else if (!recoveringNetwork && !networkRecovery.inProgress &&
                config.networkCachingMs == DEFAULT_NETWORK_CACHING_MS &&
                (uri.scheme == "smb" || (isHttpMedia() &&
                    uri.lastPathSegment?.substringAfterLast('.')?.lowercase() in PROGRESSIVE_EXTENSIONS))
            ) {
                // Use a short preroll for file playback. Recovery uses the full configured cache.
                media.addOption(":network-caching=250")
            }
        }
        // Limit dav1d's decode queue and leave CPU time for audio and output during preroll.
        // An explicit thread count (including auto in the advanced options) takes precedence.
        if (isLocalMedia() && Runtime.getRuntime().availableProcessors() > LOCAL_DAV1D_THREADS &&
            vlcOptions.none { it.substringBefore('=') == "--dav1d-thread-frames" }
        ) {
            media.addOption(":dav1d-thread-frames=$LOCAL_DAV1D_THREADS")
        }
        if (initialPositionMs > 0L && (isLocalMedia() || rangeFile != null || (recoveringNetwork && isHttpMedia()))) {
            // Let VLC queue the seek during input initialization, before the Playing event.
            media.addOption(":start-time=${initialPositionMs / 1_000.0}")
            media.addOption(":no-input-fast-seek")
            pendingSeekMs = 0L
            mediaHasInitialStartTime = true
        }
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
            mediaPlayer.addSlave(IMedia.Slave.Type.Subtitle, subUri, index == 0 && selectFirstExternalSubtitle && preferredSubtitleTrackId == null)
        }
        mediaPlayer.play()
    }

    private fun createMedia(uri: Uri): Media? {
        rangeFile?.let { file ->
            val media = runCatching {
                val descriptor = file.openDescriptor(appContext)
                currentPfd = descriptor
                Media(libVlc, descriptor.fileDescriptor)
            }.getOrNull()
            if (media != null) return media
            closeCurrentPfd()
            rangeFile = null
        }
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
        resumeAfterScrub = false
        if (released || pendingReopen != null) return
        if (inputTerminated && recoveringNetworkInput && !_state.value.ended) {
            retryCurrent()
            return
        }
        runCatching {
            val playerState = mediaPlayer.playerState
            val stoppedOrEnded = playerState == IMedia.State.Stopped ||
                playerState == IMedia.State.Ended || _state.value.ended
            if (mediaHasInitialStartTime && stoppedOrEnded) {
                // A new input would reuse the previous media's start-time option.
                reopenCurrent(currentDecoderMode, resumePosMs = 0L, fallbackNotice = null)
            } else if (!mediaPlayer.isPlaying) {
                if (inputTerminated) {
                    inputTerminated = false
                    hasPlayedCurrentInput = false
                    mediaPlayer.setEventListener(this)
                    dialogHandler.resetInteractivePromptHistory()
                    vlcDiagnostics.reset()
                }
                mediaPlayer.play()
            }
        }
    }

    override fun pause() {
        resumeAfterScrub = false
        if (released) return
        runCatching {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            }
        }
    }

    override fun pauseForSeekPreview(): Boolean {
        if (released || backgrounded) return false
        if (runCatching { mediaPlayer.isPlaying }.getOrDefault(false)) {
            resumeAfterScrub = runCatching { mediaPlayer.pause() }.isSuccess
        }
        return resumeAfterScrub
    }

    override fun resumeAfterSeekPreview() {
        loopbackSeekScheduler.flushPending()
        if (!resumeAfterScrub) return
        resumeAfterScrub = false
        // A short tap can end before VLC reports the pause requested on touch-down.
        if (!released && !backgrounded && !_state.value.ended) runCatching { mediaPlayer.play() }
    }

    override fun stop() {
        resumeAfterScrub = false
        if (released) return
        loopbackSeekScheduler.clear()
        backgrounded = false
        cancelPendingReopen()
        inputTerminated = true
        runCatching { mediaPlayer.stop() }
        stopDiagnostics(clearModules = true)
        closeCurrentPfd()
        rangeFile = null
        _state.update { it.copy(isPlaying = false, isSeekable = false) }
    }

    override fun togglePlayPause() {
        if (released) return
        if (runCatching { mediaPlayer.isPlaying }.getOrDefault(false)) pause() else play()
    }

    override fun seekTo(positionMs: Long, fast: Boolean) {
        if (!released && !inputTerminated && rangeFile == null && isLoopbackHttpMedia()) {
            loopbackSeekScheduler.request(clampSeekPosition(positionMs), fast)
        } else {
            performSeek(positionMs, fast)
        }
    }

    private fun clampSeekPosition(positionMs: Long): Long {
        val duration = _state.value.durationMs
        return positionMs.coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
    }

    private fun performSeek(positionMs: Long, fast: Boolean): Boolean {
        if (released || !runCatching { mediaPlayer.isSeekable }.getOrDefault(false)) return false
        val clamped = clampSeekPosition(positionMs)
        val startedNs = if (fast) SystemClock.elapsedRealtimeNanos() else 0L
        val seekOk = runCatching { mediaPlayer.setTime(clamped, fast) >= 0L }.getOrDefault(false)
        if (!seekOk) return false
        networkRecovery.onSeek(clamped)
        resetDiagnosticWindow()
        val latency = if (fast) (SystemClock.elapsedRealtimeNanos() - startedNs) / 1_000_000L else _state.value.fastSeekLatencyMs
        _state.update {
            it.copy(
                positionMs = clamped,
                fastSeekLatencyMs = latency
            )
        }
        return true
    }

    override fun seekBy(deltaMs: Long) {
        val base = loopbackSeekScheduler.requestedPositionMs ?: _state.value.positionMs
        seekTo(base + deltaMs, fast = false)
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
        resetDiagnosticWindow()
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

    private fun isHttpMedia(): Boolean {
        val scheme = _state.value.uri?.scheme
        return scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)
    }

    private fun isLoopbackHttpMedia(): Boolean =
        isHttpMedia() && NetworkReadRecovery.isLoopbackHost(_state.value.uri?.host)

    private fun hasRecentHttpSampleFailure(): Boolean = isHttpMedia() &&
        vlcDiagnostics.hasRecentMp4ReadFailure(maxOf(5_000L, config.networkCachingMs + 2_000L))

    private fun shouldReconnectAfterStartupFailure(current: PlayerState): Boolean =
        NetworkReadRecovery.shouldReconnectAfterStartupFailure(
            isHttp = isHttpMedia(),
            host = current.uri?.host,
            hasPlayed = hasPlayedCurrentInput,
            durationMs = current.durationMs,
            interactivePromptShown = dialogHandler.interactivePromptShown
        )

    private fun postReopen(delayMs: Long, reopen: () -> Unit) {
        val action = Runnable {
            pendingReopen = null
            if (!released) reopen()
        }
        pendingReopen = action
        mainHandler.postDelayed(action, delayMs)
    }

    private fun cancelPendingReopen() {
        val action = pendingReopen ?: return
        mainHandler.removeCallbacks(action)
        pendingReopen = null
        clearFallbackNotice()
    }

    private fun reconnectAfterReadFailure() {
        // Reopen through VLC's native HTTP access, including its authentication and retry handling.
        rangeFile = null
        val current = _state.value
        val resumePosition = networkRecovery.resumePosition(current.positionMs, current.durationMs)
        val attempt = networkRecovery.nextAttempt(resumePosition)
        val isHttp = isHttpMedia()
        val isLoopbackHttp = isLoopbackHttpMedia()
        recoveringNetworkInput = isHttp
        dialogHandler.clearError()
        if (attempt == null) {
            val message = if (isLoopbackHttp) {
                R.string.loopback_playback_read_error
            } else {
                R.string.network_playback_read_error
            }
            _state.update {
                it.copy(
                    positionMs = resumePosition,
                    fallbackNotice = null,
                    errorMessage = appContext.getString(message)
                )
            }
            return
        }
        postReopen(attempt.delayMs(isLoopbackHttp)) {
            reopenCurrent(
                decoderMode = currentDecoderMode,
                resumePosMs = attempt.positionMs,
                fallbackNotice = null,
                recoveringNetwork = isHttp
            )
        }
        val notice = appContext.getString(
            R.string.network_playback_reconnecting, attempt.number, NetworkReadRecovery.MAX_ATTEMPTS
        )
        _state.update { it.copy(positionMs = resumePosition, fallbackNotice = notice) }
    }

    override fun selectAudioTrack(trackId: Int) {
        pendingAudioTrackId = null
        mediaPlayer.audioTrack = trackId
        refreshTracks()
    }

    override fun selectSubtitleTrack(trackId: Int) {
        pendingSubtitleTrackId = null
        _state.update { it.copy(subtitlesExplicitlyDisabled = trackId == -1) }
        mediaPlayer.spuTrack = trackId
        refreshTracks()
    }

    override fun selectVideoTrack(trackId: Int) {
        mediaPlayer.videoTrack = trackId
        refreshTracks()
    }

    override fun addExternalSubtitle(uri: Uri, select: Boolean, sourceUri: Uri?) {
        if (select) {
            pendingSubtitleTrackId = null
            _state.update { it.copy(subtitlesExplicitlyDisabled = false) }
        }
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
        val recoveringNetwork = recoveringNetworkInput
        val pos = _state.value.positionMs
        if (recoveringNetwork) networkRecovery.startManualRetry(pos) else networkRecovery.reset()
        reopenCurrent(
            decoderMode = currentDecoderMode,
            resumePosMs = pos,
            fallbackNotice = null,
            recoveringNetwork = recoveringNetwork
        )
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
        cancelPendingReopen()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { mediaPlayer.setEventListener(null) }
        detachVideoLayout()
        runCatching { mediaPlayer.stop() }
        runCatching { mediaPlayer.release() }
        closeCurrentPfd()
        runCatching { Dialog.setCallbacks(libVlc, null) }
        vlcDiagnostics.close()
        runCatching { libVlc.release() }
    }

    private fun refreshTracks() {
        pendingAudioTrackId?.let { id ->
            if (mediaPlayer.audioTracks?.any { it.id == id } == true && mediaPlayer.setAudioTrack(id)) {
                pendingAudioTrackId = null
            }
        }
        pendingSubtitleTrackId?.let { id ->
            if (mediaPlayer.spuTracks?.any { it.id == id } == true && mediaPlayer.setSpuTrack(id)) {
                pendingSubtitleTrackId = null
            }
        }
        val selectedAudio = mediaPlayer.audioTrack
        val selectedSpu = mediaPlayer.spuTrack
        val selectedVideo = mediaPlayer.videoTrack
        if (selectedVideoTrack != selectedVideo) {
            selectedVideoTrack = selectedVideo
            resetDiagnosticWindow()
        }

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

        _state.update {
            it.copy(
                videoMeta = meta,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                videoTracks = videoTracks
            )
        }
    }

    private fun resetDiagnosticWindow() {
        diagnosticsStableAfterMs = SystemClock.elapsedRealtime() + 1_000L
        diagnosticSampler.reset()
        _state.update { current ->
            current.copy(diagnostics = current.diagnostics.copy(
                decodedCountPerSecond = null,
                displayedFps = null,
                processCpuPercent = null,
                sustainedFrameLoss = false,
                sustainedLowOutput = false
            ))
        }
    }

    private fun stopDiagnostics(clearModules: Boolean) {
        mainHandler.removeCallbacks(diagnosticTick)
        resetDiagnosticWindow()
        if (clearModules) {
            _state.update {
                it.copy(diagnostics = it.diagnostics.copy(modules = ActiveVideoModules()))
            }
        }
    }

    private fun sampleDiagnostics() {
        val current = _state.value
        val now = SystemClock.elapsedRealtime()
        val modules = vlcDiagnostics.read()
        val frames = if (current.videoMeta != null || modules.decoder != null) {
            val media = mediaPlayer.media
            try {
                media?.stats
                    ?.takeIf { it.decodedVideo >= 0 && it.displayedPictures >= 0 && it.lostPictures >= 0 }
                    ?.let { VideoFrameCounts(it.decodedVideo, it.displayedPictures, it.lostPictures) }
            } finally {
                media?.release()
            }
        } else {
            null
        }
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager?.currentThermalStatus
        } else {
            null
        }
        val reading = diagnosticSampler.sample(
            timeMs = now,
            cpuMs = Process.getElapsedCpuTime(),
            frames = frames,
            modules = modules,
            thermalStatus = thermalStatus,
            stablePlayback = !backgrounded && current.bufferingPct >= 100f &&
                attachedToViews && now >= diagnosticsStableAfterMs,
            expectedOutputFps = current.videoMeta?.sourceFps?.times(current.playbackRate)
        )
        _state.update { it.copy(diagnostics = reading) }
        if (config.verboseLogs) {
            Log.i("PlaybackDiagnostics",
                "elapsed_ms=$now position_ms=${current.positionMs} rate=${current.playbackRate} " +
                    "codec=${current.videoMeta?.codec} width=${current.videoMeta?.width} " +
                    "height=${current.videoMeta?.height} source_fps=${current.videoMeta?.sourceFps} " +
                    "decoder=${modules.decoder} vout=${modules.output} bit_depth=${modules.decodedBitDepth} " +
                    "decoded=${frames?.decoded} displayed=${frames?.displayed} lost=${frames?.lost} " +
                    "decoded_per_sec=${reading.decodedCountPerSecond} displayed_fps=${reading.displayedFps} " +
                    "cpu_percent=${reading.processCpuPercent} thermal_status=$thermalStatus " +
                    "sustained_loss=${reading.sustainedFrameLoss} low_output=${reading.sustainedLowOutput}")
        }
    }

    override fun onEvent(event: MediaPlayer.Event) {
        if (released || inputTerminated) return
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                _state.update { it.copy(bufferingPct = 0f, ended = false) }
            }
            MediaPlayer.Event.Buffering -> {
                if (_state.value.bufferingPct >= 100f && event.buffering < 100f) resetDiagnosticWindow()
                _state.update { it.copy(bufferingPct = event.buffering) }
                loopbackSeekScheduler.onBuffering(event.buffering)
            }
            MediaPlayer.Event.Playing -> {
                hasPlayedCurrentInput = true
                val length = mediaPlayer.length.coerceAtLeast(0L)
                val seekable = mediaPlayer.isSeekable
                if (pendingSeekMs > 0L) {
                    val target = pendingSeekMs
                    pendingSeekMs = 0L
                    if (seekable) {
                        if (isLoopbackHttpMedia()) {
                            loopbackSeekScheduler.request(target)
                        } else {
                            mediaPlayer.setTime(target, false)
                        }
                    }
                }
                if (pendingSpuDelayUs != 0L) {
                    mediaPlayer.setSpuDelay(pendingSpuDelayUs)
                }
                if (pendingAudioDelayUs != 0L) {
                    mediaPlayer.setAudioDelay(pendingAudioDelayUs)
                }
                if (backgrounded && backgroundKeepAudio) {
                    runCatching { mediaPlayer.videoTrack = -1 }
                }
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isSeekable = seekable,
                        bufferingPct = 100f,
                        durationMs = length,
                        ended = false
                    )
                }
                refreshTracks()
                resetDiagnosticWindow()
                mainHandler.removeCallbacks(diagnosticTick)
                mainHandler.post(diagnosticTick)
                if (pauseOncePlaying) {
                    pauseOncePlaying = false
                    mainHandler.postDelayed({
                        if (!released) pause()
                    }, 150L)
                }
            }
            MediaPlayer.Event.Paused -> {
                stopDiagnostics(clearModules = false)
                _state.update { it.copy(isPlaying = false) }
                loopbackSeekScheduler.onPaused()
            }
            MediaPlayer.Event.Stopped -> {
                loopbackSeekScheduler.clear()
                stopDiagnostics(clearModules = true)
                _state.update { it.copy(isPlaying = false, isSeekable = false) }
            }
            MediaPlayer.Event.EndReached -> {
                resumeAfterScrub = false
                inputTerminated = true
                loopbackSeekScheduler.clear()
                stopDiagnostics(clearModules = true)
                _state.update { it.copy(isPlaying = false, isSeekable = false) }
                val current = _state.value
                val unexpectedEnd = NetworkReadRecovery.shouldReconnectOnEnd(
                    isNetwork = current.uri != null && !isLocalMedia(),
                    recentHttpSampleFailure = hasRecentHttpSampleFailure(),
                    interruptedReopen = recoveringNetworkInput && !hasPlayedCurrentInput,
                    positionMs = current.positionMs,
                    durationMs = current.durationMs
                )
                val rangeInputFailed = rangeFile?.let { it.failed || !hasPlayedCurrentInput || current.durationMs == 0L } == true
                if (rangeInputFailed || unexpectedEnd || shouldReconnectAfterStartupFailure(current)) {
                    reconnectAfterReadFailure()
                } else {
                    networkRecovery.reset()
                    recoveringNetworkInput = false
                    _state.update { it.copy(ended = true) }
                }
            }
            MediaPlayer.Event.TimeChanged -> {
                val pos = event.timeChanged.coerceAtLeast(0L)
                networkRecovery.onPlaybackTime(pos)
                if (hasPlayedCurrentInput && !networkRecovery.inProgress) recoveringNetworkInput = false
                _state.update { it.copy(positionMs = pos) }
            }
            MediaPlayer.Event.LengthChanged -> {
                _state.update { it.copy(durationMs = event.lengthChanged.coerceAtLeast(0L)) }
            }
            MediaPlayer.Event.SeekableChanged -> {
                _state.update { it.copy(isSeekable = event.seekable) }
            }
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> {
                refreshTracks()
            }
            MediaPlayer.Event.EncounteredError -> {
                resumeAfterScrub = false
                inputTerminated = true
                loopbackSeekScheduler.clear()
                stopDiagnostics(clearModules = true)
                _state.update { it.copy(isPlaying = false, isSeekable = false) }
                val current = _state.value
                if (rangeFile != null || (recoveringNetworkInput && !hasPlayedCurrentInput) ||
                    hasRecentHttpSampleFailure() || shouldReconnectAfterStartupFailure(current)
                ) {
                    reconnectAfterReadFailure()
                } else if (currentDecoderMode != DecoderMode.SW && !swFallbackAttemptedForCurrentOpen && current.uri != null) {
                    swFallbackAttemptedForCurrentOpen = true
                    // libVLC forbids synchronous stop/re-open inside its native event callback.
                    postReopen(0L) {
                        reopenCurrent(
                            decoderMode = DecoderMode.SW,
                            resumePosMs = current.positionMs,
                            fallbackNotice = "HW 디코더 실패 → SW로 전환됨"
                        )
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
        private val PROGRESSIVE_EXTENSIONS = setOf("mp4", "m4v", "mov", "mkv", "webm", "avi")
        private const val LOCAL_DAV1D_THREADS = 4
    }
}
