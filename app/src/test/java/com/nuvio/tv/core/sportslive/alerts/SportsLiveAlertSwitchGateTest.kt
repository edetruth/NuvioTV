package com.nuvio.tv.core.sportslive.alerts

import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #481: an alert's OK makes before it breaks. One rule for every screen it can switch on. */
class SportsLiveAlertSwitchGateTest {

    private val gate = SportsLiveAlertSwitchGate

    @Test
    fun `a game known dead never replaces what plays`() {
        assertEquals(SwitchStep.STAY_DEAD, gate.before(SportsLiveReadyMark.NO_STREAM, readyFresh = false, protects = true))
    }

    @Test
    fun `with nothing playing the gate always lets Watch go as before 481, a game known dead included (Q4)`() {
        listOf(SportsLiveReadyMark.NO_STREAM, SportsLiveReadyMark.READY, null).forEach { mark ->
            assertEquals(SwitchStep.SWITCH, gate.before(mark, readyFresh = false, protects = false))
        }
    }

    @Test
    fun `a game Ready with a freshly verified link switches at once`() {
        listOf(true, false).forEach { protects ->
            assertEquals(SwitchStep.SWITCH, gate.before(SportsLiveReadyMark.READY, readyFresh = true, protects = protects))
        }
    }

    @Test
    fun `an unknown game is checked first when something plays`() {
        assertEquals(SwitchStep.CHECK, gate.before(null, readyFresh = false, protects = true))
    }

    @Test
    fun `a Ready game whose link was verified a while ago is checked again first when something plays`() {
        assertEquals(SwitchStep.CHECK, gate.before(SportsLiveReadyMark.READY, readyFresh = false, protects = true))
    }

    @Test
    fun `with nothing playing an unknown game opens as today with no extra check (Q4)`() {
        assertEquals(SwitchStep.SWITCH, gate.before(null, readyFresh = false, protects = false))
        assertEquals(SwitchStep.SWITCH, gate.before(SportsLiveReadyMark.READY, readyFresh = false, protects = false))
    }

    @Test
    fun `after the check with no background start, Ready switches, dead, busy and untestable links stay (804 stop-rule split)`() {
        assertEquals(SwitchStep.SWITCH, gate.after(SwitchCheck.READY))
        assertEquals(SwitchStep.STAY_DEAD, gate.after(SwitchCheck.DEAD))
        assertEquals(SwitchStep.STAY_BUSY, gate.after(SwitchCheck.BUSY))
        assertEquals(SwitchStep.STAY_UNVERIFIABLE, gate.after(SwitchCheck.UNVERIFIABLE))
    }

    @Test
    fun `with a background start allowed, Ready and untestable links switch at their first frame, dead and busy still stay (804)`() {
        assertEquals(SwitchStep.SWITCH_ON_FIRST_FRAME, gate.after(SwitchCheck.READY, backgroundStart = true))
        assertEquals(SwitchStep.SWITCH_ON_FIRST_FRAME, gate.after(SwitchCheck.UNVERIFIABLE, backgroundStart = true))
        assertEquals(SwitchStep.STAY_DEAD, gate.after(SwitchCheck.DEAD, backgroundStart = true))
        assertEquals(SwitchStep.STAY_BUSY, gate.after(SwitchCheck.BUSY, backgroundStart = true))
    }

    @Test
    fun `a fresh Ready game goes at its first frame when a background start may run, never while nothing plays (804 Q1)`() {
        assertEquals(
            SwitchStep.SWITCH_ON_FIRST_FRAME,
            gate.before(SportsLiveReadyMark.READY, readyFresh = true, protects = true, backgroundStart = true)
        )
        assertEquals(SwitchStep.SWITCH, gate.before(SportsLiveReadyMark.READY, readyFresh = true, protects = false, backgroundStart = true))
        assertEquals(SwitchStep.STAY_DEAD, gate.before(SportsLiveReadyMark.NO_STREAM, readyFresh = false, protects = true, backgroundStart = true))
        assertEquals(SwitchStep.CHECK, gate.before(null, readyFresh = false, protects = true, backgroundStart = true))
    }

    @Test
    fun `the full player, a movie, dual screen and the mini player are protected, browsing is not`() {
        assertTrue(gate.protects(SportsLiveWatching(inPlayer = true, sportsPlayback = true)))
        assertTrue(gate.protects(SportsLiveWatching(inPlayer = true, sportsPlayback = false)))
        assertTrue(gate.protects(SportsLiveWatching(dual = true)))
        assertTrue(gate.protects(SportsLiveWatching(miniPlaying = true)))
        assertFalse(gate.protects(SportsLiveWatching()))
        assertFalse(gate.protects(SportsLiveWatching(sportsLiveScreen = true)))
    }
}
