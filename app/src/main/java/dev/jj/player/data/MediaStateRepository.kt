package dev.jj.player.data

import android.net.Uri
import dev.jj.player.player.engine.AspectMode
import dev.jj.player.player.engine.DecoderMode
import kotlinx.coroutines.flow.Flow

class MediaStateRepository(private val dao: MediaStateDao) {

    fun observeRecent(limit: Int = 20): Flow<List<MediaStateEntity>> = dao.observeRecent(limit)

    suspend fun getState(uri: Uri): MediaStateEntity? {
        return dao.getByKey(normalizeKey(uri))
    }

    suspend fun saveProgress(
        uri: Uri,
        title: String,
        durationMs: Long,
        positionMs: Long,
        decoderMode: DecoderMode,
        aspectMode: AspectMode,
        audioTrackId: Int,
        subtitleTrackId: Int,
        playbackRate: Float,
        spuDelayUs: Long = 0L,
        audioDelayUs: Long = 0L,
        externalSubUri: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val safeDuration = durationMs.coerceAtLeast(0L)
        val safePosition = positionMs.coerceIn(0L, if (safeDuration > 0L) safeDuration else Long.MAX_VALUE)
        val finished = isConsideredFinished(safePosition, safeDuration)
        dao.upsert(
            MediaStateEntity(
                mediaKey = normalizeKey(uri),
                uriString = uri.toString(),
                title = title,
                durationMs = safeDuration,
                positionMs = if (finished) 0L else safePosition,
                finished = finished,
                lastPlayedAt = nowMs,
                decoderMode = decoderMode.name,
                aspectMode = aspectMode.name,
                audioTrackId = audioTrackId,
                subtitleTrackId = subtitleTrackId,
                playbackRate = playbackRate,
                spuDelayUs = spuDelayUs,
                audioDelayUs = audioDelayUs,
                externalSubUri = externalSubUri
            )
        )
    }

    suspend fun delete(mediaKey: String) {
        dao.deleteByKey(mediaKey)
    }

    suspend fun deleteAll() {
        dao.deleteAll()
    }

    companion object {
        private const val FINISHED_REMAINING_MS = 10_000L
        private const val FINISHED_RATIO = 0.95
        private const val RESUME_PROMPT_MIN_MS = 5_000L

        fun normalizeKey(uri: Uri): String {
            return if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                "file://${uri.path}"
            } else {
                uri.toString()
            }
        }

        fun isConsideredFinished(positionMs: Long, durationMs: Long): Boolean {
            if (durationMs <= 0L) return false
            val remaining = durationMs - positionMs
            val ratio = positionMs.toDouble() / durationMs.toDouble()
            return ratio >= FINISHED_RATIO || (durationMs > 60_000L && remaining <= FINISHED_REMAINING_MS)
        }

        fun shouldPromptResume(state: MediaStateEntity?): Boolean {
            return state != null && !state.finished && state.positionMs >= RESUME_PROMPT_MIN_MS
        }
    }
}
