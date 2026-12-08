package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SportsLiveBoard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveUiState

/** How sure the Matchday look is that a game is on (M2, #266). Nothing draws it yet; M3 does. */
internal enum class MatchdayTier { LIVE, PROBABLY_LIVE, SOON, OUT }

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
        val live: List<MatchdayGame> get() = games.filter { it.tier == MatchdayTier.LIVE }
    }
}

/** One row's tier, from its status (never its group: a settled row keeps its old group after its game ends). */
internal fun matchdayTierOf(row: ScoreboardRow): MatchdayTier = MatchdayTier.OUT

internal fun matchdayHubOf(state: SportsLiveUiState, board: SportsLiveBoard?, mode: ScoresMode?, nowMs: Long): MatchdayHub = MatchdayHub.Loading
