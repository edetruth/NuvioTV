package com.nuvio.tv.core.sportslive.truth

import org.junit.Assert.assertNotNull
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.scores.EspnFeedFamily
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.scores.EspnFeedKey
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.FeedFailureKind
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreFeed
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.WatchingNow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/**
 * live.29 step 5 (#532): the integration harness (plan F13). A fake ESPN (answers per feed, in flight, failing; it records
 * the feeds' health as the real provider does), virtual time, the REAL score repository and the REAL hub, and the Live Now
 * and Home projections read from the one snapshot. Journeys J29-1, 2, 4, 8, 11, resume after hours, the classic list
 * idle, link checks scheduled by the hub, and the untimed memory across a restart. Every hub pass is counted and every
 * hub error fails the test.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveTruthHubTest {

    /** ESPN, faked. */
    private class FakeProvider : ScoreProvider {
        val calls = mutableListOf<ScoreFeed>()
        var respond: (ScoreFeed) -> ScoreboardResult = { ScoreboardResult(emptyList()) }
        /** When set, a request waits for it: in flight. */
        var gate: CompletableDeferred<Unit>? = null
        var health: EspnFeedHealth? = null

        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            val feed = ScoreFeed(league, date)
            calls += feed
            gate?.await()
            val result = respond(feed)
            val key = EspnFeedKey(EspnFeedFamily.SCOREBOARD, league, date)
            if (result.failed) health?.recordFailure(key, FeedFailureKind.TIMEOUT) else health?.recordSuccess(key)
            return result
        }

        /** Scores Off's schedule reads: as the real provider, never counted toward the feeds' health. */
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            calls += ScoreFeed(league, date)
            return respond(ScoreFeed(league, date))
        }
    }

    /** Link verdicts and checks, faked: the rows the hub asked to check, and the dead verdicts to hand back. */
    private class FakeLinks : TruthLinks {
        val checked = mutableListOf<List<String>>()
        val deadNow = MutableStateFlow<Map<String, Long>>(emptyMap())
        override val dead: Flow<Map<String, Long>> = deadNow
        val endedNow = MutableStateFlow<Set<String>>(emptySet())
        override val endedKeys: Flow<Set<String>> = endedNow
        override fun hasRecentLinks(row: SportsLiveItem): Boolean = false
        override fun check(rows: List<SportsLiveItem>, scope: CoroutineScope) {
            checked += rows.map { it.streamKey }
        }
    }

    private val provider = FakeProvider()
    private val settings = MutableStateFlow(ScoreSettings())
    private val watching = WatchingNow()
    private val profile = MutableStateFlow<Int?>(1)
    private val logic = MutableStateFlow(LiveNowLogic.ESPN_FIRST)
    private val stored = HashMap<Int?, String>()
    private val untimedStore = object : TruthUntimedStore {
        override suspend fun read(profileId: Int?): String? = stored[profileId]
        override fun write(profileId: Int?, text: String) {
            stored[profileId] = text
        }
    }
    private var passes = 0
    private val errors = mutableListOf<String>()

    /** The wall clock's step (review B1): added to the rig's clock. */
    private var clockShift = 0L
    private val config = SportsLiveTruthConfig.DEFAULT

    private val pacers = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" } // IND @ PHI, 18:00Z
    private val nba15 = ScoreFeed(EspnLeagueMap.NBA, LocalDate.of(2026, 11, 15))
    private val nba16 = ScoreFeed(EspnLeagueMap.NBA, LocalDate.of(2026, 11, 16))

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun game(state: ScoreState) = pacers.copy(
        state = state,
        isFinal = state == ScoreState.POST,
        clockText = if (state == ScoreState.IN) "Q3 4:12" else null,
        home = pacers.home.copy(score = 50),
        away = pacers.away.copy(score = 48)
    )

    /** The Pacers game on ESPN's 15th, in [state]; nothing on any other feed. */
    private fun pacersOnly(state: () -> ScoreState): (ScoreFeed) -> ScoreboardResult =
        { feed -> ScoreboardResult(if (feed == nba15) listOf(game(state())) else emptyList()) }

    private fun item(name: String, sport: String?, start: String?) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = start?.let(::ms), sport = sport,
        startHasTimeOfDay = start != null, teams = SportsLiveTeams.parse(name)
    )

    private val pacersCard = item("Indiana Pacers at Philadelphia 76ers", "Basketball", "2026-11-15T18:00:00Z")
    private val lakersCard = item("Los Angeles Lakers at Phoenix Suns", "Basketball", "2026-11-15T18:30:00Z")

    private class Rig(val repo: LiveScoresRepository, val hub: SportsLiveTruthHub)

    private fun TestScope.rig(
        start: String,
        links: TruthLinks = TruthLinks.NONE,
        logicFor: (Int?) -> Flow<LiveNowLogic> = { logic },
        untagged: (SportsLiveItem) -> Boolean = { false },
        placement: Flow<Long> = MutableStateFlow(0L)
    ): Rig {
        val base = ms(start)
        val clock = { base + testScheduler.currentTime + clockShift }
        val health = EspnFeedHealth(clock)
        provider.health = health
        val repo = LiveScoresRepository(
            provider = provider,
            settings = settings,
            scope = backgroundScope,
            now = clock,
            zone = { ZoneOffset.UTC },
            jitter = { 0L },
            io = EmptyCoroutineContext,
            health = health,
            watching = watching,
            espnStarts = SportsLiveEspnStarts(),
            profile = profile,
            noEspnGames = SportsLiveNoEspnGames()
        )
        val hub = SportsLiveTruthHub(
            scores = repo,
            health = health,
            logicFor = logicFor,
            profile = profile,
            hubScope = backgroundScope,
            now = clock,
            endedGames = SportsLiveEndedGames(),
            noEspnGames = SportsLiveNoEspnGames(),
            links = links,
            watching = watching,
            untimedStore = untimedStore,
            timing = { line ->
                val text = line()
                if ("error=" in text) errors += text else passes++
            },
            untagged = untagged,
            placementChanges = placement
        )
        return Rig(repo, hub)
    }

    /** A screen showing scores (Live now, Home): while one is shown, the repository polls. */
    private fun TestScope.screen(repo: LiveScoresRepository): Job = backgroundScope.launch { repo.scores.collect {} }

    private fun Rig.status(row: SportsLiveItem): TruthStatus? = hub.current().games[row.streamKey]?.status

    /** The harness's Live Now projection: the lane a row is drawn in, from the one snapshot (step 6 draws these). */
    private fun lane(snapshot: TruthSnapshot, row: SportsLiveItem): String {
        if (row.streamKey in snapshot.otherStreams) return "OTHER STREAMS"
        return when (val status = snapshot.games[row.streamKey]?.status) {
            null -> "NONE"
            TruthStatus.Confirmed.Live -> "LIVE"
            TruthStatus.Confirmed.Pre, is TruthStatus.Probably.NotStarted -> "STARTING SOON"
            TruthStatus.Confirmed.Final, is TruthStatus.Probably.Ended -> "JUST ENDED"
            is TruthStatus.Confirmed.Off -> if (status.mayResume) "LIVE" else "NOT PLAYING"
            is TruthStatus.Checking -> "CHECKING"
            is TruthStatus.Probably.Live -> "PROBABLY LIVE"
        }
    }

    /** The harness's Home projection: the Home row's status for a row, from the same snapshot (step 7a draws it). */
    private fun home(snapshot: TruthSnapshot, row: SportsLiveItem, nowMs: Long): GameStatus? =
        snapshot.games[row.streamKey]?.let { GameStatus.of(it, nowMs) }

    @Test
    fun `#628 A2 - a held first pass waits for the release while the boards are asked at once`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.holdFirstPass(ms("2026-11-15T19:00:00Z") + 2_000)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        // ESPN is asked at once; only the pass waits, so the row stays unjudged (the screen's Checking), never red early.
        assertTrue(provider.calls.isNotEmpty())
        assertNull(rig.status(pacersCard))
        // Live now's first board is built: the pass runs.
        rig.hub.releaseFirstPass()
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `#628 A2 review B1 - a wall clock stepped back never keeps the first pass held`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.holdFirstPass(ms("2026-11-15T19:00:00Z") + 2_000)
        // The box's clock steps back 10 min (an NTP correction at boot) before the first pass.
        clockShift = -600_000L
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        // The hold now reads 10 min ahead: over at once, the row is judged (not Checking for 10 min).
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `#628 A2 - a held first pass runs at its cap without a release, and a hold never delays a judged row`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        val start = ms("2026-11-15T19:00:00Z")
        rig.hub.holdFirstPass(start + 2_000)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertNull(rig.status(pacersCard))
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // A later section open while a row is judged: no hold, the new row is judged at once.
        rig.hub.holdFirstPass(start + 60_000)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard, lakersCard))
        runCurrent()
        assertNotNull(rig.status(lakersCard))
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `under the classic list the hub stays idle - no spine demand, no pass - and the switch turns it on and off`() = runTest {
        logic.value = LiveNowLogic.CLASSIC
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        advanceTimeBy(5 * MIN); runCurrent()
        assertEquals(0, passes)
        assertTrue(provider.calls.isEmpty())
        assertTrue(rig.hub.current().games.isEmpty())
        assertEquals(SpineState.WARMING, rig.hub.current().spineState)
        // Turned on: the kept demand is polled (the spine's ESPN tomorrow too) and judged.
        logic.value = LiveNowLogic.ESPN_FIRST
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertTrue(nba16 in provider.calls)
        // Off again: the spine's own feed stops and nothing is judged.
        logic.value = LiveNowLogic.CLASSIC
        runCurrent()
        val asked = provider.calls.count { it == nba16 }
        advanceTimeBy(30 * MIN); runCurrent()
        assertEquals(asked, provider.calls.count { it == nba16 })
        assertTrue(rig.hub.current().games.isEmpty())
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-1 cold open with ESPN slow 8 s - Checking in place while its board is asked, then red in place, and Home agrees`() = runTest {
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard, lakersCard))
        rig.hub.demand(DemandScope.HOME, listOf(pacersCard))
        runCurrent()
        assertTrue(rig.status(pacersCard) is TruthStatus.Checking)
        assertTrue(rig.status(lakersCard) is TruthStatus.Checking)
        // #792: ESPN still silent past the usual moment while its board is being asked (a cold start's first answers are
        // slow): still Checking, as a row whose league answered (#596), never Probably live nor red.
        advanceTimeBy(config.checkingMaxMs); runCurrent()
        assertTrue(rig.status(pacersCard) is TruthStatus.Checking)
        advanceTimeBy(8_000L - config.checkingMaxMs); runCurrent()
        provider.gate = null
        gate.complete(Unit)
        runCurrent()
        val snapshot = rig.hub.current()
        assertEquals(TruthStatus.Confirmed.Live, snapshot.games.getValue(pacersCard.streamKey).status)
        // Live now and Home read the one snapshot: the same game is live on both.
        assertEquals("LIVE", lane(snapshot, pacersCard))
        assertTrue(home(snapshot, pacersCard, ms("2026-11-15T19:00:08Z")) is GameStatus.Live)
        // The other game's board answered without it: Probably live, never red.
        assertEquals("PROBABLY LIVE", lane(snapshot, lakersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-2 back from the player in double overtime - the game just watched stays red until its first answer`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        var liveNow = screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // The player opens on it: Live now leaves the screen and nobody polls.
        watching.watch("player", setOf(pacersCard.streamKey), "a")
        liveNow.cancel()
        runCurrent()
        // 21:45Z: well past its usual length (18:00 plus 3 h 20).
        advanceTimeBy(2 * HOUR + 45 * MIN); runCurrent()
        // Back: the first fetch takes 2 s.
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate
        watching.stop("player")
        liveNow = screen(rig.repo)
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        advanceTimeBy(2_000L); runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        provider.gate = null
        gate.complete(Unit)
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        liveNow.cancel()
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-2 back from a film - another game past its usual length is Checking until its answer, then its final`() = runTest {
        var state = ScoreState.IN
        provider.respond = pacersOnly { state }
        val rig = rig("2026-11-15T19:00:00Z")
        var liveNow = screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // A film plays (no game card); Live now leaves the screen.
        watching.watch("player", setOf("movie|1"), "a")
        liveNow.cancel()
        runCurrent()
        // 23:00Z: past 18:00 plus 3 h 20. The game ended meanwhile.
        advanceTimeBy(4 * HOUR); runCurrent()
        state = ScoreState.POST
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate
        watching.stop("player")
        liveNow = screen(rig.repo)
        runCurrent()
        assertTrue(rig.status(pacersCard) is TruthStatus.Checking)
        provider.gate = null
        gate.complete(Unit)
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Final, rig.status(pacersCard))
        liveNow.cancel()
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-4 ESPN down for 5 min - shown by start time, no red anywhere, ESPN called down, then red on its first answer`() = runTest {
        var down = true
        val answers = pacersOnly { ScoreState.IN }
        provider.respond = { feed -> if (down) ScoreboardResult.FAILED else answers(feed) }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        advanceTimeBy(5 * MIN); runCurrent()
        val snapshot = rig.hub.current()
        assertEquals(SpineState.DOWN, snapshot.spineState)
        assertTrue(snapshot.games.values.none { it.status == TruthStatus.Confirmed.Live })
        val game = snapshot.games.getValue(pacersCard.streamKey)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.SPINE_DOWN, game.why)
        down = false
        advanceTimeBy(10 * MIN); runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertNotEquals(SpineState.DOWN, rig.hub.current().spineState)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-8 a profile switch never shows the other profile's snapshot`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        val seen = mutableListOf<TruthSnapshot>()
        backgroundScope.launch { rig.hub.truth.collect { seen += it } }
        runCurrent()
        profile.value = 2
        // At once, before the hub rebuilt: nothing of profile 1.
        assertEquals(2, rig.hub.current().profileId)
        assertTrue(rig.hub.current().games.isEmpty())
        runCurrent()
        // A screen still building for profile 1 is ignored; profile 2's own rows are judged.
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard), profileId = 1)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(lakersCard))
        runCurrent()
        val after = rig.hub.current()
        assertEquals(2, after.profileId)
        assertEquals(setOf(lakersCard.streamKey), after.games.keys)
        val switched = seen.indexOfFirst { it.profileId == 2 }
        assertTrue(switched > 0)
        assertTrue(seen.take(switched).all { it.profileId == 1 })
        assertTrue(seen.drop(switched).all { it.profileId == 2 && pacersCard.streamKey !in it.games })
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `J29-11 a late game in play across Eastern midnight stays red`() = runTest {
        val late = game(ScoreState.IN).copy(startMs = ms("2026-11-16T03:30:00Z"))
        provider.respond = { feed -> ScoreboardResult(if (feed == nba15) listOf(late) else emptyList()) }
        val rig = rig("2026-11-16T04:55:00Z") // 23:55 ET on the 15th
        screen(rig.repo)
        val row = item("Indiana Pacers at Philadelphia 76ers", "Basketball", "2026-11-16T03:30:00Z")
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(row))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(row))
        // 00:05 ET on the 16th.
        advanceTimeBy(10 * MIN); runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(row))
        assertTrue(provider.calls.count { it == nba15 } >= 2)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `resume after hours - a game no board answers any more is never a stale red, and the hub runs to idle`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        val liveNow = screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // Live now leaves the screen (no player): nobody polls; the #490 hold runs out.
        liveNow.cancel()
        runCurrent()
        advanceTimeBy(30 * MIN); runCurrent()
        val settled = passes
        advanceTimeBy(6 * HOUR); runCurrent()
        // No further work: at most the sport cap's one turn.
        assertTrue(passes - settled <= 2)
        val status = rig.status(pacersCard)
        assertNotEquals(TruthStatus.Confirmed.Live, status)
        assertTrue(status is TruthStatus.Probably)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `the hub checks the links of games past their usual length only for Live now and Home shown, and a dead link ends one`() = runTest {
        // ESPN slow: nothing is confirmed yet, so the overdue game is checked while it waits.
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate
        provider.respond = pacersOnly { ScoreState.IN }
        val links = FakeLinks()
        val rig = rig("2026-11-15T19:00:00Z", links)
        screen(rig.repo)
        // Started 15:30Z: past its usual length (3 h 20) at 19:00Z.
        val overdue = item("Los Angeles Lakers at Phoenix Suns", "Basketball", "2026-11-15T15:30:00Z")
        rig.hub.demand(DemandScope.PANEL, listOf(overdue, pacersCard))
        runCurrent()
        assertTrue(links.checked.isEmpty())
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(overdue, pacersCard))
        runCurrent()
        assertTrue(links.checked.isNotEmpty())
        assertTrue(links.checked.all { it == listOf(overdue.streamKey) })
        // Live now hidden (the player over it): no more checks.
        val checks = links.checked.size
        rig.hub.setVisible(DemandScope.LIVE_NOW, false)
        runCurrent()
        rig.hub.demand(DemandScope.PANEL, listOf(overdue))
        runCurrent()
        assertEquals(checks, links.checked.size)
        val deadAt = ms("2026-11-15T19:00:00Z")
        links.deadNow.value = mapOf(overdue.streamKey to deadAt)
        runCurrent()
        assertEquals(TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, deadAt), rig.status(overdue))
        provider.gate = null
        gate.complete(Unit)
        runCurrent()
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F4 - a game inside its usual length is never ended by a lookup that found no stream or a dead verdict`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val links = FakeLinks()
        val rig = rig("2026-11-15T19:00:00Z", links)
        screen(rig.repo)
        val early = item("Los Angeles Lakers at Phoenix Suns", "Basketball", "2026-11-15T18:25:00Z")
        links.endedNow.value = setOf(early.streamKey, pacersCard.streamKey)
        links.deadNow.value = mapOf(early.streamKey to ms("2026-11-15T18:59:00Z"), pacersCard.streamKey to ms("2026-11-15T18:59:00Z"))
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(early, pacersCard))
        runCurrent()
        assertFalse(rig.status(early) is TruthStatus.Probably.Ended)
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // ESPN saw the Pacers in play: no link check is ever made for it.
        assertTrue(links.checked.none { pacersCard.streamKey in it })
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F5 - Show to Off never shows a final, not even for the moment before the repository cleared it`() = runTest {
        provider.respond = pacersOnly { ScoreState.POST }
        val rig = rig("2026-11-15T21:30:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Final, rig.status(pacersCard))
        val seen = mutableListOf<TruthSnapshot>()
        backgroundScope.launch { rig.hub.truth.collect { seen += it } }
        runCurrent()
        seen.clear()
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        runCurrent()
        advanceTimeBy(5 * MIN); runCurrent()
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.none { snapshot -> snapshot.games.values.any { it.status is TruthStatus.Confirmed.Final } })
        assertNotEquals(TruthStatus.Confirmed.Final, rig.status(pacersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F7 - under Scores Off an ESPN outage seen under Show is no outage, and a started game is live`() = runTest {
        var down = true
        val answers = pacersOnly { ScoreState.IN }
        provider.respond = { feed -> if (down) ScoreboardResult.FAILED else answers(feed) }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        advanceTimeBy(2 * MIN); runCurrent()
        assertEquals(SpineState.DOWN, rig.hub.current().spineState)
        // Off: its schedule reads answer (and never count toward the feeds' health).
        down = false
        settings.value = ScoreSettings(mode = ScoresMode.OFF)
        runCurrent()
        advanceTimeBy(5 * MIN); runCurrent()
        assertEquals(SpineState.UP, rig.hub.current().spineState)
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F6 - each profile's own list choice, and a screen leaving for another profile never wipes its demand`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val choices = mapOf<Int?, MutableStateFlow<LiveNowLogic>>(
            1 to MutableStateFlow(LiveNowLogic.ESPN_FIRST),
            2 to MutableStateFlow(LiveNowLogic.CLASSIC)
        )
        val rig = rig("2026-11-15T19:00:00Z", logicFor = { pid -> choices.getValue(pid) })
        screen(rig.repo)
        val first = SportsLiveTruthHub.Seam(rig.hub, DemandScope.LIVE_NOW)
        first(listOf(pacersCard))
        runCurrent()
        assertEquals(TruthStatus.Confirmed.Live, rig.status(pacersCard))
        // Profile 2 keeps the classic list: nothing runs for it.
        profile.value = 2
        runCurrent()
        val idle = passes
        advanceTimeBy(5 * MIN); runCurrent()
        assertEquals(idle, passes)
        assertTrue(rig.hub.current().games.isEmpty())
        // Profile 2 turns ESPN-first on; its own screen demands; profile 1's screen leaves afterwards.
        choices.getValue(2).value = LiveNowLogic.ESPN_FIRST
        runCurrent()
        val second = SportsLiveTruthHub.Seam(rig.hub, DemandScope.LIVE_NOW)
        second(listOf(lakersCard))
        runCurrent()
        first(emptyList())
        runCurrent()
        assertEquals(setOf(lakersCard.streamKey), rig.hub.current().games.keys)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `issue 579 - rows a build took under profile 1 never become profile 2's demand after the switch`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        val seam = SportsLiveTruthHub.Seam(rig.hub, DemandScope.LIVE_NOW)
        val builtUnder = seam.profile()
        assertEquals(1, builtUnder)
        // The switch lands while that build runs; profile 2's own build hands its rows first.
        profile.value = 2
        runCurrent()
        seam.invoke(listOf(lakersCard), seam.profile())
        runCurrent()
        // Profile 1's build finishes now.
        seam.invoke(listOf(pacersCard), builtUnder)
        runCurrent()
        assertEquals(setOf(lakersCard.streamKey), rig.hub.current().games.keys)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `step 6 - Live now draws the active profile's snapshot only while that profile runs the ESPN-first list`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val choices = mapOf<Int?, MutableStateFlow<LiveNowLogic>>(
            1 to MutableStateFlow(LiveNowLogic.ESPN_FIRST),
            2 to MutableStateFlow(LiveNowLogic.CLASSIC)
        )
        val rig = rig("2026-11-15T19:00:00Z", logicFor = { pid -> choices.getValue(pid) })
        screen(rig.repo)
        val drawn = MutableStateFlow<TruthSnapshot?>(TruthSnapshot.warming(0L, null))
        backgroundScope.launch { rig.hub.liveNowTruth.collect { drawn.value = it } }
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertEquals(1, drawn.value?.profileId)
        assertEquals(TruthStatus.Confirmed.Live, drawn.value?.games?.get(pacersCard.streamKey)?.status)
        // Profile 2 keeps the classic list: Live now draws no snapshot at all, never profile 1's.
        profile.value = 2
        runCurrent()
        assertNull(drawn.value)
        // It turns ESPN-first on: its own snapshot (WARMING until its pass), never the other profile's.
        choices.getValue(2).value = LiveNowLogic.ESPN_FIRST
        runCurrent()
        assertEquals(2, drawn.value?.profileId)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F8 - a hidden screen's rows stay judged but are no longer polled`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        runCurrent()
        assertTrue(nba16 in provider.calls)
        rig.hub.setVisible(DemandScope.LIVE_NOW, false)
        runCurrent()
        val asked = provider.calls.count { it == nba16 }
        advanceTimeBy(30 * MIN); runCurrent()
        assertEquals(asked, provider.calls.count { it == nba16 })
        assertTrue(pacersCard.streamKey in rig.hub.current().games)
        // Shown again: polled again.
        rig.hub.setVisible(DemandScope.LIVE_NOW, true)
        runCurrent()
        advanceTimeBy(30 * MIN); runCurrent()
        assertTrue(provider.calls.count { it == nba16 } > asked)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `review F10 - a player's distance behind live is no pass`() = runTest {
        provider.respond = pacersOnly { ScoreState.IN }
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(pacersCard))
        watching.watch("player", setOf(pacersCard.streamKey), "a")
        runCurrent()
        val before = passes
        for (second in 1..10) {
            watching.behindLive("player", second * 1_000L)
            runCurrent()
        }
        assertEquals(before, passes)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `605 review F5 - a row read as no sport gets its sport back as soon as the lists place it, with no other trigger`() = runTest {
        val placement = MutableStateFlow(0L)
        val unknown = HashSet<String>()
        val rig = rig("2026-11-15T19:00:00Z", untagged = { it.streamKey in unknown }, placement = placement)
        screen(rig.repo)
        val blind = item("Alpha United vs Beta City", null, null)
        unknown += blind.streamKey
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(blind))
        runCurrent()
        assertEquals("OTHER STREAMS", lane(rig.hub.current(), blind))
        val before = passes
        // The team directory lands (or a #168 lookup finds its teams): the lists place it, and the hub passes at once.
        unknown.clear()
        placement.value = 1L
        runCurrent()
        assertTrue(passes > before)
        assertEquals("PROBABLY LIVE", lane(rig.hub.current(), blind))
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `an untimed live row keeps its first sighting across a restart`() = runTest {
        val rig = rig("2026-11-15T19:00:00Z")
        screen(rig.repo)
        val untimed = item("India vs Australia", "Cricket", null)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(untimed))
        runCurrent()
        val t0 = ms("2026-11-15T19:00:00Z")
        assertEquals(TruthStatus.Probably.Live(), rig.status(untimed))
        assertEquals(mapOf(untimed.streamKey to t0), TruthMemory.decodeUntimed(stored[1]))
        // Three hours later the hub starts again from the store: it ends 4 h after it was first seen, not 4 h from now.
        advanceTimeBy(3 * HOUR); runCurrent()
        logic.value = LiveNowLogic.CLASSIC
        runCurrent()
        logic.value = LiveNowLogic.ESPN_FIRST
        runCurrent()
        val after = rig.hub.current().games.getValue(untimed.streamKey)
        assertEquals(TruthStatus.Probably.Live(), after.status)
        assertEquals(listOf(t0 + config.untimedMaxMs), after.turns.map { it.atMs })
        // Another profile has its own (none yet).
        assertFalse(2 in stored)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `596 - a late game whose own board fails waits a moment, then reads scores unavailable, then its final`() = runTest {
        // Eastern 00:10: today's NBA board answers (nothing on it), yesterday's (where the late game is) fails.
        var yesterday: () -> ScoreboardResult = { ScoreboardResult(emptyList(), failed = true) }
        provider.respond = { feed -> if (feed == nba15) yesterday() else ScoreboardResult(emptyList()) }
        val rig = rig("2026-11-16T05:10:00Z")
        screen(rig.repo)
        val late = item("Indiana Pacers at Philadelphia 76ers", "Basketball", null)
        rig.hub.demand(DemandScope.LIVE_NOW, listOf(late))
        runCurrent()
        // No answer of its own: never judged by today's board alone.
        assertTrue(rig.status(late) is TruthStatus.Checking)
        // Its own board is not being asked successfully: no endless Checking, the usual moment then "scores unavailable".
        advanceTimeBy(config.checkingMaxMs); runCurrent()
        val waited = rig.hub.current().games.getValue(late.streamKey)
        assertEquals(TruthStatus.Probably.Live(), waited.status)
        assertEquals(WhyCode.SPINE_DOWN, waited.why)
        // Its board answers with the final: ESPN's word.
        yesterday = { ScoreboardResult(listOf(game(ScoreState.POST))) }
        advanceTimeBy(10 * MIN); runCurrent()
        assertEquals(TruthStatus.Confirmed.Final, rig.status(late))
        assertTrue(errors.isEmpty())
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
