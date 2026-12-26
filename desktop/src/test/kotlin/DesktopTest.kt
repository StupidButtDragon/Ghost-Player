import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.imdtv.iptvtv.data.model.*
import tv.ghostcable.desktop.*
import java.io.File
import kotlin.test.*

class DesktopTest {
    private val dir: File = kotlin.io.path.createTempDirectory("ghost").toFile()
    private fun channel(id: String, name: String, tvg: String? = null) = Channel(id, "1", name, null, null, tvg, "http://x/$id")
    private fun t(ms: Long) = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(ms)) + " +0000"

    @Test fun theCatalogueComesBackAsSaved() {
        val c = Catalogue(listOf(Category("1", "News é", Kind.LIVE)), listOf(channel("a", "One", "x").copy(number = 7)), listOf(Category("2", "M", Kind.MOVIE)), listOf(Movie("m", null, "Film", "p", 2024, 7.5, "u", 5L)),
            emptyList(), listOf(Series("s", "3", "Show", null, null, null)), listOf("http://epg"), 99)
        val f = File(dir, "c"); CatalogueFile.write(f, c); val r = CatalogueFile.read(f)!!
        assertEquals(c.channels, r.channels); assertEquals(c.movies, r.movies); assertEquals(c.series, r.series); assertEquals(c.liveCategories, r.liveCategories); assertEquals(c.epgUrls, r.epgUrls); assertEquals(99, r.loadedAt)
        f.writeText("junk"); assertNull(CatalogueFile.read(f))
    }

    @Test fun guideFindsChannelsByIdThenByNameAndSurvivesACutOffFile() {
        val now = 1_800_000_000_000L; val h = 3_600_000L
        val xml = """<tv><channel id="BBC1.uk"><display-name>BBC One</display-name></channel><channel id="sky"><display-name>Sky News</display-name></channel>""" +
            """<programme start="${t(now - h)}" stop="${t(now + h)}" channel="bbc1.UK"><title>Early</title></programme><programme start="${t(now + h / 2)}" stop="${t(now + 2 * h)}" channel="BBC1.uk"><title>Late</title></programme>""" +
            """<programme start="${t(now - h)}" stop="${t(now + h)}" channel="sky"><title>News &amp; more</title></programme><programme start="${t(now + 90 * h)}" stop="${t(now + 91 * h)}" channel="sky"><title>Far</title></programme><prog"""
        val one = channel("1", "First", "bbc1.uk"); val sky = channel("2", "UK: Sky News HD")
        val g = readGuides(listOf { xml.byteInputStream() }, listOf(one, sky, channel("3", "None")), now)
        assertEquals("Early", g.at(one, now)?.title); assertEquals(now + h / 2, g.at(one, now)?.stop) // cut where the next begins
        assertEquals("Late", g.next(one, now)?.title); assertEquals("Late", g.at(one, now + h)?.title); assertNull(g.at(one, now + 3 * h))
        assertEquals(listOf("News & more"), g.day(sky).map { it.title }); assertEquals(2, g.channels)
    }

    @Test fun anM3uFileOnThisPcLoads() = runBlocking {
        val m3u = File(dir, "my list.m3u").apply { writeText("#EXTM3U\n#EXTINF:-1 group-title=\"News\",Chan\nhttp://h/live.ts\n#EXTINF:-1 group-title=\"Films\",Film\nhttp://h/f.mp4\n#EXTINF:-1,Show S01E02\nhttp://h/s.mkv\n") }
        val c = Library(Playlist("p", "n", PlaylistType.M3U, fileLink(m3u), "", "", ""), false, File(dir, "x").apply { mkdirs() }).load {}
        assertEquals(listOf("Chan"), c.channels.map { it.name }); assertEquals(listOf("Film"), c.movies.map { it.name }); assertEquals(listOf("Show"), c.series.map { it.name })
    }

    @Test fun onlyWindowsReleasesCountAsUpdates() = runBlocking {
        val s = MockWebServer(); s.start()
        fun rel(tag: String, draft: Boolean = false) = """{"tag_name":"$tag","draft":$draft,"html_url":"https://github.com/x/$tag"}"""
        s.enqueue(MockResponse().setBody("[${rel("v9.0.0")},${rel("windows-v0.10.0")},${rel("windows-v0.9.0")},${rel("windows-v7.0.0", true)}]"))
        assertEquals("0.10.0", newerVersion("0.9.0", s.url("/").toString())?.version)
        s.enqueue(MockResponse().setBody("[${rel("v9.0.0")},${rel("windows-v0.1.0")}]")); assertNull(newerVersion("0.1.0", s.url("/").toString())); s.shutdown()
    }

    @Test fun loginsAreNotPlainAndSettingsSurviveDamage() {
        val p = Playlist("p", "n", PlaylistType.XTREAM, "http://h", "someone", "s3cret!", "")
        val f = File(dir, "config.json"); ConfigFile(f).write(Config(listOf(p.saved())))
        assertFalse("s3cret!" in f.readText()); assertEquals(p, ConfigFile(f).read().playlists.single().opened())
        f.writeText("{broken"); assertEquals(Config(), ConfigFile(f).read()); assertTrue(File(dir, "config.bad.json").exists())
    }

    @Test fun catchUpSettingsAreKeptAndTheirGuideGoesBackFurther() {
        val h = 3_600_000L; val now = 1_800_000_000_000L; val f = File(dir, "k")
        val back = channel("1", "One", "a").copy(archiveDays = 2, catchupSource = "shift|"); val plain = channel("2", "Two", "b")
        CatalogueFile.write(f, Catalogue(emptyList(), listOf(back, plain), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 1)); assertEquals(listOf(back, plain), CatalogueFile.read(f)!!.channels)
        val xml = "<tv>" + listOf("a", "b").joinToString("") { c -> listOf(30, 60).joinToString("") { n -> """<programme start="${t(now - n * h)}" stop="${t(now - n * h + h)}" channel="$c"><title>$n</title></programme>""" } } + "</tv>"
        val g = readGuides(listOf { xml.byteInputStream() }, listOf(back, plain), now)
        assertEquals(listOf("30"), g.day(back).map { it.title }); assertEquals(emptyList(), g.day(plain))
    }

    @Test fun pastLinksFollowThePlaylistsKind() = runBlocking {
        val lib = Library(Playlist("p", "n", PlaylistType.M3U, "http://h/l.m3u", "", "", ""), false, dir)
        val c = channel("1", "One").copy(streamUrl = "http://h/one.ts|User-Agent=x", archiveDays = 3)
        assertTrue(lib.past(c, 1_700_000_000_000, 1_700_003_600_000).single().let { it.startsWith("http://h/one.ts?utc=1700000000&") && it.endsWith("|User-Agent=x") })
        assertTrue(lib.past(c.copy(streamUrl = "http://h:80/me/pw/55", catchupSource = "xc|"), 1_700_000_000_000, 1_700_003_600_000).first().startsWith("http://h/timeshift/me/pw/60/"))
        assertEquals(emptyList(), lib.past(c.copy(archiveDays = null), 1, 2))
    }

    /** Runs [f] with a recorder over [list]; its scope is ended afterwards, as when the app closes. */
    private fun recorder(server: MockWebServer, start: List<Recording>, f: suspend (Recorder, () -> List<Recording>) -> Unit) = runBlocking {
        var list = start; val job = kotlinx.coroutines.Job(coroutineContext[kotlinx.coroutines.Job]); val http = okhttp3.OkHttpClient()
        val r = Recorder(kotlinx.coroutines.CoroutineScope(coroutineContext + job), http, { list }, { c -> list = c(list) }, { File(dir, "rec") }, { _, l -> org.imdtv.iptvtv.data.source.StreamRequest(server.url(l).toString(), emptyMap()) }, retryMs = 50)
        try { f(r) { list } } finally { job.cancel(); server.shutdown() }
    }
    private suspend fun until(f: () -> Boolean) = kotlinx.coroutines.withTimeout(10_000) { while (!f()) kotlinx.coroutines.delay(20) }
    private fun rec(id: String, start: Long, stop: Long, vararg links: String) = Recording(id, "p", "1", "One", title = "News: at 9?", start = start, stop = stop, links = links.map(Vault::lock))
    private fun ts(n: Int) = okio.Buffer().write(ByteArray(n) { 0x47 })

    @Test fun aRefusedRecordingGoesOnTryingAndAPastOneTriesItsNextLink() {
        val s = MockWebServer(); s.dispatcher = object : okhttp3.mockwebserver.Dispatcher() { var n = 0
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = when (request.path) { "/live" -> if (n++ < 2) MockResponse().setResponseCode(403) else MockResponse().setBody(ts(200_000)); "/good" -> MockResponse().setBody(ts(5000)); else -> MockResponse().setResponseCode(404) } }
        val now = System.currentTimeMillis()
        recorder(s, listOf(rec("live", now - 1000, now + 1500, "/live"), rec("past", 1000, 2000, "/bad", "/good").copy(past = true), rec("gone", 1000, 2000, "/bad").copy(past = true), rec("late", 1000, 2000, "/live"))) { r, list ->
            r.tick(); fun of(id: String) = list().first { it.id == id }
            until { list().none { it.state == RecState.RUNNING || it.state == RecState.PLANNED } }
            assertEquals(RecState.DONE, of("live").state); assertTrue(of("live").size >= 200_000); assertEquals("One - News at 9 - " , File(of("live").file!!).name.take(18))
            assertEquals(RecState.DONE to 5000L, of("past").let { it.state to it.size }); assertEquals(RecState.MISSED, of("late").state)
            assertEquals(RecState.FAILED, of("gone").state); assertNull(of("gone").file); assertTrue("404" in of("gone").note!!)
            r.delete("past"); assertEquals(3, list().size); assertEquals(1, File(dir, "rec").listFiles()!!.size)
        }
    }

    @Test fun stoppingKeepsWhatIsSavedAndACrashGoesOnInANewFile() {
        val s = MockWebServer(); s.enqueue(MockResponse().setBody(ts(3_000_000)).throttleBody(200_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
        val now = System.currentTimeMillis(); val left = File(dir, "left.ts").apply { writeText("half") }
        recorder(s, listOf(rec("a", now, now + 3_600_000, "/x"), rec("b", now - 1000, now + 3_600_000, "/x").copy(state = RecState.RUNNING, file = left.path), rec("c", now + 9_000_000, now + 9_900_000, "/x"))) { r, list ->
            r.recover(); assertEquals(RecState.CUT, list()[1].state); val rest = list()[2]; assertTrue(rest.state == RecState.PLANNED && rest.start >= now && rest.file == null)
            r.stop(rest.id); assertEquals(3, list().size); r.tick(); until { (File(list()[0].file ?: "none").length()) > 100_000 }
            r.stop("a"); until { list()[0].state != RecState.RUNNING }; assertEquals(RecState.DONE, list()[0].state); assertTrue(list()[0].size > 100_000); assertEquals(RecState.PLANNED, list()[2].state)
        }
    }

    @Test fun aGameIsFoundInTheGuideThenByChannelName() {
        val h = 3_600_000L; val now = 1_800_000_000_000L
        fun side(id: String, n: String) = org.imdtv.iptvtv.data.sports.Side(id, n, n, n.take(3), null, null)
        val league = org.imdtv.iptvtv.data.sports.leagueById("soccer/eng.1")!!
        val g = org.imdtv.iptvtv.data.sports.Game("1", league, "Premier League", null, now + h, org.imdtv.iptvtv.data.sports.GameState.PRE, "", side("1", "Arsenal"), side("2", "Chelsea"), listOf("Sky Sports"))
        val a = channel("a", "Movies"); val b = channel("b", "Sky Sports Main"); val c = channel("c", "EPL 03: Arsenal v Chelsea"); val d = channel("d", "ENDED | Arsenal v Chelsea"); val e = channel("e", "Sky Sports 2 HD").copy(archiveDays = 2)
        val game = Programme(now + h, now + 3 * h, "Live: Arsenal v Chelsea", null)
        val guide = Guide(mapOf("a" to listOf(Programme(now, now + 4 * h, "A Film", null)), "b" to listOf(Programme(now - h, now + h, "Darts", null), game), "e" to listOf(game)))
        val all = listOf(a, b, c, d, e)
        assertEquals(listOf("b" to false, "e" to false, "c" to true), whereToWatch(g, all, guide, now).map { it.channel.remoteId to it.named })
        // Over: only where catch-up has it.
        assertEquals(listOf("e"), whereToWatch(g.copy(state = org.imdtv.iptvtv.data.sports.GameState.POST), all, guide, now + 5 * h).map { it.channel.remoteId })
        assertEquals(listOf("c", "e"), likelyChannels(g, all).map { it.remoteId })
    }
}
