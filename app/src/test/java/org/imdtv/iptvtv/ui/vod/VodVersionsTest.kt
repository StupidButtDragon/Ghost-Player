package org.imdtv.iptvtv.ui.vod

import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.db.ProgressEntity
import org.imdtv.iptvtv.data.model.Episode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VodVersionsTest {
    private fun key(n: String) = versionName(n).key
    private fun label(n: String, cat: String? = null) = versionName(n, category = cat).quality.label

    @Test fun oneTitleHoweverItIsWritten() {
        listOf("Dune (2021)", "4K - Dune (2021)", "4K-NF - Dune", "|EN| Dune 4K DV", "EN - Dune (2021) [4K HDR10+]", "Dune - 2021", "Dune ⁴ᴷ", "[4K DV] Dune", "DUNE 2160p Dolby Vision HEVC", "Dune (2021) (1080p)", "4K DV | Dune")
            .forEach { assertEquals(it, "dune", key(it)) }
        assertEquals(key("Amélie & Co"), key("4K: Amelie and Co"))
    }

    @Test fun titlesThatLookLikeTagsStayWhole() {
        assertEquals("tron legacy", key("TRON: Legacy"))
        assertEquals("top gun maverick", key("TOP GUN - MAVERICK"))
        assertEquals("blade runner 2049", key("Blade Runner 2049"))
        assertEquals("1917", key("1917 (2019)"))
        assertEquals("4k", key("4K"))
        assertNotEquals(key("The Office (US)"), key("The Office (UK)"))
        assertNotEquals(key("Dune: Part Two"), key("Dune"))
    }

    @Test fun readsTheQuality() {
        assertEquals("4K Dolby Vision", label("Dune 4K DV"))
        assertEquals("4K Dolby Vision", label("4K DV - Dune"))
        assertEquals("4K HDR", label("Dune (2021) UHD HDR10+"))
        assertEquals("4K", label("Dune Ultra HD"))
        assertEquals("Full HD", label("Dune 1080p"))
        assertEquals("SD", label("Dune SD"))
        assertEquals(null, label("Dune"))
        assertEquals("4K", label("Dune", "EN | 4K MOVIES"))
        assertEquals(null, label("Dune", "4K / HD Movies"))
        assertEquals("Full HD", label("Dune FHD", "4K UHD"))
    }

    private fun find(open: VersionRow, vararg rows: VersionRow, cats: Map<Long, String> = emptyMap()) =
        versionsOf(open, rows.toList() + open) { cats[it] }.map { it.first.id }

    @Test fun bestFirstWithoutOtherFilmsYearsOrLanguages() {
        val sd = VersionRow(1, "Dune (2021)", null, 1)
        assertEquals(listOf(3L, 2L, 1L), find(sd, VersionRow(2, "4K - Dune (2021)", null, 1), VersionRow(3, "Dune 4K DV", 2021, 1),
            VersionRow(4, "Dune (1984) 4K", null, 1), VersionRow(5, "Dune: Part Two 4K", null, 1), VersionRow(6, "Dune (2021) 4K", null, 1)))
        assertEquals(listOf(2L), find(VersionRow(2, "Dune 4K", null, 1), VersionRow(3, "FR - Dune HD", null, 1), cats = mapOf(1L to "EN | MOVIES")))
        // The opened one has no year and there are two films by the name: neither is offered.
        assertEquals(listOf(1L), find(VersionRow(1, "Dune", null, 1), VersionRow(2, "Dune (1984) 4K", null, 1), VersionRow(3, "Dune (2021) 4K", null, 1)))
    }

    private fun posters(vararg names: String, cats: Map<Long, String> = emptyMap(), apart: (Long?) -> Boolean = { false }) = names.mapIndexed { i, n ->
        VersionRow(i + 1L, n.substringBefore('@'), null, n.substringAfter('@', "1").toLong()) }.let { rows -> onePosterEach(rows, apart) { cats[it] }.values.toList().also { shown ->
            // Whatever has no poster is offered by one that has.
            rows.filter { it.id !in shown }.forEach { r -> assertTrue("$r can still be reached", shown.any { s -> versionsOf(rows.first { it.id == s }, rows) { cats[it] }.any { it.first.id == r.id } }) }
        } }

    @Test fun oneposterForAFilmsCopies() {
        assertEquals("the best picture, in the first one's place", listOf(3L, 4L), posters("Dune (2021)", "Dune (2021) HD", "4K - Dune (2021)", "Heat HD"))
        assertEquals("other years", listOf(3L, 2L), posters("Dune (2021) HD", "Dune (1984) HD", "Dune (2021) 4K"))
        assertEquals("no telling which year", listOf(1L, 2L, 3L), posters("Dune HD", "Dune (1984) 4K", "Dune (2021) SD"))
        assertEquals("other languages", listOf(1L, 3L), posters("EN - Dune 4K", "EN - Dune HD", "FR - Dune 4K", "FR - Dune HD"))
        assertEquals("two of one quality", listOf(1L, 2L), posters("Dune 4K", "Dune 4K", "Dune HD"))
        assertEquals("a locked category's stay its own", listOf(1L, 2L), posters("Dune 4K@1", "Dune HD@2", apart = { it == 2L }))
        assertEquals("the category says the quality", listOf(2L), posters("Dune@1", "Dune@2", cats = mapOf(1L to "HD", 2L to "4K UHD")))
    }

    @Test fun aFullGridOfNamesIsQuick() {
        val rows = (1L..1_800L).map { VersionRow(it, "EN - Some Longer Film Title Number ${it / 2} (${1950 + it / 2 % 70})${if (it % 2 == 0L) " 4K" else ""}", null, 1) }
        onePosterEach(rows) { "EN | MOVIES" }
        val t = System.nanoTime(); assertEquals(901, onePosterEach(rows) { "EN | MOVIES" }.size); println("1800 names: ${(System.nanoTime() - t) / 1_000_000} ms")
    }

    @Test fun theDatabaseSearchFindsEveryVersion() {
        listOf("4K - Amélie (2001)", "Amelie 4K DV").forEach { assertTrue(it, it.contains(searchRun("Amélie (2001)"), true)) }
        assertEquals("Knight", searchRun("4K-NF - The Dark Knight (2008) 2160p"))
        assertEquals("アニメ", searchRun("アニメ 4K"))
    }

    private fun item(id: Long, kind: Kind = Kind.MOVIE) = VodItem(id, kind, "r$id", "Dune", null, null, null, 1, if (kind == Kind.MOVIE) "http://x/$id" else null, 1)
    private fun ep(id: String, n: Int) = Episode(id, 1, n, "E$n", null, null, null, "http://x/$id")
    private val dv = VodQuality(2160, 2); private val uhd = VodQuality(2160, 0); private val none = VodQuality(null, 0)

    @Test fun asksOnlyWithAChoice() {
        val v = listOf(VodVersion(item(3), dv, null), VodVersion(item(2), uhd, null), VodVersion(item(1), none, null))
        assertEquals(listOf("4K Dolby Vision", "4K", null), versionChoices(item(1), null, v, { null }, { null }).map { it.label })
        // The unnamed one turns out to be 4K once played: still a copy of its own, so it goes on being offered.
        assertEquals(listOf("4K Dolby Vision", "4K", null), versionChoices(item(1), null, v, { null }, { 2160 }).map { it.label })
        assertEquals(listOf("4K", null), versionChoices(item(1), null, v.drop(1), { null }, { 2160 }).map { it.label })
        // A size no other one names is said.
        assertEquals(listOf("4K", "Full HD"), versionChoices(item(1), null, v.drop(1), { null }, { 1080 }).map { it.label })
        assertEquals(1, versionChoices(item(1), null, v.takeLast(1), { null }, { null }).size)
    }

    @Test fun seriesOffersOnlyVersionsWithTheEpisodeAndSharesProgress() {
        val a = item(1, Kind.SERIES); val b = item(2, Kind.SERIES)
        val v = listOf(VodVersion(b, uhd, null), VodVersion(a, none, null))
        val mine = listOf(ep("a1", 1), ep("a2", 2))
        val detail = { i: VodItem -> VodDetail(null, null, null, null, null, null, if (i.id == 1L) mine else listOf(ep("b1", 1))) }
        assertEquals(listOf("b1", "a1"), versionChoices(a, mine[0], v, detail, { null }).map { it.episode })
        assertEquals(listOf("a2"), versionChoices(a, mine[1], v, detail, { null }).map { it.episode })
        val rows = listOf(ProgressEntity(1, Kind.SERIES, 2, 5000, 90000, 20, false, "b1"), ProgressEntity(1, Kind.SERIES, 1, 1000, 90000, 10, false, "a1"))
        val shared = sharedProgress(a, mine, v, rows, detail).single()
        assertEquals(listOf(1L, "a1", 5000L), listOf(shared.itemId, shared.episode, shared.positionMs))
    }
}
