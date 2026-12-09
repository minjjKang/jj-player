package dev.jj.player.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RendererCapabilities
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class FallbackVideoRendererTest {
    @Test fun yieldsToPrimaryWhenPrimaryHandlesOrExceedsCapabilities() {
        val handled = RendererCapabilities.create(C.FORMAT_HANDLED)
        val unsupported = RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)

        assertEquals(unsupported, FallbackVideoRenderer.selectFallbackSupport(handled, C.FORMAT_HANDLED))
        assertEquals(unsupported, FallbackVideoRenderer.selectFallbackSupport(handled, C.FORMAT_EXCEEDS_CAPABILITIES))
    }

    @Test fun takesOverWhenPrimaryCannotDecodeTheSubtypeOrDrm() {
        val handled = RendererCapabilities.create(C.FORMAT_HANDLED)

        assertEquals(handled, FallbackVideoRenderer.selectFallbackSupport(handled, C.FORMAT_UNSUPPORTED_SUBTYPE))
        assertEquals(handled, FallbackVideoRenderer.selectFallbackSupport(handled, C.FORMAT_UNSUPPORTED_TYPE))
        assertEquals(handled, FallbackVideoRenderer.selectFallbackSupport(handled, C.FORMAT_UNSUPPORTED_DRM))
    }
}
