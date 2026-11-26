package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #580 (decision #487): confirmed games first, Probably live after, frozen at a fresh layout, never moved under focus. */
class SportsLiveHomeOrderTest {

    private fun item(id: String) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "sport", name = "Team $id vs Other $id", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = listOf("Basketball")
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = "Basketball"
    )

    private val a = item("a")
    private val b = item("b")
    private val c = item("c")
    private val d = item("d")

    @Test
    fun `confirmed games come first and Probably live after, each keeping its importance order`() {
        val keys = homeConfirmedFirstKeys(listOf(a, b, c, d), probablyLive = setOf(a.streamKey, c.streamKey))
        assertEquals(listOf(b.streamKey, d.streamKey, a.streamKey, c.streamKey), keys)
    }

    @Test
    fun `with no Probably live game the order is unchanged`() {
        assertEquals(listOf(a, b, c, d).map { it.streamKey }, homeConfirmedFirstKeys(listOf(a, b, c, d), emptySet()))
    }

    @Test
    fun `no move under focus - a frozen order keeps every card in place when a game is confirmed or listed later`() {
        val frozen = homeConfirmedFirstKeys(listOf(a, b, c), probablyLive = setOf(a.streamKey))
        // a is confirmed later: the frozen order still lists it last. A new game d joins at the end.
        assertEquals(listOf(b, c, a, d), homeApplyRowOrder(listOf(a, b, c, d), frozen))
        // The importance order of the feed changes: the frozen order still decides.
        assertEquals(listOf(b, c, a), homeApplyRowOrder(listOf(c, a, b), frozen))
    }

    @Test
    fun `a game that left the list just drops out of the frozen order`() {
        val frozen = listOf(b.streamKey, c.streamKey, a.streamKey)
        assertEquals(listOf(c, a), homeApplyRowOrder(listOf(a, c), frozen))
    }

    @Test
    fun `without a frozen order the items are as listed`() {
        assertEquals(listOf(a, b), homeApplyRowOrder(listOf(a, b), null))
    }

    @Test
    fun `a frozen order is kept for the same profile within 10 minutes only`() {
        val order = HomeRowOrder(profileId = 1, keys = listOf("x"), atMs = 1_000L)
        assertEquals(order, homeRowOrderFor(order, 1, 1_000L + HOME_LIVE_WORK_MAX_AGE_MS))
        assertNull(homeRowOrderFor(order, 1, 1_001L + HOME_LIVE_WORK_MAX_AGE_MS))
        assertNull(homeRowOrderFor(order, 2, 2_000L))
        assertNull(homeRowOrderFor(null, 1, 2_000L))
    }
}
