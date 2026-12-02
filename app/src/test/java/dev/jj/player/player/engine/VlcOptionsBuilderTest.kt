package dev.jj.player.player.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VlcOptionsBuilderTest {

    @Test
    fun `builds default options with time-stretch, disabled sub autodetect, and keystore`() {
        val opts = VlcOptionsBuilder.build(
            VlcEngineConfig(
                networkCachingMs = 2000,
                timeStretch = true,
                verboseLogs = false,
                keystorePath = "/data/user/0/dev.jj.player/app_keystore/file"
            )
        )

        assertTrue(opts.contains("--audio-time-stretch"))
        assertTrue(opts.contains("--network-caching=2000"))
        assertTrue(opts.contains("--http-reconnect"))
        assertTrue(opts.contains("--no-sub-autodetect-file"))
        assertTrue(opts.contains("--keystore-file"))
        assertTrue(opts.contains("/data/user/0/dev.jj.player/app_keystore/file"))
        assertTrue(opts.contains("-v"))
        assertFalse(opts.contains("-vv"))
        assertFalse(opts.any { it.startsWith("--dav1d-thread-frames=") })
    }

    @Test
    fun `applies deblocking, frame skip, vout, subtitle styling, user agent, and extra options`() {
        val opts = VlcOptionsBuilder.build(
            VlcEngineConfig(
                networkCachingMs = 0,
                timeStretch = false,
                verboseLogs = true,
                keystorePath = null,
                deblockingLevel = 3,
                frameSkip = true,
                dav1dThreads = 4,
                videoOutputMode = VideoOutputMode.OPENGL,
                subtitleEncoding = "UTF-8",
                subtitleRelFontSize = 14,
                audioLanguage = "ko",
                subtitleLanguage = "ja",
                subtitleColor = 0xffff00,
                subtitleFontDirectory = "/private/fonts",
                subtitleBold = true,
                subtitleOutlineThickness = 6,
                subtitleBackgroundOpacity = 128,
                userAgent = "CustomAgent/2.0",
                extraOptions = "--rtsp-tcp --avcodec-threads=4"
            )
        )

        assertTrue(opts.contains("--no-audio-time-stretch"))
        assertTrue(opts.contains("-vv"))
        assertTrue(opts.contains("--avcodec-skiploopfilter"))
        assertTrue(opts.contains("3"))
        assertTrue(opts.contains("--avcodec-skip-frame"))
        assertTrue(opts.contains("2"))
        assertTrue(opts.contains("--vout=gles2,none"))
        assertTrue(opts.contains("--subsdec-encoding"))
        assertTrue(opts.contains("UTF-8"))
        assertTrue(opts.contains("--freetype-rel-fontsize=14"))
        assertTrue(opts.contains("--audio-language=ko,any"))
        assertTrue(opts.contains("--sub-language=ja"))
        assertTrue(opts.contains("--freetype-color=16776960"))
        assertTrue(opts.contains("--ssa-fontsdir=/private/fonts"))
        assertTrue(opts.contains("--freetype-bold"))
        assertTrue(opts.contains("--freetype-outline-thickness=6"))
        assertTrue(opts.contains("--freetype-background-opacity=128"))
        assertTrue(opts.contains("--http-user-agent=CustomAgent/2.0"))
        assertTrue(opts.contains("--rtsp-tcp"))
        assertTrue(opts.contains("--avcodec-threads=4"))
        assertTrue(opts.contains("--dav1d-thread-frames=4"))
        assertFalse(opts.any { it.startsWith("--network-caching=") })
        assertFalse(opts.contains("--keystore-file"))
    }
}
