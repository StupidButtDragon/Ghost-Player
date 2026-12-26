package tv.ghostcable.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.imdtv.iptvtv.data.model.Channel
import org.imdtv.iptvtv.data.sports.*
import java.io.File
import java.time.LocalDate

/** A channel showing a game; [programme] is what the guide has, or one made from the channel's own name. */
data class OnTv(val channel: Channel, val programme: Programme, val named: Boolean)

/** An event channel its provider renamed as over ("ENDED | Australia - New Zealand"). */
private val ENDED = Regex("""^\W*(ended|end)\b""", RegexOption.IGNORE_CASE)

/** How well [text] names [g]: 0 best, null = not at all. The Android app's own rules. */
internal fun strength(text: String, g: Game): Int? { val race = g.race
    return when {
        g.league.sdbWords != null && race != null -> sdbMatch(text, g)
        g.league.sport == Sport.TENNIS -> tennisMatch(text, g)
        race == null -> gameMatch(text, g.home, g.away)
        g.league.sport == Sport.NASCAR -> nascarMatch(text, race); g.league.sport == Sport.INDYCAR -> indyMatch(text, race); g.league.sport == Sport.GOLF -> golfMatch(text, race)
        else -> raceMatch(text, race)
    }
}

/** The channels showing [g] at its start (or now, once on), by the guide and then by their own names; a finished game's only where catch-up still has it. */
fun whereToWatch(g: Game, channels: List<Channel>, guide: Guide?, now: Long = System.currentTimeMillis()): List<OnTv> {
    val over = g.state == GameState.POST; val at = if (over) g.start else maxOf(now, g.start)
    val asked = HashMap<String, Int>() // copies of a channel share their programmes; -1 = not this game
    fun ask(text: String) = asked.getOrPut(text) { strength(text, g) ?: -1 }.takeIf { it >= 0 }
    val hits = ArrayList<Pair<OnTv, Int>>()
    for (c in channels) {
        if (isDivider(c) || over && (c.archiveDays ?: 0) * 86_400_000L < now - g.start) continue
        val p = guide?.day(c)?.let { l -> guide.at(c, at + 10 * 60_000)?.takeIf { it.start >= at - 10 * 60_000 } ?: guide.at(c, at) ?: l.firstOrNull { it.start in at..at + 10 * 60_000 } }
        if (p != null) { val text = p.title + ". " + p.about.orEmpty(); val m = ask(text); if (m != null) { hits += OnTv(c, p, false) to m; continue } }
        if (!over && !ENDED.containsMatchIn(c.name)) ask(c.name)?.let { hits += OnTv(c, Programme(g.start, maxOf(usualEnd(g), now + 30 * 60_000), title(g), null), true) to it + 10 }
    }
    return hits.sortedBy { it.second }.map { it.first }.take(40)
}

/** Channels named for the competition or for a broadcaster the scores service lists: worth a try when nothing names the game. */
fun likelyChannels(g: Game, channels: List<Channel>): List<Channel> = if (g.state == GameState.POST) emptyList() else
    channels.filter { c -> !isDivider(c) && !ENDED.containsMatchIn(c.name) && (namedFor(c.name, g.league) || g.broadcasts.distinct().take(4).any { broadcasterChannel(c.name, it) }) }.take(20)

fun title(g: Game) = g.race?.gp ?: "${g.home.name} v ${g.away.name}"

/** SportsHub's data. The Android app's client does the asking, so both know the same sports. */
class SportsHub(private val app: App, private val scope: CoroutineScope, dir: File) {
    enum class Tab { GAMES, ON_NOW, TABLES, FOLLOW }
    var tab by mutableStateOf(Tab.GAMES)
    var day by mutableStateOf(LocalDate.now())
    var games by mutableStateOf<List<Game>?>(null); private set
    var failed by mutableStateOf(false); private set
    var chosen by mutableStateOf<Game?>(null); private set
    var match by mutableStateOf<Match?>(null); private set
    var onTv by mutableStateOf<List<OnTv>?>(null); private set
    var likely by mutableStateOf<List<Channel>>(emptyList()); private set
    private var looking: Job? = null
    private var shown: Any? = null

    /** The key opened once per saved value: Windows is asked for it otherwise with every request. */
    private var opened: Pair<String, String>? = null
    private fun key(): String? { val saved = app.config.sportsDbKey; val o = opened?.takeIf { it.first == saved } ?: (saved to Vault.open(saved)).also { opened = it }; return o.second.trim().ifEmpty { null } }

    val client = EspnClient(http.newBuilder().addInterceptor { c ->
        val r = c.request().newBuilder().header("User-Agent", "Ghost Cable TV/$VERSION (Windows)")
        // The build machines' walk through the app answers for the scores services itself.
        System.getenv("GHOST_SELF_TEST_SERVER")?.let { s -> val u = c.request().url; r.url(s.toHttpUrl().newBuilder().encodedPath("/scores" + u.encodedPath).encodedQuery(u.encodedQuery).build()) }
        c.proceed(r.build())
    }.build(), Json { ignoreUnknownKeys = true; isLenient = true }, dir,
        teamFile = { SportsHub::class.java.getResource("/sports_teams.txt")!!.readText() }, favourites = { app.config.teams.map(::favouriteTeamKey).toSet() }, sportsDbKey = ::key)

    /** Null = all sports. */
    val sport: Sport? get() = Sport.entries.find { it.key == app.config.sport }
    fun choose(s: Sport?) { app.set { it.copy(sport = s?.key ?: "") }; open(null) }

    /** Competitions asked for a day's games: those that need following only once they are. */
    private fun dayLeagues(): List<League> { val c = app.config; val one = sport
        return LEAGUES.filter { one == null || it.sport == one }.filter { it.id in c.leagues || !it.optIn && (!it.extra || one != null || client.ownSportsDb) } }

    /** Keeps the day's games fresh; runs while they are on screen. */
    suspend fun watch() {
        val leagues = dayLeagues(); val d = day; val now = sport to d
        if (shown != now) { shown = now; games = null }
        failed = false
        suspend fun ask(cache: Boolean, quiet: Set<League>) = try { client.day(leagues, d, cache, quiet)?.value } catch (e: CancellationException) { throw e } catch (e: Exception) { log("Scores: $e"); null }
        if (games == null) ask(true, emptySet())?.takeIf { it.isNotEmpty() }?.let { games = it }
        while (true) {
            // Only competitions with a game on, or about to be, are asked again each minute.
            val at = System.currentTimeMillis(); val busy = games.orEmpty().filter { it.state == GameState.IN || it.state == GameState.PRE && it.start < at + 10 * 60_000 }.map { it.league }.toSet()
            val new = ask(false, if (games == null) emptySet() else leagues.toSet() - busy)
            if (new != null) { games = new; chosen?.let { c -> new.find { it.id == c.id }?.let { chosen = it } } }
            failed = new == null && games == null
            delay(if (failed) 20_000 else 60_000)
        }
    }

    /** Favourites first, then by competition. */
    fun listed(): List<Pair<String, List<Game>>> { val c = app.config
        val (mine, rest) = favouritesFirst(games.orEmpty(), c.teams, c.leagues)
        val order = LEAGUES.withIndex().associate { it.value.id to it.index }
        return listOf("Yours" to mine).filter { it.second.isNotEmpty() } + rest.groupBy { (it.league.id to it.leagueName) }.entries.sortedBy { order[it.key.first] ?: Int.MAX_VALUE }
            .map { (k, l) -> k.second.ifEmpty { l.first().league.name } to l.sortedWith(compareBy({ when (it.state) { GameState.IN -> 0; GameState.PRE -> 1; GameState.POST -> 2 } }, { it.start })) }
    }

    /** Opens [g]: its channels and match page. */
    fun open(g: Game?) {
        looking?.cancel(); chosen = g; match = null; onTv = null; likely = emptyList()
        if (g == null) return
        looking = scope.launch {
            launch {
                val all = app.catalogue?.channels.orEmpty(); val guide = app.guide
                val found = withContext(Dispatchers.Default) { whereToWatch(g, all, guide) }
                if (found.isEmpty()) likely = withContext(Dispatchers.Default) { likelyChannels(g, all) }
                onTv = found
            }
            if (!g.league.sdb && g.race == null) while (true) {
                try { match = client.match(g).value } catch (e: CancellationException) { throw e } catch (e: Exception) { log("Match: ${e.javaClass.simpleName}") }
                if (chosen?.state != GameState.IN) break
                delay(60_000)
            }
        }
    }

    fun isFollowed(l: League) = l.id in app.config.leagues
    fun follow(l: League) = app.set { it.copy(leagues = if (l.id in it.leagues) it.leagues - l.id else it.leagues + l.id) }
    fun isStarred(l: League, t: Side) = teamKey(l, t.id).let { k -> app.config.teams.any { favouriteTeamKey(it) == k } }
    /** A competition that is only fetched once followed is followed with its team. */
    fun star(l: League, t: Side) { val k = teamKey(l, t.id); app.set { c ->
        if (c.teams.any { favouriteTeamKey(it) == k }) c.copy(teams = c.teams.filterNot { favouriteTeamKey(it) == k }.toSet())
        else c.copy(teams = c.teams + favouriteKey(l, t.id, t.name), leagues = if (l.optIn) c.leagues + l.id else c.leagues) } }

    /** The sport in the guide now and in the next half hour. */
    suspend fun onNow(now: Long): List<Pair<GuideSport, List<Channel>>> { val all = app.catalogue?.channels.orEmpty(); val guide = app.guide ?: return emptyList()
        return withContext(Dispatchers.Default) {
            val rows = all.flatMapIndexed { i, c -> if (isDivider(c)) emptyList() else listOfNotNull(guide.at(c, now), guide.next(c, now)?.takeIf { it.start < now + 30 * 60_000 }).map { Triple(it.title, it.start..it.stop, OnChannel(i.toLong(), c.name)) } }
            guideSports(rows, java.util.Locale.getDefault().country == "US").map { s -> s to s.on.map { all[it.id.toInt()] } }
        }
    }
}

fun sportName(s: Sport) = when (s) {
    Sport.FOOTBALL -> "Football"; Sport.AMERICAN_FOOTBALL -> "American Football"; Sport.HOCKEY -> "Ice Hockey"; Sport.RUGBY -> "Rugby Union"; Sport.AUSSIE_RULES -> "Australian Rules"
    Sport.F1 -> "Formula 1"; Sport.MMA -> "UFC (MMA)"; Sport.NASCAR -> "NASCAR"; Sport.INDYCAR -> "IndyCar"; Sport.GAELIC -> "Gaelic Games"; Sport.SKATING -> "Figure Skating"
    else -> s.name.split('_').joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }
}
fun regionName(r: Region) = r.country?.let { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH) } ?: if (r == Region.NONE) "" else r.name.lowercase().replaceFirstChar(Char::uppercase)
