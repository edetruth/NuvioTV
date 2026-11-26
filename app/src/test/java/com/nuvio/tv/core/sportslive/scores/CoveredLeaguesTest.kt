package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 step 4 (#536): one covered-leagues helper decides coverage for the truth pass and every reader. */
class CoveredLeaguesTest {

    private val nbaTeams = TeamDirectory.parse(EspnFixtures.json("espn_teams_nba_20261118.json"), EspnFixtures.moshi)!!
    private val cbbTeams = TeamDirectory.parse(EspnFixtures.json("espn_teams_cbb_20261118.json"), EspnFixtures.moshi)!!

    private fun team(id: String, name: String, short: String? = null, nickname: String? = null) =
        DirectoryTeam(id, name, short, null, null, nickname, "https://example.invalid/$id.png")

    private val nhlTeams = listOf(team("1", "Boston Bruins", "Bruins"), team("2", "Toronto Maple Leafs", "Maple Leafs"))
    private val mlsTeams = listOf(team("10", "Seattle Sounders FC", "Sounders"), team("11", "Orlando City SC", "Orlando City"))
    private val nwslTeams = listOf(team("20", "Portland Thorns FC", "Thorns"), team("21", "Orlando Pride", "Pride"))
    private val mls = EspnLeague("soccer", "usa.1")

    private fun directory() = TeamDirectory().apply {
        put(EspnLeagueMap.NBA, nbaTeams, 0L)
        put(EspnLeagueMap.COLLEGE_BASKETBALL, cbbTeams, 0L)
        put(EspnLeagueMap.NHL, nhlTeams, 0L)
        put(mls, mlsTeams, 0L)
        put(EspnLeagueMap.NWSL, nwslTeams, 0L)
    }

    private fun card(name: String, sport: String?, genres: List<String> = emptyList()) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = 1_000_000L, sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun scoreTeam(id: String, name: String) = ScoreTeam(
        id = id, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = 1, linescores = emptyList()
    )

    private fun game(id: String, home: String, away: String) = ScoreSnapshot(
        eventId = id, league = EspnLeagueMap.NBA, startMs = 0L, state = ScoreState.IN, clockText = null, isFinal = false,
        home = scoreTeam("$id-h", home), away = scoreTeam("$id-a", away)
    )

    @Test
    fun `a EuroLeague Basketball card is uncovered with no NBA feed and may be estimated`() {
        val d = directory()
        val euro = card("BC Dubai vs Partizan", "Basketball")
        assertTrue(EspnLeagueMap.leaguesFor(euro).isNotEmpty())
        assertEquals(emptyList<EspnLeague>(), CoveredLeagues.of(euro, d))
        // Now remembered: a main-thread reader sees it too.
        assertEquals(emptyList<EspnLeague>(), CoveredLeagues.of(euro, d, compute = false))
        assertTrue(SpineBudget.leaguesOf(listOf(euro), d).isEmpty())
        assertTrue(SportsLiveEndedGames.estimateGate(false, emptySet(), d)(euro))
        // The sport tag keeps it off the piggyback path: it reads plain Live, never No score yet.
        assertFalse(LiveScoresRepository.hasScoreFeed(euro, d))
    }

    @Test
    fun `a main thread read never scans a cold list and sees the veto once a pass has remembered it`() {
        val d = directory()
        val euro = card("BC Dubai vs Partizan", "Basketball")
        // Cold: fail open, the routed leagues stay (nothing was scanned).
        assertEquals(EspnLeagueMap.leaguesFor(euro), CoveredLeagues.of(euro, d, compute = false))
        assertTrue(LiveScoresRepository.hasScoreFeed(euro, d))
        // The off-thread pass remembers it.
        assertTrue(CoveredLeagues.of(euro, d).isEmpty())
        assertTrue(CoveredLeagues.of(euro, d, compute = false).isEmpty())
        assertFalse(LiveScoresRepository.hasScoreFeed(euro, d))
        // A team learned moves the generation: cold again, so the league stays until the pass runs.
        d.learn(EspnLeagueMap.NBA, listOf(game("x2", "BC Dubai", "Partizan")))
        assertTrue(EspnLeagueMap.NBA in CoveredLeagues.of(euro, d, compute = false))
    }

    @Test
    fun `a real NBA card stays covered and is not estimated`() {
        val d = directory()
        val nba = card("Indiana Pacers at Philadelphia 76ers", "Basketball")
        assertTrue(EspnLeagueMap.NBA in CoveredLeagues.of(nba, d))
        assertFalse(SportsLiveEndedGames.estimateGate(false, emptySet(), d)(nba))
        assertTrue(LiveScoresRepository.hasScoreFeed(nba, d))
    }

    @Test
    fun `a Czech hockey Hockey card is uncovered`() {
        val d = directory()
        val czech = card("HC Sparta Praha vs Bili Tygri Liberec", "Hockey")
        assertTrue(EspnLeagueMap.NHL in EspnLeagueMap.leaguesFor(czech))
        assertEquals(emptyList<EspnLeague>(), CoveredLeagues.of(czech, d))
        assertTrue(SpineBudget.leaguesOf(listOf(czech), d).isEmpty())
        val nhl = card("Boston Bruins vs Toronto Maple Leafs", "Hockey")
        assertEquals(listOf(EspnLeagueMap.NHL), CoveredLeagues.of(nhl, d))
    }

    @Test
    fun `a misfiled NWSL card routed to the mens league is kept through its womens counterpart`() {
        val d = directory()
        val thorns = card("Portland Thorns vs Orlando Pride", "Soccer", genres = listOf("MLS"))
        assertEquals(listOf(mls), EspnLeagueMap.leaguesFor(thorns))
        assertEquals(EspnLeagueMap.NWSL, EspnLeagueMap.womenFallbackFor(thorns))
        assertEquals(listOf(EspnLeagueMap.NWSL), CoveredLeagues.of(thorns, d))
        assertEquals(EspnLeagueMap.NWSL, CoveredLeagues.fallbackFor(thorns, d))
        // A card naming one MLS side keeps the mens league.
        val sounders = card("Seattle Sounders vs Orlando City", "Soccer", genres = listOf("MLS"))
        assertEquals(listOf(mls), CoveredLeagues.of(sounders, d))
    }

    @Test
    fun `a school of a college list keeps a Basketball card that the NBA list does not name`() {
        val d = directory()
        val schools = card("Duke vs Bentley", "Basketball")
        assertEquals(listOf(EspnLeagueMap.COLLEGE_BASKETBALL), CoveredLeagues.of(schools, d))
    }

    @Test
    fun `a team learned from a scoreboard covers its league and the coverage revision moves`() {
        val d = directory()
        val blackjacks = card("Ottawa Blackjacks vs Calgary Surge", "Basketball")
        assertTrue(CoveredLeagues.of(blackjacks, d).isEmpty())
        val before = d.coverageRevision.value
        d.learn(EspnLeagueMap.NBA, listOf(game("x1", "Ottawa Blackjacks", "Calgary Surge")))
        assertTrue(d.coverageRevision.value > before)
        assertEquals(listOf(EspnLeagueMap.NBA), CoveredLeagues.of(blackjacks, d))
        // Learning the same teams again changes nothing.
        val after = d.coverageRevision.value
        d.learn(EspnLeagueMap.NBA, listOf(game("x1", "Ottawa Blackjacks", "Calgary Surge")))
        assertEquals(after, d.coverageRevision.value)
    }

    @Test
    fun `a league without its list is never vetoed`() {
        val euro = card("BC Dubai vs Partizan", "Basketball")
        assertEquals(EspnLeagueMap.leaguesFor(euro), CoveredLeagues.of(euro, TeamDirectory()))
    }

    @Test
    fun `500 cards are decided quickly once the lists are loaded`() {
        val d = directory()
        d.put(EspnLeagueMap.COLLEGE_BASKETBALL, cbbTeams + (1..360).map { team("c$it", "School $it University", "School $it") }, 0L)
        val cards = (1..500).map { card("Club $it vs Side ${it + 1}", "Basketball") }
        CoveredLeagues.of(cards.first(), d)
        val start = System.nanoTime()
        cards.forEach { CoveredLeagues.of(it, d) }
        val coldMs = (System.nanoTime() - start) / 1_000_000
        val again = System.nanoTime()
        cards.forEach { CoveredLeagues.of(it, d) }
        val memoMs = (System.nanoTime() - again) / 1_000_000
        // Generous JVM bounds; the onn figure is measured on the device.
        assertTrue("cold pass $coldMs ms", coldMs < 20_000)
        assertTrue("memoised pass $memoMs ms", memoMs < 500)
    }
}
