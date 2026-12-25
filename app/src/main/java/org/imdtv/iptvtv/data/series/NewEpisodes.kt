package org.imdtv.iptvtv.data.series

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.SeriesCheckEntity
import org.imdtv.iptvtv.data.db.episodeCode
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.source.PlaylistSource

/** [count] new episodes of a followed series, the first of them S[season] E[number]. */
data class NewEpisode(val seriesId: Long, val name: String, val season: Int, val number: Int, val count: Int)

/** The episodes that are out, as sorted codes. Specials (season 0) come and go: they never count. */
private fun codes(episodes: List<Episode>) = episodes.filter { it.out && it.season > 0 }.map { episodeCode(it.season, it.number) }.distinct().sorted()

/**
 * [old] brought up to date with what the series has now. Only episodes after the latest one known are new: a provider filling in an old
 * season isn't news. The latest known never goes back, so a list that comes up short once doesn't make the next full one look new.
 */
internal fun compared(seriesId: Long, old: SeriesCheckEntity?, episodes: List<Episode>, now: Long): SeriesCheckEntity {
    val codes = codes(episodes)
    val latest = codes.lastOrNull() ?: return old?.copy(checkedAt = now) ?: SeriesCheckEntity(seriesId, 0, now)
    if (old == null || old.newest == 0) return SeriesCheckEntity(seriesId, latest, now) // the first look: nothing to compare with
    val fresh = codes.filter { it > old.newest }
    return if (fresh.isEmpty()) old.copy(checkedAt = now)
    else old.copy(newest = latest, checkedAt = now, newCount = old.newCount + fresh.size, newFrom = if (old.newCount > 0) old.newFrom else fresh.first(), newAt = now)
}

/** New Episode Alerts: looks up the series in Watchlist and Favourites after a playlist update and at app start. */
class NewEpisodes(private val db: AppDatabase, private val settings: Flow<AppSettings>, private val sourceFor: (ProviderEntity) -> PlaylistSource,
                  /** Tells of them outside the app. */ private val notify: (List<NewEpisode>) -> Unit = {}, private val now: () -> Long = System::currentTimeMillis,
                  private val pauseMs: Long = 250) {
    /** Found while the app is in front, for the line at the top; the screen empties it. */
    val fresh = MutableStateFlow<List<NewEpisode>>(emptyList())
    @Volatile var inFront = false
    fun shown(e: NewEpisode) { fresh.value = fresh.value - e }
    private val lock = Mutex()

    /** Series last looked at more than [maxAgeMs] ago. */
    suspend fun check(maxAgeMs: Long) = lock.withLock {
        val s = settings.first()
        if (!s.newEpisodeAlerts) return@withLock
        val found = ArrayList<NewEpisode>()
        db.watchlistDao().due(now() - maxAgeMs, LIMIT).groupBy { it.providerId }.forEach { (pid, list) ->
            val p = db.providerDao().get(pid)?.takeIf { it.loads(Kind.SERIES) } ?: return@forEach
            val source = sourceFor(p) // one for all: an M3U playlist is read once
            var failed = 0
            for (series in list) {
                if (failed >= 3) break // the provider isn't answering
                val old = db.watchlistDao().check(series.id)
                val episodes = try { source.seriesDetail(series.remoteId).episodes.also { failed = 0 } } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    failed++; Log.i(TAG, "episodes of ${series.id} not read: $e"); emptyList()
                }
                val c = compared(series.id, old, episodes, now())
                // Opened or let go of meanwhile: that stands.
                if (db.watchlistDao().check(series.id) != old || !db.watchlistDao().follows(series.id)) continue
                db.watchlistDao().setCheck(c)
                val more = c.newCount - (old?.newCount ?: 0)
                if (more > 0 && !(s.parentalOn && series.categoryId?.let { db.categoryDao().get(it) }?.let { it.parentalLock || it.blocked } == true)) {
                    val first = codes(episodes).first { it > old!!.newest }
                    found += NewEpisode(series.id, org.imdtv.iptvtv.ui.vod.VodTitles.shown(series.name), first / 100_000, first % 100_000, more)
                }
                delay(pauseMs)
            }
        }
        if (found.isEmpty()) return@withLock
        Log.i(TAG, "${found.size} series with new episodes")
        if (inFront) fresh.value = (fresh.value + found).takeLast(5) else notify(found)
    }

    /** Its page was opened, with [episodes] on it: none of them is new any more. */
    suspend fun seen(seriesId: Long, episodes: List<Episode>) {
        val latest = codes(episodes).lastOrNull() ?: return
        if (!db.watchlistDao().follows(seriesId)) return
        val old = db.watchlistDao().check(seriesId)
        db.watchlistDao().setCheck(SeriesCheckEntity(seriesId, maxOf(latest, old?.newest ?: 0), now()))
    }

    /** Followed from now on: what it has already ([episodes], empty = not known yet) isn't news, nor is what came while it wasn't followed. */
    suspend fun followed(seriesId: Long, episodes: List<Episode>) =
        db.watchlistDao().setCheck(SeriesCheckEntity(seriesId, codes(episodes).lastOrNull() ?: 0, if (episodes.isEmpty()) 0 else now()))

    companion object {
        private const val TAG = "NewEpisodes"
        private const val LIMIT = 80
    }
}
