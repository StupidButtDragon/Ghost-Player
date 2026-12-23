package org.imdtv.iptvtv.ui.settings

import org.imdtv.iptvtv.ui.onTouchTap
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import org.imdtv.iptvtv.R

import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.settings.DEFAULT_GUIDE_ORDER
import org.imdtv.iptvtv.ui.theme.LocalTheme

import android.net.Uri
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.data.epg.EpgImporter
import org.imdtv.iptvtv.data.db.ORIGIN_EPGSHARE
import org.imdtv.iptvtv.data.settings.GuideKind
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import org.imdtv.iptvtv.data.db.EpgSourceEntity
import org.imdtv.iptvtv.data.epg.OFFSET_STEPS
import org.imdtv.iptvtv.data.epg.formatOffset
import org.imdtv.iptvtv.data.epg.offsetOf
import androidx.compose.foundation.layout.width
import org.imdtv.iptvtv.data.settings.EPG_INTERVALS

/**
 * A choice from [values] in a ▾ menu. It was a ‹ › stepper on Left/Right, but then Left never left the row: at the bottom of
 * TV guide (EPG), Left changed Past days to keep instead of going back to the groups (#157).
 */
@Composable
fun <T> StepperRow(title: String, explanation: String, values: List<T>, current: T, label: (T) -> String, modifier: Modifier = Modifier,
    onChange: (T) -> Unit) = ChoiceRow(title, explanation, values, current, { label(it) }, modifier, onPick = onChange)

/**
 * A time offset: + or − picked from a list, then the hours and minutes typed with numbers only (user, 15 Dec: no full
 * keyboard). A plain row until OK, then the sign, two number boxes, Save and Cancel; a bad one says how to write it.
 */
@Composable
fun OffsetEntryRow(vm: SettingsViewModel, title: String, explanation: String, minutes: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val bad = stringResource(R.string.set_a_offset_bad)
    var editing by remember { mutableStateOf(false) }
    var minus by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf("") }
    var mins by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val signFocus = remember { FocusRequester() }
    fun close() { runCatching { rowFocus.requestFocus() }; editing = false }
    BackHandler(enabled = editing && !picking) { close() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingRow(title, explanation + "\n" + stringResource(R.string.set_a_offset_hint), formatOffset(minutes), modifier.focusRequester(rowFocus)) {
            minus = minutes < 0; hours = (kotlin.math.abs(minutes) / 60).toString(); mins = "%02d".format(kotlin.math.abs(minutes) % 60); editing = true
        }
        if (editing) {
            LaunchedEffect(Unit) { withFrameNanos { }; runCatching { signFocus.requestFocus() } }
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (minus) "−" else "+", Modifier.focusRequester(signFocus)) { picking = true }
                org.imdtv.iptvtv.ui.Field(stringResource(R.string.set_a_offset_hours), hours, KeyboardType.Number, modifier = Modifier.width(150.dp)) { hours = it.filter(Char::isDigit).take(2) }
                Text(":", fontSize = 20.sp, color = Color.White)
                org.imdtv.iptvtv.ui.Field(stringResource(R.string.set_a_offset_minutes), mins, KeyboardType.Number, modifier = Modifier.width(150.dp)) { mins = it.filter(Char::isDigit).take(2) }
            }
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                PillButton(stringResource(R.string.set_a_save)) { offsetOf(minus, hours, mins)?.let(onChange) ?: vm.notice(bad); close() }
                PillButton(stringResource(R.string.set_a_cancel)) { close() }
            }
            if (picking) org.imdtv.iptvtv.ui.ContextMenu(title, listOf("+" to { minus = false; picking = false }, "−" to { minus = true; picking = false }), if (minus) 1 else 0) { picking = false }
        }
    }
}

fun sourceLabel(s: EpgSourceEntity) = s.name ?: android.net.Uri.parse(s.url).host ?: s.url

/** Errors first, so a failing source isn't hidden behind a good one. */
fun guideStatus(sources: List<EpgSourceEntity>, off: Set<String> = emptySet()): String? =
    // A guide switched off is never fetched again, so its last error would stay here for good.
    sources.filter { it.url !in off }.mapNotNull { it.lastStatus }.let { all -> all.firstOrNull { !it.startsWith("OK") } ?: all.firstOrNull() }

/** How a guide source is doing, in one word beside its name. */
enum class GuideRowState(@androidx.annotation.StringRes val labelRes: Int) {
    OFF(R.string.epg_off), NEW(R.string.epg_new), OK(R.string.epg_ok), BAD(R.string.epg_bad)
}

fun guideRowState(s: EpgSourceEntity, off: Set<String>) = when {
    s.url in off -> GuideRowState.OFF
    s.lastStatus == null -> GuideRowState.NEW
    s.lastStatus.startsWith("OK") -> GuideRowState.OK
    else -> GuideRowState.BAD
}

/** "OK · 12:04 · 229k programmes" → "12:04 · 229k programmes": the row's state already says it works. */
fun guideDetail(status: String) = status.removePrefix("OK").trimStart(' ', '·')

/**
 * The TV guide (EPG) group. Laid out as OwnTV's (GPL-3.0, see NOTICE): the update row, the guides themselves with one row
 * each, and the few settings most people need; the rest is under More guide settings.
 */
@Composable
fun EpgGroupRows(vm: SettingsViewModel, first: Modifier, sourcesOpener: Modifier, moreOpener: Modifier, onOpenSources: () -> Unit, onOpenMore: () -> Unit) {
    val s by vm.settings.collectAsState()
    val sources by vm.activeSources.collectAsState()
    val updating by vm.guideUpdating.collectAsState()
    val waiting by vm.guideWaiting.collectAsState()
    val live = vm.providers.collectAsState().value.filterNot { it.type.mediaServer }
    val active = vm.providerId.collectAsState().value.let { id -> live.find { it.id == id } }
    SettingRow(stringResource(R.string.set_a_update_now), if (waiting != null) org.imdtv.iptvtv.ui.live.guideWaitText(waiting!!).trim() else if (updating) vm.guideProgress.collectAsState().value?.let { guideProgressText(it) } ?: stringResource(R.string.set_a_updating_guide) else stringResource(R.string.set_a_download_guide),
        null, first, busy = updating) { vm.refreshGuide() }
    if (active != null) {
        SettingsHeading(R.string.epg_your_guides)
        key(active.id) { GuideSourceRows(vm, active, sources, remember { FocusRequester() }) }
    }
    if (live.size > 1 || active == null && live.isNotEmpty())
        SettingRow(stringResource(R.string.epg_playlists), stringResource(R.string.epg_playlists_expl), "›", sourcesOpener) { onOpenSources() }
    SettingsHeading(R.string.epg_settings)
    if (active != null && sources.isNotEmpty()) GuideOffsetRow(vm, active.id, sources)
    ChoiceRow(stringResource(R.string.set_a_update_every), stringResource(R.string.set_a_update_every_expl), EPG_INTERVALS, s.epgUpdateIntervalHours, { pluralStringResource(R.plurals.set_a_hours, it, it) }, default = AppSettings().epgUpdateIntervalHours) { h ->
        vm.update { it.copy(epgUpdateIntervalHours = h) }
    }
    StepperRow(stringResource(R.string.set_a_days_keep), stringResource(R.string.set_a_days_keep_expl), (1..14).toList(), s.epgDaysToKeep, { "$it" }) { n ->
        vm.update { it.copy(epgDaysToKeep = n) }
    }
    SettingRow(stringResource(R.string.epg_more), stringResource(R.string.epg_more_expl), "›", moreOpener) { onOpenMore() }
}

/** One offset for every source: each has its own, so setting one left the channels matched to the others unchanged. */
@Composable
private fun GuideOffsetRow(vm: SettingsViewModel, providerId: Long, sources: List<EpgSourceEntity>) =
    OffsetEntryRow(vm, stringResource(R.string.epg_offset), stringResource(R.string.epg_offset_expl),
        sources.map { it.offsetMinutes }.distinct().singleOrNull() ?: 0) { vm.setOffsetAll(providerId, it) }

/** A playlist's guides: add one (typed or by phone), then a row for each, whose OK opens everything that can be done to it. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun GuideSourceRows(vm: SettingsViewModel, p: org.imdtv.iptvtv.data.db.ProviderEntity, sources: List<EpgSourceEntity>, first: FocusRequester) {
    val settings by vm.settings.collectAsState()
    val used by remember(p.id) { vm.guideUse(p.id) }.collectAsState(emptyMap())
    val progress by vm.guideProgress.collectAsState()
    var menu by remember { mutableStateOf<Long?>(null) }
    var openSource by remember { mutableStateOf(false) }
    val rows = remember { mutableMapOf<Long, FocusRequester>() }
    EditRow(stringResource(R.string.epg_add_guide), stringResource(R.string.set_a_add_source_expl), null, "", Modifier.focusRequester(first), KeyboardType.Uri) { url ->
        if (Uri.parse(url).host != null) vm.addSource(p.id, url)
    }
    // #40: the same phone form as Add playlist; each address sent (several: spaces or commas between) is added as if typed.
    var phone by remember { mutableStateOf(false) }
    val qrSpot = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(phone) { if (phone) { kotlinx.coroutines.delay(150); qrSpot.bringIntoView() } } // the address under the QR starts off screen
    SettingRow(stringResource(R.string.epg_add_phone), stringResource(R.string.epg_add_phone_expl), null) { phone = !phone }
    if (phone) PhoneFormQr("addepg", stringResource(R.string.epg_add_guide), emptyList(), "",
        listOf(org.imdtv.iptvtv.data.support.PhoneField("url", stringResource(R.string.set_b_epg_urls))),
        onSubmit = { form ->
            form["url"].orEmpty().split(Regex("""[\s,]+""")).filter { Uri.parse(it).host != null }.forEach { vm.addSource(p.id, it) }
        }, Modifier.fillMaxWidth().padding(top = 6.dp).bringIntoViewRequester(qrSpot),
        done = stringResource(R.string.set_a_phone_epg_done))
    if (sources.isEmpty()) Text(stringResource(R.string.epg_none), fontSize = 14.sp, color = LocalTheme.current.colors.muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
    val own = remember(p) { vm.ownGuideUrls(p) }
    @Composable fun row(s: EpgSourceEntity) = key(s.id) {
        val state = guideRowState(s, settings.guidesOff)
        val running = progress?.takeIf { it.stage != org.imdtv.iptvtv.work.GuideStage.MATCHING && it.source == sourceLabel(s) }
        val origin = stringResource(if (s.origin == ORIGIN_EPGSHARE) R.string.set_a_guide_open_source else if (s.url in own) R.string.set_a_sources_provider else R.string.set_a_sources_yours)
        val detail = if (running != null) guideProgressText(running) else when (state) {
            GuideRowState.OFF -> stringResource(R.string.epg_pause_note)
            GuideRowState.NEW -> origin
            GuideRowState.BAD -> stringResource(R.string.epg_failed, s.lastStatus.orEmpty())
            GuideRowState.OK -> listOfNotNull(origin, stringResource(R.string.epg_channels_n, used[s.id] ?: 0), guideDetail(s.lastStatus.orEmpty()),
                stringResource(R.string.epg_offset_of, formatOffset(s.offsetMinutes)).takeIf { s.offsetMinutes != 0 }).joinToString(" · ")
        }
        SettingRow(sourceLabel(s), detail, stringResource(state.labelRes) + " ›", Modifier.focusRequester(rows.getOrPut(s.id) { FocusRequester() }), busy = running != null) { menu = s.id }
    }
    val (open, others) = sources.partition { it.origin == ORIGIN_EPGSHARE }
    others.sortedBy { it.url !in own }.forEach { row(it) }
    // The open-source guide is a file per country: many rows nobody needs to read through, so they fold into one.
    if (open.size <= 3) open.forEach { row(it) }
    else {
        SettingRow(stringResource(R.string.set_a_guide_open_source), stringResource(R.string.epg_channels_n, open.sumOf { used[it.id] ?: 0 }),
            "${open.size} " + if (openSource) "▴" else "▾") { openSource = !openSource }
        if (openSource) open.forEach { row(it) }
    }
    sources.find { it.id == menu }?.let { s ->
        GuideSourceMenu(vm, s, s.url !in settings.guidesOff, onRemove = { menu = null; runCatching { first.requestFocus() }; vm.removeSource(p.id, s.id) }) {
            menu = null; runCatching { rows[s.id]?.requestFocus() }
        }
    }
}

private enum class SourceStep { MENU, RENAME, OFFSET, REMOVE }

/** OK on a guide: on/off, its time offset, rename and remove, in a window in the middle of the screen. */
@Composable
private fun GuideSourceMenu(vm: SettingsViewModel, s: EpgSourceEntity, on: Boolean, onRemove: () -> Unit, onDismiss: () -> Unit) {
    var step by remember { mutableStateOf(SourceStep.MENU) }
    val back = { step = SourceStep.MENU }
    val label = sourceLabel(s)
    androidx.compose.runtime.CompositionLocalProvider(org.imdtv.iptvtv.ui.LocalMenuCentred provides true) {
        when (step) {
            SourceStep.MENU -> org.imdtv.iptvtv.ui.MenuFrame(label, onDismiss) { f ->
                org.imdtv.iptvtv.ui.MenuItem(stringResource(if (on) R.string.epg_turn_off else R.string.epg_turn_on), Modifier.focusRequester(f)) { vm.setGuideOn(s.url, !on); onDismiss() }
                org.imdtv.iptvtv.ui.MenuItem(stringResource(R.string.epg_offset_of, formatOffset(s.offsetMinutes)), Modifier, more = true) { step = SourceStep.OFFSET }
                // The app adds and removes the open-source guides itself (they follow the countries shown): those only turn off.
                if (s.origin != ORIGIN_EPGSHARE) {
                    org.imdtv.iptvtv.ui.MenuItem(stringResource(R.string.set_a_rename), Modifier, more = true) { step = SourceStep.RENAME }
                    org.imdtv.iptvtv.ui.MenuItem(stringResource(R.string.epg_remove), Modifier, more = true, note = EpgImporter.logUrl(s.url)) { step = SourceStep.REMOVE }
                }
            }
            SourceStep.RENAME -> org.imdtv.iptvtv.ui.TextPrompt(stringResource(R.string.set_a_rename), s.name.orEmpty(), stringResource(R.string.set_a_rename_expl, label),
                onSave = { vm.renameSource(s.id, it); onDismiss() }, onDismiss = back)
            SourceStep.OFFSET -> {
                val steps = remember { (OFFSET_STEPS + s.offsetMinutes).distinct().sorted() }
                org.imdtv.iptvtv.ui.ContextMenu(stringResource(R.string.set_a_time_offset, label), steps.map { m -> formatOffset(m) to { vm.setOffset(s.id, m); onDismiss() } }, steps.indexOf(s.offsetMinutes), back)
            }
            SourceStep.REMOVE -> org.imdtv.iptvtv.ui.ContextMenu(stringResource(R.string.epg_remove_expl, label),
                listOf(stringResource(R.string.set_a_cancel) to back, stringResource(R.string.epg_remove) to onRemove), back)
        }
    }
}

/** More guide settings: what most people never need to touch. */
@Composable
fun EpgMorePage(vm: SettingsViewModel, modifier: Modifier, first: FocusRequester, onClose: () -> Unit) {
    val s by vm.settings.collectAsState()
    val active = vm.providerId.collectAsState().value.let { id -> vm.providers.collectAsState().value.find { it.id == id && !it.type.mediaServer } }
    var confirmClear by remember { mutableStateOf(false) }
    var osPrompt by remember { mutableStateOf(false) }
    BackHandler { onClose() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(R.string.epg_more), fontSize = 20.sp, color = Color.White, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
    SettingsHeading(R.string.set_h_updates, top = false)
    ChoiceRow(stringResource(R.string.set_a_update_speed), stringResource(R.string.set_a_update_speed_expl), org.imdtv.iptvtv.data.settings.UpdateSpeed.entries, s.updateSpeed,
        { stringResource(it.labelRes) }, Modifier.focusRequester(first), default = AppSettings().updateSpeed) { v -> vm.update { it.copy(updateSpeed = v) } }
    SwitchRow(stringResource(R.string.set_a_update_on_start), stringResource(R.string.set_a_update_on_start_expl), s.epgUpdateOnStart) { on ->
        vm.update { it.copy(epgUpdateOnStart = on) }
    }
    SwitchRow(stringResource(R.string.set_a_update_on_playlist), stringResource(R.string.set_a_update_on_playlist_expl), s.epgUpdateOnPlaylistChange) { on ->
        vm.update { it.copy(epgUpdateOnPlaylistChange = on) }
    }
    SettingsHeading(R.string.set_h_missing)
    SwitchRow(stringResource(R.string.set_a_borrow_guide), stringResource(R.string.set_a_borrow_guide_expl),
        s.borrowSiblingGuide) { on -> vm.setBorrowSiblingGuide(on) }
    SwitchRow(stringResource(R.string.set_a_name_guide), stringResource(R.string.set_a_name_guide_expl), s.nameGuideAuto) { on -> vm.update { it.copy(nameGuideAuto = on) } }
    SettingsHeading(R.string.set_h_vod_categories)
    SwitchRow(stringResource(R.string.set_a_auto_guide), stringResource(R.string.set_a_auto_guide_expl), s.autoGuide) { on -> vm.update { it.copy(autoGuide = on) } }
    if (s.autoGuide) {
        val langs by vm.languages.collectAsState()
        val countries = langs.flatMap { it.countries }.filter { it.shown && it.country != null }.distinctBy { it.country }.sortedBy { it.label }
        val all = stringResource(R.string.set_a_auto_guide_all)
        ChoiceRow(stringResource(R.string.set_a_auto_guide_country), stringResource(R.string.set_a_auto_guide_country_expl),
            (listOf("") + countries.mapNotNull { it.country } + s.autoGuideCountry).distinct(), s.autoGuideCountry,
            { v -> if (v.isEmpty()) all else org.imdtv.iptvtv.data.catalogue.countryLabel(v) }, default = "") { v -> vm.update { it.copy(autoGuideCountry = v) } }
    }
    SettingsHeading(R.string.set_h_sources)
    PriorityRows(R.string.set_a_priority_where_guides, s.guideOrder, GuideKind.entries, 3, { stringResource(it.labelRes) }, defaults = DEFAULT_GUIDE_ORDER) { order ->
        // #135: open-source first downloads every shown country's guide, which is slow; offer the page that turns them off.
        if (order.firstOrNull() == GuideKind.OPEN_SOURCE && s.guideOrder.firstOrNull() != GuideKind.OPEN_SOURCE) osPrompt = true
        vm.setGuideOrder(order)
    }
    // The menu title stops at 2 lines: the explanation goes in the body.
    if (osPrompt) org.imdtv.iptvtv.ui.MenuFrame(stringResource(R.string.set_a_guide_open_source), { osPrompt = false }) { f ->
        Text(stringResource(R.string.set_a_os_prompt), fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(bottom = 10.dp))
        org.imdtv.iptvtv.ui.MenuItem(stringResource(R.string.set_a_os_prompt_choose), Modifier.focusRequester(f)) { osPrompt = false; onClose() }
        org.imdtv.iptvtv.ui.MenuItem(stringResource(R.string.set_a_os_prompt_later), Modifier) { osPrompt = false }
    }
    // #149: the provider's archive can run off from its guide; this moves only the times asked for in catch-up.
    if (active != null) OffsetEntryRow(vm, stringResource(R.string.set_a_catchup_offset), stringResource(R.string.set_a_catchup_offset_expl), active.catchUpOffsetMinutes) { vm.setCatchUpOffset(active.id, it) }
    SettingsHeading(R.string.set_h_storage)
    StepperRow(stringResource(R.string.set_a_past_days_keep), stringResource(R.string.set_a_past_days_keep_expl), (0..7).toList(), s.epgPastDays, { "$it" }) { n ->
        vm.update { it.copy(epgPastDays = n) }
    }
    SettingRow(
        stringResource(R.string.set_a_clear_guide),
        if (confirmClear) stringResource(R.string.set_a_clear_guide_confirm) else stringResource(R.string.set_a_clear_guide_expl),
        null,
    ) { if (confirmClear) { vm.clearGuideData(); confirmClear = false } else confirmClear = true }
    }
}

/** EPG sources: one row per playlist, each opening its sources (as the group's own list). */
@Composable
fun EpgSourcesPage(vm: SettingsViewModel, modifier: Modifier, first: FocusRequester, park: () -> Unit,
                   /** Sets the pane's enter target: focus comes back from the parked group, and the pane's enter rule would pick the first row. */ setEnter: (FocusRequester?) -> Unit, onClose: () -> Unit) {
    val all by vm.providers.collectAsState()
    val providers = all.filterNot { it.type.mediaServer } // Plex, Jellyfin, SMB…: no live TV, so no guide
    var open by remember { mutableStateOf<Long?>(null) }
    val rows = remember { mutableMapOf<Long, FocusRequester>() }
    var refocus by remember { mutableStateOf<Long?>(null) }
    val single = providers.singleOrNull()?.id // one playlist: straight to its sources
    val shown = providers.find { it.id == (open ?: single) }
    // Swapping the rows removes the focused one, which would drop focus to the Settings root: park it first.
    BackHandler { if (open != null && single == null) { park(); refocus = open; open = null } else onClose() }
    LaunchedEffect(open) { val t = refocus?.let(rows::get) ?: first; setEnter(t); withFrameNanos { }; runCatching { t.requestFocus() }; setEnter(null); refocus = null }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (shown != null && single == null) stringResource(R.string.set_a_epg_sources_of, shown.name) else stringResource(R.string.epg_playlists), fontSize = 20.sp, color = Color.White,
            modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
        if (shown == null) providers.forEachIndexed { i, p ->
            key(p.id) {
                val sources by remember(p.id) { vm.sources(p.id) }.collectAsState(emptyList())
                val r = rows.getOrPut(p.id) { FocusRequester() }
                SettingRow(p.name, stringResource(R.string.epg_playlists_expl), "${sources.size} ›",
                    (if (i == 0) Modifier.focusRequester(first) else Modifier).focusRequester(r)) { park(); open = p.id }
            }
        } else key(shown.id) {
            val sources by remember(shown.id) { vm.sources(shown.id) }.collectAsState(emptyList())
            GuideSourceRows(vm, shown, sources, first)
            SettingsHeading(R.string.set_a_time_offsets)
            if (sources.isNotEmpty()) GuideOffsetRow(vm, shown.id, sources)
            OffsetEntryRow(vm, stringResource(R.string.set_a_catchup_offset), stringResource(R.string.set_a_catchup_offset_expl), shown.catchUpOffsetMinutes) { vm.setCatchUpOffset(shown.id, it) }
        }
    }
}

/** #162: "Downloading UK1 (2 of 6) · 0:42": the stage, then a stopwatch from the run's start that ticks each second. */
@Composable
fun guideProgressText(p: org.imdtv.iptvtv.work.GuideProgress, /** The guide's status line: no guide name, which cut the time off. */ short: Boolean = false): String {
    val now by androidx.compose.runtime.produceState(System.currentTimeMillis(), p.started) {
        while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000) }
    }
    val stage = if (short && p.stage != org.imdtv.iptvtv.work.GuideStage.MATCHING) stringResource(R.string.live_updating_guide).trim() + " (${p.i}/${p.n})" else when (p.stage) {
        org.imdtv.iptvtv.work.GuideStage.DOWNLOADING -> stringResource(R.string.set_a_guide_downloading, p.source, p.i, p.n)
        org.imdtv.iptvtv.work.GuideStage.SAVING -> stringResource(R.string.set_a_guide_saving, p.source, p.i, p.n)
        org.imdtv.iptvtv.work.GuideStage.MATCHING -> stringResource(R.string.set_a_guide_matching)
    }
    return "$stage · ${stopwatch(now - p.started)}"
}

/** 42 s → "0:42", 1 h 2 min → "1:02:00". */
internal fun stopwatch(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
