package org.imdtv.iptvtv.ui.soon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.search.GuideHit
import org.imdtv.iptvtv.data.search.SoonHit
import org.imdtv.iptvtv.data.search.isSoon
import org.imdtv.iptvtv.ui.ChannelLogo
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.LocalTitleScale
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.clockTime
import org.imdtv.iptvtv.ui.live.GuideMenu
import org.imdtv.iptvtv.ui.live.GuideMenus
import org.imdtv.iptvtv.ui.live.GuideState
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.onLongOk
import org.imdtv.iptvtv.ui.search.SearchViewModel
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeBackground

/** "Started 5 min ago", "Starting now", "In 12 min", "In 1 h 20 min". */
@Composable
internal fun soonWhen(start: Long, now: Long): String {
    val min = Math.floorDiv(start - now + 30_000, 60_000L).toInt()
    return when {
        min < 0 -> stringResource(R.string.soon_started, -min)
        min == 0 -> stringResource(R.string.soon_now)
        else -> stringResource(R.string.soon_in, org.imdtv.iptvtv.ui.duration(min * 60_000L))
    }
}

/** Names a card between visits, so coming back from the player lands on it. */
internal fun SoonHit.key(): String = "${hit.ch.id}:${hit.p.start}:${hit.p.title}"

/** On Soon: what just started or starts within two hours on every channel, a row per kind. OK plays what's on, and offers Remind Me and Record for what isn't yet. */
@Composable
fun OnSoonScreen(vm: SearchViewModel, live: LiveViewModel, onWatch: (ChannelEntity) -> Unit) {
    val colors = LocalTheme.current.colors
    val loaded by vm.soon.collectAsState()
    val now by live.now.collectAsState()
    val strip by vm.strip.collectAsState()
    LaunchedEffect(Unit) { vm.pollSoon() }
    val rows = remember(loaded, now) { loaded?.map { r -> r.copy(hits = r.hits.filter { isSoon(it.hit, now) }) }?.filter { it.hits.isNotEmpty() } }
    val menus = remember(live) { GuideState(live, 0, LazyListState(), false, previews = false) }
    GuideMenus(live, menus)
    fun open(h: GuideHit) { if (h.p.start <= System.currentTimeMillis()) onWatch(h.ch) else menus.menu = GuideMenu.Programme(h.ch, h.p) }

    val first = remember { FocusRequester() }
    val back = remember { vm.soonAt }
    val at = rows?.indexOfFirst { r -> r.hits.any { it.key() == back } }?.takeIf { it >= 0 } ?: 0
    val target = rows?.getOrNull(at)?.hits?.let { l -> (l.find { it.key() == back } ?: l.first()).key() }
    val col = rememberLazyListState()
    // Once, when the rows first show: later updates mustn't move the highlight.
    val ready = rows?.isNotEmpty() == true
    LaunchedEffect(ready) { if (ready) { col.scrollToItem(at); withFrameNanos { }; withFrameNanos { }; runCatching { first.requestFocus() } } }

    Column(Modifier.fillMaxSize().themeBackground(colors.vodBg).padding(start = 24.dp, top = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 24.dp), verticalAlignment = Alignment.Bottom) {
            Text(stringResource(R.string.soon_title), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(stringResource(R.string.soon_sub), fontSize = 13.sp, color = colors.muted, modifier = Modifier.weight(1f).padding(start = 14.dp, bottom = 4.dp))
            Text(clockTime(now), fontSize = 18.sp, color = Color.White)
        }
        Box(Modifier.padding(top = 10.dp).fillMaxSize()) {
            when {
                rows == null -> Spinner(Modifier.align(Alignment.Center), 28.dp)
                rows.isEmpty() -> Text(stringResource(R.string.soon_none), fontSize = 15.sp, color = colors.muted, modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn(state = col, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(rows, key = { it.kind }) { r ->
                        Column {
                            Text(stringResource(r.kind.titleRes) + "  " + r.hits.size, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(bottom = 6.dp))
                            val start = remember { r.hits.indexOfFirst { it.key() == target }.coerceAtLeast(0) }
                            LazyRow(state = rememberLazyListState(start), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 24.dp)) {
                                itemsIndexed(r.hits, key = { _, h -> h.key() }) { _, h ->
                                    SoonCard(h, h.hit.ch.displayName(strip), now, vm, (if (h.key() == target) Modifier.focusRequester(first) else Modifier)
                                        .onLongOk { menus.menu = GuideMenu.Channel(h.hit.ch) }) { vm.soonAt = h.key(); open(h.hit) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoonCard(h: SoonHit, channel: String, now: Long, vm: SearchViewModel, modifier: Modifier, onClick: () -> Unit) {
    val logos by vm.logoSource.collectAsState()
    val p = h.hit.p
    FocusBox(onClick = onClick, modifier = modifier) { f ->
        val muted = if (f) Color(0xFF555555) else LocalTheme.current.colors.muted
        Column(Modifier.width(250.dp).clip(RoundedCornerShape(10.dp)).background(if (f) Color.White else Color(0x1FFFFFFF))
            .border(2.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(10.dp)).padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(soonWhen(p.start, now), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (f) Color.Black else LocalTheme.current.colors.accent, maxLines = 1, modifier = Modifier.weight(1f))
                Text(clockTime(p.start), fontSize = 12.sp, color = muted, maxLines = 1)
            }
            Text(p.title, fontSize = 14.sp * LocalTitleScale.current, lineHeight = 17.sp * LocalTitleScale.current, fontWeight = FontWeight.Medium, color = if (f) Color.Black else Color.White, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp, 24.dp).clip(RoundedCornerShape(4.dp)).background(LocalTheme.current.colors.vodCard).padding(2.dp)) { ChannelLogo(h.hit.ch, logos, Modifier.fillMaxSize(), fontSize = 9.sp) }
                Text(channel + if (h.also > 0) "  +${h.also}" else "", fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}
