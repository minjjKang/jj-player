package dev.jj.player.player.engine

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import dev.jj.player.subtitle.ass.AssCuePayload
import dev.jj.player.subtitle.ass.AssFontResolver
import dev.jj.player.subtitle.ass.AssSubtitleView
import dev.jj.player.subtitle.ass.LibassRenderWorker
import dev.jj.player.subtitle.ass.LibassSubtitleOverlay
import java.io.File
import org.videolan.libvlc.util.VLCVideoLayout

@OptIn(UnstableApi::class)
class PlaybackVideoLayout(context: Context) : FrameLayout(context) {
    internal class PrimarySurface(context: Context) {
        val frame = AspectRatioFrameLayout(context)
        val video = SurfaceView(context).also(frame::addView)
        private var subtitles: SubtitleView? = null
        private var subtitleConfig: VlcEngineConfig? = null
        private var assView: AssSubtitleView? = null
        private var assFonts: AssFontResolver? = null
        private var assPositionUs: () -> Long = { 0L }
        private var assPlaying: () -> Boolean = { false }
        private var nativeView: LibassSubtitleOverlay? = null
        private var storageWidth = 0
        private var storageHeight = 0
        private var lastCues: List<Cue> = emptyList()

        fun applySubtitleStyle(config: VlcEngineConfig) {
            subtitleConfig = config
            subtitles?.let { configureSubtitleView(it, config) }
        }

        fun showCues(cues: List<Cue>) {
            lastCues = cues
            if (nativeView != null) return
            val ass = cues.mapNotNull(AssCuePayload::decode)
            if (ass.isNotEmpty()) {
                subtitles?.setCues(emptyList())
                val view = assView ?: AssSubtitleView(frame.context).also {
                    it.positionUs = assPositionUs
                    it.isPlaying = assPlaying
                    it.fontResolver = assFonts
                    frame.addView(it, FrameLayout.LayoutParams(-1, -1))
                    assView = it
                }
                view.show(ass)
                return
            }
            assView?.show(emptyList())
            val stacked = SubtitleCueStacker.stackOverlappingCues(cues)
            if (subtitles == null && stacked.isNotEmpty()) {
                subtitles = SubtitleView(frame.context).also { view ->
                    subtitleConfig?.let { configureSubtitleView(view, it) }
                    frame.addView(view)
                }
            }
            subtitles?.setCues(stacked)
        }

        fun configureAss(fonts: AssFontResolver?, positionUs: () -> Long, playing: () -> Boolean) {
            assFonts = fonts
            assPositionUs = positionUs
            assPlaying = playing
            assView?.let {
                it.fontResolver = fonts
                it.positionUs = positionUs
                it.isPlaying = playing
            }
        }

        fun invalidateAssFonts() {
            assView?.fontsChanged()
        }

        fun requestAssFrame() {
            assView?.invalidate()
            nativeView?.requestFrame()
        }

        fun invalidateAssPosition() {
            assView?.invalidate()
            nativeView?.resetFrame()
        }

        fun nativeTrack(worker: LibassRenderWorker?, key: String?) {
            val old = nativeView
            if (key != null && worker != null && worker.canRender(key)) {
                if (old?.worker === worker && old.key == key) {
                    old.requestFrame()
                    return
                }
                old?.let(frame::removeView)
                assView?.show(emptyList())
                subtitles?.setCues(emptyList())
                nativeView = LibassSubtitleOverlay(frame.context, worker, key, assPositionUs, assPlaying).also {
                    it.storageSize(storageWidth, storageHeight)
                    frame.addView(it, FrameLayout.LayoutParams(-1, -1))
                }
            } else if (old != null) {
                frame.removeView(old)
                nativeView = null
                showCues(lastCues)
            }
        }

        fun storageSize(width: Int, height: Int) {
            storageWidth = width
            storageHeight = height
            nativeView?.storageSize(width, height)
        }

        private fun configureSubtitleView(view: SubtitleView, config: VlcEngineConfig) {
            val foreground = 0xFF000000.toInt() or (config.subtitleColor and 0x00FFFFFF)
            val background = if (config.subtitleBackgroundOpacity > 0) {
                config.subtitleBackgroundOpacity.coerceIn(0, 255) shl 24
            } else {
                Color.TRANSPARENT
            }
            val edgeType = if (config.subtitleOutlineThickness > 0) {
                CaptionStyleCompat.EDGE_TYPE_OUTLINE
            } else {
                CaptionStyleCompat.EDGE_TYPE_NONE
            }
            val edgeColor = if (config.subtitleOutlineThickness > 0) Color.BLACK else Color.TRANSPARENT
            val baseTypeface = config.subtitleFontDirectory
                ?.let { File(it, "font.ttf").takeIf(File::isFile) }
                ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
                ?: Typeface.DEFAULT
            val typeface = if (config.subtitleBold) Typeface.create(baseTypeface, Typeface.BOLD) else baseTypeface
            view.setStyle(CaptionStyleCompat(foreground, background, Color.TRANSPARENT, edgeType, edgeColor, typeface))
            val fraction = (SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 16f / config.subtitleRelFontSize.coerceIn(10, 32))
                .coerceIn(0.025f, 0.11f)
            view.setFractionalTextSize(fraction)
            view.setApplyEmbeddedStyles(true)
            view.setApplyEmbeddedFontSizes(true)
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
