package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.scores.ChipScore

/** A Matchday card's status: [word], the muted [detail] under it, the [score] in the card's team order. [live]: the red badge. */
internal data class MatchdayStatus(val word: String, val detail: String? = null, val score: ChipScore? = null, val live: Boolean = false)

internal fun matchdayStatusOf(game: MatchdayGame, strings: GameStatusStrings, ended: String, kickoff: String?, nowMs: Long): MatchdayStatus =
    MatchdayStatus("")
