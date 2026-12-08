package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp

/** A row of game cards. [tier] names it; a card keeps its shelf when its own tier changes, so draw a card from its own tier. */
internal data class MatchdayShelf(val tier: MatchdayTier, val games: List<MatchdayGame>)

/**
 * The Matchday screen's games (M3, #322): the [stage]'s one game (null: no stage) and the [shelves] under it, none empty.
 * [epoch] and [spoilers]: what it was laid out for ([matchdayLayoutOf]).
 */
internal data class MatchdayLayout(
    val stage: MatchdayGame?,
    val shelves: List<MatchdayShelf>,
    val epoch: Int,
    val spoilers: SpoilerStamp
)

private val SHELF_TIERS = listOf(MatchdayTier.LIVE, MatchdayTier.PROBABLY_LIVE, MatchdayTier.SOON)

private val MatchdayGame.key: String get() = row.item.streamKey

/**
 * [games] (the hub's, in board order) laid out on [previous], the layout on screen: each game keeps its place there and takes
 * its fresh tier; one that ended there stays, as ENDED; a new one joins the end of its shelf, a new shelf joins below. A stage
 * whose game left stays empty, so no card leaves a shelf under focus. Laid out afresh (the stage takes the first confirmed
 * game) when [previous] is null or has no game left, when the board's settle [epoch] moved ("N new", a follow) or the score
 * settings ([spoilers]) changed.
 */
internal fun matchdayLayoutOf(previous: MatchdayLayout?, games: List<MatchdayGame>, epoch: Int, spoilers: SpoilerStamp): MatchdayLayout {
    val byKey = games.associateBy { it.key }
    val held = previous
        ?.takeIf { it.epoch == epoch && it.spoilers == spoilers }
        ?.let { old ->
            old.copy(
                stage = old.stage?.let { byKey[it.key] },
                shelves = old.shelves.map { shelf -> shelf.copy(games = shelf.games.mapNotNull { byKey[it.key] }) }
            )
        }
        ?.takeIf { it.stage != null || it.shelves.any { shelf -> shelf.games.isNotEmpty() } }
    val stage = if (held != null) held.stage else byKey.values.firstOrNull { it.tier == MatchdayTier.LIVE }
    val shown = held?.shelves.orEmpty()
    val placed = (listOfNotNull(stage) + shown.flatMap { it.games }).mapTo(HashSet()) { it.key }
    val joining = byKey.values.filter { it.key !in placed }.groupBy { it.tier }
    val shelves = shown.map { it.copy(games = it.games + joining[it.tier].orEmpty()) } +
        (SHELF_TIERS - shown.mapTo(HashSet()) { it.tier }).map { MatchdayShelf(it, joining[it].orEmpty()) }
    return MatchdayLayout(stage, shelves.filter { it.games.isNotEmpty() }, epoch, spoilers)
}
