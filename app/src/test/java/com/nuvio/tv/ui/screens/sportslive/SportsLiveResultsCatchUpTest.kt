package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.ScoreFeed
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SportsResults
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.seconds

/** #263 MD1 Catch Up (part A): Today's and Yesterday's finals load only while Catch Up is shown, never under Scores Off. */
class SportsLiveResultsCatchUpTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeProvider : ScoreProvider {
        val calls = mutableListOf<ScoreFeed>()
        var respond: (ScoreFeed) -> ScoreboardResult = { ScoreboardResult(emptyList()) }
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            val feed = ScoreFeed(league, date)
            calls += feed
            return respond(feed)
        }
    }

    private val provider = FakeProvider()
    /** The profile's Scores setting as the ViewModel reads it: nothing until it is read. */
    private val settingsRead = MutableSharedFlow<ScoreSettings>(replay = 1)
    private val followed = MutableStateFlow<List<FollowedTeam>>(emptyList())
    private val mySports = MutableStateFlow(MySports.decode(setOf("basketball")))
    private val prefs = mockk<SportsLivePreferencesDataStore> {
        every { scoreSettings } returns settingsRead
        every { followedTeams } returns followed
        every { mySports } returns this@SportsLiveResultsCatchUpTest.mySports
        every { spoilerProtection } returns flowOf(SpoilerProtection())
    }
    private val base = Instant.parse("2026-11-16T22:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 11, 16)
    private val yesterday = today.minusDays(1)
    private val nba = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val aFinal = nba.first { it.state == ScoreState.POST && it.isFinal }

    private fun TestScope.viewModel(): SportsLiveResultsViewModel {
        val repo = ResultsRepository(
            provider = provider,
            settings = MutableStateFlow(ScoreSettings()),
            followedTeams = followed,
            mySports = mySports,
            now = { base + testScheduler.currentTime },
            zone = { ZoneOffset.UTC }
        )
        return SportsLiveResultsViewModel(repo, prefs, mainDispatcherRule.dispatcher)
    }

    @Test
    fun `finals load only while Catch Up is shown, after the setting is read, never under Off`() = runTest(timeout = 30.seconds) {
        provider.respond = { feed ->
            val final = when (feed.date) {
                today -> aFinal.copy(eventId = "today", startMs = base - 4 * 60 * 60_000L)
                yesterday -> aFinal.copy(eventId = "yesterday", startMs = base - 26 * 60 * 60_000L)
                else -> null
            }
            // A game still in play is never a final.
            ScoreboardResult(listOfNotNull(final, final?.copy(eventId = "live-${feed.date}", state = ScoreState.IN, isFinal = false)))
        }
        val vm = viewModel()
        backgroundScope.launch { vm.catchUpFinals.collect {} }

        // Not shown: nothing loads.
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        assertEquals(0, provider.calls.size)

        // Shown, the setting not read yet: still nothing (fail closed).
        vm.setCatchUpActive(true)
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        assertEquals(0, provider.calls.size)

        // Setting read (Show): Today's and Yesterday's finals only.
        settingsRead.emit(ScoreSettings(mode = ScoresMode.SHOW))
        runCurrent()
        val finals = vm.catchUpFinals.value!!
        assertEquals(listOf("today"), finals[SportsResults.TODAY]?.map { it.eventId }?.distinct())
        assertEquals(listOf("yesterday"), finals[SportsResults.YESTERDAY]?.map { it.eventId }?.distinct())
        assertTrue(provider.calls.isNotEmpty())

        // Hidden again: nothing kept on screen, no new requests.
        vm.setCatchUpActive(false)
        runCurrent()
        assertNull(vm.catchUpFinals.value)
        val requests = provider.calls.size

        // Scores Off, shown: no finals and no ESPN requests.
        settingsRead.emit(ScoreSettings(mode = ScoresMode.OFF))
        vm.setCatchUpActive(true)
        runCurrent()
        assertEquals(emptyMap<Int, Any>(), vm.catchUpFinals.value)
        assertEquals(requests, provider.calls.size)

        vm.setCatchUpActive(false)
        vm.viewModelScope.cancel()
    }
}
