package org.imdtv.iptvtv.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.catalogue.cleaned
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.CategoryEntity
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.repo.Genre
import org.imdtv.iptvtv.ui.MenuFrame
import org.imdtv.iptvtv.ui.MenuItem
import org.imdtv.iptvtv.ui.theme.LocalTheme

/** A category to tick: its name as shown, with its playlist's where there are several. */
internal data class KidsChoice(val id: Long, val kind: Kind, val label: String, val forKids: Boolean)

/** Every category shown at home, in the order of the lists; those hidden there stay hidden for a child anyway. */
internal suspend fun kidsChoices(db: AppDatabase): List<KidsChoice> {
    val playlists = db.providerDao().all().filter { it.enabled }
    return Kind.entries.flatMap { k -> playlists.flatMap { p ->
        db.categoryDao().all(p.id, k).filter { !it.hidden }.map { c: CategoryEntity ->
            val name = c.cleaned(emptyList()).name
            KidsChoice(c.id, k, if (playlists.size > 1) "$name  ·  ${p.name}" else name, Genre.KIDS.matches(c.name) || Genre.KIDS.matches(name))
        }
    } }
}

/** [all] with [id] ticked or not; null (everything) becomes a list the first time something is taken off. */
internal fun ticked(all: List<KidsChoice>, now: Set<Long>?, id: Long): Set<Long> = (now ?: all.mapTo(HashSet()) { it.id }).let { if (id in it) it - id else it + id }

/** What a child's profile may see, one tick per category; [onDone] gets the choice (null = everything) when it closes. */
@Composable
internal fun KidsCategories(p: ProfileEntity, onDone: (Set<Long>?) -> Unit) {
    val c = (LocalContext.current.applicationContext as IptvApp).container
    val loaded by produceState<Pair<List<KidsChoice>, Set<Long>?>?>(null, p.id) { value = kidsChoices(c.db) to c.profiles.allowed(p.id) }
    val (all, before) = loaded ?: return
    var allowed by remember { mutableStateOf(before) }
    MenuFrame(stringResource(R.string.kids_cats_title, p.name), onDismiss = { onDone(allowed) }) { first ->
        fun mark(on: Boolean) = if (on) "✓  " else "     "
        Text(stringResource(R.string.kids_cats_expl), fontSize = 13.sp, lineHeight = 17.sp, color = LocalTheme.current.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
        MenuItem(mark(allowed == null) + stringResource(R.string.kids_cats_all), Modifier.focusRequester(first)) { allowed = null }
        val forKids = remember(all) { all.filter { it.forKids }.mapTo(HashSet()) { it.id } }
        if (forKids.isNotEmpty()) MenuItem(mark(allowed == forKids) + stringResource(R.string.kids_cats_suggest, forKids.size), Modifier) { allowed = forKids }
        // Lazy inside the menu's own scroll: a playlist can have a thousand categories.
        LazyColumn(Modifier.heightIn(max = 300.dp)) {
            all.groupBy { it.kind }.forEach { (kind, list) ->
                item(kind.name) { Text(stringResource(when (kind) { Kind.LIVE -> R.string.live_tab_live; Kind.MOVIE -> R.string.live_tab_movies; Kind.SERIES -> R.string.live_tab_series }),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LocalTheme.current.colors.accent, modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp)) }
                items(list, key = { it.id }) { x -> MenuItem(mark(allowed?.contains(x.id) ?: true) + x.label, Modifier) { allowed = ticked(all, allowed, x.id) } }
            }
        }
        MenuItem(stringResource(R.string.vod_ok), Modifier) { onDone(allowed) }
    }
}
