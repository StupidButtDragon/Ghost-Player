package org.imdtv.iptvtv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.ui.vod.VodViewModel

/** Still Watching?: several episodes started by themselves and nobody touched anything. The next one waits for an answer. */
@Composable
fun StillWatching(app: AppViewModel, vod: VodViewModel) {
    val asking by vod.stillWatching.collectAsState()
    val url = asking ?: return
    val stack by app.stack.collectAsState()
    val playing by app.player.playingUrl.collectAsState()
    // Left, or something else was started: the question is over.
    if ((stack.last() as? Screen.Player)?.live != false || playing != url) { androidx.compose.runtime.LaunchedEffect(url) { vod.stillWatching.value = null }; return }
    val next = vod.nextAfter(url)
    androidx.compose.runtime.LaunchedEffect(url) { app.player.screenOff.value = false } // a question nobody can see
    val context = androidx.compose.ui.platform.LocalContext.current
    val stop = { vod.stillWatching.value = null; app.back(); Unit }
    CompositionLocalProvider(LocalMenuCentred provides true) {
        ContextMenu(stringResource(R.string.still_question), listOf(
            stringResource(R.string.still_yes) + (next?.let { "  ·  S${it.season}E${it.number}" } ?: "") to {
                vod.stillWatching.value = null
                vod.playNext(url, pressed = true)?.let { (item, ep) -> app.retitlePlayer(context.getString(R.string.vod_episode_title, item.name, ep.season, ep.number)) }
                Unit
            },
            stringResource(R.string.still_no) to stop,
        ), onDismiss = stop)
    }
}
