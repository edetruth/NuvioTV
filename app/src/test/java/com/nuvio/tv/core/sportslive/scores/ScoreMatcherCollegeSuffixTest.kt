package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneOffset

/**
 * #1298: on a college board the suffix rule ("Raiders" is "Las Vegas Raiders") holds only when the shared tail is the team's
 * nickname, never its school: "Southeastern Louisiana" is not ESPN's "Louisiana", "Michigan" is not ESPN's "C Michigan".
 * Every ESPN team carries ESPN's own fields as its scoreboards give them (location, short name, nickname, abbreviation).
 */
class ScoreMatcherCollegeSuffixTest {

    private val template = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })

    @After
    fun restore() {
        ScoreMatcher.collegeSuffixNicknameOn = true
        ScoreMatcher.collegeShortFormsOn = true
    }

    private fun team(abbr: String, display: String, short: String, name: String, location: String) =
        template.home.copy(abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location)

    private val california = team("CAL", "California Golden Bears", "California", "Golden Bears", "California")
    private val louisiana = team("UL", "Louisiana Ragin' Cajuns", "Louisiana", "Ragin' Cajuns", "Louisiana")
    private val idahoState = team("IDST", "Idaho State Bengals", "Idaho St", "Bengals", "Idaho State")
    private val fullerton = team("CSUF", "Cal State Fullerton Titans", "Fullerton", "Titans", "Cal State Fullerton")
    private val centralMichigan = team("CMU", "Central Michigan Chippewas", "C Michigan", "Chippewas", "Central Michigan")
    private val ohio = team("OHIO", "Ohio Bobcats", "Ohio", "Bobcats", "Ohio")
    private val southern = team("SOU", "Southern Jaguars", "Southern", "Jaguars", "Southern")
    private val grambling = team("GRAM", "Grambling Tigers", "Grambling", "Tigers", "Grambling")
    private val raiders = team("LV", "Las Vegas Raiders", "Raiders", "Raiders", "Las Vegas")
    private val chiefs = team("KC", "Kansas City Chiefs", "Chiefs", "Chiefs", "Kansas City")

    private fun game(id: String, home: ScoreTeam, away: ScoreTeam, league: EspnLeague = EspnLeagueMap.COLLEGE_BASKETBALL) =
        template.copy(eventId = id, league = league, leagueSlug = league.league, home = home, away = away)

    private fun match(title: String, vararg events: ScoreSnapshot): String? {
        val start = template.startMs!!
        return matcher.match(ScoreCard("$title@$start", SportsLiveTeams.parse(title)!!, start, hasTimeOfDay = true), events.toList(), start)?.eventId
    }

    // S1 (issue, #1267 C4): the card longer, its extra word a compass word before ESPN's short name.
    @Test
    fun `Southeastern Louisiana never takes Louisiana's game`() {
        assertNull(match("Southeastern Louisiana vs California", game("ul", california, louisiana)))
    }

    // S2 (issue): "CS Fullerton" met ESPN's short name "Fullerton" by the suffix rule, the right game by luck; now only by
    // the school's location (#1267's Cal State reading), so with the short forms off it is no match.
    @Test
    fun `CS Fullerton takes the Fullerton game by its location, not by the suffix`() {
        assertEquals("csuf", match("Idaho State vs CS Fullerton", game("csuf", idahoState, fullerton)))
        ScoreMatcher.collegeShortFormsOn = false
        assertNull(match("Idaho State vs CS Fullerton", game("csuf-off", idahoState, fullerton)))
    }

    // S3: the card shorter, a school that is the tail of another school's ESPN short name ("C Michigan").
    @Test
    fun `Michigan never takes Central Michigan's game`() {
        assertNull(match("Michigan vs Ohio", game("cmu", ohio, centralMichigan)))
    }

    // S4: the extra word is no compass word but another school's ("Texas Southern" is not Southern University).
    @Test
    fun `Texas Southern never takes Southern's game`() {
        assertNull(match("Texas Southern vs Grambling", game("sou", grambling, southern)))
    }

    // G1: the nickname is a tail on a college board too.
    @Test
    fun `a college nickname still matches by the suffix`() {
        assertEquals("ul", match("UL Ragin Cajuns vs California", game("ul", california, louisiana)))
    }

    // G2: pro boards are unchanged.
    @Test
    fun `the suffix rule on a pro board is unchanged`() {
        assertEquals("lv", match("Raiders vs Chiefs", game("lv", chiefs, raiders, EspnLeagueMap.NFL)))
        assertEquals("lv2", match("Vegas Raiders vs Kansas City Chiefs", game("lv2", chiefs, raiders, EspnLeagueMap.NFL)))
    }

    // Before side: the replay's off switch reads the old rule, so S1, S3, S4 matched before this change.
    @Test
    fun `the replay's before side reads the old suffix rule`() {
        ScoreMatcher.collegeSuffixNicknameOn = false
        assertEquals("ul", match("Southeastern Louisiana vs California", game("ul", california, louisiana)))
        assertEquals("cmu", match("Michigan vs Ohio", game("cmu", ohio, centralMichigan)))
        assertEquals("sou", match("Texas Southern vs Grambling", game("sou", grambling, southern)))
    }
}
