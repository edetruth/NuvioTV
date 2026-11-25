package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 3: a league neither side of a card belongs to is vetoed for it ([TeamDirectory.foreignTo]); teams seen on
 * fetched scoreboards keep a league ([TeamDirectory.learn], zero extra requests). Nightly 2026-11-25 section D: EuroLeague
 * games routed to "basketball/nba, basketball/mens-college-basketball".
 */
class TeamDirectoryForeignTest {

    private val nbaTeams = TeamDirectory.parse(EspnFixtures.json("espn_teams_nba_20261118.json"), EspnFixtures.moshi)!!
    private val cbbTeams = TeamDirectory.parse(EspnFixtures.json("espn_teams_cbb_20261118.json"), EspnFixtures.moshi)!!
    private val basketball = listOf(EspnLeagueMap.NBA, EspnLeagueMap.COLLEGE_BASKETBALL)

    private fun directory(nba: Boolean = true, college: Boolean = true) = TeamDirectory().apply {
        if (nba) put(EspnLeagueMap.NBA, nbaTeams, 0L)
        if (college) put(EspnLeagueMap.COLLEGE_BASKETBALL, cbbTeams, 0L)
    }

    private fun pair(title: String) = SportsLiveTeams.parse(title)!!

    @Test
    fun `EuroLeague games are foreign to the NBA and college lists`() {
        val d = directory()
        assertTrue(d.foreignTo(basketball, pair("BC Dubai vs Partizan")))
        assertTrue(d.foreignTo(basketball, pair("Olympiacos B.C. vs Hapoel Tel Aviv")))
        assertTrue(d.foreignTo(basketball, pair("Saski Baskonia vs Anadolu Efes")))
        assertTrue(d.foreignTo(basketball, pair("Real Madrid vs Zalgiris Kaunas")))
    }

    @Test
    fun `a side of the league keeps it`() {
        val d = directory()
        assertFalse(d.foreignTo(listOf(EspnLeagueMap.NBA), pair("Indiana Pacers at Philadelphia 76ers")))
        assertFalse(d.foreignTo(listOf(EspnLeagueMap.NBA), pair("Brooklyn Nets vs Minnesota Lynx Timberwolves")))
        // One side is enough: the other may be a team the list lacks.
        assertFalse(d.foreignTo(basketball, pair("Duke vs Bentley")))
        // A city alone names a team (WEAK): kept.
        assertFalse(d.foreignTo(listOf(EspnLeagueMap.NBA), pair("Boston vs New York")))
    }

    @Test
    fun `a league without its list is never vetoed`() {
        assertFalse(directory(college = false).foreignTo(basketball, pair("BC Dubai vs Partizan")))
        assertFalse(TeamDirectory().foreignTo(listOf(EspnLeagueMap.NBA), pair("BC Dubai vs Partizan")))
        assertFalse(directory().foreignTo(emptyList(), pair("BC Dubai vs Partizan")))
        // soccer/all has no list.
        assertFalse(directory().foreignTo(listOf(EspnLeagueMap.SOCCER_ALL), pair("Barys Astana vs Severstal Cherepovets")))
    }

    @Test
    fun `a team seen on a fetched scoreboard keeps its league`() {
        val d = directory(college = false)
        val nba = listOf(EspnLeagueMap.NBA)
        val teams = pair("Ottawa Blackjacks vs Calgary Surge")
        assertTrue(d.foreignTo(nba, teams))
        fun team(id: String, name: String) = ScoreTeam(
            id = id, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
            logo = null, score = 80, linescores = listOf(20, 20, 20, 20)
        )
        val game = ScoreSnapshot(
            eventId = "x1", league = EspnLeagueMap.NBA, startMs = 0L, state = ScoreState.POST, clockText = null, isFinal = true,
            home = team("9001", "Ottawa Blackjacks"), away = team("9002", "Calgary Surge")
        )
        d.learn(EspnLeagueMap.NBA, listOf(game))
        assertFalse(d.foreignTo(nba, teams))
        // Learning never makes a team resolve (logos, merging): the list itself is unchanged.
        assertTrue(d.resolve(EspnLeagueMap.NBA, "Ottawa Blackjacks") == null)
    }
}
