package org.imdtv.iptvtv.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.player.PlayerManager

/** Buttons that do their own job with the picture off; any other one brings it back (and does nothing else). */
private val SOUND_KEYS = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE,
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)

/** The picture is off: the press that brings it back is swallowed whole, its repeats and release too. */
class WakePress {
    private var key = 0
    private var touch = false

    fun key(event: KeyEvent, player: PlayerManager): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount == 0 && player.screenOff.value && event.keyCode !in SOUND_KEYS) { player.screenOff.value = false; key = event.keyCode; return true }
        if (key == 0 || event.keyCode != key) return false
        if (!down) key = 0 else if (event.repeatCount == 0) { key = 0; return false } // its release never came
        return true
    }

    fun touch(event: android.view.MotionEvent, player: PlayerManager): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) { touch = player.screenOff.value; if (touch) player.screenOff.value = false }
        return touch
    }
}

/** Screen Off: black over the whole player while the sound plays on; says how to get back for a moment. A stream that fails brings the picture back, with its message. */
@Composable
internal fun ScreenOff(player: PlayerManager, hint: String = stringResource(R.string.off_hint)) {
    DisposableEffect(player) { onDispose { player.screenOff.value = false } }
    if (!player.screenOff.collectAsState().value) return
    var said by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(4_000); said = true }
    LaunchedEffect(player) { player.errors.collect { if (it != null) player.screenOff.value = false } }
    // A phone's own light goes down with it.
    val context = LocalContext.current
    val window = remember(context) { generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window }
    // The menu it was picked in may have brought Android's clock bar back: nothing stays lit.
    LaunchedEffect(window) { window?.let { androidx.core.view.WindowInsetsControllerCompat(it, it.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) } }
    val activity = window.takeIf { AppViewModel.phone }
    DisposableEffect(activity) {
        val before = activity?.attributes?.screenBrightness ?: -1f
        fun light(v: Float) { activity?.run { attributes = attributes.apply { screenBrightness = v } } }
        light(.05f)
        onDispose { light(before) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!said) Text(hint, fontSize = 15.sp, color = Color(0xFF8A8A8A), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp))
    }
}
