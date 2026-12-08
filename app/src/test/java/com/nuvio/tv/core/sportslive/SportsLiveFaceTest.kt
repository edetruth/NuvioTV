package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLiveFaceTest {
    @Test
    fun `the preview is offered, and nobody is on it until they choose it`() {
        assertTrue(SportsLiveFace.MATCHDAY_PREVIEW)
        // Nothing stored (a new profile, an old install) is Classic; the choice not yet read is unknown, never Matchday.
        assertEquals(SportsLiveFace.CLASSIC, SportsLiveFace.of(false, available = SportsLiveFace.MATCHDAY_PREVIEW))
        assertNull(SportsLiveFace.of(null, available = SportsLiveFace.MATCHDAY_PREVIEW))
    }

    @Test
    fun `unavailable is Classic whatever is stored`() {
        for (stored in listOf(null, true, false)) {
            assertEquals(SportsLiveFace.CLASSIC, SportsLiveFace.of(stored, available = false))
        }
    }

    @Test
    fun `available follows the stored choice and is unknown until read`() {
        assertNull(SportsLiveFace.of(null, available = true))
        assertEquals(SportsLiveFace.MATCHDAY, SportsLiveFace.of(true, available = true))
        assertEquals(SportsLiveFace.CLASSIC, SportsLiveFace.of(false, available = true))
    }

    @Test
    fun `the first frame is Classic until the choice says Matchday`() {
        // #994: an unread choice draws Classic at once (never a blank frame); only a stored Matchday choice draws Matchday.
        assertEquals(SportsLiveFace.CLASSIC, SportsLiveFace.drawnFor(null))
        assertEquals(SportsLiveFace.CLASSIC, SportsLiveFace.drawnFor(SportsLiveFace.CLASSIC))
        assertEquals(SportsLiveFace.MATCHDAY, SportsLiveFace.drawnFor(SportsLiveFace.MATCHDAY))
    }
}
