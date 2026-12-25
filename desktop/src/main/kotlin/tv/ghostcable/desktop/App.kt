package tv.ghostcable.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.imdtv.iptvtv.data.model.Channel
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.model.Movie
import org.imdtv.iptvtv.data.model.MovieDetail
import org.imdtv.iptvtv.data.model.Series
import org.imdtv.iptvtv.data.model.SeriesDetail
import org.imdtv.iptvtv.ui.vod.VersionRow
import org.imdtv.iptvtv.ui.vod.searchRun
import org.imdtv.iptvtv.ui.vod.versionsOf
import java.io.File

enum class Page { LIVE, GUIDE, SPORTS, MOVIES, SERIES, RECORDINGS, SETTINGS }

/** What's on the player: a channel, a film, an episode, a recording or a programme from a channel's [past]. */
data class Playing(val title: String, val channel: Channel? = null, val place: String? = null, val next: (() -> Unit)? = null, val past: Past? = null)
/** Catch-up: [programme] of [channel], asked for from [from] ms into it. */
data class Past(val channel: Channel, val programme: Programme, val from: Long)

/** One line of the quality pop-up. */
data class Choice(val label: String, val start: () -> Unit)
data class QualityAsk(val title: String, val poster: String?, val choices: List<Choice>)

const val FAVOURITES = "\u0001favourites"
const val ALL = "\u0001all"

/** The app's state. Everything here is read and written on the UI thread; slow work goes to IO. */
class App(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main), dir: File = dataDir) {
    private val file = ConfigFile(File(dir, "config.json"))
    private val playlistsDir = File(dir, "playlists").apply { mkdirs() }
    var config by mutableStateOf(file.read()); private set
    val player = Player(config.volume, config.hardware)

    var page by mutableStateOf(Page.LIVE)
    var library by mutableStateOf<Library?>(null); private set
    var catalogue by mutableStateOf<Catalogue?>(null); private set
    var guide by mutableStateOf<Guide?>(null); private set
    /** What's loading, for the screen; null = nothing. */
    var step by mutableStateOf<String?>(null); private set
    var guideLoading by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null)
    /** Adding a playlist (null = not), or changing one. */
    var editing by mutableStateOf<Playlist?>(null)
    var adding by mutableStateOf(false)
    var newVersion by mutableStateOf<NewVersion?>(null); private set
    /** A short message at the bottom of the window; it goes by itself. */
    var notice by mutableStateOf<String?>(null); private set
    /** The window was closed while something records or is about to: asked first. */
    var closing by mutableStateOf(false)
    /** How many streams the playlist's login allows at once; null = unknown. */
    private var limit: Int? = null

    var playing by mutableStateOf<Playing?>(null); private set
    /** The player fills the window (else it's the small one on Live TV). */
    var theatre by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var ask by mutableStateOf<QualityAsk?>(null)

    var liveCategory by mutableStateOf(ALL)
    var movieCategory by mutableStateOf(ALL)
    var seriesCategory by mutableStateOf(ALL)
    var movie by mutableStateOf<Movie?>(null); private set
    var movieDetail by mutableStateOf<MovieDetail?>(null); private set
    var show by mutableStateOf<Series?>(null); private set
    var showDetail by mutableStateOf<SeriesDetail?>(null); private set
    var detailProblem by mutableStateOf<String?>(null); private set

    private var loading: Job? = null
    private var guiding: Job? = null
    private var detailing: Job? = null

    val recorder = Recorder(scope, providerHttp, { config.recordings }, { f -> set { it.copy(recordings = f(it.recordings)) } }, ::recordFolder, ::recordRequest)
    val sports = SportsHub(this, scope, File(dir, "sports"))

    init {
        recorder.recover()
        scope.launch { while (true) { recorder.tick(); Awake.keep(recorder.running.isNotEmpty(), player.state == PlayState.PLAYING); delay(5_000) } }
        config.active?.let { id -> config.playlists.find { it.id == id } }?.let { open(it.opened()) }
        scope.launch { while (true) { delay(10_000); keepPlace() } }
        scope.launch { runCatching { newVersion = newerVersion() }.onFailure { log("Version check: $it") } }
    }

    fun set(f: (Config) -> Config) { config = f(config); val c = config; scope.launch(Dispatchers.IO) { runCatching { file.write(c) }.onFailure { log("Settings not saved: $it") } } }

    // Playlists

    /** Loads [p] and only then saves it, so a wrong login never replaces a working one. */
    fun add(p: Playlist) = open(p, save = true)
    fun choose(id: String) { config.playlists.find { it.id == id }?.let { open(it.opened()); set { c -> c.copy(active = id) } } }
    fun refresh() { library?.let { open(it.playlist, fresh = true) } }

    private fun open(p: Playlist, save: Boolean = false, fresh: Boolean = false) {
        loading?.cancel(); problem = null
        val lib = Library(p, config.hls, playlistsDir)
        loading = scope.launch {
            step = "Opening ${p.name}…"
            try {
                val old = if (save || fresh) null else withContext(Dispatchers.IO) { lib.saved() }
                if (old != null) { show(lib, old, false); step = null }
                // The provider's list is asked again once a day.
                if (old == null || System.currentTimeMillis() - old.loadedAt > 24 * 3_600_000L) {
                    val new = lib.load { s -> scope.launch { if (step != null) step = s } }
                    if (save) set { c -> c.copy(playlists = c.playlists.filter { it.id != p.id } + p.saved(), active = p.id) }
                    adding = false; editing = null
                    show(lib, new, save || fresh)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                log("Playlist failed: ${e.javaClass.simpleName}")
                if (save || catalogue == null || fresh) problem = plainError(e)
            } finally { step = null }
        }
    }

    private fun show(lib: Library, c: Catalogue, freshGuide: Boolean) {
        if (library?.playlist?.id != lib.playlist.id) { stop(); guide = null; liveCategory = ALL; movieCategory = ALL; seriesCategory = ALL; closeDetail() }
        library = lib; catalogue = c; limit = null
        scope.launch { val n = lib.maxStreams(); if (library === lib) limit = n }
        guiding?.cancel(); guiding = scope.launch {
            guideLoading = true
            try { guide = lib.guide(c, freshGuide) } catch (e: CancellationException) { throw e } catch (e: Exception) { log("Guide failed: $e") } finally { guideLoading = false }
        }
    }

    fun remove(id: String) {
        config.playlists.find { it.id == id }?.let { Library(it.opened(), false, playlistsDir).forget() }
        set { c -> c.copy(playlists = c.playlists.filter { it.id != id }, active = c.active.takeIf { it != id }, favourites = c.favourites.filterNot { it.startsWith("$id/") }.toSet(),
            recordings = c.recordings.filterNot { it.playlist == id && it.state == RecState.PLANNED },
            places = c.places.filterKeys { !it.startsWith("$id/") }, lastChannel = c.lastChannel - id) }
        if (library?.playlist?.id == id) { loading?.cancel(); guiding?.cancel(); stop(); library = null; catalogue = null; guide = null; config.playlists.firstOrNull()?.let { choose(it.id) } }
    }

    private fun key(kind: String, id: String) = "${library?.playlist?.id}/$kind/$id"

    // Live TV

    fun isFavourite(c: Channel) = key("live", c.remoteId) in config.favourites
    fun favourite(c: Channel) = key("live", c.remoteId).let { k -> set { it.copy(favourites = if (k in it.favourites) it.favourites - k else it.favourites + k) } }
    fun channelsIn(category: String): List<Channel> = catalogue?.channels.orEmpty().let { l -> when (category) { ALL -> l; FAVOURITES -> l.filter(::isFavourite); else -> l.filter { it.categoryRemoteId == category } } }

    fun watch(c: Channel, full: Boolean = false) {
        if (playing?.channel?.remoteId == c.remoteId && player.state != PlayState.FAILED) { theatre = theatre || full; return }
        val lib = library ?: return
        keepPlace(); playing = Playing(c.name, channel = c); if (full) theatre = true
        if (c.drm != null) { player.stop(); problem = "${c.name} is copy-protected, which the Windows app can't play yet."; playing = null; return }
        set { it.copy(lastChannel = it.lastChannel + (lib.playlist.id to c.remoteId)) }
        player.play(lib.stream(c.streamUrl), live = true)
    }
    /** [p] from [c]'s past, or one still on from its start. */
    fun watchPast(c: Channel, p: Programme, from: Long = 0) {
        val lib = library ?: return
        keepPlace(); val now = Playing("${p.title} · ${c.name}", past = Past(c, p, from)); playing = now; theatre = true; player.stop()
        scope.launch {
            // Servers cut the past to the minute.
            val start = p.start + from / 60_000 * 60_000
            val links = try { lib.past(c, start, p.stop) } catch (e: CancellationException) { throw e } catch (e: Exception) { log("Catch-up: $e"); emptyList() }
            if (playing !== now) return@launch
            if (links.isEmpty()) { stop(); say("${c.name} has no catch-up for this programme."); return@launch }
            player.play(lib.stream(links.first()), live = false, others = links.drop(1).map(lib::stream))
        }
    }
    /** The place and length to show: a past programme's own, as its stream doesn't know them. */
    val position: Long get() = playing?.past?.let { it.from / 60_000 * 60_000 + player.position } ?: player.position
    val length: Long get() = playing?.past?.let { it.programme.stop - it.programme.start } ?: player.length
    fun seek(ms: Long) {
        val past = playing?.past ?: return player.seek(ms)
        val to = ms.coerceIn(0, (minOf(past.programme.stop, System.currentTimeMillis()) - past.programme.start - 60_000).coerceAtLeast(0))
        // Asked for by the minute: ten seconds on or back would land on the same one.
        val by = to - position; watchPast(past.channel, past.programme, if (by in 0..59_999) position + 60_000 else if (by in -59_999..0) (position - 60_000).coerceAtLeast(0) else to)
    }
    /** What the arrows and buttons jump: the least a past programme can. */
    val jump: Long get() = if (playing?.past != null) 60_000 else 10_000

    // Recordings

    fun say(s: String) { notice = s; scope.launch { delay(6_000); if (notice == s) notice = null } }
    fun recordFolder(): File = config.recordTo?.let(::File) ?: File(System.getProperty("user.home"), "Videos" + File.separator + "Ghost Cable TV")
    private fun recordRequest(r: Recording, link: String): org.imdtv.iptvtv.data.source.StreamRequest {
        val p = config.playlists.find { it.id == r.playlist }?.opened()
        return org.imdtv.iptvtv.data.source.streamRequest(link, null, p?.takeIf { it.type == PlaylistType.XTREAM }?.let { org.imdtv.iptvtv.data.security.Login(it.user, it.password) })
    }
    /** The planned or running recording of [c] over [start]–[stop]. */
    fun recording(c: Channel, start: Long, stop: Long): Recording? = config.recordings.find { r ->
        r.channelId == c.remoteId && r.playlist == library?.playlist?.id && (r.state == RecState.PLANNED || r.state == RecState.RUNNING) && !r.past && r.start < stop && r.stop > start + 5 * 60_000 }
    /** Records [title] on [c]: a minute early and 3 late, as channels run over. One that's over comes from catch-up. */
    fun record(c: Channel, title: String, start: Long, stop: Long, picture: String? = c.logo) {
        val lib = library ?: return; val now = System.currentTimeMillis()
        if (c.drm != null) return say("${c.name} is copy-protected and can't be recorded.")
        val r = Recording(Recorder.newId(), lib.playlist.id, c.remoteId, c.name, picture, title, start, stop, emptyList())
        if (stop <= now) { scope.launch {
            val links = try { lib.past(c, start, stop) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            if (links.isEmpty()) return@launch say("${c.name} has no catch-up for this programme.")
            set { it.copy(recordings = it.recordings + r.copy(links = links.map(Vault::lock), past = true)) }; recorder.tick(); say("Saving $title. It's under Recordings.")
        }; return }
        recording(c, start, stop)?.let { return say("Already set to record.") }
        set { it.copy(recordings = it.recordings + r.copy(start = maxOf(start - 60_000, now), stop = stop + 3 * 60_000, links = listOf(Vault.lock(c.streamUrl)))) }; recorder.tick()
        say(if (limit == 1) "$title will record. Your playlist allows one stream at a time, so don't watch another channel then." else if (start <= now) "Recording $title" else "$title will record. Keep the app open and the PC on.")
    }
    /** The record button on a channel: starts what's on now (2 hours without a guide), or stops it. */
    fun recordNow(c: Channel) {
        val now = System.currentTimeMillis()
        config.recordings.find { it.channelId == c.remoteId && it.playlist == library?.playlist?.id && it.state == RecState.RUNNING && !it.past }?.let { recorder.stop(it.id); return say("Recording saved") }
        val p = guide?.at(c, now); record(c, p?.title ?: c.name, now, p?.stop ?: (now + 2 * 3_600_000L))
    }
    fun isRecording(c: Channel) = config.recordings.any { it.channelId == c.remoteId && it.playlist == library?.playlist?.id && it.state == RecState.RUNNING && !it.past }
    fun play(r: Recording) {
        val f = r.file?.let(::File)?.takeIf { it.exists() } ?: return say("The file isn't there any more.")
        val k = "rec/${r.id}"; val at = config.places[k]?.takeIf { !seen(it) }?.at ?: 0
        keepPlace(); playing = Playing(r.title, place = k); theatre = true
        player.play(org.imdtv.iptvtv.data.source.StreamRequest(f.toPath().toUri().toString(), emptyMap()), live = false, from = at) { keepPlace(ended = true) }
    }
    /** True: nothing would be lost, so close. Else the question is up. */
    fun mayClose(): Boolean {
        val soon = System.currentTimeMillis() + 12 * 3_600_000L
        closing = config.recordings.any { it.state == RecState.RUNNING || it.state == RecState.PLANNED && it.start < soon }
        return !closing
    }

    /** The channel [by] places away in the list on screen. */
    fun zap(by: Int) {
        val now = playing?.channel ?: return
        val l = channelsIn(liveCategory).filter { !isDivider(it) }.ifEmpty { return }
        val i = l.indexOfFirst { it.remoteId == now.remoteId }
        watch(l[if (i < 0) 0 else (i + by).mod(l.size)])
    }

    // Movies and series

    fun open(m: Movie) {
        movie = m; movieDetail = null; detailProblem = null
        detailing?.cancel(); detailing = scope.launch { movieDetail = detail { library!!.movie(m.remoteId) } }
    }
    fun open(s: Series) {
        show = s; showDetail = null; detailProblem = null
        detailing?.cancel(); detailing = scope.launch { showDetail = detail { library!!.series(s.remoteId) } }
    }
    private suspend fun <T> detail(f: suspend () -> T): T? = try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { log("Details failed: $e"); detailProblem = plainError(e); null }
    fun closeDetail() { detailing?.cancel(); movie = null; show = null; movieDetail = null; showDetail = null; detailProblem = null }

    fun place(kind: Kind, id: String): Place? = config.places[key(if (kind == Kind.MOVIE) "movie" else "episode", id)]
    /** Watched to the end, or near it. */
    fun seen(p: Place?) = p != null && p.length > 0 && p.at > p.length * 95 / 100

    /** Asks which quality first when the playlist has this film in several. */
    fun start(m: Movie, resume: Boolean) {
        val key = key("movie", m.remoteId); val at = if (resume) config.places[key]?.at ?: 0 else 0
        fun go(v: Movie) { val url = v.streamUrl; if (url == null) detailProblem = "The playlist has no link for this movie." else run(Playing(v.name, place = key), url, at) }
        if (!config.askQuality) return go(m)
        scope.launch {
            val c = catalogue ?: return@launch
            val versions = withContext(Dispatchers.Default) {
                val run = searchRun(m.name); val cats = c.movieCategories.associate { it.remoteId to it.name }
                val near = c.movies.filter { it.remoteId == m.remoteId || it.name.contains(run, true) }
                fun row(i: Int) = VersionRow(i.toLong(), near[i].name, near[i].year, i.toLong())
                val me = near.indexOfFirst { it.remoteId == m.remoteId }; if (me < 0) return@withContext emptyList()
                versionsOf(row(me), near.indices.map(::row)) { i -> i?.let { cats[near[it.toInt()].categoryRemoteId] } }.map { (r, n) -> near[r.id.toInt()] to choiceName(n) }
            }
            if (movie?.remoteId != m.remoteId) return@launch
            if (versions.size < 2) go(m) else ask = QualityAsk(m.name, m.poster, versions.map { (v, label) -> Choice(label) { ask = null; go(v) } })
        }
    }

    fun start(s: Series, all: List<Episode>, e: Episode, resume: Boolean) {
        val key = key("episode", e.remoteId); val at = if (resume) config.places[key]?.takeIf { !seen(it) }?.at ?: 0 else 0
        val following = all.getOrNull(all.indexOfFirst { it.remoteId == e.remoteId } + 1)
        run(Playing("${s.name} · S${e.season} E${e.number}", place = key, next = following?.let { n -> { start(s, all, n, true) } }), e.streamUrl, at)
    }

    private fun run(p: Playing, url: String, at: Long) {
        val lib = library ?: return
        keepPlace(); playing = p; theatre = true
        player.play(lib.stream(url), live = false, from = at) { keepPlace(ended = true); p.next?.invoke() }
    }

    /** Remembers where the film or episode is, for Resume. */
    fun keepPlace(ended: Boolean = false) {
        val k = playing?.place ?: return; val len = player.length
        if (len < 60_000 || (!ended && (player.position < 20_000 || player.state !in setOf(PlayState.PLAYING, PlayState.PAUSED)))) return
        val p = Place(if (ended) len else player.position, len, System.currentTimeMillis())
        // The newest 500 are kept.
        set { c -> c.copy(places = (c.places + (k to p)).let { m -> if (m.size > 500) m.entries.sortedByDescending { it.value.seen }.take(500).associate { it.toPair() } else m }) }
    }

    fun stop() { keepPlace(); player.stop(); playing = null; theatre = false; fullscreen = false }
    /** Leaves the big player: a channel plays on in the small one, a film stops. */
    fun leaveTheatre() { fullscreen = false; if (playing?.channel != null && page == Page.LIVE) theatre = false else stop() }
    fun volume(v: Int) { player.changeVolume(v); set { it.copy(volume = player.volume) } }

    fun close() { keepPlace(); recorder.close(); Awake.keep(false, false); runCatching { file.write(config) }; player.close() }
}

/** Rows such as "#### SPORTS ####" that playlists use as headings. */
fun isDivider(c: Channel) = c.name.trimStart().startsWith('#')

private fun choiceName(n: org.imdtv.iptvtv.ui.vod.VersionName) = listOfNotNull(n.quality.label, n.language).joinToString(" · ").ifEmpty { "Other version" }

fun plainError(e: Throwable): String = when (e) {
    is java.net.UnknownHostException -> "Can't find that server. Check the address and your internet connection."
    is java.net.ConnectException, is java.net.SocketTimeoutException, is java.net.NoRouteToHostException -> "The server isn't answering. Check the address and port, or try again later."
    is IllegalArgumentException -> if (e is kotlinx.serialization.SerializationException) "The server's answer wasn't understood. Check that the address is right." else "That address isn't a valid link."
    is javax.net.ssl.SSLException -> "A secure connection couldn't be made. If the address starts with https, try http."
    else -> e.message?.takeIf { it.length < 200 } ?: "Something went wrong (${e.javaClass.simpleName})."
}
