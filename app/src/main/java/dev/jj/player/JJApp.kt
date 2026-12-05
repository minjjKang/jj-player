package dev.jj.player

import android.app.Application
import dev.jj.player.data.SettingsRepository
import dev.jj.player.diagnostics.CrashLogger

/**
 * Application entry point for JJ Player.
 */
class JJApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        // SharedPreferences starts reading its file while the activity creates the window.
        SettingsRepository.getInstance(this)
    }
}
