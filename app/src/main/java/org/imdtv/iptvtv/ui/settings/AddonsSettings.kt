package org.imdtv.iptvtv.ui.settings

import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.settings.tmdbInUse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.addons.TmdbStatus

/** Settings › Movies & Series › TMDB ratings: the user's own TMDB key, typed with the remote or sent from a phone. */
@Composable
fun AddonsRows(vm: SettingsViewModel, first: FocusRequester) {
    val s by vm.settings.collectAsState()
    val update = vm::update
    val builtIn = org.imdtv.iptvtv.BuildConfig.TMDB_KEY.isNotEmpty()
    SwitchRow(stringResource(R.string.addons_tmdb_on), stringResource(if (builtIn) R.string.key_tmdb_on_expl else R.string.addons_tmdb_on_expl), s.tmdbOn, Modifier.focusRequester(first)) { on -> update { it.copy(tmdbOn = on) } }
    if (!s.tmdbOn) return
    // With a key built in, the user's own is an override; without one, it's needed.
    if (builtIn) SwitchRow(stringResource(R.string.key_override), stringResource(R.string.key_override_tmdb_expl), s.tmdbOwn) { on -> update { it.copy(tmdbOwn = on) } }
    if (!builtIn || s.tmdbOwn) KeyRows("tmdbkey", R.string.addons_tmdb_key, R.string.addons_tmdb_key_expl, s.tmdbKey) { k -> update { it.copy(tmdbKey = k, tmdbOwn = true) } }
    val inUse = s.tmdbInUse
    val client = (LocalContext.current.applicationContext as IptvApp).container.tmdbClient
    var status by remember { mutableStateOf<TmdbStatus?>(null) }
    var checks by remember { mutableStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(inUse, checks) {
        status = null
        if (inUse.isBlank()) return@LaunchedEffect
        checking = true; status = client.check(inUse); checking = false
    }
    val label = when {
        inUse.isBlank() -> R.string.set_b_not_set
        checking -> R.string.addons_tmdb_checking
        status == TmdbStatus.OK -> R.string.addons_tmdb_works
        status == TmdbStatus.REFUSED -> R.string.addons_tmdb_refused
        status == TmdbStatus.BUSY -> R.string.addons_tmdb_busy
        else -> R.string.addons_tmdb_offline
    }
    // OK checks again; the explanation carries TMDB's required notice.
    SettingRow(stringResource(R.string.addons_tmdb_status), stringResource(R.string.addons_tmdb_notice), stringResource(label), busy = checking) { checks++ }
}

/** A key's own row, hidden once typed, and the phone form that sends it: long keys are slow to type with a remote. */
@Composable
private fun KeyRows(form: String, title: Int, explanation: Int, key: String, onKey: (String) -> Unit) {
    EditRow(stringResource(title), stringResource(explanation), if (key.isEmpty()) stringResource(R.string.set_b_not_set) else "••••••", key, secret = true) { k -> onKey(k.trim()) }
    var phone by remember { mutableStateOf(false) }
    SettingRow(stringResource(R.string.set_b_use_phone), stringResource(explanation), null) { phone = !phone }
    if (phone) PhoneFormQr(form, stringResource(title), emptyList(), "",
        listOf(org.imdtv.iptvtv.data.support.PhoneField("key", stringResource(title), secret = true)),
        onSubmit = { f -> f["key"]?.trim()?.takeIf { it.isNotEmpty() }?.let(onKey) },
        Modifier.fillMaxWidth().padding(top = 6.dp), done = stringResource(R.string.set_b_phone_key_done))
}

/** Settings › SportsHub › TheSportsDB: the user's own paid key instead of the shared free one. */
@Composable
fun SportsDbRows(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    SwitchRow(stringResource(R.string.key_override), stringResource(R.string.sdb_override_expl), s.sportsDbOwn) { on -> update { it.copy(sportsDbOwn = on) } }
    if (!s.sportsDbOwn) return
    KeyRows("sportsdbkey", R.string.sdb_key, R.string.sdb_key_expl, s.sportsDbKey) { k -> update { it.copy(sportsDbKey = k) } }
    if (s.sportsDbKey.isBlank()) return
    val http = (LocalContext.current.applicationContext as IptvApp).container.http
    var status by remember { mutableStateOf<TmdbStatus?>(null) }
    var checks by remember { mutableStateOf(0) }
    LaunchedEffect(s.sportsDbKey, checks) { status = null; status = org.imdtv.iptvtv.data.sports.checkSportsDbKey(http, s.sportsDbKey) }
    SettingRow(stringResource(R.string.addons_tmdb_status), stringResource(R.string.sdb_status_expl), stringResource(when (status) {
        null -> R.string.addons_tmdb_checking; TmdbStatus.OK -> R.string.addons_tmdb_works; TmdbStatus.REFUSED -> R.string.addons_tmdb_refused
        TmdbStatus.BUSY -> R.string.addons_tmdb_busy; TmdbStatus.OFFLINE -> R.string.sdb_offline
    }), busy = status == null) { checks++ }
}
