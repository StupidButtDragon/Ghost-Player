package tv.ghostcable.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.sink
import okio.source
import org.imdtv.iptvtv.data.model.Channel
import org.imdtv.iptvtv.data.model.StreamFormat
import org.imdtv.iptvtv.data.net.LenientTls
import org.imdtv.iptvtv.data.security.Login
import org.imdtv.iptvtv.data.security.withLogin
import org.imdtv.iptvtv.data.source.M3uSource
import org.imdtv.iptvtv.data.source.PlaylistSource
import org.imdtv.iptvtv.data.source.XtreamSource
import org.imdtv.iptvtv.data.source.catchUpUrls
import org.imdtv.iptvtv.data.source.m3uCatchUpUrl
import org.imdtv.iptvtv.data.source.splitStreamHeaders
import org.imdtv.iptvtv.data.source.withStreamHeaders
import org.imdtv.iptvtv.data.source.xtreamJson
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A playlist file on this PC is asked for as a link to this name, so the shared code needn't know the difference. */
private const val ON_DISK = "file.on.this.pc"
fun fileLink(f: File): String = okhttp3.HttpUrl.Builder().scheme("http").host(ON_DISK).addQueryParameter("path", f.path).build().toString()

private val fromDisk = Interceptor { chain ->
    val r = chain.request()
    if (r.url.host != ON_DISK) chain.proceed(r) else {
        val f = File(r.url.queryParameter("path").orEmpty())
        if (!f.isFile) throw IOException("The playlist file is gone: ${f.name}")
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(f.source().buffer().asResponseBody(null, f.length())).build()
    }
}

val http: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build() }
/** Playlists and guides: takes a provider's self-signed certificate, as the Android app does. */
internal val providerHttp by lazy { http.newBuilder().sslSocketFactory(LenientTls.socketFactory, LenientTls.trustManager).hostnameVerifier(LenientTls.hostnames).addInterceptor(fromDisk).build() }

/** One playlist: its lists, guide and files on disk. */
class Library(val playlist: Playlist, hls: Boolean, private val dir: File) {
    private val login = if (playlist.type == PlaylistType.XTREAM) Login(playlist.user, playlist.password) else null
    /** An M3U source keeps the list it fetched, so each load gets a new one; details reuse it. */
    @Volatile private var source: PlaylistSource = newSource(hls)
    private val hlsNow = hls
    private fun newSource(hls: Boolean): PlaylistSource = when (playlist.type) {
        PlaylistType.XTREAM -> XtreamSource(playlist.url, playlist.user, playlist.password, if (hls) StreamFormat.HLS else StreamFormat.TS, providerHttp, xtreamJson(), null)
        PlaylistType.M3U -> M3uSource(playlist.url, listOfNotNull(playlist.epgUrl.ifBlank { null }), providerHttp, null)
    }
    private val catalogueFile get() = File(dir, "${playlist.id}.catalogue")
    private fun guideFile(i: Int) = File(dir, "${playlist.id}.guide$i")

    fun saved(): Catalogue? = CatalogueFile.read(catalogueFile)

    suspend fun load(step: (String) -> Unit): Catalogue = withContext(Dispatchers.IO) {
        val s = newSource(hlsNow)
        step("Loading channels…")
        val lc = s.liveCategories(); val ch = s.liveChannels()
        // Channels are the point: an account without films, or a panel failing on them, still gets its TV.
        suspend fun <T> orNone(what: String, f: suspend () -> List<T>): List<T> = try { f() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { log("$what failed: $e"); emptyList() }
        step("Loading movies…")
        val mc = orNone("Movie categories") { s.vodCategories() }; val mv = orNone("Movies") { s.movies() }
        step("Loading series…")
        val sc = orNone("Series categories") { s.seriesCategories() }; val se = orNone("Series") { s.series() }
        if (ch.isEmpty() && mv.isEmpty() && se.isEmpty()) throw IOException("This playlist is empty")
        val epg = (listOf(playlist.epgUrl) + s.epgUrls()).filter { it.isNotBlank() }.distinct()
        source = s
        Catalogue(lc, ch.distinctBy { it.remoteId }, mc, mv.distinctBy { it.remoteId }, sc, se.distinctBy { it.remoteId }, epg, System.currentTimeMillis())
            .also { CatalogueFile.write(catalogueFile, it) }
    }

    /** The guide, downloaded again when over 6 hours old or [fresh]; a failed download keeps the last one. */
    suspend fun guide(c: Catalogue, fresh: Boolean): Guide = withContext(Dispatchers.IO) {
        c.epgUrls.forEachIndexed { i, url ->
            val f = guideFile(i)
            if (!fresh && System.currentTimeMillis() - f.lastModified() < 6 * 3_600_000L) return@forEachIndexed
            try {
                providerHttp.newCall(Request.Builder().url(withLogin(url, login)).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    writeSafely(f) { t -> t.sink().buffer().use { it.writeAll(r.body!!.source()) } }
                }
            } catch (e: Exception) { log("Guide from ${safeUrl(url)} failed: ${e.javaClass.simpleName} ${e.message?.replace(url, "")?.take(80)}") }
        }
        readGuides(c.epgUrls.indices.map(::guideFile).filter { it.exists() }.map { f -> { f.inputStream() } }, c.channels)
    }

    suspend fun movie(id: String) = withContext(Dispatchers.IO) { source.movieDetail(id) }
    suspend fun series(id: String) = withContext(Dispatchers.IO) { source.seriesDetail(id) }
    /** [url] ready to play: the login filled in, and the headers the playlist asks for. */
    fun stream(url: String) = org.imdtv.iptvtv.data.source.streamRequest(url, null, login)
    /** The clock catch-up times are asked for in; asked once, as each question costs a second. */
    @Volatile private var zone: java.util.TimeZone? = null
    /** Links to [start]–[stop] of [c]'s past, best first; login still as placeholders for Xtream. Empty = the channel has no catch-up. */
    suspend fun past(c: Channel, start: Long, stop: Long): List<String> = withContext(Dispatchers.IO) {
        if (c.archiveDays == null) return@withContext emptyList()
        if (playlist.type == PlaylistType.M3U) {
            val (url, headers) = splitStreamHeaders(c.streamUrl)
            m3uCatchUpUrl(url, c.catchupSource, start, stop, System.currentTimeMillis())?.let { return@withContext listOf(withStreamHeaders(it, headers)) }
            // Type "xc": an Xtream server's link with the login in it.
            val seg = url.substringBefore('?').split('/'); if (seg.size < 4) return@withContext emptyList()
            return@withContext catchUpUrls(if ("/live/" in url) url else (seg.dropLast(3) + "live" + seg.takeLast(3)).joinToString("/"), start, stop, java.util.TimeZone.getDefault())
                .map { withStreamHeaders(withLogin(it, Login(seg[seg.size - 3], seg[seg.size - 2])), headers) }
        }
        val z = zone ?: ((source as? XtreamSource)?.serverTimeZone() ?: java.util.TimeZone.getDefault()).also { zone = it }
        catchUpUrls(c.streamUrl, start, stop, z)
    }
    suspend fun maxStreams(): Int? = (source as? XtreamSource)?.let { s -> withContext(Dispatchers.IO) { runCatching { s.maxConnections() }.getOrNull() } }
    fun forget() { dir.listFiles()?.filter { it.name.startsWith(playlist.id + ".") }?.forEach { it.delete() } }
}

/** A newer release of the Windows app, or null. Its releases are "windows-v…"; the plain "v…" ones are the Android app's. */
data class NewVersion(val version: String, val page: String)
suspend fun newerVersion(current: String = VERSION, api: String = "https://api.github.com/repos/StupidButtDragon/Ghost-Player/releases?per_page=30"): NewVersion? = withContext(Dispatchers.IO) {
    val body = http.newCall(Request.Builder().url(api).header("Accept", "application/vnd.github+json").build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); r.body!!.string() }
    fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
    val order = Comparator<String> { a, b -> val x = parts(a); val y = parts(b); (0 until maxOf(x.size, y.size)).map { x.getOrElse(it) { 0 }.compareTo(y.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } ?: 0 }
    kotlinx.serialization.json.Json.parseToJsonElement(body).let { it as kotlinx.serialization.json.JsonArray }.mapNotNull { r ->
        val o = r as kotlinx.serialization.json.JsonObject
        fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        s("tag_name")?.takeIf { it.startsWith("windows-v") && s("draft") != "true" }?.let { NewVersion(it.removePrefix("windows-v"), s("html_url").orEmpty()) }
    }.filter { it.page.startsWith("https://github.com/") }.maxWithOrNull { a, b -> order.compare(a.version, b.version) }?.takeIf { order.compare(it.version, current) > 0 }
}
