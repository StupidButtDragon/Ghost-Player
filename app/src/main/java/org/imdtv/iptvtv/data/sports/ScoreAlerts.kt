package org.imdtv.iptvtv.data.sports

/* What changed in a followed team's game between two looks at it. After OwnTV's MatchAlertDiff (github.com/ahXN00/OwnTV, GPL-3.0). */

enum class AlertKind { START, SCORE, END }
/** [side]: who scored. */
data class ScoreAlert(val kind: AlertKind, val game: Game, val side: Side? = null)

/** Every change of the score is news in these; basketball, tennis and the like score too often. */
private val EACH_SCORE = setOf(Sport.FOOTBALL, Sport.HOCKEY, Sport.AMERICAN_FOOTBALL, Sport.BASEBALL, Sport.RUGBY, Sport.RUGBY_LEAGUE)

/** [before] null: the first look, which says nothing (the app was opened mid-game). A score going down is a correction, not news. */
fun scoreAlerts(before: Game?, now: Game, spoilerFree: Boolean = false): List<ScoreAlert> = buildList {
    if (before == null || now.race != null) return@buildList
    if (before.state == GameState.PRE && now.state == GameState.IN) add(ScoreAlert(AlertKind.START, now))
    if (spoilerFree) return@buildList
    if (now.league.sport in EACH_SCORE && now.state != GameState.PRE) for ((old, new) in listOf(before.home to now.home, before.away to now.away)) {
        val was = old.shortScore.toIntOrNull() ?: if (before.state == GameState.PRE) 0 else continue
        if ((new.shortScore.toIntOrNull() ?: continue) > was) add(ScoreAlert(AlertKind.SCORE, now, new))
    }
    if (before.state == GameState.IN && now.state == GameState.POST) add(ScoreAlert(AlertKind.END, now))
}
