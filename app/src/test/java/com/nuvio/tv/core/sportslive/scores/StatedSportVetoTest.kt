package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #1174 (owner 2026-12-09): a card whose own texts state its sport never takes an ESPN game of another sport, on every
 * path that gives a score, a state or a start ([ScoreCard.sports]). Cases are the issue's spec-first list (numbered).
 */
class StatedSportVetoTest {

    private val start = "2026-12-06T18:00:00Z"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(display: String, short: String, location: String) = ScoreTeam(
        id = display, abbreviation = null, displayName = display, shortDisplayName = short, name = short, location = location,
        logo = null, score = null, linescores = emptyList()
    )

    private val steelers = team("Pittsburgh Steelers", "Steelers", "Pittsburgh")
    private val giants = team("New York Giants", "Giants", "New York")
    private val panthers = team("Carolina Panthers", "Panthers", "Carolina")
    private val broncos = team("Denver Broncos", "Broncos", "Denver")
    private val lions = team("Detroit Lions", "Lions", "Detroit")
    private val eagles = team("Philadelphia Eagles", "Eagles", "Philadelphia")
    private val bills = team("Buffalo Bills", "Bills", "Buffalo")
    private val patriots = team("New England Patriots", "Patriots", "New England")
    private val lakers = team("Los Angeles Lakers", "Lakers", "Los Angeles")
    private val celtics = team("Boston Celtics", "Celtics", "Boston")
    private val georgia = team("Georgia Bulldogs", "Georgia", "Georgia")
    private val duke = team("Duke Blue Devils", "Duke", "Duke")

    private fun game(
        home: ScoreTeam,
        away: ScoreTeam,
        league: EspnLeague = EspnLeagueMap.NFL,
        at: String = start,
        id: String = league.league,
        state: ScoreState = ScoreState.IN,
        final: Boolean = false
    ) = ScoreSnapshot(
        eventId = id, league = league, startMs = ms(at), state = state, clockText = null, isFinal = final, home = home, away = away
    )

    private fun item(
        title: String,
        sport: String? = null,
        catalog: String = "Live",
        genres: List<String> = emptyList(),
        inferred: Boolean = false,
        startAt: String? = start,
        alternates: List<SportsLiveItem> = emptyList()
    ) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$sport|$catalog|$inferred", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = genres
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = catalog,
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = startAt?.let(::ms), sport = sport,
        startHasTimeOfDay = startAt != null, teams = SportsLiveTeams.parse(title), sportInferred = inferred, alternates = alternates
    )

    private fun matcher() = ScoreMatcher(zone = { ZoneOffset.UTC })

    private fun match(item: SportsLiveItem, vararg events: ScoreSnapshot, using: ScoreMatcher = matcher()): String? =
        using.match(ScoreCard.from(item)!!, events.toList(), ms(start))?.eventId

    @Test
    fun `case 1 UK hockey Steelers vs Giants never takes the NFL game, on the first poll or the next`() {
        val card = item("Steelers vs Giants", sport = "Hockey")
        val nfl = game(steelers, giants)
        val using = matcher()
        assertNull(match(card, nfl, using = using))
        // The next poll (the matcher's per-card cache): still none.
        assertNull(match(card, nfl, using = using))
    }

    @Test
    fun `case 2 an NRL Panthers vs Broncos never takes the NFL game`() {
        assertNull(match(item("Panthers vs Broncos", sport = "Rugby League"), game(panthers, broncos)))
        assertNull(match(item("Panthers vs Broncos", sport = "NRL"), game(panthers, broncos)))
    }

    @Test
    fun `case 3 a single-sport catalog states the sport of a card with none of its own`() {
        assertNull(match(item("Panthers vs Broncos", catalog = "NRL"), game(panthers, broncos)))
        assertNull(match(item("Panthers vs Broncos", catalog = "Rugby League Live"), game(panthers, broncos)))
    }

    @Test
    fun `case 4 a sport with no kind here, Aussie rules or volleyball, takes no NFL game`() {
        assertNull(match(item("Lions vs Eagles", sport = "AFL"), game(lions, eagles)))
        assertNull(match(item("Lions vs Eagles", sport = "Aussie Rules"), game(lions, eagles)))
        assertNull(match(item("Lions vs Eagles", sport = "Volleyball"), game(lions, eagles)))
        assertNull(match(item("Lions vs Eagles", catalog = "Handball"), game(lions, eagles)))
    }

    @Test
    fun `case 5 a college two-sport pair takes only its stated sport's game`() {
        val hoops = game(georgia, duke, league = EspnLeagueMap.COLLEGE_BASKETBALL)
        val football = game(georgia, duke, league = EspnLeagueMap.COLLEGE_FOOTBALL)
        assertNull(match(item("Georgia vs Duke", sport = "College Football"), hoops))
        assertEquals(football.eventId, match(item("Georgia vs Duke", sport = "College Football"), football))
        assertNull(match(item("Georgia vs Duke", sport = "NCAAM"), football))
        assertEquals(hoops.eventId, match(item("Georgia vs Duke", sport = "NCAAM"), hoops))
        // Basketball starting by the card's start and football 2 h later: never the basketball game.
        val later = game(georgia, duke, league = EspnLeagueMap.COLLEGE_FOOTBALL, at = "2026-12-06T20:00:00Z")
        assertNotEquals(hoops.eventId, match(item("Georgia vs Duke", sport = "College Football"), hoops, later))
    }

    @Test
    fun `case 6 cards that state no other sport keep their game`() {
        // A bare "Football" is soccer or American football (#206).
        assertEquals("nfl", match(item("Bills vs Patriots", sport = "Football"), game(bills, patriots)))
        assertEquals("nfl", match(item("Bills vs Patriots", catalog = "Football"), game(bills, patriots)))
        // Nothing stated.
        assertEquals("nfl", match(item("Bills vs Patriots"), game(bills, patriots)))
        // A catalog naming several sports states none.
        assertEquals("nba", match(item("Lakers vs Celtics", catalog = "Live Sports (Soccer, Tennis)"), game(lakers, celtics, EspnLeagueMap.NBA)))
        // The sport's own competition word.
        assertEquals("nfl", match(item("Bills vs Patriots", sport = "NFL"), game(bills, patriots)))
    }

    @Test
    fun `case 7 a soccer-filed pro pair the lists moved keeps its game, a hockey one does not`() {
        // #1091: "Bills vs Patriots" from a soccer catalog, its sport moved to NFL by its teams.
        assertEquals("nfl", match(item("Bills vs Patriots", sport = "NFL", catalog = "Soccer", inferred = true), game(bills, patriots)))
        // #1167: a stated hockey sport is never overruled by an inferred one.
        assertNull(match(item("Steelers vs Giants", sport = "NFL", catalog = "Hockey", inferred = true), game(steelers, giants)))
    }

    @Test
    fun `case 8 a copy stating hockey merged after the match takes the cached NFL game away`() {
        val using = matcher()
        val bare = item("Steelers vs Giants")
        val nfl = game(steelers, giants)
        assertEquals("nfl", match(bare, nfl, using = using))
        // Same card key, a copy merged in that states hockey: the next poll gives none.
        val merged = bare.copy(alternates = listOf(item("Steelers vs Giants", sport = "Ice Hockey")))
        assertNull(match(merged, nfl, using = using))
        // The copy gone again: the game is back.
        assertEquals("nfl", match(bare, nfl, using = using))
    }

    @Test
    fun `case 9 start hints and sole-meeting matches never come from another sport`() {
        val now = ms(start)
        val hockey = ScoreCard.from(item("Steelers vs Giants", sport = "Hockey"))!!
        val tomorrow = game(steelers, giants, at = "2026-12-07T18:00:00Z", state = ScoreState.PRE)
        assertNull(matcher().laterMeeting(hockey, listOf(tomorrow), now))
        assertNull(matcher().slippedMeeting(hockey, listOf(game(steelers, giants, at = "2026-12-06T23:00:00Z")), 60 * 60 * 1000L))
        val strict = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)
        val rugby = ScoreCard.from(item("Panthers vs Broncos", catalog = "NRL"))!!
        val near = game(panthers, broncos, at = "2026-12-06T19:30:00Z")
        assertNull(strict.soleMeetingNear(rugby, listOf(near), listOf(near), listOf(EspnLeagueMap.NFL)) { _, _ -> true })
        val startless = ScoreCard.from(item("Panthers vs Broncos", catalog = "NRL", startAt = null))!!
        val final = game(panthers, broncos, at = "2026-12-06T18:00:00Z", state = ScoreState.POST, final = true)
        val today = LocalDate.of(2026, 12, 6)
        assertNull(strict.soleFinalToday(startless, listOf(final), listOf(final), listOf(EspnLeagueMap.NFL), today) { _, _ -> true })
        assertNull(strict.soleKickoff(startless, listOf(final), listOf(final), listOf(EspnLeagueMap.NFL), today) { _, _ -> true })
    }

    @Test
    fun `case 10 merged copies stating hockey and NFL keep the NFL game`() {
        val card = item("Steelers vs Giants", sport = "Hockey", alternates = listOf(item("Steelers vs Giants", sport = "NFL")))
        assertEquals("nfl", match(card, game(steelers, giants)))
    }

    @Test
    fun `B1a 1201 a vetoed pick on a staggered feed load is not cached and the later right game wins`() {
        val using = matcher()
        val card = item("Georgia vs Duke", sport = "College Football")
        val hoops = game(georgia, duke, league = EspnLeagueMap.COLLEGE_BASKETBALL, at = "2026-12-06T16:00:00Z")
        val football = game(georgia, duke, league = EspnLeagueMap.COLLEGE_FOOTBALL)
        // Poll 1: only the basketball feed has answered.
        assertNull(match(card, hoops, using = using))
        // Poll 2: the football feed answers.
        assertEquals(football.eventId, match(card, hoops, football, using = using))
        // Poll 3, same board (the cached pick): still the football game.
        assertEquals(football.eventId, match(card, hoops, football, using = using))
    }

    @Test
    fun `B1b 1201 a card whose stated sport changes after a match picks again, not the stale cached game`() {
        val using = matcher()
        val basketball = item("Georgia vs Duke", sport = "Basketball")
        val hoops = game(georgia, duke, league = EspnLeagueMap.COLLEGE_BASKETBALL, at = "2026-12-06T16:00:00Z")
        val football = game(georgia, duke, league = EspnLeagueMap.COLLEGE_FOOTBALL)
        assertEquals(hoops.eventId, match(basketball, hoops, using = using))
        // Same card key, its sport word corrected to College Football: the cached basketball game is stale.
        val corrected = basketball.copy(sport = "College Football")
        assertEquals(football.eventId, match(corrected, hoops, football, using = using))
        // Back to Basketball: the basketball game again, never the football one.
        assertNotEquals(football.eventId, match(basketball, hoops, football, using = using))
    }

    @Test
    fun `F1a 1201 an untagged card in a mixed catalog naming a no-feed sport keeps its game`() {
        assertEquals("nba", match(item("Lakers vs Celtics", catalog = "Live Sports (Soccer, AFL, Tennis)"), game(lakers, celtics, EspnLeagueMap.NBA)))
    }

    @Test
    fun `F1b 1201 a no-feed sport beside one kind sport still refuses the game`() {
        assertNull(match(item("Lions vs Eagles", sport = "Gaelic Football"), game(lions, eagles)))
        assertNull(match(item("Lions vs Eagles", catalog = "Esports Football"), game(lions, eagles)))
        assertNull(match(item("Lions vs Eagles", catalog = "Live Sports (NFL, Esports)"), game(lions, eagles)))
    }
}
