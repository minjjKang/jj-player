package dev.jj.player.player.gesture

import android.media.AudioManager
import kotlin.math.roundToInt

class VolumeController internal constructor(
    private val getMaxStep: () -> Int,
    private val getStep: () -> Int,
    private val setStep: (Int) -> Unit,
    private val setSoftwareVolume: (Int) -> Unit,
    private val getSoftwareVolume: () -> Int
) {
    constructor(
        audioManager: AudioManager,
        setSoftwareVolume: (Int) -> Unit,
        getSoftwareVolume: () -> Int
    ) : this(
        { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) },
        { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) },
        { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) },
        setSoftwareVolume,
        getSoftwareVolume
    )

    private var maxSteps = 1
    private var currentStep = 0
    private var swPct = 100

    // Refresh on every drag so hardware keys and audio route changes are picked up.
    fun beginGesture(): Float {
        maxSteps = getMaxStep().coerceAtLeast(1)
        currentStep = getStep().coerceIn(0, maxSteps)
        swPct = getSoftwareVolume().coerceIn(0, 200)
        return if (currentStep >= maxSteps && swPct > 100) {
            (swPct / 100f).coerceIn(1f, 2f)
        } else {
            currentStep.toFloat() / maxSteps.toFloat()
        }
    }

    fun applyLevel(level: Float) {
        val clamped = level.coerceIn(0f, 2f)
        val targetStep = (clamped.coerceAtMost(1f) * maxSteps).roundToInt()
        val boostPct = (100f + (clamped - 1f) * 100f).roundToInt().coerceIn(100, 200)
        if (targetStep != currentStep) {
            setStep(targetStep)
            currentStep = targetStep
        }
        if (boostPct != swPct) {
            setSoftwareVolume(boostPct)
            swPct = boostPct
        }
    }
}
