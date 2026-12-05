package dev.jj.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import kotlin.concurrent.thread
import dev.jj.player.data.SettingsRepository
import dev.jj.player.diagnostics.CrashLogger

/**
 * Application entry point for JJ Player.
 */
class JJApp : Application() {

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        thread(name = "Playback codec discovery") {
            for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.AUDIO_AAC, MimeTypes.VIDEO_H265)) {
                MediaCodecUtil.warmDecoderInfoCache(mime, false, false)
            }
        }
        CrashLogger.install(this)
        // SharedPreferences starts reading its file while the activity creates the window.
        SettingsRepository.getInstance(this)
    }
}
