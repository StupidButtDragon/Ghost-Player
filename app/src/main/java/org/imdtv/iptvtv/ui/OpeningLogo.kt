package org.imdtv.iptvtv.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import org.imdtv.iptvtv.R

/** The logo's animation when the app opens from cold. A key or a tap skips it. */
class Opening(play: Boolean) {
    enum class Phase { PLAYING, COVERING, GONE }
    var phase by mutableStateOf(if (play) Phase.PLAYING else Phase.GONE)
    val playing get() = phase == Phase.PLAYING
    fun end() { if (playing) phase = Phase.COVERING }
    /** Not this time: the screens start at once. */
    fun skip() { if (playing) phase = Phase.GONE }
}

/** Only where the app doesn't open straight onto the last channel: a first run, or Last channel on start off (user, 2 Dec). */
internal fun opensWithLogo(start: List<Screen>) = start.lastOrNull() !is Screen.Player

/**
 * As setContent, after the opening logo. [content] isn't built while the logo moves (building it makes a box stutter, and
 * it starts the live preview): it is built under the finished logo, which then fades.
 */
fun ComponentActivity.setContentAfterLogo(opening: Opening, content: @Composable () -> Unit) = setContent {
    Box(Modifier.fillMaxSize()) {
        if (!opening.playing) content()
        if (opening.phase != Opening.Phase.GONE) OpeningLogo(opening)
    }
}

/** Where everything is [ms] into the animation: how far the ghost, its aerial and the name have come in (0..1). */
internal data class OpeningFrame(val ghost: Float, val aerial: Float, val name: Float)

internal const val OPENING_MS = 1_900
private val out = CubicBezierEasing(.2f, .75f, .2f, 1f)

internal fun openingFrame(ms: Float): OpeningFrame {
    fun part(start: Int, length: Int, e: Easing) = e.transform(((ms - start) / length).coerceIn(0f, 1f))
    return OpeningFrame(ghost = part(0, 800, out), aerial = part(600, 450, out), name = part(850, 800, out))
}

/** The wordmark's shapes in drawing order: the ghost, its aerial, Ghost Cable, TV. */
internal fun logoParts(res: android.content.res.Resources): List<Pair<Path, Brush>> =
    ImageVector.vectorResource(null, res, R.drawable.logo).root.filterIsInstance<VectorPath>()
        .map { p -> p.pathData.toPath().apply { fillType = p.pathFillType } to p.fill!! }

@Composable
private fun OpeningLogo(opening: Opening) {
    val res = LocalContext.current.resources
    val parts = remember { runCatching { logoParts(res) }.onFailure { android.util.Log.w("Opening", "no logo", it) }.getOrNull()?.takeIf { it.size == 4 } }
    val ms = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        // Never keep anyone out of the app over a picture.
        if (parts != null) ms.animateTo(OPENING_MS.toFloat(), tween(OPENING_MS, easing = LinearEasing))
        opening.end()
    }
    LaunchedEffect(opening.phase) {
        if (opening.phase != Opening.Phase.COVERING) return@LaunchedEffect
        ms.snapTo(OPENING_MS.toFloat())
        withFrameNanos { }; withFrameNanos { } // the screens' first, slow frames
        fade.animateTo(0f, tween(250))
        opening.phase = Opening.Phase.GONE
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
        drawRect(Brush.linearGradient(0f to Color(0xFF4B3A8C), 1f to Color(0xFF120C26), end = Offset(size.width, size.height)))
        parts?.let { drawOpening(it, openingFrame(ms.value)) }
    }
}

// The wordmark's own units: art/logo.svg's viewBox.
internal const val LOGO_W = 1333f
internal const val LOGO_H = 200f
/** Where the name comes out from: just right of the ghost. */
private const val NAME_LEFT = 140f
/** The foot of the aerial, on the ghost's head. */
private val AERIAL_FOOT = Offset(65f, 54f)

/** One wordmark unit in pixels: the logo is 40% of the screen's width. */
internal fun openingUnit(size: Size) = size.width * .4f / LOGO_W

/** The ghost floats up into view, its aerial pops up, then the name comes out from behind it. */
internal fun DrawScope.drawOpening(parts: List<Pair<Path, Brush>>, f: OpeningFrame) {
    val u = openingUnit(size)
    fun draw(i: Int, alpha: Float) = drawPath(parts[i].first, parts[i].second, alpha = alpha)
    withTransform({ translate((size.width - LOGO_W * u) / 2, (size.height - LOGO_H * u) / 2); scale(u, u, Offset.Zero) }) {
        withTransform({ translate(0f, (1 - f.ghost) * 160f) }) { draw(0, f.ghost) }
        if (f.aerial > 0f) withTransform({ scale(f.aerial, f.aerial, AERIAL_FOOT) }) { draw(1, f.aerial) }
        if (f.name > 0f) clipRect(left = NAME_LEFT, top = -LOGO_H, right = LOGO_W + LOGO_H, bottom = LOGO_H * 2) {
            withTransform({ translate((f.name - 1) * 300f, 0f) }) { draw(2, f.name); draw(3, f.name) }
        }
    }
}
