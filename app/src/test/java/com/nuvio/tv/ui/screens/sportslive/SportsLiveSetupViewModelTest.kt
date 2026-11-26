package com.nuvio.tv.ui.screens.sportslive

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.scores.MyLeague
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ScoreDelayChoices
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoresChoice
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sync.SportsLiveSettingsSync
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.ui.screens.settings.SportsLiveSetting
import com.nuvio.tv.ui.screens.settings.SportsLiveSettingsItem
import com.nuvio.tv.ui.screens.settings.sportsLiveSettingsItems
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveSetupViewModelTest {

    private companion object {
        /** When the account's other TV saved its settings, and (later) when setup runs on the new TV (#572). */
        const val ACCOUNT_AT = 1_000_000L
        const val SETUP_AT = 2_000_000L
    }

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val prefsStore = TestPreferencesStore()
    private val factory = mockk<ProfileDataStoreFactory> {
        every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns prefsStore
    }
    private val profiles = mockk<ProfileManager> {
        every { activeProfileId } returns MutableStateFlow(1)
    }
    private val prefs = SportsLivePreferencesDataStore(factory, profiles)

    private fun kotlinx.coroutines.test.TestScope.newViewModel(): SportsLiveSetupViewModel =
        SportsLiveSetupViewModel(prefs).also { advanceUntilIdle() }

    @Test
    fun `setup starts on Welcome with the saved defaults`() = runTest {
        val vm = newViewModel()
        val state = vm.uiState.value
        assertEquals(SetupStep.WELCOME, state.step)
        assertEquals(MySports.DEFAULT, state.sports)
        assertEquals(SetupScoresOption.SHOW, state.scoresOption)
        // Score delay never set: the 60 s default (#85).
        assertEquals(60, state.delaySeconds)
        assertNull(state.exit)
    }

    @Test
    fun `Next on Sports saves My sports before step 3 shows`() = runTest {
        val vm = newViewModel()
        vm.next()
        advanceUntilIdle()
        assertEquals(SetupStep.SPORTS, vm.uiState.value.step)

        vm.toggleSport(MySport.HOCKEY)
        vm.pressLeague(MyLeague.WNBA)
        // Nothing is saved until Next.
        assertEquals(MySports.DEFAULT, prefs.mySports.first())

        vm.next()
        advanceUntilIdle()
        assertEquals(SetupStep.TEAMS, vm.uiState.value.step)
        val saved = prefs.mySports.first()
        assertEquals(vm.uiState.value.sports, saved)
        assertFalse(MySport.HOCKEY in saved.effectiveSports)
        assertTrue(MyLeague.WNBA in saved.leaguesOf(MySport.BASKETBALL))
    }

    @Test
    fun `the new leagues are picked in step 2 like the others`() = runTest {
        val vm = newViewModel()
        vm.pressLeague(MyLeague.WOMENS_COLLEGE_BASKETBALL)
        vm.pressLeague(MyLeague.NWSL)
        advanceUntilIdle()
        val sports = vm.uiState.value.sports
        assertTrue(MyLeague.WOMENS_COLLEGE_BASKETBALL in sports.leaguesOf(MySport.BASKETBALL))
        assertEquals(setOf(MyLeague.NWSL), sports.namedLeagues(MySport.SOCCER))
    }

    @Test
    fun `Next on Scores saves the mode and the delay`() = runTest {
        val vm = newViewModel()
        repeat(3) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupStep.SCORES, vm.uiState.value.step)

        vm.selectScoresMode(ScoresMode.HIDE_UNTIL_FOCUSED)
        vm.selectDelay(30)
        assertEquals(ScoreSettings(delaySeconds = ScoreDelayChoices.DEFAULT_SECONDS), prefs.scoreSettings.first())

        vm.next()
        advanceUntilIdle()
        assertEquals(SetupStep.DONE, vm.uiState.value.step)
        assertEquals(ScoreSettings(ScoresMode.HIDE_UNTIL_FOCUSED, 30), prefs.scoreSettings.first())
    }

    @Test
    fun `Only my teams saves Hide until I reveal for my teams only, and a re-run shows it`() = runTest {
        val vm = newViewModel()
        repeat(3) { vm.next(); advanceUntilIdle() }
        vm.selectScoresOption(SetupScoresOption.MY_TEAMS)
        vm.next()
        advanceUntilIdle()
        assertEquals(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED, myTeamsOnly = true), prefs.scoresChoice.first())
        // Stored as Settings stores it: Show, with my teams' games protected.
        assertEquals(ScoresMode.SHOW, prefs.scoreSettings.first().mode)
        assertEquals(true, prefs.hideMyTeamsScores.first())
        assertEquals(SetupScoresOption.MY_TEAMS, newViewModel().uiState.value.scoresOption)
        // Every card maps to the Scores choice it names.
        for (option in SetupScoresOption.entries) assertEquals(option, SetupScoresOption.of(option.choice))
    }

    @Test
    fun `Go to Live Now on Done finishes`() = runTest {
        val vm = newViewModel()
        repeat(4) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupStep.DONE, vm.uiState.value.step)
        vm.next()
        advanceUntilIdle()
        assertEquals(SetupExit.FINISHED, vm.uiState.value.exit)
    }

    @Test
    fun `leaving halfway keeps what earlier steps saved, and Skip saves nothing of this step`() = runTest {
        val vm = newViewModel()
        vm.next(); advanceUntilIdle()
        vm.toggleSport(MySport.GOLF)
        vm.next(); advanceUntilIdle()
        val afterSports = prefs.mySports.first()

        vm.next(); advanceUntilIdle()
        assertEquals(SetupStep.SCORES, vm.uiState.value.step)
        vm.selectScoresMode(ScoresMode.OFF)
        vm.skip()
        advanceUntilIdle()

        assertEquals(SetupExit.SKIPPED, vm.uiState.value.exit)
        assertEquals(afterSports, prefs.mySports.first())
        assertFalse(MySport.GOLF in prefs.mySports.first().effectiveSports)
        assertEquals(ScoreSettings(delaySeconds = ScoreDelayChoices.DEFAULT_SECONDS), prefs.scoreSettings.first())
    }

    @Test
    fun `Skip on Welcome keeps every default`() = runTest {
        val vm = newViewModel()
        vm.skip()
        advanceUntilIdle()
        assertEquals(SetupExit.SKIPPED, vm.uiState.value.exit)
        assertEquals(MySports.DEFAULT, prefs.mySports.first())
        assertEquals(ScoreSettings(delaySeconds = ScoreDelayChoices.DEFAULT_SECONDS), prefs.scoreSettings.first())
        assertEquals(emptyList<FollowedTeam>(), prefs.followedTeams.first())
    }

    @Test
    fun `Back goes a step back keeping the picks, and on Welcome skips`() = runTest {
        val vm = newViewModel()
        vm.next(); advanceUntilIdle()
        vm.toggleSport(MySport.MMA)
        advanceUntilIdle()
        val picked = vm.uiState.value.sports
        assertFalse(MySport.MMA in picked.effectiveSports)
        vm.back()
        advanceUntilIdle()
        assertEquals(SetupStep.WELCOME, vm.uiState.value.step)
        vm.next(); advanceUntilIdle()
        assertEquals(picked, vm.uiState.value.sports)
        vm.back()
        vm.back()
        advanceUntilIdle()
        assertEquals(SetupExit.SKIPPED, vm.uiState.value.exit)
        assertEquals(MySports.DEFAULT, prefs.mySports.first())
    }

    @Test
    fun `run again from Settings it starts from the saved choices`() = runTest {
        prefs.updateMySports { MySports(mapOf(MySport.SOCCER to setOf(MyLeague.PREMIER_LEAGUE))) }
        prefs.setScoresMode(ScoresMode.OFF)
        prefs.setScoreDelaySeconds(60)
        prefs.follow(FollowedTeam("Arsenal", "Soccer"))

        val vm = newViewModel()
        val state = vm.uiState.value
        assertEquals(SetupStep.WELCOME, state.step)
        assertEquals(prefs.mySports.first(), state.sports)
        assertEquals(SetupScoresOption.NEVER, state.scoresOption)
        assertEquals(60, state.delaySeconds)
        assertEquals(listOf("Arsenal"), state.followed.map { it.name })

        // Skip changes nothing of what was set.
        vm.skip()
        advanceUntilIdle()
        assertEquals(ScoreSettings(ScoresMode.OFF, 60), prefs.scoreSettings.first())
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), prefs.mySports.first().namedLeagues(MySport.SOCCER))
    }

    @Test
    fun `Settings shows Run setup again once setup can open, and its exits`() {
        val run = SportsLiveSettingsItem.Setting(SportsLiveSetting.RUN_SETUP)
        assertTrue(run in sportsLiveSettingsItems(moreExpanded = false, setupAvailable = true, pipSystemAvailable = false, catalogCount = 0))
        assertFalse(run in sportsLiveSettingsItems(moreExpanded = false, setupAvailable = false, pipSystemAvailable = false, catalogCount = 0))

        // From Settings: Go to Live Now opens the section, Skip returns to Settings.
        assertEquals(SportsLiveSetupExitTarget.LIVE_NOW, sportsLiveSetupExitTarget(SetupExit.FINISHED, fromSettings = true))
        assertEquals(SportsLiveSetupExitTarget.BACK, sportsLiveSetupExitTarget(SetupExit.SKIPPED, fromSettings = true))
        // From the section: either way back to it.
        assertEquals(SportsLiveSetupExitTarget.BACK, sportsLiveSetupExitTarget(SetupExit.FINISHED, fromSettings = false))
        assertEquals(SportsLiveSetupExitTarget.BACK, sportsLiveSetupExitTarget(SetupExit.SKIPPED, fromSettings = false))
    }

    @Test
    fun `a run from Settings does not bring first-run back`() = runTest {
        assertTrue(prefs.claimFirstRunSetup())
        val vm = newViewModel()
        repeat(5) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupExit.FINISHED, vm.uiState.value.exit)
        assertFalse(prefs.claimFirstRunSetup())
    }

    /** The account's copy (#572): another TV of the account, which set Sports & Live up earlier, at [ACCOUNT_AT]. */
    private inner class AccountTv {
        val data = TestPreferencesStore()
        val prefs = SportsLivePreferencesDataStore(
            mockk<ProfileDataStoreFactory> { every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns data },
            profiles
        ).also { it.nowMs = { ACCOUNT_AT } }

        fun export(): JsonObject = SportsLiveSettingsSync.export(data.value, SETUP_AT)

        /** Merges [other] (this test's new TV), as a pull does. */
        suspend fun pull(other: Preferences) {
            val upload = SportsLiveSettingsSync.export(other, SETUP_AT)
            data.edit { SportsLiveSettingsSync.merge(it, upload, SETUP_AT) }
        }
    }

    /** An account set to Premier League only, Scores Hide until I reveal and a 30 s delay. */
    private suspend fun accountWithHide(): AccountTv = AccountTv().apply {
        prefs.updateMySports { MySports(mapOf(MySport.SOCCER to setOf(MyLeague.PREMIER_LEAGUE))) }
        prefs.updateScoresChoice { ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED) }
        prefs.setScoreDelaySeconds(30)
    }

    @Test
    fun `untouched Nexts on a new TV write nothing, so the account's Hide arrives intact (572)`() = runTest {
        prefs.nowMs = { SETUP_AT }
        assertTrue(prefs.claimFirstRunSetup())
        val afterClaim = prefsStore.value

        // Setup runs to the end before the account's settings arrive, every step left as it was.
        val vm = newViewModel()
        repeat(5) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupExit.FINISHED, vm.uiState.value.exit)
        // Nothing synced was written or stamped newer: the upload is still empty.
        assertEquals(afterClaim, prefsStore.value)
        assertEquals(JsonObject(emptyMap()), SportsLiveSettingsSync.export(prefsStore.value, SETUP_AT))

        // The pull then brings the account's choices, and they stay.
        val account = accountWithHide()
        prefsStore.edit { SportsLiveSettingsSync.merge(it, account.export(), SETUP_AT) }
        assertEquals(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED), prefs.scoresChoice.first())
        assertEquals(30, prefs.scoreSettings.first().delaySeconds)
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), prefs.mySports.first().namedLeagues(MySport.SOCCER))
        // And going back up, the account keeps them too.
        account.pull(prefsStore.value)
        assertEquals(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED), account.prefs.scoresChoice.first())
        assertEquals(30, account.prefs.scoreSettings.first().delaySeconds)
    }

    @Test
    fun `the account's settings arriving while setup is open show in its steps and Next keeps them (572)`() = runTest {
        prefs.nowMs = { SETUP_AT }
        assertTrue(prefs.claimFirstRunSetup())
        val vm = newViewModel()
        vm.next(); advanceUntilIdle()
        assertEquals(SportsLiveSetupUiState().sports, vm.uiState.value.sports)

        // The pull lands on step 2: the untouched drafts follow it.
        val account = accountWithHide()
        prefsStore.edit { SportsLiveSettingsSync.merge(it, account.export(), SETUP_AT) }
        advanceUntilIdle()
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), vm.uiState.value.sports.namedLeagues(MySport.SOCCER))
        assertEquals(SetupScoresOption.HIDE, vm.uiState.value.scoresOption)
        assertEquals(30, vm.uiState.value.delaySeconds)

        repeat(4) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupExit.FINISHED, vm.uiState.value.exit)

        // Hide is never turned into Show, here or, through the sync, on the account's other TVs.
        assertEquals(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED), prefs.scoresChoice.first())
        assertEquals(30, prefs.scoreSettings.first().delaySeconds)
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), prefs.mySports.first().namedLeagues(MySport.SOCCER))
        account.pull(prefsStore.value)
        assertEquals(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED), account.prefs.scoresChoice.first())
        assertEquals(30, account.prefs.scoreSettings.first().delaySeconds)
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), account.prefs.mySports.first().namedLeagues(MySport.SOCCER))
    }

    @Test
    fun `Next without a change writes nothing, a pick the user made is still saved over a later pull (572)`() = runTest {
        prefs.nowMs = { SETUP_AT }
        prefs.updateScoresChoice { ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED) }
        val vm = newViewModel()
        repeat(3) { vm.next(); advanceUntilIdle() }
        val before = prefsStore.value
        assertEquals(SetupScoresOption.HIDE, vm.uiState.value.scoresOption)

        // Picking a card and going back to the saved one is no change.
        vm.selectScoresOption(SetupScoresOption.SHOW)
        vm.selectScoresOption(SetupScoresOption.HIDE)
        vm.next(); advanceUntilIdle()
        assertEquals(SetupStep.DONE, vm.uiState.value.step)
        assertEquals(before, prefsStore.value)

        // A card the user picked is theirs: a pull while it is open does not replace it, and Next saves it.
        vm.back(); advanceUntilIdle()
        vm.selectScoresOption(SetupScoresOption.NEVER)
        val upload = accountWithHide().export()
        prefsStore.edit { SportsLiveSettingsSync.merge(it, upload, SETUP_AT) }
        advanceUntilIdle()
        assertEquals(SetupScoresOption.NEVER, vm.uiState.value.scoresOption)
        // The delay was not touched: it follows the pull.
        assertEquals(30, vm.uiState.value.delaySeconds)
        vm.next(); advanceUntilIdle()
        assertEquals(ScoresChoice(ScoresMode.OFF), prefs.scoresChoice.first())
        assertEquals(30, prefs.scoreSettings.first().delaySeconds)
    }

    /** A store whose first read waits for [ready] (a slow box); writes go through at once. */
    private class SlowStore : DataStore<Preferences> {
        val inner = TestPreferencesStore()
        val ready = CompletableDeferred<Unit>()
        override val data: Flow<Preferences> = flow {
            ready.await()
            emitAll(inner.data)
        }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = inner.updateData(transform)
    }

    @Test
    fun `Next is ignored until the saved settings were first read, so defaults are never saved (572)`() = runTest {
        val slow = SlowStore()
        val slowPrefs = SportsLivePreferencesDataStore(
            mockk<ProfileDataStoreFactory> { every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns slow },
            profiles
        )
        val vm = SportsLiveSetupViewModel(slowPrefs)
        advanceUntilIdle()

        // Presses before the first read do nothing: no step change, nothing written.
        repeat(5) { vm.next(); advanceUntilIdle() }
        assertEquals(SetupStep.WELCOME, vm.uiState.value.step)
        assertNull(vm.uiState.value.exit)
        assertTrue(slow.inner.value.asMap().isEmpty())

        // Once read, Next works, and an untouched Sports step still writes nothing.
        slow.ready.complete(Unit)
        advanceUntilIdle()
        vm.next(); advanceUntilIdle()
        assertEquals(SetupStep.SPORTS, vm.uiState.value.step)
        vm.next(); advanceUntilIdle()
        assertEquals(SetupStep.TEAMS, vm.uiState.value.step)
        assertTrue(slow.inner.value.asMap().isEmpty())
    }

    @Test
    fun `Skip setup shows on every step but the last (TV QA P3)`() {
        SetupStep.entries.forEach { step -> assertEquals(step != SetupStep.DONE, setupShowsSkip(step)) }
    }
}
