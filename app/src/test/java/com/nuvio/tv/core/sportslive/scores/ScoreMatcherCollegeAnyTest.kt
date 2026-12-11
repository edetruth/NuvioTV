package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/**
 * #1296: a sport-less college card is on every college board; it takes a game only when exactly one board has the pair
 * near its start. ESPN's real fields for the 12-10 men's college hockey game "Stonehill Skyhawks at Dartmouth Big Green".
 */
class ScoreMatcherCollegeAnyTest {

    private val template = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)
    private val start = template.startMs!!

    private fun team(abbr: String, display: String, short: String, name: String, location: String) =
        template.home.copy(abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location)

    private val stonehill = team("STO", "Stonehill Skyhawks", "Stonehill", "Skyhawks", "Stonehill")
    private val dartmouth = team("DART", "Dartmouth Big Green", "Dartmouth", "Big Green", "Dartmouth")

    private fun game(id: String, league: EspnLeague, offsetMs: Long = 0L) =
        template.copy(eventId = id, league = league, leagueSlug = league.league, home = dartmouth, away = stonehill, startMs = start + offsetMs)

    // A card no source gives a sport, its sport inferred (the college tag): +-45 min only.
    private fun card(key: String) = ScoreCard(
        key, SportsLiveTeams.parse("Stonehill vs Dartmouth")!!, start, hasTimeOfDay = true, sportStated = false, sportInferred = true
    )

    @Test
    fun `C3 the pair's one meeting near the start, on the men's college hockey board, is the card's`() {
        val hockey = game("hockey", EspnLeagueMap.COLLEGE_HOCKEY)
        assertEquals("hockey", matcher.match(card("c3"), listOf(hockey), start)?.eventId)
    }

    @Test
    fun `C4 the pair also on another college board near the start gives no score`() {
        val hockey = game("hockey", EspnLeagueMap.COLLEGE_HOCKEY)
        val women = game("wbb", EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, offsetMs = 30 * 60_000L)
        assertNull(matcher.match(card("c4"), listOf(hockey, women), start))
    }

    @Test
    fun `C5 a matched card loses its score once another board answers with the pair near the start`() {
        val hockey = game("hockey", EspnLeagueMap.COLLEGE_HOCKEY)
        assertEquals("hockey", matcher.match(card("c5"), listOf(hockey), start)?.eventId)
        val men = game("mbb", EspnLeagueMap.COLLEGE_BASKETBALL, offsetMs = -20 * 60_000L)
        assertNull(matcher.match(card("c5"), listOf(hockey, men), start))
        // The other board drops the game again: the card's own game is back.
        assertEquals("hockey", matcher.match(card("c5"), listOf(hockey), start)?.eventId)
    }

    @Test
    fun `the pair's other meeting hours away is no second meeting`() {
        val hockey = game("hockey", EspnLeagueMap.COLLEGE_HOCKEY)
        val women = game("wbb", EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, offsetMs = 4 * 60 * 60_000L)
        assertEquals("hockey", matcher.match(card("far"), listOf(hockey, women), start)?.eventId)
    }

    @Test
    fun `C9 a card that states its sport keeps the strict match`() {
        val stated = ScoreCard("stated", SportsLiveTeams.parse("Stonehill vs Dartmouth")!!, start, hasTimeOfDay = true)
        val men = game("mbb", EspnLeagueMap.COLLEGE_BASKETBALL)
        val women = game("wbb", EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, offsetMs = 60 * 60_000L)
        assertEquals("mbb", matcher.match(stated, listOf(men, women), start)?.eventId)
    }

    @Test
    fun `B1 the pair's sole basketball meeting hours off gives nothing while the college hockey board has not answered`() {
        val men = game("mbb", EspnLeagueMap.COLLEGE_BASKETBALL, offsetMs = 2 * 60 * 60_000L)
        val held = listOf(EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)
        val hockeyLate: (EspnLeague, java.time.LocalDate) -> Boolean = { league, _ -> league !in EspnLeagueMap.COLLEGE_HOCKEY_FEEDS }
        assertNull(matcher.soleMeetingNear(card("b1"), listOf(men), listOf(men), held, hockeyLate))
        // Every board answered and none has a second meeting: the basketball game is the pair's sole meeting.
        assertEquals("mbb", matcher.soleMeetingNear(card("b1"), listOf(men), listOf(men), held) { _, _ -> true }?.eventId)
    }

    @Test
    fun `B2 a College card naming no sport gets no score when the pair is on two sports' boards near its start`() {
        val college = ScoreCard("b2", SportsLiveTeams.parse("Stonehill vs Dartmouth")!!, start, hasTimeOfDay = true)
        val men = game("mbb", EspnLeagueMap.COLLEGE_BASKETBALL)
        val hockey = game("hockey", EspnLeagueMap.COLLEGE_HOCKEY, offsetMs = 30 * 60_000L)
        assertNull(matcher.match(college, listOf(men, hockey), start))
        // The hockey board drops the game: the basketball game is the card's again.
        assertEquals("mbb", matcher.match(college, listOf(men), start)?.eventId)
    }
}
