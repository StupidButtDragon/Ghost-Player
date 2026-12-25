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

import org.imdtv.iptvtv.data.catalogue.countryLabel
import org.imdtv.iptvtv.data.catalogue.languageOf
import org.imdtv.iptvtv.data.catalogue.tvLanguage
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.source.StalkerLogin
import java.util.Locale

/** Adding (or changing) a playlist, and the questions after it. [first]: nothing has been added yet. */
@Composable
internal fun PhoneSetup(m: PhoneModels, editId: Long?, first: Boolean, onOtherWays: () -> Unit) {
    val app = m.app
    val state by app.form.collectAsState()
    val editing by produceState<ProviderEntity?>(null, editId) { value = editId?.let { app.provider(it) } }
    if (editId != null && editing == null) return
    // Kept here, over the pages that come and go while it loads: a failed add comes back with what was typed.
    val form = remember(editing?.id) { SetupFields(editing) }
    when {
        state.busy -> Loading(state, app::leaveImport)
        state.countries != null -> Countries(state, app::chooseCountries)
        state.popular != null -> Popular(state, app::pickFavourites)
        state.result != null -> Done(state) { if (state.job != FormJob.EDIT) app.done() else app.back() }
        else -> Form(m, form, editing, first, state, onOtherWays)
    }
}

private class SetupFields(p: ProviderEntity?) {
    private val stalker = p?.takeIf { it.type == ProviderType.STALKER }?.let { StalkerLogin.from(it.username, it.password) }
    var type by mutableStateOf(p?.type ?: ProviderType.XTREAM)
    var url by mutableStateOf(p?.url.orEmpty())
    var user by mutableStateOf(p?.username.orEmpty())
    var pass by mutableStateOf(p?.password.orEmpty().substringBefore('\n'))
    var deviceId by mutableStateOf(stalker?.deviceId.orEmpty())
    var deviceId2 by mutableStateOf(stalker?.deviceId2.orEmpty())
    var model by mutableStateOf(stalker?.model.orEmpty())
    var epg by mutableStateOf("")
    var agent by mutableStateOf(p?.userAgent.orEmpty())
    var name by mutableStateOf(p?.name.orEmpty())
    var off by mutableStateOf("")
    var more by mutableStateOf(false)
    fun secret() = if (type == ProviderType.STALKER) StalkerLogin(user, pass, deviceId, deviceId2, model).packed().orEmpty() else pass
}

@Composable
private fun Form(m: PhoneModels, f: SetupFields, editing: ProviderEntity?, first: Boolean, state: FormState, onOtherWays: () -> Unit) {
    val c = LocalTheme.current.colors
    Column(Modifier.fillMaxSize().imePadding()) {
        if (!first) PageBar(if (editing == null) stringResource(R.string.set_b_add_playlist) else stringResource(R.string.set_b_edit_playlist, editing.name), { m.app.back() })
        Scrolling {
            if (first) Column(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                GhostScene(Modifier.height(130.dp))
                Text(stringResource(R.string.pl_welcome), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, start = 16.dp, end = 16.dp))
                Text(stringResource(R.string.phone_welcome_expl), fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp))
            }
            Column(Modifier.widthIn(max = 640.dp).padding(horizontal = EDGE, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                if (editing == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { FORM_TYPES.forEach { t -> Chip(typeName(t), t == f.type) { f.type = t } } }
                Entry(stringResource(when (f.type) { ProviderType.M3U -> R.string.set_b_playlist_url; ProviderType.STALKER -> R.string.set_b_portal_url; else -> R.string.set_b_server_url }), f.url, keyboard = KeyboardType.Uri, hint = "http://") { f.url = it }
                when (f.type) {
                    ProviderType.STALKER -> {
                        Entry(stringResource(R.string.set_b_mac_form), f.user, hint = "00:1A:79:…") { f.user = it }
                        Entry(stringResource(R.string.set_b_serial_optional), f.pass) { f.pass = it }
                    }
                    ProviderType.DISPATCHARR -> { Entry(stringResource(R.string.dis_api_key), f.pass, keyboard = KeyboardType.Password, secret = true) { f.pass = it }; Text(stringResource(R.string.dis_key_hint), fontSize = 13.sp, color = c.muted) }
                    ProviderType.M3U -> if (editing == null) Entry(stringResource(R.string.set_b_epg_urls), f.epg, keyboard = KeyboardType.Uri) { f.epg = it }
                    else -> { Entry(stringResource(R.string.set_b_username), f.user) { f.user = it }; Entry(stringResource(R.string.set_b_password), f.pass, keyboard = KeyboardType.Password, secret = true) { f.pass = it } }
                }
                Entry(stringResource(R.string.set_b_name_optional), f.name, last = !f.more) { f.name = it }
                if (f.more) {
                    if (f.type == ProviderType.STALKER) {
                        Entry(stringResource(R.string.set_b_device_id), f.deviceId) { f.deviceId = it }
                        Entry(stringResource(R.string.set_b_device_id2), f.deviceId2) { f.deviceId2 = it }
                        Entry(stringResource(R.string.set_b_stb_model), f.model) { f.model = it }
                    }
                    Entry(stringResource(R.string.set_b_user_agent), f.agent, last = true) { f.agent = it }
                    if (editing == null) {
                        Text(stringResource(R.string.set_b_content_load), fontSize = 13.sp, color = c.muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(Kind.LIVE to R.string.set_a_kind_live, Kind.MOVIE to R.string.set_a_kind_movies, Kind.SERIES to R.string.set_a_kind_series).forEach { (k, l) -> Chip(stringResource(l), k.name !in f.off.split(',')) { f.off = toggleKind(f.off, k) } } }
                    }
                } else Text(stringResource(R.string.phone_more_options), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.accent, modifier = Modifier.clickable { f.more = true }.padding(vertical = 8.dp))
                state.error?.let { Text(it, fontSize = 14.sp, lineHeight = 19.sp, color = Color(0xFFFF8A80)) }
                BigButton(stringResource(if (editing == null) R.string.set_b_add_playlist else R.string.set_b_save), Modifier.fillMaxWidth(), enabled = f.url.isNotBlank()) {
                    m.app.save(f.type, f.url.trim(), f.user.trim(), f.secret(), f.epg, f.agent, editing, f.name, f.off)
                }
                if (state.keyAnyway) BigButton(stringResource(R.string.dis_save_anyway), Modifier.fillMaxWidth(), primary = false) { m.app.save(f.type, f.url, f.user, editing?.password.orEmpty(), f.epg, f.agent, editing, f.name, f.off, keyChecked = true) }
                if (first) BigButton(stringResource(R.string.phone_other_ways), Modifier.fillMaxWidth(), primary = false, onClick = onOtherWays)
                if (editing == null) { ServicesHint(Modifier.fillMaxWidth().padding(top = 8.dp)); SupportCard() }
            }
        }
    }
}

@Composable
private fun Loading(state: FormState, onLeave: () -> Unit) {
    val c = LocalTheme.current.colors
    val load = state.load ?: return
    var asking by remember { mutableStateOf(false) }
    val undoes = state.job != FormJob.EDIT && state.result == null
    val leave = { if (undoes) asking = true else onLeave() }
    BackHandler(onBack = leave)
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(500); value = System.currentTimeMillis() } }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    fun n(i: Int) = String.format(locale, "%,d", i)
    Scrolling(Modifier.padding(24.dp)) {
        GhostScene(Modifier.align(Alignment.CenterHorizontally).height(170.dp))
        Text(if (state.job == FormJob.EDIT) stringResource(R.string.pl_updating_title, state.name) else stringResource(R.string.pl_loading_title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 18.dp))
        Text(stringResource(R.string.pl_loading_expl), fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, modifier = Modifier.padding(vertical = 8.dp))
        load.steps.forEach { s ->
            val going = s.startedAt != null && !s.finished
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { if (s.finished) Text("✓", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.accent) else if (going) Spinner(size = 18.dp) else Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0x40FFFFFF))) }
                Text(stringResource(when (s.row) { LoadRow.CONNECT -> if (state.m3u) R.string.pl_download else R.string.pl_connect; LoadRow.CHANNELS -> R.string.pl_channels; LoadRow.MOVIES -> R.string.pl_movies; LoadRow.SERIES -> R.string.pl_series; LoadRow.POPULAR -> R.string.pl_popular }),
                    fontSize = 16.sp, color = if (s.finished || going) Color.White else c.muted, modifier = Modifier.weight(1f).padding(start = 12.dp))
                val done = s.done; val total = s.total; val started = s.startedAt
                val value = when {
                    s.count != null -> n(s.count); s.finished || started == null -> null
                    done != null && total != null -> stringResource(R.string.pl_of, n(done), n(total)); done != null -> n(done)
                    else -> ((now - started) / 1000).coerceAtLeast(0).let { "%d:%02d".format(it / 60, it % 60) }
                }
                if (value != null) Text(value, fontSize = 14.sp, color = c.muted)
            }
        }
        BigButton(stringResource(if (state.result != null) R.string.set_b_skip else if (state.job == FormJob.EDIT) R.string.pl_continue_background else R.string.set_b_cancel), Modifier.fillMaxWidth().padding(top = 18.dp), primary = false, onClick = leave)
    }
    if (asking && undoes) Sheet(stringResource(R.string.pl_cancel_add_q), { asking = false }) {
        Quiet(stringResource(R.string.pl_cancel_expl), Modifier.padding(horizontal = 4.dp))
        SheetRow(stringResource(R.string.pl_keep_loading)) { asking = false }
        SheetRow(stringResource(R.string.pl_yes_cancel)) { asking = false; onLeave() }
    }
}

/** Which languages and countries to show: the phone's own language is offered in one tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Countries(state: FormState, onDone: (Set<String?>?, Boolean) -> Unit) {
    val countries = state.countries ?: return
    val c = LocalTheme.current.colors
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val other = stringResource(R.string.pl_other)
    var selected by remember { mutableStateOf(countries.filter { !it.hidden }.mapTo(HashSet()) { it.country } as Set<String?>) }
    val languages = remember { languageOptions(countries, tvLanguage()) }
    val sorted = remember { countries.sortedByDescending { it.channels } }
    fun lang(l: String) = if (l == "Other") other else languageName(l, locale)
    fun done() = onDone(selected.ifEmpty { null }, false)
    BackHandler { done() }
    Column(Modifier.fillMaxSize()) {
        Scrolling(Modifier.weight(1f).padding(horizontal = EDGE)) {
            Text(stringResource(R.string.pl_countries_title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 18.dp))
            Text(stringResource(R.string.pl_countries_expl), fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, modifier = Modifier.padding(vertical = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.pl_select_all)) { selected = countries.mapTo(HashSet()) { it.country } }
                Chip(stringResource(R.string.pl_select_none)) { selected = emptySet() }
            }
            Text(stringResource(R.string.pl_languages), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                languages.forEach { l -> Chip(lang(l.language) + "  " + l.channels, l.countries.all { it.country in selected }) { selected = toggled(selected, l.countries) } }
            }
            Text(stringResource(R.string.pl_countries), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                sorted.forEach { o ->
                    val code = o.country
                    val name = when { code == null -> other; code.startsWith("lang:") -> lang(languageOf(code)); ':' in code -> countryLabel(code); else -> Locale("", code).getDisplayCountry(locale) }
                    Chip(name + "  " + o.channels, code in selected) { selected = toggled(selected, listOf(o)) }
                }
            }
        }
        BigButton(if (selected.isEmpty()) stringResource(R.string.pl_choose_one) else stringResource(R.string.pl_continue), Modifier.fillMaxWidth().padding(EDGE), enabled = selected.isNotEmpty()) { done() }
    }
}

@Composable
private fun Popular(state: FormState, onDone: (List<Long>) -> Unit) {
    val countries = state.popular ?: return
    val c = LocalTheme.current.colors
    val picked = remember { mutableStateListOf<Long>() }
    var at by remember { mutableIntStateOf(0) }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    fun chosen() = countries.flatMap { it.picks }.map { it.channelId }.distinct().filter { it in picked }
    BackHandler { onDone(chosen()) }
    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.pl_fav_title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = EDGE, end = EDGE, top = 18.dp))
        Text(stringResource(R.string.phone_fav_expl), fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp))
        if (countries.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(countries.size) { i -> Chip(Locale("", countries[i].country).getDisplayCountry(locale), i == at) { at = i } } }
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), contentPadding = PaddingValues(EDGE), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(countries[at].picks, key = { it.channelId }) { p ->
                val on = p.channelId in picked
                Row(Modifier.clip(CARD).background(if (on) c.accent.copy(alpha = .22f) else VEIL).border(1.5.dp, if (on) c.accent else Color.Transparent, CARD).clickable { if (!picked.remove(p.channelId)) picked.add(p.channelId) }.semantics { selected = on }.heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Glyph(if (on) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off, size = 20.dp, tint = if (on) Color(0xFFFFD54F) else c.muted)
                }
            }
        }
        Row(Modifier.padding(EDGE), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton(stringResource(R.string.set_b_skip), Modifier.weight(1f), primary = false) { onDone(emptyList()) }
            BigButton(stringResource(R.string.pl_continue) + if (picked.isEmpty()) "" else " (${picked.size})", Modifier.weight(1f)) { onDone(chosen()) }
        }
    }
}

@Composable
private fun Done(state: FormState, onFinish: () -> Unit) {
    val r = state.result ?: return
    val c = LocalTheme.current.colors
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    BackHandler(onBack = onFinish)
    Scrolling(Modifier.padding(24.dp)) {
        GhostScene(Modifier.align(Alignment.CenterHorizontally).height(200.dp))
        Text(stringResource(if (state.job == FormJob.EDIT) R.string.pl_updated_title else R.string.pl_done_title), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 20.dp))
        if (state.name.isNotEmpty()) Text(state.name, fontSize = 15.sp, color = c.muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        listOf(R.string.vod_search_channels to r.channels, R.string.live_tab_movies to r.movies, R.string.live_tab_series to r.series).filter { it.second > 0 }.forEach { (l, n) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(stringResource(l), fontSize = 16.sp, color = Color.White, modifier = Modifier.weight(1f)); Text(String.format(locale, "%,d", n), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.accent) }
        }
        state.notice?.let { Text(it, fontSize = 14.sp, color = c.muted, modifier = Modifier.padding(top = 8.dp)) }
        if (state.guide) Text(stringResource(R.string.set_b_guide_loading).trim(), fontSize = 14.sp, color = c.muted, modifier = Modifier.padding(top = 8.dp))
        BigButton(stringResource(if (state.job != FormJob.EDIT) R.string.set_b_watch else R.string.set_b_finish), Modifier.fillMaxWidth().padding(top = 22.dp), onClick = onFinish)
    }
}
