package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveSquad
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.core.sportslive.SportsLiveTitleNoise
import com.nuvio.tv.core.sportslive.TeamPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * live.36 T1 (#682, #984 step 2, #1094): the title cleanup behind [SportsLiveTitleCleanup.TITLE_CLEANUP_V2], on feed-lab
 * shapes (redacted to team names). Each class has its ON reading, its OFF reading (= live.35) and must-not-change rows.
 */
class TitleCleanupV2Test {

    private fun <T> v2(on: Boolean = true, block: () -> T): T {
        val was = SportsLiveTitleCleanup.on
        SportsLiveTitleCleanup.on = on
        try {
            return block()
        } finally {
            SportsLiveTitleCleanup.on = was
        }
    }

    private val start = "2026-12-08T00:30:00Z"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(id: String, display: String, short: String? = null, location: String? = null) = ScoreTeam(
        id = id, abbreviation = null, displayName = display, shortDisplayName = short, name = null, location = location,
        logo = null, score = null, linescores = emptyList()
    )

    private fun event(id: String, league: EspnLeague, home: ScoreTeam, away: ScoreTeam, at: String = start) = ScoreSnapshot(
        eventId = id, league = league, startMs = ms(at), state = ScoreState.IN, clockText = null, isFinal = false,
        home = home, away = away
    )

    private fun unknown(id: String, home: ScoreTeam, away: ScoreTeam, at: String = start) = ScoreSnapshot(
        eventId = id, league = EspnLeagueMap.SOCCER_ALL, leagueSlug = "all", leagueName = null, startMs = ms(at),
        state = ScoreState.IN, clockText = null, isFinal = false, home = home, away = away
    )

    private fun match(title: String, events: List<ScoreSnapshot>): String? {
        val teams = SportsLiveTeams.parse(title) ?: return null
        return ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard("$title@$start", teams, ms(start), hasTimeOfDay = true), events, ms(start))?.eventId
    }

    private val cbb = EspnLeague("basketball", "mens-college-basketball")

    @Test
    fun `the switch ships on`() {
        assertTrue(SportsLiveTitleCleanup.TITLE_CLEANUP_V2)
    }

    // C1: a date and time glued to the end of a title (#984 step 2, nightly 2026-12-07).

    @Test
    fun `a glued date and time comes off the second side`() {
        v2 {
            assertEquals(TeamPair("Incarnate Word", "McNeese"), SportsLiveTeams.parse("⏱️ Incarnate Word vs McNeese Dec 07 7:30PM ET"))
            assertEquals("MICHIGAN STATE", SportsLiveTeams.parse("⏱️ IOWA vs MICHIGAN STATE OCT 19 7:00 PM ET")?.away)
            // A zone word before the date stays (it may be a side: "UK" for Kentucky).
            assertEquals("TAMWORTH UK", SportsLiveTeams.parse("HARTLEPOOL vs TAMWORTH UK SAT 27 SEP 3:00PM ET")?.away)
        }
        v2(on = false) {
            assertNotEquals("McNeese", SportsLiveTeams.parse("⏱️ Incarnate Word vs McNeese Dec 07 7:30PM ET")?.away)
        }
    }

    @Test
    fun `a club number, a zone-named side or a bare clock never comes off`() {
        v2 {
            assertEquals("Racing 92 vs Toulouse", SportsLiveTitleNoise.withoutGluedDateTail("Racing 92 vs Toulouse"))
            assertEquals("Toulouse vs Racing 92", SportsLiveTitleNoise.withoutGluedDateTail("Toulouse vs Racing 92 Dec 07 7PM"))
            assertEquals("Schalke vs Hertha 03", SportsLiveTitleNoise.withoutGluedDateTail("Schalke vs Hertha 03 Sep 27 7:00PM"))
            assertEquals("Louisville vs UK", SportsLiveTitleNoise.withoutGluedDateTail("Louisville vs UK Dec 07 7:00PM ET"))
            assertEquals("Dream vs Sun 7:00PM", SportsLiveTitleNoise.withoutGluedDateTail("Dream vs Sun 7:00PM"))
            assertEquals("Hannover 96 vs Bremen", SportsLiveTitleNoise.withoutGluedDateTail("Hannover 96 vs Bremen"))
            assertEquals("Boston", SportsLiveTeams.parse("Sutton vs Boston 27 SEP 3:00PM")?.away)
        }
    }

    @Test
    fun `a dated college card matches its ESPN game only with the switch on`() {
        val game = event("g1", cbb, team("1", "McNeese Cowboys", "McNeese", "McNeese"), team("2", "Incarnate Word Cardinals", "Incarnate Word", "Incarnate Word"))
        val title = "⏱️ Incarnate Word vs McNeese Dec 07 7:30PM ET"
        assertEquals("g1", v2 { match(title, listOf(game)) })
        assertNull(v2(on = false) { match(title, listOf(game)) })
    }

    // C2: a heading written as the first side of a whole game.

    @Test
    fun `a heading before a whole game is no side`() {
        v2 {
            assertEquals(TeamPair("Mali", "Senegal"), SportsLiveTeams.parse("⏱️ Quarterfinal vs Mali vs. Senegal"))
            assertEquals(TeamPair("Galatasaray", "Aston Villa"), SportsLiveTeams.parse("📺 Fútbol UEFA Champions League vs Galatasaray vs. Aston Villa"))
            assertEquals("Canada", SportsLiveTeams.parse("📺 2026 Davis Cup Tennis vs Quarterfinal: Czechia vs. Canada")?.away)
            assertEquals("BYU", SportsLiveTeams.parse("📺 College Basketball vs Maui Invitational: Washington vs. BYU")?.away)
            assertEquals(TeamPair("Gulf Giants", "MI Emirates"), SportsLiveTeams.parse("International League T20 Cricket vs Gulf Giants vs. MI Emirates"))
        }
        v2(on = false) { assertEquals("Quarterfinal", SportsLiveTeams.parse("⏱️ Quarterfinal vs Mali vs. Senegal")?.home) }
    }

    @Test
    fun `several games in one row, doubles, repeated games and squad headings read as before`() {
        for (title in listOf(
            "⏱️ DAL vs SEA VGK vs. LA", "⏱️ H Heliövaara H Patten vs M Arnaldi vs J Struff",
            "⏱️ Pau vs Stade Francais (Pau vs Stade Francais)", "UEFA Youth League vs Real Madrid vs. Barcelona",
            "📺 D+ FR 04| NCAA Women's Basketball vs James Madison vs. George Mason", "Arsenal vs Chelsea", "ATP 250 vs Stockholm Open"
        )) {
            assertEquals(title, v2(on = false) { SportsLiveTeams.parse(title) }, v2 { SportsLiveTeams.parse(title) })
        }
    }

    @Test
    fun `a youth heading before a game never takes the senior game`() {
        val senior = unknown("s1", team("86", "Real Madrid", "Real Madrid"), team("83", "Barcelona", "Barcelona"))
        assertNull(v2 { match("UEFA Youth League vs Real Madrid vs. Barcelona", listOf(senior)) })
        val mali = team("10", "Mali", "Mali")
        val senegal = team("11", "Senegal", "Senegal")
        assertEquals("q1", v2 { match("⏱️ Quarterfinal vs Mali vs. Senegal", listOf(unknown("q1", mali, senegal))) })
    }

    // C3: a league heading read by the team lists and the copy merge (#682 report 53).

    private fun listed(id: String, name: String, short: String) =
        DirectoryTeam(id, name, short, null, null, null, "https://example.invalid/$id.png")

    private val eng1 = EspnLeague("soccer", "eng.1")

    private fun directory() = TeamDirectory().apply {
        put(eng1, listOf(listed("388", "Coventry City", "Coventry"), listed("373", "Ipswich Town", "Ipswich"),
            listed("362", "Aston Villa", "Aston Villa"), listed("363", "Chelsea", "Chelsea")), 0L)
        put(EspnLeague("basketball", "nba"), listOf(listed("1", "Coventry Kings", "Coventry"), listed("2", "Ipswich Owls", "Ipswich")), 0L)
    }

    @Test
    fun `a no-sport headed card gets its sport from the team lists only with the switch on`() {
        assertEquals(listOf(eng1), v2 { directory().leaguesHolding("VALIOLIIGA COVENTRY", "IPSWICH") })
        assertTrue(v2(on = false) { directory().leaguesHolding("VALIOLIIGA COVENTRY", "IPSWICH") }.isEmpty())
    }

    @Test
    fun `the switch adds nothing for a squad or a numbered league heading`() {
        for ((side, other) in listOf("ENGLISH PREMIER LEAGUE 2 ASTON VILLA" to "Aston Villa", "UEFA Youth League Real Madrid" to "Real Madrid")) {
            assertEquals(side, v2(on = false) { SportsLiveTeams.mergeMatch(side, other) }, v2 { SportsLiveTeams.mergeMatch(side, other) })
        }
        assertEquals(
            v2(on = false) { directory().leaguesHolding("ENGLISH PREMIER LEAGUE 2 ASTON VILLA", "CHELSEA") },
            v2 { directory().leaguesHolding("ENGLISH PREMIER LEAGUE 2 ASTON VILLA", "CHELSEA") }
        )
        assertNull(ScoreMatcher.leagueHeadingTeam("ENGLISH PREMIER LEAGUE 2 ASTON VILLA"))
    }

    @Test
    fun `a headed copy merges with the plain copy only with the switch on`() {
        assertNotEquals(SportsLiveTeams.MergeMatch.NONE, v2 { SportsLiveTeams.mergeMatch("BUNDESLIIGA BAYERN MUNCHEN", "FC Bayern Munchen") })
        assertNotEquals(SportsLiveTeams.MergeMatch.NONE, v2 { SportsLiveTeams.mergeMatch("VALIOLIIGA COVENTRY", "Coventry City") })
        assertEquals(SportsLiveTeams.MergeMatch.NONE, v2(on = false) { SportsLiveTeams.mergeMatch("VALIOLIIGA COVENTRY", "Coventry City") })
        // Two different clubs stay apart behind the heading.
        assertEquals(SportsLiveTeams.MergeMatch.NONE, v2 { SportsLiveTeams.mergeMatch("VALIOLIIGA COVENTRY", "Ipswich Town") })
    }

    // Review 682t1 (Gemini, checked): B1 squad leagues by name, B2 names before a glued date, B3 every list reader agrees.

    @Test
    fun `review B1 - a women's, youth or numbered league heading gives no game`() {
        for (title in listOf("Premier League 2 vs Arsenal vs. Chelsea", "UEFA Youth League vs Real Madrid vs. Barcelona")) {
            assertEquals(title, v2(on = false) { SportsLiveTeams.parse(title) }, v2 { SportsLiveTeams.parse(title) })
        }
        val senior = unknown("s1", team("359", "Arsenal", "Arsenal"), team("363", "Chelsea", "Chelsea"))
        assertNull(v2 { match("Premier League 2 vs Arsenal vs. Chelsea", listOf(senior)) })
    }

    @Test
    fun `review B2 - a name before a glued date keeps its month or Sun word`() {
        v2 {
            assertEquals("New York Liberty vs Connecticut Sun", SportsLiveTitleNoise.withoutGluedDateTail("New York Liberty vs Connecticut Sun Aug 15 7:00PM ET"))
            assertEquals("Smith vs May", SportsLiveTitleNoise.withoutGluedDateTail("Smith vs May Nov 29 8:00PM ET"))
            assertEquals("Storm vs Sun", SportsLiveTitleNoise.withoutGluedDateTail("Storm vs Sun Sun, Aug 15 7:00PM"))
            assertEquals("Team A vs Team B", SportsLiveTitleNoise.withoutGluedDateTail("Team A vs Team B 2026 Dec 07 7:00PM ET"))
        }
    }

    @Test
    fun `review B3 - every reader of the lists reads the heading alike`() {
        v2 {
            val dir = directory()
            assertEquals(dir.resolve(eng1, "COVENTRY")?.id, dir.resolve(eng1, "VALIOLIIGA COVENTRY")?.id)
            assertTrue(dir.holdsAny("VALIOLIIGA COVENTRY", listOf(eng1)))
            assertNull(dir.resolve(EspnLeague("basketball", "nba"), "VALIOLIIGA COVENTRY"))
        }
        assertNull(v2(on = false) { directory().resolve(eng1, "VALIOLIIGA COVENTRY") })
    }

    // #1130 (fix-check of review 682t1, cases on the issue): A teamIdsNaming reads the heading, B the squad-league branch
    // of the heading reader, C "Sun" before a month stays (data: 0 titles, fail closed), D a month-named side.

    @Test
    fun `1130 A - the ids reader reads a league heading as every other list reader`() {
        v2 {
            val dir = directory()
            assertEquals(setOf("388"), dir.teamIdsNaming(eng1, "COVENTRY"))
            assertEquals(dir.teamIdsNaming(eng1, "COVENTRY"), dir.teamIdsNaming(eng1, "VALIOLIIGA COVENTRY"))
            assertTrue(dir.teamIdsNaming(eng1, "VALIOLIIGA BRENTFORD").isEmpty())
            assertTrue(dir.teamIdsNaming(EspnLeague("basketball", "nba"), "VALIOLIIGA COVENTRY").isEmpty())
        }
        assertTrue(v2(on = false) { directory().teamIdsNaming(eng1, "VALIOLIIGA COVENTRY") }.isEmpty())
    }

    @Test
    fun `1130 B - a women's league heading the squad words do not name gives no game`() {
        // Only the league index knows these as women's leagues: the squad words read none.
        assertNull(SportsLiveSquad.ofCompetition("Premiere Ligue"))
        assertNull(SportsLiveSquad.ofCompetition("Copa de la Reina"))
        for (title in listOf("Premiere Ligue vs PSG vs. Lyon", "Copa de la Reina vs Barcelona vs. Real Madrid")) {
            assertEquals(title, v2(on = false) { SportsLiveTeams.parse(title) }, v2 { SportsLiveTeams.parse(title) })
        }
        val senior = unknown("s1", team("160", "Paris Saint-Germain", "PSG"), team("167", "Lyon", "Lyon"))
        assertNull(v2 { match("Premiere Ligue vs PSG vs. Lyon", listOf(senior)) })
    }

    @Test
    fun `1130 C - Sun before a month stays on the side`() {
        v2 {
            assertEquals("Arsenal vs Chelsea Sun", SportsLiveTitleNoise.withoutGluedDateTail("Arsenal vs Chelsea Sun Aug 15 7:00PM ET"))
            assertEquals("Arsenal vs Chelsea", SportsLiveTitleNoise.withoutGluedDateTail("Arsenal vs Chelsea Sun, Aug 15 7:00PM ET"))
        }
    }

    @Test
    fun `1130 D - a month-named side before a weekday or a numeric date stays`() {
        v2 {
            assertEquals("Smith vs May", SportsLiveTitleNoise.withoutGluedDateTail("Smith vs May Sat 7:00PM ET"))
            assertEquals("Smith vs May 11/29 7:00PM ET", SportsLiveTitleNoise.withoutGluedDateTail("Smith vs May 11/29 7:00PM ET"))
            assertEquals("Lamar vs VCU", SportsLiveTitleNoise.withoutGluedDateTail("Lamar vs VCU Dec 07 7:00PM ET"))
        }
    }

    // #930: a feed tag seen in the lab ("DK", "NORDICS") after the second side, cut only where the rest names a team (owner
    // 2026-12-09, #682). Cases 1-9 of the plan comment on #930.

    private val esp1 = EspnLeague("soccer", "esp.1")
    private val madrid = team("86", "Real Madrid", "Real Madrid")
    private val athletic = team("93", "Athletic Club", "Athletic Club")

    private fun spain() = TeamDirectory().apply {
        put(esp1, listOf(listed("86", "Real Madrid", "Real Madrid"), listed("93", "Athletic Club", "Athletic Club"),
            listed("94", "Valencia", "Valencia"), listed("97", "Osasuna", "Osasuna")), 0L)
    }

    @Test
    fun `930 case 1 and 2 - a trailing feed tag after the second side is cut when the rest is a team`() {
        val game = unknown("m1", athletic, madrid)
        assertEquals("m1", v2 { match("⏱️ ATHLETIC CLUB vs REAL MADRID DK", listOf(game)) })
        val valencia = unknown("v1", team("94", "Valencia", "Valencia"), team("97", "Osasuna", "Osasuna"))
        assertEquals("v1", v2 { match("⏱️ VALENCIA vs OSASUNA NORDICS", listOf(valencia)) })
    }

    @Test
    fun `930 case 3 and 4 - the copy merge and the team lists read the tagged side as its team`() {
        v2 {
            assertNotEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("REAL MADRID DK", "Real Madrid"))
            val dir = spain()
            assertEquals("86", dir.resolve(esp1, "REAL MADRID DK")?.id)
            assertEquals(setOf("86"), dir.teamIdsNaming(esp1, "REAL MADRID DK"))
            assertEquals(listOf(esp1), dir.leaguesHolding("ATHLETIC CLUB", "REAL MADRID DK"))
        }
    }

    @Test
    fun `930 case 5 - a rest that names no team gives nothing`() {
        v2 {
            assertNull(match("ATHLETIC CLUB vs UNKNOWN CLUB DK", listOf(unknown("m1", athletic, madrid))))
            assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("UNKNOWN CLUB DK", "Real Madrid"))
            assertNull(spain().resolve(esp1, "UNKNOWN CLUB DK"))
        }
    }

    @Test
    fun `930 case 6 - a tag that is part of a team name is kept`() {
        v2 {
            for (side in listOf("Paksi SE", "AIK ISHOCKEY", "KALMAR HC", "BJORKLOVEN SHL", "HELSINGBORG HC UNGDOM", "Hertha BSC", "Levante UD")) {
                assertNull(side, ScoreMatcher.feedTagTeam(side))
            }
        }
    }

    @Test
    fun `930 case 7 - only a capital tag as the last word after a team is cut`() {
        v2 {
            assertEquals("REAL MADRID", ScoreMatcher.feedTagTeam("REAL MADRID DK"))
            assertEquals("OSASUNA", ScoreMatcher.feedTagTeam("OSASUNA NORDICS"))
            for (side in listOf("Real Madrid Dk", "DK", "NORDICS", "REAL MADRID DK 2", "DK REAL MADRID")) {
                assertNull(side, ScoreMatcher.feedTagTeam(side))
            }
        }
    }

    @Test
    fun `930 case 8 - with the switch off the tagged side reads as before`() {
        v2(on = false) {
            assertNull(ScoreMatcher.feedTagTeam("REAL MADRID DK"))
            assertNull(match("⏱️ ATHLETIC CLUB vs REAL MADRID DK", listOf(unknown("m1", athletic, madrid))))
            assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("REAL MADRID DK", "Real Madrid"))
        }
    }

    @Test
    fun `930 case 9 - a youth side behind a tag never takes the senior game`() {
        assertNull(v2 { match("⏱️ ATHLETIC CLUB U19 vs REAL MADRID U19 DK", listOf(unknown("m1", athletic, madrid))) })
    }
}
