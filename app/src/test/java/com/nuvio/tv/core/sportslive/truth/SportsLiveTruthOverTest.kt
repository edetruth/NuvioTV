package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.sportsLiveTruthOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 #581 (step 7 remainder): the next-game pickers under the ESPN-first list skip only what the truth pass calls over.
 * The states x events table of spec player-cards "Up next under the ESPN-first list", one row per truth status.
 */
class SportsLiveTruthOverTest {

    private val now = 1_800_000_000_000L

    private fun item(name: String, alternates: List<SportsLiveItem> = emptyList()) =
        AlertFixtures.item(name = name, id = name, isLive = true, alternates = alternates)

    private fun game(item: SportsLiveItem, status: TruthStatus) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), null, status, WhyCode.ATTACHED, item.startMs, true)

    /** Truth status → over for the pickers. */
    private val table: List<Pair<TruthStatus, Boolean>> = listOf(
        TruthStatus.Confirmed.Live to false,
        TruthStatus.Confirmed.Pre to false,
        TruthStatus.Confirmed.Final to true,
        TruthStatus.Confirmed.Off("Postponed", mayResume = false) to true,
        TruthStatus.Confirmed.Off("Canceled", mayResume = false, wasIn = true) to true,
        // A delay that may resume, in play or before it: no game over.
        TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true) to false,
        TruthStatus.Confirmed.Off("Delayed", mayResume = true, wasIn = false) to false,
        TruthStatus.Checking(now + 4_000L) to false,
        TruthStatus.Probably.Live() to false,
        TruthStatus.Probably.Live("UFC 310") to false,
        TruthStatus.Probably.NotStarted(now + 3_600_000L) to false,
        TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now) to true,
        TruthStatus.Probably.Ended(EndSignal.OVERDUE, now) to true,
        TruthStatus.Probably.Ended(EndSignal.NO_LINK) to true,
        TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, now) to true,
        TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, now) to true
    )

    @Test
    fun `live 29 581 - only an ESPN final, Probably ended, postponed or cancelled is over for the pickers`() {
        for ((status, over) in table) assertEquals("$status", over, SportsLiveTruthOver.isOver(status))
    }

    @Test
    fun `live 29 581 - the list's statuses read over exactly as the truth pass's`() {
        // The same table through the status every list draws (GameStatus.of), as Live now's Second game reads it.
        val item = item("Pacers @ 76ers")
        for ((status, over) in table) {
            assertEquals("$status", over, sportsLiveTruthOver(GameStatus.of(game(item, status), now)))
        }
        assertTrue(sportsLiveTruthOver(GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, now))))
        assertEquals(false, sportsLiveTruthOver(null))
    }

    @Test
    fun `live 29 581 - every source of a card over is left out, a card the pass does not judge is not over`() {
        val alternate = item("Pacers @ 76ers (2)")
        val merged = item("Pacers @ 76ers", alternates = listOf(alternate))
        val estimate = item("India vs Australia")
        val inPlay = item("Lakers @ Suns")
        val heldFinal = item("Hornets @ Clippers")
        val unjudged = item("Celtics @ Knicks")
        val snapshot = TruthSnapshot(
            now, 1, SpineState.UP,
            listOf(
                game(merged, TruthStatus.Confirmed.Final),
                game(estimate, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now)),
                game(inPlay, TruthStatus.Confirmed.Live),
                // A final the score delay still holds is served in play.
                game(heldFinal, TruthStatus.Confirmed.Live)
            ).associateBy { it.primaryKey }
        )
        assertEquals(
            setOf(merged.streamKey, alternate.streamKey, estimate.streamKey),
            SportsLiveTruthOver.sourceKeys(listOf(merged, estimate, inPlay, heldFinal, unjudged), snapshot)
        )
    }
}
