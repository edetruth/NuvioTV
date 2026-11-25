package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * live.29 step 3: the one matcher's thresholds from [SportsLiveTruthConfig] (defaults = today), the margin veto and the
 * exact-name tie-break.
 */
class ScoreMatcherStep3Test {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)

    private fun card(title: String, start: String) =
        ScoreCard("$title@$start", SportsLiveTeams.parse(title)!!, ms(start), hasTimeOfDay = true)

    private fun match(
        title: String,
        start: String,
        events: List<ScoreSnapshot>,
        config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT,
        now: String = start
    ) = ScoreMatcher(zone = { ZoneOffset.UTC }, config = config).match(card(title, start), events, ms(now))?.eventId

    private fun team(id: String, display: String, short: String? = null, name: String? = null, abbr: String? = null, location: String? = null) =
        ScoreTeam(
            id = id, abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location,
            logo = null, score = null, linescores = emptyList()
        )

    private fun event(id: String, home: ScoreTeam, away: ScoreTeam, start: String, league: EspnLeague = EspnLeagueMap.NBA) =
        ScoreSnapshot(
            eventId = id, league = league, startMs = ms(start), state = ScoreState.PRE, clockText = null, isFinal = false,
            home = home, away = away
        )

    @Test
    fun `the default config is today's matcher`() {
        val d = SportsLiveTruthConfig.DEFAULT
        assertEquals(ScoreMatcher.STRONG, d.matcherStrong)
        assertEquals(ScoreMatcher.WEAK, d.matcherWeak)
        assertEquals(ScoreMatcher.MIN_TOTAL, d.matcherMinScore)
        assertEquals(ScoreMatcher.BOTH_STRONG, d.matcherBothStrong)
        assertEquals(ScoreMatcher.WINDOW_MS, d.matcherWindowMs)
        assertEquals(ScoreMatcher.TIE_BREAK_MS, d.matcherTieBreakMs)
        // A STRONG nickname and a WEAK city: 3 + 2 = 5, today's least total.
        assertEquals("401909985", match("Pacers vs Philadelphia", "2026-11-15T18:00:00Z", nba))
    }

    @Test
    fun `the points and totals come from the config`() {
        // A WEAK side worth 1 point: 3 + 1 is under 5, and the time-off rule wants both sides STRONG.
        assertNull(match("Pacers vs Philadelphia", "2026-11-15T18:00:00Z", nba, SportsLiveTruthConfig(matcherWeak = 1)))
        // Both sides STRONG still match.
        assertEquals("401909985", match("Indiana Pacers at Philadelphia 76ers", "2026-11-15T18:00:00Z", nba, SportsLiveTruthConfig(matcherWeak = 1)))
        // A least total of 6 for cards: the WEAK city is no longer enough.
        assertNull(match("Pacers vs Philadelphia", "2026-11-15T18:00:00Z", nba, SportsLiveTruthConfig(matcherMinScore = 6)))
    }

    private val lakers = team("13", "Los Angeles Lakers", short = "Lakers", abbr = "LAL", location = "Los Angeles")
    private val celtics = team("2", "Boston Celtics", short = "Celtics", abbr = "BOS", location = "Boston")
    // A team only the city code names, WEAK (made up for the margin rule: its city written "BOS").
    private val rebels = team("900", "Boston Rebels", location = "BOS")

    @Test
    fun `the margin veto abstains when the runner-up is too close`() {
        val clear = event("e1", lakers, celtics, "2026-11-15T20:00:00Z")
        val close = event("e2", lakers, rebels, "2026-11-15T20:30:00Z")
        // 6 (two codes) against 5 (a code and a WEAK city): the default margin of 1 picks the 6.
        assertEquals("e1", match("LAL vs BOS", "2026-11-15T20:00:00Z", listOf(clear, close)))
        // A margin of 2: one point apart is too close, and neither is named by its own full names, so no score.
        assertNull(match("LAL vs BOS", "2026-11-15T20:00:00Z", listOf(clear, close), SportsLiveTruthConfig(marginMin = 2)))
    }

    @Test
    fun `a tie goes to the one game whose teams the card names by their own names`() {
        val chelsea = team("363", "Chelsea", short = "Chelsea", name = "Chelsea", abbr = "CHE")
        val arsenal = team("359", "Arsenal", short = "Arsenal", name = "Arsenal", abbr = "ARS")
        // A made-up club whose own name is the code "ARS".
        val ars = team("901", "ARS", short = "ARS", name = "ARS")
        val eng1 = EspnLeague("soccer", "eng.1")
        val byCode = event("e1", arsenal, chelsea, "2026-11-15T15:00:00Z", eng1)
        val byName = event("e2", ars, chelsea, "2026-11-15T15:00:00Z", eng1)
        // Both 6; only e2's teams are both named as written.
        assertEquals("e2", match("ARS vs Chelsea", "2026-11-15T15:00:00Z", listOf(byCode, byName)))
        // A doubleheader of the same two teams stays ambiguous.
        val again = event("e3", arsenal, chelsea, "2026-11-15T16:00:00Z", eng1)
        assertNull(match("Arsenal vs Chelsea", "2026-11-15T15:00:00Z", listOf(byCode, again)))
    }

    // --- Short codes only in capitals; alternate codes (live.29 step 3, ideas from the Teamarr research) ---

    @Test
    fun `a code matches an abbreviation only when written in capitals`() {
        assertEquals("401909985", match("IND @ PHI", "2026-11-15T18:00:00Z", nba))
        // "Ind" and "Phi" written as words are no codes (before step 3 they matched ESPN's IND and PHI).
        assertNull(match("Ind @ Phi", "2026-11-15T18:00:00Z", nba))
        val dayton = team("2168", "Dayton Flyers", short = "Dayton", name = "Flyers", abbr = "DAY", location = "Dayton")
        val duquesne = team("2184", "Duquesne Dukes", short = "Duquesne", name = "Dukes", abbr = "DUQ", location = "Duquesne")
        val game = event("d1", dayton, duquesne, "2026-11-15T19:00:00Z", EspnLeagueMap.COLLEGE_BASKETBALL)
        assertEquals("d1", match("DAY vs DUQ", "2026-11-15T19:00:00Z", listOf(game)))
        // The word "Day" is not Dayton.
        assertNull(match("Day vs Duquesne", "2026-11-15T19:00:00Z", listOf(game)))
    }

    @Test
    fun `an addon's alternate code finds ESPN's`() {
        val warriors = team("9", "Golden State Warriors", short = "Warriors", name = "Warriors", abbr = "GS", location = "Golden State")
        val game = event("w1", warriors, lakers, "2026-11-15T03:30:00Z")
        assertEquals("w1", match("LAL @ GSW", "2026-11-15T03:30:00Z", listOf(game)))
        assertNull(match("LAL @ GSX", "2026-11-15T03:30:00Z", listOf(game)))
    }

    @Test
    fun `written codes`() {
        assertEquals("phi", ScoreMatcher.writtenCode("PHI"))
        assertEquals("76ers", ScoreMatcher.writtenCode("76ERS"))
        assertEquals("sl", ScoreMatcher.writtenCode(" SL "))
        assertNull(ScoreMatcher.writtenCode("Phi"))
        assertNull(ScoreMatcher.writtenCode("A"))
        assertNull(ScoreMatcher.writtenCode("123"))
        assertNull(ScoreMatcher.writtenCode("LAKERS!"))
        assertNull(ScoreMatcher.writtenCode("NEWCASTLE"))
    }
}
