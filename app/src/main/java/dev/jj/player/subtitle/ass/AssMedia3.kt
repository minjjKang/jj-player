package dev.jj.player.subtitle.ass

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.SubtitleTranscodingExtractorOutput
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.TreeMap

@OptIn(UnstableApi::class)
internal object AssCuePayload {
    private const val marker = "\u0000JJ-ASS/1\n"

    // Cue serializes plain text through both extractors and TextRenderer. Android spans cannot
    // carry arbitrary style objects through this boundary.
    fun encode(dialogue: AssDialogue): Cue = Cue.Builder()
        .setText(marker + Json.encodeToString(AssDialogue.serializer(), dialogue))
        .setZIndex(dialogue.layer)
        .build()

    fun decode(cue: Cue): AssDialogue? {
        val text = cue.text as? String ?: cue.text?.toString() ?: return null
        if (!text.startsWith(marker)) return null
        return try {
            Json.decodeFromString(AssDialogue.serializer(), text.substring(marker.length))
        } catch (_: SerializationException) {
            null
        }
    }
}

@OptIn(UnstableApi::class)
internal class AssMedia3Parser(
    private val fontSource: String?,
    initializationData: List<ByteArray> = emptyList(),
    private val onScript: ((ByteArray) -> Unit)? = null,
    private val onChunk: ((MatroskaAssChunk) -> Unit)? = null,
    private val sampleTimeUs: () -> Long = { 0L }
) : SubtitleParser {
    private val embeddedColumns = initializationData.getOrNull(0)?.let {
        AssParser.format(it.decodeToString().substringAfter(':'))
    }
    private val embeddedParser = initializationData.getOrNull(1)?.let {
        AssParser(fontSource).apply { parseScript(it.decodeToString()) }
    }

    override fun getCueReplacementBehavior(): Int = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        if (length == 0) return
        val text = decode(data, offset, length)
        if (embeddedParser != null && embeddedColumns != null) {
            // MatroskaExtractor 1.11.1 encodes BlockDuration in Dialogue's end time.
            // It skips blocks with no BlockDuration before they can reach this parser.
            val sampleTime = sampleTimeUs()
            if (onChunk != null) MatroskaAssChunk.parse(text, sampleTime)?.let(onChunk)
            val dialogue = embeddedParser.parseMatroska(text, sampleTime, embeddedColumns) ?: return
            output.accept(
                CuesWithTiming(
                    listOf(AssCuePayload.encode(dialogue)),
                    dialogue.startUs - sampleTime,
                    dialogue.endUs - dialogue.startUs
                )
            )
            return
        }

        // The standalone extractor seeks to the last sample before the requested time. Put all
        // concurrently visible lines in each interval so a seek also restores older overlaps.
        onScript?.let {
            val utf16 = length >= 2 && data[offset].toInt() in -2..-1 && data[offset + 1].toInt() in -2..-1
            it(if (utf16) text.encodeToByteArray() else data.copyOfRange(offset, offset + length))
        }
        val boundaries = TreeMap<Long, Changes>()
        AssParser(fontSource).parseScript(text).forEachIndexed { index, dialogue ->
            boundaries.getOrPut(dialogue.startUs, ::Changes).starts += index to AssCuePayload.encode(dialogue)
            boundaries.getOrPut(dialogue.endUs, ::Changes).ends += index
        }
        val active = sortedMapOf<Int, Cue>()
        val before = mutableListOf<CuesWithTiming>()
        boundaries.forEach { (time, changes) ->
            changes.ends.forEach(active::remove)
            active.putAll(changes.starts)
            val end = boundaries.higherKey(time)
            if (end != null && active.isNotEmpty()) {
                val sample = CuesWithTiming(active.values.toList(), time, end - time)
                if (outputOptions.startTimeUs == C.TIME_UNSET || end > outputOptions.startTimeUs) {
                    output.accept(sample)
                } else if (outputOptions.outputAllCues) {
                    before += sample
                }
            }
        }
        before.forEach(output::accept)
    }

    private fun decode(data: ByteArray, offset: Int, length: Int): String {
        val charset = if (length >= 2 &&
            ((data[offset].toInt() == -2 && data[offset + 1].toInt() == -1) ||
                (data[offset].toInt() == -1 && data[offset + 1].toInt() == -2))
        ) Charsets.UTF_16 else Charsets.UTF_8
        return String(data, offset, length, charset).removePrefix("\uFEFF")
    }

    private class Changes {
        val starts = mutableListOf<Pair<Int, Cue>>()
        val ends = mutableListOf<Int>()
    }
}

internal data class MatroskaAssChunk(val bytes: ByteArray, val startMs: Long, val durationMs: Long) {
    companion object {
        fun parse(sample: String, sampleUs: Long): MatroskaAssChunk? {
            val packet = sample.substringBefore('\u0000')
            var start = 0L
            var duration = 3_000L
            var payload = packet
            if (packet.startsWith("Dialogue:", ignoreCase = true)) {
                val first = packet.indexOf(',')
                val second = packet.indexOf(',', first + 1)
                if (first < 9 || second < 0) return null
                start = AssParser.timeUs(packet.substring(9, first))?.div(1000) ?: return null
                val end = AssParser.timeUs(packet.substring(first + 1, second))?.div(1000)
                if (end != null) {
                    if (end < start) return null
                    duration = (end - start).coerceAtLeast(10L)
                }
                payload = packet.substring(second + 1)
            }
            if (payload.substringBefore(',').toIntOrNull() == null) return null
            return MatroskaAssChunk(payload.encodeToByteArray(), sampleUs / 1000 + start, duration)
        }
    }
}

internal interface EmbeddedAssSink {
    fun header(key: String, bytes: ByteArray)
    fun chunk(key: String, sample: MatroskaAssChunk)
}

/** Leave Matroska ASS packets intact until their sample timestamp is available to our parser. */
@OptIn(UnstableApi::class)
internal object NonAssSubtitleParserFactory : SubtitleParser.Factory by DefaultSubtitleParserFactory() {
    private val defaults = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean =
        format.sampleMimeType != MimeTypes.TEXT_SSA && defaults.supportsFormat(format)
}

@OptIn(UnstableApi::class)
internal class EmbeddedAssExtractorOutput private constructor(
    private val factory: Factory,
    output: ExtractorOutput
) : ForwardingExtractorOutput(SubtitleTranscodingExtractorOutput(output, factory)) {
    constructor(output: ExtractorOutput, sink: EmbeddedAssSink? = null) : this(Factory(sink), output)

    override fun track(id: Int, type: Int): TrackOutput {
        val track = super.track(id, type)
        if (type != C.TRACK_TYPE_TEXT) return track
        return object : ForwardingTrackOutput(track) {
            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?
            ) {
                // Media3 calls the parser synchronously inside this method.
                factory.sampleTimeUs = timeUs
                super.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            }
        }
    }

    private class Factory(private val sink: EmbeddedAssSink?) : SubtitleParser.Factory {
        var sampleTimeUs = 0L

        override fun supportsFormat(format: Format) = format.sampleMimeType == MimeTypes.TEXT_SSA

        override fun getCueReplacementBehavior(format: Format) = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE

        override fun create(format: Format): SubtitleParser {
            val key = format.id
            val header = format.initializationData.getOrNull(1)
            val forward: ((MatroskaAssChunk) -> Unit)? = if (sink != null && key != null && header != null) {
                sink.header(key, header)
                fun(sample: MatroskaAssChunk) = sink.chunk(key, sample)
            } else null
            return AssMedia3Parser(null, format.initializationData, onChunk = forward) { sampleTimeUs }
        }
    }
}
