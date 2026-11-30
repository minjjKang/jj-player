package dev.jj.player.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "media_state")
data class MediaStateEntity(
    @PrimaryKey val mediaKey: String,
    val uriString: String,
    val title: String,
    val durationMs: Long,
    val positionMs: Long,
    val finished: Boolean,
    val lastPlayedAt: Long,
    val decoderMode: String,
    val aspectMode: String,
    val audioTrackId: Int,
    val subtitleTrackId: Int,
    val playbackRate: Float,
    val spuDelayUs: Long = 0L,
    val audioDelayUs: Long = 0L,
    val externalSubUri: String? = null
)
