package dev.jj.player.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaStateDao {

    @Query("SELECT * FROM media_state ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 20): Flow<List<MediaStateEntity>>

    @Query("SELECT * FROM media_state WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun getByKey(mediaKey: String): MediaStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaStateEntity)

    @Query("DELETE FROM media_state WHERE mediaKey = :mediaKey")
    suspend fun deleteByKey(mediaKey: String)

    @Query("DELETE FROM media_state")
    suspend fun deleteAll()
}
