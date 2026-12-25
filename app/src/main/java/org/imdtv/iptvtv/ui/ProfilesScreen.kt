package org.imdtv.iptvtv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeBackground

/** A profile's ghost, by ProfileEntity.colour: added to at the end only. */
val PROFILE_COLOURS = listOf(Color(0xFF35E0D8), Color(0xFFFF8A65), Color(0xFFB388FF), Color(0xFFFFD54F), Color(0xFF81C784), Color(0xFFF06292), Color(0xFF64B5F6), Color(0xFFE0E0E0))
fun profileColour(i: Int) = PROFILE_COLOURS[Math.floorMod(i, PROFILE_COLOURS.size)]

/** The app's ghost, in a profile's colour. */
@Composable
fun ProfileGhost(colour: Int, modifier: Modifier) = Canvas(modifier) {
    val c = profileColour(colour)
    drawRect(Brush.verticalGradient(listOf(c.copy(alpha = .38f), c.copy(alpha = .12f))))
    val w = size.width; val h = size.height
    val l = w * .24f; val r = w * .76f; val top = h * .18f; val foot = h * .82f; val wave = (r - l) / 3
    val body = Path().apply {
        moveTo(l, foot); lineTo(l, top + (r - l) / 2)
        arcTo(androidx.compose.ui.geometry.Rect(l, top, r, top + (r - l)), 180f, 180f, false)
        lineTo(r, foot)
        for (i in 0 until 3) { val x = r - wave * i; quadraticTo(x - wave / 2, foot - h * .13f, x - wave, foot) }
        close()
    }
    drawPath(body, c)
    val eye = Size(w * .075f, h * .11f)
    for (x in listOf(.40f, .60f)) drawOval(Color(0xFF10181B), Offset(w * x - eye.width / 2, h * .40f), eye)
}

/** Who's watching?, before anything else shows. */
@Composable
fun ProfilesScreen(app: AppViewModel) {
    val list by app.profiles.collectAsState()
    val busy by app.switching.collectAsState()
    if (list.isNotEmpty()) ProfilePicker(list, busy, app::chooseProfile)
}

@Composable
internal fun ProfilePicker(list: List<ProfileEntity>, busy: Boolean, onPick: (ProfileEntity) -> Unit) {
    val c = LocalTheme.current.colors
    val first = remember { FocusRequester() }
    var locked by remember { mutableStateOf<ProfileEntity?>(null) }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().themeBackground(c.vodBg).padding(horizontal = 48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        AppLogo(Modifier.height(40.dp))
        Text(stringResource(R.string.prof_who), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(top = 26.dp, bottom = 26.dp))
        // Up to 4 in a row, so 8 fit without scrolling.
        list.chunked(if (list.size <= 5) 5 else 4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                row.forEach { p ->
                    FocusBox({ if (!busy) { if (p.pin == null) onPick(p) else locked = p } }, if (p.active) Modifier.focusRequester(first) else Modifier) { f ->
                        val size = if (list.size <= 5) 128.dp else 96.dp
                        Column(Modifier.width(size + 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            ProfileGhost(p.colour, Modifier.size(size).clip(RoundedCornerShape(18.dp))
                                .border(if (f) 3.dp else 1.dp, if (f) Color.White else Color(0x33FFFFFF), RoundedCornerShape(18.dp)))
                            Text((if (p.pin != null) "🔒 " else "") + p.name, fontSize = 16.sp, fontWeight = if (f) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (f) Color.White else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
        Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) { if (busy) Spinner(size = 26.dp) }
    }
    locked?.let { p -> PinPad(p.name, stringResource(R.string.prof_pin_enter), { Pin.matches(it, p.pin) }, onDismiss = { locked = null }) { locked = null; onPick(p) } }
}

/** Four digits, with the remote's arrows or its number buttons, in the middle of the screen. [check] false: wrong, start again. */
@Composable
internal fun PinPad(title: String, hint: String, check: (String) -> Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val c = LocalTheme.current.colors
    var typed by remember(hint) { mutableStateOf("") }
    var wrong by remember(hint) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    fun type(d: Int) {
        if (typed.length >= 4) return // being checked
        wrong = false; typed += d
        if (typed.length == 4) scope.launch {
            val pin = typed
            if (withContext(Dispatchers.Default) { check(pin) }) onDone(pin) else { wrong = true; typed = "" }
        }
    }
    val shape = RoundedCornerShape(18.dp)
    // The press that opened this can still be down.
    var armed by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } } // in here: the window is made a moment later
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .onPreviewKeyEvent { e ->
                val down = e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0
                if (down) armed = true
                val code = e.nativeKeyEvent.keyCode
                val d = when (code) {
                    in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> code - android.view.KeyEvent.KEYCODE_0
                    in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> code - android.view.KeyEvent.KEYCODE_NUMPAD_0
                    else -> return@onPreviewKeyEvent !armed && code != android.view.KeyEvent.KEYCODE_BACK
                }
                if (down) type(d)
                true
            }, contentAlignment = Alignment.Center) {
            Column(Modifier.clip(shape).background(Color(0xFA101A1D)).border(1.5.dp, c.accent, shape).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 32.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (wrong) stringResource(R.string.live_parental_wrong_pin) else hint, fontSize = 14.sp, color = if (wrong) Color(0xFFFF8A80) else c.muted, textAlign = TextAlign.Center,
                    modifier = Modifier.width(280.dp).padding(top = 4.dp))
                Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(4) { i -> Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < typed.length) c.accent else Color(0x33FFFFFF))) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9), listOf(null, 0, -1)).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { d ->
                                if (d == null) Box(Modifier.size(72.dp, 44.dp))
                                else FocusBox({ if (d >= 0) type(d) else if (typed.length < 4) typed = typed.dropLast(1) }, if (d == 5) Modifier.focusRequester(first) else Modifier) { f ->
                                    Box(Modifier.size(72.dp, 44.dp).clip(RoundedCornerShape(10.dp)).background(if (f) Color.White else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                                        Text(if (d >= 0) "$d" else "⌫", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (f) Color.Black else Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
