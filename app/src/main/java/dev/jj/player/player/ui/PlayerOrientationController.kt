package dev.jj.player.player.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener

internal class PlayerOrientationController(
    systemAutoRotateEnabled: Boolean
) {
    enum class Feedback {
        DEVICE_AUTO,
        PORTRAIT,
        LANDSCAPE
    }

    data class Update(
        val requestedOrientation: Int,
        val listenToSensor: Boolean,
        val feedback: Feedback? = null
    )

    var systemAutoRotateEnabled: Boolean = systemAutoRotateEnabled
        private set

    var manualOrientationLock: Int? = null
        private set

    var deviceMatchedManualLock: Boolean = false
        private set

    var lastSensorAngle: Int = OrientationEventListener.ORIENTATION_UNKNOWN
        private set

    fun initialUpdate(): Update = Update(
        requestedOrientation = defaultRequestedOrientation(),
        listenToSensor = shouldListenToSensor()
    )

    fun onSystemAutoRotateChanged(enabled: Boolean): Update? {
        if (systemAutoRotateEnabled == enabled) return null
        systemAutoRotateEnabled = enabled
        manualOrientationLock = null
        deviceMatchedManualLock = false
        return Update(
            requestedOrientation = defaultRequestedOrientation(),
            listenToSensor = shouldListenToSensor()
        )
    }

    fun shouldListenToSensor(): Boolean =
        !systemAutoRotateEnabled || manualOrientationLock != null

    fun onSensorStopped() {
        lastSensorAngle = OrientationEventListener.ORIENTATION_UNKNOWN
    }

    fun onToggleButton(currentOrientation: Int): Update {
        return if (systemAutoRotateEnabled) {
            toggleWithAutoRotateEnabled(currentOrientation)
        } else {
            toggleWithAutoRotateDisabled(currentOrientation)
        }
    }

    fun onSensorAngleChanged(angle: Int): Update? {
        lastSensorAngle = angle
        if (!systemAutoRotateEnabled) return null
        if (angle == OrientationEventListener.ORIENTATION_UNKNOWN) return null
        val sensorOri = classifySensorOrientation(angle) ?: return null
        val locked = manualOrientationLock ?: return null
        if (sensorOri == locked) {
            deviceMatchedManualLock = true
            return null
        }
        if (!deviceMatchedManualLock) return null
        manualOrientationLock = null
        deviceMatchedManualLock = false
        return Update(
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
            listenToSensor = false
        )
    }

    private fun toggleWithAutoRotateDisabled(currentOrientation: Int): Update {
        val previousLock = manualOrientationLock
        if (previousLock != null) {
            manualOrientationLock = null
            deviceMatchedManualLock = false
            val feedback = if (previousLock == Configuration.ORIENTATION_LANDSCAPE) {
                Feedback.PORTRAIT
            } else {
                Feedback.LANDSCAPE
            }
            return Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
                listenToSensor = true,
                feedback = feedback
            )
        }
        deviceMatchedManualLock = false
        return if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            manualOrientationLock = Configuration.ORIENTATION_PORTRAIT
            Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                listenToSensor = true,
                feedback = Feedback.PORTRAIT
            )
        } else {
            manualOrientationLock = Configuration.ORIENTATION_LANDSCAPE
            val targetOrientation = if (isDeviceRotatedRight(lastSensorAngle)) {
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            Update(
                requestedOrientation = targetOrientation,
                listenToSensor = true,
                feedback = Feedback.LANDSCAPE
            )
        }
    }

    private fun toggleWithAutoRotateEnabled(currentOrientation: Int): Update {
        if (manualOrientationLock != null) {
            manualOrientationLock = null
            deviceMatchedManualLock = false
            return Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
                listenToSensor = false,
                feedback = Feedback.DEVICE_AUTO
            )
        }
        deviceMatchedManualLock = false
        return if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            manualOrientationLock = Configuration.ORIENTATION_PORTRAIT
            Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
                listenToSensor = true,
                feedback = Feedback.PORTRAIT
            )
        } else {
            manualOrientationLock = Configuration.ORIENTATION_LANDSCAPE
            Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                listenToSensor = true,
                feedback = Feedback.LANDSCAPE
            )
        }
    }

    private fun defaultRequestedOrientation(): Int = if (systemAutoRotateEnabled) {
        ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    } else {
        ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }

    companion object {
        internal fun isDeviceRotatedRight(angle: Int): Boolean = angle in 60..120

        internal fun classifySensorOrientation(angle: Int): Int? = when {
            angle >= 335 || angle <= 25 || angle in 155..205 -> Configuration.ORIENTATION_PORTRAIT
            angle in 65..115 || angle in 245..295 -> Configuration.ORIENTATION_LANDSCAPE
            else -> null
        }
    }
}
