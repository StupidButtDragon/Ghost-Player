package org.imdtv.iptvtv.data.downloads

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.imdtv.iptvtv.data.model.Kind

enum class DownloadStatus { WAITING, RUNNING, PAUSED, DONE, FAILED }

/** Why a download failed. */
enum class DownloadFault { SPACE, REFUSED, LOST, UNSUPPORTED, WRITE, /** The drive is out, or the folder gone. */ PLACE }

/**
 * A film or episode saved to watch without the internet. No foreign keys: the file is the user's, and stays when its playlist or title goes.
 * Every profile sees the same downloads, but a child only those from categories open to them ([DownloadDao.observe]).
 */
@Entity(tableName = "download", indices = [Index(value = ["providerId", "kind", "itemId", "episode"], unique = true)])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: Long, val kind: Kind, /** The movie or series row. */ val itemId: Long, /** The episode's remoteId; "" = a film. */ val episode: String,
    /** The film's or series' name. */ val name: String,
    val season: Int? = null, val number: Int? = null, val episodeTitle: String? = null,
    val poster: String?,
    /** As saved in the playlist: the login is a placeholder. */
    val url: String,
    /** The file's path, or its content:// address in a folder the user picked; null = not started. */
    val location: String? = null,
    val status: DownloadStatus = DownloadStatus.WAITING, val fault: DownloadFault? = null,
    val bytes: Long = 0, /** null = the server doesn't say. */ val total: Long? = null,
    val addedAt: Long,
) {
    val percent: Int? get() = total?.takeIf { it > 0 }?.let { (bytes * 100 / it).toInt().coerceIn(0, 100) }
}

@Dao
interface DownloadDao {
    /** Those still to come first, in their turn; then the finished ones, newest first. */
    @Query("""SELECT * FROM download d WHERE NOT EXISTS (SELECT 1 FROM profile WHERE active = 1 AND kids = 1) OR EXISTS (SELECT 1 FROM category c
              WHERE c.id = CASE d.kind WHEN 'MOVIE' THEN (SELECT categoryId FROM movie WHERE id = d.itemId) ELSE (SELECT categoryId FROM series WHERE id = d.itemId) END
                AND c.blocked = 0 AND c.parentalLock = 0) ORDER BY status = 'DONE', CASE WHEN status = 'DONE' THEN -addedAt ELSE id END""") fun observe(): Flow<List<DownloadEntity>>
    @Query("SELECT * FROM download WHERE id = :id") fun observeOne(id: Long): Flow<DownloadEntity?>
    @Query("SELECT * FROM download WHERE id = :id") suspend fun get(id: Long): DownloadEntity?
    @Query("SELECT * FROM download WHERE providerId = :providerId AND kind = :kind AND itemId = :itemId AND episode = :episode")
    suspend fun find(providerId: Long, kind: Kind, itemId: Long, episode: String): DownloadEntity?
    @Query("SELECT * FROM download WHERE providerId = :providerId AND kind = :kind AND itemId = :itemId ORDER BY season, number")
    suspend fun ofTitle(providerId: Long, kind: Kind, itemId: Long): List<DownloadEntity>
    /** One the app was closed in the middle of goes on first. */
    @Query("SELECT * FROM download WHERE status IN ('RUNNING', 'WAITING') ORDER BY status, id LIMIT 1") suspend fun next(): DownloadEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(d: DownloadEntity): Long
    @Query("UPDATE download SET status = :status, fault = :fault WHERE id = :id") suspend fun setStatus(id: Long, status: DownloadStatus, fault: DownloadFault? = null)
    /** The runner's own end, unless it was paused or removed meanwhile. */
    @Query("UPDATE download SET status = :status, fault = :fault WHERE id = :id AND status IN ('RUNNING', 'WAITING')")
    suspend fun finish(id: Long, status: DownloadStatus, fault: DownloadFault? = null)
    @Query("UPDATE download SET status = 'WAITING' WHERE id = :id AND status = 'RUNNING'") suspend fun backToWaiting(id: Long)
    @Query("UPDATE download SET location = :location WHERE id = :id") suspend fun setLocation(id: Long, location: String)
    @Query("UPDATE download SET bytes = :bytes, total = :total WHERE id = :id") suspend fun setBytes(id: Long, bytes: Long, total: Long?)
    @Query("DELETE FROM download WHERE id = :id") suspend fun delete(id: Long)
}
