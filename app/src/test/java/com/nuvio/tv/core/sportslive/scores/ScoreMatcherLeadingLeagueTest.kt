package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * #682 (narrow): a competition of ESPN's league index written before a team ("Bundesliga Hertha Berlin", "VALIOLIIGA
 * COVENTRY") is one more key of that one side. Nothing else is cut, women's and youth headings are refused, and every
 * reader (the match, the double-header guard, the league veto) sees the same key. The review's five blocks (B1-B5 on
 * the earlier broad rule) each have a case here that must stay safe.
 */
class ScoreMatcherLeadingLeagueTest {

    private val start = "2026-11-28T15:00:00Z"

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(id: String, display: String, short: String? = null, location: String? = null) = ScoreTeam(
        id = id, abbreviation = null, displayName = display, shortDisplayName = short, name = null, location = location,
        logo = null, score = null, linescores = emptyList()
    )

    /** A game as soccer/all lists one with no league link (#66): both sides must match STRONG. */
    private fun unknown(id: String, home: ScoreTeam, away: ScoreTeam, at: String = start) = ScoreSnapshot(
        eventId = id, league = EspnLeagueMap.SOCCER_ALL, leagueSlug = "all", leagueName = null, startMs = ms(at),
        state = ScoreState.PRE, clockText = null, isFinal = false, home = home, away = away
    )

    private fun known(id: String, slug: String, home: ScoreTeam, away: ScoreTeam, at: String = start) = ScoreSnapshot(
        eventId = id, league = EspnLeague("soccer", slug), startMs = ms(at), state = ScoreState.PRE, clockText = null,
        isFinal = false, home = home, away = away
    )

    private fun card(title: String, at: String = start) =
        ScoreCard("$title@$at", SportsLiveTeams.parse(title)!!, ms(at), hasTimeOfDay = true)

    private fun match(title: String, events: List<ScoreSnapshot>, at: String = start) =
        ScoreMatcher(zone = { ZoneOffset.UTC }).match(card(title, at), events, ms(at))?.eventId

    private val hertha = team("129", "Hertha Berlin", short = "Hertha")
    private val union = team("598", "1. FC Union Berlin", short = "Union Berlin")
    private val coventry = team("388", "Coventry City", short = "Coventry")
    private val ipswich = team("373", "Ipswich Town", short = "Ipswich")
    private val brondby = team("2", "Brøndby IF", short = "Brondby")
    private val copenhagen = team("3", "FC Copenhagen", short = "FC Copenhagen")
    private val lazio = team("110", "Lazio", short = "Lazio")
    private val lecce = team("113", "Lecce", short = "Lecce")
    private val astonVilla = team("362", "Aston Villa", short = "Aston Villa")
    private val chelsea = team("363", "Chelsea", short = "Chelsea")
    private val manCity = team("382", "Manchester City", short = "Man City")
    private val arsenal = team("359", "Arsenal", short = "Arsenal")
    private val realMadrid = team("86", "Real Madrid", short = "Real Madrid")
    private val barcelona = team("83", "Barcelona", short = "Barcelona")

    @Test
    fun `a league of the index written first leaves the team as one more key`() {
        assertEquals("Hertha Berlin", ScoreMatcher.withoutLeague("Bundesliga Hertha Berlin"))
        assertEquals("COVENTRY", ScoreMatcher.withoutLeague("VALIOLIIGA COVENTRY"))
        assertEquals("LAZIO", ScoreMatcher.withoutLeague("SERIE A| LAZIO"))
        assertEquals("BRAUNSCHWEIG", ScoreMatcher.withoutLeague("2. BUNDESLIGA BRAUNSCHWEIG"))
        assertEquals("LYNGBY BOLDKLUB", ScoreMatcher.withoutLeague("3F SUPERLIGA LYNGBY BOLDKLUB"))
        assertEquals("SILKEBORG", ScoreMatcher.withoutLeague("TANSKAN SUPERLIIGA SILKEBORG"))
        assertEquals("Galatasaray", ScoreMatcher.withoutLeague("Süper Lig Galatasaray"))
        assertEquals("Coventry", ScoreMatcher.withoutLeague("English Premier League Coventry"))
        // The longest name wins: "2. Bundesliga" is the second division, not the Bundesliga.
        assertEquals(EspnLeague("soccer", "ger.2"), EspnLeagueIndex.leadingName("2. BUNDESLIGA BRAUNSCHWEIG")?.first)
        // A league name alone, or one that is not first, leaves nothing.
        assertNull(EspnLeagueIndex.leadingName("Bundesliga"))
        assertNull(EspnLeagueIndex.leadingName("KÄSIPALLON BUNDESLIIGA MAGDEBURG"))
        assertNull(ScoreMatcher.withoutLeague("Hertha Berlin"))
    }

    @Test
    fun `a feed's own name for a league never routes a card`() {
        // Headings only add a key: a Finnish "Bundesliiga" also heads 2. Bundesliga games, so it names no feed.
        assertNull(EspnLeagueIndex.find("VALIOLIIGA COVENTRY vs IPSWICH"))
        assertNull(EspnLeagueIndex.find("BUNDESLIIGA PADERBORN vs SCHALKE"))
        assertNull(EspnLeagueIndex.find("TANSKAN SUPERLIIGA SILKEBORG vs AGF"))
        assertEquals(EspnLeague("soccer", "ger.1"), EspnLeagueIndex.find("Bundesliga"))
    }

    @Test
    fun `a headed side matches STRONG where both sides must`() {
        val berlin = unknown("u1", hertha, union)
        assertEquals("u1", match("Bundesliga Hertha Berlin vs Union Berlin", listOf(berlin)))
        assertEquals("u1", match("BUNDESLIGA HERTHA BERLIN vs UNION BERLIN", listOf(berlin)))
        assertEquals("u1", match("bundesliga hertha berlin vs union berlin", listOf(berlin)))
        // The heading on the away side (sides swapped) works the same.
        assertEquals("u1", match("Union Berlin vs Bundesliga Hertha Berlin", listOf(berlin)))
        val cov = unknown("u2", coventry, ipswich)
        // Report #45.
        assertEquals("u2", match("VALIOLIIGA COVENTRY vs IPSWICH", listOf(cov)))
        assertEquals("u2", match("English Premier League Coventry vs Ipswich", listOf(cov)))
        assertEquals("u3", match("Superligaen Brondby vs FC Copenhagen", listOf(unknown("u3", brondby, copenhagen))))
        assertEquals("u4", match("SERIE A| LAZIO vs SERIE A| LECCE", listOf(unknown("u4", lazio, lecce))))
        // The time window is today's: a meeting two days later is not this card's.
        assertNull(match("VALIOLIIGA COVENTRY vs IPSWICH", listOf(unknown("u5", coventry, ipswich, "2026-11-30T15:00:00Z"))))
    }

    @Test
    fun `women's and youth headings never give a senior key`() {
        assertNull(ScoreMatcher.withoutLeague("Womens Super League Coventry"))
        assertNull(match("Womens Super League Coventry vs Ipswich", listOf(unknown("u1", coventry, ipswich))))
        assertNull(ScoreMatcher.withoutLeague("UEFA Youth League Real Madrid"))
        assertNull(ScoreMatcher.withoutLeague("Euro Under 21 England"))
        assertNull(ScoreMatcher.withoutLeague("Serie A Primavera Roma"))
        assertNull(ScoreMatcher.withoutLeague("Serie A Femminile Roma"))
        assertNull(ScoreMatcher.withoutLeague("Bundesliga Bayern Munich II"))
        // B4: a youth heading before ": " and tags after the names never reach the senior game.
        val senior = unknown("u2", realMadrid, barcelona)
        assertNull(match("UEFA Youth League: Real Madrid NORDICS vs Barcelona MED LFCTV", listOf(senior)))
        assertNull(match("UEFA Youth League Real Madrid vs Barcelona", listOf(senior)))
        // "Premier League 2" (the under-21 league) is too general for the index: nothing is cut.
        assertNull(ScoreMatcher.withoutLeague("Premier League 2 Aston Villa"))
        assertNull(match("Premier League 2 Aston Villa vs Chelsea", listOf(unknown("u3", astonVilla, chelsea))))
    }

    @Test
    fun `a heading leaving only filler or a short word gives no key`() {
        assertNull(ScoreMatcher.withoutLeague("Bundesliga City"))
        assertNull(ScoreMatcher.withoutLeague("Serie A Inter"))
        assertNull(ScoreMatcher.withoutLeague("Bundesliga KO"))
        assertNull(ScoreMatcher.withoutLeague("Serie A Real Club"))
    }

    @Test
    fun `fix-check B2 - a number with punctuation after the league gives no key`() {
        for (side in listOf("English Premier League 2| Aston Villa", "English Premier League (2) Aston Villa",
            "English Premier League 2- Aston Villa", "English Premier League 2. Aston Villa", "English Premier League [2] Aston Villa")) {
            assertNull(side, ScoreMatcher.withoutLeague(side))
            assertNull(side, match("$side vs Chelsea", listOf(unknown("u1", astonVilla, chelsea))))
        }
    }

    @Test
    fun `review B2 - a number after the league gives no key, a numbered club keeps its heading`() {
        // "English Premier League 2" is the under-21 league: no senior key, no senior game where both sides must be STRONG.
        assertNull(ScoreMatcher.withoutLeague("English Premier League 2 Aston Villa"))
        assertNull(ScoreMatcher.withoutLeague("Bundesliga 2 Hertha Berlin"))
        assertNull(match("English Premier League 2 Aston Villa vs Chelsea", listOf(unknown("u1", astonVilla, chelsea))))
        // A club whose name starts with a number keeps its heading (no key, as before): unsure, so no match, never a wrong one.
        assertNull(ScoreMatcher.withoutLeague("Bundesliga 1. FC Union Berlin"))
        assertNull(ScoreMatcher.withoutLeague("Bundesliga 1. FC Köln"))
        val koln = team("122", "1. FC Köln", short = "Köln")
        assertNull(match("Bundesliga 1. FC Köln vs Hertha Berlin", listOf(unknown("u2", koln, hertha))))
        assertNull(match("Bundesliga 1. FC Union Berlin vs Hertha Berlin", listOf(unknown("u3", union, hertha))))
        // The usual headings still strip, a number inside the league's own name included.
        assertEquals("Hertha Berlin", ScoreMatcher.withoutLeague("Bundesliga Hertha Berlin"))
        assertEquals("BRAUNSCHWEIG", ScoreMatcher.withoutLeague("2. BUNDESLIGA BRAUNSCHWEIG"))
        assertEquals("Aston Villa", ScoreMatcher.withoutLeague("English Premier League Aston Villa"))
        assertEquals("u4", match("Bundesliga Hertha Berlin vs Union Berlin", listOf(unknown("u4", hertha, union))))
    }

    @Test
    fun `review B3 - a squad heading before a colon is the side's squad`() {
        // No trailing tags: the old colon rule alone gave "Real Madrid" a senior key.
        val title = "UEFA Youth League: Real Madrid vs Barcelona"
        assertNull(match(title, listOf(known("k1", "esp.1", realMadrid, barcelona))))
        assertNull(match(title, listOf(unknown("u1", realMadrid, barcelona))))
        // A women's heading still takes its own women's board (the heading's squad is what the board already says).
        val jamaica = team("j", "Jamaica", short = "Jamaica")
        val costaRica = team("c", "Costa Rica", short = "Costa Rica")
        assertEquals(
            "w1",
            match("2026 Concacaf Women's World Cup Quarterfinals: Jamaica vs Costa Rica", listOf(known("w1", "fifa.wwc", jamaica, costaRica)))
        )
        // A heading with no squad is as before ("Kosarka: NBA: Minnesota Timberwolves").
        assertEquals("u2", match("Bundesliga: Hertha Berlin vs Union Berlin", listOf(unknown("u2", hertha, union))))
    }

    @Test
    fun `review F1 - a no-sport headed card finds no sport through the team lists`() {
        // Production's no-sport path (LiveScoresRepository.piggybackMatch) asks the loaded lists which sport holds both
        // sides (TeamDirectory.leaguesHolding), and the lists do not read the heading: such a card gets no sport and no
        // game there. The heading key counts only where the card has a sport (its source routes it, or names one).
        val directory = TeamDirectory().apply {
            put(EspnLeague("soccer", "eng.1"), listOf(listed("388", "Coventry City", "Coventry"), listed("373", "Ipswich Town", "Ipswich")), 0L)
        }
        // The OFF reading (live.35) is pinned with the switch driven OFF; the ON reading is TitleCleanupV2Test's.
        val was = SportsLiveTitleCleanup.on
        SportsLiveTitleCleanup.on = false
        try {
            assertTrue(directory.leaguesHolding("VALIOLIIGA COVENTRY", "IPSWICH").isEmpty())
        } finally {
            SportsLiveTitleCleanup.on = was
        }
        assertEquals(listOf(EspnLeague("soccer", "eng.1")), directory.leaguesHolding("Coventry", "Ipswich"))
    }

    @Test
    fun `B3 and B5 - nothing is cut off the end of a name`() {
        for (name in listOf("North Carolina Wilmington", "Aston Villa PL2", "Manchester City EDS", "Manchester United Legends",
            "Real Madrid Baloncesto", "HERTHA BSC NORDICS", "BAYERN MÜNCHEN")) {
            assertNull(name, ScoreMatcher.withoutLeague(name))
        }
        val unc = team("153", "North Carolina Tar Heels", short = "North Carolina", location = "North Carolina")
        val clemson = team("228", "Clemson Tigers", short = "Clemson", location = "Clemson")
        assertNull(match("North Carolina Wilmington vs Clemson", listOf(known("c1", "usa.ncaa.m.1", unc, clemson))))
        assertNull(match("Aston Villa PL2 vs Chelsea", listOf(unknown("u1", astonVilla, chelsea))))
        assertNull(match("Manchester City EDS vs Arsenal", listOf(unknown("u2", manCity, arsenal))))
        assertNull(match("Real Madrid Baloncesto vs Barcelona", listOf(unknown("u3", realMadrid, barcelona))))
        // Report #44's trailing tag is no league: the card stays as today (no ESPN match on an unknown-league board).
        val bayern = team("132", "Bayern Munich", short = "Bayern")
        assertNull(match("BAYERN MÜNCHEN vs HERTHA BSC NORDICS", listOf(unknown("u4", bayern, hertha))))
    }

    @Test
    fun `B2 - the double-header guard reads the headed key on a cached match too`() {
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val title = "Bundesliga Hertha Berlin vs Union Berlin"
        val game = known("g1", "ger.1", hertha, union)
        // Poll 1: the league game alone is matched (and cached).
        assertEquals("g1", matcher.match(card(title), listOf(game), ms(start))?.eventId)
        // Poll 2: the same two clubs again that day on an unknown-league board (a women's game ESPN does not label).
        val later = unknown("w1", hertha, union, "2026-11-28T20:00:00Z")
        assertNull(matcher.match(card(title), listOf(game, later), ms(start)))
        // A fresh matcher (no cache) says the same.
        assertNull(match(title, listOf(game, later)))
    }

    @Test
    fun `a listing id reused for another game that day never keeps the first game's score, a renamed listing does`() {
        // Feed lab 2026-11-30: one add-on listed "TANSKAN SUPERLIIGA SILKEBORG vs AGF", then reused its id for another game.
        val matcher = ScoreMatcher(zone = { ZoneOffset.UTC })
        val silkeborg = team("10", "Silkeborg IF", short = "Silkeborg")
        val agf = team("11", "AGF", short = "AGF")
        val game = unknown("s1", silkeborg, agf)
        fun reused(title: String, at: String = start) = ScoreCard("addon|same-id", SportsLiveTeams.parse(title)!!, ms(at), hasTimeOfDay = true)
        assertEquals("s1", matcher.match(reused("TANSKAN SUPERLIIGA SILKEBORG vs AGF"), listOf(game), ms(start))?.eventId)
        // The id reused for another game (other teams, another start) the same day: not the cached game.
        assertNull(matcher.match(reused("OSTERSUND vs BRAHE", "2026-11-28T13:50:00Z"), listOf(game), ms(start)))
        // The same listing renamed at kick-off (same start, shorter names no longer STRONG here) keeps its match.
        assertEquals("s1", matcher.match(reused("Silkeborg FC vs Aarhus"), listOf(game), ms(start))?.eventId)
        // Renamed on one side while its clock moves ("LIVE" listings re-clocked each poll): still the same listing.
        assertEquals("s1", matcher.match(reused("Silkeborg Gym vs AGF", "2026-11-28T15:20:00Z"), listOf(game), ms(start))?.eventId)
        assertEquals("s1", matcher.match(reused("TANSKAN SUPERLIIGA SILKEBORG vs AGF"), listOf(game), ms(start))?.eventId)
    }

    private fun item(name: String, sport: String?) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = ms(start), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun listed(id: String, name: String, short: String) =
        DirectoryTeam(id, name, short, null, null, null, "https://example.invalid/$id.png")

    @Test
    fun `B1 - the league veto reads the headed key and keeps the card's own league`() {
        val eng1 = EspnLeague("soccer", "eng.1")
        val engW1 = EspnLeague("soccer", "eng.w.1")
        val ita1 = EspnLeague("soccer", "ita.1")
        val directory = TeamDirectory().apply {
            put(eng1, listOf(listed("388", "Coventry City", "Coventry"), listed("373", "Ipswich Town", "Ipswich")), 0L)
            put(engW1, listOf(listed("9001", "Arsenal Women", "Arsenal"), listed("9002", "Chelsea Women", "Chelsea")), 0L)
            put(ita1, listOf(listed("110", "Lazio", "Lazio"), listed("113", "Lecce", "Lecce")), 0L)
        }
        // Both sides headed, as one feed writes them: the veto sees the clubs, so the men's league stays, never the women's.
        val premier = item("VALIOLIIGA COVENTRY vs VALIOLIIGA IPSWICH", "Premier League")
        assertTrue(eng1 in EspnLeagueMap.leaguesFor(premier))
        val covered = CoveredLeagues.ofSource(premier, directory)
        assertTrue(covered.toString(), eng1 in covered && engW1 !in covered)
        val serieA = item("SERIE A| LAZIO vs SERIE A| LECCE", null)
        assertTrue(ita1 in EspnLeagueMap.leaguesFor(serieA))
        assertTrue(ita1 in CoveredLeagues.ofSource(serieA, directory))
        // The matcher's own reading agrees.
        assertTrue(ScoreMatcher.namesAnyTeam("VALIOLIIGA COVENTRY", listOf(coventry), college = false))
    }
}
