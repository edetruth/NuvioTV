package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp

/**
 * Which row a card sits in (M4-A, #1292): [YourTeams] (followed games, live or soon), one [League] per league tag with 2+ games
 * left after the main card and Your Teams, [MoreLive] (one-game leagues and untagged games, owner 2026-12-11) and [Soon].
 */
internal sealed interface MatchdayRowKey {
    data object YourTeams : MatchdayRowKey
    /** [tag]: the game identity's tag, the word Classic draws ([com.nuvio.tv.ui.screens.sportslive.boardTagText]). */
    data class League(val tag: String) : MatchdayRowKey
    data object MoreLive : MatchdayRowKey
    data object Soon : MatchdayRowKey
}

/** A row of game cards. [key] names it; a card keeps its row when its own tier changes, so draw a card from its own tier. */
internal data class MatchdayShelf(val key: MatchdayRowKey, val games: List<MatchdayGame>)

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

/** The pre-game big-game score the board gave the game (#1293, [com.nuvio.tv.core.sportslive.scores.BigGame.pregameScore]). */
private val MatchdayGame.rating: Double get() = row.pregameRating

/**
 * The main card (#1293): a confirmed game only; a followed team's first, else any; the highest pre-game rating, a tie (or nothing
 * rated) in board order. The rating never reads a score, margin or clock, so the pick is the same under every Scores mode.
 */
internal fun matchdayMainCardOf(games: Collection<MatchdayGame>): MatchdayGame? {
    val live = games.filter { it.tier == MatchdayTier.LIVE }
    return live.filter { it.row.followed }.ifEmpty { live }
        .fold(null as MatchdayGame?) { best, game -> if (best == null || game.rating > best.rating) game else best }
}

/** Inside a row (#1292): confirmed, then Probably live, then Starting soon; then the pre-game rating; then board order (stable). */
private val IN_ROW: Comparator<MatchdayGame> = compareBy<MatchdayGame> { it.tier.ordinal }.thenByDescending { it.rating }

/**
 * The rows of a fresh layout for [games] (board order, the main card's game already out): Your Teams, one row per league in
 * order of first appearance (Classic's order), More live for leagues left with one game and untagged games, Starting soon.
 * Each game in exactly one row; the one-game test counts after the main card and Your Teams took theirs.
 */
private fun matchdayRowsOf(games: List<MatchdayGame>, leagueOf: (ScoreboardRow) -> String): List<MatchdayShelf> {
    val (ours, others) = games.partition { it.row.followed }
    val (soon, live) = others.partition { it.tier == MatchdayTier.SOON }
    val tagged = live.map { it to leagueOf(it.row).trim() }
    val leagues = tagged.groupBy({ it.second }, { it.first }).filter { (tag, inLeague) -> tag.isNotEmpty() && inLeague.size >= 2 }
    val more = tagged.filter { it.second !in leagues }.map { it.first }
    return listOf(MatchdayShelf(MatchdayRowKey.YourTeams, ours.sortedWith(IN_ROW))) +
        leagues.map { (tag, inLeague) -> MatchdayShelf(MatchdayRowKey.League(tag), inLeague.sortedWith(IN_ROW)) } +
        MatchdayShelf(MatchdayRowKey.MoreLive, more.sortedWith(IN_ROW)) +
        MatchdayShelf(MatchdayRowKey.Soon, soon)
}

/**
 * [games] (the hub's, in board order) laid out on [previous], the layout on screen: each game keeps its row and place there and
 * takes its fresh tier; one that ended there stays, as ENDED. A main card whose game left stays empty, so no card leaves a row
 * under focus. A game the held layout does not have waits for "N new" ([MatchdayLayout.pending]): the count and the rows never
 * grow on their own (#1028, #1002). Laid out afresh (main card by [matchdayMainCardOf], rows by league via [leagueOf], #1292)
 * when [previous] is null or has no game left, when the board's settle [epoch] moved ("N new", a follow), the score settings
 * ([spoilers]) changed or "N new" was applied here ([applied]).
 */
internal fun matchdayLayoutOf(
    previous: MatchdayLayout?,
    games: List<MatchdayGame>,
    epoch: Int,
    spoilers: SpoilerStamp,
    applied: Int = 0,
    leagueOf: (ScoreboardRow) -> String = { "" }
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
    val stage = if (held != null) held.stage else matchdayMainCardOf(byKey.values)
    val shown = held?.shelves.orEmpty()
    val placed = (listOfNotNull(stage) + shown.flatMap { it.games }).mapTo(HashSet()) { it.key }
    val unplaced = byKey.values.filter { it.key !in placed && it.tier in SHELF_TIERS }
    // Held: the unplaced wait for "N new". Afresh: every game is placed.
    val shelves = if (held != null) shown else matchdayRowsOf(unplaced, leagueOf)
    return MatchdayLayout(stage, shelves.filter { it.games.isNotEmpty() }, epoch, spoilers, applied, if (held == null) 0 else unplaced.size)
}
