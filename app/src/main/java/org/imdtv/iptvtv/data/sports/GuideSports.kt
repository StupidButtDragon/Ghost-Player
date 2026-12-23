package org.imdtv.iptvtv.data.sports

/*
 * Which programmes in the guide are sport, and which one: SportsHub's On now page.
 * After OwnTV's SportOnChannels (github.com/ahXN00/OwnTV, GPL-3.0).
 */

/** A programme on now or about to start, and every channel showing it. [sport] null: a fixture on a sports channel whose sport isn't named. */
data class GuideSport(val sport: Sport?, val title: String, val start: Long, val stop: Long, val on: List<OnChannel>)
data class OnChannel(val id: Long, val name: String)

// Several languages: the guide speaks the user's. The first sport found wins, so darts comes before the football words in "Premier League Darts".
private val WORDS: List<Pair<Sport, Set<String>>> = listOf(
    Sport.HANDBALL to setOf("handball", "balonmano", "pallamano", "hentbol", "ehf"),
    Sport.DARTS to setOf("darts", "pdc"),
    Sport.SNOOKER to setOf("snooker"),
    Sport.CYCLING to setOf("radsport", "cycling", "cyclisme", "ciclismo", "bisiklet", "radrennen", "wielrennen"),
    Sport.TENNIS to setOf("tennis", "tenis", "atp", "wta"),
    Sport.NETBALL to setOf("netball"),
    Sport.BADMINTON to setOf("badminton"),
    Sport.VOLLEYBALL to setOf("volleyball", "volley", "voleibol", "voleybol", "pallavolo"),
    Sport.CRICKET to setOf("cricket", "ipl", "t20"),
    Sport.MMA to setOf("ufc", "mma"),
    Sport.WRESTLING to setOf("wrestling", "wwe", "smackdown", "aew"),
    Sport.BOXING to setOf("boxen", "boxing", "boks", "boxeo", "kickboxing"),
    Sport.LACROSSE to setOf("lacrosse"),
    Sport.AMERICAN_FOOTBALL to setOf("nfl", "superbowl", "ncaaf", "cfl", "ufl"),
    Sport.AUSSIE_RULES to setOf("afl", "aflw"),
    Sport.BASEBALL to setOf("baseball", "mlb", "beisbol"),
    Sport.BASKETBALL to setOf("basketball", "baloncesto", "basketbol", "nba", "wnba", "euroleague", "ncaab", "basket"),
    Sport.FIELD_HOCKEY to setOf("feldhockey", "eurohockey"),
    Sport.ESPORTS to setOf("esports", "esport", "valorant"),
    Sport.HOCKEY to setOf("ohl", "qmjhl", "pwhl", "eishockey", "hockey", "nhl", "hokey", "ishockey", "ijshockey"),
    Sport.GOLF to setOf("golf", "pga", "lpga"),
    Sport.RUGBY_LEAGUE to setOf("nrl"),
    Sport.RUGBY to setOf("rugby"),
    Sport.NASCAR to setOf("nascar"),
    Sport.INDYCAR to setOf("indycar"),
    Sport.F1 to setOf("f1"),
    Sport.MOTORSPORT to setOf("motorsport", "motogp", "rallye", "rally", "wrc", "dtm", "superbike", "superbikes", "moto2", "moto3", "prix"),
    Sport.ATHLETICS to setOf("leichtathletik", "athletics", "athletisme", "atletismo", "marathon"),
    Sport.FOOTBALL to setOf("fussball", "football", "soccer", "futbol", "calcio", "futebol", "voetbal", "bundesliga", "laliga", "uefa", "fifa", "mls", "eredivisie", "epl",
        "premier", "league", "liga", "serie", "ligue", "champions", "europa", "pokal", "lig"),
)
private val PHRASES = listOf(
    Sport.AMERICAN_FOOTBALL to listOf("american football", "football americain", "futbol americano", "college football", "monday night football", "sunday night football", "thursday night football", "super bowl"),
    Sport.F1 to listOf("formula 1", "formula one", "formel 1", "formule 1"),
    Sport.MOTORSPORT to listOf("grand prix", "formula 2", "formula e"),
    Sport.FIELD_HOCKEY to listOf("field hockey", "hockey sur gazon", "hockey hierba"), Sport.ESPORTS to listOf("league of legends", "counter strike"),
    Sport.RUGBY_LEAGUE to listOf("rugby league"), Sport.WRESTLING to listOf("monday night raw"),
    Sport.AUSSIE_RULES to listOf("australian rules", "aussie rules"),
)
/** Common in other programmes' titles ("Premier Inn", "La liga de la justicia", "Raw Basket"): they count only on a sports channel. */
private val WEAK = setOf("prix", "premier", "league", "liga", "serie", "ligue", "champions", "europa", "pokal", "lig", "basket", "f1", "marathon", "rally", "volley", "t20", "ipl", "football", "golf", "rugby", "boxing", "hockey", "wrestling")
/** Weak too, but plain enough in a title that only words such as these around it make it something else. */
private val STILL_SPORT = setOf("football", "golf", "rugby", "boxing", "hockey", "wrestling")
private val FIXTURE = Regex("""\S\s+(?:[-–—:]|v|vs\.?|gegen|contre|contra|x|@)\s+\S""", RegexOption.IGNORE_CASE)
private val SPORTS_CHANNEL = Regex("""sport|dazn|bein|espn|\btsn\b|\barena\b|eleven|setanta|canal\+ ?foot|movistar ?(?:deportes|liga)|deportes|laliga ?tv|\bnba|\bnfl|\bmlb|\bnhl|\bufc|\bwwe|golf|\bfs[12]\b|viaplay|ziggo|supertennis|racing""", RegexOption.IGNORE_CASE)

fun isSportsChannel(name: String) = SPORTS_CHANNEL.containsMatchIn(name)
fun isFixture(title: String) = FIXTURE.containsMatchIn(title)

/** The sport [title] names; null when it names none. [usa]: "football" alone is American football there. */
fun sportOf(title: String, sportsChannel: Boolean, usa: Boolean = false): Sport? {
    val words = nameWords(title)
    val text = " " + words.joinToString(" ") + " "
    PHRASES.firstOrNull { (_, ps) -> ps.any { " $it " in text } }?.let { return it.first }
    val fixture = isFixture(title)
    return WORDS.firstOrNull { (_, ws) -> words.any { it in ws && (sportsChannel || it !in WEAK || it in STILL_SPORT && fixture) } }?.first
        ?.let { if (it == Sport.FOOTBALL && usa && "football" in words) Sport.AMERICAN_FOOTBALL else it }
}

/** One card per programme, by sport in [Sport]'s order (unnamed last), then by start. [programmes]: title, start, stop, channel. */
fun guideSports(programmes: List<Triple<String, LongRange, OnChannel>>, usa: Boolean = false): List<GuideSport> = programmes.mapNotNull { p ->
    val channel = isSportsChannel(p.third.name)
    val sport = sportOf(p.first, channel, usa)
    if (sport != null || channel && isFixture(p.first)) p to sport else null
}.groupBy { (p, _) -> p.first.trim().lowercase() to p.second.first }.map { (_, same) ->
    val (p, sport) = same.first()
    GuideSport(sport, p.first.trim(), p.second.first, p.second.last, same.map { it.first.third }.distinctBy { it.id })
}.sortedWith(compareBy({ it.sport?.ordinal ?: Int.MAX_VALUE }, { it.start }, { it.title }))
