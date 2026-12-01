package dev.jj.player.player.gesture

import kotlin.math.abs
import kotlin.math.hypot

class GestureController(
    private var config: GestureConfig = GestureConfig(),
    private val callback: GestureCallback
) {

    fun updateConfig(newConfig: GestureConfig) {
        config = newConfig
    }

    enum class State {
        IDLE,
        PENDING,
        SEEKING,
        BRIGHTNESS,
        VOLUME,
        LONG_PRESS_SPEED,
        PINCH,
        TAP_CANDIDATE,
        DOUBLE_TAP_CHAIN
    }

    var state: State = State.IDLE
        private set

    var isLocked: Boolean = false
        set(value) {
            field = value
            if (value) {
                onCancel()
            }
        }

    private var viewWidth = 1f
    private var viewHeight = 1f
    private var density = 1f

    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var isSecondTapCandidate = false

    private var anchorTimeMs = 0L
    private var anchorX = 0f
    private var startSeekTimeMs = 0L
    private var seekDurationMs = 0L
    private var currentSeekTargetMs = 0L
    private var currentPrecision = PrecisionLevel.NORMAL
    private var hitBoundary = false
    private var toggledOverlayOnFirstTap = false

    private var verticalStartValue = 0f
    private var savedRateBeforeLongPress = 1f

    private var currentZoom = 1f
    private var currentPanX = 0f
    private var currentPanY = 0f
    private var wasZoomSnapped = true

    private var lastDoubleTapZone: DoubleTapZone? = null
    private var accumulatedDoubleTapMs = 0L

    fun updateViewport(widthPx: Float, heightPx: Float, density: Float) {
        this.viewWidth = widthPx.coerceAtLeast(1f)
        this.viewHeight = heightPx.coerceAtLeast(1f)
        this.density = density.coerceAtLeast(0.5f)
    }

    fun onDown(x: Float, y: Float, snapshot: PlaybackSnapshot) {
        if (!isInAllowedBounds(x, y)) {
            if (isLocked) {
                callback.onLockedTap()
            }
            return
        }
        if (isLocked) {
            callback.onLockedTap()
            return
        }

        val continuingDoubleTap = state == State.TAP_CANDIDATE
        val continuingChain = state == State.DOUBLE_TAP_CHAIN
        isSecondTapCandidate = continuingDoubleTap || continuingChain

        downX = x
        downY = y
        lastY = y
        seekDurationMs = snapshot.durationMs
        startSeekTimeMs = snapshot.positionMs
        savedRateBeforeLongPress = snapshot.playbackRate
        currentZoom = snapshot.zoomScale
        currentPanX = snapshot.panX
        currentPanY = snapshot.panY
        state = State.PENDING
    }

    fun onMove(x: Float, y: Float, snapshot: PlaybackSnapshot) {
        if (isLocked) return

        when (state) {
            State.PENDING -> {
                val dx = x - downX
                val dy = y - downY
                val dist = hypot(dx, dy)
                val slopPx = config.touchSlopDp * density
                if (dist < slopPx) return

                isSecondTapCandidate = false
                val absDx = abs(dx)
                val absDy = abs(dy)

                if (absDx >= absDy * config.directionBias && config.enableSwipeSeek && snapshot.durationMs > 0L) {
                    state = State.SEEKING
                    anchorTimeMs = snapshot.positionMs
                    startSeekTimeMs = snapshot.positionMs
                    anchorX = downX
                    seekDurationMs = snapshot.durationMs
                    currentPrecision = PrecisionLevel.NORMAL
                    hitBoundary = false
                    callback.onSeekStart()
                    updateSeek(x)
                } else if (absDy >= absDx * config.directionBias) {
                    val ratioX = downX / viewWidth
                    when {
                        ratioX <= config.leftZoneEndRatio && config.enableBrightness -> {
                            state = State.BRIGHTNESS
                            verticalStartValue = if (snapshot.brightnessLevel < 0f) 0.5f else snapshot.brightnessLevel
                            updateBrightness(y)
                        }
                        ratioX >= config.rightZoneStartRatio && config.enableVolume -> {
                            state = State.VOLUME
                            verticalStartValue = snapshot.volumeLevel
                            updateVolume(y)
                        }
                        else -> {
                            // Center neutral zone: do not hijack vertical drag
                            state = State.IDLE
                        }
                    }
                }
            }

            State.SEEKING -> updateSeek(x)
            State.BRIGHTNESS -> updateBrightness(y)
            State.VOLUME -> updateVolume(y)
            else -> Unit
        }
        lastY = y
    }

    fun onUp(x: Float, y: Float) {
        if (isLocked) return

        when (state) {
            State.PENDING -> {
                if (isSecondTapCandidate && config.enableDoubleTap) {
                    handleDoubleTapUp(x)
                } else {
                    lastDoubleTapZone = null
                    accumulatedDoubleTapMs = 0L
                    callback.onToggleOverlay()
                    if (config.enableDoubleTap) {
                        toggledOverlayOnFirstTap = true
                        state = State.TAP_CANDIDATE
                    } else {
                        toggledOverlayOnFirstTap = false
                        state = State.IDLE
                    }
                }
            }

            State.SEEKING -> {
                callback.onSeekCommit(currentSeekTargetMs)
                resetToIdle()
            }

            State.BRIGHTNESS, State.VOLUME -> {
                resetToIdle()
            }

            State.LONG_PRESS_SPEED -> {
                callback.onRateOverrideEnd(savedRateBeforeLongPress)
                resetToIdle()
            }

            State.PINCH -> {
                resetToIdle()
            }

            else -> Unit
        }
    }

    fun onCancel() {
        when (state) {
            State.SEEKING -> callback.onSeekCommit(startSeekTimeMs, allowKeyframe = false)
            State.LONG_PRESS_SPEED -> callback.onRateOverrideEnd(savedRateBeforeLongPress)
            else -> Unit
        }
        resetToIdle()
    }

    fun onPointerAdded(snapshot: PlaybackSnapshot) {
        if (isLocked || !config.enablePinchZoom) return
        if (state == State.PENDING || state == State.TAP_CANDIDATE) {
            isSecondTapCandidate = false
            toggledOverlayOnFirstTap = false
            currentZoom = snapshot.zoomScale
            currentPanX = snapshot.panX
            currentPanY = snapshot.panY
            wasZoomSnapped = abs(currentZoom - 1.0f) < 0.04f
            state = State.PINCH
            callback.onHudChanged(GestureHudState.Zoom(currentZoom))
        }
    }

    fun onPinchMove(panDeltaX: Float, panDeltaY: Float, zoomFactor: Float) {
        if (isLocked || state != State.PINCH) return
        val rawZoom = (currentZoom * zoomFactor).coerceIn(config.minZoom, config.maxZoom)
        val snapped = abs(rawZoom - 1.0f) < 0.04f
        val finalZoom = if (snapped) 1.0f else rawZoom

        if (snapped && !wasZoomSnapped) {
            triggerHaptic(HapticCue.STEP)
        }
        wasZoomSnapped = snapped
        currentZoom = finalZoom

        if (finalZoom <= 1.01f) {
            currentPanX = 0f
            currentPanY = 0f
        } else {
            val maxPanX = (viewWidth * (finalZoom - 1f)) * 0.5f
            val maxPanY = (viewHeight * (finalZoom - 1f)) * 0.5f
            currentPanX = (currentPanX + panDeltaX).coerceIn(-maxPanX, maxPanX)
            currentPanY = (currentPanY + panDeltaY).coerceIn(-maxPanY, maxPanY)
        }

        callback.onZoomPanChanged(currentZoom, currentPanX, currentPanY)
        callback.onHudChanged(GestureHudState.Zoom(currentZoom))
    }

    fun onSingleTapTimeout() {
        if (state == State.TAP_CANDIDATE) {
            state = State.IDLE
            toggledOverlayOnFirstTap = false
        }
    }

    fun onDoubleTapChainTimeout() {
        if (state == State.DOUBLE_TAP_CHAIN) {
            lastDoubleTapZone = null
            accumulatedDoubleTapMs = 0L
            state = State.IDLE
            callback.onHudChanged(null)
        }
    }

    fun onLongPressTimeout() {
        if (isLocked || !config.enableLongPressSpeed) return
        if (state == State.PENDING && !isSecondTapCandidate) {
            state = State.LONG_PRESS_SPEED
            callback.onRateOverrideStart(config.longPressSpeed)
            callback.onHudChanged(GestureHudState.LongPressSpeed(config.longPressSpeed))
            triggerHaptic(HapticCue.STEP)
        }
    }

    private fun handleDoubleTapUp(x: Float) {
        if (toggledOverlayOnFirstTap) {
            toggledOverlayOnFirstTap = false
            callback.onRevertOverlayToggle()
        }
        val ratioX = x / viewWidth
        val zone = when {
            ratioX < config.doubleTapLeftRatio -> DoubleTapZone.LEFT
            ratioX > config.doubleTapRightRatio -> DoubleTapZone.RIGHT
            else -> DoubleTapZone.CENTER
        }

        if (zone == DoubleTapZone.CENTER) {
            lastDoubleTapZone = null
            accumulatedDoubleTapMs = 0L
            state = State.IDLE
            callback.onHudChanged(null)
            callback.onTogglePlayPause()
            return
        }

        val delta = if (zone == DoubleTapZone.LEFT) -config.doubleTapSeekMs else config.doubleTapSeekMs
        accumulatedDoubleTapMs = if (lastDoubleTapZone == zone) {
            accumulatedDoubleTapMs + delta
        } else {
            delta
        }
        lastDoubleTapZone = zone
        state = State.DOUBLE_TAP_CHAIN
        callback.onDoubleTapSeek(delta)
        callback.onHudChanged(GestureHudState.DoubleTapSeek(zone, accumulatedDoubleTapMs))
        triggerHaptic(HapticCue.STEP)
    }

    private fun updateSeek(x: Float) {
        val fraction = (x - anchorX) / viewWidth
        val durationBasedRangeMs = (seekDurationMs / 4).coerceAtLeast(1L)
        val fullWidthSeekMs = minOf(durationBasedRangeMs, config.seekRangeMs)
        val deltaFromAnchor = (fraction * fullWidthSeekMs).toLong()
        val rawTarget = anchorTimeMs + deltaFromAnchor
        val clamped = rawTarget.coerceIn(0L, seekDurationMs.coerceAtLeast(0L))

        val atBoundary = (rawTarget <= 0L || rawTarget >= seekDurationMs) && seekDurationMs > 0L
        if (atBoundary && !hitBoundary) {
            triggerHaptic(HapticCue.BOUNDARY)
        }
        hitBoundary = atBoundary
        currentSeekTargetMs = clamped

        callback.onSeekPreview(clamped, PrecisionLevel.NORMAL)
        callback.onHudChanged(
            GestureHudState.Seek(
                targetMs = clamped,
                deltaMs = clamped - startSeekTimeMs,
                durationMs = seekDurationMs,
                precision = PrecisionLevel.NORMAL
            )
        )
    }

    private fun updateBrightness(y: Float) {
        val rangePx = (viewHeight * config.verticalFullRangeRatio).coerceAtLeast(1f)
        val delta = (downY - y) / rangePx
        val raw = verticalStartValue + delta
        val next = if (raw < -0.04f) -1f else raw.coerceIn(0f, 1f)
        callback.onBrightnessChanged(next)
        callback.onHudChanged(GestureHudState.Brightness(next))
    }

    private fun updateVolume(y: Float) {
        val rangePx = (viewHeight * config.verticalFullRangeRatio).coerceAtLeast(1f)
        val delta = (downY - y) / rangePx
        val maxVol = if (config.enableVolumeBoost) config.maxBoostLevel else 1.0f
        val next = (verticalStartValue + delta).coerceIn(0f, maxVol)
        callback.onVolumeChanged(next)
        callback.onHudChanged(GestureHudState.Volume(next))
    }

    private fun isInAllowedBounds(x: Float, y: Float): Boolean {
        val topPx = config.topDeadZoneDp * density
        val bottomPx = config.bottomDeadZoneDp * density
        val edgePx = config.edgeDeadZoneDp * density
        return x in edgePx..(viewWidth - edgePx) && y in topPx..(viewHeight - bottomPx)
    }

    private fun triggerHaptic(cue: HapticCue) {
        if (config.enableHaptics) {
            callback.onHaptic(cue)
        }
    }

    private fun resetToIdle() {
        isSecondTapCandidate = false
        toggledOverlayOnFirstTap = false
        state = State.IDLE
        callback.onHudChanged(null)
    }
}
