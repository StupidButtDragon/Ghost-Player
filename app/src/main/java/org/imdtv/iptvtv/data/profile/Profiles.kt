package org.imdtv.iptvtv.data.profile

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.imdtv.iptvtv.data.db.ProfileDao
import org.imdtv.iptvtv.data.db.ProfileEntity
import org.imdtv.iptvtv.data.parental.Pin
import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.data.settings.SettingsRepository

const val MAX_PROFILES = 8

/** The settings each profile has of its own; every other setting is the app's. */
@Serializable
data class OwnSettings(
    val sportsTeams: Set<String> = emptySet(), val sportsLeagues: Set<String> = emptySet(), val sportsSport: String = AppSettings().sportsSport,
    val lastChannel: Long? = null, val lastEntry: String? = null,
) {
    fun on(s: AppSettings) = s.copy(sportsTeams = sportsTeams, sportsLeagues = sportsLeagues, sportsSport = sportsSport, lastLiveChannelId = lastChannel, lastLiveEntryKey = lastEntry)
    fun json(): String = format.encodeToString(serializer(), this)

    companion object {
        private val format = Json { ignoreUnknownKeys = true }
        fun of(s: AppSettings) = OwnSettings(s.sportsTeams, s.sportsLeagues, s.sportsSport, s.lastLiveChannelId, s.lastLiveEntryKey)
        fun from(json: String): OwnSettings = runCatching { format.decodeFromString(serializer(), json) }.getOrDefault(OwnSettings())
    }
}

/** A PIN may go on [p] only while another profile has none: a forgotten PIN then never locks everyone out. */
fun pinAllowed(all: List<ProfileEntity>, p: ProfileEntity) = p.pin != null || all.any { it.id != p.id && it.pin == null }

/** The one in use stays, and so does the last one without a PIN (as [pinAllowed]). */
fun deleteAllowed(all: List<ProfileEntity>, p: ProfileEntity) = !p.active && (p.pin != null || all.any { it.id != p.id && it.pin == null }) && (p.kids || grownUp(all, p))

private fun grownUp(all: List<ProfileEntity>, but: ProfileEntity) = all.any { it.id != but.id && !it.kids }
/** Somebody has to stay a grown-up. */
fun kidsAllowed(all: List<ProfileEntity>, p: ProfileEntity) = p.kids || grownUp(all, p)
/** Out of a child's profile into [to] takes the parental PIN, unless [to] has one of its own (asked for instead) or is a child's too. */
fun leavingNeedsPin(all: List<ProfileEntity>, to: ProfileEntity) = !to.kids && to.pin == null && all.any { it.active && it.kids }

/**
 * Profiles (after OwnTV's): each has its own favourites, watch history, recently watched channels, SportsHub teams and competitions.
 * Playlists, the guide and the rest of the settings are shared. With no or one profile the app is as it was without them.
 */
class Profiles(private val dao: ProfileDao, private val settings: SettingsRepository,
               /** Runs a switch while nothing else moves the history about (box-to-box sync). */ private val alone: suspend (suspend () -> Unit) -> Unit = { it() }) {
    val list: Flow<List<ProfileEntity>> = dao.observe()

    /** Chosen just now: the app starts again under that profile without asking. */
    @Volatile private var chosen = false

    /** The profile everything saved so far belongs to; made the first time profiles are looked at. */
    suspend fun ensureMain(name: String) { if (dao.all().isEmpty()) dao.insert(ProfileEntity(name = name, colour = 0, active = true)) }

    suspend fun add(name: String, colour: Int): Boolean {
        val all = dao.all()
        if (all.isEmpty() || all.size >= MAX_PROFILES) return false
        dao.insert(ProfileEntity(name = name, colour = colour, own = OwnSettings().json()))
        return true
    }

    suspend fun rename(id: Long, name: String) = edit(id) { it.copy(name = name) }
    suspend fun setColour(id: Long, colour: Int) = edit(id) { it.copy(colour = colour) }

    /** Null takes the PIN off. False: it would leave no profile without one. */
    suspend fun setPin(id: Long, pin: String?): Boolean {
        val all = dao.all()
        val p = all.find { it.id == id } ?: return false
        if (pin != null && !pinAllowed(all, p)) return false
        dao.update(p.copy(pin = pin?.let(Pin::hash)))
        return true
    }

    /** False: nobody else is a grown-up, or there is no parental PIN to lock it with. */
    suspend fun setKids(id: Long, on: Boolean): Boolean {
        val all = dao.all()
        val p = all.find { it.id == id } ?: return false
        if (on && (!kidsAllowed(all, p) || !settings.settings.first().let { it.parentalOn && it.parentalPin != null })) return false
        dao.update(p.copy(kids = on))
        dao.applyLimits()
        return true
    }

    /** The categories the child's profile [id] may see; null = all of them. */
    suspend fun allowed(id: Long): Set<Long>? = if (dao.all().find { it.id == id }?.limited == true) dao.allowed(id).toSet() else null
    suspend fun setAllowed(id: Long, categories: Collection<Long>?) = dao.setAllowed(id, categories)

    suspend fun kidsInUse(): Boolean = dao.all().any { it.active && it.kids }

    suspend fun delete(id: Long): Boolean {
        val all = dao.all()
        if (!deleteAllowed(all, all.find { it.id == id } ?: return false)) return false
        dao.delete(id)
        return true
    }

    private suspend fun edit(id: Long, change: (ProfileEntity) -> ProfileEntity) { dao.all().find { it.id == id }?.let { dao.update(change(it)) } }

    suspend fun switchTo(id: Long) {
        alone {
            settle()
            dao.switchTo(id, OwnSettings.of(settings.settings.first()).json())
            settle()
        }
        chosen = true
    }

    /** The active profile's settings put back: the end of a switch, or of one the box was switched off in the middle of. */
    suspend fun settle() {
        val p = dao.all().find { it.active && it.own != null } ?: return
        val own = OwnSettings.from(p.own!!)
        settings.update { own.on(it) }
        dao.setOwn(p.id, null)
    }

    /** Whether to ask who's watching before anything shows. */
    suspend fun asks(s: AppSettings): Boolean {
        if (chosen) { chosen = false; return false }
        val all = dao.all()
        return all.size > 1 && (s.askProfile || all.find { it.active }?.pin != null)
    }

    /** The first profile is the one box-to-box sync carries; the others stay on their box. */
    suspend fun mainInUse(): Boolean = dao.all().let { all -> all.isEmpty() || all.first().active }
}
