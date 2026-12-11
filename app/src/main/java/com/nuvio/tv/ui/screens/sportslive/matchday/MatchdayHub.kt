package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.confirmedLive
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveUiState
import com.nuvio.tv.ui.screens.sportslive.mayDrawUnder
import com.nuvio.tv.ui.screens.sportslive.spoilerStamp
import com.nuvio.tv.ui.screens.sportslive.sportsLiveBoardPending
import com.nuvio.tv.ui.screens.sportslive.sportsLiveListsBoard
import com.nuvio.tv.ui.screens.sportslive.sportsLiveBoardDrawable

/**
 * How sure the Matchday look is that a game is on (M2, #266). [ENDED] and [CALLED_OFF] (postponed or cancelled): drawn only where
 * the game was on screen already ([matchdayLayoutOf]), so no card leaves under focus (#986).
 */
internal enum class MatchdayTier { LIVE, PROBABLY_LIVE, SOON, ENDED, CALLED_OFF, OUT }

internal data class MatchdayGame(val row: ScoreboardRow, val tier: MatchdayTier)

/**
 * What the Matchday look reads: Live now's board rows as tiers. Scores are drawn only from the row's own chip and tennis
 * columns (they carry the Scores mode and reveal); [MatchdayGame.row].status holds the raw score and is never drawn.
 */
internal sealed interface MatchdayHub {
    data object Loading : MatchdayHub
    data object NoAddons : MatchdayHub

    /** Board order, [MatchdayTier.OUT] left out. */
    data class Ready(val games: List<MatchdayGame>) : MatchdayHub {
        /** LIVE N: confirmed games only (stricter than Classic's count, by the owner's decision). */
        val live: List<MatchdayGame> = games.filter { it.tier == MatchdayTier.LIVE }
    }
}

/** One row's tier, from its status (never its group: a settled row keeps its old group after its game ends). */
internal fun matchdayTierOf(row: ScoreboardRow): MatchdayTier {
    // A channel first: ESPN can mark a channel's game in play.
    if (row.item.isChannel) return MatchdayTier.OUT
    val status = row.status
    return when {
        status.confirmedLive -> MatchdayTier.LIVE
        status is GameStatus.Live -> MatchdayTier.PROBABLY_LIVE
        status is GameStatus.ProbablyLive || status is GameStatus.Checking -> MatchdayTier.PROBABLY_LIVE
        status is GameStatus.Postponed -> when {
            !status.mayResume -> MatchdayTier.CALLED_OFF
            // #974: a delay before the start waits under Starting soon, as in Classic.
            status.wasIn -> MatchdayTier.PROBABLY_LIVE
            else -> MatchdayTier.SOON
        }
        status is GameStatus.StartingSoon || status is GameStatus.Upcoming -> MatchdayTier.SOON
        status is GameStatus.Final || status is GameStatus.JustEnded -> MatchdayTier.ENDED
        else -> MatchdayTier.OUT
    }
}

/**
 * The hub for [state] and [board] at [nowMs] under the score settings now ([spoilers]). Loading for any board Classic would not draw
 * (stale, another tab, filter or More live view) and for one built under another Scores mode, or none,
 * or before a my-teams switch went on (#954).
 */
internal fun matchdayHubOf(state: SportsLiveUiState, board: SportsLiveBoard?, spoilers: SpoilerStamp, nowMs: Long): MatchdayHub {
    if (!state.hasClaimedCatalogs && !state.isLoading && state.lastRefreshedMs != null) return MatchdayHub.NoAddons
    if (!sportsLiveListsBoard(state)) return MatchdayHub.Loading
    // #610 + I2 (#1265): the same rule as Classic; over a stale state only the board with every row Checking.
    if (board == null || !sportsLiveBoardDrawable(board, state, nowMs)) return MatchdayHub.Loading
    if (state.selectedTab != SportsLiveTab.LIVE_NOW || state.selectedFilter != null || state.moreLiveOpen) return MatchdayHub.Loading
    if (!board.shows(SportsLiveTab.LIVE_NOW, null) || board.moreLive) return MatchdayHub.Loading
    if (sportsLiveBoardPending(state.selectedTab, board.items, state.visibleItems)) return MatchdayHub.Loading
    if (board.mode == null || board.mode != spoilers.mode || !board.spoilerStamp.mayDrawUnder(spoilers)) return MatchdayHub.Loading
    val rows = board.rows ?: return MatchdayHub.Loading
    if (rows.isEmpty() && state.firstLoadPending) return MatchdayHub.Loading
    return MatchdayHub.Ready(rows.map { MatchdayGame(it, matchdayTierOf(it)) }.filter { it.tier != MatchdayTier.OUT })
}

/** Scores off (M4-B, #1292): no game is called live, so a row only counts its games. */
internal val SpoilerStamp.scoresOff: Boolean get() = mode == com.nuvio.tv.core.sportslive.scores.ScoresMode.OFF
