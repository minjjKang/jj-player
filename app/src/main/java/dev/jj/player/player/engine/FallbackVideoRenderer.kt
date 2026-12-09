package dev.jj.player.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities

/** Keeps a software fallback renderer behind MediaCodec whenever MediaCodec can decode the format,
 * even if the format exceeds advertised size or rate limits (for example 1440p60/4K AV1 on dav1d). */
@OptIn(UnstableApi::class)
internal class FallbackVideoRenderer(
    delegate: Renderer,
    private val primaryCapabilities: RendererCapabilities
) : ForwardingRenderer(delegate) {
    private val capabilities = object : RendererCapabilities by delegate.capabilities {
        private val base = delegate.capabilities

        override fun supportsFormat(format: Format): Int {
            val fallback = base.supportsFormat(format)
            if (RendererCapabilities.getFormatSupport(fallback) != C.FORMAT_HANDLED) return fallback
            val primary = RendererCapabilities.getFormatSupport(primaryCapabilities.supportsFormat(format))
            return selectFallbackSupport(fallback, primary)
        }
    }

    override fun getCapabilities(): RendererCapabilities = capabilities

    companion object {
        fun selectFallbackSupport(fallbackCapabilities: Int, primaryFormatSupport: Int): Int =
            if (primaryFormatSupport >= C.FORMAT_EXCEEDS_CAPABILITIES) {
                RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
            } else {
                fallbackCapabilities
            }
    }
}
