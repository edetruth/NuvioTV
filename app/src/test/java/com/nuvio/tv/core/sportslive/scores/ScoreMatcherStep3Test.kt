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

    // --- Nightly section D, 2026-11-24_2010 and 2026-11-25_0313: real failing pairs on real ESPN boards ---

    private val ucl = EspnFixtures.events("espn_ucl_nightly_20261125.json", EspnLeague("soccer", "uefa.champions"))
    private val soccerAll = EspnFixtures.events("espn_soccer_all_nightly_20261125.json", EspnLeagueMap.SOCCER_ALL)
    private val cbb = EspnFixtures.events("espn_cbb_nightly_20261124.json", EspnLeagueMap.COLLEGE_BASKETBALL)

    /** The event a title attaches to, or null; a title naming no two sides attaches to nothing. */
    private fun attach(title: String, start: String, events: List<ScoreSnapshot>): String? {
        val teams = SportsLiveTeams.parse(title) ?: return null
        return ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard(title, teams, ms(start), hasTimeOfDay = true), events, ms(start))?.eventId
    }

    @Test
    fun `section D real misses now attach (3 of 4)`() {
        // ESPN "Sabah FK" (short "Sabah"): the club's name with its city after it, WEAK, beside a STRONG Barcelona.
        assertEquals("401915378", attach("Sabah Baku vs Barcelona", "2026-11-25T17:45:00Z", ucl))
        // ESPN "Viking FK": the FK tag is folded off on both sides.
        assertEquals("401915291", attach("Atlético Madrid vs Viking", "2026-11-25T20:00:00Z", ucl))
        // ESPN "Al-Nahda Club" against the addon's "Al Nahda SC": both club tags off, both sides STRONG (soccer/all).
        assertEquals("401912746", attach("Al-Taawoun vs Al Nahda SC", "2026-11-25T18:15:00Z", soccerAll))
        // Still a miss, on purpose: soccer/all's unknown league wants both sides STRONG, and "Nasaf Qarshi" is only WEAK.
        assertNull(attach("Nasaf Qarshi vs Al Khaldiya", "2026-11-25T13:45:00Z", soccerAll))
    }

    @Test
    fun `section D wrong candidates never attach`() {
        // Handball's Magdeburg against football's Sporting CP (Manchester United at Sporting).
        assertNull(attach("SC Magdeburg vs Sporting", "2026-11-25T20:00:00Z", ucl))
        // Each school plays someone else in the window.
        assertNull(attach("Saint Louis vs Colorado", "2026-11-26T02:30:00Z", cbb))
        assertNull(attach("Pittsburgh vs Stanford", "2026-11-24T18:30:00Z", cbb))
        assertNull(attach("Bentley vs Harvard", "2026-11-25T00:00:00Z", cbb))
    }

    @Test
    fun `German and Nordic letters written out meet ESPN's plain names`() {
        // ESPN "Bodo/Glimt" (soccer/all, both sides STRONG needed).
        assertEquals("401915380", attach("Bodoe/Glimt vs LASK Linz", "2026-11-24T17:45:00Z", soccerAll))
        assertEquals("401915380", attach("Bodø/Glimt vs LASK Linz", "2026-11-24T17:45:00Z", soccerAll))
    }

    @Test
    fun `rows with no two teams never attach`() {
        val titles = listOf(
            "## 24/7 Movies/actors ##", "## Cosmote Film 24/7 ##", "Movies 1 2025", "WBBL", "Womens Big Bash League",
            "New Belgrade Champions League Final", "[SE] V Film Action", "[SE] V Film Family", "[SE] V Film Hits"
        )
        for (title in titles) {
            assertNull(title, attach(title, "2026-11-25T18:00:00Z", soccerAll + ucl))
        }
    }

    @Test
    fun `fold helpers`() {
        assertEquals("bodo glimt", ScoreMatcher.transliterated("bodoe glimt"))
        assertEquals("koln", ScoreMatcher.transliterated("koeln"))
        assertEquals("viking", ScoreMatcher.clubTrimmed("viking fk"))
        assertEquals("al nahda", ScoreMatcher.clubTrimmed("al nahda club"))
        assertEquals("partizan", ScoreMatcher.clubTrimmed("fk partizan"))
        // Nothing but filler would be left: no variant ("Athletic Club" never becomes "athletic").
        assertNull(ScoreMatcher.clubTrimmed("athletic club"))
        assertNull(ScoreMatcher.clubTrimmed("viking"))
        assertEquals("sabah", ScoreMatcher.cityTail("sabah baku"))
        assertEquals("nasaf", ScoreMatcher.cityTail("nasaf qarshi"))
        assertNull(ScoreMatcher.cityTail("real madrid"))
        assertNull(ScoreMatcher.cityTail("colorado state"))
        assertNull(ScoreMatcher.cityTail("bayern munich ii"))
        assertNull(ScoreMatcher.cityTail("leicester city"))
        assertNull(ScoreMatcher.cityTail("ajax"))
    }

    @Test
    fun `a city tail never reads on a non-soccer feed`() {
        // A college "Colorado Springs"-style name against a one-word school name stays no match off soccer.
        val colorado = team("38", "Colorado Buffaloes", short = "Colorado", name = "Buffaloes", location = "Colorado")
        val utah = team("254", "Utah Utes", short = "Utah", name = "Utes", location = "Utah")
        val game = event("c1", colorado, utah, "2026-11-25T02:00:00Z", EspnLeagueMap.COLLEGE_BASKETBALL)
        assertNull(match("Colorado Springs vs Utah", "2026-11-25T02:00:00Z", listOf(game)))
    }

    @Test
    fun `inner apostrophes and more city names fold on both sides`() {
        assertEquals(SportsLiveTeams.normalise("Hawaii"), SportsLiveTeams.normalise("Hawai'i"))
        assertEquals("oconnell", SportsLiveTeams.normalise("O'Connell"))
        assertEquals("st johns", SportsLiveTeams.normalise("St. John's"))
        assertEquals(SportsLiveTeams.normalise("Dynamo Kyiv"), SportsLiveTeams.normalise("Dynamo Kiev"))
        assertEquals(SportsLiveTeams.normalise("Rapid Vienna"), SportsLiveTeams.normalise("Rapid Wien"))
    }

    // --- #493: squads must agree; a pair meeting in two sports is no one sport's game ---

    @Test
    fun `a senior card never takes the U17 game and the reverse`() {
        val qatar = team("q", "Qatar", short = "Qatar", name = "Qatar", abbr = "QAT")
        val japan = team("j", "Japan", short = "Japan", name = "Japan", abbr = "JPN")
        val u17 = event("u17", qatar, japan, "2026-11-25T15:00:00Z", EspnLeagueMap.SOCCER_ALL).copy(leagueSlug = "fifa.world.u17")
        assertNull(match("Qatar vs Japan", "2026-11-25T15:00:00Z", listOf(u17)))
        assertEquals("u17", match("Qatar U17 vs Japan U17", "2026-11-25T15:00:00Z", listOf(u17)))
        val bayern = team("132", "Bayern Munich", short = "Bayern", name = "Bayern Munich", abbr = "BAY")
        val augsburg = team("481", "Augsburg", short = "Augsburg", name = "Augsburg", abbr = "AUG")
        val senior = event("ger", bayern, augsburg, "2026-11-25T14:30:00Z", EspnLeague("soccer", "ger.1"))
        assertNull(match("Bayern Munich II vs Augsburg", "2026-11-25T14:30:00Z", listOf(senior)))
    }

    @Test
    fun `a pair meeting in two sports near the start is flagged`() {
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val madridFc = team("86", "Real Madrid", short = "Real Madrid", name = "Real Madrid", abbr = "RMA")
        val barcaFc = team("83", "Barcelona", short = "Barcelona", name = "Barcelona", abbr = "BAR")
        val madridBc = team("rm", "Real Madrid", short = "Real Madrid", name = "Real Madrid")
        val barcaBc = team("fcb", "FC Barcelona", short = "Barcelona", name = "Barcelona")
        val football = event("fb", madridFc, barcaFc, "2026-11-25T20:00:00Z", EspnLeague("soccer", "esp.1"))
        val basketball = event("bb", madridBc, barcaBc, "2026-11-25T19:30:00Z", EspnLeague("basketball", "euroleague"))
        val card = card("Real Madrid vs Barcelona", "2026-11-25T20:00:00Z")
        assertEquals(true, matcher.meetsInSeveralSports(card, listOf(football, basketball)))
        assertEquals(false, matcher.meetsInSeveralSports(card, listOf(football)))
        // Basketball a day later is outside the window.
        assertEquals(false, matcher.meetsInSeveralSports(card, listOf(football, basketball.copy(startMs = ms("2026-11-26T19:30:00Z")))))
        // A card with no time of day is never flagged here (the piggyback path needs a timed start).
        val untimed = ScoreCard("u", card.teams, ms("2026-11-25T00:00:00Z"), hasTimeOfDay = false)
        assertEquals(false, matcher.meetsInSeveralSports(untimed, listOf(football, basketball)))
    }

    // --- Review #527 F1: a squad word after a club's name is no city ---

    @Test
    fun `a reserve or youth squad never takes the senior game by the city-tail rule`() {
        val roma = team("104", "Roma", short = "Roma", name = "Roma", abbr = "ROM")
        val lazio = team("105", "Lazio", short = "Lazio", name = "Lazio", abbr = "LAZ")
        val senior = event("sa", roma, lazio, "2026-11-25T20:00:00Z", EspnLeague("soccer", "ita.1"))
        for (title in listOf(
            "Roma Primavera vs Lazio", "Roma Atletico vs Lazio", "Roma Promesas vs Lazio", "Roma Mestalla vs Lazio",
            "Roma Amateure vs Lazio", "Roma Juvenil vs Lazio", "Roma Espoirs vs Lazio", "Roma Jong vs Lazio"
        )) {
            assertNull(title, match(title, "2026-11-25T17:30:00Z", listOf(senior)))
        }
        // A city after the club's name still reads (the Sabah Baku case).
        assertEquals("sa", match("Roma Capitale vs Lazio", "2026-11-25T20:00:00Z", listOf(senior)))
        // firstIsHome agrees with a city-tail match, so a score is put on the right side.
        val sabah = ucl.single { it.eventId == "401915378" }
        assertEquals(true, ScoreMatcher.firstIsHome("Sabah Baku", "Barcelona", sabah))
    }

    // --- Review #527 F2: inside the margin, a lower-scoring runner-up never wins a tie-break ---

    @Test
    fun `a lower-scoring runner-up inside the margin makes the pick ambiguous, never the winner`() {
        // e1: 6 by two codes, named by no own name, 50 min from the card.
        val leader = event("e1", lakers, celtics, "2026-11-15T20:50:00Z")
        // e2: 5 (a club whose own name is "LAL" + a WEAK city code), another league, at the card's start.
        val lal = team("902", "LAL", short = "LAL", name = "LAL")
        val runnerUp = event("e2", lal, rebels, "2026-11-15T20:00:00Z", EspnLeague("basketball", "wnba"))
        val events = listOf(leader, runnerUp)
        assertNull(match("LAL vs BOS", "2026-11-15T20:00:00Z", events, SportsLiveTruthConfig(marginMin = 2)))
        // The default margin keeps the clear leader.
        assertEquals("e1", match("LAL vs BOS", "2026-11-15T20:00:00Z", events))
    }

    // --- Review #527 F3: a trim never leaves a bare "State" ---

    @Test
    fun `SC State never folds to a bare State`() {
        assertNull(ScoreMatcher.clubTrimmed("sc state"))
        assertNull(ScoreMatcher.clubTrimmed("fc tech"))
        assertEquals("freiburg", ScoreMatcher.clubTrimmed("sc freiburg"))
        val scState = team("2569", "South Carolina State Bulldogs", short = "SC State", name = "Bulldogs", abbr = "SCST", location = "South Carolina State")
        val morgan = team("2415", "Morgan State Bears", short = "Morgan St", name = "Bears", abbr = "MORG", location = "Morgan State")
        val game = event("s1", scState, morgan, "2026-11-25T23:00:00Z", EspnLeagueMap.COLLEGE_BASKETBALL)
        assertEquals("s1", match("SC State vs Morgan State", "2026-11-25T23:00:00Z", listOf(game)))
    }
    // --- Review #527 F12 ---

    @Test
    fun `M'gladbach and accented city names still fold`() {
        assertEquals("borussia monchengladbach", SportsLiveTeams.canonicalise("M'gladbach"))
        assertEquals("borussia monchengladbach", SportsLiveTeams.canonicalise("Borussia M'gladbach"))
        assertEquals("nuremberg", SportsLiveTeams.normalise("1. FC Nürnberg"))
        assertEquals(SportsLiveTeams.normalise("IFK Gothenburg"), SportsLiveTeams.normalise("IFK Göteborg"))
        assertEquals(SportsLiveTeams.normalise("Dinamo Bucharest"), SportsLiveTeams.normalise("Dinamo București"))
    }
}
