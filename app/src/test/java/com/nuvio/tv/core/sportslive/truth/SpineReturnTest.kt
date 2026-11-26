package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 5 (#532, plan §1.5, G8): back from the player. A game shown in play whose board nobody asks is paused while
 * a player plays; the game played keeps its status, the others only while their usual length runs. On the return the
 * game just watched keeps its status until its first answer (at most returnGraceMs), the others while their length runs,
 * then Checking (resuming) until an answer, at most checkingMaxMs. A board still polled (failing, over the budget), a
 * kept score or a row no longer listed is never paused (review F1). Every timer runs to idle.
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
    private val allKeys = rows.keys
    private val otherEnds = start + SportsLiveGameLength.of(otherRow)!!

    private fun status(eventId: String, state: ScoreState = ScoreState.IN, final: Boolean = false, silent: Boolean = false, kept: Boolean = false) =
        SpineStatus(eventId, state, held = false, startMs = start, mayResume = false, kept = kept, silent = silent, isFinal = final)

    private val inPlay = mapOf(watchedKey to status("e1"), otherKey to status("e2"))

    /**
     * One step: [held] the hold's statuses, [served] the answers, [unpolled] the keys nobody asks, the player on when
     * [anyPlaying] (playing the watched game).
     */
    private fun step(
        held: Map<String, SpineStatus>,
        last: SpineReturn.Result?,
        nowMs: Long,
        anyPlaying: Boolean,
        served: Map<String, SpineStatus> = emptyMap(),
        unpolled: Set<String> = allKeys,
        listed: Map<String, com.nuvio.tv.domain.model.SportsLiveItem> = rows
    ): SpineReturn.Result = SpineReturn.apply(
        held, served, last?.statuses ?: inPlay, listed, unpolled, if (anyPlaying) setOf(watchedKey) else emptySet(), anyPlaying,
        last?.state ?: SpineReturn.State(), nowMs, config
    )

    /** Shown in play (answered), then the player starts and nobody asks the boards; the hold let go. */
    private fun pausedWhilePlaying(): SpineReturn.Result {
        val before = step(inPlay, null, t0, anyPlaying = false, served = inPlay, unpolled = emptySet())
        val playing = step(inPlay, before, t0 + MIN, anyPlaying = true, served = inPlay, unpolled = emptySet())
        return step(emptyMap(), playing, t0 + 4 * MIN, anyPlaying = true)
    }

    @Test
    fun `while a player plays the game it plays stays in play with no wake, another game until its usual length`() {
        val paused = pausedWhilePlaying()
        assertEquals(setOf(watchedKey, otherKey), paused.statuses.keys)
        assertTrue(paused.statuses.values.all { it.state == ScoreState.IN && !it.silent })
        assertEquals(otherEnds, paused.nextChangeAtMs)
        // Past the other game's length: only the played game is kept, with no further wake.
        val later = step(emptyMap(), paused, otherEnds, anyPlaying = true)
        assertEquals(setOf(watchedKey), later.statuses.keys)
        assertTrue(otherKey in later.state.expired)
        assertNull(later.nextChangeAtMs)
        val hours = step(emptyMap(), later, t0 + 3 * HOUR, anyPlaying = true)
        assertEquals(setOf(watchedKey), hours.statuses.keys)
        assertNull(hours.nextChangeAtMs)
    }

    @Test
    fun `review F1 - a board still polled (failing or over the budget) is never paused - the hold decides`() {
        val before = step(inPlay, null, t0, anyPlaying = false, served = inPlay, unpolled = emptySet())
        val playing = step(inPlay, before, t0 + MIN, anyPlaying = true, served = inPlay, unpolled = emptySet())
        val dropped = step(emptyMap(), playing, t0 + 4 * MIN, anyPlaying = true, unpolled = emptySet())
        assertTrue(dropped.statuses.isEmpty())
        assertTrue(dropped.state.paused.isEmpty())
        assertNull(dropped.nextChangeAtMs)
    }

    @Test
    fun `review F1 - a kept score or a row no longer listed is never paused`() {
        val kept = mapOf(watchedKey to status("e1", kept = true))
        val before = SpineReturn.apply(kept, kept, kept, rows, emptySet(), emptySet(), false, SpineReturn.State(), t0, config)
        val quiet = SpineReturn.apply(emptyMap(), emptyMap(), before.statuses, rows, allKeys, setOf(watchedKey), true, before.state, t0 + MIN, config)
        assertTrue(quiet.state.paused.isEmpty())
        // Paused, then the row leaves the list: it leaves the pause too.
        val paused = pausedWhilePlaying()
        val gone = step(emptyMap(), paused, t0 + 5 * MIN, anyPlaying = true, listed = mapOf(watchedKey to watchedRow))
        assertEquals(setOf(watchedKey), gone.statuses.keys)
        assertFalse(otherKey in gone.state.paused)
    }

    @Test
    fun `review F2 - a session shorter than the hold still gets the return grace once the hold lets go`() {
        val before = step(inPlay, null, t0, anyPlaying = false, served = inPlay, unpolled = emptySet())
        val playing = step(inPlay, before, t0 + MIN, anyPlaying = true, served = inPlay, unpolled = emptySet())
        // The boards go quiet: the hold keeps them (silent) and the pause is taken at once.
        val silent = inPlay.mapValues { (_, it) -> it.copy(silent = true) }
        val quiet = step(silent, playing, t0 + MIN + 1_000L, anyPlaying = true)
        assertEquals(setOf(watchedKey, otherKey), quiet.state.paused.keys)
        // Back 2 min 55 s into the hold, still inside it.
        val back = t0 + MIN + 2 * MIN + 55_000L
        val returned = step(silent, quiet, back, anyPlaying = false)
        assertEquals(ScoreState.IN, returned.statuses[watchedKey]?.state)
        // The hold lets go at 3 min, the answer is slow: the watched game is still in play inside its grace.
        val holdGone = step(emptyMap(), returned, t0 + MIN + 3 * MIN, anyPlaying = false)
        assertEquals(ScoreState.IN, holdGone.statuses[watchedKey]?.state)
        assertFalse(watchedKey in holdGone.resuming)
    }

    @Test
    fun `fix-check r3 - a game whose pause ran out while the hold still shows it waits as Checking once the hold lets go`() {
        val cricket = AlertFixtures.item(name = "India vs Australia", id = "cricket", startMs = start, isLive = true, sport = "Cricket")
        val listed = mapOf(watchedKey to watchedRow, cricket.streamKey to cricket)
        val shown = mapOf(watchedKey to status("e1"), cricket.streamKey to status("c1"))
        val silent = shown.mapValues { (_, it) -> it.copy(silent = true) }
        val before = SpineReturn.apply(shown, shown, shown, listed, emptySet(), emptySet(), false, SpineReturn.State(), t0, config)
        val playing = SpineReturn.apply(shown, shown, before.statuses, listed, emptySet(), setOf(watchedKey), true, before.state, t0 + MIN, config)
        // Quiet: both held (silent) and paused; the cricket game has no usual length, so its pause runs out at once.
        val quiet = SpineReturn.apply(silent, emptyMap(), playing.statuses, listed, listed.keys, setOf(watchedKey), true, playing.state, t0 + MIN + 1_000L, config)
        assertTrue(cricket.streamKey in quiet.state.expired)
        // Back inside the hold: the hold still shows it, so its wait has not started.
        val back = t0 + MIN + 2 * MIN + 55_000L
        val returned = SpineReturn.apply(silent, emptyMap(), quiet.statuses, listed, listed.keys, emptySet(), false, quiet.state, back, config)
        assertFalse(cricket.streamKey in returned.resuming)
        assertTrue(cricket.streamKey in returned.state.expired)
        // The hold lets go: now it waits, for its full Checking time.
        val holdGone = t0 + MIN + 3 * MIN
        val after = SpineReturn.apply(emptyMap(), emptyMap(), returned.statuses, listed, listed.keys, emptySet(), false, returned.state, holdGone, config)
        assertTrue(cricket.streamKey in after.resuming)
        assertEquals(holdGone, after.state.resuming[cricket.streamKey])
        assertTrue(after.state.expired.isEmpty())
    }

    @Test
    fun `back from the player the game just watched keeps its status until its first answer, at most the grace`() {
        val paused = pausedWhilePlaying()
        // Back well past its usual length (double overtime).
        val back = t0 + 4 * HOUR
        val returned = step(emptyMap(), paused, back, anyPlaying = false)
        assertEquals(ScoreState.IN, returned.statuses[watchedKey]?.state)
        // The other game (past its length during the film) waits on its answer first.
        assertTrue(otherKey in returned.resuming)
        assertEquals(back + config.checkingMaxMs, returned.nextChangeAtMs)
        // Its answer 2 s later (still in play): the answer stands, nothing paused any more.
        val answer = mapOf(watchedKey to status("e1"))
        val answered = step(answer, returned, back + 2_000L, anyPlaying = false, served = answer)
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
    fun `back from the player another game past its usual length waits as Checking until its answer, a final`() {
        val back = t0 + 4 * HOUR
        val returned = step(emptyMap(), pausedWhilePlaying(), back, anyPlaying = false)
        assertFalse(otherKey in returned.statuses)
        assertTrue(otherKey in returned.resuming)
        val final = status("e2", ScoreState.POST, final = true)
        val answered = step(mapOf(otherKey to final), returned, back + 1_000L, anyPlaying = false, served = mapOf(otherKey to final))
        assertEquals(final, answered.statuses[otherKey])
        assertFalse(otherKey in answered.resuming)
    }

    @Test
    fun `back from the player another game still inside its usual length stays in play until that length runs out`() {
        val back = t0 + 20 * MIN
        val returned = step(emptyMap(), pausedWhilePlaying(), back, anyPlaying = false)
        assertEquals(ScoreState.IN, returned.statuses[otherKey]?.state)
        assertFalse(otherKey in returned.resuming)
        assertEquals(back + config.returnGraceMs, returned.nextChangeAtMs)
        // 2 s before (a wake is never armed under 1 s ahead, TruthMemory.MIN_WAKE_MS).
        val stillOn = step(emptyMap(), returned, otherEnds - 2_000L, anyPlaying = false)
        assertEquals(ScoreState.IN, stillOn.statuses[otherKey]?.state)
        assertEquals(otherEnds, stillOn.nextChangeAtMs)
        val over = step(emptyMap(), stillOn, otherEnds, anyPlaying = false)
        assertFalse(otherKey in over.statuses)
        assertTrue(otherKey in over.resuming)
    }

    @Test
    fun `with no player a quiet game is never paused - the hold decides`() {
        val before = step(inPlay, null, t0, anyPlaying = false, served = inPlay, unpolled = emptySet())
        val quiet = step(emptyMap(), before, t0 + 4 * MIN, anyPlaying = false)
        assertTrue(quiet.statuses.isEmpty())
        assertTrue(quiet.state.paused.isEmpty())
        assertNull(quiet.nextChangeAtMs)
    }

    @Test
    fun `only a game in play is paused - a final or a scheduled game never is`() {
        val shown = mapOf(watchedKey to status("e1", ScoreState.POST, final = true), otherKey to status("e2", ScoreState.PRE))
        val before = SpineReturn.apply(shown, shown, shown, rows, emptySet(), emptySet(), false, SpineReturn.State(), t0, config)
        val playing = SpineReturn.apply(shown, shown, before.statuses, rows, emptySet(), setOf(watchedKey), true, before.state, t0 + MIN, config)
        val quiet = SpineReturn.apply(emptyMap(), emptyMap(), playing.statuses, rows, allKeys, setOf(watchedKey), true, playing.state, t0 + 5 * MIN, config)
        assertTrue(quiet.statuses.isEmpty())
        assertTrue(quiet.state.paused.isEmpty())
    }

    @Test
    fun `a game with no usual length is kept only while it is the one played, and waits on its answer at the return`() {
        val cricket = AlertFixtures.item(name = "India vs Australia", id = "cricket", startMs = start, isLive = true, sport = "Cricket")
        val keyOf = cricket.streamKey
        val shown = mapOf(keyOf to status("c1"))
        val listed = mapOf(keyOf to cricket)
        val before = SpineReturn.apply(shown, shown, shown, listed, emptySet(), emptySet(), false, SpineReturn.State(), t0, config)
        val playing = SpineReturn.apply(shown, shown, before.statuses, listed, emptySet(), setOf("movie"), true, before.state, t0 + MIN, config)
        val quiet = SpineReturn.apply(emptyMap(), emptyMap(), playing.statuses, listed, setOf(keyOf), setOf("movie"), true, playing.state, t0 + 5 * MIN, config)
        assertFalse(keyOf in quiet.statuses)
        assertTrue(keyOf in quiet.state.expired)
        val back = SpineReturn.apply(emptyMap(), emptyMap(), quiet.statuses, listed, setOf(keyOf), emptySet(), false, quiet.state, t0 + 10 * MIN, config)
        assertFalse(keyOf in back.statuses)
        assertTrue(keyOf in back.resuming)
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
