package org.imdtv.iptvtv.ui.vod

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.addons.Person
import org.imdtv.iptvtv.ui.Spinner
import org.imdtv.iptvtv.ui.theme.LocalTheme
import org.imdtv.iptvtv.ui.theme.themeBackground

/** What TMDB says of [id], once it has; [failed] = it can't be asked. */
internal class ActorState { var page by mutableStateOf<ActorPage?>(null); var failed by mutableStateOf(false) }

@Composable
internal fun rememberActor(vm: VodViewModel, id: Long): ActorState = remember(id) { ActorState().also { it.page = vm.actorPages[id] } }.also { s ->
    LaunchedEffect(id) { val p = vm.actor(id); if (p != null) { vm.actorPages[id] = p; s.page = p } else if (s.page == null) s.failed = true }
}

/** Born, died and where, as far as it is known. */
@Composable
internal fun lifeOf(p: Person): String = listOfNotNull(p.born?.let { stringResource(R.string.actor_born, day(it)) }, p.died?.let { stringResource(R.string.actor_died, day(it)) }, p.place).joinToString("  ·  ")
private fun day(iso: String) = runCatching { java.time.LocalDate.parse(iso).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(org.imdtv.iptvtv.ui.namesLocale)) }.getOrDefault(iso)

/** TV: an actor, and what else they are in here. */
@Composable
fun ActorScreen(vm: VodViewModel, id: Long, name: String, onOpen: (VodItem) -> Unit) {
    val c = LocalTheme.current.colors
    val s = rememberActor(vm, id)
    val page = s.page
    val first = remember { FocusRequester() }
    // Back from a title lands on its poster.
    val target = page?.let { p -> (p.films + p.series).let { l -> l.find { it.detailKey == vm.actorFocus[id] } ?: l.firstOrNull() }?.detailKey }
    LaunchedEffect(target) { if (target != null) { withFrameNanos { }; withFrameNanos { }; runCatching { first.requestFocus() } } }
    Column(Modifier.fillMaxSize().themeBackground(c.vodBg).padding(start = 50.dp, top = 34.dp)) {
        Row(Modifier.height(150.dp).padding(end = 60.dp)) {
            Face(name, page?.person?.photo, 130.dp)
            Column(Modifier.padding(start = 26.dp)) {
                Text(page?.person?.name?.ifEmpty { null } ?: name, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1)
                page?.person?.let { p ->
                    lifeOf(p).takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 12.sp, color = c.muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)) }
                    p.biography?.let { org.imdtv.iptvtv.ui.ScrollingText(it, maxLines = 4, fontSize = 12.5.sp, lineHeight = 18.sp, color = Color(0xFFD6D6D6)) }
                }
            }
        }
        when {
            s.failed -> Text(stringResource(R.string.actor_fail), fontSize = 15.sp, color = c.muted, modifier = Modifier.padding(top = 20.dp))
            page == null -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) { Spinner(size = 28.dp) }
            page.films.isEmpty() && page.series.isEmpty() -> Text(stringResource(R.string.actor_none), fontSize = 15.sp, color = c.muted, modifier = Modifier.padding(top = 20.dp))
            else -> LazyColumn(state = rememberLazyListState(if (page.films.isNotEmpty() && target?.first == org.imdtv.iptvtv.data.model.Kind.SERIES) 1 else 0), contentPadding = PaddingValues(bottom = 40.dp)) {
                row(R.string.actor_films, page.films, target, first) { vm.actorFocus[id] = it.detailKey; onOpen(it) }
                row(R.string.actor_series, page.series, target, first) { vm.actorFocus[id] = it.detailKey; onOpen(it) }
            }
        }
    }
}

private fun LazyListScope.row(title: Int, list: List<VodItem>, target: Any?, first: FocusRequester, onOpen: (VodItem) -> Unit) {
    if (list.isNotEmpty()) item(title) {
        Text(stringResource(title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
        LazyRow(state = rememberLazyListState(list.indexOfFirst { it.detailKey == target }.coerceAtLeast(0)), horizontalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(start = 6.dp, end = 50.dp, top = 6.dp, bottom = 6.dp)) {
            itemsIndexed(list, key = { _, it -> it.id }) { _, it -> Poster(it, if (it.detailKey == target) Modifier.focusRequester(first) else Modifier, caption = true, height = 150.dp, onFocused = {}) { onOpen(it) } }
        }
    }
}
