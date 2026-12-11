package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.SportsLiveItem

/** MD3 (#1219): the word a game reads on every surface. Its text stays with [GameStatusStrings]. */
enum class LabelWord { LIVE, PROBABLY_LIVE, CHECKING, SCHEDULED, FINAL, PROBABLY_ENDED, OFF_WORD, NONE }

/** RED: red dot, light-red text, red row fill; GREY: muted, no dot; PLAIN: normal text, no dot; ENDED: the ended style. */
enum class LabelTone { RED, GREY, PLAIN, ENDED }

/**
 * MD3 (#1219, #1252): how one game reads, the same on Classic, Home, the panel, the timeline, the alerts and the day view.
 * [counted]: in "LIVE N"; [liveLane]: drawn in the LIVE lane. No score field: whether a score shows stays with the chip
 * ([com.nuvio.tv.core.sportslive.scores.ScoreChips.of], spoiler mode applied), never with the label.
 */
data class GameLabel(val word: LabelWord, val tone: LabelTone, val counted: Boolean, val liveLane: Boolean)

/**
 * [status]'s label under [scoresMode]. Red, counted and LIVE only when ESPN confirms it in play ([confirmedLive]): a wrong
 * LIVE is worse than none. Under Scores Off (nothing is ever checked) an unconfirmed game stays in the LIVE lane in plain
 * text (owner Q1, 2026-12-10), never greyed or demoted, never counted.
 */
fun gameLabelOf(status: GameStatus, scoresMode: ScoresMode? = null): GameLabel {
    val off = scoresMode == ScoresMode.OFF
    return when (status) {
        is GameStatus.Live -> if (status.confirmedLive) {
            GameLabel(LabelWord.LIVE, LabelTone.RED, counted = true, liveLane = true)
        } else {
            unconfirmed(off)
        }
        is GameStatus.ProbablyLive -> unconfirmed(off)
        is GameStatus.Checking -> GameLabel(LabelWord.CHECKING, LabelTone.PLAIN, counted = false, liveLane = false)
        is GameStatus.StartingSoon, is GameStatus.Upcoming -> GameLabel(LabelWord.SCHEDULED, LabelTone.PLAIN, counted = false, liveLane = false)
        is GameStatus.Final -> GameLabel(LabelWord.FINAL, LabelTone.ENDED, counted = false, liveLane = false)
        is GameStatus.JustEnded ->
            GameLabel(if (status.estimate) LabelWord.PROBABLY_ENDED else LabelWord.FINAL, LabelTone.ENDED, counted = false, liveLane = false)
        // A delay after play started keeps its LIVE lane, drawn plain and not counted (design B5).
        is GameStatus.Postponed -> GameLabel(LabelWord.OFF_WORD, LabelTone.PLAIN, counted = false, liveLane = status.mayResume && status.wasIn)
        GameStatus.Channel -> GameLabel(LabelWord.NONE, LabelTone.PLAIN, counted = false, liveLane = false)
    }
}

private fun unconfirmed(off: Boolean): GameLabel =
    GameLabel(LabelWord.PROBABLY_LIVE, if (off) LabelTone.PLAIN else LabelTone.GREY, counted = false, liveLane = off)

/**
 * MD3 (design B3): a Probably live game whose feed has not answered yet this visit ([awaiting]) reads [GameStatus.Checking],
 * whatever lane it sits in; every other status as it is. Read on every build, never stored.
 */
fun awaitingAs(status: GameStatus, awaiting: Boolean): GameStatus =
    if (awaiting && status is GameStatus.ProbablyLive) GameStatus.Checking(status.startMs) else status

/**
 * I2 (#1265): what a row not answered yet this visit reads (a saved row, or a score kept from before the app closed): every
 * status that claims the game is on, over or off ([GameStatus.Live], [GameStatus.ProbablyLive], [GameStatus.Final],
 * [GameStatus.JustEnded], [GameStatus.Postponed]) reads [GameStatus.Checking] at its start (ESPN's when it has one, else
 * [startMs], the listing's timed start); a schedule status (Starting soon, Upcoming), a channel or Checking reads as it is:
 * they only read the start. Read on every build, never stored. A wrong LIVE or a result from old data is worse than none.
 */
fun savedAs(status: GameStatus, startMs: Long? = null): GameStatus {
    fun timed(event: ScoreSnapshot?): Long? = event?.takeIf { it.timeValid }?.startMs ?: startMs
    return when (status) {
        is GameStatus.Live -> GameStatus.Checking(timed(status.event))
        is GameStatus.ProbablyLive -> GameStatus.Checking(status.startMs ?: startMs)
        is GameStatus.Final -> GameStatus.Checking(timed(status.event))
        is GameStatus.JustEnded -> GameStatus.Checking(timed(status.ended.event))
        is GameStatus.Postponed -> GameStatus.Checking(startMs)
        is GameStatus.StartingSoon, is GameStatus.Upcoming, is GameStatus.Checking, GameStatus.Channel -> status
    }
}

/**
 * MD3 (#1219): a classic [item]'s label from its [snapshot] (no truth pass), through [GameStatus.of]: the one read Classic,
 * Home, the alerts and the dual picker share, so a game never reads red on one and Probably live on another.
 */
fun classicLabelOf(item: SportsLiveItem, snapshot: ScoreSnapshot?, nowMs: Long, scoresMode: ScoresMode? = null): GameLabel =
    gameLabelOf(GameStatus.of(item, snapshot, null, nowMs), scoresMode)

/**
 * MD3 (#1219, review B3): a classic card listed live that Home draws "Probably live": its label is Probably live (no ESPN
 * game, or ESPN's reading UNKNOWN), or its start is still ahead with no ESPN reading (listed live, so never red, never a
 * start ESPN did not give).
 */
fun classicProbablyLive(item: SportsLiveItem, snapshot: ScoreSnapshot?, nowMs: Long): Boolean {
    if (!item.isLive || item.isChannel) return false
    val word = classicLabelOf(item, snapshot, nowMs).word
    return word == LabelWord.PROBABLY_LIVE ||
        (word == LabelWord.SCHEDULED && ScoreChips.matchedEvent(item, snapshot)?.state != ScoreState.PRE)
}
