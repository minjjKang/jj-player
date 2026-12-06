package dev.jj.player.player.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.View
import dev.jj.player.BuildConfig

internal class ScrubFrame(val positionMs: Long, val bitmap: Bitmap)

internal class ScrubFrameView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val destination = Rect()
    private var frame: ScrubFrame? = null
    private var drawn: ScrubFrame? = null

    init {
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(next: ScrubFrame?) {
        if (frame === next) return
        frame = next
        if (next == null) drawn = null
        visibility = if (next == null) INVISIBLE else VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val next = frame ?: return
        // This view and the SurfaceView share the same aspect-corrected parent.
        destination.set(0, 0, width, height)
        val bitmap = next.bitmap
        canvas.drawBitmap(bitmap, null, destination, paint)
        if (BuildConfig.DEBUG && drawn !== next && bitmap.width >= 320 && bitmap.height >= 180) {
            Log.d("JJScrubBench", "preview pts=${next.positionMs} w=${bitmap.width} h=${bitmap.height} t=${SystemClock.elapsedRealtime()}")
        }
        drawn = next
    }
}
