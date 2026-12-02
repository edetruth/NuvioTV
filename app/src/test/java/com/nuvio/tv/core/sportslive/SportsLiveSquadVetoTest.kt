package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.SportsResults
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #720 (+ #707): a squad the card does not state itself (its catalog's, or a squad word its side carries where it is no
 * marker) only vetoes a match, never selects one. #671 and #668 F1 are confirmed fixed here too.
 */
class SportsLiveSquadVetoTest {

    private val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
    private val start = "2026-11-29T15:00:00Z"

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private fun game(home: String, away: String, league: EspnLeague, id: String, slug: String = league.league, leagueName: String? = null) =
        ScoreSnapshot(
            eventId = id, league = league, leagueSlug = slug, leagueName = leagueName, startMs = ms(start),
            state = ScoreState.PRE, clockText = null, isFinal = false, home = team(home), away = team(away)
        )

    private val eng1 = EspnLeague("soccer", "eng.1")
    private val engW1 = EspnLeague("soccer", "eng.w.1")

    // A weekend double-header: the men's game on its league, the women's on a mixed board (its slug says women's).
    private val men = game("Arsenal", "Chelsea", eng1, "men")
    private val womenOnMixedBoard = game("Arsenal Women", "Chelsea Women", EspnLeagueMap.SOCCER_ALL, "women", slug = "eng.w.1")
    private val doubleHeader = listOf(men, womenOnMixedBoard)

    private fun item(
        title: String,
        catalog: String = "Live",
        sport: String? = "Soccer",
        genres: List<String> = emptyList(),
        alternates: List<SportsLiveItem> = emptyList()
    ) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$catalog|$genres", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = false, isChannel = false, startMs = ms(start), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title), alternates = alternates
    )

    private fun match(item: SportsLiveItem, events: List<ScoreSnapshot>): String? =
        matcher.match(ScoreCard.from(item)!!, events, ms(start))?.eventId

    // --- #720: the catalog only vetoes -----------------------------------------------------------------------------

    @Test
    fun `a mens card in a catalog of mens and womens competitions takes the mens game`() {
        for (catalog in listOf("EPL & WSL", "Premier League / WSL", "Football, WSL", "EPL and WSL")) {
            val card = item("Arsenal vs Chelsea", catalog = catalog)
            assertEquals(catalog, "men", match(card, doubleHeader))
            assertNull(catalog, ScoreCard.from(card)!!.qualifier)
            assertNull(catalog, ScoreCard.from(card)!!.listingVeto)
        }
    }

    @Test
    fun `a plain card in a womens catalog never takes the mens game, nor a womens game by the catalog alone`() {
        val card = item("Arsenal vs Chelsea", catalog = "WSL")
        assertNull(ScoreCard.from(card)!!.qualifier)
        assertEquals("w", ScoreCard.from(card)!!.listingVeto)
        assertNull(match(card, doubleHeader))
        assertNull(match(card, listOf(men)))
    }

    @Test
    fun `a womens feed game still fits a plain card in a womens catalog, the feed says the squad`() {
        // A WNBA or WSL feed's teams carry no marker; the feed, not the catalog, says the game is women's (as before #683).
        val wsl = game("Arsenal", "Chelsea", engW1, "wsl")
        assertEquals("wsl", match(item("Arsenal vs Chelsea", catalog = "WSL"), listOf(men, wsl)))
        val wnba = game("Las Vegas Aces", "Seattle Storm", EspnLeagueMap.WNBA, "wnba")
        assertEquals("wnba", match(item("Las Vegas Aces vs Seattle Storm", catalog = "WNBA", sport = "Basketball"), listOf(wnba)))
    }

    @Test
    fun `a card whose own names or genres say womens takes the womens game in either catalog`() {
        for (catalog in listOf("EPL & WSL", "WSL", "Live")) {
            assertEquals(catalog, "women", match(item("Arsenal Women vs Chelsea Women", catalog = catalog), doubleHeader))
            assertEquals(catalog, "women", match(item("Arsenal vs Chelsea", catalog = catalog, genres = listOf("Soccer", "WSL")), doubleHeader))
        }
    }

    @Test
    fun `genres naming a mens and a womens competition select no squad`() {
        val card = item("Arsenal vs Chelsea", genres = listOf("Soccer", "EPL", "WSL"))
        assertNull(ScoreCard.from(card)!!.qualifier)
        assertEquals("men", match(card, doubleHeader))
    }

    @Test
    fun `a youth catalog vetoes the senior game`() {
        val senior = game("Mexico", "Argentina", EspnLeagueMap.SOCCER_ALL, "senior", slug = "fifa.friendly")
        val card = item("Mexico vs Argentina", catalog = "Mundial Sub-17")
        assertNull(ScoreCard.from(card)!!.qualifier)
        assertEquals("u17", ScoreCard.from(card)!!.listingVeto)
        assertNull(match(card, listOf(senior)))
        assertEquals("senior", match(item("Mexico vs Argentina", catalog = "Live"), listOf(senior)))
    }

    @Test
    fun `a merged copy in a womens catalog vetoes the whole card`() {
        val copy = item("Arsenal vs Chelsea", catalog = "WSL")
        assertNull(match(item("Arsenal vs Chelsea", catalog = "Live", alternates = listOf(copy)), listOf(men)))
    }

    @Test
    fun `a remembered match is dropped when the cards veto changes`() {
        val teams = SportsLiveTeams.parse("Arsenal vs Chelsea")!!
        val plain = ScoreCard("k", teams, ms(start), hasTimeOfDay = true)
        assertEquals("men", matcher.match(plain, listOf(men), ms(start))?.eventId)
        assertNull(matcher.match(plain.copy(listingVeto = "w"), listOf(men), ms(start)))
    }

    @Test
    fun `a mixed catalog routes but never decides the gender`() {
        val card = item("Arsenal vs Chelsea", catalog = "EPL & WSL")
        assertEquals(listOf(eng1), EspnLeagueMap.leaguesFor(card))
        assertEquals(engW1, EspnLeagueMap.womenFallbackFor(card))
        // Own texts still decide: a women's genre keeps the card off the men's-league fallback.
        assertNull(EspnLeagueMap.womenFallbackFor(item("Arsenal vs Chelsea", genres = listOf("Soccer", "Women's Football"))))
        // A merge between a men's copy and a women's-catalog copy is still vetoed (the catalog may veto).
        assertTrue(EspnLeagueMap.saysWomen(item("Arsenal vs Chelsea", catalog = "WSL", sport = null)))
    }

    @Test
    fun `Results replays and other matcher users inherit the veto`() {
        val date = LocalDate.of(2026, 11, 29)
        val vetoed = item("Arsenal vs Chelsea", catalog = "WSL")
        val mixed = item("Arsenal vs Chelsea", catalog = "EPL & WSL")
        val found = SportsResults.replayCandidatesByEvent(listOf(men), date, listOf(vetoed, mixed), ms(start))
        assertEquals(listOf(mixed), found["men"])
    }

    // --- #707: a squad word the side carries where it is no marker -------------------------------------------------

    private val coventry = game("Coventry City", "Ipswich Town", EspnLeague("soccer", "eng.2"), "cov").let {
        it.copy(home = it.home.copy(shortDisplayName = "Coventry"), away = it.away.copy(shortDisplayName = "Ipswich"))
    }

    @Test
    fun `a squad word before the team never lets a side take the senior team`() {
        assertEquals("cov", match(item("Coventry vs Ipswich"), listOf(coventry)))
        for (title in listOf("WSL Coventry vs Ipswich", "U-21 Championship Coventry vs Ipswich", "Women's Super League Coventry vs Ipswich")) {
            assertNull(title, match(item(title), listOf(coventry)))
        }
        assertFalse(ScoreMatcher.isStrongSide("WSL: Arsenal", team("Arsenal"), "eng.1"))
        assertTrue(ScoreMatcher.isStrongSide("Arsenal", team("Arsenal"), "eng.1"))
    }

    @Test
    fun `such a side still takes its own squads game`() {
        val nwsl = game("Portland Thorns", "Orlando Pride", EspnLeagueMap.NWSL, "nwsl")
        assertEquals("nwsl", match(item("NWSL Portland Thorns vs Orlando Pride"), listOf(nwsl)))
        assertEquals(true, ScoreMatcher.firstIsHome("NWSL Portland Thorns", "Orlando Pride", nwsl))
    }

    @Test
    fun `senior clubs whose names carry squad-like words keep their match`() {
        val boca = game("Boca Juniors", "River Plate", EspnLeague("soccer", "arg.1"), "boca")
        assertEquals("boca", match(item("Boca Juniors vs River Plate"), listOf(boca)))
        val willem = game("Willem II", "Excelsior", EspnLeague("soccer", "ned.2"), "willem")
        assertEquals("willem", match(item("Willem II vs Excelsior"), listOf(willem)))
    }

    // --- the readers, as a table -----------------------------------------------------------------------------------

    @Test
    fun `catalog squads`() {
        val table = mapOf(
            "WSL" to "w", "Women's Football" to "w", "NWSL / Liga F" to "w", "Frauen-Bundesliga" to "w", "Mundial Sub-17" to "u17",
            "EPL & WSL" to null, "NBA / WNBA" to null, "Football, WSL" to null, "Men's & Women's Football" to null,
            "Live" to null, "Premier League" to null,
            // Review F2: dashes and dots between competitions; a hyphen inside a name stays.
            "EPL - WSL" to null, "Premier League · WSL" to null, "NBA • WNBA" to null, "MLS – NWSL" to null
        )
        for ((catalog, squad) in table) assertEquals(catalog, squad, SportsLiveSquad.ofCatalog(item("A vs B", catalog = catalog)))
    }

    @Test
    fun `unread squad words`() {
        val table = mapOf(
            "WSL Coventry" to "w", "U-21 Championship Coventry" to "u21", "Women's Super League Coventry" to "w",
            "Primavera Roma" to "youth", "Reserves Bayern" to "res",
            "Arsenal Women" to null, "Coventry" to null, "Boca Juniors" to null, "Willem II" to null, "W Connection" to null,
            "Real Madrid Castilla" to null, "Jong Ajax" to null, "Brisbane Heat W" to null
        )
        for ((name, squad) in table) assertEquals(name, squad, SportsLiveSquad.unread(name))
        assertTrue(SportsLiveSquad.covers("u21 w", "w"))
        assertTrue(SportsLiveSquad.covers(null, null))
        assertFalse(SportsLiveSquad.covers(null, "w"))
        assertFalse(SportsLiveSquad.covers("u17", "u17 w"))
    }

    @Test
    fun `own texts select, the catalog never does`() {
        val competition = { text: String -> EspnLeagueMap.competitionOf(text) != null }
        assertEquals("w", SportsLiveSquad.ofItem(item("A vs B", genres = listOf("Soccer", "WSL")), competition))
        assertEquals("w", SportsLiveSquad.ofItem(item("A vs B", sport = "Frauen-Bundesliga"), competition))
        assertNull(SportsLiveSquad.ofItem(item("A vs B", genres = listOf("Soccer", "EPL", "WSL")), competition))
        assertNull(SportsLiveSquad.ofItem(item("A vs B", catalog = "WSL"), competition))
        // With no genres an item's sport is its catalog's name, which is no own text.
        assertNull(SportsLiveSquad.ofItem(item("A vs B", catalog = "WSL", sport = "WSL"), competition))
    }

    // --- review 2026-12-02 (B1-B7, F2, F3): one squad rule for the matcher, the router and the merger -------------------

    @Test
    fun `B1 a bare squad genre beside a competition qualifies it, sibling leagues name none`() {
        val own = { texts: List<String> -> SportsLiveSquad.ofTexts(texts, EspnLeagueMap::namesCompetition) }
        val table = mapOf(
            listOf("World Cup", "U-17") to "u17", listOf("UEFA Champions League", "Youth") to "u19",
            listOf("Bundesliga", "Women") to "w", listOf("Serie A", "Femminile") to "w",
            listOf("College Basketball", "Women's") to "w", listOf("Premier League", "Women's Football") to "w",
            listOf("Soccer", "Frauen-Bundesliga") to "w",
            // Sibling leagues given to every card of a catalog: either game.
            listOf("EPL", "WSL") to null, listOf("College Basketball", "Women's College Basketball") to null,
            listOf("UEFA Champions League", "UEFA Youth League") to null, listOf("Bundesliga", "Frauen-Bundesliga") to null
        )
        for ((texts, squad) in table) assertEquals(texts.toString(), squad, own(texts))
        val senior = game("Mexico", "Argentina", EspnLeagueMap.SOCCER_ALL, "senior", slug = "fifa.world")
        val youth = item("Mexico vs Argentina", sport = "World Cup", genres = listOf("World Cup", "U-17"))
        assertEquals("u17", ScoreCard.from(youth)!!.qualifier)
        assertNull(match(youth, listOf(senior)))
        // Results replays (their own matcher, no routing): a women's replay never takes the men's result.
        val bayern = game("Bayern Munich", "VfL Wolfsburg", EspnLeague("soccer", "ger.1"), "men-ger")
        val womenReplay = item("Bayern Munich vs VfL Wolfsburg", genres = listOf("Bundesliga", "Women"))
        assertTrue(SportsResults.replayCandidatesByEvent(listOf(bayern), LocalDate.of(2026, 11, 29), listOf(womenReplay), ms(start))["men-ger"].isNullOrEmpty())
    }

    @Test
    fun `B2 one genre or sport joining a mens and a womens competition selects no squad`() {
        for (card in listOf(
            item("Arsenal vs Chelsea", genres = listOf("EPL & WSL")),
            item("Arsenal vs Chelsea", sport = "EPL & WSL", genres = listOf("Soccer")),
            item("Arsenal vs Chelsea", genres = listOf("Soccer", "EPL - WSL"))
        )) {
            assertNull(card.meta.genres.toString(), ScoreCard.from(card)!!.qualifier)
            assertEquals(card.meta.genres.toString(), "men", match(card, doubleHeader))
        }
        assertNull(ScoreCard.from(item("Lakers vs Celtics", sport = "Basketball", genres = listOf("NBA / WNBA")))!!.qualifier)
    }

    @Test
    fun `B3 a squad heading or tail the sides drop still vetoes the other squads game`() {
        val youthLeague = game("Barcelona", "Benfica", EspnLeague("soccer", "uefa.champions"), "ucl")
        val seniorFriendly = game("Mexico", "Argentina", EspnLeagueMap.SOCCER_ALL, "senior", slug = "fifa.friendly")
        assertNull(match(item("WSL - Arsenal vs Chelsea"), listOf(men)))
        assertNull(match(item("Arsenal vs Chelsea - Women's FA Cup"), listOf(men)))
        assertNull(match(item("UEFA Youth League - Barcelona vs Benfica"), listOf(youthLeague)))
        assertNull(match(item("Mundial Sub-17 - Mexico vs Argentina"), listOf(seniorFriendly)))
        // The heading still fits its own squad's feed, and a squadless heading changes nothing.
        assertEquals("wsl", match(item("WSL - Arsenal vs Chelsea"), listOf(men, game("Arsenal", "Chelsea", engW1, "wsl"))))
        assertEquals("men", match(item("Premier League - Arsenal vs Chelsea"), listOf(men)))
        assertEquals("men", match(item("Arsenal vs Chelsea - Matchday 13"), listOf(men)))
        // Results replays and the merger read the same title.
        val date = LocalDate.of(2026, 11, 29)
        assertTrue(SportsResults.replayCandidatesByEvent(listOf(men), date, listOf(item("WSL - Arsenal vs Chelsea")), ms(start))["men"].isNullOrEmpty())
        assertNotNull(SportsLiveItemBucketer.splitReason(item("WSL - Arsenal vs Chelsea"), item("Arsenal vs Chelsea"), ms(start)))
        assertNotNull(SportsLiveItemBucketer.splitReason(item("UEFA Youth League - Barcelona vs Benfica"), item("Barcelona vs Benfica"), ms(start)))
        assertNull(SportsLiveItemBucketer.splitReason(item("Premier League - Arsenal vs Chelsea"), item("Arsenal vs Chelsea"), ms(start)))
        // A women's catalog copy says the squad the other copy's heading names: one game.
        assertNull(SportsLiveItemBucketer.splitReason(item("WSL - Arsenal vs Chelsea"), item("Arsenal vs Chelsea", catalog = "WSL"), ms(start)))
    }

    @Test
    fun `B4 a mixed catalog or genre list never makes a mens copy womens in the merger`() {
        val mensMixed = item("Arsenal vs Chelsea", catalog = "EPL & WSL")
        val mensGenres = item("Arsenal vs Chelsea", genres = listOf("Soccer", "EPL", "WSL"))
        val women = item("Arsenal Women vs Chelsea Women")
        assertFalse(EspnLeagueMap.saysWomen(mensMixed))
        assertFalse(EspnLeagueMap.saysWomen(mensGenres))
        assertFalse(EspnLeagueMap.otherGender(mensMixed, item("Arsenal vs Chelsea", catalog = "Premier League")))
        assertNotNull(SportsLiveItemBucketer.splitReason(mensMixed, women, ms(start)))
        assertNotNull(SportsLiveItemBucketer.splitReason(mensGenres, women, ms(start)))
        // The men's copies are one game.
        assertNull(SportsLiveItemBucketer.splitReason(mensMixed, item("Arsenal vs Chelsea", catalog = "Premier League"), ms(start)))
        assertNull(SportsLiveItemBucketer.splitReason(mensGenres, item("Arsenal vs Chelsea", catalog = "Premier League"), ms(start)))
        // A pure women's catalog still says women's (the merge veto the catalog may give).
        assertTrue(EspnLeagueMap.saysWomen(item("Arsenal vs Chelsea", catalog = "WSL")))
        // F1: the sibling genres route to the men's league with its women's fallback, not to nothing.
        assertEquals(listOf(eng1), EspnLeagueMap.leaguesFor(mensGenres))
        assertEquals(engW1, EspnLeagueMap.womenFallbackFor(mensGenres))
    }

    @Test
    fun `B5 a squad word before the team never merges with the senior side`() {
        val pairs = mapOf("WSL Coventry" to "Coventry", "U-21 Championship Coventry" to "Coventry", "NWSL Portland Thorns" to "Portland Thorns")
        for ((marked, senior) in pairs) {
            assertEquals(marked, SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch(marked, senior))
            assertEquals(marked, SportsLiveTeams.MergeMatch.NONE, SportsLiveTeams.mergeMatch(senior, marked))
        }
        assertEquals(SportsLiveTeams.MergeMatch.FULL, SportsLiveTeams.mergeMatch("Boca Juniors", "Boca Juniors"))
        assertFalse(SportsLiveTeams.mergeMatch("Coventry", "Coventry City") == SportsLiveTeams.MergeMatch.NONE)
        assertNotNull(SportsLiveItemBucketer.splitReason(item("WSL Coventry vs Ipswich"), item("Coventry vs Ipswich"), ms(start)))
        assertNotNull(SportsLiveItemBucketer.splitReason(item("U-21 Championship Coventry vs Ipswich"), item("Coventry vs Ipswich"), ms(start)))
        assertNull(SportsLiveItemBucketer.splitReason(item("Coventry vs Ipswich"), item("Coventry vs Ipswich", catalog = "Championship"), ms(start)))
    }

    @Test
    fun `B6 a pure womens catalog still routes to the womens feeds`() {
        val ncaaw = item("UConn vs South Carolina", catalog = "Women's Basketball", sport = null)
        assertEquals(listOf(EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, EspnLeagueMap.WNBA), EspnLeagueMap.leaguesFor(ncaaw))
        assertNull(EspnLeagueMap.collegeFallbackFor(ncaaw))
        assertEquals(listOf(EspnLeague("rugby", "289237")), EspnLeagueMap.leaguesFor(item("England vs France", catalog = "Women's Rugby World Cup", sport = null)))
        assertEquals(emptyList<EspnLeague>(), EspnLeagueMap.leaguesFor(item("England vs France", catalog = "Women's Six Nations", sport = null)))
        // A men's catalog keeps its men's card off the women's feeds, a mixed one decides nothing.
        assertEquals(listOf(EspnLeagueMap.NBA), EspnLeagueMap.leaguesFor(item("Lakers vs Celtics", catalog = "Men's Basketball", sport = null)))
    }

    @Test
    fun `B7 a womens catalog or heading still lets the start finders read a womens feed`() {
        val tomorrow = start.let { Instant.parse(it).plusSeconds(24 * 3600).toEpochMilli() }
        val wnba = game("Las Vegas Aces", "Seattle Storm", EspnLeagueMap.WNBA, "wnba").copy(startMs = tomorrow)
        val nwsl = game("Portland Thorns", "Orlando Pride", EspnLeagueMap.NWSL, "nwsl").copy(startMs = tomorrow)
        fun later(card: SportsLiveItem, event: ScoreSnapshot) = matcher.laterMeeting(ScoreCard.from(card)!!, listOf(event), ms(start))?.eventId
        assertEquals("wnba", later(item("Las Vegas Aces vs Seattle Storm", catalog = "WNBA", sport = "Basketball"), wnba))
        assertEquals("nwsl", later(item("NWSL: Portland Thorns vs Orlando Pride"), nwsl))
        // The namesake guard stays for a card that names no women's squad.
        assertNull(later(item("Las Vegas Aces vs Seattle Storm", sport = "Basketball"), wnba))
        assertNull(later(item("Las Vegas Aces vs Seattle Storm", catalog = "NBA / WNBA", sport = "Basketball"), wnba))
    }

    @Test
    fun `F3 one-digit tokens are no age, and an age covers a youth word`() {
        assertNull(SportsLiveSquad.unread("U2 United"))
        assertNull(SportsLiveSquad.ofTitle("U2 United vs U8 Rovers"))
        assertEquals("u19", SportsLiveSquad.split("Roma U19").qualifier)
        assertTrue(SportsLiveSquad.covers(SportsLiveSquad.split("Primavera Roma U19").qualifier, SportsLiveSquad.unread("Primavera Roma U19")))
        val primavera = game("Roma U19", "Lazio U19", EspnLeagueMap.SOCCER_ALL, "prim", slug = "ita.youth")
        assertEquals("prim", match(item("Primavera Roma U19 vs Lazio U19"), listOf(primavera)))
    }

    // --- #671 and #668 F1, already fixed by #683 item 2 -------------------------------------------------------------

    @Test
    fun `671 womens league names with no country word are read`() {
        for (name in listOf("Frauen-Bundesliga", "Serie A Femminile", "NWSL", "Vrouwen Eredivisie", "Liga F")) {
            assertEquals(name, "w", ScoreMatcher.leagueQualifier("all", name))
            val event = game("Bayern Munich", "VfL Wolfsburg", EspnLeagueMap.SOCCER_ALL, "e", slug = "all", leagueName = name)
            assertNull(name, match(item("Bayern Munich vs VfL Wolfsburg"), listOf(event)))
        }
    }

    @Test
    fun `668 F1 youth names are read on sides and competitions`() {
        assertEquals("u17", SportsLiveSquad.split("Brazil Sub-17").qualifier)
        assertEquals("u19", SportsLiveSquad.split("Barcelona Youth").qualifier)
        assertEquals("u17", ScoreMatcher.leagueQualifier("all", "Mundial Sub-17"))
        assertEquals("u19", ScoreMatcher.leagueQualifier("all", "UEFA Youth League"))
        val senior = game("Brazil", "Argentina", EspnLeagueMap.SOCCER_ALL, "s", slug = "fifa.friendly")
        assertNull(match(item("Brazil Sub-17 vs Argentina Sub-17"), listOf(senior)))
        assertNull(match(item("Barcelona Youth vs Benfica Youth"), listOf(game("Barcelona", "Benfica", EspnLeague("soccer", "uefa.champions"), "b"))))
    }

    // --- #748: a squad word on one side is that side's marker only -------------------------------------------------

    @Test
    fun `748 a squad word on one side never vetoes the other side`() {
        // Feed-lab final replay 2026-12-02: a routed card titled exactly as ESPN's EFL Trophy game lost it to the title veto.
        val trophy = game("Fleetwood Town", "Leeds United U21", EspnLeagueMap.SOCCER_ALL, "trophy", slug = "eng.trophy")
        val senior = game("Fleetwood Town", "Leeds United", EspnLeague("soccer", "eng.3"), "senior")
        assertNull(SportsLiveSquad.ofTitle("Fleetwood Town vs Leeds United U21"))
        assertNull(ScoreCard.from(item("Fleetwood Town vs Leeds United U21"))!!.listingVeto)
        assertEquals("trophy", match(item("Fleetwood Town vs Leeds United U21"), listOf(trophy)))
        assertEquals("trophy", match(item("⏱️ Fleetwood Town vs Leeds United U21"), listOf(trophy, senior)))
        assertEquals("trophy", match(item("Leeds United U21 vs Fleetwood Town"), listOf(trophy, senior)))
        // The marked side still never stands for the senior team, nor a plain side for the U21s.
        assertNull(match(item("Fleetwood Town vs Leeds U21"), listOf(senior)))
        assertNull(match(item("Fleetwood Town vs Leeds United U21"), listOf(senior)))
        assertNull(match(item("Leeds U21 vs Fleetwood Town"), listOf(senior)))
        assertNull(match(item("Fleetwood Town vs Leeds United"), listOf(trophy)))
        // Merging: the U21 copy and the senior copy stay two games, two U21 copies are one.
        assertNotNull(SportsLiveItemBucketer.splitReason(item("Fleetwood Town vs Leeds United U21"), item("Fleetwood Town vs Leeds United"), ms(start)))
        assertNull(SportsLiveItemBucketer.splitReason(item("Fleetwood Town vs Leeds United U21"), item("Fleetwood Town vs Leeds United U21", catalog = "EFL"), ms(start)))
        // A heading or tail no side keeps still vetoes both sides (B3), also beside a side's own marker.
        assertEquals("u21", SportsLiveSquad.ofTitle("U21 Premier League - Arsenal vs Chelsea"))
        assertEquals("w", SportsLiveSquad.ofTitle("Arsenal vs Chelsea U21 - Women's FA Cup"))
    }
}
