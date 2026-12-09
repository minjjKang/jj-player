package dev.jj.player.player.engine

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekDecoderPolicyTest {
    @Test fun preservesScrubAndAdaptiveRatesAndRestoresUnknownFpsAtPlaybackSpeed() {
        assertEquals(1024f, SeekDecoderPolicy.steadyRate(1024f, -1f, 24f, 1f), 0f)
        assertEquals(120f, SeekDecoderPolicy.steadyRate(120f, -1f, 30f, 2f), 0f)
        assertEquals(48f, SeekDecoderPolicy.steadyRate(-1f, -1f, 24f, 2f), 0f)
        assertEquals(45f, SeekDecoderPolicy.steadyRate(-1f, -1f, -1f, 1.5f), 0f)
        assertEquals(1024f, SeekDecoderPolicy.boostedRate(30f, 60f, true), 0f)
        assertEquals(60f, SeekDecoderPolicy.boostedRate(30f, 60f, false), 0f)
        assertEquals(1200f, SeekDecoderPolicy.boostedRate(30f, 1200f, true), 0f)
        assertEquals(305f, SeekDecoderPolicy.measuredBurst(305f), 0f)
        assertEquals(1024f, SeekDecoderPolicy.measuredBurst(1200f), 0f)
        assertEquals(0f, SeekDecoderPolicy.measuredBurst(null), 0f)
        assertEquals(0f, SeekDecoderPolicy.measuredBurst(Float.NaN), 0f)
        assertEquals(0f, SeekDecoderPolicy.measuredBurst(-1f), 0f)
    }

    @Test fun joinProtectsFourPresentedFramesAndStillDiscardsPreroll() {
        val frames = SeekJoinFrames()
        frames.reset(40_000_000, 30f)
        assertFalse(frames.protectInput(39_999_999))
        assertFalse(frames.protectInput(41_000_000))
        repeat(4) { index ->
            assertTrue(frames.protectInput(40_000_000L + index * 33_333))
            assertTrue(frames.protectOutput(-134_000))
            assertFalse(frames.protectOutput(-500_001))
            frames.rendered()
        }
        assertFalse(frames.protectOutput(-35_000))
        frames.reset(5_000_000, -1f)
        assertTrue(frames.protectInput(5_100_000))
    }

    @Test fun audioContinuationRequiresUnreadPrerollAndAKnownDecoderFormat() {
        for (mime in listOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_OPUS)) {
            assertTrue(PlaybackAudioRenderer.canContinue(mime, 14_500_000, 19_000_000))
            for (readUs in listOf(19_500_000L, 18_900_000L, C.TIME_UNSET, C.TIME_END_OF_SOURCE)) {
                assertFalse(PlaybackAudioRenderer.canContinue(mime, readUs, 19_000_000))
            }
        }
        assertFalse(PlaybackAudioRenderer.canContinue(MimeTypes.AUDIO_MPEG, 14_500_000, 19_000_000))
    }

    @Test fun softwareOutputDropToleratesTransientLatenessWithoutDroppingLastFrame() {
        assertFalse(SeekDecoderPolicy.shouldDropSoftwareOutput(-30_001L, isLastBuffer = false))
        assertFalse(SeekDecoderPolicy.shouldDropSoftwareOutput(-120_000L, isLastBuffer = false))
        assertTrue(SeekDecoderPolicy.shouldDropSoftwareOutput(-120_001L, isLastBuffer = false))
        assertFalse(SeekDecoderPolicy.shouldDropSoftwareOutput(-300_000L, isLastBuffer = true))
        // Fast software playback keeps decoded frames up to -450ms to prevent 8-9fps force-render collapse.
        assertFalse(SeekDecoderPolicy.shouldDropSoftwareOutput(-250_000L, isLastBuffer = false, playbackSpeed = 2f))
        assertFalse(SeekDecoderPolicy.shouldDropSoftwareOutput(-450_000L, isLastBuffer = false, playbackSpeed = 2f))
        assertTrue(SeekDecoderPolicy.shouldDropSoftwareOutput(-450_001L, isLastBuffer = false, playbackSpeed = 2f))
        // Unknown-FPS MKV at >1x speed hints 60fps*speed instead of under-hinting 30fps*speed.
        assertEquals(120f, SeekDecoderPolicy.hardwareRate(-1f, -1f, -1f, 2f), 0f)
        assertEquals(30f, SeekDecoderPolicy.hardwareRate(-1f, -1f, -1f, 1f), 0f)
    }
}
