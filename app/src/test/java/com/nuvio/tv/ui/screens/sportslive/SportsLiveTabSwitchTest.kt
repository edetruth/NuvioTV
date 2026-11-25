package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #551: a tab chosen while its state is still being built. */
class SportsLiveTabSwitchTest {

    @Test
    fun `Results chosen over Live now is pending and OK waits instead of entering Live now's list`() {
        val switch = SportsLiveTabSwitch(chosen = SportsLiveTab.RESULTS, built = SportsLiveTab.LIVE_NOW)
        assertTrue(switch.pending)
        assertFalse(switch.okEntersList)
    }

    @Test
    fun `once the chosen tab is built OK enters its list`() {
        for (tab in SportsLiveTab.entries) {
            val switch = SportsLiveTabSwitch(chosen = tab, built = tab)
            assertFalse(switch.pending)
            assertTrue(switch.okEntersList)
        }
    }

    @Test
    fun `every other pair is pending`() {
        for (chosen in SportsLiveTab.entries) for (built in SportsLiveTab.entries) {
            if (chosen == built) continue
            assertTrue(SportsLiveTabSwitch(chosen, built).pending)
        }
    }
}
