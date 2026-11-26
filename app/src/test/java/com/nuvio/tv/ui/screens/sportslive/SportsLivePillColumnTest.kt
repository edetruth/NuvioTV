package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** #600: the Team page's Replay pill column scales with the font scale, so rows with and without a pill line up. */
class SportsLivePillColumnTest {
    @Test
    fun `the pill column grows with the font scale and never shrinks below its base`() {
        assertEquals(64.dp, pillColumnWidth(1f))
        assertEquals(64.dp * 1.3f, pillColumnWidth(1.3f))
        assertEquals(64.dp, pillColumnWidth(0.85f))
    }
}
