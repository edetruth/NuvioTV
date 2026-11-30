package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.DMSansFamily
import com.nuvio.tv.ui.theme.InterFamily
import com.nuvio.tv.ui.theme.OpenSansFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A Results side is bold when it won: only while its result shows (a hidden score never tells who won). */
internal fun sportsLiveWinnerBold(showScore: Boolean, mine: Int?, theirs: Int?): Boolean =
    showScore && mine != null && theirs != null && mine > theirs

/** The same rule for a side whose win the feed states (tennis, UFC). */
internal fun sportsLiveWinnerBold(showScore: Boolean, won: Boolean): Boolean = showScore && won

/**
 * Bold that shows. The app's fonts are variable fonts declared without a weight axis setting, so
 * `FontWeight.Bold` alone draws them at their default weight; the winner's bold sets the axis.
 * Another font family keeps plain `FontWeight.Bold`.
 */
internal fun TextStyle.sportsLiveBold(): TextStyle =
    copy(fontWeight = FontWeight.Bold, fontFamily = BOLD_FAMILIES[fontFamily] ?: fontFamily)

@OptIn(ExperimentalTextApi::class)
private fun weightedBold(resId: Int): FontFamily = FontFamily(
    Font(resId, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(FontWeight.Bold.weight)))
)

private val BOLD_FAMILIES: Map<FontFamily, FontFamily> by lazy {
    mapOf(
        InterFamily to weightedBold(R.font.inter_variable),
        DMSansFamily to weightedBold(R.font.dm_sans_variable),
        OpenSansFamily to weightedBold(R.font.opensans_variable)
    )
}

/**
 * #115 S1: the rows' fonts ([family], the theme's, and its [sportsLiveBold] family) loaded off the main thread while the
 * loading rows show, so the first row frame finds their typefaces in the resolver's cache instead of creating them
 * ("Typeface creation" in the slow-frame samples). Once per family and process; a failure here leaves the fonts to load
 * where they are used, as before.
 */
@Composable
internal fun PreloadSportsLiveRowFonts(family: FontFamily?) {
    if (family == null) return
    val resolver = LocalFontFamilyResolver.current
    LaunchedEffect(family, resolver) {
        if (family in preloadedRowFonts) return@LaunchedEffect
        val bold = BOLD_FAMILIES[family]
        val loaded = withContext(Dispatchers.Default) {
            try {
                resolver.preload(family)
                if (bold != null) resolver.preload(bold)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
        if (loaded) preloadedRowFonts += family
    }
}

/** The families [PreloadSportsLiveRowFonts] loaded in this process (main thread only). */
private val preloadedRowFonts = mutableSetOf<FontFamily>()
