package org.imdtv.iptvtv.ui.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.ui.*
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.theme.LocalTheme

import org.imdtv.iptvtv.data.sports.*
import org.imdtv.iptvtv.ui.sports.*

/** SportsHub: a day's games, league by league. */
@Composable
internal fun PhoneSports(vm: SportsViewModel, live: LiveViewModel, onMatch: (Game) -> Unit) {
    val c = LocalTheme.current.colors
    val s by vm.settings.collectAsState()
    val offset by vm.dayOffset.collectAsState()
    val fetched by vm.games.collectAsState()
    val failed by vm.failed.collectAsState()
    val strip by live.strip.collectAsState()
    val sports = remember(s.sportsSport, s.sports) { vm.gameSports(s) }
    var pick by remember { mutableStateOf(false) }
    var tables by remember { mutableStateOf(false) }
    var picks by rememberSaveable { mutableStateOf(false) }
    if (picks) return PhonePicks(vm, s, vm.sport(s)) { picks = false }
    LaunchedEffect(sports, offset) { vm.poll(sports, offset, strip) } // stops when the page closes
    LaunchedEffect(strip) { vm.warm(strip) }
    val own = Sport.entries.filter { it.key in s.sports }
    val every = s.sportsSport == ALL_SPORTS
    val teams = remember(s.sportsTeams) { s.sportsTeams.map(::favouriteTeamKey).toSet() }
    val games = remember(fetched, s.spoilerFree) { fetched?.value.orEmpty().map { if (s.spoilerFree) it.spoilerFree() else it } }
    val groups = remember(games, s.sportsLeagues, teams) {
        val mine = games.filter { g -> g.race == null && listOf(g.home, g.away).any { teamKey(g.league, it.id) in teams } }
        listOfNotNull(mine.takeIf { it.isNotEmpty() }?.let { null to liveFirst(it) }) + games.groupBy { it.leagueName }.map { (n, l) -> n to liveFirst(l) }.sortedByDescending { (_, l) -> l.any { it.state == GameState.IN } }
    }
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.live_tab_sports)) { IconTap(R.drawable.ic_ph_star, stringResource(R.string.sports_fav_teams)) { picks = true } }
        Row(Modifier.padding(horizontal = EDGE, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (every) stringResource(R.string.vod_all) else sportName(vm.sport(s)), modifier = Modifier.weight(1f, fill = false), icon = R.drawable.ic_ph_down) { pick = true }
            if (!every && vm.leagues(vm.sport(s)).any { it.table }) Chip(stringResource(R.string.sports_standings), tables) { tables = !tables }
        }
        if (tables && !every) return@Column Standings(vm, vm.sport(s))
        LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            items(5) { d -> Chip(when (d) { 0 -> stringResource(R.string.sports_today); 1 -> stringResource(R.string.sports_tomorrow); else -> dayDate(System.currentTimeMillis() + d * 86_400_000L) }, d == offset) { vm.dayOffset.value = d } }
        }
        LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (fetched == null) item { Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { if (failed) Text(stringResource(R.string.sports_unavailable), fontSize = 14.sp, color = c.muted) else Spinner(size = 28.dp) } }
            else if (games.isEmpty()) item { Quiet(stringResource(R.string.sports_no_games)) }
            groups.forEach { (league, list) ->
                item("h$league") { Head(league ?: stringResource(R.string.live_rail_favourites)) }
                items(list, key = { "${league ?: "*"}/${it.league.slug}/${it.id}" }) { g -> GameLine(g, vm.day(), teams) { onMatch(g) } }
            }
            if (fetched != null) item("missing") { Box(Modifier.padding(horizontal = EDGE, vertical = 12.dp)) { Chip(stringResource(R.string.sports_missing)) { picks = true } } }
        }
    }
    if (pick) PickSheet(stringResource(R.string.live_tab_sports), listOf(stringResource(R.string.vod_all)) + own.map { sportName(it) }, if (every) 0 else own.indexOf(vm.sport(s)) + 1, { pick = false }) { i ->
        vm.update { it.copy(sportsSport = if (i == 0) ALL_SPORTS else own[i - 1].key) }; pick = false; tables = false
    }
}

/** What to follow: a sport's competitions, and each one's teams. */
@Composable
internal fun PhonePicks(vm: SportsViewModel, s: org.imdtv.iptvtv.data.settings.AppSettings, start: Sport, onBack: () -> Unit) {
    val c = LocalTheme.current.colors
    val sports = Sport.entries.filter { it.key in s.sports }.ifEmpty { listOf(start) }
    var sport by rememberSaveable { mutableStateOf(start) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf(false) }
    val leagues = remember(sport) { vm.leagues(sport) }
    val league = leagues.find { it.id == open }
    BackHandler { if (league != null) open = null else onBack() }
    Column(Modifier.fillMaxSize()) {
        PageBar(league?.name ?: bare(stringResource(R.string.live_rail_favourites)), { if (league != null) open = null else onBack() })
        if (league == null) {
            Row(Modifier.padding(horizontal = EDGE, vertical = 6.dp)) { Chip(sportName(sport), icon = R.drawable.ic_ph_down) { pick = true } }
            val byRegion = remember(leagues) { leagues.groupBy { it.region } }
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                byRegion.forEach { (region, list) ->
                    if (region != Region.NONE) item("r$region") { Head(regionName(region)) }
                    items(list, key = { it.id }) { l ->
                        PickLine(l.name, null, l.id in s.sportsLeagues, { vm.follow(l, it) }, if (hasTeams(l)) ({ open = l.id }) else null)
                    }
                }
            }
        } else {
            val favs = remember(s.sportsTeams) { s.sportsTeams.map(::favouriteTeamKey).toSet() }
            // Null: asking; an empty list: no answer.
            val teams by produceState<List<Side>?>(null, league) { value = null; value = vm.teams(league).orEmpty().sortedBy { it.name } }
            val list = teams
            if (list == null) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) }
            else if (list.isEmpty()) Quiet(stringResource(R.string.sports_unavailable))
            else LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                items(list, key = { it.id }) { t -> PickLine(t.name, t, teamKey(league, t.id) in favs, { vm.star(league, t, it) }, null) }
            }
        }
    }
    if (pick) PickSheet(stringResource(R.string.live_tab_sports), sports.map { sportName(it) }, sports.indexOf(sport), { pick = false }) { i -> sport = sports[i]; pick = false }
}

/** One line to follow or not by its star; [onOpen]: the rest of the line opens its teams, else it does what the star does. */
@Composable
private fun PickLine(name: String, team: Side?, on: Boolean, onStar: (Boolean) -> Unit, onOpen: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 3.dp).clip(CARD).background(VEIL).clickable { onOpen?.invoke() ?: onStar(!on) }.padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (team != null) { Badge(team.logo, 26.dp); Spacer(Modifier.width(12.dp)) }
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconTap(if (on) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off, stringResource(if (on) R.string.live_menu_fav_remove else R.string.live_menu_fav_add) + " " + name, size = 20.dp, tint = if (on) Color(0xFFFFD54F) else Color.White) { onStar(!on) }
    }
}

@Composable
private fun GameLine(g: Game, day: java.time.LocalDate, teams: Set<String>, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 4.dp).clip(CARD).background(VEIL).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (g.race != null) {
                Text(raceTitle(g), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                g.race.order.take(3).takeIf { it.isNotEmpty() }?.let { l -> Text(l.withIndex().joinToString("   ") { (i, d) -> "${i + 1} ${d.short}" }, fontSize = 13.sp, color = c.muted, maxLines = 1) }
            } else for (t in listOf(g.home, g.away)) Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(t.logo, 22.dp)
                Text(t.name, fontSize = 15.sp, fontWeight = if (teamKey(g.league, t.id) in teams) FontWeight.Bold else FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                if (g.state != GameState.PRE) Text(t.shortScore, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            }
        }
        Text(status(g, day), fontSize = 12.sp, fontWeight = if (g.state == GameState.IN) FontWeight.Bold else FontWeight.Normal, color = if (g.state == GameState.IN) c.accent else c.muted, textAlign = TextAlign.End, maxLines = 2, modifier = Modifier.padding(start = 12.dp).width(58.dp))
    }
}

@Composable
private fun Standings(vm: SportsViewModel, sport: Sport) {
    val c = LocalTheme.current.colors
    val leagues = remember(sport) { vm.leagues(sport).filter { it.table } }
    var at by rememberSaveable(sport) { mutableIntStateOf(0) }
    val league = leagues.getOrNull(at) ?: return
    val got by produceState<Pair<League, Fetched<List<Table>>?>?>(null, league) { value = null; value = league to vm.standings(league) }
    val cols = remember(sport) { tableColumns(sport) }
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) { items(leagues.size) { i -> Chip(leagues[i].name, i == at) { at = i } } }
    val g = got
    if (g == null) return Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) }
    val tables = g.second?.value.orEmpty().filter { it.rows.isNotEmpty() }
    if (tables.isEmpty()) return Quiet(stringResource(if (g.second == null) R.string.sports_unavailable else R.string.sports_no_stats))
    // The names stay put; a finger moves the numbers.
    val across = rememberScrollState()
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        tables.forEachIndexed { n, t ->
            item("t$n") {
                if (tables.size > 1) Head(t.name)
                Row(Modifier.padding(horizontal = EDGE, vertical = 4.dp)) { Spacer(Modifier.width(170.dp)); Row(Modifier.weight(1f).horizontalScroll(across)) { cols.forEach { k -> Text(t.abbr[k] ?: k.take(3).uppercase(), fontSize = 12.sp, color = c.muted, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(46.dp)) } } }
            }
            items(t.rows.size, key = { "$n/$it" }) { i ->
                val r = t.rows[i]
                Row(Modifier.fillMaxWidth().background(if (i % 2 == 0) VEIL else Color.Transparent).padding(horizontal = EDGE, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${r.rank}", fontSize = 13.sp, color = c.muted, modifier = Modifier.width(26.dp))
                    Badge(r.team.logo, 20.dp)
                    Text(r.team.short, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp).width(108.dp))
                    Row(Modifier.weight(1f).horizontalScroll(across)) { cols.forEachIndexed { k, col -> Text(r.stats[col] ?: "–", fontSize = 13.sp, fontWeight = if (k == cols.lastIndex) FontWeight.Bold else FontWeight.Normal, color = Color.White, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(46.dp)) } }
                }
            }
        }
    }
}

/** A game: the score, the channels showing it, what happened and the numbers. */
@Composable
internal fun PhoneMatch(vm: SportsViewModel, live: LiveViewModel, game: Game, onBack: () -> Unit, onFull: (ChannelEntity) -> Unit, onFind: () -> Unit) {
    val c = LocalTheme.current.colors
    LaunchedEffect(game.id) { vm.pollMatch(game) }
    val s by vm.settings.collectAsState()
    val fetched by vm.match.collectAsState()
    val failed by vm.matchFailed.collectAsState()
    val strip by live.strip.collectAsState()
    val logos by live.logoSource.collectAsState()
    val m = fetched?.value?.let { if (s.spoilerFree) it.spoilerFree() else it }
    val g = m?.game ?: if (s.spoilerFree) game.spoilerFree() else game
    val watch by produceState<List<OnTv>?>(null, game.id) { value = vm.whereToWatch(game, strip) }
    val likely by produceState(emptyList<ChannelEntity>(), watch) { value = watch.let { w -> if (w == null || w.size > 2) emptyList() else vm.likely(game, strip).filter { ch -> w.none { it.ch.id == ch.id } } } }
    val teams = remember(s.sportsTeams) { s.sportsTeams.map(::favouriteTeamKey).toSet() }
    Column(Modifier.fillMaxSize()) {
        PageBar(g.leagueName, onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
            item("score") {
                Column(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 8.dp).clip(CARD).background(VEIL).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (g.race != null) Text(raceTitle(g), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        @Composable fun Team(t: Side) = Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Badge(t.logo, 58.dp)
                            Text(t.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                            if (hasTeams(g.league)) {
                                val key = teamKey(g.league, t.id); val on = key in teams
                                IconTap(if (on) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off, stringResource(if (on) R.string.live_menu_fav_remove else R.string.live_menu_fav_add), size = 20.dp, tint = if (on) Color(0xFFFFD54F) else c.muted) {
                                    vm.update { st -> st.copy(sportsTeams = if (on) st.sportsTeams.filterNot { favouriteTeamKey(it) == key }.toSet() else st.sportsTeams + favouriteKey(g.league, t.id, t.name)) }
                                }
                            }
                        }
                        Team(g.home)
                        Text(if (g.state == GameState.PRE) startTime(g) else g.home.shortScore + " – " + g.away.shortScore, fontSize = if (g.state == GameState.PRE) 20.sp else 26.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp))
                        Team(g.away)
                    }
                    Text(if (g.state == GameState.PRE) dayDate(g.start) else g.detail, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (g.state == GameState.IN) c.accent else c.muted, modifier = Modifier.padding(top = 6.dp))
                    m?.venue?.let { Text(it, fontSize = 12.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp)) }
                }
            }
            item("watch") { Head(stringResource(R.string.sports_where_to_watch)) }
            val w = watch
            if (w == null) item { Box(Modifier.padding(horizontal = EDGE)) { Spinner(size = 22.dp) } }
            else if (w.isEmpty() && likely.isEmpty()) item { Quiet(stringResource(R.string.sports_not_on_tv)) }
            items(w.orEmpty(), key = { "w${it.ch.id}" }) { tv -> WatchLine(tv.ch, if (tv.liveAt(System.currentTimeMillis())) tv.p.title else clockTime(tv.p.start) + "  ·  " + tv.p.title, live, logos, strip) { onFull(tv.ch) } }
            if (likely.isNotEmpty()) { item { Quiet(stringResource(R.string.sports_likely)) }; items(likely, key = { "l${it.id}" }) { ch -> WatchLine(ch, null, live, logos, strip) { onFull(ch) } } }
            item { BigButton(stringResource(R.string.sports_find_channel), Modifier.padding(horizontal = EDGE, vertical = 8.dp), primary = false, icon = R.drawable.ic_tab_search, onClick = onFind) }
            if (m == null) item { if (failed) Quiet(stringResource(R.string.sports_unavailable)) else Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Spinner(size = 24.dp) } }
            g.race?.order?.takeIf { it.isNotEmpty() }?.let { order -> items(order.size) { i -> order[i].let { d -> Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 7.dp)) { Text("${i + 1}", fontSize = 15.sp, color = c.muted, modifier = Modifier.width(32.dp)); Text(d.name, fontSize = 15.sp, color = Color.White, modifier = Modifier.weight(1f)); d.score?.let { Text(it, fontSize = 15.sp, color = Color.White) } } } } }
            val events = m?.events.orEmpty().filter { it.kind == EventKind.GOAL || it.kind == EventKind.RED || it.kind == EventKind.YELLOW || it.kind == EventKind.SUB }
            if (events.isNotEmpty()) item("events") { Column(Modifier.padding(horizontal = EDGE, vertical = 8.dp).clip(CARD).background(VEIL).padding(12.dp)) { events.forEach { e ->
                val home = e.teamId == g.home.id
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = if (home) Arrangement.Start else Arrangement.End) {
                    Text(listOf(e.minute, when (e.kind) { EventKind.GOAL -> "⚽"; EventKind.RED -> "🟥"; EventKind.YELLOW -> "🟨"; else -> "⇄" }, e.who.firstOrNull().orEmpty()).let { if (home) it else it.reversed() }.joinToString("  "), fontSize = 13.sp, color = Color.White)
                }
            } } }
            val stats = m?.stats.orEmpty()
            if (stats.isNotEmpty()) item("stats") { Column(Modifier.padding(horizontal = EDGE, vertical = 8.dp).clip(CARD).background(VEIL).padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) { stats.forEach { st ->
                val a = (st.home.toFloatOrNull() ?: 0f).coerceAtLeast(0f); val b = (st.away.toFloatOrNull() ?: 0f).coerceAtLeast(0f)
                Column {
                    Row { Text(st.home, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.width(56.dp)); Text(st.label, fontSize = 13.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)); Text(st.away, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.End, modifier = Modifier.width(56.dp)) }
                    Spacer(Modifier.height(5.dp)); Progress(if (a + b > 0) a / (a + b) else .5f)
                }
            } } }
        }
    }
}

@Composable
private fun WatchLine(ch: ChannelEntity, note: String?, live: LiveViewModel, logos: List<org.imdtv.iptvtv.data.settings.LogoKind>, strip: List<String>, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 3.dp).clip(CARD).background(VEIL).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(ch, logos, Modifier.size(56.dp, 38.dp), 10.sp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(ch.displayName(strip), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, fontSize = 12.sp, color = LocalTheme.current.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Glyph(R.drawable.ic_ph_play, tint = LocalTheme.current.colors.accent)
    }
