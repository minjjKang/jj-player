package dev.jj.player.player.gesture

import android.app.Activity
import android.provider.Settings

class BrightnessController(private val activity: Activity) {

    fun currentLevel(): Float {
        val current = activity.window.attributes.screenBrightness
        if (current >= 0f) return current.coerceIn(0f, 1f)
        val sys = runCatching {
            Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return (sys / 255f).coerceIn(0.05f, 1f)
    }

    fun applyLevel(level: Float) {
        val lp = activity.window.attributes
        val target = if (level < 0f) -1f else level.coerceIn(0.01f, 1f)
        if (lp.screenBrightness == target) return
        lp.screenBrightness = target
        activity.window.attributes = lp
    }
}
