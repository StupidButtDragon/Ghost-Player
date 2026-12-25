package org.imdtv.iptvtv.data.sports

import org.imdtv.iptvtv.data.repo.GuideProgramme

private val VS = Regex("""\s+(?:v|vs\.?|versus|gegen|contre|contra|x|@)\s+""", RegexOption.IGNORE_CASE)
private val DASH = Regex("""\s+[-–—]\s+""")
private val BEFORE = Regex("""^.*(?:[:|•]|\s[-–—]\s)\s*""")
private val AFTER = Regex("""\s*(?:[|(\[•,:]|\s[-–—]\s|\s(?:live|highlights)\b).*$""", RegexOption.IGNORE_CASE)
private val LIVE = Regex("""^\W*live\b\W*""", RegexOption.IGNORE_CASE)
private val OVER = Regex("""\b(highlights?|review|replay|classics?|preview|reaction)\b""", RegexOption.IGNORE_CASE)

/** The two sides a programme or channel name puts against each other ("Premier League: Arsenal v Chelsea (Matchday 3)"); null = no game. */
fun sidesOf(title: String): Pair<String, String>? {
    if (OVER.containsMatchIn(title)) return null
    val at = VS.find(title) ?: DASH.findAll(title).singleOrNull() ?: return null
    val home = title.substring(0, at.range.first).replace(BEFORE, "").replace(LIVE, "").trim()
    val away = title.substring(at.range.last + 1).replace(AFTER, "").trim()
    return if (listOf(home, away).all { n -> n.count(Char::isLetter) >= 3 && n.length <= 40 }) home to away else null
}

/**
 * This Game when SportsHub doesn't have it: the game the guide itself names, or null. [channel]: its name; a dash only means a game on a sports
 * channel, and a film called "Batman v Superman" isn't one anywhere else.
 */
fun gameFromGuide(p: GuideProgramme, channel: String): Game? {
    val sport = sportOf(p.title, isSportsChannel(channel))
    if (sport == null && !isSportsChannel(channel)) return null
    val (home, away) = sidesOf(p.title) ?: return null
    // Football whatever it is: the lookup then goes by the two names alone.
    fun side(n: String) = Side(n, n, n, n, null, null)
    return Game("guide:${p.start}:$home:$away", League(Sport.FOOTBALL, "guide", ""), "", null, p.start, GameState.IN, "", side(home), side(away), emptyList())
}
