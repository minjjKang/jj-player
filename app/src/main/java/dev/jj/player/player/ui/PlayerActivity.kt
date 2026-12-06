package dev.jj.player.player.ui

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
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
import dev.jj.player.media.PlaybackRangeServer
import dev.jj.player.media.UriResolver
import dev.jj.player.player.engine.VlcPlayerEngine
import dev.jj.player.settings.SettingsActivity
import dev.jj.player.player.engine.ActiveVlcDialog
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import dev.jj.player.player.engine.ExoPlayerEngine
import dev.jj.player.player.engine.ExoSubtitleSupport
import dev.jj.player.player.engine.PlayerEngine
import dev.jj.player.player.engine.PlayerState
import dev.jj.player.player.engine.TrackInfo
import dev.jj.player.player.gesture.BrightnessController
import dev.jj.player.player.gesture.GestureCallback
import dev.jj.player.player.gesture.GestureConfig
import dev.jj.player.player.gesture.GestureController
import dev.jj.player.player.gesture.GestureHudState
import dev.jj.player.player.gesture.HapticCue
import dev.jj.player.player.gesture.PlaybackSnapshot
import dev.jj.player.player.gesture.PrecisionLevel
import dev.jj.player.player.gesture.SeekBarPrecisionController
import dev.jj.player.player.gesture.SeekScrubber
import dev.jj.player.player.gesture.VolumeController
import dev.jj.player.player.service.PlaybackService
import dev.jj.player.subtitle.NetworkSubtitleResolver
import dev.jj.player.subtitle.PreparedSubtitle
import dev.jj.player.subtitle.SubtitlePreprocessor
import dev.jj.player.subtitle.SubtitleResolver
import dev.jj.player.ui.theme.JJAlertDialog
import dev.jj.player.ui.theme.JJChoiceRow
import dev.jj.player.ui.theme.JJChip
import dev.jj.player.ui.theme.JJHorizontalDivider
import dev.jj.player.ui.theme.JJPlayerTheme
import dev.jj.player.ui.theme.JJPrimaryButton
import dev.jj.player.ui.theme.JJSecondaryButton
import dev.jj.player.ui.theme.JJSectionHeader
import dev.jj.player.ui.theme.JJShapes
import dev.jj.player.ui.theme.JJTabularStyle
import dev.jj.player.ui.theme.JJTheme
import dev.jj.player.ui.theme.jjOutlinedTextFieldColors
import dev.jj.player.ui.theme.playerOverlayPill
import dev.jj.player.ui.theme.playerOverlayTextShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.jj.player.player.engine.PlaybackVideoLayout
import java.net.URL
import java.util.Locale
import kotlin.math.abs

private data class ResumePrompt(
    val request: PlayRequest,
    val savedState: MediaStateEntity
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
    private var waitingForPrimary = false

    private fun startPlaybackServiceIfPending() {
        if (!serviceStartPending) return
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
            if (engineFlow.value is ExoPlayerEngine) window.decorView.requestUnbufferedDispatch(event)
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
    private var manualOrientationLock: Int? = null
    private var deviceMatchedManualLock: Boolean = false
    private var orientationListener: OrientationEventListener? = null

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

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR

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
        lifecycleScope.launch {
            val initialEngine = if (waitingForPrimary) {
                kotlinx.coroutines.withTimeoutOrNull(3_000) { engineFlow.filterNotNull().first() }
            } else engineFlow.value
            if (initialEngine is ExoPlayerEngine) {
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
            val activeDialog = engine?.activeDialog?.collectAsStateWithLifecycle()?.value

            LaunchedEffect(playerState.fallbackNotice) {
                val notice = playerState.fallbackNotice ?: return@LaunchedEffect
                Toast.makeText(this@PlayerActivity, notice, Toast.LENGTH_SHORT).show()
                engine?.clearFallbackNotice()
            }

            // A-B repeat loop
            LaunchedEffect(playerState.positionMs, uiAbStartMs, uiAbEndMs, playerState.isPlaying) {
                val a = uiAbStartMs
                val b = uiAbEndMs
                if (a != null && b != null && b > a && playerState.isPlaying && playerState.positionMs >= b) {
                    engine?.seekTo(a, fast = false)
                }
            }

            // End of playback behavior
            LaunchedEffect(playerState.ended) {
                if (!playerState.ended) return@LaunchedEffect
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
                    request = currentRequest,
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
                    activeDialog = activeDialog,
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
                        uiAbStartMs = playerState.positionMs
                        if (uiAbEndMs != null && uiAbEndMs!! <= uiAbStartMs!!) uiAbEndMs = null
                    },
                    onSetAbEnd = {
                        val start = uiAbStartMs
                        val cur = playerState.positionMs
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
                        openWithSavedState(
                            request = prompt.request,
                            saved = prompt.savedState,
                            startPositionMs = if (resume) prompt.savedState.positionMs else 0L
                        )
                    },
                    onDismissError = { engine?.clearError() },
                    onRetryPlayback = { engine?.retryCurrent() },
                    onSubmitLogin = { u, p, store -> engine?.submitLoginDialog(u, p, store) },
                    onPostQuestionAction = { which -> engine?.postQuestionDialogAction(which) },
                    onDismissVlcDialog = { engine?.dismissVlcDialog() }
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
        if (manualOrientationLock != null) orientationListener?.enable()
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
        orientationListener?.disable()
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
        orientationListener?.disable()
        val engine = engineFlow.value
        if (engine != null) {
            persistCurrentState(engine.state.value)
            engine.detachVideoLayout()
            if (isFinishing) {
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
        currentRequest = request
        uiResolvedTitle = UriResolver.fallbackFileName(request.uri, request.title)
        uiPlaylist = null
        uiResumePrompt = null
        uiAbStartMs = null
        uiAbEndMs = null
        val fromStart = intent.getBooleanExtra("from_start", false)
        lifecycleScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val loadedSettings = settingsRepository.startupSettings()
            if (currentRequest !== request) return@launch
            currentSettings = loadedSettings
            applyWindowSettings(loadedSettings)

            val explicitStart = fromStart || request.startPositionMs > 0
            val saved = if (!explicitStart && loadedSettings.rememberPerFileState) {
                withContext(Dispatchers.IO) { repository.getState(request.uri) }
            } else null
            if (currentRequest !== request) return@launch
            val hasResumePoint = !fromStart && request.startPositionMs == 0L && MediaStateRepository.shouldPromptResume(saved)

            if (hasResumePoint) {
                when (loadedSettings.resumeMode) {
                    ResumeMode.ASK -> {
                        uiResumePrompt = ResumePrompt(request = request, savedState = saved!!)
                    }
                    ResumeMode.ALWAYS -> {
                        openWithSavedState(
                            request = request,
                            saved = saved,
                            settings = loadedSettings,
                            startPositionMs = saved!!.positionMs
                        )
                    }
                    ResumeMode.NEVER -> {
                        openWithSavedState(
                            request = request,
                            saved = saved,
                            settings = loadedSettings,
                            startPositionMs = 0L
                        )
                    }
                }
            } else {
                openWithSavedState(
                    request = request,
                    saved = saved,
                    settings = loadedSettings,
                    startPositionMs = request.startPositionMs,
                    restorePreferencesAfterOpen = explicitStart && loadedSettings.rememberPerFileState
                )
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

    private fun openWithSavedState(
        request: PlayRequest,
        saved: MediaStateEntity?,
        settings: AppSettings = currentSettings,
        startPositionMs: Long,
        restorePreferencesAfterOpen: Boolean = false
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

        lifecycleScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            var pendingServer: PlaybackRangeServer? = null
            // Completion runs after child probes finish, including on cancellation or a superseding intent.
            coroutineContext.job.invokeOnCompletion { pendingServer?.close() }
            if (currentRequest !== request || isFinishing) return@launch
            val extension = request.uri.lastPathSegment?.substringAfterLast('.')?.lowercase()
            val exoEligible = request.uri.scheme in setOf("content", "file", "http", "https") &&
                extension !in setOf("iso", "asf", "wmv", "vob", "ogm", "rm", "rmvb") &&
                decoderMode != DecoderMode.HW_DECODE_ONLY &&
                settings.extraLibVlcOptions.isBlank()
            val deferSubtitles = exoEligible && request.subtitleUris.isEmpty() && saved?.externalSubUri.isNullOrBlank()
            val prepared = if (deferSubtitles) emptyList() else prepareSubtitles()
            if (currentRequest !== request || isFinishing) return@launch
            val useExo = exoEligible && ExoSubtitleSupport.canHandleAll(prepared.map { it.playbackUri })
            val primedCache = if (useExo) {
                ExoPlayerEngine.createPageCache(request.uri, agent, request.httpReferer)?.also { it.warmFirstPage() }
            } else null
            if (useExo && engineFlow.value == null && ExoPlayerEngine.constructionPending) {
                // Let the window attach its real surface while the player finishes building.
                videoLayout().preparePrimary()
                waitingForPrimary = true
                try {
                    ExoPlayerEngine.awaitConstruction()
                } finally {
                    waitingForPrimary = false
                    if (currentRequest !== request || isFinishing || !coroutineContext.job.isActive) primedCache?.close()
                }
                if (currentRequest !== request || isFinishing) return@launch
            }
            val activeEngine = PlaybackEngines.acquire(
                applicationContext, settings.toVlcEngineConfig(null, filesDir), useExo
            )
            if (activeEngine is ExoPlayerEngine) activeEngine.primedCache = primedCache
            activeEngine.attachVideoLayout(videoLayout())
            if (!useExo) withContext(Dispatchers.IO) {
                if (request.uri.scheme in setOf("http", "https") && request.uri.userInfo == null &&
                    request.httpReferer.isNullOrBlank() && settings.extraLibVlcOptions.isBlank() &&
                    extension != null && extension in VlcPlayerEngine.PROGRESSIVE_EXTENSIONS
                ) {
                    val agent = request.httpUserAgent?.ifBlank { null } ?: settings.userAgent.ifBlank { null }
                    val url = try {
                        URL(request.uri.toString())
                    } catch (_: java.net.MalformedURLException) {
                        return@withContext
                    }
                    pendingServer = PlaybackRangeServer.open(url, agent, extension)
                }
            }
            if (currentRequest !== request || engineFlow.value !== activeEngine || isFinishing) return@launch
            if (activeEngine is VlcPlayerEngine) {
                activeEngine.rangeServer = pendingServer
                pendingServer = null
            }
            uiPreparedSubtitles = prepared
            val firstSource = prepared.firstOrNull()?.sourceUri
            val newRequestedSubtitle = firstSource != null && firstSource in request.subtitleUris &&
                firstSource.toString() != saved?.externalSubUri
            val savedSubtitleId = saved?.subtitleTrackId?.takeUnless { newRequestedSubtitle }
            activeEngine.open(
                uri = request.uri,
                title = title,
                startPositionMs = startPositionMs,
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
                externalSubtitleUri = firstSource,
                httpUserAgent = request.httpUserAgent,
                httpReferer = request.httpReferer,
                subtitleSourceUris = prepared.map { it.sourceUri }
            )
            if (!serviceBound) {
                serviceStartPending = true
                if (activeEngine is ExoPlayerEngine) {
                    lifecycleScope.launch {
                        kotlinx.coroutines.withTimeoutOrNull(1_000) {
                            kotlinx.coroutines.flow.combine(activeEngine.firstFrame, activeEngine.state) { frame, state ->
                                frame || state.isPlaying || state.errorMessage != null
                            }.first { it }
                        }
                        if (activeEngine.firstFrame.value) delay(350)
                        startPlaybackServiceIfPending()
                    }
                } else startPlaybackServiceIfPending()
            }
            if (activeEngine is ExoPlayerEngine) {
                kotlinx.coroutines.withTimeoutOrNull(1_500) {
                    kotlinx.coroutines.flow.combine(activeEngine.firstFrame, activeEngine.state, engineFlow) { frame, state, engine ->
                        frame || engine !== activeEngine || state.errorMessage != null
                    }.first { it }
                }
                if (activeEngine.firstFrame.value) delay(250)
                if (currentRequest !== request || isFinishing) return@launch
            }
            val late = if (restorePreferencesAfterOpen) withContext(Dispatchers.IO) { repository.getState(request.uri) } else null
            if (currentRequest !== request || isFinishing) return@launch
            var loadedLateSubtitle = false
            if (late != null) {
                val lateDecoder = if (request.decoderMode == null) {
                    DecoderMode.fromNameOrDefault(late.decoderMode)
                } else {
                    decoderMode
                }
                val current = engineFlow.value ?: return@launch
                if (lateDecoder == DecoderMode.HW_DECODE_ONLY && current is ExoPlayerEngine) {
                    openWithSavedState(request, late, settings, activeEngine.currentPositionMs())
                    return@launch
                }
                if (lateDecoder != decoderMode) current.setDecoderMode(lateDecoder)
                if (late.spuDelayUs != 0L) current.setSubtitleDelayUs(late.spuDelayUs)
                if (late.audioDelayUs != 0L) current.setAudioDelayUs(late.audioDelayUs)
                if (!late.externalSubUri.isNullOrBlank()) {
                    val savedSubUri = runCatching { Uri.parse(late.externalSubUri) }.getOrNull()
                    val preparedLate = savedSubUri?.let { subUri ->
                        withContext(Dispatchers.IO) {
                            prepareSubtitle(subUri, request, settings)
                        }
                    }
                    if (currentRequest !== request || isFinishing) return@launch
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
                val activeAfterLate = engineFlow.value ?: return@launch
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
            if (deferSubtitles && !loadedLateSubtitle && settings.autoLoadSubtitles && request.uri.scheme in setOf("file", "content", "http", "https")) {
                val discovered = prepareSubtitles()
                if (currentRequest !== request || isFinishing) return@launch
                if (discovered.isNotEmpty()) {
                    val current = engineFlow.value ?: return@launch
                    val select = !current.state.value.subtitlesExplicitlyDisabled &&
                        (settings.subtitleLanguage.isBlank() ||
                            SubtitleResolver.matchesLanguage(discovered.first().displayName, settings.subtitleLanguage))
                    if (current.state.value.uri != request.uri) return@launch
                    uiPreparedSubtitles = discovered
                    if (current is ExoPlayerEngine) {
                        current.openDiscoveredSubtitles(
                            uris = discovered.map { it.playbackUri },
                            selectFirst = select,
                            source = discovered.first().sourceUri,
                            labels = discovered.map { it.displayName },
                            sources = discovered.map { it.sourceUri },
                            fonts = networkFonts
                        )
                    } else {
                        discovered.forEachIndexed { index, subtitle ->
                            current.addExternalSubtitle(subtitle.playbackUri, select && index == 0, subtitle.sourceUri, subtitle.displayName)
                        }
                    }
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
        lifecycleScope.launch {
            val saved = if (currentSettings.rememberPerFileState) repository.getState(item.uri) else null
            if (currentRequest == nextReq) openWithSavedState(nextReq, saved, startPositionMs = 0L)
        }
    }

    private fun finishWithOptionalResult(endBy: String) {
        val req = currentRequest
        if (req?.returnResult == true) {
            val st = engineFlow.value?.state?.value
            val resultIntent = Intent().apply {
                putExtra("position", (st?.positionMs ?: 0L).toInt())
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
        val uri = state.uri ?: return
        val selectedAudio = state.audioTracks.firstOrNull { it.isSelected }?.id ?: -1
        val selectedSub = if (state.subtitlesExplicitlyDisabled) SUBTITLES_DISABLED else state.subtitleTracks.firstOrNull { it.isSelected }?.id ?: -1
        val resolvedTitle = uiResolvedTitle
            ?.takeIf { it.isNotBlank() && uri == currentRequest?.uri }
            ?: UriResolver.fallbackFileName(uri, state.title)
        saveScope.launch {
            repository.saveProgress(
                uri = uri,
                title = resolvedTitle,
                durationMs = state.durationMs,
                positionMs = state.positionMs,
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
        if (manualOrientationLock != null) {
            orientationListener?.disable()
            manualOrientationLock = null
            deviceMatchedManualLock = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            showTransientInfo("기기 회전")
        } else {
            if (orientationListener == null) orientationListener = object : OrientationEventListener(this) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    val sensorOri = classifySensorOrientation(orientation) ?: return
                    val locked = manualOrientationLock ?: return
                    if (sensorOri == locked) {
                        deviceMatchedManualLock = true
                    } else if (deviceMatchedManualLock) {
                        manualOrientationLock = null
                        deviceMatchedManualLock = false
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                        disable()
                    }
                }
            }
            orientationListener?.enable()
            val currentOri = resources.configuration.orientation
            if (currentOri == Configuration.ORIENTATION_LANDSCAPE) {
                manualOrientationLock = Configuration.ORIENTATION_PORTRAIT
                deviceMatchedManualLock = false
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                showTransientInfo("세로 전환")
            } else {
                manualOrientationLock = Configuration.ORIENTATION_LANDSCAPE
                deviceMatchedManualLock = false
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                showTransientInfo("가로 전환")
            }
        }
    }

    private fun classifySensorOrientation(angle: Int): Int? = when {
        angle >= 335 || angle <= 25 || angle in 155..205 -> Configuration.ORIENTATION_PORTRAIT
        angle in 65..115 || angle in 245..295 -> Configuration.ORIENTATION_LANDSCAPE
        else -> null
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
    request: PlayRequest?,
    engine: PlayerEngine?,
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
    activeDialog: ActiveVlcDialog?,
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
    onSubmitLogin: (String, String, Boolean) -> Unit,
    onPostQuestionAction: (Int) -> Unit,
    onDismissVlcDialog: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()

    var overlayVisible by remember { mutableStateOf(true) }
    var overlayInteractionTick by remember { mutableIntStateOf(0) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockButton by remember { mutableStateOf(false) }
    var hudState by remember { mutableStateOf<GestureHudState?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var videoPanX by remember { mutableFloatStateOf(0f) }
    var videoPanY by remember { mutableFloatStateOf(0f) }

    var showDecoderDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSpuDialog by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showTimeDialog by remember(state.uri) { mutableStateOf(false) }
    val canJump = state.isSeekable && state.durationMs > 0
    var showToolsDialog by remember { mutableStateOf(false) }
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
    val showControls = overlayVisible && !isLocked && !inPipMode && !showSpeedPicker
    val showSeekBar = !isLocked && !inPipMode && !showSpeedPicker && (overlayVisible || activeSeekHud != null)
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
    val previewUri = if (engine is ExoPlayerEngine || inPipMode || isLocked) null else {
        ScrubVideoPreview.sourceFor(state, request?.httpReferer, appSettings.extraLibVlcOptions)
    }
    val userAgent = request?.httpUserAgent?.takeIf { it.isNotBlank() } ?: appSettings.userAgent.ifBlank { null }
    val referer = request?.httpReferer
    val keyframes = remember(engine, state.uri, userAgent, referer) { ScrubKeyframes() }
    val pageCache = (engine as? VlcPlayerEngine)?.rangeServer?.cache
    val preview = remember(keyframes, previewUri, pageCache) {
        previewUri?.let { ScrubVideoPreview(context, it, userAgent, keyframes, pageCache) }
    }
    LaunchedEffect(preview, overlayVisible) {
        if (overlayVisible || preview?.onDevice == true) {
            preview?.warm(latestState.positionMs)
        } else {
            preview?.cool()
        }
    }
    val latestPreview by rememberUpdatedState(preview)
    val snapEnabled = appSettings.fastScrubPlayback && canJump
    val videoTracks = state.videoTracks.filter { it.id >= 0 }
    val videoTrack = if (videoTracks.size > 1) videoTracks.indexOfFirst { it.isSelected } else 0
    val hasVideo = state.videoMeta != null || videoTracks.isNotEmpty()
    val snapTrack by rememberUpdatedState(videoTrack.takeIf { snapEnabled && hasVideo })
    LaunchedEffect(keyframes, snapEnabled, hasVideo, preview) {
        val uri = state.uri ?: return@LaunchedEffect
        if (engine !is ExoPlayerEngine && snapEnabled && hasVideo) {
            // A warm preview normally publishes the map itself. Also support VLC-only playback.
            if (preview != null) delay(500)
            withContext(Dispatchers.IO) { keyframes.loadIfNeeded(context, uri, userAgent, referer) }
        }
    }
    fun nearestKeyframeMs(positionMs: Long): Long? = snapTrack?.let { keyframes.nearestMs(positionMs, it) }
    val seekScrubber = remember(keyframes) {
        val uri = state.uri
        var submittedGeneration: Long? = null
        var submittedTargetMs = 0L
        var submittedFast = false
        var originMs = 0L
        var activePreview: ScrubVideoPreview? = null
        fun submitSeek(targetMs: Long, fast: Boolean) {
            if (engine != null && engine.state.value.uri == uri) {
                if (activePreview != null && submittedTargetMs == targetMs && submittedFast == fast) return
                submittedGeneration = engine.previewGeneration()
                submittedTargetMs = targetMs
                submittedFast = fast
                engine.seekTo(targetMs, fast)
            }
        }
        fun isLargeJump(target: Long): Boolean {
            val video = latestState.videoMeta ?: return false
            return maxOf(video.width, video.height) >= 1920 && scrubPrecision == PrecisionLevel.NORMAL &&
                abs(target - originMs) >= 1_000
        }
        fun playbackAnchor(target: Long): Long? {
            if (!isLargeJump(target) || latestState.videoTracks.count { it.id >= 0 } > 1) return null
            return keyframes.nearestMs(target)?.takeIf { abs(it - target) <= 3_000 }
        }
        fun handOffPreview() {
            val generation = submittedGeneration
            val targetMs = submittedTargetMs
            activePreview?.finishWhenReady {
                val playback = engine?.state?.value
                generation == null || engine?.previewGeneration() != generation ||
                    (playback?.isPlaying == true && playback.positionMs - targetMs in 1..2_000L)
            }
        }
        SeekScrubber(
            scope = scope,
            decoderReadyCount = { engine?.decoderReadyCount() },
            pauseForPreview = {
                activePreview = latestPreview
                submittedGeneration = null
                submittedTargetMs = -1L
                originMs = engine?.currentPositionMs() ?: latestState.positionMs
                engine?.pauseForSeekPreview()
            },
            resumeAfterPreview = {
                if (engine?.state?.value?.uri == uri) engine?.resumeAfterSeekPreview()
                handOffPreview()
                activePreview = null
            },
            showIndependentPreview = { target, snapped ->
                activePreview?.showFrame(target, snapped, scrubPrecision != PrecisionLevel.NORMAL) == true
            },
            onPreviewSettled = { target ->
                if (snapTrack == null) activePreview?.showFrame(target, snapped = false, precise = true)
            },
            nearestKeyframeMs = ::nearestKeyframeMs,
            playbackAnchorMs = ::playbackAnchor,
            seekSyncFrame = { submitSeek(it, fast = true) },
            seekExactly = { target ->
                val anchor = playbackAnchor(target)
                submitSeek(anchor ?: target, fast = isLargeJump(target))
            }
        )
    }

    fun startSeekPreview(fromBar: Boolean = false) {
        wasPlayingBeforeScrub = engine?.state?.value?.isPlaying == true
        if (engine is ExoPlayerEngine) {
            engine.beginScrub()
            return
        }
        val video = latestState.videoMeta
        val uri = latestState.uri
        val local = engine?.isLocalMedia() == true
        seekScrubber.onStart(
            isLocalMedia = local,
            prepareDuringDrag = local || uri?.scheme in setOf("http", "https", "smb"),
            prepareFirstTarget = fromBar,
            highResolution = video == null || maxOf(video.width, video.height).let { it == 0 || it >= 1920 }
        )
    }

    fun updateSeekPreview(targetMs: Long): Long = if (engine is ExoPlayerEngine) {
        engine.scrubTo(targetMs, snapTrack != null)
    } else seekScrubber.onUpdate(targetMs)

    fun revertSeekPreview(targetMs: Long) {
        if (engine is ExoPlayerEngine) {
            engine.endScrub(targetMs)
        } else seekScrubber.onRevert(targetMs)
    }

    fun finishSeekPreview(targetMs: Long) {
        if (engine is ExoPlayerEngine) {
            engine.endScrub(targetMs, snap = snapTrack != null)
        } else seekScrubber.onCommit(targetMs)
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

    val gestureController = remember(seekScrubber) {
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

                override fun onDoubleTapSeek(targetMs: Long): Long {
                    val position = nearestKeyframeMs(targetMs) ?: targetMs
                    if (latestState.isSeekable) engine?.seekTo(position)
                    return position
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
            if (gestureController.state == GestureController.State.SEEKING) gestureController.onCancel()
            if (isScrubbing) revertSeekPreview(seekBarStartMs) else seekScrubber.onCancel()
        }
    }

    LaunchedEffect(gestureConfig) {
        gestureController.updateConfig(gestureConfig)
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

    val anyDialogOpen = showDecoderDialog || showAudioDialog || showSpuDialog ||
        showInfoDialog || showTimeDialog || showToolsDialog || showSpeedPicker || showPipPrompt ||
        resumePrompt != null || activeDialog != null || state.errorMessage != null

    LaunchedEffect(inPipMode) {
        if (inPipMode) {
            gestureController.onCancel()
            overlayVisible = false
            showDecoderDialog = false
            showAudioDialog = false
            showSpuDialog = false
            showInfoDialog = false
            showTimeDialog = false
            showToolsDialog = false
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

    fun dismissSpeedPicker() {
        showSpeedPicker = false
        overlayVisible = true
        overlayInteractionTick++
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

        if (preview != null) {
            androidx.compose.runtime.key(preview) {
                AndroidView(
                    factory = { preview },
                    update = { it.aspectMode = state.aspectMode },
                    modifier = Modifier.fillMaxSize().graphicsLayer(
                        scaleX = zoomScale, scaleY = zoomScale,
                        translationX = videoPanX, translationY = videoPanY
                    )
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(gestureController, isLocked, inPipMode) {
                    if (inPipMode) return@pointerInput
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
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
                                    y = primaryPosition.y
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
            if (showSpeedPicker && !inPipMode) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures { dismissSpeedPicker() }
                    }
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
                                        .clickable(role = Role.Button) { overlayInteractionTick++; showDecoderDialog = true }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                                IconButton(
                                    modifier = Modifier.size(playerActionButtonSize),
                                    onClick = { overlayInteractionTick++; showSpuDialog = true }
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
                                    overlayInteractionTick++
                                    showAudioDialog = true
                                }
                                PlayerActionButton(Icons.Filled.Info, stringResource(R.string.media_info)) {
                                    overlayInteractionTick++
                                    showInfoDialog = true
                                }
                                PlayerActionButton(Icons.Filled.MoreVert, stringResource(R.string.more_options)) {
                                    overlayInteractionTick++
                                    showToolsDialog = true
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
                    if (!inPipMode && !showSpeedPicker && bottomInfoMsg != null) {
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
                            onScrubStart = { startTarget ->
                                overlayInteractionTick++
                                seekBarStartMs = engine?.currentPositionMs() ?: latestState.positionMs
                                isScrubbing = true
                                scrubPrecision = PrecisionLevel.NORMAL
                                startSeekPreview(fromBar = true)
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
                                    singleTapJob?.cancel()
                                    doubleTapChainJob?.cancel()
                                    longPressJob?.cancel()
                                    gestureController.onCancel()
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
                        onDismiss = ::dismissSpeedPicker,
                        modifier = Modifier.align(Alignment.BottomEnd)
                            .padding(end = actionInset, bottom = overlayVerticalInset)
                    )
                }
            }

            if (!inPipMode && !showSpeedPicker && state.isBuffering) {
                val bufferingLabel = stringResource(R.string.buffering)
                CircularProgressIndicator(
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

        if (!inPipMode && !showSpeedPicker) {
            GestureHudOverlay(
                hudState = hudState,
                showUnlockButton = isLocked && showUnlockButton,
                onUnlock = { isLocked = false }
            )
        }
    }

    if (showDecoderDialog) {
        DecoderPickerDialog(
            selectedMode = state.requestedDecoderMode,
            onSelect = { mode ->
                showDecoderDialog = false
                onSelectDecoder(mode)
            },
            onDismiss = { showDecoderDialog = false }
        )
    }

    if (showAudioDialog) {
        TrackPickerDialog(
            title = stringResource(R.string.audio),
            tracks = state.audioTracks,
            onSelect = {
                onSelectAudioTrack(it)
                showAudioDialog = false
            },
            onDismiss = { showAudioDialog = false }
        )
    }

    if (showSpuDialog) {
        SubtitleControlDialog(
            tracks = state.subtitleTracks,
            preparedSubtitles = preparedSubtitles,
            spuDelayUs = state.spuDelayUs,
            onSelectTrack = {
                onSelectSubtitleTrack(it)
                showSpuDialog = false
            },
            onOpenExternal = { openSubtitleLauncher.launch(arrayOf("*/*")) },
            onSelectSmiClass = onSelectSmiClass,
            onAdjustDelayUs = onAdjustSubtitleDelayUs,
            onDismiss = { showSpuDialog = false }
        )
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

    if (showToolsDialog) {
        PlayerToolsDialog(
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
            onDismiss = { showToolsDialog = false }
        )
    }

    if (showInfoDialog) {
        JJAlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text(stringResource(R.string.media_info)) },
            text = {
                val unavailable = stringResource(R.string.diagnostics_unavailable)
                val meta = state.videoMeta
                val diagnostics = state.diagnostics
                val modules = diagnostics.modules
                val metaText = meta?.takeIf { it.width > 0 && it.height > 0 }?.let {
                    "${it.codec.orEmpty()} ${it.width}x${it.height}".trim()
                } ?: meta?.codec ?: unavailable
                val requested = stringResource(R.string.diagnostics_requested_decoder, state.requestedDecoderMode.label)
                val active = stringResource(R.string.diagnostics_active_decoder, modules.decoder ?: unavailable)
                val output = stringResource(R.string.diagnostics_video_output, modules.output ?: unavailable)
                val depth = modules.decodedBitDepth?.let { stringResource(R.string.diagnostics_bits, it) }
                val bitDepth = stringResource(R.string.diagnostics_bit_depth, depth ?: unavailable)
                val sourceFps = stringResource(
                    R.string.diagnostics_source_fps, diagnosticNumber(meta?.sourceFps, unavailable)
                )
                val displayedFps = stringResource(
                    R.string.diagnostics_displayed_fps,
                    diagnosticNumber(diagnostics.displayedFps, unavailable)
                )
                val decodeRate = stringResource(
                    R.string.diagnostics_decode_rate,
                    diagnosticNumber(diagnostics.decodedCountPerSecond, unavailable)
                )
                val counts = diagnostics.frameCounts
                val frameCounts = if (counts != null) {
                    stringResource(R.string.diagnostics_frame_counts, counts.decoded, counts.displayed, counts.lost)
                } else {
                    stringResource(R.string.diagnostics_frame_counts_missing, unavailable)
                }
                val loss = counts?.lossPercent?.let { stringResource(R.string.diagnostics_percent, it) }
                val lossPercent = stringResource(R.string.diagnostics_loss, loss ?: unavailable)
                val cpu = diagnostics.processCpuPercent?.let { stringResource(R.string.diagnostics_percent, it) }
                val cpuPercent = stringResource(R.string.diagnostics_cpu, cpu ?: unavailable)
                val thermal = stringResource(
                    R.string.diagnostics_thermal, diagnostics.thermalStatus?.toString() ?: unavailable
                )
                val warning = if (diagnostics.sustainedFrameLoss) {
                    stringResource(R.string.diagnostics_sustained_loss)
                } else {
                    null
                }
                val lowOutput = if (diagnostics.sustainedLowOutput) {
                    stringResource(R.string.diagnostics_low_output)
                } else {
                    null
                }
                val subSummary = preparedSubtitles.firstOrNull()?.let {
                    "${it.displayName} (${it.detectedCharset ?: "raw"})"
                } ?: "없음"
                Text(
                    text = buildString {
                        appendLine("제목: $displayTitle")
                        appendLine(requested)
                        appendLine(active)
                        appendLine(output)
                        appendLine("비디오: $metaText")
                        appendLine(bitDepth)
                        appendLine(sourceFps)
                        appendLine(displayedFps)
                        appendLine(decodeRate)
                        appendLine(frameCounts)
                        appendLine(lossPercent)
                        appendLine(cpuPercent)
                        appendLine(thermal)
                        if (warning != null) appendLine(warning)
                        if (lowOutput != null) appendLine(lowOutput)
                        appendLine("화면비: ${state.aspectMode.label}")
                        appendLine("배속: ${state.playbackRate}x")
                        appendLine("줌: ${String.format(Locale.US, "%.2fx", zoomScale)}")
                        appendLine("오디오 트랙: ${state.audioTracks.size}")
                        appendLine("자막 트랙: ${state.subtitleTracks.size} (싱크 ${state.spuDelayUs / 1000L}ms)")
                        appendLine("외부 자막: $subSummary")
                        appendLine("최근 fast-seek: ${if (state.fastSeekLatencyMs >= 0) "${state.fastSeekLatencyMs}ms" else "측정 전"}")
                    },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall.merge(JJTabularStyle)
                )
            },
            confirmButton = {
                JJPrimaryButton(onClick = { showInfoDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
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

    VlcDialogOverlay(
        activeDialog = activeDialog,
        onSubmitLogin = onSubmitLogin,
        onPostQuestionAction = onPostQuestionAction,
        onDismiss = onDismissVlcDialog
    )
}

@Composable
private fun DecoderPickerDialog(
    selectedMode: DecoderMode,
    onSelect: (DecoderMode) -> Unit,
    onDismiss: () -> Unit
) {
    val descriptions = mapOf(
        DecoderMode.AUTO to stringResource(R.string.decoder_auto_desc),
        DecoderMode.HW_PLUS to stringResource(R.string.decoder_hw_plus_desc),
        DecoderMode.HW_DECODE_ONLY to stringResource(R.string.decoder_hw_desc),
        DecoderMode.SW to stringResource(R.string.decoder_sw_desc)
    )
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.decoder_select_title)) },
        text = {
            Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DecoderMode.entries.forEach { mode ->
                    JJChoiceRow(
                        selected = mode == selectedMode,
                        label = mode.label,
                        subtitle = descriptions.getValue(mode),
                        onClick = { onSelect(mode) }
                    )
                }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleControlDialog(
    tracks: List<TrackInfo>,
    preparedSubtitles: List<PreparedSubtitle>,
    spuDelayUs: Long,
    onSelectTrack: (Int) -> Unit,
    onOpenExternal: () -> Unit,
    onSelectSmiClass: (String) -> Unit,
    onAdjustDelayUs: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val activeSmi = preparedSubtitles.firstOrNull { it.smiClasses.size > 1 }
    val delayMs = spuDelayUs / 1000L

    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.subtitles)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                preparedSubtitles.firstOrNull()?.let { prep ->
                    Text(
                        text = "${prep.displayName} (${prep.detectedCharset ?: "raw"})",
                        style = MaterialTheme.typography.bodySmall,
                        color = JJTheme.colors.textSecondary
                    )
                }

                if (tracks.isEmpty()) {
                    Text(stringResource(R.string.no_tracks))
                } else {
                    Column(modifier = Modifier.selectableGroup()) {
                        tracks.forEach { track ->
                            JJChoiceRow(selected = track.isSelected, label = track.name, onClick = { onSelectTrack(track.id) })
                        }
                    }
                }

                if (activeSmi != null) {
                    JJHorizontalDivider()
                    JJSectionHeader(stringResource(R.string.smi_language_label))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeSmi.smiClasses.forEach { cls ->
                            JJChip(
                                selected = cls == activeSmi.selectedSmiClass,
                                onClick = { onSelectSmiClass(cls) },
                                label = cls
                            )
                        }
                    }
                }

                JJHorizontalDivider()
                JJSectionHeader("${stringResource(R.string.subtitle_sync_label)}: ${if (delayMs > 0) "+$delayMs" else "$delayMs"}ms")
                PlayerDelayButtons(spuDelayUs, onAdjustDelayUs)

                JJSecondaryButton(
                    onClick = onOpenExternal,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.open_external_subtitle))
                }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun TrackPickerDialog(
    title: String,
    tracks: List<TrackInfo>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    JJAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (tracks.isEmpty()) {
                Text(stringResource(R.string.no_tracks))
            } else {
                Column(modifier = Modifier.selectableGroup()) {
                    tracks.forEach { track ->
                        JJChoiceRow(selected = track.isSelected, label = track.name, onClick = { onSelect(track.id) })
                    }
                }
            }
        },
        confirmButton = {
            JJPrimaryButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun VlcDialogOverlay(
    activeDialog: ActiveVlcDialog?,
    onSubmitLogin: (String, String, Boolean) -> Unit,
    onPostQuestionAction: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    when (activeDialog) {
        is ActiveVlcDialog.Login -> {
            var username by remember(activeDialog) { mutableStateOf(activeDialog.defaultUsername) }
            var password by remember(activeDialog) { mutableStateOf("") }
            var store by remember(activeDialog) { mutableStateOf(false) }

            JJAlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(activeDialog.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (activeDialog.text.isNotBlank()) {
                            Text(activeDialog.text, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text(stringResource(R.string.username)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = JJShapes.small,
                            colors = jjOutlinedTextFieldColors()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.password)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = JJShapes.small,
                            colors = jjOutlinedTextFieldColors()
                        )
                        if (activeDialog.askStore) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = store, onCheckedChange = { store = it })
                                Text(stringResource(R.string.remember_credentials))
                            }
                        }
                    }
                },
                confirmButton = {
                    JJPrimaryButton(onClick = { onSubmitLogin(username, password, store) }) {
                        Text(stringResource(R.string.confirm))
                    }
                },
                dismissButton = {
                    JJSecondaryButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        is ActiveVlcDialog.Question -> {
            JJAlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(activeDialog.title) },
                text = { Text(activeDialog.text) },
                confirmButton = {
                    activeDialog.action1Text?.let { label ->
                        JJPrimaryButton(onClick = { onPostQuestionAction(1) }) { Text(label) }
                    }
                    activeDialog.action2Text?.let { label ->
                        JJSecondaryButton(onClick = { onPostQuestionAction(2) }) { Text(label) }
                    }
                },
                dismissButton = {
                    JJSecondaryButton(onClick = onDismiss) {
                        Text(activeDialog.cancelText ?: stringResource(R.string.cancel))
                    }
                }
            )
        }

        is ActiveVlcDialog.Error -> {
            JJAlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(activeDialog.title) },
                text = { Text(activeDialog.text) },
                confirmButton = {
                    JJPrimaryButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
            )
        }

        null -> Unit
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
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long, PrecisionLevel, Boolean) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current.density
    val barController = remember { SeekBarPrecisionController() }
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnStart by rememberUpdatedState(onScrubStart)
    val latestOnMove by rememberUpdatedState(onScrubMove)
    val latestOnFinish by rememberUpdatedState(onScrubFinish)
    val latestOnCancel by rememberUpdatedState(onScrubCancel)

    val trackBgColor = Color.White.copy(alpha = if (canScrub || isSeeking) 0.30f else 0.16f)
    val fraction = if (durationMs > 0L) {
        (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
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
                latestOnStart(startTarget)
                down.consume()

                var finished = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!pointer.pressed) {
                            if (pointer.isConsumed) break
                            finished = true
                            val update = barController.onMove(pointer.position.x, pointer.position.y)
                            latestOnFinish(update.targetMs)
                            break
                        }
                        val update = barController.onMove(pointer.position.x, pointer.position.y)
                        latestOnMove(update.targetMs, update.precision, update.precisionChanged)
                        pointer.consume()
                    }
                } finally {
                    if (!finished) {
                        latestOnCancel()
                    }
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

private fun diagnosticNumber(value: Double?, unavailable: String): String =
    value?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: unavailable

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
