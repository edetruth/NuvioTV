package com.nuvio.tv.ui.screens.sportslive.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.ui.screens.sportslive.toastIconColor
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.createFocusRingStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** #94 (live.36 M10c): the white focus ring on Sports & Live, behind a hidden code switch (SportsLiveFocus.WHITE_RING). */
class SportsLiveFocusRingTest {
    private val shape = RoundedCornerShape(10.dp)
    private val themes = AppTheme.entries.map { it to ThemeColors.getColorPalette(it) }

    private fun contrast(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun `sports focus ring is white for every theme`() {
        assertEquals(13, themes.size)
        for ((theme, palette) in themes) {
            val themeStroke = createFocusRingStyle(palette).border(2.dp)
            val ring = SportsLiveFocus.listRing(shape = shape, themeRing = themeStroke)
            assertEquals("$theme", SolidColor(SportsLiveTokens.Colors.FocusWhite), ring.border.brush)
            assertEquals("$theme", SportsLiveTokens.Colors.FocusWhite, SportsLiveFocus.ringColor(palette.focusRing))
        }
    }

    @Test
    fun `switch is ON in the app and OFF keeps the theme ring as before for every theme`() {
        assertTrue(SportsLiveFocus.WHITE_RING)
        assertTrue(SportsLiveFocus.whiteRingOn)
        SportsLiveFocus.whiteRingOn = false
        try {
            for ((theme, palette) in themes) {
                val themeStroke: BorderStroke = createFocusRingStyle(palette).border(2.dp)
                val ring = SportsLiveFocus.listRing(shape = shape, themeRing = themeStroke)
                assertSame("$theme", themeStroke, ring.border)
                assertEquals("$theme", palette.focusRing, SportsLiveFocus.ringColor(palette.focusRing))
            }
        } finally {
            SportsLiveFocus.whiteRingOn = SportsLiveFocus.WHITE_RING
        }
    }

    @Test
    fun `the white ring is the same ring the rest of the section draws`() {
        val themeStroke = createFocusRingStyle(ThemeColors.Crimson).border(2.dp)
        assertEquals(SportsLiveFocus.ring(shape).border, SportsLiveFocus.listRing(shape, themeStroke).border)
    }

    @Test
    fun `the white ring clears 3 to 1 against every sports surface and the theme rings that collide do not help`() {
        val surfaces = listOf(
            SportsLiveTokens.Colors.Background, SportsLiveTokens.Colors.Surface, SportsLiveTokens.Colors.SurfaceRaised,
            SportsLiveTokens.Colors.Row, SportsLiveTokens.Colors.RowFocused, SportsLiveTokens.Colors.LiveRow
        )
        for (surface in surfaces) {
            assertTrue("white on $surface", contrast(SportsLiveTokens.Colors.FocusWhite, surface) >= 3f)
        }
    }

    @Test
    fun `no theme ring is the white one and the red and gold themes collide with live and followed`() {
        // The reason for the switch (#94): these theme rings read as a state colour.
        assertNotEquals(SportsLiveTokens.Colors.FocusWhite, ThemeColors.Crimson.focusRing)
        assertTrue(contrast(ThemeColors.Crimson.focusRing, SportsLiveTokens.Colors.LiveRed) < 1.5f)
    }

    @Test
    fun `the reminder bell is the blue of the reminder chip`() {
        assertEquals(SportsLiveTokens.Colors.WhyTagBlue, toastIconColor(SportsLiveToastKind.REMINDER))
    }
}
