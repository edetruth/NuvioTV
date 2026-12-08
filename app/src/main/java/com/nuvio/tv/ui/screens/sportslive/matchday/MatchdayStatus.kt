package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.scores.ScoreChip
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
            else -> MatchdayStatus(strings.probablyLive, startText(row, strings, nowMs) ?: strings.noStartTime)
        }
        MatchdayTier.SOON ->
            if (delay != null) MatchdayStatus(delay, kickoff)
            else MatchdayStatus(kickoff ?: strings.noStartTime, GameStatusText.countdown(row.startsIn, strings))
        MatchdayTier.ENDED ->
            MatchdayStatus(if ((status as? GameStatus.JustEnded)?.estimate == true) strings.probablyEnded else ended)
        // #986: a game called off keeps its card, with ESPN's word (never a score, never LIVE).
        MatchdayTier.CALLED_OFF, MatchdayTier.OUT -> MatchdayStatus(delay ?: strings.postponed)
    }
}

/**
 * A confirmed game: LIVE, with its clock and score only when its chip shows them (hidden or protected: "Score hidden"). A game
 * with neither says why (#1027): [watching] while a player of ours plays it, else "No score yet"; never a bare LIVE.
 */
private fun liveStatus(row: ScoreboardRow, strings: GameStatusStrings, nowMs: Long, watching: String?): MatchdayStatus {
    val scores = scoreboardScoresOf(row.chip)
    if (scores is ScoreboardScores.Hidden) return MatchdayStatus(strings.live, strings.chip.hidden, live = true)
    if (scores is ScoreboardScores.None && (row.chip as? ScoreChip.Live)?.clock == null) {
        return MatchdayStatus(strings.live, watching ?: strings.listedLive, live = true)
    }
    // Classic's clock and period; with no chip its lines may word a start instead.
    val lines = if (row.chip == null) null else scoreboardStatusLines(row, strings, kickoff = null, nowMs = nowMs).takeIf { it.live }
    val clock = lines?.primary?.takeIf { it != strings.live }
    val period = lines?.secondary
    val detail = if (clock != null && period != null) String.format(strings.clockPeriod, clock, period) else clock
    return MatchdayStatus(strings.live, detail, scores as? ScoreboardScores.Shown, live = true)
}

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
