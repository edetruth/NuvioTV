package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.seconds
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
import org.junit.Before
import org.junit.Test

/**
 * #867 and #863 review B1, through the product path: the real score repository and the split Live now, Home and the player
 * panel all read ([SportsLiveOtherStreams.split]), with the shared rule the app runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UnconfirmedClockWiringTest {

    @Before
    fun clearShared() {
        SportsLiveUnconfirmedCards.shared.clear()
        SportsLiveMatchedEvents.shared.clear()
    }

    @After
    fun clearAfter() = clearShared()

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    private val soccerAll = EspnLeagueMap.SOCCER_ALL

    private fun game(at: String = "2026-12-04T19:00:00Z", home: String = "Alavés", away: String = "Espanyol") = ScoreSnapshot(
        eventId = "$home-$at", league = soccerAll, leagueSlug = "esp.1", startMs = ms(at), state = ScoreState.POST,
        clockText = "FT", isFinal = true, home = team(home), away = team(away)
    )

    /** The add-on card as the 12-04 nightly saw it: live by its mark, no start, no genres (soccer inferred from its teams). */
    private fun card(title: String = "Alaves vs Espanyol", id: String = title) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = title, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null, releaseInfo = null,
            imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "c", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = "Soccer",
        startHasTimeOfDay = false, teams = SportsLiveTeams.parse(title), sportInferred = true
    )

    private class Provider(private val boards: Map<ScoreFeed, List<ScoreSnapshot>>) : ScoreProvider {
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult =
            ScoreboardResult(boards[ScoreFeed(league, date)].orEmpty())
        override suspend fun recentScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult? = null
        override suspend fun scheduleScoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult = scoreboard(league, date)
        override suspend fun teamList(league: EspnLeague): List<DirectoryTeam>? = null
    }

    private fun TestScope.repository(provider: Provider, base: Long) = LiveScoresRepository(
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
            directory.put(EspnLeague("soccer", "esp.1"), listOf("Alavés", "Espanyol", "Valencia", "Monaco").mapIndexed { i, name ->
                DirectoryTeam("$i", name, name, null, name, name, "https://example.invalid/i/$i.png")
            }, base)
        },
        followedLeagues = flowOf(emptyList()),
        watching = WatchingNow(),
        espnStarts = SportsLiveEspnStarts()
    ).also { repo -> backgroundScope.launch { repo.scores.collect {} } }

    /** The lists' split at [at] with the app's shared rule: (games, other streams). */
    private fun split(card: SportsLiveItem, at: Long) =
        SportsLiveOtherStreams.split(listOf(card), at, SportsLiveNoEspnGames(), SportsLiveMatchedEvents())

    @Test
    fun `867 before Eastern midnight the card is served ESPN's final (Just ended), never LIVE`() = runTest {
        // 21:49 Eastern on 12-04 (02:49Z on 12-05): the nightly's run, ESPN's final since 19:00Z (#751 serves it).
        val base = ms("2026-12-05T02:49:00Z")
        val alaves = card()
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(game()))), base)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertEquals(true, repo.scores.value[alaves.streamKey]?.isFinal)
    }

    @Test
    fun `867 after Eastern midnight yesterday's final still ends the LIVE label and shows no score`() = runTest {
        val base = ms("2026-12-05T06:30:00Z")
        val alaves = card()
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(game()))), base)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertNull(repo.scores.value[alaves.streamKey])
        assertEquals(listOf(alaves), split(alaves, base).second)
    }

    @Test
    fun `B3 a slot retitled for a new game takes its own kickoff, not the old listing's clock`() = runTest {
        // Yesterday the slot listed another pair; today it lists Alaves vs Espanyol and the scores answer before the lists.
        val base = ms("2026-12-05T06:30:00Z")
        val old = card(title = "Valencia vs Monaco", id = "slot-1")
        val alaves = card(id = "slot-1")
        split(old, base - 20 * 60 * 60_000L)
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(game()))), base)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertEquals(listOf(alaves), split(alaves, base).second)
    }

    @Test
    fun `B1 a card matched all evening is capped on the lists once the match lapses at Eastern midnight`() {
        val t0 = AlertFixtures.START
        val hour = 60 * AlertFixtures.MINUTE
        val alaves = card()
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val matched = SportsLiveMatchedEvents().apply { record(listOf(alaves.streamKey), AlertFixtures.live(1, 0), t0) }
        assertEquals(listOf(alaves), SportsLiveOtherStreams.split(listOf(alaves), t0, SportsLiveNoEspnGames(), matched, rule).first)
        assertEquals(listOf(alaves), SportsLiveOtherStreams.split(listOf(alaves), t0 + 2 * hour, SportsLiveNoEspnGames(), matched, rule).first)
        // Eastern midnight (t0 is 03:00 Eastern): the same store's match has lapsed.
        assertEquals(listOf(alaves), SportsLiveOtherStreams.split(listOf(alaves), t0 + 21 * hour, SportsLiveNoEspnGames(), matched, rule).second)
    }

    // --- #886: a match holds through ESPN's day or 2 hours, whichever is later ------------------------------------------

    /** The lists' split at [at] with one match store kept all night: true while [card] is listed as a game. */
    private fun listed(card: SportsLiveItem, at: Long, rule: SportsLiveUnconfirmedCards, matched: SportsLiveMatchedEvents) =
        SportsLiveOtherStreams.split(listOf(card), at, SportsLiveNoEspnGames(), matched, rule).first == listOf(card)

    @Test
    fun `886 one match store kept past Eastern midnight - the card moves to Other streams`() {
        val alaves = card()
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val matched = SportsLiveMatchedEvents()
        val evening = ms("2026-12-04T23:00:00Z")
        matched.record(listOf(alaves.streamKey), game(), evening)
        assertEquals(true, listed(alaves, evening, rule, matched))
        val midnight = ms("2026-12-05T05:00:00Z")
        assertEquals(true, listed(alaves, midnight - 1, rule, matched))
        assertEquals(false, listed(alaves, midnight, rule, matched))
    }

    @Test
    fun `886 confirmed 23-55 Eastern holds until 01-55, then lapses`() {
        val alaves = card()
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val matched = SportsLiveMatchedEvents()
        // First matched at 20:00 Eastern, confirmed again (the same game) at 23:55.
        matched.record(listOf(alaves.streamKey), game(), ms("2026-12-05T01:00:00Z"))
        assertEquals(true, listed(alaves, ms("2026-12-05T01:00:00Z"), rule, matched))
        matched.record(listOf(alaves.streamKey), game(), ms("2026-12-05T04:55:00Z"))
        val lapse = ms("2026-12-05T06:55:00Z")
        assertEquals(true, listed(alaves, lapse - 1, rule, matched))
        assertEquals(false, listed(alaves, lapse, rule, matched))
    }

    @Test
    fun `886 the lapse follows Eastern midnight on both DST nights`() {
        // A 25 h day (clocks back 2026-11-01) and a 23 h one (forward 2027-03-14): each matched at 01:00 Eastern.
        for ((at, midnight) in listOf("2026-11-01T05:00:00Z" to "2026-11-02T05:00:00Z", "2027-03-14T06:00:00Z" to "2027-03-15T04:00:00Z")) {
            val alaves = card()
            val rule = SportsLiveUnconfirmedCards(enabled = true)
            val matched = SportsLiveMatchedEvents().apply { record(listOf(alaves.streamKey), game(), ms(at)) }
            assertEquals(at, true, listed(alaves, ms(at), rule, matched))
            assertEquals(at, true, listed(alaves, ms(midnight) - 1, rule, matched))
            assertEquals(at, false, listed(alaves, ms(midnight), rule, matched))
        }
    }

    /** A game in play since 22:00 Eastern on 12-04, as ESPN's board of that day has it. */
    private fun inPlay() = game(at = "2026-12-05T03:00:00Z").copy(state = ScoreState.IN, isFinal = false, clockText = "80'")

    @Test
    fun `886 a game ESPN keeps confirming stays LIVE across midnight, past its cap`() = runTest(timeout = 10.seconds) {
        val base = ms("2026-12-05T04:00:00Z")
        val alaves = card().copy(sportInferred = false)
        val rule = SportsLiveUnconfirmedCards.shared
        val matched = SportsLiveMatchedEvents.shared
        rule.capped(alaves, base - 6 * 60 * 60_000L)
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(inPlay()))), base)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        // 23:00 to 02:30 Eastern: past the 2 hours the last match before midnight holds.
        repeat(21) { step ->
            assertEquals("${step * 10} min", true, listed(alaves, base + testScheduler.currentTime, rule, matched))
            advanceTimeBy(10 * 60_000L)
            runCurrent()
        }
        assertEquals(true, listed(alaves, base + testScheduler.currentTime, rule, matched))
    }

    @Test
    fun `886 ESPN matching a capped card moves changes once - the next poll does not`() = runTest(timeout = 10.seconds) {
        val base = ms("2026-12-05T04:00:00Z")
        val alaves = card().copy(sportInferred = false)
        val rule = SportsLiveUnconfirmedCards.shared
        val matched = SportsLiveMatchedEvents.shared
        rule.capped(alaves, base - 6 * 60 * 60_000L)
        assertEquals(false, listed(alaves, base, rule, matched))
        val before = rule.changes.value
        val repo = repository(Provider(mapOf(ScoreFeed(soccerAll, LocalDate.of(2026, 12, 4)) to listOf(inPlay()))), base)
        repo.track(LiveScoresRepository.SCREEN_SECTION, listOf(alaves))
        runCurrent()
        assertEquals(true, listed(alaves, base, rule, matched))
        assertEquals(before + 1, rule.changes.value)
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertEquals(before + 1, rule.changes.value)
    }
}
