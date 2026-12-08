package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.scores.ScoresMode

/** A row of game cards. [tier] names it; a card keeps its shelf when its own tier changes, so draw a card from its own tier. */
internal data class MatchdayShelf(val tier: MatchdayTier, val games: List<MatchdayGame>)

/**
 * The Matchday screen's games: the [stage]'s one game (null: no stage) and the [shelves] under it, none of them empty.
 * [epoch] and [mode]: what it was laid out for ([matchdayLayoutOf]).
 */
internal data class MatchdayLayout(val stage: MatchdayGame?, val shelves: List<MatchdayShelf>, val epoch: Int, val mode: ScoresMode?)

internal fun matchdayLayoutOf(previous: MatchdayLayout?, games: List<MatchdayGame>, epoch: Int, mode: ScoresMode?): MatchdayLayout =
    MatchdayLayout(null, emptyList(), epoch, mode)
