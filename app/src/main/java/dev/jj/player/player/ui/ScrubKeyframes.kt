package dev.jj.player.player.ui

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackAwareSeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import dev.jj.player.media.HttpPageCache
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** Shares a media item's video sync-sample index between its preview and seek controls. */
@OptIn(UnstableApi::class)
internal class ScrubKeyframes(
    private val delegate: ExtractorsFactory = DefaultExtractorsFactory(),
    private val matroskaOutput: ((ExtractorOutput) -> ExtractorOutput)? = null,
    private val onInitialTrackFormat: ((Int, Format) -> Unit)? = null,
    private val onSeekMap: ((ScrubKeyframes) -> Unit)? = null
) : ExtractorsFactory by delegate {
    private data class Index(val map: SeekMap, val videoTracks: List<Int>)

    @Volatile
    private var index: Index? = null

    data class SyncSamples(val precedingMs: Long, val nearestMs: Long, val followingMs: Long)

    fun nearestMs(positionMs: Long, videoTrack: Int = 0) = samples(positionMs, videoTrack)?.nearestMs

    fun samples(positionMs: Long, videoTrack: Int = 0): SyncSamples? {
        val current = index ?: return null
        val trackId = current.videoTracks.getOrNull(videoTrack) ?: return null
        val timeUs = positionMs * 1_000L
        val points = if (current.map is TrackAwareSeekMap) {
            if (!current.map.isSeekable(trackId)) return null
            current.map.getSeekPoints(timeUs, trackId)
        } else {
            if (!current.map.isSeekable) return null
            current.map.getSeekPoints(timeUs)
        }
        val before = points.first.timeUs
        val after = points.second.timeUs
        val nearest = if (timeUs - before <= after - timeUs) before else after
        // Round up so a millisecond seek never falls just before the chosen sync sample.
        return SyncSamples((before + 999L) / 1_000L, (nearest + 999L) / 1_000L, (after + 999L) / 1_000L)
    }

    fun seekOffset(positionMs: Long, fast: Boolean): Long? {
        val current = index ?: return null
        val timeUs = positionMs.coerceIn(0L, Long.MAX_VALUE / 1_000L) * 1_000L
        val points = current.map.getSeekPoints(timeUs)
        return if (fast && points.second.timeUs - timeUs < timeUs - points.first.timeUs) {
            points.second.position
        } else points.first.position
    }

    fun seekRange(positionMs: Long, fast: Boolean): LongRange? {
        if (fast) return seekOffset(positionMs, fast = true)?.let { it..it }
        val current = index ?: return null
        val timeUs = positionMs.coerceIn(0L, Long.MAX_VALUE / 1_000L) * 1_000L
        val points = current.map.getSeekPoints(timeUs)
        val start = points.first.position
        val maxSpan = HttpPageCache.MAX_SEEK_RANGE_BYTES - 1L
        val limit = start + minOf(maxSpan, Long.MAX_VALUE - start)
        val end = if (points.second.position > start) points.second.position else {
            nextClusterOffset(current.map, timeUs, start) ?: limit
        }
        return start..end.coerceIn(start, limit)
    }

    internal fun nextClusterOffset(map: SeekMap, timeUs: Long, start: Long): Long? {
        var low = timeUs
        var high = map.durationUs
        if (high <= low || map.getSeekPoints(high).second.position <= start) return null
        // Several Matroska cues can share a cluster. Locate its successor in O(log duration).
        while (high - low > 1) {
            val mid = low + (high - low) / 2
            if (map.getSeekPoints(mid).second.position > start) high = mid else low = mid
        }
        return map.getSeekPoints(high).second.position
    }

    fun sampleOffsets(): List<Long> {
        val current = index ?: return emptyList()
        val duration = current.map.durationUs
        if (duration <= 0 || !current.map.isSeekable) return emptyList()
        // Breadth-first midpoints cover distant parts of the timeline first. Stop at
        // the pinned-page budget, or when both ends of an interval share a seek point.
        val intervals = ArrayDeque<LongRange>()
        intervals.add(0L until duration)
        val offsets = linkedSetOf<Long>()
        while (intervals.isNotEmpty() && offsets.size < 64) {
            val interval = intervals.removeFirst()
            val mid = interval.first + (interval.last - interval.first) / 2
            val offset = current.map.getSeekPoints(mid).first.position
            offsets.add(offset)
            if (mid > interval.first && current.map.getSeekPoints(interval.first).first.position != offset) {
                intervals.add(interval.first until mid)
            }
            if (mid < interval.last && current.map.getSeekPoints(interval.last).first.position != offset) {
                intervals.add(mid + 1..interval.last)
            }
        }
        return offsets.toList()
    }

    override fun createExtractors(): Array<Extractor> = observe(delegate.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        observe(delegate.createExtractors(uri, responseHeaders))

    private fun observe(extractors: Array<Extractor>): Array<Extractor> = Array(extractors.size) { i ->
        val extractor = extractors[i]
        if (extractor is Mp4Extractor || extractor is MatroskaExtractor) {
            object : ForwardingExtractor(extractor) {
                override fun init(output: ExtractorOutput) {
                    val observedOutput = object : ForwardingExtractorOutput(output) {
                        private val videoTracks = mutableListOf<Int>()
                        private var firstAudioId: Int? = null

                        override fun track(id: Int, type: Int): TrackOutput {
                            if (type == C.TRACK_TYPE_VIDEO && id !in videoTracks) videoTracks += id
                            if (type == C.TRACK_TYPE_AUDIO && firstAudioId == null) firstAudioId = id
                            val track = super.track(id, type)
                            val primary = when (type) {
                                C.TRACK_TYPE_VIDEO -> id == videoTracks.first()
                                C.TRACK_TYPE_AUDIO -> id == firstAudioId
                                else -> false
                            }
                            if (!primary || onInitialTrackFormat == null) return track
                            return object : ForwardingTrackOutput(track) {
                                override fun format(format: Format) {
                                    super.format(format)
                                    onInitialTrackFormat.invoke(type, format)
                                }
                            }
                        }

                        override fun seekMap(seekMap: SeekMap) {
                            val exact = if (seekMap is TrackAwareSeekMap) !seekMap.isEstimated else seekMap.isSeekable
                            if (exact && seekMap.isSeekable && videoTracks.isNotEmpty()) {
                                val first = index == null
                                index = Index(seekMap, videoTracks.toList())
                                if (first) onSeekMap?.invoke(this@ScrubKeyframes)
                            }
                            super.seekMap(seekMap)
                        }
                    }
                    super.init(
                        if (extractor is MatroskaExtractor && matroskaOutput != null) matroskaOutput.invoke(observedOutput)
                        else observedOutput
                    )
                }
            }
        } else extractor
    }

    /** Reads container headers on the IO dispatcher when the preview has not supplied an index. */
    suspend fun loadIfNeeded(context: Context, uri: Uri, userAgent: String?, referer: String?) {
        val network = uri.scheme == "http" || uri.scheme == "https"
        if (index != null || (!network && uri.scheme != "file" && uri.scheme != "content") ||
            uri.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true
        ) return
        val http = DefaultHttpDataSource.Factory().setUserAgent(userAgent)
        if (!referer.isNullOrBlank()) http.setDefaultRequestProperties(mapOf("Referer" to referer))
        val source = DefaultDataSource.Factory(context, http).createDataSource()
        val extractor = BundledExtractorsAdapter(ExtractorsFactory {
            val subtitles = SubtitleParser.Factory.UNSUPPORTED
            observe(arrayOf(Mp4Extractor(subtitles), MatroskaExtractor(subtitles)))
        })
        val discard = DiscardingTrackOutput()
        var gotMap = false
        val output = object : ExtractorOutput {
            override fun track(id: Int, type: Int) = discard
            override fun endTracks() = Unit
            override fun seekMap(seekMap: SeekMap) {
                gotMap = true
            }
        }
        val jobContext = currentCoroutineContext()
        var bytesLeft = 16 * 1024 * 1024
        val reader = DataReader { buffer, offset, count ->
            jobContext.ensureActive()
            if (bytesLeft == 0) throw IOException("Seek index exceeds header read budget")
            val read = source.read(buffer, offset, minOf(count, bytesLeft))
            if (read > 0) bytesLeft -= read
            read
        }
        val next = PositionHolder()
        try {
            while (index == null && !gotMap) {
                jobContext.ensureActive()
                val start = next.position
                val spec = DataSpec.Builder().setUri(uri)
                val requestRange = network && start > 0
                if (requestRange) {
                    // Avoid downloading the whole prefix on HTTP servers that ignore Range.
                    spec.setHttpRequestHeaders(mapOf("Range" to "bytes=$start-"))
                } else {
                    spec.setPosition(start)
                }
                try {
                    val length = source.open(spec.build())
                    if (requestRange) {
                        val range = source.responseHeaders.entries.firstOrNull {
                            it.key.equals("Content-Range", ignoreCase = true)
                        }?.value?.firstOrNull()
                        if (range?.startsWith("bytes $start-", ignoreCase = true) != true) break
                    }
                    val end = if (length == C.LENGTH_UNSET.toLong()) length else start + length
                    extractor.init(reader, uri, source.responseHeaders, start, end, output)
                    var result = Extractor.RESULT_CONTINUE
                    while (result == Extractor.RESULT_CONTINUE && index == null && !gotMap) {
                        result = extractor.read(next)
                    }
                    if (result != Extractor.RESULT_SEEK) break
                } finally {
                    source.close()
                }
            }
        } catch (_: IOException) {
            // Streams without a readable video index keep continuous seeking.
        } catch (_: RuntimeException) {
            // Providers can revoke access and native extractors may reject malformed headers.
            jobContext.ensureActive()
        } finally {
            extractor.release()
        }
    }
}
