package org.imdtv.iptvtv.data.profile

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.db.FavouriteEntity
import org.imdtv.iptvtv.data.db.MovieEntity
import org.imdtv.iptvtv.data.db.ProgressEntity
import org.imdtv.iptvtv.data.db.inMemoryDb
import org.imdtv.iptvtv.data.db.insertTestProvider
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.data.settings.SettingsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var profiles: Profiles
    private var provider = 0L

    @Before fun setUp() { db = inMemoryDb() }
    @After fun tearDown() { db.close() }

    private suspend fun TestScope.open() {
        settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { java.io.File(tmp.newFolder(), "s.preferences_pb") })
        profiles = Profiles(db.profileDao(), settings)
        provider = db.insertTestProvider()
        db.categoryDao().upsert(listOf(CategoryEntity(providerId = provider, kind = Kind.LIVE, remoteId = "1", name = "News")))
        val cat = db.categoryDao().byRemoteIds(provider, Kind.LIVE).single().id
        db.channelDao().upsert(listOf("a", "b").mapIndexed { i, n -> ChannelEntity(providerId = provider, categoryId = cat, remoteId = n, name = n, logo = null, number = i, tvgId = null, streamUrl = "http://h/$n") })
        db.movieDao().upsert(listOf("m1", "m2").map { MovieEntity(providerId = provider, categoryId = null, remoteId = it, name = it, poster = null, year = null, rating = null, streamUrl = "http://h/$it") })
    }
    private suspend fun movie(remote: String) = db.movieDao().remoteIds(provider).first { it.remoteId == remote }.id
    private suspend fun channel(remote: String) = db.channelDao().remoteIds(provider).first { it.remoteId == remote }.id
    private suspend fun id(name: String) = db.profileDao().all().first { it.name == name }.id
    private suspend fun favourites() = db.favouriteDao().list(provider, Kind.MOVIE).map { it.itemId }
    private suspend fun left() = db.progressDao().all(provider).associate { it.itemId to it.positionMs }

    @Test fun eachHasItsOwnAndGetsItBack() = runTest {
        open()
        db.favouriteDao().addAll(listOf(FavouriteEntity(provider, Kind.MOVIE, movie("m1"), 1)))
        db.progressDao().upsert(ProgressEntity(provider, Kind.MOVIE, movie("m1"), 60_000, 100_000, 5, false))
        db.recentDao().record(provider, channel("a"), 7)
        val a = channel("a"); settings.update { it.copy(sportsTeams = setOf("soccer:359:Arsenal"), lastLiveChannelId = a, subtitlesOn = true) }
        profiles.ensureMain("Main"); profiles.ensureMain("Main")
        assertTrue(profiles.add("Sam", 1))

        profiles.switchTo(id("Sam"))
        assertEquals(emptyList<Long>(), favourites()); assertEquals(emptyMap<Long, Long>(), left())
        settings.settings.first().let { assertEquals(emptySet<String>(), it.sportsTeams); assertNull(it.lastLiveChannelId); assertTrue("shared", it.subtitlesOn) }
        assertFalse(profiles.mainInUse())
        db.favouriteDao().addAll(listOf(FavouriteEntity(provider, Kind.MOVIE, movie("m2"), 2)))
        settings.update { it.copy(sportsTeams = setOf("nba:1:Hawks")) }

        profiles.switchTo(id("Main"))
        assertEquals(listOf(movie("m1")), favourites()); assertEquals(mapOf(movie("m1") to 60_000L), left())
        assertEquals(listOf(channel("a")), db.recentDao().all(provider).map { it.channelId })
        settings.settings.first().let { assertEquals(setOf("soccer:359:Arsenal"), it.sportsTeams); assertEquals(channel("a"), it.lastLiveChannelId) }

        profiles.switchTo(id("Sam"))
        assertEquals(listOf(movie("m2")), favourites()); assertEquals(setOf("nba:1:Hawks"), settings.settings.first().sportsTeams)
        assertEquals(listOf("Main", "Sam"), db.profileDao().all().map { it.name })
        assertEquals(1, db.profileDao().all().count { it.active })
    }

    @Test fun eachHasItsOwnWatchlist() = runTest {
        open()
        suspend fun list() = db.watchlistDao().observe(provider).first().map { it.itemId }
        suspend fun add(m: String, at: Long) = db.watchlistDao().add(listOf(org.imdtv.iptvtv.data.db.WatchlistEntity(provider, Kind.MOVIE, movie(m), at)))
        profiles.ensureMain("Main"); profiles.add("Sam", 1)
        add("m1", 1); add("m2", 2)
        assertEquals("last added first", listOf(movie("m2"), movie("m1")), list())
        profiles.switchTo(id("Sam")); assertEquals(emptyList<Long>(), list())
        add("m1", 3)
        profiles.switchTo(id("Main")); assertEquals(listOf(movie("m2"), movie("m1")), list())
        assertEquals(listOf(movie("m1")), db.watchlistDao().of(id("Sam")).map { it.itemId })
        db.watchlistDao().deleteForItems(provider, Kind.MOVIE, listOf(movie("m1"))) // gone from the playlist: from everyone's
        assertEquals(listOf(movie("m2")), list()); assertEquals(0, db.watchlistDao().of(id("Sam")).size)
        profiles.switchTo(id("Sam")); add("m2", 4); profiles.switchTo(id("Main"))
        val sam = id("Sam"); assertTrue(profiles.delete(sam)); assertEquals(0, db.watchlistDao().of(sam).size)
        assertEquals(listOf(movie("m2")), list())
        db.openHelper.writableDatabase.execSQL("DELETE FROM provider"); assertEquals(0, db.watchlistDao().of(0).size)
    }

    @Test fun aTitleThatWentMeanwhileStaysOutAndSoDoesARemovedPlaylist() = runTest {
        open()
        db.favouriteDao().addAll(listOf(FavouriteEntity(provider, Kind.MOVIE, movie("m1"), 1), FavouriteEntity(provider, Kind.MOVIE, movie("m2"), 2)))
        profiles.ensureMain("Main"); profiles.add("Sam", 1)
        profiles.switchTo(id("Sam"))
        db.openHelper.writableDatabase.execSQL("DELETE FROM movie WHERE remoteId = 'm1'")
        profiles.switchTo(id("Main"))
        assertEquals(listOf(movie("m2")), favourites())
        profiles.switchTo(id("Sam"))
        db.openHelper.writableDatabase.execSQL("DELETE FROM provider")
        assertEquals(emptyList<Any>(), db.profileDao().favourites(id("Main")))
        profiles.switchTo(id("Main"))
        assertEquals(emptyList<Long>(), favourites())
    }

    @Test fun switchedOffHalfWayTheSettingsComeAtTheNextStart() = runTest {
        open()
        settings.update { it.copy(sportsTeams = setOf("x")) }
        profiles.ensureMain("Main"); profiles.add("Sam", 1)
        db.profileDao().switchTo(id("Sam"), OwnSettings.of(settings.settings.first()).json()) // and then the power went
        profiles.settle()
        assertEquals(emptySet<String>(), settings.settings.first().sportsTeams)
        assertNull(db.profileDao().all().first { it.active }.own)
        settings.update { it.copy(sportsTeams = setOf("y")) }
        profiles.settle()
        assertEquals("only once", setOf("y"), settings.settings.first().sportsTeams)
    }

    @Test fun oneProfileWithoutAPinIsAlwaysLeft() = runTest {
        open()
        profiles.ensureMain("Main")
        assertFalse(profiles.setPin(id("Main"), "1234"))
        profiles.add("Sam", 1)
        assertTrue(profiles.setPin(id("Main"), "1234"))
        assertTrue(Pin.matches("1234", db.profileDao().all().first().pin)); assertFalse(Pin.matches("1235", db.profileDao().all().first().pin))
        assertFalse(profiles.setPin(id("Sam"), "1111"))
        assertFalse("the last without a PIN", profiles.delete(id("Sam")))
        profiles.add("Kim", 2)
        assertTrue(profiles.delete(id("Sam")))
        assertFalse("in use", profiles.delete(id("Main")))
        repeat(20) { profiles.add("P$it", it) }
        assertEquals(MAX_PROFILES, db.profileDao().all().size)
    }

    @Test fun asksOnlyWithMoreThanOne() = runTest {
        open()
        assertFalse(profiles.asks(settings.settings.first()))
        profiles.ensureMain("Main")
        assertFalse(profiles.asks(settings.settings.first()))
        profiles.add("Sam", 1)
        assertTrue(profiles.asks(settings.settings.first()))
        settings.update { it.copy(askProfile = false) }
        assertFalse(profiles.asks(settings.settings.first()))
        profiles.setPin(id("Main"), "1234")
        assertTrue("a PIN always asks", profiles.asks(settings.settings.first()))
        profiles.switchTo(id("Sam"))
        assertFalse("just chosen", profiles.asks(settings.settings.first().copy(askProfile = true)))
        assertTrue(profiles.asks(settings.settings.first().copy(askProfile = true)))
    }

    @Test fun eachHasItsOwnLists() = runTest {
        open(); val dao = db.titleListDao()
        profiles.ensureMain("Main"); profiles.add("Sam", 1)
        val weekend = dao.named("For the weekend"); assertEquals("one of each name", weekend, dao.named("for the WEEKEND"))
        dao.add(listOf(org.imdtv.iptvtv.data.db.TitleListItemEntity(weekend, provider, Kind.MOVIE, movie("m1"), 1), org.imdtv.iptvtv.data.db.TitleListItemEntity(weekend, provider, Kind.MOVIE, movie("m2"), 2)))
        assertEquals(listOf(movie("m2"), movie("m1")), dao.observeItems(provider).first().map { it.itemId })
        profiles.switchTo(id("Sam")); assertEquals(0, dao.observe().first().size); assertEquals(0, dao.observeItems(provider).first().size)
        profiles.switchTo(id("Main")); assertEquals("For the weekend", dao.observe().first().single().name); assertEquals(2, dao.observeItems(provider).first().size)
        dao.deleteForItems(provider, Kind.MOVIE, listOf(movie("m1"))); assertEquals(1, dao.titles(0).size)
        dao.delete(weekend); assertEquals(0, dao.titles(0).size)
    }

    @Test fun aChildStaysAChildUntilTheParentalPin() = runTest {
        open(); profiles.ensureMain("Main"); profiles.add("Kim", 1); profiles.add("Sam", 2)
        assertFalse("no PIN to lock it with", profiles.setKids(id("Kim"), true))
        settings.update { it.copy(parentalOn = true, parentalPin = Pin.hash("1234")) }
        assertTrue(profiles.setKids(id("Kim"), true)); assertFalse(profiles.kidsInUse())
        profiles.switchTo(id("Kim")); assertTrue(profiles.kidsInUse())
        val all = db.profileDao().all(); fun p(n: String) = all.first { it.name == n }
        assertTrue(leavingNeedsPin(all, p("Main"))); assertFalse("its own page again", leavingNeedsPin(all, p("Kim")))
        assertFalse("its own PIN is asked for instead", leavingNeedsPin(all, p("Main").copy(pin = "x")))
        assertTrue(profiles.setKids(id("Sam"), true)); assertFalse("a grown-up is left", profiles.setKids(id("Main"), true)); assertFalse(profiles.delete(id("Main")))
    }

    @Test fun aChildSeesOnlyWhatTheParentTicked() = runTest {
        open(); profiles.ensureMain("Main"); profiles.add("Kim", 1)
        settings.update { it.copy(parentalOn = true, parentalPin = Pin.hash("1234")) }
        fun cat(k: Kind, n: String) = CategoryEntity(providerId = provider, kind = k, remoteId = n, name = n)
        db.categoryDao().upsert(listOf(cat(Kind.LIVE, "Kids TV"), cat(Kind.MOVIE, "Cartoons"), cat(Kind.MOVIE, "Horror")))
        val ids = db.categoryDao().allKinds(provider).associate { it.name to it.id }
        db.channelDao().upsert(listOf(ChannelEntity(providerId = provider, categoryId = ids["Kids TV"], remoteId = "k", name = "Kiddo", logo = null, number = 9, tvgId = null, streamUrl = "http://h/k")))
        db.movieDao().upsert(listOf("Cartoons", "Horror").map { MovieEntity(providerId = provider, categoryId = ids[it], remoteId = "in$it", name = "in $it", poster = null, year = null, rating = null, streamUrl = "http://h/$it") })
        fun download(n: String, item: Long) = org.imdtv.iptvtv.data.downloads.DownloadEntity(providerId = provider, kind = Kind.MOVIE, itemId = item, episode = "", name = n, poster = null, url = "http://h/$n", addedAt = item)
        listOf("inCartoons", "inHorror", "m1").forEach { db.downloadDao().insert(download(it, movie(it))) }
        db.favouriteDao().addAll(listOf(FavouriteEntity(provider, Kind.LIVE, channel("a"), 1), FavouriteEntity(provider, Kind.LIVE, channel("k"), 2)))
        val all = listOf("m1", "m2", "inCartoons", "inHorror").map { movie(it) }
        suspend fun live() = db.categoryDao().observeVisible(provider, Kind.LIVE).first().map { it.name }.sorted()
        suspend fun films() = db.movieDao().byIds(all).map { it.name }.toSet()
        suspend fun saved() = db.downloadDao().observe().first().map { it.name }.toSet()
        suspend fun found() = db.channelDao().searchable(provider).filter { !it.blocked }.map { it.name }.toSet()

        val choices = org.imdtv.iptvtv.ui.settings.kidsChoices(db)
        assertEquals(setOf("Kids TV", "Cartoons"), choices.filter { it.forKids }.map { it.label }.toSet())
        assertEquals("the first tick taken off", ids.values.toSet() - ids.getValue("Horror"), org.imdtv.iptvtv.ui.settings.ticked(choices, null, ids.getValue("Horror")))
        profiles.setKids(id("Kim"), true)
        profiles.setAllowed(id("Kim"), setOf(ids.getValue("Kids TV"), ids.getValue("Cartoons")))
        assertEquals("the parent's own", listOf("Kids TV", "News"), live()); assertEquals(4, films().size); assertEquals(3, saved().size)

        profiles.switchTo(id("Kim"))
        assertEquals(listOf("Kids TV"), live()); assertEquals("nor what has no category", setOf("in Cartoons"), films()); assertEquals(setOf("inCartoons"), saved())
        assertEquals(setOf("Kiddo"), found()); assertEquals("a backup has everything", 4, db.movieDao().anyByIds(all).size)
        db.categoryDao().upsert(listOf(cat(Kind.LIVE, "Brand New"))); db.profileDao().applyLimits()
        assertEquals("new ones wait for the parent", listOf("Kids TV"), live())
        profiles.setAllowed(id("Kim"), null); assertEquals(3, live().size); assertNull(profiles.allowed(id("Kim")))
        profiles.setAllowed(id("Kim"), emptySet()); assertEquals(0, live().size)
        profiles.switchTo(id("Main")); assertEquals(3, live().size); assertEquals(4, films().size); assertEquals(3, saved().size)
        profiles.switchTo(id("Kim")); assertEquals(0, live().size)
        profiles.setKids(id("Kim"), false); assertEquals("a grown-up again", 3, live().size)
    }
}
