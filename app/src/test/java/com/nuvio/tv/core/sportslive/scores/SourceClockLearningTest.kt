package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveSourceClock
import com.nuvio.tv.core.sportslive.SportsLiveSourceReliability
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/**
 * #683 item 1: the score repository's matches are the source clock's evidence. A source listing its NBA games 5 h early
 * (feed lab 2026-11-29) has them matched by ESPN, Scores on or off; from those matches its cricket listing, which no feed
 * covers, waits on Upcoming at the corrected start. On-time matches teach nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SourceClockLearningTest {

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>) : ScoreProvider {
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
            ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    private val hour = 60 * 60_000L
    /** Outside the matcher's 3 h window: each game is matched as the pair's one meeting within 14 h (#181), as on 11-29. */
    private val early = 5 * hour
    private val base = Instant.parse("2026-11-29T18:10:00Z").toEpochMilli()
    private val listed = Instant.parse("2026-11-29T18:00:00Z").toEpochMilli()
    private val day = LocalDate.of(2026, 11, 29)
    private val nba = EspnLeague("basketball", "nba")
    private val clock = SportsLiveSourceClock.shared

    @After
    fun tearDown() {
        clock.clear()
        SportsLiveEspnStarts.shared.clear()
    }

    private val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "live", name = "Live Events")
    private val claimed = ClaimedCatalog(
        Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null, baseUrl = "https://example.invalid",
            catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        ),
        catalog, "a_tv_live", SportsLiveKind.EVENTS
    )

    private val homes = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Gamma", "Hotel", "Quebec", "Romeo")
    private val aways = listOf("India", "Juliett", "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Sierra", "Tango")

    private fun listing(id: String, name: String, genre: String) = SportsLiveItemBucketer.describe(
        MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null, posterShape = PosterShape.LANDSCAPE,
            background = null, logo = null, description = null, releaseInfo = null, imdbRating = null, genres = listOf(genre),
            released = "2026-11-29T18:00:00.000Z"
        ),
        claimed, base
    )

    private val games = homes.indices.map { i -> listing("nba$i", "🔴 LIVE: ${homes[i]} Hawks vs ${aways[i]} Owls", "🏀 NBA") }
    private val cricket = listing("cricket", "🔴 LIVE: South Africa vs Bangladesh", "🏏 Cricket")

    private fun board(kickoff: Long) = mapOf(ScoreFeed(nba, day) to homes.indices.map { i ->
        ScoreSnapshot(
            eventId = "e$i", league = nba, startMs = kickoff, state = ScoreState.PRE, clockText = null, isFinal = false,
            home = team("${homes[i]} Hawks"), away = team("${aways[i]} Owls")
        )
    })

    private fun team(name: String) = ScoreTeam(name.lowercase(), null, name, name, name, null, null, null, emptyList())

    private fun TestScope.repository(boards: Map<ScoreFeed, List<ScoreSnapshot>>, settings: ScoreSettings = ScoreSettings()): LiveScoresRepository {
        val repo = LiveScoresRepository(
            provider = Provider(boards),
            settings = MutableStateFlow(settings),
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
            logos = TeamLogoBook(),
            followedLeagues = flowOf(emptyList()),
            watching = WatchingNow(),
            sourceClock = clock
        )
        backgroundScope.launch { repo.scores.collect {} }
        return repo
    }

    private fun assertLearnedFrom() {
        val now = base
        assertEquals(-early, clock.offsetOf(SportsLiveSourceReliability.keyOf(cricket), now))
        // The cricket listing no feed covers waits on Upcoming at the corrected start; it was never tracked or matched.
        val tabs = SportsLiveItemBucketer.bucket(listOf(cricket), now)
        assertTrue(tabs.getValue(SportsLiveTab.LIVE_NOW).isEmpty())
        assertEquals(listed + early, tabs.getValue(SportsLiveTab.UPCOMING).single().startMs)
    }

    @Test
    fun `matches with Scores on teach the source's clock`() = runTest {
        assertTrue(cricket.isLive && games.all { it.isLive })
        val repo = repository(board(listed + early))
        repo.track(LiveScoresRepository.SCREEN_SECTION, games)
        runCurrent()
        assertEquals(ScoreState.PRE, repo.scores.value[games.first().streamKey]?.state)
        assertLearnedFrom()
    }

    @Test
    fun `matches with Scores off teach it too`() = runTest {
        val repo = repository(board(listed + early), ScoreSettings(mode = ScoresMode.OFF))
        repo.track(LiveScoresRepository.SCREEN_SECTION, games)
        runCurrent()
        assertLearnedFrom()
    }

    @Test
    fun `a routed listing ESPN's boards answer without moves with its source, one ESPN finds does not`() = runTest {
        val missing = listing("missing", "🔴 LIVE: Zulu Hawks vs Yankee Owls", "🏀 NBA")
        val repo = repository(board(listed + early))
        repo.track(LiveScoresRepository.SCREEN_SECTION, games + missing)
        runCurrent()
        assertNull(repo.scores.value[missing.streamKey])
        val moved = SportsLiveItemBucketer.reclock(missing, base)
        assertEquals(listed + early, moved.startMs)
        assertTrue(!moved.isLive)
        // A matched one keeps its listing here (its own ESPN start comes from live.20's path, not from the clock).
        assertTrue(clock.isAnchored(games.first().streamKey, base))
        assertNull(clock.shiftedStart(games.first(), base))
    }

    @Test
    fun `on-time matches leave every listing as it is`() = runTest {
        val repo = repository(board(listed))
        repo.track(LiveScoresRepository.SCREEN_SECTION, games)
        runCurrent()
        assertEquals(ScoreState.PRE, repo.scores.value[games.first().streamKey]?.state)
        assertNull(clock.offsetOf(SportsLiveSourceReliability.keyOf(cricket), base))
        assertTrue(SportsLiveItemBucketer.reclock(cricket, base).isLive)
    }
}
