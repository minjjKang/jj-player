package dev.jj.player

import android.app.Application
import dev.jj.player.diagnostics.CrashLogger

/**
 * Application entry point for JJ Player.
 */
class JJApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
