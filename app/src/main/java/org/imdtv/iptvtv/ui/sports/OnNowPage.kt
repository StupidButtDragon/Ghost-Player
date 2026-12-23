package org.imdtv.iptvtv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.sports.AlertKind
import org.imdtv.iptvtv.data.sports.GuideSport
import org.imdtv.iptvtv.data.sports.ScoreAlert
import org.imdtv.iptvtv.data.sports.shortScore
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.clockTime
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** Sport on the user's own channels now or within half an hour, by the guide alone: a row per sport. OK plays it (several channels: a list to pick from). */
@Composable
internal fun OnNowPage(vm: SportsViewModel, live: LiveViewModel, s: AppSettings, onFull: (ChannelEntity) -> Unit) {
    val colors = LocalTheme.current.colors
    val strip by live.strip.collectAsState()
    LaunchedEffect(strip, s.matchTvLanguage) { vm.pollOnNow(strip) }
    // Its own "All sports" too: the sport picked, else all of those switched on; unnamed fixtures only with all.
    val sports = vm.gameSports(s)
    val all = vm.onNow.collectAsState().value
    val rows = remember(all, sports) { all?.filter { if (it.sport == null) s.sportsSport == ALL_SPORTS else it.sport in sports }?.groupBy { it.sport }?.toList() }
    val scope = rememberCoroutineScope()
    fun play(id: Long) { scope.launch { vm.channel(id)?.let(onFull) } }
    var pick by remember { mutableStateOf<GuideSport?>(null) }
    pick?.let { p -> org.imdtv.iptvtv.ui.ContextMenu(p.title, p.on.take(30).map { ch -> ch.name to { pick = null; play(ch.id) } }, onDismiss = { pick = null }) }
    LaunchedEffect(Unit) { vm.returning = false }
    Box(Modifier.padding(start = 24.dp, top = 104.dp, end = 24.dp, bottom = 12.dp).fillMaxSize().panel().padding(12.dp)) {
        when {
            rows == null -> Spinner(Modifier.align(Alignment.Center), 20.dp, colors.muted)
            rows.isEmpty() -> Text(stringResource(R.string.sports_on_now_none), fontSize = 13.sp, color = colors.muted, modifier = Modifier.align(Alignment.Center))
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(rows, key = { it.first?.key ?: "" }) { (sport, list) ->
                    Column {
                        Text((if (sport == null) stringResource(R.string.sports_other) else sportName(sport)) + "  " + list.size, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(list, key = { it.title.lowercase() + it.start }) { p ->
                            FocusBox({ if (p.on.size == 1) play(p.on[0].id) else pick = p }) { f ->
                                val fg = if (f) colors.onFocus else Color.White; val dim = if (f) Color(0xFF555555) else colors.muted
                                Column(Modifier.size(216.dp, 72.dp).clip(RoundedCornerShape(10.dp)).background(if (f) Color.White else colors.cell).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                    Text(p.title, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (p.start <= System.currentTimeMillis()) Box(Modifier.padding(end = 5.dp).size(6.dp).clip(CircleShape).background(Color(0xFFFF3B3B)))
                                        Text(clockTime(p.start) + " – " + clockTime(p.stop), fontSize = 10.sp, color = dim, maxLines = 1)
                                        Text(p.on[0].name + if (p.on.size > 1) "  +${p.on.size - 1}" else "", fontSize = 10.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        } }
                    }
                }
            }
        }
    }
}

/** SportsHub › Score alerts: a line at the top for a few seconds. Takes no focus, so it never gets in the way of the remote. */
@Composable
fun ScoreAlertBar(vm: SportsViewModel, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<ScoreAlert?>(null) }
    LaunchedEffect(Unit) { vm.alerts.collect { shown = it; kotlinx.coroutines.delay(8_000); shown = null; kotlinx.coroutines.delay(300) } }
    shown?.let { AlertLine(it, modifier) }
}

@Composable
internal fun AlertLine(a: ScoreAlert, modifier: Modifier = Modifier) {
    val g = a.game
    Row(modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE61A1C24)).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(when (a.kind) { AlertKind.START -> stringResource(R.string.sports_alert_started); AlertKind.END -> stringResource(R.string.sports_ev_fulltime); AlertKind.SCORE -> stringResource(R.string.sports_alert_score, a.side!!.short) },
            fontSize = 15.sp, fontWeight = FontWeight.Bold, color = LocalTheme.current.colors.accent, maxLines = 1)
        Badge(g.home.logo, 20.dp)
        Text(AnnotatedString(g.home.short + (if (a.kind == AlertKind.START) "  v  " else "  ${g.home.shortScore} – ${g.away.shortScore}  ") + g.away.short), fontSize = 15.sp, color = Color.White, maxLines = 1)
        Badge(g.away.logo, 20.dp)
        if (a.kind == AlertKind.SCORE) Text(g.detail, fontSize = 13.sp, color = LocalTheme.current.colors.muted, maxLines = 1)
    }
}
