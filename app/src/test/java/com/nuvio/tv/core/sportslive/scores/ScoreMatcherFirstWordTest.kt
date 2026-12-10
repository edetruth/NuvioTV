package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * #1227: a soccer card side that is the leading word of ESPN's two-word club name ("KAIRAT" for "Kairat Almaty"), the mirror of
 * the city-tail rule: WEAK only, so the other side must match STRONG, and never when another team on the pick's board that day
 * leads with the same word. Cases C1..C9 are the issue's spec-first list.
 */
class ScoreMatcherFirstWordTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val start = "2026-12-11T17:45:00Z"
    private val conference = EspnLeague("soccer", "uefa.europa.conf")
    private val bundesliga = EspnLeague("soccer", "ger.1")

    private fun team(id: String, display: String, short: String? = display, name: String? = display, abbr: String? = null, location: String? = display) =
        ScoreTeam(
            id = id, abbreviation = abbr, displayName = display, shortDisplayName = short, name = name, location = location,
            logo = null, score = null, linescores = emptyList()
        )

    private fun event(id: String, home: ScoreTeam, away: ScoreTeam, league: EspnLeague = conference, at: String = start) =
        ScoreSnapshot(
            eventId = id, league = league, startMs = ms(at), state = ScoreState.PRE, clockText = null, isFinal = false,
            home = home, away = away
        )

    private fun card(title: String, qualifier: String? = null, sports: Set<String>? = null) =
        ScoreCard("$title@$start", SportsLiveTeams.parse(title)!!, ms(start), hasTimeOfDay = true, qualifier = qualifier, sports = sports)

    private fun match(matcher: ScoreMatcher, card: ScoreCard, events: List<ScoreSnapshot>) = matcher.match(card, events, ms(start))?.eventId

    private fun match(title: String, events: List<ScoreSnapshot>) = match(ScoreMatcher(zone = { ZoneOffset.UTC }), card(title), events)

    private val kairat = team("1", "Kairat Almaty", abbr = "KAI")
    private val craiova = team("2", "Universitatea Craiova", short = "Craiova", name = "Universitatea Craiova", abbr = "UCV", location = "Craiova")
    private val kairatGame = event("k1", kairat, craiova)

    @Test
    fun `C1 a card side that is the first word of ESPN's two-word club name matches beside a STRONG side`() {
        assertEquals("k1", match("KAIRAT vs FC UNIVERSITATEA CRAIOVA", listOf(kairatGame)))
        assertEquals(true, ScoreMatcher.firstIsHome("KAIRAT", "FC UNIVERSITATEA CRAIOVA", kairatGame))
        assertEquals(false, ScoreMatcher.firstIsHome("FC UNIVERSITATEA CRAIOVA", "KAIRAT", kairatGame))
    }

    @Test
    fun `C2 the first-word rule is WEAK so a WEAK other side gives none`() {
        // "Craiova" is only ESPN's location here (a WEAK city key): 2 + 2 is under the least total.
        val craiovaCity = team("2", "Universitatea Craiova", short = "U Craiova", name = "Universitatea Craiova", location = "Craiova")
        assertNull(match("Kairat vs Craiova", listOf(event("k2", kairat, craiovaCity))))
    }

    private val liverpool = team("10", "Liverpool", abbr = "LIV", location = "Liverpool")
    private val barcelona = team("11", "Barcelona", abbr = "BAR", location = "Barcelona")

    @Test
    fun `C3 Manchester never matches Manchester United or Manchester City by its first word`() {
        // ESPN's location "Manchester" alone is a WEAK city key that already pairs with a STRONG side (not this rule), so
        // these teams carry another location: only the first word could join them, and it must not.
        val unitedNoCity = team("20", "Manchester United", short = "Man United", location = "Old Trafford")
        val cityNoCity = team("21", "Manchester City", short = "Man City", location = "Etihad")
        assertNull(match("Manchester vs Liverpool", listOf(event("m1", unitedNoCity, liverpool, bundesliga))))
        assertNull(match("Manchester vs Liverpool", listOf(event("m2", cityNoCity, liverpool, bundesliga))))
    }

    @Test
    fun `C4 Real never matches Real Madrid or Real Sociedad by its first word`() {
        val madrid = team("30", "Real Madrid", short = "Real Madrid", location = "Madrid")
        val sociedad = team("31", "Real Sociedad", short = "Real Sociedad", location = "San Sebastian")
        assertNull(match("Real vs Barcelona", listOf(event("r1", madrid, barcelona, bundesliga))))
        assertNull(match("Real vs Barcelona", listOf(event("r2", sociedad, barcelona, bundesliga))))
    }

    private val bayern = team("40", "Bayern Munich", short = "Bayern", abbr = "BAY", location = "Munich")
    private val mainz = team("41", "Mainz", abbr = "M05", location = "Mainz")
    private val dortmund = team("42", "Borussia Dortmund", short = "Dortmund", name = "Borussia Dortmund", location = "Dortmund")
    private val gladbach = team("43", "Borussia Monchengladbach", short = "Gladbach", name = "Borussia Monchengladbach", location = "Monchengladbach")

    @Test
    fun `C5 a first word another team on the board that day shares gives none, derived on every read`() {
        val dortmundGame = event("b1", dortmund, bayern, bundesliga)
        val gladbachGame = event("b2", gladbach, mainz, bundesliga, at = "2026-12-11T14:30:00Z")
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val borussia = card("Borussia vs Bayern Munich")
        // Two Borussias on the board that day: no match.
        assertNull(match(matcher, borussia, listOf(dortmundGame, gladbachGame)))
        // After: the board without the second Borussia matches.
        assertEquals("b1", match(matcher, borussia, listOf(dortmundGame)))
        // After: the board gains the second Borussia again; the cached match is dropped, not served.
        assertNull(match(matcher, borussia, listOf(dortmundGame, gladbachGame)))
        // After: the second Borussia plays on another day: the match stands.
        val gladbachTomorrow = event("b3", gladbach, mainz, bundesliga, at = "2026-12-12T14:30:00Z")
        assertEquals("b1", match(matcher, borussia, listOf(dortmundGame, gladbachTomorrow)))
    }

    @Test
    fun `C6 youth women's and reserve markers still block the first-word rule`() {
        assertNull(match("Kairat U19 vs Universitatea Craiova", listOf(kairatGame)))
        assertNull(match("Kairat (W) vs Universitatea Craiova", listOf(kairatGame)))
        assertNull(match("Kairat II vs Universitatea Craiova", listOf(kairatGame)))
        // A women's card (its listing's squad) never takes the men's game.
        assertNull(match(ScoreMatcher(zone = { ZoneOffset.UTC }), card("Kairat vs Universitatea Craiova", qualifier = "w"), listOf(kairatGame)))
    }

    @Test
    fun `C7 the first-word rule is soccer only`() {
        val hockey = EspnLeague("hockey", "nhl")
        assertNull(match("Kairat vs Universitatea Craiova", listOf(event("h1", kairat, craiova, hockey))))
    }

    @Test
    fun `C8 the stated-sport veto still refuses the soccer game`() {
        val basketball = card("Kairat vs Universitatea Craiova", sports = setOf("basketball"))
        assertNull(match(ScoreMatcher(zone = { ZoneOffset.UTC }), basketball, listOf(kairatGame)))
        // The control: a card stating soccer takes it.
        val soccer = card("Kairat vs Universitatea Craiova", sports = setOf("soccer"))
        assertEquals("k1", match(ScoreMatcher(zone = { ZoneOffset.UTC }), soccer, listOf(kairatGame)))
    }

    @Test
    fun `C9 an unknown-league soccer all game still wants both sides STRONG`() {
        assertNull(match("Kairat vs Universitatea Craiova", listOf(event("a1", kairat, craiova, EspnLeagueMap.SOCCER_ALL))))
    }
    private val austrian = EspnLeague("soccer", "aut.1")
    private val austriaWien = team("50", "FK Austria Wien", short = "Austria Wien", name = "FK Austria Wien", location = "Vienna")
    private val sturm = team("51", "Sturm Graz", abbr = "STU", location = "Graz")
    private val rapid = team("52", "Rapid Wien", abbr = "RAP", location = "Vienna")
    private val wienGame = event("v1", austriaWien, sturm, austrian)

    // #1227 review B1: a second club sharing the first word behind a prefix ("SK", "1. FC", "Club") on the board that day.
    private fun assertSecondClubRefuses(second: ScoreTeam) {
        val other = event("v2", second, rapid, austrian, at = "2026-12-11T15:00:00Z")
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val austria = card("Austria vs Sturm Graz")
        assertNull(match(matcher, austria, listOf(wienGame, other)))
        // After: the board without the second club matches.
        assertEquals("v1", match(matcher, austria, listOf(wienGame)))
        // After: the board gains it again; the cached match is dropped.
        assertNull(match(matcher, austria, listOf(wienGame, other)))
    }

    @Test
    fun `C10 a second club with an SK prefix sharing the first word on the board that day gives none`() {
        assertSecondClubRefuses(team("53", "SK Austria Klagenfurt", short = "SK Austria Klagenfurt", name = "SK Austria Klagenfurt", location = "Klagenfurt"))
    }

    @Test
    fun `C11 a second club with a 1 FC prefix sharing the first word on the board that day gives none`() {
        assertSecondClubRefuses(team("54", "1. FC Austria Lustenau", short = "1. FC Austria Lustenau", name = "1. FC Austria Lustenau", location = "Lustenau"))
    }

    @Test
    fun `C12 a second club with a Club prefix sharing the first word on the board that day gives none`() {
        assertSecondClubRefuses(team("55", "Club Austria Salzburg", short = "Club Austria Salzburg", name = "Club Austria Salzburg", location = "Salzburg"))
    }

    // #1227 review B1': any prefix before the shared word (not a list), each beside an unprefixed same-word club.
    @Test
    fun `C13 a second club behind any prefix sharing the first word on the board that day gives none`() {
        val plainWien = team("60", "Austria Wien", short = "Austria Wien", name = "Austria Wien", location = "Vienna")
        val pick = event("p1", plainWien, sturm, austrian)
        val prefixes = listOf("TSV", "FSV", "NK", "GNK", "HNK", "CA", "UD", "SD", "RCD", "US", "RB", "Al", "F91")
        val leaks = prefixes.filter { prefix ->
            val name = "$prefix Austria Klagenfurt"
            val other = event("p2", team("61", name, short = name, name = name, location = "Klagenfurt"), rapid, austrian, at = "2026-12-11T15:00:00Z")
            val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
            val austria = card("Austria vs Sturm Graz")
            val before = match(matcher, austria, listOf(pick, other))
            // After: the board without the second club matches.
            assertEquals("p1", match(matcher, austria, listOf(pick)))
            // After: the board gains it again; the cached match is dropped.
            before != null || match(matcher, austria, listOf(pick, other)) != null
        }
        assertEquals(emptyList<String>(), leaks)
    }

    @Test
    fun `C14 Kairat still matches beside an unrelated prefixed club on the board that day`() {
        val maribor = team("70", "NK Maribor", short = "NK Maribor", name = "NK Maribor", location = "Maribor")
        val other = event("k9", maribor, team("71", "Celje", location = "Celje"), conference, at = "2026-12-11T15:00:00Z")
        assertEquals("k1", match("KAIRAT vs FC UNIVERSITATEA CRAIOVA", listOf(kairatGame, other)))
    }
}
