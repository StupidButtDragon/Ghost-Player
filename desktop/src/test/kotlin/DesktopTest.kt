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
}
