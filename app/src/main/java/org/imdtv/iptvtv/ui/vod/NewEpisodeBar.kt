package org.imdtv.iptvtv.ui.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.series.NewEpisode
import org.imdtv.iptvtv.data.series.NewEpisodes
import org.imdtv.iptvtv.data.series.text
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** New Episode Alerts: a line at the top for a few seconds, one series after another. Takes no focus; [onOpen] (touch) opens the series. */
@Composable
fun NewEpisodeBar(from: NewEpisodes, modifier: Modifier = Modifier, onOpen: ((NewEpisode) -> Unit)? = null) {
    val list by from.fresh.collectAsState()
    val e = list.firstOrNull() ?: return
    LaunchedEffect(e) { kotlinx.coroutines.delay(7_000); from.shown(e) }
    Row(modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE61A1C24)).then(if (onOpen != null) Modifier.clickable { from.shown(e); onOpen(e) } else Modifier)
        .padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(e.text(LocalContext.current), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = LocalTheme.current.colors.accent, maxLines = 1)
        Text(e.name, fontSize = 15.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 340.dp).weight(1f, fill = false))
    }
}
