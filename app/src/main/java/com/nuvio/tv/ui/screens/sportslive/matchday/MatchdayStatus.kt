package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.ScoreboardScores
import com.nuvio.tv.ui.screens.sportslive.agendaTimeText
import com.nuvio.tv.ui.screens.sportslive.scoreboardScoresOf
import com.nuvio.tv.ui.screens.sportslive.scoreboardStatusLines

/** A Matchday card's status: [word], the muted [detail] under it, the [score] in the card's team order. [live]: the red badge. */
internal data class MatchdayStatus(
    val word: String,
    val detail: String? = null,
    val score: ScoreboardScores.Shown? = null,
    val live: Boolean = false
)

/**
 * [game]'s status by its tier (M3, #322): only [MatchdayTier.LIVE] reads LIVE or has a score, unlike [scoreboardStatusLines],
 * which reads LIVE for a game only its addon lists live. [ended] is the word of a game that ended on screen, [kickoff] words
 * a start still ahead (null: none known). [watching]: the word for a game a player of ours is playing now, whose score and clock
 * are withheld on purpose (the picture runs behind, live.20 Q18); null when it is not.
 */
internal fun matchdayStatusOf(
    game: MatchdayGame,
    strings: GameStatusStrings,
    ended: String,
    kickoff: String?,
    nowMs: Long,
    watching: String? = null
): MatchdayStatus {
    val row = game.row
    val status = row.status
    // #468: a delay reads ESPN's word in every mode, never Probably live.
    val delay = (status as? GameStatus.Postponed)?.let { strings.chip.offWord(it.text, strings.postponed) }
    return when (game.tier) {
        MatchdayTier.LIVE -> liveStatus(row, strings, nowMs, watching)
        MatchdayTier.PROBABLY_LIVE -> when {
            delay != null -> MatchdayStatus(delay)
            status is GameStatus.Checking || row.awaitingScore -> MatchdayStatus(startText(row, strings, nowMs) ?: strings.checkingScore)
            // MD2 (#1104): the game a player of ours plays reads Watching (as tier LIVE does), not Probably live.
            else -> MatchdayStatus(watching ?: strings.probablyLive, startText(row, strings, nowMs) ?: strings.noStartTime)
        }
        MatchdayTier.SOON -> if (delay != null) MatchdayStatus(delay, kickoff) else soonStatus(row, strings, kickoff, nowMs)
        MatchdayTier.ENDED ->
            MatchdayStatus(if ((status as? GameStatus.JustEnded)?.estimate == true) strings.probablyEnded else ended)
        // #986: a game called off keeps its card, with ESPN's word (never a score, never LIVE).
        MatchdayTier.CALLED_OFF, MatchdayTier.OUT -> MatchdayStatus(delay ?: strings.postponed)
    }
}

/**
 * A game still to come: its start and the countdown, read from the status's own start now (a row is not rebuilt each minute).
 * Past its start a held layout keeps the card; "Started 8:30 PM" says so in place of a blank "in N min" line (#1029).
 */
private fun soonStatus(row: ScoreboardRow, strings: GameStatusStrings, kickoff: String?, nowMs: Long): MatchdayStatus {
    val status = row.status as? GameStatus.StartingSoon
    val countdown = GameStatusText.countdown(if (status != null) GameStatus.startsIn(status.startMs, nowMs) else row.startsIn, strings)
    if (status != null && countdown == null && kickoff != null) return MatchdayStatus(String.format(strings.startedAt, kickoff))
    return MatchdayStatus(kickoff ?: strings.noStartTime, countdown)
}

/**
 * A confirmed game: LIVE, with its clock and score only when its chip shows them (hidden or protected: "Score hidden"). A game
 * with neither says why (#1027): [watching] while a player of ours plays it, else "No score yet"; never a bare LIVE.
 */
private fun liveStatus(row: ScoreboardRow, strings: GameStatusStrings, nowMs: Long, watching: String?): MatchdayStatus {
    // An event with no score feed by nature (F1, golf, a fight) has no score to wait for: LIVE and its start time (#331, owner 2026-12-09).
    if (matchdayNoScoreEvent(row)) return MatchdayStatus(strings.live, startText(row, strings, nowMs) ?: strings.noStartTime, live = true)
    val scores = scoreboardScoresOf(row.chip)
    if (scores is ScoreboardScores.Hidden) return MatchdayStatus(strings.live, strings.chip.hidden, live = true)
    // Classic's clock and period; with no chip its lines may word a start instead.
    val lines = if (row.chip == null) null else scoreboardStatusLines(row, strings, kickoff = null, nowMs = nowMs).takeIf { it.live }
    val clock = lines?.primary?.takeIf { it != strings.live }
    // A live tennis match draws its set columns from the row (#989), so it never says "No score yet" above them (#1058 F4).
    if (scores !is ScoreboardScores.Shown && clock == null && row.tennis == null) return MatchdayStatus(strings.live, watching ?: strings.listedLive, live = true)
    val period = lines?.secondary
    val clockDetail = if (clock != null && period != null) String.format(strings.clockPeriod, clock, period) else clock
    // A tennis match words its score as every surface does, "Sets 0-0 · Games 0-3", so the card never shows one number two ways (#1215).
    val tennisScore = (scores as? ScoreboardScores.Shown)?.takeIf { it.score.sets }?.text(strings.chip)
    val detail = listOfNotNull(clockDetail, tennisScore).joinToString(" · ").ifEmpty { null }
    return MatchdayStatus(strings.live, detail, scores as? ScoreboardScores.Shown, live = true)
}

/** The sports whose events have no score by nature (a race, a tournament, a fight): decided from the game identity's sport, never from a missing score (#331). */
private val NO_SCORE_SPORTS = setOf(
    SportsLiveSportKind.MOTORSPORT, SportsLiveSportKind.GOLF, SportsLiveSportKind.MMA, SportsLiveSportKind.BOXING
)

/** [row] is such an event: its card has no crest boxes and no score slot, a sport icon instead, and live it never says "No score yet" (#331). */
internal fun matchdayNoScoreEvent(row: ScoreboardRow): Boolean = row.sportTag in NO_SCORE_SPORTS

/** The art whose crests a card or the stage looks up: none for a no-score event, so it asks for no crest pair it never draws (#1158). */
internal fun matchdayLogoArt(row: ScoreboardRow): GameArt? = row.art.takeUnless { matchdayNoScoreEvent(row) }

/** "Started 2:00 PM" ("Starts" while ahead) by the start its status trusts, else the card's own; null with no time of day. */
private fun startText(row: ScoreboardRow, strings: GameStatusStrings, nowMs: Long): String? {
    val start = when (val status = row.status) {
        is GameStatus.ProbablyLive -> status.startMs
        is GameStatus.Checking -> status.startMs
        else -> row.art?.let { art -> art.startMs?.takeIf { art.hasTimeOfDay } } ?: row.item.startMs?.takeIf { row.item.startHasTimeOfDay }
    } ?: return null
    return String.format(if (start > nowMs) strings.startsAt else strings.startedAt, agendaTimeText(start))
}

/** A live tennis match's set columns in the card's team order: [first] and [second] games per set, [servingFirst] the server. */
internal data class MatchdaySets(val first: List<Int>, val second: List<Int>, val servingFirst: Boolean?)

/**
 * The set columns to draw on [game]'s card (#989): only for a confirmed live match whose chip shows the score. The row has none
 * under Hide before the reveal or for a protected game, and a hidden chip is refused again here, so none is ever drawn then.
 */
internal fun matchdayTennisOf(game: MatchdayGame): MatchdaySets? {
    val columns = game.row.tennis ?: return null
    if (game.tier != MatchdayTier.LIVE || scoreboardScoresOf(game.row.chip) is ScoreboardScores.Hidden) return null
    return MatchdaySets(columns.first, columns.second, columns.servingFirst)
}
