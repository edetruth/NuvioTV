package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #804 / #824: when a switch may start the game in a second, hidden player, and the Q2 "Watch again" force. */
class SportsLiveBackgroundStartRuleTest {

    private val rule = SportsLiveBackgroundStartRule

    private fun allowed(
        enabled: Boolean = true,
        dual: Boolean = false,
        inPip: Boolean = false,
        decoderLimitSeen: Boolean = false,
        lowMemory: Boolean = false
    ) = rule.allowed(enabled, dual, inPip, decoderLimitSeen, lowMemory)

    @Test
    fun `a background start runs on a TV with nothing against it`() {
        assertTrue(allowed())
        assertTrue("approach A is on", SportsLiveBackgroundStartRule.ENABLED)
    }

    @Test
    fun `no background start with the flag off, dual screen on, in picture-in-picture, after a decoder limit, or low on memory`() {
        assertFalse("flag off: fallback B", allowed(enabled = false))
        assertFalse("dual screen: a third decoder", allowed(dual = true))
        assertFalse("picture-in-picture", allowed(inPip = true))
        assertFalse("a decoder limit seen on this TV (106)", allowed(decoderLimitSeen = true))
        assertFalse("low memory", allowed(lowMemory = true))
    }

    @Test
    fun `nothing playing goes as always, else the background start or the check`() {
        assertEquals(SportsLiveSwitchMode.NONE, rule.mode(protects = false, allowed = true))
        assertEquals(SportsLiveSwitchMode.NONE, rule.mode(protects = false, allowed = false))
        assertEquals(SportsLiveSwitchMode.BACKGROUND, rule.mode(protects = true, allowed = true))
        assertEquals(SportsLiveSwitchMode.CHECK, rule.mode(protects = true, allowed = false))
    }

    @Test
    fun `a second Watch on a game that could not be checked forces it, once and only within the window (Q2)`() {
        val force = SportsLiveForceSwitch()
        assertFalse("nothing noted", force.take("g", 0))
        force.note("g", 1_000)
        assertFalse("another game", force.take("h", 2_000))
        assertTrue(force.take("g", 1_000 + SportsLiveForceSwitch.WINDOW_MS - 1))
        assertFalse("once only", force.take("g", 1_000 + SportsLiveForceSwitch.WINDOW_MS - 1))

        force.note("g", 50_000)
        assertFalse("too late", force.take("g", 50_000 + SportsLiveForceSwitch.WINDOW_MS))
    }

    @Test
    fun `the newest game noted replaces the one before`() {
        val force = SportsLiveForceSwitch()
        force.note("g", 0)
        force.note("h", 10)
        assertFalse(force.take("g", 20))
        assertTrue(force.take("h", 20))
    }
}
