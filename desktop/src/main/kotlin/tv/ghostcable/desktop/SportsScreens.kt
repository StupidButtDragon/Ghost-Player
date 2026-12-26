package tv.ghostcable.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.imdtv.iptvtv.data.sports.*
import java.time.LocalDate

@Composable
fun SportsPage(app: App) = Column(Modifier.fillMaxSize().padding(14.dp)) {
    val hub = app.sports; var picking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            Btn(hub.sport?.let(::sportName) ?: "All sports", main = false, icon = Icons.Filled.EmojiEvents) { picking = true }
            DropdownMenu(picking, { picking = false }, Modifier.heightIn(max = 520.dp), shape = RoundedCornerShape(12.dp)) {
                for (s in listOf<Sport?>(null) + Sport.entries) DropdownMenuItem({ T(s?.let(::sportName) ?: "All sports", weight = if (s == hub.sport) FontWeight.SemiBold else FontWeight.Normal) }, { picking = false; hub.choose(s) },
                    trailingIcon = { if (s == hub.sport) Icon(Icons.Filled.Check, null, tint = C.accent) })
            }
        }
        Spacer(Modifier.width(8.dp))
        for ((t, n) in listOf(SportsHub.Tab.GAMES to "Games", SportsHub.Tab.ON_NOW to "On now", SportsHub.Tab.TABLES to "Tables", SportsHub.Tab.FOLLOW to "Follow")) Chip(n, hub.tab == t) { hub.tab = t }
    }
    Spacer(Modifier.height(12.dp))
    when (hub.tab) { SportsHub.Tab.GAMES -> Games(app, hub); SportsHub.Tab.ON_NOW -> OnNow(app, hub); SportsHub.Tab.TABLES -> Tables(hub); SportsHub.Tab.FOLLOW -> Follow(app, hub) }
}

@Composable
private fun Games(app: App, hub: SportsHub) = Column(Modifier.fillMaxSize()) {
    LaunchedEffect(hub.sport, hub.day, app.config.leagues, app.config.teams, app.config.sportsDbKey) { hub.watch() }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { val today = LocalDate.now(); for (i in -2L..7L) today.plusDays(i).let { d -> Chip(dayName(d), hub.day == d) { hub.day = d; hub.open(null) } } }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val games = hub.games; val state = rememberLazyListState()
            when {
                games == null && hub.failed -> Hint("The scores didn't load", "Check your internet connection. It tries again by itself.")
                games == null -> Hint("Loading the games…", "", busy = true)
                games.isEmpty() -> Hint("No games this day", "Try another day or sport. More competitions can be switched on under Follow.")
                else -> {
                    val lists = remember(games, app.config.teams, app.config.leagues) { hub.listed() }
                    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((i, group) in lists.withIndex()) {
                            item("h$i") { T(group.first, Modifier.padding(top = if (i == 0) 2.dp else 12.dp, bottom = 4.dp), color = C.accent, weight = FontWeight.SemiBold) }
                            items(group.second, key = { "$i ${it.league.id} ${it.id}" }) { GameRow(it, hub.chosen?.id == it.id) { hub.open(it) } }
                        }
                    }
                    Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
        Box(Modifier.width(420.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(C.panel)) { hub.chosen?.let { GamePanel(app, hub, it) } ?: Hint("Pick a game", "Its score, line-ups and the channels showing it appear here.") }
    }
}

private fun whenOf(g: Game) = when { g.state == GameState.PRE -> if (g.timed) clock(g.start) else "Time to come"; else -> g.detail.ifEmpty { if (g.state == GameState.IN) "Live" else "Over" } }

@Composable
private fun GameRow(g: Game, on: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().pressable(on, idle = C.cell, onClick = onClick).padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    T(whenOf(g), Modifier.width(92.dp), 12.5.sp, if (g.state == GameState.IN) C.accent else C.muted, if (g.state == GameState.IN) FontWeight.SemiBold else FontWeight.Normal, lines = 2)
    val race = g.race
    if (race != null) Column(Modifier.weight(1f)) { T(race.gp, weight = FontWeight.SemiBold); T((race.note ?: sessionName(race.session)) + (race.order.firstOrNull()?.takeIf { g.state != GameState.PRE }?.let { "  ·  ${it.name}" + (it.score?.let { s -> " $s" } ?: "") } ?: ""), Modifier.padding(top = 2.dp), 12.5.sp, C.muted) }
    else Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { for (s in listOf(g.home, g.away)) Row(verticalAlignment = Alignment.CenterVertically) {
        Picture(smallLogo(s.logo), s.name, Modifier.size(22.dp), fit = true, small = true); Spacer(Modifier.width(10.dp)); T(s.name, Modifier.weight(1f), weight = FontWeight.Medium)
        if (g.state != GameState.PRE) T(s.shortScore, size = 15.sp, weight = FontWeight.Bold)
    } }
}
private fun sessionName(s: RaceSession) = when (s) { RaceSession.FP1 -> "Practice 1"; RaceSession.FP2 -> "Practice 2"; RaceSession.FP3 -> "Practice 3"; RaceSession.SPRINT_QUALIFYING -> "Sprint Qualifying"; RaceSession.SPRINT -> "Sprint"; RaceSession.QUALIFYING -> "Qualifying"; RaceSession.RACE -> "Race" }

@Composable
private fun GamePanel(app: App, hub: SportsHub, g: Game) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
    @Composable fun heading(s: String) = T(s, Modifier.padding(top = 18.dp, bottom = 8.dp), 15.sp, C.accent, FontWeight.SemiBold)
    T(g.leagueName.ifEmpty { g.league.name }, size = 12.5.sp, color = C.muted); Spacer(Modifier.height(10.dp))
    val race = g.race
    if (race != null) { T(race.gp, size = 20.sp, weight = FontWeight.Bold, lines = 2); T((race.note ?: sessionName(race.session)) + "  ·  " + whenOf(g), Modifier.padding(top = 4.dp), color = C.muted, lines = 2) }
    else Row(verticalAlignment = Alignment.CenterVertically) {
        @Composable fun side(s: Side) = Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Picture(smallLogo(s.logo), s.name, Modifier.size(56.dp), fit = true, small = true); Spacer(Modifier.height(8.dp)); Text(s.name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, color = C.text)
        }
        side(g.home)
        Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (g.state != GameState.PRE) T("${g.home.shortScore} – ${g.away.shortScore}", size = 24.sp, weight = FontWeight.Bold)
            T(whenOf(g), Modifier.padding(top = 4.dp), 12.5.sp, if (g.state == GameState.IN) C.accent else C.muted, lines = 2)
        }
        side(g.away)
    }
    heading(if (g.state == GameState.POST) "Watch it again" else "Where to watch")
    val found = hub.onTv
    if (found == null) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
    else if (found.isEmpty()) {
        T(if (g.state == GameState.POST) "No channel with catch-up showed it." else if (app.guideLoading) "The guide is still loading." else "No channel in your guide names this game.", color = C.muted, lines = 2)
        if (hub.likely.isNotEmpty()) T("These may have it:", Modifier.padding(top = 8.dp, bottom = 4.dp), 12.5.sp, C.muted)
        for (c in hub.likely) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).pressable(idle = C.cell) { app.watch(c, full = true) }.padding(10.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Picture(c.logo, c.name, Modifier.size(38.dp, 26.dp), fit = true, small = true); Spacer(Modifier.width(10.dp)); T(c.name, Modifier.weight(1f)) }
    }
    val now = LocalNow.current
    for ((c, p, named) in found.orEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).pressable(idle = C.cell) { if (p.stop <= now) app.watchPast(c, p) else app.watch(c, full = true) }.padding(10.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Picture(c.logo, c.name, Modifier.size(38.dp, 26.dp), fit = true, small = true); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { T(c.name, weight = FontWeight.Medium); if (!named) T("${clock(p.start)}  ${p.title}", size = 12.sp, color = C.muted) }
        if (p.stop > now) { val rec = app.recording(c, p.start, p.stop)
            IconBtn(if (rec != null) Icons.Filled.StopCircle else Icons.Filled.FiberManualRecord, if (rec != null) "Don't record" else "Record", tint = if (rec != null) C.record else C.muted, size = 20.dp) { if (rec != null) app.recorder.stop(rec.id) else app.record(c, title(g), p.start, maxOf(p.stop, usualEnd(g)), g.home.logo.takeIf { race == null } ?: c.logo) } }
        else IconBtn(Icons.Filled.Download, "Save to this PC", tint = C.muted, size = 20.dp) { app.record(c, title(g), p.start, p.stop) }
    }
    if (race != null && race.order.isNotEmpty()) { heading(if (g.state == GameState.POST) "Result" else "Standing"); race.order.take(20).forEachIndexed { i, d -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { T("${i + 1}", Modifier.width(30.dp), color = C.muted); T(d.name, Modifier.weight(1f)); d.score?.let { T(it, weight = FontWeight.SemiBold) } } } }
    val m = hub.match ?: return@Column
    val goals = m.events.filter { it.kind == EventKind.GOAL || it.kind == EventKind.RED || it.kind == EventKind.YELLOW }
    if (goals.isNotEmpty()) { heading("What happened"); for (e in goals) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { T(e.minute, Modifier.width(56.dp), color = C.muted); T(when (e.kind) { EventKind.GOAL -> "Goal"; EventKind.RED -> "Red card"; else -> "Yellow card" }, Modifier.width(92.dp), color = if (e.kind == EventKind.GOAL) C.accent else C.muted); T(e.who.firstOrNull().orEmpty(), Modifier.weight(1f)) } }
    if (m.stats.isNotEmpty()) { heading("Figures"); for (s in m.stats) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) { T(s.home, Modifier.width(80.dp), weight = FontWeight.SemiBold); Text(s.label, Modifier.weight(1f), C.muted, 13.sp, textAlign = TextAlign.Center); Text(s.away, Modifier.width(80.dp), C.text, 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End) } }
    for (t in m.teams) if (t.starters.isNotEmpty()) { heading("${t.side.name}${t.formation?.let { "  $it" } ?: ""}"); T(t.starters.joinToString(", ") { listOf(it.jersey, it.name).filter(String::isNotEmpty).joinToString(" ") }, size = 13.sp, lines = 12) }
    m.venue?.let { heading("Where"); T(it, lines = 2) }
}

@Composable
private fun OnNow(app: App, hub: SportsHub) {
    val now = LocalNow.current; var list by remember { mutableStateOf<List<Pair<GuideSport, List<org.imdtv.iptvtv.data.model.Channel>>>?>(null) }
    LaunchedEffect(app.guide, now / 60_000) { list = hub.onNow(System.currentTimeMillis()) }
    val all = list?.filter { hub.sport == null || it.first.sport == hub.sport } ?: return Hint("Looking through the guide…", "", busy = true)
    if (all.isEmpty()) return Hint("No sport on right now", if (app.guideLoading) "The guide is still loading." else if (hub.sport != null) "Choose All sports to see everything the guide has." else "This looks at your channels' guide for the next half hour.")
    val state = rememberLazyListState()
    Box { LazyColumn(Modifier.fillMaxSize().padding(end = 14.dp), state, verticalArrangement = Arrangement.spacedBy(6.dp)) { items(all) { (s, on) ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.cell).padding(14.dp, 10.dp)) {
            Row { T(s.title, Modifier.weight(1f), 15.sp, weight = FontWeight.SemiBold); T((s.sport?.let(::sportName)?.let { "$it  ·  " } ?: "") + "${clock(s.start)} – ${clock(s.stop)}", size = 12.5.sp, color = if (s.start <= now) C.accent else C.muted) }
            Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (c in on.take(12)) Chip(c.name, false) { app.watch(c, full = true) } }
        }
    } }; Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
}

/** The competitions of the sport chosen at the top (football while that is All sports). */
@Composable
private fun Leagues(leagues: List<League>, chosen: League?, mark: (League) -> Boolean, onChoose: (League) -> Unit) = Box(Modifier.width(290.dp).fillMaxHeight()) { val state = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state) { items(leagues, key = { it.id }) { l -> Row(Modifier.fillMaxWidth().pressable(l == chosen) { onChoose(l) }.padding(12.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(l.name, weight = if (l == chosen) FontWeight.SemiBold else FontWeight.Normal); regionName(l.region).takeIf { it.isNotEmpty() }?.let { T(it, size = 11.5.sp, color = C.muted) } }
        if (mark(l)) Icon(Icons.Filled.Star, "Followed", Modifier.size(16.dp), C.accent)
    } } }; Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }

@Composable
private fun Tables(hub: SportsHub) {
    val sport = hub.sport ?: Sport.FOOTBALL; val leagues = remember(sport) { LEAGUES.filter { it.sport == sport && it.table && !it.sdb } }
    if (leagues.isEmpty()) return Hint("No tables for ${sportName(sport)}", "Choose another sport at the top.")
    var league by remember(sport) { mutableStateOf(leagues.first()) }
    val tables by produceState<Result<List<Table>>?>(null, league) { value = null; value = try { Result.success(hub.client.standings(league).value) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp)) {
        Leagues(leagues, league, hub::isFollowed) { league = it }
        val t = tables
        if (t == null) Hint("Loading the table…", "", busy = true) else if (t.getOrNull().isNullOrEmpty()) Hint(if (t.isFailure) "The table didn't load" else "No table yet", "Try again later, or choose another competition.")
        else Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { val columns = tableColumns(league.sport)
            for (x in t.getOrThrow()) {
                Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { T(x.name, Modifier.weight(1f), color = C.accent, weight = FontWeight.SemiBold); for (c in columns) Text(x.abbr[c] ?: c.take(3).uppercase(), Modifier.width(58.dp), C.muted, 12.sp, textAlign = TextAlign.End, maxLines = 1) }
                for (r in x.rows) Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(RoundedCornerShape(6.dp)).background(C.cell).padding(12.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("${r.rank}", Modifier.width(34.dp), color = C.muted); Picture(smallLogo(r.team.logo), r.team.name, Modifier.size(22.dp), fit = true, small = true); Spacer(Modifier.width(10.dp)); T(r.team.name, Modifier.weight(1f), weight = FontWeight.Medium)
                    for (c in columns) Text(r.stats[c] ?: "–", Modifier.width(58.dp), C.text, 13.sp, textAlign = TextAlign.End, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Follow(app: App, hub: SportsHub) {
    val sport = hub.sport ?: Sport.FOOTBALL; val leagues = remember(sport) { LEAGUES.filter { it.sport == sport } }
    if (leagues.isEmpty()) return
    var league by remember(sport) { mutableStateOf(leagues.first()) }; var text by remember(league) { mutableStateOf("") }
    val teams by produceState<Result<List<Side>>?>(null, league) { value = null; value = try { Result.success(hub.client.teams(league)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp)) {
        Leagues(leagues, league, hub::isFollowed) { league = it }
        Column(Modifier.weight(1f)) {
            val on = hub.isFollowed(league)
            Row(Modifier.fillMaxWidth().pressable(idle = C.cell) { hub.follow(league) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T("Follow ${league.name}", weight = FontWeight.SemiBold); T(if (league.optIn) "Its games show only when you follow it" else "Puts its games at the top", Modifier.padding(top = 2.dp), 12.5.sp, C.muted) }; Switch(on, { hub.follow(league) })
            }
            Spacer(Modifier.height(10.dp)); val t = teams
            if (t == null) Hint("Loading the teams…", "", busy = true)
            else if (t.getOrNull().isNullOrEmpty()) Hint(if (t.isFailure) "The teams didn't load" else "No teams to pick here", if (t.isFailure) "Try again later." else "Follow the competition instead.")
            else {
                Search(text, "Search teams") { text = it }; Spacer(Modifier.height(10.dp)); val state = rememberLazyListState()
                Box { LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(3.dp)) { items(t.getOrThrow().filter { it.name.contains(text.trim(), true) }.sortedByDescending { hub.isStarred(league, it) }, key = { it.id }) { s -> val star = hub.isStarred(league, s)
                    Row(Modifier.fillMaxWidth().pressable(idle = C.cell) { hub.star(league, s) }.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Picture(smallLogo(s.logo), s.name, Modifier.size(26.dp), fit = true, small = true); Spacer(Modifier.width(12.dp)); T(s.name, Modifier.weight(1f), weight = FontWeight.Medium); Icon(if (star) Icons.Filled.Star else Icons.Outlined.StarBorder, if (star) "Favourite" else "Make a favourite", tint = if (star) C.accent else C.muted) }
                } }; Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
            }
        }
    }
}
