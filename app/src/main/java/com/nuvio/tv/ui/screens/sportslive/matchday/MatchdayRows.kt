package com.nuvio.tv.ui.screens.sportslive.matchday

/** A row draws at most this many cards; more end in an "All N" tile that opens the grid of the whole row (M4-B, #1292). */
internal const val MATCHDAY_ROW_CAP = 10

/** What a row's subtitle says. Always derived from the row's own full list (never the drawn cards), so it cannot disagree with Classic. */
internal sealed interface MatchdayRowSubtitle {
    /** [n] confirmed games. */
    data class Live(val n: Int) : MatchdayRowSubtitle
    data object ProbablyLive : MatchdayRowSubtitle
    data object Soon : MatchdayRowSubtitle
    /** Scores off: no game is called live, so the row only counts. */
    data class Games(val n: Int) : MatchdayRowSubtitle
    data object None : MatchdayRowSubtitle
}

/** First match wins: a confirmed game, then Probably live, then Starting soon, else nothing (all ended while held). */
internal fun matchdayRowSubtitleOf(games: List<MatchdayGame>, scoresOff: Boolean): MatchdayRowSubtitle {
    if (scoresOff) return if (games.isEmpty()) MatchdayRowSubtitle.None else MatchdayRowSubtitle.Games(games.size)
    val confirmed = games.count { it.tier == MatchdayTier.LIVE }
    return when {
        confirmed > 0 -> MatchdayRowSubtitle.Live(confirmed)
        games.any { it.tier == MatchdayTier.PROBABLY_LIVE } -> MatchdayRowSubtitle.ProbablyLive
        games.any { it.tier == MatchdayTier.SOON } -> MatchdayRowSubtitle.Soon
        else -> MatchdayRowSubtitle.None
    }
}

/** The cards a row draws and, past the cap, the size of the whole row for its "All N" tile. */
internal class MatchdayDrawn(val cards: List<MatchdayGame>, val allCount: Int?)

internal fun matchdayDrawnOf(games: List<MatchdayGame>): MatchdayDrawn =
    MatchdayDrawn(games.take(MATCHDAY_ROW_CAP), games.size.takeIf { it > MATCHDAY_ROW_CAP })

/** "n of N" for the focused card (zero-based [index]) of a row of [total]: only once the row runs off the screen. */
internal fun matchdayPositionOf(total: Int, index: Int): Pair<Int, Int>? =
    if (total > MATCHDAY_SHELF_VISIBLE) (index + 1) to total else null

/** What takes focus for a game: the main card, its own card, or (past the cap, drawn only in the grid) its row's All N tile. */
internal sealed interface MatchdaySlot {
    data object Stage : MatchdaySlot
    data class Card(val key: String) : MatchdaySlot
    data class AllTile(val row: MatchdayRowKey) : MatchdaySlot
}

internal fun MatchdayLayout.slotOf(key: String): MatchdaySlot? = when (val place = placeOf(key)) {
    null -> null
    MatchdayPlace.Stage -> MatchdaySlot.Stage
    is MatchdayPlace.InShelf ->
        if (place.index < MATCHDAY_ROW_CAP) MatchdaySlot.Card(key) else MatchdaySlot.AllTile(shelves[place.shelf].key)
}
