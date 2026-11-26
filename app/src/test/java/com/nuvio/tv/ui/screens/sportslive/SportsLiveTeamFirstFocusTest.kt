package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamHeader
import com.nuvio.tv.core.sportslive.scores.TeamPageData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLiveTeamFirstFocusTest {
    private fun game(): ScoreSnapshot {
        fun side(id: String) = ScoreTeam(id, "T$id", "Team $id", "T$id", "T$id", null, null, null, emptyList())
        return ScoreSnapshot(
            eventId = "e1", league = EspnLeagueMap.NBA, startMs = 1L, state = ScoreState.PRE, clockText = null,
            isFinal = false, home = side("1"), away = side("2")
        )
    }

    private fun data(upcoming: List<ScoreSnapshot>, recent: List<ScoreSnapshot>) =
        TeamPageData(TeamHeader("Team", null, null, null, null, null, null), recent, upcoming, emptyList())

    @Test
    fun `a Team page opens on its first game, never on Follow`() {
        assertEquals(TeamFirstFocus.BODY, teamFirstFocus(failed = false, hasGames = true, offReveal = false))
    }

    @Test
    fun `while the games load or when there are none the header holds focus`() {
        assertEquals(TeamFirstFocus.HEADER, teamFirstFocus(failed = false, hasGames = false, offReveal = false))
    }

    @Test
    fun `Reveal keeps first focus under Off and the failure card keeps it while shown`() {
        assertEquals(TeamFirstFocus.REVEAL, teamFirstFocus(failed = false, hasGames = true, offReveal = true))
        assertEquals(TeamFirstFocus.REVEAL, teamFirstFocus(failed = false, hasGames = false, offReveal = true))
        assertEquals(TeamFirstFocus.FAILURE, teamFirstFocus(failed = true, hasGames = false, offReveal = false))
        assertEquals(TeamFirstFocus.FAILURE, teamFirstFocus(failed = true, hasGames = true, offReveal = true))
    }

    @Test
    fun `hasGames is false until a game row exists, so an empty schedule never targets an unattached row`() {
        assertFalse(SportsLiveTeamUiState().hasGames)
        assertFalse(SportsLiveTeamUiState(data = data(emptyList(), emptyList())).hasGames)
        assertTrue(SportsLiveTeamUiState(data = data(listOf(game()), emptyList())).hasGames)
        assertTrue(SportsLiveTeamUiState(data = data(emptyList(), listOf(game()))).hasGames)
    }

    @Test
    fun `offReveal is Off or spoiler safe and not yet revealed`() {
        for (mode in ScoresMode.values()) for (safe in listOf(false, true)) for (revealed in listOf(false, true)) {
            val expected = (mode == ScoresMode.OFF || safe) && !revealed
            assertEquals("$mode $safe $revealed", expected, SportsLiveTeamUiState(mode = mode, spoilerSafe = safe, revealed = revealed).offReveal)
        }
    }
}
