package org.imdtv.iptvtv.ui.vod

import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.db.ProgressEntity
import org.imdtv.iptvtv.data.model.Episode

/** One entry of a title in the playlist: its name as the provider wrote it, and its category's name. */
data class VersionRow(val id: Long, val name: String, val year: Int?, val categoryId: Long?)

/** What a name says about the picture. [res]: lines (2160, 1080, 720, 480) or null; [range]: 2 = Dolby Vision, 1 = HDR, 0 = neither named. */
data class VodQuality(val res: Int?, val range: Int) {
    val known get() = res != null || range > 0
    /** "4K Dolby Vision", "Full HD"; null = the playlist doesn't say. */
    val label: String? get() = listOfNotNull(
        when (res) { null -> null; 2160 -> "4K"; 1080 -> "Full HD"; 720 -> "HD"; else -> "SD" },
        when (range) { 2 -> "Dolby Vision"; 1 -> "HDR"; else -> null },
    ).joinToString(" ").ifEmpty { null }
}

/** A name taken apart: [key] is equal for every version of one title. [language] as an upper-case code, null = not given. */
data class VersionName(val key: String, val year: Int?, val quality: VodQuality, val language: String?)

/** One version of the title on the page. */
data class VodVersion(val item: VodItem, val quality: VodQuality, val language: String?)

/** One line of the quality pop-up. [label] null = the playlist doesn't give the quality. */
data class VersionChoice(val label: String?, val item: VodItem, val url: String, val episode: String)

private const val START = """(?<![\p{L}\p{N}])"""
private const val END = """(?![\p{L}\p{N}])"""
private val DOLBY = Regex("$START(dolby\\s?vision|dovi|dv)$END", RegexOption.IGNORE_CASE)
private val HDR = Regex("$START(hdr10\\+?|hdr|hlg)$END", RegexOption.IGNORE_CASE)
private val UHD = Regex("$START(2160p|4k|uhd|ultra\\s?hd)$END", RegexOption.IGNORE_CASE)
private val FHD = Regex("$START(1080[pi]|fhd|full\\s?hd)$END", RegexOption.IGNORE_CASE)
private val HD = Regex("$START(720p|hd)$END", RegexOption.IGNORE_CASE)
private val SD = Regex("$START(576[pi]|480[pi]|sd)$END", RegexOption.IGNORE_CASE)
private val OTHER = Regex("$START(hevc|[hx]\\.?26[45]|10\\s?bit|web-?dl|web-?rip|blu-?ray|b[dr]rip|remux|atmos)$END", RegexOption.IGNORE_CASE)

/** Taken out one after another, so "Ultra HD" isn't also HD. */
private fun takeQuality(text: String): Triple<String, Set<Int>, Int> {
    var t = text
    val res = LinkedHashSet<Int>()
    fun take(r: Regex, found: () -> Unit) { if (r.containsMatchIn(t)) { found(); t = r.replace(t, " ") } }
    var range = 0
    take(DOLBY) { range = 2 }
    take(HDR) { range = maxOf(range, 1) }
    take(UHD) { res += 2160 }
    take(FHD) { res += 1080 }
    take(HD) { res += 720 }
    take(SD) { res += 480 }
    take(OTHER) {}
    return Triple(t, res, range)
}

private val ENGLISH = setOf("EN", "ENG", "UK", "US", "USA", "GB", "AU")
private val LANGUAGES = ENGLISH + setOf("FR", "DE", "GER", "ES", "SPA", "LAT", "IT", "ITA", "PT", "BR", "NL", "PL", "TR", "AR", "RO", "SE", "SV", "NO", "DK", "FI", "GR", "EL",
    "RU", "IN", "HI", "TA", "TE", "PK", "IR", "FA", "AL", "SQ", "HU", "CZ", "SK", "BG", "RS", "HR", "SI", "UA", "HE", "IL", "JP", "JA", "KR", "KO", "CN", "ZH", "TH", "VN", "PH")
private val SAME = mapOf("GER" to "DE", "SPA" to "ES", "ITA" to "IT", "SV" to "SE", "EL" to "GR", "HI" to "IN", "FA" to "IR", "SQ" to "AL", "HE" to "IL", "JA" to "JP", "KO" to "KR", "ZH" to "CN")
private fun language(tag: String): String? = if (tag in ENGLISH) "EN" else tag.takeIf { it in LANGUAGES }?.let { SAME[it] ?: it }

private val SERVICES = setOf("NF", "AMZ", "AMZN", "AP", "D+", "DSNP", "HBO", "MAX", "ATV", "ATVP", "A+", "P+", "PMTP", "PCOK", "HULU", "SKY", "TOP", "VOD", "NEW", "MULTI")
private val QUALITY_TAGS = setOf("4K", "UHD", "FHD", "HD", "SD", "DV", "HDR", "HDR10", "HDR10+", "HEVC", "3D")
private fun knownTag(w: String) = w in SERVICES || w in QUALITY_TAGS || w in LANGUAGES

private val BOXED = Regex("""^\s*(?:\|([A-Z0-9+\s-]{2,12})\||\[([A-Z0-9+\s-]{2,12})\]|\(([A-Z][A-Z0-9+]{1,4}|4K)\))\s*[-:|]?\s*""")
private val LED = Regex("""^\s*([A-Z0-9+]{2,5}(?:[\s-]+[A-Z0-9+]{2,5})*)\s*([-:|])\s+""")
private val SPLIT = Regex("""[\s-]+""")
private val YEAR = Regex("""[(\[]((?:19|20)\d{2})[)\]]|\s[-–|]\s*((?:19|20)\d{2})(?=\s*$)""")
private val LANGUAGE_AFTER = Regex("""[(\[]([A-Z]{2,3})[)\]]""")
private val ACCENTS = Regex("""[\u0300-\u036f]""")
private val GAPS = Regex("""[^\p{L}\p{N}\p{M}]+""")

/** The tags leading [text] ("4K-NF - ", "|EN| ") and what follows; titles that only look like tags ("TRON: Legacy") stay whole. */
private fun leadingTags(text: String): Pair<List<String>, String> {
    var t = text
    val tags = ArrayList<String>()
    while (true) {
        val boxed = BOXED.find(t)
        val m = boxed ?: LED.find(t) ?: break
        val words = m.groupValues.drop(1).first { it.isNotEmpty() }.trim().split(SPLIT).filter { it.isNotEmpty() }
        if (boxed == null && !words.all(::knownTag)) {
            val alone = words.singleOrNull() ?: break
            if (alone.all { it.isDigit() }) break
            if (alone.length > when (m.groupValues[2]) { "|" -> 5; "-" -> 3; else -> 2 }) break
        }
        val rest = t.substring(m.range.last + 1)
        if (rest.isBlank()) break
        tags += words
        t = rest
    }
    return tags to t
}

/** Takes [name] apart; [category] fills in the quality and the language when the name doesn't say. */
fun versionName(name: String, year: Int? = null, category: String? = null): VersionName {
    val text = org.imdtv.iptvtv.data.repo.plain(name)
    val (tags, body) = leadingTags(text)
    val (_, tagRes, tagRange) = takeQuality(tags.joinToString(" "))
    val said = YEAR.find(body)?.let { m -> m.groupValues.drop(1).first { it.isNotEmpty() }.toInt() }
    val (bare, res, range) = takeQuality(YEAR.replace(body, " "))
    var spoken = tags.firstNotNullOfOrNull(::language)
    // "(FR)" is a language; "(US)" and "(UK)" tell remakes apart, so they stay in the title.
    val title = LANGUAGE_AFTER.replace(bare) { m -> language(m.groupValues[1])?.takeIf { it != "EN" || m.groupValues[1].startsWith("EN") }?.let { l -> spoken = spoken ?: l; " " } ?: m.value }
    fun fold(s: String) = ACCENTS.replace(java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD), "").lowercase().replace("&", " and ")
        .replace("'", "").replace("’", "").split(GAPS).filter { it.isNotEmpty() }.joinToString(" ")
    val cat = category?.let { org.imdtv.iptvtv.data.repo.plain(it) }
    val (_, catRes, catRange) = takeQuality(cat.orEmpty())
    val named = (tagRes + res).maxOrNull()
    return VersionName(
        key = fold(title).ifEmpty { fold(text) },
        year = said ?: year?.takeIf { it > 1900 },
        // A category of mixed qualities ("4K / HD") says nothing about one title.
        quality = VodQuality(named ?: catRes.singleOrNull(), maxOf(tagRange, range).let { if (it == 0 && named == null) catRange else it }),
        language = spoken ?: cat?.let { leadingTags("$it x").first.firstNotNullOfOrNull(::language) },
    )
}

/** Something plain every version's name contains, for the database's own search: the longest run of unaccented letters or digits. */
fun searchRun(name: String): String {
    val (_, body) = leadingTags(org.imdtv.iptvtv.data.repo.plain(name))
    val bare = takeQuality(YEAR.replace(body, " ")).first.ifBlank { body }
    return Regex("[A-Za-z0-9]+").findAll(bare).map { it.value }.filter { !it.equals("and", true) }.maxByOrNull { it.length }
        ?: bare.split(GAPS).maxByOrNull { it.length }.orEmpty()
}

/**
 * The versions of [open] among [rows] (which include it), best picture first: the same title, not another year's film of that name,
 * nor a copy in another language. One per quality, the one opened before the rest; up to [UNNAMED] that don't give theirs.
 */
fun versionsOf(open: VersionRow, rows: List<VersionRow>, category: (Long?) -> String?): List<Pair<VersionRow, VersionName>> {
    val me = versionName(open.name, open.year, category(open.categoryId))
    if (me.key.isEmpty()) return emptyList()
    var same = rows.filter { it.id != open.id }.map { it to versionName(it.name, it.year, category(it.categoryId)) }
        .filter { (_, n) -> n.key == me.key && (me.language == null || n.language == null || me.language == n.language) }
    same = if (me.year != null) same.filter { (_, n) -> n.year == null || n.year == me.year }
        // No year on the one opened: with films of several years by that name there's no telling which it is.
        else if (same.mapNotNull { it.second.year }.distinct().size > 1) same.filter { it.second.year == null } else same
    var unnamed = 0
    return (listOf(open to me) + same)
        .filter { (_, n) -> n.quality.known || unnamed++ < UNNAMED }
        .let { l -> l.filter { it.second.quality.known }.distinctBy { it.second.quality to it.second.language.takeIf { x -> x != me.language } } + l.filter { !it.second.quality.known } }
        .sortedWith(compareByDescending<Pair<VersionRow, VersionName>> { it.second.quality.res ?: 0 }.thenByDescending { it.second.quality.range })
}
private const val UNNAMED = 3

/**
 * One poster per film: the first copy's id to the one to show, in order. A film's copies in other qualities go under the one with the best picture, in the
 * place of the first; its page asks which to play ([versionsOf] offers each of them). Two copies of one quality keep a poster each: there'd be no
 * way left to the second. [apart]: a category whose films the question doesn't offer elsewhere (locked).
 */
fun onePosterEach(rows: List<VersionRow>, apart: (Long?) -> Boolean = { false }, category: (Long?) -> String?): Map<Long, Long> {
    class Film(val year: Int?, val language: String?) { val copies = ArrayList<Pair<Long, VodQuality>>() }
    val named = rows.map { it to versionName(it.name, it.year, category(it.categoryId)) }
    fun group(r: VersionRow, n: VersionName) = n.key to if (apart(r.categoryId)) r.categoryId else null
    // A copy with no year can't be told apart where films of several years have that name.
    val years = named.groupBy({ (r, n) -> group(r, n) }) { it.second.year }.mapValues { (_, y) -> y.filterNotNull().distinct().size }
    val languages = named.groupBy({ (r, n) -> group(r, n) }) { it.second.language }.mapValues { (_, l) -> l.filterNotNull().distinct().size }
    val films = HashMap<Any, MutableList<Film>>()
    val order = ArrayList<Film>()
    for ((r, n) in named) {
        val g = group(r, n)
        val of = films.getOrPut(g) { ArrayList() }
        val film = of.takeIf { n.key.isNotEmpty() }?.firstOrNull { f ->
            f.copies.none { it.second == n.quality } && (f.year == n.year || years.getValue(g) < 2) && (f.language == n.language || languages.getValue(g) < 2) }
            ?: Film(n.year, n.language).also { of += it; order += it }
        film.copies += r.id to n.quality
    }
    return order.associate { f -> f.copies[0].first to f.copies.sortedWith(compareByDescending<Pair<Long, VodQuality>> { it.second.res ?: 0 }.thenByDescending { it.second.range }).first().first }
}

/**
 * The pop-up's lines for [item] (and [episode] of it): versions that have that episode, one per label. [detail]: what's loaded so far;
 * [height]: the picture's real height where the playlist doesn't name one, learned when it has played. If that is what another one's name
 * says already, it stays unnamed: the two are still two copies, and the pop-up mustn't vanish once one was watched. Under two = nothing to ask.
 */
fun versionChoices(item: VodItem, episode: Episode?, versions: List<VodVersion>, detail: (VodItem) -> VodDetail?, height: (VodItem) -> Int?): List<VersionChoice> {
    val mine = versions.find { it.item.id == item.id }?.language
    fun label(q: VodQuality, language: String?) = listOfNotNull(q.label, language?.takeIf { it != mine }).joinToString(" · ").ifEmpty { null }
    val named = versions.filter { it.quality.res != null }.mapTo(HashSet()) { label(it.quality, it.language) }
    return versions.mapNotNull { v ->
        val ep = if (episode == null || v.item.id == item.id) episode
            else detail(v.item)?.episodes?.firstOrNull { it.season == episode.season && it.number == episode.number } ?: return@mapNotNull null
        val url = (if (ep != null) ep.streamUrl else v.item.streamUrl) ?: return@mapNotNull null
        val q = if (v.quality.res != null) v.quality else v.quality.copy(res = height(v.item)?.let { h -> when { h > 1440 -> 2160; h > 720 -> 1080; h == 720 -> 720; else -> 480 } })
        val shown = if (v.quality.res == null && label(q, v.language) in named) v.quality else q
        shown to VersionChoice(label(shown, v.language), v.item, url, ep?.remoteId.orEmpty())
    }.sortedByDescending { it.second.item.id == item.id }.distinctBy { it.second.label } // of two alike, the one opened
        .sortedWith(compareByDescending<Pair<VodQuality, VersionChoice>> { it.first.res ?: 0 }.thenByDescending { it.first.range }).map { it.second }
}

/**
 * The page's progress rows with every version's counted: the place left in the 4K one is where the HD one resumes too.
 * Rows come back as [item]'s own, the latest for each episode.
 */
fun sharedProgress(item: VodItem, episodes: List<Episode>, versions: List<VodVersion>, rows: List<ProgressEntity>, detail: (VodItem) -> VodDetail?): List<ProgressEntity> {
    val own = rows.filter { it.kind == item.kind && it.itemId == item.id }
    val others = versions.filter { it.item.id != item.id }.flatMap { v ->
        val theirs = rows.filter { it.kind == item.kind && it.itemId == v.item.id }
        if (theirs.isEmpty()) emptyList() else if (item.kind == Kind.MOVIE) theirs.map { it.copy(itemId = item.id) } else {
            val eps = detail(v.item)?.episodes.orEmpty().associateBy { it.remoteId }
            theirs.mapNotNull { r -> eps[r.episode]?.let { e -> episodes.find { it.season == e.season && it.number == e.number } }?.let { r.copy(itemId = item.id, episode = it.remoteId) } }
        }
    }
    return (own + others).groupBy { it.episode }.map { (_, l) -> l.maxBy { it.updatedAt } }
}
