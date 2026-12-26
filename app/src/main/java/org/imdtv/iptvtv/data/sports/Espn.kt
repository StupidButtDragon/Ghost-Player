package org.imdtv.iptvtv.data.sports

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.text.Normalizer

/** SportsHub (#26): ESPN's public site API (undocumented, no key). Every parser drops what it can't read instead of throwing. */
/** [path]: ESPN's own name for it in links. */
enum class Sport(val key: String, private val espn: String? = null) { FOOTBALL("soccer"), AMERICAN_FOOTBALL("football"), BASKETBALL("basketball"), HOCKEY("hockey"), BASEBALL("baseball"), RUGBY("rugby"), RUGBY_LEAGUE("rugby-league"), AUSSIE_RULES("australian-football"), CRICKET("cricket"), F1("racing"),
    GOLF("golf"), TENNIS("tennis"), MMA("mma"), NASCAR("nascar", "racing"),
    // Not on ESPN: TheSportsDB (#68).
    MOTORSPORT("motorsport"), BOXING("boxing"), DARTS("darts"), HANDBALL("handball"), GAELIC("gaelic"), WRESTLING("wrestling"),
    LACROSSE("lacrosse"), INDYCAR("indycar", "racing"), VOLLEYBALL("volleyball"), SNOOKER("snooker"), CYCLING("cycling"),
    NETBALL("netball"), BADMINTON("badminton"), ATHLETICS("athletics"), SKATING("skating"), CURLING("curling"), WATER_POLO("water-polo"),
    FIELD_HOCKEY("field-hockey"), ESPORTS("esports");
    val path get() = espn ?: key
}

/**
 * [slug] is ESPN's league path, e.g. "eng.1"; [id] = "soccer/eng.1", the form settings keep.
 * [region] groups Followed competitions ("" = no heading); [cup] puts it in the cup column; [table] = ESPN has standings for it.
 */
data class League(val sport: Sport, val slug: String, val name: String, val region: Region = Region.NONE, val cup: Boolean = false, val table: Boolean = !cup,
                  /** Fetched for the day's games only once followed: every league is a request per refresh. */
                  val optIn: Boolean = false,
                  /** From TheSportsDB ([slug] is its league id); programmes on TV name it by one of these words. */
                  val sdbWords: List<String>? = null,
                  /** Added to its day's request. */
                  val query: String = "",
                  /** Its ESPN team ids are another league's in the same sport (WNBA 20 = the Dream, NBA 20 = the 76ers): favourites keep them apart. */
                  val ownIds: Boolean = false,
                  /** Asked for only in its own sport or once followed: All sports would take minutes to fill with the shared TheSportsDB key, and a college day is long. */
                  val extra: Boolean = false) {
    /** Followed only, or not in All sports until it is: a team of its starred follows it too. */
    val tucked get() = optIn || extra
    val sdb get() = sdbWords != null
    val id get() = "${sport.key}/$slug"
}

/** [country]: its ISO code, for the system's name for it. [late]: its games can kick off after midnight in Europe. */
enum class Region(val country: String? = null, val late: Boolean = false) {
    NONE(late = true), ENGLAND, SCOTLAND, IRELAND("IE"), SPAIN("ES"), GERMANY("DE"), ITALY("IT"), FRANCE("FR"), NETHERLANDS("NL"), PORTUGAL("PT"), BELGIUM("BE"), TURKEY("TR"),
    GREECE("GR"), AUSTRIA("AT"), DENMARK("DK"), NORWAY("NO"), SWEDEN("SE"), USA("US", true), MEXICO("MX", true), BRAZIL("BR", true), ARGENTINA("AR", true),
    AUSTRALIA("AU", true), JAPAN("JP", true), CHINA("CN", true), INDIA("IN", true), SOUTH_AFRICA("ZA"), SAUDI_ARABIA("SA"),
    CANADA("CA", true), SWITZERLAND("CH"), POLAND("PL"), CZECHIA("CZ"), SLOVAKIA("SK"), HUNGARY("HU"), CROATIA("HR"), SERBIA("RS"), ROMANIA("RO"), BULGARIA("BG"), UKRAINE("UA"),
    RUSSIA("RU"), ALBANIA("AL"), CYPRUS("CY"), ISRAEL("IL"), LITHUANIA("LT"), FINLAND("FI"), ICELAND("IS"), EGYPT("EG"), MOROCCO("MA"), QATAR("QA"), UAE("AE"), IRAN("IR"), SOUTH_KOREA("KR", true),
    TAIWAN("TW", true), NEW_ZEALAND("NZ", true), COLOMBIA("CO", true), CHILE("CL", true), URUGUAY("UY", true), PERU("PE", true), ECUADOR("EC", true), VENEZUELA("VE", true), PARAGUAY("PY", true),
    BOLIVIA("BO", true), COSTA_RICA("CR", true), GUATEMALA("GT", true), HONDURAS("HN", true), EL_SALVADOR("SV", true), EUROPE, ASIA(late = true), INTERNATIONAL(late = true)
}

private fun soccer(slug: String, name: String, r: Region, cup: Boolean = false, table: Boolean = !cup) = League(Sport.FOOTBALL, slug, name, r, cup, table)
private fun extra(slug: String, name: String, r: Region, cup: Boolean = false, table: Boolean = !cup) = League(Sport.FOOTBALL, slug, name, r, cup, table, optIn = true)

private fun sdb(sport: Sport, id: String, name: String, vararg words: String) = League(sport, id, name, table = false, sdbWords = words.toList())

private fun more(sport: Sport, id: String, name: String, vararg words: String) = sdb(sport, id, name, *words).copy(extra = true)

/** TheSportsDB's leagues of one country (or none), fetched once followed. */
private fun followed(sport: Sport, id: String, name: String, r: Region, vararg words: String) = sdb(sport, id, name, *words).copy(region = r, optIn = true)

private fun soccerDb(id: String, name: String, r: Region) = followed(Sport.FOOTBALL, id, name, r, "football", "soccer")

/** ESPN's college basketball day is only the top 25 teams' games (11 of 121 on 5 Dec 2026) unless asked for all of Division I. */
private const val ALL_COLLEGES = "&groups=50&limit=300"

val LEAGUES = listOf(
    soccer("eng.1", "Premier League", Region.ENGLAND), soccer("eng.2", "Championship", Region.ENGLAND),
    soccer("eng.fa", "FA Cup", Region.ENGLAND, cup = true), soccer("eng.league_cup", "League Cup", Region.ENGLAND, cup = true),
    soccer("eng.trophy", "EFL Trophy", Region.ENGLAND, cup = true), soccer("eng.charity", "Community Shield", Region.ENGLAND, cup = true),
    soccer("sco.1", "Scottish Premiership", Region.SCOTLAND),
    soccer("sco.tennents", "Scottish Cup", Region.SCOTLAND, cup = true), soccer("sco.cis", "Scottish League Cup", Region.SCOTLAND, cup = true),
    soccer("esp.1", "LaLiga", Region.SPAIN), soccer("esp.copa_del_rey", "Copa del Rey", Region.SPAIN, cup = true), soccer("esp.super_cup", "Supercopa", Region.SPAIN, cup = true),
    soccer("ger.1", "Bundesliga", Region.GERMANY), soccer("ger.dfb_pokal", "DFB-Pokal", Region.GERMANY, cup = true), soccer("ger.super_cup", "Supercup", Region.GERMANY, cup = true),
    soccer("ita.1", "Serie A", Region.ITALY), soccer("ita.coppa_italia", "Coppa Italia", Region.ITALY, cup = true), soccer("ita.super_cup", "Supercoppa", Region.ITALY, cup = true),
    soccer("fra.1", "Ligue 1", Region.FRANCE), soccer("fra.coupe_de_france", "Coupe de France", Region.FRANCE, cup = true),
    soccer("fra.super_cup", "Trophée des Champions", Region.FRANCE, cup = true),
    soccer("uefa.champions", "Champions League", Region.EUROPE, cup = true, table = true), soccer("uefa.europa", "Europa League", Region.EUROPE, cup = true, table = true),
    soccer("uefa.europa.conf", "Conference League", Region.EUROPE, cup = true, table = true),
    // #68: Ireland, Saudi Arabia, Asia and national teams, fetched once followed (SportsHub › Competitions).
    extra("eng.3", "League One", Region.ENGLAND), extra("eng.4", "League Two", Region.ENGLAND), extra("eng.5", "National League", Region.ENGLAND),
    // ESPN has had no League of Ireland games since 2025.
    soccerDb("4643", "League of Ireland Premier Division", Region.IRELAND),
    extra("ksa.1", "Saudi Pro League", Region.SAUDI_ARABIA), extra("ksa.kings.cup", "King's Cup", Region.SAUDI_ARABIA, cup = true),
    extra("afc.champions", "AFC Champions League Elite", Region.ASIA, cup = true, table = true),
    extra("fifa.world", "World Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.worldq.uefa", "World Cup Qualifying (Europe)", Region.INTERNATIONAL, cup = true, table = true),
    extra("uefa.euro", "European Championship", Region.INTERNATIONAL, cup = true, table = true),
    extra("uefa.euroq", "Euro Qualifying", Region.INTERNATIONAL, cup = true, table = true),
    extra("uefa.nations", "Nations League", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.friendly", "International Friendlies", Region.INTERNATIONAL, cup = true),
    extra("concacaf.gold", "Gold Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("concacaf.nations.league", "CONCACAF Nations League", Region.INTERNATIONAL, cup = true, table = true),
    extra("conmebol.america", "Copa América", Region.INTERNATIONAL, cup = true, table = true),
    extra("afc.asian.cup", "AFC Asian Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("caf.nations", "Africa Cup of Nations", Region.INTERNATIONAL, cup = true, table = true),
    // Followed only, like those above. Swiss, Romanian, Polish and Albanian leagues: ESPN's feeds stopped in 2025 or don't exist.
    extra("eng.w.1", "Women's Super League", Region.ENGLAND), extra("esp.2", "LaLiga 2", Region.SPAIN), extra("ger.2", "2. Bundesliga", Region.GERMANY),
    extra("ita.2", "Serie B", Region.ITALY), extra("fra.2", "Ligue 2", Region.FRANCE),
    extra("ned.1", "Eredivisie", Region.NETHERLANDS), extra("por.1", "Primeira Liga", Region.PORTUGAL), extra("por.taca.portugal", "Taça de Portugal", Region.PORTUGAL, cup = true),
    extra("bel.1", "Belgian Pro League", Region.BELGIUM), extra("tur.1", "Süper Lig", Region.TURKEY), extra("gre.1", "Greek Super League", Region.GREECE),
    extra("aut.1", "Austrian Bundesliga", Region.AUSTRIA), extra("den.1", "Danish Superliga", Region.DENMARK), extra("nor.1", "Eliteserien", Region.NORWAY), extra("swe.1", "Allsvenskan", Region.SWEDEN),
    extra("usa.1", "MLS", Region.USA), extra("usa.nwsl", "NWSL", Region.USA), extra("mex.1", "Liga MX", Region.MEXICO),
    extra("bra.1", "Brasileirão", Region.BRAZIL), extra("bra.2", "Brasileirão Série B", Region.BRAZIL),
    extra("bra.copa_do_brazil", "Copa do Brasil", Region.BRAZIL, cup = true), extra("arg.1", "Argentine Liga Profesional", Region.ARGENTINA),
    extra("aus.1", "A-League Men", Region.AUSTRALIA), extra("jpn.1", "J.League", Region.JAPAN), extra("chn.1", "Chinese Super League", Region.CHINA),
    extra("ind.1", "Indian Super League", Region.INDIA), extra("rsa.1", "South African Premiership", Region.SOUTH_AFRICA),
    extra("uefa.wchampions", "Women's Champions League", Region.EUROPE, cup = true, table = true), extra("uefa.super_cup", "UEFA Super Cup", Region.EUROPE, cup = true),
    extra("conmebol.libertadores", "Copa Libertadores", Region.INTERNATIONAL, cup = true, table = true), extra("conmebol.sudamericana", "Copa Sudamericana", Region.INTERNATIONAL, cup = true, table = true),
    extra("concacaf.champions", "CONCACAF Champions Cup", Region.INTERNATIONAL, cup = true), extra("caf.champions", "CAF Champions League", Region.INTERNATIONAL, cup = true, table = true),
    League(Sport.AMERICAN_FOOTBALL, "nfl", "NFL"), League(Sport.BASKETBALL, "nba", "NBA"), League(Sport.HOCKEY, "nhl", "NHL"), League(Sport.BASEBALL, "mlb", "MLB"),
    League(Sport.RUGBY, "267979", "Premiership Rugby", Region.ENGLAND), League(Sport.RUGBY, "270559", "Top 14", Region.FRANCE),
    League(Sport.RUGBY, "270557", "United Rugby Championship", Region.EUROPE),
    League(Sport.RUGBY, "271937", "Champions Cup", Region.EUROPE, cup = true), League(Sport.RUGBY, "272073", "Challenge Cup", Region.EUROPE, cup = true),
    League(Sport.RUGBY, "180659", "Six Nations", Region.INTERNATIONAL, cup = true, table = true), League(Sport.RUGBY, "244293", "The Rugby Championship", Region.INTERNATIONAL, cup = true, table = true),
    League(Sport.RUGBY, "164205", "Rugby World Cup", Region.INTERNATIONAL, cup = true, table = true),
    League(Sport.RUGBY_LEAGUE, "3", "NRL"), League(Sport.AUSSIE_RULES, "afl", "AFL"),
    // Not on ESPN (only the NRL there): TheSportsDB, whose free key gives three games a day, which a Super League day rarely passes (user, 22 Dec).
    sdb(Sport.RUGBY_LEAGUE, "4415", "Super League", "super league", "rugby league"),
    League(Sport.F1, "f1", "Formula 1", table = true),
    // #68: US college sports (followed only: dozens of games a day), golf tours (a leaderboard, like F1) and UFC (a card of fights).
    // #87: the whole of Division I (FBS + FCS, 104 games on 31 Oct 2026); ESPN's default day is FBS only (47).
    League(Sport.AMERICAN_FOOTBALL, "college-football", "College Football", table = false, extra = true, query = "&groups=90&limit=400"),
    League(Sport.BASKETBALL, "mens-college-basketball", "Men's College Basketball", table = false, extra = true, query = ALL_COLLEGES),
    League(Sport.BASKETBALL, "fiba", "FIBA World Cup", Region.INTERNATIONAL, cup = true, optIn = true),
    League(Sport.BASKETBALL, "womens-college-basketball", "Women's College Basketball", table = false, extra = true, query = ALL_COLLEGES),
    // #89: more NCAA sports; ESPN's default day already has every game of these.
    League(Sport.HOCKEY, "mens-college-hockey", "Men's College Hockey", table = false, extra = true),
    League(Sport.HOCKEY, "womens-college-hockey", "Women's College Hockey", table = false, extra = true),
    League(Sport.BASEBALL, "college-baseball", "College Baseball", table = false, optIn = true),
    League(Sport.FOOTBALL, "usa.ncaa.m.1", "NCAA Men's Soccer", Region.USA, table = false, optIn = true),
    League(Sport.FOOTBALL, "usa.ncaa.w.1", "NCAA Women's Soccer", Region.USA, table = false, optIn = true),
    // flchamp89 (#89): ESPN lists no lacrosse teams out of season, so Favourite teams may be empty until it starts (February).
    League(Sport.LACROSSE, "mens-college-lacrosse", "Men's College Lacrosse", table = false, extra = true),
    League(Sport.LACROSSE, "womens-college-lacrosse", "Women's College Lacrosse", table = false, extra = true),
    League(Sport.GOLF, "pga", "PGA Tour", table = false), League(Sport.GOLF, "eur", "DP World Tour", table = false),
    League(Sport.GOLF, "lpga", "LPGA Tour", table = false),
    League(Sport.TENNIS, "atp", "ATP"), League(Sport.TENNIS, "wta", "WTA"),
    League(Sport.MMA, "ufc", "UFC", table = false), League(Sport.MMA, "pfl", "PFL", table = false),
    League(Sport.NASCAR, "nascar-premier", "NASCAR Cup Series"), League(Sport.NASCAR, "nascar-secondary", "NASCAR O'Reilly Auto Parts Series"),
    League(Sport.NASCAR, "nascar-truck", "NASCAR Truck Series"),
    sdb(Sport.MOTORSPORT, "4407", "MotoGP", "motogp", "moto gp"), sdb(Sport.MOTORSPORT, "4371", "Formula E", "formula e"), sdb(Sport.MOTORSPORT, "4489", "Supercars", "supercars"),
    sdb(Sport.BOXING, "4445", "Boxing", "boxing"), sdb(Sport.WRESTLING, "4444", "WWE", "wwe", "raw", "smackdown"), sdb(Sport.DARTS, "4554", "PDC Darts", "darts"),
    sdb(Sport.HANDBALL, "4533", "Handball-Bundesliga", "handball"), sdb(Sport.HANDBALL, "4536", "French LNH Division 1", "handball"),
    sdb(Sport.HANDBALL, "4980", "EHF Champions League", "handball"), sdb(Sport.HANDBALL, "5275", "EHF European League", "handball"),
    sdb(Sport.GAELIC, "5564", "All-Ireland Senior Football Championship", "gaa"), sdb(Sport.GAELIC, "5565", "All-Ireland Senior Hurling Championship", "gaa"),
    sdb(Sport.GAELIC, "5566", "Connacht Senior Football Championship", "gaa"), sdb(Sport.GAELIC, "5567", "Leinster Senior Football Championship", "gaa"),
    sdb(Sport.GAELIC, "5568", "Munster Senior Football Championship", "gaa"), sdb(Sport.GAELIC, "5569", "Ulster Senior Football Championship", "gaa"),
    sdb(Sport.GAELIC, "5570", "Munster Senior Hurling Championship", "gaa"), sdb(Sport.GAELIC, "5571", "Leinster Senior Hurling Championship", "gaa"),
    // Ghost Cable TV's own. ESPN's CFL feed stopped in 2022.
    League(Sport.BASKETBALL, "wnba", "WNBA", ownIds = true), League(Sport.AMERICAN_FOOTBALL, "ufl", "UFL"),
    League(Sport.INDYCAR, "irl", "IndyCar Series"), League(Sport.GOLF, "liv", "LIV Golf", table = false),
    League(Sport.VOLLEYBALL, "womens-college-volleyball", "Women's College Volleyball", table = false, optIn = true),
    League(Sport.VOLLEYBALL, "mens-college-volleyball", "Men's College Volleyball", table = false, optIn = true),
    sdb(Sport.AMERICAN_FOOTBALL, "4405", "CFL", "cfl", "canadian football").copy(region = Region.CANADA), sdb(Sport.WRESTLING, "4563", "AEW", "aew", "all elite wrestling"),
    sdb(Sport.SNOOKER, "4555", "World Snooker Tour", "snooker"), sdb(Sport.CYCLING, "4465", "UCI World Tour", "cycling", "tour de france", "giro", "vuelta"),
    sdb(Sport.VOLLEYBALL, "5083", "Men's Volleyball Nations League", "volleyball"), sdb(Sport.VOLLEYBALL, "5084", "Women's Volleyball Nations League", "volleyball"),
    more(Sport.MOTORSPORT, "4409", "World Rally Championship", "wrc", "rally"), more(Sport.MOTORSPORT, "4413", "World Endurance Championship", "wec", "endurance", "le mans"),
    more(Sport.MOTORSPORT, "4454", "World Superbikes", "superbike", "superbikes", "wsbk", "worldsbk"), more(Sport.MOTORSPORT, "4372", "BTCC", "btcc", "touring car", "touring cars"),
    more(Sport.MOTORSPORT, "4438", "DTM", "dtm"), more(Sport.MOTORSPORT, "4486", "Formula 2", "formula 2", "f2"),
    more(Sport.LACROSSE, "5337", "Premier Lacrosse League", "lacrosse", "pll"), more(Sport.AUSSIE_RULES, "5311", "AFL Women's", "aflw"),
    more(Sport.NETBALL, "4540", "Super Netball", "netball"), more(Sport.NETBALL, "4538", "New Zealand Netball League", "netball"), more(Sport.NETBALL, "5793", "Constellation Cup", "netball"),
    more(Sport.BADMINTON, "5646", "BWF World Tour", "badminton", "bwf"),
    more(Sport.ATHLETICS, "5007", "World Athletics Championships", "athletics"), more(Sport.ATHLETICS, "5785", "World Athletics Indoor Tour", "athletics"),
    more(Sport.SKATING, "5753", "ISU Grand Prix", "figure skating", "skating"), more(Sport.CURLING, "5436", "Scotties Tournament of Hearts", "curling"),
    more(Sport.WATER_POLO, "5809", "European Water Polo Championship", "water polo"),
    // Also in OwnTV's list (github.com/ahXN00/OwnTV, GPL-3.0); followed only.
    extra("fifa.wwc", "Women's World Cup", Region.INTERNATIONAL, cup = true, table = true), extra("fifa.cwc", "Club World Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.worldq.conmebol", "World Cup Qualifying (South America)", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.worldq.concacaf", "World Cup Qualifying (Concacaf)", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.worldq.afc", "World Cup Qualifying (Asia)", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.worldq.caf", "World Cup Qualifying (Africa)", Region.INTERNATIONAL, cup = true, table = true),
    extra("uefa.weuro", "Women's Euro", Region.INTERNATIONAL, cup = true, table = true), extra("ned.cup", "KNVB Cup", Region.NETHERLANDS, cup = true),
    extra("afc.cup", "AFC Champions League Two", Region.ASIA, cup = true, table = true), extra("concacaf.leagues.cup", "Leagues Cup", Region.INTERNATIONAL, cup = true, table = true),
    League(Sport.HOCKEY, "olympics-mens-ice-hockey", "Olympic Men's Ice Hockey", cup = true, table = true, optIn = true, ownIds = true),
    League(Sport.HOCKEY, "olympics-womens-ice-hockey", "Olympic Women's Ice Hockey", cup = true, table = true, optIn = true, ownIds = true),
    League(Sport.MMA, "ofc", "ONE Championship", table = false, extra = true),
    League(Sport.BASEBALL, "world-baseball-classic", "World Baseball Classic", cup = true, optIn = true, ownIds = true),
    League(Sport.RUGBY, "242041", "Super Rugby Pacific", Region.INTERNATIONAL, extra = true),
    League(Sport.RUGBY, "289234", "International Test Matches", Region.INTERNATIONAL, cup = true, extra = true),
    League(Sport.RUGBY, "268565", "British and Irish Lions Tour", Region.INTERNATIONAL, cup = true, optIn = true),
    League(Sport.RUGBY, "289237", "Women's Rugby World Cup", Region.INTERNATIONAL, cup = true, table = true, extra = true),
    League(Sport.LACROSSE, "nll", "National Lacrosse League", table = false, extra = true),
    // 1.9.0: leagues missing from their sports. Women's and Canadian junior hockey, asked for by a user (23 Dec 2026).
    League(Sport.HOCKEY, "pwhl", "PWHL", Region.NONE, ownIds = true),
    more(Sport.HOCKEY, "5159", "OHL (CHL)", "hockey").copy(region = Region.CANADA), more(Sport.HOCKEY, "5160", "WHL (CHL)", "hockey").copy(region = Region.CANADA),
    more(Sport.HOCKEY, "5161", "QMJHL (CHL)", "hockey").copy(region = Region.CANADA), followed(Sport.HOCKEY, "5643", "Memorial Cup (CHL)", Region.CANADA, "hockey").copy(cup = true),
    more(Sport.HOCKEY, "4738", "AHL", "hockey").copy(region = Region.USA), followed(Sport.HOCKEY, "4916", "ECHL", Region.USA, "hockey"), followed(Sport.HOCKEY, "4917", "USHL", Region.USA, "hockey"),
    more(Sport.HOCKEY, "5998", "World Junior Championship", "hockey").copy(region = Region.INTERNATIONAL), followed(Sport.HOCKEY, "4976", "Ice Hockey World Championship", Region.INTERNATIONAL, "hockey"),
    followed(Sport.HOCKEY, "5277", "Champions Hockey League", Region.EUROPE, "hockey"), followed(Sport.HOCKEY, "4381", "Elite Ice Hockey League", Region.ENGLAND, "hockey"),
    followed(Sport.HOCKEY, "4419", "SHL", Region.SWEDEN, "hockey"), followed(Sport.HOCKEY, "5158", "SDHL (Women)", Region.SWEDEN, "hockey"), followed(Sport.HOCKEY, "4931", "Liiga", Region.FINLAND, "hockey"),
    followed(Sport.HOCKEY, "4925", "DEL", Region.GERMANY, "hockey"), followed(Sport.HOCKEY, "4934", "Swiss National League", Region.SWITZERLAND, "hockey"),
    followed(Sport.HOCKEY, "4923", "Czech Extraliga", Region.CZECHIA, "hockey"), followed(Sport.HOCKEY, "4932", "Slovak Extraliga", Region.SLOVAKIA, "hockey"),
    followed(Sport.HOCKEY, "4920", "KHL", Region.RUSSIA, "hockey"), followed(Sport.HOCKEY, "4927", "Ligue Magnus", Region.FRANCE, "hockey"), followed(Sport.HOCKEY, "4928", "Polish Hockey League", Region.POLAND, "hockey"),
    followed(Sport.HOCKEY, "4930", "Metal Ligaen", Region.DENMARK, "hockey"), followed(Sport.HOCKEY, "4926", "Norwegian Hockey League", Region.NORWAY, "hockey"),
    more(Sport.AMERICAN_FOOTBALL, "5350", "U Sports Football", "american football").copy(region = Region.CANADA), followed(Sport.AMERICAN_FOOTBALL, "4471", "Indoor Football League", Region.USA, "american football"),
    followed(Sport.AMERICAN_FOOTBALL, "5877", "American Football League Europe", Region.EUROPE, "american football"), followed(Sport.AMERICAN_FOOTBALL, "5336", "German Football League", Region.GERMANY, "american football"),
    followed(Sport.AMERICAN_FOOTBALL, "5921", "LFA", Region.MEXICO, "american football"),
    League(Sport.BASKETBALL, "nba-development", "NBA G League", Region.USA, extra = true, ownIds = true), League(Sport.BASKETBALL, "nbl", "NBL", Region.AUSTRALIA, extra = true, ownIds = true),
    more(Sport.BASKETBALL, "4546", "EuroLeague", "basketball").copy(region = Region.EUROPE), more(Sport.BASKETBALL, "5266", "Canadian Elite Basketball League", "basketball").copy(region = Region.CANADA),
    followed(Sport.BASKETBALL, "4408", "Liga ACB", Region.SPAIN, "basketball"), followed(Sport.BASKETBALL, "4433", "Lega Basket Serie A", Region.ITALY, "basketball"),
    followed(Sport.BASKETBALL, "4423", "Betclic Élite", Region.FRANCE, "basketball"), followed(Sport.BASKETBALL, "4441", "Basketball Bundesliga", Region.GERMANY, "basketball"),
    followed(Sport.BASKETBALL, "4452", "Greek Basket League", Region.GREECE, "basketball"), followed(Sport.BASKETBALL, "4431", "Super League Basketball", Region.ENGLAND, "basketball"),
    followed(Sport.BASKETBALL, "4477", "ABA League", Region.EUROPE, "basketball"), followed(Sport.BASKETBALL, "5270", "BNXT League", Region.EUROPE, "basketball"),
    followed(Sport.BASKETBALL, "4478", "Lithuanian LKL", Region.LITHUANIA, "basketball"), followed(Sport.BASKETBALL, "4474", "Israeli Basketball Premier League", Region.ISRAEL, "basketball"),
    followed(Sport.BASKETBALL, "4442", "Chinese Basketball Association", Region.CHINA, "basketball"), followed(Sport.BASKETBALL, "4977", "B.League", Region.JAPAN, "basketball"),
    followed(Sport.BASKETBALL, "5124", "Korean Basketball League", Region.SOUTH_KOREA, "basketball"), followed(Sport.BASKETBALL, "5113", "WNBL", Region.AUSTRALIA, "basketball"),
    followed(Sport.BASKETBALL, "5066", "New Zealand NBL", Region.NEW_ZEALAND, "basketball"), followed(Sport.BASKETBALL, "4831", "EuroBasket", Region.INTERNATIONAL, "basketball"),
    followed(Sport.BASKETBALL, "5269", "Basketball Africa League", Region.INTERNATIONAL, "basketball"),
    more(Sport.BASEBALL, "4591", "Nippon Professional Baseball", "baseball").copy(region = Region.JAPAN), more(Sport.BASEBALL, "4830", "KBO League", "baseball").copy(region = Region.SOUTH_KOREA),
    League(Sport.BASEBALL, "college-softball", "College Softball", Region.USA, table = false, optIn = true, ownIds = true),
    League(Sport.BASEBALL, "caribbean-series", "Caribbean Series", Region.INTERNATIONAL, optIn = true, ownIds = true),
    followed(Sport.BASEBALL, "5064", "Mexican Baseball League", Region.MEXICO, "baseball"), followed(Sport.BASEBALL, "5109", "Mexican Pacific League", Region.MEXICO, "baseball"),
    followed(Sport.BASEBALL, "5112", "Venezuelan Professional Baseball League", Region.VENEZUELA, "baseball"), followed(Sport.BASEBALL, "5107", "Australian Baseball League", Region.AUSTRALIA, "baseball"),
    followed(Sport.BASEBALL, "5111", "Chinese Professional Baseball League", Region.TAIWAN, "baseball"), followed(Sport.BASEBALL, "5065", "Pacific Coast League", Region.USA, "baseball"),
    followed(Sport.BASEBALL, "5085", "International League", Region.USA, "baseball"), followed(Sport.BASEBALL, "5929", "Women's Pro Baseball League", Region.USA, "baseball"),
    League(Sport.RUGBY, "289262", "Major League Rugby", Region.USA, optIn = true), League(Sport.RUGBY, "270563", "NPC", Region.NEW_ZEALAND, table = false, optIn = true),
    League(Sport.RUGBY, "289279", "URBA Top 14", Region.ARGENTINA, table = false, optIn = true),
    followed(Sport.RUGBY, "4722", "RFU Championship", Region.ENGLAND, "rugby"), followed(Sport.RUGBY, "5166", "Premiership Women's Rugby", Region.ENGLAND, "rugby"),
    followed(Sport.RUGBY, "5172", "Pro D2", Region.FRANCE, "rugby"), followed(Sport.RUGBY, "5167", "Japan Rugby League One", Region.JAPAN, "rugby"), followed(Sport.RUGBY, "5069", "Currie Cup", Region.SOUTH_AFRICA, "rugby"),
    followed(Sport.RUGBY, "5852", "Nations Championship", Region.INTERNATIONAL, "rugby"), followed(Sport.RUGBY, "5563", "Women's Six Nations", Region.INTERNATIONAL, "rugby"),
    followed(Sport.RUGBY, "4983", "Rugby Europe Championship", Region.INTERNATIONAL, "rugby"),
    more(Sport.RUGBY_LEAGUE, "5978", "NRL Women's", "rugby league", "nrl").copy(region = Region.AUSTRALIA), followed(Sport.RUGBY_LEAGUE, "5835", "State of Origin", Region.AUSTRALIA, "rugby league", "nrl"),
    followed(Sport.RUGBY_LEAGUE, "4589", "RFL Championship", Region.ENGLAND, "rugby league"), followed(Sport.RUGBY_LEAGUE, "5806", "Rugby League World Cup", Region.INTERNATIONAL, "rugby league"),
    more(Sport.HANDBALL, "4895", "World Men's Handball Championship", "handball").copy(region = Region.INTERNATIONAL), followed(Sport.HANDBALL, "4896", "World Women's Handball Championship", Region.INTERNATIONAL, "handball"),
    followed(Sport.HANDBALL, "4894", "European Men's Handball Championship", Region.INTERNATIONAL, "handball"), followed(Sport.HANDBALL, "4893", "European Women's Handball Championship", Region.INTERNATIONAL, "handball"),
    followed(Sport.HANDBALL, "4534", "Liga ASOBAL", Region.SPAIN, "handball"), followed(Sport.HANDBALL, "5135", "Danish Handball League", Region.DENMARK, "handball"),
    followed(Sport.VOLLEYBALL, "5616", "CEV Champions League", Region.EUROPE, "volleyball"), followed(Sport.VOLLEYBALL, "4544", "SuperLega", Region.ITALY, "volleyball"),
    followed(Sport.VOLLEYBALL, "4543", "Turkish Volleyball League", Region.TURKEY, "volleyball"), followed(Sport.VOLLEYBALL, "5619", "PlusLiga", Region.POLAND, "volleyball"),
    followed(Sport.VOLLEYBALL, "5618", "Volleyball Bundesliga", Region.GERMANY, "volleyball"), followed(Sport.VOLLEYBALL, "4582", "Ligue A", Region.FRANCE, "volleyball"),
    followed(Sport.VOLLEYBALL, "5344", "Men's Volleyball World Championship", Region.INTERNATIONAL, "volleyball"), followed(Sport.VOLLEYBALL, "5613", "Men's European Volleyball Championship", Region.INTERNATIONAL, "volleyball"),
    followed(Sport.VOLLEYBALL, "5612", "Women's European Volleyball Championship", Region.INTERNATIONAL, "volleyball"),
    more(Sport.NETBALL, "4539", "Netball Super League", "netball").copy(region = Region.ENGLAND), followed(Sport.NETBALL, "5790", "Netball World Cup", Region.INTERNATIONAL, "netball"),
    followed(Sport.LACROSSE, "5797", "World Lacrosse Championship", Region.INTERNATIONAL, "lacrosse"),
    more(Sport.FIELD_HOCKEY, "4558", "FIH Pro League", "hockey"), more(Sport.FIELD_HOCKEY, "4560", "Hockey World Cup", "hockey"), more(Sport.FIELD_HOCKEY, "5645", "FIH Nations Cup", "hockey"),
    more(Sport.FIELD_HOCKEY, "4559", "Euro Hockey League", "hockey"), more(Sport.FIELD_HOCKEY, "5813", "EuroHockey Championship", "hockey"),
    more(Sport.ESPORTS, "4514", "League of Legends World Championship", "esports", "league of legends"), more(Sport.ESPORTS, "4529", "LCK", "esports", "league of legends"),
    more(Sport.ESPORTS, "4531", "LCS", "esports", "league of legends"), more(Sport.ESPORTS, "5422", "Valorant Champions Tour", "esports", "valorant"),
    more(Sport.ESPORTS, "5426", "BLAST Premier", "esports", "counter strike"), more(Sport.ESPORTS, "4715", "Call of Duty League", "esports", "call of duty"),
    followed(Sport.GAELIC, "5577", "National Football League Division 1", Region.NONE, "gaa"), followed(Sport.GAELIC, "5581", "National Football League Division 2", Region.NONE, "gaa"),
    followed(Sport.GAELIC, "5578", "National Hurling League Division 1A", Region.NONE, "gaa"), followed(Sport.GAELIC, "5579", "National Hurling League Division 1B", Region.NONE, "gaa"),
    followed(Sport.GAELIC, "5576", "Tailteann Cup", Region.NONE, "gaa"), followed(Sport.GAELIC, "5572", "Joe McDonagh Cup", Region.NONE, "gaa"),
    followed(Sport.MOTORSPORT, "4436", "Moto2", Region.NONE, "moto2"), followed(Sport.MOTORSPORT, "4437", "Moto3", Region.NONE, "moto3"), followed(Sport.MOTORSPORT, "4487", "Formula 3", Region.NONE, "formula 3", "f3"),
    followed(Sport.MOTORSPORT, "5382", "F1 Academy", Region.NONE, "f1 academy"), followed(Sport.MOTORSPORT, "4488", "IMSA SportsCar Championship", Region.NONE, "imsa"),
    followed(Sport.MOTORSPORT, "4447", "Dakar Rally", Region.NONE, "dakar"), followed(Sport.MOTORSPORT, "5264", "British Superbikes", Region.NONE, "bsb", "british superbike", "british superbikes"),
    followed(Sport.MOTORSPORT, "4587", "MXGP", Region.NONE, "mxgp", "motocross"), followed(Sport.MOTORSPORT, "5412", "SuperMotocross", Region.NONE, "supercross", "supermotocross", "motocross"),
    followed(Sport.MOTORSPORT, "4412", "Super GT", Region.NONE, "super gt"), followed(Sport.MOTORSPORT, "5309", "NHRA Drag Racing", Region.NONE, "nhra", "drag racing"),
    followed(Sport.MOTORSPORT, "5094", "ARCA Menards Series", Region.NONE, "arca"),
    followed(Sport.BOXING, "4567", "BKFC", Region.NONE, "bkfc", "bare knuckle"), followed(Sport.BOXING, "4798", "Glory Kickboxing", Region.NONE, "glory", "kickboxing"),
    League(Sport.MMA, "lfa", "LFA", table = false, optIn = true),
    followed(Sport.WRESTLING, "4593", "AAA", Region.NONE, "lucha libre", "aaa"), followed(Sport.WRESTLING, "4595", "CMLL", Region.NONE, "cmll", "lucha libre"),
    followed(Sport.WRESTLING, "4594", "All Japan Pro Wrestling", Region.NONE, "ajpw", "all japan"), followed(Sport.WRESTLING, "4991", "MLW", Region.NONE, "mlw", "major league wrestling"),
    followed(Sport.WRESTLING, "4611", "GCW", Region.NONE, "gcw", "game changer wrestling"),
    followed(Sport.SNOOKER, "5931", "Q Tour", Region.NONE, "snooker"), followed(Sport.CYCLING, "5312", "UCI Women's World Tour", Region.NONE, "cycling"), followed(Sport.CYCLING, "5330", "UCI ProSeries", Region.NONE, "cycling"),
    more(Sport.ATHLETICS, "5282", "Diamond League", "athletics", "diamond league"), followed(Sport.ATHLETICS, "5283", "World Athletics Indoor Championships", Region.NONE, "athletics"),
    followed(Sport.ATHLETICS, "5285", "European Athletics Championships", Region.NONE, "athletics"),
    League(Sport.GOLF, "champions-tour", "PGA Tour Champions", table = false, optIn = true), League(Sport.GOLF, "ntw", "Korn Ferry Tour", table = false, optIn = true),
    // Football: ESPN's others with games this season, then TheSportsDB's for countries ESPN doesn't have.
    extra("eng.w.fa", "Women's FA Cup", Region.ENGLAND, cup = true), extra("eng.w.league_cup", "Women's League Cup", Region.ENGLAND, cup = true), soccerDb("5212", "Women's Super League 2", Region.ENGLAND),
    extra("sco.2", "Scottish Championship", Region.SCOTLAND), extra("sco.challenge", "Scottish Challenge Cup", Region.SCOTLAND, cup = true),
    extra("esp.w.1", "Liga F", Region.SPAIN), extra("fra.w.1", "Première Ligue (Women)", Region.FRANCE), soccerDb("5205", "Serie A Women", Region.ITALY),
    soccerDb("4639", "3. Liga", Region.GERMANY), soccerDb("5204", "Frauen-Bundesliga", Region.GERMANY),
    extra("ned.2", "Eerste Divisie", Region.NETHERLANDS), extra("ned.w.1", "Vrouwen Eredivisie", Region.NETHERLANDS), soccerDb("4662", "Liga Portugal 2", Region.PORTUGAL),
    soccerDb("4623", "Challenger Pro League", Region.BELGIUM), soccerDb("4676", "TFF 1. Lig", Region.TURKEY), soccerDb("4683", "Danish 1st Division", Region.DENMARK),
    soccerDb("4820", "Canadian Premier League", Region.CANADA), soccerDb("5602", "Northern Super League", Region.CANADA), soccerDb("5922", "Canadian Championship", Region.CANADA).copy(cup = true),
    extra("usa.usl.1", "USL Championship", Region.USA), extra("usa.usl.l1", "USL League One", Region.USA), extra("usa.open", "US Open Cup", Region.USA, cup = true), soccerDb("5498", "USL Super League", Region.USA),
    extra("mex.2", "Liga de Expansión MX", Region.MEXICO), extra("mex.w.1", "Liga MX Femenil", Region.MEXICO),
    extra("arg.2", "Primera Nacional", Region.ARGENTINA), extra("arg.copa", "Copa Argentina", Region.ARGENTINA, cup = true),
    extra("bra.camp.paulista", "Campeonato Paulista", Region.BRAZIL), extra("bra.camp.carioca", "Campeonato Carioca", Region.BRAZIL), extra("bra.copa_do_nordeste", "Copa do Nordeste", Region.BRAZIL, cup = true, table = true),
    extra("col.1", "Colombian Primera A", Region.COLOMBIA), extra("chi.1", "Chilean Primera División", Region.CHILE), extra("uru.1", "Liga AUF Uruguaya", Region.URUGUAY), extra("per.1", "Peruvian Liga 1", Region.PERU),
    extra("ecu.1", "LigaPro Ecuador", Region.ECUADOR), extra("ven.1", "Venezuelan Primera División", Region.VENEZUELA), extra("par.1", "Paraguayan Primera División", Region.PARAGUAY),
    extra("bol.1", "Bolivian Liga Profesional", Region.BOLIVIA), extra("crc.1", "Costa Rican Primera División", Region.COSTA_RICA), extra("gua.1", "Guatemalan Liga Nacional", Region.GUATEMALA),
    extra("hon.1", "Honduran Liga Nacional", Region.HONDURAS), extra("slv.1", "Salvadoran Primera División", Region.EL_SALVADOR),
    extra("rus.1", "Russian Premier League", Region.RUSSIA), extra("aus.w.1", "A-League Women", Region.AUSTRALIA), extra("ind.2", "Indian Football League", Region.INDIA),
    soccerDb("4675", "Swiss Super League", Region.SWITZERLAND), soccerDb("4422", "Ekstraklasa", Region.POLAND), soccerDb("4631", "Czech First League", Region.CZECHIA), soccerDb("4672", "Slovak First League", Region.SLOVAKIA),
    soccerDb("4690", "Hungarian NB I", Region.HUNGARY), soccerDb("4629", "Croatian HNL", Region.CROATIA), soccerDb("4671", "Serbian SuperLiga", Region.SERBIA), soccerDb("4691", "Romanian Liga I", Region.ROMANIA),
    soccerDb("4626", "Bulgarian First League", Region.BULGARIA), soccerDb("4354", "Ukrainian Premier League", Region.UKRAINE), soccerDb("4617", "Albanian Superliga", Region.ALBANIA), soccerDb("4630", "Cypriot First Division", Region.CYPRUS),
    soccerDb("4644", "Israeli Premier League", Region.ISRAEL), soccerDb("4636", "Veikkausliiga", Region.FINLAND), soccerDb("4642", "Icelandic Besta deild", Region.ICELAND),
    soccerDb("4829", "Egyptian Premier League", Region.EGYPT), soccerDb("4520", "Botola Pro", Region.MOROCCO), soccerDb("4663", "Qatar Stars League", Region.QATAR), soccerDb("4678", "UAE Pro League", Region.UAE),
    soccerDb("4742", "Persian Gulf Pro League", Region.IRAN), soccerDb("4689", "K League 1", Region.SOUTH_KOREA), soccerDb("4824", "J2 League", Region.JAPAN),
    extra("uefa.champions_qual", "Champions League Qualifying", Region.EUROPE, cup = true), extra("uefa.europa_qual", "Europa League Qualifying", Region.EUROPE, cup = true),
    extra("uefa.europa.conf_qual", "Conference League Qualifying", Region.EUROPE, cup = true), extra("uefa.w.europa", "Women's Europa Cup", Region.EUROPE, cup = true),
    extra("club.friendly", "Club Friendlies", Region.INTERNATIONAL, cup = true), extra("fifa.friendly.w", "Women's International Friendlies", Region.INTERNATIONAL, cup = true),
    extra("uefa.w.nations", "Women's Nations League", Region.INTERNATIONAL, cup = true, table = true), extra("fifa.wworldq.uefa", "Women's World Cup Qualifying (Europe)", Region.INTERNATIONAL, cup = true, table = true),
    extra("uefa.euro_u21", "European Under-21 Championship", Region.INTERNATIONAL, cup = true, table = true), extra("uefa.euro_u21_qual", "Under-21 Euro Qualifying", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.world.u20", "Under-20 World Cup", Region.INTERNATIONAL, cup = true, table = true), extra("fifa.world.u17", "Under-17 World Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.olympics", "Men's Olympic Football", Region.INTERNATIONAL, cup = true, table = true), extra("fifa.w.olympics", "Women's Olympic Football", Region.INTERNATIONAL, cup = true, table = true),
    extra("fifa.intercontinental_cup", "Intercontinental Cup", Region.INTERNATIONAL, cup = true), extra("conmebol.recopa", "Recopa Sudamericana", Region.INTERNATIONAL, cup = true),
    extra("caf.nations_qual", "Africa Cup of Nations Qualifying", Region.INTERNATIONAL, cup = true, table = true), extra("caf.w.nations", "Women's Africa Cup of Nations", Region.INTERNATIONAL, cup = true, table = true),
    extra("caf.confed", "CAF Confederation Cup", Region.INTERNATIONAL, cup = true, table = true), extra("concacaf.w.champions_cup", "CONCACAF Women's Champions Cup", Region.INTERNATIONAL, cup = true, table = true),
    extra("concacaf.w.gold", "Women's Gold Cup", Region.INTERNATIONAL, cup = true, table = true), extra("concacaf.central.american.cup", "Central American Cup", Region.INTERNATIONAL, cup = true, table = true),
    // Cricket has no league list: one header feed of the current series.
    League(Sport.CRICKET, "header", "Cricket"),
)

/**
 * The leagues whose games a day of [sports] shows: followed-only ones when followed, [League.extra] ones also when theirs is the only sport shown.
 * Not followed, a college sport is ESPN's own pick (the top teams' games) rather than every game of the day.
 */
fun dayLeagues(sports: List<Sport>, followed: Set<String>, ownSportsDb: Boolean): List<League> = LEAGUES.mapNotNull { l -> when {
    l.sport !in sports -> null
    l.id in followed -> l
    l.optIn || l.extra && sports.size != 1 && !(l.sdb && ownSportsDb) -> null
    else -> if (l.query.isEmpty()) l else l.copy(query = "")
} }

fun leagueById(id: String) = LEAGUES.find { it.id == id }

enum class GameState { PRE, IN, POST }

/** [color] / [altColor]: ESPN's home and away colours, "660e36" (lineup tags, see [kitColours]). */
/** [form]: ESPN's last results, newest first ("DWWLW", all competitions). */
data class Side(val id: String, val name: String, val short: String, val abbr: String, val logo: String?, val score: String?,
                val color: String? = null, val altColor: String? = null, val form: String? = null)

data class Game(
    val id: String, val league: League, val leagueName: String, val leagueLogo: String?, val start: Long, val state: GameState,
    /** "FT", "63'", "Q3 4:12"; for PRE the screen shows the local kick-off time instead. */
    val detail: String, val home: Side, val away: Side, val broadcasts: List<String>,
    /** F1: the session; [home] and [away] are then both the Grand Prix. */
    val race: Race? = null,
    /** Cricket: ESPN's id of the series, which its match page is asked for by. */
    val series: String? = null,
    /** False: the day is known, the time isn't (TheSportsDB). */
    val timed: Boolean = true,
) {
    // Every F1 team is in every session.
    fun has(teamKey: String) = if (race != null) league.sport == Sport.F1 && teamKey.startsWith(league.sport.key + ":") else teamKey == teamKey(league, home.id) || teamKey == teamKey(league, away.id)
}

enum class RaceSession { FP1, FP2, FP3, SPRINT_QUALIFYING, SPRINT, QUALIFYING, RACE }
/** One session of a race weekend: [gp] "Qatar Grand Prix", [place] the words a guide may name it by, [order] the drivers in finishing (or running) order. */
/** Golf uses it for a tournament: [note] then stands in for the session ("Round 2 - In Progress"). */
data class Race(val gp: String, val session: RaceSession, val place: Set<String>, val order: List<Driver>, val note: String? = null)
/** Cricket's score carries its overs ("78 (23.2/50 ov, target 224)"), which fit only small print (#70). */
val Side.shortScore get() = score?.substringBefore(" (").orEmpty()
val Side.overs get() = score?.substringAfter(" (", "")?.removeSuffix(")").orEmpty()

/** [score]: golf's to-par total ("-12"); F1 has none. */
data class Driver(val id: String, val name: String, val short: String, val flag: String?, val score: String? = null)

/** An F1 driver's team and number (Jolpica: ESPN's feed has no teams for drivers). */
data class DriverTeam(val name: String, val code: String, val number: String?, val team: String, val points: String)

/** Favourite teams are kept as "soccer:362:Aston Villa" (ESPN team ids are per sport). */
fun teamKey(sport: Sport, id: String) = "${sport.key}:$id"
fun teamKey(l: League, id: String) = teamKey(l.sport, if (l.ownIds) "${l.slug}-$id" else id)
fun favouriteKey(sport: Sport, id: String, name: String) = "${teamKey(sport, id)}:$name"
fun favouriteKey(l: League, id: String, name: String) = "${teamKey(l, id)}:$name"
fun favouriteName(fav: String) = fav.split(':', limit = 3).getOrNull(2).orEmpty()
fun favouriteTeamKey(fav: String) = fav.split(':', limit = 3).take(2).joinToString(":")

data class Player(val jersey: String, val name: String, val position: String, val starter: Boolean, val place: Int, val subbedIn: Boolean, val subbedOut: Boolean)
/** SportsHub › Spoiler-free (#90): no scores, results or finishing order; a finished game only says it's over. */
fun Game.spoilerFree(): Game = copy(home = home.copy(score = null, form = null), away = away.copy(score = null, form = null),
    detail = if (state == GameState.POST) "FT" else detail.takeIf { state == GameState.IN && race == null && !detail.any { it.isLetter() && it.isLowerCase() } } ?: "",
    race = race?.copy(order = emptyList()))
fun Match.spoilerFree(): Match = copy(game = game?.spoilerFree(), stats = emptyList(), events = emptyList(), teams = teams.map { it.copy(side = it.side.copy(score = null, form = null), form = emptyList()) })

data class FormGame(val result: String, val score: String, val opponent: String, val atVs: String, val league: String, val date: Long)
data class TeamSheet(val side: Side, val formation: String?, val starters: List<Player>, val subs: List<Player>, val form: List<FormGame>)
data class StatLine(val label: String, val home: String, val away: String)
data class Match(val game: Game?, val teams: List<TeamSheet>, val stats: List<StatLine>, val venue: String?, val events: List<KeyEvent> = emptyList())

enum class EventKind { KICKOFF, HALFTIME, SECOND_HALF, FULLTIME, GOAL, YELLOW, RED, SUB }
/** One line of the match page's events panel; [who] = scorer / booked player, or (in, out) for a substitution. */
data class KeyEvent(val kind: EventKind, val minute: String, val teamId: String?, val who: List<String>)

/** ESPN `keyEvents` (football), newest first; delays and other noise left out. */
fun parseKeyEvents(root: JsonElement): List<KeyEvent> = root.a("keyEvents").mapNotNull { e ->
    val type = e.o("type").s("type").orEmpty()
    val kind = when {
        e.s("scoringPlay") == "true" || type.startsWith("goal") || type == "own-goal" -> EventKind.GOAL
        type == "kickoff" -> EventKind.KICKOFF
        type == "halftime" -> EventKind.HALFTIME
        type == "start-2nd-half" -> EventKind.SECOND_HALF
        type == "end-regular-time" || type == "full-time" -> EventKind.FULLTIME
        type == "yellow-card" -> EventKind.YELLOW
        type == "red-card" || type == "second-yellow-card" -> EventKind.RED
        type == "substitution" -> EventKind.SUB
        else -> return@mapNotNull null
    }
    KeyEvent(kind, e.o("clock").s("displayValue").orEmpty(), e.o("team").s("id"),
        e.a("participants").mapNotNull { it.o("athlete").s("displayName") })
}.reversed()

/** [stats]: ESPN's figures by name ("wins", "points"); [zone]: its colour for the place ("81D6AC", Champions League; "FF7F84", relegation). */
data class TableRow(val rank: Int, val team: Side, val stats: Map<String, String>, val zone: String? = null)

/** The standings columns for [s]: ESPN stat names in order (each sport's own table, as its fans know it). */
fun tableColumns(s: Sport): List<String> = when (s) {
    Sport.FOOTBALL -> listOf("gamesPlayed", "wins", "ties", "losses", "pointsFor", "pointsAgainst", "pointDifferential", "points")
    Sport.AMERICAN_FOOTBALL -> listOf("wins", "losses", "ties", "winPercent", "pointsFor", "pointsAgainst", "differential")
    Sport.BASKETBALL -> listOf("wins", "losses", "winPercent", "gamesBehind", "streak")
    Sport.HOCKEY -> listOf("gamesPlayed", "wins", "losses", "otLosses", "pointsFor", "pointsAgainst", "points")
    Sport.RUGBY -> listOf("gamesPlayed", "gamesWon", "gamesDrawn", "gamesLost", "pointsFor", "pointsAgainst", "pointsDifference", "bonusPoints", "points")
    Sport.BASEBALL -> listOf("wins", "losses", "winPercent", "gamesBehind", "streak")
    Sport.RUGBY_LEAGUE -> listOf("gamesPlayed", "gamesWon", "gamesDrawn", "gamesLost", "pointsFor", "pointsAgainst", "pointsDifference", "points")
    Sport.AUSSIE_RULES -> listOf("gamesPlayed", "wins", "losses", "ties", "pointsFor", "pointsAgainst", "percentage", "points")
    Sport.F1 -> listOf("championshipPts")
    Sport.NASCAR, Sport.INDYCAR -> listOf("championshipPts", "wins", "top5", "top10")
    Sport.TENNIS -> listOf("points")
    Sport.CRICKET, Sport.GOLF, Sport.MMA, Sport.MOTORSPORT, Sport.BOXING, Sport.DARTS, Sport.HANDBALL, Sport.GAELIC, Sport.WRESTLING, Sport.LACROSSE,
    Sport.VOLLEYBALL, Sport.SNOOKER, Sport.CYCLING, Sport.NETBALL, Sport.BADMINTON, Sport.ATHLETICS, Sport.SKATING, Sport.CURLING, Sport.WATER_POLO, Sport.FIELD_HOCKEY, Sport.ESPORTS -> emptyList()
}
/** [abbr]: ESPN's short heading for each stat name ("winPercent" → "PCT"). */
data class Table(val name: String, val rows: List<TableRow>, val abbr: Map<String, String> = emptyMap())

/** Golfers, fighters, players and drivers aren't teams; nor is there a game to follow a racing or cycling team in. */
private val NO_TEAMS = setOf(Sport.GOLF, Sport.TENNIS, Sport.MMA, Sport.NASCAR, Sport.INDYCAR, Sport.MOTORSPORT, Sport.BOXING, Sport.DARTS, Sport.WRESTLING, Sport.SNOOKER,
    Sport.CYCLING, Sport.BADMINTON, Sport.ATHLETICS, Sport.SKATING)
fun hasTeams(l: League) = l.sport !in NO_TEAMS

/** The sports that start with a kick-off; the others just start. */
fun kicksOff(s: Sport) = s == Sport.FOOTBALL || s == Sport.AMERICAN_FOOTBALL || s == Sport.RUGBY || s == Sport.RUGBY_LEAGUE

/** A cached or fresh answer; [stale] = the network failed and this is the last good copy from [updatedAt]. */
data class Fetched<T>(val value: T, val updatedAt: Long, val stale: Boolean)

// --- JSON helpers: anything of the wrong shape reads as null/empty. ---
private fun JsonElement?.o(key: String) = (this as? JsonObject)?.get(key)
private fun JsonElement?.s(key: String) = (o(key) as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.a(key: String) = (o(key) as? JsonArray).orEmpty()
private fun JsonElement?.first(key: String) = a(key).firstOrNull()

private fun time(iso: String?): Long? = iso?.let { runCatching { Instant.parse(it.replace(Regex("T(\\d\\d:\\d\\d)Z$"), "T$1:00Z")).toEpochMilli() }.getOrNull() }

private fun hex(s: String?) = s?.takeIf { it.length == 6 && it.toLongOrNull(16) != null }

private fun rgb(h: String) = h.toLong(16).let { Triple(it shr 16 and 255, it shr 8 and 255, it and 255) }
/** Near enough the same colour that the kits would clash (white vs off-white). */
fun clash(a: String?, b: String?): Boolean {
    if (a == null || b == null) return false
    val (r1, g1, b1) = rgb(a); val (r2, g2, b2) = rgb(b)
    return (r1 - r2) * (r1 - r2) + (g1 - g2) * (g1 - g2) + (b1 - b2) * (b1 - b2) < 60 * 60
}

/** Kit colours for the lineups: home in its home colour, away in its away colour, or its home colour if that would clash. */
fun kitColours(home: Side, away: Side): Pair<String?, String?> =
    home.color to (away.altColor?.takeIf { !clash(it, home.color) } ?: away.color)

private fun state(s: String?) = when (s) { "in" -> GameState.IN; "post" -> GameState.POST; else -> GameState.PRE }

private fun side(c: JsonElement): Side? {
    val t = c.o("team") ?: c.o("athlete") ?: c // cricket's header puts the team fields on the competitor; F1 standings have drivers
    val id = t.s("id") ?: c.s("id") ?: return null
    val name = t.s("displayName") ?: t.s("name") ?: return null
    return Side(id, name, t.s("shortDisplayName") ?: name, t.s("abbreviation") ?: name.take(3).uppercase(),
        t.s("logo") ?: t.first("logos").s("href") ?: c.s("logo") ?: t.o("flag").s("href"), c.s("score") ?: (c.o("score") as? JsonObject).s("displayValue"),
        hex(t.s("color")), hex(t.s("alternateColor")), c.s("form"))
}

/** One scoreboard response → its games; a game that doesn't parse is skipped. */
fun parseScoreboard(root: JsonElement, league: League): List<Game> {
    val l = root.first("leagues")
    val leagueName = l.s("name")?.takeIf { league.sport != Sport.RUGBY_LEAGUE } ?: league.name // ESPN calls the NRL "Rugby League"
    val leagueLogo = l.first("logos").s("href")
    return root.a("events").mapNotNull { e -> runCatching { game(e, e.first("competitions"), league, leagueName, leagueLogo) }.getOrNull() }
}

private fun game(e: JsonElement, comp: JsonElement?, league: League, leagueName: String, leagueLogo: String?): Game? {
    val cs = comp.a("competitors").ifEmpty { e.a("competitors") }
    val sides = cs.mapNotNull { c -> side(c)?.let { (c.s("homeAway") ?: "") to it } }
    if (sides.size != 2) return null
    val home = sides.find { it.first == "home" }?.second ?: sides[0].second
    val away = sides.find { it.second !== home }?.second ?: return null
    val st = e.o("status") ?: comp.o("status")
    val type = st.o("type")
    val stateStr = type.s("state") ?: (st as? JsonPrimitive)?.contentOrNull // cricket header: "status": "post"
    return Game(e.s("id") ?: return null, league, leagueName, leagueLogo, time(e.s("date") ?: comp.s("date")) ?: return null, state(stateStr),
        type.s("shortDetail") ?: e.s("summary") ?: "", home, away,
        comp.a("broadcasts").flatMap { b -> b.a("names").mapNotNull { (it as? JsonPrimitive)?.contentOrNull } })
}

private val SESSIONS = mapOf("FP1" to RaceSession.FP1, "FP2" to RaceSession.FP2, "FP3" to RaceSession.FP3, "SS" to RaceSession.SPRINT_QUALIFYING,
    "SR" to RaceSession.SPRINT, "Qual" to RaceSession.QUALIFYING, "Race" to RaceSession.RACE)
// The first word of a two-word place ("Las Vegas"): ESPN puts the sponsor first, so the name is cut back to the place.
private val PLACE_FIRST = setOf("saudi", "united", "mexico", "são", "sao", "las", "abu", "emilia")

/** "Qatar Airways Qatar Grand Prix" → "Qatar Grand Prix"; anything after ("… in Malaysia") stays. */
fun gpName(name: String): String {
    val m = Regex("(\\S+ )?(\\S+) Grand Prix").findAll(name).lastOrNull() ?: return name
    val first = m.groupValues[1].trim()
    val start = if (first.lowercase() in PLACE_FIRST) m.range.first else m.groups[2]!!.range.first
    return name.substring(start)
}

/** An F1 weekend's scoreboard → one game per session. */
fun parseRacing(root: JsonElement, league: League): List<Game> {
    val l = root.first("leagues")
    val leagueName = l.s("name") ?: league.name
    val leagueLogo = l.first("logos").s("href")
    return root.a("events").flatMap { e ->
        val gp = gpName(e.s("name").orEmpty())
        val addr = e.o("circuit").o("address")
        val place = (listOfNotNull(gp.removeSuffix(" Grand Prix").substringBefore(" Grand Prix"), addr.s("city"), addr.s("country"))).map(::normTeam).filter { it.length >= 3 }.toSet()
        val side = Side(e.s("id").orEmpty(), gp, gp, "F1", leagueLogo, null)
        e.a("competitions").mapNotNull { c ->
            runCatching {
                val session = SESSIONS[c.o("type").s("abbreviation")] ?: return@runCatching null
                val type = c.o("status").o("type")
                val order = c.a("competitors").sortedBy { it.s("order")?.toIntOrNull() ?: 99 }.mapNotNull { d ->
                    val a = d.o("athlete"); val name = a.s("displayName") ?: return@mapNotNull null
                    Driver(d.s("id").orEmpty(), name, a.s("shortName") ?: name, a.o("flag").s("href"))
                }
                Game(c.s("id") ?: return@runCatching null, league, leagueName, leagueLogo, time(c.s("date")) ?: return@runCatching null, state(type.s("state")),
                    type.s("shortDetail").orEmpty(), side, side, c.a("broadcasts").flatMap { b -> b.a("names").mapNotNull { (it as? JsonPrimitive)?.contentOrNull } },
                    Race(gp, session, place, order))
            }.getOrNull()
        }
    }
}

/** Jolpica's driver standings → each driver's current team (the last one listed). */
fun parseDriverTeams(root: JsonElement): List<DriverTeam> = root.o("MRData").o("StandingsTable").first("StandingsLists").a("DriverStandings").mapNotNull { x ->
    val d = x.o("Driver")
    DriverTeam("${d.s("givenName").orEmpty()} ${d.s("familyName") ?: return@mapNotNull null}".trim(), d.s("code").orEmpty(), d.s("permanentNumber"),
        x.a("Constructors").lastOrNull().s("name") ?: return@mapNotNull null, x.s("points").orEmpty())
}

private val TEAM_ALIASES = mapOf("rb" to "racing bulls", "visa cash app rb" to "racing bulls", "kick sauber" to "sauber")
/** "Haas F1 Team" (Jolpica) and "Haas" (ESPN) are the same team. */
fun sameTeam(a: String, b: String): Boolean {
    fun n(s: String) = normTeam(s).removeSuffix(" f1 team").removeSuffix(" team").let { TEAM_ALIASES[it] ?: it }
    return n(a) == n(b)
}

/** The ESPN driver [d] in Jolpica's list: same surname (accents aside), and the first name too when two share it. */
fun driverTeam(d: Driver, teams: List<DriverTeam>): DriverTeam? {
    val name = normTeam(d.name)
    return teams.filter { name.endsWith(normTeam(it.name).substringAfterLast(' ')) }.let { m -> m.singleOrNull() ?: m.find { normTeam(it.name) == name } }
}

private val F1_WORDS = listOf("formula 1", "formula one", "f1", "grand prix")
private val SESSION_WORDS = mapOf(
    RaceSession.FP1 to listOf("practice 1", "first practice", "fp1", "practice one"), RaceSession.FP2 to listOf("practice 2", "second practice", "fp2", "practice two"),
    RaceSession.FP3 to listOf("practice 3", "third practice", "fp3", "practice three"),
    RaceSession.SPRINT_QUALIFYING to listOf("sprint qualifying", "sprint shootout"), RaceSession.SPRINT to listOf("sprint"),
    RaceSession.QUALIFYING to listOf("qualifying"), RaceSession.RACE to listOf("race"))

/**
 * How well [text] names the session: null = not F1 at this place, or another session; 0 = this session; 1 = the weekend only
 * ("Formula 1: Qatar Grand Prix"). The longest session words win ("Sprint Qualifying" isn't the sprint); "race" only when no other.
 */
fun raceMatch(text: String, r: Race): Int? {
    val t = " ${normTeam(text)} "
    if (F1_WORDS.none { t.contains(" $it ") } || r.place.none { t.contains(" $it ") }) return null
    val found = SESSION_WORDS.mapValues { (_, ws) -> ws.filter { t.contains(" $it ") }.maxOfOrNull { it.length } ?: 0 }.filterValues { it > 0 }
    val named = found.filterKeys { it != RaceSession.RACE }.maxByOrNull { it.value }?.key ?: RaceSession.RACE.takeIf { it in found }
    return when (named) { null -> 1; r.session -> 0; else -> null }
}

private val DB_DONE = setOf("FT", "AET", "AP", "AOT", "PEN", "Match Finished", "Race Finished", "CANC", "Cancelled", "ABD", "PST", "Postponed")
private val DB_NOT_STARTED = setOf("", "NS", "Not Started", "TBD")

/**
 * TheSportsDB's day of one league (free key: up to three events, no live scores). Its images aren't cleared for use in apps, so
 * none is taken. Where it gives no status, the usual length says whether the event is on.
 */
/** "Kerry GAA Football" → "Kerry". */
private fun sdbName(n: String) = n.replace(Regex(" GAA( Football| Hurling)?$"), "")

/** TheSportsDB's teams of a league (search_all_teams), badges and all. */
/** [league]: its id; the shared key answers with another league's teams, which don't count. */
fun parseSportsDbTeams(root: JsonElement, league: String): List<Side> = root.a("teams").mapNotNull { t ->
    if (t.s("idLeague") != league && (2..7).none { t.s("idLeague$it") == league }) return@mapNotNull null
    val n = sdbName(t.s("strTeam") ?: return@mapNotNull null)
    Side(t.s("idTeam") ?: return@mapNotNull null, n, n, n.take(3).uppercase(), t.s("strBadge")?.takeIf { it.isNotEmpty() }, null)
}

/**
 * The app's own team lists (assets/sports_teams.txt, written by tools/update-sports-teams.py): TheSportsDB's shared key gives only
 * ten teams of a league, and ESPN none of college lacrosse out of season. "@league id", then "team id|name|badge" lines.
 */
fun parseTeamFile(text: String): Map<String, List<Side>> {
    val out = LinkedHashMap<String, MutableList<Side>>(); var at: MutableList<Side>? = null
    for (line in text.lineSequence()) if (line.startsWith("@")) at = out.getOrPut(line.drop(1).trim()) { ArrayList() } else if (!line.startsWith("#")) {
        val f = line.split('|'); if (f.size < 3) continue
        at?.add(Side(f[0], f[1], f[1], f[1].take(3).uppercase(), when { f[2].isEmpty() -> null; f[2].startsWith("http") -> f[2]; else -> SDB_BADGES + f[2] }, null))
    }
    return out
}
private const val SDB_BADGES = "https://r2.thesportsdb.com/images/media/team/badge/"

fun parseSportsDb(root: JsonElement, league: League, now: Long = System.currentTimeMillis()): List<Game> = root.a("events").mapNotNull { e ->
    runCatching {
        val id = "sdb" + (e.s("idEvent") ?: return@runCatching null)
        val name = e.s("strEvent") ?: return@runCatching null
        val start = time((e.s("strTimestamp") ?: (e.s("dateEvent") + "T00:00:00")).removeSuffix("Z").removeSuffix("+00:00") + "Z") ?: return@runCatching null
        // GAA scores come as goals without the points: none is better than a wrong one.
        fun side(n: String, key: String, score: String, badge: String) = sdbName(n).let { Side(e.s(key) ?: "sdb$it", it, it, it.take(3).uppercase(), e.s(badge)?.takeIf { b -> b.isNotEmpty() }, e.s(score).takeIf { league.sport != Sport.GAELIC }) }
        val home = e.s("strHomeTeam").orEmpty().ifEmpty { if (league.sport == Sport.BOXING) name.substringBefore(" vs ", "") else "" }
        val away = e.s("strAwayTeam").orEmpty().ifEmpty { if (league.sport == Sport.BOXING) name.substringAfter(" vs ", "") else "" }
        val pair = home.isNotEmpty() && away.isNotEmpty()
        val event = Side(id, name, name, league.name, null, null)
        val order = if (pair) emptyList() else e.s("strResult").orEmpty().lines().mapNotNull { l ->
            val f = l.split(Regex("\\t+/?")).map { it.trim() }
            if (f.size < 2 || f[0].toIntOrNull() == null || f[1].isEmpty()) null else Driver(f[1], f[1], f[1], null)
        }.distinctBy { it.id }
        val status = e.s("strStatus").orEmpty()
        val timed = e.s("strTime") != "00:00:00" && e.s("strTimestamp") != null
        val g = Game(id, league, league.name, null, start, GameState.PRE, if (status in DB_NOT_STARTED) "" else status,
            if (pair) side(home, "idHomeTeam", "intHomeScore", "strHomeTeamBadge") else event, if (pair) side(away, "idAwayTeam", "intAwayScore", "strAwayTeamBadge") else event, emptyList(),
            if (pair) null else Race(name, RaceSession.RACE, setOf(normTeam(name)), order, e.s("strVenue").orEmpty().ifEmpty { league.name }), timed = timed)
        g.copy(state = when {
            status in DB_DONE || (if (timed) now > usualEnd(g) else now > start + 86_400_000L) -> GameState.POST
            status !in DB_NOT_STARTED -> GameState.IN
            timed && now >= start -> GameState.IN
            else -> GameState.PRE
        })
    }.getOrNull()
}

// Words an event's name shares with any other: they don't tell which one a programme is.
private val DB_COMMON = setOf("race", "grand", "final", "finals", "prix", "eprix", "practice", "free", "qualifying", "sprint", "shootout", "round", "championship", "world", "players", "darts", "boxing", "motogp", "tour", "stage", "snooker", "cycling",
    "rally", "hours", "official", "feature", "mens", "womens", "metres", "relay", "skate", "short", "trophy")

/** How well [text] names a TheSportsDB event with no teams: null = not its sport; 0 = this event by name; 1 = the sport only. */
fun sdbMatch(text: String, g: Game): Int? {
    val t = " ${normTeam(text)} "
    if (g.league.sdbWords.orEmpty().none { t.contains(" $it ") }) return null
    return if (normTeam(g.home.name).split(' ').any { it.length >= 4 && it.toIntOrNull() == null && it !in DB_COMMON && t.contains(" $it ") }) 0 else 1
}

/** How well [text] names a NASCAR race: null = not NASCAR, or another of its series; 0 = at this track; 1 = no track named. */
fun nascarMatch(text: String, r: Race): Int? {
    val t = " ${normTeam(text)} "
    if (!t.contains(" nascar ")) return null
    fun series(x: String) = when { " truck" in x -> 2; " xfinity " in x || " reilly " in x -> 1; " cup " in x -> 0; else -> null }
    val mine = series(" ${normTeam(r.gp)} "); val named = series(t)
    if (mine != null && named != null && mine != named) return null
    val track = normTeam(r.gp.substringAfter(" at ", ""))
    return if (track.length >= 3 && t.contains(" $track ")) 0 else 1
}

private val INDY_PLACE = Regex("^(grand prix (of|at) )?(the )?")
/** How well [text] names an IndyCar race: null = not IndyCar; 0 = this race ("Indianapolis 500", "… Washington"); 1 = no place named. */
fun indyMatch(text: String, r: Race): Int? {
    val t = " ${normTeam(text)} "
    val place = normTeam(r.gp).replace(INDY_PLACE, "")
    val named = place.length >= 4 && t.contains(" $place ") || place.split(' ').any { it.length >= 5 && it.toIntOrNull() == null && t.contains(" $it ") }
    val own = place.endsWith(" 500") && t.contains(" $place ") // "Indianapolis 500" names itself
    return if (!own && !t.contains(" indycar ")) null else if (named) 0 else 1
}

/** A golf tour's (or NASCAR series') scoreboard → one "game" per tournament: its leaderboard as the race order. */
fun parseGolf(root: JsonElement, league: League): List<Game> {
    val l = root.first("leagues")
    val leagueName = l.s("name") ?: league.name
    val leagueLogo = l.first("logos").s("href")
    return root.a("events").mapNotNull { e ->
        runCatching {
            val c = e.first("competitions")
            val name = e.s("name") ?: return@runCatching null
            val type = (e.o("status") ?: c.o("status")).o("type")
            val order = c.a("competitors").sortedBy { it.s("order")?.toIntOrNull() ?: 999 }.mapNotNull { d ->
                val a = d.o("athlete"); val n = a.s("displayName") ?: return@mapNotNull null
                Driver(d.s("id").orEmpty(), n, a.s("shortName") ?: n, a.o("flag").s("href"), d.s("score"))
            }
            val side = Side(e.s("id") ?: return@runCatching null, name, name, league.sport.name, leagueLogo, null)
            val note = type.s("detail") ?: type.s("description")
            Game(side.id, league, leagueName, leagueLogo, time(e.s("date")) ?: return@runCatching null, state(type.s("state")), note.orEmpty(), side, side,
                c.a("broadcasts").flatMap { b -> b.a("names").mapNotNull { (it as? JsonPrimitive)?.contentOrNull } },
                Race(name, RaceSession.RACE, setOf(normTeam(name)), order, note))
        }.getOrNull()
    }
}

/** UFC's scoreboard → one game per fight on the card, the two fighters as the sides. */
fun parseFights(root: JsonElement, league: League): List<Game> {
    val l = root.first("leagues")
    val leagueName = l.s("name") ?: league.name
    val leagueLogo = l.first("logos").s("href")
    return root.a("events").flatMap { e ->
        val card = e.s("name") ?: leagueName
        e.a("competitions").mapNotNull { c -> runCatching { game(c, c, league, card, leagueLogo) }.getOrNull() }
    }
}

/** A tour's scoreboard, which comes as whole tournaments with both tours' matches → [day]'s singles of the tour's own. [Side.score]: sets won. */
fun parseTennis(root: JsonElement, league: League, day: LocalDate, zone: java.time.ZoneId): List<Game> {
    val draw = if (league.slug == "wta") "womens-singles" else "mens-singles"
    return root.a("events").flatMap { e -> e.a("groupings").filter { it.o("grouping").s("slug") == draw }.flatMap { it.a("competitions") }.mapNotNull { c ->
        runCatching {
            val start = time(c.s("date")) ?: return@runCatching null
            if (localDay(start, zone) != day) return@runCatching null
            val cs = c.a("competitors").sortedBy { it.s("homeAway") != "home" }
            val sides = cs.mapNotNull { p ->
                val a = p.o("athlete"); val n = a.s("displayName") ?: return@mapNotNull null // not drawn yet
                val short = a.s("shortName") ?: n
                Side(p.s("id") ?: return@mapNotNull null, n, short, n.substringAfterLast(' ').take(3).uppercase(), a.o("flag").s("href"),
                    p.a("linescores").count { it.s("winner") == "true" }.toString())
            }
            if (sides.size != 2) return@runCatching null
            fun sets(p: JsonElement) = p.a("linescores").mapNotNull { it.s("value")?.toDoubleOrNull()?.toInt() }
            val score = sets(cs[0]).zip(sets(cs[1])).joinToString(" ") { (x, y) -> "$x-$y" }
            val type = c.o("status").o("type")
            Game(c.s("id") ?: return@runCatching null, league, listOfNotNull(e.s("name"), league.name).joinToString(" · "), null, start, state(type.s("state")),
                score.ifEmpty { type.s("shortDetail").orEmpty() }, sides[0], sides[1], emptyList(), timed = c.s("timeValid") != "false")
        }.getOrNull()
    } }
}

/** Tennis: the players' match by name, else (1) any tennis: most programmes name only the tournament. */
fun tennisMatch(text: String, g: Game): Int? = gameMatch(text, g.home, g.away) ?: if (" ${normTeam(text)} ".contains(" tennis ")) 1 else null

private val GOLF_WORDS = listOf("golf", "pga", "lpga", "dp world tour")

/** Golf: null = not golf; 0 = names this tournament; 1 = golf, another or no tournament named. */
fun golfMatch(text: String, r: Race): Int? {
    val t = " ${normTeam(text)} "
    if (GOLF_WORDS.none { t.contains(" $it ") }) return null
    return if (r.place.any { t.contains(" $it ") }) 0 else 1
}

internal fun localDay(at: Long, zone: java.time.ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

/**
 * ESPN's day is the US Eastern one, so a game after midnight here is in its answer for the day before. True where [l]'s games
 * can be: not Europe's own leagues in Europe (that's most leagues, and a request each).
 */
internal fun startsTheDayBefore(l: League, offsetHours: Int) = l.sport !in setOf(Sport.CRICKET, Sport.F1, Sport.GOLF, Sport.NASCAR, Sport.INDYCAR, Sport.TENNIS) && !l.sdb &&
    (offsetHours >= 4 || l.region.late && !(l.sport == Sport.RUGBY && l.region == Region.INTERNATIONAL))

/**
 * TheSportsDB's days are UTC ones: an evening in America is on the next of them, an early morning in Asia on the one before.
 * That other day where [l]'s games here can be on it, else null (it's another request, and the shared key allows few).
 */
internal fun sdbOtherDay(l: League, day: LocalDate, offsetHours: Int): LocalDate? = when {
    offsetHours <= -3 -> day.plusDays(1).takeIf { l.region.late }
    offsetHours >= 4 || offsetHours > 0 && l.region.late -> day.minusDays(1)
    else -> null
}

/** [day]'s games here, from TheSportsDB's day of that name ([own]) and the [other] one beside it. An event with no time belongs to its own date. */
internal fun sdbLocalDay(own: List<Game>, more: List<Game>, day: LocalDate, other: LocalDate, zone: java.time.ZoneId): List<Game> =
    // West of London the night before's games are dropped here; east of it a game after midnight stays on both days, as ESPN's do.
    (own.filter { !it.timed || other < day || localDay(it.start, zone) == day } + more.filter { it.timed && localDay(it.start, zone) == day }).distinctBy { it.id }

/** How long the day before's answer keeps: while one of its games ([spill], those on the day shown) is on, or about to be, not at all. */
internal fun spillMaxAge(spill: List<Game>, now: Long): Long = when {
    spill.any { it.state != GameState.POST && it.start < now + 90_000 } -> 0L
    spill.any { it.state != GameState.POST } -> 30 * 60_000L
    else -> 6 * 3_600_000L
}

/** How long TheSportsDB's [games] of [day] keep (null = none saved): half an hour only where a score is still to come. */
internal fun sdbMaxAge(games: List<Game>?, day: LocalDate, today: LocalDate): Long = when {
    games == null -> 0L
    day < today.minusDays(1) -> Long.MAX_VALUE
    day > today || games.all { it.state == GameState.POST && it.detail in DB_DONE } -> 6 * 3_600_000L
    else -> 30 * 60_000L
}

/** False: the league's next event ([next], TheSportsDB's answer) is well after [day], or there is none. A race's practice comes before the event it names. */
internal fun sdbMayPlay(next: JsonElement, day: LocalDate): Boolean =
    next.a("events").any { e -> e.s("dateEvent")?.let { d -> runCatching { LocalDate.parse(d) <= day.plusDays(3) }.getOrDefault(true) } ?: true }

/** The free key gives at most [SDB_CAP] events a day, but a round whole: the rounds (number, season) a full day's events are in. */
internal fun sdbRounds(day: JsonElement): List<Pair<String, String>> = day.a("events").takeIf { it.size >= SDB_CAP }.orEmpty().mapNotNull { e ->
    val r = e.s("intRound")?.takeIf { it.isNotEmpty() && it != "0" }; val s = e.s("strSeason")?.takeIf { it.isNotEmpty() }
    if (r == null || s == null) null else r to s
}.distinct()

/** Every event in a round of its own (boxing: the season's cards in number order): the full day's others have the numbers either side. */
internal fun roundPerEvent(rounds: List<Pair<String, String>>) = rounds.size >= SDB_CAP

private const val SDB_CAP = 3
/** More cards than this either side of the three known ones: not looked for. */
private const val SDB_MORE_CARDS = 4

/** Cricket's header feed: every current series at once. */
fun parseCricket(root: JsonElement, league: League): List<Game> = root.first("sports").a("leagues").flatMap { l ->
    val name = l.s("name") ?: return@flatMap emptyList()
    l.a("events").mapNotNull { e -> runCatching { game(e, e, league, name, null) }.getOrNull()?.copy(series = l.s("id")) }
}

private val YOUTH = Regex("\\b(Under-?\\d+|U-?\\d\\d)", RegexOption.IGNORE_CASE)

/** One date of ESPN's cricket panel: every series, so youth, club and unclassed matches and undrawn teams are left out; internationals first. */
fun parseCricketPanel(root: JsonElement, league: League): List<Game> = root.a("scores").flatMap { s ->
    val l = s.first("leagues")
    val name = l.s("name") ?: return@flatMap emptyList()
    s.a("events").mapNotNull { e ->
        runCatching {
            val c = e.first("competitions")
            val cls = c.o("class")
            val teams = c.a("competitors").map { it.o("team").s("displayName").orEmpty() }
            if (YOUTH.containsMatchIn(name) || teams.any { YOUTH.containsMatchIn(it) || it == "TBA" || it == "TBC" || it.endsWith(" Club") } ||
                cls.s("generalClassCard").orEmpty().startsWith("Other")) return@runCatching null
            game(e, c, league, name, null)?.copy(series = l.s("id"))?.let { ((cls.s("internationalClassId")?.toIntOrNull() ?: 0) > 0) to it }
        }.getOrNull()
    }
}.sortedBy { !it.first }.map { it.second }

/** A match is on its first day and, as a Test lasts five, on [today] while it's being played (#68). */
internal fun cricketOn(g: Game, day: LocalDate, today: LocalDate, zone: java.time.ZoneId) =
    java.time.Instant.ofEpochMilli(g.start).atZone(zone).toLocalDate() == day || day == today && g.state == GameState.IN

/** ESPN marks a level game settled on penalties W or L ("1-1 L"); football counts it as a draw (#68). */
internal fun formResult(result: String, score: String): String =
    score.split('-').map { it.trim() }.let { if (it.size == 2 && it[0].isNotEmpty() && it[0] == it[1]) "D" else result }

fun parseSummary(root: JsonElement, league: League): Match {
    val header = root.o("header")
    val comp = header.first("competitions")
    val hl = header.o("league")
    val game = runCatching { game(header ?: JsonObject(emptyMap()), comp, league, hl.s("name") ?: league.name, hl.first("logos").s("href")) }.getOrNull()
    val sides = comp.a("competitors").mapNotNull { side(it) }
    val forms = root.a("lastFiveGames").associate { f ->
        f.o("team").s("id") to f.a("events").mapNotNull { e ->
            FormGame(formResult(e.s("gameResult") ?: return@mapNotNull null, e.s("score").orEmpty()), e.s("score").orEmpty(), e.o("opponent").s("displayName").orEmpty(),
                e.s("atVs").orEmpty(), e.s("leagueAbbreviation").orEmpty(), time(e.s("gameDate")) ?: 0)
        }
    }
    val rosters = root.a("rosters").associateBy { it.o("team").s("id") }
    val teams = sides.map { side ->
        val r = rosters[side.id]
        val players = r.a("roster").mapNotNull { p ->
            Player(p.s("jersey").orEmpty(), p.o("athlete").s("shortName") ?: p.o("athlete").s("displayName") ?: return@mapNotNull null,
                p.o("position").s("abbreviation").orEmpty(), p.s("starter") == "true", p.s("formationPlace")?.toIntOrNull() ?: 0,
                p.s("subbedIn") == "true", p.s("subbedOut") == "true")
        }
        TeamSheet(side, r.s("formation")?.takeIf { it.isNotBlank() }, players.filter { it.starter }, players.filter { !it.starter }, forms[side.id].orEmpty())
    }
    val box = root.o("boxscore").a("teams")
    val byTeam = box.associate { it.o("team").s("id") to it.a("statistics").associate { s -> (s.s("label") ?: "") to (s.s("displayValue") ?: "") } }
    val home = byTeam[sides.getOrNull(0)?.id].orEmpty(); val away = byTeam[sides.getOrNull(1)?.id].orEmpty()
    val stats = home.keys.filter { it.isNotEmpty() && it in away }.map { StatLine(it, home.getValue(it), away.getValue(it)) }
    val venue = root.o("gameInfo").o("venue").s("fullName")
    return Match(game, teams, stats, venue, parseKeyEvents(root))
}

fun parseStandings(root: JsonElement): List<Table> = root.a("children").ifEmpty { listOf(root) }.mapNotNull { child ->
    val entries = child.o("standings").a("entries")
    if (entries.isEmpty()) return@mapNotNull null
    val abbr = HashMap<String, String>()
    val rows = entries.mapNotNull { e ->
        val team = side(e) ?: return@mapNotNull null
        e.a("stats").forEach { st -> val n = st.s("name") ?: return@forEach; st.s("abbreviation")?.let { abbr.putIfAbsent(n, it) } }
        val st = e.a("stats").associate { (it.s("name") ?: "") to (it.s("displayValue") ?: "") }
        // NBA/NFL have no rank: their playoff seed orders the conference.
        TableRow((st["rank"] ?: st["playoffSeed"])?.toIntOrNull() ?: 0, team, st, hex(e.o("note").s("color")?.trimStart('#')))
    }.sortedBy { if (it.rank == 0) Int.MAX_VALUE else it.rank }
    Table(child.s("name") ?: root.s("name").orEmpty(), rows, abbr)
}

/** A racing series' table: F1's constructors have plain "points" where its drivers have "championshipPts". */
fun parseRacingTable(root: JsonElement): List<Table> = parseStandings(root).map { t ->
    t.copy(rows = t.rows.map { r -> if ("championshipPts" in r.stats) r else r.copy(stats = r.stats + ("championshipPts" to r.stats["points"].orEmpty())) }, abbr = t.abbr + ("championshipPts" to "PTS"))
}

/** A tennis tour's rankings as a table: its singles players. */
fun parseRankings(root: JsonElement): List<Table> = root.a("rankings").take(1).mapNotNull { list ->
    val rows = list.a("ranks").mapNotNull { r ->
        val a = r.o("athlete"); val name = a.s("displayName") ?: return@mapNotNull null
        TableRow(r.s("current")?.toIntOrNull() ?: 0, Side(a.s("id") ?: return@mapNotNull null, name, a.s("shortname") ?: name, name.take(3).uppercase(), a.s("flag") ?: a.o("flag").s("href"), null),
            mapOf("points" to (r.s("points")?.toDoubleOrNull()?.toInt()?.toString() ?: "")), null)
    }
    if (rows.isEmpty()) null else Table(list.s("name").orEmpty(), rows, mapOf("points" to "PTS"))
}

/** A team's schedule: a football club's games name their own competition, another sport's are all [league]'s. */
fun parseSchedule(root: JsonElement, league: League): List<Game> = root.a("events").mapNotNull { e ->
    runCatching {
        val own = e.o("league")
        val slug = own.s("slug")
        val l = if (slug == null || slug == league.slug) league else leagueById("${league.sport.key}/$slug") ?: League(league.sport, slug, own.s("name") ?: slug, table = false)
        game(e, e.first("competitions"), l, own.s("name") ?: l.name, own.first("logos").s("href"))?.copy(timed = e.s("timeValid") != "false")
    }.getOrNull()
}

/** The leagues whose month ESPN gives in one answer: not cricket (a day at a time), tennis (whole tournaments) or TheSportsDB's. */
fun hasMonth(l: League) = !l.sdb && l.sport != Sport.CRICKET && l.sport != Sport.TENNIS

fun parseTeams(root: JsonElement): List<Side> = root.first("sports").first("leagues").a("teams").mapNotNull { side(it.o("team") ?: return@mapNotNull null) }

/**
 * When a finished game most likely ended: kick-off plus the sport's usual length with breaks.
 * shortcut: ESPN's feeds give no end time; a long game (extra time, a rain delay) loses Where to watch early — record when POST is first seen if that matters.
 */
fun usualEnd(g: Game): Long = g.start + 60_000L * when (g.race?.session.takeIf { g.league.sport != Sport.DARTS }) {
    RaceSession.RACE -> 120; RaceSession.SPRINT -> 45; null -> when (g.league.sport) {
        Sport.FOOTBALL -> 115; Sport.RUGBY -> 100; Sport.AMERICAN_FOOTBALL -> 195; Sport.BASKETBALL, Sport.HOCKEY -> 150
        Sport.CRICKET -> 480; Sport.F1 -> 120; Sport.GOLF -> 600; Sport.BASEBALL -> 190; Sport.RUGBY_LEAGUE -> 105; Sport.AUSSIE_RULES, Sport.TENNIS -> 150; Sport.MMA -> 30; Sport.NASCAR -> 240
        Sport.MOTORSPORT -> 120; Sport.BOXING -> 240; Sport.DARTS -> 240; Sport.HANDBALL, Sport.GAELIC -> 100; Sport.WRESTLING -> 180; Sport.LACROSSE -> 150
        Sport.INDYCAR -> 180; Sport.VOLLEYBALL -> 120; Sport.SNOOKER -> 240; Sport.CYCLING -> 300
        Sport.NETBALL -> 100; Sport.BADMINTON -> 480; Sport.ATHLETICS -> 180; Sport.SKATING -> 180; Sport.CURLING -> 180; Sport.WATER_POLO -> 90; Sport.FIELD_HOCKEY -> 100; Sport.ESPORTS -> 240
    }
    else -> 60 // practice and qualifying
}

// --- Order and matching (pure, unit-tested). ---

/** Favourites panel: games of a favourite team first, then the followed leagues'; live before upcoming before finished, then by kick-off. */
/** [teamResults] false: a favourite team's finished game is not a favourite (only its followed league can keep it up top). */
fun favouritesFirst(games: List<Game>, teams: Set<String>, leagues: Set<String>, teamResults: Boolean = true): Pair<List<Game>, List<Game>> {
    val teamKeys = teams.map(::favouriteTeamKey).toSet()
    val fav = games.filter { g -> (teamKeys.any(g::has) && (teamResults || g.state != GameState.POST)) || g.league.id in leagues }
        .sortedWith(compareBy<Game>({ g -> if (teamKeys.any(g::has)) 0 else 1 }, { when (it.state) { GameState.IN -> 0; GameState.PRE -> 1; GameState.POST -> 2 } }, { it.start }))
    val ids = fav.map { it.id }.toSet()
    return fav to games.filter { it.id !in ids }.sortedBy { it.start }
}

private val depthOf = listOf("G" to 0, "CD" to 1, "CB" to 1, "LB" to 1, "RB" to 1, "SW" to 1, "D" to 1, "LWB" to 2, "RWB" to 2, "DM" to 2,
    "CM" to 3, "LM" to 3, "RM" to 3, "M" to 3, "AM" to 4, "LW" to 4, "RW" to 4, "CF" to 5, "F" to 5, "ST" to 5)

/**
 * Before kick-off ESPN gives only "D"/"M"/"F", so side and depth come from the formation place, which follows the usual
 * numbering (checked against full positions after a game): 2 right-back, 3 left-back, 5/6 right/left centre-back,
 * 4/8 the deeper midfielders (left/right), 7/11 right/left wide, 9/10 the front.
 */
private val PLACE_SIDE = mapOf(2 to 2, 3 to -2, 4 to -1, 5 to 1, 6 to -1, 7 to 2, 8 to 1, 9 to 0, 10 to 0, 11 to -2)
private fun generic(pos: String) = pos == "D" || pos == "M" || pos == "F"

private fun depth(p: Player): Int {
    val d = depthOf.firstOrNull { p.position.substringBefore('-') == it.first }?.second ?: 3
    // A generic midfielder at 7, 10 or 11 is the attacking line in a 4-2-3-1 (one midfield line either way in 4-3-3 / 4-4-2).
    return if (p.position == "M" && p.place in setOf(7, 10, 11)) 4 else d
}

/** Wide (LB, LM, RW...) ±2, inside (CD-L, AM-R...) ±1, centre 0: left of the team to its right. */
private fun lateral(p: Player): Int {
    val pos = p.position
    return when {
        generic(pos) -> PLACE_SIDE[p.place] ?: 0
        pos.endsWith("-L") -> -1
        pos.endsWith("-R") -> 1
        pos.startsWith("L") && pos.length > 1 -> -2
        pos.startsWith("R") && pos.length > 1 -> 2
        else -> 0
    }
}

/**
 * Starters in formation lines, keeper first, each line ordered from the team's left to its right.
 * Lines come from sorting starters by position depth and cutting them by the formation's line sizes ("4-2-3-1").
 */
fun lineup(formation: String?, starters: List<Player>): List<List<Player>> {
    if (starters.isEmpty()) return emptyList()
    val sorted = starters.sortedWith(compareBy({ depth(it) }, { it.place }))
    val sizes = formation?.split('-')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
    val keeper = sorted.take(1)
    val rest = sorted.drop(1)
    val lines = if (sizes.sum() == rest.size) {
        var at = 0
        sizes.map { n -> rest.subList(at, at + n).also { at += n } }
    } else rest.groupBy { depth(it) }.toSortedMap().values.toList() // formation missing or odd: one line per depth
    return listOf(keeper) + lines.map { line -> line.sortedWith(compareBy({ lateral(it) }, { it.place })) }
}

private val ALIASES = mapOf(
    "manchester united" to listOf("man utd", "man united"), "manchester city" to listOf("man city"),
    "tottenham hotspur" to listOf("spurs", "tottenham"), "wolverhampton wanderers" to listOf("wolves"),
    "brighton & hove albion" to listOf("brighton"), "nottingham forest" to listOf("nott'm forest", "forest"),
    "paris saint-germain" to listOf("psg", "paris sg"), "internazionale" to listOf("inter milan", "inter"),
    "afc bournemouth" to listOf("bournemouth"), "west ham united" to listOf("west ham"), "newcastle united" to listOf("newcastle"),
    "sheffield united" to listOf("sheff utd"), "sheffield wednesday" to listOf("sheff wed"), "queens park rangers" to listOf("qpr"),
    "west bromwich albion" to listOf("west brom"), "bayern munich" to listOf("bayern"), "borussia dortmund" to listOf("dortmund"),
)

/** Lower case, no accents, no "&"/"FC"/"AFC" and no punctuation: how team names are compared with programme titles. */
fun normTeam(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    .replace("&", " and ").replace(Regex("[^a-z0-9' ]"), " ").split(' ').filter { it.isNotEmpty() && it != "fc" && it != "afc" && it != "cf" }.joinToString(" ")

/** The names a team may go by in a programme title, normalised. */
fun teamNames(side: Side): Set<String> = (listOf(side.name, side.short) + ALIASES[side.name.lowercase()].orEmpty()).map(::normTeam)
    .let { n -> n + n.mapNotNull { it.substringAfterLast(' ', "").takeIf { w -> w.length >= 4 && w !in GENERIC_TEAM_WORDS } } } // "CSU Craiova" → "craiova"
    .filter { it.length >= 3 }.toSet()

/** Last words many clubs share: on their own they'd name the wrong team ("Leeds United" isn't any "... United"). */
private val GENERIC_TEAM_WORDS = setOf("united", "city", "town", "county", "albion", "rovers", "wanderers", "athletic", "rangers",
    "hotspur", "wednesday", "forest", "sporting", "club", "milan", "real", "athletico", "atletico", "olympique", "dynamo", "dinamo")

/** A programme title names both teams (whole words). */
fun titleNamesGame(title: String, home: Side, away: Side): Boolean = gameMatch(title, home, away) != null

// After normTeam ("-", "@", ":" are spaces by then): what may stand between two team names in a fixture.
private val VERSUS = setOf("", "v", "vs", "versus", "x", "at", "gegen", "contra", "contre")

/**
 * How well [text] names the game: null = not both teams; 0 = as a fixture ("Arsenal v Dortmund", either order) and the
 * only fixture named; 1 = both teams loosely, or among several fixtures (a goals show listing the night's games).
 */
fun gameMatch(text: String, home: Side, away: Side): Int? {
    val t = " ${normTeam(text)} "
    val h = teamNames(home).filter { t.contains(" $it ") }
    val a = teamNames(away).filter { t.contains(" $it ") }
    if (h.isEmpty() && a.isEmpty()) return null
    if (h.isEmpty() || a.isEmpty()) {
        // One side named, the other only by its shared last word ("City's defence … at home to Bradford", user 15 Dec):
        // loose, and only the word on its own, not ending another club's name ("Newcastle United", "Bradford City").
        val other = if (h.isEmpty()) home else away
        val word = other.name.substringAfterLast(' ', "").takeIf { it.lowercase() in GENERIC_TEAM_WORDS } ?: return null
        val alone = Regex("\\b${Regex.escape(word)}(?:'s|’s)?\\b").findAll(text).any { m ->
            val before = text.substring(0, m.range.first).trimEnd()
            before.isEmpty() || before.last() in ".!?:;,|-" || before.takeLastWhile { it.isLetter() }.firstOrNull()?.isLowerCase() == true
        }
        return if (alone) 1 else null
    }
    // Up to two words between "v" and [y]: [y] may be the club's last word only ("Brighton vs Universitatea Craiova").
    fun pair(x: String, y: String) = Regex(" ${Regex.escape(x)} (\\S* )?((\\S+ ){0,2})${Regex.escape(y)} ").findAll(t)
        .any { m -> m.groupValues[1].trim().let { it in VERSUS && (it.isNotEmpty() || m.groupValues[2].isEmpty()) } }
    val fixture = h.any { x -> a.any { y -> pair(x, y) || pair(y, x) } }
    val fixtures = Regex(" (v|vs|versus) ").findAll(t).count()
    return if (fixture && fixtures <= 1) 0 else 1
}

// --- Network + cache. ---

private val DAY = DateTimeFormatter.BASIC_ISO_DATE
private const val ESPN_API = "https://site.api.espn.com"
private const val ESPN_WEB = "https://site.web.api.espn.com"
private const val SDB = "https://www.thesportsdb.com/api/v1/json/123"
private val USER_AGENT = "Ghost Cable TV/${org.imdtv.iptvtv.BuildConfig.VERSION_NAME} (Android)"

/**
 * TheSportsDB's free key: 30 requests a minute by its docs, the 12th refused on 1 Dec 2026, then everything for two minutes. All sports asks for 17 leagues a
 * day, so flicking through the days reached it. [until]: nothing is asked before then.
 */
internal class RequestLimit(private val max: Int = 8, private val windowMs: Long = 60_000) {
    private val asked = ArrayDeque<Long>()
    @Volatile var until = 0L
        private set

    @Synchronized fun take(now: Long): Boolean {
        while (asked.isNotEmpty() && asked.first() <= now - windowMs) asked.removeFirst()
        if (now < until) return false
        if (asked.size >= max) { until = asked.first() + windowMs + 1; return false }
        asked.addLast(now)
        return true
    }

    @Synchronized fun refused(now: Long, seconds: Long) { until = maxOf(until, now + seconds * 1000) }
}

/** Whether TheSportsDB takes [key] as a paid one: its v2 answers only those. */
suspend fun checkSportsDbKey(http: OkHttpClient, key: String): org.imdtv.iptvtv.data.addons.TmdbStatus = withContext(Dispatchers.IO) {
    runCatching {
        http.newCall(Request.Builder().url("https://www.thesportsdb.com/api/v2/json/lookup/league/4328").header("User-Agent", USER_AGENT).header("X-API-KEY", key).build()).execute().use { r ->
            when { r.isSuccessful -> org.imdtv.iptvtv.data.addons.TmdbStatus.OK; r.code == 429 -> org.imdtv.iptvtv.data.addons.TmdbStatus.BUSY
                r.code in KEY_REFUSED -> org.imdtv.iptvtv.data.addons.TmdbStatus.REFUSED; else -> org.imdtv.iptvtv.data.addons.TmdbStatus.OFFLINE }
        }
    }.getOrDefault(org.imdtv.iptvtv.data.addons.TmdbStatus.OFFLINE)
}
/** TheSportsDB's answers to a key it doesn't know (400, 23 Dec 2026), or that has run out. */
private val KEY_REFUSED = setOf(400, 401, 403)

/** [sportsDbKey]: the user's own paid TheSportsDB key, null = the shared free one. */
class EspnClient(private val http: OkHttpClient, private val json: Json, private val cacheDir: File,
                 /** [parseTeamFile]'s text; the favourite teams' keys. */
                 private val teamFile: () -> String = { "" }, private val favourites: () -> Set<String> = { emptySet() },
                 private val sportsDbKey: () -> String? = { null }) {
    private val ownTeams by lazy { runCatching { parseTeamFile(teamFile()) }.getOrDefault(emptyMap()) }
    /** All sports asks for over 50 leagues at once: too many answers to hold and parse together on a small box. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val few = Dispatchers.IO.limitedParallelism(6)
    /** Games after midnight, by the day before's URL: when read, and those on the day shown. Kept so a busy day's answer isn't read again every minute. */
    private val spills = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Game>>>()
    private val sharedLimit = RequestLimit()
    /** A paid key's limit is 100 a minute, for all its devices together. */
    private val ownLimit = RequestLimit(max = 60)
    /** A key TheSportsDB refused isn't tried again until it's changed or the app restarts: the shared one stands in. */
    @Volatile private var refusedKey: String? = null
    private fun ownKey() = sportsDbKey()?.takeIf { it != refusedKey }
    /** True: days come whole and quickly. */
    val ownSportsDb get() = ownKey() != null
    private val sdbLimit get() = if (ownSportsDb) ownLimit else sharedLimit
    /** ESPN states no limit; only its own "slow down" (429, or 403 as a block looks) pauses it. */
    private val espnLimit = RequestLimit(max = Int.MAX_VALUE)
    /** When the leagues left out by TheSportsDB's limit can be asked for; in the past = none were. */
    val limitedUntil: Long get() = sdbLimit.until
    private val site = "$ESPN_WEB/apis/site/v2/sports"

    /** The URL's body, cached per URL; on failure the last good copy (stale), else the error. */
    /** [cacheOnly]: the last saved answer (stale), no network; throws when there is none. */
    /** [maxAgeMs]: a saved answer younger than this is used as it is, without asking ESPN again (#58: fewer requests, faster pages). */
    private suspend fun get(url: String, cacheOnly: Boolean = false, maxAgeMs: Long = 0): Fetched<JsonElement> = withContext(few) {
        val sdb = url.startsWith(SDB)
        val key = if (sdb) ownKey() else null
        fun saved(id: String) = File(cacheDir, "%08x".format(id.hashCode()) + ".json")
        // An answer to a paid key is another, fuller one: saved apart. The key itself is never written there.
        val file = if (key == null) saved(url) else saved("$url#own").let { own -> if (cacheOnly && !own.exists()) saved(url) else own }
        try {
            if (cacheOnly) throw java.io.IOException("cache only")
            val saved = file.lastModified()
            if (saved > 0 && System.currentTimeMillis() - saved < maxAgeMs) return@withContext Fetched(json.parseToJsonElement(file.readText()), saved, false)
            val limit = if (sdb) sdbLimit else espnLimit.takeIf { ".espn.com/" in url }
            if (limit?.take(System.currentTimeMillis()) == false) throw java.io.IOException("request limit")
            // #58: say who is asking, honestly, rather than pass as a browser.
            fun ask(u: String) = http.newCall(Request.Builder().url(u).header("User-Agent", USER_AGENT).build()).execute()
            // 3 Dec 2026: ESPN's site.api host refuses VPN addresses (403); site.web.api serves the same answers. Either host refusing tries the other.
            val other = when { url.startsWith(ESPN_WEB) -> ESPN_API + url.removePrefix(ESPN_WEB); url.startsWith(ESPN_API) -> ESPN_WEB + url.removePrefix(ESPN_API); else -> null }
            val from = if (key == null) url else "https://www.thesportsdb.com/api/v1/json/$key" + url.removePrefix(SDB)
            val first = ask(from)
            if (key != null && first.code in KEY_REFUSED) { first.close(); refusedKey = key; return@withContext get(url, false, maxAgeMs) }
            val body = first.let { r -> if (r.code == 403 && other != null) { r.close(); ask(other) } else r }.use { r ->
                if (r.code == 429 || r.code == 403 && !sdb) limit?.refused(System.currentTimeMillis(), r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 600) ?: 120)
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                r.body!!.string()
            }
            val parsed = json.parseToJsonElement(body)
            cacheDir.mkdirs(); file.writeText(body)
            Fetched(parsed, System.currentTimeMillis(), false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (!file.exists()) throw e
            Fetched(json.parseToJsonElement(file.readText()), file.lastModified(), true)
        }
    }

    /** One day's games of [leagues], fetched in parallel; a league that fails (and has no cache) is left out. Null = all failed. */
    /** [cacheOnly]: the last saved answers only, to show at once while the network answers. */
    /** [quiet]: leagues with nothing on now, asked again only once their saved answer is 10 min old. */
    suspend fun day(leagues: List<League>, day: LocalDate, cacheOnly: Boolean = false, quiet: Set<League> = emptySet()): Fetched<List<Game>>? = withContext(Dispatchers.Default) {
        // Results from before yesterday don't change (the standings' form reads up to four weeks of days); ESPN's day is US time.
        // Golf: a tournament runs for days, and its match page asks for its first day.
        val past = if (day < LocalDate.now().minusDays(1)) Long.MAX_VALUE else 0L
        // Tennis: a Grand Slam comes whole, 1.7 MB.
        fun maxAge(l: League) = if (l in quiet) 10 * 60_000L else if (l.sport == Sport.GOLF) 0L else if (l.sport == Sport.TENNIS) maxOf(past, 2 * 60_000L) else past
        val zone = java.time.ZoneId.systemDefault()
        val offset = zone.rules.getOffset(Instant.now()).totalSeconds / 3600
        fun board(l: League, d: LocalDate) = "$site/${l.sport.path}/${l.slug}/scoreboard?dates=${DAY.format(d)}${l.query}"
        val parts = leagues.map { l ->
            async {
                runCatching {
                    // Days ahead: the panel of every series (its days are each ground's own, so the ones either side too).
                    if (l.sport == Sport.CRICKET && day > LocalDate.now()) (-1L..1L).mapNotNull { d ->
                        runCatching { get("https://site.web.api.espn.com/apis/site/v2/sports/cricket/scorepanel?dates=${DAY.format(day.plusDays(d))}", cacheOnly, 30 * 60_000L) }.getOrNull()
                    }.let { fs -> Fetched(fs.flatMap { parseCricketPanel(it.value, l) }.filter { localDay(it.start, zone) == day }.distinctBy { it.id }, fs.minOf { it.updatedAt }, fs.any { it.stale }) }
                    else if (l.sport == Sport.CRICKET) get("$ESPN_WEB/apis/personalized/v2/scoreboard/header?sport=cricket&region=gb", cacheOnly, maxAge(l)).let { f ->
                        Fetched(parseCricket(f.value, l).filter { cricketOn(it, day, LocalDate.now(), java.time.ZoneId.systemDefault()) }, f.updatedAt, f.stale)
                    } else if (l.sport == Sport.F1) get("$site/${l.sport.path}/${l.slug}/scoreboard?dates=${DAY.format(day)}", cacheOnly, maxAge(l)).let { f ->
                        // The weekend comes whole: keep the sessions on this (local) day.
                        Fetched(parseRacing(f.value, l).filter { java.time.Instant.ofEpochMilli(it.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == day }, f.updatedAt, f.stale)
                    } else if (l.sdb) sdbDay(l, day, cacheOnly, zone)
                    else get(board(l, day), cacheOnly, maxAge(l)).let {
                        fun games(root: JsonElement) = when (l.sport) { Sport.GOLF, Sport.NASCAR, Sport.INDYCAR -> parseGolf(root, l); Sport.MMA -> parseFights(root, l)
                            Sport.TENNIS -> parseTennis(root, l, day, zone); else -> parseScoreboard(root, l) }
                        // After midnight here: in ESPN's answer for the day before. A game is on both days (the one before says "Wed 00:30").
                        fun spill(root: JsonElement) = games(root).filter { g -> localDay(g.start, zone) == day }
                        val before = if (day < LocalDate.now() || !startsTheDayBefore(l, offset)) emptyList() else runCatching {
                            val url = board(l, day.minusDays(1))
                            val now = System.currentTimeMillis()
                            val kept = spills["$day $url"]?.takeIf { (read, list) -> now - read < spillMaxAge(list, now) }?.second
                            kept ?: run {
                                val saved = runCatching { get(url, cacheOnly = true) }.getOrNull()?.let { s -> Fetched(spill(s.value), s.updatedAt, s.stale) }
                                if (saved != null && (cacheOnly || now - saved.updatedAt < spillMaxAge(saved.value, now))) saved.also { s -> spills["$day $url"] = s.updatedAt to s.value }.value
                                else if (cacheOnly) emptyList()
                                else get(url).let { f2 -> spill(f2.value).also { s -> spills["$day $url"] = f2.updatedAt to s } }
                            }
                        }.getOrDefault(emptyList())
                        Fetched((games(it.value) + before).distinctBy { g -> g.id }, it.updatedAt, it.stale)
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        if (parts.isEmpty()) null else Fetched(parts.flatMap { it.value }, parts.minOf { it.updatedAt }, parts.any { it.stale })
    }

    /** TheSportsDB's day of [l] in as few requests as it can: its free key allows few a minute. */
    private suspend fun sdbDay(l: League, day: LocalDate, cacheOnly: Boolean, zone: java.time.ZoneId): Fetched<List<Game>> {
        val own = sdbUtcDay(l, day, cacheOnly)
        val next = sdbOtherDay(l, day, zone.rules.getOffset(Instant.now()).totalSeconds / 3600) ?: return own
        // Past the shared key's limit it's left out; the limit's end asks again.
        val more = runCatching { sdbUtcDay(l, next, cacheOnly) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        return Fetched(sdbLocalDay(own.value, more?.value.orEmpty(), day, next, zone), own.updatedAt, own.stale)
    }

    /** One of TheSportsDB's days, which are UTC ones. */
    private suspend fun sdbUtcDay(l: League, day: LocalDate, cacheOnly: Boolean): Fetched<List<Game>> {
        val url = "$SDB/eventsday.php?d=$day&l=${l.slug}"
        val today = LocalDate.now(java.time.ZoneOffset.UTC)
        val saved = runCatching { get(url, cacheOnly = true) }.getOrNull()?.let { parseSportsDb(it.value, l) }
        // One answer says which of the days ahead have nothing.
        if (!cacheOnly && day > today && saved.isNullOrEmpty()) runCatching { get("$SDB/eventsnextleague.php?id=${l.slug}", maxAgeMs = 12 * 3_600_000L) }.getOrNull()
            ?.let { if (!it.stale && !sdbMayPlay(it.value, day)) return Fetched(emptyList(), it.updatedAt, false) }
        val own = ownSportsDb
        val age = sdbMaxAge(saved, day, today).let { if (own && it == 30 * 60_000L) 5 * 60_000L else it }
        val f = get(url, cacheOnly, age)
        // A paid key's day is whole already.
        if (own && ownSportsDb) return Fetched(parseSportsDb(f.value, l).distinctBy { it.id }, f.updatedAt, f.stale)
        suspend fun round(r: Any, s: String) = runCatching { get("$SDB/eventsround.php?id=${l.slug}&r=$r&s=$s", cacheOnly, age) }.getOrNull()
            ?.value.a("events").filter { it.s("dateEvent") == day.toString() }
        val full = sdbRounds(f.value)
        val rounds = if (!roundPerEvent(full)) full.flatMap { (r, s) -> round(r, s) } else {
            val known = full.mapNotNull { it.first.toIntOrNull() }
            // The numbers between, then outwards until one is another day's.
            fun numbers(from: Int, step: Int) = generateSequence(from + step) { it + step }.take(SDB_MORE_CARDS)
            val found = ((known.min()..known.max()) - known.toSet()).take(SDB_MORE_CARDS).flatMap { round(it, full[0].second) }.toMutableList()
            for (way in listOf(numbers(known.max(), 1), numbers(known.min(), -1))) for (n in way) {
                val cards = if (n > 0) round(n, full[0].second) else emptyList()
                if (cards.isEmpty()) break
                found += cards
            }
            found
        }
        // A full day whose events have no rounds (the OHL's) can't be had whole: at least a favourite team's own game is.
        val mine = if (f.value.a("events").size < SDB_CAP || full.isNotEmpty()) emptyList() else {
            val favs = favourites()
            ownTeams[l.id].orEmpty().filter { teamKey(l, it.id) in favs }.take(3).flatMap { sdbTeamGames(l, it.id, cacheOnly) }.filter { localDay(it.start, java.time.ZoneOffset.UTC) == day && it.league == l }
        }
        return Fetched((parseSportsDb(JsonObject(mapOf("events" to JsonArray(f.value.a("events") + rounds))), l) + mine).distinctBy { it.id }, f.updatedAt, f.stale)
    }

    /** A team's next and last games: one of each with the shared key, five with a paid one, in any of its competitions. */
    private suspend fun sdbTeamGames(l: League, team: String, cacheOnly: Boolean = false): List<Game> = listOf("eventslast" to "results", "eventsnext" to "events").flatMap { (page, list) ->
        val events = runCatching { get("$SDB/$page.php?id=$team", cacheOnly, 30 * 60_000L) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.value.a(list)
        events.groupBy { it.s("idLeague") }.flatMap { (id, es) ->
            val known = LEAGUES.find { it.sdb && it.sport == l.sport && it.slug == id }
            parseSportsDb(JsonObject(mapOf("events" to JsonArray(es))), known ?: l).map { g -> if (known != null) g else g.copy(leagueName = es[0].s("strLeague") ?: l.name) }
        }
    }.distinctBy { it.id }.sortedBy { it.start }

    /** Months and seasons are big answers (an NBA month is 4 MB): two at a time. */
    private val big = kotlinx.coroutines.sync.Semaphore(2)

    /** All of [l]'s games in [month] (the calendar). Null = no answer. */
    suspend fun month(l: League, month: java.time.YearMonth): List<Game>? = if (!hasMonth(l)) null else big.withPermit { withContext(Dispatchers.Default) {
        val now = java.time.YearMonth.now()
        val age = when { month < now.minusMonths(1) -> Long.MAX_VALUE; month > now -> 6 * 3_600_000L; else -> 10 * 60_000L }
        val f = runCatching { get("$site/${l.sport.path}/${l.slug}/scoreboard?dates=${month.toString().replace("-", "")}&limit=1000", maxAgeMs = age) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        f?.value?.let { root -> when (l.sport) { Sport.F1 -> parseRacing(root, l); Sport.GOLF, Sport.NASCAR, Sport.INDYCAR -> parseGolf(root, l); Sport.MMA -> parseFights(root, l); else -> parseScoreboard(root, l) } }
    } }

    /** A team's games, results and fixtures, soonest first: a football club's in every competition. Null = no answer. */
    suspend fun teamGames(l: League, teamId: String): List<Game>? {
        if (!hasTeams(l) || l.sport == Sport.CRICKET) return null
        if (l.sdb) return sdbTeamGames(l, teamId).ifEmpty { null }
        suspend fun schedule(slug: String, query: String) = big.withPermit { withContext(Dispatchers.Default) {
            runCatching { parseSchedule(get("$site/${l.sport.path}/$slug/teams/$teamId/schedule$query", maxAgeMs = 10 * 60_000L).value, l) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        } }
        val lists = when (l.sport) {
            Sport.FOOTBALL -> listOf(schedule("all", ""), schedule("all", "?fixture=true"))
            Sport.F1, Sport.RUGBY, Sport.RUGBY_LEAGUE -> emptyList() // ESPN has no schedules for these
            else -> listOf(schedule(l.slug, ""))
        }.filterNotNull()
        val games = if (lists.isNotEmpty()) lists.flatten() else {
            val now = java.time.YearMonth.now()
            (-1L..2L).mapNotNull { month(l, now.plusMonths(it)) }.ifEmpty { return null }.flatten().filter { it.has(teamKey(l, teamId)) }
        }
        return games.distinctBy { it.id }.sortedBy { it.start }
    }

    suspend fun match(g: Game): Fetched<Match> = get("$site/${g.league.sport.path}/${g.series ?: g.league.slug}/summary?event=${g.id}").let { Fetched(parseSummary(it.value, g.league), it.updatedAt, it.stale) }

    suspend fun standings(l: League): Fetched<List<Table>> =
        if (l.sport == Sport.TENNIS) get("$site/tennis/${l.slug}/rankings", maxAgeMs = 6 * 3_600_000L).let { Fetched(parseRankings(it.value), it.updatedAt, it.stale) }
        else if (l.sport.path == "racing") get("$ESPN_WEB/apis/v2/sports/racing/${l.slug}/standings", maxAgeMs = 15 * 60_000L).let { Fetched(parseRacingTable(it.value), it.updatedAt, it.stale) } else
        get("$ESPN_WEB/apis/v2/sports/${l.sport.path}/${l.slug}/standings", maxAgeMs = 15 * 60_000L).let { Fetched(parseStandings(it.value), it.updatedAt, it.stale) }

    /** The league that lists [name] with this id in the app's own lists; null = an ESPN team. */
    fun sdbLeagueOf(sport: Sport, id: String, name: String): League? {
        // The start will do: "Ottawa 67's" in its games is "Ottawa 67s" in the list.
        fun start(n: String) = n.lowercase().filter { it.isLetterOrDigit() }.take(8)
        return LEAGUES.filter { l -> l.sdb && l.sport == sport && ownTeams[l.id].orEmpty().any { it.id == id && start(it.name) == start(name) } }.minByOrNull { it.cup }
    }

    suspend fun teams(l: League): List<Side> {
        // shortcut: golfers and fighters can't be favourites yet (no ESPN team list); add an athlete picker if asked for.
        if (l.sport == Sport.CRICKET) return CRICKET_NATIONS
        if (!hasTeams(l)) return emptyList()
        val own = ownTeams[l.id].orEmpty()
        if (!l.sdb) {
            val f = runCatching { parseTeams(get("$site/${l.sport.path}/${l.slug}/teams?limit=1000", maxAgeMs = 24 * 3_600_000L).value) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            return if (own.isEmpty()) f.getOrThrow() else f.getOrNull().orEmpty().ifEmpty { own }
        }
        // The shared key's list stops at ten.
        if (own.isNotEmpty() && !ownSportsDb) return own
        val live = runCatching { parseSportsDbTeams(get("$SDB/lookup_all_teams.php?id=${l.slug}", maxAgeMs = 24 * 3_600_000L).value, l.slug) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        return if (own.isEmpty()) live.getOrThrow() else live.getOrNull().orEmpty().takeIf { it.size >= own.size / 2 } ?: own
    }

    /** F1 drivers' teams (Jolpica, the open Ergast successor), cached like the rest. */
    suspend fun driverTeams(): List<DriverTeam> = parseDriverTeams(get("https://api.jolpi.ca/ergast/f1/current/driverStandings.json", maxAgeMs = 12 * 3_600_000L).value)
}

/** ESPN has no cricket team list: the Test nations by their ESPNcricinfo ids, which its scoreboards use (#68). */
private val CRICKET_NATIONS = listOf("1" to "England", "2" to "Australia", "3" to "South Africa", "4" to "West Indies", "5" to "New Zealand",
    "6" to "India", "7" to "Pakistan", "8" to "Sri Lanka", "9" to "Zimbabwe", "25" to "Bangladesh", "29" to "Ireland", "40" to "Afghanistan")
    .map { (id, name) -> Side(id, name, name, name, "https://a.espncdn.com/i/teamlogos/cricket/500/$id.png", null) }

/** ESPN's image resizer: badges come as 500 px PNGs; the screens draw them at ~40 dp. */
fun smallLogo(url: String?, px: Int = 96): String? = url?.let {
    val path = it.substringAfter("https://a.espncdn.com", "")
    if (path.startsWith("/i/")) "https://a.espncdn.com/combiner/i?img=$path&w=$px&h=$px"
    // TheSportsDB's own sizes, 50 and 500 px.
    else if (it.startsWith("https://r2.thesportsdb.com/") && it.endsWith(".png")) it + (if (px <= 50) "/tiny" else "/medium") else it
}
