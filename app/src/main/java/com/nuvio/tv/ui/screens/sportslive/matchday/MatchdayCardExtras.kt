package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus

/** What OK does on a card (#1002, #998 F5, #1057 F3 F4): play, or say the card's own word (Ended, Postponed, Cancelled). */
internal enum class MatchdayOk { PLAY, SAY_STATUS }

/**
 * A game that ended or was called off says so instead of playing (nothing to watch). One only estimated to be over (Probably
 * ended) may still be on, so OK plays it as in Classic. [playingNow]: our mini player plays this game, so OK goes back to it
 * first whatever the card reads.
 */
internal fun matchdayOkOf(game: MatchdayGame, playingNow: Boolean = false): MatchdayOk = when {
    playingNow -> MatchdayOk.PLAY
    game.tier == MatchdayTier.CALLED_OFF -> MatchdayOk.SAY_STATUS
    game.tier == MatchdayTier.ENDED && (game.row.status as? GameStatus.JustEnded)?.estimate != true -> MatchdayOk.SAY_STATUS
    else -> MatchdayOk.PLAY
}

/** A card's first line [status] and the small [tag] beside it (null: none). */
internal data class MatchdayCardHead(val status: MatchdayStatus, val tag: String?)

/**
 * A card whose first line only repeats its shelf's title ("Probably live" under Probably live) says its [tag] there instead: the
 * league or sport tells more (#1029 item 4, #1002). Without a tag the words stay; other words are information, never a repeat.
 */
internal fun matchdayCardHead(status: MatchdayStatus, shelfName: String?, tag: String?): MatchdayCardHead =
    if (tag != null && shelfName != null && status.word == shelfName) MatchdayCardHead(status.copy(word = tag), null) else MatchdayCardHead(status, tag)
