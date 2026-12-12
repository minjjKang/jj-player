package dev.jj.player.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.util.TreeMap

internal object ExoSubtitleSupport {
    @OptIn(UnstableApi::class)
    fun selectedAssKey(tracks: Tracks, disabled: Boolean): String? {
        if (disabled) return null
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            val index = (0 until group.length).firstOrNull(group::isTrackSelected) ?: continue
            val format = group.getTrackFormat(index)
            return format.id.takeIf { format.codecs == MimeTypes.TEXT_SSA || format.sampleMimeType == MimeTypes.TEXT_SSA }
        }
        return null
    }

    private val mimeByExtension = mapOf(
        "ass" to MimeTypes.TEXT_SSA,
        "ssa" to MimeTypes.TEXT_SSA,
        "srt" to MimeTypes.APPLICATION_SUBRIP,
        "vtt" to MimeTypes.TEXT_VTT,
        "ttml" to MimeTypes.APPLICATION_TTML,
        "xml" to MimeTypes.APPLICATION_TTML
    )

    fun mimeTypeFor(uri: Uri): String? {
        val name = uri.lastPathSegment ?: uri.path ?: return null
        val ext = name.substringAfterLast('.', "").lowercase()
        return mimeByExtension[ext]
    }

    fun canHandleAll(uris: Collection<Uri>): Boolean = uris.all { mimeTypeFor(it) != null }

    fun labelFor(playbackUri: Uri, sourceUri: Uri? = null, displayName: String? = null, index: Int = 0): String {
        val candidate = displayName?.takeIf { it.isNotBlank() }
            ?: sourceUri?.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: playbackUri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        return candidate ?: "Subtitle ${index + 1}"
    }
}

@OptIn(UnstableApi::class)
internal class DelayedSubtitleExtractor(
    parser: SubtitleParser,
    format: Format,
    private val delayUsProvider: () -> Long
) : SubtitleExtractor(parser, format) {
    override fun seek(position: Long, timeUs: Long) {
        val delayUs = delayUsProvider()
        val adjusted = if (delayUs > 0L) (timeUs - delayUs).coerceAtLeast(0L) else timeUs
        super.seek(position, adjusted)
    }
}

/**
 * Slices overlapping text subtitle cues into non-overlapping concurrent intervals so seeking
 * into the middle of overlapping cues (e.g. SubRip) always restores every active cue.
 */
@OptIn(UnstableApi::class)
internal class OverlappingSubtitleParser(
    private val delegate: SubtitleParser
) : SubtitleParser {
    override fun getCueReplacementBehavior(): Int = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE

    override fun reset() = delegate.reset()

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        val collected = mutableListOf<CuesWithTiming>()
        var ordered = true
        var hasOverlap = false
        var previousStartUs = Long.MIN_VALUE
        var maxEndUs = Long.MIN_VALUE
        delegate.parse(data, offset, length, SubtitleParser.OutputOptions.allCues()) { sample ->
            collected += sample
            if (sample.isTimed()) {
                if (sample.startTimeUs < previousStartUs) ordered = false
                if (sample.startTimeUs < maxEndUs) hasOverlap = true
                previousStartUs = sample.startTimeUs
                maxEndUs = maxOf(maxEndUs, sample.startTimeUs + sample.durationUs)
            }
        }
        if (!hasOverlap) {
            emitFiltered(collected, outputOptions, output)
            return
        }

        val (timed, untimed) = collected.partition { it.isTimed() }
        val merged = ArrayList<CuesWithTiming>(collected.size)
        if (!ordered) {
            // Keep author order within simultaneous cues even for out-of-order files.
            mergeIntervals(timed, merged)
        } else {
            // A single overlap should not require indexing and rebuilding the entire movie.
            var first = 0
            while (first < timed.size) {
                val sample = timed[first]
                var endUs = sample.startTimeUs + sample.durationUs
                var next = first + 1
                while (next < timed.size && timed[next].startTimeUs < endUs) {
                    val other = timed[next++]
                    endUs = maxOf(endUs, other.startTimeUs + other.durationUs)
                }
                if (next == first + 1) {
                    if (sample.cues.isNotEmpty()) merged += sample
                } else {
                    mergeIntervals(timed.subList(first, next), merged)
                }
                first = next
            }
        }
        merged.addAll(untimed)
        emitFiltered(merged, outputOptions, output)
    }

    private fun CuesWithTiming.isTimed() = startTimeUs != C.TIME_UNSET && durationUs > 0L

    private fun mergeIntervals(timed: List<CuesWithTiming>, merged: MutableList<CuesWithTiming>) {
        // Bilingual subtitles often share exact start and end times.
        val first = timed.first()
        if (timed.all { it.startTimeUs == first.startTimeUs && it.durationUs == first.durationUs }) {
            val cues = timed.flatMap { it.cues }
            if (cues.isNotEmpty()) merged += CuesWithTiming(cues, first.startTimeUs, first.durationUs)
            return
        }

        val boundaries = TreeMap<Long, Changes>()
        var nextId = 0
        for (sample in timed) {
            val startUs = sample.startTimeUs
            val endUs = startUs + sample.durationUs
            for (cue in sample.cues) {
                val id = nextId++
                boundaries.getOrPut(startUs, ::Changes).starts += id to cue
                boundaries.getOrPut(endUs, ::Changes).ends += id
            }
        }

        val active = sortedMapOf<Int, Cue>()
        boundaries.forEach { (timeUs, changes) ->
            changes.ends.forEach(active::remove)
            active.putAll(changes.starts)
            val nextTimeUs = boundaries.higherKey(timeUs)
            if (nextTimeUs != null && active.isNotEmpty()) {
                merged += CuesWithTiming(active.values.toList(), timeUs, nextTimeUs - timeUs)
            }
        }
    }

    private fun emitFiltered(
        samples: List<CuesWithTiming>,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        val startTimeUs = outputOptions.startTimeUs
        if (startTimeUs == C.TIME_UNSET) {
            samples.forEach(output::accept)
            return
        }
        val before = mutableListOf<CuesWithTiming>()
        for (sample in samples) {
            val endUs = if (sample.startTimeUs != C.TIME_UNSET && sample.durationUs != C.TIME_UNSET) {
                sample.startTimeUs + sample.durationUs
            } else {
                Long.MAX_VALUE
            }
            if (endUs > startTimeUs) {
                output.accept(sample)
            } else if (outputOptions.outputAllCues) {
                before += sample
            }
        }
        before.forEach(output::accept)
    }

    private class Changes {
        val starts = mutableListOf<Pair<Int, Cue>>()
        val ends = mutableListOf<Int>()
    }
}
