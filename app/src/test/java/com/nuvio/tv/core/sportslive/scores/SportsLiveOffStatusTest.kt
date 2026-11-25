package com.nuvio.tv.core.sportslive.scores

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** live.29 step 2c: Scores Off "C-start" at pinned clocks (23 Nov 2026, 19:30 ET). */
class SportsLiveOffStatusTest {

    private val t0 = Instant.parse("2026-11-23T00:30:00Z").toEpochMilli()
    private val nba = EspnLeague("basketball", "nba")
    private val soccer = EspnLeague("soccer", "eng.1")

    private fun event(state: ScoreState, league: EspnLeague = nba, clock: String? = null, start: Long = t0) = ScoreSnapshot(
        eventId = "e1", league = league, startMs = start, state = state, clockText = clock, isFinal = false,
        home = ScoreTeam("1", "A", "A", "A", "A", "A", null, null, emptyList()),
        away = ScoreTeam("2", "B", "B", "B", "B", "B", null, null, emptyList())
    )

    @Test
    fun `only in play and the two approved words are noticed`() {
        assertTrue(SportsLiveOffStatus.observe(event(ScoreState.IN), t0)!!.inPlay)
        assertNull(SportsLiveOffStatus.observe(event(ScoreState.POST), t0))
        assertNull(SportsLiveOffStatus.observe(event(ScoreState.PRE), t0))
        assertNull(SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Rain Delay"), t0))
        assertNull(SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Suspended"), t0))
        assertEquals("Postponed", SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Postponed"), t0)!!.offWord)
        assertEquals("Cancelled", SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Canceled"), t0)!!.offWord)
    }

    @Test
    fun `an early final or silence never ends a game that was seen in play`() {
        val seen = SportsLiveOffStatus.observe(event(ScoreState.IN), t0)
        val afterFinal = SportsLiveOffStatus.merge(seen, SportsLiveOffStatus.observe(event(ScoreState.POST), t0 + 60 * 60_000L))
        assertEquals(seen, afterFinal)
        assertEquals(seen, SportsLiveOffStatus.merge(seen, SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Postponed"), t0 + 1)))
        val (status, _) = SportsLiveOffStatus.served(afterFinal!!, t0 + 90 * 60_000L, delayMs = 0L)
        assertEquals(ScoreState.IN, status?.state)
    }

    @Test
    fun `in play wins over an earlier postponement`() {
        val off = SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Postponed"), t0)
        val merged = SportsLiveOffStatus.merge(off, SportsLiveOffStatus.observe(event(ScoreState.IN), t0 + 5_000L))
        assertTrue(merged!!.inPlay)
    }

    @Test
    fun `it ends only by the clock - basketball at start plus length plus late start plus buffer`() {
        val seen = SportsLiveOffStatus.observe(event(ScoreState.IN), t0 + 10 * 60_000L)!!
        val end = t0 + (180 + 20 + 30) * 60_000L
        assertEquals(end, SportsLiveOffStatus.endsAt(seen))
        val (before, next) = SportsLiveOffStatus.served(seen, end - 1, delayMs = 0L)
        assertEquals(ScoreState.IN, before?.state)
        assertEquals(end, next)
        val (after, none) = SportsLiveOffStatus.served(seen, end, delayMs = 0L)
        assertNull(after)
        assertNull(none)
    }

    @Test
    fun `soccer uses its own length and an unknown sport the longer default`() {
        assertEquals(t0 + (175 + 20 + 30) * 60_000L, SportsLiveOffStatus.endsAt(SportsLiveOffStatus.observe(event(ScoreState.IN, soccer), t0)!!))
        assertEquals(t0 + (240 + 20 + 30) * 60_000L, SportsLiveOffStatus.endsAt(SportsLiveOffStatus.observe(event(ScoreState.IN, EspnLeague("golf", "pga")), t0)!!))
    }

    @Test
    fun `the score delay holds the red back and a status carries no score or clock`() {
        val seen = SportsLiveOffStatus.observe(event(ScoreState.IN), t0 + 10 * 60_000L)!!
        val (early, wake) = SportsLiveOffStatus.served(seen, t0 + 10 * 60_000L + 30_000L, delayMs = 60_000L)
        assertNull(early)
        assertEquals(seen.seenAt + 60_000L, wake)
        val (ready, _) = SportsLiveOffStatus.served(seen, seen.seenAt + 60_000L, delayMs = 60_000L)
        assertEquals(false, ready!!.held)
        assertEquals(ScoreState.IN, ready.state)
        assertNull(ready.offText)
    }

    @Test
    fun `a postponed game shows its word at once and leaves with the clock`() {
        val seen = SportsLiveOffStatus.observe(event(ScoreState.OFF, clock = "Postponed"), t0)!!
        val (status, _) = SportsLiveOffStatus.served(seen, t0, delayMs = 120_000L)
        assertEquals(ScoreState.OFF, status!!.state)
        assertEquals("Postponed", status.offText)
        assertNull(SportsLiveOffStatus.served(seen, SportsLiveOffStatus.endsAt(seen), 0L).first)
    }

    @Test
    fun `a game with no start time ends from when it was first seen`() {
        val e = event(ScoreState.IN).copy(timeValid = false)
        val seen = SportsLiveOffStatus.observe(e, t0 + 1_000L)!!
        assertNull(seen.startMs)
        assertEquals(t0 + 1_000L + (180 + 20 + 30) * 60_000L, SportsLiveOffStatus.endsAt(seen))
    }
}
