package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val e = item("e")
    private val f = item("f")

    @Test
    fun `confirmed games come first, then Probably live, then the rest, each keeping its importance order`() {
        // a probably live, b not started, c confirmed, d probably ended, e probably live, f confirmed
        val keys = homeConfirmedFirstKeys(listOf(a, b, c, d, e, f), countedLive = setOf(c.streamKey, f.streamKey), probablyLive = setOf(a.streamKey, e.streamKey))
        assertEquals(listOf(c, f, a, e, b, d).map { it.streamKey }, keys)
    }

    @Test
    fun `with nothing confirmed or probably live the order is unchanged`() {
        assertEquals(listOf(a, b, c, d).map { it.streamKey }, homeConfirmedFirstKeys(listOf(a, b, c, d), emptySet(), emptySet()))
    }

    @Test
    fun `the whole list is ordered before the row's cap, so a confirmed game past the first 20 still reaches the row`() {
        val many = (0 until 25).map { item("g$it") }
        val probably = many.take(20).map { it.streamKey }.toSet()
        val confirmed = many.drop(20).map { it.streamKey }.toSet()
        val keys = homeConfirmedFirstKeys(many, confirmed, probably)
        val row = homeApplyRowOrder(many, keys).take(20)
        assertEquals(confirmed, row.take(5).map { it.streamKey }.toSet())
    }

    @Test
    fun `a kept order holds every card in place when a game is confirmed or listed later`() {
        val kept = homeConfirmedFirstKeys(listOf(a, b, c), countedLive = setOf(b.streamKey, c.streamKey), probablyLive = setOf(a.streamKey))
        // a is confirmed later: a kept order still lists it last. A new game d joins at the end.
        assertEquals(listOf(b, c, a, d), homeApplyRowOrder(listOf(a, b, c, d), kept))
        // The importance order of the feed changes: the kept order still decides.
        assertEquals(listOf(b, c, a), homeApplyRowOrder(listOf(c, a, b), kept))
    }

    @Test
    fun `a game that left the list just drops out of the kept order`() {
        assertEquals(listOf(c, a), homeApplyRowOrder(listOf(a, c), listOf(b.streamKey, c.streamKey, a.streamKey)))
    }

    @Test
    fun `without a kept order the items are as listed`() {
        assertEquals(listOf(a, b), homeApplyRowOrder(listOf(a, b), null))
    }

    @Test
    fun `an order made for another profile is never applied`() {
        val order = HomeRowOrder(profileId = 1, keys = listOf("x"))
        assertEquals(listOf("x"), homeRowOrderKeysFor(order, 1))
        assertNull(homeRowOrderKeysFor(order, 2))
        assertNull(homeRowOrderKeysFor(null, 1))
    }

    @Test
    fun `#580 - the Live now row's key is recognised whatever type the layout passes (Modern, Classic and Grid)`() {
        fun key(type: String) = com.nuvio.tv.domain.model.catalogRowStableKey(
            SportsLiveHomeRow.ADDON_ID, SportsLiveHomeRow.BASE_URL, type, SportsLiveHomeRow.CATALOG_ID
        )
        // A grid card passes its item's own type; a row passes the catalog's.
        for (type in listOf("sport", "movie", "tv", "")) assertTrue(SportsLiveHomeRow.isLiveNowRowKey(key(type)))
        assertFalse(SportsLiveHomeRow.isLiveNowRowKey(com.nuvio.tv.domain.model.catalogRowStableKey("other.addon", "https://example.invalid", "movie", "top")))
        assertFalse(SportsLiveHomeRow.isLiveNowRowKey(com.nuvio.tv.domain.model.catalogRowStableKey(SportsLiveHomeRow.ADDON_ID, SportsLiveHomeRow.BASE_URL, "sport", "catch_up")))
    }
}
