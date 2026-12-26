@file:OptIn(ExperimentalComposeUiApi::class)
package tv.ghostcable.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** The picture, whole and in the middle, with what the player is doing over it. */
@Composable
fun Screen(app: App) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    val p = app.player
    Canvas(Modifier.fillMaxSize()) {
        p.frame // draws again with each picture
        val w: Float; val h: Float
        if (size.width / size.height > p.aspect) { h = size.height; w = h * p.aspect } else { w = size.width; h = w / p.aspect }
        val to = Rect.makeXYWH((size.width - w) / 2, (size.height - h) / 2, w, h)
        drawIntoCanvas { c -> p.withImage { i -> c.nativeCanvas.drawImageRect(i, Rect.makeWH(i.width.toFloat(), i.height.toFloat()), to, SamplingMode.LINEAR, null as Paint?, true) } }
    }
    when {
        p.broken != null -> T(p.broken!!, Modifier.padding(24.dp), lines = 3)
        p.state == PlayState.LOADING -> CircularProgressIndicator(Modifier.size(38.dp), strokeWidth = 3.dp)
        p.state == PlayState.FAILED -> Column(horizontalAlignment = Alignment.CenterHorizontally) { T("This isn't playing right now", weight = FontWeight.SemiBold); Spacer(Modifier.height(10.dp)); Btn("Try again", icon = Icons.Filled.Refresh) { p.retry() } }
        p.state == PlayState.ENDED -> Btn("Play again", icon = Icons.Filled.Replay) { p.retry() }
    }
}

/** The player filling the window; its controls hide after 3 seconds without the mouse. */
@Composable
fun Theatre(app: App) {
    val p = app.player; val on = app.playing ?: return
    var stirred by remember { mutableStateOf(0) }; var shown by remember { mutableStateOf(true) }; var overControls by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf("") }
    LaunchedEffect(stirred, overControls, menu, on) { shown = true; delay(3000); if (!overControls && menu.isEmpty()) shown = false }
    val hidden = remember { PointerIcon(java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(), "none")) }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerHoverIcon(if (shown) PointerIcon.Default else hidden)
        .onPointerEvent(PointerEventType.Move) { stirred++ }.onPointerEvent(PointerEventType.Scroll) { e -> app.volume(p.volume - (e.changes.first().scrollDelta.y * 5).toInt()); stirred++ }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { app.fullscreen = !app.fullscreen }, onTap = { stirred++ }) }) {
        Screen(app)
        AnimatedVisibility(shown || p.state == PlayState.FAILED, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).padding(14.dp, 12.dp, 14.dp, 30.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.AutoMirrored.Filled.ArrowBack, "Back") { app.leaveTheatre() }; Spacer(Modifier.width(8.dp)); T(on.title, Modifier.weight(1f), 18.sp, weight = FontWeight.SemiBold); T(p.picture, size = 12.sp, color = C.muted)
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onPointerEvent(PointerEventType.Enter) { overControls = true }.onPointerEvent(PointerEventType.Exit) { overControls = false }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))).padding(22.dp, 40.dp, 22.dp, 14.dp)) {
                    on.channel?.let { c ->
                        val now = LocalNow.current; val g = app.guide?.at(c, now); val next = app.guide?.next(c, now)
                        if (g != null) { T(g.title, size = 20.sp, weight = FontWeight.SemiBold); T("${clock(g.start)} – ${clock(g.stop)}" + (next?.let { "   ·   Next: ${it.title}" } ?: ""), Modifier.padding(top = 2.dp), 13.sp, C.muted) }
                    }
                    if (on.channel == null && app.length > 0) {
                        var drag by remember { mutableStateOf<Float?>(null) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T(span(drag?.let { (it * app.length).toLong() } ?: app.position), size = 13.sp)
                            Slider(drag ?: (app.position.toFloat() / app.length).coerceIn(0f, 1f), { drag = it }, Modifier.weight(1f).padding(horizontal = 12.dp), onValueChangeFinished = { drag?.let { app.seek((it * app.length).toLong()) }; drag = null })
                            T(span(app.length), size = 13.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (on.channel != null) IconBtn(Icons.Filled.SkipPrevious, "Previous channel") { app.zap(-1) } else IconBtn(if (on.past != null) Icons.Filled.FastRewind else Icons.Filled.Replay10, if (on.past != null) "A minute back" else "10 seconds back") { app.seek(app.position - app.jump) }
                        IconBtn(if (p.state == PlayState.PLAYING) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", size = 34.dp) { p.toggle() }
                        if (on.channel != null) IconBtn(Icons.Filled.SkipNext, "Next channel") { app.zap(1) } else IconBtn(if (on.past != null) Icons.Filled.FastForward else Icons.Filled.Forward10, if (on.past != null) "A minute forward" else "10 seconds forward") { app.seek(app.position + app.jump) }
                        on.next?.let { n -> IconBtn(Icons.Filled.SkipNext, "Next episode") { app.keepPlace(); n() } }
                        Spacer(Modifier.width(12.dp)); IconBtn(if (p.muted || p.volume == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, "Mute") { p.mute() }
                        Slider(if (p.muted) 0f else p.volume / 100f, { app.volume((it * 100).toInt()) }, Modifier.width(130.dp)); Spacer(Modifier.weight(1f))
                        on.channel?.let { c ->
                            app.guide?.at(c, LocalNow.current)?.takeIf { c.archiveDays != null }?.let { g -> IconBtn(Icons.Filled.Replay, "Watch from the start") { app.watchPast(c, g) } }
                            val rec = app.isRecording(c); IconBtn(if (rec) Icons.Filled.StopCircle else Icons.Filled.FiberManualRecord, if (rec) "Stop recording" else "Record", tint = if (rec) C.record else C.text) { app.recordNow(c) }
                        }
                        on.channel?.let { c -> val f = app.isFavourite(c); IconBtn(if (f) Icons.Filled.Star else Icons.Filled.StarBorder, "Favourite", tint = if (f) C.accent else C.text) { app.favourite(c) } }
                        Box {
                            IconBtn(Icons.Filled.Subtitles, "Sound and subtitles") { menu = "tracks" }
                            DropdownMenu(menu == "tracks", { menu = "" }, shape = RoundedCornerShape(12.dp)) {
                                @Composable fun line(name: String, chosen: Boolean, f: () -> Unit) = DropdownMenuItem({ T(name, weight = if (chosen) FontWeight.SemiBold else FontWeight.Normal) }, { f(); menu = "" }, trailingIcon = { if (chosen) Icon(Icons.Filled.Check, null, tint = C.accent) })
                                T("Sound", Modifier.padding(14.dp, 6.dp), 12.sp, C.accent); if (p.audio.isEmpty()) T("Nothing to choose", Modifier.padding(14.dp, 6.dp), color = C.muted)
                                for (t in p.audio) line(t.name, t.id == p.audioNow) { p.chooseAudio(t.id) }
                                T("Subtitles", Modifier.padding(14.dp, 6.dp), 12.sp, C.accent); line("Off", p.subtitleNow < 0) { p.chooseSubtitle(-1) }
                                for (t in p.subtitles) line(t.name, t.id == p.subtitleNow) { p.chooseSubtitle(t.id) }
                            }
                        }
                        IconBtn(if (app.fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Full screen") { app.fullscreen = !app.fullscreen }
                    }
                }
            }
        }
    }
}

/** The keys while the big player is up; true = used. */
fun playerKey(app: App, e: KeyEvent): Boolean {
    if (!app.theatre || app.playing == null || e.type != KeyEventType.KeyDown) return false
    val p = app.player; val live = app.playing?.channel != null
    when (e.key) {
        Key.Spacebar, Key.MediaPlayPause -> p.toggle()
        Key.F, Key.F11 -> app.fullscreen = !app.fullscreen
        Key.Escape -> if (app.fullscreen) app.fullscreen = false else app.leaveTheatre()
        Key.Backspace -> app.leaveTheatre()
        Key.M -> p.mute()
        Key.DirectionUp -> app.volume(p.volume + 5); Key.DirectionDown -> app.volume(p.volume - 5)
        Key.DirectionLeft -> if (!live) app.seek(app.position - app.jump); Key.DirectionRight -> if (!live) app.seek(app.position + app.jump)
        Key.R -> app.playing?.channel?.let(app::recordNow)
        Key.PageUp -> if (live) app.zap(-1); Key.PageDown -> if (live) app.zap(1)
        else -> return false
    }
    return true
}
