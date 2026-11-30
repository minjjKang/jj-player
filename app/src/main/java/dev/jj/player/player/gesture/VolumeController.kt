package dev.jj.player.player.gesture

import android.media.AudioManager
import kotlin.math.roundToInt

class VolumeController(
    private val audioManager: AudioManager,
    private val setSoftwareVolume: (Int) -> Unit,
    private val getSoftwareVolume: () -> Int
) {

    fun currentLevel(): Float {
        val maxSteps = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxSteps)
        val swPct = getSoftwareVolume().coerceIn(0, 200)
        return if (currentStep >= maxSteps && swPct > 100) {
            (swPct / 100f).coerceIn(1f, 2f)
        } else {
            currentStep.toFloat() / maxSteps.toFloat()
        }
    }

    fun applyLevel(level: Float) {
        val clamped = level.coerceIn(0f, 2f)
        val maxSteps = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        if (clamped <= 1f) {
            val targetStep = (clamped * maxSteps).roundToInt().coerceIn(0, maxSteps)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
            setSoftwareVolume(100)
        } else {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxSteps, 0)
            val boostPct = (100f + (clamped - 1f) * 100f).roundToInt().coerceIn(100, 200)
            setSoftwareVolume(boostPct)
        }
    }
}
