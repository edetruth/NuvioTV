package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #751: a live-listed add-on card with no start the app can read ("Barcelona vs Atletico Madrid", no sport word, its sport
 * inferred from its teams) was skipped every round once the feed budget was full (live.23 M4), never matched nor confirmed
 * unmatched, so it read "Probably live" for hours while Results showed ESPN's final (FT 2-1). Such a card now takes ESPN's
 * FINAL of (Eastern) today when it is the pair's sole meeting that day on every board loaded ([ScoreMatcher.soleFinalToday],
 * #749's rule), over the budget or not; yesterday's board is never read for it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SoleFinalTodayTest {

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private val soccerAll = EspnLeagueMap.SOCCER_ALL
    private val today = LocalDate.of(2026, 12, 2)
    private val yesterday = today.minusDays(1)

    /** ESPN's game: Barcelona 2-1 Atlético Madrid, 15:30 Eastern today, full time. */
    private fun game(
        at: String = "2026-12-02T20:30:00Z",
        id: String = "fcb",
        state: ScoreState = ScoreState.POST,
        home: String = "Barcelona",
        away: String = "Atlético Madrid",
        slug: String = "esp.1",
        league: EspnLeague = soccerAll
    ) = ScoreSnapshot(
        eventId = id, league = league, leagueSlug = slug, startMs = ms(at), state = state,
        clockText = if (state == ScoreState.POST) "FT" else null, isFinal = state == ScoreState.POST, home = team(home), away = team(away)
    )

    /** The add-on card: live by its mark, no start, no sport word (the lists infer soccer from its teams). */
    private fun card(title: String = "Barcelona vs Atletico Madrid", inferred: Boolean = true, start: String? = null) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$start", type = ContentType.UNKNOWN, rawType = "tv", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = start?.let(::ms), sport = "Soccer",
        startHasTimeOfDay = start != null, teams = SportsLiveTeams.parse(title), sportInferred = inferred
    )

    private fun timed(title: String, sport: String, at: String) = SportsLiveItem(
        meta = MetaPreview(
            id = "$title|$at", type = ContentType.UNKNOWN, rawType = "sport", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = listOf(sport)
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = ms(at), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(title)
    )

    // --- The rule ([ScoreMatcher.soleFinalToday]) -------------------------------------------------------------------------

    private val strict = ScoreMatcher(zone = { ZoneOffset.UTC }, minScore = ScoreMatcher.BOTH_STRONG)

    private fun sole(
        item: SportsLiveItem = card(),
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot> = among,
        // #749 B1: a loaded list holding the pair in the game's sport (the lists the card's sport was inferred from).
        held: List<EspnLeague> = listOf(EspnLeague("soccer", "esp.1")),
        loaded: (EspnLeague, LocalDate) -> Boolean = { _, _ -> true }
    ): String? = strict.soleFinalToday(ScoreCard.from(item)!!, among, slate, held, today, loaded)?.eventId

    @Test
    fun `today's final that is the pair's sole meeting is the card's`() {
        assertEquals("fcb", sole(among = listOf(game())))
        // A card whose sport is stated reads it the same way.
        assertEquals("fcb", sole(item = card(inferred = false), among = listOf(game())))
    }

    @Test
    fun `only a final - a game scheduled or in play, or a final ESPN does not call final, is none`() {
        assertNull(sole(among = listOf(game(state = ScoreState.PRE))))
        assertNull(sole(among = listOf(game(state = ScoreState.IN))))
        assertNull(sole(among = listOf(game().copy(isFinal = false))))
    }

    @Test
    fun `two meetings that day give no final`() {
        val men = game()
        val women = game(id = "w", at = "2026-12-02T12:00:00Z", state = ScoreState.POST, home = "Barcelona Women", away = "Atlético Madrid Women", slug = "esp.w.1")
        assertNull(sole(among = listOf(men), slate = listOf(men, women)))
        // Two finals of the pair today on the card's own boards.
        val again = game(id = "again", at = "2026-12-02T23:00:00Z")
        assertNull(sole(among = listOf(men, again)))
        // A second meeting in another sport that day.
        val hoops = game(id = "hoops", at = "2026-12-02T23:30:00Z", state = ScoreState.PRE, league = EspnLeague("basketball", "example"), slug = "example")
        assertNull(sole(among = listOf(men), slate = listOf(men, hoops)))
    }

    @Test
    fun `yesterday's final is never today's card's`() {
        assertNull(sole(among = listOf(game(at = "2026-12-01T20:30:00Z"))))
        // 23:30 Eastern last night (04:30Z today) is yesterday's ESPN day.
        assertNull(sole(among = listOf(game(at = "2026-12-02T04:30:00Z"))))
    }

    @Test
    fun `fails closed - the soccer slate or a held league not loaded for today gives none`() {
        assertNull(sole(among = listOf(game()), loaded = { league, _ -> league != soccerAll }))
        assertNull(sole(among = listOf(game()), loaded = { _, day -> day != today }))
        val basketball = EspnLeague("basketball", "example")
        assertNull(sole(among = listOf(game()), held = listOf(basketball), loaded = { league, _ -> league != basketball }))
    }

    @Test
    fun `never a women's-feed game for a plain card, never a card with a start`() {
        val nwsl = game(league = EspnLeagueMap.NWSL, slug = "usa.nwsl", home = "Portland Thorns", away = "Seattle Reign")
        assertNull(sole(item = card(title = "Portland Thorns vs Seattle Reign"), among = listOf(nwsl)))
        assertNull(sole(item = card(start = "2026-12-02T20:30:00Z"), among = listOf(game())))
    }

    // --- The repository: over the budget, and not ------------------------------------------------------------------------

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>) : ScoreProvider {
        val calls = ArrayList<ScoreFeed>()
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            calls += ScoreFeed(league, date)
            return ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        }
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    /** 18:00 Eastern on the day of the game, two and a half hours after kick-off. */
    private val base = ms("2026-12-02T23:00:00Z")

    private fun TestScope.repository(provider: Provider, clubs: List<String> = emptyList()) = LiveScoresRepository(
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
            // #749 B1: the list that holds the pair (the card's sport is inferred from it).
            directory.put(EspnLeague("soccer", "esp.1"), listOf("Barcelona", "Atlético Madrid").mapIndexed { i, name ->
                DirectoryTeam("$i", name, name, null, name, name, "https://example.invalid/i/$i.png")
            }, base)
            directory.putOtherSportClubs(clubs, base)
        },
        followedLeagues = flowOf(emptyList()),
        watching = WatchingNow(),
        espnStarts = SportsLiveEspnStarts()
    ).also { repo -> backgroundScope.launch { repo.scores.collect {} } }

    /**
     * A busy evening (live-listed games claim the budget first, in track order): a soccer game today (its board is soccer-all today) and NBA games on later days fill every slot of
     * the budget, so the card's yesterday board never fits.
     */
    private val fillers = listOf(timed("Example Rovers vs Example City", "Soccer", "2026-12-02T20:00:00Z")) +
        (1 until LiveScoresRepository.MAX_FEEDS).map { day ->
            timed("Team$day A vs Team$day B", "NBA", "${today.plusDays(day.toLong())}T18:00:00Z")
        }

    private val rovers = game(id = "rovers", at = "2026-12-02T20:00:00Z", home = "Example Rovers", away = "Example City", slug = "eng.2")

    @Test
    fun `the Barcelona card over a full budget shows ESPN's final, never yesterday's board`() = runTest {
        val provider = Provider(mapOf(ScoreFeed(soccerAll, today) to listOf(rovers, game())))
        val repo = repository(provider)
        val barca = card()
        repo.track(LiveScoresRepository.SCREEN_SECTION, fillers + barca)
        runCurrent()
        // Its yesterday board never fitted (the live.23 M4 case), today's was polled for the other soccer card.
        assertTrue(ScoreFeed(soccerAll, yesterday) !in provider.calls)
        val shown = repo.scores.value[barca.streamKey]
        assertEquals("fcb", shown?.eventId)
        assertEquals(ScoreState.POST, shown?.state)
        assertTrue(shown!!.isFinal)
        assertTrue(barca.streamKey !in repo.unmatched.value)
    }

    @Test
    fun `over a full budget two meetings that day give no final, nor a no-match`() = runTest {
        val women = game(id = "w", at = "2026-12-02T12:00:00Z", home = "Barcelona Women", away = "Atlético Madrid Women", slug = "esp.w.1")
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, today) to listOf(rovers, game(), women))))
        val barca = card()
        repo.track(LiveScoresRepository.SCREEN_SECTION, fillers + barca)
        runCurrent()
        assertNull(repo.scores.value[barca.streamKey])
        // Still never confirmed unmatched on boards it was only partly asked on (M4); the truth pass's wait ends it (#751).
        assertTrue(barca.streamKey !in repo.unmatched.value)
    }

    @Test
    fun `with room in the budget the same card shows the same final`() = runTest {
        val provider = Provider(mapOf(ScoreFeed(soccerAll, today) to listOf(game())))
        val repo = repository(provider)
        val barca = card()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(barca))
        runCurrent()
        assertTrue(ScoreFeed(soccerAll, yesterday) in provider.calls)
        assertEquals("fcb", repo.scores.value[barca.streamKey]?.eventId)
    }

    @Test
    fun `last night's final alone is never the card's, it stays unmatched`() = runTest {
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, yesterday) to listOf(game(at = "2026-12-01T20:30:00Z")))))
        val barca = card()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(barca))
        runCurrent()
        assertNull(repo.scores.value[barca.streamKey])
        assertTrue(barca.streamKey in repo.unmatched.value)
    }

    @Test
    fun `769 a pair that also plays another sport takes no final`() = runTest {
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, today) to listOf(game()))), listOf("Barcelona", "Atletico Madrid"))
        val barca = card()
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(barca))
        runCurrent()
        assertNull(repo.scores.value[barca.streamKey])
    }
}
