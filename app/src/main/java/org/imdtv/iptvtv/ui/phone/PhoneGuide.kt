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

private const val MIN = 60_000L
private const val HALF = 30 * MIN
/** A minute's width in the guide. */
private const val DP_MIN = 4f
private val LEFT = 84.dp
private val LINE = 62.dp

/** The hours the guide's page for [day] (a midnight) covers: today from an hour ago, so what's on now shows from its start. */
internal fun guideHours(day: Long, now: Long): Pair<Long, Long> =
    if (now in day until day + 24 * 3_600_000L) (now - now % HALF - 2 * HALF).let { it to maxOf(day + 24 * 3_600_000L, it + 8 * 3_600_000L) } else day to day + 24 * 3_600_000L

/** The TV guide: channels down the side, time along the top; a finger moves both. A tap on a programme says what it is. */
@Composable
internal fun PhoneGuide(live: LiveViewModel, onFull: (ChannelEntity) -> Unit, onSearch: () -> Unit, onSoon: () -> Unit) {
    val c = LocalTheme.current.colors
    val channels by live.channels.collectAsState()
    val now by live.now.collectAsState()
    val strip by live.strip.collectAsState()
    val logos by live.logoSource.collectAsState()
    val updating by live.guideUpdating.collectAsState()
    val reminders by live.reminders.collectAsState()
    val marks by live.marks.collectAsState()
    val days by produceState(emptyList<Long>(), channels) { value = live.guideDays() }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    val day = days.getOrNull(picked) ?: days.firstOrNull() ?: java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val (from, to) = remember(day) { guideHours(day, System.currentTimeMillis()) }
    val density = LocalDensity.current
    val pxMin = with(density) { DP_MIN.dp.toPx() }
    val today = now in from until to
    fun at(t: Long) = ((t - from) / MIN * pxMin).toInt()
    // Today opens on now (with a little of before); another day on its evening-to-be: the same time of day.
    val scroll = remember(day) { ScrollState((if (today) at(now) - (24 * pxMin).toInt() else at(day + (now - java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()))).coerceAtLeast(0)) }
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Pair<ChannelEntity, GuideProgramme>?>(null) }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    val cache = remember(day, updating) { mutableStateMapOf<Long, List<GuideProgramme>>() }
    val rows = rememberLazyListState()
    val width = (((to - from) / MIN) * DP_MIN).dp
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.live_tv_guide)) { IconTap(R.drawable.ic_soon, stringResource(R.string.soon_title), onClick = onSoon); IconTap(R.drawable.ic_tab_search, stringResource(R.string.live_tab_search), onClick = onSearch) }
        Row(Modifier.padding(horizontal = EDGE, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryChip(live, Modifier.weight(1f, fill = false))
            if (today) Chip(stringResource(R.string.epg_now)) { scope.launch { scroll.animateScrollTo((at(System.currentTimeMillis()) - 24 * pxMin).toInt().coerceAtLeast(0)) } }
            if (updating) Spinner(size = 20.dp)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(days.size) { i -> Chip(if (i == 0) stringResource(R.string.live_today) else dayDate(days[i]), selected = i == picked) { picked = i } }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val seen = with(density) { (maxWidth - LEFT).toPx() }
            // Which stretch of time is drawn: moves half a screen at a time, so a finger's every pixel doesn't redraw the rows.
            val step by remember(scroll, seen) { derivedStateOf { (scroll.value / (seen / 2)).toInt() } }
            val drawnFrom = from + ((step - 1) * seen / 2 / pxMin * MIN).toLong()
            val drawnTo = from + ((step + 4) * seen / 2 / pxMin * MIN).toLong()
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.height(28.dp)) {
                    Spacer(Modifier.width(LEFT))
                    Box(Modifier.weight(1f).horizontalScroll(scroll)) { Box(Modifier.size(width, 28.dp)) {
                        for (t in from until to step HALF) if (t + HALF > drawnFrom && t < drawnTo) Text(clockTime(t), fontSize = 12.sp, color = c.muted, maxLines = 1, modifier = Modifier.offset { IntOffset(at(t), 0) }.padding(start = 4.dp, top = 5.dp))
                        if (today) Box(Modifier.offset { IntOffset(at(now) - 3.dp.roundToPx(), 0) }.align(Alignment.BottomStart).size(8.dp).clip(CircleShape).background(Color(0xFFFF5252)))
                    } }
                }
                if (channels.isEmpty()) Quiet(stringResource(R.string.live_no_channels))
                LazyColumn(state = rows, contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(channels, key = { it.id }) { ch ->
                        LaunchedEffect(ch.id, cache) { if (ch.id !in cache) { delay(60); cache[ch.id] = live.programmesBetween(listOf(ch), from, to)[ch.id].orEmpty() } } // flung past: not looked up
                        val progs = cache[ch.id]
                        Row(Modifier.height(LINE)) {
                            Column(Modifier.width(LEFT).fillMaxHeight().padding(start = 6.dp, end = 4.dp).clip(RoundedCornerShape(10.dp)).background(VEIL).tap({ menu = ch }) { onFull(ch) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                ChannelLogo(ch, logos, Modifier.size(52.dp, 30.dp), 9.sp)
                                Text(ch.displayName(strip), fontSize = 10.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                            }
                            Box(Modifier.weight(1f).horizontalScroll(scroll)) { Box(Modifier.width(width).fillMaxHeight()) {
                                if (progs != null && progs.isEmpty()) Text(stringResource(R.string.live_no_guide_info), fontSize = 13.sp, color = c.muted, maxLines = 1, modifier = Modifier.offset { IntOffset(scroll.value, 0) }.padding(start = 10.dp, top = 20.dp))
                                progs?.forEach { p ->
                                    if (p.stop <= drawnFrom || p.start >= drawnTo || p.stop <= from || p.start >= to) return@forEach
                                    val x = at(maxOf(p.start, from)); val end = at(minOf(p.stop, to))
                                    val on = p.start <= now && now < p.stop
                                    key(p.start) { Box(Modifier.offset { IntOffset(x, 0) }.width(with(density) { (end - x).toDp() }).fillMaxHeight().padding(end = 3.dp).clip(RoundedCornerShape(8.dp))
                                        .background(if (on) c.accent.copy(alpha = .26f) else VEIL).clickable { open = ch to p }) {
                                        // The title of a programme that started off the left edge follows the finger, so it can still be read.
                                        Column(Modifier.offset { IntOffset((scroll.value - x).coerceIn(0, (end - x - 70.dp.roundToPx()).coerceAtLeast(0)), 0) }.padding(horizontal = 8.dp, vertical = 9.dp)) {
                                            Text((if ((ch.id to p.start) in marks) "● " else if ((ch.id to p.start) in reminders) "◷ " else "") + p.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (p.stop <= now) c.muted else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(clockTime(p.start) + " – " + clockTime(p.stop), fontSize = 11.sp, color = c.muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                                        }
                                    } }
                                }
                                if (today) Box(Modifier.offset { IntOffset(at(now), 0) }.width(2.dp).fillMaxHeight().background(Color(0xFFFF5252)))
                            } }
                        }
                    }
                }
            }
        }
    }
    open?.let { (ch, p) -> ProgrammeSheet(live, ch, p, onFull) { open = null } }
    menu?.let { ChannelSheet(live, it, onFull) { menu = null } }
}
