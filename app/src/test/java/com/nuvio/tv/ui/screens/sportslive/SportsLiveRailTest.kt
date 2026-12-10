package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.sportslive.matchday.MatchdayCardWidth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.unit.dp

class SportsLiveRailTest {

    @Test
    fun `the rail is hidden on Sports and Live whatever the user setting`() {
        assertTrue(sportsLiveRailHidden(Screen.SportsLive.route, userCollapsed = false))
        assertTrue(sportsLiveRailHidden(Screen.SportsLive.route, userCollapsed = true))
    }

    @Test
    fun `the rail follows the user setting on every other route and comes back when leaving`() {
        assertFalse(sportsLiveRailHidden(Screen.Home.route, userCollapsed = false))
        assertFalse(sportsLiveRailHidden(null, userCollapsed = false))
        assertTrue(sportsLiveRailHidden(Screen.Home.route, userCollapsed = true))
        // Sports & Live then Home again: derived from the route on each read, nothing stored.
        assertFalse(sportsLiveRailHidden(Screen.Home.route, userCollapsed = false))
    }

    @Test
    fun `Matchday cards are the design width`() {
        assertEquals(235.dp, MatchdayCardWidth)
    }
}
