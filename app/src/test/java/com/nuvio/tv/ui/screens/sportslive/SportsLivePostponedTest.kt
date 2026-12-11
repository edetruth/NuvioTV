package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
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

/**
 * #357: a game ESPN has postponed or cancelled leaves LIVE at once; a suspended or delayed one (may resume) stays. #515: it
 * goes to Not playing, below Just ended, reading our own word.
 */
class SportsLivePostponedTest {

    private val pacers = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
    private val card = SportsLiveItem(
        meta = MetaPreview(
            id = "p", type = ContentType.UNKNOWN, rawType = "sport", name = "Indiana Pacers at Philadelphia 76ers", poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = listOf("Basketball")
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = null, sport = "Basketball", startHasTimeOfDay = false,
        teams = SportsLiveTeams.parse("Indiana Pacers at Philadelphia 76ers")
    )

    @Test
    fun `postponed leaves the live group for Not playing, suspended stays live, both later on Upcoming`() {
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed", mayResume = false)
        val suspended = postponed.copy(clockText = "Suspended", mayResume = true)
        val off = GameStatus.of(card, postponed, null, 0L)
        val paused = GameStatus.of(card, suspended, null, 0L)
        assertEquals(GameStatus.Postponed("Postponed", mayResume = false), off)
        assertEquals(GameStatus.Postponed("Suspended", mayResume = true), paused)
        assertEquals(ScoreboardGroup.NOT_PLAYING, scoreboardGroupOf(off, card))
        assertEquals(ScoreboardGroup.LIVE, scoreboardGroupOf(paused, card))
        assertEquals(ScoreboardGroup.LATER, scoreboardGroupOf(off, card, SportsLiveTab.UPCOMING))
    }

    @Test
    fun `L3 - a postponed game under the panel's Not playing plays on OK, no box score or postgame`() {
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed", mayResume = false)
        val row = groupPanelRows(listOf(card), mapOf(card.streamKey to postponed), ScoresMode.SHOW, emptySet(), 0L).single()
        assertEquals(ScoreboardGroup.NOT_PLAYING, row.section)
        assertEquals(PanelRowOk.PLAY, panelRowOk(row, postponed))
    }

    @Test
    fun `L4 - a suspended game keeps the LIVE lane but the LIVE header counts only confirmed play (MD3 B5)`() {
        val suspended = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Suspended", mayResume = true)
        val row = scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to suspended), ScoresMode.SHOW, emptySet(), 0L).single()
        assertEquals(ScoreboardGroup.LIVE, row.group)
        // MD3 (#1219, design row 10 / B5): a delay is drawn plain, never red, never counted.
        assertFalse(row.redLive)
        assertEquals(null, sportsLiveGroupCounts(listOf(row))[ScoreboardGroup.LIVE])
        // Settled in its LIVE place after ESPN called it postponed: not counted.
        val postponed = row.copy(status = GameStatus.Postponed("Postponed", mayResume = false))
        assertEquals(null, sportsLiveGroupCounts(listOf(postponed))[ScoreboardGroup.LIVE])
        // live.29 G7 (review #531 D6): a delay before play started is no live game; MD3 B5: one in play is not counted either.
        val preGame = row.copy(status = GameStatus.Postponed("Rain Delay", mayResume = true, wasIn = false))
        assertEquals(null, sportsLiveGroupCounts(listOf(preGame))[ScoreboardGroup.LIVE])
        val inPlay = row.copy(status = GameStatus.Postponed("Rain Delay", mayResume = true, wasIn = true))
        assertEquals(null, sportsLiveGroupCounts(listOf(inPlay))[ScoreboardGroup.LIVE])
        // A confirmed game beside it is the one counted.
        val confirmed = row.copy(status = GameStatus.Live(pacers.copy(state = ScoreState.IN, isFinal = false)))
        assertEquals(1, sportsLiveGroupCounts(listOf(inPlay, confirmed))[ScoreboardGroup.LIVE])
    }

    @Test
    fun `L9 - a postponed row under Not playing reads Postponed, never Final, with no chip too`() {
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed", mayResume = false)
        val row = scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to postponed), ScoresMode.SHOW, emptySet(), 0L)
            .single().copy(chip = null)
        assertEquals(ScoreboardGroup.NOT_PLAYING, row.group)
        val strings = com.nuvio.tv.core.sportslive.GameStatusStrings(
            liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
            inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
            final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
            chip = com.nuvio.tv.core.sportslive.scores.ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
        )
        assertEquals(ScoreboardStatusLines("Postponed"), scoreboardStatusLines(row, strings, kickoff = null))
    }

    @Test
    fun `#468 - under Hide until focused a postponed row reads Postponed, never Score hidden`() {
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed", mayResume = false)
        val row = scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to postponed), ScoresMode.HIDE_UNTIL_FOCUSED, emptySet(), 0L)
            .single().copy(chip = com.nuvio.tv.core.sportslive.scores.ScoreChip.Hidden)
        val strings = com.nuvio.tv.core.sportslive.GameStatusStrings(
            liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
            inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
            final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
            chip = com.nuvio.tv.core.sportslive.scores.ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
        )
        assertEquals(ScoreboardStatusLines("Postponed"), scoreboardStatusLines(row, strings, kickoff = null))
    }

    @Test
    fun `#515 - Not playing sits below Just ended, dimmed, and is never zapped to from the panel`() {
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Canceled", mayResume = false)
        assertEquals(ScoreboardGroup.JUST_ENDED, scoreboardGroupOf(GameStatus.Final(pacers), card))
        assertEquals(ScoreboardGroup.NOT_PLAYING, scoreboardGroupOf(GameStatus.Postponed("Canceled"), card))
        assertTrue(ScoreboardGroup.NOT_PLAYING.ordinal > ScoreboardGroup.JUST_ENDED.ordinal)
        assertTrue(ScoreboardGroup.NOT_PLAYING.over && ScoreboardGroup.JUST_ENDED.over && !ScoreboardGroup.LIVE.over)
        val listed = scoreboardRows(listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to postponed), ScoresMode.SHOW, emptySet(), 0L).single()
        assertEquals(ScoreboardGroup.NOT_PLAYING, listed.group)
        assertTrue(listed.dimmed(focused = false))
        // The panel lists it under Not playing too, finished: CH+ and CH- skip it.
        val row = groupPanelRows(listOf(card), mapOf(card.streamKey to postponed), ScoresMode.SHOW, emptySet(), 0L).single()
        assertTrue(row.finished && !row.zappable)
    }

    @Test
    fun `#515 - a game postponed while the panel is open moves to Not playing there`() {
        val inPlay = pacers.copy(state = ScoreState.IN, isFinal = false, clockText = "Q2 5:00")
        val postponed = pacers.copy(state = ScoreState.OFF, isFinal = false, clockText = "Postponed", mayResume = false)
        val open = groupPanelRows(listOf(card), mapOf(card.streamKey to inPlay), ScoresMode.SHOW, emptySet(), 0L)
        val frozen = freezePanelLineup(open, null).second
        val fresh = groupPanelRows(listOf(card), mapOf(card.streamKey to postponed), ScoresMode.SHOW, emptySet(), 0L)
        assertEquals(ScoreboardGroup.NOT_PLAYING, freezePanelLineup(fresh, frozen).first.single().placed)
    }

    @Test
    fun `#515 - ESPN's words for a game not playing read in ours, one we do not know as ESPN gives it`() {
        val words = com.nuvio.tv.core.sportslive.scores.ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
        assertEquals("Cancelled", words.offWord("Canceled"))
        assertEquals("Cancelled", words.offWord("CANCELLED"))
        assertEquals("Postponed", words.offWord("Postponed"))
        assertEquals("Suspended", words.offWord("Suspended"))
        assertEquals("Delayed", words.offWord("Rain Delay"))
        assertEquals("Abandoned", words.offWord("Abandoned"))
        assertEquals("Forfeit", words.offWord("Forfeit"))
        assertEquals("Postponed", words.offWord(null))
        assertEquals("Postponed", words.offWord("  "))
    }
}
