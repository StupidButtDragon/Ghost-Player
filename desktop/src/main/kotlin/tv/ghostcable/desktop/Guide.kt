package tv.ghostcable.desktop

import org.imdtv.iptvtv.data.db.NameRuleEntity
import org.imdtv.iptvtv.data.db.NameRuleType
import org.imdtv.iptvtv.data.epg.BuiltinRule
import org.imdtv.iptvtv.data.epg.NameNormaliser
import org.imdtv.iptvtv.data.epg.XmltvParser
import org.imdtv.iptvtv.data.model.Channel
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

class Programme(val start: Long, val stop: Long, val title: String, val about: String?)

/** The TV guide, by channel id ([Channel.remoteId]), each in time order without overlaps. */
class Guide(private val of: Map<String, List<Programme>>) {
    val channels get() = of.size
    fun day(channel: Channel): List<Programme> = of[channel.remoteId].orEmpty()
    fun at(channel: Channel, time: Long): Programme? = day(channel).let { l ->
        val i = l.binarySearchBy(time) { it.start }.let { if (it >= 0) it else -it - 2 }
        l.getOrNull(i)?.takeIf { time < it.stop }
    }
    fun next(channel: Channel, time: Long): Programme? = day(channel).let { l ->
        val i = l.binarySearchBy(time) { it.start }.let { if (it >= 0) it + 1 else -it - 1 }
        l.getOrNull(i)
    }
}

private const val HOUR = 3_600_000L

/** The Android app's own clean-up rules, so "UK: Sky News HD" finds "Sky News" in the guide. */
private val names = NameNormaliser(BuiltinRule.entries.mapIndexed { i, r -> NameRuleEntity(NameRuleType.BUILTIN, r.name, order = i) })

/**
 * Reads XMLTV guides for [channels]: a channel is found by its guide id, else by its name when the guide has one channel of that name.
 * Earlier [guides] come first. Only what's on from 3 hours ago to 2 days ahead is kept, and the days a channel's catch-up goes back, at most a week.
 */
fun readGuides(guides: List<() -> InputStream>, channels: List<Channel>, now: Long = System.currentTimeMillis()): Guide {
    val to = now + 48 * HOUR
    fun back(l: List<Channel>) = now - maxOf(3L, (l.maxOf { it.archiveDays ?: 0 }).coerceAtMost(7) * 24L) * HOUR
    val byId = channels.filter { !it.tvgId.isNullOrBlank() }.groupBy { it.tvgId!!.trim().lowercase() }
    val byName = channels.groupBy { names.normalise(it.name) }
    val found = HashMap<String, List<Programme>>()
    for (open in guides) {
        val wanted = HashMap<String, Long>().apply { byId.forEach { (id, l) -> put(id, back(l)) } } // from when
        val named = HashMap<String, MutableSet<String>>() // a name -> the guide's ids for it
        val lists = HashMap<String, ArrayList<Programme>>()
        val texts = HashMap<String, String>() // repeats share one copy
        try {
            maybeUnzip(open()).use { input ->
                XmltvParser().parse(input, onChannel = { c ->
                    val id = c.id.lowercase()
                    for (n in c.displayNames) names.normalise(n).let { if (it in byName) { named.getOrPut(it) { HashSet() } += id; wanted.merge(id, back(byName.getValue(it)), ::minOf) } }
                }, onProgramme = { p ->
                    val id = p.channelId.lowercase()
                    if (p.start < to && p.stop > p.start && p.stop > (wanted[id] ?: Long.MAX_VALUE)) lists.getOrPut(id) { ArrayList() } +=
                        Programme(p.start, p.stop, texts.getOrPut(p.title) { p.title }, p.desc?.take(600)?.let { d -> texts.getOrPut(d) { d } })
                })
            }
        } catch (e: org.xmlpull.v1.XmlPullParserException) { log("Guide cut short, using what arrived: ${e.message?.take(120)}") }
        val tidy = lists.mapValues { (_, l) -> inOrder(l) }
        for ((id, l) in tidy) byId[id]?.forEach { found.putIfAbsent(it.remoteId, l) }
        for ((name, ids) in named) ids.filter { it in tidy }.singleOrNull()?.let { id -> byName.getValue(name).forEach { found.putIfAbsent(it.remoteId, tidy.getValue(id)) } }
    }
    return Guide(found)
}

/** Sorted, repeats dropped, and each cut where the next begins. */
internal fun inOrder(l: List<Programme>): List<Programme> {
    val s = l.sortedBy { it.start }.distinctBy { it.start }
    return s.mapIndexed { i, p -> val next = s.getOrNull(i + 1)?.start; if (next != null && next < p.stop) Programme(p.start, next, p.title, p.about) else p }
}

private fun maybeUnzip(raw: InputStream): InputStream {
    val s = BufferedInputStream(raw, 1 shl 16)
    s.mark(2); val zipped = s.read() == 0x1f && s.read() == 0x8b; s.reset()
    return if (zipped) GZIPInputStream(s, 1 shl 16) else s
}
