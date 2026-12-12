package dev.jj.player.player.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueDecoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.EOFException

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubtitleCueStackingTest {

    @Test
    fun stacksSimultaneousDefaultCuesWhilePreservingSpans() {
        val firstText = SpannableString("첫 번째 자막").apply {
            setSpan(StyleSpan(Typeface.ITALIC), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val secondText = SpannableString("두 번째 자막").apply {
            setSpan(ForegroundColorSpan(Color.YELLOW), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val first = Cue.Builder().setText(firstText).build()
        val second = Cue.Builder().setText(secondText).build()

        val stacked = SubtitleCueStacker.stackOverlappingCues(listOf(first, second))

        assertEquals(1, stacked.size)
        val merged = stacked.single().text as Spanned
        assertEquals("첫 번째 자막\n두 번째 자막", merged.toString())

        val italicSpans = merged.getSpans(0, merged.length, StyleSpan::class.java)
        assertEquals(1, italicSpans.size)
        assertEquals(0, merged.getSpanStart(italicSpans[0]))
        assertEquals("첫 번째 자막".length, merged.getSpanEnd(italicSpans[0]))

        val colorSpans = merged.getSpans(0, merged.length, ForegroundColorSpan::class.java)
        assertEquals(1, colorSpans.size)
        assertEquals("첫 번째 자막\n".length, merged.getSpanStart(colorSpans[0]))
        assertEquals(merged.length, merged.getSpanEnd(colorSpans[0]))
    }

    @Test
    fun keepsDistinctAnchorsSeparateAndStacksMatchingAnchors() {
        val topA = Cue.Builder()
            .setText("상단 1")
            .setLine(0.08f, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val topB = Cue.Builder()
            .setText("상단 2")
            .setLine(0.08f, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val bottom = Cue.Builder()
            .setText("하단 1")
            .setLine(0.92f, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_END)
            .setTextAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val bitmapCue = Cue.Builder()
            .setBitmap(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
            .build()

        val stacked = SubtitleCueStacker.stackOverlappingCues(listOf(topA, bottom, topB, bitmapCue))

        assertEquals(3, stacked.size)
        assertEquals("상단 1\n상단 2", stacked[0].text.toString())
        assertEquals(0.08f, stacked[0].line, 0.0001f)
        assertEquals("하단 1", stacked[1].text.toString())
        assertEquals(0.92f, stacked[1].line, 0.0001f)
        assertTrue(stacked[2].bitmap != null)
    }

    @Test
    fun overlappingSubRipSplitsIntervalsAndRestoresAllActiveCuesOnSeek() {
        val srt = """
            1
            00:00:01,000 --> 00:00:05,000
            첫 번째 줄

            2
            00:00:02,000 --> 00:00:04,000
            두 번째 줄
        """.trimIndent().encodeToByteArray()

        val format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build()
        val parser = OverlappingSubtitleParser(DefaultSubtitleParserFactory().create(format))
        val output = RecordingOutput()
        val extractor = SubtitleExtractor(parser, format).apply { init(output) }
        try {
            readAll(extractor, srt)
            assertEquals(listOf(1_000_000L, 2_000_000L, 4_000_000L), output.samples.map { it.startTimeUs })
            assertEquals(listOf(1_000_000L, 2_000_000L, 1_000_000L), output.samples.map { it.durationUs })
            assertEquals(listOf("첫 번째 줄"), output.samples[0].cues.map { it.text.toString() })
            assertEquals(listOf("첫 번째 줄", "두 번째 줄"), output.samples[1].cues.map { it.text.toString() })
            assertEquals(listOf("첫 번째 줄"), output.samples[2].cues.map { it.text.toString() })

            // Seeking into the overlap must still yield both active cues.
            output.samples.clear()
            extractor.seek(0L, 3_000_000L)
            readAll(extractor, srt)
            assertEquals(2_000_000L, output.samples.first().startTimeUs)
            assertEquals(listOf("첫 번째 줄", "두 번째 줄"), output.samples.first().cues.map { it.text.toString() })
            val stacked = SubtitleCueStacker.stackOverlappingCues(output.samples.first().cues)
            assertEquals("첫 번째 줄\n두 번째 줄", stacked.single().text.toString())
        } finally {
            extractor.release()
        }
    }

    @Test
    fun sameStartSubRipCuesAreEmittedTogether() {
        val srt = """
            1
            00:00:01,000 --> 00:00:04,000
            한국어 대사

            2
            00:00:01,000 --> 00:00:04,000
            English line
        """.trimIndent().encodeToByteArray()

        val format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build()
        val parser = OverlappingSubtitleParser(DefaultSubtitleParserFactory().create(format))
        val output = RecordingOutput()
        val extractor = SubtitleExtractor(parser, format).apply { init(output) }
        try {
            readAll(extractor, srt)
            assertEquals(1, output.samples.size)
            assertEquals(listOf("한국어 대사", "English line"), output.samples.single().cues.map { it.text.toString() })
        } finally {
            extractor.release()
        }
    }

    @Test
    fun onlyConnectedOverlapsAreRebuiltAndAbuttingCuesAreReused() {
        val before = List(2_000) { sample("Single", it.toLong(), 1) }
        val after = sample("Last", 2_009, 1)
        val input = before + listOf(
            sample("A", 2_000, 5),
            sample("B", 2_001, 1),
            sample("C", 2_004, 3),
            sample("D", 2_007, 2),
            sample("E", 2_007, 2),
            after
        )
        val output = parseSamples(input)
        before.forEachIndexed { i, original -> assertSame(original, output[i]) }
        assertSame(after, output.last())
        val tail = output.drop(before.size)
        assertEquals(listOf(2_000L, 2_001L, 2_002L, 2_004L, 2_005L, 2_007L, 2_009L), tail.map { it.startTimeUs })
        assertEquals(listOf("A", "AB", "A", "AC", "C", "DE", "Last"), tail.map { it.text() })
    }

    @Test
    fun outOfOrderSamplesRetainAuthorStackingAndSeekOrder() {
        val input = listOf(sample("A", 4, 3), sample("B", 1, 4), sample("C", 8, 1))
        val output = parseSamples(input, SubtitleParser.OutputOptions.cuesAfterThenRemainingCuesBefore(4))
        assertEquals(listOf(4L, 5L, 8L, 1L), output.map { it.startTimeUs })
        assertEquals(listOf("AB", "A", "C", "B"), output.map { it.text() })
    }

    private fun sample(text: String, start: Long, duration: Long) =
        CuesWithTiming(listOf(Cue.Builder().setText(text).build()), start, duration)

    private fun CuesWithTiming.text() = cues.joinToString("") { it.text.toString() }

    private fun parseSamples(
        input: List<CuesWithTiming>,
        options: SubtitleParser.OutputOptions = SubtitleParser.OutputOptions.allCues()
    ): List<CuesWithTiming> {
        val parser = OverlappingSubtitleParser(object : SubtitleParser {
            override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE

            override fun parse(
                data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>
            ) = input.forEach(output::accept)
        })
        return buildList { parser.parse(byteArrayOf(), options) { add(it) } }
    }

    private fun readAll(extractor: Extractor, bytes: ByteArray) {
        fun inputAt(start: Long): DefaultExtractorInput {
            var offset = start.toInt()
            val reader = DataReader { target, targetOffset, length ->
                if (length == 0) return@DataReader 0
                val count = minOf(length, bytes.size - offset)
                if (count == 0) C.RESULT_END_OF_INPUT else {
                    bytes.copyInto(target, targetOffset, offset, offset + count)
                    offset += count
                    count
                }
            }
            return DefaultExtractorInput(reader, start, bytes.size.toLong())
        }
        val next = PositionHolder()
        var input = inputAt(0)
        repeat(100) {
            when (extractor.read(input, next)) {
                Extractor.RESULT_END_OF_INPUT -> return
                Extractor.RESULT_SEEK -> input = inputAt(next.position)
                else -> Unit
            }
        }
        error("Extractor did not reach end of input")
    }

    private class RecordingOutput : ExtractorOutput, TrackOutput {
        val samples = mutableListOf<CuesWithTiming>()
        private val pendingData = ByteArrayOutputStream()

        override fun track(id: Int, type: Int): TrackOutput = this
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit
        override fun format(format: Format) = Unit

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val bytes = ByteArray(length)
            val count = input.read(bytes, 0, length)
            if (!allowEndOfInput && count == C.RESULT_END_OF_INPUT) throw EOFException()
            if (count > 0) pendingData.write(bytes, 0, count)
            return count
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val bytes = ByteArray(length)
            data.readBytes(bytes, 0, length)
            pendingData.write(bytes)
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val bytes = pendingData.toByteArray()
            samples += CueDecoder().decode(timeUs, bytes, 0, bytes.size)
            pendingData.reset()
        }
    }
}
