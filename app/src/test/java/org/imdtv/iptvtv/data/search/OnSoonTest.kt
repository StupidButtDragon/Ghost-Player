package org.imdtv.iptvtv.data.search

import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.repo.Genre
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.junit.Assert.*
import org.junit.Test

class OnSoonTest {
    private val now = 1_800_000_000_000L
    private val min = 60_000L
    private fun hit(id: Long, title: String, start: Int, length: Int = 60, name: String = "Channel $id") =
        GuideHit(ChannelEntity(id = id, providerId = 1, categoryId = null, remoteId = "$id", name = name, logo = null, number = null, tvgId = null, streamUrl = "u"),
            GuideProgramme(title, null, null, now + start * min, now + (start + length) * min, null))

    @Test fun kinds() {
        assertEquals(SoonKind.SPORT, soonKind("Breakfast", "Sky Sports News", Genre.SPORTS))
        assertEquals(SoonKind.SPORT, soonKind("Studio", "TSN 1", null))
        assertEquals(SoonKind.SPORT, soonKind("Rugby: Wales v Ireland", "BBC One", Genre.ENTERTAINMENT))
        assertEquals(SoonKind.MOVIES, soonKind("Rocky", "Film4", Genre.MOVIES))
        assertEquals(SoonKind.KIDS, soonKind("Peppa Pig News", "CBeebies", Genre.KIDS))
        assertEquals(SoonKind.NEWS, soonKind("BBC News at Six", "BBC One", Genre.ENTERTAINMENT))
        assertEquals(SoonKind.SHOWS, soonKind("EastEnders", "BBC One", Genre.ENTERTAINMENT))
        assertEquals(SoonKind.OTHER, soonKind("EastEnders", "UKX", null))
        assertEquals(SoonKind.OTHER, soonKind("Offers", "QVC", Genre.SHOPPING))
        assertEquals(SoonKind.NEWS, soonKind("Offers", "CNN", Genre.NEWS))
    }

    @Test fun onlyWhatStartsAboutNow() {
        val rows = soonRows(listOf(hit(1, "Long on", -40, 120), hit(2, "Just on", -29), hit(3, "Over", -20, 15), hit(4, "Soon", 119), hit(5, "Later", 121), hit(6, "Jingle", 5, 5)), now, { null })
        assertEquals(listOf("Just on", "Soon"), rows.single().hits.map { it.hit.p.title })
    }

    @Test fun sameProgrammeOnSeveralChannelsIsOneCard() {
        val l = listOf(hit(1, "The Match", 10), hit(2, "the match", 10), hit(3, "The Match", 40))
        val r = soonRows(l, now, { Genre.MOVIES }).single()
        assertEquals(listOf(1L to 1, 3L to 0), r.hits.map { it.hit.ch.id to it.also })
        // The TV's own country's channel shows, even ranked lower.
        assertEquals(2L, soonRows(l, now, { Genre.MOVIES }, home = { it == 2L }).single().hits.first().hit.ch.id)
    }

    @Test fun rowsInOrderSoonestFirstAndCapped() {
        val l = (1L..5L).map { hit(it, "Film $it", 60 - it.toInt()) } + hit(9, "Goal", 3, name = "Sky Sports")
        val rows = soonRows(l, now, { if (it == 9L) Genre.SPORTS else Genre.MOVIES }, home = { it > 2 }, cap = 3)
        assertEquals(listOf(SoonKind.SPORT, SoonKind.MOVIES), rows.map { it.kind })
        assertEquals(listOf(5L, 4L, 3L), rows[1].hits.map { it.hit.ch.id }) // the TV's own country before the cap, then by time
    }

    @Test fun whatWasSaid() {
        assertEquals("Sky Sports", org.imdtv.iptvtv.ui.search.spokenQuery(listOf(" Sky Sports. ", "x")))
        assertNull(org.imdtv.iptvtv.ui.search.spokenQuery(listOf(".")))
        assertNull(org.imdtv.iptvtv.ui.search.spokenQuery(null))
    }

    @Test fun stillWatchingAsksAfterThatManyInARow() {
        fun asks(after: Int) = (0..4).firstOrNull { org.imdtv.iptvtv.ui.vod.asksStill(it, after) }
        assertEquals(2, asks(3)) // the one chosen, then two by themselves
        assertEquals(1, asks(2)); assertNull(asks(0))
    }
}
