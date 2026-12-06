package dev.jj.player.player.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.inspector.frame.FrameExtractor
import dev.jj.player.player.ui.ScrubKeyframes
import java.util.NavigableMap
import java.util.PriorityQueue
import java.util.TreeMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** One media item, with a single background extraction request in flight. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class ScrubFrameCache(
    context: Context, uri: Uri, source: DataSource.Factory, durationMs: Long, width: Int, height: Int,
    keyframes: ScrubKeyframes, decoderMode: DecoderMode, initiallyPaused: Boolean
) {
    private val ready = MutableStateFlow(!initiallyPaused)
    private val frames = TreeMap<Long, ScrubFrame>()
    private val byteLimit = minOf(48L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8)
    private var bytes = 0L
    private var closed = false
    private val job: Job

    init {
        val app = context.applicationContext
        // Media3 requires each extractor to be accessed from a single application thread.
        val dispatcher = Executors.newSingleThreadExecutor { task -> Thread(task, "Scrub frame cache") }
            .asCoroutineDispatcher()
        job = CoroutineScope(dispatcher).launch {
            // Count at the smallest useful size first. Dense indices can then fit more real
            // sync frames, while sparse indices can use the available pixels per keyframe.
            val minimumScale = minOf(1.0, maxOf(320.0 / width, 180.0 / height))
            val minPixels = width.toDouble() * height * minimumScale * minimumScale
            val capacity = (byteLimit / (4.0 * minPixels)).toInt().coerceIn(2, 256)
            val lastMs = durationMs - 1
            val item = MediaItem.fromUri(uri)
            val selector = DecoderWarmup.selectorFor { decoderMode }
            val sync = ArrayDeque(scrubSyncTimes(lastMs, capacity) { keyframes.nearestMs(it) })
            val outputHeight = scrubKeyframeHeight(width, height, sync.size, byteLimit)
            val effect = Presentation.createForHeight(outputHeight)
            var detail: ArrayDeque<Long>? = null
            val detailScale = minOf(1.0, maxOf(minimumScale, 384.0 / maxOf(width, height)))
            val detailHeight = (height * detailScale).roundToInt().coerceAtLeast(1)
            val detailWidth = (width * detailScale).roundToInt().coerceAtLeast(1)
            val sourceFactory = DefaultMediaSourceFactory(source)

            suspend fun fill(queue: ArrayDeque<Long>, parameters: SeekParameters, presentation: Presentation) {
                if (queue.isEmpty()) return
                FrameExtractor.Builder(app, item)
                    .setMediaSourceFactory(sourceFactory)
                    .setMediaCodecSelector(selector)
                    .setSeekParameters(parameters)
                    .setEffects(listOf(presentation))
                    .build().use { extractor ->
                        while (queue.isNotEmpty() && ready.value) {
                            currentCoroutineContext().ensureActive()
                            val pending = extractor.getFrame(queue.first())
                            val decoded = try {
                                runInterruptible(Dispatchers.IO) { pending.get(5, TimeUnit.SECONDS) }
                            } finally {
                                pending.cancel(false)
                            }
                            decoded.bitmap.prepareToDraw()
                            store(ScrubFrame(decoded.presentationTimeMs, decoded.bitmap))
                            queue.removeFirst()
                        }
                    }
            }

            try {
                ready.mapLatest { allowed ->
                    if (allowed) {
                        fill(sync, SeekParameters.CLOSEST_SYNC, effect)
                        if (sync.isEmpty() && ready.value) {
                            val queue = detail ?: run {
                                // The worker is the sole writer while extraction is active.
                                // Snapshot under the lock, then plan gaps off the lookup path.
                                val (positions, freeBytes) = synchronized(frames) {
                                    frames.keys.toList() to (byteLimit - bytes)
                                }
                                val remaining = (freeBytes / (detailWidth * detailHeight * 4L))
                                    .coerceIn(0, 256).toInt()
                                ArrayDeque(refineSamples(lastMs, positions, remaining))
                            }.also { detail = it }
                            fill(queue, SeekParameters.EXACT, Presentation.createForHeight(detailHeight))
                        }
                    }
                    detail?.isEmpty() == true
                }.first { complete -> complete }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.d("JJScrubCache", "Frame extraction stopped", failure)
            }
        }
        job.invokeOnCompletion { dispatcher.close() }
    }

    fun setPaused(paused: Boolean) {
        ready.value = !paused
    }

    private fun store(frame: ScrubFrame) = synchronized(frames) {
        if (closed || frames.containsKey(frame.positionMs) || bytes + frame.bitmap.allocationByteCount > byteLimit) {
            return@synchronized
        }
        frames[frame.positionMs] = frame
        bytes += frame.bitmap.allocationByteCount
    }

    fun nearest(targetMs: Long, maxDistanceMs: Long): ScrubFrame? = synchronized(frames) {
        frames.nearestFrame(targetMs, maxDistanceMs)
    }

    fun close() {
        job.cancel()
        synchronized(frames) {
            closed = true
            frames.clear()
            bytes = 0
        }
    }
}

internal fun scrubKeyframeHeight(width: Int, height: Int, count: Int, budgetBytes: Long): Int {
    // Use at most half the cache for sync frames when possible, leaving room for gap filling.
    val pixelsPerFrame = budgetBytes / (8.0 * count.coerceAtLeast(1))
    val affordableHeight = sqrt(pixelsPerFrame * height / width).toInt()
    val minimumHeight = maxOf(180, kotlin.math.ceil(320.0 * height / width).toInt())
    return minOf(height, maxOf(minimumHeight, minOf(480, affordableHeight)))
}

internal fun <T> NavigableMap<Long, T>.nearestFrame(targetMs: Long, windowMs: Long): T? {
    val before = floorEntry(targetMs)
    val after = ceilingEntry(targetMs)
    val nearest = when {
        before == null -> after
        after == null || targetMs - before.key <= after.key - targetMs -> before
        else -> after
    }
    return nearest?.takeIf { abs(targetMs - it.key) <= windowMs }?.value
}

// Visit both ends and progressively bisect the timeline so even a partial warm-up covers it.
internal fun scrubSampleTimes(lastMs: Long, count: Int): List<Long> =
    listOf(0L, lastMs) + refineSamples(lastMs, emptyList(), count - 2)

// Bisect only intervals whose endpoints map to different sync samples. A fixed grid
// can miss a cluster around a scene change, even with fewer keyframes than cache slots.
internal fun scrubSyncTimes(lastMs: Long, count: Int, nearest: (Long) -> Long?): List<Long> {
    val first = nearest(0) ?: return scrubSampleTimes(lastMs, count)
    val last = nearest(lastMs) ?: return scrubSampleTimes(lastMs, count)
    data class Interval(val start: Long, val end: Long, val first: Long, val last: Long)
    val intervals = ArrayDeque<Interval>()
    intervals.add(Interval(0, lastMs, first, last))
    val samples = linkedSetOf(first, last)
    while (samples.size < count && intervals.isNotEmpty()) {
        val interval = intervals.removeFirst()
        if (interval.first == interval.last || interval.end - interval.start < 2) continue
        val mid = interval.start + (interval.end - interval.start) / 2
        val sample = nearest(mid) ?: continue
        samples.add(sample)
        if (sample != interval.first) intervals.add(Interval(interval.start, mid, interval.first, sample))
        if (sample != interval.last) intervals.add(Interval(mid, interval.end, sample, interval.last))
    }
    return samples.toList()
}

private fun refineSamples(lastMs: Long, existing: Collection<Long>, count: Int): List<Long> {
    val gaps = PriorityQueue(compareByDescending<LongRange> { it.last - it.first }.thenBy { it.first })
    (existing + listOf(0L, lastMs)).distinct().sorted().zipWithNext { a, b -> gaps.add(a..b) }
    return buildList {
        while (size < count && gaps.isNotEmpty()) {
            val gap = gaps.remove()
            val middle = gap.first + (gap.last - gap.first) / 2
            if (middle <= gap.first) break
            add(middle)
            gaps.add(gap.first..middle)
            gaps.add(middle..gap.last)
        }
    }
}
