package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #1226: back on Live now after more than 90 s (Details, the player), the kept board is refused (#610) and the list lists
 * nothing until it is rebuilt. That pending list is no change: the card left keeps focus and the stage once the rows are
 * back ([sportsLiveListChange]), never the tab row and the first row. Each case states the state after each transition.
 */
class SportsLiveReturnAfterReloadTest {

    private val left = listOf("a", "x", "b")

    // Case 1: X still listed after the reload.
    @Test
    fun `a pending list after a long absence keeps the card left and the rows coming back keep it`() {
        // Back: the board is refused, the list lists nothing yet.
        assertEquals(SportsLiveListChange.Wait, sportsLiveListChange(left, emptyList(), focusedKey = "x", pending = true))
        // The rebuilt board lands with X still listed.
        val rebuilt = listOf("a", "x", "b")
        assertEquals(SportsLiveListChange.Keep, sportsLiveListChange(left, rebuilt, focusedKey = "x", pending = false))
        assertEquals("x", sportsLiveReturnTarget(rebuilt, left, focusedKey = "x", watchedKey = null))
        assertEquals("x", sportsLiveStageKey(rebuilt, focusedKey = "x", miniKey = null))
    }

    // Case 2: the reload dropped X.
    @Test
    fun `a card the reload dropped hands focus and the stage to its nearest row never the first`() {
        assertEquals(SportsLiveListChange.Wait, sportsLiveListChange(left, emptyList(), focusedKey = "x", pending = true))
        val rebuilt = listOf("a", "b", "c")
        assertEquals(SportsLiveListChange.Move("b"), sportsLiveListChange(left, rebuilt, focusedKey = "x", pending = false))
        assertEquals("b", sportsLiveReturnTarget(rebuilt, left, focusedKey = "x", watchedKey = null))
        assertEquals("b", sportsLiveStageKey(rebuilt, focusedKey = "b", miniKey = null))
    }

    // Case 3: the board goes pending while the section stays on screen (same tab and filter).
    @Test
    fun `a board rebuilt on screen keeps the focused card through the pending frames`() {
        val shown = listOf("a", "x", "b")
        assertEquals(SportsLiveListChange.Wait, sportsLiveListChange(shown, emptyList(), focusedKey = "x", pending = true))
        assertEquals(SportsLiveListChange.Keep, sportsLiveListChange(shown, listOf("x", "a", "b"), focusedKey = "x", pending = false))
    }

    // Case 4: a built list that is really empty still clears the card (focus goes to the tab, the empty card shows).
    @Test
    fun `a built empty list is a removal of the focused card`() {
        assertEquals(SportsLiveListChange.Move(null), sportsLiveListChange(left, emptyList(), focusedKey = "x", pending = false))
    }

    // Case 4b (review BLOCK): pending, then the board lands genuinely empty. The list keys stay [] so only the pending
    // flag changes: the effect is keyed on it, and the card left moves to the tab.
    @Test
    fun `a pending list that lands empty moves focus off the removed card`() {
        assertEquals(SportsLiveListChange.Wait, sportsLiveListChange(left, emptyList(), focusedKey = "x", pending = true))
        assertEquals(SportsLiveListChange.Move(null), sportsLiveListChange(left, emptyList(), focusedKey = "x", pending = false))
    }

    // Case 5: nothing focused (a fresh open): nothing moves.
    @Test
    fun `nothing focused moves nothing`() {
        assertEquals(SportsLiveListChange.Keep, sportsLiveListChange(left, listOf("c"), focusedKey = null, pending = false))
        assertEquals(SportsLiveListChange.Wait, sportsLiveListChange(left, emptyList(), focusedKey = null, pending = true))
    }

    // Case 6: a merge folded X into the card Y listed now (#785): focus goes to Y, not the next row.
    @Test
    fun `a card folded into another listed card hands focus to that card`() {
        val change = sportsLiveListChange(left, listOf("a", "y", "b"), focusedKey = "x", pending = false) { key -> "y".takeIf { key == "x" } }
        assertEquals(SportsLiveListChange.Move("y"), change)
    }
}
