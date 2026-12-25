package org.imdtv.iptvtv.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.data.repo.RailEntry
import org.imdtv.iptvtv.player.PlayerManager
import org.imdtv.iptvtv.ui.AppViewModel
import org.imdtv.iptvtv.ui.MULTI_MAX
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.home.onNow
import org.imdtv.iptvtv.ui.live.LiveViewModel
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** Tiles beside each other: whichever makes [n] pictures of 16:9 biggest on [w] x [h]. */
internal fun multiColumns(n: Int, w: Float, h: Float, gap: Float): Int = (1..maxOf(1, n)).maxByOrNull { cols -> tileWidth(n, cols, w, h, gap) } ?: 1

internal fun tileWidth(n: Int, cols: Int, w: Float, h: Float, gap: Float): Float {
    val rows = (n + cols - 1) / cols
    return minOf((w - gap * (cols - 1)) / cols, (h - gap * (rows - 1)) / rows * 16 / 9)
}

/** Up to four live channels at once, either way up: a tap gives a channel the sound, two taps the whole screen. */
@Composable
internal fun PhoneMulti(app: AppViewModel, live: LiveViewModel, onBack: () -> Unit, onFull: (ChannelEntity) -> Unit) {
    val channels by app.multi.collectAsState()
    val strip by live.strip.collectAsState()
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val onScreen = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    // The one added last, until another is tapped.
    var before by remember { mutableStateOf(channels.map { it.id }) }
    LaunchedEffect(channels) { val ids = channels.map { it.id }; (ids - before.toSet()).lastOrNull()?.let { chosen = it }; before = ids }
    val heard = channels.find { it.id == chosen } ?: channels.firstOrNull()
    val progs by produceState(emptyMap<Long, List<GuideProgramme>>(), channels) { while (true) { value = live.programmesNow(channels); kotlinx.coroutines.delay(60_000) } }
    val now = System.currentTimeMillis()
    val gap = 6.dp

    Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        PageBar(stringResource(R.string.home_row_multiview), onBack)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            val n = channels.size
            val cols = multiColumns(n, maxWidth.value, maxHeight.value, gap.value)
            val tw = tileWidth(n, cols, maxWidth.value, maxHeight.value, gap.value); val th = tw * 9 / 16
            val rows = (n + cols - 1) / cols
            val left = (maxWidth.value - tw * cols - gap.value * (cols - 1)) / 2; val top = (maxHeight.value - th * rows - gap.value * (rows - 1)) / 2
            if (n == 0) Quiet(stringResource(R.string.multi_create_sub, MULTI_MAX))
            // Placed, not in rows: a tile keeps its picture when the others move or the phone turns.
            Box(Modifier.fillMaxSize()) {
                channels.forEachIndexed { i, ch ->
                    key(ch.id) {
                        PhoneTile(ch, app.tilePlayer(ch.id, live::tilePlayer), ch.displayName(strip), onNow(progs, ch, now)?.title, live, onScreen, sound = ch.id == heard?.id,
                            Modifier.offset((left + i % cols * (tw + gap.value)).dp, (top + i / cols * (th + gap.value)).dp).size(tw.dp, th.dp), onTap = { chosen = ch.id }, onDouble = { onFull(ch) })
                    }
                }
            }
        }
        if (channels.isNotEmpty()) Text(stringResource(R.string.multi_phone_hint), fontSize = 12.sp, color = LocalTheme.current.colors.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (channels.size < MULTI_MAX) Chip(stringResource(R.string.multi_add_tile), selected = true) { app.multiPickerOpen = true }
            heard?.let { ch ->
                Chip(stringResource(R.string.phone_full_screen)) { onFull(ch) }
                Chip(stringResource(R.string.multi_remove)) { app.multiPickerOpen = channels.size == 1; app.removeFromMulti(ch) }
            }
        }
    }
    if (app.multiPickerOpen) AddSheet(live, channels) { ch ->
        app.multiPickerOpen = false
        if (ch != null) app.addToMulti(ch) else if (app.multi.value.isEmpty()) onBack()
    }
}

@Composable
private fun PhoneTile(ch: ChannelEntity, pm: PlayerManager, name: String, programme: String?, live: LiveViewModel, onScreen: Boolean, sound: Boolean, modifier: Modifier, onTap: () -> Unit, onDouble: () -> Unit) {
    val c = LocalTheme.current.colors
    val context = LocalContext.current
    DisposableEffect(pm) { onDispose { runCatching { pm.player.volume = 0f } } } // the app lets the player go
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(onScreen) {
        if (!onScreen) return@LaunchedEffect pm.stop()
        problem = null
        if (!live.playInTile(pm, ch)) problem = context.getString(R.string.multi_locked)
    }
    LaunchedEffect(pm) { pm.errors.collect { e -> problem = e?.let { org.imdtv.iptvtv.player.playErrorText(context, it) } } }
    LaunchedEffect(sound) { pm.player.volume = if (sound) 1f else 0f }
    val buffering by pm.buffering.collectAsState()
    val tap by rememberUpdatedState(onTap); val double by rememberUpdatedState(onDouble)
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.clip(shape).background(Color(0xFF111111)).then(if (sound) Modifier.border(2.5.dp, c.accent, shape) else Modifier).padding(if (sound) 2.5.dp else 0.dp)
        .semantics(mergeDescendants = true) { contentDescription = name; selected = sound; onClick { tap(); true } }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { double() }) { tap() } }) {
        Video(pm, Modifier.fillMaxSize())
        if (buffering && problem == null) Spinner(Modifier.align(Alignment.Center), 28.dp, Color.White)
        problem?.let { Text(it, fontSize = 12.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(12.dp)) }
        Row(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (sound) Glyph(R.drawable.ic_ph_volume, size = 14.dp, tint = c.accent)
            Text(name + (programme?.let { " · $it" } ?: ""), fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A category's channels to add one from; [onDone] gets it, or null when closed. */
@Composable
private fun AddSheet(live: LiveViewModel, already: List<ChannelEntity>, onDone: (ChannelEntity?) -> Unit) {
    val rail = live.rail.collectAsState().value.orEmpty().filter { it.entry != RailEntry.CatchUp }
    val open by live.entry.collectAsState()
    var key by rememberSaveable { mutableStateOf<String?>(null) }
    val at = (rail.find { it.entry.key == key } ?: rail.find { it.entry.key == open?.key } ?: rail.firstOrNull())?.entry
    var choosing by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf("") }
    val list by produceState<List<ChannelEntity>?>(null, at?.key) { value = null; at?.let { e -> live.railChannels(e).collect { value = it } } ?: run { value = emptyList() } }
    val strip by live.strip.collectAsState()
    val now = System.currentTimeMillis()
    val progs by produceState(emptyMap<Long, List<GuideProgramme>>(), list) { value = live.programmesNow(list.orEmpty().take(300)) }
    val used = remember(already) { already.mapTo(HashSet()) { it.id } }
    val shown = remember(list, find, strip, used) { list?.filter { it.id !in used && (find.isBlank() || it.displayName(strip).contains(find.trim(), ignoreCase = true)) } }
    if (choosing) return PickSheet(stringResource(R.string.phone_categories), rail.map { title(it.entry) }, rail.indexOfFirst { it.entry.key == at?.key }, { choosing = false }) { key = rail[it].entry.key; find = ""; choosing = false }
    Sheet(stringResource(R.string.multi_add_tile), { onDone(null) }, high = true) {
        if (at != null) Chip(title(at), modifier = Modifier.padding(horizontal = 16.dp), icon = R.drawable.ic_ph_down) { choosing = true }
        SearchBox(find, stringResource(R.string.live_tab_search), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { find = it }
        val l = shown
        if (l == null) Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) }
        else if (l.isEmpty()) Quiet(stringResource(R.string.multi_none))
        else LazyColumn(Modifier.weight(1f, fill = false)) { items(l, key = { it.id }) { ch -> SheetRow(ch.displayName(strip), note = onNow(progs, ch, now)?.title) { onDone(ch) } } }
    }
}
