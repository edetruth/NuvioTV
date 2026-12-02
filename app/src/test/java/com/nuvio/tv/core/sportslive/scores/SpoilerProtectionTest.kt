package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveFullTimeToasts
import com.nuvio.tv.core.sportslive.SportsLivePlayedTime
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.MINUTE
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.START
import com.nuvio.tv.core.sportslive.alerts.AlertGame
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlert
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertEngine
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSettings
import com.nuvio.tv.core.sportslive.alerts.SportsLiveWatching
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.home.SportsLiveHomeRow
import com.nuvio.tv.ui.screens.sportslive.ResultSpoilerReveal
import com.nuvio.tv.ui.screens.sportslive.SportsLiveResultsUiState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerProtectionTest {

    private val strings = ScoreChipStrings(
        score = "%1\$d–%2\$d", live = "%1\$s · %2\$s", final = "%1\$s %2\$s",
        finalNote = "Final", postponed = "Postponed", hidden = "Score hidden"
    )
    private val card = AlertFixtures.item()
    private val final = AlertFixtures.final(101, 99)
    private val live = AlertFixtures.live(60, 58)
    private val now = START + 3 * 60 * MINUTE
    private val saved = SpoilerProtection(games = SpoilerProtection.saved(emptyList(), final, now), nowMs = now)

    @Test
    fun `a protected game hides its score on every surface`() {
        // Unprotected, every surface shows it (the fixture matches the card).
        assertTrue(ScoreChips.of(card, final, ScoresMode.SHOW, revealed = false) is ScoreChip.Final)

        val protectedFinal = saved.stamp(final)
        val protectedLive = saved.stamp(live)
        assertTrue(protectedFinal.spoilerProtected && protectedLive.spoilerProtected)

        // Live Now, Upcoming and the in-player panel: the chip, even with a focus reveal.
        assertEquals(ScoreChip.Hidden, ScoreChips.of(card, protectedFinal, ScoresMode.SHOW, revealed = true))
        assertEquals(ScoreChip.Hidden, ScoreChips.of(card, protectedLive, ScoresMode.HIDE_UNTIL_FOCUSED, revealed = true))
        // The details pane and the situation line follow the chip.
        assertEquals(ScoreDetails.Hidden, ScoreDetailsBuilder.of(card, protectedFinal, ScoresMode.SHOW, revealed = true))
        assertNull(GameSituations.of(card, protectedLive, ScoresMode.SHOW, revealed = true))
        // Home's Live now row.
        val labels = SportsLiveHomeRow.scoreLabels(listOf(card), mapOf(card.streamKey to protectedFinal), ScoresMode.SHOW, strings, "● %1\$s")
        assertEquals(mapOf(card.streamKey to "Score hidden"), labels)
        // Results (and the Game page it opens: not revealed).
        val row = ResultRow(final, followed = false, note = FinalNote.FT)
        assertFalse(SportsLiveResultsUiState(mode = ScoresMode.SHOW, revealed = setOf(final.eventId), protection = saved).showsScore(row))
        assertTrue(SportsLiveResultsUiState(mode = ScoresMode.SHOW).showsScore(row))
        assertFalse(ResultSpoilerReveal.showsScore(ScoresMode.SHOW, emptySet(), final.eventId, spoilerProtected = true))
        // A Team page's last results.
        assertFalse(TeamPageSpoilers.showsResult(ScoresMode.SHOW, revealed = true, focused = true, spoilerProtected = saved.protects(final)))
        // The full-time toast of the game playing.
        assertNull(SportsLiveFullTimeToasts.of(card, protectedFinal, ScoresMode.SHOW, seenLive = true))
    }

    @Test
    fun `alerts are muted for protected games`() {
        fun alerts(protection: SpoilerProtection): List<SportsLiveAlert> {
            val engine = SportsLiveAlertEngine()
            val watching = SportsLiveWatching(playingIds = setOf("movie"), inPlayer = true, streamStartedAtMs = START - 60 * MINUTE)
            fun step(at: Long, snapshot: ScoreSnapshot) =
                engine.update(at, listOf(AlertGame(card, protection.stamp(snapshot), false, setOf(ScoreSide.HOME))), AlertFixtures.EVERY, ScoresMode.SHOW, watching)
            step(START + 10 * MINUTE, AlertFixtures.live(10, 8))
            val score = step(START + 11 * MINUTE, AlertFixtures.live(12, 8))
            val fullTime = step(START + 130 * MINUTE, AlertFixtures.final(101, 99))
            return score + fullTime
        }
        // Unprotected: a score toast and a full-time toast.
        assertEquals(2, alerts(SpoilerProtection(nowMs = now)).size)
        // Protected (review M1, user live.24): no score alert, and full time is the spoiler-free card only: "game is over ·
        // result hidden", the sides with no score, no OT note, no league line that could read "Final · OT".
        val hidden = alerts(saved)
        val fullTime = hidden.single() as SportsLiveAlert.FullTime
        assertTrue(fullTime.resultHidden)
        assertTrue(fullTime.namesOnly)
        val content = com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertContent.of(fullTime)
        assertTrue(content is com.nuvio.tv.core.sportslive.alerts.AlertContent.FullTimeHidden)
        content as com.nuvio.tv.core.sportslive.alerts.AlertContent.FullTimeHidden
        assertNull(content.first.score)
        assertNull(content.second.score)
    }

    @Test
    fun `protection ends on reveal and after seven days`() {
        assertTrue(saved.protects(final))
        val revealed = SpoilerProtection(games = SpoilerProtection.ended(saved.games, final, now + MINUTE), nowMs = now + MINUTE)
        assertFalse(revealed.protects(final))
        assertFalse(revealed.isSaved(final.eventId))

        val day = 24 * 60 * MINUTE
        assertTrue(saved.copy(nowMs = now + 7 * day - 1).protects(final))
        assertFalse(saved.copy(nowMs = now + 7 * day).protects(final))
        // Long-ended entries are dropped from storage.
        assertTrue(SpoilerProtection.pruned(revealed.games, now + 9 * day).isEmpty())
    }

    @Test
    fun `hide my teams' scores protects followed teams' games until watched or revealed`() {
        val followed = listOf(FollowedTeam(name = "Philadelphia 76ers", sport = "Basketball"))
        val auto = SpoilerProtection(myTeams = true, followed = followed, nowMs = now)
        assertTrue(auto.protects(final))
        assertTrue(auto.protects(live))
        // Off by default, and never another team's game or one not started.
        assertFalse(auto.copy(myTeams = false).protects(final))
        assertFalse(auto.copy(followed = listOf(FollowedTeam(name = "Boston Celtics", sport = "Basketball"))).protects(final))
        assertFalse(auto.protects(AlertFixtures.pre()))
        // Watched live (or revealed): an ended entry keeps it unprotected.
        assertFalse(auto.copy(games = SpoilerProtection.ended(emptyList(), live, now)).protects(final))
        // Over seven days after its start.
        assertFalse(auto.copy(nowMs = START + 7 * 24 * 60 * MINUTE).protects(final))
    }

    @Test
    fun `my teams' protection lasts 48 hours after the start, Watch later 7 days after saving (#550)`() {
        val followed = listOf(FollowedTeam(name = "Philadelphia 76ers", sport = "Basketball"))
        val hour = 60 * MINUTE
        val day = 24 * hour
        for (auto in listOf(
            SpoilerProtection(myTeams = true, followed = followed),
            SpoilerProtection(myTeamsResults = true, followed = followed)
        )) {
            assertTrue(auto.copy(nowMs = START + 47 * hour).protects(final))
            assertTrue(auto.copy(nowMs = START + 48 * hour - 1).protects(final))
            assertFalse(auto.copy(nowMs = START + 48 * hour).protects(final))
            assertFalse(auto.copy(nowMs = START + 49 * hour).protects(final))
            assertFalse(auto.copy(nowMs = START + 49 * hour).stamp(final).spoilerProtected)
        }
        assertEquals(48 * hour, SpoilerProtection.MY_TEAMS_PROTECT_MS)
        // A live game under "Hide scores of my teams' games" follows the same 48 h.
        val liveOnly = SpoilerProtection(myTeams = true, followed = followed)
        assertTrue(liveOnly.copy(nowMs = START + 47 * hour).protects(live))
        assertFalse(liveOnly.copy(nowMs = START + 49 * hour).protects(live))
        assertTrue(liveOnly.copy(nowMs = START + 47 * hour).inMyTeamsWindow(START))
        assertFalse(liveOnly.copy(nowMs = START + 49 * hour).inMyTeamsWindow(START))
        assertTrue(liveOnly.copy(nowMs = START + 49 * hour).inMyTeamsWindow(null))

        // Watch later is unchanged: 7 days after it was saved, even for a followed team's game.
        val savedAt = START + 47 * hour
        val later = SpoilerProtection(games = SpoilerProtection.saved(emptyList(), final, savedAt), myTeams = true, followed = followed)
        assertTrue(later.copy(nowMs = START + 49 * hour).protects(final))
        assertTrue(later.copy(nowMs = savedAt + 7 * day - 1).protects(final))
        assertTrue(later.copy(nowMs = savedAt + 7 * day - 1).isSaved(final.eventId))
        assertFalse(later.copy(nowMs = savedAt + 7 * day).protects(final))
        assertEquals(7 * day, SpoilerProtection.PROTECT_MS)
    }

    @Test
    fun `hide my teams' results protects a followed team's finished game only, apart from the live choice (M2)`() {
        val followed = listOf(FollowedTeam(name = "Philadelphia 76ers", sport = "Basketball"))
        val results = SpoilerProtection(myTeamsResults = true, followed = followed, nowMs = now)
        assertTrue(results.protects(final))
        assertTrue(results.stamp(final).spoilerProtected)
        // Its live game keeps its score chip: live scores follow the older "my teams" choice, off here.
        assertFalse(results.protects(live))
        assertTrue(results.copy(myTeams = true).protects(live))
        // Never another team's game; watched live or revealed ends it; off protects nothing.
        assertFalse(results.copy(followed = listOf(FollowedTeam(name = "Boston Celtics", sport = "Basketball"))).protects(final))
        assertFalse(results.copy(games = SpoilerProtection.ended(emptyList(), live, now)).protects(final))
        assertFalse(results.copy(myTeamsResults = false).protects(final))
    }

    @Test
    fun `a saved game's replays are found by their strict match or by their sides`() {
        val replay = AlertFixtures.item(name = "76ers vs Pacers", id = "replay").copy(kind = SportsLiveKind.REPLAY, startMs = START + 4 * 60 * MINUTE)
        val other = AlertFixtures.item(name = "Celtics vs Knicks", id = "other").copy(kind = SportsLiveKind.REPLAY)
        val strict = AlertFixtures.item(name = "Full game replay", id = "strict").copy(kind = SportsLiveKind.REPLAY, teams = null)
        assertEquals(
            setOf(replay.streamKey, strict.streamKey),
            saved.savedReplayKeys(listOf(replay, other, strict), mapOf(strict.streamKey to final))
        )
    }

    // The store: the ends that happen on their own.

    private fun TestScope.store(clock: () -> Long): Triple<SpoilerProtectionStore, SportsLivePreferencesDataStore, SportsLivePlayedTime> {
        val data = TestPreferencesStore()
        val factory = mockk<ProfileDataStoreFactory> { every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns data }
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns MutableStateFlow(1) }
        val prefs = SportsLivePreferencesDataStore(factory, profiles).also { it.nowMs = clock }
        val played = SportsLivePlayedTime { 0L }
        return Triple(SpoilerProtectionStore(prefs, played, clock, backgroundScope), prefs, played)
    }

    @Test
    fun `protection ends when the saved game's replay is played to its end`() = runTest {
        var clock = now
        val (store, prefs, played) = store { clock }
        runCurrent()
        store.saveForLater(final)
        assertTrue(prefs.spoilerProtection.first().protects(final))

        val replay = AlertFixtures.item(name = "Pacers @ 76ers", id = "replay-1").copy(kind = SportsLiveKind.REPLAY)
        store.onReplayStarted(listOf(replay), matched = final)
        // Stopping part way changes nothing; another content's end neither.
        played.onFinished("something-else")
        runCurrent()
        assertTrue(prefs.spoilerProtection.first().protects(final))

        clock += 150 * MINUTE
        played.onFinished(replay.id)
        runCurrent()
        val after = prefs.spoilerProtection.first()
        assertFalse(after.protects(final))
        assertTrue(after.saved.isEmpty())
    }

    @Test
    fun `a game watched live ends protection for the profile that watched it, even after a switch mid-write (256 H7)`() = runTest {
        val one = TestPreferencesStore()
        val two = TestPreferencesStore()
        // Profile 1's settings are slow to read: the switch to profile 2 lands meanwhile.
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowOne = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> by one {
            override val data = kotlinx.coroutines.flow.flow {
                gate.await()
                emitAll(one.data)
            }
        }
        val active = MutableStateFlow(1)
        val factory = mockk<ProfileDataStoreFactory> {
            every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns slowOne
            every { get(2, SportsLivePreferencesDataStore.FEATURE) } returns two
        }
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns active }
        val prefs = SportsLivePreferencesDataStore(factory, profiles).also { it.nowMs = { now } }
        val store = SpoilerProtectionStore(prefs, SportsLivePlayedTime { 0L }, { now }, backgroundScope)
        // Profile 2 saved the game for later.
        active.value = 2
        store.saveForLater(final)
        active.value = 1

        val watched = async { store.onWatchedLive(listOf(final)) }
        runCurrent()
        active.value = 2
        gate.complete(Unit)
        watched.await()

        // Profile 2's Watch later is untouched; profile 1 has the game as watched.
        assertTrue(prefs.spoilerProtection.first().protects(final))
        active.value = 1
        assertEquals(listOf(final.eventId), prefs.spoilerProtection.first().games.filter { it.endedAtMs != null }.map { it.eventId })
    }

    @Test
    fun `a game watched live is checked against the watching profile's own protection, not the one switched to (681)`() = runTest {
        val one = TestPreferencesStore()
        val two = TestPreferencesStore()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slowOne = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> by one {
            override val data = kotlinx.coroutines.flow.flow {
                gate.await()
                emitAll(one.data)
            }
        }
        val active = MutableStateFlow(2)
        val factory = mockk<ProfileDataStoreFactory> {
            every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns slowOne
            every { get(2, SportsLivePreferencesDataStore.FEATURE) } returns two
        }
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns active }
        val prefs = SportsLivePreferencesDataStore(factory, profiles).also { it.nowMs = { now } }
        val store = SpoilerProtectionStore(prefs, SportsLivePlayedTime { 0L }, { now }, backgroundScope)
        // Profile 2 already watched it; profile 1 watches it now and the switch to profile 2 lands during its read.
        store.onWatchedLive(listOf(final))
        active.value = 1
        val watched = async { store.onWatchedLive(listOf(final)) }
        runCurrent()
        active.value = 2
        gate.complete(Unit)
        watched.await()
        active.value = 1
        assertEquals(listOf(final.eventId), prefs.spoilerProtection.first().games.filter { it.endedAtMs != null }.map { it.eventId })
    }

    @Test
    fun `a game watched live is written to the profile the alerts pass ran for, whatever profile is active (686 BLOCK-5)`() = runTest {
        val one = TestPreferencesStore()
        val two = TestPreferencesStore()
        val active = MutableStateFlow(2)
        val factory = mockk<ProfileDataStoreFactory> {
            every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns one
            every { get(2, SportsLivePreferencesDataStore.FEATURE) } returns two
        }
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns active }
        val prefs = SportsLivePreferencesDataStore(factory, profiles).also { it.nowMs = { now } }
        val store = SpoilerProtectionStore(prefs, SportsLivePlayedTime { 0L }, { now }, backgroundScope)
        store.onWatchedLive(listOf(final), profileId = 1)
        assertTrue(prefs.spoilerProtection.first().games.isEmpty())
        active.value = 1
        assertEquals(listOf(final.eventId), prefs.spoilerProtection.first().games.filter { it.endedAtMs != null }.map { it.eventId })
    }

    @Test
    fun `a replay's own record is kept as long as the gate knows the replay, at most 200 per profile (686)`() {
        val record = ProtectedGame(eventId = SpoilerProtection.REPLAY_PREFIX + "abc", home = "A", away = "B", startMs = now, savedAtMs = now, endedAtMs = now)
        val espn = ProtectedGame(eventId = "401", home = "A", away = "B", startMs = now, savedAtMs = now, endedAtMs = now)
        val later = now + SpoilerProtection.KEEP_ENDED_MS
        assertEquals(listOf(record), SpoilerProtection.pruned(listOf(record, espn), later))
        assertTrue(SpoilerProtection.pruned(listOf(record), now + SpoilerProtection.KEEP_REPLAY_MS).isEmpty())
        val many = (0 until 210).map { record.copy(eventId = SpoilerProtection.REPLAY_PREFIX + it, endedAtMs = now + it) }
        val kept = SpoilerProtection.pruned(many + espn, now + 300)
        assertEquals(SpoilerProtection.MAX_REPLAY_RECORDS, kept.count { it.eventId.startsWith(SpoilerProtection.REPLAY_PREFIX) })
        assertTrue(espn in kept)
        assertFalse(many.first() in kept)
    }

    @Test
    fun `Reveal result ends protection through the store`() = runTest {
        val (store, prefs, _) = store { now }
        store.saveForLater(final)
        assertEquals(listOf(final.eventId), prefs.spoilerProtection.first().saved.map { it.eventId })
        store.reveal(final)
        assertFalse(prefs.spoilerProtection.first().protects(final))
    }
}
