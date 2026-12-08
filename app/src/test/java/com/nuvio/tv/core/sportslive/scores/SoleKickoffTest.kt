package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #867: an untimed add-on card first seen hours after its game ended read LIVE for a whole cap, because the #808 clock started
 * at the app's first sighting. ESPN's kickoff of the pair's sole meeting in play or over on ESPN's (Eastern) yesterday or today
 * ([ScoreMatcher.soleKickoff], #751's sole-meeting rule) now starts the card's clock: read for the clock only, never a score.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SoleKickoffTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private val soccerAll = EspnLeagueMap.SOCCER_ALL
    private val today = LocalDate.of(2026, 12, 4)
    private val yesterday = today.minusDays(1)

    /** ESPN's game: Alavés vs Espanyol, 19:00Z on 12-04, full time. */
    private fun game(
        at: String = "2026-12-04T19:00:00Z",
        id: String = "ala",
        state: ScoreState = ScoreState.POST,
        home: String = "Alavés",
        away: String = "Espanyol",
        slug: String = "esp.1",
        league: EspnLeague = soccerAll
    ) = ScoreSnapshot(
        eventId = id, league = league, leagueSlug = slug, startMs = ms(at), state = state,
        clockText = if (state == ScoreState.POST) "FT" else null, isFinal = state == ScoreState.POST, home = team(home), away = team(away)
    )

    /** The add-on card as the nightly saw it: live by its mark, no start, no genres (the lists infer soccer from its teams). */
    private fun card(title: String = "Alaves vs Espanyol", start: String? = null, sport: String = "Soccer") = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$start", type = ContentType.UNKNOWN, rawType = "tv", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = start?.let(::ms), sport = sport,
        startHasTimeOfDay = start != null, teams = SportsLiveTeams.parse(title), sportInferred = true
    )

    // --- The rule ([ScoreMatcher.soleKickoff]) ----------------------------------------------------------------------------

    private val strict = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)
    private val laLiga = listOf(EspnLeague("soccer", "esp.1"))

    private fun kickoff(
        item: SportsLiveItem = card(),
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot> = among,
        held: List<EspnLeague> = laLiga,
        loaded: (EspnLeague, LocalDate) -> Boolean = { _, _ -> true }
    ): Long? = strict.soleKickoff(ScoreCard.from(item)!!, among, slate, held, today, loaded)

    @Test
    fun `today's final or game in play that is the pair's sole meeting gives its kickoff`() {
        assertEquals(ms("2026-12-04T19:00:00Z"), kickoff(among = listOf(game())))
        assertEquals(ms("2026-12-04T19:00:00Z"), kickoff(among = listOf(game(state = ScoreState.IN))))
    }

    @Test
    fun `yesterday's final gives its kickoff - the clock only`() {
        assertEquals(ms("2026-12-03T19:00:00Z"), kickoff(among = listOf(game(at = "2026-12-03T19:00:00Z"))))
    }

    @Test
    fun `away-at-home order reads the same`() {
        val nba = EspnLeague("basketball", "nba")
        val hawks = game(id = "atl", home = "Atlanta Hawks", away = "Philadelphia 76ers", slug = "nba", league = nba)
        assertEquals(ms("2026-12-04T19:00:00Z"), kickoff(item = card(title = "Philadelphia 76ers at Atlanta Hawks", sport = "Basketball"), among = listOf(hawks), held = listOf(nba)))
    }

    @Test
    fun `a game not started, a postponed one, or tomorrow's gives none`() {
        assertNull(kickoff(among = listOf(game(state = ScoreState.PRE))))
        assertNull(kickoff(among = listOf(game().copy(isFinal = false))))
        // B4: a game in play with ESPN's TBD time (a midnight placeholder) gives none.
        assertNull(kickoff(among = listOf(game(at = "2026-12-04T05:00:00Z", state = ScoreState.IN).copy(timeValid = false))))
        assertNull(kickoff(among = listOf(game(at = "2026-12-05T19:00:00Z", state = ScoreState.PRE))))
        assertNull(kickoff(among = listOf(game(at = "2026-12-05T19:00:00Z", state = ScoreState.IN))))
    }

    @Test
    fun `two meetings on yesterday and today give none`() {
        val last = game(id = "last", at = "2026-12-03T19:00:00Z")
        assertNull(kickoff(among = listOf(game(), last)))
        assertNull(kickoff(among = listOf(game()), slate = listOf(game(), last)))
    }

    @Test
    fun `fails closed - a board not loaded for yesterday or today, no list holding the pair, a card with a start`() {
        assertNull(kickoff(among = listOf(game()), loaded = { _, day -> day != yesterday }))
        assertNull(kickoff(among = listOf(game()), loaded = { _, day -> day != today }))
        assertNull(kickoff(among = listOf(game()), held = emptyList()))
        assertNull(kickoff(item = card(start = "2026-12-04T19:00:00Z"), among = listOf(game())))
    }

    // --- The repository: an unmatched untimed card's clock -----------------------------------------------------------------

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>) : ScoreProvider {
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
            ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    private fun TestScope.repository(provider: Provider, base: Long, unconfirmed: SportsLiveUnconfirmedCards, clubs: List<String> = emptyList()) = LiveScoresRepository(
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
        logos = TeamLogoBook().apply {
            directory.put(EspnLeague("soccer", "esp.1"), listOf("Alavés", "Espanyol").mapIndexed { i, name ->
                DirectoryTeam("$i", name, name, null, name, name, "https://example.invalid/i/$i.png")
            }, base)
            directory.putOtherSportClubs(clubs, base)
        },
        followedLeagues = flowOf(emptyList()),
        watching = WatchingNow(),
        espnStarts = SportsLiveEspnStarts(),
        unconfirmed = unconfirmed
    ).also { repo -> backgroundScope.launch { repo.scores.collect {} } }

    @Test
    fun `after Eastern midnight yesterday's final starts the card's clock and shows no score`() = runTest {
        // 01:30 Eastern on 12-05 (06:30Z): the 12-04 final is on ESPN's yesterday board.
        val base = ms("2026-12-05T06:30:00Z")
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val alaves = card()
        // ESPN's board of 12-04, its yesterday now.
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(game()))), base, rule)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertNull(repo.scores.value[alaves.streamKey])
        // First sighted now, yet capped: its clock runs from ESPN's kickoff, 11 h 30 ago.
        assertTrue(rule.capped(alaves, base, SportsLiveMatchedEvents()))
    }

    @Test
    fun `with no meeting on ESPN the clock stays the first sighting`() = runTest {
        val base = ms("2026-12-05T06:30:00Z")
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val alaves = card()
        val repo = repository(Provider(emptyMap()), base, rule)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertFalse(rule.capped(alaves, base, SportsLiveMatchedEvents()))
    }

    @Test
    fun `769 a pair that also plays another sport keeps its first sighting`() = runTest {
        val base = ms("2026-12-05T06:30:00Z")
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val alaves = card()
        val boards = mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(game()))
        val repo = repository(Provider(boards), base, rule, listOf("Alaves", "Espanyol"))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertFalse(rule.capped(alaves, base, SportsLiveMatchedEvents()))
    }
}
