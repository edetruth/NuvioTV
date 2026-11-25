package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 step 2a projection (review S5): final or not, ESPN's OFF words, and no TBD start. */
class SportsLiveSpineViewTest {

    @Test
    fun `review S5 - a POST ESPN does not call final is no final, OFF keeps its words, a TBD start is no kickoff`() {
        val final = AlertFixtures.final(110, 100)
        val notFinal = final.copy(isFinal = false)
        val off = AlertFixtures.pre().copy(state = ScoreState.OFF, clockText = "Postponed", mayResume = false)
        val tbd = AlertFixtures.pre().copy(timeValid = false)
        val live = AlertFixtures.live(50, 48, "Q2 5:00")
        val p = SportsLiveSpineView.project(mapOf("f" to final, "n" to notFinal, "o" to off, "t" to tbd, "l" to live), emptySet())
        assertTrue(p.getValue("f").isFinal)
        assertFalse(p.getValue("n").isFinal)
        assertEquals("Postponed", p.getValue("o").offText)
        assertNull(p.getValue("l").offText)
        assertNull(p.getValue("t").startMs)
        assertEquals(AlertFixtures.START, p.getValue("l").startMs)
        // A clock tick is no new status.
        assertEquals(p.getValue("l"), SportsLiveSpineView.project(mapOf("l" to AlertFixtures.live(52, 48, "Q2 4:30")), emptySet()).getValue("l"))
    }
}
