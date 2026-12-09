package com.nuvio.tv.ui.screens.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveCatalogPolicy
import com.nuvio.tv.core.sportslive.SportsLiveOpenGame
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSettings
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.MyLeague
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ScoreDelayChoices
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogOption
import com.nuvio.tv.domain.model.CatalogStats
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveOverride
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import com.nuvio.tv.core.sportslive.truth.LiveNowLogic
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveSettingsViewModelTest {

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
    private val addonsFlow = MutableStateFlow(listOf(SPORTS_ADDON, PLAIN_ADDON, DISABLED_ADDON))
    private val addonRepository = mockk<AddonRepository> {
        every { getInstalledAddons() } returns addonsFlow
    }

    private val claimedKeys = MutableStateFlow(setOf(SportsLiveCatalogPolicy.keyFor(SPORTS_ADDON, EVENTS)))
    private val catalogStats = MutableStateFlow<Map<String, CatalogStats>>(emptyMap())
    private val sportsLiveRepository = mockk<SportsLiveRepository> {
        every { claimedCatalogKeys } returns claimedKeys
        every { catalogStats } returns this@SportsLiveSettingsViewModelTest.catalogStats
        coEvery { load(any(), any(), any()) } returns SportsLiveLoad(emptyList(), emptyList(), 0L, emptySet())
    }

    private val playerSettings = MutableStateFlow(PlayerSettings())
    private val playerSettingsDataStore = mockk<PlayerSettingsDataStore> {
        every { playerSettings } returns this@SportsLiveSettingsViewModelTest.playerSettings
    }

    private val liveScores = mockk<LiveScoresRepository>(relaxed = true)

    private fun TestScope.newViewModel(): SportsLiveSettingsViewModel {
        val viewModel = SportsLiveSettingsViewModel(
            prefs, addonRepository, sportsLiveRepository, playerSettingsDataStore, EspnFeedHealth(), liveScores
        )
        backgroundScope.launch { viewModel.uiState.collect {} }
        return viewModel
    }

    @Test
    fun `retry now asks the live scores repository for one fetch`() = runTest {
        val viewModel = newViewModel()
        viewModel.retryScores()
        io.mockk.verify(exactly = 1) { liveScores.retryNow() }
    }

    @Test
    fun `my sports saved before the individual sports shows the new sports hint once`() = runTest {
        prefs.updateMySports { MySports.decode(setOf("basketball", "hockey")) }
        val viewModel = newViewModel()
        viewModel.onMySportsShown()
        advanceUntilIdle()
        assertTrue(viewModel.newSportsHint.value)
        // Shown again on this screen (scrolled back to): the hint stays.
        viewModel.onMySportsShown()
        advanceUntilIdle()
        assertTrue(viewModel.newSportsHint.value)
        // The next visit: seen.
        val next = newViewModel()
        next.onMySportsShown()
        advanceUntilIdle()
        assertFalse(next.newSportsHint.value)
    }

    @Test
    fun `scores and score delay settings are shown and saved`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(ScoreSettings(delaySeconds = ScoreDelayChoices.DEFAULT_SECONDS), viewModel.uiState.value.scores)
        viewModel.setScoresMode(ScoresMode.HIDE_UNTIL_FOCUSED)
        viewModel.setScoreDelaySeconds(90)
        advanceUntilIdle()
        assertEquals(ScoreSettings(ScoresMode.HIDE_UNTIL_FOCUSED, 90), viewModel.uiState.value.scores)
    }

    @Test
    fun `my sports start at every sport and the picker saves sports and leagues`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(MySports.DEFAULT, viewModel.uiState.value.mySports)
        viewModel.toggleMySport(MySport.HOCKEY)
        viewModel.pressMyLeague(MyLeague.COLLEGE_FOOTBALL)
        viewModel.pressMyLeague(MyLeague.PREMIER_LEAGUE)
        advanceUntilIdle()
        val picked = viewModel.uiState.value.mySports
        assertEquals(MySport.entries - MySport.HOCKEY, picked.effectiveSports)
        assertEquals(setOf(MyLeague.NFL, MyLeague.COLLEGE_FOOTBALL), picked.leaguesOf(MySport.FOOTBALL))
        assertEquals(setOf(MyLeague.PREMIER_LEAGUE), picked.namedLeagues(MySport.SOCCER))
        assertEquals(picked, prefs.mySports.first())
        viewModel.pressAllCompetitions()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.mySports.namedLeagues(MySport.SOCCER).isEmpty())
    }

    @Test
    fun `followed teams are listed in follow order and unfollow removes one`() = runTest {
        prefs.follow(FollowedTeam("Celtics", "Basketball"))
        prefs.follow(FollowedTeam("Arsenal", null))
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(
            listOf(FollowedTeam("Celtics", "Basketball"), FollowedTeam("Arsenal", null)),
            viewModel.uiState.value.followedTeams
        )

        viewModel.unfollow(FollowedTeam("Celtics", "Basketball"))
        advanceUntilIdle()
        assertEquals(listOf(FollowedTeam("Arsenal", null)), viewModel.uiState.value.followedTeams)
    }

    @Test
    fun `the catch-up row is on by default and the switch turns it off`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.catchUpRow)

        viewModel.setCatchUpRow(false)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.catchUpRow)
        assertFalse(prefs.catchUpRow.first())
    }

    @Test
    fun `cycleOverride goes Auto Include Exclude Auto`() = runTest {
        val viewModel = newViewModel()
        val key = SportsLiveCatalogPolicy.keyFor(PLAIN_ADDON, MOVIES)
        advanceUntilIdle()

        val seen = mutableListOf(prefs.overrides.first()[key])
        repeat(3) {
            viewModel.cycleOverride(key)
            advanceUntilIdle()
            seen += prefs.overrides.first()[key]
        }

        assertEquals(
            listOf(null, SportsLiveOverride.INCLUDE, SportsLiveOverride.EXCLUDE, null),
            seen
        )
    }

    @Test
    fun `catalogs list every catalog of enabled addons with auto claim ignoring overrides`() = runTest {
        prefs.setOverride(SportsLiveCatalogPolicy.keyFor(SPORTS_ADDON, EVENTS), SportsLiveOverride.EXCLUDE)
        val viewModel = newViewModel()
        advanceUntilIdle()

        val catalogs = viewModel.uiState.value.catalogs
        assertEquals(listOf("Events", "Movies", "Trending"), catalogs.map { it.catalogName })
        assertEquals(listOf("Sports", "Plain", "Plain"), catalogs.map { it.addonName })

        val events = catalogs[0]
        assertEquals(SportsLiveCatalogPolicy.keyFor(SPORTS_ADDON, EVENTS), events.key)
        assertEquals("sport", events.apiType)
        assertEquals(SportsLiveKind.EVENTS, events.autoClaim?.kind)
        assertEquals("type:sport", events.autoClaim?.reason)
        assertEquals(SportsLiveOverride.EXCLUDE, events.override)

        assertNull(catalogs[1].autoClaim)
        assertNull(catalogs[1].override)
    }

    @Test
    fun `catalogs with a required extra are not listed`() = runTest {
        val searchOnly = CatalogDescriptor(
            type = ContentType.MOVIE,
            id = "search",
            name = "Search",
            extra = listOf(CatalogExtra(name = "search", isRequired = true))
        )
        addonsFlow.value = listOf(addon("mixed", "Mixed", listOf(searchOnly, MOVIES)))
        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(listOf("Movies"), viewModel.uiState.value.catalogs.map { it.catalogName })
    }

    @Test
    fun `stats are shown only for claimed catalogs that were loaded`() = runTest {
        val eventsKey = SportsLiveCatalogPolicy.keyFor(SPORTS_ADDON, EVENTS)
        val moviesKey = SportsLiveCatalogPolicy.keyFor(PLAIN_ADDON, MOVIES)
        val eventsStats = CatalogStats(live = 12, timed = 8, unrecognised = 3)
        catalogStats.value = mapOf(eventsKey to eventsStats, moviesKey to CatalogStats(live = 1))
        val viewModel = newViewModel()
        advanceUntilIdle()

        val byKey = viewModel.uiState.value.catalogs.associateBy { it.key }
        assertEquals(eventsStats, byKey.getValue(eventsKey).stats)
        assertNull(byKey.getValue(moviesKey).stats)
        assertNull(byKey.getValue(SportsLiveCatalogPolicy.keyFor(PLAIN_ADDON, TRENDING)).stats)

        claimedKeys.value = emptySet()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.catalogs.single { it.key == eventsKey }.stats)
    }

    @Test
    fun `switches reflect stored preferences`() = runTest {
        val viewModel = newViewModel()
        viewModel.setShowSection(false)
        viewModel.setShowHomeRow(false)
        viewModel.setHoverPreview(false)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.showSection)
        assertFalse(state.showHomeRow)
        assertFalse(state.hoverPreview)
        assertFalse(prefs.showSection.first())
        assertFalse(prefs.showHomeRow.first())
        assertFalse(prefs.hoverPreview.first())
    }

    @Test
    fun `when I open a game is Play best stream by default and the choice is stored`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(SportsLiveOpenGame.PLAY_BEST, viewModel.uiState.value.openGame)

        viewModel.setOpenGame(SportsLiveOpenGame.LET_ME_CHOOSE)
        advanceUntilIdle()

        assertEquals(SportsLiveOpenGame.LET_ME_CHOOSE, viewModel.uiState.value.openGame)
        assertEquals(SportsLiveOpenGame.LET_ME_CHOOSE, prefs.openGame.first())
    }

    @Test
    fun `a manual-autoplay player shows Let me choose until the user picks, and an explicit choice wins`() = runTest {
        playerSettings.value = PlayerSettings(streamAutoPlayMode = StreamAutoPlayMode.MANUAL, streamAutoPlayModeChosen = true)
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(SportsLiveOpenGame.LET_ME_CHOOSE, viewModel.uiState.value.openGame)

        viewModel.setOpenGame(SportsLiveOpenGame.PLAY_BEST)
        advanceUntilIdle()

        assertEquals(SportsLiveOpenGame.PLAY_BEST, viewModel.uiState.value.openGame)
    }

    @Test
    fun `picture-in-picture is on by default and its switch is stored`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.pipEnabled)

        viewModel.setPipEnabled(false)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.pipEnabled)
        assertFalse(prefs.pipEnabled.first())
    }

    @Test
    fun `hide links this TV cant play is on by default and its switch is stored`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hideUnplayable)
        assertTrue(prefs.hideUnplayable.first())

        viewModel.setSwitch(SportsLiveSetting.HIDE_UNPLAYABLE, false)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.hideUnplayable)
        assertFalse(prefs.hideUnplayable.first())
    }

    @Test
    fun `alert switches are on by default and each is stored`() = runTest {
        val viewModel = newViewModel()
        backgroundScope.launch { viewModel.alertSettings.collect {} }
        advanceUntilIdle()
        assertEquals(SportsLiveAlertSettings(remindMyTeams = true, scoreAlertLevel = com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.BIG_MOMENTS, fullTimeAlerts = true), viewModel.alertSettings.value)

        viewModel.setRemindMyTeams(false)
        viewModel.setScoreAlertLevel(com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.OFF)
        advanceUntilIdle()
        assertEquals(SportsLiveAlertSettings(remindMyTeams = false, scoreAlertLevel = com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.OFF, fullTimeAlerts = true), viewModel.alertSettings.value)

        viewModel.setFullTimeAlerts(false)
        viewModel.setRemindMyTeams(true)
        advanceUntilIdle()
        assertEquals(SportsLiveAlertSettings(remindMyTeams = true, scoreAlertLevel = com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.OFF, fullTimeAlerts = false), prefs.alertSettings.first())
        // Every score is stored as its own level; the old switch reads on for older builds.
        viewModel.setScoreAlertLevel(com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.EVERY_SCORE)
        advanceUntilIdle()
        assertEquals(com.nuvio.tv.core.sportslive.alerts.ScoreAlertLevel.EVERY_SCORE, prefs.alertSettings.first().scoreAlertLevel)
        assertEquals("EVERY_SCORE", prefsStore.value[stringPreferencesKey("sports_live_score_alert_level")])
        assertEquals(true, prefsStore.value[booleanPreferencesKey("sports_live_score_alerts")])
        // "Remind me for my teams" is what the reminders read.
        assertTrue(prefs.reminders.first().remindMyTeams)
    }

    @Test
    fun `filter exposes the eligible extra, its options and the pinned value`() = runTest {
        addonsFlow.value = listOf(addon("tv", "TV", listOf(COUNTRY_TV, MOVIES)))
        val tvKey = SportsLiveCatalogPolicy.keyFor(addonsFlow.value[0], COUNTRY_TV)
        prefs.setCatalogOption(tvKey, CatalogOption("genre", "United States"))
        val viewModel = newViewModel()
        advanceUntilIdle()

        val (tv, movies) = viewModel.uiState.value.catalogs
        assertEquals("genre", tv.filterExtra)
        assertEquals(COUNTRIES, tv.filterOptions)
        assertEquals("United States", tv.filterValue)
        assertNull(movies.filterExtra)
        assertEquals(emptyList<String>(), movies.filterOptions)
        assertNull(movies.filterValue)
    }

    @Test
    fun `filter is offered only for catalogs the section uses and keeps the stored pin`() = runTest {
        val genreMovies = MOVIES.copy(extra = listOf(CatalogExtra(name = "genre", options = listOf("Drama", "Comedy"))))
        addonsFlow.value = listOf(addon("plain", "Plain", listOf(genreMovies)))
        val key = SportsLiveCatalogPolicy.keyFor(addonsFlow.value[0], genreMovies)
        prefs.setCatalogOption(key, CatalogOption("genre", "Drama"))
        val viewModel = newViewModel()
        advanceUntilIdle()

        val unclaimed = viewModel.uiState.value.catalogs.single()
        assertNull(unclaimed.autoClaim)
        assertNull(unclaimed.filterExtra)
        assertEquals(emptyList<String>(), unclaimed.filterOptions)
        assertNull(unclaimed.filterValue)

        prefs.setOverride(key, SportsLiveOverride.INCLUDE)
        advanceUntilIdle()
        val included = viewModel.uiState.value.catalogs.single()
        assertEquals("genre", included.filterExtra)
        assertEquals(listOf("Drama", "Comedy"), included.filterOptions)
        assertEquals("Drama", included.filterValue)

        prefs.setOverride(key, SportsLiveOverride.EXCLUDE)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.catalogs.single().filterExtra)
        assertEquals(CatalogOption("genre", "Drama"), prefs.catalogOptions.first()[key])
    }

    @Test
    fun `a pin the addon no longer offers shows as All`() = runTest {
        addonsFlow.value = listOf(addon("tv", "TV", listOf(COUNTRY_TV)))
        val tvKey = SportsLiveCatalogPolicy.keyFor(addonsFlow.value[0], COUNTRY_TV)
        prefs.setCatalogOption(tvKey, CatalogOption("genre", "Atlantis"))
        val viewModel = newViewModel()
        advanceUntilIdle()

        val tv = viewModel.uiState.value.catalogs.single()
        assertEquals("genre", tv.filterExtra)
        assertNull(tv.filterValue)
    }

    @Test
    fun `setCatalogFilter stores the value exactly, clears with null and reloads each time`() = runTest {
        addonsFlow.value = listOf(addon("tv", "TV", listOf(COUNTRY_TV)))
        val tvKey = SportsLiveCatalogPolicy.keyFor(addonsFlow.value[0], COUNTRY_TV)
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.setCatalogFilter(tvKey, "genre", BOXING)
        advanceUntilIdle()
        assertEquals(CatalogOption("genre", BOXING), prefs.catalogOptions.first()[tvKey])
        assertEquals(BOXING, viewModel.uiState.value.catalogs.single().filterValue)
        coVerify(exactly = 1) { sportsLiveRepository.load(force = false, includeChannels = false) }

        viewModel.setCatalogFilter(tvKey, "genre", null)
        advanceUntilIdle()
        assertNull(prefs.catalogOptions.first()[tvKey])
        assertNull(viewModel.uiState.value.catalogs.single().filterValue)
        coVerify(exactly = 2) { sportsLiveRepository.load(force = false, includeChannels = false) }
    }

    @Test
    fun `a failed reload after setting a filter keeps the pin`() = runTest {
        coEvery { sportsLiveRepository.load(any(), any(), any()) } throws IllegalStateException("offline")
        addonsFlow.value = listOf(addon("tv", "TV", listOf(COUNTRY_TV)))
        val tvKey = SportsLiveCatalogPolicy.keyFor(addonsFlow.value[0], COUNTRY_TV)
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.setCatalogFilter(tvKey, "genre", "United States")
        advanceUntilIdle()
        assertEquals(CatalogOption("genre", "United States"), prefs.catalogOptions.first()[tvKey])
    }

    @Test
    fun `every switch row of the regrouped screen writes its old pref key`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        val keys = mapOf(
            SportsLiveSetting.SHOW_SECTION to "sports_live_show_section",
            SportsLiveSetting.HOME_ROW to "sports_live_show_home_row",
            SportsLiveSetting.CATCH_UP_ROW to "sports_live_catch_up_row",
            SportsLiveSetting.HOVER_PREVIEW to "sports_live_hover_preview",
            SportsLiveSetting.DATA_SAVER to "sports_live_data_saver",
            SportsLiveSetting.PICTURE_IN_PICTURE to "sports_live_pip_enabled",
            SportsLiveSetting.HIDE_UNPLAYABLE to "sports_live_hide_unplayable_links",
            SportsLiveSetting.REMIND_MY_TEAMS to "sports_live_remind_my_teams",
            SportsLiveSetting.FULL_TIME_ALERTS to "sports_live_full_time_alerts",
            SportsLiveSetting.CLOSE_GAME_ALERTS to "sports_live_close_game_alerts",
            SportsLiveSetting.MY_TEAMS_SPOILERS to "sports_live_my_teams_spoilers",
            SportsLiveSetting.MY_TEAMS_RESULTS to "sports_live_my_teams_results_hidden",
            SportsLiveSetting.REAL_TIME_SCORES to "sports_live_real_time_scores",
            SportsLiveSetting.MATCHDAY to "sports_live_matchday_preview",
            SportsLiveSetting.WHITE_FOCUS_RING to "sports_live_white_focus_ring"
        )
        keys.forEach { (setting, key) ->
            for (on in listOf(false, true)) {
                viewModel.setSwitch(setting, on)
                advanceUntilIdle()
                assertEquals("$setting → $key", on, prefsStore.value[booleanPreferencesKey(key)])
            }
        }
        // The settings that are not switches write nothing through setSwitch ("Live Now: classic list" writes a choice:
        // its own test below).
        val before = prefsStore.value
        (SportsLiveSetting.entries - keys.keys - SportsLiveSetting.CLASSIC_LIVE_NOW).forEach { viewModel.setSwitch(it, false) }
        advanceUntilIdle()
        assertEquals(before, prefsStore.value)
    }

    @Test
    fun `the Matchday switch writes its own key and no other`() = runTest {
        val viewModel = newViewModel()
        backgroundScope.launch { viewModel.matchdayPreview.collect {} }
        advanceUntilIdle()
        assertFalse(viewModel.matchdayPreview.value)
        val before = prefsStore.value.asMap().mapKeys { it.key.name }
        viewModel.setSwitch(SportsLiveSetting.MATCHDAY, true)
        advanceUntilIdle()
        val after = prefsStore.value.asMap().mapKeys { it.key.name }
        assertEquals(mapOf("sports_live_matchday_preview" to true), after - before.keys)
        assertEquals(before, after - "sports_live_matchday_preview")
        assertTrue(viewModel.matchdayPreview.value)
    }

    @Test
    fun `the state carries Matchday on and the white ring, and Matchday keeps the hover value`() = runTest {
        val viewModel = newViewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.matchdayOn)
        assertTrue(viewModel.uiState.value.whiteFocusRing)
        viewModel.setHoverPreview(false)
        viewModel.setSwitch(SportsLiveSetting.WHITE_FOCUS_RING, false)
        viewModel.setSwitch(SportsLiveSetting.MATCHDAY, true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.matchdayOn)
        assertFalse(viewModel.uiState.value.whiteFocusRing)
        assertFalse(viewModel.uiState.value.hoverPreview)
        viewModel.setSwitch(SportsLiveSetting.MATCHDAY, false)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.matchdayOn)
        assertFalse(viewModel.uiState.value.hoverPreview)
    }

    @Test
    fun `in a release build the classic list switch is not offered and the logic stays classic`() = runTest {
        prefs.liveNowPreferenceVisible = false
        val viewModel = newViewModel()
        backgroundScope.launch { viewModel.classicLiveNow.collect {} }
        advanceUntilIdle()
        viewModel.setSwitch(SportsLiveSetting.CLASSIC_LIVE_NOW, false)
        advanceUntilIdle()
        assertEquals(LiveNowLogic.CLASSIC, prefs.liveNowLogic.first())
        assertTrue(viewModel.classicLiveNow.value)
    }

    @Test
    fun `the classic list switch writes the Live Now logic, the classic list by default`() = runTest {
        prefs.liveNowPreferenceVisible = true
        val viewModel = newViewModel()
        backgroundScope.launch { viewModel.classicLiveNow.collect {} }
        advanceUntilIdle()
        assertEquals(LiveNowLogic.CLASSIC, prefs.liveNowLogic.first())
        assertTrue(viewModel.classicLiveNow.value)
        viewModel.setSwitch(SportsLiveSetting.CLASSIC_LIVE_NOW, false)
        advanceUntilIdle()
        assertEquals("ESPN_FIRST", prefsStore.value[stringPreferencesKey("sports_live_live_now_logic")])
        assertEquals(LiveNowLogic.ESPN_FIRST, prefs.liveNowLogic.first())
        assertFalse(viewModel.classicLiveNow.value)
        viewModel.setSwitch(SportsLiveSetting.CLASSIC_LIVE_NOW, true)
        advanceUntilIdle()
        assertEquals(LiveNowLogic.CLASSIC, prefs.liveNowLogic.first())
        assertTrue(viewModel.classicLiveNow.value)
    }

    @Test
    fun `the pickers of the regrouped screen write their old pref keys`() = runTest {
        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.setScoresMode(ScoresMode.HIDE_UNTIL_FOCUSED)
        viewModel.setScoreDelaySeconds(30)
        viewModel.setOpenGame(SportsLiveOpenGame.LET_ME_CHOOSE)
        advanceUntilIdle()
        assertNotNull(prefsStore.value[stringPreferencesKey("sports_live_scores_mode")])
        assertEquals(30, prefsStore.value[intPreferencesKey("sports_live_score_delay_seconds")])
        assertNotNull(prefsStore.value[stringPreferencesKey("sports_live_open_game")])
        assertEquals(ScoreSettings(ScoresMode.HIDE_UNTIL_FOCUSED, 30), prefs.scoreSettings.first())
        assertEquals(SportsLiveOpenGame.LET_ME_CHOOSE, prefs.openGame.first())
    }

    private companion object {
        /** Addons can give values with stray whitespace; they are stored and sent as given. */
        const val BOXING = "TV Boxing "
        val COUNTRIES = listOf("United Kingdom", "United States", BOXING)
        val COUNTRY_TV = CatalogDescriptor(
            type = ContentType.TV,
            id = "live",
            name = "Live TV",
            extra = listOf(CatalogExtra(name = "skip"), CatalogExtra(name = "genre", options = COUNTRIES))
        )

        val EVENTS = CatalogDescriptor(type = ContentType.UNKNOWN, rawType = "sport", id = "events", name = "Events")
        val MOVIES = CatalogDescriptor(type = ContentType.MOVIE, id = "movies", name = "Movies")
        val TRENDING = CatalogDescriptor(type = ContentType.SERIES, id = "trending", name = "Trending")

        val SPORTS_ADDON = addon("sports", "Sports", listOf(EVENTS))
        val PLAIN_ADDON = addon("plain", "Plain", listOf(MOVIES, TRENDING))
        val DISABLED_ADDON = addon("off", "Off", listOf(EVENTS), enabled = false)

        fun addon(id: String, name: String, catalogs: List<CatalogDescriptor>, enabled: Boolean = true) = Addon(
            id = id,
            name = name,
            version = "1.0.0",
            description = null,
            logo = null,
            baseUrl = "https://$id.example",
            catalogs = catalogs,
            types = emptyList(),
            resources = emptyList(),
            enabled = enabled
        )
    }
}
