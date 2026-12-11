package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.home.SportsLiveHomeMeta
import com.nuvio.tv.ui.screens.sportslive.matchday.MatchdayTier
import com.nuvio.tv.ui.screens.sportslive.matchday.matchdayTierOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MD3 (#1219, #1220, #1252): one game read through every surface (Classic Live now, its counts, the panel, Home, Matchday)
 * gives the same word and the same red / not red. Cases C1-C9, C11, C12 of the plan comment on #1219.
 */
class SportsLiveOneLabelTest {

    private val pacersEvent = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }

    private fun item(name: String, startMs: Long? = NOW - HOUR) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = startMs, sport = "Basketball", startHasTimeOfDay = startMs != null,
        teams = SportsLiveTeams.parse(name)
    )

    private fun inPlay(event: ScoreSnapshot) = event.copy(
        state = ScoreState.IN, isFinal = false, clockText = "4:12 - 4th",
        home = event.home.copy(score = 80), away = event.away.copy(score = 88)
    )

    private val pacers = item("Pacers @ 76ers")
    private val unmatched = item("Virginia vs North Carolina")
    private val scores = mapOf(pacers.streamKey to inPlay(pacersEvent))

    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
        chip = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    )

    private fun board(mode: ScoresMode?, awaiting: Set<String> = emptySet(), items: List<SportsLiveItem> = listOf(pacers, unmatched)) =
        SportsLiveBoard.build(
            SportsLiveBoardInputs(
                tab = SportsLiveTab.LIVE_NOW,
                filter = null,
                items = items,
                scores = SportsLiveBoardScores(scores = if (mode == ScoresMode.OFF) emptyMap() else scores, mode = mode),
                ended = emptyMap(),
                awaiting = awaiting,
                excitement = emptyMap(),
                followed = emptyList(),
                clockMs = NOW,
                logoRevision = 0
            )
        )

    private fun SportsLiveBoard.rowOf(item: SportsLiveItem): ScoreboardRow = rows!!.first { it.item.streamKey == item.streamKey }

    private fun lines(row: ScoreboardRow) = scoreboardStatusLines(row, strings, kickoff = "7:00 PM", nowMs = NOW)

    private fun homeFooter(item: SportsLiveItem, mode: ScoresMode?): com.nuvio.tv.ui.screens.sportslive.DrawnCardFooter {
        val snapshot = if (mode == ScoresMode.OFF) null else scores[item.streamKey]
        val matched = ScoreChips.matchedEvent(item, snapshot)
        return SportsLiveHomeMeta.cardFooter(
            ScoreChips.of(item, snapshot, mode, revealed = false), mode, strings.chip, "Live",
            noScoreYet = "No score yet",
            probablyLive = "Probably live".takeIf { SportsLiveHomeMeta.classicProbablyLive(item, matched) }
        )
    }

    @Test
    fun `C1 an unmatched listed live game reads Probably live grey and uncounted on Classic Home panel and Matchday`() {
        val board = board(ScoresMode.SHOW)
        val row = board.rowOf(unmatched)
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), row.status)
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, row.group)
        assertFalse(row.redLive)
        val line = lines(row)
        assertEquals("Probably live", line.primary)
        assertTrue(line.muted)
        assertFalse(line.live)
        assertEquals(1, sportsLiveGroupCounts(board.rows!!)[ScoreboardGroup.LIVE])
        val home = homeFooter(unmatched, ScoresMode.SHOW)
        assertEquals("Probably live", home.lead)
        assertFalse(home.live)
        assertEquals(MatchdayTier.PROBABLY_LIVE, matchdayTierOf(row))
        val panel = groupPanelRows(listOf(pacers, unmatched), scores, ScoresMode.SHOW, emptySet(), NOW)
        assertEquals(ZapPanelGroup.LIVE_NOW, panel.first { it.item.streamKey == unmatched.streamKey }.group)
    }

    @Test
    fun `C1 a confirmed game reads red LIVE on every surface`() {
        val row = board(ScoresMode.SHOW).rowOf(pacers)
        assertEquals(ScoreboardGroup.LIVE, row.group)
        assertTrue(row.redLive)
        assertTrue(lines(row).live)
        assertTrue(homeFooter(pacers, ScoresMode.SHOW).live)
        assertEquals(MatchdayTier.LIVE, matchdayTierOf(row))
    }

    @Test
    fun `C2 no start time reads No start time`() {
        val noStart = item("Wagner vs Siena", startMs = null)
        val row = board(ScoresMode.SHOW, items = listOf(noStart)).rowOf(noStart)
        assertEquals("No start time", lines(row).secondary)
        assertFalse(row.redLive)
    }

    @Test
    fun `C4 a waiting game reads Checking whatever its lane and Probably live once its feed answers`() {
        val waiting = board(ScoresMode.SHOW, awaiting = setOf(unmatched.streamKey)).rowOf(unmatched)
        assertEquals(GameStatus.Checking(NOW - HOUR), waiting.status)
        assertTrue(waiting.awaitingScore)
        assertFalse(waiting.redLive)
        assertEquals("Started 7:00 PM".substring(0, 7), lines(waiting).primary!!.substring(0, 7))
        assertFalse(lines(waiting).live)
        assertNull(waiting.progress)
        val answered = board(ScoresMode.SHOW).rowOf(unmatched)
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), answered.status)
        assertFalse(answered.awaitingScore)
    }

    @Test
    fun `C5 Scores Off keeps every listed game in the LIVE lane plain uncounted and not red then Show regroups`() {
        val off = board(ScoresMode.OFF)
        for (item in listOf(pacers, unmatched)) {
            val row = off.rowOf(item)
            assertEquals(ScoreboardGroup.LIVE, row.group)
            assertFalse(row.redLive)
            val line = lines(row)
            assertEquals("Probably live", line.primary)
            assertFalse(line.muted)
            assertFalse(line.live)
            assertEquals("Probably live", homeFooter(item, ScoresMode.OFF).lead)
            assertFalse(homeFooter(item, ScoresMode.OFF).live)
        }
        // Header reads "LIVE" with no number.
        assertNull(sportsLiveGroupCounts(off.rows!!)[ScoreboardGroup.LIVE])
        // The state after switching back to Show: the confirmed game red in LIVE, the other grey under PROBABLY LIVE.
        val show = board(ScoresMode.SHOW)
        assertTrue(show.rowOf(pacers).redLive)
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, show.rowOf(unmatched).group)
        assertTrue(lines(show.rowOf(unmatched)).muted)
    }

    @Test
    fun `C6 a delay after play started keeps the LIVE lane but is neither red nor counted`() {
        val delayed = item("Pacers @ 76ers")
        val off = pacersEvent.copy(state = ScoreState.OFF, clockText = "Delayed", mayResume = true)
        val row = scoreboardRows(listOf(delayed), SportsLiveTab.LIVE_NOW, mapOf(delayed.streamKey to off), ScoresMode.SHOW, emptySet(), NOW).single()
        assertEquals(ScoreboardGroup.LIVE, row.group)
        assertFalse(row.redLive)
        assertNull(sportsLiveGroupCounts(listOf(row))[ScoreboardGroup.LIVE])
    }

    @Test
    fun `C7 under Hide a confirmed game reads red LIVE over Score hidden on Classic as on Home and Matchday`() {
        val row = board(ScoresMode.HIDE_UNTIL_FOCUSED).rowOf(pacers)
        assertEquals(ScoreChip.Hidden, row.chip)
        val line = lines(row)
        assertEquals("LIVE", line.primary)
        assertEquals("Score hidden", line.secondary)
        assertTrue(line.live)
        // The muted scoreless word, never folded into a clock line ("LIVE · Score hidden" in the guide, the panel's clock slot).
        assertTrue(line.listed)
        assertEquals("LIVE · Score hidden", guideTimeText(line))
        assertTrue(row.redLive)
        assertTrue(homeFooter(pacers, ScoresMode.HIDE_UNTIL_FOCUSED).live)
        // The unmatched game under Hide: Probably live, nothing to hide, no dot.
        val other = board(ScoresMode.HIDE_UNTIL_FOCUSED).rowOf(unmatched)
        assertEquals("Probably live", lines(other).primary)
        assertFalse(homeFooter(unmatched, ScoresMode.HIDE_UNTIL_FOCUSED).live)
    }

    @Test
    fun `C8 the panel puts Probably live and Checking under Live now below the confirmed games`() {
        assertEquals(ZapPanelGroup.LIVE_NOW, panelGroupOf(GameStatus.ProbablyLive(NOW)))
        assertEquals(ZapPanelGroup.LIVE_NOW, panelGroupOf(GameStatus.Checking(null)))
        val panel = groupPanelRows(listOf(unmatched, pacers), scores, ScoresMode.SHOW, emptySet(), NOW, keepOrder = true)
        assertEquals(listOf(pacers.streamKey, unmatched.streamKey), panel.map { it.item.streamKey })
    }

    @Test
    fun `C12 graduation turns the row red in place and demotion turns it grey`() {
        val before = board(ScoresMode.SHOW).rowOf(unmatched)
        assertFalse(before.redLive)
        val graduated = before.copy(status = GameStatus.Live(inPlay(pacersEvent)))
        assertTrue(graduated.redLive)
        assertTrue(graduated.label.counted)
        val demoted = graduated.copy(status = GameStatus.ProbablyLive(NOW - HOUR))
        assertFalse(demoted.redLive)
        assertFalse(demoted.label.counted)
    }

    @Test
    fun `N1 a truth live game with no attached event reads Probably live on Classic and Matchday`() {
        val row = board(ScoresMode.SHOW).rowOf(unmatched).copy(status = GameStatus.Live(null))
        assertFalse(row.redLive)
        assertEquals("Probably live", lines(row).primary)
        assertEquals(MatchdayTier.PROBABLY_LIVE, matchdayTierOf(row))
        assertEquals(ScoreboardGroup.PROBABLY_LIVE, scoreboardGroupOf(GameStatus.Live(null), unmatched))
    }

    @Test
    fun `risky spot a - settled rows across a Scores Off and Show switch keep their lane, red and counted only when confirmed`() {
        val off = board(ScoresMode.OFF)
        assertEquals(listOf(ScoreboardGroup.LIVE, ScoreboardGroup.LIVE), off.rows!!.map { it.group })
        assertTrue(off.rows!!.none { it.redLive })
        assertNull(sportsLiveGroupCounts(off.rows!!)[ScoreboardGroup.LIVE])
        // Off -> Show on a settled screen: both rows keep the LIVE lane; only the game ESPN has in play turns red and counts,
        // the unmatched one reads grey Probably live there (its tone from the current setting, never the stored lane).
        val show = board(ScoresMode.SHOW).settledOn(off)
        assertEquals(listOf(ScoreboardGroup.LIVE, ScoreboardGroup.LIVE), show.rows!!.map { it.group })
        assertTrue(show.rowOf(pacers).redLive)
        val greyed = show.rowOf(unmatched)
        assertFalse(greyed.redLive)
        assertEquals(GameStatus.ProbablyLive(NOW - HOUR), greyed.status)
        assertTrue(lines(greyed).muted)
        assertFalse(lines(greyed).live)
        assertEquals(1, sportsLiveGroupCounts(show.rows!!)[ScoreboardGroup.LIVE])
        // Show -> Off: nothing is checked, so nothing is red or counted, wherever the rows sit.
        val back = board(ScoresMode.OFF).settledOn(show)
        assertTrue(back.rows!!.none { it.redLive })
        assertTrue(back.rows!!.none { lines(it).live })
        assertNull(sportsLiveGroupCounts(back.rows!!)[ScoreboardGroup.LIVE])
        assertFalse(lines(back.rowOf(unmatched)).muted)
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val HOUR = 60 * 60 * 1000L
    }
}
