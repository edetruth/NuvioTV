package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.rowTagOf

/** What OK does on a card (#1002, #998 F5): play, or say that the game ended. */
internal enum class MatchdayOk { PLAY, SAY_ENDED }

/**
 * A game that ended says so instead of playing (nothing to watch). One only estimated to be over (Probably ended) may still be
 * on, so OK plays it as in Classic.
 */
internal fun matchdayOkOf(game: MatchdayGame): MatchdayOk =
    if (game.tier == MatchdayTier.ENDED && (game.row.status as? GameStatus.JustEnded)?.estimate != true) MatchdayOk.SAY_ENDED else MatchdayOk.PLAY

/**
 * A card's small league or sport tag (#1002): Classic's own ([rowTagOf]: ESPN's league, the card's sport, else the sport its
 * text tells), so the two looks never disagree. It names a competition only, never a round, stage or result, and does not
 * depend on the Scores mode; null when none is known.
 */
internal fun matchdayCardTag(row: ScoreboardRow, sportLabel: String?, plainLabel: String?): String? =
    rowTagOf(row, sportLabel, plainLabel).takeIf { it.isNotBlank() }
