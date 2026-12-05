package dev.jj.player.player.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.jj.player.BuildConfig
import dev.jj.player.data.SettingsRepository
import dev.jj.player.player.engine.ExoPlayerEngine
import dev.jj.player.player.engine.PlayerEngine
import dev.jj.player.player.engine.PlayerState
import dev.jj.player.player.engine.VlcEngineConfig
import dev.jj.player.player.engine.VlcPlayerEngine
import dev.jj.player.player.ui.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

class PlaybackService : Service(), AudioManager.OnAudioFocusChangeListener {

    inner class LocalBinder : Binder() {
        fun getEngine(): PlayerEngine = engine

        fun engineForNextMedia(config: VlcEngineConfig, supportsExperiment: Boolean): PlayerEngine {
            val useExo = BuildConfig.EXOPLAYER_EXPERIMENT && supportsExperiment
            if (config != currentConfig || (engine is ExoPlayerEngine) != useExo) {
                recreateEngine(config, useExo)
            }
            return engine
        }
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var engine: PlayerEngine
    private lateinit var currentConfig: VlcEngineConfig
    private var observerJob: Job? = null

    private lateinit var audioManager: AudioManager
    private lateinit var focusRequest: AudioFocusRequest
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSession

    private var hasAudioFocus = false
    private var pausedByAudioFocus = false
    private var noisyReceiverRegistered = false
    private var isForegroundActive = false
    private var lastNotificationPlaying: Boolean? = null
    private var lastNotificationTitle: String? = null
    private var lastMediaSessionState: Int? = null
    private var lastMediaSessionRate: Float? = null
    private var lastMediaSessionUpdatedAtMs = 0L
    private var lastMetadataTitle: String? = null
    private var lastMetadataDurationMs = -1L

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                engine.pause()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val keystorePath = File(getDir("keystore", Context.MODE_PRIVATE), "file").absolutePath
        val initialSettings = runBlocking { SettingsRepository.getInstance(this@PlaybackService).current() }
        currentConfig = initialSettings.toVlcEngineConfig(keystorePath, filesDir)
        engine = createEngine(currentConfig, BuildConfig.EXOPLAYER_EXPERIMENT)

        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()

        mediaSession = MediaSession(this, "JJPlayerSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = engine.play()
                override fun onPause() = engine.pause()
                override fun onStop() {
                    engine.stop()
                    stopForegroundNotification()
                }
                override fun onSeekTo(pos: Long) = engine.seekTo(pos, fast = false)
                override fun onFastForward() = engine.seekBy(10_000L)
                override fun onRewind() = engine.seekBy(-10_000L)
            })
            isActive = true
        }

        audioManager = getSystemService(AudioManager::class.java)
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(this)
            .build()

        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiverRegistered = true

        attachPlaybackObserver()
    }

    private fun createEngine(config: VlcEngineConfig, useExo: Boolean): PlayerEngine =
        if (useExo) ExoPlayerEngine(this, config) else VlcPlayerEngine(this, config)

    private fun recreateEngine(newConfig: VlcEngineConfig, useExo: Boolean) {
        observerJob?.cancel()
        engine.release()
        currentConfig = newConfig
        engine = createEngine(newConfig, useExo)
        attachPlaybackObserver()
    }

    private fun attachPlaybackObserver() {
        observerJob = serviceScope.launch {
            var prevPlaying = false
            engine.state.collect { state ->
                if (state.isPlaying != prevPlaying) {
                    prevPlaying = state.isPlaying
                    if (state.isPlaying) {
                        requestFocus()
                    } else if (!pausedByAudioFocus) {
                        abandonFocus()
                    }
                }
                updateMediaSession(state)
                if (state.uri != null && (state.isPlaying || isForegroundActive)) {
                    val stateChanged = lastNotificationPlaying != state.isPlaying || lastNotificationTitle != state.title
                    if (stateChanged) {
                        lastNotificationPlaying = state.isPlaying
                        lastNotificationTitle = state.title
                        updateNotification(state)
                    }
                } else if (state.uri == null && isForegroundActive) {
                    stopForegroundNotification()
                }
            }
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "미디어 재생",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun updateMediaSession(state: PlayerState) {
        val pbState = when {
            state.uri == null -> PlaybackState.STATE_NONE
            state.isPlaying -> PlaybackState.STATE_PLAYING
            state.ended -> PlaybackState.STATE_STOPPED
            else -> PlaybackState.STATE_PAUSED
        }
        val now = SystemClock.elapsedRealtime()
        val shouldUpdatePlaybackState = lastMediaSessionState != pbState ||
            lastMediaSessionRate != state.playbackRate ||
            now - lastMediaSessionUpdatedAtMs >= 2_000L
        if (shouldUpdatePlaybackState) {
            lastMediaSessionState = pbState
            lastMediaSessionRate = state.playbackRate
            lastMediaSessionUpdatedAtMs = now
            mediaSession.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(
                        PlaybackState.ACTION_PLAY or
                            PlaybackState.ACTION_PAUSE or
                            PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_STOP or
                            PlaybackState.ACTION_SEEK_TO or
                            PlaybackState.ACTION_FAST_FORWARD or
                            PlaybackState.ACTION_REWIND
                    )
                    .setState(pbState, state.positionMs, state.playbackRate)
                    .build()
            )
        }
        if (state.title.isNotBlank() &&
            (state.title != lastMetadataTitle || state.durationMs != lastMetadataDurationMs)
        ) {
            lastMetadataTitle = state.title
            lastMetadataDurationMs = state.durationMs
            mediaSession.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, state.title)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
                    .build()
            )
        }
    }

    private fun updateNotification(state: PlayerState) {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseIcon = if (state.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = if (state.isPlaying) "일시정지" else "재생"

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.title.ifBlank { "JJ Player" })
            .setContentText(if (state.isPlaying) "재생 중" else "일시정지됨")
            .setContentIntent(contentIntent)
            .setOngoing(state.isPlaying)
            .addAction(notificationAction(android.R.drawable.ic_media_rew, "-10초", ACTION_REWIND, 1))
            .addAction(notificationAction(playPauseIcon, playPauseLabel, ACTION_PLAY_PAUSE, 2))
            .addAction(notificationAction(android.R.drawable.ic_media_ff, "+10초", ACTION_FORWARD, 3))
            .addAction(notificationAction(android.R.drawable.ic_menu_close_clear_cancel, "닫기", ACTION_STOP, 4))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        if (!isForegroundActive && state.isPlaying) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isForegroundActive = true
            }
        } else if (isForegroundActive) {
            notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun notificationAction(iconRes: Int, label: String, action: String, reqCode: Int): Notification.Action {
        return Notification.Action.Builder(
            Icon.createWithResource(this, iconRes),
            label,
            actionPendingIntent(action, reqCode)
        ).build()
    }

    private fun actionPendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopForegroundNotification() {
        if (isForegroundActive) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForegroundActive = false
        }
        lastNotificationPlaying = null
        lastNotificationTitle = null
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> engine.togglePlayPause()
            ACTION_REWIND -> engine.seekBy(-10_000L)
            ACTION_FORWARD -> engine.seekBy(10_000L)
            ACTION_STOP -> {
                engine.stop()
                stopForegroundNotification()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
        abandonFocus()
        stopForegroundNotification()
        mediaSession.release()
        engine.release()
        super.onDestroy()
    }

    private fun requestFocus() {
        if (hasAudioFocus) return
        val res = audioManager.requestAudioFocus(focusRequest)
        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
    }

    private fun abandonFocus() {
        if (!hasAudioFocus) return
        audioManager.abandonAudioFocusRequest(focusRequest)
        hasAudioFocus = false
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByAudioFocus = false
                hasAudioFocus = false
                engine.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (engine.state.value.isPlaying) {
                    pausedByAudioFocus = true
                    engine.pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                if (pausedByAudioFocus) {
                    pausedByAudioFocus = false
                    engine.play()
                }
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_PLAY_PAUSE = "dev.jj.player.action.PLAY_PAUSE"
        private const val ACTION_REWIND = "dev.jj.player.action.REWIND"
        private const val ACTION_FORWARD = "dev.jj.player.action.FORWARD"
        private const val ACTION_STOP = "dev.jj.player.action.STOP"
    }
}
