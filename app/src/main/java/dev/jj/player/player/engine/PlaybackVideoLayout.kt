package dev.jj.player.player.engine

import android.content.Context
import android.view.Gravity
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import org.videolan.libvlc.util.VLCVideoLayout

@OptIn(UnstableApi::class)
class PlaybackVideoLayout(context: Context) : FrameLayout(context) {
    internal class PrimarySurface(context: Context) {
        val frame = AspectRatioFrameLayout(context)
        val video = SurfaceView(context).also(frame::addView)
        private var subtitles: SubtitleView? = null

        fun showCues(cues: List<Cue>) {
            if (subtitles == null && cues.isNotEmpty()) {
                subtitles = SubtitleView(frame.context).also(frame::addView)
            }
            subtitles?.setCues(cues)
        }
    }

    private var primary: PrimarySurface? = null
    private var vlc: VLCVideoLayout? = null

    internal fun prepareVlc(): VLCVideoLayout = vlc ?: VLCVideoLayout(context).also {
        removePrimary()
        addView(it)
        vlc = it
    }

    internal fun preparePrimary(): PrimarySurface = primary ?: PrimarySurface(context).also {
        vlc?.let(::removeView)
        vlc = null
        addView(it.frame, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        primary = it
    }

    internal fun removePrimary() {
        primary?.let { removeView(it.frame) }
        primary = null
    }
}
