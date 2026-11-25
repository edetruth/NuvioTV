package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 5 (#532, plan §1.5, G8): back from the player. A game paused in play while a player plays is kept; on the
 * return the game just watched keeps its status until its first answer (at most returnGraceMs), the others while their usual
 * length runs, then Checking (resuming) until an answer, at most checkingMaxMs. Every timer runs to idle.
 */
class SpineReturnTest {

    private val config = SportsLiveTruthConfig.DEFAULT
    private val t0 = 1_800_000_000_000L
    private val start = t0 - 30 * MIN

    private fun row(name: String) = AlertFixtures.item(name = name, id = name, startMs = start, isLive = true, sport = "Basketball")

    private val watchedRow = row("Pacers @ 76ers")
    private val otherRow = row("Lakers @ Suns")
    private val rows = listOf(watchedRow, otherRow).associateBy { it.streamKey }
    private val watchedKey = watchedRow.streamKey
    private val otherKey = otherRow.streamKey

    private fun status(eventId: String, state: ScoreState = ScoreState.IN, final: Boolean = false) =
        SpineStatus(eventId, state, held = false, startMs = start, mayResume = false, kept = false, isFinal = final)

    private val inPlay = mapOf(watchedKey to status("e1"), otherKey to status("e2"))

    /** One step: [held] now, playing [playingKeys] (any when [anyPlaying]). */
    private fun step(
        held: Map<String, SpineStatus>,
        last: SpineReturn.Result?,
        nowMs: Long,
        anyPlaying: Boolean,
        playingKeys: Set<String> = if (anyPlaying) setOf(watchedKey) else emptySet()
    ): SpineReturn.Result = SpineReturn.apply(
        held, last?.statuses ?: inPlay, rows, playingKeys, anyPlaying, last?.state ?: SpineReturn.State(), nowMs, config
    )

    /** Shown in play, then the player starts and the boards go quiet (the hold already let go). */
    private fun pausedWhilePlaying(): SpineReturn.Result {
        val before = step(inPlay, null, t0, anyPlaying = false)
        val playing = step(inPlay, before, t0 + MIN, anyPlaying = true)
        return step(emptyMap(), playing, t0 + 4 * MIN, anyPlaying = true)
    }

    @Test
    fun `while a player plays a game served in play that goes quiet stays in play, with no wake`() {
        val paused = pausedWhilePlaying()
        assertEquals(setOf(watchedKey, otherKey), paused.statuses.keys)
        assertTrue(paused.statuses.values.all { it.state == ScoreState.IN && !it.silent })
        assertTrue(paused.resuming.isEmpty())
        assertNull(paused.nextChangeAtMs)
        // Hours into a film: still kept, still no work.
        val later = step(emptyMap(), paused, t0 + 3 * HOUR, anyPlaying = true)
        assertEquals(setOf(watchedKey, otherKey), later.statuses.keys)
        assertNull(later.nextChangeAtMs)
    }

    @Test
    fun `back from the player the game just watched keeps its status until its first answer, at most the grace`() {
        val paused = pausedWhilePlaying()
        // Back well past its usual length (double overtime): the game just watched stays in play.
        val back = t0 + 4 * HOUR
        val returned = step(emptyMap(), paused, back, anyPlaying = false)
        assertEquals(ScoreState.IN, returned.statuses[watchedKey]?.state)
        assertTrue(returned.state.paused.getValue(watchedKey).status.state == ScoreState.IN)
        // The other game (past its length) waits first; the watched game's grace is the later wake.
        assertEquals(back + config.checkingMaxMs, returned.nextChangeAtMs)
        // Its answer 2 s later (still in play): the answer stands, nothing paused any more.
        val answered = step(mapOf(watchedKey to status("e1")), returned, back + 2_000L, anyPlaying = false)
        assertEquals(status("e1"), answered.statuses[watchedKey])
        assertFalse(watchedKey in answered.state.paused)
        assertFalse(watchedKey in answered.resuming)
    }

    @Test
    fun `no answer within the grace - the game just watched waits on its answer as Checking, then nothing more`() {
        val back = t0 + 4 * HOUR
        val returned = step(emptyMap(), pausedWhilePlaying(), back, anyPlaying = false)
        val graceOver = step(emptyMap(), returned, back + config.returnGraceMs, anyPlaying = false)
        assertFalse(watchedKey in graceOver.statuses)
        assertTrue(watchedKey in graceOver.resuming)
        assertEquals(back + config.returnGraceMs + config.checkingMaxMs, graceOver.nextChangeAtMs)
        val waited = step(emptyMap(), graceOver, back + config.returnGraceMs + config.checkingMaxMs, anyPlaying = false)
        assertTrue(waited.resuming.isEmpty())
        assertTrue(waited.statuses.isEmpty())
        assertNull(waited.nextChangeAtMs)
    }

    @Test
    fun `back from the player another game past its usual length waits on its answer as Checking at once`() {
        val back = t0 + 4 * HOUR
        assertTrue(back > start + SportsLiveGameLength.of(otherRow)!!)
        val returned = step(emptyMap(), pausedWhilePlaying(), back, anyPlaying = false)
        assertFalse(otherKey in returned.statuses)
        assertTrue(otherKey in returned.resuming)
        // Its answer (a final) ends the wait.
        val final = status("e2", ScoreState.POST, final = true)
        val answered = step(mapOf(otherKey to final), returned, back + 1_000L, anyPlaying = false)
        assertEquals(final, answered.statuses[otherKey])
        assertFalse(otherKey in answered.resuming)
    }

    @Test
    fun `back from the player another game still inside its usual length stays in play until that length runs out`() {
        val back = t0 + 20 * MIN
        val returned = step(emptyMap(), pausedWhilePlaying(), back, anyPlaying = false)
        val endsAt = start + SportsLiveGameLength.of(otherRow)!!
        assertEquals(ScoreState.IN, returned.statuses[otherKey]?.state)
        assertFalse(otherKey in returned.resuming)
        // The watched game's grace comes first; the other game's length next.
        assertEquals(back + config.returnGraceMs, returned.nextChangeAtMs)
        val stillOn = step(emptyMap(), returned, endsAt - 1, anyPlaying = false)
        assertEquals(ScoreState.IN, stillOn.statuses[otherKey]?.state)
        assertEquals(endsAt, stillOn.nextChangeAtMs)
        val over = step(emptyMap(), stillOn, endsAt, anyPlaying = false)
        assertFalse(otherKey in over.statuses)
        assertTrue(otherKey in over.resuming)
    }

    @Test
    fun `with no player a quiet game is never paused - the hold decides`() {
        val before = step(inPlay, null, t0, anyPlaying = false)
        val quiet = step(emptyMap(), before, t0 + 4 * MIN, anyPlaying = false)
        assertTrue(quiet.statuses.isEmpty())
        assertTrue(quiet.state.paused.isEmpty())
        assertNull(quiet.nextChangeAtMs)
    }

    @Test
    fun `only a game in play is paused - a final or a scheduled game never is`() {
        val shown = mapOf(watchedKey to status("e1", ScoreState.POST, final = true), otherKey to status("e2", ScoreState.PRE))
        val before = SpineReturn.apply(shown, shown, rows, emptySet(), false, SpineReturn.State(), t0, config)
        val playing = SpineReturn.apply(shown, before.statuses, rows, setOf(watchedKey), true, before.state, t0 + MIN, config)
        val quiet = SpineReturn.apply(emptyMap(), playing.statuses, rows, setOf(watchedKey), true, playing.state, t0 + 5 * MIN, config)
        assertTrue(quiet.statuses.isEmpty())
        assertTrue(quiet.state.paused.isEmpty())
    }

    @Test
    fun `a row with no usual length or not listed any more waits on its answer at once after the return`() {
        val cricket = AlertFixtures.item(name = "India vs Australia", id = "cricket", startMs = start, isLive = true, sport = "Cricket")
        val keyOf = cricket.streamKey
        val shown = mapOf(keyOf to status("c1"))
        val noLength = mapOf(keyOf to cricket)
        val before = SpineReturn.apply(shown, shown, noLength, emptySet(), false, SpineReturn.State(), t0, config)
        val playing = SpineReturn.apply(shown, before.statuses, noLength, setOf("movie"), true, before.state, t0 + MIN, config)
        val quiet = SpineReturn.apply(emptyMap(), playing.statuses, noLength, setOf("movie"), true, playing.state, t0 + 5 * MIN, config)
        assertTrue(keyOf in quiet.statuses)
        val back = SpineReturn.apply(emptyMap(), quiet.statuses, noLength, emptySet(), false, quiet.state, t0 + 10 * MIN, config)
        assertFalse(keyOf in back.statuses)
        assertTrue(keyOf in back.resuming)
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
