package org.imdtv.iptvtv.data.sports

import java.text.Normalizer

/*
 * Channels named for a competition ("EPL 3", "DAZN LaLiga 2"), for games the guide says nothing about.
 * After OwnTV's CompetitionNames and SportsCatalog (github.com/ahXN00/OwnTV, GPL-3.0).
 */

/** What else a competition is called on channels, by [League.id]. */
private val ALIASES = mapOf(
    "soccer/eng.1" to listOf("English Premier League", "EPL"), "soccer/eng.2" to listOf("EFL Championship", "Sky Bet Championship", "English Championship"),
    "soccer/eng.3" to listOf("EFL League One", "Sky Bet League One"), "soccer/eng.4" to listOf("EFL League Two", "Sky Bet League Two"),
    "soccer/eng.league_cup" to listOf("Carabao Cup", "EFL Cup"), "soccer/eng.w.1" to listOf("WSL", "Womens Super League"),
    "soccer/sco.1" to listOf("SPFL Premiership", "SPFL"), "soccer/esp.1" to listOf("La Liga"), "soccer/esp.2" to listOf("La Liga 2", "LaLiga Hypermotion"),
    "soccer/ger.1" to listOf("1. Bundesliga"), "soccer/ita.2" to listOf("Serie BKT"), "soccer/por.1" to listOf("Liga Portugal"), "soccer/bel.1" to listOf("Jupiler Pro League"),
    "soccer/uefa.champions" to listOf("UEFA Champions League", "UCL"), "soccer/uefa.europa" to listOf("UEFA Europa League", "UEL"),
    "soccer/uefa.europa.conf" to listOf("UEFA Conference League", "UECL"), "soccer/uefa.nations" to listOf("UEFA Nations League"),
    "soccer/fifa.world" to listOf("FIFA World Cup"), "soccer/uefa.euro" to listOf("UEFA EURO"), "soccer/caf.nations" to listOf("AFCON"),
    "soccer/ksa.1" to listOf("Roshn Saudi League"), "soccer/tur.1" to listOf("Turkish Super Lig"), "soccer/den.1" to listOf("3F Superliga"), "soccer/gre.1" to listOf("Stoiximan Super League"),
    "soccer/usa.1" to listOf("Major League Soccer"), "soccer/bra.1" to listOf("Brasileirão Série A"), "soccer/ind.1" to listOf("ISL"),
    "soccer/conmebol.libertadores" to listOf("Libertadores"), "soccer/conmebol.sudamericana" to listOf("Sudamericana"),
    "football/college-football" to listOf("NCAAF", "NCAA Football"), "basketball/mens-college-basketball" to listOf("NCAAB", "NCAAM", "NCAA Basketball", "College Basketball"),
    "basketball/womens-college-basketball" to listOf("NCAAW"), "racing/f1" to listOf("F1", "Formula One", "Formel 1"), "nascar/nascar-premier" to listOf("NASCAR"),
    "nascar/nascar-secondary" to listOf("NASCAR"), "nascar/nascar-truck" to listOf("NASCAR"), "indycar/irl" to listOf("IndyCar"),
    "rugby/267979" to listOf("Gallagher Premiership", "Gallagher PREM"), "rugby/270557" to listOf("URC"), "rugby/271937" to listOf("European Rugby Champions Cup"), "rugby/242041" to listOf("Super Rugby"),
    "hockey/pwhl" to listOf("Professional Womens Hockey League"), "hockey/5159" to listOf("OHL", "Ontario Hockey League"), "hockey/5160" to listOf("WHL", "Western Hockey League"),
    "hockey/5161" to listOf("QMJHL", "LHJMQ"), "hockey/5643" to listOf("Memorial Cup"), "basketball/4546" to listOf("Turkish Airlines EuroLeague"), "football/4405" to listOf("Canadian Football League"),
    "golf/pga" to listOf("PGA"), "golf/lpga" to listOf("LPGA"),
)
/** "Championship" alone is half of sport, "Champions Cup" and "Supercup" are several: only their longer names find these. */
private val NAME_TOO_COMMON = setOf("soccer/eng.2", "rugby/271937", "soccer/ger.super_cup", "soccer/esp.super_cup", "soccer/ita.super_cup")

/** Competitions whose names contain a followed one's: the Indian Premier League is not the Premier League. */
private val OTHERS = listOf("Indian Premier League", "Caribbean Premier League", "Bangladesh Premier League", "Lanka Premier League", "Premier League Darts", "Premier League 2",
    "Scottish Premier League", "Russian Premier League", "Egyptian Premier League", "Basketball Champions League", "EHF Champions League", "CEV Champions League", "World Cup of Darts", "Cricket World Cup",
    "T20 World Cup", "Ski World Cup", "Frauen-Bundesliga", "Handball-Bundesliga", "Basketball Bundesliga", "Serie A Femminile", "Serie A Women", "Vrouwen Eredivisie", "NBA G League", "NBA Summer League",
    "MLS Next Pro", "F1 Academy", "Women's Six Nations", "Copa del Rey de Baloncesto")

/** Beside a broadcaster's name these still make its channel ("PEACOCK EVENT 3"); another word makes a different one ("Fox News"). */
private val FILLER = setOf("sport", "sports", "hd", "fhd", "uhd", "sd", "hdr", "4k", "8k", "plus", "extra", "live", "event", "events", "ppv", "tv", "channel", "raw", "backup", "alt", "us", "usa", "uk", "ca", "vip")

private val MARKS = Regex("\\p{M}+")
private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

/** Lower case, accents off, in order, numbers kept. */
internal fun nameWords(s: String): List<String> = Normalizer.normalize(s.replace('ı', 'i').replace("ß", "ss"), Normalizer.Form.NFKD).replace(MARKS, "").lowercase().split(NOT_WORD).filter { it.isNotEmpty() }

private fun List<String>.places(phrase: List<String>) = if (phrase.isEmpty() || phrase.size > size) emptyList() else (0..size - phrase.size).filter { subList(it, it + phrase.size) == phrase }

fun competitionNames(l: League): List<String> = (listOfNotNull(l.name.takeIf { l.id !in NAME_TOO_COMMON && l.sport != Sport.CRICKET }) + ALIASES[l.id].orEmpty()).distinct()

private val everyName by lazy { (LEAGUES.flatMap { competitionNames(it) } + OTHERS).map(::nameWords).distinct() }

/** True when [channel] is named for [l], and not for a longer-named competition ("2. Bundesliga" isn't the Bundesliga; "LaLiga 2" may be LaLiga's second channel). */
fun namedFor(channel: String, l: League): Boolean {
    val text = nameWords(channel)
    val own = competitionNames(l).map(::nameWords)
    return own.any { p -> text.places(p).any { at ->
        everyName.none { w -> w.size > p.size && w !in own && !(w.subList(0, p.size) == p && w.drop(p.size).all { it.all(Char::isDigit) }) &&
            w.places(p).any { o -> text.places(w).any { it == at - o } } }
    } }
}

/** True when [channel] is [broadcaster]'s own: its name, then only quality, numbers and words such as "Event". */
fun broadcasterChannel(channel: String, broadcaster: String): Boolean {
    val text = nameWords(channel); val p = nameWords(broadcaster)
    return text.places(p).any { at -> text.withIndex().all { (i, w) -> i in at until at + p.size || w in FILLER || w.all(Char::isDigit) } }
}
