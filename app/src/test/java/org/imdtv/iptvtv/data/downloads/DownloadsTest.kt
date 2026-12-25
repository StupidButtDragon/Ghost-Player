package org.imdtv.iptvtv.data.downloads

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okio.Buffer
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.inMemoryDb
import org.imdtv.iptvtv.data.db.insertTestProvider
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.source.StreamRequest
import org.imdtv.iptvtv.recording.FileStore
import org.imdtv.iptvtv.recording.RecStorage
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class DownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var db: AppDatabase
    private var provider = 0L
    private var limit: Int? = 1
    @Volatile private var others = 0
    private var route: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(404) }
    private val film = ByteArray(3 shl 20) { (it * 31).toByte() }
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String?>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { asked += request.getHeader("Range"); return route(request) } }
        server.start(); db = inMemoryDb(); provider = runBlocking { db.insertTestProvider() }
    }
    @After fun tearDown() { db.close(); server.shutdown() }

    private val downloads by lazy { Downloads(db, OkHttpClient(), start = {}, folder = { FileStore(RecStorage.USB, File(tmp.root, "d")) }, link = { _, url -> StreamRequest(url, emptyMap()) },
        limit = { limit }, inUse = { _, starting -> if (starting) maxOf(1, others) else others }, pollMs = 50) }
    private fun row(path: String = "/movie/1.mkv", id: Long = 1) = DownloadEntity(providerId = provider, kind = Kind.MOVIE, itemId = id, episode = "", name = "The Film: Part 1?", poster = null, url = server.url(path).toString(), addedAt = id)
    private suspend fun all() = db.downloadDao().observe().first()
    private fun files() = File(tmp.root, "d").listFiles().orEmpty().toList()
    /** A server that can start in the middle. */
    private fun ranges(slow: Boolean = false): (RecordedRequest) -> MockResponse = { r ->
        val from = r.getHeader("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        MockResponse().setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(film, from, film.size - from)).also { if (slow) it.throttleBody(128 * 1024, 50, TimeUnit.MILLISECONDS) }
    }
    private suspend fun until(what: String, done: suspend () -> Boolean) = try { withTimeout(10_000) { while (!done()) delay(20) } } catch (e: TimeoutCancellationException) { throw AssertionError("no: $what; ${all()}") }

    @Test fun aPlaceIsTriedBeforeItIsTaken() {
        val dir = java.io.File.createTempFile("place", "").apply { delete(); mkdirs() }
        assertTrue(canWrite(org.imdtv.iptvtv.recording.FileStore(org.imdtv.iptvtv.recording.RecStorage.USB, java.io.File(dir, "Downloads"))))
        assertEquals("nothing left behind", 0, java.io.File(dir, "Downloads").list()!!.size)
        val file = java.io.File(dir, "file").apply { writeText("x") }
        assertTrue("not a folder", !canWrite(org.imdtv.iptvtv.recording.FileStore(org.imdtv.iptvtv.recording.RecStorage.USB, java.io.File(file, "Downloads"))))
        dir.deleteRecursively()
    }

    @Test fun savesTheFilmWhole() = runBlocking {
        route = ranges(); downloads.add(listOf(row())); downloads.add(listOf(row())); downloads.run()
        val d = all().single()
        assertEquals(DownloadStatus.DONE, d.status); assertEquals(100, d.percent); assertEquals(film.size.toLong(), d.bytes)
        assertEquals("The Film Part 1 (${d.id}).mkv", files().single().name); assertArrayEquals(film, files().single().readBytes())
        assertEquals(files().single().path, downloads.fileOf(provider, Kind.MOVIE, 1, "")); assertNull(downloads.fileOf(provider, Kind.SERIES, 1, ""))
        downloads.delete(d.id); assertEquals(0, files().size); assertEquals(0, all().size)
    }

    @Test fun pausedItGoesOnFromWhereItWas() = runBlocking {
        route = ranges(slow = true); downloads.add(listOf(row()))
        val run = launch(Dispatchers.Default) { downloads.run() }
        until("some of it") { files().firstOrNull()?.length()?.let { it > 200_000 } == true }
        downloads.pause(all().single().id); withTimeout(5_000) { run.join() }
        val part = files().single().length(); assertTrue(part < film.size); assertEquals(DownloadStatus.PAUSED, all().single().status)
        assertNull("half a film isn't played", downloads.fileOf(provider, Kind.MOVIE, 1, ""))
        route = ranges(); asked.clear(); downloads.resume(all().single().id); downloads.run()
        assertEquals(listOf("bytes=$part-"), asked.toList()); assertArrayEquals(film, files().single().readBytes()); assertEquals(DownloadStatus.DONE, all().single().status)
    }

    @Test fun aServerThatOnlyStartsAtTheStartSendsItAllAgain() = runBlocking {
        route = ranges(slow = true); downloads.add(listOf(row()))
        val run = launch(Dispatchers.Default) { downloads.run() }
        until("some of it") { files().firstOrNull()?.length()?.let { it > 200_000 } == true }; downloads.pause(all().single().id); run.join()
        route = { MockResponse().setBody(Buffer().write(film)) }; downloads.resume(all().single().id); downloads.run()
        assertArrayEquals(film, files().single().readBytes())
    }

    @Test fun letsGoOfItsStreamWhenSomethingPlays() = runBlocking {
        route = ranges(slow = true); downloads.add(listOf(row()))
        val run = launch(Dispatchers.Default) { downloads.run() }
        until("running") { files().firstOrNull()?.length()?.let { it > 200_000 } == true }
        downloads.makeWay(); others = 1 // Play was pressed
        until("waiting") { all().single().status == DownloadStatus.WAITING && downloads.holding.value }
        val n = files().single().length(); delay(300); assertEquals("nothing is fetched while watching", n, files().single().length())
        route = ranges(); others = 0; withTimeout(10_000) { run.join() }
        assertArrayEquals(film, files().single().readBytes()); assertFalse(downloads.holding.value)
    }

    @Test fun withRoomForBothItGoesOn() = runBlocking {
        limit = 2; route = ranges(slow = true); downloads.add(listOf(row()))
        val run = launch(Dispatchers.Default) { downloads.run() }
        until("running") { files().firstOrNull()?.length()?.let { it > 200_000 } == true }
        downloads.makeWay(); others = 1; withTimeout(10_000) { run.join() }
        assertEquals("asked for once", 1, asked.size); assertArrayEquals(film, files().single().readBytes())
    }

    @Test fun oneThatIsRefusedDoesntHoldUpTheNext() = runBlocking {
        val good = ranges(); route = { r -> when (r.path) { "/movie/1.mkv" -> MockResponse().setResponseCode(403); "/movie/2.mkv" -> MockResponse().setHeader("Content-Type", "text/html").setBody("<html>too many connections</html>"); else -> good(r) } }
        downloads.add(listOf(row(), row("/movie/2.mkv", 2), row("/movie/3.mkv", 3))); downloads.run()
        val by = all().associateBy { it.itemId }
        assertEquals(DownloadFault.REFUSED, by[1]!!.fault); assertEquals(DownloadFault.REFUSED, by[2]!!.fault); assertEquals(DownloadStatus.DONE, by[3]!!.status)
        route = good; downloads.add(listOf(row())); downloads.run(); assertEquals("asked for again", DownloadStatus.DONE, all().first { it.itemId == 1L }.status)
    }

    @Test fun deletedWhileItIsSavedLeavesNothingBehind() = runBlocking {
        route = ranges(slow = true); downloads.add(listOf(row()))
        val run = launch(Dispatchers.Default) { downloads.run() }
        until("running") { files().firstOrNull()?.length()?.let { it > 200_000 } == true }
        downloads.delete(all().single().id); withTimeout(5_000) { run.join() }; assertEquals(0, files().size)
    }

    @Test fun aPlaylistOfPiecesIsOneFile() = runBlocking {
        route = { r -> when { r.path == "/movie/1.m3u8" -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\na.ts\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST\n")
            r.path!!.endsWith("a.ts") -> MockResponse().setBody("aaaa"); else -> MockResponse().setBody("bbbb") } }
        downloads.add(listOf(row("/movie/1.m3u8"))); downloads.run()
        assertEquals("aaaabbbb", files().single().readText()); assertTrue(files().single().name.endsWith(".ts")); assertEquals(DownloadStatus.DONE, all().single().status)
    }

    @Test fun filesOnTheHomeNetworkArentSaved() { assertFalse(canDownload("smb://nas/a.mkv")); assertFalse(canDownload(null)); assertTrue(canDownload("http://h/1.mp4")) }

    @Test fun aFolderThatIsGoneSaysSoAndComesBack() = runBlocking {
        var there = false
        val d = Downloads(db, OkHttpClient(), start = {}, folder = { if (there) FileStore(RecStorage.USB, File(tmp.root, "d")) else null }, link = { _, url -> StreamRequest(url, emptyMap()) }, limit = { null }, inUse = { _, starting -> if (starting) 1 else 0 }, pollMs = 50)
        route = ranges(); d.add(listOf(row())); d.run()
        assertEquals(DownloadFault.PLACE, all().single().fault); assertEquals(0, files().size)
        there = true; d.resume(all().single().id); d.run()
        assertEquals(DownloadStatus.DONE, all().single().status); assertArrayEquals(film, files().single().readBytes())
    }

    @Test fun whereNewOnesGo() {
        val c = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        fun dir(to: String?, usb: File? = null) = downloadStore(c, to, usb)?.create("x.mkv")?.also { it.second.close() }?.first
        val here = File(c.filesDir, "downloads").path; val usb = File(tmp.newFolder(), "Recordings")
        assertTrue(dir(null)!!.startsWith(here)); assertTrue("as recordings do", dir(null, usb)!!.startsWith(usb.parent!! + "/Downloads")); assertTrue(dir(HERE, usb)!!.startsWith(here))
        assertNull("a drive that is out", downloadStore(c, "/storage/GONE/Downloads", usb)); assertNull("a folder never allowed", downloadStore(c, "content://x/tree/primary%3AFilms", null))
        assertEquals("Films", pickedName("primary:Movies/Films")); assertNull(pickedName("1234-ABCD:")); assertEquals("Downloads", pickedName("downloads"))
        val f = SavedFiles(c); assertTrue(f.own(here + "/a")); assertFalse(f.own(usb.path)); assertEquals(0L, f.length("content://gone/1")); assertFalse(f.exists("content://gone/1"))
        assertTrue(org.imdtv.iptvtv.recording.isRecordingLocation("content://x/1"))
    }
}
