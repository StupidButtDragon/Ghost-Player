package org.imdtv.iptvtv.data.repo

import org.imdtv.iptvtv.data.catalogue.channelStrip
import org.imdtv.iptvtv.data.catalogue.detectCountry
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.ChannelEntity
import org.imdtv.iptvtv.data.settings.AppSettings

// Say nothing about which channel it is.
private val ASIDE = setOf("vip", "backup", "alt", "hq", "lq", "h265", "h264", "50fps", "60fps")
// The same name on two playlists, or on two days, is another programme altogether.
private val EVENT = Regex("""\b(ppv|events?|vs?|versus)\b""")
private val COUNTRY_TAG = Regex("""^\W*([A-Za-z]{2,3})\W+(.+)$""")

/** What copies of a channel share: [mergeKey] without the country in front ("UK: BBC One HD", "BBC One FHD"). Empty = has no copies. */
internal fun copyKey(name: String, strip: List<String> = emptyList()): String {
    val bare = COUNTRY_TAG.find(plain(name))?.takeIf { detectCountry(it.groupValues[1].uppercase() + ": x") != null && detectCountry(name) != null }?.groupValues?.get(2) ?: name
    val key = mergeKey(bare, strip)
    val words = key.split(' ').filter { it !in ASIDE }
    return if (EVENT.containsMatchIn(key) || words.none { w -> w.any(Char::isLetter) }) "" else words.joinToString(" ")
}

/** Automatic Backup Channel (idea from VesperTV): other copies of a channel that won't play, though they aren't merged with it. */
object BackupChannels {
    /** The next copy of [ch] to try, leaving out [tried]: its own playlist's first, best quality first. [elsewhere]: only other playlists' (its own server doesn't answer). */
    suspend fun next(db: AppDatabase, ch: ChannelEntity, tried: Set<Long>, elsewhere: Boolean, s: AppSettings): ChannelEntity? {
        val providers = db.providerDao().all().associateBy { it.id }
        fun strip(p: Long) = channelStrip(providers[p]?.nameStrip, s.removeNameSymbols, s.capitaliseNames)
        val key = copyKey(ch.name, strip(ch.providerId)).ifEmpty { return null }
        // The longest word narrows it down in the database; "one" may be written "1", so number words don't.
        val word = key.split(' ').filter { w -> w.all { it in 'a'..'z' } }.maxByOrNull { it.length } ?: return null
        val country = detectCountry(ch.name)
        return db.channelDao().copies(ch.providerId, ch.id, word)
            .filter { c -> c.id !in tried && c.mergedInto != ch.id && !(elsewhere && c.providerId == ch.providerId) && copyKey(c.name, strip(c.providerId)) == key &&
                detectCountry(c.name).let { it == null || country == null || it == country } }
            .distinctBy { it.streamUrl }.filter { it.streamUrl != ch.streamUrl }
            .sortedWith(compareBy({ it.providerId != ch.providerId }, { -qualityRank(it.name) }, { it.id })).firstOrNull()
    }
}
