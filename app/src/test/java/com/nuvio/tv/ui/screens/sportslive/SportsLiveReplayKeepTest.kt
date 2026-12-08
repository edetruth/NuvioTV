package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.CalendarEpisode
import com.nuvio.tv.domain.model.CalendarSeries
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #776 (B10): the gate remembers a replay at least as long as the Calendar looks back (62 days), so a team folder's
 * episode titles, which can carry results, stay hidden in the Calendar, Library and Continue Watching for as long as
 * any of them can show it. A title the section never listed is never touched.
 */
class SportsLiveReplayKeepTest {
    private val day = 24 * 60 * 60_000L
    private val start = 1_800_000_000_000L
    private var now = start

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { 1 }
    }

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    private val folder = AlertFixtures.item(name = "Team A replays", id = "folder").let {
        it.copy(kind = SportsLiveKind.REPLAY, meta = it.meta.copy(type = ContentType.SERIES, rawType = "series"))
    }

    private val calendarFolder = CalendarSeries(
        contentId = "folder", contentType = "series", name = "Team A replays",
        episodes = listOf(CalendarEpisode("folder:1:1", 1, 1, "Team A beat Team B 2-1", "2026-10-20")),
        fetchedAt = 0L, nextRefreshAt = 0L
    )

    @Test
    fun `the gate keeps a replay at least as long as the Calendar looks back`() {
        assertTrue(SportsLiveReplayGate.KEEP_MS >= com.nuvio.tv.core.calendar.CALENDAR_PAST_WINDOW_MS)
    }

    @Test
    fun `a team folder listed 60 days ago is still hidden in the Calendar and the Library`() {
        SportsLiveReplayGate.remember(listOf(folder))
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.HIDE_UNTIL_FOCUSED, SpoilerProtection(nowMs = now)))
        now += 60 * day
        SportsLiveReplayGate.onForeground(now)

        assertTrue(SportsLiveExtraSources.isSpoilerSafe("folder"))
        assertTrue(sportsLiveShownCalendarSeries(listOf(calendarFolder)).isEmpty())
    }

    @Test
    fun `a title the section never listed is untouched at any age`() {
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.HIDE_UNTIL_FOCUSED, SpoilerProtection(nowMs = now)))
        now += 60 * day
        SportsLiveReplayGate.onForeground(now)

        assertFalse(SportsLiveExtraSources.isSpoilerSafe("tt1"))
        assertEquals(1, sportsLiveShownCalendarSeries(listOf(calendarFolder.copy(contentId = "tt1"))).size)
    }
}
