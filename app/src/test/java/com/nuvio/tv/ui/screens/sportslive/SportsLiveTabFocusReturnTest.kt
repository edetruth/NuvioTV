package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1266: back from Details after a long absence the tab row holds focus while the board is rebuilt. That focus must not
 * clear the card left before the return ran, else the return has no card and the stage shows the first game.
 */
class SportsLiveTabFocusReturnTest {

    @Test
    fun `tab row focus before the return ran keeps the card left`() {
        assertFalse(sportsLiveTabFocusClearsCard(sameTab = true, returnHandled = false))
    }

    @Test
    fun `tab row focus after the return ran clears the card as before`() {
        assertTrue(sportsLiveTabFocusClearsCard(sameTab = true, returnHandled = true))
    }

    @Test
    fun `another tab never clears the card here`() {
        assertFalse(sportsLiveTabFocusClearsCard(sameTab = false, returnHandled = true))
        assertFalse(sportsLiveTabFocusClearsCard(sameTab = false, returnHandled = false))
    }

    // Back from Details: the card left was saved, the tab row took focus, the rebuilt board lands: return goes to the card.
    @Test
    fun `back from Details lands on the left card after the tab row held focus`() {
        val left = listOf("a", "x", "b")
        var focusedKey: String? = "x"
        if (sportsLiveTabFocusClearsCard(sameTab = true, returnHandled = false)) focusedKey = null
        assertEquals("x", sportsLiveReturnTarget(left, left, focusedKey, watchedKey = null))
    }
}
