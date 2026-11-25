package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #551: a tab chosen while its state is still being built. */
class SportsLiveTabSwitchTest {

    private val pendingResults = SportsLiveTabSwitch(chosen = SportsLiveTab.RESULTS, built = SportsLiveTab.LIVE_NOW)
    private val results = SportsLiveTabSwitch(chosen = SportsLiveTab.RESULTS, built = SportsLiveTab.RESULTS)
    private val liveNow = SportsLiveTabSwitch(chosen = SportsLiveTab.LIVE_NOW, built = SportsLiveTab.LIVE_NOW)

    @Test
    fun `Results chosen over Live now is pending and OK waits instead of entering Live now's list`() {
        assertTrue(pendingResults.pending)
        assertFalse(pendingResults.okEntersList)
        assertNull(pendingResults.okTarget(resultsTop = "results-top", listEntry = "live-now-first-row"))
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

    // Review F2: Results has no list card, so OK on its tab went nowhere even once loaded.
    @Test
    fun `OK on a built Results tab goes to Results' first stop, on another tab to its list`() {
        assertEquals("results-top", results.okTarget(resultsTop = "results-top", listEntry = null))
        assertEquals("first-row", liveNow.okTarget(resultsTop = "results-top", listEntry = "first-row"))
        assertNull(liveNow.okTarget(resultsTop = "results-top", listEntry = null))
    }

    // Review F1: a null Down let a free focus search land on the docked mini player, where OK expands the game.
    @Test
    fun `Down from the header stays put while pending and enters the content once built`() {
        assertEquals("cancel", pendingResults.downTarget(cancel = "cancel", resultsTop = "results-top", contentEntry = "first-row"))
        assertEquals("results-top", results.downTarget(cancel = "cancel", resultsTop = "results-top", contentEntry = "first-row"))
        assertEquals("first-row", liveNow.downTarget(cancel = "cancel", resultsTop = "results-top", contentEntry = "first-row"))
    }

    // Review F5: Results landing before its rows dropped the slot, the mini player jumped to the corner.
    @Test
    fun `the mini player keeps its slot while pending, while Results loads and while another board is built`() {
        assertTrue(pendingResults.awaitingStage(boardPending = false, resultsLoading = false))
        assertTrue(results.awaitingStage(boardPending = true, resultsLoading = true))
        assertFalse(results.awaitingStage(boardPending = true, resultsLoading = false))
        assertTrue(liveNow.awaitingStage(boardPending = true, resultsLoading = false))
        assertFalse(liveNow.awaitingStage(boardPending = false, resultsLoading = true))
    }

    // Review F3: under Scores Off Results has no tab label, so its requester is never attached.
    @Test
    fun `a hidden chosen tab makes the first shown tab the active one`() {
        val offTabs = SportsLiveTab.entries.filter { it != SportsLiveTab.RESULTS }
        assertEquals(offTabs.first(), sportsLiveActiveTab(SportsLiveTab.RESULTS, offTabs))
        assertEquals(SportsLiveTab.REPLAYS, sportsLiveActiveTab(SportsLiveTab.REPLAYS, offTabs))
        assertEquals(SportsLiveTab.RESULTS, sportsLiveActiveTab(SportsLiveTab.RESULTS, SportsLiveTab.entries))
    }
}
