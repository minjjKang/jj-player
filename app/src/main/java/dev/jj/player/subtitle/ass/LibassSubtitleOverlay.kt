package dev.jj.player.subtitle.ass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View

/** Main looper owns the displayed buffer. At most one spare is checked out to the worker. */
internal class LibassSubtitleOverlay(
    context: Context,
    val worker: LibassRenderWorker,
    val key: String,
    private val positionUs: () -> Long,
    private val playing: () -> Boolean
) : View(context) {
    private var front: Bitmap? = null
    private var spare: Bitmap? = null
    private var visiblePixels = false
    private var inFlight = false
    private var pending = false
    private var generation = 0L
    private var storageWidth = 0
    private var storageHeight = 0
    private val bounds = Rect()
    private val tick = Runnable { requestFrame() }

    init {
        // Snapshot the front into the view's layer on the UI thread. A hardware
        // display list must not retain the mutable bitmap after we hand it back.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun storageSize(width: Int, height: Int) {
        if (storageWidth == width && storageHeight == height) return
        storageWidth = width
        storageHeight = height
        resizeFrame()
    }

    private var renderedGeneration = -1L

    private fun resizeFrame() {
        generation++
        invalidate()
        requestFrame()
    }

    fun resetFrame() {
        generation++
        spare = front ?: spare
        front = null
        visiblePixels = false
        invalidate()
        requestFrame()
    }

    fun requestFrame() {
        removeCallbacks(tick)
        if (!isAttachedToWindow || width == 0 || height == 0 || !worker.canRender(key)) return
        if (inFlight) {
            pending = true
            return
        }
        val stamp = generation
        val target = spare
        spare = null
        inFlight = true
        pending = false
        worker.render(key, LibassRenderWorker.Size(width, height, storageWidth, storageHeight),
            (positionUs() / 1000).coerceAtLeast(0L), target, front != null && renderedGeneration == stamp) { status, bitmap ->
            inFlight = false
            if (!isAttachedToWindow) return@render
            if (stamp == generation && status > 0) {
                renderedGeneration = stamp
                spare = front
                front = bitmap
                visiblePixels = status == 1
                invalidate()
            } else {
                spare = bitmap
            }
            if (pending || playing()) postOnAnimation(tick)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visiblePixels) front?.let {
            bounds.set(0, 0, width, height)
            canvas.drawBitmap(it, null, bounds, null)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resizeFrame()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFrame()
    }

    override fun onDetachedFromWindow() {
        generation++
        removeCallbacks(tick)
        front = null
        spare = null
        visiblePixels = false
        super.onDetachedFromWindow()
    }
}
