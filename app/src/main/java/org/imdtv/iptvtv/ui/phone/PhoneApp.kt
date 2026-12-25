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

import android.content.pm.ActivityInfo
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.imdtv.iptvtv.AppContainer
import org.imdtv.iptvtv.ui.search.SearchViewModel
import org.imdtv.iptvtv.ui.settings.SettingsScreen
import org.imdtv.iptvtv.ui.settings.SettingsViewModel
import org.imdtv.iptvtv.ui.sports.SportsViewModel
import org.imdtv.iptvtv.ui.vod.VodViewModel

/** The bottom bar. The guide is a page of its own here; everywhere else in the app it is part of Live. */
internal enum class PhoneTab(val icon: Int, val label: Int) {
    HOME(R.drawable.ic_tab_home, R.string.live_tab_home), LIVE(R.drawable.ic_tab_live, R.string.live_tab_live), GUIDE(R.drawable.ic_ph_guide, R.string.live_tv_guide),
    VOD(R.drawable.ic_tab_movies, R.string.live_tab_movies), SPORTS(R.drawable.ic_tab_sports, R.string.phone_tab_sports),
}

internal fun phoneTabs(vod: Boolean, sports: Boolean) = PhoneTab.entries.filter { (it != PhoneTab.VOD || vod) && (it != PhoneTab.SPORTS || sports) }

/** The bottom bar's page for the screen underneath everything ([root]); null: it isn't one of them. */
internal fun phoneTab(root: Screen, guide: Boolean): PhoneTab? = when (root) {
    Screen.Home -> PhoneTab.HOME
    Screen.Live -> if (guide) PhoneTab.GUIDE else PhoneTab.LIVE
    Screen.Vod -> PhoneTab.VOD
    Screen.Sports -> PhoneTab.SPORTS
    else -> null
}

/** Everything the phone's pages work with: the same view models as the TV's. */
class PhoneModels(val app: AppViewModel, val live: LiveViewModel, val vod: VodViewModel, val settings: SettingsViewModel, val search: SearchViewModel, val sports: SportsViewModel, val container: AppContainer)

/** The app on a phone or tablet: the TV app's own data and player behind pages made for a hand. */
@Composable
fun PhoneApp(m: PhoneModels, activity: android.app.Activity, inPip: Boolean, canPip: Boolean, onPip: () -> Unit, onSound: () -> Unit, onTvLayout: () -> Unit, onExit: () -> Unit) {
    val app = m.app; val live = m.live; val vod = m.vod
    val stack by app.stack.collectAsState()
    val s by app.settings.collectAsState()
    val top = stack.last()
    var guide by rememberSaveable { mutableStateOf(false) }
    var tvSettings by rememberSaveable { mutableStateOf<org.imdtv.iptvtv.ui.settings.SettingsGroup?>(null) }
    var tvSetup by rememberSaveable { mutableStateOf(false) }
    if (top !is Screen.Settings) tvSettings = null
    if (top !is Screen.Setup) tvSetup = false
    val sideways = top is Screen.Player || tvSettings != null || tvSetup || top == Screen.Recordings
    Window(activity, sideways, full = top is Screen.Player || top == Screen.MultiWatch, turns = top == Screen.MultiWatch)

    val startChannel by app.startChannel.collectAsState()
    LaunchedEffect(startChannel) { startChannel?.let { live.startOn(it); app.startChannel.value = null } }
    LaunchedEffect(live) { live.openCatchUp.collect { app.playFullScreen(it, live = false) } }
    LaunchedEffect(live) { live.multiWatch.collect { app.addToMulti(it) } }
    LaunchedEffect(vod) {
        app.player.ended.collect { url ->
            if ((app.stack.value.last() as? Screen.Player)?.live != false) return@collect
            vod.playNext(url)?.let { (item, ep) -> app.retitlePlayer(activity.getString(R.string.vod_episode_title, item.name, ep.season, ep.number)) }
        }
    }
    SideEffect { app.resumeLive = { live.focused.value?.let(live::preview) } }

    // Only the Live page shows what's playing: anywhere else a stream would go on unseen, using data.
    fun hush() { if (app.stack.value.none { it is Screen.Player } && (app.stack.value.last() != Screen.Live || guide)) app.player.stop() }
    val go = { t: PhoneTab ->
        guide = t == PhoneTab.GUIDE
        app.selectTab(when (t) {
            PhoneTab.HOME -> Tab.HOME; PhoneTab.LIVE, PhoneTab.GUIDE -> Tab.LIVE; PhoneTab.SPORTS -> Tab.SPORTS
            PhoneTab.VOD -> if (vod.kind.value == Kind.SERIES) Tab.SERIES else Tab.MOVIES
        })
        hush()
    }
    val full: (ChannelEntity) -> Unit = { ch ->
        live.focused.value = ch; live.preview(ch); live.watched(ch)
        app.playFullScreen(ch.displayName(live.strip.value), live = true)
    }
    // From a list that isn't Live's own: its category becomes Live's, so next / previous go on from it.
    val fromElsewhere: (ChannelEntity) -> Unit = { ch -> live.startOn(ch); app.playFullScreen(ch.displayName(live.strip.value), live = true) }
    val previewFull: () -> Unit = {
        live.previewing?.let { ch ->
            val key = live.playingListKey(ch)
            live.toPlayingList(ch); live.focused.value = ch; live.watched(ch, key)
            app.playFullScreen(ch.displayName(live.strip.value), live = true)
        }
    }
    val tabs = phoneTabs(s.vodTabs, s.sportsTab)
    val tab = phoneTab(stack.first(), guide)
    LaunchedEffect(tabs, tab) { if (tab != null && tab !in tabs) go(PhoneTab.LIVE) }
    val grid by vod.gridCategory.collectAsState()
    BackHandler {
        when {
            tvSettings != null -> tvSettings = null
            tvSetup -> tvSetup = false
            stack.size == 1 && top == Screen.Vod && grid != null -> vod.gridCategory.value = null
            app.back() -> hush()
            top == Screen.Home || top is Screen.Setup || top == Screen.Loading || top == Screen.Profiles -> onExit()
            else -> go(PhoneTab.HOME)
        }
    }

    Box(Modifier.fillMaxSize().phoneBackground()) {
        if (inPip) { Video(app.player, Modifier.fillMaxSize().background(Color.Black)); return@Box }
        val holder = rememberSaveableStateHolder()
        val page = @Composable { bottom: Boolean ->
            val sides = Modifier.fillMaxSize().windowInsetsPadding(if (bottom) WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top) else WindowInsets.safeDrawing)
            // Each page keeps its place (how far it was scrolled) while another is over it.
            val shown = if (top is Screen.Player) stack.last { it !is Screen.Player } else top
            holder.SaveableStateProvider(pageKey(shown, guide)) {
                when (shown) {
                    Screen.Loading, is Screen.Player -> Unit
                    is Screen.Setup -> if (tvSetup) TvCanvas { ProviderFormScreen(app, m.settings, shown.editId) } else Box(sides) { PhoneSetup(m, shown.editId, first = stack.size == 1, onOtherWays = { tvSetup = true }) }
                    Screen.Profiles -> Box(sides) { PhoneProfiles(app) }
                    is Screen.Settings -> tvSettings?.let { group -> TvCanvas {
                        SettingsScreen(m.settings, onProfile = app::useProfile, onAddPlaylist = app::addPlaylist, onEditPlaylist = app::editPlaylist,
                            onDeletePlaylist = app::deletePlaylist, onUsePlaylist = { live.resetForPlaylistSwitch(); app.usePlaylist(it) }, initialGroup = group)
                    } } ?: Box(sides) { PhoneSettings(m, onBack = { app.back() }, onAll = { tvSettings = it }, onRecordings = { app.selectTab(Tab.RECORDINGS) }, onTvLayout = onTvLayout) }
                    Screen.Home -> Box(sides) { PhoneHome(m, onFull = fromElsewhere, onSearch = app::openSearch, onSettings = { app.selectTab(Tab.SETTINGS) }, onLive = { go(PhoneTab.LIVE) }) }
                    Screen.Live -> Box(sides) {
                        if (guide) PhoneGuide(live, onFull = full, onSearch = app::openSearch, onSoon = app::openSoon)
                        else PhoneLive(live, onFull = full, onPreviewFull = previewFull, onSearch = app::openSearch, onAdd = app::addPlaylist, playing = top !is Screen.Player)
                    }
                    Screen.Vod -> Box(sides) { PhoneVod(vod, onOpen = app::open, onSearch = app::openSearch, onDownloads = app::openDownloads) }
                    is Screen.Actor -> Box(sides) { PhoneActor(vod, shown.id, shown.name, onBack = { app.back() }, onOpen = app::open) }
                    Screen.Downloads -> Box(sides) { PhoneDownloads(vod, onBack = { app.back(); hush() }) { app.playFullScreen(it, live = false) } }
                    is Screen.Detail -> Box(Modifier.fillMaxSize()) { PhoneDetail(vod, shown.item, onBack = { app.back(); hush() }, onOpen = app::open, onActor = { app.openActor(it.id, it.name) }, onDownloads = app::openDownloads) { version, url, title, episode, startMs ->
                        if (s.externalPlayer && !url.startsWith("smb://")) vod.play(url, version, episode, startMs, external = title)
                        else { live.player.stop(); vod.play(url, version, episode, startMs); app.playFullScreen(title, live = false) }
                    } }
                    Screen.Search -> Box(sides) { PhoneSearch(m, onBack = { app.back() }, onFull = fromElsewhere, onOpen = app::open) }
                    Screen.OnSoon -> Box(sides) { PhoneSoon(m, onBack = { app.back(); hush() }, onFull = fromElsewhere) }
                    Screen.Sports -> Box(sides) { PhoneSports(m.sports, live, onMatch = app::openMatch) }
                    is Screen.SportsMatch -> Box(sides) { PhoneMatch(m.sports, live, shown.game, onBack = { app.back() }, onFull = fromElsewhere, onFind = { m.search.query.value = ""; app.openSearch() }) }
                    Screen.Recordings -> TvCanvas { org.imdtv.iptvtv.recording.RecordingsScreen(null, app::playRecording, Modifier.padding(24.dp)) }
                    Screen.MultiWatch -> PhoneMulti(app, live, onBack = { app.back(); hush() }, onFull = { ch -> app.leaveMulti(); fromElsewhere(ch) })
                }
            }
        }
        val bar = tab != null && stack.last { it !is Screen.Player } == stack.first()
        // The page under the player isn't drawn: two views would fight over the one picture.
        if (top !is Screen.Player) Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { page(bar) }
            if (bar) BottomBar(tabs, tab, go)
        } else key(top.recordingId, top.live) { PhonePlayer(m, top, onBack = { app.back(); hush() }, canPip = canPip, onPip = onPip, onSound = onSound) }

        CompositionLocalProvider(LocalMenuCentred provides true) { Prompts(m, top, s, fromElsewhere) }
    }
}

private fun pageKey(s: Screen, guide: Boolean) = when (s) {
    Screen.Live -> if (guide) "guide" else "live"
    is Screen.Detail -> "detail:${s.item.kind}:${s.item.id}"
    is Screen.SportsMatch -> "match:${s.game.id}"
    is Screen.Setup -> "setup:${s.editId}"
    is Screen.Settings -> "settings"
    else -> s.toString()
}

/** Questions and notices over every page, the same as the TV's. */
@Composable
private fun BoxScope.Prompts(m: PhoneModels, top: Screen, s: org.imdtv.iptvtv.data.settings.AppSettings, watch: (ChannelEntity) -> Unit) {
    val app = m.app
    val from: (ChannelEntity) -> Unit = { ch -> while (app.stack.value.last() is Screen.Player && app.back()) Unit; watch(ch) }
    org.imdtv.iptvtv.recording.PromptHost(m.container.recordings) { if ((app.stack.value.last() as? Screen.Player)?.live == true) app.back() }
    if (top != Screen.Profiles) {
        org.imdtv.iptvtv.ui.live.ReminderPrompt(m.live, from)
        LaunchedEffect(s.sportsReminders, s.sportsTeams) { if (s.sportsReminders) m.sports.watchReminders() }
        LaunchedEffect(s.sportsAlerts, s.sportsTeams) { if (s.sportsAlerts) m.sports.watchScores() }
        org.imdtv.iptvtv.ui.sports.ScoreAlertBar(m.sports, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp))
        org.imdtv.iptvtv.ui.vod.NewEpisodeBar(m.container.newEpisodes, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) { app.openSeries(it.seriesId) }
        org.imdtv.iptvtv.ui.sports.GameReminderPrompt(m.sports, m.live, onWatch = from, onMatch = app::openMatch)
    }
    org.imdtv.iptvtv.ui.StillWatching(app, m.vod)
    org.imdtv.iptvtv.ui.settings.PairingPrompt(m.container.sync)
    ParentalPrompt(m.container.parental, s)
    org.imdtv.iptvtv.data.update.UpdatePrompt(m.container.updater, m.container.background)
    org.imdtv.iptvtv.data.update.WhatsNewPrompt(m.container.updater)
}

@Composable
private fun BottomBar(tabs: List<PhoneTab>, tab: PhoneTab?, go: (PhoneTab) -> Unit) {
    val c = LocalTheme.current.colors
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)
        .clip(RoundedCornerShape(26.dp)).background(Color(0xF0101A1D)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(26.dp)).padding(5.dp)) {
        tabs.forEach { t ->
            val on = t == tab
            Column(Modifier.weight(1f).clip(RoundedCornerShape(21.dp)).background(if (on) c.accent.copy(alpha = .22f) else Color.Transparent).clickable { go(t) }.semantics { selected = on }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(t.icon, size = 24.dp, tint = if (on) c.accent else Color(0xFFB9C4C6))
                Text(stringResource(t.label), fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color.White else Color(0xFFB9C4C6), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp))
            }
        }
    }
}

/** Upright, except where a page is wide ([sideways]); a tablet turns as it is held. The phone's own bars step aside for the player. */
@Composable
private fun Window(activity: android.app.Activity, sideways: Boolean, full: Boolean, /** Either way up, as the phone is held. */ turns: Boolean = false) {
    val tablet = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600
    LaunchedEffect(sideways, tablet, turns) {
        activity.requestedOrientation = if (sideways) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else if (turns) ActivityInfo.SCREEN_ORIENTATION_SENSOR else if (tablet) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    }
    LaunchedEffect(full) {
        runCatching { WindowCompat.getInsetsController(activity.window, activity.window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (full) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        } }
    }
}
