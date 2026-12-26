package org.imdtv.iptvtv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.sports.Game
import org.imdtv.iptvtv.data.sports.GameState
import org.imdtv.iptvtv.data.sports.Sport
import org.imdtv.iptvtv.data.sports.favouriteTeamKey
import org.imdtv.iptvtv.data.sports.spoilerFree
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.dayDate
import org.imdtv.iptvtv.ui.namesLocale
import org.imdtv.iptvtv.ui.theme.LocalTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

/** The month's weeks as days, from the locale's first day of the week; days outside the month are null. */
internal fun weeks(month: YearMonth, first: DayOfWeek): List<List<LocalDate?>> {
    val lead = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
    return (List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }).chunked(7).map { it + List(7 - it.size) { null } }
}

/** A month of the followed teams' and competitions' games: how many a day, a ★ for the user's teams, a red dot while one is on; the day's games beside it. After OwnTV's calendar. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun CalendarPage(vm: SportsViewModel, s: AppSettings, sports: List<Sport>, onMatch: (Game) -> Unit) {
    val colors = LocalTheme.current.colors
    val month by vm.month.collectAsState()
    val day by vm.calendarDay.collectAsState()
    val data by produceState<CalendarMonth?>(null, month, sports, s.sportsTeams, s.sportsLeagues) { value = null; vm.calendar(sports, month, s).collect { value = it } }
    val favs = remember(s.sportsTeams) { s.sportsTeams.map(::favouriteTeamKey).toSet() }
    val first = remember { java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek }
    val back = remember { FocusRequester() }
    // Crossing the days to the right would change the day on the way: OK on one goes to its games, Left comes back to it.
    val cell = remember { FocusRequester() }; val list = remember { FocusRequester() }
    fun go(to: YearMonth) { vm.month.value = to; vm.calendarDay.value = if (to == YearMonth.now()) LocalDate.now() else to.atDay(1) }
    Row(Modifier.padding(start = 24.dp, top = 104.dp, end = 24.dp, bottom = 12.dp).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(500.dp).fillMaxHeight().panel().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("◂") { go(month.minusMonths(1)) }
                Text(month.month.getDisplayName(TextStyle.FULL_STANDALONE, namesLocale).replaceFirstChar { it.titlecase(namesLocale) } + " " + month.year,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.width(170.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Pill("▸") { go(month.plusMonths(1)) }
                if (month != YearMonth.now()) Pill(stringResource(R.string.sports_today)) { go(YearMonth.now()) }
                if (data?.loading != false) Spinner(Modifier, 16.dp, colors.muted)
            }
            Row { for (i in 0L..6L) Text(first.plus(i).getDisplayName(TextStyle.SHORT_STANDALONE, namesLocale), fontSize = 11.sp, color = colors.muted, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.weight(1f)) }
            for (week in weeks(month, first)) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in week) if (d == null) Spacer(Modifier.weight(1f)) else {
                    val games = data?.days?.get(d).orEmpty()
                    val mine = games.any { g -> favs.any(g::has) }
                    FocusBox({ vm.calendarDay.value = d; if (games.isNotEmpty()) runCatching { list.requestFocus() } }, Modifier.weight(1f).fillMaxHeight().then(if (d == day) Modifier.focusRequester(cell) else Modifier), onFocused = { vm.calendarDay.value = d }) { f ->
                        val fg = if (f) colors.onFocus else Color.White
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(when { f -> Color.White; games.isNotEmpty() -> colors.cell; else -> Color(0x0AFFFFFF) })
                            .then(if (d == day && !f) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(8.dp)) else Modifier).padding(horizontal = 6.dp, vertical = 3.dp)) {
                            Text(d.dayOfMonth.toString(), fontSize = 13.sp, fontWeight = if (d == LocalDate.now()) FontWeight.Bold else FontWeight.Normal, color = if (d == LocalDate.now() && !f) colors.accent else fg)
                            Row(Modifier.align(Alignment.TopEnd).padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (games.any { it.state == GameState.IN }) Box(Modifier.padding(end = 3.dp).size(7.dp).clip(CircleShape).background(Color(0xFFFF3B3B)))
                                if (mine) Text("★", fontSize = 11.sp, color = if (f) fg else colors.accent)
                            }
                            if (games.isNotEmpty()) Text(games.size.toString(), fontSize = 11.sp, color = if (f) fg else colors.muted, modifier = Modifier.align(Alignment.BottomEnd))
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().panel().padding(12.dp).focusRequester(list)
            .focusProperties { exit = { if (it == androidx.compose.ui.focus.FocusDirection.Left) cell else FocusRequester.Default } }.focusGroup()) {
            val games = remember(data, day, favs) { data?.days?.get(day).orEmpty().sortedBy { g -> favs.none(g::has) } }
            Text(dayDate(day.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 6.dp))
            when {
                data == null || games.isEmpty() && data!!.loading -> Spinner(Modifier, 18.dp, colors.muted)
                data!!.failed -> Text(stringResource(R.string.sports_unavailable), fontSize = 12.sp, color = colors.muted)
                games.isEmpty() -> Text(stringResource(if (data!!.days.isEmpty()) R.string.sports_calendar_hint else R.string.sports_no_games), fontSize = 12.sp, color = colors.muted)
                else -> GameList(vm, games, favs, s.spoilerFree, back, false, onMatch)
            }
        }
    }
    Refocus(vm, data?.days?.get(day) != null, back)
}

/** Back from a match page: the game it was opened from. */
@Composable
private fun Refocus(vm: SportsViewModel, ready: Boolean, back: FocusRequester) =
    LaunchedEffect(ready) { if (ready && vm.returning) { vm.returning = false; kotlinx.coroutines.delay(50); runCatching { back.requestFocus() } } }

/** Games one under another, each with its competition ([dated]: and its day). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GameList(vm: SportsViewModel, games: List<Game>, favs: Set<String>, spoilerFree: Boolean, back: FocusRequester, dated: Boolean, onMatch: (Game) -> Unit) {
    val colors = LocalTheme.current.colors
    val list = rememberLazyListState(games.indexOfFirst { it.id == vm.lastFocusedGame }.coerceAtLeast(0))
    BoxWithConstraints { val w = maxWidth
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(games, key = { it.league.id + it.id }) { game ->
                val g = if (spoilerFree) game.spoilerFree() else game
                Column {
                    Row(Modifier.padding(start = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Badge(g.leagueLogo, 12.dp)
                        Text(listOfNotNull(if (dated) dayDate(g.start) else null, g.leagueName).joinToString(" · "), fontSize = 10.sp, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 5.dp))
                    }
                    GameCard(g, favs, if (g.id == vm.lastFocusedGame) Modifier.focusRequester(back) else Modifier, width = w, onFocused = { vm.lastFocusedGame = g.id }) { onMatch(game) }
                }
            }
        }
    }
}

/** One team: what's to come on the left, its results (newest first) on the right. After OwnTV's team page. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun TeamGamesPage(vm: SportsViewModel, s: AppSettings, onMatch: (Game) -> Unit) {
    val colors = LocalTheme.current.colors
    val t = vm.team.collectAsState().value ?: return
    val games by produceState<Pair<Boolean, List<Game>?>>(false to null, t.league.id, t.side.id) { value = false to null; value = true to vm.teamGames(t) }
    val key = org.imdtv.iptvtv.data.sports.teamKey(t.league, t.side.id)
    val favs = remember(s.sportsTeams) { s.sportsTeams.map(::favouriteTeamKey).toSet() }
    val on = key in favs
    val follow = remember { FocusRequester() }; val back = remember { FocusRequester() }
    Column(Modifier.padding(start = 24.dp, top = 104.dp, end = 24.dp, bottom = 12.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(t.side.logo, 36.dp)
            Text(t.side.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp))
            Pill(stringResource(if (on) R.string.sports_fav_remove else R.string.sports_fav_add, t.side.short), Modifier.focusRequester(follow), selected = on) {
                vm.update { st -> st.copy(sportsTeams = if (on) st.sportsTeams.filterNot { favouriteTeamKey(it) == key }.toSet() else st.sportsTeams + org.imdtv.iptvtv.data.sports.favouriteKey(t.league, t.side.id, t.side.name),
                    sportsLeagues = if (!on && t.league.tucked) st.sportsLeagues + t.league.id else st.sportsLeagues) }
            }
        }
        val all = games.second
        when {
            !games.first -> Spinner(Modifier.padding(20.dp), 20.dp, colors.muted)
            all == null -> Text(stringResource(R.string.sports_unavailable), fontSize = 13.sp, color = colors.muted)
            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val (done, next) = remember(all) { all.partition { it.state == GameState.POST } }
                for ((title, list) in listOf(R.string.sports_fixtures to next, R.string.sports_results to done.reversed())) Column(Modifier.weight(1f).fillMaxHeight().panel().padding(12.dp).focusGroup()) {
                    Text(stringResource(title), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 6.dp))
                    if (list.isEmpty()) Text(stringResource(R.string.sports_team_none), fontSize = 12.sp, color = colors.muted)
                    else GameList(vm, list, favs, s.spoilerFree, back, true, onMatch)
                }
            }
        }
    }
    LaunchedEffect(t) { if (!vm.returning) { withFrameNanos { }; runCatching { follow.requestFocus() } } }
    Refocus(vm, games.second != null, back)
}
