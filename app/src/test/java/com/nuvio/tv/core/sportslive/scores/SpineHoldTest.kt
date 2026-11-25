package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** live.29 #490 (no flicker on a failed poll) and #489 (ESPN down / paused, never failed), at pinned clocks. */
class SpineHoldTest {

    private val t0 = Instant.parse("2026-11-23T00:30:00Z").toEpochMilli() // 19:30 ET, Saturday's busy clock
    private val hold = 3 * 60_000L
    private val inPlay = SpineStatus("e1", ScoreState.IN, held = false, startMs = t0 - 3_600_000L, mayResume = false, kept = false)

    private fun SpineHold.Result.next(served: Map<String, SpineStatus>, nowMs: Long) =
        SpineHold.apply(served, statuses, memory, nowMs, hold)

    @Test
    fun `one failed poll keeps a confirmed game in play for the hold, then it drops once, with no further work`() {
        var r = SpineHold.apply(mapOf("k" to inPlay), emptyMap(), TruthMemory(), t0, hold)
        assertEquals(inPlay, r.statuses["k"])
        // Served in play: one renewal wake per hold (S2).
        assertEquals(t0 + hold, r.nextChangeAtMs)
        // Two minutes later the repository drops the stale score: still in play, marked silent.
        val gone = t0 + 2 * 60_000L
        r = r.next(emptyMap(), gone)
        assertEquals(ScoreState.IN, r.statuses["k"]?.state)
        assertTrue(r.statuses.getValue("k").silent)
        assertEquals(gone + hold, r.nextChangeAtMs)
        // A recompute inside the hold changes nothing and keeps the same wake.
        r = r.next(emptyMap(), gone + 60_000L)
        assertTrue(r.statuses.getValue("k").silent)
        assertEquals(gone + hold, r.nextChangeAtMs)
        // Run to idle: one wake drops it, then nothing is due.
        var wakes = 0
        while (true) {
            val at = r.nextChangeAtMs ?: break
            assertTrue(wakes++ < 5)
            r = r.next(emptyMap(), at)
        }
        assertEquals(1, wakes)
        assertTrue(r.statuses.isEmpty())
        assertTrue(r.memory.lastInAt.isEmpty())
        assertTrue("e1" in r.memory.wasIn)
    }

    @Test
    fun `a real answer replaces the hold at once, and a lost feed slot coming back renews it`() {
        val silent = SpineHold.apply(mapOf("k" to inPlay), emptyMap(), TruthMemory(), t0, hold).next(emptyMap(), t0 + 60_000L)
        assertTrue(silent.statuses.getValue("k").silent)
        val final = inPlay.copy(state = ScoreState.POST)
        val ended = silent.next(mapOf("k" to final), t0 + 90_000L)
        assertEquals(final, ended.statuses["k"])
        assertNull(ended.nextChangeAtMs)
        // The slot comes back with the game still in play: served again, no longer silent.
        val back = silent.next(mapOf("k" to inPlay), t0 + 2 * 60_000L)
        assertFalse(back.statuses.getValue("k").silent)
        assertEquals(t0 + 2 * 60_000L + hold, back.nextChangeAtMs)
        assertEquals(t0 + 2 * 60_000L, back.memory.lastInAt["e1"])
    }

    @Test
    fun `only a game in play is held - a scheduled game that drops out goes at once, a held final is held`() {
        val pre = inPlay.copy(state = ScoreState.PRE)
        val r = SpineHold.apply(mapOf("k" to pre), emptyMap(), TruthMemory(), t0, hold).next(emptyMap(), t0 + 1_000L)
        assertTrue(r.statuses.isEmpty())
        val heldFinal = inPlay.copy(state = ScoreState.POST, held = true)
        val h = SpineHold.apply(mapOf("k" to heldFinal), emptyMap(), TruthMemory(), t0, hold).next(emptyMap(), t0 + 1_000L)
        assertTrue(h.statuses.getValue("k").silent)
    }

    @Test
    fun `review S2 - hours asleep, a clock step back or a sibling card's final hold nothing`() {
        val served = SpineHold.apply(mapOf("k" to inPlay), emptyMap(), TruthMemory(), t0, hold)
        // Four hours later (the TV slept, nothing woke it): no fresh red.
        assertTrue(served.next(emptyMap(), t0 + 4 * 3_600_000L).statuses.isEmpty())
        // The clock stepped back an hour: nothing is held either.
        assertTrue(served.next(emptyMap(), t0 - 3_600_000L).statuses.isEmpty())
        // Kept fresh by its renewal wakes, a game served for an hour is still held when it drops out.
        var r = served
        while (r.nextChangeAtMs!! < t0 + 3_600_000L) r = r.next(mapOf("k" to inPlay), r.nextChangeAtMs!!)
        val drop = r.nextChangeAtMs!! + 30_000L
        assertTrue(r.next(emptyMap(), drop).statuses.getValue("k").silent)
        // Two cards of one game: one gets ESPN's final, the other drops out - no hold for it.
        val two = SpineHold.apply(mapOf("k1" to inPlay, "k2" to inPlay), emptyMap(), TruthMemory(), t0, hold)
        val after = two.next(mapOf("k1" to inPlay.copy(state = ScoreState.POST)), t0 + 30_000L)
        assertEquals(setOf("k1"), after.statuses.keys)
    }

    @Test
    fun `a kept score never starts or renews a hold`() {
        val kept = inPlay.copy(kept = true)
        val r = SpineHold.apply(mapOf("k" to kept), emptyMap(), TruthMemory(), t0, hold)
        assertTrue(r.memory.lastInAt.isEmpty())
        assertTrue(r.next(emptyMap(), t0 + 1_000L).statuses.isEmpty())
    }

    @Test
    fun `a wake is always at least a second ahead`() {
        val first = SpineHold.apply(mapOf("k" to inPlay), emptyMap(), TruthMemory(), t0, 500L)
        val r = SpineHold.apply(emptyMap(), first.statuses, first.memory, t0 + 1L, 500L)
        assertEquals(t0 + 1L + TruthMemory.MIN_WAKE_MS, r.nextChangeAtMs)
    }

    @Test
    fun `a board's condition - failing, answered, waiting, paused - and a league's merge`() {
        assertEquals(SpineFeedCondition.FAILING, SpineFeedCondition.of(failures = 1, fetched = true, fresh = true))
        assertEquals(SpineFeedCondition.ANSWERED, SpineFeedCondition.of(failures = 0, fetched = true, fresh = true))
        assertEquals(SpineFeedCondition.WAITING, SpineFeedCondition.of(failures = 0, fetched = false, fresh = false))
        assertEquals(SpineFeedCondition.PAUSED, SpineFeedCondition.of(failures = 0, fetched = true, fresh = false))
        assertEquals(
            SpineFeedCondition.ANSWERED,
            SpineFeedCondition.merge(listOf(SpineFeedCondition.FAILING, SpineFeedCondition.ANSWERED))
        )
        assertEquals(SpineFeedCondition.FAILING, SpineFeedCondition.merge(listOf(SpineFeedCondition.PAUSED, SpineFeedCondition.FAILING)))
        assertEquals(SpineFeedCondition.WAITING, SpineFeedCondition.merge(emptyList()))
        // A league: today decides; yesterday only when today was not asked (review S1).
        assertEquals(SpineFeedCondition.FAILING, SpineFeedCondition.league(SpineFeedCondition.FAILING, SpineFeedCondition.ANSWERED))
        assertEquals(SpineFeedCondition.ANSWERED, SpineFeedCondition.league(null, SpineFeedCondition.ANSWERED))
        assertEquals(SpineFeedCondition.WAITING, SpineFeedCondition.league(null, null))
    }

    @Test
    fun `ESPN down - warming, up, degraded, down after the set time, and one answer ends it`() {
        var clock = t0
        val health = EspnFeedHealth { clock }
        val down = 60_000L
        val nba = EspnFeedKey.scoreboard(EspnLeagueMap.NBA, EspnDay.of(t0))
        val nhl = EspnFeedKey.scoreboard(EspnLeagueMap.NHL, EspnDay.of(t0))
        assertEquals(SpineState.WARMING, health.spineState(clock, down))
        health.recordSuccess(nba)
        health.recordSuccess(nhl)
        assertEquals(SpineState.UP, health.spineState(clock, down))
        clock += 30_000L
        health.recordFailure(nhl, FeedFailureKind.NETWORK)
        assertEquals(SpineState.DEGRADED, health.spineState(clock, down))
        health.recordFailure(nba, FeedFailureKind.TIMEOUT)
        val allFailing = clock
        clock = allFailing + down - 1
        assertEquals(SpineState.DEGRADED, health.spineState(clock, down))
        clock = allFailing + down
        assertEquals(SpineState.DOWN, health.spineState(clock, down))
        health.recordSuccess(nba)
        assertEquals(SpineState.DEGRADED, health.spineState(clock, down))
        health.recordSuccess(nhl)
        assertEquals(SpineState.UP, health.spineState(clock, down))
    }

    @Test
    fun `review S8 - a Game page summary never keeps the spine up, and a cold open failing stays warming until down`() {
        var clock = t0
        val health = EspnFeedHealth { clock }
        val down = 60_000L
        val nba = EspnFeedKey.scoreboard(EspnLeagueMap.NBA, EspnDay.of(t0))
        health.recordFailure(nba, FeedFailureKind.NETWORK)
        assertEquals(SpineState.WARMING, health.spineState(clock, down))
        health.recordSuccess(EspnFeedKey.SUMMARY)
        clock += down
        health.recordFailure(nba, FeedFailureKind.NETWORK)
        assertEquals(SpineState.DOWN, health.spineState(clock, down))
    }
}
