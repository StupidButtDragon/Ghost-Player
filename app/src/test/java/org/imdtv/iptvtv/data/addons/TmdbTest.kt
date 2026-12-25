package org.imdtv.iptvtv.data.addons

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class TmdbTest {
    private val server = MockWebServer()
    private val client = TmdbClient(OkHttpClient(), server.url("/"))
    private val rows = HashMap<String, TmdbScoreEntity>()
    private val dao = object : TmdbDao {
        override suspend fun get(key: String) = rows[key]
        override suspend fun put(row: TmdbScoreEntity) { rows[row.key] = row }
    }
    private var clock = 1_000_000L
    private val ratings = TmdbRatings(client, dao) { clock }

    @After fun stop() = server.shutdown()

    private fun found(avg: Double, votes: Int) =
        MockResponse().setBody("""{"results":[{"id":603,"vote_average":$avg,"vote_count":$votes},{"id":1,"vote_average":2.0,"vote_count":99}]}""")

    @Test fun v3KeyGoesInTheQueryAndTitleIsCleaned() = runTest {
        server.enqueue(found(8.234, 25000))
        assertEquals(8.2, ratings.score("abc123", false, "EN - The Matrix (1999)", null)!!, 0.0)
        val r = server.takeRequest()
        assertEquals("/3/search/movie", r.requestUrl!!.encodedPath)
        assertEquals("The Matrix", r.requestUrl!!.queryParameter("query"))
        assertEquals("1999", r.requestUrl!!.queryParameter("year"))
        assertEquals("abc123", r.requestUrl!!.queryParameter("api_key"))
        assertNull(r.getHeader("Authorization"))
        assertEquals(TmdbStatus.OK, ratings.status.value)
    }

    @Test fun v4TokenGoesAsBearerAndSeriesUseTvSearch() = runTest {
        server.enqueue(found(7.0, 100))
        assertEquals(7.0, ratings.score("eyJhbGciOi.x.y", true, "Severance", 2022)!!, 0.0)
        val r = server.takeRequest()
        assertEquals("/3/search/tv", r.requestUrl!!.encodedPath)
        assertEquals("2022", r.requestUrl!!.queryParameter("first_air_date_year"))
        assertNull(r.requestUrl!!.queryParameter("api_key"))
        assertEquals("Bearer eyJhbGciOi.x.y", r.getHeader("Authorization"))
    }

    @Test fun fewerThanTenVotesGivesNoScore() = runTest {
        server.enqueue(found(9.9, 9))
        assertNull(ratings.score("k", false, "Tiny Film", null))
        assertEquals(1, rows.size) // the miss is cached
    }

    @Test fun refusedAndBusyAreNotCachedAndNeverLogTheKey() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertNull(ratings.score("s3cretkey", false, "Alien", 1979))
        assertEquals(TmdbStatus.REFUSED, ratings.status.value)
        assertNull(ratings.score("s3cretkey", false, "Aliens", 1986)) // a refused key asks no more (a screen of posters)
        assertEquals(1, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(429))
        assertNull(ratings.score("otherkey", false, "Alien", 1979))
        assertEquals(TmdbStatus.BUSY, ratings.status.value)
        assertTrue(rows.isEmpty())
        assertFalse(ShadowLog.getLogs().any { "s3cretkey" in it.msg })
    }

    @Test fun cacheHitsUntilExpiry() = runTest {
        server.enqueue(found(6.5, 50))
        ratings.score("k", false, "Heat", 1995)
        clock += TmdbRatings.HIT_MS - 1
        assertEquals(6.5, ratings.score("k", false, "Heat", 1995)!!, 0.0)
        assertEquals(1, server.requestCount)
        clock += 2
        server.enqueue(found(7.5, 50))
        assertEquals(7.5, ratings.score("k", false, "Heat", 1995)!!, 0.0)
        assertEquals(2, server.requestCount)
    }

    @Test fun missIsRetriedAfterADay() = runTest {
        server.enqueue(MockResponse().setBody("""{"results":[]}"""))
        assertNull(ratings.score("k", false, "Nothing", null))
        clock += TmdbRatings.MISS_MS + 1
        server.enqueue(found(5.0, 10))
        assertEquals(5.0, ratings.score("k", false, "Nothing", null)!!, 0.0)
    }

    @Test fun noKeyAsksNothing() = runTest {
        assertNull(ratings.score(" ", false, "Heat", null))
        assertEquals(0, server.requestCount)
    }

    @Test fun checkReportsTheKey() = runTest {
        server.enqueue(MockResponse().setBody("{}"))
        assertEquals(TmdbStatus.OK, client.check("k"))
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(TmdbStatus.REFUSED, client.check("k"))
    }

    @Test fun trailerInTheUsersLanguageAndTheCast() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":1,"videos":{"results":[
            {"site":"YouTube","type":"Trailer","iso_639_1":"en","official":true,"key":"aaaaaaaaaaa"},{"site":"Vimeo","type":"Trailer","iso_639_1":"de","key":"bbbbbbbbbbb"},
            {"site":"YouTube","type":"Teaser","iso_639_1":"de","key":"ccccccccccc"},{"site":"YouTube","type":"Trailer","iso_639_1":"de","key":"ddddddddddd"},{"site":"YouTube","type":"Clip","iso_639_1":"de","key":"eeeeeeeeeee"}]},
            "credits":{"cast":[{"id":7,"name":"Al Pacino","character":"Vincent","profile_path":"/a.jpg"},{"id":8,"name":"Someone"},{"name":"No number"}]}}"""))
        val e = client.extras("K", false, 1, "de")
        assertEquals("ddddddddddd", e.trailer); assertEquals(listOf("Al Pacino", "Someone"), e.cast.map { it.name }); assertEquals("Vincent", e.cast[0].role)
        assertTrue(e.cast[0].photo!!.endsWith("/a.jpg")); assertNull(e.cast[1].photo)
        assertTrue(server.takeRequest().path!!.startsWith("/3/movie/1?"))
        server.enqueue(MockResponse().setBody("""{"id":2,"aggregate_credits":{"cast":[{"id":9,"name":"Jo","roles":[{"character":"Kate"}]}]}}"""))
        client.extras("K", true, 2, "en").let { assertNull(it.trailer); assertEquals("Kate", it.cast.single().role) }
    }

    @Test fun anActorsTitlesBestKnownFirst() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":7,"name":"Al Pacino","birthday":"1940-04-25","biography":"","combined_credits":{"cast":[
            {"id":1,"media_type":"movie","title":"Heat","release_date":"1995-12-15","popularity":5},{"id":2,"media_type":"movie","title":"Scarface","release_date":"1983-12-09","popularity":9},{"id":3,"media_type":"tv","name":"Hunters","first_air_date":"2020-02-21","popularity":2}]}}"""))
        server.enqueue(MockResponse().setBody("""{"id":7,"name":"Al Pacino","biography":"An actor."}"""))
        val p = client.person("K", 7, "de")
        assertEquals("An actor.", p.biography); assertEquals("1940-04-25", p.born); assertEquals(2, p.films.size); assertTrue(p.films[0].contains("scarface", ignoreCase = true)); assertEquals(1, p.series.size)
    }

    @Test fun youtubeNumbersInAnyForm() {
        for (s in listOf("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=3", "https://youtu.be/dQw4w9WgXcQ", " https://www.youtube.com/embed/dQw4w9WgXcQ ")) assertEquals("dQw4w9WgXcQ", youtubeId(s))
        for (s in listOf(null, "", "n/a", "https://vimeo.com/1")) assertNull(youtubeId(s))
    }
}
