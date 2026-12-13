package de.bauphoto.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SiteDao {
    @Upsert suspend fun upsert(s: Site)

    @Query("SELECT * FROM Site ORDER BY name") suspend fun all(): List<Site>

    @Query("SELECT * FROM Site ORDER BY name") fun observeAll(): Flow<List<Site>>

    @Query("SELECT * FROM Site WHERE pendingCreate = 1") suspend fun pending(): List<Site>

    @Query("SELECT * FROM Site WHERE id = :id") suspend fun byId(id: String): Site?

    /** Marks a site as used at [time] unless it already has a newer use. */
    @Query("UPDATE Site SET lastUsedAt = MAX(lastUsedAt, :time) WHERE id = :id")
    suspend fun touch(id: String, time: Long)

    /** Removes synced sites that no longer exist remotely; never touches pending ones. */
    @Query("DELETE FROM Site WHERE pendingCreate = 0 AND id NOT IN (:ids)")
    suspend fun deleteSyncedNotIn(ids: List<String>)
}

@Dao
interface MediaDao {
    @Insert suspend fun insert(m: MediaItem): Long

    @Update suspend fun update(m: MediaItem)

    @Query("SELECT * FROM MediaItem WHERE id = :id") suspend fun byId(id: Long): MediaItem?

    @Query("SELECT * FROM MediaItem WHERE status IN ('QUEUED','UPLOADING','FAILED') AND siteId IS NOT NULL ORDER BY capturedAt")
    suspend fun uploadable(): List<MediaItem>

    /** Everything not yet uploaded, newest first. */
    @Query("SELECT * FROM MediaItem WHERE status != 'DONE' ORDER BY capturedAt DESC")
    fun observeQueue(): Flow<List<MediaItem>>
}
