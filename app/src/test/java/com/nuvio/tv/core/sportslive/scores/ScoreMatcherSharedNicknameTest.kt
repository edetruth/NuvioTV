package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * #1305: on a college board many schools share one nickname (Tigers, Bobcats, Bulldogs). The nickname tail of #1298's suffix rule
 * counts only when the side is the nickname alone or the words before it name this school (location, short name, written code,
 * college form): "Texas Southern Tigers" is not Grambling's Tigers. F = failing before the fix, G = guard (green before and after).
 * The sweeps read ESPN's own men's college basketball board of 2026-11-15 (44 games, 14 shared nicknames), every field as ESPN gives it.
 */
class ScoreMatcherSharedNicknameTest {

    private val template = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val board = EspnFixtures.events(EspnFixtures.CBB_20261115, EspnLeagueMap.COLLEGE_BASKETBALL)
    private var matcher = ScoreMatcher(zone = { ZoneOffset.UTC })

    @After
    fun restore() {
        ScoreMatcher.collegeSuffixLeadOn = true
    }

    private fun team(abbr: String, display: String, short: String, name: String, location: String) =
        template.home.copy(abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location)

    private val grambling = team("GRAM", "Grambling Tigers", "Grambling", "Tigers", "Grambling")
    private val southern = team("SOU", "Southern Jaguars", "Southern", "Jaguars", "Southern")
    private val california = team("CAL", "California Golden Bears", "California", "Golden Bears", "California")
    private val louisiana = team("UL", "Louisiana Ragin' Cajuns", "Louisiana", "Ragin' Cajuns", "Louisiana")
    private val raiders = team("LV", "Las Vegas Raiders", "Raiders", "Raiders", "Las Vegas")
    private val chiefs = team("KC", "Kansas City Chiefs", "Chiefs", "Chiefs", "Kansas City")

    private fun game(id: String, home: ScoreTeam, away: ScoreTeam, league: EspnLeague = EspnLeagueMap.COLLEGE_BASKETBALL) =
        template.copy(eventId = id, league = league, leagueSlug = league.league, home = home, away = away)

    private fun match(title: String, vararg events: ScoreSnapshot): String? {
        val start = events.first().startMs!!
        val teams = SportsLiveTeams.parse(title) ?: return null
        return matcher.match(ScoreCard("$title@$start", teams, start, hasTimeOfDay = true), events.toList(), start)?.eventId
    }

    // F1 (verifier claim1, #1267 review): another school's name before the shared nickname.
    @Test
    fun `Texas Southern Tigers never takes Grambling's game`() {
        assertNull(match("Texas Southern Tigers vs Southern", game("gram", grambling, southern)))
    }

    // F2: the same with the sides the other way round.
    @Test
    fun `Texas Southern Tigers never takes Grambling's game from the second side`() {
        assertNull(match("Southern vs Texas Southern Tigers", game("gram2", southern, grambling)))
    }

    // F4: the rule is the same on a women's college board.
    @Test
    fun `a shared nickname takes no game on the women's college board either`() {
        assertNull(match("Texas Southern Tigers vs Southern", game("gramw", grambling, southern, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)))
    }

    /** Every (team, its opponent, its game) on the real board whose names carry no squad marker. */
    private fun sides(): List<Triple<ScoreTeam, ScoreTeam, ScoreSnapshot>> = board.flatMap { event ->
        listOf(Triple(event.home, event.away, event), Triple(event.away, event.home, event))
    }.filter { (team, opponent, _) ->
        listOf(team, opponent).all { it.name != null && it.location != null && '(' !in it.location!! && '(' !in it.displayName.orEmpty() }
    }

    // F3: every other school of the board with the same nickname, by its location and by its short name, on the real board.
    @Test
    fun `no school takes another school's game by a shared nickname on ESPN's real board`() {
        assertTrue("the before side took some", sweepWrong(on = false).isNotEmpty())
        assertEquals(emptyList<String>(), sweepWrong(on = true))
    }

    private fun sweepWrong(on: Boolean): List<String> {
        ScoreMatcher.collegeSuffixLeadOn = on
        matcher = ScoreMatcher(zone = { ZoneOffset.UTC }) // a fresh cache: the card keys repeat between the two sweeps
        var checks = 0
        val wrong = ArrayList<String>()
        for ((team, opponent, event) in sides()) {
            for ((other, _, _) in sides()) {
                if (other.name != team.name || other.location == team.location || other.name == opponent.name) continue
                for (lead in setOf(other.location!!, other.shortDisplayName!!)) {
                    val title = "$lead ${team.name} vs ${opponent.displayName}"
                    checks++
                    if (match(title, event) != null) wrong += "$title -> ${team.displayName}"
                }
            }
        }
        assertTrue("checks $checks", checks >= 40)
        return wrong
    }

    // G2: each school still takes its own game by its location or short name before its nickname.
    @Test
    fun `each school still takes its own game by its own name and nickname on ESPN's real board`() {
        val lost = ArrayList<String>()
        for ((team, opponent, event) in sides()) {
            for (lead in setOf(team.location!!, team.shortDisplayName!!)) {
                val title = "$lead ${team.name} vs ${opponent.displayName}"
                if (match(title, event) != event.eventId) lost += title
            }
        }
        assertEquals(emptyList<String>(), lost)
    }

    // G1: a lead written as the school's code.
    @Test
    fun `the school's written code before its nickname still matches`() {
        assertEquals("ul", match("UL Ragin Cajuns vs California", game("ul", california, louisiana)))
    }

    // G3: the nickname alone carries no other school's words.
    @Test
    fun `the nickname alone still matches`() {
        assertEquals("gram", match("Tigers vs Southern", game("gram", grambling, southern)))
    }

    // G4: pro boards are unchanged.
    @Test
    fun `the suffix rule on a pro board is unchanged`() {
        assertEquals("lv", match("Vegas Raiders vs Kansas City Chiefs", game("lv", chiefs, raiders, EspnLeagueMap.NFL)))
    }

    // G5: the replay's before side reads #1298's rule, so F1 matched before this change.
    @Test
    fun `the replay's before side reads the nickname rule without the school check`() {
        ScoreMatcher.collegeSuffixLeadOn = false
        assertEquals("gram", match("Texas Southern Tigers vs Southern", game("gram", grambling, southern)))
    }
}
