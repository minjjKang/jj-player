package dev.jj.player.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.NoSampleRenderer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExoPlayerFeaturesTest {
    @Test
    @Config(application = android.app.Application::class)
    fun openingSharesWarmupUntilPlayerIsClaimed() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val pending = ExoPlayerEngine.warmPlayer(context)
        assertSame(pending, ExoPlayerEngine.warmPlayer(context))
        withTimeout(10_000L) { pending.await() }
        assertSame(pending, ExoPlayerEngine.warmPlayer(context))
        ExoPlayerEngine(context, PlaybackEngineConfig()).release()

        val next = ExoPlayerEngine.warmPlayer(context)
        assertNotSame(pending, next)
        withTimeout(10_000L) { next.await() }
        ExoPlayerEngine(context, PlaybackEngineConfig()).release()
    }

    @Test
    fun softwareRecoveryOnlyRunsOnceForHardwareCapableModes() {
        assertTrue(PlaybackRecovery.canSwitchToSoftware(true, DecoderMode.HW_PLUS, false))
        assertTrue(PlaybackRecovery.canSwitchToSoftware(true, DecoderMode.AUTO, false))
        assertFalse(PlaybackRecovery.canSwitchToSoftware(false, DecoderMode.AUTO, false))
        assertFalse(PlaybackRecovery.canSwitchToSoftware(true, DecoderMode.SW, false))
        assertFalse(PlaybackRecovery.canSwitchToSoftware(true, DecoderMode.HW_PLUS, true))
        assertTrue(PlaybackRecovery.isDecoderError(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(PlaybackRecovery.isDecoderError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
    }

    @Test
    fun onlyTransientNetworkFailuresReconnect() {
        fun error(code: Int) = PlaybackException("test", null, code)
        assertTrue(PlaybackRecovery.isTransientIo(error(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)))
        assertTrue(PlaybackRecovery.isTransientIo(error(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)))
        assertFalse(PlaybackRecovery.isTransientIo(error(PlaybackException.ERROR_CODE_IO_NO_PERMISSION)))
        assertFalse(PlaybackRecovery.isTransientIo(error(PlaybackException.ERROR_CODE_DECODING_FAILED)))
    }

    @Test
    fun decoderModeReadsLegacySettingsAndMxIntents() {
        assertEquals(DecoderMode.HW_PLUS, DecoderMode.fromNameOrDefault("HW_DECODE_ONLY"))
        assertEquals(DecoderMode.HW_PLUS, DecoderMode.fromMxDecodeMode(1))
        assertEquals(DecoderMode.HW_PLUS, DecoderMode.fromMxDecodeMode(4))
        assertEquals(DecoderMode.SW, DecoderMode.fromMxDecodeMode(2))
        assertNull(DecoderMode.fromMxDecodeMode(99))
    }

    @Test
    fun mixedExternalSubtitlesKeepTheSupportedSourceAndNotify() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val engine = ExoPlayerEngine(context, PlaybackEngineConfig())
        val video = Uri.parse("file:///movie.mkv")
        val text = Uri.parse("file:///movie.ass")
        val image = Uri.parse("file:///movie.sup")
        try {
            engine.open(video, "movie", subtitleUris = listOf(image, text), autoPlay = false)
            assertEquals(video, engine.state.value.uri)
            assertEquals(text, engine.state.value.externalSubtitleUri)
            assertEquals(context.getString(dev.jj.player.R.string.unsupported_subtitles), engine.state.value.fallbackNotice)
            engine.clearFallbackNotice()
            engine.openDiscoveredSubtitles(listOf(image), true, image)
            assertEquals(text, engine.state.value.externalSubtitleUri)
            assertEquals(context.getString(dev.jj.player.R.string.unsupported_subtitles), engine.state.value.fallbackNotice)
        } finally {
            engine.release()
        }
    }

    @Test
    fun subtitleSupportDetectsTextSidecarsAndRejectsImageSidecars() {
        assertEquals(MimeTypes.TEXT_SSA, ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///cache/abc123.ass")))
        assertEquals(MimeTypes.TEXT_SSA, ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.SSA")))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.srt")))
        assertEquals(MimeTypes.TEXT_VTT, ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.vtt")))
        assertEquals(MimeTypes.APPLICATION_TTML, ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.ttml")))
        assertNull(ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.sup")))
        assertNull(ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.idx")))
        assertNull(ExoSubtitleSupport.mimeTypeFor(Uri.parse("file:///movies/ep01.sub")))

        assertTrue(
            ExoSubtitleSupport.canHandleAll(
                listOf(Uri.parse("file:///cache/a.ass"), Uri.parse("file:///cache/b.srt"))
            )
        )
        assertFalse(
            ExoSubtitleSupport.canHandleAll(
                listOf(Uri.parse("file:///cache/a.ass"), Uri.parse("file:///movies/b.sup"))
            )
        )
        assertEquals(
            "episode.ko.ass",
            ExoSubtitleSupport.labelFor(
                playbackUri = Uri.parse("file:///cache/0123456789ab.ass"),
                sourceUri = Uri.parse("file:///sdcard/Movies/episode.ko.ass"),
                displayName = "episode.ko.ass"
            )
        )
    }

    @Test
    fun volumeBoostProcessorScalesAndClampsPcm16AndFloat() {
        val processor = VolumeBoostAudioProcessor()
        val pcm16 = AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(pcm16, processor.configure(pcm16))
        processor.flush(StreamMetadata.DEFAULT)
        processor.gain = 2.0f

        val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        input.putShort(10_000)
        input.putShort(-10_000)
        input.putShort(25_000)
        input.putShort(-25_000)
        input.flip()

        processor.queueInput(input)
        val out = processor.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(20_000.toShort(), out.getShort())
        assertEquals((-20_000).toShort(), out.getShort())
        assertEquals(Short.MAX_VALUE, out.getShort())
        assertEquals(Short.MIN_VALUE, out.getShort())

        val pcmFloat = AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(pcmFloat, processor.configure(pcmFloat))
        processor.flush(StreamMetadata.DEFAULT)
        processor.gain = 1.5f

        val floatIn = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        floatIn.putFloat(0.5f)
        floatIn.putFloat(-0.9f)
        floatIn.flip()

        processor.queueInput(floatIn)
        val floatOut = processor.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(0.75f, floatOut.getFloat(), 0.001f)
        assertEquals(-1.0f, floatOut.getFloat(), 0.001f)
    }

    @Test
    fun volumeBoostProcessorPassesThroughAtUnityGainAndSkipsNonPcm() {
        val processor = VolumeBoostAudioProcessor()
        assertEquals(AudioFormat.NOT_SET, processor.configure(AudioFormat(48_000, 2, C.ENCODING_AC3)))

        val pcm16 = AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT)
        processor.configure(pcm16)
        processor.flush(StreamMetadata.DEFAULT)
        processor.gain = 1.0f

        val input = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        input.putShort(1234)
        input.putShort(-5678)
        input.flip()

        processor.queueInput(input)
        val out = processor.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(1234.toShort(), out.getShort())
        assertEquals((-5678).toShort(), out.getShort())
    }

    @Test
    fun delayedTextRendererShiftsRenderAndResetPositions() {
        var lastRenderUs = 0L
        var lastResetUs = 0L
        val stub = object : NoSampleRenderer() {
            override fun getName() = "StubText"
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                lastRenderUs = positionUs
            }
            override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
                lastResetUs = positionUs
            }
            override fun getReadingPositionUs(): Long = 5_000_000L
        }
        var delayUs = 1_500_000L
        val wrapped = DelayedTextRenderer(stub) { delayUs }

        wrapped.render(10_000_000L, 0L)
        assertEquals(8_500_000L, lastRenderUs)
        assertEquals(6_500_000L, wrapped.readingPositionUs)

        delayUs = -500_000L
        wrapped.render(10_000_000L, 0L)
        assertEquals(10_500_000L, lastRenderUs)
        wrapped.resetPosition(10_000_000L, false)
        assertEquals(10_500_000L, lastResetUs)
    }
}
