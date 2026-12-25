package org.imdtv.iptvtv.ui.vod

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.addons.CastMember
import org.imdtv.iptvtv.data.addons.openTrailer
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.downloads.DownloadEntity
import org.imdtv.iptvtv.data.downloads.DownloadFault
import org.imdtv.iptvtv.data.downloads.DownloadStatus
import org.imdtv.iptvtv.data.downloads.canDownload
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.ui.ContextMenu
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.TextPrompt
import org.imdtv.iptvtv.ui.phone.Sheet
import org.imdtv.iptvtv.ui.phone.SheetRow
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** A menu as the layout has them: the TV's own, or a phone's panel from the bottom. */
@Composable
internal fun ActionMenu(phone: Boolean, title: String, items: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    if (!phone) ContextMenu(title, items, onDismiss)
    else Sheet(title, onDismiss) { Column(Modifier.verticalScroll(rememberScrollState())) { items.forEach { (label, action) -> SheetRow(label, onClick = action) } } }
}

@Composable
private fun Ask(phone: Boolean, title: String, text: String, hint: String, onSave: (String) -> Unit, onDismiss: () -> Unit) =
    if (!phone) TextPrompt(title, text, hint, onSave = onSave, onDismiss = onDismiss)
    else Sheet(title, onDismiss, high = true) {
        var now by remember { mutableStateOf(text) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } } // the keyboard comes up with it
        org.imdtv.iptvtv.ui.phone.Entry("", now, Modifier.padding(horizontal = 20.dp).focusRequester(focus), last = true, hint = hint, onDone = { if (now.isNotBlank()) onSave(now.trim()) }) { now = it }
        org.imdtv.iptvtv.ui.phone.BigButton(stringResource(R.string.live_save), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), enabled = now.isNotBlank()) { onSave(now.trim()) }
    }

private fun toast(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

/** The trailer, in YouTube. */
internal fun playTrailer(context: Context, vm: VodViewModel, item: VodItem) {
    val id = vm.extras.value[item.detailKey]?.trailer ?: vm.details.value[item.detailKey]?.trailer
    val search = listOfNotNull(org.imdtv.iptvtv.data.source.subtitleQuery(item.name).ifBlank { item.name }, item.year?.toString(), "trailer").joinToString(" ")
    if (!openTrailer(context, id, search)) toast(context, R.string.trailer_none)
}

/** Renaming and deleting one of the user's lists. */
@Composable
internal fun ListManager(vm: VodViewModel, phone: Boolean, id: Long, name: String, onDismiss: () -> Unit) {
    var step by remember(id) { mutableStateOf(0) }
    when (step) {
        0 -> ActionMenu(phone, name, listOf(stringResource(R.string.live_menu_rename) to { step = 1 }, stringResource(R.string.lists_delete) to { step = 2 }), onDismiss)
        1 -> Ask(phone, stringResource(R.string.live_menu_rename), name, stringResource(R.string.lists_name), { vm.renameList(id, it); onDismiss() }, onDismiss)
        else -> ActionMenu(phone, stringResource(R.string.lists_delete_q, name), listOf(stringResource(R.string.live_cancel) to onDismiss, stringResource(R.string.lists_delete) to { vm.deleteList(id); onDismiss() }), onDismiss)
    }
}

/** The user's lists, ticked where [item] is in them. */
@Composable
internal fun ListsMenu(vm: VodViewModel, item: VodItem, phone: Boolean, onDismiss: () -> Unit) {
    val lists by vm.lists.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<TitleList?>(null) }
    val m = managing
    when {
        m != null -> ListManager(vm, phone, m.id, m.name, onDismiss)
        adding -> Ask(phone, stringResource(R.string.lists_new), "", stringResource(R.string.lists_name), { vm.newList(it, item); onDismiss() }, onDismiss)
        choosing -> ActionMenu(phone, stringResource(R.string.lists_manage), lists.map { l -> l.name to { managing = l } }, onDismiss)
        else -> ActionMenu(phone, stringResource(R.string.lists_title), lists.map { l ->
            val on = l.items.any { it.detailKey == item.detailKey }
            (if (on) "✓  " else "") + l.name to { vm.setListed(l.id, item, !on) }
        } + listOfNotNull(stringResource(R.string.lists_new) to { adding = true }, if (lists.isEmpty()) null else stringResource(R.string.lists_manage) to { choosing = true }), onDismiss)
    }
}

/** What a download's button or line says. */
internal fun downloadText(context: Context, d: DownloadEntity?, holding: Boolean = false, noWifi: Boolean = false): String = when (d?.status) {
    null -> context.getString(R.string.dl_add)
    DownloadStatus.DONE -> context.getString(R.string.dl_in)
    DownloadStatus.PAUSED -> context.getString(R.string.dl_paused)
    DownloadStatus.RUNNING -> d.percent?.let { context.getString(R.string.dl_busy, it) } ?: android.text.format.Formatter.formatShortFileSize(context, d.bytes)
    DownloadStatus.WAITING -> context.getString(if (noWifi) R.string.dl_queue_wifi else if (holding) R.string.dl_queue_stream else R.string.dl_queue)
    DownloadStatus.FAILED -> context.getString(when (d.fault) {
        DownloadFault.SPACE -> R.string.dl_f_space; DownloadFault.LOST -> R.string.dl_f_lost; DownloadFault.UNSUPPORTED -> R.string.dl_f_unsupported
        DownloadFault.WRITE -> R.string.dl_f_write; DownloadFault.PLACE -> R.string.dl_f_place; else -> R.string.dl_f_refused })
}

/** What can be done with a download; [onAll] opens the page with all of them (null = it is the page). */
@Composable
internal fun DownloadMenu(vm: VodViewModel, d: DownloadEntity, title: String, phone: Boolean, onPlay: (() -> Unit)?, onAll: (() -> Unit)?, onDismiss: () -> Unit) {
    var sure by remember(d.id) { mutableStateOf(false) }
    if (sure) return ActionMenu(phone, stringResource(R.string.dl_delete_q, title), listOf(stringResource(R.string.live_cancel) to onDismiss, stringResource(R.string.dl_delete) to { vm.deleteDownload(d.id); onDismiss() }), onDismiss)
    ActionMenu(phone, title, listOfNotNull(
        if (d.status == DownloadStatus.DONE && onPlay != null) stringResource(R.string.vod_btn_play) to { onDismiss(); onPlay() } else null,
        when (d.status) {
            DownloadStatus.WAITING, DownloadStatus.RUNNING -> stringResource(R.string.dl_pause) to { vm.pauseDownload(d.id); onDismiss() }
            DownloadStatus.PAUSED -> stringResource(R.string.dl_resume) to { vm.resumeDownload(d.id); onDismiss() }
            DownloadStatus.FAILED -> stringResource(R.string.dl_retry) to { vm.resumeDownload(d.id); onDismiss() }
            DownloadStatus.DONE -> null
        },
        stringResource(R.string.dl_delete) to { sure = true },
        onAll?.let { stringResource(R.string.dl_see) to { onDismiss(); it() } },
    ), onDismiss)
}

/** The titles' download buttons: what is there already, and saving what isn't, in the quality asked for. */
internal class DownloadActions(private val vm: VodViewModel, private val item: VodItem, private val context: Context, private val scope: kotlinx.coroutines.CoroutineScope) {
    /** Open menus. */
    var menu by mutableStateOf<Pair<DownloadEntity, String>?>(null)
    var series by mutableStateOf(false)
    var pick by mutableStateOf<Pair<String, List<VersionChoice>>?>(null)

    fun of(episode: Episode?): DownloadEntity? = vm.savedVersion(item, episode)

    /** [episode] null = the film. */
    fun press(episode: Episode?, title: String) {
        val d = of(episode)
        if (d != null) { menu = d to title; return }
        scope.launch {
            val choices = vm.choicesFor(item, episode, forDownload = true)
            if (choices.size > 1) pick = title to choices else { vm.download(item, listOfNotNull(episode)); toast(context, R.string.dl_started) }
        }
    }
    fun choose(c: VersionChoice) { pick = null; vm.downloadChoice(c); toast(context, R.string.dl_started) }
    fun season(eps: List<Episode>) { series = false; vm.download(item, eps.filter { of(it) == null }); toast(context, R.string.dl_started) }
}

@Composable
internal fun rememberDownloadActions(vm: VodViewModel, item: VodItem): DownloadActions {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    return remember(item.detailKey) { DownloadActions(vm, item, context, scope) }
}

/** The menus of [a]; a series' own offers the episode that is next, or all of the season shown. */
@Composable
internal fun DownloadMenus(vm: VodViewModel, a: DownloadActions, item: VodItem, next: Episode?, season: List<Episode>, phone: Boolean, onAll: () -> Unit) {
    val context = LocalContext.current
    a.menu?.let { (d, title) -> vm.downloads.collectAsState().value.find { it.id == d.id }?.let { now -> DownloadMenu(vm, now, title, phone, null, onAll) { a.menu = null } } }
    if (a.series) ActionMenu(phone, item.name, listOfNotNull(
        next?.takeIf { a.of(it) == null }?.let { stringResource(R.string.dl_add) + ": " + stringResource(R.string.vod_season_episode, it.season, it.number) to { a.series = false; a.press(it, context.getString(R.string.vod_episode_title, item.name, it.season, it.number)) } },
        season.firstOrNull()?.let { stringResource(R.string.dl_season, it.season) to { a.season(season) } },
        stringResource(R.string.dl_see) to { a.series = false; onAll() }), onDismiss = { a.series = false })
    a.pick?.let { (title, choices) ->
        val standard = stringResource(R.string.quality_standard)
        if (phone) ActionMenu(true, title, choices.map { c -> (c.label ?: standard) to { a.choose(c) } }) { a.pick = null }
        else QualityMenu(title, item.poster, choices, 0, { a.pick = null }, a::choose)
    }
}

/** An actor's picture, or their first letters. */
@Composable
internal fun Face(name: String, photo: String?, size: Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clip(CircleShape).background(LocalTheme.current.colors.vodCard), contentAlignment = Alignment.Center) {
    Text(name.split(' ').filter { it.isNotEmpty() }.let { w -> listOfNotNull(w.firstOrNull(), w.lastOrNull()?.takeIf { w.size > 1 }) }.joinToString("") { it.take(1) }, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
    if (photo != null) AsyncImage(photo, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

/** TV: who is in it, in the middle of the screen. */
@Composable
internal fun CastPanel(cast: List<CastMember>, onDismiss: () -> Unit, onPick: (CastMember) -> Unit) {
    val c = LocalTheme.current.colors
    val shape = RoundedCornerShape(18.dp)
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { onDismiss() } }, contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 800.dp).clip(shape).background(Color(0xFA101A1D)).border(1.5.dp, c.accent, shape).pointerInput(Unit) { detectTapGestures { } }.padding(vertical = 20.dp)) {
                Text(stringResource(R.string.cast_btn), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 24.dp, bottom = 12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 24.dp)) {
                    itemsIndexed(cast, key = { _, p -> p.id }) { i, p ->
                        FocusBox({ onPick(p) }, if (i == 0) Modifier.focusRequester(first) else Modifier) { f ->
                            Column(Modifier.width(112.dp).clip(RoundedCornerShape(12.dp)).background(if (f) Color.White else Color.Transparent).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Face(p.name, p.photo, 84.dp)
                                Text(p.name, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = if (f) Color.Black else Color.White, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                p.role?.let { Text(it, fontSize = 11.sp, lineHeight = 14.sp, color = if (f) Color(0xFF45565A) else c.muted, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun CategoryEntity.ownListId(): Long? = if (id <= VodViewModel.LIST_BASE) VodViewModel.LIST_BASE - id else null
