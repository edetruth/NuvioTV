package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.core.sportslive.truth.TruthInputs
import com.nuvio.tv.core.sportslive.truth.TruthMemory
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.scoreboardGroupOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
 * #659, the simpler design (owner 2026-11-30): a card that names no sport (no feed of its own, #206), listed LIVE hours before
 * the kick-off ESPN has for it (a source's clock ~5-6 h early), is shown as ESPN has its game on each refresh: while ESPN has
 * it scheduled, its start and the Starting soon group; LIVE once ESPN says in play. Nothing is kept: no start goes to
 * [SportsLiveEspnStarts], the card is not moved between tabs, so alerts, tracking and game keys are as listed. When the game
 * ESPN has may not be the card's (a women's or youth competition, another sport, two nations, a missing board), the card
 * stays as listed (classic LIVE, ESPN-first Probably live).
 *
 * Data: nightly accuracy run 2026-11-29 09:17Z, the same run's ESPN soccer/all board (real listings redacted), and the TV
 * report of 2026-11-30 ("México vs Argentina", ESPN's Mexico U17 v Argentina U17 at 15:00Z).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UnroutedLaterStartTest {

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>, private val failing: Set<ScoreFeed> = emptySet()) : ScoreProvider {
        val calls = mutableListOf<ScoreFeed>()
        /** Every fetch from now on fails (ESPN down or slow). */
        var down = false
        val failures = mutableListOf<ScoreFeed>()
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            calls += ScoreFeed(league, date)
            if (down || ScoreFeed(league, date) in failing) {
                failures += ScoreFeed(league, date)
                return ScoreboardResult(emptyList(), failed = true)
            }
            return ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        }
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    private val day = LocalDate.of(2026, 11, 29)
    private val soccerAll = EspnFixtures.events(NIGHTLY_20261129, EspnLeagueMap.SOCCER_ALL)
    private val base = Instant.parse("2026-11-29T09:17:08Z").toEpochMilli()
    private val starts = SportsLiveEspnStarts()

    @After
    fun tearDown() = SportsLiveEspnStarts.shared.clear()

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = "live-now-tv", name = "Live Now - TV")
    private val claimed = ClaimedCatalog(
        Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null, baseUrl = "https://example.invalid",
            catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        ),
        catalog, "a_tv_live-now-tv", SportsLiveKind.EVENTS
    )

    // The source's listings as loaded at the run (ids, broadcaster and source lines redacted).
    private fun listing(id: String, name: String, releaseInfo: String, released: String, genre: String, sport: String, at: Long = base) =
        SportsLiveItemBucketer.describe(
            MetaPreview(
                id = id, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null, posterShape = PosterShape.LANDSCAPE,
                background = null, logo = null, description = "$sport\n🔴 Live now\nKickoff: $releaseInfo",
                releaseInfo = releaseInfo, imdbRating = null, genres = listOf(genre), released = released
            ),
            claimed, at
        )

    private val simba = listing("simba", "🔴 LIVE: | Simba vs Orlando Pirates", "Nov 29, 02:00", "2026-11-29T08:00:00.000Z", "🏅 Other Sports", "Other Sports")
    private val maniema = listing("maniema", "🔴 LIVE: | Maniema Union vs Singida Black Stars", "Nov 29, 02:00", "2026-11-29T08:00:05.000Z", "🏅 Other Sports", "Other Sports")
    private val auxerre = listing("auxerre", "🔴 LIVE: | Auxerre vs Olympique Marseille", "Nov 29, 03:00", "2026-11-29T09:00:00.000Z", "🏅 Other Sports", "Other Sports")
    // A routed copy of the same source: its soccer/all board is the one the no-sport cards read.
    private val valencia = listing("valencia", "🔴 LIVE: Valencia vs Osasuna", "Nov 29, 01:50", "2026-11-29T07:50:00.000Z", "⚽ Soccer", "Soccer")

    private fun TestScope.repository(
        boards: Map<ScoreFeed, List<ScoreSnapshot>>,
        settings: ScoreSettings = ScoreSettings(),
        logos: TeamLogoBook = TeamLogoBook(),
        at: Long = base,
        failing: Set<ScoreFeed> = emptySet()
    ): Pair<LiveScoresRepository, Provider> {
        val provider = Provider(boards, failing)
        val repo = LiveScoresRepository(
            provider = provider,
            settings = MutableStateFlow(settings),
            mySports = MutableStateFlow(MySports.DEFAULT),
            scope = backgroundScope,
            now = { at + testScheduler.currentTime },
            zone = { ZoneOffset.UTC },
            jitter = { 0L },
            logoFile = null,
            prefetch = {},
            io = EmptyCoroutineContext,
            health = EspnFeedHealth { at + testScheduler.currentTime },
            notifyOutage = {},
            logos = logos,
            followedLeagues = flowOf(emptyList()),
            watching = WatchingNow(),
            espnStarts = starts
        )
        backgroundScope.launch { repo.scores.collect {} }
        return repo to provider
    }

    private fun soccerBoard(events: List<ScoreSnapshot> = soccerAll, on: LocalDate = day) = mapOf(ScoreFeed(EspnLeagueMap.SOCCER_ALL, on) to events)

    private fun team(name: String) = ScoreTeam(name.lowercase(), null, name, name, name, null, null, null, emptyList())
    private val simbaGame get() = soccerAll.single { it.eventId == SIMBA }

    /** The classic Live now's status and group of [item] from what the repository serves. */
    private fun classic(repo: LiveScoresRepository, item: SportsLiveItem, nowMs: Long): Pair<GameStatus, ScoreboardGroup> {
        val status = GameStatus.of(item, repo.scores.value[item.streamKey], null, nowMs)
        return status to scoreboardGroupOf(status, item)
    }

    /** The ESPN-first list's status and lane of [item]: the truth pass over what the repository serves and attaches. */
    private fun espnFirst(repo: LiveScoresRepository, item: SportsLiveItem, nowMs: Long): Pair<GameStatus, ScoreboardGroup> {
        val inputs = TruthInputs(
            profileId = 1, rows = listOf(item), served = repo.spineStatus.value, attachments = repo.attachments.value,
            untagged = setOfNotNull(item.streamKey.takeIf { SportsLiveUnidentified.isUntagged(item) })
        )
        val game = SportsLiveTruth.compute(inputs, TruthMemory(), SportsLiveTruthConfig.DEFAULT, nowMs).snapshot.games[item.streamKey]
            ?: throw AssertionError("no game for ${item.streamKey}")
        val status = GameStatus.of(game, nowMs)
        return status to scoreboardGroupOf(status, item)
    }

    private fun assertAsListed(repo: LiveScoresRepository, item: SportsLiveItem, nowMs: Long) {
        assertNull(item.meta.name, repo.scores.value[item.streamKey])
        // MD3 (#1219): the classic list reads an unmatched listed game as the ESPN-first one does: Probably live, never LIVE.
        val (classicStatus, classicGroup) = classic(repo, item, nowMs)
        assertTrue("${item.meta.name}: $classicStatus", classicStatus is GameStatus.ProbablyLive)
        assertEquals(item.meta.name, ScoreboardGroup.PROBABLY_LIVE, classicGroup)
        val (status, lane) = espnFirst(repo, item, nowMs)
        assertTrue("${item.meta.name}: $status", status is GameStatus.ProbablyLive)
        assertEquals(item.meta.name, ScoreboardGroup.PROBABLY_LIVE, lane)
    }

    @Test
    fun `the real listings are live, name no sport and route to no feed`() {
        for (card in listOf(simba, maniema, auxerre)) {
            assertTrue(card.meta.name, card.isLive)
            assertTrue(card.meta.name, EspnLeagueMap.leaguesFor(card).isEmpty())
            assertTrue(card.meta.name, card.teams != null)
        }
        assertEquals(listOf(EspnLeagueMap.SOCCER_ALL), EspnLeagueMap.leaguesFor(valencia))
    }

    @Test
    fun `no-sport cards listed live hours early show ESPN's start under Starting soon, classic and ESPN-first, nothing kept`() = runTest {
        val (repo, provider) = repository(soccerBoard())
        val cards = listOf(valencia, simba, maniema, auxerre)
        repo.track(LiveScoresRepository.SCREEN_SECTION, cards)
        runCurrent()
        val now = base + testScheduler.currentTime
        val espn = mapOf(simba to "2026-11-29T13:00:00Z", maniema to "2026-11-29T13:00:00Z", auxerre to "2026-11-29T14:00:00Z")
        for ((card, kickoff) in espn) {
            val name = card.meta.name
            assertEquals(name, ScoreState.PRE, repo.scores.value[card.streamKey]?.state)
            val (status, group) = classic(repo, card, now)
            assertEquals(name, GameStatus.Upcoming(ms(kickoff), hasTimeOfDay = true), status)
            assertEquals(name, ScoreboardGroup.STARTING_SOON, group)
            val (truth, lane) = espnFirst(repo, card, now)
            assertEquals(name, GameStatus.Upcoming(ms(kickoff), hasTimeOfDay = true), truth)
            assertEquals(name, ScoreboardGroup.STARTING_SOON, lane)
            // Nothing kept: no ESPN start for the card, so every list buckets it as listed (it stays on Live now, tracked).
            assertNull(name, starts.startOf(card.streamKey, now))
            assertNull(name, SportsLiveEspnStarts.shared.startOf(card.streamKey, now))
        }
        val live = SportsLiveItemBucketer.bucketTab(listOf(simba, maniema, auxerre), SportsLiveTab.LIVE_NOW, now, listOf("a"))
        assertEquals(3, live.size)
        // Only soccer/all is asked: the routed card's, and the no-sport cards' own days.
        assertTrue(provider.calls.all { it.league == EspnLeagueMap.SOCCER_ALL })
    }

    @Test
    fun `once ESPN has the slipped game in play or final the card is shown as listed, no score, classic and ESPN-first (719)`() = runTest {
        // #719 (owner 2026-12-02): a slip is a start hint only; the card's own game may be another sport ESPN does not cover.
        for (state in listOf(ScoreState.IN, ScoreState.POST)) {
            val at = ms("2026-11-29T13:05:00Z")
            val played = soccerAll.map {
                if (it.eventId == SIMBA) it.copy(state = state, clockText = "5'", home = it.home.copy(score = 2), away = it.away.copy(score = 1)) else it
            }
            val (repo, _) = repository(soccerBoard(played), at = at)
            repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, simba))
            runCurrent()
            val now = at + testScheduler.currentTime
            // As listed: no score and classic Probably live by its listing (MD3, never a red LIVE); ESPN-first by its listing
            // alone (5 h after its listed start that may read Probably live or an estimated end), never ESPN's game, start or score.
            assertNull(repo.scores.value[simba.streamKey])
            assertEquals(GameStatus.ProbablyLive(simba.startMs?.takeIf { simba.startHasTimeOfDay }), classic(repo, simba, now).first)
            assertEquals(ScoreboardGroup.PROBABLY_LIVE, classic(repo, simba, now).second)
            val (truth, _) = espnFirst(repo, simba, now)
            val fromEspn = (truth is GameStatus.Live && truth.event != null) || truth is GameStatus.Final ||
                (truth is GameStatus.JustEnded && truth.ended.event != null) || truth is GameStatus.Upcoming || truth is GameStatus.StartingSoon
            assertTrue("$state: $truth", !fromEspn)
            assertNull(starts.startOf(simba.streamKey, now))
            repo.untrack(LiveScoresRepository.SCREEN_SECTION)
        }
    }

    @Test
    fun `a two-sport derby listed live with no sport never reads the later football game's score (719)`() = runTest {
        // The basketball derby is live at 08:00 (a league ESPN does not serve); the same clubs play football at 13:00.
        val listedAt = ms("2026-11-29T08:00:00Z")
        val football = simbaGame
        // Before kick-off: the later game's start only (as #659).
        run {
            val (repo, _) = repository(soccerBoard())
            repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(simba))
            runCurrent()
            val now = base + testScheduler.currentTime
            assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
            assertEquals(ScoreboardGroup.STARTING_SOON, classic(repo, simba, now).second)
            repo.untrack(LiveScoresRepository.SCREEN_SECTION)
        }
        // From kick-off: never the football score or LIVE clock.
        val inPlay = soccerAll.map { if (it.eventId == football.eventId) it.copy(state = ScoreState.IN, home = it.home.copy(score = 3), away = it.away.copy(score = 0)) else it }
        val (repo, _) = repository(soccerBoard(inPlay), at = (football.startMs ?: listedAt) + 60_000L)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(simba))
        runCurrent()
        assertNull(repo.scores.value[simba.streamKey])
    }

    @Test
    fun `a no-sport card alone asks for soccer-all on its own days itself and shows ESPN's start`() = runTest {
        val (repo, provider) = repository(soccerBoard())
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(simba))
        runCurrent()
        assertEquals(setOf(ScoreFeed(EspnLeagueMap.SOCCER_ALL, day)), provider.calls.toSet())
        val now = base + testScheduler.currentTime
        assertEquals(ScoreboardGroup.STARTING_SOON, classic(repo, simba, now).second)
        assertEquals(ScoreboardGroup.STARTING_SOON, espnFirst(repo, simba, now).second)
    }

    @Test
    fun `the row stays on ESPN's start when the other card whose board it shared leaves, section and Home (verifier flip case)`() = runTest {
        val (repo, _) = repository(soccerBoard())
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, simba))
        runCurrent()
        assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
        // The routed card leaves the tracked set (its game ended, or Home lists only the no-sport card).
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(simba))
        runCurrent()
        val now = base + testScheduler.currentTime
        assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
        assertEquals(ScoreboardGroup.STARTING_SOON, classic(repo, simba, now).second)
        repo.untrack(LiveScoresRepository.SCREEN_SECTION)
        repo.track(LiveScoresRepository.SCREEN_HOME, listOf(simba))
        runCurrent()
        assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
        assertEquals(ScoreboardGroup.STARTING_SOON, espnFirst(repo, simba, base + testScheduler.currentTime).second)
    }

    @Test
    fun `the TV card Mexico vs Argentina stays as listed while ESPN's only such game is the under-17 one`() = runTest {
        // TV 2026-11-30 (#659 comment): "México vs Argentina" listed live at 08:45Z (its stream's title said 08:45 CST, so
        // the clock was ~6 h early); ESPN's one such game Mexico U17 v Argentina U17 at 15:00Z, scheduled. A senior side never
        // stands for a youth one, and two nations naming no sport could be any sport: shown as listed (#666 for youth names).
        val at = ms("2026-11-30T09:21:00Z")
        val tvDay = LocalDate.of(2026, 11, 30)
        val u17 = simbaGame.copy(
            eventId = "401937026", leagueSlug = "fifa.world.u17", leagueName = "FIFA U-17 World Cup", startMs = ms("2026-11-30T15:00:00Z"),
            home = ScoreTeam("mex", "MEX", "Mexico U17", "Mexico U17", "Mexico U17", "Mexico U17", null, null, emptyList()),
            away = ScoreTeam("arg", "ARG", "Argentina U17", "Argentina U17", "Argentina U17", "Argentina U17", null, null, emptyList())
        )
        val mexico = listing("mexico", "🔴 LIVE: | México vs Argentina", "Nov 30, 02:45", "2026-11-30T08:45:00.000Z", "🏅 Other Sports", "Other Sports", at)
        val routed = listing("routed", "🔴 LIVE: Valencia vs Osasuna", "Nov 30, 02:00", "2026-11-30T08:00:00.000Z", "⚽ Soccer", "Soccer", at)
        assertTrue(mexico.isLive)
        val (repo, _) = repository(soccerBoard(listOf(u17), tvDay), at = at)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(routed, mexico))
        runCurrent()
        assertAsListed(repo, mexico, at + testScheduler.currentTime)
    }

    @Test
    fun `a women's competition named in any language leaves the card as listed (uncertain league)`() = runTest {
        // Round-2 review B2a: names the women's marker check misses, the clubs written as the men's; soccer/all, scheduled later.
        val barca = listing("barca", "🔴 LIVE: | Barcelona vs Sevilla", "Nov 29, 02:00", "2026-11-29T08:00:00.000Z", "🏅 Other Sports", "Other Sports")
        for (competition in listOf("Vrouwen Eredivisie", "KNVB Beker Vrouwen", "Frauen-Bundesliga", "Serie A Femminile", "NWSL", "Liga F", "Damallsvenskan", null)) {
            val game = simbaGame.copy(eventId = "w-$competition", leagueSlug = "all", leagueName = competition, home = team("Barcelona"), away = team("Sevilla"))
            val (repo, _) = repository(soccerBoard(soccerAll + game))
            repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, barca))
            runCurrent()
            assertNull(competition, repo.scores.value[barca.streamKey])
            assertAsListed(repo, barca, base + testScheduler.currentTime)
            repo.untrack(LiveScoresRepository.SCREEN_SECTION)
        }
    }

    @Test
    fun `a live card that names a sport ESPN has no feed for is never given a game of the same names`() = runTest {
        // A handball game of the same two clubs, live by its listing: the soccer game later that day is not its game.
        val handball = listing("handball", "🔴 LIVE: | Simba vs Orlando Pirates", "Nov 29, 02:00", "2026-11-29T08:00:00.000Z", "🤾 Handball", "Handball")
        assertTrue(EspnLeagueMap.leaguesFor(handball).isEmpty())
        val (repo, _) = repository(soccerBoard())
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, handball))
        runCurrent()
        assertNull(repo.scores.value[handball.streamKey])
    }

    @Test
    fun `the pair's game on another sport's board leaves the card as listed`() = runTest {
        val lakers = listing("lakers", "🔴 LIVE: Lakers vs Celtics", "Nov 29, 03:00", "2026-11-29T09:00:00.000Z", "🏀 Basketball", "Basketball")
        assertTrue(EspnLeagueMap.NBA in EspnLeagueMap.leaguesFor(lakers))
        val hoops = listOf(
            simbaGame.copy(eventId = "b-lal", league = EspnLeagueMap.NBA, leagueSlug = "nba", leagueName = "NBA", state = ScoreState.IN,
                startMs = ms("2026-11-29T09:00:00Z"), home = team("Los Angeles Lakers"), away = team("Boston Celtics")),
            simbaGame.copy(eventId = "b-simba", league = EspnLeagueMap.NBA, leagueSlug = "nba", leagueName = "NBA", state = ScoreState.IN,
                startMs = ms("2026-11-29T08:00:00Z"))
        )
        val (repo, _) = repository(soccerBoard() + (ScoreFeed(EspnLeagueMap.NBA, day) to hoops))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, lakers, simba))
        runCurrent()
        // Two meetings of the same names: neither is told to be the card's.
        assertAsListed(repo, simba, base + testScheduler.currentTime)
    }

    @Test
    fun `B2 a Handball card whose clubs a soccer list holds never takes the soccer game near its start`() = runTest {
        // Review l32-720 B2: a stated sport ESPN has no feed for must never fall back to the team lists' sport (+-3 h).
        val handball = listing("hb", "🔴 LIVE: | Simba vs Orlando Pirates", "Nov 29, 06:30", "2026-11-29T12:30:00.000Z", "🤾 Handball", "Handball")
        val directory = TeamDirectory().apply {
            put(EspnLeague("soccer", "caf.champions"), listOf(
                DirectoryTeam("s", "Simba SC", "Simba", null, null, null, ""), DirectoryTeam("o", "Orlando Pirates", "Orlando Pirates", null, null, null, "")
            ), 0L)
        }
        val (repo, _) = repository(soccerBoard(), logos = TeamLogoBook(directory = directory))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, handball))
        runCurrent()
        assertNull(repo.scores.value[handball.streamKey])
    }

    @Test
    fun `a no-sport national pair stays as listed, its sport unknown`() = runTest {
        val england = listing("england", "🔴 LIVE: | England vs France", "Nov 29, 02:00", "2026-11-29T08:00:00.000Z", "🏅 Other Sports", "Other Sports")
        val soccer = simbaGame.copy(eventId = "eng-fra", home = team("England"), away = team("France"))
        val (repo, _) = repository(soccerBoard(soccerAll + soccer))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, england))
        runCurrent()
        assertAsListed(repo, england, base + testScheduler.currentTime)
    }

    @Test
    fun `a failed fetch of the card's own board keeps ESPN's start, an outage past the limit shows it as listed, no flip back`() = runTest {
        val (repo, provider) = repository(soccerBoard())
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(simba))
        runCurrent()
        assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
        val lastGood = base + testScheduler.currentTime
        provider.down = true
        // Up to the first failed fetch of its board.
        var steps = 0
        while (provider.failures.isEmpty() && steps++ < 2 * 60 * 6) advanceTimeBy(10_000L).also { runCurrent() }
        assertTrue("no fetch was tried", provider.failures.isNotEmpty())
        // One failed (or slow) fetch: the row stays on ESPN's start, classic and ESPN-first.
        val now = base + testScheduler.currentTime
        assertEquals(ScoreState.PRE, repo.scores.value[simba.streamKey]?.state)
        assertEquals(ScoreboardGroup.STARTING_SOON, classic(repo, simba, now).second)
        assertEquals(ScoreboardGroup.STARTING_SOON, espnFirst(repo, simba, now).second)
        // The outage goes on: once the row shows as listed it stays so (no flip back), and it does by the limit at the latest.
        var asListed = false
        while (base + testScheduler.currentTime < lastGood + LiveScoresRepository.SLIP_STALE_MS + 30 * 60_000L) {
            advanceTimeBy(30_000L)
            runCurrent()
            val served = repo.scores.value[simba.streamKey]
            if (served == null) asListed = true
            else assertTrue("flipped back to ESPN's start after showing as listed", !asListed && served.state == ScoreState.PRE)
            if (base + testScheduler.currentTime > lastGood + LiveScoresRepository.SLIP_STALE_MS + 60_000L) {
                assertTrue("still on ESPN's start past the limit", asListed)
            }
        }
        assertAsListed(repo, simba, base + testScheduler.currentTime)
        repo.untrack(LiveScoresRepository.SCREEN_SECTION)
    }

    @Test
    fun `a late-night no-sport card asks for yesterday's board too and stays as listed while it fails`() = runTest {
        // Listed live at 01:00 Eastern: its game may be on yesterday's Eastern board; today's has the pair's game 7 h later.
        val lateNight = listing("late", "🔴 LIVE: | Simba vs Orlando Pirates", "Nov 29, 00:00", "2026-11-29T06:00:00.000Z", "🏅 Other Sports", "Other Sports")
        val yesterday = ScoreFeed(EspnLeagueMap.SOCCER_ALL, day.minusDays(1))
        val (repo, provider) = repository(soccerBoard(), failing = setOf(yesterday))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(lateNight))
        runCurrent()
        assertTrue(provider.calls.toString(), yesterday in provider.calls)
        assertAsListed(repo, lateNight, base + testScheduler.currentTime)
        // Yesterday's board answered without the pair: today's game is its own (the clock slipped).
        val (answered, _) = repository(soccerBoard())
        answered.track(LiveScoresRepository.SCREEN_SECTION, listOf(lateNight))
        runCurrent()
        assertEquals(SIMBA, answered.scores.value[lateNight.streamKey]?.eventId)
    }

    @Test
    fun `a game more than 14 h after the listed start is another day's, not a slipped clock`() = runTest {
        val tomorrow = soccerAll.map { if (it.eventId == SIMBA) it.copy(startMs = ms("2026-11-29T23:30:00Z")) else it }
        val (repo, _) = repository(soccerBoard(tomorrow))
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, simba))
        runCurrent()
        assertAsListed(repo, simba, base + testScheduler.currentTime)
    }

    @Test
    fun `a card not listed live is never given a later game this way`() = runTest {
        val upcoming = listing("simba-up", "Simba vs Orlando Pirates", "Nov 29, 02:00", "2026-11-29T08:00:00.000Z", "🏅 Other Sports", "Other Sports")
            .copy(isLive = false)
        val (repo, _) = repository(soccerBoard())
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, upcoming))
        runCurrent()
        assertNull(repo.scores.value[upcoming.streamKey])
    }

    @Test
    fun `the competition check reads women's and youth names in several languages and keeps the men's`() {
        for (name in listOf("Vrouwen Eredivisie", "Frauen-Bundesliga", "Serie A Femminile", "Liga MX Femenil", "Division 1 Féminine", "NWSL",
            "Liga F", "Damallsvenskan", "Women's Super League", "UEFA Youth League", "Campionato Primavera 1", "FIFA U-17 World Cup")) {
            assertTrue(name, ScoreMatcher.uncertainCompetition(simbaGame.copy(leagueSlug = "all", leagueName = name)))
        }
        for (name in listOf("LALIGA", "Ligue 1", "Eredivisie", "CAF Champions League", "Serie A", "Bundesliga")) {
            assertTrue(name, !ScoreMatcher.uncertainCompetition(simbaGame.copy(leagueSlug = "all", leagueName = name)))
        }
        // The mixed board with no competition named: can't tell.
        assertTrue(ScoreMatcher.uncertainCompetition(simbaGame.copy(leagueSlug = "all", leagueName = null)))
    }

    private companion object {
        /** soccer/all on 2026-11-29 from the nightly run at 09:17Z, trimmed to five games (broadcasts, venues, team links dropped). */
        const val NIGHTLY_20261129 = "espn_soccer_all_nightly_20261129.json"
        const val SIMBA = "401932161"
    }

    @Test
    fun `769 a pair that also plays another sport is never given a later game's start`() = runTest {
        val logos = TeamLogoBook().apply { directory.putOtherSportClubs(listOf("Simba", "Orlando Pirates"), base) }
        val (repo, _) = repository(soccerBoard(), logos = logos)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(valencia, simba, maniema))
        runCurrent()
        assertNull(repo.scores.value[simba.streamKey])
        assertEquals(ScoreState.PRE, repo.scores.value[maniema.streamKey]?.state)
    }
}
