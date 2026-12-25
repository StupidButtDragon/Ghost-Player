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

import android.content.Intent
import android.net.Uri
import org.imdtv.iptvtv.BuildConfig
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.data.settings.ThemeId
import org.imdtv.iptvtv.ui.settings.SettingsGroup
import org.imdtv.iptvtv.ui.settings.SUPPORT_LABEL
import org.imdtv.iptvtv.ui.settings.SupportQr

internal fun openLink(context: android.content.Context, url: String) =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

/** The support chat: a tap opens it on this phone, the code is for someone else's. */
@Composable
internal fun SupportCard(modifier: Modifier = Modifier) {
    val c = LocalTheme.current.colors
    val context = LocalContext.current
    var qr by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().clip(CARD).background(VEIL).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_ph_chat, size = 26.dp, tint = c.accent)
            Text(stringResource(R.string.support_title), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 12.dp))
        }
        Text(stringResource(R.string.support_expl), fontSize = 14.sp, lineHeight = 19.sp, color = c.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton(stringResource(R.string.support_open), Modifier.weight(1f)) { if (!openLink(context, "https://$SUPPORT_LABEL")) qr = true } // nothing on the phone to open it with
            BigButton(stringResource(R.string.support_qr), Modifier.weight(1f), primary = false) { qr = true }
        }
    }
    if (qr) Sheet(stringResource(R.string.support_title), { qr = false }) { SupportQr(Modifier.fillMaxWidth().padding(12.dp)) }
}

@Composable
internal fun Line(title: String, note: String? = null, icon: Int? = null, value: String? = null, on: Boolean? = null, onClick: () -> Unit) {
    val c = LocalTheme.current.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { if (on != null) selected = on }.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, Modifier.padding(end = 14.dp), tint = c.accent)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White)
            if (!note.isNullOrEmpty()) Text(note, fontSize = 13.sp, lineHeight = 17.sp, color = c.muted, modifier = Modifier.padding(top = 1.dp))
        }
        if (value != null) Text(value, fontSize = 14.sp, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp).widthIn(max = 150.dp))
        if (on != null) Box(Modifier.padding(start = 12.dp).size(48.dp, 28.dp).clip(CircleShape).background(if (on) c.accent else Color(0x33FFFFFF)).padding(3.dp), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White)) }
    }
}

@Composable
private fun Block(title: String, content: @Composable ColumnScope.() -> Unit) {
    Head(title)
    Column(Modifier.padding(horizontal = EDGE).fillMaxWidth().clip(CARD).background(VEIL), content = content)
}

/** The settings a phone needs, one under the other; every other one is behind "All settings", in the TV's own pages. */
@Composable
internal fun PhoneSettings(m: PhoneModels, onBack: () -> Unit, onAll: (SettingsGroup) -> Unit, onRecordings: () -> Unit, onTvLayout: () -> Unit) {
    val vm = m.settings; val app = m.app
    val s by vm.settings.collectAsState()
    val playlists by vm.providers.collectAsState()
    val active by vm.providerId.collectAsState()
    val status by vm.playlistUpdate.collectAsState()
    val guide by m.live.guideUpdating.collectAsState()
    val profiles by app.profiles.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().first() }
    var playlist by remember { mutableStateOf<ProviderEntity?>(null) }
    var removing by remember { mutableStateOf<ProviderEntity?>(null) }
    var sheet by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf<ProfileEntity?>(null) }
    val scope = rememberCoroutineScope()
    val updater = m.container.updater
    val update by updater.available.collectAsState()
    var checked by remember { mutableStateOf<String?>(null) }
    val latest = stringResource(R.string.set_b_latest); val noCheck = stringResource(R.string.set_b_check_failed)
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.live_tab_settings), onBack)
        Scrolling {
            Block(stringResource(R.string.set_h_your_playlists)) {
                playlists.forEach { p -> Line(p.name, status[p.id], R.drawable.ic_tab_live, value = if (p.id == active) "✓" else null) { playlist = p } }
                Line(stringResource(R.string.set_b_add_playlist), icon = R.drawable.ic_ph_right, onClick = app::addPlaylist)
                Line(stringResource(R.string.phone_guide_update), if (guide) stringResource(R.string.set_b_guide_loading).trim() else null, R.drawable.ic_ph_guide) { vm.refreshGuide() }
            }
            Block(stringResource(R.string.prof_title)) {
                profiles.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !p.active) { if (p.pin == null) app.useProfile(p) else pin = p }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProfileGhost(p.colour, Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)))
                        Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f).padding(start = 14.dp))
                        if (p.active) Text(stringResource(R.string.prof_in_use), fontSize = 14.sp, color = LocalTheme.current.colors.accent)
                    }
                }
                Line(stringResource(R.string.phone_profiles_manage), stringResource(R.string.prof_add_expl), R.drawable.ic_ph_right) { onAll(SettingsGroup.PROFILES) }
            }
            Block(stringResource(R.string.set_h_playback)) {
                Line(stringResource(R.string.quality_ask), stringResource(R.string.quality_ask_expl), on = s.askQuality) { vm.update { it.copy(askQuality = !it.askQuality) } }
                if (s.askQuality) Line(stringResource(R.string.one_poster), stringResource(R.string.one_poster_expl), on = s.onePoster) { vm.update { it.copy(onePoster = !it.onePoster) } }
                Line(stringResource(R.string.next_popup), stringResource(R.string.next_popup_expl), on = s.upNextPopup) { vm.update { it.copy(upNextPopup = !it.upNextPopup) } }
                Line(stringResource(R.string.set_b_autoplay_next), stringResource(R.string.set_b_autoplay_next_expl), on = s.autoplayNext) { vm.update { it.copy(autoplayNext = !it.autoplayNext) } }
                if (s.autoplayNext) Line(stringResource(R.string.still_title), stringResource(R.string.still_expl), value = if (s.stillWatching == 0) stringResource(R.string.set_b_off) else stringResource(R.string.still_after, s.stillWatching)) { sheet = "still" }
                Line(stringResource(R.string.sound_title), stringResource(R.string.sound_expl), on = s.backgroundSound) { vm.update { it.copy(backgroundSound = !it.backgroundSound) } }
                Line(stringResource(R.string.newep_title), stringResource(R.string.newep_expl), on = s.newEpisodeAlerts) { vm.update { it.copy(newEpisodeAlerts = !it.newEpisodeAlerts) } }
                Line(stringResource(R.string.backup_title), stringResource(R.string.backup_expl), on = s.backupChannel) { vm.update { it.copy(backupChannel = !it.backupChannel) } }
                Line(stringResource(R.string.dl_title), stringResource(R.string.dl_row_expl), R.drawable.ic_download, onClick = app::openDownloads)
                if (s.recordingOn) Line(stringResource(R.string.live_tab_recordings), icon = R.drawable.ic_tab_recordings, onClick = onRecordings)
            }
            Block(stringResource(R.string.set_b_group_appearance)) {
                Line(stringResource(R.string.set_h_theme), value = stringResource(s.theme.labelRes)) { sheet = "theme" }
                Line(stringResource(R.string.set_a_channel_numbers), on = s.showChannelNumbers) { vm.update { it.copy(showChannelNumbers = !it.showChannelNumbers) } }
                Line(stringResource(R.string.set_b_language)) { sheet = "language" }
                Line(stringResource(R.string.device_row), stringResource(R.string.device_row_expl), R.drawable.ic_tab_live, value = stringResource(R.string.device_phone)) { sheet = "tv" }
            }
            Spacer(Modifier.height(16.dp))
            SupportCard(Modifier.padding(horizontal = EDGE))
            Block(stringResource(R.string.set_h_app)) {
                Line(stringResource(R.string.phone_all_settings), stringResource(R.string.phone_all_settings_expl), R.drawable.ic_tab_settings) { onAll(SettingsGroup.PLAYLISTS) }
                val u = update
                Line(stringResource(R.string.set_b_version), checked ?: if (u != null) stringResource(R.string.phone_update_ready, u.version) else stringResource(R.string.phone_update_check), value = BuildConfig.VERSION_NAME) {
                    if (u != null) updater.prompt.value = true
                    else scope.launch { val ok = updater.check(manual = true); checked = if (!ok) noCheck else if (updater.available.value == null) latest else null }
                }
                Line(stringResource(R.string.set_b_group_about), "GPL-3.0") { onAll(SettingsGroup.ABOUT) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    playlist?.let { p -> Sheet(p.name, { playlist = null }) {
        if (p.id != active) SheetRow(stringResource(R.string.phone_use_playlist), icon = R.drawable.ic_ph_play) { m.live.resetForPlaylistSwitch(); app.usePlaylist(p.id); playlist = null }
        SheetRow(stringResource(R.string.set_a_update_playlist), icon = R.drawable.ic_ph_guide) { vm.updatePlaylist(p.id); playlist = null }
        if (!p.type.mediaServer) SheetRow(stringResource(R.string.set_b_edit_playlist, p.name), icon = R.drawable.ic_ph_right) { playlist = null; app.editPlaylist(p.id) }
        SheetRow(stringResource(R.string.set_b_remove), icon = R.drawable.ic_ph_close) { playlist = null; removing = p }
    } }
    removing?.let { p -> Sheet(stringResource(R.string.set_b_remove_q, p.name), { removing = null }) {
        SheetRow(stringResource(R.string.set_b_remove), icon = R.drawable.ic_ph_close) { removing = null; app.deletePlaylist(p.id) }
        SheetRow(stringResource(R.string.set_b_cancel)) { removing = null }
    } }
    when (sheet) {
        "theme" -> PickSheet(stringResource(R.string.set_h_theme), ThemeId.entries.map { stringResource(it.labelRes) }, s.theme.ordinal, { sheet = "" }) { i -> vm.update { it.withTheme(ThemeId.entries[i]) }; sheet = "" }
        "language" -> (listOf("") + AppLanguage.TAGS).let { l -> PickSheet(stringResource(R.string.set_b_language), l.map { if (it.isEmpty()) stringResource(R.string.set_b_system_default) else AppLanguage.nativeName(it) },
            l.indexOf(AppLanguage.get(activity).substringBefore('-').substringBefore(',')), { sheet = "" }) { sheet = ""; AppLanguage.set(activity, l[it]) } }
        "still" -> org.imdtv.iptvtv.ui.settings.STILL_CHOICES.let { l -> PickSheet(stringResource(R.string.still_title), l.map { if (it == 0) stringResource(R.string.set_b_off) else stringResource(R.string.still_after, it) },
            l.indexOf(s.stillWatching), { sheet = "" }) { i -> vm.update { it.copy(stillWatching = l[i]) }; sheet = "" } }
        "tv" -> Sheet(stringResource(R.string.device_row), { sheet = "" }) {
            SheetRow(stringResource(R.string.device_phone), selected = true, note = stringResource(R.string.device_phone_expl), icon = R.drawable.ic_ph_phone) { sheet = "" }
            SheetRow(stringResource(R.string.device_tv), note = stringResource(R.string.device_tv_expl), icon = R.drawable.ic_tab_live) { sheet = ""; onTvLayout() }
        }
    }
    pin?.let { p -> PinPad(p.name, stringResource(R.string.prof_pin_enter), { Pin.matches(it, p.pin) }, onDismiss = { pin = null }) { pin = null; app.useProfile(p) } }
}

/** Who's watching?, before anything else shows. */
@Composable
internal fun PhoneProfiles(app: AppViewModel) {
    val list by app.profiles.collectAsState()
    val busy by app.switching.collectAsState()
    var locked by remember { mutableStateOf<ProfileEntity?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppLogo(Modifier.padding(top = 48.dp).height(38.dp))
        Text(stringResource(R.string.prof_who), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(vertical = 28.dp))
        LazyVerticalGrid(GridCells.Adaptive(130.dp), Modifier.widthIn(max = 640.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(list, key = { it.id }) { p ->
                Column(Modifier.clip(CARD).clickable(enabled = !busy) { if (p.pin == null) app.chooseProfile(p) else locked = p }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ProfileGhost(p.colour, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)))
                    Text((if (p.pin != null) "🔒 " else "") + p.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        if (busy) Spinner(size = 28.dp)
    }
    locked?.let { p -> PinPad(p.name, stringResource(R.string.prof_pin_enter), { Pin.matches(it, p.pin) }, onDismiss = { locked = null }) { locked = null; app.chooseProfile(p) } }
}
