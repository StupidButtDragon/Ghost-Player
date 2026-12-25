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

import org.imdtv.iptvtv.data.repo.RailEntry
import org.imdtv.iptvtv.data.repo.RailItem
import org.imdtv.iptvtv.ui.home.onNow
import org.imdtv.iptvtv.ui.home.progressOf

@Composable
internal fun title(e: RailEntry) = if (e.titleRes != 0) stringResource(e.titleRes) else e.title.ifEmpty { stringResource(R.string.live_uncategorised) }

/** The category open now; a tap lists them all, with a search box. */
@Composable
internal fun CategoryChip(live: LiveViewModel, modifier: Modifier = Modifier) {
    val rail by live.rail.collectAsState()
    val entry by live.entry.collectAsState()
    var open by remember { mutableStateOf(false) }
    val list = rail.orEmpty()
    val e = entry ?: return
    Chip(title(e) + (list.find { it.entry.key == e.key }?.let { "  ·  ${it.count}" } ?: ""), modifier = modifier, icon = R.drawable.ic_ph_down) { open = true }
    if (open) PickSheet(stringResource(R.string.phone_categories), list.map { row(it) }, list.indexOfFirst { it.entry.key == e.key }, { open = false }) { live.select(list[it].entry); open = false }
}

@Composable private fun row(i: RailItem) = title(i.entry) + "  ·  ${i.count}"

/** Live TV: the picture on top, the channels under it. A tap plays a channel up there; a tap on the picture fills the screen. */
@Composable
internal fun PhoneLive(live: LiveViewModel, onFull: (ChannelEntity) -> Unit, onPreviewFull: () -> Unit, onSearch: () -> Unit, onAdd: () -> Unit, playing: Boolean) {
    val channels by live.channels.collectAsState()
    val progs by live.programmes.collectAsState()
    val now by live.now.collectAsState()
    val previewingId by live.previewingId.collectAsState()
    val favs by live.favouriteIds.collectAsState()
    val has by live.hasChannels.collectAsState()
    val s by live.settings.collectAsState()
    val strip by live.strip.collectAsState()
    var find by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    val shown = remember(channels, find, strip) { if (find.isBlank()) channels else channels.filter { it.displayName(strip).contains(find.trim(), ignoreCase = true) } }
    val list = rememberLazyListState()
    val entry by live.entry.collectAsState()
    var lastKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(entry?.key) { val k = entry?.key; if (lastKey != null && lastKey != k) { find = ""; list.scrollToItem(0) }; lastKey = k }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 700.dp
        val card = @Composable { mod: Modifier -> PreviewCard(live, previewingId, now, playing, onPreviewFull, mod) }
        val rows = @Composable { mod: Modifier ->
            Column(mod) {
                Row(Modifier.padding(horizontal = EDGE, vertical = 10.dp)) { CategoryChip(live) }
                if (channels.size > 8 || find.isNotEmpty()) SearchBox(find, stringResource(R.string.phone_find_channel), Modifier.padding(horizontal = EDGE).padding(bottom = 8.dp)) { find = it }
                if (!has) Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Quiet(stringResource(R.string.live_no_channels))
                    BigButton(stringResource(R.string.set_b_add_playlist), onClick = onAdd)
                }
                LazyColumn(state = list, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown, key = { it.id }) { ch ->
                        ChannelLine(ch, onNow(progs, ch, now), now, on = ch.id == previewingId, fav = ch.id in favs, live = live, numbers = s.showChannelNumbers,
                            onStar = { live.toggleFavourite(ch) }, onLong = { menu = ch }) {
                            if (ch.id == previewingId) onPreviewFull() else { live.focused.value = ch; live.preview(ch); live.watched(ch) }
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
            PageBar(stringResource(R.string.set_b_live_tv)) { IconTap(R.drawable.ic_tab_search, stringResource(R.string.live_tab_search), onClick = onSearch) }
            if (wide) Row { rows(Modifier.weight(1f)); card(Modifier.weight(1f).padding(end = EDGE, top = 10.dp)) }
            else { card(Modifier.padding(horizontal = EDGE)); rows(Modifier.weight(1f)) }
        }
    }
    menu?.let { ChannelSheet(live, it, onFull = onFull) { menu = null } }
}

@Composable
private fun PreviewCard(live: LiveViewModel, id: Long?, now: Long, playing: Boolean, onFull: () -> Unit, modifier: Modifier) {
    val c = LocalTheme.current.colors
    val ch = remember(id) { live.previewing }
    val locked by live.lockedChannel.collectAsState()
    val strip by live.strip.collectAsState()
    val buffering by live.player.buffering.collectAsState()
    val radio = live.player.formats.collectAsState().value.radio
    val logos by live.logoSource.collectAsState()
    var failed by remember(id) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    LaunchedEffect(id) { live.player.errors.collect { e -> failed = e?.let { org.imdtv.iptvtv.player.playErrorText(context, it) } } }
    Column(modifier.fillMaxWidth().clip(CARD).background(Color(0xFF0A1113)).border(1.dp, Color(0x26FFFFFF), CARD).clickable(enabled = ch != null, onClickLabel = stringResource(R.string.phone_full_screen), onClick = onFull)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9), contentAlignment = Alignment.Center) {
            if (ch != null && playing) {
                Video(live.player, Modifier.fillMaxSize())
                if (radio) ChannelLogo(ch, logos, Modifier.size(140.dp, 80.dp), 16.sp)
                if (buffering && failed == null) Spinner(size = 30.dp)
                failed?.let { Text(stringResource(R.string.live_err_cant_play, ch.displayName(strip), it), fontSize = 14.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.background(Color(0xCC000000), CARD).padding(14.dp)) }
                Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFF3B3B)))
                    Text(stringResource(R.string.live_tab_live), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 6.dp))
                }
                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(38.dp).clip(CircleShape).background(Color(0xB3000000)), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_ph_full, size = 24.dp) }
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GhostScene(Modifier.height(110.dp))
                Text(locked?.let { stringResource(R.string.live_parental_locked, it.displayName(strip)) } ?: stringResource(R.string.phone_pick_channel), fontSize = 14.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp))
            }
        }
        if (ch != null) {
            val p by produceState<GuideProgramme?>(null, ch.id, now) { value = live.programmesNow(listOf(ch))[ch.id]?.firstOrNull { it.start <= now && now < it.stop } }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(ch.displayName(strip), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                p?.let { q ->
                    Text(q.title + "  ·  " + clockTime(q.start) + " – " + clockTime(q.stop), fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 7.dp))
                    Progress(progressOf(q, now))
                }
            }
        }
    }
}

@Composable
internal fun ChannelLine(ch: ChannelEntity, p: GuideProgramme?, now: Long, on: Boolean, fav: Boolean, live: LiveViewModel, numbers: Boolean = false, onStar: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    val strip by live.strip.collectAsState()
    val logos by live.logoSource.collectAsState()
    val name = remember(ch, strip) { ch.displayName(strip) }
    Row(Modifier.fillMaxWidth().clip(CARD).background(if (on) c.accent.copy(alpha = .2f) else VEIL).then(if (on) Modifier.border(1.5.dp, c.accent, CARD) else Modifier).tap(onLong, onClick = onClick).semantics { selected = on }
        .padding(start = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (numbers) (ch.customNumber ?: ch.number)?.let { Text("$it", fontSize = 12.sp, color = c.muted, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(end = 8.dp).widthIn(min = 22.dp)) }
        ChannelLogo(ch, logos, Modifier.size(56.dp, 40.dp), 10.sp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p != null) {
                Text(p.title, fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp, bottom = 5.dp))
                Progress(progressOf(p, now))
            }
        }
        IconTap(if (fav) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off, stringResource(if (fav) R.string.live_menu_fav_remove else R.string.live_menu_fav_add), size = 22.dp, tint = if (fav) Color(0xFFFFD54F) else Color(0x80FFFFFF), onClick = onStar)
    }
}

/** What can be done with a channel: held down in a list. */
@Composable
internal fun ChannelSheet(live: LiveViewModel, ch: ChannelEntity, onFull: (ChannelEntity) -> Unit, onDismiss: () -> Unit) {
    val strip by live.strip.collectAsState()
    val favs by live.favouriteIds.collectAsState()
    val recording by live.recordingOn.collectAsState()
    var list by remember { mutableStateOf<Boolean?>(null) } // true: catch-up, false: what's coming
    val nowOn by produceState<GuideProgramme?>(null, ch.id) { val t = System.currentTimeMillis(); value = live.programmesNow(listOf(ch))[ch.id]?.firstOrNull { it.start <= t && t < it.stop } }
    list?.let { return ScheduleSheet(live, ch, past = it, onFull = onFull, onDismiss = onDismiss) }
    Sheet(ch.displayName(strip), onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SheetRow(stringResource(R.string.set_b_watch), note = nowOn?.title, icon = R.drawable.ic_ph_play) { onDismiss(); onFull(ch) }
            if (ch.hasCatchUp) nowOn?.let { p -> SheetRow(stringResource(R.string.live_menu_from_start), icon = R.drawable.ic_ph_prev) { onDismiss(); live.playCatchUp(ch, p) } }
            SheetRow(stringResource(R.string.phone_whats_on), icon = R.drawable.ic_ph_guide) { list = false }
            if (ch.hasCatchUp) SheetRow(stringResource(R.string.live_menu_catchup), icon = R.drawable.ic_ph_prev) { list = true }
            val fav = ch.id in favs
            SheetRow(stringResource(if (fav) R.string.live_menu_fav_remove else R.string.live_menu_fav_add), icon = if (fav) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off) { live.toggleFavourite(ch); onDismiss() }
            SheetRow(stringResource(R.string.multi_add), icon = R.drawable.ic_ph_multi) { onDismiss(); live.multiWatch.tryEmit(ch) }
            if (recording) SheetRow(stringResource(R.string.live_menu_record_now), icon = R.drawable.ic_tab_recordings) { live.recordNow(ch); onDismiss() }
            SheetRow(stringResource(R.string.live_menu_hide), icon = R.drawable.ic_ph_close) { live.hide(ch); onDismiss() }
        }
    }
}

/** A channel's programmes: the next two days, or ([past]) what it still offers from before. */
@Composable
internal fun ScheduleSheet(live: LiveViewModel, ch: ChannelEntity, past: Boolean, onFull: (ChannelEntity) -> Unit, onDismiss: () -> Unit) {
    val strip by live.strip.collectAsState()
    val list by produceState<List<GuideProgramme>?>(null, ch.id, past) {
        val t = System.currentTimeMillis()
        value = if (past) live.catchUpProgrammes(ch) else live.programmesBetween(listOf(ch), t, t + 48 * 3_600_000L)[ch.id].orEmpty()
    }
    var open by remember { mutableStateOf<GuideProgramme?>(null) }
    open?.let { return ProgrammeSheet(live, ch, it, onFull) { open = null } }
    Sheet(ch.displayName(strip), onDismiss) {
        val l = list
        if (l == null) Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) }
        else if (l.isEmpty()) Quiet(stringResource(R.string.live_no_guide_info), Modifier.padding(4.dp))
        else LazyColumn(Modifier.weight(1f, fill = false)) {
            items(l.size) { i ->
                val p = l[i]
                val day = dayDate(p.start)
                if (i == 0 || dayDate(l[i - 1].start) != day) Text(day, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LocalTheme.current.colors.accent, modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp))
                SheetRow(p.title, note = clockTime(p.start) + " – " + clockTime(p.stop)) { if (past && p.stop <= System.currentTimeMillis()) { onDismiss(); live.playCatchUp(ch, p) } else open = p }
            }
        }
    }
}

/** A programme: what it is and what can be done with it, going by when it is on. */
@Composable
internal fun ProgrammeSheet(live: LiveViewModel, ch: ChannelEntity, p: GuideProgramme, onFull: (ChannelEntity) -> Unit, onDismiss: () -> Unit) {
    val strip by live.strip.collectAsState()
    val reminders by live.reminders.collectAsState()
    val marks by live.marks.collectAsState()
    val recording by live.recordingOn.collectAsState()
    val now = remember { System.currentTimeMillis() }
    val on = p.start <= now && now < p.stop
    val replay = ch.hasCatchUp && p.start <= now && p.start > now - (ch.archiveDays ?: 0) * 86_400_000L
    Sheet(p.title, onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(ch.displayName(strip) + "  ·  " + dayDate(p.start) + "  ·  " + clockTime(p.start) + " – " + clockTime(p.stop), fontSize = 14.sp, color = LocalTheme.current.colors.accent, modifier = Modifier.padding(horizontal = 20.dp))
            Text(p.desc?.takeIf { it.isNotBlank() } ?: stringResource(R.string.live_no_guide_info), fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFFD5DDDE), modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            if (on) SheetRow(stringResource(R.string.set_b_watch), icon = R.drawable.ic_ph_play) { onDismiss(); onFull(ch) }
            if (replay) SheetRow(stringResource(if (on) R.string.live_menu_from_start else R.string.live_menu_catchup), icon = R.drawable.ic_ph_prev) { onDismiss(); live.playCatchUp(ch, p) }
            if (p.start > now) {
                val set = (ch.id to p.start) in reminders
                SheetRow(stringResource(if (set) R.string.live_menu_cancel_reminder else R.string.live_menu_remind), icon = R.drawable.ic_ph_star_off) { if (set) live.cancelReminder(ch, p) else live.remind(ch, p); onDismiss() }
            }
            if (recording && p.stop > now) {
                val set = (ch.id to p.start) in marks
                SheetRow(stringResource(if (set) R.string.live_menu_cancel_recording else R.string.live_menu_record), icon = R.drawable.ic_tab_recordings) { if (set) live.cancelRecording(ch, p) else live.schedule(ch, p); onDismiss() }
            }
        }
    }
}
