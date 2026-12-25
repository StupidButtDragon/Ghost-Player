package org.imdtv.iptvtv.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.model.Kind

/** The sound and subtitles picked by hand for a live channel, a film or a whole series; null = never picked. [text] "" = switched off. */
@Entity(tableName = "track_pick", indices = [Index("providerId")],
    foreignKeys = [ForeignKey(entity = ProviderEntity::class, parentColumns = ["id"], childColumns = ["providerId"], onDelete = ForeignKey.CASCADE)])
data class TrackPick(@PrimaryKey val id: String, val providerId: Long, val audio: String? = null, val text: String? = null, val subtitleDelayMs: Int = 0)

@Dao
interface TrackPickDao {
    @Query("SELECT * FROM track_pick") suspend fun all(): List<TrackPick>
    @Upsert suspend fun save(p: TrackPick)
    @Query("DELETE FROM track_pick WHERE id = :id") suspend fun delete(id: String)
}

/** What a choice is kept for. */
data class TrackKey(val id: String, val providerId: Long) {
    constructor(kind: Kind, itemId: Long, providerId: Long) : this("$kind:$itemId", providerId)
    val live get() = id.startsWith("${Kind.LIVE}:")
}

/** A track by what it's called: its number differs from one episode to the next. */
@Serializable
data class TrackName(val language: String? = null, val label: String? = null, val channels: Int = 0, val index: Int = 0) {
    constructor(f: Format, index: Int) : this(f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }, f.label, f.channelCount.coerceAtLeast(0), index)
    fun encode() = Json.encodeToString(this)
    companion object {
        fun decode(s: String?): TrackName? = s?.takeIf { it.isNotEmpty() }?.let { runCatching { Json.decodeFromString<TrackName>(it) }.getOrNull() }
        /** The one of [all] that is [want]: the same name, else the same language. Tracks with no name at all go by their place. */
        fun find(want: TrackName, all: List<TrackName>): TrackName? {
            if (want.language == null && want.label == null) return all.getOrNull(want.index)?.takeIf { it.language == null && it.label == null }
            val named = all.filter { it.language == want.language && it.label == want.label }.ifEmpty { all.filter { want.language != null && it.language == want.language } }
            return named.firstOrNull { it.channels == want.channels } ?: named.firstOrNull()
        }
    }
}

/** All of them, in memory: asked for as a stream starts, on the main thread. */
class TrackMemory(private val dao: TrackPickDao, private val scope: CoroutineScope) {
    private val all = java.util.concurrent.ConcurrentHashMap<String, TrackPick>()
    private val saves = kotlinx.coroutines.sync.Mutex() // in order: it is fair
    init { scope.launch { dao.all().forEach { all.putIfAbsent(it.id, it) } } }

    fun get(k: TrackKey): TrackPick? = all[k.id]
    fun change(k: TrackKey, f: (TrackPick) -> TrackPick) = put(f(all[k.id] ?: TrackPick(k.id, k.providerId)))
    /** The setting for live subtitles was changed: it counts for every channel again. */
    fun forgetLiveText() = all.values.filter { TrackKey(it.id, it.providerId).live && it.text != null }.forEach { put(it.copy(text = null)) }

    private fun put(p: TrackPick) {
        val empty = p == TrackPick(p.id, p.providerId)
        if (empty) all.remove(p.id) else all[p.id] = p
        // A playlist deleted meanwhile takes its rows with it: nothing to save then.
        scope.launch { saves.lock(); try { runCatching { if (empty) dao.delete(p.id) else dao.save(p) } } finally { saves.unlock() } }
    }
}
