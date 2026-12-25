@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
package tv.ghostcable.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.data.model.Category
import org.imdtv.iptvtv.data.model.Channel
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.model.Movie
import org.imdtv.iptvtv.data.model.Series

/** The time, kept current for "now" and the progress bars. */
val LocalNow = compositionLocalOf { 0L }

@Composable
fun Shell(app: App, onClose: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    CompositionLocalProvider(LocalNow provides now) {
        Box(Modifier.fillMaxSize().background(C.backdrop)) {
            when {
                app.theatre && app.playing != null -> Theatre(app)
                app.config.playlists.isEmpty() || app.adding || app.editing != null -> PlaylistForm(app)
                else -> Row(Modifier.fillMaxSize()) { Rail(app); Box(Modifier.weight(1f).fillMaxHeight()) { PageContent(app) } }
            }
            app.ask?.let { QualityWindow(it) { app.ask = null } }
            app.notice?.let { Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (app.theatre) 130.dp else 26.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xF20E2A30)).border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(20.dp, 13.dp)) { T(it, weight = FontWeight.Medium, lines = 3) } }
            if (app.closing) CloseWindow(app, onClose)
        }
    }
}

@Composable
private fun Rail(app: App) = Column(Modifier.width(92.dp).fillMaxHeight().background(C.panel).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Image(painterResource("mark.png"), "Ghost Cable TV", Modifier.size(62.dp)); Spacer(Modifier.height(16.dp))
    @Composable fun tab(p: Page, icon: ImageVector, name: String) {
        val on = app.page == p
        Column(Modifier.padding(vertical = 2.dp).size(82.dp, 60.dp).pressable(on, 12.dp) {
            // A film goes on only in the big player; a channel keeps playing small, on Live TV.
            if (p != Page.LIVE && app.playing != null) app.stop()
            if (on) app.closeDetail(); app.page = p
        }, Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(24.dp), if (on) C.accent else C.muted); Spacer(Modifier.height(4.dp)); T(name, size = 12.sp, color = if (on) C.text else C.muted)
        }
    }
    tab(Page.LIVE, Icons.Filled.LiveTv, "Live TV"); tab(Page.GUIDE, Icons.Filled.CalendarViewDay, "Guide")
    tab(Page.SPORTS, Icons.Filled.EmojiEvents, "Sports")
    tab(Page.MOVIES, Icons.Filled.Movie, "Movies"); tab(Page.SERIES, Icons.Filled.VideoLibrary, "Series")
    tab(Page.RECORDINGS, Icons.Filled.FiberSmartRecord, "Recordings")
    Spacer(Modifier.weight(1f)); tab(Page.SETTINGS, Icons.Filled.Settings, "Settings")
}

@Composable
private fun PageContent(app: App) {
    val c = app.catalogue
    if (app.page == Page.SETTINGS) return SettingsPage(app)
    if (app.page == Page.RECORDINGS) return RecordingsPage(app)
    if (c == null) return if (app.step != null) Hint(app.step!!, "Big playlists can take a minute.", busy = true)
        else Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            T("The playlist didn't load", size = 18.sp, weight = FontWeight.SemiBold); Spacer(Modifier.height(8.dp)); T(app.problem.orEmpty(), Modifier.widthIn(max = 480.dp), color = C.muted, lines = 4); Spacer(Modifier.height(16.dp))
            Btn("Try again") { app.config.active?.let(app::choose) }; Spacer(Modifier.height(8.dp)); Btn("Playlists", main = false) { app.page = Page.SETTINGS }
        }
    when (app.page) {
        Page.LIVE -> LivePage(app, c); Page.GUIDE -> GuidePage(app, c); Page.SPORTS -> SportsPage(app); Page.MOVIES -> if (app.movie != null) MoviePage(app) else MoviesPage(app, c)
        Page.SERIES -> if (app.show != null) ShowPage(app) else SeriesPage(app, c); else -> {}
    }
}

@Composable
internal fun Search(value: String, hint: String, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, modifier.height(52.dp), singleLine = true, placeholder = { Text(hint, color = C.muted, fontSize = 14.sp) }, leadingIcon = { Icon(Icons.Filled.Search, null, tint = C.muted) },
        trailingIcon = if (value.isEmpty()) null else ({ IconBtn(Icons.Filled.Close, "Clear", size = 18.dp) { onChange("") } }), shape = RoundedCornerShape(12.dp))

@Composable
internal fun Bar(state: LazyListState, modifier: Modifier) = VerticalScrollbar(rememberScrollbarAdapter(state), modifier, style = bar)
private val bar = ScrollbarStyle(40.dp, 8.dp, RoundedCornerShape(4.dp), 200, C.line, C.accent)

@Composable
private fun Categories(list: List<Category>, chosen: String, counts: Map<String?, Int>, total: Int, favourites: Int?, onChoose: (String) -> Unit) = Box(Modifier.width(230.dp).fillMaxHeight()) {
    val state = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state) {
        @Composable fun line(id: String, name: String, n: Int) = Row(Modifier.fillMaxWidth().height(40.dp).pressable(id == chosen) { onChoose(id) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            T(name, Modifier.weight(1f), 13.5.sp, weight = if (id == chosen) FontWeight.SemiBold else FontWeight.Normal); T("$n", Modifier.padding(start = 8.dp), 11.sp, C.muted)
        }
        item { line(ALL, "All", total) }
        if (favourites != null) item { line(FAVOURITES, "Favourites", favourites) }
        items(list) { line(it.remoteId, it.name, counts[it.remoteId] ?: 0) }
    }
    Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
}

/** [items] whose name has every word of [text], off the UI thread as lists can hold 100,000. */
@Composable
private fun <X> found(items: List<X>, text: String, name: (X) -> String): List<X> {
    val r by produceState(items, items, text) {
        val words = text.trim().split(' ').filter { it.isNotEmpty() }
        value = if (words.isEmpty()) items else { delay(150); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { items.filter { i -> val n = name(i); words.all { n.contains(it, true) } } } }
    }
    return if (text.isBlank()) items else r
}

@Composable
private fun LivePage(app: App, c: Catalogue) {
    var text by remember { mutableStateOf("") }
    val counts = remember(c) { c.channels.groupingBy { it.categoryRemoteId }.eachCount() }
    val inCategory = remember(c, app.liveCategory, if (app.liveCategory == FAVOURITES) app.config.favourites else null) { app.channelsIn(app.liveCategory) }
    val list = found(if (text.isBlank()) inCategory else c.channels, text) { it.name }
    val favourites = remember(c, app.config.favourites) { app.channelsIn(FAVOURITES).size }
    Row(Modifier.fillMaxSize().padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Categories(c.liveCategories, if (text.isBlank()) app.liveCategory else "", counts, c.channels.size, favourites) { text = ""; app.liveCategory = it }
        Column(Modifier.weight(1f)) {
            Search(text, "Search all channels") { text = it }; Spacer(Modifier.height(10.dp))
            if (list.isEmpty()) Hint(if (text.isNotBlank()) "Nothing found" else "No channels here", if (app.liveCategory == FAVOURITES) "Use the star beside a channel to add it to Favourites." else "Try another category or search.")
            else Box {
                val state = rememberLazyListState()
                LaunchedEffect(app.liveCategory) { state.scrollToItem(0) }
                LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) { items(list, key = { it.remoteId }) { ChannelRow(app, it) } }
                Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        Column(Modifier.width(400.dp).fillMaxHeight()) { Preview(app) }
    }
}

@Composable
private fun ChannelRow(app: App, c: Channel) {
    if (isDivider(c)) return Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) { T(c.name.trim(' ', '#'), color = C.accent, weight = FontWeight.SemiBold) }
    val now = LocalNow.current; val on = app.guide?.at(c, now)
    Row(Modifier.fillMaxWidth().height(58.dp).pressable(app.playing?.channel?.remoteId == c.remoteId, idle = C.cell) { app.watch(c, full = app.playing?.channel?.remoteId == c.remoteId) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Picture(c.logo, c.name, Modifier.size(54.dp, 40.dp), fit = true, small = true); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(c.name, weight = FontWeight.Medium)
            if (on != null) { Spacer(Modifier.height(2.dp)); T(on.title, size = 12.sp, color = C.muted); Spacer(Modifier.height(4.dp)); Progress((now - on.start).toFloat() / (on.stop - on.start)) }
        }
        val fav = app.isFavourite(c)
        IconBtn(if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder, if (fav) "Remove from Favourites" else "Add to Favourites", tint = if (fav) C.accent else C.muted, size = 20.dp) { app.favourite(c) }
    }
}

@Composable
internal fun Progress(part: Float, modifier: Modifier = Modifier.fillMaxWidth()) = Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(C.line)) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(C.accent)) }

@Composable
private fun ColumnScope.Preview(app: App) {
    val c = app.playing?.channel; val now = LocalNow.current
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp)).background(Color.Black).clickable(enabled = c != null) { app.theatre = true }, Alignment.Center) {
        if (c == null) Image(painterResource("mark.png"), null, Modifier.size(130.dp), alpha = .5f) else Screen(app)
    }
    Spacer(Modifier.height(12.dp))
    if (c == null) { app.problem?.let { T(it, color = C.bad, lines = 4) } ?: T("Choose a channel to watch it here. Click it again for the full window.", color = C.muted, lines = 3); return }
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(c.name, Modifier.weight(1f), 17.sp, weight = FontWeight.SemiBold)
        IconBtn(if (app.player.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Mute", size = 20.dp) { app.player.mute() }
        app.isRecording(c).let { rec -> IconBtn(if (rec) Icons.Filled.StopCircle else Icons.Filled.FiberManualRecord, if (rec) "Stop recording" else "Record", tint = if (rec) C.record else C.text, size = 20.dp) { app.recordNow(c) } }
        IconBtn(Icons.Filled.Stop, "Stop", size = 20.dp) { app.stop() }; IconBtn(Icons.Filled.OpenInFull, "Full window", size = 20.dp) { app.theatre = true }
    }
    val day = remember(app.guide, c, now) { app.guide?.day(c).orEmpty().filter { it.stop > now } }
    if (day.isEmpty()) T(if (app.guideLoading) "Loading the guide…" else "No guide for this channel", color = C.muted)
    else LazyColumn(Modifier.weight(1f)) {
        items(day.take(30)) { p ->
            val on = p.start <= now
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row { T(clock(p.start), Modifier.width(76.dp), 13.sp, if (on) C.accent else C.muted); T(p.title, size = 13.5.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, lines = 2) }
                if (on && p.about != null) T(p.about, Modifier.padding(start = 76.dp, top = 4.dp), 12.sp, C.muted, lines = 5)
            }
        }
    }
}

/** What can be done with [p] on [ch]: watch it, from the start or from the past, and record it. */
@Composable
internal fun ProgrammeButtons(app: App, ch: Channel, p: Programme) {
    val now = LocalNow.current; val past = ch.archiveDays?.let { now - p.start < it * 86_400_000L } == true
    if (p.stop <= now) {
        if (past) { Btn("Watch", icon = Icons.Filled.PlayArrow) { app.watchPast(ch, p) }; Btn("Save to this PC", main = false, icon = Icons.Filled.Download) { app.record(ch, p.title, p.start, p.stop) } }
        else T("Over", color = C.muted)
        return
    }
    if (p.start <= now) { Btn("Watch channel", icon = Icons.Filled.PlayArrow) { app.watch(ch, full = true) }; if (past) Btn("From the start", main = false, icon = Icons.Filled.Replay) { app.watchPast(ch, p) } }
    val rec = app.recording(ch, p.start, p.stop)
    if (rec == null) Btn("Record", main = false, icon = Icons.Filled.FiberManualRecord) { app.record(ch, p.title, p.start, p.stop) } else Btn(if (rec.state == RecState.RUNNING) "Stop recording" else "Don't record", main = false, icon = Icons.Filled.StopCircle) { app.recorder.stop(rec.id) }
}

@Composable
internal fun Chip(name: String, on: Boolean, onClick: () -> Unit) = Box(Modifier.pressable(on, 18.dp, C.cell, onClick).padding(14.dp, 7.dp)) { T(name, size = 13.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Medium) }
internal fun dayOf(ms: Long): java.time.LocalDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
internal fun dayName(d: java.time.LocalDate): String = when (d.toEpochDay() - java.time.LocalDate.now().toEpochDay()) { 0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; else -> java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH).format(d) }

/** A small window in the middle; clicking beside it is [onAway]. */
@Composable
internal fun Popup(wide: androidx.compose.ui.unit.Dp, onAway: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xB3000000)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onAway), Alignment.Center) {
    Column(Modifier.width(wide).clip(RoundedCornerShape(20.dp)).background(Color(0xFF0C262B)).border(1.dp, C.line, RoundedCornerShape(20.dp)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.padding(26.dp), content = content)
}

@Composable
private fun CloseWindow(app: App, onClose: () -> Unit) = Popup(500.dp, { app.closing = false }) {
    val n = app.recorder.running.size
    T(if (n > 0) "A recording is running" else "A recording is coming up", size = 20.sp, weight = FontWeight.Bold)
    T(if (n > 0) "Closing the app ends it. What's saved so far is kept." else "The app records only while it's open. You can minimise it instead.", Modifier.padding(top = 8.dp, bottom = 20.dp), color = C.muted, lines = 3)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Keep it open") { app.closing = false }; Btn("Close anyway", main = false, onClick = onClose) }
}

@Composable
private fun RecordingsPage(app: App) = Column(Modifier.fillMaxSize().padding(24.dp)) {
    val now = LocalNow.current; var deleting by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T("Recordings", size = 26.sp, weight = FontWeight.Bold); T("Saved in ${app.recordFolder().path}", Modifier.padding(top = 2.dp), 12.5.sp, C.muted) }
        Btn("Open folder", main = false, icon = Icons.Filled.FolderOpen) { runCatching { java.awt.Desktop.getDesktop().open(app.recordFolder().apply { mkdirs() }) }.onFailure { app.say("The folder couldn't be opened.") } }
        Spacer(Modifier.width(8.dp)); Btn("Change folder", main = false) { chooseFolder(app.recordFolder())?.let { f -> app.set { it.copy(recordTo = f.path) } } }
    }
    Spacer(Modifier.height(16.dp)); val all = app.config.recordings
    if (all.isEmpty()) return@Column Hint("No recordings yet", "Click a programme in the Guide and choose Record, or press the round button while watching a channel. The app must stay open while it records.")
    val state = rememberLazyListState()
    val waiting = all.filter { it.state == RecState.RUNNING || it.state == RecState.PLANNED }.sortedBy { it.start }; val saved = all.filter { it !in waiting }.sortedByDescending { it.start }
    Box { LazyColumn(Modifier.fillMaxSize().padding(end = 14.dp), state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((name, l) in listOf("Now and coming up" to waiting, "Saved" to saved)) if (l.isNotEmpty()) {
            item(name) { T(name, Modifier.padding(top = 8.dp, bottom = 4.dp), 16.sp, weight = FontWeight.SemiBold) }
            items(l, key = { it.id }) { r ->
                val ready = r.file != null && r.state != RecState.RUNNING
                Row(Modifier.fillMaxWidth().pressable(idle = C.cell) { if (ready) app.play(r) }.padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picture(r.logo, r.channel, Modifier.size(54.dp, 40.dp), fit = true, small = true); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(r.title, size = 15.sp, weight = FontWeight.SemiBold); T("${r.channel} · ${dayName(dayOf(r.start))}, ${clock(r.start)} – ${clock(r.stop)}", Modifier.padding(top = 2.dp), 12.5.sp, C.muted)
                        val bytes = app.recorder.sizes[r.id] ?: r.size
                        val line = when (r.state) { RecState.RUNNING -> if (r.past) "Saving, ${megabytes(bytes)}" else "Recording, ${megabytes(bytes)}"; RecState.PLANNED -> if (r.start <= now) "Starting…" else "Will record"
                            RecState.DONE -> megabytes(bytes); RecState.CUT -> "Not whole, ${megabytes(bytes)}. ${r.note.orEmpty()}"; RecState.FAILED -> "Failed. ${r.note.orEmpty()}"; RecState.MISSED -> "Missed. ${r.note.orEmpty()}" }
                        T(line, Modifier.padding(top = 2.dp), 12.5.sp, when (r.state) { RecState.RUNNING -> C.record; RecState.FAILED, RecState.MISSED -> C.bad; else -> C.muted }, lines = 2)
                    }
                    when {
                        r.state == RecState.RUNNING -> Btn("Stop", main = false, icon = Icons.Filled.StopCircle) { app.recorder.stop(r.id) }
                        r.state == RecState.PLANNED -> Btn("Don't record", main = false) { app.recorder.stop(r.id) }
                        deleting == r.id -> { Btn("Delete") { deleting = null; app.recorder.delete(r.id) }; Spacer(Modifier.width(8.dp)); Btn("Keep", main = false) { deleting = null } }
                        else -> { if (ready) IconBtn(Icons.Filled.PlayArrow, "Play") { app.play(r) }; IconBtn(Icons.Filled.Delete, "Delete", size = 20.dp) { if (r.file == null) app.recorder.delete(r.id) else deleting = r.id } }
                    }
                }
            }
        }
    }; Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight()) }
}
private fun megabytes(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(b / (1L shl 30).toDouble()) else "${b shr 20} MB"
private fun chooseFolder(now: java.io.File): java.io.File? {
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    val c = javax.swing.JFileChooser(now.takeIf { it.isDirectory } ?: java.io.File(System.getProperty("user.home"))).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Folder for recordings" }
    return if (c.showDialog(null, "Choose") == javax.swing.JFileChooser.APPROVE_OPTION) c.selectedFile else null
}

private const val HALF = 1_800_000L

@Composable
private fun GuidePage(app: App, c: Catalogue) {
    val now = LocalNow.current
    var from by remember { mutableStateOf(now / HALF * HALF) }
    var chosen by remember { mutableStateOf<Pair<Channel, Programme>?>(null) }
    val counts = remember(c) { c.channels.groupingBy { it.categoryRemoteId }.eachCount() }
    val list = remember(c, app.liveCategory, app.config.favourites) { app.channelsIn(app.liveCategory).filterNot(::isDivider) }
    val favourites = remember(c, app.config.favourites) { app.channelsIn(FAVOURITES).size }
    Row(Modifier.fillMaxSize().padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Categories(c.liveCategories, app.liveCategory, counts, c.channels.size, favourites) { app.liveCategory = it }
        BoxWithConstraints(Modifier.weight(1f)) {
            // As far back as the furthest catch-up of the channels listed.
            val back = remember(list) { maxOf(2 * HALF, (list.maxOfOrNull { it.archiveDays ?: 0 } ?: 0).coerceAtMost(7) * 48 * HALF) }
            val names = 210.dp; val span = 6 * HALF; val wide = maxWidth - names - 12.dp
            fun x(t: Long) = wide * ((t - from).toFloat() / span)
            Column {
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.width(names)) {
                        IconBtn(Icons.Filled.ChevronLeft, "Earlier", size = 22.dp) { from = maxOf(from - 3 * HALF, now / HALF * HALF - back) }
                        TextButton({ from = now / HALF * HALF }) { Text("Now") }
                        IconBtn(Icons.Filled.ChevronRight, "Later", size = 22.dp) { from = minOf(from + 3 * HALF, now + 46 * 2 * HALF) }
                    }
                    for (i in 0 until 6) T(clock(from + i * HALF), Modifier.width(wide / 6), 13.sp, C.muted)
                }
                val today = java.time.LocalDate.now(); val shown = dayOf(from)
                Row(Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    for (d in dayOf(now - back).toEpochDay()..today.toEpochDay() + 2) { val day = java.time.LocalDate.ofEpochDay(d)
                        Chip(dayName(day), day == shown) { from = if (day == today) now / HALF * HALF else (from + (d - shown.toEpochDay()) * 48 * HALF).coerceIn(now / HALF * HALF - back, now + 46 * 2 * HALF) } }
                }
                if (app.guide == null || app.guide!!.channels == 0) T(if (app.guideLoading) "Loading the guide…" else "This playlist has no guide. You can add an XMLTV guide link to it in Settings.", Modifier.padding(8.dp), color = C.muted, lines = 2)
                Box(Modifier.weight(1f)) {
                    val state = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(list, key = { it.remoteId }) { ch ->
                            Row(Modifier.fillMaxWidth().height(50.dp)) {
                                Row(Modifier.width(names - 6.dp).fillMaxHeight().pressable(idle = C.cell) { app.watch(ch, full = true) }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Picture(ch.logo, ch.name, Modifier.size(40.dp, 30.dp), fit = true, small = true); Spacer(Modifier.width(8.dp)); T(ch.name, size = 13.sp, weight = FontWeight.Medium, lines = 2)
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.width(wide).fillMaxHeight().clip(RoundedCornerShape(8.dp))) {
                                    for (p in app.guide?.day(ch).orEmpty()) if (p.stop > from && p.start < from + span) {
                                        val a = maxOf(p.start, from); val b = minOf(p.stop, from + span)
                                        Box(Modifier.offset(x = x(a)).width((x(b) - x(a) - 3.dp).coerceAtLeast(2.dp)).fillMaxHeight()
                                            .pressable(chosen?.second === p, 6.dp, if (now in p.start until p.stop) C.hover else C.cell) { if (chosen?.second === p && now in p.start until p.stop) app.watch(ch, full = true) else chosen = ch to p }.padding(horizontal = 8.dp), Alignment.CenterStart) { Row(verticalAlignment = Alignment.CenterVertically) { if (app.recording(ch, p.start, p.stop) != null) Icon(Icons.Filled.FiberManualRecord, "Will record", Modifier.padding(end = 4.dp).size(12.dp), C.record); T(p.title, size = 12.5.sp, lines = 2, color = if (p.stop <= now && ch.archiveDays == null) C.muted else C.text) } }
                                    }
                                }
                            }
                        }
                    }
                    if (now in from until from + span) Box(Modifier.offset(x = names + x(now)).width(2.dp).fillMaxHeight().background(C.accent))
                    Bar(state, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                chosen?.let { (ch, p) ->
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(C.panel).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(p.title, size = 16.sp, weight = FontWeight.SemiBold); T("${ch.name} · ${clock(p.start)} – ${clock(p.stop)}", size = 12.5.sp, color = C.accent)
                            p.about?.let { T(it, Modifier.padding(top = 4.dp), 12.5.sp, C.muted, lines = 3) }
                        }
                        Spacer(Modifier.width(12.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ProgrammeButtons(app, ch, p) }
                    }
                }
            }
        }
    }
}

@Composable
private fun <X> Posters(app: App, categories: List<Category>, chosen: String, all: List<X>, hint: String, category: (X) -> String?, id: (X) -> String, name: (X) -> String, poster: (X) -> String?, year: (X) -> Int?,
                        grid: LazyGridState, text: String, onText: (String) -> Unit, onCategory: (String) -> Unit, onOpen: (X) -> Unit) {
    val counts = remember(all) { all.groupingBy(category).eachCount() }
    val inCategory = remember(all, chosen) { if (chosen == ALL) all else all.filter { category(it) == chosen } }
    val list = found(if (text.isBlank()) inCategory else all, text, name)
    Row(Modifier.fillMaxSize().padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Categories(categories, if (text.isBlank()) chosen else "", counts, all.size, null) { onText(""); onCategory(it) }
        Column(Modifier.weight(1f)) {
            Search(text, hint, onChange = onText); Spacer(Modifier.height(10.dp))
            if (list.isEmpty()) Hint(if (all.isEmpty()) "Nothing here" else "Nothing found", if (all.isEmpty()) "This playlist doesn't have any." else "Try another word or category.")
            else Box {
                LazyVerticalGrid(GridCells.Adaptive(142.dp), Modifier.fillMaxSize().padding(end = 14.dp), grid, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = id) { x ->
                        Column(Modifier.pressable(radius = 10.dp) { onOpen(x) }.padding(5.dp)) {
                            Picture(poster(x), name(x), Modifier.fillMaxWidth().aspectRatio(2f / 3).clip(RoundedCornerShape(8.dp)).background(C.cell))
                            T(name(x), Modifier.padding(top = 6.dp).height(36.dp), 12.5.sp, weight = FontWeight.Medium, lines = 2); T(year(x)?.toString().orEmpty(), size = 11.sp, color = C.muted)
                        }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(grid), Modifier.align(Alignment.CenterEnd).fillMaxHeight(), style = bar)
            }
        }
    }
}

// Kept outside the pages, so going back from a film returns to the same place.
private val movieGrid = LazyGridState(); private val seriesGrid = LazyGridState()
private var movieText by mutableStateOf(""); private var seriesText by mutableStateOf("")

@Composable
private fun MoviesPage(app: App, c: Catalogue) { val scope = rememberCoroutineScope()
    Posters<Movie>(app, c.movieCategories, app.movieCategory, c.movies, "Search all movies", { it.categoryRemoteId }, { it.remoteId }, { it.name }, { it.poster }, { it.year }, movieGrid, movieText, { movieText = it },
        { app.movieCategory = it; scope.top(movieGrid) }, app::open) }
@Composable
private fun SeriesPage(app: App, c: Catalogue) { val scope = rememberCoroutineScope()
    Posters<Series>(app, c.seriesCategories, app.seriesCategory, c.series, "Search all series", { it.categoryRemoteId }, { it.remoteId }, { it.name }, { it.poster }, { it.year }, seriesGrid, seriesText, { seriesText = it },
        { app.seriesCategory = it; scope.top(seriesGrid) }, app::open) }
private fun kotlinx.coroutines.CoroutineScope.top(g: LazyGridState) { launch { g.scrollToItem(0) } }

@Composable
private fun Back(app: App) = Row(Modifier.pressable { app.closeDetail() }.padding(end = 14.dp, top = 6.dp, bottom = 6.dp, start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = C.accent); Spacer(Modifier.width(8.dp)); T("Back", weight = FontWeight.Medium)
}

@Composable
private fun MoviePage(app: App) = Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState())) {
    val m = app.movie!!; val d = app.movieDetail
    Back(app); Spacer(Modifier.height(16.dp))
    Row {
        Picture(m.poster ?: d?.movie?.poster, m.name, Modifier.width(250.dp).aspectRatio(2f / 3).clip(RoundedCornerShape(12.dp)).background(C.cell)); Spacer(Modifier.width(28.dp))
        Column(Modifier.widthIn(max = 760.dp)) {
            T(m.name, size = 28.sp, weight = FontWeight.Bold, lines = 3); Spacer(Modifier.height(8.dp))
            T(listOfNotNull((m.year ?: d?.movie?.year)?.toString(), d?.durationSecs?.takeIf { it > 0 }?.let { "${it / 60} min" }, d?.genre, (m.rating ?: d?.movie?.rating)?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString("  ·  "), color = C.muted, lines = 2)
            Spacer(Modifier.height(20.dp))
            val p = app.place(Kind.MOVIE, m.remoteId)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (p != null && !app.seen(p)) { Btn("Resume at ${span(p.at)}", icon = Icons.Filled.PlayArrow) { app.start(m, true) }; Btn("From the start", main = false, icon = Icons.Filled.Replay) { app.start(m, false) } }
                else Btn("Play", icon = Icons.Filled.PlayArrow) { app.start(m, false) }
            }
            Spacer(Modifier.height(20.dp))
            app.detailProblem?.let { T(it, color = C.bad, lines = 3) }
            d?.plot?.let { T(it, size = 15.sp, lines = 14) }
            d?.director?.takeIf { it.isNotBlank() }?.let { T("Director: $it", Modifier.padding(top = 14.dp), 13.sp, C.muted, lines = 2) }; d?.cast?.takeIf { it.isNotBlank() }?.let { T("Cast: $it", Modifier.padding(top = 6.dp), 13.sp, C.muted, lines = 4) }
        }
    }
}

@Composable
private fun ShowPage(app: App) = Column(Modifier.fillMaxSize().padding(20.dp)) {
    val s = app.show!!; val d = app.showDetail
    Back(app); Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(250.dp)) {
            Picture(s.poster, s.name, Modifier.fillMaxWidth().aspectRatio(2f / 3).clip(RoundedCornerShape(12.dp)).background(C.cell))
            T(listOfNotNull(s.year?.toString(), d?.genre, s.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }).joinToString("  ·  "), Modifier.padding(top = 10.dp), 13.sp, C.muted, lines = 3)
        }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f)) {
            T(s.name, size = 28.sp, weight = FontWeight.Bold, lines = 2); d?.plot?.takeIf { it.isNotBlank() }?.let { T(it, Modifier.padding(top = 8.dp), lines = 4, color = C.muted) }; Spacer(Modifier.height(14.dp))
            when {
                app.detailProblem != null -> T(app.detailProblem!!, color = C.bad, lines = 3)
                d == null -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                d.episodes.isEmpty() -> T("The playlist has no episodes for this series.", color = C.muted)
                else -> {
                    val seasons = remember(d) { d.episodes.map { it.season }.distinct() }
                    // Opens on the season last watched.
                    var season by remember(d) { mutableStateOf(d.episodes.filter { app.place(Kind.SERIES, it.remoteId) != null }.maxByOrNull { app.place(Kind.SERIES, it.remoteId)!!.seen }?.season ?: seasons.first()) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (n in seasons) Box(Modifier.pressable(n == season, idle = C.cell) { season = n }.padding(14.dp, 9.dp)) { T(if (n == 0) "Specials" else "Season $n", weight = FontWeight.Medium) } }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(d.episodes.filter { it.season == season }, key = { it.remoteId }) { e ->
                            val p = app.place(Kind.SERIES, e.remoteId)
                            Row(Modifier.fillMaxWidth().pressable(idle = C.cell) { app.start(s, d.episodes, e, true) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Picture(e.thumb, "${e.number}", Modifier.size(128.dp, 72.dp).clip(RoundedCornerShape(6.dp)).background(C.cell)); Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    T("${e.number}. ${e.title}", weight = FontWeight.SemiBold); e.plot?.takeIf { it.isNotBlank() }?.let { T(it, Modifier.padding(top = 3.dp), 12.5.sp, C.muted, lines = 2) }
                                    if (p != null && !app.seen(p)) { Spacer(Modifier.height(6.dp)); Progress(p.at.toFloat() / p.length, Modifier.width(180.dp)) }
                                }
                                if (app.seen(p)) Icon(Icons.Filled.CheckCircle, "Watched", tint = C.accent) else e.durationSecs?.takeIf { it > 0 }?.let { T("${it / 60} min", size = 12.sp, color = C.muted) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The quality question, in the middle of the window, as on the TV app. */
@Composable
private fun QualityWindow(q: QualityAsk, onClose: () -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xB3000000)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClose), Alignment.Center) {
    Row(Modifier.width(620.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF0C262B)).border(1.dp, C.line, RoundedCornerShape(20.dp)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.padding(24.dp)) {
        Picture(q.poster, q.title, Modifier.width(170.dp).aspectRatio(2f / 3).clip(RoundedCornerShape(10.dp)).background(C.cell)); Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            T("Choose a quality", size = 20.sp, weight = FontWeight.Bold); T(q.title, Modifier.padding(top = 4.dp, bottom = 14.dp), color = C.muted, lines = 2)
            for (c in q.choices) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).pressable(idle = C.cell, onClick = c.start).padding(14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { T(c.label, Modifier.weight(1f), 15.sp, weight = FontWeight.SemiBold); Icon(Icons.Filled.PlayArrow, null, tint = C.accent) }
        }
    }
}

@Composable
private fun PlaylistForm(app: App) = Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Alignment.TopCenter) {
    val old = app.editing
    var type by remember { mutableStateOf(old?.type ?: PlaylistType.XTREAM) }
    var name by remember { mutableStateOf(old?.name.orEmpty()) }; var url by remember { mutableStateOf(old?.url.orEmpty()) }; var user by remember { mutableStateOf(old?.user.orEmpty()) }
    var password by remember { mutableStateOf(old?.password.orEmpty()) }; var epg by remember { mutableStateOf(old?.epgUrl.orEmpty()) }
    val busy = app.step != null
    Column(Modifier.width(520.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource("mark.png"), null, Modifier.size(130.dp)); T(if (old != null) "Change playlist" else "Add your playlist", Modifier.padding(top = 12.dp, bottom = 16.dp), 24.sp, weight = FontWeight.Bold)
        Row(Modifier.clip(RoundedCornerShape(10.dp)).background(C.panel).padding(4.dp)) { for ((t, n) in listOf(PlaylistType.XTREAM to "Xtream Codes", PlaylistType.M3U to "M3U link or file")) Box(Modifier.width(200.dp).pressable(type == t) { type = t }.padding(10.dp), Alignment.Center) { T(n, weight = FontWeight.Medium) } }
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Name (optional)", name) { name = it }
            if (type == PlaylistType.XTREAM) { Field("Server address", url, hint = "http://example.com:8080") { url = it }; Field("Username", user) { user = it }; Field("Password", password, secret = true) { password = it } }
            else Row(verticalAlignment = Alignment.CenterVertically) { Field("Playlist link", url, Modifier.weight(1f), hint = "http://…/playlist.m3u") { url = it }; Spacer(Modifier.width(10.dp)); Btn("Choose file", main = false, icon = Icons.Filled.FolderOpen) { chooseFile()?.let { url = fileLink(it); if (name.isBlank()) name = it.nameWithoutExtension } } }
            Field("TV guide link (optional, XMLTV)", epg) { epg = it }
        }
        app.problem?.let { T(it, Modifier.padding(top = 12.dp), color = C.bad, lines = 4) }
        Spacer(Modifier.height(16.dp))
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp); Spacer(Modifier.width(12.dp)); T(app.step!!) }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (app.config.playlists.isNotEmpty()) Btn("Cancel", main = false) { app.adding = false; app.editing = null; app.problem = null }
            Btn("Save and open", enabled = url.isNotBlank() && (type == PlaylistType.M3U || user.isNotBlank())) {
                val link = url.trim().let { if ("://" in it) it else "http://$it" }
                app.add(Playlist(old?.id ?: java.util.UUID.randomUUID().toString().take(8), name.trim().ifEmpty { if (type == PlaylistType.XTREAM) "Xtream" else "M3U playlist" }, type, link, user.trim(), password.trim(), epg.trim()))
            }
        }
        T("Looking for playlists and services? Visit GhostCable.vip", Modifier.padding(top = 22.dp).pressable { browse("https://ghostcable.vip") }.padding(8.dp), color = C.accent)
    }
}

private fun chooseFile(): java.io.File? = java.awt.FileDialog(null as java.awt.Frame?, "Choose a playlist", java.awt.FileDialog.LOAD).run { file = "*.m3u;*.m3u8"; isVisible = true; files.firstOrNull() }
fun browse(url: String) { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }.onFailure { log("Browser: $it") } }

@Composable
private fun SettingsPage(app: App) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 820.dp)) {
    @Composable fun heading(s: String) = T(s, Modifier.padding(top = 22.dp, bottom = 8.dp), 18.sp, weight = FontWeight.SemiBold)
    @Composable fun switch(title: String, about: String, on: Boolean, f: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).pressable(idle = C.cell) { f(!on) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, weight = FontWeight.Medium); T(about, Modifier.padding(top = 2.dp), 12.5.sp, C.muted, lines = 2) }; Switch(on, f)
    }
    T("Settings", size = 26.sp, weight = FontWeight.Bold)
    app.newVersion?.let { v -> Row(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(C.chosen).padding(14.dp), verticalAlignment = Alignment.CenterVertically) { T("Version ${v.version} is ready", Modifier.weight(1f), weight = FontWeight.SemiBold); Btn("Get it") { browse(v.page) } } }
    heading("Playlists")
    var removing by remember { mutableStateOf<String?>(null) }
    for (p in app.config.playlists) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).pressable(p.id == app.config.active, idle = C.cell) { if (p.id != app.config.active) app.choose(p.id) }.padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(p.name, weight = FontWeight.Medium)
            val c = app.catalogue
            T(if (p.id != app.config.active) "Click to use" else if (app.step != null) app.step!! else if (c == null) app.problem ?: "Not loaded" else "${c.channels.size} channels · ${c.movies.size} movies · ${c.series.size} series · guide for ${app.guide?.channels ?: 0} channels", Modifier.padding(top = 2.dp), 12.5.sp, C.muted)
        }
        if (removing == p.id) { Btn("Remove") { removing = null; app.remove(p.id) }; Spacer(Modifier.width(8.dp)); Btn("Keep", main = false) { removing = null } }
        else {
            if (p.id == app.config.active) IconBtn(Icons.Filled.Refresh, "Refresh", size = 20.dp) { app.refresh() }
            IconBtn(Icons.Filled.Edit, "Change", size = 20.dp) { app.problem = null; app.editing = p.opened() }; IconBtn(Icons.Filled.Delete, "Remove", size = 20.dp) { removing = p.id }
        }
    }
    if (app.catalogue != null) app.problem?.let { T(it, Modifier.padding(6.dp), color = C.bad, lines = 3) }
    Spacer(Modifier.height(8.dp)); Btn("Add a playlist", icon = Icons.Filled.Add) { app.problem = null; app.adding = true }
    heading("Playing")
    switch("Ask which quality", "When a movie is in the playlist in more than one quality", app.config.askQuality) { on -> app.set { it.copy(askQuality = on) } }
    switch("Use HLS for live TV", "Try this if Xtream channels stop or won't start. The playlist loads again.", app.config.hls) { on -> app.set { it.copy(hls = on) }; app.refresh() }
    switch("Use the graphics card", "Turn off if the picture is broken or green. Takes effect when the app is next opened.", app.config.hardware) { on -> app.set { it.copy(hardware = on) } }
    heading("Keys while watching")
    T("Space: pause · F or F11: full screen · M: mute · Up and Down: volume · Left and Right: 10 seconds back or forward · Page Up and Page Down: change channel · R: record · Esc: back", color = C.muted, lines = 4)
    heading("SportsHub")
    var key by remember { mutableStateOf(Vault.open(app.config.sportsDbKey)) }
    Row(verticalAlignment = Alignment.CenterVertically) { Field("Your own TheSportsDB key (optional)", key, Modifier.weight(1f), secret = true) { key = it }; Spacer(Modifier.width(10.dp)); Btn("Save", enabled = key.trim() != Vault.open(app.config.sportsDbKey)) { app.set { it.copy(sportsDbKey = Vault.lock(key.trim())) }; app.say("Saved") } }
    T("SportsHub works without one. With one, the smaller sports load faster and more fully.", Modifier.padding(top = 4.dp), 12.5.sp, C.muted, lines = 2)
    heading("About")
    T("Ghost Cable TV for Windows $VERSION (test version)"); Spacer(Modifier.height(4.dp))
    T("A player only: it comes with no channels. Based on IMD TV by Jonathan Whittall (github.com/majorleeevil/imd-tv). Free software under the GNU GPL 3; its code is at github.com/StupidButtDragon/Ghost-Player. Plays video with VLC's engine by VideoLAN. Scores by ESPN and TheSportsDB.", color = C.muted, lines = 5)
    Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Source code", main = false) { browse("https://github.com/StupidButtDragon/Ghost-Player") }; Btn("Open the log folder", main = false) { runCatching { java.awt.Desktop.getDesktop().open(dataDir) } } }
}
