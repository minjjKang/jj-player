package dev.jj.player.player.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.OrientationEventListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerOrientationControllerTest {

    @Test
    fun autoRotateDisabledStartsLockedToUserOrientationAndIgnoresSensor() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = false)

        val initial = controller.initialUpdate()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, initial.requestedOrientation)
        assertTrue(initial.listenToSensor)
        assertNull(initial.feedback)

        // Device tilts must not trigger orientation changes when system auto-rotate is off.
        assertNull(controller.onSensorAngleChanged(90))
        assertNull(controller.onSensorAngleChanged(270))
        assertNull(controller.onSensorAngleChanged(0))
        assertNull(controller.onSensorAngleChanged(180))
    }

    @Test
    fun autoRotateDisabledDefaultsToLeftLandscapeOnToggle() {
        val anglesDefaultingLeft = listOf(
            OrientationEventListener.ORIENTATION_UNKNOWN,
            0,
            25,
            59,
            121,
            180,
            270,
            350
        )

        for (angle in anglesDefaultingLeft) {
            val controller = PlayerOrientationController(systemAutoRotateEnabled = false)
            controller.onSensorAngleChanged(angle)

            val firstToggle = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
            assertEquals(
                "angle=$angle should default to left landscape",
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                firstToggle.requestedOrientation
            )
            assertEquals(PlayerOrientationController.Feedback.LANDSCAPE, firstToggle.feedback)
            assertTrue(firstToggle.listenToSensor)

            // Tilting after manual rotation must not auto-release or rotate.
            assertNull(controller.onSensorAngleChanged(270))
            assertNull(controller.onSensorAngleChanged(90))
            assertNull(controller.onSensorAngleChanged(0))

            // Second toggle returns to initial locked user orientation.
            val secondToggle = controller.onToggleButton(Configuration.ORIENTATION_LANDSCAPE)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, secondToggle.requestedOrientation)
            assertEquals(PlayerOrientationController.Feedback.PORTRAIT, secondToggle.feedback)
            assertNull(controller.manualOrientationLock)
        }
    }

    @Test
    fun autoRotateDisabledRotatesRightOnlyWhenDeviceIsRotatedRight() {
        val rightAngles = listOf(60, 75, 90, 105, 120)

        for (angle in rightAngles) {
            val controller = PlayerOrientationController(systemAutoRotateEnabled = false)
            controller.onSensorAngleChanged(angle)

            val firstToggle = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
            assertEquals(
                "angle=$angle should rotate to reverse landscape (right)",
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
                firstToggle.requestedOrientation
            )
            assertEquals(PlayerOrientationController.Feedback.LANDSCAPE, firstToggle.feedback)

            // Still ignores device movement after manual rotation.
            assertNull(controller.onSensorAngleChanged(90))
            assertNull(controller.onSensorAngleChanged(0))

            // Second toggle returns to initial orientation.
            val secondToggle = controller.onToggleButton(Configuration.ORIENTATION_LANDSCAPE)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, secondToggle.requestedOrientation)
            assertEquals(PlayerOrientationController.Feedback.PORTRAIT, secondToggle.feedback)
        }
    }

    @Test
    fun autoRotateDisabledClearsStaleRightAngleWhenSensorStops() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = false)
        controller.onSensorAngleChanged(90)
        controller.onSensorStopped()

        val toggle = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, toggle.requestedOrientation)
    }

    @Test
    fun autoRotateDisabledFromInitialLandscapeTogglesPortraitAndReturnsToInitial() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = false)

        val firstToggle = controller.onToggleButton(Configuration.ORIENTATION_LANDSCAPE)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, firstToggle.requestedOrientation)
        assertEquals(PlayerOrientationController.Feedback.PORTRAIT, firstToggle.feedback)

        val secondToggle = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER, secondToggle.requestedOrientation)
        assertEquals(PlayerOrientationController.Feedback.LANDSCAPE, secondToggle.feedback)
    }

    @Test
    fun autoRotateEnabledKeepsExistingOneShotAndAutoReleaseAlgorithm() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = true)

        val initial = controller.initialUpdate()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR, initial.requestedOrientation)
        assertFalse(initial.listenToSensor)

        // Portrait -> manual sensor landscape.
        val lockLandscape = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, lockLandscape.requestedOrientation)
        assertTrue(lockLandscape.listenToSensor)
        assertEquals(PlayerOrientationController.Feedback.LANDSCAPE, lockLandscape.feedback)

        // Device still upright: stays locked.
        assertNull(controller.onSensorAngleChanged(0))
        // Ambiguous dead-zone angle: stays locked.
        assertNull(controller.onSensorAngleChanged(45))
        // Device rotated to landscape (matches lock): arms auto-release, stays locked.
        assertNull(controller.onSensorAngleChanged(90))
        assertTrue(controller.deviceMatchedManualLock)
        // Device rotated back to portrait: auto-releases to full sensor and stops sensor listener.
        val released = controller.onSensorAngleChanged(0)
        assertEquals(
            PlayerOrientationController.Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
                listenToSensor = false,
                feedback = null
            ),
            released
        )
        assertNull(controller.manualOrientationLock)
        assertFalse(controller.deviceMatchedManualLock)
    }

    @Test
    fun autoRotateEnabledSecondToggleReturnsToDeviceAutoImmediately() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = true)

        val lockPortrait = controller.onToggleButton(Configuration.ORIENTATION_LANDSCAPE)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, lockPortrait.requestedOrientation)
        assertEquals(PlayerOrientationController.Feedback.PORTRAIT, lockPortrait.feedback)

        val restoreAuto = controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR, restoreAuto.requestedOrientation)
        assertFalse(restoreAuto.listenToSensor)
        assertEquals(PlayerOrientationController.Feedback.DEVICE_AUTO, restoreAuto.feedback)
    }

    @Test
    fun systemAutoRotateSettingChangeResetsStateAndSwitchesMode() {
        val controller = PlayerOrientationController(systemAutoRotateEnabled = false)
        controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)

        // No-op when unchanged (preserves manual lock across onStop/onStart).
        assertNull(controller.onSystemAutoRotateChanged(false))
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, controller.manualOrientationLock)

        // Turning auto-rotate ON resets lock and switches to FULL_SENSOR.
        val enabledUpdate = controller.onSystemAutoRotateChanged(true)
        assertEquals(
            PlayerOrientationController.Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR,
                listenToSensor = false
            ),
            enabledUpdate
        )
        assertNull(controller.manualOrientationLock)

        // Turning auto-rotate OFF resets lock, switches to FULL_USER, and enables sensor tracking.
        controller.onToggleButton(Configuration.ORIENTATION_PORTRAIT)
        val disabledUpdate = controller.onSystemAutoRotateChanged(false)
        assertEquals(
            PlayerOrientationController.Update(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
                listenToSensor = true
            ),
            disabledUpdate
        )
        assertNull(controller.manualOrientationLock)
    }
}
