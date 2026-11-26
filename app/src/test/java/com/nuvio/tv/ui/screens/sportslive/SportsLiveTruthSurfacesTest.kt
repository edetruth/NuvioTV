package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 step 7b/7c (#524): the ready keeper, the Game page and Upcoming read the same truth as the lists. */
class SportsLiveTruthSurfacesTest {

    private val start = AlertFixtures.START
    private val now = start + 30 * AlertFixtures.MINUTE
    private val game = AlertFixtures.item(name = "Pacers @ 76ers", isLive = true, followed = true)
    private val other = AlertFixtures.item(name = "Bulls @ Knicks", isLive = true, followed = true)
    private val upcoming = AlertFixtures.item(name = "Heat @ Magic", startMs = now + 3 * 60 * AlertFixtures.MINUTE, followed = true)
    private val inPlay: ScoreSnapshot = AlertFixtures.live(55, 48)
    private val final: ScoreSnapshot = AlertFixtures.final(101, 99)
    private val spine = SpineEvent(inPlay.eventId, EspnLeagueMap.NBA, ScoreState.IN, start, "Indiana Pacers" to "Philadelphia 76ers", null)

    private fun truthGame(item: SportsLiveItem, status: TruthStatus, event: SpineEvent? = null) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, if (event == null) WhyCode.UNCOVERED else WhyCode.ATTACHED, item.startMs, true)

    private fun snapshot(vararg games: TruthGame) = TruthSnapshot(now - 1_000, 1, SpineState.UP, games.associateBy { it.primaryKey })

    // ---- ready keeper (7b) ----

    @Test
    fun `ready keeper - a held final is still in play, an estimate never ends the checks, ESPN's final does`() {
        val eventOf: (SportsLiveItem) -> ScoreSnapshot? = { item -> if (item == game) final else null }
        // Classic: ESPN's final on the strict match.
        assertEquals(setOf(game.streamKey), readyOverKeys(listOf(game, other, upcoming), eventOf, null))
        // ESPN-first: the pass still has it in play (a final held by the delay, G1): not over; a Probably ended game: not over.
        val held = snapshot(
            truthGame(game, TruthStatus.Confirmed.Live, spine),
            truthGame(other, TruthStatus.Probably.Ended(com.nuvio.tv.core.sportslive.truth.EndSignal.OVERDUE, now))
        )
        assertTrue(readyOverKeys(listOf(game, other, upcoming), eventOf, held).isEmpty())
        // The pass serves it final: over. A card it does not judge keeps the classic rule.
        val over = snapshot(truthGame(game, TruthStatus.Confirmed.Final, spine.copy(state = ScoreState.POST)))
        assertEquals(setOf(game.streamKey), readyOverKeys(listOf(game, upcoming), eventOf, over))
        assertEquals(setOf(upcoming.streamKey), readyOverKeys(listOf(upcoming), { final }, over))
    }

    // ---- Game page (7c) ----

    @Test
    fun `Game page - the label is the list's for a card the pass judges on this very game, else its own`() {
        val probably = snapshot(truthGame(game, TruthStatus.Probably.Live()))
        assertEquals(GameStatus.ProbablyLive(start), gamePageTruthStatus(game, inPlay, probably, now))
        val live = snapshot(truthGame(game, TruthStatus.Confirmed.Live, spine))
        assertTrue(gamePageTruthStatus(game, inPlay, live, now) is GameStatus.Live)
        // No card (Results, the Agenda), a card the pass does not judge, or attached to another game: the page's own.
        assertNull(gamePageTruthStatus(null, inPlay, live, now))
        assertNull(gamePageTruthStatus(other, inPlay, live, now))
        assertNull(gamePageTruthStatus(game, inPlay.copy(eventId = "another"), live, now))
    }

    @Test
    fun `Game page - red only while the summary has it in play and the list does too`() {
        val opened = SportsLiveGameUiState(event = inPlay)
        assertTrue(opened.showsLive)
        assertTrue(opened.copy(truthStatus = GameStatus.Live(null)).showsLive)
        assertFalse(opened.copy(truthStatus = GameStatus.ProbablyLive(start)).showsLive)
        assertFalse(opened.copy(truthStatus = GameStatus.Checking(start)).showsLive)
        assertFalse(SportsLiveGameUiState(event = final).showsLive)
    }

    @Test
    fun `Team screen - a next game is red only as the lists show it (the Game page's rule)`() {
        // Classic or not judged: the team feed's own state.
        assertTrue(GameStatus.redWithTruth(ScoreState.IN, null))
        assertFalse(GameStatus.redWithTruth(ScoreState.PRE, null))
        // ESPN-first: the card's truth status decides the red.
        val probably = snapshot(truthGame(game, TruthStatus.Probably.Live()))
        assertFalse(GameStatus.redWithTruth(ScoreState.IN, gamePageTruthStatus(game, inPlay, probably, now)))
        val live = snapshot(truthGame(game, TruthStatus.Confirmed.Live, spine))
        assertTrue(GameStatus.redWithTruth(ScoreState.IN, gamePageTruthStatus(game, inPlay, live, now)))
    }

    // ---- Upcoming (7c) ----

    @Test
    fun `Upcoming - the games Live now shows in play are the ones the pass serves in play, never a probably live one`() {
        val snap = snapshot(
            truthGame(game, TruthStatus.Confirmed.Live, spine),
            truthGame(other, TruthStatus.Probably.Live(), spine.copy(eventId = "probably"))
        )
        assertEquals(setOf(inPlay.eventId), upcomingTruthLiveEvents(snap))
        assertTrue(upcomingTruthLiveEvents(TruthSnapshot.warming(now, 1)).isEmpty())
    }
}
