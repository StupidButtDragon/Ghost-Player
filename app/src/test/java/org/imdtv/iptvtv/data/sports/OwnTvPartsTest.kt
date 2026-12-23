package org.imdtv.iptvtv.data.sports

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The calendar, team pages, On now, likely channels and score alerts brought in with 1.5.0. */
class OwnTvPartsTest {
    private val pl = leagueById("soccer/eng.1")!!
    private fun side(n: String, score: String?) = Side(n, n, n, n.take(3), null, score)
    private fun game(state: GameState, h: String?, a: String?, l: League = pl) = Game("1", l, l.name, null, 0, state, "", side("Home", h), side("Away", a), emptyList())
    private fun kinds(b: Game?, n: Game, spoilerFree: Boolean = false) = scoreAlerts(b, n, spoilerFree).map { it.kind to it.side?.name }

    @Test fun alertsSayWhatChangedAndNothingAtFirst() {
        assertEquals(emptyList<Any>(), kinds(null, game(GameState.IN, "2", "1")))
        assertEquals(listOf(AlertKind.START to null), kinds(game(GameState.PRE, null, null), game(GameState.IN, "0", "0")))
        assertEquals(listOf(AlertKind.START to null, AlertKind.SCORE to "Away"), kinds(game(GameState.PRE, null, null), game(GameState.IN, "0", "1")))
        assertEquals(listOf(AlertKind.SCORE to "Home"), kinds(game(GameState.IN, "1", "1"), game(GameState.IN, "2", "1")))
        assertEquals(emptyList<Any>(), kinds(game(GameState.IN, "2", "1"), game(GameState.IN, "1", "1"))) // ruled out
        assertEquals(listOf(AlertKind.SCORE to "Away", AlertKind.END to null), kinds(game(GameState.IN, "2", "1"), game(GameState.POST, "2", "2")))
        assertEquals(emptyList<Any>(), kinds(game(GameState.IN, "2", "1"), game(GameState.POST, "2", "2"), spoilerFree = true))
        val nba = leagueById("basketball/nba")!!
        assertEquals(emptyList<Any>(), kinds(game(GameState.IN, "20", "11", nba), game(GameState.IN, "22", "11", nba)))
    }

    @Test fun channelsNamedForACompetitionNotForALongerOne() {
        for (c in listOf("EPL 3", "UK: Premier League 1 FHD", "PREMIER LEAGUE EVENT 04")) assertTrue(c, namedFor(c, pl))
        for (c in listOf("Indian Premier League", "IPL 2", "Scottish Premier League", "Premier Sports 1", "Premier League Darts")) assertFalse(c, namedFor(c, pl))
        assertTrue(namedFor("DAZN LaLiga 2", leagueById("soccer/esp.1")!!))
        assertFalse(namedFor("DE: 2. Bundesliga 1", leagueById("soccer/ger.1")!!)); assertFalse(namedFor("Championship Darts", leagueById("soccer/eng.2")!!))
        assertTrue(namedFor("Formel 1 UHD", leagueById("racing/f1")!!)); assertFalse(namedFor("Formula E", leagueById("racing/f1")!!))
        assertTrue(broadcasterChannel("US: PEACOCK EVENT 3", "Peacock")); assertFalse(broadcasterChannel("FOX News", "FOX")); assertTrue(broadcasterChannel("ESPN+ HD", "ESPN+"))
    }

    @Test fun theGuidesSportIsFoundAndOtherShowsAreNot() {
        assertEquals(Sport.FOOTBALL, sportOf("Premier League: Arsenal v Chelsea", true)); assertEquals(Sport.DARTS, sportOf("Premier League Darts", true))
        assertEquals(Sport.AMERICAN_FOOTBALL, sportOf("NFL Football", true)); assertEquals(Sport.F1, sportOf("Formel 1: Training", false)); assertEquals(Sport.RUGBY_LEAGUE, sportOf("Super League Rugby League", true))
        assertEquals(Sport.AMERICAN_FOOTBALL, sportOf("Football: Bears at Packers", true, usa = true)); assertEquals(Sport.FOOTBALL, sportOf("UEFA Champions League Football", false))
        for (t in listOf("Premier Inn: The Story", "La Liga de la Justicia", "Grand Designs", "The Boxing Day Murders", "Ghost Hunters")) assertNull(t, sportOf(t, false))
        val now = 1_000L..2_000L
        val got = guideSports(listOf(Triple("Kiel – Magdeburg", now, OnChannel(1, "Dyn Sport 1")), Triple("Liebe – Lügen", now, OnChannel(2, "Drama 1")),
            Triple("Snooker: Masters", now, OnChannel(3, "Eurosport 1")), Triple("Snooker: masters", now, OnChannel(4, "Eurosport 1 HD"))))
        assertEquals(listOf(Sport.SNOOKER to listOf(3L, 4L), null to listOf(1L)), got.map { g -> g.sport to g.on.map { it.id } })
    }

    @Test fun aClubsScheduleKeepsEachCompetition() {
        fun e(id: String, league: String, state: String, score: String) = """{"id":"$id","date":"2026-12-20T16:30Z","name":"x"$league,"competitions":[{"date":"2026-12-20T16:30Z","status":{"type":{"state":"$state","shortDetail":"FT"}},
            "competitors":[{"id":"1","homeAway":"home","team":{"id":"1","displayName":"A"}$score},{"id":"2","homeAway":"away","team":{"id":"2","displayName":"B"}$score}]}]}"""
        val s = parseSchedule(Json.parseToJsonElement("""{"events":[${e("1", ""","league":{"slug":"eng.fa","name":"English FA Cup"}""", "post", ""","score":{"value":3.0,"displayValue":"3"}""")},
            ${e("2", ""","league":{"slug":"club.friendly","name":"Club Friendly"}""", "pre", "")},${e("3", "", "pre", "")}]}"""), pl)
        assertEquals(listOf("soccer/eng.fa", "soccer/club.friendly", "soccer/eng.1"), s.map { it.league.id }); assertEquals("3", s[0].home.score); assertEquals("Club Friendly", s[1].leagueName)
    }

    @Test fun rankingsAndRacingPointsAreTables() {
        val t = parseRankings(Json.parseToJsonElement("""{"rankings":[{"name":"WTA","ranks":[{"current":1,"points":8099.0,"athlete":{"id":"7","displayName":"Elena R"}}]}]}""")).single()
        assertEquals("8099", t.rows[0].stats["points"]); assertEquals(1, t.rows[0].rank)
        val c = parseRacingTable(Json.parseToJsonElement("""{"children":[{"name":"Constructors","standings":{"entries":[{"team":{"id":"1","displayName":"Mercedes"},"stats":[{"name":"rank","displayValue":"1"},{"name":"points","displayValue":"500"}]}]}}]}""")).single()
        assertEquals("500", c.rows[0].stats["championshipPts"])
    }
}
