package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Test

class SportsLiveTeamFirstFocusTest {
    @Test
    fun `a Team page opens on its first game, never on Follow`() {
        assertEquals(TeamFirstFocus.BODY, teamFirstFocus(failed = false, hasData = true, offReveal = false))
    }

    @Test
    fun `while the games load the header holds focus until they arrive`() {
        assertEquals(TeamFirstFocus.HEADER, teamFirstFocus(failed = false, hasData = false, offReveal = false))
    }

    @Test
    fun `Reveal keeps first focus under Off and the failure card keeps it while shown`() {
        assertEquals(TeamFirstFocus.REVEAL, teamFirstFocus(failed = false, hasData = true, offReveal = true))
        assertEquals(TeamFirstFocus.REVEAL, teamFirstFocus(failed = false, hasData = false, offReveal = true))
        assertEquals(TeamFirstFocus.FAILURE, teamFirstFocus(failed = true, hasData = false, offReveal = false))
        assertEquals(TeamFirstFocus.FAILURE, teamFirstFocus(failed = true, hasData = true, offReveal = true))
    }
}
