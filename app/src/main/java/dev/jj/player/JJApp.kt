package dev.jj.player

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.emoji2.text.EmojiCompatInitializer
import androidx.profileinstaller.ProfileInstallerInitializer
import androidx.startup.AppInitializer
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import kotlin.concurrent.thread
import dev.jj.player.data.SettingsRepository
import dev.jj.player.diagnostics.CrashLogger
import dev.jj.player.player.engine.ExoPlayerEngine

/**
 * Application entry point for JJ Player.
 */
class JJApp : Application() {

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        ExoPlayerEngine.warmPlayer(this)
        thread(name = "Playback codec discovery") {
            for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC)) {
                MediaCodecUtil.warmDecoderInfoCache(mime, false, false)
            }
        }
        CrashLogger.install(this)
        // SharedPreferences starts reading its file while the activity creates the window.
        SettingsRepository.getInstance(this)
        Handler(Looper.getMainLooper()).postDelayed({
            val startup = AppInitializer.getInstance(this)
            startup.initializeComponent(EmojiCompatInitializer::class.java)
            startup.initializeComponent(ProfileInstallerInitializer::class.java)
        }, 2_000)
    }
}
