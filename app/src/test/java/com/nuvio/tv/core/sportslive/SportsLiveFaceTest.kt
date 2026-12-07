package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SportsLiveFaceTest {
    @Test
    fun `the kill switch ships off`() {
        assertFalse(SportsLiveFace.MATCHDAY_PREVIEW)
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
}
