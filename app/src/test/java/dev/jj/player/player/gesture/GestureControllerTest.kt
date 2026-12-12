package dev.jj.player.player.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GestureControllerTest {

    private class RecordingCallback(val resolvePreview: (Long) -> Long = { it }) : GestureCallback {
        var toggleOverlayCount = 0
        var revertOverlayToggleCount = 0
        var togglePlayPauseCount = 0
        var lockedTapCount = 0
        var seekStartCount = 0
        var verticalGestureStartCount = 0
        var brightness = 0.5f
        var volume = 0.5f
        var brightnessReads = 0
        var volumeReads = 0
        var lastPreviewMs = -1L
        var lastPreviewPrecision: PrecisionLevel? = null
        var lastCommitMs = -1L
        var lastCancelMs = -1L
        val doubleTapTargets = mutableListOf<Long>()
        var lastBrightness = Float.NaN
        var lastVolume = Float.NaN
        var rateOverrideStarted: Float? = null
        var rateOverrideRestored: Float? = null
        var zoomScale = 1f
        var panX = 0f
        var panY = 0f
        var lastHud: GestureHudState? = null
        val haptics = mutableListOf<HapticCue>()

        override fun onToggleOverlay() { toggleOverlayCount++ }
        override fun onRevertOverlayToggle() { revertOverlayToggleCount++ }
        override fun onTogglePlayPause() { togglePlayPauseCount++ }
        override fun onLockedTap() { lockedTapCount++ }
        override fun onSeekStart() { seekStartCount++ }
        override fun onSeekPreview(targetMs: Long, precision: PrecisionLevel): Long {
            lastPreviewMs = targetMs
            lastPreviewPrecision = precision
            return resolvePreview(targetMs)
        }
        override fun onSeekCommit(targetMs: Long) {
            lastCommitMs = targetMs
        }
        override fun onSeekCancel(startPositionMs: Long) {
            lastCancelMs = startPositionMs
        }
        override fun onDoubleTapSeek(targetMs: Long): Long = targetMs.also { doubleTapTargets += it }
        override fun onVerticalGestureStart() { verticalGestureStartCount++ }
        override fun currentBrightnessLevel(): Float = brightness.also { brightnessReads++ }
        override fun beginVolumeGesture(): Float = volume.also { volumeReads++ }
        override fun onBrightnessChanged(level: Float) { lastBrightness = level }
        override fun onVolumeChanged(level: Float) { lastVolume = level }
        override fun onRateOverrideStart(rate: Float) { rateOverrideStarted = rate }
        override fun onRateOverrideEnd(restoreRate: Float) { rateOverrideRestored = restoreRate }
        override fun onZoomPanChanged(scale: Float, panX: Float, panY: Float) {
            zoomScale = scale
            this.panX = panX
            this.panY = panY
        }
        override fun onHudChanged(hud: GestureHudState?) { lastHud = hud }
        override fun onHaptic(cue: HapticCue) { haptics += cue }
    }

    private fun defaultSnapshot(
        posMs: Long = 300_000L,
        durationMs: Long = 1_000_000L
    ) = PlaybackSnapshot(
        positionMs = posMs,
        durationMs = durationMs,
        playbackRate = 1.0f,
        zoomScale = 1.0f,
        panX = 0f,
        panY = 0f,
    )

    private fun createController(
        cb: RecordingCallback,
        config: GestureConfig = GestureConfig()
    ): GestureController {
        return GestureController(config, cb).apply {
            updateViewport(widthPx = 1000f, heightPx = 500f, density = 1f)
        }
    }

    @Test
    fun `rapid double taps seek immediately in exact ten second steps`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val targets = listOf(310_000L, 320_000L, 330_000L)
        ctrl.onDown(900f, 200f, defaultSnapshot())
        ctrl.onUp(900f, 200f)
        for ((index, target) in targets.withIndex()) {
            ctrl.onDown(900f, 200f, defaultSnapshot())
            ctrl.onUp(900f, 200f)
            assertEquals(index + 1, cb.doubleTapTargets.size)
            assertEquals(target, cb.doubleTapTargets.last())
        }

        ctrl.onDoubleTapChainTimeout()
        assertEquals(targets, cb.doubleTapTargets)
        assertNull(cb.lastHud)
        assertEquals(GestureController.State.IDLE, ctrl.state)
    }

    @Test
    fun `reversing a chain starts from the clamped position of the last jump`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot(posMs = 80_000L, durationMs = 95_000L)
        for (x in listOf(900f, 900f, 900f, 900f, 100f, 100f, 900f)) {
            ctrl.onDown(x, 200f, snap)
            ctrl.onUp(x, 200f)
        }
        assertEquals(listOf(90_000L, 95_000L, 95_000L, 85_000L, 75_000L, 85_000L), cb.doubleTapTargets)
        assertEquals(GestureHudState.DoubleTapSeek(DoubleTapZone.RIGHT, 10_000L), cb.lastHud)
    }

    @Test
    fun `horizontal swipe seek stays at NORMAL precision regardless of vertical drift`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot(posMs = 300_000L)

        ctrl.onDown(200f, 200f, snap)
        ctrl.onMove(450f, 200f, snap)
        assertEquals(550_000L, cb.lastPreviewMs)
        assertEquals(PrecisionLevel.NORMAL, cb.lastPreviewPrecision)

        // Vertical drift up or down on screen keeps NORMAL (precision moved to SeekBar)
        ctrl.onMove(650f, 80f, snap)
        assertEquals(750_000L, cb.lastPreviewMs)
        assertEquals(PrecisionLevel.NORMAL, cb.lastPreviewPrecision)

        ctrl.onUp(650f, 80f)
        assertEquals(750_000L, cb.lastCommitMs)
        assertNull(cb.lastHud)
    }

    @Test
    fun `cancelling a swipe restores the exact starting position`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        ctrl.onDown(200f, 200f, snap)
        ctrl.onMove(450f, 200f, snap)
        ctrl.onCancel()

        assertEquals(snap.positionMs, cb.lastCancelMs)
        assertEquals(-1L, cb.lastCommitMs)
    }

    @Test
    fun `horizontal swipes seek proportionally in both directions on a short video`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot(posMs = 4_000L, durationMs = 8_000L)

        ctrl.onDown(500f, 250f, snap)
        ctrl.onMove(625f, 250f, snap)
        assertEquals(5_000L, cb.lastPreviewMs)

        ctrl.onMove(375f, 250f, snap)
        assertEquals(3_000L, cb.lastPreviewMs)
        ctrl.onUp(350f, 250f)
        assertEquals(2_800L, cb.lastCommitMs)
    }

    @Test
    fun `horizontal swipe matches seek bar drag in both directions on a long video`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val seekBar = SeekBarPrecisionController()
        val snap = defaultSnapshot(posMs = 3_600_000L, durationMs = 7_200_000L)
        val barWidthPx = 800f

        ctrl.onDown(500f, 250f, snap, seekBarWidthPx = barWidthPx)
        seekBar.onDown(x = 400f, y = 0f, barWidthPx = barWidthPx, density = 1f, durationMs = snap.durationMs)
        ctrl.onMove(600f, 250f, snap)
        assertEquals(4_500_000L, cb.lastPreviewMs)
        assertEquals(seekBar.onMove(x = 500f, y = 0f).targetMs, cb.lastPreviewMs)

        ctrl.onMove(400f, 250f, snap)
        assertEquals(2_700_000L, cb.lastPreviewMs)
        assertEquals(seekBar.onMove(x = 300f, y = 0f).targetMs, cb.lastPreviewMs)

        ctrl.onMove(950f, 250f, snap)
        assertEquals(snap.durationMs, cb.lastPreviewMs)
        ctrl.onMove(50f, 250f, snap)
        assertEquals(0L, cb.lastPreviewMs)
        ctrl.onUp(50f, 250f)
        assertEquals(0L, cb.lastCommitMs)
    }

    @Test
    fun `swipe seek ratios scale both preview and release position relative to the seek bar`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot(posMs = 6_400L, durationMs = 12_800L)
        val expectedPreviewDeltas = mapOf(
            SwipeSeekRatio.ONE_TO_ONE to 400L,
            SwipeSeekRatio.TWO_TO_ONE to 800L,
            SwipeSeekRatio.FOUR_TO_ONE to 1_600L,
            SwipeSeekRatio.EIGHT_TO_ONE to 3_200L,
            SwipeSeekRatio.ONE_TO_TWO to 200L,
            SwipeSeekRatio.ONE_TO_FOUR to 100L,
            SwipeSeekRatio.ONE_TO_EIGHT to 50L
        )

        for ((ratio, deltaMs) in expectedPreviewDeltas) {
            ctrl.updateConfig(GestureConfig(swipeSeekRatio = ratio))
            ctrl.onDown(500f, 250f, snap, seekBarWidthPx = 800f)
            ctrl.onMove(525f, 250f, snap)
            assertEquals(ratio.name, snap.positionMs + deltaMs, cb.lastPreviewMs)
            ctrl.onMove(475f, 250f, snap)
            assertEquals(ratio.name, snap.positionMs - deltaMs, cb.lastPreviewMs)
            ctrl.onUp(450f, 250f)
            assertEquals(ratio.name, snap.positionMs - deltaMs * 2, cb.lastCommitMs)
        }
    }

    @Test
    fun `single tap toggles overlay immediately and double tap reverts initial toggle`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        // First tap immediately toggles overlay without waiting for doubleTapTimeoutMs
        ctrl.onDown(500f, 250f, snap)
        ctrl.onUp(500f, 250f)
        assertEquals(1, cb.toggleOverlayCount)
        assertEquals(0, cb.revertOverlayToggleCount)

        // Timeout finishes candidate cleanly without toggling a second time
        ctrl.onSingleTapTimeout()
        assertEquals(1, cb.toggleOverlayCount)

        // Double tap reverts the first tap's toggle before executing double-tap seek
        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)
        assertEquals(2, cb.toggleOverlayCount)
        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)
        assertEquals(1, cb.revertOverlayToggleCount)
        assertEquals(listOf(310_000L), cb.doubleTapTargets)
        assertEquals(0, cb.verticalGestureStartCount)
    }

    @Test
    fun `a tap that dismisses a panel can start a double tap without revealing controls`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f, toggleOverlayOnTap = false)
        assertEquals(GestureController.State.TAP_CANDIDATE, ctrl.state)
        assertEquals(0, cb.toggleOverlayCount)

        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)
        assertEquals(0, cb.revertOverlayToggleCount)
        assertEquals(listOf(310_000L), cb.doubleTapTargets)
    }

    @Test
    fun `ignores touches inside top, bottom, and side dead zones`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        ctrl.onDown(100f, 10f, snap) // top dead zone (< 40dp)
        assertEquals(GestureController.State.IDLE, ctrl.state)

        ctrl.onDown(100f, 480f, snap) // bottom dead zone (> 500-48)
        assertEquals(GestureController.State.IDLE, ctrl.state)

        ctrl.onDown(5f, 250f, snap) // left edge (< 16dp)
        assertEquals(GestureController.State.IDLE, ctrl.state)
    }

    @Test
    fun `left vertical swipe adjusts brightness and switches to auto below zero`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        cb.brightness = 0.2f
        val snap = defaultSnapshot()

        ctrl.onDown(150f, 250f, snap)
        ctrl.onMove(150f, 249f, snap)
        assertEquals(0, cb.verticalGestureStartCount)
        ctrl.onMove(150f, 200f, snap)
        assertEquals(1, cb.verticalGestureStartCount)
        assertEquals(0.45f, cb.lastBrightness, 0.001f)

        ctrl.onMove(150f, 300f, snap)
        assertEquals(1, cb.verticalGestureStartCount)
        assertEquals(-1f, cb.lastBrightness, 0.001f)
        assertEquals(1, cb.brightnessReads)
        assertEquals(0, cb.volumeReads)
        ctrl.onUp(150f, 300f)
    }

    @Test
    fun `right vertical swipe adjusts volume into boost up to 200 percent and center ignores vertical drag`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        cb.volume = 0.9f
        val snap = defaultSnapshot()

        // Center neutral zone (x = 500 -> ratio 0.5)
        ctrl.onDown(500f, 250f, snap)
        ctrl.onMove(500f, 150f, snap)
        assertEquals(GestureController.State.IDLE, ctrl.state)
        ctrl.onUp(500f, 150f)
        assertEquals(0, cb.verticalGestureStartCount)
        assertEquals(0, cb.toggleOverlayCount)
        assertTrue(cb.lastVolume.isNaN())

        // Right zone (x = 800 -> ratio 0.8)
        ctrl.onDown(800f, 300f, snap)
        ctrl.onMove(800f, 250f, snap)
        assertEquals(1, cb.verticalGestureStartCount)
        assertEquals(1.15f, cb.lastVolume, 0.001f)

        ctrl.onMove(800f, 50f, snap)
        assertEquals(1, cb.verticalGestureStartCount)
        assertEquals(2.0f, cb.lastVolume, 0.001f)
        assertEquals(1, cb.volumeReads)
        assertEquals(0, cb.brightnessReads)
        ctrl.onUp(800f, 50f)
    }

    @Test
    fun `taps horizontal swipes and pinch skip system level queries`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()
        ctrl.onDown(800f, 200f, snap)
        ctrl.onUp(800f, 200f)
        ctrl.onSingleTapTimeout()
        ctrl.onDown(800f, 200f, snap)
        ctrl.onMove(700f, 200f, snap)
        ctrl.onUp(700f, 200f)
        ctrl.onDown(200f, 200f, snap)
        ctrl.onPointerAdded(snap)
        ctrl.onPinchMove(0f, 0f, 1.1f)
        ctrl.onUp(200f, 200f)
        assertEquals(0, cb.brightnessReads)
        assertEquals(0, cb.volumeReads)
    }

    @Test
    fun `double tap accumulates seeks on left or right and toggles play on center`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        // First tap -> second tap on right -> +10s
        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)
        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)
        // Third tap in chain -> +20s accumulated
        ctrl.onDown(800f, 250f, snap)
        ctrl.onUp(800f, 250f)

        assertEquals(listOf(310_000L, 320_000L), cb.doubleTapTargets)
        val hud = cb.lastHud as GestureHudState.DoubleTapSeek
        assertEquals(20_000L, hud.accumulatedDeltaMs)
        ctrl.onDoubleTapChainTimeout()
        assertNull(cb.lastHud)

        // Double tap center -> togglePlayPause
        ctrl.onDown(500f, 250f, snap)
        ctrl.onUp(500f, 250f)
        ctrl.onDown(500f, 250f, snap)
        ctrl.onUp(500f, 250f)
        assertEquals(1, cb.togglePlayPauseCount)
    }

    @Test
    fun `swipe HUD shows snapped preview while chained double taps stay exact`() {
        val cb = RecordingCallback { if (it < 315_000L) 300_000L else 330_000L }
        val ctrl = createController(cb)
        val snap = defaultSnapshot()
        ctrl.onDown(500f, 250f, snap)
        ctrl.onMove(520f, 250f, snap)
        assertEquals(GestureHudState.Seek(300_000L, 330_000L), cb.lastHud)
        ctrl.onUp(520f, 250f)
        repeat(3) {
            ctrl.onDown(800f, 250f, snap)
            ctrl.onUp(800f, 250f)
        }
        assertEquals(listOf(310_000L, 320_000L), cb.doubleTapTargets)
        assertEquals(GestureHudState.DoubleTapSeek(DoubleTapZone.RIGHT, 20_000L), cb.lastHud)
    }

    @Test
    fun `long press overrides rate and restores original rate on release`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot().copy(playbackRate = 1.25f)

        ctrl.onDown(500f, 250f, snap)
        ctrl.onLongPressTimeout()
        assertEquals(2.0f, cb.rateOverrideStarted)
        assertEquals(GestureController.State.LONG_PRESS_SPEED, ctrl.state)

        ctrl.onUp(500f, 250f)
        assertEquals(1.25f, cb.rateOverrideRestored)
        assertEquals(GestureController.State.IDLE, ctrl.state)
    }

    @Test
    fun `pinch snaps to 1x and locked mode blocks all gestures`() {
        val cb = RecordingCallback()
        val ctrl = createController(cb)
        val snap = defaultSnapshot()

        ctrl.onDown(400f, 250f, snap)
        ctrl.onPointerAdded(snap)
        ctrl.onPinchMove(10f, 10f, 1.5f)
        assertEquals(1.5f, cb.zoomScale, 0.001f)
        ctrl.onPinchMove(0f, 0f, 1.02f / 1.5f) // near 1.0f -> snaps to 1.0f & resets pan
        assertEquals(1.0f, cb.zoomScale, 0.001f)
        assertTrue(abs(cb.panX) < 0.001f)
        ctrl.onUp(400f, 250f)

        // Locked mode
        ctrl.isLocked = true
        ctrl.onDown(500f, 250f, snap)
        ctrl.onMove(800f, 250f, snap)
        assertEquals(1, cb.lockedTapCount)
        assertEquals(0, cb.seekStartCount)
    }
}
