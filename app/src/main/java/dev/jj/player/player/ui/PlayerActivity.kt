package dev.jj.player.player.ui

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.SideEffect
import dev.jj.player.player.engine.PlaybackEngines
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import dev.jj.player.ui.icons.AspectRatio
import dev.jj.player.ui.icons.Audiotrack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import dev.jj.player.ui.icons.Pause
import dev.jj.player.ui.icons.PhotoCamera
import dev.jj.player.ui.icons.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import dev.jj.player.ui.icons.ScreenRotation
import dev.jj.player.ui.icons.SkipNext
import dev.jj.player.ui.icons.SkipPrevious
import dev.jj.player.ui.icons.Subtitles
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import dev.jj.player.R
import dev.jj.player.data.AppDatabase
import dev.jj.player.data.AppSettings
import dev.jj.player.data.EndBehavior
import dev.jj.player.data.MediaStateEntity
import dev.jj.player.data.MediaStateRepository
import dev.jj.player.data.ResumeMode
import dev.jj.player.data.SettingsRepository
import dev.jj.player.entry.IntentParser
import dev.jj.player.entry.PlayRequest
import dev.jj.player.media.FolderPlaylist
import dev.jj.player.media.HttpPageCache
import dev.jj.player.media.UriResolver
import dev.jj.player.settings.SettingsActivity
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.ExoPlayerEngine
import dev.jj.player.player.engine.ExoSubtitleSupport
import dev.jj.player.player.engine.PlayerState
import dev.jj.player.player.engine.TrackInfo
import dev.jj.player.player.gesture.BrightnessController
import dev.jj.player.player.gesture.GestureCallback
import dev.jj.player.player.gesture.GestureConfig
import dev.jj.player.player.gesture.GestureController
import dev.jj.player.player.gesture.GestureHudState
import dev.jj.player.player.gesture.HapticCue
import dev.jj.player.player.gesture.SeekBarPress
import dev.jj.player.player.gesture.PlaybackSnapshot
import dev.jj.player.player.gesture.PrecisionLevel
import dev.jj.player.player.gesture.SeekBarPrecisionController
import dev.jj.player.player.gesture.VolumeController
import dev.jj.player.player.service.PlaybackService
import dev.jj.player.subtitle.NetworkSubtitleResolver
import dev.jj.player.subtitle.PreparedSubtitle
import dev.jj.player.subtitle.SubtitlePreprocessor
import dev.jj.player.subtitle.SubtitleResolver
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJPlayerTheme
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.jjOutlinedTextFieldColors
import dev.jj.player.ui.theme.playerOverlayBorder
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlayTextShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.jj.player.player.engine.PlaybackVideoLayout
import java.util.Locale
import kotlin.math.abs

private data class ResumePrompt(
    val savedState: MediaStateEntity,
    val choice: ResumeChoice = ResumeChoice(savedState.positionMs)
)

// Older history uses -1 for both unknown and unselected tracks.
private const val SUBTITLES_DISABLED = -2

class PlayerActivity : ComponentActivity() {

    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository by lazy { MediaStateRepository(AppDatabase.getInstance(this).mediaStateDao()) }
    private lateinit var settingsRepository: SettingsRepository

    private val engineFlow = PlaybackEngines.engine
    private var serviceBound = false
    private var serviceStartPending = false
    private var requestJob: Job? = null
    private var openedRequest: PlayRequest? = null
    private var waitingForPrimary = false

    private fun startPlaybackServiceIfPending() {
        if (!serviceStartPending || uiResumePrompt != null) return
        serviceStartPending = false
        if (isFinishing || serviceBound) return
        val serviceIntent = Intent(this, PlaybackService::class.java)
        startService(serviceIntent)
        serviceBound = bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)
    }
    private var attachedLayout: PlaybackVideoLayout? = null
    private var pendingControls: (() -> ComposeView)? = null

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            if (engineFlow.value != null) window.decorView.requestUnbufferedDispatch(event)
            pendingControls?.invoke()?.let { overlay ->
                // The new child needs bounds before this same down event is dispatched.
                val parent = overlay.parent as View
                overlay.measure(
                    View.MeasureSpec.makeMeasureSpec(parent.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(parent.height, View.MeasureSpec.EXACTLY)
                )
                overlay.layout(0, 0, parent.width, parent.height)
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun videoLayout() = attachedLayout ?: PlaybackVideoLayout(this).also { attachedLayout = it }

    private var transientInfoMsg by mutableStateOf<String?>(null)
    private var transientInfoJob: Job? = null
    private var uiShowPipPrompt by mutableStateOf(false)
    private var pendingPipPromptOnResume by mutableStateOf(false)
    private var pipPromptTriggeredByButton by mutableStateOf(false)
    private lateinit var orientationController: PlayerOrientationController
    private var orientationListener: OrientationEventListener? = null
    private var autoRotateObserverRegistered: Boolean = false
    private val autoRotateObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!::orientationController.isInitialized) return
            orientationController.onSystemAutoRotateChanged(isSystemAutoRotateEnabled())
                ?.let(::applyOrientationUpdate)
        }
    }

    private var uiResumePrompt by mutableStateOf<ResumePrompt?>(null)
    private var uiPreparedSubtitles by mutableStateOf<List<PreparedSubtitle>>(emptyList())
    private var uiPlaylist by mutableStateOf<FolderPlaylist?>(null)
    private var uiInPipMode by mutableStateOf(false)
    private var uiAbStartMs by mutableStateOf<Long?>(null)
    private var uiAbEndMs by mutableStateOf<Long?>(null)
    private var uiSleepRemainingSec by mutableStateOf<Int?>(null)
    private var sleepTimerJob: Job? = null
    private var uiResolvedTitle by mutableStateOf<String?>(null)
    private var currentRequest by mutableStateOf<PlayRequest?>(null, referentialEqualityPolicy())
    private var currentSettings by mutableStateOf(AppSettings())

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        settingsRepository = SettingsRepository.getInstance(this)
        val initialRequest = IntentParser.parse(intent)
        if (initialRequest == null) {
            Toast.makeText(this, R.string.invalid_intent_toast, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        onBackPressedDispatcher.addCallback(this) {
            engineFlow.value?.state?.value?.let(::persistCurrentState)
            finishWithOptionalResult("user")
        }
        prepareAndOpen(initialRequest)

        val layout = videoLayout()
        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(layout)
        }
        setContentView(root)
        enableEdgeToEdge()
        hideSystemBars()

        orientationController = PlayerOrientationController(isSystemAutoRotateEnabled())
        requestedOrientation = orientationController.initialUpdate().requestedOrientation

        lifecycleScope.launch {
            while (true) {
                delay(5_000L)
                val engine = engineFlow.value
                if (engine != null && engine.state.value.isPlaying) {
                    persistCurrentState(engine.state.value)
                }
            }
        }

        pendingControls = {
            pendingControls = null
            installControls(root, layout)
        }
        if (uiResumePrompt != null) pendingControls?.invoke()
        lifecycleScope.launch {
            val initialEngine = if (waitingForPrimary) {
                kotlinx.coroutines.withTimeoutOrNull(3_000) { engineFlow.filterNotNull().first() }
            } else engineFlow.value
            if (initialEngine != null) {
                // A slow or unreachable stream must still expose the navigation controls.
                kotlinx.coroutines.withTimeoutOrNull(3_000) {
                    kotlinx.coroutines.flow.combine(initialEngine.firstFrame, initialEngine.state, engineFlow) { frame, state, engine ->
                        frame || engine !== initialEngine || (state.audioTracks.isNotEmpty() && state.videoTracks.isEmpty())
                    }.first { it }
                }
                if (initialEngine.firstFrame.value) delay(300)
            }
            pendingControls?.invoke()
        }
    }

    private fun installControls(root: FrameLayout, layout: PlaybackVideoLayout): ComposeView {
        val brightnessController = BrightnessController(this)
        val volumeController = VolumeController(
            audioManager = getSystemService(AudioManager::class.java),
            setSoftwareVolume = { pct -> engineFlow.value?.setSoftwareVolume(pct) },
            getSoftwareVolume = { engineFlow.value?.getSoftwareVolume() ?: 100 }
        )
        lifecycleScope.launch {
            settingsRepository.settings.collect { loaded ->
                currentSettings = loaded
                applyWindowSettings(loaded)
            }
        }
        val overlay = ComposeView(this)
        root.addView(overlay)
        overlay.setContent {
            val engine = engineFlow.collectAsStateWithLifecycle().value
            val playerState = engine?.state?.collectAsStateWithLifecycle()?.value ?: PlayerState()

            LaunchedEffect(playerState.fallbackNotice) {
                val notice = playerState.fallbackNotice ?: return@LaunchedEffect
                Toast.makeText(this@PlayerActivity, notice, Toast.LENGTH_SHORT).show()
                engine?.clearFallbackNotice()
            }

            LaunchedEffect(engine, uiAbStartMs, uiAbEndMs) {
                engine?.setAbRepeat(uiAbStartMs, uiAbEndMs)
            }

            // End of playback behavior
            LaunchedEffect(playerState.ended, uiResumePrompt) {
                if (!playerState.ended || uiResumePrompt != null) return@LaunchedEffect
                when (currentSettings.endBehavior) {
                    EndBehavior.REPEAT_ONE -> {
                        engine?.seekTo(0L, fast = false)
                        engine?.play()
                    }
                    EndBehavior.NEXT -> {
                        if (uiPlaylist?.hasNext == true) {
                            playRelativeFromPlaylist(1)
                        } else {
                            finishWithOptionalResult("playback_completion")
                        }
                    }
                    EndBehavior.CLOSE -> {
                        finishWithOptionalResult("playback_completion")
                    }
                }
            }

            JJPlayerTheme(themeMode = currentSettings.appTheme) {
                val displayTitle = uiResolvedTitle
                    ?.takeIf { it.isNotBlank() && (playerState.uri == null || playerState.uri == currentRequest?.uri) }
                    ?: UriResolver.fallbackFileName(playerState.uri ?: currentRequest?.uri, playerState.title.ifBlank { currentRequest?.title })
                PlayerGestureScreen(
                    state = playerState,
                    displayTitle = displayTitle,
                    engine = engine,
                    appSettings = currentSettings,
                    inPipMode = uiInPipMode,
                    hasPrevious = uiPlaylist?.hasPrevious == true,
                    hasNext = uiPlaylist?.hasNext == true,
                    abStartMs = uiAbStartMs,
                    abEndMs = uiAbEndMs,
                    sleepTimerRemainingSec = uiSleepRemainingSec,
                    transientInfoMsg = transientInfoMsg,
                    showPipPrompt = uiShowPipPrompt,
                    resumePrompt = uiResumePrompt,
                    preparedSubtitles = uiPreparedSubtitles,
                    brightnessController = brightnessController,
                    volumeController = volumeController,
                    videoLayout = layout,
                    onSystemBarsHide = ::hideSystemBars,
                    onKeepScreenOnChanged = { keepScreenOn ->
                        if (keepScreenOn) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    },
                    onSelectDecoder = { mode -> engine?.setDecoderMode(mode) },
                    onTogglePlayPause = { engine?.togglePlayPause() },
                    onSavePlaybackPosition = { engine?.state?.value?.let(::persistCurrentState) },
                    onPreviousVideo = { playRelativeFromPlaylist(-1) },
                    onNextVideo = { playRelativeFromPlaylist(1) },
                    onEnterPip = ::handlePipButton,
                    onRespondPipPrompt = { enable ->
                        uiShowPipPrompt = false
                        val launchPip = pipPromptTriggeredByButton && enable
                        pipPromptTriggeredByButton = false
                        lifecycleScope.launch {
                            settingsRepository.update {
                                it.copy(pipPromptAnswered = true, autoEnterPip = enable)
                            }
                        }
                        if (launchPip) {
                            tryEnterPip()
                        }
                    },
                    onDismissPipPrompt = {
                        uiShowPipPrompt = false
                        pipPromptTriggeredByButton = false
                    },
                    onCycleAspect = {
                        val current = engine?.state?.value ?: return@PlayerGestureScreen
                        val nextAspect = current.aspectMode.next()
                        engine.setAspectMode(nextAspect)
                        showTransientInfo(nextAspect.label)
                    },
                    onToggleRotation = ::toggleOneShotOrientation,
                    onSetRate = { rate ->
                        engine?.setRate(rate)
                        engine?.state?.value?.let(::persistCurrentState)
                    },
                    onAdjustAudioDelayUs = { delayUs ->
                        engine?.setAudioDelayUs(delayUs)
                        engine?.state?.value?.let(::persistCurrentState)
                    },
                    onSetAbStart = {
                        uiAbStartMs = engine?.currentPositionMs() ?: playerState.positionMs
                        if (uiAbEndMs != null && uiAbEndMs!! <= uiAbStartMs!!) uiAbEndMs = null
                    },
                    onSetAbEnd = {
                        val start = uiAbStartMs
                        val cur = engine?.currentPositionMs() ?: playerState.positionMs
                        if (start == null) {
                            uiAbStartMs = 0L
                        }
                        if (cur > (uiAbStartMs ?: 0L)) {
                            uiAbEndMs = cur
                        }
                    },
                    onClearAb = {
                        uiAbStartMs = null
                        uiAbEndMs = null
                    },
                    onSetSleepTimerMinutes = ::startOrCancelSleepTimer,
                    onTakeScreenshot = ::captureScreenshot,
                    onOpenSettings = {
                        startActivity(Intent(this@PlayerActivity, SettingsActivity::class.java))
                    },
                    onSelectAudioTrack = { id ->
                        engine?.selectAudioTrack(id)
                        engine?.state?.value?.let(::persistCurrentState)
                    },
                    onSelectSubtitleTrack = { id ->
                        engine?.selectSubtitleTrack(id)
                        engine?.state?.value?.let(::persistCurrentState)
                    },
                    onOpenExternalSubtitle = { subUri ->
                        val currentEngine = engine ?: return@PlayerGestureScreen
                        val request = currentRequest ?: return@PlayerGestureScreen
                        val settings = currentSettings
                        lifecycleScope.launch {
                            val prepared = withContext(Dispatchers.IO) {
                                prepareSubtitle(subUri, request, settings)
                            } ?: return@launch
                            if (currentRequest !== request || currentEngine !== engineFlow.value) return@launch
                            uiPreparedSubtitles = listOf(prepared)
                            currentEngine.addExternalSubtitle(
                                uri = prepared.playbackUri,
                                select = true,
                                sourceUri = prepared.sourceUri,
                                label = prepared.displayName
                            )
                            persistCurrentState(currentEngine.state.value)
                        }
                    },
                    onSelectSmiClass = { className ->
                        val currentEngine = engine ?: return@PlayerGestureScreen
                        val request = currentRequest ?: return@PlayerGestureScreen
                        val settings = currentSettings
                        val targetSource = uiPreparedSubtitles.firstOrNull { it.smiClasses.isNotEmpty() }?.sourceUri
                            ?: return@PlayerGestureScreen
                        lifecycleScope.launch {
                            val prepared = withContext(Dispatchers.IO) {
                                prepareSubtitle(targetSource, request, settings, className)
                            } ?: return@launch
                            if (currentRequest !== request || currentEngine !== engineFlow.value) return@launch
                            uiPreparedSubtitles = listOf(prepared)
                            currentEngine.addExternalSubtitle(
                                uri = prepared.playbackUri,
                                select = true,
                                sourceUri = prepared.sourceUri,
                                label = prepared.displayName
                            )
                            persistCurrentState(currentEngine.state.value)
                        }
                    },
                    onAdjustSubtitleDelayUs = { nextDelayUs ->
                        engine?.setSubtitleDelayUs(nextDelayUs)
                        engine?.state?.value?.let(::persistCurrentState)
                    },
                    onResumeChoice = { resume ->
                        val prompt = uiResumePrompt ?: return@PlayerGestureScreen
                        uiResumePrompt = null
                        prompt.choice.choose(resume)
                    },
                    onDismissError = { engine?.clearError() },
                    onRetryPlayback = { engine?.retryCurrent() },
                )
            }
        }
        return overlay
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val req = IntentParser.parse(intent) ?: return
        engineFlow.value?.let { persistCurrentState(it.state.value) }
        prepareAndOpen(req)
    }

    override fun onStart() {
        super.onStart()
        registerAutoRotateObserver()
        if (::orientationController.isInitialized) {
            orientationController.onSystemAutoRotateChanged(isSystemAutoRotateEnabled())
                ?.let(::applyOrientationUpdate)
            updateOrientationListener(orientationController.shouldListenToSensor())
        }
        val engine = engineFlow.value
        val layout = attachedLayout
        if (engine != null && layout != null) {
            engine.onForeground(layout)
        }
    }

    override fun onResume() {
        super.onResume()
        if (pendingPipPromptOnResume && !currentSettings.pipPromptAnswered) {
            pendingPipPromptOnResume = false
            pipPromptTriggeredByButton = false
            uiShowPipPrompt = true
        }
    }

    override fun onPause() {
        startPlaybackServiceIfPending()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        unregisterAutoRotateObserver()
        orientationListener?.disable()
        if (::orientationController.isInitialized) {
            orientationController.onSensorStopped()
        }
        val engine = engineFlow.value
        if (engine != null) {
            persistCurrentState(engine.state.value)
            if (!isInPictureInPictureMode) {
                engine.onBackground(keepAudioPlaying = currentSettings.backgroundPlayback)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (engineFlow.value?.state?.value?.isPlaying == true) {
            if (currentSettings.pipPromptAnswered) {
                if (currentSettings.autoEnterPip) {
                    tryEnterPip()
                }
            } else {
                pendingPipPromptOnResume = true
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        uiInPipMode = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        sleepTimerJob?.cancel()
        transientInfoJob?.cancel()
        unregisterAutoRotateObserver()
        orientationListener?.disable()
        val engine = engineFlow.value
        if (engine != null) {
            persistCurrentState(engine.state.value)
            engine.detachVideoLayout()
            if (isFinishing || uiResumePrompt != null) {
                engine.stop()
            }
        }
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        if (isFinishing) {
            stopService(Intent(this, PlaybackService::class.java))
        }
        super.onDestroy()
    }

    private fun prepareAndOpen(request: PlayRequest) {
        requestJob?.cancel()
        if (currentRequest != null) engineFlow.value?.stop()
        serviceStartPending = false
        currentRequest = request
        uiResolvedTitle = UriResolver.fallbackFileName(request.uri, request.title)
        uiPlaylist = null
        uiResumePrompt = null
        uiAbStartMs = null
        uiAbEndMs = null
        val fromStart = intent.getBooleanExtra("from_start", false)
        requestJob = lifecycleScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val loadedSettings = settingsRepository.startupSettings()
            if (currentRequest !== request) return@launch
            currentSettings = loadedSettings
            applyWindowSettings(loadedSettings)

            val explicitStart = fromStart || request.startPositionMs > 0
            val agent = request.httpUserAgent ?: loadedSettings.userAgent.ifBlank { null }
            var pages = ExoPlayerEngine.createPageCache(request.uri, agent, request.httpReferer, request.manifestMimeType)?.also { it.warmFirstPage() }
            try {
                val saved = if (!explicitStart && loadedSettings.rememberPerFileState) {
                    withContext(Dispatchers.IO) { repository.getState(request.uri) }
                } else null
                if (currentRequest !== request || isFinishing) return@launch
                val resume = !explicitStart && MediaStateRepository.shouldPromptResume(saved)
                val prompt = if (resume && loadedSettings.resumeMode == ResumeMode.ASK) {
                    ResumePrompt(requireNotNull(saved)).also {
                        val previous = engineFlow.value
                        if (previous?.state?.value?.uri != null) previous.stop()
                        uiResumePrompt = it
                        pendingControls?.invoke()
                    }
                } else null
                val position = if (resume && loadedSettings.resumeMode != ResumeMode.NEVER) {
                    requireNotNull(saved).positionMs
                } else request.startPositionMs
                openWithSavedState(
                    request, saved, loadedSettings, position,
                    restorePreferencesAfterOpen = explicitStart && loadedSettings.rememberPerFileState,
                    prompt = prompt,
                    takeCache = { pages.also { pages = null } }
                )
            } finally {
                pages?.close()
            }
        }
    }

    private fun prepareSubtitle(
        uri: Uri, request: PlayRequest, settings: AppSettings, smiClass: String? = settings.preferredSmiClass
    ) = SubtitlePreprocessor.prepare(
        context = this, sourceUri = uri, preferredSmiClass = smiClass, fallbackCharset = settings.fallbackEncoding,
        appearance = settings, httpUserAgent = request.httpUserAgent ?: settings.userAgent.ifBlank { null },
        httpReferer = request.httpReferer
    )

    private suspend fun openWithSavedState(
        request: PlayRequest,
        saved: MediaStateEntity?,
        settings: AppSettings = currentSettings,
        startPositionMs: Long,
        restorePreferencesAfterOpen: Boolean = false,
        prompt: ResumePrompt? = null,
        takeCache: () -> HttpPageCache? = { null }
    ) {
        val decoderMode = request.decoderMode
            ?: saved?.decoderMode?.let { DecoderMode.fromNameOrDefault(it) }
            ?: DecoderMode.fromNameOrDefault(settings.defaultDecoderMode)
        val aspectMode = saved?.aspectMode?.let { AspectMode.fromNameOrDefault(it) }
            ?: AspectMode.fromNameOrDefault(settings.defaultAspectMode)
        val rate = saved?.playbackRate ?: 1f
        val title = UriResolver.fallbackFileName(request.uri, request.title)
        uiResolvedTitle = title
        if (request.uri.scheme.equals("content", ignoreCase = true)) {
            lifecycleScope.launch {
                val resolved = withContext(Dispatchers.IO) {
                    UriResolver.resolveFileName(this@PlayerActivity, request.uri, request.title)
                }
                if (currentRequest === request && resolved.isNotBlank()) {
                    uiResolvedTitle = resolved
                }
            }
        }

        var networkFonts: List<Uri>? = null
        val agent = request.httpUserAgent ?: settings.userAgent.ifBlank { null }
        suspend fun prepareSubtitles() = withContext(Dispatchers.IO) {
            val rawCandidates = request.subtitleUris.toCollection(linkedSetOf())
            saved?.externalSubUri?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { Uri.parse(raw) }.getOrNull()?.let { rawCandidates.add(it) }
            }
            if (rawCandidates.isEmpty() && settings.autoLoadSubtitles) {
                val localFile = UriResolver.resolveLocalFile(this@PlayerActivity, request.uri)
                if (localFile != null) {
                    SubtitleResolver.findMatchingSubtitles(localFile, settings.subtitleLanguage)
                        .take(3)
                        .forEach { rawCandidates.add(Uri.fromFile(it)) }
                } else if (request.uri.scheme in setOf("http", "https")) {
                    val result = NetworkSubtitleResolver.findMatchingSubtitles(request.uri, settings.subtitleLanguage, agent, request.httpReferer)
                    rawCandidates.addAll(result.subtitles)
                    networkFonts = result.fonts
                }
            }
            rawCandidates.mapNotNull { prepareSubtitle(it, request, settings) }
        }

        coroutineScope open@{
            if (currentRequest !== request || isFinishing) return@open
            val savedSidecar = saved?.externalSubUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            val deferSubtitles = (request.subtitleUris.isEmpty() ||
                (startPositionMs > 0L && ExoSubtitleSupport.canHandleAll(request.subtitleUris))) &&
                (savedSidecar == null || ExoSubtitleSupport.mimeTypeFor(savedSidecar) != null)
            val prepared = if (deferSubtitles) emptyList() else prepareSubtitles()
            if (currentRequest !== request || isFinishing) return@open
            if (engineFlow.value == null && ExoPlayerEngine.constructionPending) {
                // Let the window attach its real surface while the player finishes building.
                videoLayout().preparePrimary()
                waitingForPrimary = true
                try {
                    ExoPlayerEngine.awaitConstruction()
                } finally {
                    waitingForPrimary = false
                }
                if (currentRequest !== request || isFinishing) return@open
            }
            if (prompt != null) lifecycle.withStarted { }
            if (currentRequest !== request || isFinishing) return@open
            val start = prompt?.choice?.start() ?: ResumeChoice.Start(startPositionMs, autoPlay = true)
            val activeEngine = PlaybackEngines.acquire(
                applicationContext, settings.toPlaybackEngineConfig(filesDir)
            )
            activeEngine.attachVideoLayout(videoLayout())
            uiPreparedSubtitles = prepared
            val firstSource = prepared.firstOrNull()?.sourceUri ?: request.subtitleUris.firstOrNull().takeIf { deferSubtitles }
            val newRequestedSubtitle = firstSource != null && firstSource in request.subtitleUris &&
                firstSource.toString() != saved?.externalSubUri
            val savedSubtitleId = saved?.subtitleTrackId?.takeUnless { newRequestedSubtitle }
            activeEngine.primedCache = takeCache()
            activeEngine.open(
                uri = request.uri,
                title = title,
                startPositionMs = start.positionMs,
                decoderMode = decoderMode,
                aspectMode = aspectMode,
                playbackRate = rate,
                subtitleUris = prepared.map { it.playbackUri },
                subtitleLabels = prepared.map { it.displayName },
                selectFirstSubtitle = settings.subtitleLanguage.isBlank() || request.subtitleUris.isNotEmpty() ||
                    saved?.externalSubUri != null || prepared.firstOrNull()?.let {
                        SubtitleResolver.matchesLanguage(it.displayName, settings.subtitleLanguage)
                    } == true,
                preferredAudioTrackId = saved?.audioTrackId?.takeIf { it >= 0 },
                preferredSubtitleTrackId = when (savedSubtitleId) {
                    SUBTITLES_DISABLED -> -1
                    else -> savedSubtitleId?.takeIf { it >= 0 }
                },
                spuDelayUs = saved?.spuDelayUs ?: 0L,
                audioDelayUs = saved?.audioDelayUs ?: 0L,
                externalSubtitleUri = firstSource ?: savedSidecar.takeIf { deferSubtitles },
                httpUserAgent = request.httpUserAgent,
                httpReferer = request.httpReferer,
                subtitleSourceUris = prepared.map { it.sourceUri },
                autoPlay = start.autoPlay,
                manifestMimeType = request.manifestMimeType
            )
            if (!start.autoPlay) {
                activeEngine.holdForResumeChoice()
                val resume = requireNotNull(prompt).choice.awaitResume()
                lifecycle.withStarted { }
                if (currentRequest !== request || isFinishing) return@open
                if (engineFlow.value !== activeEngine) {
                    // Service teardown can release the shared engine while the dialog is open.
                    openWithSavedState(request, saved, settings, if (resume) startPositionMs else 0L)
                    return@open
                }
                activeEngine.acceptResumeChoice(fromBeginning = !resume)
            }
            openedRequest = request
            if (!serviceBound) {
                serviceStartPending = true
                launch {
                    kotlinx.coroutines.withTimeoutOrNull(1_000) {
                        kotlinx.coroutines.flow.combine(activeEngine.firstFrame, activeEngine.state) { frame, state ->
                            frame || state.isPlaying || state.errorMessage != null
                        }.first { it }
                    }
                    if (activeEngine.firstFrame.value) delay(350)
                    if (currentRequest === request) startPlaybackServiceIfPending()
                }
            }
            suspend fun awaitVideo() {
                kotlinx.coroutines.flow.combine(activeEngine.firstFrame, activeEngine.state, engineFlow) { frame, state, engine ->
                    frame || engine !== activeEngine || state.errorMessage != null ||
                        (state.audioTracks.isNotEmpty() && state.videoTracks.isEmpty())
                }.first { it }
            }
            if (deferSubtitles && (savedSidecar != null || request.subtitleUris.isNotEmpty() || restorePreferencesAfterOpen)) awaitVideo()
            else kotlinx.coroutines.withTimeoutOrNull(1_500) { awaitVideo() }
            if (activeEngine.firstFrame.value) delay(250)
            if (currentRequest !== request || isFinishing) return@open
            val late = if (restorePreferencesAfterOpen) withContext(Dispatchers.IO) { repository.getState(request.uri) } else null
            if (currentRequest !== request || isFinishing) return@open
            var loadedLateSubtitle = false
            if (late != null) {
                val lateDecoder = if (request.decoderMode == null) {
                    DecoderMode.fromNameOrDefault(late.decoderMode)
                } else {
                    decoderMode
                }
                val current = engineFlow.value ?: return@open
                if (lateDecoder != decoderMode) current.setDecoderMode(lateDecoder)
                if (late.spuDelayUs != 0L) current.setSubtitleDelayUs(late.spuDelayUs)
                if (late.audioDelayUs != 0L) current.setAudioDelayUs(late.audioDelayUs)
                if (request.subtitleUris.isEmpty() && !late.externalSubUri.isNullOrBlank()) {
                    val savedSubUri = runCatching { Uri.parse(late.externalSubUri) }.getOrNull()
                    val preparedLate = savedSubUri?.let { subUri ->
                        withContext(Dispatchers.IO) {
                            prepareSubtitle(subUri, request, settings)
                        }
                    }
                    if (currentRequest !== request || isFinishing) return@open
                    if (preparedLate != null) {
                        uiPreparedSubtitles = listOf(preparedLate)
                        current.addExternalSubtitle(
                            uri = preparedLate.playbackUri,
                            select = late.subtitleTrackId != SUBTITLES_DISABLED,
                            sourceUri = preparedLate.sourceUri,
                            label = preparedLate.displayName
                        )
                        loadedLateSubtitle = true
                    }
                }
                val activeAfterLate = engineFlow.value ?: return@open
                activeAfterLate.setAspectMode(AspectMode.fromNameOrDefault(late.aspectMode))
                if (late.playbackRate != rate) activeAfterLate.setRate(late.playbackRate)
                if (late.audioTrackId >= 0 || (!loadedLateSubtitle && late.subtitleTrackId >= 0) || late.subtitleTrackId == SUBTITLES_DISABLED) {
                    launch {
                        activeAfterLate.state.first { it.uri != request.uri || it.audioTracks.isNotEmpty() || it.videoTracks.isNotEmpty() }
                        if (currentRequest === request && activeAfterLate === engineFlow.value && activeAfterLate.state.value.uri == request.uri) {
                            if (late.audioTrackId >= 0) activeAfterLate.selectAudioTrack(late.audioTrackId)
                            if (late.subtitleTrackId == SUBTITLES_DISABLED) {
                                activeAfterLate.selectSubtitleTrack(-1)
                            } else if (!loadedLateSubtitle && late.subtitleTrackId >= 0) {
                                activeAfterLate.selectSubtitleTrack(late.subtitleTrackId)
                            }
                        }
                    }
                }
            }
            if (deferSubtitles && !loadedLateSubtitle &&
                (request.subtitleUris.isNotEmpty() || savedSidecar != null || settings.autoLoadSubtitles)) {
                val discovered = prepareSubtitles()
                if (currentRequest !== request || isFinishing) return@open
                if (discovered.isNotEmpty()) {
                    val current = engineFlow.value ?: return@open
                    val select = !current.state.value.subtitlesExplicitlyDisabled &&
                        (request.subtitleUris.isNotEmpty() || savedSidecar != null || settings.subtitleLanguage.isBlank() ||
                            SubtitleResolver.matchesLanguage(discovered.first().displayName, settings.subtitleLanguage))
                    if (current.state.value.uri != request.uri) return@open
                    uiPreparedSubtitles = discovered
                    current.openDiscoveredSubtitles(
                        uris = discovered.map { it.playbackUri },
                        selectFirst = select,
                        source = discovered.first().sourceUri,
                        labels = discovered.map { it.displayName },
                        sources = discovered.map { it.sourceUri },
                        preferredSubtitleId = savedSubtitleId?.takeIf { it >= 0 },
                        fonts = networkFonts
                    )
                }
            }
            if (uiPlaylist == null) {
                val playlist = withContext(Dispatchers.IO) {
                    if (request.playlistUris.isNotEmpty()) {
                        FolderPlaylist.fromIntentList(request.playlistUris, request.playlistTitles, request.uri)
                    } else {
                        UriResolver.resolveLocalFile(this@PlayerActivity, request.uri)
                            ?.let(FolderPlaylist::fromLocalFile)
                    }
                }
                if (currentRequest === request) uiPlaylist = playlist
            }
        }
    }

    private fun playRelativeFromPlaylist(offset: Int) {
        val playlist = uiPlaylist ?: return
        val nextList = if (offset < 0) playlist.previous() else playlist.next()
        val item = nextList?.current() ?: return
        val engine = engineFlow.value ?: return
        persistCurrentState(engine.state.value)
        uiPlaylist = nextList
        val nextReq = PlayRequest(
            uri = item.uri,
            title = item.title,
            startPositionMs = 0L,
            decoderMode = null,
            subtitleUris = emptyList()
        )
        currentRequest = nextReq
        uiAbStartMs = null
        uiAbEndMs = null
        requestJob?.cancel()
        requestJob = lifecycleScope.launch {
            val saved = if (currentSettings.rememberPerFileState) repository.getState(item.uri) else null
            if (currentRequest == nextReq) openWithSavedState(nextReq, saved, startPositionMs = 0L)
        }
    }

    private fun finishWithOptionalResult(endBy: String) {
        val req = currentRequest
        if (req?.returnResult == true) {
            val st = engineFlow.value?.state?.value
            val posMs = engineFlow.value?.currentPositionMs() ?: st?.positionMs ?: 0L
            val resultIntent = Intent().apply {
                putExtra("position", posMs.toInt())
                putExtra("duration", (st?.durationMs ?: 0L).toInt())
                putExtra("end_by", endBy)
            }
            setResult(RESULT_OK, resultIntent)
        }
        finish()
    }

    private fun tryEnterPip() {
        val meta = engineFlow.value?.state?.value?.videoMeta
        val ratio = if (meta != null && meta.width > 0 && meta.height > 0) {
            Rational(meta.width.coerceIn(1, 4096), meta.height.coerceIn(1, 4096))
        } else {
            Rational(16, 9)
        }
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(ratio)
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun startOrCancelSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            uiSleepRemainingSec = null
            return
        }
        uiSleepRemainingSec = minutes * 60
        sleepTimerJob = lifecycleScope.launch {
            while ((uiSleepRemainingSec ?: 0) > 0) {
                delay(1_000L)
                uiSleepRemainingSec = (uiSleepRemainingSec ?: 1) - 1
            }
            uiSleepRemainingSec = null
            engineFlow.value?.pause()
            Toast.makeText(this@PlayerActivity, R.string.sleep_timer_ended_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun captureScreenshot() {
        val layout = attachedLayout
        val surface = layout?.let(::findSurfaceView)
        if (surface == null || surface.width <= 0 || surface.height <= 0) {
            Toast.makeText(this, R.string.screenshot_failed_toast, Toast.LENGTH_SHORT).show()
            return
        }
        val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(
            surface,
            bitmap,
            { result ->
                if (result == PixelCopy.SUCCESS) {
                    saveScope.launch {
                        val saved = saveScreenshotBitmap(bitmap)
                        bitmap.recycle()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                this@PlayerActivity,
                                if (saved) R.string.screenshot_saved_toast else R.string.screenshot_failed_toast,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                } else {
                    bitmap.recycle()
                    Toast.makeText(this, R.string.screenshot_failed_toast, Toast.LENGTH_SHORT).show()
                }
            },
            Handler(Looper.getMainLooper())
        )
    }

    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findSurfaceView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun saveScreenshotBitmap(bitmap: Bitmap): Boolean {
        val filename = "JJPlayer_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/JJPlayer")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: false
        }.getOrDefault(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        }
        return ok
    }

    private fun applyWindowSettings(settings: AppSettings) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (settings.useCutoutArea) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
                }
            }
        }
    }

    private fun persistCurrentState(state: PlayerState) {
        if (uiResumePrompt != null || openedRequest !== currentRequest) return
        val uri = state.uri ?: return
        if (uri != currentRequest?.uri) return
        val selectedAudio = state.audioTracks.firstOrNull { it.isSelected }?.id ?: -1
        val selectedSub = if (state.subtitlesExplicitlyDisabled) SUBTITLES_DISABLED else state.subtitleTracks.firstOrNull { it.isSelected }?.id ?: -1
        val resolvedTitle = uiResolvedTitle
            ?.takeIf { it.isNotBlank() && uri == currentRequest?.uri }
            ?: UriResolver.fallbackFileName(uri, state.title)
        val livePositionMs = engineFlow.value?.currentPositionMs() ?: state.positionMs
        saveScope.launch {
            repository.saveProgress(
                uri = uri,
                title = resolvedTitle,
                durationMs = state.durationMs,
                positionMs = livePositionMs,
                decoderMode = state.requestedDecoderMode,
                aspectMode = state.aspectMode,
                audioTrackId = selectedAudio,
                subtitleTrackId = selectedSub,
                playbackRate = state.playbackRate,
                spuDelayUs = state.spuDelayUs,
                audioDelayUs = state.audioDelayUs,
                externalSubUri = state.externalSubtitleUri?.toString()
            )
        }
    }

    private fun handlePipButton() {
        if (!currentSettings.pipPromptAnswered) {
            pipPromptTriggeredByButton = true
            uiShowPipPrompt = true
        } else {
            tryEnterPip()
        }
    }

    private fun toggleOneShotOrientation() {
        orientationController.onSystemAutoRotateChanged(isSystemAutoRotateEnabled())
            ?.let(::applyOrientationUpdate)
        val update = orientationController.onToggleButton(resources.configuration.orientation)
        applyOrientationUpdate(update)
    }

    private fun applyOrientationUpdate(update: PlayerOrientationController.Update) {
        requestedOrientation = update.requestedOrientation
        updateOrientationListener(update.listenToSensor)
        val feedbackRes = when (update.feedback) {
            PlayerOrientationController.Feedback.DEVICE_AUTO -> R.string.orientation_device_auto
            PlayerOrientationController.Feedback.PORTRAIT -> R.string.orientation_portrait
            PlayerOrientationController.Feedback.LANDSCAPE -> R.string.orientation_landscape
            null -> null
        }
        if (feedbackRes != null) {
            showTransientInfo(getString(feedbackRes))
        }
    }

    private fun updateOrientationListener(enabled: Boolean) {
        if (enabled) {
            if (orientationListener == null) {
                orientationListener = object : OrientationEventListener(this) {
                    override fun onOrientationChanged(orientation: Int) {
                        orientationController.onSensorAngleChanged(orientation)
                            ?.let(::applyOrientationUpdate)
                    }
                }
            }
            if (orientationListener?.canDetectOrientation() == true) {
                orientationListener?.enable()
            }
        } else {
            orientationListener?.disable()
        }
    }

    private fun isSystemAutoRotateEnabled(): Boolean = runCatching {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    }.getOrDefault(false)

    private fun registerAutoRotateObserver() {
        if (autoRotateObserverRegistered) return
        contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION),
            false,
            autoRotateObserver
        )
        autoRotateObserverRegistered = true
    }

    private fun unregisterAutoRotateObserver() {
        if (!autoRotateObserverRegistered) return
        contentResolver.unregisterContentObserver(autoRotateObserver)
        autoRotateObserverRegistered = false
    }

    private fun showTransientInfo(msg: String) {
        transientInfoJob?.cancel()
        transientInfoMsg = msg
        transientInfoJob = lifecycleScope.launch {
            delay(1_500L)
            transientInfoMsg = null
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
private fun PlayerGestureScreen(
    state: PlayerState,
    displayTitle: String,
    engine: ExoPlayerEngine?,
    appSettings: AppSettings,
    inPipMode: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    abStartMs: Long?,
    abEndMs: Long?,
    sleepTimerRemainingSec: Int?,
    transientInfoMsg: String?,
    showPipPrompt: Boolean,
    resumePrompt: ResumePrompt?,
    preparedSubtitles: List<PreparedSubtitle>,
    brightnessController: BrightnessController,
    volumeController: VolumeController,
    videoLayout: PlaybackVideoLayout,
    onSystemBarsHide: () -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onSelectDecoder: (DecoderMode) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSavePlaybackPosition: () -> Unit,
    onPreviousVideo: () -> Unit,
    onNextVideo: () -> Unit,
    onEnterPip: () -> Unit,
    onRespondPipPrompt: (Boolean) -> Unit,
    onDismissPipPrompt: () -> Unit,
    onCycleAspect: () -> Unit,
    onToggleRotation: () -> Unit,
    onSetRate: (Float) -> Unit,
    onAdjustAudioDelayUs: (Long) -> Unit,
    onSetAbStart: () -> Unit,
    onSetAbEnd: () -> Unit,
    onClearAb: () -> Unit,
    onSetSleepTimerMinutes: (Int?) -> Unit,
    onTakeScreenshot: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectAudioTrack: (Int) -> Unit,
    onSelectSubtitleTrack: (Int) -> Unit,
    onOpenExternalSubtitle: (Uri) -> Unit,
    onSelectSmiClass: (String) -> Unit,
    onAdjustSubtitleDelayUs: (Long) -> Unit,
    onResumeChoice: (Boolean) -> Unit,
    onDismissError: () -> Unit,
    onRetryPlayback: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()

    var overlayVisible by remember { mutableStateOf(false) }
    val audioOnly = state.audioTracks.isNotEmpty() && state.videoTracks.isEmpty()
    LaunchedEffect(audioOnly) {
        if (audioOnly) overlayVisible = true
    }
    var overlayInteractionTick by remember { mutableIntStateOf(0) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var hudState by remember { mutableStateOf<GestureHudState?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var videoPanX by remember { mutableFloatStateOf(0f) }
    var videoPanY by remember { mutableFloatStateOf(0f) }

    var showTimeDialog by remember(state.uri) { mutableStateOf(false) }
    val canJump = state.isSeekable && state.durationMs > 0
    var playbackPanel by remember(state.uri) { mutableStateOf<PlaybackPanel?>(null) }
    var showSpeedPicker by remember(engine, state.uri) { mutableStateOf(false) }
    var showRemainingTime by remember { mutableStateOf(false) }

    val openSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onOpenExternalSubtitle(uri)
        }
    }

    val gestureConfig = remember(appSettings) { appSettings.toGestureConfig() }
    val latestState by rememberUpdatedState(state)
    val latestGestureConfig by rememberUpdatedState(gestureConfig)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnSavePlaybackPosition by rememberUpdatedState(onSavePlaybackPosition)

    val activeSeekHud = hudState as? GestureHudState.Seek
    val playbackPanelOpen = playbackPanel != null
    val showPlaybackOverlays = !inPipMode && !showSpeedPicker && !playbackPanelOpen
    val showControls = overlayVisible && !isLocked && showPlaybackOverlays
    val showSeekBar = !isLocked && showPlaybackOverlays && (overlayVisible || activeSeekHud != null)
    val liveHudActive = showSeekBar || playbackPanel == PlaybackPanel.INFO || playbackPanel == PlaybackPanel.TOOLS
    LaunchedEffect(engine, liveHudActive) {
        engine?.setLiveHudVisible(liveHudActive)
    }
    var seekBarWidthPx by remember { mutableIntStateOf(1) }
    var isScrubbing by remember(engine, state.uri) { mutableStateOf(false) }
    var wasPlayingBeforeScrub by remember(engine, state.uri) { mutableStateOf(false) }
    var seekBarStartMs by remember(state.uri) { mutableLongStateOf(0L) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var scrubPrecision by remember { mutableStateOf(PrecisionLevel.NORMAL) }
    val displayPosMs = if (isScrubbing) scrubPositionMs else activeSeekHud?.targetMs ?: state.positionMs
    val seeking = isScrubbing || activeSeekHud != null
    val showPauseButton = if (seeking) wasPlayingBeforeScrub else state.isPlaying
    val keepScreenOn = appSettings.keepScreenOn && (state.isPlaying || seeking)
    LaunchedEffect(keepScreenOn) { onKeepScreenOnChanged(keepScreenOn) }
    val snapEnabled by rememberUpdatedState(appSettings.fastScrubPlayback && canJump &&
        (state.videoMeta != null || state.videoTracks.any { it.id >= 0 }))

    fun startSeekPreview() {
        wasPlayingBeforeScrub = engine?.state?.value?.isPlaying == true
        engine?.beginScrub()
    }

    fun updateSeekPreview(targetMs: Long): Long = engine?.scrubTo(targetMs, snapEnabled) ?: targetMs

    fun revertSeekPreview(targetMs: Long) {
        engine?.endScrub(targetMs)
    }

    fun finishSeekPreview(targetMs: Long) {
        engine?.endScrub(targetMs, snap = snapEnabled)
        latestOnSavePlaybackPosition()
    }

    fun seekTo(positionMs: Long) {
        engine?.seekTo(positionMs, fast = false)
        onSavePlaybackPosition()
    }

    var unlockHideJob by remember { mutableStateOf<Job?>(null) }
    var singleTapJob by remember { mutableStateOf<Job?>(null) }
    var doubleTapChainJob by remember { mutableStateOf<Job?>(null) }
    var longPressJob by remember { mutableStateOf<Job?>(null) }

    val gestureController = remember(engine, state.uri) {
        GestureController(
            config = gestureConfig,
            callback = object : GestureCallback {
                override fun onToggleOverlay() {
                    overlayVisible = !overlayVisible
                    if (overlayVisible) {
                        overlayInteractionTick++
                    } else {
                        onSystemBarsHide()
                    }
                }

                override fun onRevertOverlayToggle() {
                    overlayVisible = !overlayVisible
                    if (overlayVisible) {
                        overlayInteractionTick++
                    } else {
                        onSystemBarsHide()
                    }
                }

                override fun onTogglePlayPause() {
                    latestOnTogglePlayPause()
                }

                override fun onLockedTap() {
                    showUnlockButton = true
                    unlockHideJob?.cancel()
                    unlockHideJob = scope.launch {
                        delay(2_500L)
                        showUnlockButton = false
                    }
                }

                override fun onSeekStart() {
                    scrubPrecision = PrecisionLevel.NORMAL
                    startSeekPreview()
                }

                override fun onSeekPreview(targetMs: Long, precision: PrecisionLevel): Long {
                    scrubPrecision = precision
                    return updateSeekPreview(targetMs)
                }

                override fun onSeekCommit(targetMs: Long) {
                    finishSeekPreview(targetMs)
                }

                override fun onSeekCancel(startPositionMs: Long) {
                    revertSeekPreview(startPositionMs)
                }

                override fun onWarmSeekTarget(targetMs: Long) {
                    if (latestState.isSeekable) engine?.warmSeekTarget(targetMs)
                }

                override fun onDoubleTapSeek(targetMs: Long): Long {
                    if (latestState.isSeekable) engine?.seekTo(targetMs, fast = false)
                    return targetMs
                }

                override fun onVerticalGestureStart() {
                    if (overlayVisible) {
                        overlayVisible = false
                        onSystemBarsHide()
                    }
                }

                override fun onBrightnessChanged(level: Float) {
                    brightnessController.applyLevel(level)
                }

                override fun onVolumeChanged(level: Float) {
                    volumeController.applyLevel(level)
                }

                override fun onRateOverrideStart(rate: Float) {
                    engine?.setRate(rate)
                }

                override fun onRateOverrideEnd(restoreRate: Float) {
                    engine?.setRate(restoreRate)
                }

                override fun onZoomPanChanged(scale: Float, panX: Float, panY: Float) {
                    zoomScale = scale
                    videoPanX = panX
                    videoPanY = panY
                }

                override fun onHudChanged(hud: GestureHudState?) {
                    hudState = hud
                }

                override fun onHaptic(cue: HapticCue) {
                    val code = when (cue) {
                        HapticCue.STEP -> HapticFeedbackConstants.CLOCK_TICK
                        HapticCue.BOUNDARY -> HapticFeedbackConstants.LONG_PRESS
                    }
                    view.performHapticFeedback(code)
                }
            }
        )
    }

    DisposableEffect(gestureController, isLocked, inPipMode) {
        onDispose {
            gestureController.onCancel()
            if (isScrubbing) revertSeekPreview(seekBarStartMs)
        }
    }

    LaunchedEffect(engine, gestureConfig) {
        gestureController.updateConfig(gestureConfig)
        engine?.setSkipPrefetchDeltaMs(gestureConfig.doubleTapSeekMs)
    }

    LaunchedEffect(isLocked) {
        gestureController.isLocked = isLocked
        if (isLocked) {
            overlayVisible = false
            showUnlockButton = true
            unlockHideJob?.cancel()
            unlockHideJob = scope.launch {
                delay(2_500L)
                showUnlockButton = false
            }
            onSystemBarsHide()
        } else {
            showUnlockButton = false
        }
    }

    val anyDialogOpen = playbackPanelOpen || showTimeDialog || showSpeedPicker || showPipPrompt ||
        resumePrompt != null || state.errorMessage != null

    LaunchedEffect(inPipMode) {
        if (inPipMode) {
            gestureController.onCancel()
            overlayVisible = false
            playbackPanel = null
            showTimeDialog = false
            showSpeedPicker = false
        }
    }

    LaunchedEffect(
        overlayVisible,
        overlayInteractionTick,
        state.isPlaying,
        isScrubbing,
        activeSeekHud != null,
        anyDialogOpen,
        appSettings.overlayAutoHideSeconds
    ) {
        if (overlayVisible && state.isPlaying && !isScrubbing && activeSeekHud == null && !anyDialogOpen) {
            delay(appSettings.overlayAutoHideSeconds * 1_000L)
            overlayVisible = false
            onSystemBarsHide()
        }
    }

    fun hideControlsForPanel() {
        singleTapJob?.cancel()
        doubleTapChainJob?.cancel()
        longPressJob?.cancel()
        gestureController.onCancel()
        overlayVisible = false
        onSystemBarsHide()
    }

    fun openPlaybackPanel(panel: PlaybackPanel) {
        hideControlsForPanel()
        playbackPanel = panel
    }

    fun currentSnapshot(): PlaybackSnapshot {
        val current = engine?.state?.value ?: latestState
        return PlaybackSnapshot(
            positionMs = engine?.currentPositionMs() ?: current.positionMs,
            durationMs = if (current.isSeekable) current.durationMs else 0L,
            playbackRate = current.playbackRate,
            brightnessLevel = brightnessController.currentLevel(),
            volumeLevel = volumeController.currentLevel(),
            zoomScale = zoomScale,
            panX = videoPanX,
            panY = videoPanY
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                gestureController.updateViewport(size.width.toFloat(), size.height.toFloat(), density)
            }
            // Observe interaction on the parent so empty overlay space stays touch-transparent.
            .pointerInput(inPipMode) {
                if (inPipMode) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (overlayVisible && !isLocked &&
                            event.changes.any { it.pressed != it.previousPressed }
                        ) {
                            overlayInteractionTick++
                        }
                    }
                }
            }
    ) {
        SideEffect {
            videoLayout.scaleX = zoomScale
            videoLayout.scaleY = zoomScale
            videoLayout.translationX = videoPanX
            videoLayout.translationY = videoPanY
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(gestureController, isLocked, inPipMode) {
                    if (inPipMode) return@pointerInput
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val dismissedSpeedPicker = showSpeedPicker
                        if (dismissedSpeedPicker) {
                            // Dismiss on the video target so this press still starts a playback gesture.
                            showSpeedPicker = false
                        }
                        singleTapJob?.cancel()
                        doubleTapChainJob?.cancel()
                        longPressJob?.cancel()

                        val downSnapshot = currentSnapshot()
                        gestureController.onDown(
                            x = firstDown.position.x,
                            y = firstDown.position.y,
                            snapshot = downSnapshot,
                            seekBarWidthPx = seekBarWidthPx.toFloat()
                        )

                        longPressJob = scope.launch {
                            delay(latestGestureConfig.longPressTimeoutMs)
                            gestureController.onLongPressTimeout()
                        }

                        var wasPinch = false
                        var primaryPosition = firstDown.position
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.firstOrNull { it.id == firstDown.id }?.let { primaryPosition = it.position }
                            val activeChanges = event.changes.filter { it.pressed }
                            if (activeChanges.isEmpty()) {
                                longPressJob?.cancel()
                                val released = event.changes.lastOrNull()
                                if (released?.isConsumed == true) {
                                    gestureController.onCancel()
                                    break
                                }
                                gestureController.onUp(
                                    x = primaryPosition.x,
                                    y = primaryPosition.y,
                                    toggleOverlayOnTap = !dismissedSpeedPicker
                                )
                                when (gestureController.state) {
                                    GestureController.State.TAP_CANDIDATE -> {
                                        singleTapJob = scope.launch {
                                            delay(latestGestureConfig.doubleTapTimeoutMs)
                                            gestureController.onSingleTapTimeout()
                                        }
                                    }
                                    GestureController.State.DOUBLE_TAP_CHAIN -> {
                                        doubleTapChainJob = scope.launch {
                                            delay(latestGestureConfig.doubleTapAccumulateMs)
                                            gestureController.onDoubleTapChainTimeout()
                                        }
                                    }
                                    else -> Unit
                                }
                                break
                            }

                            if (activeChanges.size >= 2) {
                                longPressJob?.cancel()
                                if (!wasPinch) {
                                    wasPinch = true
                                    gestureController.onPointerAdded(currentSnapshot())
                                }
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                gestureController.onPinchMove(pan.x, pan.y, zoom)
                                event.changes.forEach { it.consume() }
                            } else if (!wasPinch) {
                                val pointer = activeChanges.first()
                                if (pointer.position != pointer.previousPosition) {
                                    val prevState = gestureController.state
                                    gestureController.onMove(
                                        x = pointer.position.x,
                                        y = pointer.position.y,
                                        snapshot = downSnapshot
                                    )
                                    if (prevState == GestureController.State.PENDING &&
                                        gestureController.state != GestureController.State.PENDING
                                    ) {
                                        longPressJob?.cancel()
                                    }
                                }
                            }
                        }
                    }
                }
        )

        Box(modifier = Modifier.fillMaxSize()) {
            if (showControls) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(100.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.40f), Color.Transparent)))
                )
            }
            if (showSeekBar) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(136.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.48f))))
                )
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                val sideInset = maxWidth * 0.10f
                val actionInset = sideInset.coerceAtMost(((maxWidth - 320.dp) / 2).coerceAtLeast(0.dp))
                val overlayVerticalInset = 8.dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = overlayVerticalInset),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (showControls) {
                        val subtitleActive = state.subtitleTracks.any { it.isSelected && it.id >= 0 }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sideInset, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 18.sp,
                                    shadow = playerOverlayTextShadow
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            PlayerActionPill {
                                Text(
                                    text = state.requestedDecoderMode.label,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(role = Role.Button) { openPlaybackPanel(PlaybackPanel.DECODER) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                                IconButton(
                                    modifier = Modifier.size(playerActionButtonSize),
                                    onClick = { openPlaybackPanel(PlaybackPanel.SUBTITLES) }
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            imageVector = Icons.Filled.Subtitles,
                                            contentDescription = stringResource(R.string.subtitles),
                                            tint = Color.White.copy(alpha = if (subtitleActive) 1f else 0.72f),
                                            modifier = Modifier.size(26.dp)
                                        )
                                        if (subtitleActive) {
                                            Box(
                                                Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .size(8.dp, 2.dp)
                                                    .background(Color.White, CircleShape)
                                            )
                                        }
                                    }
                                }
                                PlayerActionButton(Icons.Filled.Audiotrack, stringResource(R.string.audio)) {
                                    openPlaybackPanel(PlaybackPanel.AUDIO)
                                }
                                PlayerActionButton(Icons.Filled.Info, stringResource(R.string.media_info)) {
                                    openPlaybackPanel(PlaybackPanel.INFO)
                                }
                                PlayerActionButton(Icons.Filled.MoreVert, stringResource(R.string.more_options)) {
                                    openPlaybackPanel(PlaybackPanel.TOOLS)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))

                    val bottomInfoMsg = if (isScrubbing && scrubPrecision != PrecisionLevel.NORMAL) {
                        scrubPrecision.label
                    } else {
                        transientInfoMsg
                    }
                    if (showPlaybackOverlays && bottomInfoMsg != null) {
                        PlayerInfoPill(
                            label = bottomInfoMsg,
                            modifier = Modifier.padding(bottom = if (showSeekBar) 4.dp else 64.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = sideInset),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (showControls && (abStartMs != null || sleepTimerRemainingSec != null)) {
                            PlayerStatusBadges(
                                abStartMs = abStartMs,
                                abEndMs = abEndMs,
                                sleepTimerRemainingSec = sleepTimerRemainingSec,
                                modifier = Modifier.align(Alignment.Start).padding(bottom = 4.dp)
                            )
                        }
                        BottomSeekBarContainer(
                            visible = showSeekBar,
                            canScrub = showControls && canJump && activeSeekHud == null,
                            onTrackWidthChanged = { seekBarWidthPx = it },
                            displayPosMs = displayPosMs,
                            durationMs = state.durationMs,
                            showRemainingTime = showRemainingTime,
                            isScrubbing = isScrubbing,
                            activeSeekHud = activeSeekHud,
                            canJump = canJump,
                            onJump = { showTimeDialog = true },
                            onToggleRemainingTime = {
                                overlayInteractionTick++
                                showRemainingTime = !showRemainingTime
                            },
                            onSeekDown = { target ->
                                overlayInteractionTick++
                                engine?.warmSeekTarget(target)
                            },
                            onSeekTap = { target -> engine?.seekTo(target, fast = snapEnabled) },
                            onScrubStart = { startTarget ->
                                overlayInteractionTick++
                                seekBarStartMs = engine?.currentPositionMs() ?: latestState.positionMs
                                isScrubbing = true
                                scrubPrecision = PrecisionLevel.NORMAL
                                startSeekPreview()
                                scrubPositionMs = updateSeekPreview(startTarget)
                            },
                            onScrubMove = { target, precision, precisionChanged ->
                                overlayInteractionTick++
                                scrubPrecision = precision
                                scrubPositionMs = updateSeekPreview(target)
                                if (precisionChanged) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            },
                            onScrubFinish = { finalTarget ->
                                overlayInteractionTick++
                                isScrubbing = false
                                finishSeekPreview(finalTarget)
                                scrubPrecision = PrecisionLevel.NORMAL
                            },
                            onScrubCancel = {
                                isScrubbing = false
                                scrubPrecision = PrecisionLevel.NORMAL
                                revertSeekPreview(seekBarStartMs)
                            }
                        )
                    }
                    if (showControls) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = actionInset, end = actionInset, top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PlayerActionPill(compact = true) {
                                PlayerActionButton(Icons.Filled.Lock, stringResource(R.string.lock_screen)) {
                                    overlayInteractionTick++
                                    isLocked = true
                                }
                                PlayerActionButton(Icons.Filled.PictureInPictureAlt, stringResource(R.string.pip_mode)) {
                                    overlayInteractionTick++
                                    onEnterPip()
                                }
                                PlayerActionButton(Icons.Filled.PhotoCamera, stringResource(R.string.screenshot)) {
                                    overlayInteractionTick++
                                    onTakeScreenshot()
                                }
                            }
                            PlayerActionPill(compact = true) {
                                PlaybackSpeedButton(state.playbackRate) {
                                    hideControlsForPanel()
                                    showSpeedPicker = true
                                }
                                PlayerActionButton(Icons.Filled.AspectRatio, stringResource(R.string.aspect_ratio)) {
                                    overlayInteractionTick++
                                    onCycleAspect()
                                }
                                PlayerActionButton(Icons.Filled.ScreenRotation, stringResource(R.string.orientation_mode)) {
                                    overlayInteractionTick++
                                    onToggleRotation()
                                }
                            }
                        }
                    }
                }
                if (showSpeedPicker && !inPipMode) {
                    PlaybackSpeedPicker(
                        playbackRate = state.playbackRate,
                        onSelect = onSetRate,
                        onDismiss = { showSpeedPicker = false },
                        modifier = Modifier.align(Alignment.BottomEnd)
                            .padding(end = actionInset, bottom = overlayVerticalInset)
                    )
                }

                val panel = playbackPanel
                if (panel != null && !inPipMode) {
                    val dismissPanel = { playbackPanel = null }
                    PlaybackPanelDialog(
                        title = stringResource(panel.titleRes),
                        availableWidth = maxWidth,
                        availableHeight = maxHeight,
                        onDismiss = dismissPanel
                    ) {
                        when (panel) {
                            PlaybackPanel.DECODER -> DecoderPickerContent(state.requestedDecoderMode) { mode ->
                                dismissPanel()
                                onSelectDecoder(mode)
                            }
                            PlaybackPanel.AUDIO -> TrackPickerContent(state.audioTracks) { id ->
                                onSelectAudioTrack(id)
                                dismissPanel()
                            }
                            PlaybackPanel.SUBTITLES -> SubtitleControlContent(
                                tracks = state.subtitleTracks,
                                preparedSubtitles = preparedSubtitles,
                                spuDelayUs = state.spuDelayUs,
                                onSelectTrack = { id ->
                                    onSelectSubtitleTrack(id)
                                    dismissPanel()
                                },
                                onOpenExternal = { openSubtitleLauncher.launch(arrayOf("*/*")) },
                                onSelectSmiClass = onSelectSmiClass,
                                onAdjustDelayUs = onAdjustSubtitleDelayUs
                            )
                            PlaybackPanel.INFO -> PlayerInfoContent(state, displayTitle, zoomScale, preparedSubtitles)
                            PlaybackPanel.TOOLS -> PlayerToolsContent(
                                audioDelayUs = state.audioDelayUs,
                                abStartMs = abStartMs,
                                abEndMs = abEndMs,
                                sleepTimerRemainingSec = sleepTimerRemainingSec,
                                onAdjustAudioDelayUs = onAdjustAudioDelayUs,
                                onSetAbStart = onSetAbStart,
                                onSetAbEnd = onSetAbEnd,
                                onClearAb = onClearAb,
                                onSetSleepTimerMinutes = onSetSleepTimerMinutes,
                                onTakeScreenshot = onTakeScreenshot,
                                onOpenSettings = onOpenSettings,
                                onDismiss = dismissPanel
                            )
                        }
                    }
                }
            }

            var showBufferingIndicator by remember { mutableStateOf(false) }
            LaunchedEffect(showPlaybackOverlays, state.isBuffering) {
                if (showPlaybackOverlays && state.isBuffering) {
                    delay(350L)
                    showBufferingIndicator = true
                } else {
                    showBufferingIndicator = false
                }
            }
            if (showBufferingIndicator) {
                val bufferingLabel = stringResource(R.string.buffering)
                BufferingSpinner(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(if (showControls) 84.dp else 52.dp)
                        .semantics { contentDescription = bufferingLabel },
                    color = Color.White.copy(alpha = 0.90f),
                    trackColor = Color.White.copy(alpha = 0.20f)
                )
            }

            if (showControls) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlaybackOverlayButton(
                        icon = Icons.Filled.SkipPrevious,
                        label = stringResource(R.string.previous_video),
                        diameter = 56.dp,
                        iconSize = 30.dp,
                        fillAlpha = 0.34f
                    ) {
                        overlayInteractionTick++
                        if (state.positionMs >= 3_000L || !hasPrevious) {
                            seekTo(0L)
                        } else {
                            onPreviousVideo()
                        }
                    }

                    PlaybackOverlayButton(
                        icon = if (showPauseButton) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        label = stringResource(if (showPauseButton) R.string.pause else R.string.play),
                        diameter = 72.dp,
                        iconSize = 40.dp,
                        fillAlpha = 0.42f
                    ) {
                        overlayInteractionTick++
                        onTogglePlayPause()
                    }

                    PlaybackOverlayButton(
                        icon = Icons.Filled.SkipNext,
                        label = stringResource(R.string.next_video),
                        diameter = 56.dp,
                        iconSize = 30.dp,
                        fillAlpha = 0.34f,
                        enabled = hasNext
                    ) {
                        overlayInteractionTick++
                        onNextVideo()
                    }
                }
            }
        }

        if (showPlaybackOverlays) {
            GestureHudOverlay(
                hudState = hudState,
                showUnlockButton = isLocked && showUnlockButton,
                onUnlock = { isLocked = false }
            )
        }
    }

    LaunchedEffect(canJump) { if (!canJump) showTimeDialog = false }
    if (showTimeDialog && canJump) {
        var input by remember { mutableStateOf("") }
        val targetMs = parsePlaybackTime(input, state.durationMs)
        JJAlertDialog(
            onDismissRequest = { showTimeDialog = false },
            title = { Text(stringResource(R.string.jump_time)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.jump_time_format)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = JJShapes.small,
                    colors = jjOutlinedTextFieldColors(),
                    isError = input.isNotEmpty() && targetMs == null,
                    supportingText = { if (input.isNotEmpty() && targetMs == null) Text(stringResource(R.string.jump_time_invalid)) }
                )
            },
            confirmButton = {
                JJPrimaryButton(enabled = targetMs != null, onClick = {
                    targetMs?.let { seekTo(it) }
                    showTimeDialog = false
                }) { Text(stringResource(R.string.jump_time_apply)) }
            },
            dismissButton = { JJSecondaryButton(onClick = { showTimeDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showPipPrompt) {
        JJAlertDialog(
            onDismissRequest = onDismissPipPrompt,
            title = { Text("PiP 모드 사용") },
            text = {
                Text("재생 중 PiP(화면 속 화면) 모드를 사용하시겠습니까?\n선택은 저장되며 설정에서 언제든 변경할 수 있습니다.")
            },
            confirmButton = {
                JJPrimaryButton(onClick = { onRespondPipPrompt(true) }) {
                    Text("사용")
                }
            },
            dismissButton = {
                JJSecondaryButton(onClick = { onRespondPipPrompt(false) }) {
                    Text("사용 안 함")
                }
            }
        )
    }

    resumePrompt?.let { prompt ->
        JJAlertDialog(
            onDismissRequest = { onResumeChoice(false) },
            title = { Text(stringResource(R.string.resume_dialog_title)) },
            text = {
                Text(
                    "${prompt.savedState.title}\n마지막 위치: ${formatDuration(prompt.savedState.positionMs)}",
                    style = MaterialTheme.typography.bodyMedium.merge(JJTabularStyle)
                )
            },
            confirmButton = {
                JJPrimaryButton(onClick = { onResumeChoice(true) }) {
                    Text("${stringResource(R.string.resume_from_position)} (${formatDuration(prompt.savedState.positionMs)})")
                }
            },
            dismissButton = {
                JJSecondaryButton(onClick = { onResumeChoice(false) }) {
                    Text(stringResource(R.string.start_from_beginning))
                }
            }
        )
    }

    state.errorMessage?.let { msg ->
        JJAlertDialog(
            onDismissRequest = onDismissError,
            title = { Text(stringResource(R.string.playback_error_title)) },
            text = { Text(msg) },
            confirmButton = {
                JJPrimaryButton(onClick = onDismissError) {
                    Text(stringResource(R.string.close))
                }
            },
            dismissButton = {
                JJSecondaryButton(onClick = onRetryPlayback) {
                    Text("다시 시도")
                }
            }
        )
    }

}

@Composable
private fun DecoderPickerContent(
    selectedMode: DecoderMode,
    onSelect: (DecoderMode) -> Unit
) {
    val descriptions = mapOf(
        DecoderMode.AUTO to stringResource(R.string.decoder_auto_desc),
        DecoderMode.HW_PLUS to stringResource(R.string.decoder_hw_plus_desc),
        DecoderMode.SW to stringResource(R.string.decoder_sw_desc)
    )
    Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DecoderMode.entries.forEach { mode ->
            PlaybackPanelChoice(
                selected = mode == selectedMode,
                label = mode.label,
                subtitle = descriptions.getValue(mode),
                onClick = { onSelect(mode) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleControlContent(
    tracks: List<TrackInfo>,
    preparedSubtitles: List<PreparedSubtitle>,
    spuDelayUs: Long,
    onSelectTrack: (Int) -> Unit,
    onOpenExternal: () -> Unit,
    onSelectSmiClass: (String) -> Unit,
    onAdjustDelayUs: (Long) -> Unit
) {
    val activeSmi = preparedSubtitles.firstOrNull { it.smiClasses.size > 1 }
    preparedSubtitles.firstOrNull()?.let { prep ->
        Text(
            text = "${prep.displayName} (${prep.detectedCharset ?: "raw"})",
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = 0.72f)
        )
    }

    TrackPickerContent(tracks, onSelectTrack)

    if (activeSmi != null) {
        HorizontalDivider(color = playerOverlayBorder)
        PlaybackPanelSection(stringResource(R.string.smi_language_label)) {
            FlowRow(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                activeSmi.smiClasses.forEach { cls ->
                    PlaybackPanelButton(
                        label = cls,
                        selected = cls == activeSmi.selectedSmiClass,
                        onClick = { onSelectSmiClass(cls) }
                    )
                }
            }
        }
    }

    HorizontalDivider(color = playerOverlayBorder)
    PlaybackPanelSection(stringResource(R.string.subtitle_sync_label), playbackDelayLabel(spuDelayUs)) {
        PlaybackDelayButtons(spuDelayUs, onAdjustDelayUs)
    }

    PlaybackPanelButton(
        label = stringResource(R.string.open_external_subtitle),
        onClick = onOpenExternal,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun TrackPickerContent(tracks: List<TrackInfo>, onSelect: (Int) -> Unit) {
    if (tracks.isEmpty()) {
        Text(stringResource(R.string.no_tracks), style = MaterialTheme.typography.bodySmall)
    } else {
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tracks.forEach { track ->
                PlaybackPanelChoice(
                    selected = track.isSelected,
                    label = track.name,
                    onClick = { onSelect(track.id) }
                )
            }
        }
    }
}


@Composable
private fun BottomSeekBarContainer(
    visible: Boolean,
    canScrub: Boolean,
    onTrackWidthChanged: (Int) -> Unit,
    displayPosMs: Long,
    durationMs: Long,
    showRemainingTime: Boolean,
    isScrubbing: Boolean,
    activeSeekHud: GestureHudState.Seek?,
    canJump: Boolean,
    onJump: () -> Unit,
    onToggleRemainingTime: () -> Unit,
    onSeekDown: (Long) -> Unit,
    onSeekTap: (Long) -> Unit,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long, PrecisionLevel, Boolean) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit
) {
    val rightTimeText = if (showRemainingTime && durationMs > 0L) {
        "-${formatDuration((durationMs - displayPosMs).coerceAtLeast(0L))}"
    } else {
        formatDuration(durationMs)
    }
    val timeStyle = MaterialTheme.typography.labelMedium.merge(JJTabularStyle)
        .copy(shadow = playerOverlayTextShadow)
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (visible && activeSeekHud != null) {
            val deltaMs = displayPosMs - activeSeekHud.startPositionMs
            val sign = if (deltaMs >= 0L) "+" else "-"
            PlayerInfoPill(
                label = "$sign${formatDuration(abs(deltaMs))}",
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        // Keep measuring the track while hidden so the first swipe has the correct scale.
        val visibilityModifier = if (visible) Modifier else Modifier
            .height(0.dp)
            .clipToBounds()
            .clearAndSetSemantics {}
        Row(
            modifier = Modifier.fillMaxWidth().then(visibilityModifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val jumpModifier = if (visible) {
                Modifier.clickable(
                    enabled = canJump,
                    onClickLabel = stringResource(R.string.jump_time),
                    onClick = onJump
                )
            } else {
                Modifier
            }
            Text(formatDuration(displayPosMs), color = Color.White, style = timeStyle, modifier = jumpModifier)
            PrecisionSeekBar(
                positionMs = displayPosMs,
                durationMs = durationMs,
                canScrub = canScrub,
                isSeeking = isScrubbing || activeSeekHud != null,
                onSeekDown = onSeekDown,
                onSeekTap = onSeekTap,
                onScrubStart = onScrubStart,
                onScrubMove = onScrubMove,
                onScrubFinish = onScrubFinish,
                onScrubCancel = onScrubCancel,
                modifier = Modifier.weight(1f).onSizeChanged { onTrackWidthChanged(it.width) }
            )
            Text(
                text = rightTimeText,
                color = Color.White.copy(alpha = 0.90f),
                style = timeStyle,
                modifier = if (visible) Modifier.clickable(onClick = onToggleRemainingTime) else Modifier
            )
        }
    }
}

@Composable
private fun PlayerActionPill(compact: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.playerOverlayPill().padding(horizontal = if (compact) 4.dp else 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun PlayerActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(modifier = Modifier.size(playerActionButtonSize), onClick = onClick) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun PlaybackOverlayButton(
    icon: ImageVector,
    label: String,
    diameter: Dp,
    iconSize: Dp,
    fillAlpha: Float,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (enabled) fillAlpha else 0.20f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun PlayerInfoPill(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        color = Color.White,
        style = MaterialTheme.typography.labelLarge.merge(JJTabularStyle),
        modifier = modifier.playerOverlayPill(fillAlpha = 0.50f).padding(horizontal = 14.dp, vertical = 6.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerStatusBadges(
    abStartMs: Long?,
    abEndMs: Long?,
    sleepTimerRemainingSec: Int?,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (abStartMs != null) {
            val abLabel = if (abEndMs != null) {
                "A-B ${formatDuration(abStartMs)}~${formatDuration(abEndMs)}"
            } else {
                "A ${formatDuration(abStartMs)}~"
            }
            PlayerStatusPill(abLabel)
        }
        if (sleepTimerRemainingSec != null) {
            PlayerStatusPill(stringResource(R.string.sleep_minutes_remaining, (sleepTimerRemainingSec + 59) / 60))
        }
    }
}

@Composable
private fun PlayerStatusPill(label: String) {
    Text(
        text = label,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall.merge(JJTabularStyle),
        modifier = Modifier.playerOverlayPill().padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun PrecisionSeekBar(
    positionMs: Long,
    durationMs: Long,
    canScrub: Boolean,
    isSeeking: Boolean,
    onSeekDown: (Long) -> Unit,
    onSeekTap: (Long) -> Unit,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long, PrecisionLevel, Boolean) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val barController = remember { SeekBarPrecisionController() }
    val latestDurationMs by rememberUpdatedState(durationMs)
    var pressedTarget by remember { mutableStateOf<Long?>(null) }
    val latestOnDown by rememberUpdatedState(onSeekDown)
    val latestOnTap by rememberUpdatedState(onSeekTap)
    val latestOnStart by rememberUpdatedState(onScrubStart)
    val latestOnMove by rememberUpdatedState(onScrubMove)
    val latestOnFinish by rememberUpdatedState(onScrubFinish)
    val latestOnCancel by rememberUpdatedState(onScrubCancel)

    val trackBgColor = Color.White.copy(alpha = if (canScrub || isSeeking) 0.30f else 0.16f)
    val fraction = if (durationMs > 0L) {
        ((pressedTarget ?: positionMs).coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val scrubModifier = if (canScrub) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val curDuration = latestDurationMs
                if (curDuration <= 0L) return@awaitEachGesture
                val startTarget = barController.onDown(
                    x = down.position.x,
                    y = down.position.y,
                    barWidthPx = size.width.toFloat(),
                    density = density,
                    durationMs = curDuration
                )
                val press = SeekBarPress(startTarget, latestOnStart, latestOnTap, latestOnFinish, latestOnCancel)
                pressedTarget = startTarget
                latestOnDown(startTarget)
                down.consume()

                var finished = false
                try {
                    while (true) {
                        val event = if (press.dragging) awaitPointerEvent() else {
                            val remaining = down.uptimeMillis + SeekBarPress.HOLD_MS - android.os.SystemClock.uptimeMillis()
                            withTimeoutOrNull(remaining.coerceAtLeast(1)) { awaitPointerEvent() }
                        }
                        if (event == null) {
                            press.beginDrag()
                            pressedTarget = null
                            continue
                        }
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!pointer.pressed) {
                            if (pointer.isConsumed) break
                            finished = true
                            val update = barController.onMove(pointer.position.x, pointer.position.y)
                            press.release(update.targetMs)
                            break
                        }
                        if (!press.dragging && (pointer.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                            pointer.consume()
                            continue
                        }
                        press.beginDrag()
                        pressedTarget = null
                        val update = barController.onMove(pointer.position.x, pointer.position.y)
                        latestOnMove(update.targetMs, update.precision, update.precisionChanged)
                        pointer.consume()
                    }
                } finally {
                    pressedTarget = null
                    if (!finished) press.cancelPress()
                }
            }
        }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.height(36.dp).then(scrubModifier)) {
        val progressWidth = size.width * fraction
        val trackHeightPx = (if (isSeeking) 9.dp else 7.dp).toPx().coerceAtMost(size.height)
        val corner = CornerRadius(trackHeightPx / 2f)
        val trackTop = Offset(0f, (size.height - trackHeightPx) / 2f)
        val trackSize = Size(size.width, trackHeightPx)

        drawRoundRect(trackBgColor, trackTop, trackSize, corner)
        if (progressWidth > 0f) {
            clipRect(right = progressWidth) {
                drawRoundRect(Color.White, trackTop, trackSize, corner)
            }
        }
    }
}

@Composable
private fun BufferingSpinner(
    modifier: Modifier = Modifier,
    color: Color,
    trackColor: Color
) {
    var startAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(50L)
            startAngle = (startAngle + 18f) % 360f
        }
    }
    Canvas(modifier = modifier) {
        val strokePx = 4.dp.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        val topLeft = Offset(inset, inset)
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
        drawArc(trackColor, 0f, 360f, false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(color, startAngle, 90f, false, topLeft = topLeft, size = arcSize, style = stroke)
    }
}

private enum class PlaybackPanel(val titleRes: Int) {
    DECODER(R.string.decoder_select_title),
    AUDIO(R.string.audio),
    SUBTITLES(R.string.subtitles),
    INFO(R.string.media_info),
    TOOLS(R.string.tools_dialog_title)
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
