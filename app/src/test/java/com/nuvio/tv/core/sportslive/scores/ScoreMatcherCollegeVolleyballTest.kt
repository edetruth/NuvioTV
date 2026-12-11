package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/**
 * #1306: a board is a college board when ESPN's own league slug says so, not when a hand-kept list names it. The college
 * volleyball boards were missing from that list, so #1298's nickname-only suffix rule and #1267's location reading were
 * skipped there. Every team carries the fields ESPN's women's college volleyball scoreboards gave (2026-11, 2026-12).
 */
class ScoreMatcherCollegeVolleyballTest {

    private val template = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })

    private fun team(abbr: String, display: String, short: String, name: String, location: String) =
        template.home.copy(abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location)

    private val louisiana = team("UL", "Louisiana Ragin' Cajuns", "Louisiana", "Ragin' Cajuns", "Louisiana")
    private val seLouisiana = team("SELA", "SE Louisiana Lions", "SE Louisiana", "Lions", "SE Louisiana")
    private val california = team("CAL", "California Golden Bears", "California", "Golden Bears", "California")
    private val kentucky = team("UK", "Kentucky Wildcats", "Kentucky", "Wildcats", "Kentucky")
    private val purdue = team("PUR", "Purdue Boilermakers", "Purdue", "Boilermakers", "Purdue")
    private val westernMichigan = team("WMU", "Western Michigan Broncos", "W Michigan", "Broncos", "Western Michigan")
    private val pennState = team("PSU", "Penn State Nittany Lions", "Penn State", "Nittany Lions", "Penn State")
    private val yale = team("YALE", "Yale Bulldogs", "Yale", "Bulldogs", "Yale")
    private val idahoState = team("IDST", "Idaho State Bengals", "Idaho St", "Bengals", "Idaho State")
    private val fullerton = team("CSUF", "Cal State Fullerton Titans", "Fullerton", "Titans", "Cal State Fullerton")

    private fun game(id: String, home: ScoreTeam, away: ScoreTeam, league: EspnLeague = EspnLeagueMap.COLLEGE_VOLLEYBALL_WOMEN) =
        template.copy(eventId = id, league = league, leagueSlug = league.league, home = home, away = away)

    private fun match(title: String, vararg events: ScoreSnapshot): String? {
        val start = template.startMs!!
        return matcher.match(ScoreCard("$title@$start", SportsLiveTeams.parse(title)!!, start, hasTimeOfDay = true), events.toList(), start)?.eventId
    }

    // V1: the card's school is longer, its extra word a compass word before ESPN's school.
    @Test
    fun `Southeastern Louisiana never takes Louisiana's volleyball game`() {
        assertNull(match("Southeastern Louisiana vs California", game("ul", california, louisiana)))
    }

    // V2: the same shape with another school pair.
    @Test
    fun `Eastern Kentucky never takes Kentucky's volleyball game`() {
        assertNull(match("Eastern Kentucky vs Purdue", game("uk", purdue, kentucky)))
    }

    // V3: the card's school is shorter, the tail of another school's ESPN short name ("W Michigan").
    @Test
    fun `Michigan never takes Western Michigan's volleyball game`() {
        assertNull(match("Michigan vs Penn State", game("wmu", pennState, westernMichigan)))
    }

    // V4: the men's college volleyball board is a college board too.
    @Test
    fun `Southeastern Louisiana never takes Louisiana's game on the men's volleyball board`() {
        assertNull(match("Southeastern Louisiana vs California", game("ul-m", california, louisiana, EspnLeagueMap.COLLEGE_VOLLEYBALL)))
    }

    // G1: the right school still matches by its own short name.
    @Test
    fun `SE Louisiana still takes its own volleyball game`() {
        assertEquals("sela", match("SE Louisiana vs California", game("sela", california, seLouisiana)))
    }

    // G2: a nickname is still a tail on a college volleyball board.
    @Test
    fun `a volleyball nickname still matches by the suffix`() {
        assertEquals("ul", match("UL Ragin Cajuns vs California", game("ul", california, louisiana)))
    }

    // G3: #1267's location reading applies on the volleyball board ("CS Fullerton" is ESPN's "Cal State Fullerton").
    @Test
    fun `CS Fullerton takes its volleyball game by its location`() {
        assertEquals("csuf", match("Idaho State vs CS Fullerton", game("csuf", idahoState, fullerton)))
    }

    // G4: a plain pair of schools is unchanged.
    @Test
    fun `Penn State vs Yale still takes its volleyball game`() {
        assertEquals("psu", match("Penn State vs Yale", game("psu", pennState, yale)))
    }

    // The rule: ESPN's slug says college; a pro board is never college.
    @Test
    fun `a board is college when its slug says so`() {
        assertEquals(
            listOf(true, true, true, true, true, false, false),
            listOf(
                EspnLeagueMap.COLLEGE_VOLLEYBALL_WOMEN, EspnLeagueMap.COLLEGE_VOLLEYBALL, EspnLeagueMap.COLLEGE_FOOTBALL,
                EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, EspnLeagueMap.NBA, EspnLeagueMap.WNBA
            ).map { it.isCollege }
        )
    }
}
