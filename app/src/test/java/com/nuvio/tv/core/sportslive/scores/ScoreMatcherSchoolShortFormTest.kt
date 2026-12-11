package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * #1267: school names ESPN writes in a short form the addons spell out (a compass word "SE", "Cal State" as "CS"/"CSU").
 * Every ESPN team below carries ESPN's own fields as its scoreboards gave them on 2026-12-10 (location, short name,
 * abbreviation); every card title is one the 2026-12-10 nightly listed LIVE with no score.
 */
class ScoreMatcherSchoolShortFormTest {

    private val template = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })

    @After
    fun restore() {
        ScoreMatcher.collegeShortFormsOn = true
    }

    private fun team(abbr: String, display: String, short: String, name: String, location: String) =
        template.home.copy(abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location)

    private val california = team("CAL", "California Golden Bears", "California", "Golden Bears", "California")
    private val seLouisiana = team("SELA", "SE Louisiana Lions", "SE Louisiana", "Lions", "SE Louisiana")
    private val louisiana = team("UL", "Louisiana Ragin' Cajuns", "Louisiana", "Ragin' Cajuns", "Louisiana")
    private val idahoState = team("IDST", "Idaho State Bengals", "Idaho St", "Bengals", "Idaho State")
    private val fullerton = team("CSUF", "Cal State Fullerton Titans", "Fullerton", "Titans", "Cal State Fullerton")
    private val ucSanDiego = team("UCSD", "UC San Diego Tritons", "UC San Diego", "Tritons", "UC San Diego")
    private val sanMarcos = team("CSSM", "Cal State San Marcos Cougars", "Cal State SM", "Cougars", "Cal State San Marcos")
    private val vmi = team("VMI", "VMI Keydets", "VMI", "Keydets", "VMI")
    private val bluefield = team("BLU", "Bluefield Ramblin' Rams", "Bluefield", "Ramblin' Rams", "Bluefield")

    private fun game(id: String, home: ScoreTeam, away: ScoreTeam, league: EspnLeague = EspnLeagueMap.COLLEGE_BASKETBALL) =
        template.copy(eventId = id, league = league, leagueSlug = league.league, home = home, away = away)

    private fun match(title: String, vararg events: ScoreSnapshot): String? {
        val start = template.startMs!!
        return matcher.match(ScoreCard("$title@$start", SportsLiveTeams.parse(title)!!, start, hasTimeOfDay = true), events.toList(), start)?.eventId
    }

    // C1: ESPN "SE Louisiana Lions at California Golden Bears", in play at 21:30 CST.
    @Test
    fun `Southeastern is ESPN's SE`() {
        val game = game("sela", california, seLouisiana)
        assertEquals("sela", match("California vs Southeastern Louisiana", game))
        assertEquals(false, ScoreMatcher.firstIsHome("Southeastern Louisiana", "California", game))
    }

    // C2: ESPN "Cal State Fullerton Titans at Idaho State Bengals", in play; ESPN's short name is "Fullerton".
    @Test
    fun `CS is Cal State, read against the school's location on a college board`() {
        val game = game("csuf", idahoState, fullerton)
        assertEquals("csuf", match("Idaho State vs CS Fullerton", game))
        assertEquals(true, ScoreMatcher.firstIsHome("Idaho State", "CS Fullerton", game))
    }

    // C3: women's college board, ESPN "Cal State San Marcos Cougars at UC San Diego Tritons", in play; the card in capitals.
    @Test
    fun `CSU is Cal State`() {
        val game = game("cssm", ucSanDiego, sanMarcos, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)
        assertEquals("cssm", match("CSU SAN MARCOS vs UC SAN DIEGO", game))
    }

    // C4: the compass word is rewritten, never dropped: the short forms add no reading of "Southeastern Louisiana" as Louisiana.
    // (The older suffix rule already reads it WEAK as "Louisiana" with the other side STRONG; that is a separate issue.)
    @Test
    fun `the short forms never make Southeastern Louisiana into Louisiana`() {
        val game = game("ul", california, louisiana)
        ScoreMatcher.collegeShortFormsOn = false
        val before = match("Southeastern Louisiana vs California", game)
        ScoreMatcher.collegeShortFormsOn = true
        assertEquals(before, match("Southeastern Louisiana vs California", game))
        assertTrue(ScoreMatcher.collegeAlternates("southeastern louisiana").none { it == "louisiana" })
    }

    // C5: on a pro board a school's location stays a city: the Cal State form meets it only on a college board (C3).
    @Test
    fun `the location reading is for college boards only`() {
        assertNull(match("CSU SAN MARCOS vs UC SAN DIEGO", game("pro", ucSanDiego, sanMarcos, EspnLeagueMap.NBA)))
    }

    // C6: the issue's Bluefield row: ESPN "Bluefield Ramblin' Rams at VMI Keydets" (live 37-26) matches today.
    @Test
    fun `Bluefield College is ESPN's Bluefield`() {
        assertEquals("blu", match("Bluefield College vs VMI", game("blu", vmi, bluefield)))
    }

    @Test
    fun `short forms are a closed set of leading words, and a one-word school is left alone`() {
        assertTrue("se louisiana" in ScoreMatcher.collegeAlternates("southeastern louisiana"))
        assertTrue("se missouri state" in ScoreMatcher.collegeAlternates("southeast missouri state"))
        assertTrue("nw state" in ScoreMatcher.collegeAlternates("northwestern state"))
        assertTrue("cal state fullerton" in ScoreMatcher.collegeAlternates("cs fullerton"))
        assertTrue("cal state san marcos" in ScoreMatcher.collegeAlternates("csu san marcos"))
        assertTrue(ScoreMatcher.collegeAlternates("northeastern").isEmpty())
        assertTrue(ScoreMatcher.collegeAlternates("csu").isEmpty())
    }

    @Test
    fun `the replay's before side reads none of it`() {
        ScoreMatcher.collegeShortFormsOn = false
        assertNull(match("California vs Southeastern Louisiana", game("sela-off", california, seLouisiana)))
        // C2 matched before too: the suffix rule reads "CS Fullerton" WEAK as ESPN's short name "Fullerton".
        assertEquals("csuf-off", match("Idaho State vs CS Fullerton", game("csuf-off", idahoState, fullerton)))
        assertNull(match("CSU SAN MARCOS vs UC SAN DIEGO", game("cssm-off", ucSanDiego, sanMarcos, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)))
        assertEquals("blu-off", match("Bluefield College vs VMI", game("blu-off", vmi, bluefield)))
    }
}
