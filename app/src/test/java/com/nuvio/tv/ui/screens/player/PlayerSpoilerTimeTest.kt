package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSpoilerTimeTest {
    @Test
    fun `a hidden replay shows the position only`() {
        assertEquals(formatTime(754_000L), playerTimeText(754_000L, 7_200_000L, hideLength = true))
    }

    @Test
    fun `an ordinary title keeps position and total`() {
        assertEquals("${formatTime(754_000L)} / ${formatTime(7_200_000L)}", playerTimeText(754_000L, 7_200_000L, hideLength = false))
    }

    @Test
    fun `a hidden replay never shows Ends at`() {
        assertFalse(playerShowsEndsAt(isLive = false, hideLength = true))
        assertTrue(playerShowsEndsAt(isLive = false, hideLength = false))
        assertFalse(playerShowsEndsAt(isLive = true, hideLength = false))
    }

    @Test
    fun `a hidden replay shows no chapters and an ordinary title keeps them`() {
        val chapters = listOf("Kickoff", "Overtime")
        assertEquals(emptyList<String>(), playerChaptersShown(chapters, hideLength = true))
        assertEquals(chapters, playerChaptersShown(chapters, hideLength = false))
    }

    @Test
    fun `a hidden replay offers no next episode card or auto advance`() {
        assertFalse(playerNextEpisodeAllowed(hideLength = true))
        assertTrue(playerNextEpisodeAllowed(hideLength = false))
    }
}
