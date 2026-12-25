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

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import org.imdtv.iptvtv.data.addons.SkipKind
import org.imdtv.iptvtv.data.addons.SkipMode
import org.imdtv.iptvtv.data.settings.VideoAspect
import org.imdtv.iptvtv.player.nextShade
import org.imdtv.iptvtv.player.playErrorText
import org.imdtv.iptvtv.ui.home.progressOf

/** "1:02:03" */
internal fun timeLabel(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** Where a sideways swipe ends: the whole width is [span] ms, or the film if that is shorter. */
internal fun swipeTo(from: Long, dx: Float, width: Float, duration: Long, span: Long = 180_000L): Long =
    if (duration <= 0 || width <= 0) from else (from + (dx / width * minOf(span, duration)).toLong()).coerceIn(0, duration)

private enum class Panel { AUDIO, SUBS, SUB_TIMING, ASPECT, SLEEP, CHANNELS, GAME }

/** Full screen by touch: a tap shows the buttons, a swipe up or down changes the light (left half) or the sound (right half), a swipe across skips. */
@Composable
internal fun PhonePlayer(m: PhoneModels, screen: Screen.Player, onBack: () -> Unit, canPip: Boolean, onPip: () -> Unit, onSound: () -> Unit) {
    val app = m.app; val live = m.live; val vod = m.vod; val pm = app.player
    val player by rememberUpdatedState(pm.player) // another one when the engine changes
    val c = LocalTheme.current.colors
    val s by app.settings.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull() }
    val playingUrl by pm.playingUrl.collectAsState()
    val buffering by pm.buffering.collectAsState()
    val shifting = pm.shifting.collectAsState().value && screen.live
    val strip by live.strip.collectAsState()
    val ch = live.focused.collectAsState().value.takeIf { screen.live }
    val locked by live.lockedChannel.collectAsState()
    val now by live.now.collectAsState()
    val favs by live.favouriteIds.collectAsState()
    val sleepAt by live.sleepAt.collectAsState()
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) } // each touch starts the buttons' few seconds again
    var panel by remember { mutableStateOf<Panel?>(null) }
    var failed by remember(playingUrl, ch?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(playingUrl, ch?.id) { pm.errors.collect { e -> failed = e?.let { playErrorText(context, it) } } }
    // Twice a second, and at once when something is pressed.
    var at by remember { mutableLongStateOf(0) }
    var length by remember { mutableLongStateOf(0) }
    var running by remember { mutableStateOf(true) }
    var behind by remember { mutableStateOf<Long?>(null) }
    fun read() { at = player.currentPosition; length = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0; running = player.playWhenReady && player.playbackState != Player.STATE_ENDED; behind = pm.shiftState()?.first }
    LaunchedEffect(Unit) { while (true) { read(); delay(500) } }
    LaunchedEffect(controls, touch, panel, running) { if (controls && panel == null && running) { delay(4_500); controls = false } }
    fun poke() { touch++ }
    fun toggle() {
        when {
            shifting -> pm.shiftPause(player.playWhenReady)
            player.playbackState == Player.STATE_ENDED -> { player.seekTo(0); player.playWhenReady = true }
            screen.live && !shifting -> player.playWhenReady = !player.playWhenReady
            else -> player.playWhenReady = !player.playWhenReady
        }
        read(); poke()
    }
    fun skip(dir: Int) {
        if (screen.live) { if (shifting) pm.shiftBy(dir * pm.skipMs(dir, 10_000)) }
        else player.seekTo((player.currentPosition + dir * pm.skipMs(dir, 10_000)).coerceIn(0, length.takeIf { it > 0 } ?: Long.MAX_VALUE))
        read(); poke()
    }

    // The light goes back to the phone's own when the player closes.
    DisposableEffect(Unit) { onDispose { activity?.window?.run { attributes = attributes.apply { screenBrightness = -1f } } } }
    val audio = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    var hint by remember { mutableStateOf<Triple<Int, String, Float?>?>(null) }
    var hintGone by remember { mutableIntStateOf(0) }
    LaunchedEffect(hintGone) { if (hintGone > 0) { delay(700); hint = null } }

    val mode = when (s.videoAspect) { VideoAspect.AUTO -> AspectRatioFrameLayout.RESIZE_MODE_FIT; VideoAspect.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; else -> AspectRatioFrameLayout.RESIZE_MODE_FILL }
    val box = when (s.videoAspect) { VideoAspect.WIDE -> 16f / 9; VideoAspect.STANDARD -> 4f / 3; else -> null }
    val canSeek by rememberUpdatedState(!screen.live && length > 0)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Video(pm, if (box == null) Modifier.fillMaxSize() else Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(box, matchHeightConstraintsFirst = true), mode)
        Box(Modifier.fillMaxSize().semantics { contentDescription = "player" }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { o -> if (o.x < size.width / 3) skip(-1) else if (o.x > size.width * 2 / 3) skip(1) else toggle() }) { controls = !controls; poke() } }
            .pointerInput(Unit) {
                var kind = 0; var start = 0f; var moved = 0f; var from = 0L; var to = 0L // 1 = across, 2 = light, 3 = sound, -1 = not ours
                detectDragGestures(onDragStart = { o ->
                    moved = 0f; from = player.currentPosition; to = from
                    // From the very top or bottom it is the phone's own swipe (its bars).
                    kind = if (o.y < 28.dp.toPx() || o.y > size.height - 28.dp.toPx()) -1 else 0
                    start = if (o.x < size.width / 2) 2f else 3f
                }, onDragEnd = { if (kind == 1) { player.seekTo(to); read() }; hintGone++ }, onDragCancel = { hintGone++ }) { change, d ->
                    if (kind == 0) {
                        kind = if (kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) (if (canSeek) 1 else -1) else start.toInt()
                        moved = if (kind == 2) activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(.5f)
                            else if (kind == 3) audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) else 0f
                    }
                    change.consume()
                    when (kind) {
                        1 -> { moved += d.x; to = swipeTo(from, moved, size.width.toFloat(), player.duration); hint = Triple(if (to < from) R.drawable.ic_ph_prev else R.drawable.ic_ph_next, timeLabel(to) + "  (" + (if (to < from) "−" else "+") + timeLabel(kotlin.math.abs(to - from)) + ")", null) }
                        2 -> { moved = (moved - d.y / size.height * 1.3f).coerceIn(.01f, 1f); activity?.window?.run { attributes = attributes.apply { screenBrightness = moved } }; hint = Triple(R.drawable.ic_ph_bright, "${(moved * 100).toInt()}%", moved) }
                        3 -> { moved = (moved - d.y / size.height * 1.3f).coerceIn(0f, 1f)
                            val v = Math.round(moved * audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC))
                            runCatching { audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0) }; hint = Triple(R.drawable.ic_ph_volume, "${(moved * 100).toInt()}%", moved) }
                    }
                }
            })
        val name = ch?.displayName(strip) ?: screen.title
        if (screen.live && locked != null) Text(stringResource(R.string.live_parental_locked, name), fontSize = 18.sp, color = Color.White, modifier = Modifier.align(Alignment.Center))
        else failed?.let { Text(stringResource(R.string.live_err_cant_play, name, it), fontSize = 16.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(top = 130.dp, start = 40.dp, end = 40.dp)) }
        if (buffering && failed == null && !controls) Spinner(Modifier.align(Alignment.Center), 44.dp)
        hint?.let { (icon, text, bar) ->
            Column(Modifier.align(Alignment.Center).clip(CARD).background(Color(0xD9101A1D)).padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Glyph(icon, size = 34.dp, tint = c.accent)
                Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 6.dp))
                if (bar != null) Progress(bar, Modifier.padding(top = 10.dp).width(150.dp))
            }
        }
        if (controls && hint == null) Controls(
            title = name, live = live, ch = ch, now = now, isLive = screen.live, at = at, length = length, running = running, behind = behind.takeIf { shifting }, buffering = buffering && failed == null,
            fav = ch?.id in favs, onBack = onBack, onToggle = ::toggle, onStep = { d -> if (screen.live) { live.zapBy(d); poke() } else skip(d) }, onSeek = { player.seekTo(it); read(); poke() },
            onLive = { pm.shiftToLive(); read(); poke() }, onPip = onPip.takeIf { canPip }, onPanel = { panel = it }, onScreenOff = { controls = false; pm.screenOff.value = true }, onSound = onSound, onTouch = ::poke, sleeping = sleepAt != null, skipSecs = { pm.skipMs(it, 10_000) / 1000 },
        )

        // Skip intro, and the next episode in the last ten seconds: as on the TV, with the same switches in Settings.
        val skips = vod.skipParts.collectAsState().value
        val part = skips?.takeIf { !screen.live && it.first == playingUrl }?.second?.let { partAt(it, at) }
        val done = remember(playingUrl) { mutableStateListOf<SkipKind>() }
        LaunchedEffect(part?.kind) { if (part != null && s.skipIntro == SkipMode.AUTO && part.kind != SkipKind.CREDITS && part.kind !in done) { done += part.kind; player.seekTo(part.end) } }
        val after = remember(playingUrl, screen.live, length) { if (screen.live) null else playingUrl?.let(vod::nextAfter) }
        val alone by vod.alone.collectAsState()
        val auto = vod.autoplayNext.collectAsState().value && !(alone >= 0 && vod.asksNext())
        val shade = if (after == null || !s.upNextPopup) null else nextShade(at, length)
        val corner = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(end = 24.dp, bottom = if (controls) 118.dp else 28.dp)
        val url = playingUrl
        if (after != null && shade != null && url != null) {
            fun playNext() { vod.playNext(url, pressed = true)?.let { (item, ep) -> app.retitlePlayer(context.getString(R.string.vod_episode_title, item.name, ep.season, ep.number)) } }
            UpNextCard(NextUp(url, auto, after, onPlay = ::playNext, onStay = { vod.stayOn(url) }), { shade }, corner, ::playNext)
        } else if (part != null && s.skipIntro == SkipMode.BUTTON) Text(stringResource(when (part.kind) { SkipKind.INTRO -> R.string.vod_skip_intro; SkipKind.RECAP -> R.string.skip_recap; SkipKind.CREDITS -> R.string.skip_credits }),
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.Black, modifier = corner.clip(RoundedCornerShape(12.dp)).background(Color.White).clickable { player.seekTo(part.end); read() }.padding(horizontal = 20.dp, vertical = 12.dp))
        ScreenOff(pm, stringResource(R.string.off_hint_phone)) // over everything else
    }

    when (panel) {
        Panel.AUDIO -> pm.trackChoices(C.TRACK_TYPE_AUDIO).let { l -> PickSheet(stringResource(R.string.live_menu_audio_title), l.map { it.label }, l.indexOfFirst { it.selected }, { panel = null }) { l[it].pick(); panel = null } }
        Panel.SUBS -> pm.trackChoices(C.TRACK_TYPE_TEXT).let { l ->
            PickSheet(stringResource(R.string.live_menu_subtitle_title), listOf(stringResource(R.string.set_b_off)) + l.map { it.label } + if (l.isEmpty()) emptyList() else listOf(stringResource(R.string.sub_timing, org.imdtv.iptvtv.ui.timingLabel(pm.subtitleDelayMs))),
                l.indexOfFirst { it.selected } + 1, { panel = null }) { i ->
                if (i > l.size) { panel = Panel.SUB_TIMING; return@PickSheet }
                if (i == 0) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() else l[i - 1].pick()
                panel = null
            }
        }
        Panel.SUB_TIMING -> org.imdtv.iptvtv.ui.subtitleTiming(pm).let { (title, rows) -> Sheet(title, { panel = null }) { rows.forEach { (text, act) -> SheetRow(text, onClick = act) } } }
        Panel.ASPECT -> PickSheet(stringResource(R.string.phone_picture), VideoAspect.entries.map { stringResource(it.labelRes) }, s.videoAspect.ordinal, { panel = null }) { live.setVideoAspect(VideoAspect.entries[it]); panel = null }
        Panel.SLEEP -> listOf(null, 15, 30, 45, 60, 90, 120).let { l -> PickSheet(stringResource(R.string.live_sleep_title), l.map { if (it == null) stringResource(R.string.set_b_off) else stringResource(R.string.live_sleep_minutes, it) }, if (sleepAt == null) 0 else -1, { panel = null }) { live.setSleep(l[it]); panel = null } }
        Panel.GAME -> {
            val game = remember { live.thisGame.value }
            val on by produceState<List<org.imdtv.iptvtv.ui.sports.OnTv>?>(null, ch?.id) { value = ch?.let { live.sameGame(it) }.orEmpty() }
            Sheet(game?.let { g -> if (g.home.name == g.away.name) g.home.name else "${g.home.short} v ${g.away.short}" } ?: stringResource(R.string.game_title), { panel = null }) {
                val l = on
                if (l == null) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
                else if (l.isEmpty()) Text(stringResource(R.string.game_none), fontSize = 15.sp, color = c.muted, modifier = Modifier.padding(20.dp))
                else androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false)) { items(l.size) { i -> l[i].let { t -> SheetRow(t.ch.displayName(strip), note = t.p.title) { panel = null; live.switchTo(t.ch) } } } }
            }
        }
        Panel.CHANNELS -> Sheet(live.entry.collectAsState().value?.let { title(it) } ?: stringResource(R.string.live_tv_guide), { panel = null }) {
            val list by live.channels.collectAsState()
            val progs by live.programmes.collectAsState()
            LazyColumn(Modifier.weight(1f, fill = false), rememberLazyListState((list.indexOfFirst { it.id == ch?.id } - 1).coerceAtLeast(0)), contentPadding = PaddingValues(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(list, key = { it.id }) { x -> ChannelLine(x, org.imdtv.iptvtv.ui.home.onNow(progs, x, now), now, x.id == ch?.id, x.id in favs, live, onStar = { live.toggleFavourite(x) }, onLong = { }) { live.switchTo(x); panel = null } }
            }
        }
        null -> Unit
    }
}

@Composable
private fun BoxScope.Controls(title: String, live: LiveViewModel, ch: ChannelEntity?, now: Long, isLive: Boolean, at: Long, length: Long, running: Boolean, behind: Long?, buffering: Boolean, fav: Boolean,
                              onBack: () -> Unit, onToggle: () -> Unit, onStep: (Int) -> Unit, onSeek: (Long) -> Unit, onLive: () -> Unit, onPip: (() -> Unit)?, onPanel: (Panel) -> Unit, onScreenOff: () -> Unit, onSound: () -> Unit, onTouch: () -> Unit, sleeping: Boolean, skipSecs: (Int) -> Long) {
    val c = LocalTheme.current.colors
    val logos by live.logoSource.collectAsState()
    val on by produceState<List<GuideProgramme>>(emptyList(), ch?.id, now) { value = ch?.let { live.programmesNow(listOf(it))[it.id] }.orEmpty() }
    val edge = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).then(edge).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(R.drawable.ic_ph_back, stringResource(R.string.phone_back), onClick = onBack)
        if (ch != null) ChannelLogo(ch, logos, Modifier.padding(start = 4.dp).size(58.dp, 34.dp), 10.sp)
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        if (ch != null) IconTap(if (fav) R.drawable.ic_ph_star else R.drawable.ic_ph_star_off, stringResource(if (fav) R.string.live_menu_fav_remove else R.string.live_menu_fav_add), tint = if (fav) Color(0xFFFFD54F) else Color.White) { live.toggleFavourite(ch) }
        if (onPip != null) IconTap(R.drawable.ic_ph_float, stringResource(R.string.phone_small_window), onClick = onPip)
    }
    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun Step(dir: Int) {
            val name = stringResource(if (isLive) (if (dir < 0) R.string.phone_prev_channel else R.string.phone_next_channel) else if (dir < 0) R.string.phone_skip_back else R.string.phone_skip_on)
            if (isLive) IconTap(if (dir < 0) R.drawable.ic_ph_prev else R.drawable.ic_ph_next, name, size = 32.dp, target = 58.dp, fill = Color(0x80000000)) { onStep(dir) }
            else Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0x80000000)).clickable { onStep(dir) }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Text((if (dir < 0) "−" else "+") + skipSecs(dir), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Step(-1)
        Box(contentAlignment = Alignment.Center) {
            // Still pressable while it loads: the ring stands in for the sign.
            IconTap(if (running) R.drawable.ic_ph_pause else R.drawable.ic_ph_play, stringResource(if (running) R.string.phone_pause else R.string.vod_btn_play), size = 42.dp, target = 76.dp, fill = Color(0x99000000), tint = if (buffering) Color.Transparent else Color.White, onClick = onToggle)
            if (buffering) Spinner(size = 36.dp)
        }
        Step(1)
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))).then(edge).padding(start = 20.dp, end = 20.dp, bottom = 10.dp, top = 22.dp)) {
        if (isLive) {
            val p = on.firstOrNull { it.start <= now && now < it.stop }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p?.title ?: stringResource(R.string.live_no_guide_info), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val next = p?.let { q -> on.firstOrNull { it.start >= q.stop } }
                    if (next != null) Text(stringResource(R.string.live_overlay_next, clockTime(next.start), next.title), fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val late = behind != null && behind >= SHIFT_LIVE
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x40FFFFFF)).clickable(enabled = late, onClick = onLive).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (late) Color(0xFF9E9E9E) else Color(0xFFFF3B3B)))
                    Text(stringResource(R.string.live_tab_live) + if (late) "  " + shiftLabel(behind!!) else "", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 7.dp))
                }
            }
            if (p != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(clockTime(p.start), fontSize = 12.sp, color = Color.White); Progress(progressOf(p, now), Modifier.weight(1f).padding(horizontal = 10.dp)); Text(clockTime(p.stop), fontSize = 12.sp, color = Color.White)
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            var drag by remember { mutableStateOf<Float?>(null) }
            val part = drag ?: if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f
            Text(timeLabel(drag?.let { (it * length).toLong() } ?: at), fontSize = 13.sp, color = Color.White)
            SeekBar(part, Modifier.weight(1f).padding(horizontal = 10.dp), enabled = length > 0, onDrag = { drag = it }) { onSeek((it * length).toLong()); drag = null }
            Text(timeLabel(length), fontSize = 13.sp, color = Color.White)
        }
        // The buttons don't go while a finger is moving through them.
        val chips = rememberScrollState()
        LaunchedEffect(chips.isScrollInProgress) { while (chips.isScrollInProgress) { onTouch(); delay(1_000) }; onTouch() }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(chips), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ch != null) Chip(stringResource(R.string.vod_search_channels)) { onPanel(Panel.CHANNELS) }
            if (ch != null && live.thisGame.collectAsState().value != null) Chip(stringResource(R.string.game_title)) { onPanel(Panel.GAME) }
            Chip(stringResource(R.string.live_menu_audio_title)) { onPanel(Panel.AUDIO) }
            Chip(stringResource(R.string.live_menu_subtitle_title)) { onPanel(Panel.SUBS) }
            Chip(stringResource(R.string.phone_picture)) { onPanel(Panel.ASPECT) }
            Chip(stringResource(R.string.live_sleep_title), selected = sleeping) { onPanel(Panel.SLEEP) }
            Chip(stringResource(R.string.off_title), onClick = onScreenOff)
            Chip(stringResource(R.string.sound_only), onClick = onSound)
            if (ch != null) Chip(stringResource(R.string.multi_add)) { live.multiWatch.tryEmit(ch) }
        }
    }
}

/** A bar to drag or tap; [onDone] gets where the finger let go (0..1). */
@Composable
private fun SeekBar(value: Float, modifier: Modifier, enabled: Boolean, onDrag: (Float) -> Unit, onDone: (Float) -> Unit) {
    val c = LocalTheme.current.colors
    val drag by rememberUpdatedState(onDrag); val finish by rememberUpdatedState(onDone)
    BoxWithConstraints(modifier.height(40.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) }.then(if (!enabled) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { finish((it.x / size.width).coerceIn(0f, 1f)) } }.pointerInput(Unit) {
        var last = 0f
        detectHorizontalDragGestures(onDragStart = { last = (it.x / size.width).coerceIn(0f, 1f); drag(last) }, onDragEnd = { finish(last) }, onDragCancel = { finish(last) }) { ch, _ -> ch.consume(); last = (ch.position.x / size.width).coerceIn(0f, 1f); drag(last) }
    }), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0x59FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(value).background(c.accent)) }
        Box(Modifier.offset(x = (maxWidth - 18.dp) * value).size(18.dp).clip(CircleShape).background(Color.White))
    }
}
