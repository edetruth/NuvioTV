package com.nuvio.tv.ui.screens.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #286: leaving dual screen for the full player never shows a source's name. */
class SportsLiveSourceNamesTest {

    private val names = SportsLiveSourceNameGate()

    @Test
    fun `a play from dual screen announces no source and its starting card names none`() {
        assertNull(names.opened("game", "Source A", hide = true))
        assertNull(names.shown("game", "Source A"))
    }

    @Test
    fun `a play from anywhere else announces and names its source`() {
        assertEquals("Source A", names.opened("game", "Source A", hide = false))
        assertEquals("Source A", names.shown("game", "Source A"))
    }

    @Test
    fun `another game keeps its source name after a play from dual screen`() {
        names.opened("game", null, hide = true)

        assertEquals("Source B", names.shown("other", "Source B"))
        assertEquals("Source B", names.shown(null, "Source B"))
    }

    @Test
    fun `the same game played again from elsewhere names its source again`() {
        names.opened("game", "Source A", hide = true)
        names.opened("game", "Source A", hide = false)

        assertEquals("Source A", names.shown("game", "Source A"))
    }
}
