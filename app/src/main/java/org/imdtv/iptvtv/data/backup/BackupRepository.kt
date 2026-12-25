package org.imdtv.iptvtv.data.backup

import org.imdtv.iptvtv.data.sync.SHistory
import org.imdtv.iptvtv.data.sync.SRecent
import org.imdtv.iptvtv.data.repo.SyncStage
import org.imdtv.iptvtv.data.security.Login
import org.imdtv.iptvtv.data.security.m3uBackupUrl
import org.imdtv.iptvtv.data.security.m3uLogin
import org.imdtv.iptvtv.data.security.withLogin

import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.EpgLinkEntity
import org.imdtv.iptvtv.data.db.EpgSourceEntity
import org.imdtv.iptvtv.data.db.FavouriteEntity
import org.imdtv.iptvtv.data.db.ORIGIN_PLAYLIST
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.model.StreamFormat
import org.imdtv.iptvtv.data.repo.ProviderRepository
import org.imdtv.iptvtv.data.settings.SettingsRepository

/** [applied]/[skipped] count categories, group members and favourites; skipped = remoteId no longer in the playlist. */
data class RestoreResult(val applied: Int, val skipped: Int)

/** [failed]: playlists not restored, each with why. */
class BackupResult(val applied: Int, val skipped: Int, val failed: List<String>)

/**
 * [added]: new playlists' ids (they need a guide import); [failed]: playlists that couldn't be downloaded, with why;
 * [guideChanged]: something the guide matcher reads changed, so channels need rematching.
 */
data class MirrorResult(val added: List<Long>, val failed: List<String>, val guideChanged: Boolean)

class BackupRepository(
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val providers: ProviderRepository,
) {
    /** [withLogins]: the user ticked Include Playlist Login Details (never for automatic backups). */
    suspend fun create(withLogins: Boolean = false): Backup {
        // shortcut: media servers (Plex, Jellyfin) aren't in file backups (a backup holds no logins, they have no form to ask for one); add them again after a restore.
        val all = db.providerDao().all().filter { !it.type.mediaServer }
        return Backup(playlists = all.map { export(it, logins = withLogins) }, settings = BSettings.of(settings.settings.first()), profiles = profiles(all.map { it.id }))
    }

    /** Everyone's rows but the active profile's, which are the playlists' own. */
    private suspend fun profiles(playlists: List<Long>): List<BProfile> {
        val all = db.profileDao().all().takeIf { it.size > 1 } ?: return emptyList()
        val categories = playlists.map { db.categoryDao().allKinds(it) }
        return all.map { p ->
            val allowed = if (!p.limited) null else db.profileDao().allowed(p.id).toSet().let { ids -> categories.flatMapIndexed { i, l -> l.filter { it.id in ids }.map { BAllowed(i, it.kind.name, it.remoteId) } } }
            if (p.active) return@map BProfile(p.name, p.colour, p.pin, inUse = true, kids = p.kids, allowed = allowed)
            val favourites = db.profileDao().favourites(p.id).map { it.row }.groupBy { it.providerId }
            val progress = db.profileDao().progress(p.id).map { it.row }.groupBy { it.providerId }
            val watchlist = db.watchlistDao().of(p.id).groupBy { it.providerId }
            val lists = db.titleListDao().titles(p.id)
            BProfile(p.name, p.colour, p.pin, own = p.own, items = playlists.mapIndexed { i, id ->
                BOwnItems(i, Kind.entries.flatMap { k -> favourites(k, favourites[id].orEmpty().filter { it.kind == k }) }, exportProgress(progress[id].orEmpty()), watchlist(watchlist[id].orEmpty()), lists(lists, id))
            }.filter { it.favourites.isNotEmpty() || it.progress.isNotEmpty() || it.watchlist.isNotEmpty() || it.lists.isNotEmpty() }, kids = p.kids, allowed = allowed)
        }
    }

    /**
     * [playlists]: the backup's playlist number to the one here. The profile in use here takes the backup's one in use (its rows are restored already);
     * the others go by name: added, or their favourites and history joined to the ones here.
     */
    private suspend fun restoreProfiles(list: List<BProfile>, playlists: Map<Int, Long>) {
        if (list.isEmpty()) return
        val dao = db.profileDao()
        if (list.none { it.inUse }) return
        // One profile here (or none yet) becomes the backup's one in use; several keep their names and PINs.
        val alone = dao.all().size <= 1
        val locked = settings.settings.first().parentalPin != null // without the PIN there is nothing to keep a child in with
        if (alone) dao.clear()
        // A child stays kept to what the parent ticked, even where the playlist came back without it.
        suspend fun limit(id: Long, b: BProfile) { val l = b.allowed ?: return
            if (dao.all().find { it.id == id }?.kids == true) dao.setAllowed(id, playlists.flatMap { (i, p) -> val mine = l.filter { it.playlist == i }.map { it.kind to it.remoteId }.toSet()
                if (mine.isEmpty()) emptyList() else db.categoryDao().allKinds(p).filter { (it.kind.name to it.remoteId) in mine }.map { it.id } }) }
        for (b in list) {
            val rows = dao.all()
            if (b.inUse) {
                if (alone) limit(dao.insert(org.imdtv.iptvtv.data.db.ProfileEntity(name = b.name, colour = b.colour, pin = b.pin, active = true, kids = b.kids && locked && list.any { !it.kids })), b)
                continue
            }
            val id = rows.find { !it.active && it.name == b.name }?.id ?: if (rows.size >= org.imdtv.iptvtv.data.profile.MAX_PROFILES) continue
                else dao.insert(org.imdtv.iptvtv.data.db.ProfileEntity(name = b.name, colour = b.colour, pin = b.pin, own = b.own ?: org.imdtv.iptvtv.data.profile.OwnSettings().json(), kids = b.kids && locked && rows.any { !it.kids }))
            limit(id, b)
            b.items.forEach { items ->
                val p = playlists[items.playlist] ?: return@forEach
                val ids = Kind.entries.associateWith { k ->
                    when (k) { Kind.LIVE -> db.channelDao().remoteIds(p); Kind.MOVIE -> db.movieDao().remoteIds(p); Kind.SERIES -> db.seriesDao().remoteIds(p) }.associate { it.remoteId to it.id }
                }
                fun item(kind: String, remote: String) = Kind.entries.find { it.name == kind }?.let { k -> ids.getValue(k)[remote]?.let { k to it } }
                val now = System.currentTimeMillis()
                dao.parkFavourites(items.favourites.mapIndexedNotNull { n, f -> item(f.kind, f.remoteId)?.let { (k, i) ->
                    org.imdtv.iptvtv.data.db.ParkedFavourite(id, FavouriteEntity(p, k, i, now - n)) } })
                db.watchlistDao().add(items.watchlist.mapIndexedNotNull { n, f -> item(f.kind, f.remoteId)?.let { (k, i) -> org.imdtv.iptvtv.data.db.WatchlistEntity(p, k, i, now - n, id) } })
                items.lists.forEach { l -> val listId = db.titleListDao().named(l.name, id)
                    db.titleListDao().add(l.items.mapIndexedNotNull { n, f -> item(f.kind, f.remoteId)?.let { (k, i) -> org.imdtv.iptvtv.data.db.TitleListItemEntity(listId, p, k, i, now - n) } }) }
                dao.parkProgress(items.progress.mapNotNull { r -> item(r.kind, r.remoteId)?.takeIf { it.first != Kind.LIVE }?.let { (k, i) ->
                    org.imdtv.iptvtv.data.db.ParkedProgress(id, org.imdtv.iptvtv.data.db.ProgressEntity(p, k, i, r.positionMs, r.durationMs, r.updatedAt, r.completed, r.episode)) } })
            }
        }
        dao.applyLimits()
    }

    private suspend fun export(p: ProviderEntity, withProgress: Boolean = true, logins: Boolean = false): BPlaylist {
        val own = providers.ownEpgUrls(p)
        val m3u = m3uLogin(p.url)
        val login = listOfNotNull(p.username, p.password, m3u?.username, m3u?.password).filter { it.isNotBlank() }
        val sources = db.epgDao().sources(p.id).filter { it.origin == ORIGIN_PLAYLIST }
            .filter { s -> s.url in own || !org.imdtv.iptvtv.data.security.urlHoldsAny(s.url, login) } // a hand-added URL with the login in it is left out
            .map { BEpgSource(it.url.takeUnless { u -> u in own }, it.name, it.priority, it.offsetMinutes) }
        val favourites = Kind.entries.flatMap { kind -> favourites(kind, db.favouriteDao().list(p.id, kind)) }
        val liveCats = db.categoryDao().allKinds(p.id).filter { it.kind == Kind.LIVE }.associate { it.id to it.remoteId }
        val chans = db.channelDao().byProvider(p.id)
        val remoteOf = chans.associate { it.id to it.remoteId }
        val channelNumbers = chans.mapNotNull { c -> c.customNumber?.let { BChannelNumber(c.remoteId, it) } }
        val channelOrder = chans.filter { it.sortOrder != null && it.categoryId != null }.groupBy { it.categoryId!! }
            .mapNotNull { (cid, chs) -> liveCats[cid]?.let { BChannelOrder(it, chs.sortedBy { c -> c.sortOrder }.map { c -> c.remoteId }) } }
        return BPlaylist(
            // An M3U address carrying a login keeps placeholders, filled in on restore (from the login fields below if they were included).
            name = p.name, type = p.type.name, url = if (p.type == ProviderType.M3U) m3uBackupUrl(p.url) else p.url, userAgent = p.userAgent, streamFormat = p.streamFormat.name,
            nameStrip = p.nameStrip, epgSources = sources,
            categories = db.categoryDao().allKinds(p.id).map { BCategory(it.kind.name, it.remoteId, it.hidden, it.sortOrder, it.pinned, it.sortBy.name, it.parentalLock, it.customName) },
            groups = db.customGroupDao().observe(p.id).first().map { BGroup(it.name, it.sortOrder, db.customGroupDao().memberRemoteIds(it.id), it.placement.name, it.sortBy.name) },
            favourites = favourites, watchlist = watchlist(db.watchlistDao().of(0).filter { it.providerId == p.id }), lists = lists(db.titleListDao().titles(0), p.id), categoryStrip = p.categoryStrip, channelOrder = channelOrder, contentOff = p.contentOff, enabled = p.enabled, channelNumbers = channelNumbers, lockedChannels = chans.filter { it.parentalLock }.map { it.remoteId },
            hiddenChannels = chans.filter { it.hidden }.map { it.remoteId },
            channelEdits = chans.filter { it.customName != null || it.epgOffsetMinutes != null || webLogo(it.customLogo) != null }
                .map { BChannelEdit(it.remoteId, it.customName, it.epgOffsetMinutes, webLogo(it.customLogo)) },
            guideLinks = guideLinks(p, own, login, remoteOf),
            merges = chans.filter { !it.mergedAuto }.mapNotNull { c -> c.mergedInto?.let(remoteOf::get)?.let { BMerge(c.remoteId, it) } }, mergeOn = p.mergeOn, catchUpOffsetMinutes = p.catchUpOffsetMinutes,
            progress = if (withProgress) progress(p.id) else emptyList(),
            username = if (!logins) null else m3u?.username ?: p.username,
            password = if (!logins) null else m3u?.password ?: p.password,
        )
    }

    private suspend fun watchlist(rows: List<org.imdtv.iptvtv.data.db.WatchlistEntity>): List<BFavourite> =
        rows.groupBy { it.kind }.flatMap { (k, l) -> favourites(k, l.map { FavouriteEntity(it.providerId, k, it.itemId, it.addedAt) }) }

    /** The named lists' titles of one playlist, list by list. */
    private suspend fun lists(rows: List<org.imdtv.iptvtv.data.db.ListedTitle>, providerId: Long): List<BTitleList> =
        rows.filter { it.item.providerId == providerId }.groupBy { it.name }.map { (name, l) ->
            BTitleList(name, watchlist(l.map { org.imdtv.iptvtv.data.db.WatchlistEntity(it.item.providerId, it.item.kind, it.item.itemId, it.item.addedAt) })) }

    /** [rows] are of one [kind], newest first. */
    private suspend fun favourites(kind: Kind, rows: List<FavouriteEntity>): List<BFavourite> {
        val ids = rows.map { it.itemId }
        val remote: Map<Long, String> = when (kind) {
            Kind.LIVE -> ids.mapNotNull { db.channelDao().get(it) }.associate { it.id to it.remoteId }
            Kind.MOVIE -> ids.chunked(900).flatMap { db.movieDao().anyByIds(it) }.associate { it.id to it.remoteId }
            Kind.SERIES -> ids.chunked(900).flatMap { db.seriesDao().anyByIds(it) }.associate { it.id to it.remoteId }
        }
        return ids.mapNotNull { remote[it] }.map { BFavourite(kind.name, it) }
    }

    /** Where movies and episodes were left, after [since]. */
    private suspend fun progress(id: Long, since: Long = Long.MIN_VALUE): List<BProgress> = exportProgress(db.progressDao().all(id).filter { it.updatedAt > since })

    private suspend fun exportProgress(rows: List<org.imdtv.iptvtv.data.db.ProgressEntity>): List<BProgress> {
        val movies = rows.filter { it.kind == Kind.MOVIE }.map { it.itemId }.distinct().chunked(900).flatMap { db.movieDao().anyByIds(it) }.associate { it.id to it.remoteId }
        val series = rows.filter { it.kind == Kind.SERIES }.map { it.itemId }.distinct().chunked(900).flatMap { db.seriesDao().anyByIds(it) }.associate { it.id to it.remoteId }
        return rows.mapNotNull { r -> (if (r.kind == Kind.MOVIE) movies else series)[r.itemId]?.let {
            BProgress(r.kind.name, it, r.episode, r.positionMs, r.durationMs, r.updatedAt, r.completed) } }
    }

    /** What was watched here after [since] (0 = all), for the other box of a sync pair. */
    suspend fun history(since: Long): List<SHistory> = db.providerDao().all().mapNotNull { p ->
        val recent = db.recentDao().all(p.id).filter { it.watchedAt > since }
        val remote = if (recent.isEmpty()) emptyMap() else db.channelDao().remoteIds(p.id).associate { it.id to it.remoteId }
        SHistory(p.type.name, if (p.type == ProviderType.M3U) m3uBackupUrl(p.url) else p.url, loginOf(p), progress(p.id, since),
            recent.mapNotNull { r -> remote[r.channelId]?.let { SRecent(it, r.watchedAt) } }).takeIf { it.progress.isNotEmpty() || it.recents.isNotEmpty() }
    }

    /** Adds the other box's history: the newer of two positions stands; playlists, titles and channels not here are left out.
     *  [seen]: what earlier calls returned; those entries aren't added again, so one removed on this box stays removed. */
    suspend fun mergeHistory(list: List<SHistory>, seen: Set<String> = emptySet()): Set<String> {
        val known = HashSet<String>()
        list.forEach { h ->
            val id = db.providerDao().all().find { it.type.name == h.type && (if (it.type == ProviderType.M3U) m3uBackupUrl(it.url) else it.url) == h.url && loginOf(it) == h.username }?.id ?: return@forEach
            val playlist = "${h.type} ${h.url} ${h.username}"
            fun key(b: BProgress) = "$playlist ${b.kind} ${b.remoteId} ${b.episode} ${b.updatedAt}"
            fun key(r: SRecent) = "$playlist ${r.channel} ${r.at}"
            db.withTransaction {
                suspend fun ids(kind: Kind, f: suspend (Long, List<String>) -> List<org.imdtv.iptvtv.data.db.RemoteRow>) =
                    h.progress.filter { it.kind == kind.name }.map { it.remoteId }.distinct().chunked(900).flatMap { f(id, it) }.associate { it.remoteId to it.id }
                val movies = ids(Kind.MOVIE, db.movieDao()::idsFor)
                val series = ids(Kind.SERIES, db.seriesDao()::idsFor)
                fun item(kind: String, remote: String) = (if (kind == Kind.MOVIE.name) movies else series)[remote]
                putProgress(id, h.progress.filter { key(it) !in seen }, newerOnly = true) { kind, remote -> item(kind.name, remote) }
                h.progress.filter { item(it.kind, it.remoteId) != null }.mapTo(known, ::key)
                if (h.recents.isNotEmpty()) {
                    val channels = db.channelDao().remoteIds(id).associate { it.remoteId to it.id }
                    val mine = db.recentDao().all(id).associate { it.channelId to it.watchedAt }
                    h.recents.forEach { r -> channels[r.channel]?.let {
                        known += key(r)
                        if (key(r) !in seen && r.at > (mine[it] ?: Long.MIN_VALUE)) db.recentDao().record(id, it, r.at)
                    } }
                }
            }
        }
        return known
    }

    /** How many of [rows] have their title here. [newerOnly]: a position saved later on this box stays. */
    private suspend fun putProgress(id: Long, rows: List<BProgress>, newerOnly: Boolean, itemId: suspend (Kind, String) -> Long?): Int {
        val mine = if (newerOnly) db.progressDao().all(id).associate { Triple(it.kind, it.itemId, it.episode) to it.updatedAt } else emptyMap()
        return rows.count { bp ->
            val kind = Kind.entries.find { it.name == bp.kind && it != Kind.LIVE } ?: return@count false
            val item = itemId(kind, bp.remoteId) ?: return@count false
            if (bp.updatedAt > (mine[Triple(kind, item, bp.episode)] ?: Long.MIN_VALUE))
                db.progressDao().upsert(org.imdtv.iptvtv.data.db.ProgressEntity(id, kind, item, bp.positionMs, bp.durationMs, bp.updatedAt, bp.completed, bp.episode))
            true
        }
    }

    private fun loginOf(p: ProviderEntity) = if (p.type == ProviderType.M3U) m3uLogin(p.url)?.username else p.username

    private fun webLogo(logo: String?) = logo?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    /** Hand-picked guides by source address ("own:N" for the playlist's own); a source whose address holds a login is left out. */
    private suspend fun guideLinks(p: ProviderEntity, own: List<String>, login: List<String>, remoteOf: Map<Long, String>): List<BGuideLink> {
        val urls = db.epgDao().sources(p.id).associate { it.id to it.url }
        return db.epgDao().links(p.id).filter { it.manual }.mapNotNull { l ->
            val ch = remoteOf[l.channelId] ?: return@mapNotNull null
            if (l.isNoGuide) return@mapNotNull BGuideLink(ch, "", "")
            val url = urls[l.sourceId] ?: return@mapNotNull null
            val i = own.indexOf(url)
            BGuideLink(ch, if (i >= 0) "own:$i" else url.takeUnless { org.imdtv.iptvtv.data.security.urlHoldsAny(it, login) } ?: return@mapNotNull null, l.xmltvId)
        }
    }

    /**
     * Finds the playlist by (type, url) or adds it, sets the login and name strip, replaces its own EPG sources,
     * syncs, then applies categories, groups and favourites by remoteId. Throws what the sync throws.
     */
    suspend fun restorePlaylist(b: BPlaylist, username: String?, password: String?, onStage: (SyncStage) -> Unit = {}, onProgress: (String) -> Unit): RestoreResult =
        put(b, username, password, mirror = false, onStage, onProgress).second

    /** Every playlist of [b] (one that needs a login and has none, here or in [logins] by index, is left out), then its settings. One that fails is named by [message]. */
    suspend fun restore(
        b: Backup, logins: Map<Int, Pair<String, String>>, hasLogin: (BPlaylist) -> Boolean, message: (Exception) -> String,
        onPlaylist: (BPlaylist) -> Unit = {}, onStage: (SyncStage) -> Unit = {}, onProgress: (BPlaylist, String) -> Unit = { _, _ -> }, after: suspend (Long) -> Unit = {},
    ): BackupResult {
        var applied = 0
        var skipped = 0
        val failed = mutableListOf<String>()
        val restored = HashMap<Int, Long>()
        b.playlists.forEachIndexed { i, pl ->
            val login = logins[i] ?: pl.username?.let { it to pl.password.orEmpty() }
            if (needsLogin(pl) && login == null && !hasLogin(pl)) return@forEachIndexed
            onPlaylist(pl)
            try {
                val (id, r) = put(pl, login?.first, login?.second, mirror = false, onStage) { onProgress(pl, it) }
                restored[i] = id
                after(id)
                applied += r.applied; skipped += r.skipped
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failed += "${pl.name} (${message(e)})"
            }
        }
        restoreSettings(b.settings)
        db.withTransaction { restoreProfiles(b.profiles, restored) }
        // The first one added is in use, and may be one the backup has switched off.
        val all = db.providerDao().all()
        if (all.find { it.id == providers.activeProviderId.first() }?.enabled == false) all.filter { it.enabled }.minByOrNull { it.type.mediaServer }?.let { providers.setActive(it.id) }
        return BackupResult(applied, skipped, failed)
    }

    /** The backup plus each playlist's login (M3U: the one in its address), for a sync follower. */
    suspend fun syncSnapshot(withProgress: Boolean = true): org.imdtv.iptvtv.data.sync.SyncSnapshot {
        val all = db.providerDao().all()
        val active = providers.activeProviderId.first()
        return org.imdtv.iptvtv.data.sync.SyncSnapshot(
            Backup(playlists = all.map { export(it, withProgress) }, settings = BSettings.of(settings.settings.first())),
            all.map { p ->
                if (p.type == ProviderType.M3U) m3uLogin(p.url)?.let { org.imdtv.iptvtv.data.sync.SLogin(it.username, it.password) }
                else p.username?.let { org.imdtv.iptvtv.data.sync.SLogin(it, p.password.orEmpty()) }
            },
            all.indexOfFirst { it.id == active }.takeIf { it >= 0 },
        )
    }

    /**
     * Sync follower: makes this box match [s]. Playlists already here keep their catalogue (no re-download); their
     * favourites, groups and channel order are replaced, not merged; playlists [s] lacks are removed. A playlist that
     * can't be downloaded here (e.g. a localhost address) is left out and named in [MirrorResult.failed]; the rest go on.
     */
    suspend fun mirror(s: org.imdtv.iptvtv.data.sync.SyncSnapshot, onPlaylist: (BPlaylist) -> Unit = {}, onStage: (SyncStage) -> Unit = {}, onProgress: (String) -> Unit): MirrorResult {
        val before = db.providerDao().ids().toSet()
        val failed = mutableListOf<String>()
        val guideBefore = guideInputs()
        val wasActive = providers.activeProviderId.first()
        val ids = s.backup.playlists.mapIndexedNotNull { i, b ->
            onPlaylist(b)
            try { s.logins.getOrNull(i).let { i to put(b, it?.username, it?.password, mirror = true, onStage, onProgress).first } }
            catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failed += "${b.name} (${e.message ?: e::class.simpleName})"; null
            }
        }.toMap()
        val keep = ids.values
        // The playlist in use here is going: switch to the master's (else remove() would pick the first by name).
        if (wasActive !in keep) s.active?.let(ids::get)?.let { providers.setActive(it) }
        db.providerDao().ids().filter { it !in keep }.forEach { providers.remove(it) }
        restoreSettings(s.backup.settings)
        return MirrorResult(keep.filter { it !in before }, failed, guideInputs() != guideBefore)
    }

    /** What EpgMatcher.rematch reads besides the catalogue: each playlist's guide sources and the guide settings. */
    private suspend fun guideInputs(): List<Any> = settings.settings.first().let { listOf(it.guideOrder, it.borrowSiblingGuide, it.guidesOff) } +
        db.providerDao().ids().map { id -> id to db.epgDao().sources(id).map { it.url to it.priority }.sortedBy { it.first } }

    private suspend fun put(b: BPlaylist, username: String?, password: String?, mirror: Boolean, onStage: (SyncStage) -> Unit, onProgress: (String) -> Unit): Pair<Long, RestoreResult> {
        val type = ProviderType.entries.find { it.name == b.type } ?: throw BackupException("Unknown playlist type ${b.type}")
        val format = StreamFormat.entries.find { it.name == b.streamFormat } ?: StreamFormat.TS
        val same = db.providerDao().all().filter { it.type == type && (it.url == b.url || m3uBackupUrl(it.url) == b.url) }
        // #159: one server can hold several logins. Given one, only that login's playlist is the same; else the same name, else the first.
        val existing = if (username != null) same.find { loginOf(it) == username } else same.find { it.name == b.name } ?: same.firstOrNull()
        // M3U: the login goes back into the address (it never had separate fields); Xtream keeps it in its fields.
        val m3uLogin = if (type == ProviderType.M3U && username != null && password != null) Login(username, password) else null
        val url = m3uLogin?.let { withLogin(b.url, it) } ?: existing?.url ?: b.url
        val id = if (existing != null) {
            providers.update(existing.copy(name = b.name, url = url,
                username = if (m3uLogin != null) existing.username else username ?: existing.username,
                password = if (m3uLogin != null) existing.password else password ?: existing.password, userAgent = b.userAgent, streamFormat = format))
            existing.id
        } else {
            providers.add(ProviderEntity(name = b.name, type = type, url = url,
                username = username.takeIf { m3uLogin == null }, password = password.takeIf { m3uLogin == null },
                userAgent = b.userAgent, streamFormat = format, epgOverrideUrls = emptyList(), lastSync = null))
        }
        db.providerDao().setNameStrip(id, b.nameStrip)
        db.providerDao().setCategoryStrip(id, b.categoryStrip)
        db.providerDao().setContentOff(id, b.contentOff) // before the sync below, which follows it
        db.providerDao().setEnabled(id, b.enabled)
        restoreEpgSources(id, b.epgSources)
        if (!mirror || existing?.lastSync == null || existing.contentOff != b.contentOff) providers.syncNow(id, onStage, onProgress)
        return id to db.withTransaction {
            if (mirror) {
                db.favouriteDao().deleteForProvider(id)
                if (b.watchlist != null) db.watchlistDao().clear(id)
                if (b.lists != null) db.titleListDao().clear(id)
                db.customGroupDao().deleteForProvider(id)
                db.channelDao().clearSortOrders(id)
                db.channelDao().clearUserEdits(id) // hidden, renamed, numbers, offsets, locks, hand merges: the master's replace them
                db.epgDao().deleteManualLinks(id)
                // shortcut: a logo the master drops stays on followers (theirs may be a file on that box), clear it by hand there.
            }
            applyUserData(id, b, mirror)
        }
    }

    /** Sources kept by URL keep their id (and imported guide); the rest are added or removed. epgshare01 ones are untouched. */
    private suspend fun restoreEpgSources(id: Long, wanted: List<BEpgSource>) {
        val own = providers.ownEpgUrls(db.providerDao().get(id)!!).iterator()
        val resolved = wanted.sortedBy { it.priority }.mapNotNull { s -> (s.url ?: own.takeIf { it.hasNext() }?.next())?.let { it to s } }
        val current = db.epgDao().sources(id).filter { it.origin == ORIGIN_PLAYLIST }
        current.filter { c -> resolved.none { it.first == c.url } }.forEach { providers.removeEpgSource(it.id) }
        resolved.forEach { (url, s) ->
            val c = current.find { it.url == url }
            if (c != null) db.epgDao().updateSource(c.copy(name = s.name, priority = s.priority, offsetMinutes = s.offsetMinutes))
            else db.epgDao().insertSource(EpgSourceEntity(providerId = id, url = url, priority = s.priority, offsetMinutes = s.offsetMinutes, name = s.name))
        }
    }

    private suspend fun applyUserData(id: Long, b: BPlaylist, mirror: Boolean): RestoreResult {
        var applied = 0
        var skipped = 0
        val cats = db.categoryDao().allKinds(id).associateBy { it.kind.name to it.remoteId }
        db.categoryDao().update(b.categories.mapNotNull { bc ->
            cats[bc.kind to bc.remoteId]?.copy(hidden = bc.hidden, sortOrder = bc.sortOrder, pinned = bc.pinned, parentalLock = bc.parentalLock, customName = bc.customName,
                // A backup from before Sort by: a category with a saved channel order was manual.
                sortBy = org.imdtv.iptvtv.data.db.SortBy.entries.find { it.name == bc.sortBy }
                    ?: if (b.channelOrder.any { it.category == bc.remoteId } && bc.kind == Kind.LIVE.name) org.imdtv.iptvtv.data.db.SortBy.MANUAL else org.imdtv.iptvtv.data.db.SortBy.PLAYLIST)
        })
        b.categories.forEach { if (cats.containsKey(it.kind to it.remoteId)) applied++ else skipped++ }

        val channels = db.channelDao().remoteIds(id).associate { it.remoteId to it.id }
        // Movies and series loaded at most once, and only when a favourite or progress row needs them.
        var movieIds: Map<String, Long>? = null
        var seriesIds: Map<String, Long>? = null
        suspend fun movies() = movieIds ?: db.movieDao().remoteIds(id).associate { it.remoteId to it.id }.also { movieIds = it }
        suspend fun series() = seriesIds ?: db.seriesDao().remoteIds(id).associate { it.remoteId to it.id }.also { seriesIds = it }
        b.channelOrder.forEach { o ->
            if (cats[Kind.LIVE.name to o.category] == null) { skipped += o.channels.size; return@forEach }
            o.channels.forEachIndexed { i, r -> channels[r]?.let { db.channelDao().setSortOrder(it, i); applied++ } ?: skipped++ }
        }
        b.channelNumbers.forEach { n -> channels[n.channel]?.let { db.channelDao().setCustomNumber(it, n.number); applied++ } ?: skipped++ }
        b.lockedChannels.forEach { r -> channels[r]?.let { db.channelDao().setParentalLock(it, true); applied++ } ?: skipped++ }
        channels.let { m -> b.hiddenChannels.mapNotNull(m::get) }.chunked(900).forEach { db.channelDao().setHiddenForIds(it, true) }
        b.hiddenChannels.forEach { if (it in channels) applied++ else skipped++ }
        b.channelEdits.forEach { e -> channels[e.channel]?.let { cid ->
            e.name?.let { db.channelDao().setCustomName(cid, it) }; e.offsetMinutes?.let { db.channelDao().setEpgOffset(cid, it) }
            e.logo?.let { db.channelDao().setCustomLogo(cid, it) }; applied++ } ?: skipped++ }
        if (b.guideLinks.isNotEmpty()) {
            val own = providers.ownEpgUrls(db.providerDao().get(id)!!)
            val sourceIds = db.epgDao().sources(id).associate { it.url to it.id }
            val links = b.guideLinks.mapNotNull { g ->
                val cid = channels[g.channel] ?: return@mapNotNull null
                if (g.xmltvId.isEmpty()) return@mapNotNull EpgLinkEntity.noGuide(cid)
                val url = if (g.source.startsWith("own:")) own.getOrNull(g.source.removePrefix("own:").toIntOrNull() ?: -1) else g.source
                // An open-source guide the follower hasn't listed yet: picked up by a later sync.
                sourceIds[url]?.let { EpgLinkEntity(cid, it, g.xmltvId, manual = true) }
            }
            db.epgDao().upsertLinks(links); applied += links.size; skipped += b.guideLinks.size - links.size
        }
        b.merges.groupBy { it.head }.forEach { (head, ms) ->
            val into = channels[head]
            val members = ms.mapNotNull { channels[it.member] }
            if (into == null) skipped += ms.size else { db.channelDao().setMergedInto(members, into, false); applied += members.size; skipped += ms.size - members.size }
        }
        db.channelDao().refreshMergeHeads(id) // merges above, or hand merges a mirror cleared
        db.providerDao().setMergeOn(id, b.mergeOn)
        db.providerDao().setCatchUpOffset(id, b.catchUpOffsetMinutes)

        val groups = db.customGroupDao().observe(id).first().associateBy { it.name }
        b.groups.sortedBy { it.sortOrder }.forEach { g ->
            // Every member gone from the playlist: don't make an empty group (one saved empty is restored).
            if (g.channels.isNotEmpty() && g.channels.none { it in channels } && g.name !in groups) { skipped += g.channels.size; return@forEach }
            val gid = groups[g.name]?.id ?: db.customGroupDao().create(id, g.name)
            org.imdtv.iptvtv.data.db.GroupPlacement.entries.find { it.name == g.placement }?.let { db.customGroupDao().setPlacement(gid, it) }
            // From before Sort by: your categories were always in their own order.
            db.customGroupDao().setSortBy(gid, org.imdtv.iptvtv.data.db.SortBy.entries.find { it.name == g.sortBy } ?: org.imdtv.iptvtv.data.db.SortBy.MANUAL)
            g.channels.forEach { r -> channels[r]?.let { db.customGroupDao().addChannel(gid, it); applied++ } ?: skipped++ }
        }

        val byKind = b.favourites.groupBy { it.kind }
        val now = System.currentTimeMillis()
        var n = 0
        byKind.forEach { (kindName, favs) ->
            val kind = Kind.entries.find { it.name == kindName }
            val ids: Map<String, Long> = when (kind) {
                Kind.LIVE -> channels
                Kind.MOVIE -> movies()
                Kind.SERIES -> series()
                null -> emptyMap()
            }
            favs.forEach { f ->
                val item = ids[f.remoteId]
                if (kind != null && item != null) { db.favouriteDao().add(FavouriteEntity(id, kind, item, now - n++)); applied++ } else skipped++
            }
        }

        b.watchlist?.forEach { f ->
            val kind = Kind.entries.find { it.name == f.kind }?.takeIf { it != Kind.LIVE }
            val item = kind?.let { (if (it == Kind.MOVIE) movies() else series())[f.remoteId] }
            if (kind != null && item != null) { db.watchlistDao().add(listOf(org.imdtv.iptvtv.data.db.WatchlistEntity(id, kind, item, now - n++))); applied++ } else skipped++
        }

        b.lists?.forEach { l ->
            val listId = db.titleListDao().named(l.name)
            l.items.forEach { f ->
                val kind = Kind.entries.find { it.name == f.kind }?.takeIf { it != Kind.LIVE }
                val item = kind?.let { (if (it == Kind.MOVIE) movies() else series())[f.remoteId] }
                if (kind != null && item != null) { db.titleListDao().add(listOf(org.imdtv.iptvtv.data.db.TitleListItemEntity(listId, id, kind, item, now - n++))); applied++ } else skipped++
            }
        }

        if (b.progress.isNotEmpty()) {
            val found = putProgress(id, b.progress, newerOnly = mirror) { kind, remote -> (if (kind == Kind.MOVIE) movies() else series())[remote] }
            applied += found; skipped += b.progress.size - found
        }
        return RestoreResult(applied, skipped)
    }

    suspend fun restoreSettings(s: BSettings) {
        val kids = db.profileDao().all().any { it.kids }
        settings.update { s.toAppSettings(it.lastLiveChannelId).copy(backupFolder = it.backupFolder, recordUsbPath = it.recordUsbPath, downloadTo = it.downloadTo, smbPassword = it.smbPassword)
            // A kids profile here is locked with the PIN here: settings without one mustn't open it.
            .let { new -> if (new.parentalPin == null && kids) new.copy(parentalOn = it.parentalOn, parentalPin = it.parentalPin, parentalWord = it.parentalWord) else new } }
        // Merging follows the restored settings; a mirror skips the playlist sync that would have run it (#22).
        val m = settings.settings.first()
        val opts = org.imdtv.iptvtv.data.repo.MergeOptions(m.mergeChannels, m.mergeAcross, m.mergeBy == org.imdtv.iptvtv.data.settings.MergeBy.RESOLUTION)
        db.providerDao().ids().forEach { org.imdtv.iptvtv.data.repo.ChannelMerge.applyAuto(db, it, opts) }
    }
}
