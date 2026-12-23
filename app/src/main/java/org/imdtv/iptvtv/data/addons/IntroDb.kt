package org.imdtv.iptvtv.data.addons

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

// Adapted from OwnTV_Core's skip package (https://github.com/ahXN00/OwnTV_Core), GPL-3.0.

enum class SkipKind(val key: String) { INTRO("intro"), RECAP("recap"), CREDITS("credits") }

/** Settings › Movies & Series › Skip Intro. */
enum class SkipMode { OFF, BUTTON, AUTO }

/** A part of a film or episode worth skipping, in ms. */
data class SkipPart(val kind: SkipKind, val start: Long, val end: Long)

/** A part as the service sends it: no start = from the beginning, no end = to the end. */
data class RawPart(val kind: SkipKind, val start: Long?, val end: Long?)

private const val MIN_PART_MS = 3_000L
private const val END_SLACK_MS = 10_000L

/** TheIntroDB's answer; anything unknown in it is left out. */
internal fun parseParts(body: String): List<RawPart> {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
    fun JsonObject.ms(name: String) = (this[name] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
    return SkipKind.entries.flatMap { k -> (root[k.key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> RawPart(k, o.ms("start_ms"), o.ms("end_ms")) } } }
}

/**
 * The parts to offer, in playing order. Too short a one is how the service says "it has none". Overlapping ones of a kind are joined,
 * and credits over the intro (opening credits timed separately) belong to it, so the same seconds never get two buttons.
 */
fun skipParts(raw: List<RawPart>, durationMs: Long): List<SkipPart> {
    if (durationMs <= 0) return emptyList()
    val clean = raw.map { SkipPart(it.kind, (it.start ?: 0).coerceIn(0, durationMs), (it.end ?: durationMs).coerceIn(0, durationMs)) }.filter { it.end - it.start >= MIN_PART_MS }
    fun joined(k: SkipKind) = clean.filter { it.kind == k }.sortedBy { it.start }.fold(emptyList<SkipPart>()) { out, p ->
        val last = out.lastOrNull()
        if (last != null && p.start <= last.end) out.dropLast(1) + last.copy(end = maxOf(last.end, p.end)) else out + p
    }
    var intros = joined(SkipKind.INTRO)
    val credits = joined(SkipKind.CREDITS).filter { c ->
        val over = intros.find { c.start < durationMs / 2 && c.start < it.end && it.start < c.end } ?: return@filter true
        intros = intros.map { if (it === over) it.copy(start = minOf(it.start, c.start), end = maxOf(it.end, c.end)) else it }
        false
    }
    return (intros + credits + joined(SkipKind.RECAP)).sortedBy { it.start }
}

/** Credits that run to the end of the file: nothing is missed by leaving. */
fun SkipPart.endsFilm(durationMs: Long) = kind == SkipKind.CREDITS && durationMs > 0 && end >= durationMs - END_SLACK_MS

/**
 * Skip times from TheIntroDB (theintrodb.org), which viewers fill in; no key is needed. Its terms want each device to ask for itself
 * and nothing kept for good: answers stay in memory only. What is sent is the title's TMDB number, the season and episode, and its length.
 */
class IntroDb(private val http: OkHttpClient, private val base: HttpUrl = "https://api.theintrodb.org/".toHttpUrl(), private val now: () -> Long = System::currentTimeMillis) {
    private data class Key(val tmdb: Long, val season: Int?, val episode: Int?)
    private val lock = Mutex()
    private val known = object : LinkedHashMap<Key, Pair<List<RawPart>, Long>>(64, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Key, Pair<List<RawPart>, Long>>?) = size > 200
    }
    /** Too many asks: none before this. */
    private var waitUntil = 0L

    /** Never throws: no answer is no parts. */
    suspend fun parts(tmdb: Long, season: Int?, episode: Int?, durationMs: Long): List<SkipPart> = lock.withLock {
        val key = Key(tmdb, season, episode)
        known[key]?.let { (raw, at) -> if (raw.isNotEmpty() || now() - at < MISS_MS) return@withLock skipParts(raw, durationMs) }
        if (now() < waitUntil) return@withLock emptyList()
        val url = base.newBuilder().addPathSegments("v4/media").addQueryParameter("tmdb_id", "$tmdb").apply {
            if (season != null && episode != null) { addQueryParameter("season", "$season"); addQueryParameter("episode", "$episode") }
            addQueryParameter("duration_ms", "$durationMs")
        }.build()
        val raw = try {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(url).header("User-Agent", "GhostCableTV").header("Accept", "application/json").build()).execute().use { r ->
                    when {
                        r.isSuccessful -> parseParts(r.body?.string().orEmpty())
                        r.code == 404 -> emptyList()
                        r.code == 429 -> null.also {
                            val s = listOf("X-RateLimit-Reset", "X-UsageLimit-Reset", "X-UsageLimit-SpecificMedia-Reset").mapNotNull { h -> r.header(h)?.toLongOrNull() }.maxOrNull() ?: 0
                            waitUntil = now() + maxOf(s * 1000, 60_000)
                        }
                        else -> null
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            android.util.Log.i("IptvSkip", "No skip times: ${e.javaClass.simpleName}"); null
        } ?: return@withLock emptyList()
        known[key] = raw to now()
        skipParts(raw, durationMs)
    }

    private companion object { const val MISS_MS = 30 * 60_000L }
}
