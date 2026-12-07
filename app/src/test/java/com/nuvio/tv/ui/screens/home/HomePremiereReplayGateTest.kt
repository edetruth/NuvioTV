package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.domain.model.CalendarEpisode
import com.nuvio.tv.domain.model.CalendarSeries
import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.SportsLiveExtraSources
import com.nuvio.tv.ui.screens.sportslive.SportsLiveHomeFilter
import com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant

/**
 * Upstream's library-premiere overlay (Continue Watching / Up next) runs before the #686 replay gate on Home's one
 * state path (HomeEpisodeShuffle.createShuffleHomeState, with or without a shuffle profile): a premiere card of a
 * hidden replay (a team folder is a "series") is left out of both lists; any other premiere stays.
 */
class HomePremiereReplayGateTest {

    private val now = Instant.parse("2026-12-02T12:00:00Z").toEpochMilli()
    private val gateNow = AlertFixtures.START + 60 * 60_000L

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { gateNow }
        SportsLiveReplayGate.nowMs = { gateNow }
        SportsLiveReplayGate.activeProfile = { 1 }
    }

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    @Test
    fun `non-shuffle Home premiere overlay respects hidden-replay gate`() {
        val premieres = libraryPremiereCards(
            series = listOf(
                series("replay", "2026-11-28"), // aired: main row (upstream window is now 7 days)
                series("replay-next", "2026-12-06"), // upcoming: Up next
                series("tt-show", "2026-11-29")
            ),
            nowMs = now,
            dismissedNextUpKeys = emptySet(),
            showUnairedNextUp = true,
            formatAirDate = { "label" }
        )
        val overlaid = LibraryPremiereOverlay().apply(HomeUiState(), premieres, ContinueWatchingSortMode.SPLIT_UPCOMING)
        assertEquals(setOf("replay", "tt-show"), overlaid.continueWatchingItems.map { it.contentId() }.toSet())
        assertEquals(listOf("replay-next"), overlaid.upcomingItems.map { it.contentId() })

        SportsLiveReplayGate.remember(
            listOf(
                AlertFixtures.item(name = "Team A vs Team B", id = "replay", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY),
                AlertFixtures.item(name = "Team C vs Team D", id = "replay-next", sport = "Soccer").copy(kind = SportsLiveKind.REPLAY)
            )
        ) // no rule read yet: the gate fails closed (hidden)

        val shown = SportsLiveHomeFilter().apply(overlaid)
        assertEquals(listOf("tt-show"), shown.continueWatchingItems.map { it.contentId() })
        assertEquals(emptyList<String>(), shown.upcomingItems.map { it.contentId() })
    }

    private fun series(id: String, released: String) = CalendarSeries(
        contentId = id,
        contentType = "series",
        name = id,
        episodes = listOf(CalendarEpisode(videoId = "$id:1:1", season = 1, episode = 1, released = released)),
        fetchedAt = now,
        nextRefreshAt = now
    )
}
