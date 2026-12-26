package org.imdtv.iptvtv.data.sports

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** #58: answers that can't have changed are read from the cache instead of asking ESPN again. */
class EspnClientTest {
    private val asked = mutableListOf<String>()
    private var code = 200
    private var answer: (String) -> String = { """{"events":[],"children":[]}""" }
    private val agents = mutableListOf<String?>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        asked += chain.request().url.toString(); agents += chain.request().header("User-Agent")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("OK")
            .body(answer(chain.request().url.toString()).toResponseBody("application/json".toMediaType())).build()
    }.build()
    private val espn = EspnClient(http, Json, kotlin.io.path.createTempDirectory("espn").toFile())
    private val pl = leagueById("soccer/eng.1")!!

    @Test fun pastDaysAndStandingsAreAskedOnceTodayEveryTime() = runBlocking {
        repeat(2) { espn.day(listOf(pl), LocalDate.now().minusDays(5)) }
        repeat(2) { espn.standings(pl) }
        repeat(2) { espn.day(listOf(pl), LocalDate.now()) }
        assertEquals(4, asked.size) // past day 1, standings 1, today 2
        assertTrue(agents.all { it!!.startsWith("Ghost Cable TV/") })
    }

    @Test fun emptyDaysAheadAreOneRequestPerSportsDbLeague() = runBlocking {
        for (d in 1L..4L) espn.day(listOf(leagueById("darts/4554")!!), LocalDate.now().plusDays(d))
        assertEquals(1, asked.size)
        assertTrue("eventsnextleague" in asked.single())
    }

    @Test fun espnIsLeftAloneOnceItRefuses() = runBlocking {
        code = 429
        repeat(3) { espn.day(listOf(pl), LocalDate.now()) }
        assertEquals(1, asked.size)
    }

    @Test fun oneEspnHostRefusingAsksTheOtherAndKeepsGoing() = runBlocking {
        val refused = "site.web.api.espn.com"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString(); asked += url
            val no = chain.request().url.host == refused
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (no) 403 else 200).message("OK")
                .body((if (no) "<HTML>Access Denied</HTML>" else """{"events":[],"children":[]}""").toResponseBody("application/json".toMediaType())).build()
        }.build()
        val espn = EspnClient(http, Json, kotlin.io.path.createTempDirectory("espn").toFile())
        repeat(2) { assertTrue(espn.day(listOf(pl), LocalDate.now()) != null) }
        assertEquals(4, asked.size) // each day: the refused host, then the other; no pause
        assertTrue(asked.count { "://site.api.espn.com/" in it } == 2)
    }

    @Test fun aBusyBoxingDayShowsEveryCard() = runBlocking {
        val day = LocalDate.now()
        fun card(n: Int, d: LocalDate = day) = """{"idEvent":"$n","strEvent":"A$n vs B$n","intRound":"$n","strSeason":"2026","dateEvent":"$d","strTimestamp":"${d}T20:00:00","strTime":"20:00:00","strStatus":"NS"}"""
        // Cards 9 to 13 are the day's; its answer has three of them.
        answer = { url -> Regex("r=(\\d+)").find(url)?.groupValues?.get(1)?.toInt()?.let { """{"events":[${card(it, if (it in 9..13) day else day.plusDays(7))}]}""" }
            ?: """{"events":[${listOf(10, 11, 12).joinToString(",") { card(it) }}]}""" }
        val games = espn.day(listOf(leagueById("boxing/4445")!!), day)!!.value
        assertEquals((9..13).toSet(), games.map { it.id.removePrefix("sdb").toInt() }.toSet())
        assertEquals(5, asked.size) // the day, 13, 14 (another day's), 9, 8
    }

    @Test fun theDayBeforeIsNotReadAgainEveryMinute() = runBlocking {
        repeat(3) { espn.day(listOf(leagueById("basketball/nba")!!), LocalDate.now()) }
        assertEquals(4, asked.size) // today three times, yesterday once
    }

    private fun event(n: Int, day: LocalDate) = """{"idEvent":"$n","strEvent":"A$n vs B$n","strHomeTeam":"A$n","strAwayTeam":"B$n","intRound":"1","strSeason":"2026","dateEvent":"$day","strTimestamp":"${day}T20:00:00","strTime":"20:00:00","strStatus":"NS"}"""

    /** The World Juniors and the WHL, 26 Dec 2026: TheSportsDB files an American evening under the next day. */
    @Test fun anEveningInAmericaIsOnItsOwnDay() = runBlocking {
        val before = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Bogota")) // UTC-5 all year
        try {
            val day = LocalDate.now()
            fun at(n: Int, d: LocalDate, t: String) = """{"idEvent":"$n","strEvent":"A$n vs B$n","strHomeTeam":"A$n","strAwayTeam":"B$n","dateEvent":"$d","strTimestamp":"${d}T$t","strTime":"$t","strStatus":"NS"}"""
            answer = { url -> """{"events":[${when { "d=$day" in url -> at(1, day, "01:30:00") + "," + at(2, day, "20:00:00"); "d=${day.plusDays(1)}" in url -> at(3, day.plusDays(1), "01:30:00") + "," + at(4, day.plusDays(1), "18:00:00"); else -> at(9, day.plusDays(1), "18:00:00") }}]}""" }
            val games = espn.day(listOf(leagueById("hockey/5160")!!), day)!!.value
            assertEquals(listOf("sdb2", "sdb3"), games.map { it.id })
        } finally { java.util.TimeZone.setDefault(before) }
    }

    @Test fun whereTheOtherUtcDayIsAskedFor() {
        val day = LocalDate.of(2026, 12, 26); val ohl = leagueById("hockey/5159")!!; val del = leagueById("hockey/4925")!!
        assertEquals(day.plusDays(1), sdbOtherDay(ohl, day, -5)); assertEquals(null, sdbOtherDay(del, day, -5))
        assertEquals(day.minusDays(1), sdbOtherDay(ohl, day, 1)); assertEquals(null, sdbOtherDay(del, day, 1)); assertEquals(null, sdbOtherDay(ohl, day, 0))
        assertEquals(day.minusDays(1), sdbOtherDay(del, day, 9))
        // An event with no time stays on its own date.
        val g = parseSportsDb(Json.parseToJsonElement("""{"events":[{"idEvent":"1","strEvent":"Stage 1","dateEvent":"$day"}]}"""), leagueById("cycling/4465")!!)
        assertEquals(1, sdbLocalDay(g, emptyList(), day, day.plusDays(1), java.time.ZoneOffset.ofHours(-5)).size)
    }

    @Test fun aSportOnItsOwnShowsMoreCompetitions() {
        fun ids(vararg s: Sport, followed: Set<String> = emptySet(), own: Boolean = false) = dayLeagues(s.toList(), followed, own).map { it.id }
        assertTrue("football/college-football" in ids(Sport.AMERICAN_FOOTBALL)); assertFalse("football/college-football" in ids(Sport.AMERICAN_FOOTBALL, Sport.HOCKEY, own = true))
        assertTrue("football/college-football" in ids(Sport.AMERICAN_FOOTBALL, Sport.HOCKEY, followed = setOf("football/college-football")))
        assertTrue("hockey/5159" in ids(Sport.AMERICAN_FOOTBALL, Sport.HOCKEY, own = true)); assertFalse("soccer/eng.3" in ids(Sport.FOOTBALL))
        // Not followed: ESPN's pick of the day; followed: every game.
        fun query(followed: Set<String>) = dayLeagues(listOf(Sport.BASKETBALL), followed, false).first { it.slug == "mens-college-basketball" }.query
        assertEquals("", query(emptySet())); assertTrue("limit" in query(setOf("basketball/mens-college-basketball")))
    }

    @Test fun aPaidKeyTakesTheWholeDayInOneRequest() = runBlocking {
        val day = LocalDate.now()
        answer = { """{"events":[${(1..9).joinToString(",") { event(it, day) }}]}""" }
        val dir = kotlin.io.path.createTempDirectory("espn").toFile()
        val games = EspnClient(http, Json, dir) { "555777" }.day(listOf(leagueById("handball/4980")!!), day)!!.value
        assertEquals(9, games.size)
        assertTrue(asked.single().startsWith("https://www.thesportsdb.com/api/v1/json/555777/eventsday.php"))
        assertTrue(dir.walk().filter { it.isFile }.none { "555777" in it.readText() || "555777" in it.name })
    }

    @Test fun aRefusedKeyFallsBackToTheSharedOneAndIsNotTriedAgain() = runBlocking {
        val day = LocalDate.now()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString(); asked += url
            val bad = "/json/555777/" in url
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (bad) 400 else 200).message("OK")
                .body((if (bad) """{"Message":"Invalid Premium API key"}""" else """{"events":[${event(1, day)}]}""").toResponseBody("application/json".toMediaType())).build()
        }.build()
        val espn = EspnClient(http, Json, kotlin.io.path.createTempDirectory("espn").toFile()) { "555777" }
        assertEquals(1, espn.day(listOf(leagueById("handball/4980")!!), day)!!.value.size)
        assertEquals(1, espn.day(listOf(leagueById("snooker/4555")!!), day)!!.value.size)
        assertEquals(listOf(true, false, false), asked.map { "/json/555777/" in it })
        assertTrue(!espn.ownSportsDb)
    }

    @Test fun theOverrideDecidesWhichKeyIsUsed() {
        fun use(own: Boolean, key: String, default: String) = org.imdtv.iptvtv.data.settings.keyInUse(own, key, default)
        assertEquals("app", use(false, "mine", "app")); assertEquals("mine", use(true, " mine ", "app")); assertEquals("app", use(true, "", "app"))
        assertEquals("mine", use(false, "mine", "")); assertEquals("", use(false, "", ""))
    }

    // --- Team lists ---
    private val file = java.io.File("src/main/assets/sports_teams.txt").readText()
    private val lists = parseTeamFile(file)
    private fun client(favourites: Set<String> = emptySet(), key: String? = null) =
        EspnClient(http, Json, kotlin.io.path.createTempDirectory("espn").toFile(), { file }, { favourites }) { key }

    @Test fun everyTeamSportsLeagueHasItsTeams() = runBlocking {
        val missing = LEAGUES.filter { it.sdb && hasTeams(it) && lists[it.id].orEmpty().size < 2 }
        assertEquals(emptyList<String>(), missing.map { "${it.id} ${it.name}" })
        assertEquals("lists of leagues the app hasn't got", emptyList<String>(), lists.keys.filter { leagueById(it) == null })
        assertEquals(setOf("BC Lions", "Calgary Stampeders", "Edmonton Elks", "Hamilton Tiger-Cats", "Montreal Alouettes", "Ottawa Redblacks", "Saskatchewan Roughriders", "Toronto Argonauts", "Winnipeg Blue Bombers"),
            client().teams(leagueById("football/4405")!!).map { it.name }.toSet())
        assertEquals(20, client().teams(leagueById("hockey/5159")!!).size)
        assertTrue(client().teams(leagueById("hockey/5643")!!).size > 50) // the Memorial Cup: any of the three leagues'
        assertEquals(0, asked.size) // the lists come with the app
        assertTrue(lists.values.flatten().all { it.logo == null || it.logo!!.startsWith("https://") })
        assertFalse(hasTeams(leagueById("wrestling/4444")!!)); assertFalse(hasTeams(leagueById("motorsport/4407")!!))
    }

    @Test fun aPaidKeyAsksForTheLeaguesTeamsButNotAnothers() = runBlocking {
        val cfl = leagueById("football/4405")!!
        fun teams(league: String) = """{"teams":[${(1..9).joinToString(",") { """{"idTeam":"$it","strTeam":"T$it","idLeague":"$league","strBadge":"https://x/$it.png"}""" }}]}"""
        answer = { teams("4405") }
        assertEquals("T1", client(key = "555777").teams(cfl).first().name)
        answer = { teams("4396") }
        assertEquals("BC Lions", client(key = "555777").teams(cfl).first().name)
    }

    @Test fun espnsEmptyListFallsBackToTheAppsOwn() = runBlocking {
        answer = { """{"sports":[{"leagues":[{"teams":[]}]}]}""" }
        assertTrue(client().teams(leagueById("lacrosse/mens-college-lacrosse")!!).size > 60)
        assertEquals(0, client().teams(pl).size)
    }

    @Test fun aFavouriteTeamsLeagueIsFound() {
        val c = client()
        assertEquals("football/4405", c.sdbLeagueOf(Sport.AMERICAN_FOOTBALL, "135006", "BC Lions")?.id)
        assertEquals("hockey/5159", c.sdbLeagueOf(Sport.HOCKEY, "144344", "Ottawa 67's")?.id) // not the Memorial Cup
        assertEquals(null, c.sdbLeagueOf(Sport.AMERICAN_FOOTBALL, "12", "Kansas City Chiefs"))
    }

    @Test fun aFavouriteTeamsGameIsInADayTheSharedKeyCutsShort() = runBlocking {
        val day = LocalDate.now(); val ohl = leagueById("hockey/5159")!!
        fun game(n: Int, home: String) = event(n, day).replace("\"intRound\":\"1\"", "\"intRound\":\"0\",\"idHomeTeam\":\"$home\",\"idAwayTeam\":\"9\",\"idLeague\":\"5159\",\"strHomeTeamBadge\":\"https://x/b.png\"")
        answer = { u -> if ("eventslast" in u) """{"results":[${game(50, "144354")}]}""" else if ("eventsnext" in u) """{"events":null}""" else """{"events":[${(1..3).joinToString(",") { game(it, "$it") }}]}""" }
        assertEquals(3, client().day(listOf(ohl), day)!!.value.size)
        val games = client(setOf("hockey:144354")).day(listOf(ohl), day)!!.value
        assertEquals(4, games.size); assertTrue(games.any { it.has("hockey:144354") }); assertEquals("https://x/b.png", games.first().home.logo)
        assertEquals(listOf("sdb50"), client().teamGames(ohl, "144354")!!.map { it.id })
    }
}
