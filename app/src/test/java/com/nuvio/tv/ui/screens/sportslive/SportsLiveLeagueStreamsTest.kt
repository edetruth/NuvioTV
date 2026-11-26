package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.ui.screens.home.homeTruthWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 6b (#578, design call #506; spec live-now "Other streams for your sports", "Why probably", "Live-coverage
 * streams"): the line's streams, its settled-screens rule and place, live coverage in the CHANNELS lane (never counted,
 * never on Home nor in the panel), and More…'s why line.
 */
class SportsLiveLeagueStreamsTest {

    private val now = AlertFixtures.START + 30 * 60_000L
    private fun item(name: String, sport: String?) = AlertFixtures.item(name = name, sport = sport, isLive = true, startMs = AlertFixtures.START)

    private val isl = item("ISL", "Soccer")
    private val ipl = item("IPL", "Cricket")
    private val soccerKey = SportsLiveSportKind.filterKeyOf(SportsLiveSportKind.SOCCER)
    private val cricketKey = SportsLiveSportKind.filterKeyOf(SportsLiveSportKind.CRICKET)
    private val leagueStreams = mapOf(soccerKey to setOf(isl.streamKey), cricketKey to setOf(ipl.streamKey))
    private val soccerOnly = MySports(mapOf(MySport.SOCCER to emptySet()))

    // ---- which streams the line counts ----

    @Test
    fun `D6 - My sports and no chip - only the streams of the viewer's sports`() {
        assertEquals(listOf(isl), SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl, ipl), soccerOnly, filter = null))
    }

    @Test
    fun `D6 - nothing picked and no chip - no line, the Other streams row holds them`() {
        assertTrue(SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl, ipl), MySports.DEFAULT, filter = null).isEmpty())
    }

    @Test
    fun `G10 - a picked sport chip shows that sport's streams on any profile, a cricket fan included`() {
        assertEquals(listOf(ipl), SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl, ipl), MySports.DEFAULT, filter = cricketKey))
        assertEquals(listOf(ipl), SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl, ipl), soccerOnly, filter = cricketKey))
    }

    @Test
    fun `D6 - none under My teams or All sports, and only streams More live lists`() {
        assertTrue(SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl), soccerOnly, SportsLiveUiState.MY_TEAMS_FILTER).isEmpty())
        assertTrue(SportsLiveLeagueStreams.forLine(leagueStreams, listOf(isl), soccerOnly, SportsLiveUiState.ALL_SPORTS_FILTER).isEmpty())
        // A hidden title is not among the candidates: never counted.
        assertTrue(SportsLiveLeagueStreams.forLine(leagueStreams, emptyList(), soccerOnly, filter = null).isEmpty())
    }

    // ---- settled screens ----

    @Test
    fun `D6 - while the settled list is browsed the line neither comes nor goes, its number changes in place`() {
        assertEquals(0, SportsLiveLeagueStreams.held(shown = 0, now = 2, frozen = true))
        assertEquals(2, SportsLiveLeagueStreams.held(shown = 2, now = 0, frozen = true))
        assertEquals(3, SportsLiveLeagueStreams.held(shown = 2, now = 3, frozen = true))
        assertEquals(2, SportsLiveLeagueStreams.held(shown = 0, now = 2, frozen = false))
        assertEquals(0, SportsLiveLeagueStreams.held(shown = 2, now = 0, frozen = false))
    }

    @Test
    fun `D6 - the line sits under the last LIVE or PROBABLY LIVE row, else above the first row`() {
        val groups = listOf(ScoreboardGroup.LIVE, ScoreboardGroup.PROBABLY_LIVE, ScoreboardGroup.PROBABLY_LIVE, ScoreboardGroup.STARTING_SOON)
        assertEquals(SportsLiveLeagueStreams.Anchor(2, below = true), SportsLiveLeagueStreams.anchor(groups))
        assertEquals(SportsLiveLeagueStreams.Anchor(0, below = true), SportsLiveLeagueStreams.anchor(listOf(ScoreboardGroup.LIVE, ScoreboardGroup.JUST_ENDED)))
        assertEquals(SportsLiveLeagueStreams.Anchor(0, below = false), SportsLiveLeagueStreams.anchor(listOf(ScoreboardGroup.STARTING_SOON)))
        assertNull(SportsLiveLeagueStreams.anchor(emptyList()))
    }

    // ---- live coverage (Q-G10) ----

    private val redZone = item("NFL RedZone", "Football")
    private val probably = item("India vs Australia", "Cricket")
    private val probablyGame = TruthGame(
        probably.streamKey, GameKey.of(probably), emptySet(), null, TruthStatus.Probably.Live(), WhyCode.UNCOVERED, probably.startMs, true
    )
    private val snapshot = TruthSnapshot(
        now - 1_000, 1, SpineState.UP, mapOf(probably.streamKey to probablyGame), channels = setOf(redZone.streamKey),
        leagueStreams = leagueStreams
    )

    @Test
    fun `Q-G10 - live coverage reads as a channel in the CHANNELS lane, never counted nor probably live`() {
        val rows = SportsLiveTruthLiveNow.rows(listOf(redZone, probably), snapshot, emptyMap(), now)
        assertEquals(GameStatus.Channel, rows.statuses[redZone.streamKey])
        assertEquals(setOf(redZone.streamKey), rows.coverage)
        assertFalse(redZone.streamKey in rows.countedLive)
        assertFalse(redZone.streamKey in rows.probably)
        assertFalse(redZone.streamKey in rows.checking)
        assertEquals(ScoreboardGroup.CHANNELS, scoreboardGroupOf(GameStatus.Channel, redZone))
        assertEquals(leagueStreams, rows.leagueStreams)
    }

    @Test
    fun `review M1 - live coverage its pass ends leaves Live now, Home and the panel`() {
        val ended = TruthGame(
            redZone.streamKey, GameKey.of(redZone), emptySet(), null, TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, now - 1_000),
            WhyCode.TEAMLESS_EVENT, null, false
        )
        val over = snapshot.copy(games = snapshot.games + (redZone.streamKey to ended))
        val rows = SportsLiveTruthLiveNow.rows(listOf(redZone, probably), over, emptyMap(), now)
        assertTrue(redZone.streamKey in rows.dropped)
        assertNull(rows.statuses[redZone.streamKey])
        assertFalse(redZone.streamKey in rows.ended)
        assertTrue(redZone.streamKey in rows.coverage)
    }

    @Test
    fun `Q-G10 - live coverage leaves Home's row and count and the player's panel`() {
        val home = homeTruthWork(listOf(redZone, probably), listOf(redZone, probably), snapshot, emptyMap(), now)
        assertTrue(redZone.streamKey in home.work.ended)
        assertTrue(redZone.streamKey in home.work.over)
        assertEquals(0, home.liveCount)
        val rows = SportsLiveTruthLiveNow.rows(listOf(redZone, probably), snapshot, emptyMap(), now)
        val panel = panelTruthSplit(listOf(redZone, probably), listOf(redZone, probably), rows, emptyMap())
        assertEquals(listOf(probably), panel.live)
        assertTrue(redZone.streamKey in panel.finished)
    }

    // ---- More…'s why line ----

    @Test
    fun `Why probably - only on a Probably live or Probably ended row, with the stage's why text`() {
        assertEquals(R.string.sports_live_why_uncovered, sportsLiveWhyProbablyText(GameStatus.ProbablyLive(AlertFixtures.START), WhyCode.UNCOVERED))
        val estimate = GameStatus.JustEnded(EndedGame(EndedSignal.ESTIMATE, now))
        assertEquals(R.string.sports_live_why_no_match, sportsLiveWhyProbablyText(estimate, WhyCode.COVERED_NO_MATCH))
        assertNull(sportsLiveWhyProbablyText(GameStatus.Live(AlertFixtures.live(55, 48)), WhyCode.ATTACHED))
        assertNull(sportsLiveWhyProbablyText(GameStatus.Checking(AlertFixtures.START), WhyCode.COVERED_NO_MATCH))
        assertNull(sportsLiveWhyProbablyText(GameStatus.JustEnded(EndedGame(EndedSignal.FINAL, now)), WhyCode.ATTACHED))
        assertNull(sportsLiveWhyProbablyText(GameStatus.Channel, null))
        assertNull(sportsLiveWhyProbablyText(GameStatus.ProbablyLive(null), null))
    }
}
