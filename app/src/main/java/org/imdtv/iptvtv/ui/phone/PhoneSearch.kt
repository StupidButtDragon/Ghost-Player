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

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import org.imdtv.iptvtv.ui.home.onNow
import org.imdtv.iptvtv.ui.vod.VodItem

/** One box over everything: channels, movies, series and what the guide has coming. */
@Composable
internal fun PhoneSearch(m: PhoneModels, onBack: () -> Unit, onFull: (ChannelEntity) -> Unit, onOpen: (VodItem) -> Unit) {
    val vm = m.search; val live = m.live
    val query by vm.query.collectAsState()
    val res by vm.results.collectAsState()
    val guide by vm.guide.collectAsState()
    val favs by live.favouriteIds.collectAsState()
    val now by live.now.collectAsState()
    val focus = remember { FocusRequester() }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    var open by remember { mutableStateOf<Pair<ChannelEntity, GuideProgramme>?>(null) }
    LaunchedEffect(Unit) { vm.warm(); if (query.isEmpty()) { withFrameNanos { }; runCatching { focus.requestFocus() } } }
    val r = res
    val channels = r?.channels?.items.orEmpty()
    val progs by produceState(emptyMap<Long, List<GuideProgramme>>(), channels) { value = if (channels.isEmpty()) emptyMap() else live.programmesNow(channels) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(end = EDGE, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(R.drawable.ic_ph_back, stringResource(R.string.phone_back), onClick = onBack)
            SearchBox(query, stringResource(R.string.live_tab_search), field = Modifier.focusRequester(focus), onSpeak = org.imdtv.iptvtv.ui.search.rememberVoice { vm.query.value = it }) { vm.query.value = it }
        }
        LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (query.isBlank()) { item { Quiet(stringResource(R.string.vod_search_prompt)) }; return@LazyColumn }
            if (r == null) { item { Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) } }; return@LazyColumn }
            val hits = guide?.let { it.today.items + it.later.items }.orEmpty()
            if (channels.isEmpty() && r.movies.items.isEmpty() && r.series.items.isEmpty() && hits.isEmpty()) item { Quiet(stringResource(R.string.vod_no_matches)) }
            if (channels.isNotEmpty()) {
                item { Head(stringResource(R.string.vod_search_channels)) }
                items(channels, key = { "c${it.id}" }) { ch -> Box(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) { ChannelLine(ch, onNow(progs, ch, now), now, false, ch.id in favs, live, onStar = { live.toggleFavourite(ch) }, onLong = { menu = ch }) { onFull(ch) } } }
            }
            for ((title, list) in listOf(R.string.live_tab_movies to r.movies.items, R.string.live_tab_series to r.series.items)) if (list.isNotEmpty()) item {
                Head(stringResource(title))
                LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { it.id }) { PosterCard(it, 112.dp) { onOpen(it) } } }
            }
            if (hits.isNotEmpty()) {
                item { Head(stringResource(R.string.live_tv_guide)) }
                items(hits.size) { i -> hits[i].let { h -> SheetRow(h.p.title, note = dayDate(h.p.start) + "  ·  " + clockTime(h.p.start) + "  ·  " + h.ch.displayName(live.strip.value)) { open = h.ch to h.p } } }
            }
        }
    }
    menu?.let { ChannelSheet(live, it, onFull) { menu = null } }
    open?.let { (ch, p) -> ProgrammeSheet(live, ch, p, onFull) { open = null } }
}
