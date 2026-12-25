package org.imdtv.iptvtv.ui.vod

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.downloads.HERE
import org.imdtv.iptvtv.data.downloads.downloadDrives
import org.imdtv.iptvtv.data.downloads.acceptPicked
import org.imdtv.iptvtv.data.downloads.canWrite
import org.imdtv.iptvtv.data.downloads.picked
import org.imdtv.iptvtv.data.downloads.pickedName
import org.imdtv.iptvtv.data.downloads.stillPicked
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.recording.FileStore
import org.imdtv.iptvtv.recording.RecStorage
import org.imdtv.iptvtv.ui.MenuFrame
import org.imdtv.iptvtv.ui.MenuItem
import org.imdtv.iptvtv.ui.phone.Sheet
import org.imdtv.iptvtv.ui.phone.SheetRow
import org.imdtv.iptvtv.ui.theme.LocalTheme
import java.io.File

/** A place downloads can go: [to] as the setting has it. */
internal data class DownloadPlace(val to: String, val name: String, val free: Long?, val gone: Boolean = false)

/** This device, each drive or memory card, and the folder picked last, if any. */
internal fun downloadPlaces(context: Context, now: String?): List<DownloadPlace> {
    val drives = downloadDrives(context)
    return listOf(DownloadPlace(HERE, context.getString(R.string.vod_rec_store_internal_title), context.filesDir.usableSpace)) +
        drives.map { d -> DownloadPlace(d.path, driveName(context, d.parentFile!!), d.parentFile!!.usableSpace) } +
        when {
            now == null || now == HERE || drives.any { it.path == now } -> emptyList()
            picked(now) -> listOf(DownloadPlace(now, treeName(context, now), null, gone = !stillPicked(context, now)))
            else -> listOf(DownloadPlace(now, context.getString(R.string.vod_rec_usb), null, gone = true))
        }
}

/** The one in use; with nothing chosen, where recordings go. */
internal fun currentPlace(context: Context, places: List<DownloadPlace>, s: AppSettings): DownloadPlace =
    places.find { it.to == s.downloadTo } ?: (if (s.downloadTo == null && s.recordTo == RecStorage.USB)
        places.filter { it.to != HERE }.let { l -> l.find { File(it.to).parent == s.recordUsbPath?.let { p -> File(p).parent } } ?: l.firstOrNull() } else null) ?: places.first()

private fun driveName(context: Context, dir: File): String =
    runCatching { context.getSystemService(StorageManager::class.java).getStorageVolume(dir)?.getDescription(context) }.getOrNull() ?: context.getString(R.string.vod_rec_usb)

private fun treeName(context: Context, tree: String): String = runCatching { pickedName(DocumentsContract.getTreeDocumentId(Uri.parse(tree))) }.getOrNull() ?: context.getString(R.string.dl_to_folder)

/** Android's own folder picker is here. TV boxes often have none, or only a stand-in that says so. */
internal fun canPickFolder(context: Context): Boolean =
    context.packageManager.queryIntentActivities(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 0).any { "stub" !in it.activityInfo.packageName }

/** Save Downloads To: draws [row] with the place in use, and the choice when it is pressed. */
@Composable
internal fun DownloadPlaceChoice(/** On the phone layout's own page: a sheet instead of the TV's menu. */ phone: Boolean = false, row: @Composable (value: String, onClick: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val c = (context.applicationContext as IptvApp).container
    val s by c.settings.settings.collectAsState(AppSettings())
    var open by remember { mutableStateOf(false) }
    val places by produceState<List<DownloadPlace>?>(null, s.downloadTo, open) { value = withContext(Dispatchers.IO) { downloadPlaces(context, s.downloadTo) } }
    val now = places?.let { currentPlace(context, it, s) }
    // Tried first: a place that can't be written to isn't taken.
    fun use(to: String, tree: Uri? = null) { open = false; c.background.launch {
        val ok = withContext(Dispatchers.IO) { if (tree != null) acceptPicked(context, tree) else if (to == HERE || picked(to)) true else canWrite(FileStore(RecStorage.USB, File(to))) }
        if (ok) c.settings.update { it.copy(downloadTo = to) }
        else withContext(Dispatchers.Main) { android.widget.Toast.makeText(context, R.string.dl_to_nowrite, android.widget.Toast.LENGTH_LONG).show() }
    } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) use(tree.toString(), tree)
    }
    row(when { now == null -> ""; now.gone -> stringResource(R.string.dl_to_gone, now.name); else -> now.name }) { open = true }
    val list = places
    val canPick = remember { canPickFolder(context) }
    fun choose() { open = false; runCatching { pick.launch(null) }.onFailure { android.widget.Toast.makeText(context, R.string.dl_to_no_picker, android.widget.Toast.LENGTH_LONG).show() } }
    if (open && list != null && phone) Sheet(stringResource(R.string.dl_to), { open = false }) {
        Text(stringResource(R.string.dl_to_note), fontSize = 13.sp, lineHeight = 17.sp, color = LocalTheme.current.colors.muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp))
        list.forEach { p -> SheetRow(p.name, selected = p == now, note = if (p.gone) stringResource(R.string.dl_f_place) else p.free?.let { stringResource(R.string.dl_free, Formatter.formatShortFileSize(context, it)) }) { if (!p.gone) use(p.to) } }
        if (canPick) SheetRow(stringResource(R.string.dl_to_choose)) { choose() }
    } else if (open && list != null) MenuFrame(stringResource(R.string.dl_to), onDismiss = { open = false }) { first ->
        Text(stringResource(R.string.dl_to_note), fontSize = 13.sp, lineHeight = 17.sp, color = LocalTheme.current.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
        list.forEach { p ->
            MenuItem((if (p == now) "✓  " else "     ") + p.name, if (p == now) Modifier.focusRequester(first) else Modifier, enabled = !p.gone,
                note = if (p.gone) stringResource(R.string.dl_f_place) else p.free?.let { stringResource(R.string.dl_free, Formatter.formatShortFileSize(context, it)) }) { use(p.to) }
        }
        if (canPick) MenuItem("     " + stringResource(R.string.dl_to_choose), Modifier) { choose() }
    }
}
