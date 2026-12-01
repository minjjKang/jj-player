package dev.jj.player.player.gesture

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Opens the preview decoder on demand and keeps its lifetime on the IO worker. */
class SeekThumbnailExtractor(
    scope: CoroutineScope,
    context: Context,
    private val uri: Uri,
    private val headers: Map<String, String>
) {
    private data class ThumbnailRequest(val generation: Long, val positionMs: Long, val exact: Boolean)

    private val appContext = context.applicationContext
    private val requests = Channel<ThumbnailRequest?>(Channel.CONFLATED)
    private val previewLock = Any()
    private var generation = 0L
    private var released = false
    private val _thumbnail = MutableStateFlow<Bitmap?>(null)
    val thumbnail: StateFlow<Bitmap?> = _thumbnail.asStateFlow()

    private val workerJob = scope.launch(Dispatchers.IO) {
        val cache = LruCache<Long, Bitmap>(MAX_CACHE_ENTRIES)
        var retriever: MediaMetadataRetriever? = null
        var retrieverGeneration: Long? = null
        try {
            for (request in requests) {
                if (!isActive) break
                if (request?.generation != retrieverGeneration) {
                    retriever?.let { runCatching { it.release() } }
                    retriever = null
                    retrieverGeneration = null
                }
                if (request == null || !isCurrent(request)) continue

                val bucket = request.positionMs / BUCKET_MS
                val cacheKey = (bucket shl 1) or if (request.exact) 1L else 0L
                val cached = cache.get(cacheKey)
                if (cached != null) {
                    publish(request, cached)
                    continue
                }

                if (retrieverGeneration == null) {
                    retrieverGeneration = request.generation
                    retriever = openRetriever()
                }
                if (!isCurrent(request)) continue
                val frame = retriever?.let { extractBitmap(it, bucket * BUCKET_MS, request.exact) }
                if (frame != null) {
                    cache.put(cacheKey, frame)
                    publish(request, frame)
                }
            }
        } finally {
            retriever?.let { runCatching { it.release() } }
        }
    }

    fun requestFrame(positionMs: Long, exact: Boolean) {
        synchronized(previewLock) {
            if (released) return
            requests.trySend(ThumbnailRequest(generation, positionMs.coerceAtLeast(0L), exact))
        }
    }

    fun clearPreview() {
        synchronized(previewLock) {
            generation++
            _thumbnail.value = null
            requests.trySend(null)
        }
    }

    fun release() {
        synchronized(previewLock) {
            released = true
            _thumbnail.value = null
            requests.close()
        }
        workerJob.cancel()
    }

    private fun isCurrent(request: ThumbnailRequest): Boolean = synchronized(previewLock) {
        !released && request.generation == generation
    }

    private fun publish(request: ThumbnailRequest, bitmap: Bitmap) {
        synchronized(previewLock) {
            if (!released && request.generation == generation) {
                _thumbnail.value = bitmap
            }
        }
    }

    private fun openRetriever(): MediaMetadataRetriever? {
        val candidate = runCatching { MediaMetadataRetriever() }.getOrNull() ?: return null
        val configured = runCatching {
            when (uri.scheme?.lowercase()) {
                "file" -> candidate.setDataSource(uri.path ?: return@runCatching false)
                "content" -> candidate.setDataSource(appContext, uri)
                "http", "https" -> candidate.setDataSource(uri.toString(), headers)
                else -> return@runCatching false
            }
            true
        }.onFailure { Log.w(TAG, "Failed to open seek thumbnail source", it) }.getOrDefault(false)

        if (!configured) {
            runCatching { candidate.release() }
            return null
        }
        return candidate
    }

    private fun extractBitmap(retriever: MediaMetadataRetriever, positionMs: Long, exact: Boolean): Bitmap? {
        val option = if (exact) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val timeUs = positionMs * 1_000L
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(timeUs, option, THUMB_WIDTH, THUMB_HEIGHT)
            } else {
                retriever.getFrameAtTime(timeUs, option)?.let(::scaleDown)
            }
        }.getOrNull()
    }

    private fun scaleDown(src: Bitmap): Bitmap {
        val ratio = minOf(THUMB_WIDTH.toFloat() / src.width, THUMB_HEIGHT.toFloat() / src.height)
        val w = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (src.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    companion object {
        private const val TAG = "SeekThumbnailExtractor"
        private const val BUCKET_MS = 100L
        private const val MAX_CACHE_ENTRIES = 24
        private const val THUMB_WIDTH = 320
        private const val THUMB_HEIGHT = 180
    }
}
