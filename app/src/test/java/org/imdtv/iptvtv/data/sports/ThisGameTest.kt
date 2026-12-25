package org.imdtv.iptvtv.data.sports

import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.junit.Assert.*
import org.junit.Test

class ThisGameTest {
    @Test fun theTwoSides() {
        fun ok(t: String, h: String, a: String) = assertEquals(t, h to a, sidesOf(t))
        ok("Arsenal v Chelsea", "Arsenal", "Chelsea")
        ok("Premier League: Arsenal vs. Chelsea (Matchday 3)", "Arsenal", "Chelsea")
        ok("Live: Bayern München - Dortmund", "Bayern München", "Dortmund")
        ok("Live NBA Basketball - Lakers @ Celtics | Regular Season", "Lakers", "Celtics")
        ok("Serie A • Inter x Milan, Giornata 4", "Inter", "Milan")
        for (t in listOf("News at Ten", "Arsenal v Chelsea Highlights", "Replay: Lakers @ Celtics", "Sky Sports - News - Today", "A v B")) assertNull(t, sidesOf(t))
    }
    @Test fun onlyOnSport() {
        fun p(t: String) = GuideProgramme(t, null, null, 0, 1)
        assertNull(gameFromGuide(p("Batman v Superman"), "Film4"))
        assertNull(gameFromGuide(p("Kramer vs. Kramer"), "Film4"))
        gameFromGuide(p("Lakers @ Celtics"), "Sky Sports Arena")!!.let { assertEquals("Lakers", it.home.name); assertNotNull(gameMatch("NBA: Celtics v Lakers", it.home, it.away)) }
        assertNotNull(gameFromGuide(p("Football: Leeds v Hull"), "ITV1"))
    }
}
