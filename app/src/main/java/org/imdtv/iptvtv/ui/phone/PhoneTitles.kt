package org.imdtv.iptvtv.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.addons.CastMember
import org.imdtv.iptvtv.data.downloads.DownloadStatus
import org.imdtv.iptvtv.ui.*
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.vod.*

/** Who is in a title; a tap opens their page. */
@Composable
internal fun CastRow(cast: List<CastMember>, onActor: (CastMember) -> Unit) {
    Head(stringResource(R.string.cast_btn))
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE - 6.dp)) { items(cast, key = { it.id }) { p ->
        Column(Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).clickable { onActor(p) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Face(p.name, p.photo, 72.dp)
            Text(p.name, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            p.role?.let { Text(it, fontSize = 11.sp, lineHeight = 14.sp, color = LocalTheme.current.colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
        }
    } }
}

/** An actor, and what else they are in here. */
@Composable
internal fun PhoneActor(vm: VodViewModel, id: Long, name: String, onBack: () -> Unit, onOpen: (VodItem) -> Unit) {
    val c = LocalTheme.current.colors
    val s = rememberActor(vm, id)
    val page = s.page
    var more by rememberSaveable(id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PageBar(name, onBack)
        LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("who") { Column(Modifier.fillMaxWidth().padding(horizontal = EDGE), horizontalAlignment = Alignment.CenterHorizontally) {
                Face(name, page?.person?.photo, 132.dp, Modifier.padding(vertical = 8.dp))
                page?.person?.let { p ->
                    lifeOf(p).takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp)) }
                    p.biography?.let { Text(it, fontSize = 15.sp, lineHeight = 21.sp, color = Color(0xFFD5DDDE), maxLines = if (more) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { more = !more }) }
                }
                if (s.failed) Quiet(stringResource(R.string.actor_fail)) else if (page == null) Spinner(Modifier.padding(24.dp), size = 28.dp)
                else if (page.films.isEmpty() && page.series.isEmpty()) Quiet(stringResource(R.string.actor_none), Modifier.padding(top = 12.dp))
            } }
            if (!page?.films.isNullOrEmpty()) item("films") { PosterRow(stringResource(R.string.actor_films), page!!.films, vm, onOpen) }
            if (!page?.series.isNullOrEmpty()) item("series") { PosterRow(stringResource(R.string.actor_series), page!!.series, vm, onOpen) }
        }
    }
}

/** What was saved to watch without the internet, and what is being saved. */
@Composable
internal fun PhoneDownloads(vm: VodViewModel, onBack: () -> Unit, onStarted: (String) -> Unit) {
    val c = LocalTheme.current.colors
    val context = LocalContext.current
    val list by vm.downloads.collectAsState()
    val holding by vm.downloadsHolding.collectAsState()
    val wifi by vm.downloadWifiOnly.collectAsState()
    val noWifi = rememberNoWifi(vm)
    val kids by vm.kidsInUse.collectAsState()
    var menu by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.dl_title), onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item("wifi") { Box(Modifier.padding(horizontal = EDGE, vertical = 6.dp).clip(CARD).background(Color(0x14FFFFFF))) { Line(stringResource(R.string.dl_wifi), stringResource(R.string.dl_wifi_expl), on = wifi) { vm.setDownloadWifiOnly(!wifi) } } }
            if (!kids) item("place") { Box(Modifier.padding(horizontal = EDGE, vertical = 6.dp).clip(CARD).background(Color(0x14FFFFFF))) { org.imdtv.iptvtv.ui.vod.DownloadPlaceChoice(phone = true) { place, open -> Line(stringResource(R.string.dl_to), value = place, onClick = open) } } }
            if (list.isEmpty()) item("none") { Quiet(stringResource(R.string.dl_none), Modifier.padding(top = 12.dp)) }
            items(list, key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth().tap({ menu = d.id }) { if (d.status == DownloadStatus.DONE) vm.playDownload(d, onStarted) else menu = d.id }.padding(start = EDGE, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp, 78.dp).clip(RoundedCornerShape(8.dp)).background(c.vodCard)) { d.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(downloadTitle(context, d), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(downloadLine(context, d, holding, noWifi), fontSize = 13.sp, lineHeight = 17.sp, color = c.muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        if (d.status == DownloadStatus.RUNNING) DownloadBar(d, Modifier.fillMaxWidth().padding(top = 7.dp))
                    }
                    IconTap(R.drawable.ic_ph_more, stringResource(R.string.phone_more), size = 20.dp) { menu = d.id }
                }
            }
        }
    }
    list.find { it.id == menu }?.let { d -> DownloadMenu(vm, d, downloadTitle(context, d), phone = true, onPlay = { vm.playDownload(d, onStarted) }, onAll = null) { menu = null } }
}
