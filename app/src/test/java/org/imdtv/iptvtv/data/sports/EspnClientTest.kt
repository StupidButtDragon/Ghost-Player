package org.imdtv.iptvtv.data.sports

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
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
}
