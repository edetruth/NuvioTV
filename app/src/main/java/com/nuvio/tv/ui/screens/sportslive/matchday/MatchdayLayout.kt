package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp

/** A row of game cards. [tier] names it; a card keeps its shelf when its own tier changes, so draw a card from its own tier. */
internal data class MatchdayShelf(val tier: MatchdayTier, val games: List<MatchdayGame>)

/**
 * The Matchday screen's games (M3, #322): the [stage]'s one game (null: no stage) and the [shelves] under it, none empty.
 * [epoch], [spoilers] and [applied]: what it was laid out for ([matchdayLayoutOf]). [pending]: games the hub lists that a held
 * layout does not draw yet; they wait for "N new" (#1028).
 */
internal data class MatchdayLayout(
    val stage: MatchdayGame?,
    val shelves: List<MatchdayShelf>,
    val epoch: Int,
    val spoilers: SpoilerStamp,
    val applied: Int = 0,
    val pending: Int = 0
)

/**
 * The games a zap session started on Matchday walks (#342): the stage first, then each shelf top to bottom, exactly as drawn.
 * Derived from the layout on screen when the player opens, never stored. Channels and other streams are never in it.
 */
internal fun MatchdayLayout.zapLineup(): List<SportsLiveItem> =
    (listOfNotNull(stage) + shelves.flatMap { it.games }).map { it.row.item }

private val SHELF_TIERS = listOf(MatchdayTier.LIVE, MatchdayTier.PROBABLY_LIVE, MatchdayTier.SOON)

private val MatchdayGame.key: String get() = row.item.streamKey

/**
 * [games] (the hub's, in board order) laid out on [previous], the layout on screen: each game keeps its place there and takes
 * its fresh tier; one that ended there stays, as ENDED; a new one joins the end of its shelf, a new shelf joins below. A stage
 * whose game left stays empty, so no card leaves a shelf under focus. A game the held layout does not have waits for "N new"
 * ([MatchdayLayout.pending]): the count and the shelves never grow on their own (#1028, #1002). Laid out afresh (the stage takes
 * the first confirmed game, every game is placed) when [previous] is null or has no game left, when the board's settle [epoch]
 * moved ("N new", a follow), the score settings ([spoilers]) changed or "N new" was applied here ([applied]).
 */
internal fun matchdayLayoutOf(
    previous: MatchdayLayout?,
    games: List<MatchdayGame>,
    epoch: Int,
    spoilers: SpoilerStamp,
    applied: Int = 0
): MatchdayLayout {
    val byKey = games.associateBy { it.key }
    val held = previous
        ?.takeIf { it.epoch == epoch && it.spoilers == spoilers && it.applied == applied }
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
    val unplaced = byKey.values.filter { it.key !in placed && it.tier in SHELF_TIERS }
    // Held: the unplaced wait for "N new". Afresh: every game is placed.
    val joining = if (held == null) unplaced.groupBy { it.tier } else emptyMap()
    val shelves = shown.map { it.copy(games = it.games + joining[it.tier].orEmpty()) } +
        (SHELF_TIERS - shown.mapTo(HashSet()) { it.tier }).map { MatchdayShelf(it, joining[it].orEmpty()) }
    return MatchdayLayout(stage, shelves.filter { it.games.isNotEmpty() }, epoch, spoilers, applied, if (held == null) 0 else unplaced.size)
}
