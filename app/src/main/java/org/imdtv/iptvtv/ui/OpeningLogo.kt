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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.IntSize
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

/** Where everything is [ms] into the animation: how far the badge, its glow and the name have come in (0..1). */
internal data class OpeningFrame(val badge: Float, val glow: Float, val name: Float)

internal const val OPENING_MS = 2_000
private val out = CubicBezierEasing(.2f, .75f, .2f, 1f)

internal fun openingFrame(ms: Float): OpeningFrame {
    fun part(start: Int, length: Int, e: Easing) = e.transform(((ms - start) / length).coerceIn(0f, 1f))
    // The glow flares as the badge lands, then settles to nothing, so the last frame is the still logo.
    val flare = part(250, 1_500, LinearEasing)
    return OpeningFrame(badge = part(0, 800, out), glow = 4 * flare * (1 - flare), name = part(800, 850, out))
}

/** The wordmark's shapes in drawing order: Ghost Cable, TV. */
internal fun logoParts(res: android.content.res.Resources): List<Pair<Path, Brush>> =
    ImageVector.vectorResource(null, res, R.drawable.logo_name).root.filterIsInstance<VectorPath>()
        .map { p -> p.pathData.toPath().apply { fillType = p.pathFillType } to p.fill!! }

@Composable
private fun OpeningLogo(opening: Opening) {
    val res = LocalContext.current.resources
    val parts = remember { runCatching { logoParts(res) }.onFailure { android.util.Log.w("Opening", "no logo", it) }.getOrNull()?.takeIf { it.size == 2 } }
    val badge = remember { runCatching { ImageBitmap.imageResource(res, R.drawable.badge) }.getOrNull() }
    val ms = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        // Never keep anyone out of the app over a picture.
        if (parts != null && badge != null) ms.animateTo(OPENING_MS.toFloat(), tween(OPENING_MS, easing = LinearEasing))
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
        drawRect(Brush.radialGradient(0f to Color(0xFF0F4A50), .55f to Color(0xFF081C20), 1f to Color(0xFF030809), radius = size.width * .6f))
        if (parts != null && badge != null) drawOpening(badge, parts, openingFrame(ms.value))
    }
}

// The wordmark's own units: art/logo_name.svg's viewBox. The badge fills the square at its left.
internal const val LOGO_W = 1387f
internal const val LOGO_H = 200f

/** One wordmark unit in pixels: the logo is 46% of the screen's width. */
internal fun openingUnit(size: Size) = size.width * .46f / LOGO_W

/** The badge fades up with a flare of ghost light, then the name comes out from behind it. */
internal fun DrawScope.drawOpening(badge: ImageBitmap, parts: List<Pair<Path, Brush>>, f: OpeningFrame) {
    val u = openingUnit(size)
    val centre = Offset(LOGO_H / 2, LOGO_H / 2)
    withTransform({ translate((size.width - LOGO_W * u) / 2, (size.height - LOGO_H * u) / 2); scale(u, u, Offset.Zero) }) {
        if (f.name > 0f) clipRect(left = centre.x, top = -LOGO_H, right = LOGO_W + LOGO_H, bottom = LOGO_H * 2) {
            withTransform({ translate((f.name - 1) * 260f, 0f) }) { parts.forEach { (p, b) -> drawPath(p, b, alpha = f.name) } }
        }
        if (f.glow > 0f) drawCircle(Brush.radialGradient(listOf(Color(0xFF5FF0EA), Color.Transparent), centre, LOGO_H * 1.3f), LOGO_H * 1.3f, centre, alpha = f.glow * .5f)
        val s = .7f + .3f * f.badge
        if (f.badge > 0f) withTransform({ scale(s, s, centre) }) {
            drawImage(badge, dstSize = IntSize(LOGO_H.toInt(), LOGO_H.toInt()), alpha = f.badge, filterQuality = FilterQuality.Medium)
        }
    }
}
