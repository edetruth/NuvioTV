package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** #846 / #850: the Game page of an upcoming game ESPN has not matched yet says "loading" until ESPN has truly answered. */
class SportsLivePendingPreviewTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" } // IND @ PHI

    private fun card(name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = false, isChannel = false, startMs = 1_800_000_000_000L, sport = "Basketball",
        startHasTimeOfDay = true
    )

    private val pacers = card("Pacers @ 76ers")

    @Test
    fun `before ESPN has answered the preview is loading and never no preview`() {
        assertEquals(SportsLivePreviewMatch.Loading, sportsLivePreviewMatch(pacers, null, unmatched = false, mode = ScoresMode.SHOW))
    }

    @Test
    fun `the Scores setting not read yet is still loading`() {
        assertEquals(SportsLivePreviewMatch.Loading, sportsLivePreviewMatch(pacers, null, unmatched = false, mode = null))
    }

    @Test
    fun `a card ESPN confirmed it does not have says no preview`() {
        assertEquals(SportsLivePreviewMatch.NoPreview, sportsLivePreviewMatch(pacers, null, unmatched = true, mode = ScoresMode.SHOW))
    }

    @Test
    fun `the same card is loading then matched once its scores land`() {
        assertEquals(SportsLivePreviewMatch.Loading, sportsLivePreviewMatch(pacers, null, unmatched = false, mode = ScoresMode.HIDE_UNTIL_FOCUSED))
        assertEquals(SportsLivePreviewMatch.Matched(event), sportsLivePreviewMatch(pacers, event, unmatched = false, mode = ScoresMode.HIDE_UNTIL_FOCUSED))
    }

    @Test
    fun `a snapshot that is not this card's game says no preview and never opens a wrong game`() {
        assertEquals(SportsLivePreviewMatch.NoPreview, sportsLivePreviewMatch(card("Spain W vs Venezuela W"), event, unmatched = false, mode = ScoresMode.SHOW))
    }

    @Test
    fun `giving up after the bounded wait says no preview instead of loading forever`() {
        assertEquals(SportsLivePreviewMatch.NoPreview, sportsLivePreviewMatch(pacers, null, unmatched = false, mode = ScoresMode.SHOW, gaveUp = true))
    }

    @Test
    fun `a match that landed before the wait ran out still opens the game`() {
        assertEquals(SportsLivePreviewMatch.Matched(event), sportsLivePreviewMatch(pacers, event, unmatched = false, mode = ScoresMode.SHOW, gaveUp = true))
    }

    @Test
    fun `the bounded wait is one retry cycle of the score feeds`() {
        assertEquals(30_000L, SPORTS_LIVE_PREVIEW_WAIT_MS)
    }

    @Test
    fun `Scores Off can never match so it says no preview`() {
        assertEquals(SportsLivePreviewMatch.NoPreview, sportsLivePreviewMatch(pacers, null, unmatched = false, mode = ScoresMode.OFF))
    }

    @Test
    fun `a pending preview is handed over once and drops a stale game request`() {
        SportsLiveGameRequests.open(SportsLiveGameRequest(event))
        val pending = SportsLivePendingPreview(pacers) { SportsLiveGameRequest(it) }
        SportsLiveGameRequests.openPending(pending)
        assertNull(SportsLiveGameRequests.take())
        assertSame(pending, SportsLiveGameRequests.takePending())
        assertNull(SportsLiveGameRequests.takePending())
    }

    @Test
    fun `a game request drops a stale pending preview`() {
        SportsLiveGameRequests.openPending(SportsLivePendingPreview(pacers) { SportsLiveGameRequest(it) })
        SportsLiveGameRequests.open(SportsLiveGameRequest(event))
        assertNull(SportsLiveGameRequests.takePending())
        SportsLiveGameRequests.take()
    }
}
