package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus

/** What OK does on a card (#1002, #998 F5): play, or say that the game ended. */
internal enum class MatchdayOk { PLAY, SAY_ENDED }

/**
 * A game that ended says so instead of playing (nothing to watch). One only estimated to be over (Probably ended) may still be
 * on, so OK plays it as in Classic.
 */
internal fun matchdayOkOf(game: MatchdayGame): MatchdayOk =
    if (game.tier == MatchdayTier.ENDED && (game.row.status as? GameStatus.JustEnded)?.estimate != true) MatchdayOk.SAY_ENDED else MatchdayOk.PLAY

/** A card's first line [status] and the small [tag] beside it (null: none). */
internal data class MatchdayCardHead(val status: MatchdayStatus, val tag: String?)

/**
 * A card whose first line only repeats its shelf's title ("Probably live" under Probably live) says its [tag] there instead: the
 * league or sport tells more (#1029 item 4, #1002). Without a tag the words stay; other words are information, never a repeat.
 */
internal fun matchdayCardHead(status: MatchdayStatus, shelfName: String?, tag: String?): MatchdayCardHead =
    if (tag != null && shelfName != null && status.word == shelfName) MatchdayCardHead(status.copy(word = tag), null) else MatchdayCardHead(status, tag)
