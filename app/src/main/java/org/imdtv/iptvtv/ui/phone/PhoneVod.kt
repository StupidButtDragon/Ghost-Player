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
import kotlinx.coroutines.flow.first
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

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import org.imdtv.iptvtv.data.model.Episode
import org.imdtv.iptvtv.player.nextEpisode
import org.imdtv.iptvtv.player.resumeAt
import org.imdtv.iptvtv.ui.vod.*

/** Movies and series: rows to browse, or one category as a grid. */
@Composable
internal fun PhoneVod(vod: VodViewModel, onOpen: (VodItem) -> Unit, onSearch: () -> Unit, onDownloads: () -> Unit = {}) {
    val kind by vod.kind.collectAsState()
    val cats by vod.categories.collectAsState()
    val cat by vod.gridCategory.collectAsState()
    val grid by vod.grid.collectAsState()
    val favs by vod.favourites.collectAsState()
    val progress by vod.progress.collectAsState()
    val updating by vod.updating.collectAsState()
    var pick by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val all = stringResource(R.string.vod_all)
    LaunchedEffect(kind) { vod.refreshResume() }
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.set_b_group_vod)) { if (updating) Spinner(size = 20.dp); IconTap(R.drawable.ic_download, stringResource(R.string.dl_title), onClick = onDownloads); IconTap(R.drawable.ic_tab_search, stringResource(R.string.live_tab_search), onClick = onSearch) }
        Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(R.string.live_tab_movies), kind == Kind.MOVIE) { vod.setKind(Kind.MOVIE) }
            Chip(stringResource(R.string.live_tab_series), kind == Kind.SERIES) { vod.setKind(Kind.SERIES) }
            Chip(cat?.name ?: stringResource(R.string.phone_categories), icon = R.drawable.ic_ph_down, modifier = Modifier.weight(1f, fill = false)) { pick = true }
            if (cat?.ownListId() != null) IconTap(R.drawable.ic_ph_more, stringResource(R.string.lists_manage), size = 20.dp, target = 40.dp) { managing = true }
        }
        key(kind, cat?.id) {
            if (cat != null) LazyVerticalGrid(GridCells.Adaptive(104.dp), state = rememberLazyGridState(), contentPadding = PaddingValues(start = EDGE, end = EDGE, top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(grid, key = { it.id }) { PosterCard(it, null, progressFraction(it, progress)) { onOpen(it) } }
            } else LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item("top") { Spacer(Modifier.height(1.dp)) } // as on Home: rows that come in later stay in view
                if (cats.isEmpty() && !updating) item { Quiet(stringResource(R.string.vod_no_matches), Modifier.padding(top = 20.dp)) }
                if (favs.isNotEmpty()) item("favourites") { PosterRow(stringResource(R.string.vod_favourites_row), favs, vod, onOpen) }
                items(cats, key = { it.category.id }) { rc ->
                    // Asked for as the row comes up; what's in it is small print (a name and a poster each).
                    val own = vod.ownList(rc.category.id)
                    val list by if (own != null) own.collectAsState() else produceState<List<VodItem>?>(null, rc.category.id, rc.count) { value = vod.inCategory(rc.category.id, 20) }
                    PosterRow(rc.category.name.ifEmpty { stringResource(R.string.vod_uncategorised) }, list ?: emptyList(), vod, onOpen, waiting = list == null, onAll = { if (rc.category.id == VodViewModel.DOWNLOADS_ID) onDownloads() else vod.gridCategory.value = rc.category })
                }
            }
        }
    }
    if (pick) PickSheet(stringResource(R.string.phone_categories), listOf(all) + cats.map { it.category.name.ifEmpty { stringResource(R.string.vod_uncategorised) } + "  ·  " + it.count }, cats.indexOfFirst { it.category.id == cat?.id } + 1, { pick = false }) {
        pick = false
        cats.getOrNull(it - 1)?.category.let { c -> if (c?.id == VodViewModel.DOWNLOADS_ID) onDownloads() else vod.gridCategory.value = c }
    }
    if (managing) cat?.let { l -> l.ownListId()?.let { ListManager(vod, true, it, l.name) { managing = false } } } ?: run { managing = false }
}

@Composable
internal fun PosterRow(title: String, list: List<VodItem>, vod: VodViewModel, onOpen: (VodItem) -> Unit, waiting: Boolean = false, onAll: (() -> Unit)? = null) {
    val progress by vod.progress.collectAsState()
    Row(Modifier.fillMaxWidth().then(if (onAll != null) Modifier.clickable(onClick = onAll) else Modifier).padding(start = EDGE, end = 10.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onAll != null) Glyph(R.drawable.ic_ph_right, tint = LocalTheme.current.colors.accent)
    }
    if (waiting) Spacer(Modifier.height(206.dp))
    else LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { it.id }) { PosterCard(it, 112.dp, progressFraction(it, progress)) { onOpen(it) } } }
}

private class Pick(val title: String, val episode: String, val startMs: Long, val labels: List<String>, val focus: Int, val choose: (Int) -> Unit)

/** A film's or series' page: what it is, Play, and a series' episodes by season. */
@Composable
internal fun PhoneDetail(vm: VodViewModel, item: VodItem, onBack: () -> Unit, onOpen: (VodItem) -> Unit, onActor: (org.imdtv.iptvtv.data.addons.CastMember) -> Unit = {}, onDownloads: () -> Unit = {}, onStart: (VodItem, String, String, String, Long) -> Unit) {
    val c = LocalTheme.current.colors
    val details by vm.details.collectAsState()
    val allRows by vm.progress.collectAsState()
    val d = details[item.detailKey]
    val versions = vm.versions.collectAsState().value[item.detailKey].orEmpty()
    // Watched in one quality counts for the others.
    val rows = if (versions.size < 2) allRows else remember(allRows, versions, details) { sharedProgress(item, d?.episodes.orEmpty(), versions, allRows) { details[it.detailKey] } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id) { vm.loadDetail(item); vm.loadTmdb(item); vm.loadVersions(item); vm.loadExtras(item) }
    val tmdb = vm.tmdb.collectAsState().value[item.detailKey]
    var asking by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    fun name(ep: Episode) = context.getString(R.string.vod_episode_title, item.name, ep.season, ep.number)
    fun play(url: String?, title: String, episode: String, startMs: Long) {
        if (asking || url == null) return
        asking = true
        scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            try {
                val choices = vm.choicesFor(item, d?.episodes?.firstOrNull { it.remoteId == episode })
                if (choices.size < 2) onStart(item, url, title, episode, startMs)
                else {
                    val last = allRows.filter { r -> r.kind == item.kind && choices.any { it.item.id == r.itemId } }.maxByOrNull { it.updatedAt }?.itemId
                    pick = Pick(title, episode, startMs, choices.map { it.label ?: context.getString(R.string.quality_standard) }, choices.indexOfFirst { it.item.id == last }) { i -> choices[i].let { onStart(it.item, it.url, title, it.episode, startMs) } }
                }
            } finally { asking = false }
        }
    }
    fun source(url: String, title: String, episode: String, startMs: Long) = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
        val links = vm.sourceChoices(url, item)
        if (links.isEmpty()) android.widget.Toast.makeText(context, R.string.vod_stremio_no_stream, android.widget.Toast.LENGTH_LONG).show()
        else pick = Pick(title, episode, startMs, links.map { it.first }, -1) { i -> onStart(item, links[i].second, title, episode, startMs) }
    }
    fun watched(on: Boolean, episode: String = "") {
        vm.setWatched(item, on, episode)
        if (on) return
        val ep = d?.episodes?.firstOrNull { it.remoteId == episode }
        versions.filter { it.item.id != item.id }.forEach { v ->
            val theirs = if (item.kind == Kind.MOVIE) "" else details[v.item.detailKey]?.episodes?.firstOrNull { it.season == ep?.season && it.number == ep?.number }?.remoteId ?: return@forEach
            if (allRows.any { it.kind == item.kind && it.itemId == v.item.id && it.episode == theirs }) vm.setWatched(v.item, false, theirs)
        }
    }
    val mine = rows.filter { it.kind == item.kind && it.itemId == item.id }
    val eps = d?.episodes.orEmpty()
    val seasons = eps.map { it.season }.distinct().sorted()
    val next = nextEpisode(eps, mine)
    var picked by rememberSaveable(item.id) { mutableStateOf<Int?>(null) }
    val season = picked ?: next?.episode?.season ?: seasons.firstOrNull()
    var menu by remember { mutableStateOf<Episode?>(null) }
    var more by rememberSaveable(item.id) { mutableStateOf(false) }
    val stremio = org.imdtv.iptvtv.data.source.STREMIO_PLAY.let { p -> item.streamUrl?.startsWith(p) == true || eps.firstOrNull()?.streamUrl?.startsWith(p) == true }
    val fav = item.kind to item.id in vm.favouriteKeys.collectAsState().value
    val later = item.kind to item.id in vm.savedKeys.collectAsState().value
    LaunchedEffect(item.id, d) { vm.opened(item, d) }
    // A series put by gives notice of its episodes: from Android 13 the phone asks first.
    val asks = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val container = remember(context) { (context.applicationContext as org.imdtv.iptvtv.IptvApp).container }
    fun putBy() {
        vm.toggleWatchlist(item)
        if (item.kind == Kind.SERIES && !later && android.os.Build.VERSION.SDK_INT >= 33) scope.launch {
            val p = android.Manifest.permission.POST_NOTIFICATIONS
            if (container.settings.settings.first().newEpisodeAlerts && context.checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) runCatching { asks.launch(p) }
        }
    }
    val like by produceState(emptyList<VodItem>(), item.categoryId) { value = item.categoryId?.let { id -> vm.inCategory(id, 30).filter { it.id != item.id } }.orEmpty() }
    val saved = rememberDownloadActions(vm, item)
    val savedNow = vm.downloads.collectAsState().value
    var lists by remember { mutableStateOf(false) }
    val kids = vm.kidsInUse.collectAsState().value
    val cast = vm.extras.collectAsState().value[item.detailKey]?.cast.orEmpty()
    // First in the row: what is past the screen's edge isn't found.
    val save: @Composable (Boolean) -> Unit = { can ->
        if (can) if (item.kind == Kind.SERIES) Chip(stringResource(R.string.dl_add)) { saved.series = true }
            else savedNow.let { saved.of(null) }.let { d -> Chip(downloadText(context, d), selected = d?.status == org.imdtv.iptvtv.data.downloads.DownloadStatus.DONE) { saved.press(null, item.name) } }
    }
    val extra: @Composable () -> Unit = {
        if (!kids) Chip(stringResource(R.string.trailer_btn)) { playTrailer(context, vm, item) }
        Chip(stringResource(R.string.lists_add)) { lists = true }
    }
    val side = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = rememberLazyListState(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item("top") {
                // The picture itself fades out, into whatever is behind the page.
                val art = d?.backdrop ?: item.poster
                if (art == null) Spacer(Modifier.height(110.dp)) else AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(260.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color(0x99000000), .4f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) })
                Column(Modifier.windowInsetsPadding(side).padding(horizontal = EDGE)) {
                    Text(item.name, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    val facts = listOfNotNull(item.year?.toString(), d?.durationSecs?.takeIf { it > 0 }?.let { duration(it * 1000L) }, d?.genre, (tmdb ?: item.rating)?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }, d?.height?.let { org.imdtv.iptvtv.player.resolutionLabel(it) })
                    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(top = 5.dp))
                    val seen: Boolean
                    if (item.kind == Kind.MOVIE) {
                        val row = mine.find { it.episode == "" }
                        val at = resumeAt(row)
                        seen = row?.completed == true
                        BigButton(if (at > 0) stringResource(R.string.vod_btn_resume_from, duration(at)) else stringResource(R.string.vod_btn_play), Modifier.fillMaxWidth().padding(top = 14.dp), icon = R.drawable.ic_ph_play) { play(item.streamUrl, item.name, "", at) }
                        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            save(org.imdtv.iptvtv.data.downloads.canDownload(item.streamUrl))
                            Chip(stringResource(if (fav) R.string.vod_btn_favourited else R.string.vod_btn_favourite)) { vm.toggleFavourite(item) }
                            Chip(stringResource(if (later) R.string.watchlist_in else R.string.watchlist_add), selected = later, onClick = ::putBy)
                            if (at > 0) Chip(stringResource(R.string.vod_btn_from_start)) { play(item.streamUrl, item.name, "", 0) }
                            Chip(stringResource(if (seen) R.string.vod_btn_watched else R.string.vod_btn_mark_watched)) { watched(!seen) }
                            extra()
                            if (stremio) Chip(stringResource(R.string.vod_btn_choose_source)) { item.streamUrl?.let { source(it, item.name, "", at) } }
                        }
                    } else {
                        val ne = next?.episode
                        BigButton(when { ne == null -> stringResource(R.string.vod_btn_play); next.resume -> stringResource(R.string.vod_btn_resume_episode, ne.season, ne.number); else -> stringResource(R.string.vod_btn_play_episode, ne.season, ne.number) },
                            Modifier.fillMaxWidth().padding(top = 14.dp), enabled = ne != null, icon = R.drawable.ic_ph_play) { ne?.let { play(it.streamUrl, name(it), it.remoteId, if (next.resume) next.startMs else 0) } }
                        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            save(org.imdtv.iptvtv.data.downloads.canDownload(eps.firstOrNull()?.streamUrl))
                            Chip(stringResource(if (fav) R.string.vod_btn_favourited else R.string.vod_btn_favourite)) { vm.toggleFavourite(item) }
                            Chip(stringResource(if (later) R.string.watchlist_in else R.string.watchlist_add), selected = later, onClick = ::putBy)
                            if (ne != null) Chip(stringResource(R.string.vod_btn_mark_episode_watched, ne.number)) { watched(true, ne.remoteId) }
                            if (eps.size > 1) Chip(stringResource(R.string.shuffle_btn)) { vm.shuffle(item)?.let { play(it.streamUrl, name(it), it.remoteId, 0) } }
                            extra()
                        }
                    }
                    d?.plot?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 15.sp, lineHeight = 21.sp, color = Color(0xFFD5DDDE), maxLines = if (more) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { more = !more }.padding(vertical = 14.dp)) }
                    d?.director?.let { Text(stringResource(R.string.vod_director, it), fontSize = 13.sp, color = c.muted) }
                    if (cast.isEmpty()) d?.cast?.let { Text(stringResource(R.string.vod_cast, it), fontSize = 13.sp, lineHeight = 18.sp, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)) }
                }
            }
            if (cast.isNotEmpty()) item("cast") { Box(Modifier.windowInsetsPadding(side)) { Column { CastRow(cast, onActor) } } }
            if (item.kind == Kind.SERIES) {
                item("seasons") {
                    if (d == null) Quiet(stringResource(R.string.vod_loading_episodes))
                    else LazyRow(state = rememberLazyListState(seasons.indexOf(season).coerceAtLeast(0)), contentPadding = PaddingValues(horizontal = EDGE, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(seasons) { n -> Chip(stringResource(R.string.vod_season_tab, n), n == season) { picked = n } } }
                }
                items(eps.filter { it.season == season }, key = { "e" + it.remoteId }) { ep ->
                    val r = mine.find { it.episode == ep.remoteId }
                    Row(Modifier.windowInsetsPadding(side).fillMaxWidth().tap({ menu = ep }) { play(ep.streamUrl, name(ep), ep.remoteId, resumeAt(r)) }.padding(horizontal = EDGE, vertical = 8.dp)) {
                        Box(Modifier.size(128.dp, 72.dp).clip(RoundedCornerShape(10.dp)).background(c.vodCard), contentAlignment = Alignment.Center) {
                            AsyncImage(ep.thumb ?: d?.backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) { if (r?.completed == true) Text("✓", fontSize = 16.sp, color = c.accent) else Glyph(R.drawable.ic_ph_play, size = 20.dp) }
                            if (r != null && !r.completed && r.durationMs > 0) Progress(r.positionMs.toFloat() / r.durationMs, Modifier.align(Alignment.BottomCenter).padding(5.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("${ep.number}. ${ep.title}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            listOfNotNull(ep.durationSecs?.takeIf { it > 0 }?.let { duration(it * 1000L) }, savedNow.let { saved.of(ep) }?.let { downloadText(context, it) }).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString("  ·  "), fontSize = 12.sp, color = c.muted) }
                            ep.plot?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                        }
                        IconTap(R.drawable.ic_ph_more, stringResource(R.string.phone_more), size = 20.dp, target = 40.dp) { menu = ep }
                    }
                }
            }
            if (like.isNotEmpty()) item("like") { PosterRow(stringResource(R.string.vod_more_like_this), like, vm, onOpen); Spacer(Modifier.height(20.dp)) }
        }
        IconTap(R.drawable.ic_ph_back, stringResource(R.string.phone_back), Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp), fill = Color(0x99000000), onClick = onBack)
    }
    menu?.let { ep ->
        val r = mine.find { it.episode == ep.remoteId }
        Sheet("${ep.number}. ${ep.title}", { menu = null }) {
            SheetRow(stringResource(R.string.vod_btn_play), icon = R.drawable.ic_ph_play) { menu = null; play(ep.streamUrl, name(ep), ep.remoteId, resumeAt(r)) }
            if (resumeAt(r) > 0) SheetRow(stringResource(R.string.vod_menu_play_from_start), icon = R.drawable.ic_ph_prev) { menu = null; play(ep.streamUrl, name(ep), ep.remoteId, 0) }
            if (stremio) SheetRow(stringResource(R.string.vod_btn_choose_source), icon = R.drawable.ic_ph_guide) { menu = null; source(ep.streamUrl, name(ep), ep.remoteId, resumeAt(r)) }
            SheetRow(stringResource(if (r?.completed == true) R.string.vod_menu_mark_unwatched else R.string.vod_btn_mark_watched), icon = R.drawable.ic_ph_star_off) { menu = null; watched(r?.completed != true, ep.remoteId) }
            if (org.imdtv.iptvtv.data.downloads.canDownload(ep.streamUrl)) SheetRow(downloadText(context, saved.of(ep)), icon = R.drawable.ic_download) { menu = null; saved.press(ep, name(ep)) }
        }
    }
    if (lists) ListsMenu(vm, item, phone = true) { lists = false }
    DownloadMenus(vm, saved, item, next?.episode, eps.filter { it.season == season }, phone = true, onAll = onDownloads)
    pick?.let { p -> PickSheet(p.title, p.labels, p.focus, { pick = null }) { i -> pick = null; p.choose(i) } }
}
