package org.imdtv.iptvtv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.data.profile.MAX_PROFILES
import org.imdtv.iptvtv.data.profile.deleteAllowed
import org.imdtv.iptvtv.data.profile.kidsAllowed
import org.imdtv.iptvtv.data.profile.pinAllowed
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.ui.ContextMenu
import org.imdtv.iptvtv.ui.PROFILE_COLOURS
import org.imdtv.iptvtv.ui.PinPad
import org.imdtv.iptvtv.ui.TextPrompt

private enum class Ask { MENU, NAME, DELETE, NEW_PIN, SAME_PIN, CATEGORIES }

/** Settings › Profiles: who watches here. OK on one switches to it or changes it. */
@Composable
fun ProfileRows(first: FocusRequester, onUse: (ProfileEntity) -> Unit) {
    val c = (LocalContext.current.applicationContext as IptvApp).container
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = stringResource(R.string.prof_main)
    LaunchedEffect(Unit) { c.profiles.ensureMain(main) }
    val list by c.profiles.list.collectAsState(emptyList())
    val s by c.settings.settings.collectAsState(AppSettings())
    var adding by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Pair<Long, Ask>?>(null) }
    /** What waits for the PIN of another, locked profile. */
    var behindPin by remember { mutableStateOf<Pair<ProfileEntity, () -> Unit>?>(null) }
    var newPin by remember { mutableStateOf("") }

    SettingRow(stringResource(R.string.prof_add), stringResource(if (list.size >= MAX_PROFILES) R.string.prof_full else R.string.prof_add_expl), null, Modifier.focusRequester(first)) {
        if (list.size < MAX_PROFILES) adding = true
    }
    if (list.size > 1) SwitchRow(stringResource(R.string.prof_ask), stringResource(R.string.prof_ask_expl), s.askProfile) { on -> scope.launch { c.settings.update { it.copy(askProfile = on) } } }
    SettingsHeading(R.string.prof_title)
    list.forEach { p ->
        SettingRow((if (p.pin != null) "🔒 " else "") + p.name, stringResource(if (p.kids && p.limited) R.string.prof_kids_row_limited else if (p.kids) R.string.prof_kids_row else if (p.active) R.string.prof_row_active else R.string.prof_row), if (p.active) stringResource(R.string.prof_in_use) else null) { ask = p.id to Ask.MENU }
    }

    if (adding) TextPrompt(stringResource(R.string.prof_add), "", stringResource(R.string.prof_name), onSave = { name ->
        adding = false
        if (name.isNotEmpty()) {
            val colour = PROFILE_COLOURS.indices.firstOrNull { i -> list.none { it.colour == i } } ?: list.size
            scope.launch { c.profiles.add(name.take(20), colour) }
        }
    }) { adding = false }

    val (id, what) = ask ?: (null to null)
    val p = list.find { it.id == id }
    fun next(a: Ask?) { ask = a?.let { p!!.id to it } }
    /** Someone else's locked profile: its PIN first. */
    fun guarded(action: () -> Unit) { if (p!!.pin != null && !p.active) { ask = null; behindPin = p to action } else action() }
    if (p != null) when (what) {
        Ask.MENU -> ContextMenu(p.name, buildList {
            val pid = p.id
            if (!p.active) add(stringResource(R.string.prof_switch, p.name) to { guarded { ask = null; onUse(p) } })
            add(stringResource(R.string.prof_rename) to { guarded { ask = pid to Ask.NAME } })
            add(stringResource(R.string.prof_colour) to { guarded { scope.launch { c.profiles.setColour(pid, (p.colour + 1) % PROFILE_COLOURS.size) }; ask = null } })
            if (pinAllowed(list, p)) add(stringResource(if (p.pin == null) R.string.prof_pin_set else R.string.prof_pin_change) to { guarded { ask = pid to Ask.NEW_PIN } })
            if (p.kids) add(stringResource(R.string.kids_cats_row) to { guarded { ask = pid to Ask.CATEGORIES } })
            if (kidsAllowed(list, p)) add(stringResource(if (p.kids) R.string.prof_kids_off else R.string.prof_kids_on) to { guarded { ask = null; scope.launch {
                // Straight on to what the child may see.
                if (c.profiles.setKids(pid, !p.kids)) { if (!p.kids) ask = pid to Ask.CATEGORIES } else android.widget.Toast.makeText(context, R.string.prof_kids_need, android.widget.Toast.LENGTH_LONG).show() } } })
            if (p.pin != null) add(stringResource(R.string.prof_pin_remove) to { guarded { scope.launch { c.profiles.setPin(pid, null) }; ask = null } })
            if (deleteAllowed(list, p)) add(stringResource(R.string.prof_delete) to { next(Ask.DELETE) })
        }) { ask = null }
        Ask.CATEGORIES -> KidsCategories(p) { allowed -> ask = null; scope.launch { c.profiles.setAllowed(p.id, allowed) } }
        Ask.NAME -> TextPrompt(stringResource(R.string.prof_rename), p.name, stringResource(R.string.prof_name), onSave = { name ->
            ask = null
            if (name.isNotEmpty()) scope.launch { c.profiles.rename(p.id, name.take(20)) }
        }) { ask = null }
        // No PIN asked: a forgotten one must not keep a profile here for ever, and nothing of it is shown.
        Ask.DELETE -> ContextMenu(stringResource(R.string.prof_delete_sure, p.name), listOf(
            stringResource(R.string.live_cancel) to { ask = null },
            stringResource(R.string.prof_delete) to { ask = null; scope.launch { c.profiles.delete(p.id) }; Unit },
        )) { ask = null }
        Ask.NEW_PIN -> PinPad(p.name, stringResource(R.string.prof_pin_new), { true }, { ask = null }) { newPin = it; next(Ask.SAME_PIN) }
        Ask.SAME_PIN -> PinPad(p.name, stringResource(R.string.prof_pin_again), { it == newPin }, { ask = null }) { pin -> ask = null; scope.launch { c.profiles.setPin(p.id, pin) } }
        null -> Unit
    }
    behindPin?.let { (locked, action) ->
        PinPad(locked.name, stringResource(R.string.prof_pin_enter), { Pin.matches(it, locked.pin) }, { behindPin = null }) { behindPin = null; action() }
    }
}
