package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #812: Game preview sits in the same menu slot for every upcoming game, matched to ESPN yet or not. */
class SportsLiveGamePreviewEntryTest {

    private fun item(isChannel: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = "x", type = ContentType.UNKNOWN, rawType = "sport", name = "Spain vs Venezuela", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = false, isChannel = isChannel, startMs = 1_800_000_000_000L, sport = "Basketball",
        startHasTimeOfDay = true
    )

    @Test
    fun `an upcoming game always offers Game preview`() {
        assertTrue(sportsLiveAlwaysOffersGamePreview(SportsLiveTab.UPCOMING, item()))
    }

    @Test
    fun `other tabs and channels keep the match gate`() {
        assertFalse(sportsLiveAlwaysOffersGamePreview(SportsLiveTab.LIVE_NOW, item()))
        assertFalse(sportsLiveAlwaysOffersGamePreview(SportsLiveTab.REPLAYS, item()))
        assertFalse(sportsLiveAlwaysOffersGamePreview(SportsLiveTab.UPCOMING, item(isChannel = true)))
    }

    @Test
    fun `an unmatched upcoming game lists Game stats in the same slot as a matched one`() {
        fun entries(strictMatch: Boolean) = sportsLiveMoreEntries(
            watchWith = false, chooseStream = false, strictMatch = strictMatch, sides = 0, remindable = true,
            gamePreview = true
        )
        assertEquals(entries(strictMatch = true), entries(strictMatch = false))
        assertTrue(SportsLiveMoreEntry.GAME_STATS in entries(strictMatch = false))
    }

    @Test
    fun `without the preview flag an unmatched game still has no Game stats`() {
        val entries = sportsLiveMoreEntries(
            watchWith = false, chooseStream = false, strictMatch = false, sides = 0, remindable = true
        )
        assertFalse(SportsLiveMoreEntry.GAME_STATS in entries)
    }
}
