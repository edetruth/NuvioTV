package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #683 item 2: every reader of a side's squad (matcher, merge, router, nations, cricket) reads [SportsLiveSquad], so a
 * women's, youth or reserve side never takes a senior game or copy, in any of the languages listings use.
 */
class SportsLiveSquadConsumersTest {

    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
    private val start = "2026-11-16T19:45:00Z"

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private fun game(home: String, away: String, slug: String = "ger.1", leagueName: String? = null, id: String = "g") = ScoreSnapshot(
        eventId = id, league = EspnLeague("soccer", slug), leagueName = leagueName, startMs = ms(start),
        state = ScoreState.PRE, clockText = null, isFinal = false, home = team(home), away = team(away)
    )

    private fun match(title: String, vararg events: ScoreSnapshot, listing: String? = null): String? {
        // A key per question: the matcher remembers a card's match by its key.
        val key = "$title|$listing|${events.joinToString { it.eventId }}"
        val card = ScoreCard(key, SportsLiveTeams.parse(title)!!, ms(start), hasTimeOfDay = true, qualifier = listing)
        return matcher.match(card, events.toList(), ms(start))?.eventId
    }

    private fun item(title: String, sport: String? = "Soccer", genres: List<String> = emptyList(), catalog: String = "Live") = SportsLiveItem(
        meta = MetaPreview(
            id = title, type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null, posterShape = PosterShape.LANDSCAPE,
            background = null, logo = null, description = null, releaseInfo = null, imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = false, isChannel = false, startMs = ms(start), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title)
    )

    @Test
    fun `a women's side in any language never takes the senior game`() {
        val senior = game("Bayern Munich", "VfL Wolfsburg")
        assertEquals("g", match("Bayern Munich vs VfL Wolfsburg", senior))
        for (title in listOf(
            "Bayern Munich Frauen vs VfL Wolfsburg Frauen", "Bayern Munich Damen vs VfL Wolfsburg Damen",
            "Bayern Munich Femenino vs VfL Wolfsburg Femenino", "Bayern Munich Vrouwen vs VfL Wolfsburg Vrouwen",
            "Bayern Munich Femminile vs VfL Wolfsburg Femminile", "Bayern Munich Ladies vs VfL Wolfsburg Ladies"
        )) {
            assertNull(title, match(title, senior))
        }
    }

    @Test
    fun `the same women's marker in two languages is one squad`() {
        val women = game("Bayern Munich Women", "VfL Wolfsburg Women", slug = "eng.1")
        assertEquals("g", match("Bayern Munich Frauen vs VfL Wolfsburg Frauen", women))
        assertNull(match("Bayern Munich vs VfL Wolfsburg", women))
    }

    @Test
    fun `reserve and youth sides never take the senior game, nor the reverse`() {
        val senior = game("Bayern Munich", "FC Augsburg")
        val reserves = game("Bayern Munich II", "FC Augsburg II", id = "r")
        for (title in listOf("Bayern Munich II vs FC Augsburg II", "Bayern Munich Reserves vs Augsburg Reserves")) {
            assertNull(title, match(title, senior))
            assertEquals(title, "r", match(title, reserves))
        }
        assertNull(match("Bayern Munich vs Augsburg", reserves))
        assertNull(match("Ajax vs PSV", game("Jong Ajax", "Jong PSV", slug = "ned.2")))
        assertEquals("g", match("Jong Ajax vs Jong PSV", game("Jong Ajax", "Jong PSV", slug = "ned.2")))
        assertNull(match("Roma Primavera vs Lazio Primavera", game("Roma", "Lazio", slug = "ita.1")))
        assertNull(match("Mexico Sub-17 vs Argentina Sub-17", game("Mexico", "Argentina", slug = "fifa.friendly")))
    }

    @Test
    fun `ESPN's competition name says the squad when the team names do not (671, 668 F1)`() {
        for (name in listOf("Frauen-Bundesliga", "Serie A Femminile", "Liga F", "Vrouwen Eredivisie", "UEFA Youth League", "Liga MX Femenil")) {
            val event = game("Bayern Munich", "VfL Wolfsburg", slug = "all", leagueName = name)
            assertNull(name, match("Bayern Munich vs VfL Wolfsburg", event))
            assertTrue(name, ScoreMatcher.uncertainCompetition(event))
        }
        assertTrue(ScoreMatcher.isWomenGame(game("A", "B", slug = "all", leagueName = "Frauen-Bundesliga")))
        assertEquals("u19", ScoreMatcher.leagueQualifier("all", "UEFA Youth League"))
        assertEquals("u17", ScoreMatcher.leagueQualifier("all", "Mundial Sub-17"))
    }

    @Test
    fun `a listing whose competition is women's or youth qualifies its plain sides`() {
        val senior = game("Bayern Munich", "VfL Wolfsburg")
        val women = game("Bayern Munich", "VfL Wolfsburg", slug = "all", leagueName = "Women's Friendly", id = "w")
        assertNull(match("Bayern Munich vs VfL Wolfsburg", senior, listing = "w"))
        assertEquals("w", match("Bayern Munich vs VfL Wolfsburg", women, listing = "w"))
        assertEquals("w", ScoreCard.from(item("Bayern Munich vs VfL Wolfsburg", genres = listOf("Frauen-Bundesliga")))!!.qualifier)
        // #720: a catalog's squad only vetoes, it never stands in for a side's.
        assertNull(ScoreCard.from(item("Mexico vs Argentina", catalog = "Mundial Sub-17"))!!.qualifier)
        assertEquals("u17", ScoreCard.from(item("Mexico vs Argentina", catalog = "Mundial Sub-17"))!!.listingVeto)
        assertNull(ScoreCard.from(item("Bayern Munich vs VfL Wolfsburg", genres = listOf("Bundesliga")))!!.qualifier)
    }

    @Test
    fun `merging copies reads the same markers`() {
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Bayern Munich II", "Bayern Munich"))
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Real Madrid Castilla", "Real Madrid"))
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Roma Femminile", "Roma"))
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Ajax Vrouwen", "Ajax"))
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Mexico Sub-17", "Mexico"))
        assertEquals(SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch("Mexico U17", "Mexico U20"))
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Roma Femminile", "Roma Women"))
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Bayern München Frauen", "Bayern Munich W"))
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Mexico Sub-17", "México U17"))
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Bayern Munich II", "Bayern Munich II"))
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Boca Juniors", "Boca Juniors"))
    }

    @Test
    fun `a women's competition word routes away from the men's league (671)`() {
        assertTrue(EspnLeague("soccer", "ger.1") in EspnLeagueMap.leaguesFor(sport = "Bundesliga", hints = listOf("Bayern vs Wolfsburg")))
        assertFalse(EspnLeague("soccer", "ger.1") in EspnLeagueMap.leaguesFor(sport = "Frauen-Bundesliga", hints = listOf("Bayern vs Wolfsburg")))
        assertFalse(EspnLeague("soccer", "ita.1") in EspnLeagueMap.leaguesFor(sport = "Serie A Femminile", hints = listOf("Roma vs Lazio")))
        assertTrue(EspnLeagueMap.saysWomen(item("Bayern vs Wolfsburg", sport = "Frauen-Bundesliga")))
        assertFalse(EspnLeagueMap.saysWomen(item("Bayern vs Wolfsburg", sport = "Bundesliga")))
        // Never inferred from its teams (#132 P4): the router's every reader of women's words, the inference gate too.
        for (genre in listOf("Women's", "Frauen", "Femminile", "Liga F")) {
            assertFalse(genre, EspnLeagueMap.inferable(item("Devils v Canadiens", sport = null, genres = listOf(genre))))
        }
        assertTrue(EspnLeagueMap.inferable(item("Devils v Canadiens", sport = null)))
    }

    @Test
    fun `nations and cricket read the same markers`() {
        assertTrue(SportsLiveNations.isNation("Mexico Sub-17"))
        assertTrue(SportsLiveNations.isNation("Brazil Feminino"))
        assertTrue(SportsLiveNations.isNation("India Women"))
        assertTrue(SportsLiveCricket.isCricketGame(TeamPair("Bangladesh A", "India Women")))
        assertTrue(SportsLiveCricket.isCricketGame(TeamPair("Bangladesh A", "India (W)")))
    }
}
