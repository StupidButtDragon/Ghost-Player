package org.imdtv.iptvtv.data.addons

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.imdtv.iptvtv.ui.partAt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IntroDbTest {
    private val server = MockWebServer()
    private var clock = 1_000_000L
    private val db by lazy { IntroDb(OkHttpClient(), server.url("/")) { clock } }
    private val hour = 3_600_000L
    @After fun tearDown() = server.shutdown()

    private val body = """{"tmdb_id":1396,"type":"tv","season":1,"episode":2,"intro":[{"start_ms":60000,"end_ms":90000,"confidence":0.9}],
        "recap":[{"start_ms":null,"end_ms":55000}],"credits":[{"start_ms":3480000,"end_ms":null}],"preview":[]}"""

    @Test fun asksOnceAndKeepsTheAnswer() = runTest {
        server.enqueue(MockResponse().setBody(body))
        val parts = db.parts(1396, 1, 2, hour)
        assertEquals(listOf(SkipPart(SkipKind.RECAP, 0, 55_000), SkipPart(SkipKind.INTRO, 60_000, 90_000), SkipPart(SkipKind.CREDITS, 3_480_000, hour)), parts)
        assertEquals(parts, db.parts(1396, 1, 2, hour))
        assertEquals(1, server.requestCount)
        assertEquals("/v4/media?tmdb_id=1396&season=1&episode=2&duration_ms=3600000", server.takeRequest().path)
    }

    @Test fun aFilmHasNoSeason() = runTest {
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals(emptyList<SkipPart>(), db.parts(949, null, null, hour))
        assertEquals("/v4/media?tmdb_id=949&duration_ms=3600000", server.takeRequest().path)
    }

    @Test fun anUnknownTitleIsAskedAgainLater() = runTest {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"media_not_found"}""")) }
        repeat(2) { assertTrue(db.parts(1, null, null, hour).isEmpty()) }
        assertEquals(1, server.requestCount)
        clock += 31 * 60_000
        db.parts(1, null, null, hour)
        assertEquals(2, server.requestCount)
    }

    @Test fun tooManyAsksWaitsAsLongAsItSays() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("X-RateLimit-Reset", "120"))
        server.enqueue(MockResponse().setBody(body))
        assertTrue(db.parts(1396, 1, 2, hour).isEmpty()); clock += 119_000
        assertTrue(db.parts(1396, 1, 2, hour).isEmpty()); assertEquals(1, server.requestCount)
        clock += 2_000
        assertEquals(3, db.parts(1396, 1, 2, hour).size)
    }

    @Test fun badAnswersAreNoParts() = runTest {
        for (b in listOf("not json", "[]", """{"intro":{"start_ms":1}}""", """{"intro":[null,3,{"start_ms":"x","end_ms":-5}]}""")) {
            server.enqueue(MockResponse().setBody(b))
            assertTrue(b, db.parts(b.hashCode().toLong(), null, null, 0).isEmpty())
        }
    }

    @Test fun overlapsShortOnesAndOpeningCredits() {
        assertEquals("joined", listOf(SkipPart(SkipKind.INTRO, 10_000, 50_000)), skipParts(listOf(RawPart(SkipKind.INTRO, 10_000, 40_000), RawPart(SkipKind.INTRO, 30_000, 50_000)), hour))
        assertEquals("too short", emptyList<SkipPart>(), skipParts(listOf(RawPart(SkipKind.INTRO, 0, 2_000)), hour))
        assertEquals("opening credits are the intro", listOf(SkipPart(SkipKind.INTRO, 5_000, 60_000)), skipParts(listOf(RawPart(SkipKind.INTRO, 5_000, 40_000), RawPart(SkipKind.CREDITS, 20_000, 60_000)), hour))
        assertEquals("past the end", emptyList<SkipPart>(), skipParts(listOf(RawPart(SkipKind.CREDITS, hour + 1, null)), hour))
    }

    @Test fun whenTheButtonShows() {
        val intro = SkipPart(SkipKind.INTRO, 10_000, 40_000); val credits = SkipPart(SkipKind.CREDITS, 3_500_000, hour); val all = listOf(intro, credits)
        assertNull(partAt(all, 9_999)); assertEquals(intro, partAt(all, 10_000)); assertEquals(intro, partAt(all, 38_999)); assertNull(partAt(all, 39_000))
        assertEquals(credits, partAt(all, 3_510_000)); assertNull("credits only for a while", partAt(all, 3_515_000))
        assertTrue(credits.endsFilm(hour)); assertFalse(intro.endsFilm(hour)); assertFalse("a scene after them", credits.copy(end = hour - 60_000).endsFilm(hour))
    }
}
