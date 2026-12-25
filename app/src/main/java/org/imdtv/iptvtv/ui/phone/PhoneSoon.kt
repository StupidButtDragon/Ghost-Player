package org.imdtv.iptvtv.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.catalogue.displayName
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.repo.GuideProgramme
import org.imdtv.iptvtv.data.search.isSoon
import org.imdtv.iptvtv.ui.ChannelLogo
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.clockTime
import org.imdtv.iptvtv.ui.soon.key
import org.imdtv.iptvtv.ui.soon.soonWhen
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** On Soon by touch: a row to swipe for each kind. A tap plays what's on, or opens what isn't yet (Remind Me, Record). */
@Composable
internal fun PhoneSoon(m: PhoneModels, onBack: () -> Unit, onFull: (ChannelEntity) -> Unit) {
    val vm = m.search; val live = m.live
    val c = LocalTheme.current.colors
    val loaded by vm.soon.collectAsState()
    val now by live.now.collectAsState()
    val strip by vm.strip.collectAsState()
    val logos by vm.logoSource.collectAsState()
    LaunchedEffect(Unit) { vm.pollSoon() }
    val rows = remember(loaded, now) { loaded?.map { r -> r.copy(hits = r.hits.filter { isSoon(it.hit, now) }) }?.filter { it.hits.isNotEmpty() } }
    var open by remember { mutableStateOf<Pair<ChannelEntity, GuideProgramme>?>(null) }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageBar(stringResource(R.string.soon_title), onBack)
        when {
            rows == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(size = 32.dp) }
            rows.isEmpty() -> Quiet(stringResource(R.string.soon_none))
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                item("sub") { Text(stringResource(R.string.soon_sub), fontSize = 14.sp, color = c.muted, modifier = Modifier.padding(horizontal = EDGE)) }
                items(rows, key = { it.kind }) { r ->
                    Column {
                        Head(stringResource(r.kind.titleRes))
                        LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(r.hits, key = { it.key() }) { h ->
                                val p = h.hit.p; val ch = h.hit.ch
                                Column(Modifier.width(210.dp).clip(CARD).background(Color(0x1AFFFFFF)).tap({ menu = ch }) { if (p.start <= System.currentTimeMillis()) onFull(ch) else open = ch to p }.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(soonWhen(p.start, now), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(clockTime(p.start), fontSize = 13.sp, color = c.muted, maxLines = 1)
                                    }
                                    Text(p.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Color.White, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        ChannelLogo(ch, logos, Modifier.size(46.dp, 26.dp), 10.sp)
                                        Text(ch.displayName(strip) + if (h.also > 0) "  +${h.also}" else "", fontSize = 13.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    menu?.let { ChannelSheet(live, it, onFull) { menu = null } }
    open?.let { (ch, p) -> ProgrammeSheet(live, ch, p, onFull) { open = null } }
}
