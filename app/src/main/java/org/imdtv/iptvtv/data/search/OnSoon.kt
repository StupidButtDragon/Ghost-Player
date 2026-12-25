package org.imdtv.iptvtv.data.search

import androidx.annotation.StringRes
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.repo.Genre
import org.imdtv.iptvtv.data.sports.isSportsChannel
import org.imdtv.iptvtv.data.sports.sportOf

/** On Soon's rows, in the order they show. */
enum class SoonKind(@get:StringRes val titleRes: Int) {
    SPORT(R.string.soon_sport), MOVIES(R.string.soon_movies), SHOWS(R.string.soon_shows), KIDS(R.string.soon_kids),
    NEWS(R.string.soon_news), DOCS(R.string.soon_docs), MUSIC(R.string.soon_music), OTHER(R.string.soon_other),
}

/** One programme, on the best of the channels showing it at that time; [also]: how many more show it. */
data class SoonHit(val hit: GuideHit, val also: Int = 0)
data class SoonRow(val kind: SoonKind, val hits: List<SoonHit>)

/** Started this long ago at most, or starting within that long. */
const val SOON_BACK_MS = 30 * 60_000L
const val SOON_AHEAD_MS = 2 * 3_600_000L
private const val SHORTEST_MS = 10 * 60_000L // jingles, weather, "closedown"

private val NEWS_WORDS = setOf("news", "noticias", "noticiero", "nachrichten", "tagesschau", "nieuws", "journaal", "telejournal", "telegiornale", "notícias", "nyheter", "wiadomości", "ştiri", "știri", "haberler", "ειδήσεις", "headlines")
private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

/** Where a programme goes: sport by its title or a sports channel, else by its channel's [genre]; news on a general channel by its title. */
fun soonKind(title: String, channel: String, genre: Genre?, usa: Boolean = false): SoonKind = when {
    genre == Genre.SPORTS || isSportsChannel(channel) || genre != Genre.KIDS && genre != Genre.MOVIES && sportOf(title, false, usa) != null -> SoonKind.SPORT
    genre == Genre.MOVIES -> SoonKind.MOVIES
    genre == Genre.KIDS -> SoonKind.KIDS
    genre == Genre.NEWS || (genre == null || genre == Genre.ENTERTAINMENT) && title.lowercase().split(SPLIT).any { it in NEWS_WORDS } -> SoonKind.NEWS
    genre == Genre.DOCUMENTARIES -> SoonKind.DOCS
    genre == Genre.MUSIC -> SoonKind.MUSIC
    genre == Genre.ENTERTAINMENT -> SoonKind.SHOWS
    else -> SoonKind.OTHER
}

/** Just started or about to at [now], and long enough to be a programme. */
fun isSoon(h: GuideHit, now: Long): Boolean = h.p.start > now - SOON_BACK_MS && h.p.start <= now + SOON_AHEAD_MS && h.p.stop > now && h.p.stop - h.p.start >= SHORTEST_MS

/**
 * [hits] (best-ranked channel first) as rows, soonest first; the same title at the same time on several channels is one card.
 * A row holds [cap]: channels from the TV's own country, or none known ([home]), are kept before others.
 */
fun soonRows(hits: List<GuideHit>, now: Long, genre: (Long) -> Genre?, home: (Long) -> Boolean = { true }, usa: Boolean = false, cap: Int = 60): List<SoonRow> =
    hits.asSequence().filter { isSoon(it, now) }
        .groupBy { foldForSearch(it.p.title) to it.p.start }.values
        .map { same -> SoonHit(same.firstOrNull { home(it.ch.id) } ?: same.first(), same.distinctBy { it.ch.id }.size - 1) }
        .groupBy { soonKind(it.hit.p.title, it.hit.ch.name, genre(it.hit.ch.id), usa) }
        .map { (kind, l) -> SoonRow(kind, l.sortedBy { !home(it.hit.ch.id) }.take(cap).sortedBy { it.hit.p.start }) }
        .sortedBy { it.kind }
