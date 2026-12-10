package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveSquad
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #749 (owner 2026-12-02): a card whose sport is not stated keeps the #719 ±45 min match, and may also take a game within
 * ±3 h of its start when the pair meets exactly once that ESPN day among every board loaded, in any sport and league; a
 * slate that could hold a second meeting and has not answered fails closed (±45 min). Feed-lab final replay 2026-12-02: one
 * listing source's clock is a fixed +120, -180 or about ±60 min off ESPN's, so its right games went unmatched every pass.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SoleMeetingNearTest {

    private val start = "2026-11-29T17:00:00Z"
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private val soccerAll = EspnLeagueMap.SOCCER_ALL
    private val ger1 = EspnLeague("soccer", "ger.1")
    private val basketball = EspnLeague("basketball", "example")

    private fun game(
        at: String,
        id: String = "g",
        league: EspnLeague = soccerAll,
        home: String = "Borussia Dortmund",
        away: String = "Bayer Leverkusen",
        slug: String = if (league == soccerAll) "ger.1" else league.league
    ) = ScoreSnapshot(
        eventId = id, league = league, leagueSlug = slug, startMs = ms(at), state = ScoreState.PRE, clockText = null,
        isFinal = false, home = team(home), away = team(away)
    )

    private fun item(
        title: String = "Borussia Dortmund vs Bayer Leverkusen",
        sport: String? = null,
        at: String = start,
        live: Boolean = false,
        inferred: Boolean = false
    ) =
        SportsLiveItem(
            meta = MetaPreview(
                id = "$title|$sport|$at", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
                imdbRating = null, genres = emptyList()
            ),
            addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
            kind = SportsLiveKind.EVENTS, isLive = live, isChannel = false, startMs = ms(at), sport = sport,
            startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title), sportInferred = inferred
        )

    private val strict = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)

    private fun sole(
        card: SportsLiveItem = item(),
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot> = among,
        // The loaded team lists that hold the pair (B1: required; a soccer list for the soccer pair by default).
        held: List<EspnLeague> = listOf(ger1),
        loaded: (EspnLeague, LocalDate) -> Boolean = { _, _ -> true }
    ): String? = strict.soleMeetingNear(ScoreCard.from(card)!!, among, slate, held, loaded)?.eventId

    @Test
    fun `offset source cards at +120 and -180 min take their game when the pair meets once that day`() {
        assertEquals("g", sole(among = listOf(game("2026-11-29T19:00:00Z"))))
        assertEquals("g", sole(among = listOf(game("2026-11-29T14:00:00Z"))))
        assertEquals("g", sole(among = listOf(game("2026-11-29T18:00:00Z"))))
        assertEquals("g", sole(among = listOf(game("2026-11-29T16:05:00Z"))))
        // Beyond 3 h: none (a later game is the #659 start hint, not this rule).
        assertNull(sole(among = listOf(game("2026-11-29T20:01:00Z"))))
        assertNull(sole(among = listOf(game("2026-11-29T13:59:00Z"))))
    }

    @Test
    fun `the same pair meeting in two sports on one day stays at 45 min`() {
        val soccer = game("2026-11-29T19:00:00Z", id = "soccer")
        // The basketball meeting is outside the 3 h window but the same ESPN day: still a second meeting.
        val hoops = game("2026-11-29T23:30:00Z", id = "hoops", league = basketball)
        assertNull(sole(among = listOf(soccer), slate = listOf(soccer, hoops)))
        assertNull(sole(among = listOf(soccer, hoops), slate = listOf(soccer, hoops)))
        // Within 45 min the #719 match is unchanged (the matcher's own rule).
        val near = game("2026-11-29T17:30:00Z", id = "near")
        assertEquals("near", ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard.from(item())!!, listOf(near), ms(start))?.eventId)
    }

    @Test
    fun `a mens and a womens game of the pair that day give none`() {
        val men = game("2026-11-29T19:00:00Z", id = "men")
        val women = game("2026-11-29T12:00:00Z", id = "women", home = "Borussia Dortmund Women", away = "Bayer Leverkusen Women", slug = "ger.w.1")
        assertNull(sole(among = listOf(men), slate = listOf(men, women)))
    }

    @Test
    fun `the same game on two boards is one meeting`() {
        val onAll = game("2026-11-29T19:00:00Z")
        val onOwn = game("2026-11-29T19:00:00Z", league = ger1)
        assertEquals("g", sole(among = listOf(onAll), slate = listOf(onAll, onOwn)))
    }

    @Test
    fun `a slate that has not answered fails closed`() {
        val soccer = game("2026-11-29T19:00:00Z")
        // The whole soccer slate (soccer-all) not loaded: the game on its own board alone can't be told unique.
        assertNull(sole(among = listOf(game("2026-11-29T19:00:00Z", league = ger1)), loaded = { league, _ -> league != soccerAll }))
        // A league whose team list holds the pair has not answered for the day.
        assertNull(sole(among = listOf(soccer), held = listOf(ger1, basketball), loaded = { league, _ -> league != basketball }))
        assertEquals("g", sole(among = listOf(soccer), held = listOf(ger1, basketball)))
        // A held soccer league is covered by the soccer slate.
        assertEquals("g", sole(among = listOf(soccer), held = listOf(ger1), loaded = { league, _ -> league == soccerAll }))
        // A window over two ESPN days needs both: 03:00Z is 22:00 Eastern, +3 h is the next Eastern day.
        val late = item(at = "2026-11-30T03:00:00Z")
        val lateGame = game("2026-11-30T05:00:00Z")
        assertEquals("g", sole(card = late, among = listOf(lateGame)))
        assertNull(sole(card = late, among = listOf(lateGame), loaded = { _, day -> day == LocalDate.of(2026, 11, 30) }))
        // Men's college basketball needs the women's college slate (the same schools play the same day).
        val college = game("2026-11-29T19:00:00Z", league = EspnLeagueMap.COLLEGE_BASKETBALL, home = "Duke Blue Devils", away = "North Carolina Tar Heels")
        val collegeCard = item(title = "Duke Blue Devils vs North Carolina Tar Heels")
        val collegeHeld = listOf(EspnLeagueMap.COLLEGE_BASKETBALL)
        assertEquals("g", sole(card = collegeCard, among = listOf(college), held = collegeHeld))
        assertNull(sole(card = collegeCard, among = listOf(college), held = collegeHeld, loaded = { league, _ -> league != EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN }))
    }

    @Test
    fun `only a game on the cards own boards, both sides STRONG, never a womens feed for a plain card`() {
        val soccer = game("2026-11-29T19:00:00Z")
        assertNull(sole(among = emptyList(), slate = listOf(soccer)))
        // One side named only WEAK (a nickname ending).
        val nfl = game("2026-11-29T19:00:00Z", league = EspnLeagueMap.NFL, home = "Las Vegas Raiders", away = "Cleveland Browns")
        assertEquals("g", sole(card = item(title = "Las Vegas Raiders vs Cleveland Browns"), among = listOf(nfl), held = listOf(EspnLeagueMap.NFL)))
        assertNull(sole(card = item(title = "Raiders vs Cleveland Browns"), among = listOf(nfl), held = listOf(EspnLeagueMap.NFL)))
        val nwsl = game("2026-11-29T19:00:00Z", league = EspnLeagueMap.NWSL, home = "Portland Thorns", away = "Seattle Reign")
        assertNull(sole(card = item(title = "Portland Thorns vs Seattle Reign"), among = listOf(nwsl)))
    }

    @Test
    fun `a card that states its sport is not this rules, it keeps its own 3 h window`() {
        assertNull(sole(card = item(sport = "Soccer"), among = listOf(game("2026-11-29T19:00:00Z"))))
        assertEquals("g", ScoreMatcher(zone = { ZoneOffset.UTC }).match(ScoreCard.from(item(sport = "Soccer"))!!, listOf(game("2026-11-29T19:00:00Z")), ms(start))?.eventId)
    }

    // --- Fail-closed round (review of #749) --------------------------------------------------------------------------

    @Test
    fun `B1 no loaded team list holding the pair in the games sport gives none`() {
        val soccer = game("2026-11-29T19:00:00Z")
        // None loaded yet, or a list that failed or was evicted: nothing vouches that no other sport has the pair.
        assertNull(sole(among = listOf(soccer), held = emptyList()))
        // Only another sport's list holds the pair: the soccer game's own family is unvouched.
        assertNull(sole(among = listOf(soccer), held = listOf(basketball)))
        // Any soccer list vouches for a soccer game, its own league's or another's.
        assertEquals("g", sole(among = listOf(soccer), held = listOf(EspnLeague("soccer", "uefa.champions"))))
        val nba = game("2026-11-29T19:00:00Z", league = EspnLeagueMap.NBA)
        assertNull(sole(among = listOf(nba), held = listOf(ger1)))
        assertEquals("g", sole(among = listOf(nba), held = listOf(EspnLeagueMap.NBA)))
    }

    @Test
    fun `B3 a second meeting named only as the matcher reads loosely still counts`() {
        val card = item(title = "Sabah Baku vs Qarabag")
        val sabah = game("2026-11-29T19:00:00Z", id = "men", home = "Sabah Baku", away = "Qarabag")
        // The same day, another game of the pair whose board names the club without its city (the city-tail reading).
        val other = game("2026-11-29T22:30:00Z", id = "other", home = "Sabah", away = "Qarabag")
        assertEquals("men", sole(card = card, among = listOf(sabah)))
        assertNull(sole(card = card, among = listOf(sabah), slate = listOf(sabah, other)))
    }

    @Test
    fun `B2 a heading still vetoes both sides when a side repeats its squad word`() {
        assertEquals("w", SportsLiveSquad.ofTitle("WSL - Arsenal vs Chelsea Women"))
        assertEquals("u21", SportsLiveSquad.ofTitle("U21 Premier League - Arsenal U21 vs Chelsea U21"))
        // #748 stands: a squad word on one side alone is that side's.
        assertNull(SportsLiveSquad.ofTitle("Fleetwood Town vs Leeds United U21"))
        assertNull(SportsLiveSquad.ofTitle("Arsenal Women vs Chelsea Women"))
    }

    @Test
    fun `B1-1 a school pair meeting in football and basketball within 3 h stays at 45 min`() {
        val card = item(title = "Michigan Wolverines vs Ohio State Buckeyes")
        val cfb = game("2026-11-29T19:00:00Z", id = "cfb", league = EspnLeagueMap.COLLEGE_FOOTBALL, home = "Michigan Wolverines", away = "Ohio State Buckeyes")
        val cbb = game("2026-11-29T17:00:00Z", id = "cbb", league = EspnLeagueMap.COLLEGE_BASKETBALL, home = "Michigan Wolverines", away = "Ohio State Buckeyes")
        val football = listOf(EspnLeagueMap.COLLEGE_FOOTBALL)
        // The basketball board answered with the same schools that day: two meetings.
        assertNull(sole(card = card, among = listOf(cfb), slate = listOf(cfb, cbb), held = football))
        // A college basketball board not loaded: a meeting there can't be ruled out.
        assertNull(sole(card = card, among = listOf(cfb), held = football, loaded = { league, _ -> league != EspnLeagueMap.COLLEGE_BASKETBALL }))
        assertNull(sole(card = card, among = listOf(cfb), held = football, loaded = { league, _ -> league != EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN }))
        // Every college board answered, no other meeting: the football game.
        assertEquals("cfb", sole(card = card, among = listOf(cfb), held = football))
        // The mirror: a basketball game while the football board is not loaded.
        val hoops = game("2026-11-29T19:00:00Z", id = "cbb", league = EspnLeagueMap.COLLEGE_BASKETBALL, home = "Michigan Wolverines", away = "Ohio State Buckeyes")
        val basketball = listOf(EspnLeagueMap.COLLEGE_BASKETBALL)
        assertEquals("cbb", sole(card = card, among = listOf(hoops), held = basketball))
        assertNull(sole(card = card, among = listOf(hoops), held = basketball, loaded = { league, _ -> league != EspnLeagueMap.COLLEGE_FOOTBALL }))
    }

    @Test
    fun `B2-1 a heading is read in the cleaned title, a colon heading and doubled spaces included`() {
        assertEquals("w", SportsLiveSquad.ofTitle("WSL  -  Arsenal  vs  Chelsea Women"))
        assertEquals("w", SportsLiveSquad.ofTitle("WSL: Arsenal vs Chelsea Women"))
        assertEquals("w", SportsLiveSquad.ofTitle("WSL: Arsenal vs Chelsea"))
        // #748 stands: a side's own marker is that side's alone.
        assertNull(SportsLiveSquad.ofTitle("Arsenal vs Chelsea U21"))
        assertNull(SportsLiveSquad.ofTitle("Fleetwood Town  vs  Leeds United U21"))
    }

    // --- The repository's no-sport near match (#206) reads the same rule ------------------------------------------------

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>) : ScoreProvider {
        val calls = mutableListOf<ScoreFeed>()
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            calls += ScoreFeed(league, date)
            return ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        }
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    private val base = ms("2026-11-29T15:00:00Z")
    private val day = LocalDate.of(2026, 11, 29)

    private fun directoryTeam(id: String, name: String) = DirectoryTeam(id, name, name, null, name, name, "https://example.invalid/i/$id.png")

    private fun lists(vararg leagues: EspnLeague) = TeamLogoBook().apply {
        for (league in leagues) {
            directory.put(league, listOf(directoryTeam("1", "Borussia Dortmund"), directoryTeam("2", "Bayer Leverkusen")), base)
        }
    }

    private fun TestScope.repository(boards: Map<ScoreFeed, List<ScoreSnapshot>>, logos: TeamLogoBook) = repository(Provider(boards), logos)

    private fun TestScope.repository(provider: Provider, logos: TeamLogoBook) = LiveScoresRepository(
        provider = provider,
        settings = MutableStateFlow(ScoreSettings()),
        mySports = MutableStateFlow(MySports.DEFAULT),
        scope = backgroundScope,
        now = { base + testScheduler.currentTime },
        zone = { ZoneOffset.UTC },
        jitter = { 0L },
        logoFile = null,
        prefetch = {},
        io = EmptyCoroutineContext,
        health = EspnFeedHealth { base + testScheduler.currentTime },
        notifyOutage = {},
        logos = logos,
        followedLeagues = flowOf(emptyList()),
        watching = WatchingNow(),
        espnStarts = SportsLiveEspnStarts()
    ).also { repo -> backgroundScope.launch { repo.scores.collect {} } }

    // A routed soccer card whose own board (soccer-all, its day) the no-sport card reads.
    private val routed = item(title = "Example Rovers vs Example City", sport = "Soccer", at = "2026-11-29T19:00:00Z")
    private val offset = game("2026-11-29T19:00:00Z", id = "bvb")
    private val other = game("2026-11-29T19:00:00Z", id = "other", home = "Example Rovers", away = "Example City")

    @Test
    fun `a no-sport card listed 2 h early gets its game when the pair meets once that day`() = runTest {
        val repo = repository(mapOf(ScoreFeed(soccerAll, day) to listOf(offset, other)), lists(ger1))
        val card = item()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, card))
        runCurrent()
        assertEquals("bvb", repo.scores.value[card.streamKey]?.eventId)
    }

    @Test
    fun `a no-sport card whose pair also meets in another sport that day gets none`() = runTest {
        // Its basketball game is polled for a basketball card of the same two names.
        val hoops = game("2026-11-29T23:30:00Z", id = "hoops", league = EspnLeagueMap.NBA)
        val routedHoops = item(sport = "Basketball", at = "2026-11-29T23:30:00Z")
        val repo = repository(
            mapOf(ScoreFeed(soccerAll, day) to listOf(offset, other), ScoreFeed(EspnLeagueMap.NBA, day) to listOf(hoops)),
            lists(ger1, EspnLeagueMap.NBA)
        )
        val card = item()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, routedHoops, card))
        runCurrent()
        assertNull(repo.scores.value[card.streamKey])
    }

    @Test
    fun `B1 a no-sport card while no team list is loaded gets none`() = runTest {
        val repo = repository(mapOf(ScoreFeed(soccerAll, day) to listOf(offset, other)), TeamLogoBook())
        val card = item()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, card))
        runCurrent()
        assertNull(repo.scores.value[card.streamKey])
    }

    @Test
    fun `B4 B6 a sole match keeps both ESPN days polled and is recorded nowhere`() = runTest {
        SportsLiveMatchedEvents.shared.clear()
        // An inferred-sport card at 22:00 Eastern: its window runs into the next Eastern day, where ESPN has its game 2 h on.
        val late = game("2026-11-30T05:00:00Z", id = "late")
        val provider = Provider(mapOf(ScoreFeed(soccerAll, day) to listOf(other), ScoreFeed(soccerAll, day.plusDays(1)) to listOf(late)))
        val repo = repository(provider, lists(ger1))
        val card = item(sport = "Soccer", inferred = true, at = "2026-11-30T03:00:00Z")
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(card))
        runCurrent()
        assertEquals("late", repo.scores.value[card.streamKey]?.eventId)
        // B6: no remembered league, start or source clock; #1228: recorded on its game for the merge only (forgotten once
        // withdrawn, the 1228 C3 test).
        assertEquals(ger1, SportsLiveMatchedEvents.shared.leagueOf(card.streamKey, base + testScheduler.currentTime))
        // B4: the other Eastern day's board stays polled, so the match does not drop when that board would be retired.
        val asked = provider.calls.count { it == ScoreFeed(soccerAll, day) }
        advanceTimeBy(30 * 60_000L)
        runCurrent()
        assertTrue(provider.calls.count { it == ScoreFeed(soccerAll, day) } > asked)
        assertEquals("late", repo.scores.value[card.streamKey]?.eventId)
        SportsLiveMatchedEvents.shared.clear()
    }

    @Test
    fun `1228 C3 a sole match and a stated copy of one game are recorded on that game, and forgotten once withdrawn`() = runTest {
        SportsLiveMatchedEvents.shared.clear()
        // A source whose clock is 2 h early, no sport stated (#749 sole meeting), and a stated copy of the same game on time.
        val boards = mutableMapOf(ScoreFeed(soccerAll, day) to listOf(offset, other))
        val repo = repository(Provider(boards), lists(ger1))
        val early = item()
        val onTime = item(sport = "Soccer", at = "2026-11-29T19:00:00Z")
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, early, onTime))
        runCurrent()
        assertEquals("bvb", repo.scores.value[early.streamKey]?.eventId)
        assertEquals("bvb", repo.scores.value[onTime.streamKey]?.eventId)
        // One ESPN game = one row: the merge reads both sources on that game.
        val now = base + testScheduler.currentTime
        assertTrue(SportsLiveMatchedEvents.shared.sameEvent(early.streamKey, onTime.streamKey, now))
        // Next pass the slate holds a second meeting of the pair: the sole match is withdrawn and so is its merge (fail closed).
        boards[ScoreFeed(soccerAll, day)] = listOf(offset, other, game("2026-11-29T23:00:00Z", id = "second"))
        advanceTimeBy(30 * 60_000L)
        runCurrent()
        assertNull(repo.scores.value[early.streamKey])
        assertTrue(!SportsLiveMatchedEvents.shared.sameEvent(early.streamKey, onTime.streamKey, base + testScheduler.currentTime))
        SportsLiveMatchedEvents.shared.clear()
    }

    @Test
    fun `a no-sport card whose other sports board was never loaded gets none`() = runTest {
        // The basketball list holds the pair, but no card polls that board: its day's slate is unknown.
        val repo = repository(mapOf(ScoreFeed(soccerAll, day) to listOf(offset, other)), lists(ger1, EspnLeagueMap.NBA))
        val card = item()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, card))
        runCurrent()
        assertNull(repo.scores.value[card.streamKey])
    }

    @Test
    fun `769 a pair that also plays another sport takes no game 2 h away, and still one at its own time`() = runTest {
        val book = lists(ger1).apply { directory.putOtherSportClubs(listOf("Borussia Dortmund", "Bayer Leverkusen"), base) }
        val near = game("2026-11-29T19:00:00Z", id = "bvb")
        val repo = repository(mapOf(ScoreFeed(soccerAll, day) to listOf(near, other)), book)
        val early = item()
        val onTime = item(at = "2026-11-29T19:00:00Z")
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, early, onTime))
        runCurrent()
        assertNull(repo.scores.value[early.streamKey])
        assertEquals("bvb", repo.scores.value[onTime.streamKey]?.eventId)
    }
}
