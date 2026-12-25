package org.imdtv.iptvtv.data.series

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.imdtv.iptvtv.data.db.*
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.repo.FakeSource
import org.imdtv.iptvtv.data.settings.AppSettings
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NewEpisodesTest {
    private lateinit var db: AppDatabase
    private val src = FakeSource()
    private val settings = MutableStateFlow(AppSettings())
    private val told = ArrayList<NewEpisode>()
    private var t = 1_000_000L
    private lateinit var news: NewEpisodes
    private var p = 0L; private var show = 0L; private var other = 0L

    private fun eps(season: Int, n: IntRange, out: Boolean = true) = n.map { Episode("s$season-$it", season, it, "", null, null, null, "http://h/$it", out) }

    @Before fun setUp() { db = inMemoryDb(); news = NewEpisodes(db, settings, { src }, { told += it }, { t }, 0) }
    @After fun tearDown() { db.close() }
    private suspend fun open() {
        p = db.insertTestProvider()
        db.seriesDao().upsert(listOf("show", "other").map { SeriesEntity(providerId = p, categoryId = null, remoteId = it, name = it, poster = null, year = null, rating = null) })
        db.seriesDao().remoteIds(p).associate { it.remoteId to it.id }.let { show = it.getValue("show"); other = it.getValue("other") }
        src.episodes = mapOf("show" to eps(1, 1..3), "other" to eps(1, 1..3))
    }
    private suspend fun put(id: Long) = db.watchlistDao().add(listOf(WatchlistEntity(p, Kind.SERIES, id, 1)))
    private suspend fun look() { t += 10_000; news.check(5_000) }
    private suspend fun row() = db.watchlistDao().observeNew(p).first()

    @Test fun onlyWhatComesAfterFollowingIsNews() = runTest {
        open(); put(show); look()
        assertEquals("the first look", emptyList<NewEpisode>(), told)
        src.episodes = src.episodes + ("show" to eps(1, 1..4)) + ("other" to eps(1, 1..9)); look()
        assertEquals("the other isn't followed", listOf(NewEpisode(show, "show", 1, 4, 1)), told)
        look(); assertEquals("once", 1, told.size)
        src.episodes = src.episodes + ("show" to eps(1, 1..4) + eps(2, 1..2)); look()
        assertEquals(NewEpisode(show, "show", 2, 1, 2), told.last())
        row().single().let { assertEquals(3, it.newCount); assertEquals(episodeCode(1, 4), it.newFrom) }
        news.seen(show, src.episodes.getValue("show")); assertEquals(0, row().size)
        look(); assertEquals(2, told.size)
    }

    @Test fun aShortListAFailureOrAnOldEpisodeIsNoNews() = runTest {
        open(); db.favouriteDao().addAll(listOf(FavouriteEntity(p, Kind.SERIES, show, 1))); look()
        src.episodes = mapOf("show" to eps(1, 1..1)); look()
        src.episodes = emptyMap(); look()
        src.episodes = mapOf("show" to eps(0, 1..9) + eps(1, 1..3) + eps(1, 4..5, out = false)); look()
        assertEquals(0, told.size); assertEquals(0, row().size)
        src.episodes = mapOf("show" to eps(1, 1..5)); look() // released now
        assertEquals(NewEpisode(show, "show", 1, 4, 2), told.single())
    }

    @Test fun followedAgainOrFailedAtFirstStartsAfresh() = runTest {
        open(); src.episodes = emptyMap(); put(show); look()
        src.episodes = mapOf("show" to eps(1, 1..3)); look(); assertEquals(0, told.size)
        db.watchlistDao().remove(p, Kind.SERIES, show); src.episodes = mapOf("show" to eps(1, 1..8)); look()
        news.followed(show, eps(1, 1..8)); put(show); look(); assertEquals(0, told.size)
    }

    @Test fun offAskedTooSoonAndInFront() = runTest {
        open(); put(show); look(); src.episodes = mapOf("show" to eps(1, 1..4))
        news.check(5_000); assertEquals("looked just now", 0, told.size)
        settings.value = AppSettings(newEpisodeAlerts = false); look(); assertEquals(0, row().size)
        settings.value = AppSettings(); news.inFront = true; look()
        assertEquals("no notification over the app itself", 0, told.size)
        val e = news.fresh.value.single(); news.shown(e); assertEquals(0, news.fresh.value.size); assertEquals(1, row().size)
        db.providerDao().setEnabled(p, false); src.episodes = mapOf("show" to eps(1, 1..6)); look()
        assertEquals(0, news.fresh.value.size)
    }
}
