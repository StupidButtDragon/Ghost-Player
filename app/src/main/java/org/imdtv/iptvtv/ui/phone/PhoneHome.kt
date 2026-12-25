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

import org.imdtv.iptvtv.ui.home.*
import org.imdtv.iptvtv.ui.vod.VodItem
import org.imdtv.iptvtv.ui.vod.progressFraction

/** Home: carry on where you left off, and what's on now on the channels you use. */
@Composable
internal fun PhoneHome(m: PhoneModels, onFull: (ChannelEntity) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit, onLive: () -> Unit) {
    val live = m.live; val vod = m.vod
    val s by live.settings.collectAsState()
    val movies by remember { vod.continueWatchingOf(Kind.MOVIE) }.collectAsState(null)
    val series by remember { vod.continueWatchingOf(Kind.SERIES) }.collectAsState(null)
    val fresh by vod.newEpisodes.collectAsState()
    val later by remember { vod.watchlistAll }.collectAsState(emptyList())
    val named by vod.lists.collectAsState()
    val saved by vod.downloadedAll.collectAsState()
    val progress by vod.progress.collectAsState()
    val favourites by live.favouriteChannels.collectAsState()
    val recents by live.recents.collectAsState()
    val progs by live.homeProgrammes.collectAsState()
    val now by live.now.collectAsState()
    val sportChannels by live.homeSportChannels.collectAsState()
    val sportNow by live.homeSportNow.collectAsState()
    val games by produceState(emptyList<org.imdtv.iptvtv.data.sports.Game>(), s.sportsTab) { if (s.sportsTab) value = m.sports.savedToday() }
    val sport = remember(sportChannels, sportNow, games, now) { sportOnNow(sportChannels, sportNow, games, now) }
    val soon = remember(progs, favourites, recents, now) { startingIn(progs, favourites + recents, now + 1, now + 3_600_000L) }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    var open by remember { mutableStateOf<Pair<ChannelEntity, GuideProgramme>?>(null) }
    val profiles by m.app.profiles.collectAsState()
    val hidden = s.homeHidden
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppLogo(Modifier.height(34.dp))
            Spacer(Modifier.weight(1f))
            profiles.find { it.active }?.takeIf { profiles.size > 1 }?.let { p -> ProfileGhost(p.colour, Modifier.padding(end = 4.dp).size(34.dp).clip(CircleShape).clickable(onClick = onSettings).semantics { contentDescription = p.name }) }
            IconTap(R.drawable.ic_soon, stringResource(R.string.soon_title), onClick = m.app::openSoon)
            IconTap(R.drawable.ic_tab_search, stringResource(R.string.live_tab_search), onClick = onSearch)
            IconTap(R.drawable.ic_tab_settings, stringResource(R.string.live_tab_settings), onClick = onSettings)
        }
        val empty = movies?.isEmpty() == true && series?.isEmpty() == true && favourites.isEmpty() && recents.isEmpty() && sport.isEmpty() && later.isEmpty() && fresh.isEmpty() && saved.isEmpty() && named.all { it.items.isEmpty() }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            item("top") { Spacer(Modifier.height(1.dp)) } // the list holds on to its first row: rows that come in above it would be off the screen
            if (empty) item("empty") { Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                GhostScene(Modifier.height(190.dp))
                Text(stringResource(R.string.phone_home_empty), fontSize = 15.sp, lineHeight = 21.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 18.dp))
                BigButton(stringResource(R.string.phone_open_live), icon = R.drawable.ic_tab_live, onClick = onLive)
            } }
            // Channels with something to say first: what's on now on the favourites, as wide cards.
            if (favourites.isNotEmpty() && "favourites" !in hidden) item("fav") { Channels(R.string.home_row_favourites, favourites.map { it to onNow(progs, it, now) }, live, now, onLong = { menu = it }) { ch, _ -> onFull(ch) } }
            if (fresh.isNotEmpty() && "newep" !in hidden) item("newep") { Posters(R.string.newep_row, fresh, progress, m.app::open) }
            movies?.takeIf { it.isNotEmpty() && "movies" !in hidden }?.let { l -> item("movies") { Posters(R.string.home_row_movies, l, progress, m.app::open) } }
            series?.takeIf { it.isNotEmpty() && "series" !in hidden }?.let { l -> item("series") { Posters(R.string.home_row_series, l, progress, m.app::open) } }
            if (later.isNotEmpty() && "watchlist" !in hidden) item("watchlist") { Posters(R.string.watchlist_title, later.take(30), progress, m.app::open) }
            if ("lists" !in hidden) named.filter { it.items.isNotEmpty() }.forEach { l -> item("list${l.id}") { Posters(R.string.lists_title, l.items.take(30), progress, m.app::open, l.name) } }
            if (saved.isNotEmpty() && "downloads" !in hidden) item("downloads") { Posters(R.string.dl_title, saved.take(30), progress, m.app::open, onAll = m.app::openDownloads) }
            if (sport.isNotEmpty() && "sport" !in hidden) item("sport") { Channels(R.string.home_row_sport, sport, live, now, onLong = { menu = it }) { ch, _ -> onFull(ch) } }
            if (soon.isNotEmpty() && "soon" !in hidden) item("soon") { Channels(R.string.home_row_soon, soon.map { it.ch to it.p }, live, now, onLong = { menu = it }) { ch, p -> if (p != null) open = ch to p else onFull(ch) } }
            if (recents.isNotEmpty() && "recent" !in hidden) item("recent") { Channels(R.string.home_row_recent, recents.map { it to onNow(progs, it, now) }, live, now, onLong = { menu = it }) { ch, _ -> onFull(ch) } }
            if (!empty && "multiview" !in hidden) item("multiview") {
                Head(stringResource(R.string.home_row_multiview))
                Row(Modifier.padding(horizontal = EDGE).fillMaxWidth().clip(CARD).background(Color(0x1AFFFFFF)).clickable(onClick = m.app::openMultiWatch).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_ph_multi, size = 28.dp, tint = LocalTheme.current.colors.accent)
                    Text(stringResource(R.string.home_multiview_card), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(start = 14.dp))
                }
            }
        }
    }
    menu?.let { ChannelSheet(live, it, onFull) { menu = null } }
    open?.let { (ch, p) -> ProgrammeSheet(live, ch, p, onFull) { open = null } }
}

@Composable
private fun Posters(title: Int, list: List<VodItem>, progress: List<org.imdtv.iptvtv.data.db.ProgressEntity>, onOpen: (VodItem) -> Unit, name: String? = null, onAll: (() -> Unit)? = null) {
    Head(name ?: stringResource(title), if (onAll != null) Modifier.fillMaxWidth().clickable(onClick = onAll) else Modifier)
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { "${it.kind}${it.id}" }) { PosterCard(it, 112.dp, progressFraction(it, progress)) { onOpen(it) } } }
}

@Composable
private fun Channels(title: Int, list: List<Pair<ChannelEntity, GuideProgramme?>>, live: LiveViewModel, now: Long, onLong: (ChannelEntity) -> Unit, onClick: (ChannelEntity, GuideProgramme?) -> Unit) {
    val c = LocalTheme.current.colors
    val strip by live.strip.collectAsState()
    val logos by live.logoSource.collectAsState()
    Head(stringResource(title))
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.first.id }) { (ch, p) ->
            Column(Modifier.width(184.dp).clip(CARD).background(Color(0x1AFFFFFF)).tap({ onLong(ch) }) { onClick(ch, p) }) {
                Box(Modifier.fillMaxWidth().height(92.dp).background(c.vodCard), contentAlignment = Alignment.Center) {
                    ChannelLogo(ch, logos, Modifier.size(112.dp, 56.dp), 14.sp)
                    p?.icon?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    if (p != null) Progress(progressOf(p, now), Modifier.align(Alignment.BottomCenter))
                }
                Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Text(p?.title ?: ch.displayName(strip), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when { p == null -> stringResource(R.string.live_no_guide_info); p.start > now -> clockTime(p.start) + "  ·  " + ch.displayName(strip); else -> ch.displayName(strip) }, fontSize = 12.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
