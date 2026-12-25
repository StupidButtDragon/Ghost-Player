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
import kotlinx.coroutines.flow.Flow
import org.imdtv.iptvtv.data.model.Kind

/** A list of films and series with a name of the user's own ("For the weekend"). [profileId] as in [WatchlistEntity]: 0 = the profile in use. */
@Entity(tableName = "title_list", indices = [Index("profileId")])
data class TitleListEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long, val profileId: Long = 0)

@Entity(
    tableName = "title_list_item", primaryKeys = ["listId", "providerId", "kind", "itemId"],
    foreignKeys = [
        ForeignKey(entity = TitleListEntity::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("providerId")],
)
data class TitleListItemEntity(val listId: Long, val providerId: Long, val kind: Kind, val itemId: Long, val addedAt: Long)

/** A title and the name of the list it is in (backups). */
data class ListedTitle(val name: String, @Embedded val item: TitleListItemEntity)

const val LIST_NAME_MAX = 40

@Dao
abstract class TitleListDao {
    /** The lists of the profile in use, oldest first. */
    @Query("SELECT * FROM title_list WHERE profileId = 0 ORDER BY id") abstract fun observe(): Flow<List<TitleListEntity>>
    @Query("SELECT * FROM title_list WHERE profileId = :profileId ORDER BY id") abstract suspend fun of(profileId: Long): List<TitleListEntity>
    /** What's in them, of the playlists in use ([active] always), last added first. */
    @Query("""SELECT i.* FROM title_list_item i JOIN title_list l ON l.id = i.listId JOIN provider p ON p.id = i.providerId
              WHERE l.profileId = 0 AND (i.providerId = :active OR p.enabled = 1) ORDER BY i.addedAt DESC""")
    abstract fun observeItems(active: Long): Flow<List<TitleListItemEntity>>
    @Query("SELECT l.name, i.* FROM title_list_item i JOIN title_list l ON l.id = i.listId WHERE l.profileId = :profileId ORDER BY l.id, i.addedAt DESC")
    abstract suspend fun titles(profileId: Long): List<ListedTitle>

    @Insert protected abstract suspend fun insert(l: TitleListEntity): Long
    @Query("UPDATE title_list SET name = :name WHERE id = :id") abstract suspend fun rename(id: Long, name: String)
    @Query("DELETE FROM title_list WHERE id = :id") abstract suspend fun delete(id: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun add(rows: List<TitleListItemEntity>)
    @Query("DELETE FROM title_list_item WHERE listId = :listId AND providerId = :providerId AND kind = :kind AND itemId = :itemId")
    abstract suspend fun remove(listId: Long, providerId: Long, kind: Kind, itemId: Long)
    @Query("DELETE FROM title_list_item WHERE providerId = :providerId AND listId IN (SELECT id FROM title_list WHERE profileId = 0)") abstract suspend fun clear(providerId: Long)

    /** The list called [name], made if there is none: two of one name couldn't be told apart. */
    @Transaction open suspend fun named(name: String, profileId: Long = 0): Long =
        of(profileId).find { it.name.equals(name, ignoreCase = true) }?.id ?: insert(TitleListEntity(name = name, createdAt = System.currentTimeMillis(), profileId = profileId))

    @Query("DELETE FROM title_list_item WHERE providerId = :providerId AND kind = :kind AND itemId IN (:ids)")
    protected abstract suspend fun deleteIds(providerId: Long, kind: Kind, ids: List<Long>)
    /** Titles an update deleted go from every list (no FK: itemId is polymorphic). */
    @Transaction open suspend fun deleteForItems(providerId: Long, kind: Kind, ids: List<Long>) { ids.chunked(SQL_CHUNK).forEach { deleteIds(providerId, kind, it) } }
}
