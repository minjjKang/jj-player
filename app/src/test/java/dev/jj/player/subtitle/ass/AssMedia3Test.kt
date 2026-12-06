package dev.jj.player.subtitle.ass

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.CueDecoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleExtractor
import dev.jj.player.player.engine.ExoSubtitleSupport
import org.junit.Assert.assertEquals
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
class AssMedia3Test {
    @Test
    fun externalExtractorPreservesAuthorsRunsAndRestoresAllOverlapsAfterSeek() {
        val source = "file:///movies/subtitles/episode.ass"
        val script = header + "\n" + """
            Dialogue: 3,0:00:01.00,0:00:06.00,Default,,0,0,0,,$styledText
            Dialogue: 4,0:00:02.00,0:00:04.00,Default,,0,0,0,,Overlapping
        """.trimIndent()
        val bytes = script.encodeToByteArray()
        val output = RecordingOutput()
        val extractor = SubtitleExtractor(AssMedia3Parser(source), assFormat()).apply { init(output) }
        try {
            readAll(extractor, bytes)
            assertMedia3Format(output.format)
            assertEquals(listOf(1_000_000L, 2_000_000L, 4_000_000L), output.samples.map { it.startTimeUs })
            val expected = AssParser(source).parseScript(script)
            assertEquals(expected, output.samples[1].cues.map { requireNotNull(AssCuePayload.decode(it)) })
            assertStyledPayload(payload(output.samples[0]), 1_000_000L, 6_000_000L)

            output.samples.clear()
            extractor.seek(0L, 3_000_000L)
            readAll(extractor, bytes)
            assertEquals(2_000_000L, output.samples.first().startTimeUs)
            assertEquals(expected, output.samples.first().cues.map { requireNotNull(AssCuePayload.decode(it)) })
        } finally {
            extractor.release()
        }
    }

    @Test
    fun matroskaAssAndSsaKeepAuthoredStylesThroughMedia3Transcoding() {
        for (codec in listOf("S_TEXT/ASS", "S_TEXT/SSA")) {
            val output = RecordingOutput()
            val extractor = MatroskaExtractor(NonAssSubtitleParserFactory)
            val packets = mutableListOf<MatroskaAssChunk>()
            extractor.init(EmbeddedAssExtractorOutput(output, object : EmbeddedAssSink {
                override fun header(key: String, bytes: ByteArray) {
                    assertEquals("1", key)
                    assertEquals(AssMedia3Test.header, bytes.decodeToString())
                }
                override fun chunk(key: String, sample: MatroskaAssChunk) {
                    assertEquals("1", key)
                    packets += sample
                }
            }))
            try {
                readAll(extractor, matroskaSample(codec))
                assertMedia3Format(output.format)
                // Media3 discards the block that lacks BlockDuration and supplies the next
                // block to the parser as a Dialogue line with a colon-separated relative end.
                assertEquals(listOf(5_100_000L, 8_000_000L), output.samples.map { it.startTimeUs })
                val timed = output.samples.first()
                assertEquals(2_340_000L, timed.durationUs)
                assertStyledPayload(payload(timed), 5_100_000L, 7_440_000L)
                assertEquals(10_000L, output.samples.last().durationUs)
                assertEquals(listOf(5100L, 8000L), packets.map { it.startMs })
                assertEquals(listOf(2340L, 10L), packets.map { it.durationMs })
                assertEquals("1,3,Default,,0,0,0,,$styledText", packets.first().bytes.decodeToString())
            } finally {
                extractor.release()
            }
        }
    }

    @Test
    fun nativePacketsKeepCommasAndUseBoundedMissingDuration() {
        val raw = "7,2,Default,,1,0,0,,text, with, commas"
        for (prefix in listOf("", "Dialogue: 0:00:00.00,,")) {
            val packet = requireNotNull(MatroskaAssChunk.parse(prefix + raw + "\u0000padding", 100_000))
            assertEquals(raw, packet.bytes.decodeToString())
            assertEquals(100L, packet.startMs)
            assertEquals(3000L, packet.durationMs)
        }
        assertEquals(null, MatroskaAssChunk.parse("Dialogue: broken", 0))
    }

    @Test
    fun nativeSelectionUsesTheSelectedTextFormatIdAcrossTrackSwitches() {
        val text = listOf("1" to MimeTypes.TEXT_SSA, "2" to MimeTypes.TEXT_SSA,
            "ext:0" to MimeTypes.TEXT_SSA, "ext:1" to MimeTypes.APPLICATION_SUBRIP)
        for (selected in -1..3) {
            val groups = text.mapIndexed { index, (id, codec) ->
                val format = Format.Builder().setId(id).setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                    .setCodecs(codec).build()
                Tracks.Group(TrackGroup(id, format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(index == selected))
            }
            val tracks = Tracks(groups)
            assertEquals(text.getOrNull(selected)?.takeIf { it.second == MimeTypes.TEXT_SSA }?.first,
                ExoSubtitleSupport.selectedAssKey(tracks, false))
            assertEquals(null, ExoSubtitleSupport.selectedAssKey(tracks, true))
        }
    }

    @Test
    fun rawMatroskaPacketWithUnknownDurationGetsABoundedDisplayInterval() {
        val output = RecordingOutput()
        val embedded = EmbeddedAssExtractorOutput(output)
        val track = embedded.track(1, C.TRACK_TYPE_TEXT)
        track.format(
            assFormat().buildUpon()
                .setInitializationData(listOf(packetFormat.encodeToByteArray(), header.encodeToByteArray()))
                .build()
        )
        embedded.endTracks()
        val raw = "7,3,Default,,0,0,0,,$styledText\u0000trailing garbage".encodeToByteArray()
        track.sampleData(ParsableByteArray(raw), raw.size)
        track.sampleMetadata(1_500_000L, C.BUFFER_FLAG_KEY_FRAME, raw.size, 0, null)

        val timed = output.samples.single()
        assertEquals(3_000_000L, timed.durationUs)
        assertStyledPayload(payload(timed), 1_500_000L, 4_500_000L)

        val parser = AssParser().apply { parseScript(header) }
        val packet = raw.decodeToString()
        val columns = AssParser.format(packetFormat.substringAfter(':'))
        val unknown = requireNotNull(parser.parseMatroska(packet, 2_000_000L, columns, C.TIME_UNSET))
        assertEquals(5_000_000L, unknown.endUs)
        val supplied = requireNotNull(parser.parseMatroska(packet, 2_000_000L, columns, 420_000L))
        assertEquals(2_420_000L, supplied.endUs)
    }

    private fun assertStyledPayload(dialogue: AssDialogue, startUs: Long, endUs: Long) {
        assertEquals(startUs, dialogue.startUs)
        assertEquals(endUs, dialogue.endUs)
        assertEquals(3, dialogue.layer)
        assertEquals(8, dialogue.alignment)
        assertEquals(AssPosition(40f, 50f, 100f, 110f, 100L, 1000L), dialogue.position)
        assertEquals(listOf("Authored, text", " base"), dialogue.runs.map(AssRun::text))
        val style = dialogue.runs.first().style
        assertEquals("Inline Face", style.font)
        assertEquals(3.5f, style.outlineX, 0f)
        assertEquals(1.5f, style.outlineY, 0f)
        assertEquals(0xcd112233.toInt(), style.outlineColor)
        assertEquals(0x7f445566, style.shadowColor)
        assertEquals(0xff112233.toInt(), dialogue.runs.last().style.outlineColor)
        assertEquals("Header Face", dialogue.runs.last().style.font)
    }

    private fun payload(sample: CuesWithTiming) = requireNotNull(AssCuePayload.decode(sample.cues.single()))

    private fun assertMedia3Format(format: Format) {
        assertEquals(MimeTypes.APPLICATION_MEDIA3_CUES, format.sampleMimeType)
        assertEquals(MimeTypes.TEXT_SSA, format.codecs)
        assertEquals(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE, format.cueReplacementBehavior)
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

    private fun matroskaSample(codec: String): ByteArray {
        val ebml = element(0x1a45dfa3, uint(0x42f7, 1), element(0x4282, "matroska".encodeToByteArray()), uint(0x4285, 2))
        val info = element(0x1549a966, uint(0x2ad7b1, 1_000_000))
        val track = element(
            0xae, uint(0xd7, 1), uint(0x83, 17),
            element(0x86, codec.encodeToByteArray()), element(0x63a2, header.encodeToByteArray())
        )
        val tracks = element(0x1654ae6b, track)
        fun block(offset: Int, text: String) = element(
            0xa1, byteArrayOf(0x81.toByte(), (offset shr 8).toByte(), offset.toByte(), 0),
            text.encodeToByteArray()
        )
        val cluster = element(
            0x1f43b675, uint(0xe7, 5000),
            element(0xa0, block(0, "0,0,Default,,0,0,0,,No duration")),
            element(0xa0, block(100, "1,3,Default,,0,0,0,,$styledText"), uint(0x9b, 2340)),
            element(0xa0, block(3000, "2,0,Default,,0,0,0,,Very short"), uint(0x9b, 5))
        )
        return ebml + element(0x18538067, info, tracks, cluster)
    }

    private fun uint(id: Int, value: Int) = element(id, integerBytes(value))

    private fun element(id: Int, vararg contents: ByteArray): ByteArray {
        val length = contents.sumOf { it.size }
        val size = if (length < 127) byteArrayOf((0x80 or length).toByte())
            else byteArrayOf((0x40 or (length shr 8)).toByte(), length.toByte())
        return ByteArrayOutputStream().apply {
            write(integerBytes(id))
            write(size)
            contents.forEach { write(it) }
        }.toByteArray()
    }

    private fun integerBytes(value: Int): ByteArray =
        (3 downTo 0).map { (value ushr (it * 8)).toByte() }.dropWhile { it == 0.toByte() }.toByteArray()

    private fun assFormat() = Format.Builder().setSampleMimeType(MimeTypes.TEXT_SSA).build()

    private class RecordingOutput : ExtractorOutput, TrackOutput {
        lateinit var format: Format
        val samples = mutableListOf<CuesWithTiming>()
        private val pendingData = ByteArrayOutputStream()

        override fun track(id: Int, type: Int): TrackOutput {
            assertEquals(C.TRACK_TYPE_TEXT, type)
            return this
        }

        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit

        override fun format(format: Format) {
            this.format = format
        }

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
            assertEquals(0, offset)
            assertEquals(size, bytes.size)
            assertTrue(size > 0)
            samples += CueDecoder().decode(timeUs, bytes, 0, bytes.size)
            pendingData.reset()
        }
    }

    companion object {
        private val header = """
            [Script Info]
            PlayResX: 640
            PlayResY: 360
            [V4+ Styles]
            Format: Name, Fontname, Fontsize, OutlineColour, BorderStyle, Outline
            Style: Default,Header Face,42,&H00332211,1,2.5
            [Events]
            Format: Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text
        """.trimIndent()
        private const val packetFormat = "Format: Start,End,ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text"
        private val styledText =
            """{\an8\move(40,50,100,110,100,1000)\fnInline Face\3c&H332211&\3a&H32&\4c&H665544&\4a&H80&\xbord3.5\ybord1.5}Authored, text{\r} base"""
    }
}
