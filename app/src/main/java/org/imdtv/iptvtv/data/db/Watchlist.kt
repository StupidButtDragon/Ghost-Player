package org.imdtv.iptvtv.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import org.imdtv.iptvtv.data.model.Kind

/**
 * A film or series put by for later. [profileId] 0: the profile in use, whoever that is; another profile's rows wait under its id
 * ([ProfileDao.switchTo] swaps them), so nothing that reads the list knows about profiles.
 */
@Entity(
    tableName = "watchlist", primaryKeys = ["profileId", "providerId", "kind", "itemId"],
    foreignKeys = [ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("providerId")],
)
data class WatchlistEntity(val providerId: Long, val kind: Kind, val itemId: Long, val addedAt: Long, val profileId: Long = 0)

/**
 * New Episode Alerts: what a followed series (in Watchlist or Favourites) had when it was last looked at. [newest]: its latest episode,
 * as [episodeCode]. [newCount] episodes from [newFrom] on came after the page was last opened (0 = nothing new).
 */
@Entity(
    tableName = "series_check", primaryKeys = ["seriesId"],
    foreignKeys = [ForeignKey(entity = SeriesEntity::class, parentColumns = ["id"], childColumns = ["seriesId"], onDelete = ForeignKey.CASCADE)],
)
data class SeriesCheckEntity(val seriesId: Long, val newest: Int, val checkedAt: Long, val newCount: Int = 0, val newFrom: Int = 0, val newAt: Long = 0)

/** Season and episode as one number that sorts: S2 E5 = 200005. */
fun episodeCode(season: Int, number: Int) = season * 100_000 + number

@Dao
abstract class WatchlistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun add(rows: List<WatchlistEntity>)
    @Query("DELETE FROM watchlist WHERE profileId = 0 AND providerId = :providerId AND kind = :kind AND itemId = :itemId")
    abstract suspend fun remove(providerId: Long, kind: Kind, itemId: Long)
    @Query("SELECT * FROM watchlist WHERE profileId = :profileId ORDER BY addedAt DESC") abstract suspend fun of(profileId: Long): List<WatchlistEntity>
    /** The one in use, of every playlist in use; [active] is always included. Newest first. */
    @Query("""SELECT w.* FROM watchlist w JOIN provider p ON p.id = w.providerId WHERE w.profileId = 0 AND (w.providerId = :active OR p.enabled = 1) ORDER BY w.addedAt DESC""")
    abstract fun observe(active: Long): Flow<List<WatchlistEntity>>
    @Query("DELETE FROM watchlist WHERE profileId = 0 AND providerId = :providerId") abstract suspend fun clear(providerId: Long)

    @Query("DELETE FROM watchlist WHERE providerId = :providerId AND kind = :kind AND itemId IN (:ids)")
    protected abstract suspend fun deleteIds(providerId: Long, kind: Kind, ids: List<Long>)
    /** Titles an update deleted go from every profile's list (no FK: itemId is polymorphic). */
    @Transaction open suspend fun deleteForItems(providerId: Long, kind: Kind, ids: List<Long>) { ids.chunked(SQL_CHUNK).forEach { deleteIds(providerId, kind, it) } }

    // --- New Episode Alerts ---
    /** The series the profile in use follows, in playlists in use: those checked longest ago (or never) first. */
    @Query("""SELECT s.* FROM series s JOIN provider p ON p.id = s.providerId LEFT JOIN series_check c ON c.seriesId = s.id
              WHERE p.enabled = 1 AND coalesce(c.checkedAt, 0) < :before AND s.id IN ($FOLLOWED) ORDER BY coalesce(c.checkedAt, 0) LIMIT :limit""")
    abstract suspend fun due(before: Long, limit: Int): List<SeriesEntity>
    @Query("SELECT EXISTS($FOLLOWED AND itemId = :seriesId)") abstract suspend fun follows(seriesId: Long): Boolean
    @Query("""SELECT c.* FROM series_check c JOIN series s ON s.id = c.seriesId JOIN provider p ON p.id = s.providerId
              WHERE c.newCount > 0 AND (p.enabled = 1 OR p.id = :active) AND c.seriesId IN ($FOLLOWED) ORDER BY c.newAt DESC""")
    abstract fun observeNew(active: Long): Flow<List<SeriesCheckEntity>>
    @Query("SELECT * FROM series_check WHERE seriesId = :id") abstract suspend fun check(id: Long): SeriesCheckEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun setCheck(c: SeriesCheckEntity)

    private companion object {
        const val FOLLOWED = "SELECT itemId FROM (SELECT itemId FROM watchlist WHERE profileId = 0 AND kind = 'SERIES' UNION SELECT itemId FROM favourite WHERE kind = 'SERIES') WHERE 1"
    }
}
