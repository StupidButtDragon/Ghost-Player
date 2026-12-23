package org.imdtv.iptvtv.ui

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** How the app is laid out: for a TV and its remote, or for a phone or tablet held in the hand. */
enum class DeviceMode { TV, PHONE }

/** What this device was set to. On the device itself, not with the other settings: a backup or a sync from a TV must not turn a phone into one. */
object DeviceChoice {
    private const val PREFS = "device_mode"
    private const val KEY = "mode"

    /** Null: not chosen yet. */
    fun get(ctx: Context): DeviceMode? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)?.let { v -> DeviceMode.entries.find { it.name == v } }
    fun set(ctx: Context, m: DeviceMode) { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, m.name).apply() }

    /** Asked on a new install, and once on a phone or tablet that had the app before; a TV already in use just stays one. */
    fun asks(tv: Boolean, newInstall: Boolean): Boolean = newInstall || !tv
}

/** "How will you use the app?": TV or Phone / tablet, by touch or with the remote. [likely] starts highlighted. */
@Composable
fun DeviceChoiceScreen(likely: DeviceMode, onPick: (DeviceMode) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
    val c = LocalTheme.current.colors
    @Composable fun Card(m: DeviceMode, @DrawableRes icon: Int, @StringRes title: Int, @StringRes text: Int, modifier: Modifier) = FocusBox({ onPick(m) },
        if (m == likely) modifier.focusRequester(first) else modifier) { f ->
        val shape = RoundedCornerShape(20.dp)
        Row(Modifier.fillMaxWidth().clip(shape).background(if (f) Color.White else c.vodCard).border(2.dp, if (m == likely) c.accent else Color(0x33FFFFFF), shape).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Image(painterResource(icon), null, colorFilter = ColorFilter.tint(if (f) Color.Black else c.accent), modifier = Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (f) Color.Black else Color.White)
                Text(stringResource(text), fontSize = 14.sp, lineHeight = 19.sp, color = if (f) Color(0xFF333333) else c.muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    val cards = @Composable { m: Modifier ->
        Card(DeviceMode.TV, R.drawable.ic_tab_live, R.string.device_tv, R.string.device_tv_expl, m)
        Card(DeviceMode.PHONE, R.drawable.ic_ph_phone, R.string.device_phone, R.string.device_phone_expl, m)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.vodCard, c.vodBg))).windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
        val wide = maxWidth > 640.dp
        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 860.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PhoneArt(if (wide) 130 else 190)
            AppLogo(Modifier.padding(top = 12.dp).height(40.dp))
            Text(stringResource(R.string.device_title), fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
            Text(stringResource(R.string.device_expl), fontSize = 14.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp))
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { cards(Modifier.weight(1f)) }
            else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { cards(Modifier) }
        }
    }
}

@Composable private fun PhoneArt(height: Int) = Box { GhostScene(Modifier.height(height.dp)) }
