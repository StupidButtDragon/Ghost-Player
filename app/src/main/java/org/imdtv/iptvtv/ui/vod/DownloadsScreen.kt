package org.imdtv.iptvtv.ui.vod

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.downloads.DownloadEntity
import org.imdtv.iptvtv.data.downloads.DownloadStatus
import org.imdtv.iptvtv.ui.FocusBox
import org.imdtv.iptvtv.ui.onLongOk
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeBackground

internal fun downloadTitle(context: Context, d: DownloadEntity) = if (d.season != null) context.getString(R.string.vod_episode_title, d.name, d.season, d.number) else d.name

/** How a download stands, and its size: "Downloading: 45% · 1.2 GB". */
internal fun downloadLine(context: Context, d: DownloadEntity, holding: Boolean, noWifi: Boolean): String =
    listOfNotNull(if (d.status == DownloadStatus.DONE) d.episodeTitle?.takeIf { it.isNotBlank() } else downloadText(context, d, holding, noWifi),
        (d.total ?: d.bytes).takeIf { it > 0 }?.let { android.text.format.Formatter.formatShortFileSize(context, it) }).joinToString("  ·  ")

/** Wi-Fi is waited for: only mobile data (or a phone's hotspot) is there. */
@Composable
internal fun rememberNoWifi(vm: VodViewModel): Boolean {
    val only by vm.downloadWifiOnly.collectAsState()
    val context = LocalContext.current
    val metered by produceState(false) { val cm = context.getSystemService(ConnectivityManager::class.java); while (true) { value = runCatching { cm.activeNetwork == null || cm.isActiveNetworkMetered }.getOrDefault(false); delay(3_000) } }
    return only && metered
}

/** TV: what was saved to watch without the internet, and what is being saved. OK plays, or opens a menu; so does holding OK. */
@Composable
fun DownloadsScreen(vm: VodViewModel, onStarted: (String) -> Unit) {
    val c = LocalTheme.current.colors
    val context = LocalContext.current
    val list by vm.downloads.collectAsState()
    val holding by vm.downloadsHolding.collectAsState()
    val wifi by vm.downloadWifiOnly.collectAsState()
    val noWifi = rememberNoWifi(vm)
    val kids by vm.kidsInUse.collectAsState()
    var menu by remember { mutableStateOf<Long?>(null) }
    val first = remember { FocusRequester() }
    val start = remember { vm.downloadFocus ?: vm.downloads.value.firstOrNull()?.id }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().themeBackground(c.vodBg).padding(horizontal = 50.dp).padding(top = 34.dp)) {
        Text(stringResource(R.string.dl_title), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            item("wifi") { FocusBox({ vm.setDownloadWifiOnly(!wifi) }, if (start == null) Modifier.focusRequester(first) else Modifier) { f ->
                Row(line(f), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dl_wifi), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (f) c.onFocus else Color.White)
                        Text(stringResource(R.string.dl_wifi_expl), fontSize = 12.sp, color = if (f) c.onFocus.copy(alpha = .75f) else c.muted)
                    }
                    org.imdtv.iptvtv.ui.settings.Toggle(wifi, f)
                }
            } }
            if (!kids) item("place") { DownloadPlaceChoice { place, open -> FocusBox(open) { f ->
                Row(line(f), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dl_to), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (f) c.onFocus else Color.White)
                        Text(stringResource(R.string.dl_to_expl), fontSize = 12.sp, color = if (f) c.onFocus.copy(alpha = .75f) else c.muted)
                    }
                    Text(place, fontSize = 14.sp, color = if (f) c.onFocus else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp).widthIn(max = 280.dp))
                }
            } } }
            if (list.isEmpty()) item("none") { Text(stringResource(R.string.dl_none), fontSize = 15.sp, color = c.muted, modifier = Modifier.padding(14.dp)) }
            items(list, key = { it.id }) { d ->
                FocusBox({ if (d.status == DownloadStatus.DONE) vm.playDownload(d, onStarted) else menu = d.id },
                    (if (d.id == start) Modifier.focusRequester(first) else Modifier).onLongOk { menu = d.id }, onFocused = { vm.downloadFocus = d.id }) { f ->
                    Row(line(f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp, 54.dp).clip(RoundedCornerShape(5.dp)).background(c.vodCard)) { d.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(downloadTitle(context, d), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (f) c.onFocus else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(downloadLine(context, d, holding, noWifi), fontSize = 12.sp, color = if (f) c.onFocus.copy(alpha = .75f) else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (d.status == DownloadStatus.RUNNING) DownloadBar(d, Modifier.padding(top = 6.dp).width(320.dp))
                        }
                    }
                }
            }
        }
    }
    list.find { it.id == menu }?.let { d -> DownloadMenu(vm, d, downloadTitle(context, d), phone = false, onPlay = { vm.playDownload(d, onStarted) }, onAll = null) { menu = null } }
}

@Composable
private fun line(f: Boolean) = LocalTheme.current.colors.let { c -> Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (f) c.focus else c.cell).padding(horizontal = 16.dp, vertical = 9.dp) }

@Composable
internal fun DownloadBar(d: DownloadEntity, modifier: Modifier) = Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55808080))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth((d.percent ?: 0) / 100f).background(LocalTheme.current.colors.accent))
}
