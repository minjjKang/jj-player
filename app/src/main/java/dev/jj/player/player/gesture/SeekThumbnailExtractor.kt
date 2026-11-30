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
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Extracts exact video frame thumbnails in background (`Dispatchers.IO`) via Android's
 * [MediaMetadataRetriever] using a conflated latest-wins queue so frames never get canceled mid-drag.
 */
class SeekThumbnailExtractor(scope: CoroutineScope) {

    private data class ThumbnailRequest(
        val positionMs: Long,
        val exact: Boolean
    )

    private val requestChannel = Channel<ThumbnailRequest?>(Channel.CONFLATED)
    private val _thumbnail = MutableStateFlow<Bitmap?>(null)
    val thumbnail: StateFlow<Bitmap?> = _thumbnail.asStateFlow()

    private val _supported = MutableStateFlow(false)
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    private val cache = LruCache<Long, Bitmap>(MAX_CACHE_ENTRIES)
    private val lock = Any()
    private var retriever: MediaMetadataRetriever? = null
    @Volatile
    private var released = false
    @Volatile
    private var previewCleared = true

    private val workerJob: Job = scope.launch(Dispatchers.IO) {
        while (isActive && !released) {
            val req = requestChannel.receiveCatching().getOrNull() ?: continue
            if (previewCleared) {
                _thumbnail.value = null
                continue
            }
            val bucket = req.positionMs.coerceAtLeast(0L) / BUCKET_MS
            val cacheKey = (bucket shl 1) or if (req.exact) 1L else 0L
            val cached = synchronized(cache) { cache.get(cacheKey) }
            if (cached != null) {
                if (!previewCleared) {
                    _thumbnail.value = cached
                }
                continue
            }

            val extracted = extractBitmap(bucket * BUCKET_MS, req.exact)
            if (extracted != null && !released) {
                synchronized(cache) {
                    cache.put(cacheKey, extracted)
                }
                if (!previewCleared) {
                    _thumbnail.value = extracted
                }
            }
        }
    }

    suspend fun open(
        context: Context,
        uri: Uri,
        headers: Map<String, String> = emptyMap()
    ): Boolean = withContext(Dispatchers.IO) {
        releaseRetrieverAndClear()
        if (released) return@withContext false

        val scheme = uri.scheme?.lowercase()
        val candidate = MediaMetadataRetriever()
        val configured = runCatching {
            when (scheme) {
                "file" -> {
                    val path = uri.path ?: return@runCatching false
                    candidate.setDataSource(path)
                    true
                }
                "content" -> {
                    candidate.setDataSource(context.applicationContext, uri)
                    true
                }
                "http", "https" -> {
                    candidate.setDataSource(uri.toString(), headers)
                    true
                }
                else -> false
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to open MediaMetadataRetriever for $uri", err)
        }.getOrDefault(false)

        if (!configured) {
            runCatching { candidate.release() }
            _supported.value = false
            return@withContext false
        }

        val hasVideo = runCatching {
            candidate.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null
        }.getOrDefault(true)

        if (!hasVideo) {
            runCatching { candidate.release() }
            _supported.value = false
            return@withContext false
        }

        synchronized(lock) {
            if (released) {
                runCatching { candidate.release() }
                return@withContext false
            }
            retriever?.let { old -> runCatching { old.release() } }
            retriever = candidate
        }
        _supported.value = true
        true
    }

    fun requestFrame(positionMs: Long, exact: Boolean) {
        if (released || !_supported.value) return
        previewCleared = false
        requestChannel.trySend(ThumbnailRequest(positionMs.coerceAtLeast(0L), exact))
    }

    fun clearPreview() {
        previewCleared = true
        requestChannel.trySend(null)
        _thumbnail.value = null
    }

    fun release() {
        released = true
        previewCleared = true
        requestChannel.close()
        workerJob.cancel()
        releaseRetrieverAndClear()
    }

    private fun releaseRetrieverAndClear() {
        previewCleared = true
        _thumbnail.value = null
        _supported.value = false
        synchronized(cache) {
            cache.evictAll()
        }
        synchronized(lock) {
            retriever?.let { old -> runCatching { old.release() } }
            retriever = null
        }
    }

    private fun extractBitmap(positionMs: Long, exact: Boolean): Bitmap? {
        val option = if (exact) {
            MediaMetadataRetriever.OPTION_CLOSEST
        } else {
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        }
        val timeUs = positionMs.coerceAtLeast(0L) * 1_000L
        return synchronized(lock) {
            val mmr = retriever ?: return@synchronized null
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    mmr.getScaledFrameAtTime(timeUs, option, THUMB_WIDTH, THUMB_HEIGHT)
                } else {
                    mmr.getFrameAtTime(timeUs, option)?.let(::scaleDown)
                }
            }.getOrNull()
        }
    }

    private fun scaleDown(src: Bitmap): Bitmap {
        val ratio = minOf(
            THUMB_WIDTH.toFloat() / src.width.coerceAtLeast(1),
            THUMB_HEIGHT.toFloat() / src.height.coerceAtLeast(1),
            1f
        )
        val w = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (src.height * ratio).roundToInt().coerceAtLeast(1)
        if (w == src.width && h == src.height) return src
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
