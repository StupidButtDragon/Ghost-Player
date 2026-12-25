package org.imdtv.iptvtv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.player.PlayerManager

/** "+0.5 s", "0 s". */
internal fun timingLabel(ms: Int): String = if (ms == 0) "0 s" else "%+.1f s".format(ms / 1000.0)

/** The steps, each acting at once and staying open, so the next line shows whether it's right: (title, rows). */
@Composable
internal fun subtitleTiming(player: PlayerManager): Pair<String, List<Pair<String, () -> Unit>>> {
    var ms by remember { mutableIntStateOf(player.subtitleDelayMs) }
    fun step(by: Int): () -> Unit = { player.setSubtitleDelay(if (by == 0) 0 else player.subtitleDelayMs + by); ms = player.subtitleDelayMs }
    fun s(t: Int) = "%.1f s".format(t / 1000.0)
    return stringResource(R.string.sub_timing, timingLabel(ms)) to listOf(
        stringResource(R.string.sub_later, s(100)) to step(100), stringResource(R.string.sub_later, s(1000)) to step(1000),
        stringResource(R.string.sub_earlier, s(100)) to step(-100), stringResource(R.string.sub_earlier, s(1000)) to step(-1000),
        stringResource(R.string.sub_reset) to step(0))
}

/** The TV's menu for it. */
@Composable
internal fun SubtitleTimingMenu(player: PlayerManager, onDismiss: () -> Unit) = subtitleTiming(player).let { (title, rows) -> ContextMenu(title, rows, onDismiss) }
