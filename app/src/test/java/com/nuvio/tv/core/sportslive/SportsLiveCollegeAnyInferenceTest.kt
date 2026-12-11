package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.identify.SportsLiveTeamIdentity
import com.nuvio.tv.core.sportslive.scores.DirectoryTeam
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1296: a card that names no sport (empty genres, "Other Sports") whose two schools only college lists hold, several of
 * them, is a sport-less college card: every college board, its men's college hockey included (real 12-10 rows).
 */
class SportsLiveCollegeAnyInferenceTest {

    private var nextId = 0

    private fun team(display: String, short: String, location: String, abbr: String) =
        (++nextId).toString().let { id -> DirectoryTeam(id, display, short, abbr, location, short, "https://example.invalid/$id.png") }

    private val stonehill = team("Stonehill Skyhawks", "Stonehill", "Stonehill", "STO")
    private val dartmouth = team("Dartmouth Big Green", "Dartmouth", "Dartmouth", "DART")
    private val austinPeay = team("Austin Peay Governors", "Austin Peay", "Austin Peay", "APSU")
    private val airForce = team("Air Force Falcons", "Air Force", "Air Force", "AF")
    private val nevada = team("Nevada Wolf Pack", "Nevada", "Nevada", "NEV")
    private val idaho = team("Idaho Vandals", "Idaho", "Idaho", "IDHO")

    /** Every list the inference reads loaded; the named ones with their teams, the rest a placeholder. */
    private fun directory(vararg lists: Pair<EspnLeague, List<DirectoryTeam>>): TeamDirectory {
        val dir = TeamDirectory()
        val given = lists.toMap()
        (SportsLiveSportInference.leagues + EspnLeagueMap.COLLEGE_BASKETBALL + EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN + EspnLeagueMap.COLLEGE_FOOTBALL).forEach { league ->
            dir.put(league, given[league] ?: listOf(team("Placeholder ${league.league}", "Placeholder", "Nowhere", "PLC")), 0L)
        }
        return dir
    }

    private fun card(name: String, sport: String? = null, catalog: String = "Live", genres: List<String> = emptyList()) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private val basketballBoth = directory(
        EspnLeagueMap.COLLEGE_BASKETBALL to listOf(stonehill, dartmouth, austinPeay, airForce),
        EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN to listOf(stonehill, dartmouth, austinPeay, airForce),
        EspnLeagueMap.COLLEGE_FOOTBALL to listOf(airForce, austinPeay)
    )

    @Test
    fun `C1 Stonehill vs Dartmouth under Other Sports is a college card on the men's college hockey board`() {
        val inferred = SportsLiveSportInference.infer(card("Stonehill vs Dartmouth", genres = listOf("Other Sports")), basketballBoth)
        assertEquals(EspnLeagueMap.COLLEGE_ANY, inferred.sport)
        assertTrue(inferred.sportInferred)
        val boards = EspnLeagueMap.leaguesFor(inferred)
        assertTrue(boards.toString(), EspnLeagueMap.COLLEGE_HOCKEY in boards)
        assertTrue(boards.toString(), EspnLeagueMap.COLLEGE_BASKETBALL in boards)
        assertTrue(boards.toString(), EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN in boards)
        assertFalse(boards.toString(), EspnLeagueMap.NBA in boards)
        assertEquals("COLLEGE", SportsLiveLeagueTags.of(inferred.sport!!))
        // Still a card whose sport no source states: the matcher's +-45 min rule applies.
        assertTrue(SportsLiveTeamIdentity.sportUnknown(inferred))
    }

    @Test
    fun `C2 Austin Peay vs Air Force with no genres is a college card on every college board`() {
        val inferred = SportsLiveSportInference.infer(card("Austin Peay vs Air Force"), basketballBoth)
        assertEquals(EspnLeagueMap.COLLEGE_ANY, inferred.sport)
        val boards = EspnLeagueMap.leaguesFor(inferred)
        assertTrue(boards.containsAll(listOf(EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, EspnLeagueMap.COLLEGE_FOOTBALL, EspnLeagueMap.COLLEGE_HOCKEY)))
    }

    @Test
    fun `C6 a pair only one college list holds keeps that list's tag`() {
        val dir = directory(EspnLeagueMap.COLLEGE_BASKETBALL to listOf(stonehill, dartmouth))
        assertEquals("NCAAM", SportsLiveSportInference.infer(card("Stonehill vs Dartmouth", genres = listOf("Other Sports")), dir).sport)
    }

    @Test
    fun `C7 a College catalog card one list holds both of is still narrowed to that list`() {
        val dir = directory(
            EspnLeagueMap.COLLEGE_BASKETBALL to listOf(nevada, idaho),
            EspnLeagueMap.COLLEGE_FOOTBALL to listOf(nevada)
        )
        val inferred = SportsLiveSportInference.infer(card("Nevada vs Idaho", sport = "COLLEGE", genres = listOf("COLLEGE")), dir)
        assertEquals("NCAAM", inferred.sport)
        assertEquals(listOf(EspnLeagueMap.COLLEGE_BASKETBALL), EspnLeagueMap.leaguesFor(inferred))
    }

    @Test
    fun `C8 inferring the inferred card again keeps it`() {
        val once = SportsLiveSportInference.infer(card("Stonehill vs Dartmouth", genres = listOf("Other Sports")), basketballBoth)
        assertEquals(once, SportsLiveSportInference.infer(once, basketballBoth))
    }

    @Test
    fun `C9 a card that states its sport is never made a college card`() {
        val stated = card("Stonehill vs Dartmouth", sport = "Hockey")
        assertEquals("Hockey", SportsLiveSportInference.infer(stated, basketballBoth).sport)
    }

    @Test
    fun `a pair a pro list also holds is never a college card`() {
        val heat = team("Miami Heat", "Heat", "Miami", "MIA")
        val celtics = team("Boston Celtics", "Celtics", "Boston", "BOS")
        val dir = directory(
            EspnLeagueMap.NBA to listOf(heat, celtics),
            EspnLeagueMap.COLLEGE_BASKETBALL to listOf(heat, celtics),
            EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN to listOf(heat, celtics)
        )
        assertTrue(SportsLiveSportInference.infer(card("Heat vs Celtics"), dir).sport != EspnLeagueMap.COLLEGE_ANY)
    }
}
