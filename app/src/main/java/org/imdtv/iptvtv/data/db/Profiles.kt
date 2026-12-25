package org.imdtv.iptvtv.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Someone who watches here. The favourite, progress and recent_channel tables always hold the [active] profile's rows, so nothing
 * that reads them knows about profiles; the others' rows wait in the parked tables ([ProfileDao.switchTo] swaps them).
 */
@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Index into ui.PROFILE_COLOURS. */
    val colour: Int,
    /** A hash (data.parental.Pin); null = no PIN. */
    val pin: String? = null,
    val active: Boolean = false,
    /** The profile's own settings (OwnSettings as JSON) while it isn't in use; still there on the active one = not put back yet. */
    val own: String? = null,
    /** A child's: the parental lock can't be passed, or the profile left, without the parental PIN. */
    @androidx.room.ColumnInfo(defaultValue = "0") val kids: Boolean = false,
    /** A child's: only the categories in kids_category are shown; one added by a playlist update waits to be allowed. */
    @androidx.room.ColumnInfo(defaultValue = "0") val limited: Boolean = false,
)

/** A category the child's profile may see, while it is [ProfileEntity.limited]. */
@Entity(
    tableName = "kids_category", primaryKeys = ["profileId", "categoryId"],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("categoryId")],
)
data class KidsCategory(val profileId: Long, val categoryId: Long)

@Entity(
    tableName = "parked_favourite", primaryKeys = ["profileId", "providerId", "kind", "itemId"],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("providerId")],
)
data class ParkedFavourite(val profileId: Long, @Embedded val row: FavouriteEntity)

@Entity(
    tableName = "parked_progress", primaryKeys = ["profileId", "providerId", "kind", "itemId", "episode"],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("providerId")],
)
data class ParkedProgress(val profileId: Long, @Embedded val row: ProgressEntity)

@Entity(
    tableName = "parked_recent", primaryKeys = ["profileId", "channelId"],
    foreignKeys = [
        ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ChannelEntity::class, parentColumns = ["id"], childColumns = ["channelId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("channelId")],
)
data class ParkedRecent(val profileId: Long, val providerId: Long, val channelId: Long, val watchedAt: Long)

@Dao
abstract class ProfileDao {
    /** The first one made (the main profile) first. */
    @Query("SELECT * FROM profile ORDER BY id") abstract fun observe(): Flow<List<ProfileEntity>>
    @Query("SELECT * FROM profile ORDER BY id") abstract suspend fun all(): List<ProfileEntity>
    @Insert abstract suspend fun insert(p: ProfileEntity): Long
    @Update abstract suspend fun update(p: ProfileEntity)
    @Query("DELETE FROM profile WHERE id = :id AND active = 0") protected abstract suspend fun deleteRow(id: Long)
    /** The active one stays (its watchlist rows are the ones in use, not under its id). */
    @Transaction open suspend fun delete(id: Long) { deleteRow(id); dropWatchlist(); dropLists() }
    /** For a restore onto a box with one profile: its rows in use stay where they are. */
    @Query("DELETE FROM profile") protected abstract suspend fun clearRows()
    @Transaction open suspend fun clear() { clearRows(); dropWatchlist(); dropLists() }
    /** The lists of profiles that are gone. */
    @Query("DELETE FROM watchlist WHERE profileId != 0 AND profileId NOT IN (SELECT id FROM profile)") protected abstract suspend fun dropWatchlist()
    @Query("UPDATE OR REPLACE watchlist SET profileId = :to WHERE profileId = :from") protected abstract suspend fun moveWatchlist(from: Long, to: Long)
    @Query("DELETE FROM title_list WHERE profileId != 0 AND profileId NOT IN (SELECT id FROM profile)") protected abstract suspend fun dropLists()
    @Query("UPDATE title_list SET profileId = :to WHERE profileId = :from") protected abstract suspend fun moveLists(from: Long, to: Long)
    @Query("UPDATE profile SET active = (id = :id)") protected abstract suspend fun setActive(id: Long)
    @Query("UPDATE profile SET own = :own WHERE id = :id") abstract suspend fun setOwn(id: Long, own: String?)

    @Query("SELECT * FROM parked_favourite WHERE profileId = :id ORDER BY sortOrder, addedAt DESC") abstract suspend fun favourites(id: Long): List<ParkedFavourite>
    @Query("SELECT * FROM parked_progress WHERE profileId = :id ORDER BY updatedAt DESC") abstract suspend fun progress(id: Long): List<ParkedProgress>
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun parkFavourites(rows: List<ParkedFavourite>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun parkProgress(rows: List<ParkedProgress>)

    @Query("SELECT categoryId FROM kids_category WHERE profileId = :id") abstract suspend fun allowed(id: Long): List<Long>
    @Query("DELETE FROM kids_category WHERE profileId = :id") protected abstract suspend fun clearAllowed(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) protected abstract suspend fun allow(rows: List<KidsCategory>)
    @Query("UPDATE profile SET limited = :on WHERE id = :id") protected abstract suspend fun setLimited(id: Long, on: Boolean)
    /** What the child's profile [id] may see; null = everything. */
    @Transaction open suspend fun setAllowed(id: Long, categories: Collection<Long>?) {
        clearAllowed(id)
        setLimited(id, categories != null)
        categories?.map { KidsCategory(id, it) }?.chunked(400)?.forEach { allow(it) }
        applyLimits()
    }
    /** category.blocked as the profile in use has it: after a switch, a change of its limits, and new categories. Writes only what changes. */
    @Query("""UPDATE category SET blocked = 1 - blocked WHERE blocked != (EXISTS (SELECT 1 FROM profile WHERE active = 1 AND kids = 1 AND limited = 1)
              AND id NOT IN (SELECT k.categoryId FROM kids_category k JOIN profile p ON p.id = k.profileId WHERE p.active = 1))""")
    abstract suspend fun applyLimits()

    // Rows of a playlist or channel that has gone are left behind (they have nothing to hang on to).
    @Query("""INSERT OR REPLACE INTO parked_favourite (profileId, providerId, kind, itemId, addedAt, sortOrder)
              SELECT :id, providerId, kind, itemId, addedAt, sortOrder FROM favourite WHERE providerId IN (SELECT id FROM provider)""")
    protected abstract suspend fun favouritesOut(id: Long)
    @Query("""INSERT OR REPLACE INTO parked_progress (profileId, providerId, kind, itemId, positionMs, durationMs, updatedAt, completed, episode)
              SELECT :id, providerId, kind, itemId, positionMs, durationMs, updatedAt, completed, episode FROM progress WHERE providerId IN (SELECT id FROM provider)""")
    protected abstract suspend fun progressOut(id: Long)
    @Query("INSERT OR REPLACE INTO parked_recent (profileId, providerId, channelId, watchedAt) SELECT :id, providerId, channelId, watchedAt FROM recent_channel")
    protected abstract suspend fun recentOut(id: Long)

    // A title an update removed meanwhile stays out, as it would have gone from the tables in use.
    @Query("""INSERT OR REPLACE INTO favourite (providerId, kind, itemId, addedAt, sortOrder)
              SELECT providerId, kind, itemId, addedAt, sortOrder FROM parked_favourite WHERE profileId = :id AND CASE kind
                WHEN 'LIVE' THEN itemId IN (SELECT id FROM channel) WHEN 'MOVIE' THEN itemId IN (SELECT id FROM movie) ELSE itemId IN (SELECT id FROM series) END""")
    protected abstract suspend fun favouritesIn(id: Long)
    @Query("""INSERT OR REPLACE INTO progress (providerId, kind, itemId, positionMs, durationMs, updatedAt, completed, episode)
              SELECT providerId, kind, itemId, positionMs, durationMs, updatedAt, completed, episode FROM parked_progress WHERE profileId = :id AND CASE kind
                WHEN 'MOVIE' THEN itemId IN (SELECT id FROM movie) ELSE itemId IN (SELECT id FROM series) END""")
    protected abstract suspend fun progressIn(id: Long)
    @Query("INSERT OR REPLACE INTO recent_channel (providerId, channelId, watchedAt) SELECT providerId, channelId, watchedAt FROM parked_recent WHERE profileId = :id")
    protected abstract suspend fun recentIn(id: Long)

    @Query("DELETE FROM favourite") protected abstract suspend fun clearFavourites()
    @Query("DELETE FROM progress") protected abstract suspend fun clearProgress()
    @Query("DELETE FROM recent_channel") protected abstract suspend fun clearRecent()
    @Query("DELETE FROM parked_favourite WHERE profileId = :id") protected abstract suspend fun unparkFavourites(id: Long)
    @Query("DELETE FROM parked_progress WHERE profileId = :id") protected abstract suspend fun unparkProgress(id: Long)
    @Query("DELETE FROM parked_recent WHERE profileId = :id") protected abstract suspend fun unparkRecent(id: Long)

    /** Puts away the active profile's rows (with [own], its settings) and brings out [to]'s: all of it or nothing. */
    @Transaction
    open suspend fun switchTo(to: Long, own: String) {
        val list = all()
        val from = list.find { it.active } ?: return
        if (from.id == to || list.none { it.id == to }) return
        favouritesOut(from.id); progressOut(from.id); recentOut(from.id)
        clearFavourites(); clearProgress(); clearRecent()
        moveWatchlist(0, from.id); moveWatchlist(to, 0)
        moveLists(0, from.id); moveLists(to, 0)
        favouritesIn(to); progressIn(to); recentIn(to)
        unparkFavourites(to); unparkProgress(to); unparkRecent(to)
        setOwn(from.id, own)
        setActive(to)
        applyLimits()
    }
}
