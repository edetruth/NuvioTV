package com.nuvio.tv.ui.screens.sportslive

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.confirmedLive
import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.scores.TeamStanding
import com.nuvio.tv.core.sportslive.scores.StandingsRepository
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveDataSaver
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedInputs
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.LinkCheckRequest
import com.nuvio.tv.core.sportslive.SportsLiveHiddenTitles
import com.nuvio.tv.core.sportslive.SportsLiveLinkChecker
import com.nuvio.tv.core.sportslive.SportsLiveLinkVerdicts
import com.nuvio.tv.core.sportslive.SportsLiveManifestVerdict
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveMySportsScope
import com.nuvio.tv.core.sportslive.SportsLiveLineup
import com.nuvio.tv.core.sportslive.SportsLiveCalmOpen
import com.nuvio.tv.core.sportslive.SportsLiveOtherEvents
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveScoreWait
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.SportsLiveAddSportPrompt
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.FollowTarget
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ExcitementHistory
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.report.SportsLiveReportTrail
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.core.sportslive.scores.TeamLogoBook
import com.nuvio.tv.core.sportslive.SportsLiveInferredSport
import com.nuvio.tv.core.sportslive.SportsLiveDupes
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.sportslive.debug.ShownGamesLog
import com.nuvio.tv.core.sportslive.SportsLiveListCache
import com.nuvio.tv.core.sportslive.SportsLiveListSnapshot
import com.nuvio.tv.core.sportslive.SportsLiveListSnapshots
import com.nuvio.tv.core.sportslive.SportsLiveSharedBuckets
import com.nuvio.tv.core.sportslive.SportsLiveUpcomingBucket
import com.nuvio.tv.core.sportslive.SportsLiveUpcomingWindow
import com.nuvio.tv.data.local.SportsLiveListSnapshotStore
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.sportslive.identify.TeamIdentifier
import com.nuvio.tv.core.sportslive.identify.TeamIdentityBook
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowse
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowseKind
import com.nuvio.tv.core.sportslive.SportsLiveChannelCountries
import com.nuvio.tv.core.sportslive.SportsLiveChannelFavorites
import com.nuvio.tv.core.sportslive.SportsLiveChannelLists
import com.nuvio.tv.core.sportslive.SportsLiveChannelPicks
import com.nuvio.tv.core.sportslive.SportsLiveChannelRegions
import com.nuvio.tv.core.sportslive.scores.WhyTag
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.data.repository.SportsLiveManifestFetcher
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveFailure
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import com.nuvio.tv.ui.screens.sportslive.matchday.MatchdayPlayGuard
import com.nuvio.tv.data.local.SportsLiveDevicePreferences
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewPlay
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewSetting
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewController
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewLookup
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.sportsLivePreviewSpoilerSafe
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

@HiltViewModel
class SportsLiveViewModel internal constructor(
    private val repo: SportsLiveRepository,
    /** The hover preview's lookup for an item: a stream a light player can play as it is, or why not. */
    previewResolve: suspend (SportsLiveItem) -> SportsLivePreviewLookup = { SportsLivePreviewLookup.NotPreviewable },
    hoverPreviewEnabled: Flow<Boolean> = flowOf(false),
    /** The mini player plays: it takes priority, so no preview starts meanwhile. */
    miniPlayerActive: Flow<Boolean> = flowOf(false),
    /** The mini player's game (its card id) while it plays: never taken off Live now meanwhile (TV QA BUG7). */
    miniPlayingId: Flow<String?> = flowOf(null),
    /** Data saver: when on, the on-focus ended-probe is skipped (hover preview is already gated off). */
    dataSaver: Flow<Boolean> = flowOf(false),
    /** Drops [item]'s cached resolve after its preview failed, so the next play/preview re-resolves. */
    private val onResolveFailed: (SportsLiveItem) -> Unit = {},
    /** The delayed live scores and the estimate gate, for ended games (#60). */
    endedInputs: Flow<EndedInputs> = flowOf(EndedInputs()),
    private val endedGames: SportsLiveEndedGames = SportsLiveEndedGames(),
    /** Ticks while the list is watched, so a game's grace or estimate running out moves its card. */
    clock: Flow<Unit> = flowOf(Unit),
    /** Removes the retired View and Sort choices (#132) from the active profile's settings; harmless when gone. */
    private val dropRetiredPrefs: suspend () -> Unit = {},
    /** The Scores setting (null until read): only Show draws the excitement badges (#43). */
    scoresMode: Flow<ScoresMode?> = flowOf(null),
    /** #714: this TV's Matchday main card preview setting (Matchday reads it while drawn). */
    mainCardPreviewSetting: Flow<MainCardPreviewSetting> = emptyFlow(),
    /** #1364: how many Matchday opens showed the "Sound on" hint (null in the view until read), and counting one more. */
    mainCardHintOpens: Flow<Int> = emptyFlow(),
    private val noteMainCardHintOpen: suspend () -> Unit = {},
    /** Looks once at the resolved link of a game past its estimated end (#60 phase 2); null: no checks. */
    private val linkChecker: SportsLiveLinkChecker? = null,
    /** [item]'s check on its already-resolved link, or null (nothing resolved, not an HLS link). */
    private val linkCheckOf: (SportsLiveItem) -> LinkCheckRequest? = { null },
    /** Learned logos' revision (#66): the drawn cards are built again when it moves. */
    logoRevision: Flow<Int> = flowOf(0),
    /**
     * A two-team card with no league, as its league's card when its teams name exactly one (#132 P4), with whether that
     * still holds (live.25, #221: kept for an equal card until a team list it read or its teams' identity changes).
     */
    private val inferSport: (SportsLiveItem) -> SportsLiveInferredSport = { SportsLiveInferredSport(it) { true } },
    /** Offers the tab's games of unknown sport for a background team lookup (#168); called only while on screen. */
    private val identify: (List<SportsLiveItem>) -> Unit = {},
    /**
     * Emits when the team directory or a #168 identity changes (live.18): the current load is bucketed and merged
     * again, [REBUCKET_DEBOUNCE_MS] after the last change, on the compute dispatcher.
     */
    directoryChanges: Flow<Unit> = emptyFlow(),
    /** My sports (#146): Live now, Upcoming and Replays list only its games, unless All sports is picked. */
    mySports: Flow<MySports> = flowOf(MySports.DEFAULT),
    /** Titles hidden from Live Now (#134): left off Live Now's list. */
    hiddenTitles: Flow<Set<String>> = flowOf(emptySet()),
    /** Hides a title from Live Now for the profile (#134). */
    private val hideTitle: suspend (String) -> Unit = {},
    /** The catalog refresh cadence's clock (#71), monotonic; tests pass virtual time. */
    private val refreshClock: () -> Long = { System.nanoTime() / 1_000_000L },
    /** Standings by league (#137), for the big-game score: what is known, cached on the device. */
    standings: Flow<Map<EspnLeague, Map<String, TeamStanding>>> = flowOf(emptyMap()),
    /** Asks for [EspnLeague]s' standings (fetched at most every few hours; the precision rule is applied here). */
    private val ensureStandings: (Collection<EspnLeague>) -> Unit = {},
    /** The last list built for the profile (live.20 B1): shown at once on open, reused on re-entry while its load is the latest. */
    private val listCache: SportsLiveListCache = SportsLiveListCache.NONE,
    /** The team directory's and identities' revisions as one number: a list bucketed under another is not reused. */
    private val directoryStamp: () -> Long = { 0L },
    /** The one sorting per load shared with Home's row and the player's panel (live.20); null: [bucket] on its own (tests). */
    private val sharedBuckets: SportsLiveSharedBuckets? = null,
    // Where the list is bucketed and pinned, and the boards built; tests pass their dispatcher, so it runs in virtual time.
    private val computeDispatcher: CoroutineDispatcher,
    /** live.20 B2: looks up a Live now row rested on, ahead of OK; null (tests): none. */
    prefetchHooks: SportsLivePrefetchHooks? = null,
    /** Saves a report (#172) asked for by its trigger: [SportsLiveReporter.report]. */
    private val report: (String) -> Unit = {},
    /** Channels' favorites and recent plays of the profile (phase 1). */
    channelPicks: Flow<SportsLiveChannelPicks> = flowOf(SportsLiveChannelPicks.NONE),
    /** Saves a change of the profile's channel picks. */
    private val updateChannelPicks: suspend ((SportsLiveChannelPicks) -> SportsLiveChannelPicks) -> Unit = {},
    /** Channels phase 2: the countries chosen for the profile (null: the viewer's own). */
    channelCountries: Flow<Set<String>?> = flowOf(null),
    /** Saves the countries chosen (null: back to the viewer's own). */
    private val saveChannelCountries: suspend (Set<String>?) -> Unit = {},
    /** This TV's region, a viewer's own country (phase 2); null in tests. */
    tvRegion: String? = null,
    /** What the profile said to "Add ‹sport› to My sports?" (More live). */
    addSportMemory: Flow<SportsLiveAddSportPrompt.Memory> = flowOf(SportsLiveAddSportPrompt.Memory()),
    /** Saves a change of those answers. */
    private val saveAddSportMemory: suspend ((SportsLiveAddSportPrompt.Memory) -> SportsLiveAddSportPrompt.Memory) -> Unit = {},
    /** Puts a sport in My sports (Add on the card). */
    private val addMySport: suspend (MySport) -> Unit = {},
    /** #143: a burst of score updates rebuilds the board once, this long after its first (0: each, as in tests). */
    scoresSettleMs: Long = 0L,
    /** #143: Upcoming's ESPN scoreboards asked for ahead ([LiveScoresRepository.prefetchUpcoming]); the requests made. */
    private val prefetchUpcomingScores: suspend () -> Int = { 0 },
    /** Card keys the score feeds confirmed they do not have (#215): an addon-live one reads "Listed live". */
    unmatchedScores: Flow<Set<String>> = flowOf(emptySet()),
    /** The spoiler protection the kept boards depend on (live.23 review S2). */
    protectionScope: Flow<SportsLiveBoardCache.ProtectionScope> = flowOf(SportsLiveBoardCache.ProtectionScope.NONE),
    /** The active profile's id: part of every kept board's scope (live.23 review F3), so a switch drops them. */
    activeProfile: Flow<Int?> = flowOf(null),
    /** RC regression (#143): team directory changes bucket the load again at most once in this time (0: each, as in tests). */
    rebucketGapMs: Long = 0L,
    /** RC regression (#143): learned logos re-infer every card's sport (pinned) at most once in this time (0: each). */
    pinSettleMs: Long = 0L,
    /** live.20 1b: a row rested on is checked ahead only when it is one of my games ([SportsLiveMyGames]). */
    private val isMyGame: (SportsLiveItem) -> Boolean = { false },
    /**
     * live.24: Upcoming sorts only this many days ahead (plus followed teams' and untimed games, and My sports only) until
     * a later day or All sports is asked ([SportsLiveUpcomingWindow]); null: every game (tests). Needs [sharedBuckets].
     */
    private val upcomingWindowDays: Int? = null,
    /** The zone Upcoming's days are counted in (the Agenda's). */
    private val zone: ZoneId = ZoneId.systemDefault(),
    /**
     * live.29 step 5 (#532): Live now's rows, handed to the truth hub as its LIVE_NOW demand, shown or hidden with the
     * screen (idle under the classic list); null (tests): none.
     */
    private val truthSeam: SportsLiveTruthHub.Seam? = null,
    /**
     * live.29 step 6 (#528): the truth snapshot Live now draws while the active profile runs the ESPN-first list; null
     * under the classic list (the default), which keeps the classic producers.
     */
    truth: Flow<TruthSnapshot?> = flowOf(null),
    /** Reads a truth snapshot at a clock, with the hub's config ([TruthSnapshot.at]). */
    private val truthAt: (TruthSnapshot, Long) -> TruthSnapshot = { snapshot, nowMs -> snapshot.at(nowMs) }
) : ViewModel() {

    @Inject
    constructor(
        repo: SportsLiveRepository,
        resolver: SportsLiveZapResolver,
        prefs: SportsLivePreferencesDataStore,
        liveScores: LiveScoresRepository,
        resolveCache: SportsLiveResolveCache,
        manifestFetcher: SportsLiveManifestFetcher,
        identifier: TeamIdentifier,
        standingsRepository: StandingsRepository,
        listStore: SportsLiveListSnapshotStore,
        reporter: SportsLiveReporter,
        profileManager: ProfileManager,
        truthHub: SportsLiveTruthHub,
        devicePrefs: SportsLiveDevicePreferences
    ) : this(
        repo = repo,
        // The zap's pick, which joins the stream search the ended-games probe started on settle; a
        // cached resolve, else at most one resolve per game per window, never during a cool-down (C1).
        previewResolve = resolver::previewLookup,
        hoverPreviewEnabled = combine(prefs.hoverPreview, prefs.dataSaver) { hover, saver ->
            SportsLiveDataSaver.hoverPreviewAllowed(hover, saver)
        },
        miniPlayerActive = SportsLiveMiniPlayers.controller.state.map { it is SportsLiveMiniState.Playing },
        miniPlayingId = SportsLiveMiniPlayers.controller.state.map { (it as? SportsLiveMiniState.Playing)?.item?.id },
        dataSaver = prefs.dataSaver,
        onResolveFailed = resolver::invalidate,
        endedInputs = combine(liveScores.scores, liveScores.mode, liveScores.unmatched) { scores, mode, unmatched ->
            EndedInputs(scores, SportsLiveEndedGames.estimateGate(mode == ScoresMode.OFF, unmatched), liveScores::espnUnreachable)
        }.firstThenCoalesce(STATE_SCORES_SETTLE_MS, SCORES_CATCH_UP_MS),
        endedGames = SportsLiveEndedGames.shared,
        clock = flow {
            while (true) {
                emit(Unit)
                delay(ENDED_TICK_MS)
            }
        },
        // V2 (#132): one view per tab, in start order; the View menu and Sort are gone with their stored choices.
        dropRetiredPrefs = prefs::dropRetiredKeys,
        scoresMode = liveScores.mode,
        mainCardPreviewSetting = devicePrefs.mainCardPreview,
        mainCardHintOpens = devicePrefs.mainCardHintOpens,
        noteMainCardHintOpen = devicePrefs::noteMainCardHintOpen,
        linkChecker = SportsLiveLinkChecker(fetch = manifestFetcher::fetch, verdicts = SportsLiveLinkVerdicts.shared),
        // Only a fresh resolve (the resolve cache's, at most five minutes old): never an older link that
        // once played, and never a resolve just to test.
        linkCheckOf = { item ->
            resolveCache.getFresh(item.streamKey)?.let { (stream, resolvedAtMs) ->
                SportsLiveManifestVerdict.requestFor(item, stream, resolvedAtMs)
            }
        },
        // A game's teams identified in the background (#168) rebuild the lists as a learned logo does. A score feed or a
        // team list landing learns many logos one by one: each bump re-inferred every card and rebuilt the board
        // (live.20 B1, GC churn on the TV), so a burst counts once. #143: LOGO_SETTLE_MS after its first bump (was a
        // debounce after its last, which a steady trickle of feeds could hold back for seconds).
        logoRevision = combine(TeamLogoBook.shared.revision, TeamIdentityBook.shared.revision) { logos, identities -> logos * 31 + identities }
            .firstThenCoalesce(LOGO_SETTLE_MS),
        inferSport = { item -> SportsLiveInferredSport.infer(item) },
        identify = identifier::offer,
        directoryChanges = SportsLiveSharedBuckets.stampChanges().map { },
        mySports = prefs.mySports,
        hiddenTitles = prefs.hiddenTitles,
        hideTitle = prefs::hideTitle,
        standings = standingsRepository.books,
        ensureStandings = standingsRepository::ensure,
        listCache = listStore,
        directoryStamp = { SportsLiveSharedBuckets.currentStamp() },
        sharedBuckets = SportsLiveSharedBuckets.shared,
        // RC regression (#143): the section's rebuilds on their own two threads at a lower priority than the UI.
        computeDispatcher = SportsLiveCompute.dispatcher,
        prefetchHooks = SportsLivePrefetchHooks.of(resolver),
        report = reporter::report,
        channelPicks = prefs.channelPicks,
        updateChannelPicks = prefs::updateChannelPicks,
        channelCountries = prefs.channelCountries,
        saveChannelCountries = prefs::setChannelCountries,
        tvRegion = SportsLiveChannelCountries.tvRegion(),
        addSportMemory = prefs.addSportMemory,
        saveAddSportMemory = prefs::updateAddSportMemory,
        addMySport = { sport -> prefs.updateMySports { if (it.isDefault || sport in it.effectiveSports) it else it.toggleSport(sport) } },
        scoresSettleMs = BOARD_SCORES_SETTLE_MS,
        prefetchUpcomingScores = liveScores::prefetchUpcoming,
        unmatchedScores = liveScores.unmatched,
        protectionScope = liveScores.protection.map { SportsLiveBoardCache.ProtectionScope.of(it) }.distinctUntilChanged(),
        activeProfile = profileManager.activeProfileId,
        rebucketGapMs = REBUCKET_GAP_MS,
        pinSettleMs = PIN_SETTLE_MS,
        isMyGame = { item -> SportsLiveGameReadiness.shared.mine.value.let { mine -> (listOf(item) + item.alternates).any { it.streamKey in mine } } },
        upcomingWindowDays = SportsLiveUpcomingWindow.NEAR_DAYS,
        truthSeam = SportsLiveTruthHub.Seam(truthHub, DemandScope.LIVE_NOW),
        // A burst of passes rebuilds the lists once, as scores do (#143).
        truth = truthHub.liveNowTruth.firstThenCoalesce(STATE_SCORES_SETTLE_MS, SCORES_CATCH_UP_MS),
        truthAt = truthHub::at
    )

    override fun onCleared() {
        // The section is gone: Live now demands nothing from the truth hub any more.
        truthSeam?.invoke(emptyList())
        super.onCleared()
    }

    private data class Selection(
        val tab: SportsLiveTab = SportsLiveTab.LIVE_NOW,
        val filter: String? = null,
        /** The last chip picked on each tab (#79), for this session: a tab opens on it while it has games. */
        val filterByTab: Map<SportsLiveTab, String> = emptyMap(),
        val itemId: String? = null,
        /** Live now is browsed (F6, TV QA BUG7): its rows, order and count hold until it is left or Refresh shows the new. */
        val browsing: Boolean = false,
        /** Bumped by "N new" on Refresh ([showNewRows]): the next build shows Live now as it is now, once. */
        val thaw: Int = 0,
        /** Live now's "More live" view is open (user 2026-11-21): the games My sports leaves out, by sport. */
        val moreLiveOpen: Boolean = false,
        /** That view lists every live game, My sports' own too (the menu's All sports), not only the ones it leaves out. */
        val moreLiveAll: Boolean = false,
        /** I2 (#1265): bumped when Live now is watched again as a new visit ([SportsLiveCalmOpen.newVisit]): built again. */
        val visit: Int = 0,
        /** The sport of a More live game just played, to offer adding to My sports ([SportsLiveAddSportPrompt]). */
        val addSport: MySport? = null,
        /** Its card is on screen now (Live now shown since the game was played): leaving it unanswered counts. */
        val addSportShown: Boolean = false,
        val isRefreshing: Boolean = false,
        val failures: List<SportsLiveFailure> = emptyList(),
        val lastRefreshedMs: Long? = null,
        /** Each source's run of refreshes (#170): the dot on Refresh. */
        val sources: SportsLiveSources = SportsLiveSources(),
        /**
         * Bumped by every tab switch (#558 review F1): a selection the build pipeline skipped as left is never equal to a
         * later return to the same tab, so StateFlow conflation cannot swallow that return.
         */
        val tabSeq: Long = 0L
    )

    /** A load sorted into tabs; recomputed only when the load or the claimed catalogs change. */
    private data class Bucketed(
        val hasClaimed: Boolean,
        val hasLoad: Boolean,
        val tabs: Map<SportsLiveTab, List<SportsLiveItem>>,
        /** When the catalogs shown were loaded (a list restored from the device: when it was saved); null: none. */
        val listAtMs: Long? = null,
        /** Built from this session's own load, not the saved list or nothing (#214). */
        val fromLoad: Boolean = false,
        /** The followed teams the tabs were pinned with (null: not pinned yet). */
        val followed: List<FollowedTeam>? = null,
        /** live.24: Upcoming's later dates not sorted yet ([SportsLiveUpcomingWindow]). */
        val upcomingPending: List<LocalDate> = emptyList(),
        /** live.24: games on Upcoming's sorted days waiting for All sports (a cheap count). */
        val upcomingWaiting: Int = 0,
        /** live.24: tabs still being sorted on the cold open (Live now went first): an empty one shows as loading. */
        val sortingTabs: Set<SportsLiveTab> = emptySet(),
        /** #657: the load's catalogs that answered after its early list ([SportsLiveLoad.lateCatalogKeys]). */
        val lateCatalogKeys: Set<String> = emptySet()
    )

    /** What Upcoming's working set was asked to hold (live.24): how many days, and every sport (All sports picked). */
    private data class UpcomingAsk(val days: Int, val allSports: Boolean = false)

    /** Upcoming's working set as asked, with My sports and the followed teams it reads; null without a window (tests). */
    private data class UpcomingInputs(val ask: UpcomingAsk, val mySports: MySports, val followed: List<FollowedTeam>)

    @VisibleForTesting
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    @VisibleForTesting
    internal var bucket: (List<SportsLiveItem>, Long, List<String>) -> Map<SportsLiveTab, List<SportsLiveItem>> =
        SportsLiveItemBucketer::bucket

    private val selectionState = MutableStateFlow(Selection())

    // #551: the tab the user chose, set at once by [selectTab]. [uiState] names it only once the state build for it lands
    // (seconds on a TV decoding a game), so the screen reads this to show the choice and a loading state meanwhile.
    private val chosenTabState = MutableStateFlow(selectionState.value.tab)

    /** The tab the user chose last, before its state is built (#551). */
    val chosenTab: StateFlow<SportsLiveTab> = chosenTabState

    // The excitement badges (#43): what changed lately in each game (a lead change, a score).
    private val excitementHistory = ExcitementHistory()
    private var autoRefreshJob: Job? = null

    // #71: when each kind of catalog was last fetched (refreshClock), so a tab refreshes only its own
    // catalogs, on its own cadence, and never when the last fetch is fresher than that.
    private val fetchedAtMs = HashMap<SportsLiveKind, Long>()
    private var fullLoadJob: Job? = null

    // Ambient mode, the screensaver or a dream is up: no preview and no catalog refresh meanwhile.
    private var ambientShowing = false

    // Live now as last built, so the focused card is kept when a load drops it (#145).
    private var shownLiveNow: List<SportsLiveItem> = emptyList()

    // Upcoming as last built, and its started row kept only while it has focus (report #25, [sportsLiveUpcomingShown]).
    private var shownUpcoming: List<SportsLiveItem> = emptyList()
    @Volatile
    private var upcomingHeldId: String? = null

    // The last "N new" press applied ([Selection.thaw]).
    private var thawApplied = 0

    // Live now's layout epoch ([SportsLiveUiState.liveNowEpoch]): bumped by each build laid out afresh.
    private var liveNowEpoch = 0

    // I2 (#1265): when this visit of Live now started (the first state build, or a return after NEW_VISIT_MS unwatched);
    // a load answers for its rows only from SportsLiveCalmOpen.answered on. Null until the first build.
    @Volatile
    private var visitStartMs: Long? = null

    // The profile's answers to "Add ‹sport› to My sports?", as last read.
    @Volatile
    private var addSportMemoryNow = SportsLiveAddSportPrompt.Memory()

    // The follows and My sports Live now was last ranked with: a change is the user's (Follow, Unfollow, Edit my sports),
    // so Live now is ranked again once (J2) instead of keeping its calm order.
    private var liveNowRankedFor: Pair<List<FollowedTeam>?, MySports>? = null

    // J1: Live now has been shown this visit of the screen (reset when the screen is left): it stays calm, also across tabs.
    @Volatile
    private var liveNowShown = false

    // live.26 settled screens: when Live now was first shown this visit (null: not yet); its board settles READY_MS later.
    @Volatile
    private var liveNowShownAtMs: Long? = null

    // live.26 settled screens: the board last published; a new Live now board settles only on the view shown.
    @Volatile
    private var lastShownBoard: SportsLiveBoard? = null

    // #510: the Live now games ESPN had in play on a shown board ([SportsLiveSettledRows.rememberInPlay]).
    @Volatile
    private var liveNowInPlay: Set<String> = emptySet()

    // G8: the profile [liveNowInPlay] was learned under; another profile starts with none.
    @Volatile
    private var liveNowInPlayProfile: Any? = null

    // live.29 step 6 (G5): a key was pressed since the section opened (this view model): the first cold open's settle ends.
    @Volatile
    private var keySinceOpen = false

    // live.29 step 6 (G5): the first cold open's settle is over (it runs once per view model), and when it started.
    @Volatile
    private var truthSettleDone = false
    @Volatile
    private var truthSettleSinceMs: Long? = null

    // live.29 step 6: the last Live now build read the truth pass (null: none built yet); a switch lays it out afresh.
    private var liveNowTruthMode: Boolean? = null

    // live.29 step 6 (review #528 M1): when each ended Live now row was first seen ended, for the profile it was seen
    // under; read and written by the state build only.
    private var truthEndedSince: Map<String, Long> = emptyMap()
    private var truthEndedProfile: Int? = null

    // O (live.25): when the section stopped being watched (hidden, or ambient up); null while watched.
    private var unwatchedSinceMs: Long? = null

    // O (live.25): back after a long absence ([SportsLiveCalmOpen.longAbsence]), Live now is a fresh open: as built, with
    // no calm or browse hold, until the first board of a newer load than the one the absence left ([absentListAtMs]).
    @Volatile
    private var freshAfterAbsence = false
    @Volatile
    private var absentListAtMs: Long? = null
    @Volatile
    private var lastListAtMs: Long? = null

    // M3 (live.25 RC2): a Player round trip is no idle absence. When a player opens it is noted (with the time); if the
    // section is then left within PLAYER_LEAVE_MS, coming back (at any length of absence) puts focus on the game PLAYING
    // now (the mini player's, else the zap session's: the last game zapped to, not the one launched), or on its nearest
    // row when the board dropped it ([returnAnchor]), instead of falling to the first row.
    private var playerLaunchAtMs: Long? = null
    private var leftForPlayer = false
    private val matchdayPlayGuard = MatchdayPlayGuard()
    private var returnAnchor: ReturnAnchor? = null

    private class ReturnAnchor(val id: String, val rowIds: List<String>)

    /** The selected row: the one chosen if listed; else, back from the Player, the nearest to it (M3); else the first. */
    private fun selectedIdOf(selection: Selection, visible: List<SportsLiveItem>): String? =
        selection.itemId?.takeIf { id -> visible.any { it.id == id } }
            ?: returnAnchor?.takeIf { selection.tab == SportsLiveTab.LIVE_NOW && it.id == selection.itemId }?.let {
                sportsLiveNearestRow(it.rowIds, it.id, visible.map { row -> row.id })
            }
            ?: visible.firstOrNull()?.id

    // The mini player's game while it plays (TV QA BUG7): it stays listed.
    @Volatile
    private var miniPlayingNow: String? = null

    // The titles hidden from Live Now (#134), as last read.
    @Volatile
    private var hiddenNow: Set<String> = emptySet()


    // The section is on screen (resumed): only then are links checked (#60 phase 2).
    @Volatile
    private var screenVisible = false
    private var focusProbeJob: Job? = null

    // Latest Data saver value; the on-focus probe is skipped while it is on.
    @Volatile
    private var dataSaverActive = false

    // Bucketing a large channel list is the expensive step, so selection changes do not repeat it,
    // and it runs off the main thread.
    // A team list landing or a team identified (live.18) buckets the same load again, so copies that resolve to
    // the same teams fold without waiting for the next catalog refresh; Live now's focused card stays put
    // ([sportsLiveKeepFocused]), unless it folded into another card: that card is its game (#785).
    // RC regression (#143): bucketing the whole load (4-6 s on the onn) ran every few seconds while team lists and
    // identities kept landing; now at most once per rebucketGapMs after the first.
    // live.26: Upcoming opened while its sorting is stale ([SortInputs.upcomingStale]) sorts again at once, outside the
    // debounce and the gap.
    private val upcomingResorts = MutableStateFlow(0)
    @OptIn(FlowPreview::class)
    private val rebucket: Flow<Unit> =
        merge(directoryChanges.debounce(REBUCKET_DEBOUNCE_MS).firstThenCoalesce(rebucketGapMs), upcomingResorts.drop(1).map { })
            .onStart { emit(Unit) }

    // live.24: Upcoming's days and sports asked for so far this visit ([showUpcomingDay], All sports).
    private val upcomingAsk = MutableStateFlow(UpcomingAsk(days = upcomingWindowDays ?: SportsLiveUpcomingWindow.NEAR_DAYS))

    private val upcomingInputs: Flow<UpcomingInputs?> =
        if (upcomingWindowDays == null || sharedBuckets == null) {
            flowOf(null)
        } else {
            combine(upcomingAsk, mySports, repo.followedTeams) { ask, sports, followed -> UpcomingInputs(ask, sports, followed) }.distinctUntilChanged()
        }

    // live.20 C1: the next tip-off (or live window's end) of the shown list; when it passes, the list is bucketed again,
    // so a game moves from Upcoming to Live now on time without a catalog refresh.
    private val kickoffs = MutableStateFlow(0L)
    private var kickoffJob: Job? = null
    private var kickoffTarget = Long.MIN_VALUE
    private var kickoffFired = Long.MIN_VALUE

    // The saved list (live.20 B1), read once: shown while there is no load yet.
    private var savedRead = false

    /** Whether the saved list was shown this visit (#669; debug timing's `snapshot=`). */
    @Volatile private var snapshotUsed = false
    private var saved: SportsLiveListSnapshot? = null

    // When the section was opened (debug timing lines).
    private val openedAtNs = System.nanoTime()
    private val firstStateLogged = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun sinceOpenMs(): Long = (System.nanoTime() - openedAtNs) / 1_000_000

    // live.24: the cold open's Live now went out before the other tabs were sorted (once per visit), and the last sorting out.
    private var liveFirstDone = false
    private var lastSorted: Bucketed? = null

    // #604: this collection of [bucketed] has emitted. The screen stops collecting 5 s after it leaves (the full player);
    // collected again, the sorting must send its list once even when nothing is new, or no state is built again.
    @Volatile
    private var bucketedEmitted = false

    /** What the last full sorting was built from, and at what time (live.25, #221). */
    private class SortInputs(
        val load: SportsLiveLoad,
        val claimedKeys: Set<String>,
        val addonOrder: List<String>,
        val stamp: Long,
        val upcoming: UpcomingInputs?,
        val atMs: Long,
        /** live.26: Upcoming's windowed sorting as listed, the directory stamp and time it was sorted at (null: none). */
        val upcomingBucket: SportsLiveUpcomingBucket? = null,
        val upcomingStamp: Long = stamp,
        val upcomingAtMs: Long = atMs
    ) {
        /** Upcoming was kept from a sorting under an older directory ([keptUpcoming]): it is sorted again once shown. */
        val upcomingStale: Boolean get() = upcomingBucket != null && upcomingStamp != stamp
    }

    @Volatile
    private var lastSortInputs: SortInputs? = null

    // #558 review F4: Upcoming's re-sort on opening, once the tab has settled.
    private var resortJob: Job? = null

    private fun resortUpcomingIfStale() {
        if (selectionState.value.tab == SportsLiveTab.UPCOMING && lastSortInputs?.upcomingStale == true) upcomingResorts.update { it + 1 }
    }

    /**
     * live.26: Upcoming's last sorting, kept when only the team directory moved since it, while Upcoming is not the tab
     * shown. On the TV each directory change (team lists and score matches landing after the open's score prefetch)
     * sorted Upcoming again in full (3-7 s, 3 times per open, competing with the first sport inference), for a tab
     * nobody was looking at. Kept only for the same load, catalogs, order and Upcoming ask, while no game changed tab by
     * the clock since it was sorted and the sorting is under [SportsLiveSharedBuckets.MAX_AGE_MS] old. A directory change
     * only folds copies or tells a team: its rows stay right meanwhile, and opening Upcoming sorts it again.
     */
    private fun keptUpcoming(
        latest: SportsLiveLoad,
        claimedKeys: Set<String>,
        addonOrder: List<String>,
        upcoming: UpcomingInputs?,
        items: List<SportsLiveItem>,
        now: Long
    ): SortInputs? = lastSortInputs?.takeIf { last ->
        upcoming != null && last.upcomingBucket != null && selectionState.value.tab != SportsLiveTab.UPCOMING &&
            last.load === latest && last.claimedKeys == claimedKeys && last.addonOrder == addonOrder && last.upcoming == upcoming &&
            now - last.upcomingAtMs in 0 until SportsLiveSharedBuckets.MAX_AGE_MS &&
            !SportsLiveItemBucketer.clockChangedBetween(items, last.upcomingAtMs, now)
    }

    /**
     * Runs between the cold open's Live now and the other tabs' sorting; tests hold it to see Live now first. #628 stage A2:
     * on screen, the sorting (1.5-2.7 s of CPU on the onn) waits for Live now's first board, at most [FIRST_BOARD_WAIT_MS].
     */
    @VisibleForTesting
    internal var afterLiveFirst: suspend () -> Unit = {
        if (screenEntered) withTimeoutOrNull(FIRST_BOARD_WAIT_MS) { liveNowFirstBoard.await() }
    }

    // #628 A2: the screen composed this view model (a section open, not a test's or a prewarm's view model).
    @Volatile
    private var screenEntered = false

    // #628 A2: Live now's first board with rows was published: the sorting and the truth hub's first pass go on.
    private val liveNowFirstBoard = CompletableDeferred<Unit>()

    // #628 A2: the section's open was noted (the first sorting's clock): read and written by the sorting only.
    private var openNoted = false

    private val bucketed = combineTransform(repo.claimedCatalogs, repo.latest, rebucket, kickoffs, upcomingInputs) { claimed, loaded, _, _, upcoming ->
        // #256: the profile this sorting is for, read before it starts: a switch while it runs never files it as the new one's.
        val owner = listCache.owner()
        // Never another install's list (a profile switch with its own address for the same addon).
        val latest = loaded?.takeIf { it.servesInstallsOf(claimed) }
        // Only items of catalogs claimed right now: the cache may still hold another profile's load.
        val claimedKeys = claimed.mapTo(HashSet()) { it.key }
        // Claimed catalogs come in the user's addon order, which picks a merged game's primary.
        val addonOrder = claimed.map { it.addon.id }.distinct()
        val now = nowMs()
        // #628 stage A2: the section's open. The first cold open's settle counts from here (not from its first build, ~1.1 s
        // later on the onn), and the truth hub's first pass waits for Live now's first board, at most FIRST_BOARD_WAIT_MS.
        if (!openNoted) {
            openNoted = true
            if (truthSettleSinceMs == null) truthSettleSinceMs = now
            truthSeam?.holdFirstPass(now + FIRST_BOARD_WAIT_MS)
        }
        if (latest == null) {
            // Stale-while-revalidate (live.20 B1): the profile's last list, moved by the clock, while the first load runs.
            savedTabs(claimed, now)?.let { (tabs, savedAtMs) ->
                scheduleKickoff(SportsLiveItemBucketer.nextClockChange(tabs.values.flatten(), now))
                emit(Bucketed(hasClaimed = true, hasLoad = true, tabs = tabs, listAtMs = savedAtMs).also { lastSorted = it })
                return@combineTransform
            }
            emit(Bucketed(hasClaimed = claimed.isNotEmpty(), hasLoad = false, tabs = bucket(emptyList(), now, addonOrder)))
            lastSortInputs = null
            return@combineTransform
        }
        val items = latest.items.filter { it.catalogKey in claimedKeys }
        val stamp = directoryStamp()
        // live.25 (#221): a signal with nothing new for the last sorting sorts nothing again: Upcoming was sorted 3 times in
        // one open on the TV (3-7 s each), one of them for a directory change the sorting before had already read (its
        // debounced signal landed after it). Same load, catalogs, order, directory, Upcoming ask, and no game changed tab.
        // live.26: not while Upcoming, kept from an older directory ([keptUpcoming]), is the tab shown.
        lastSortInputs?.let { last ->
            if (last.load === latest && last.stamp == stamp && last.claimedKeys == claimedKeys && last.addonOrder == addonOrder &&
                last.upcoming == upcoming && now - last.atMs in 0 until SportsLiveSharedBuckets.MAX_AGE_MS &&
                !SportsLiveItemBucketer.clockChangedBetween(items, last.atMs, now) &&
                !(last.upcomingStale && selectionState.value.tab == SportsLiveTab.UPCOMING)
            ) {
                // #604: collected again (back from the player), the last sorting is sent as it is: skipped, nothing
                // downstream had a list, so no tab's state was ever built again and every tab but Live now stayed loading.
                val resend = lastSorted.takeUnless { bucketedEmitted }
                SportsLiveDebugTiming.log { "sportsOpen stage=${if (resend != null) "bucketResent" else "bucketSkipped"} t=${sinceOpenMs()}" }
                resend?.let { emit(it) }
                return@combineTransform
            }
        }
        // Back on the section while the load it was built from is still the latest (live.20 B1): no bucketing again,
        // unless the team directory moved or a game started since.
        // live.24: a windowed Upcoming is kept by the shared sorting itself (per load, per days asked), never by the list cache.
        val reused = listCache.peek()?.takeIf {
            upcoming == null && it.load === latest && it.claimedKeys == claimedKeys && it.addonOrder == addonOrder && it.directoryStamp == stamp &&
                !SportsLiveItemBucketer.clockChangedBetween(items, it.builtAtMs, now)
        }
        var upcomingBucket: SportsLiveUpcomingBucket? = null
        val kept = if (sharedBuckets != null) keptUpcoming(latest, claimedKeys, addonOrder, upcoming, items, now) else null
        val tabs = if (reused != null) {
            SportsLiveDebugTiming.log { "sportsOpen stage=bucketReused t=${sinceOpenMs()}" }
            reused.tabs
        } else {
            val startedAt = System.nanoTime()
            // live.24: the cold open's first sorting sends Live now (~80 games) out at once, before Upcoming, Channels and
            // Replays (~3,800) are sorted; those tabs keep what they showed (the saved list) or wait as loading meanwhile.
            if (sharedBuckets != null && !liveFirstDone) {
                liveFirstDone = true
                val live = sharedBuckets.tab(latest, claimedKeys, addonOrder, SportsLiveTab.LIVE_NOW, now, stamp)
                val before = lastSorted?.tabs.orEmpty()
                emit(
                    Bucketed(
                        hasClaimed = claimed.isNotEmpty(), hasLoad = true, listAtMs = latest.loadedAtMs, fromLoad = true,
                        tabs = SportsLiveTab.entries.associateWith { tab -> if (tab == SportsLiveTab.LIVE_NOW) live else before[tab].orEmpty() },
                        sortingTabs = SportsLiveTab.entries.filter { it != SportsLiveTab.LIVE_NOW && before[it].isNullOrEmpty() }.toSet(),
                        lateCatalogKeys = latest.lateCatalogKeys
                    )
                )
                SportsLiveDebugTiming.log {
                    "sportsOpen stage=liveFirst ms=${(System.nanoTime() - startedAt) / 1_000_000} t=${sinceOpenMs()} rows=${live.size}"
                }
                afterLiveFirst()
            }
            val sorted = if (sharedBuckets != null && upcoming != null) {
                val window = SportsLiveUpcomingWindow(
                    zone = zone,
                    days = upcoming.ask.days,
                    mySports = upcoming.mySports.takeUnless { upcoming.ask.allSports },
                    followed = upcoming.followed
                )
                val windowed = kept?.upcomingBucket?.also {
                    SportsLiveDebugTiming.log { "sportsOpen stage=upcomingKept t=${sinceOpenMs()} rows=${it.rows.size}" }
                } ?: sharedBuckets.upcoming(latest, claimedKeys, addonOrder, now, window, stamp)
                upcomingBucket = windowed
                SportsLiveTab.entries.associateWith { tab ->
                    if (tab == SportsLiveTab.UPCOMING) windowed.rows else sharedBuckets.tab(latest, claimedKeys, addonOrder, tab, now, stamp)
                }
            } else {
                sharedBuckets?.all(latest, claimedKeys, addonOrder, now, stamp) ?: bucket(items, now, addonOrder)
            }
            sorted.also { tabs ->
                SportsLiveDebugTiming.log {
                    "sportsOpen stage=bucket ms=${(System.nanoTime() - startedAt) / 1_000_000} t=${sinceOpenMs()} items=${items.size} " +
                        tabs.entries.joinToString(" ") { (tab, list) -> "${tab.name}=${list.size}" }
                }
                // The early list of a first load is never the device's list (live.23 review L3): closed before the full
                // load lands, the next cold start would lack the slow addons' games.
                if (!latest.partial) listCache.save(
                    SportsLiveListSnapshot(
                        savedAtMs = latest.loadedAtMs, tabs = tabs, load = latest, claimedKeys = claimedKeys,
                        addonOrder = addonOrder, directoryStamp = stamp, builtAtMs = now, profile = owner
                    )
                )
            }
        }
        scheduleKickoff(SportsLiveItemBucketer.nextClockChange(items, now))
        // #117: the replays listed here are masked wherever else they are opened (Search, Library, Continue Watching).
        SportsLiveReplayGate.remember(tabs[SportsLiveTab.REPLAYS].orEmpty())
        val done = Bucketed(
            hasClaimed = claimed.isNotEmpty(), hasLoad = true, tabs = tabs, listAtMs = latest.loadedAtMs, fromLoad = true,
            upcomingPending = upcomingBucket?.pendingDates.orEmpty(), upcomingWaiting = upcomingBucket?.waitingBySport ?: 0,
            lateCatalogKeys = latest.lateCatalogKeys
        )
        lastSorted = done
        lastSortInputs = SortInputs(
            latest, claimedKeys, addonOrder, stamp, upcoming, now, upcomingBucket,
            upcomingStamp = kept?.upcomingStamp ?: stamp, upcomingAtMs = kept?.upcomingAtMs ?: now
        )
        // Upcoming opened while this kept it (the selection read above was Live now's).
        resortUpcomingIfStale()
        emit(done)
    }.onEach { bucketedEmitted = true }.onStart { bucketedEmitted = false }.flowOn(computeDispatcher)

    /** The saved list's tabs for [claimed] at [now], with when it was loaded; null when there is none to show. */
    private suspend fun savedTabs(claimed: List<ClaimedCatalog>, now: Long): Pair<Map<SportsLiveTab, List<SportsLiveItem>>, Long>? {
        if (claimed.isEmpty()) return null
        if (!savedRead) {
            savedRead = true
            saved = try {
                listCache.read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        val snapshot = saved ?: return null
        val startedAt = System.nanoTime()
        val tabs = SportsLiveListSnapshots.restore(snapshot, claimed, now) ?: return null
        snapshotUsed = true
        SportsLiveDebugTiming.log {
            "sportsOpen stage=restored ms=${(System.nanoTime() - startedAt) / 1_000_000} t=${sinceOpenMs()} " +
                "ageMin=${(now - snapshot.savedAtMs) / MINUTE_MS} live=${tabs[SportsLiveTab.LIVE_NOW].orEmpty().size}"
        }
        return tabs to snapshot.savedAtMs
    }

    /**
     * Buckets the list again just after [next] (live.20 C1): a start or a live window's end. Each moment once: a
     * clock that has not moved past it (tests) never schedules it again.
     */
    @Synchronized
    private fun scheduleKickoff(next: Long?) {
        if (next == null || next <= kickoffFired) return
        if (next == kickoffTarget && kickoffJob?.isActive == true) return
        kickoffJob?.cancel()
        kickoffTarget = next
        kickoffJob = viewModelScope.launch {
            delay((next - nowMs()).coerceAtLeast(0L) + KICKOFF_SLACK_MS)
            synchronized(this@SportsLiveViewModel) { kickoffFired = next }
            SportsLiveDebugTiming.log { "sportsOpen stage=kickoff t=${sinceOpenMs()}" }
            kickoffs.value = next
        }
    }

    // Followed teams' games first in every tab but Channels, where they are only marked (for the
    // card star); a follow change does not re-bucket.
    // Live now's, Upcoming's and Replays' unrouted two-team cards take the league their teams name (#132 P4),
    // again whenever the team directory changes (it bumps the logo revision). Channels are never inferred.
    // Titles hidden from Live Now (#134) are left off its list, and off Upcoming's (live.20: "Hide this" there).
    // RC regression (#143): a learned logo or identity re-pins at most once per pinSettleMs.
    // live.24: each card's inferred copy is kept, so a re-pin (a refreshed catalog, a follow, a hidden title, the open's
    // second step) infers only the cards it has not seen.
    // live.25 (#221): kept per card while what its inference read holds ([SportsLiveInferredSport.holds]), no longer
    // dropped for every card when a logo, a score match, an ESPN start or any team list moved (all ~750 cards were
    // inferred again 3-4 times per open on the TV, 2-18 s). By value: a re-bucketing rebuilds rows as new, equal objects.
    private var pinMemo = HashMap<SportsLiveItem, SportsLiveInferredSport>()

    private val pinned = combine(bucketed, repo.followedTeams, logoRevision.firstThenCoalesce(pinSettleMs), hiddenTitles) { bucketed, followed, _, hidden ->
        hiddenNow = hidden
        val startedAt = System.nanoTime()
        val before = pinMemo
        val memo = HashMap<SportsLiveItem, SportsLiveInferredSport>()
        var inferredCount = 0
        // #628 A2 (debug timing): what the pinning spends inferring.
        var inferNs = 0L
        val dupeRows = if (BuildConfig.IS_DEBUG_BUILD) LinkedHashMap<String, List<SportsLiveItem>>() else null
        fun inferred(item: SportsLiveItem): SportsLiveItem =
            memo.getOrPut(item) {
                before[item]?.takeIf { it.holds() } ?: run {
                    val at = System.nanoTime()
                    inferSport(item).also {
                        inferredCount++
                        inferNs += System.nanoTime() - at
                    }
                }
            }.item
        bucketed.copy(
            followed = followed,
            tabs = bucketed.tabs.mapValues { (tab, all) ->
                val listed = if (tab == SportsLiveTab.LIVE_NOW || tab == SportsLiveTab.UPCOMING) SportsLiveHiddenTitles.filter(all, hidden) else all
                val items = if (tab in INFERRED_TABS) listed.map { inferred(it) } else listed
                if (tab == SportsLiveTab.CHANNELS) {
                    SportsLiveItemBucketer.markFollowed(items, followed)
                } else {
                    SportsLiveItemBucketer.pinFollowed(items, followed).also { rows -> dupeRows?.put(tab.name, rows) }
                }
            }
        ).also {
            pinMemo = memo
            if (dupeRows != null) scheduleDupesLog(dupeRows)
            SportsLiveDebugTiming.log {
                "sportsOpen stage=pinned ms=${(System.nanoTime() - startedAt) / 1_000_000} t=${sinceOpenMs()} " +
                    "inferred=$inferredCount reused=${memo.size - inferredCount} inferMs=${inferNs / 1_000_000}"
            }
        }
    }.flowOn(computeDispatcher)

    private var dupesJob: Job? = null

    /**
     * Debug builds only (#669): rows that look like one game but did not merge (live.18), logged after the lists have
     * settled and off the pinning path. A newer pinning replaces a pending one; the log dedupes per pair anyway.
     */
    private fun scheduleDupesLog(rows: Map<String, List<SportsLiveItem>>) {
        dupesJob?.cancel()
        dupesJob = viewModelScope.launch(Dispatchers.Default) {
            delay(DUPES_LOG_DELAY_MS)
            val at = System.nanoTime()
            for ((tab, list) in rows) SportsLiveDupes.log(tab, list, nowMs())
            SportsLiveDebugTiming.log { "sportsOpen stage=dupesLog ms=${(System.nanoTime() - at) / 1_000_000} off=pinning" }
        }
    }

    /** What one full state build read, and what it built (live.20): a focus move alone reuses it ([stateForFocus]). */
    private class StateBuild(
        val pinned: Bucketed,
        val endedKeys: Set<String>,
        val selection: Selection,
        val inputs: EndedInputs,
        val mode: ScoresMode?,
        val linkDead: Map<String, SportsLiveLinkVerdicts.Dead>,
        val mySports: MySports,
        val tick: Long,
        /** Live now as built, before the keep step (null: no Live now tab). */
        val builtLiveNow: List<SportsLiveItem>?,
        /** How many of [builtLiveNow]'s first rows are live (the rest: the Just ended strip). */
        val builtLiveCount: Int,
        val state: SportsLiveUiState,
        /** live.29 step 6: the truth snapshot it was built with (null: the classic list). */
        val truth: TruthSnapshot? = null
    )

    // live.28: Live now's ESPN-covered games waiting for their feed's first answer (read on the state build only).
    private val scoreWait = SportsLiveScoreWait()

    // #374: bumped when a covered game's wait runs out with no ESPN answer, so it shows as before then, not at the next tick.
    private val waitWakes = MutableStateFlow(0L)
    private var waitWakeJob: Job? = null
    private var waitWakeAt: Long? = null
    // The latest deadline already woken for: never armed again (a clock that has not moved past it, as in tests, would
    // otherwise build, find the same deadline and re-arm forever).
    private var waitWakeFired = Long.MIN_VALUE

    /** One state build just after [deadline] (the score wait's), once per deadline; a later or no deadline replaces it. */
    @Synchronized
    private fun scheduleWaitWake(deadline: Long?) {
        if (deadline == waitWakeAt && waitWakeJob?.isActive == true) return
        waitWakeJob?.cancel()
        waitWakeAt = deadline
        waitWakeJob = deadline?.takeIf { it > waitWakeFired }?.let { at ->
            viewModelScope.launch {
                delay((at - nowMs()).coerceAtLeast(0L) + 1)
                synchronized(this@SportsLiveViewModel) { waitWakeFired = maxOf(waitWakeFired, at) }
                waitWakes.update { it + 1 }
            }
        }
    }

    // Each clock tick counts, so a tick (with nothing else new) still builds again.
    private var clockTicks = 0L
    private var lastBuild: StateBuild? = null
    // Live now as the last full build made it, before the keep step.
    private var lastBuiltLiveNow: List<SportsLiveItem>? = null
    private var lastBuiltLiveCount = 0

    /** Full state builds; tests read it. */
    @VisibleForTesting
    internal var stateBuilds = 0

    /** Runs as each state build's inputs come in, before the left-tab check (#558); tests move the tab here. */
    @VisibleForTesting
    internal var beforeStateBuild: (SportsLiveTab) -> Unit = {}

    val uiState: StateFlow<SportsLiveUiState> =
        combineTransform(
            pinned,
            repo.endedKeys,
            combine(selectionState, scoresMode, mySports) { selection, mode, sports -> Triple(selection, mode, sports) },
            combine(endedInputs, linkChecker?.dead ?: flowOf(emptyMap()), truth) { inputs, linkDead, snapshot -> Triple(inputs, linkDead, snapshot) },
            merge(clock, waitWakes.drop(1).map { }, SportsLiveUnconfirmedCards.shared.changes.drop(1).map { }).map { ++clockTicks }
        ) { pinned, endedKeys, (selection, mode, sports), (inputs, linkDead, truthSnapshot), tick ->
            // #579: the profile this build takes its inputs under; its rows become that profile's demand only.
            val buildProfile = truthSeam?.profile()
            beforeStateBuild(selection.tab)
            // #558: a selection whose tab the user has already left (focus walking the tab row while a build runs) builds
            // nothing: the builds run one at a time, so each tab passed through queued a full build (1-4 s on the TV while
            // a game decodes) ahead of the tab chosen. The newer selection is always built next.
            if (selection.tabSeq != selectionState.value.tabSeq) {
                SportsLiveDebugTiming.log { "sportsOpen stage=stateSkipped tab=${selection.tab.name}" }
                return@combineTransform
            }
            // A focus move alone (live.20): the last build with the new selection, unless it changes which rows Live now keeps.
            val focusState = stateForFocus(pinned, endedKeys, selection, inputs, mode, linkDead, sports, tick, truthSnapshot)
            val state = focusState
                ?: run {
                    val startedAt = System.nanoTime()
                    buildState(pinned, endedKeys, selection, inputs, mode, linkDead, sports, truthSnapshot, buildProfile).also {
                        // #143: what a tab switch, a scores update or a learned logo costs before any board is built.
                        SportsLiveDebugTiming.log { "sportsOpen stage=state ms=${(System.nanoTime() - startedAt) / 1_000_000} tab=${selection.tab.name}" }
                    }
                }
            // #558 review F3: focus left (or came back from) this tab while it was being built: not published. Shown, it
            // flipped the screen back to loading rows under a list the user had already returned to. The newer selection
            // is built next.
            if (selection.tabSeq != selectionState.value.tabSeq) {
                SportsLiveDebugTiming.log { "sportsOpen stage=stateDropped tab=${selection.tab.name}" }
                return@combineTransform
            }
            // Only a full build counts and becomes the last build; a focus move reuses it as is (live.20).
            if (focusState == null) {
                stateBuilds++
                ShownGamesLog.noteTab(state.selectedTab, state.visibleItems, boardScores.value.let { b -> b.scores.takeUnless { b.mode == null || b.mode == ScoresMode.OFF } }, state.justEnded.keys)
                lastBuild = StateBuild(pinned, endedKeys, selection, inputs, mode, linkDead, sports, tick, lastBuiltLiveNow, lastBuiltLiveCount, state, truthSnapshot)
            }
            emit(state)
        }
            // A rebuild never runs on the main thread (#143).
            .flowOn(computeDispatcher)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportsLiveUiState())

    /**
     * [uiState] as the screen draws it (#143): a focus move alone (only the selected id changed, which the screen never
     * reads) emits nothing, so a D-pad move no longer recomposes the whole section a second time, every row included.
     */
    val screenState: StateFlow<SportsLiveUiState> = sportsLiveCountedStateFlow(
        // I2 r5 (#1265): counts gated at each read, after the stored state, so a replayed stale state is gated too.
        uiState.distinctUntilChanged(::sportsLiveSameScreen)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportsLiveUiState())
    ) { nowMs() }

    private val boardScores = MutableStateFlow(SportsLiveBoardScores())

    /** The scores, Scores setting and reveals the screen shows: the Scoreboard and drawn cards read them. */
    fun setBoardScores(scores: SportsLiveBoardScores) {
        boardScores.value = scores
        // #1299: a Scores change (Hide chosen, a profile switch) reaches a running hover preview at once.
        applyPreviewFocus()
        // The big-game score's standings (#137): only leagues in My sports with games on screen (the precision rule).
        if (scores.mode != null && scores.mode != ScoresMode.OFF) {
            val sports = lastMySports
            val leagues = scores.scores.values.asSequence()
                .filter { it.individual == null && (it.state == ScoreState.PRE || it.state == ScoreState.IN) && sports.includes(it) }
                .map(StandingsRepository::leagueOf)
                .filter(StandingsRepository::covers)
                .distinct()
                .toList()
            if (leagues.isNotEmpty()) ensureStandings(leagues)
        }
    }

    /** My sports as the last state build read it (#146), for the standings' precision rule. */
    @Volatile
    private var lastMySports: MySports = MySports.DEFAULT

    // Channels phase 1: the picks' order is taken when Channels opens, the section comes back or a refresh is asked, so
    // a favorite added or removed never moves a row under focus; the ★ follows the picks at once.
    private val channelOrderTakes = MutableStateFlow(0)
    private val storedChannelPicks: Flow<SportsLiveChannelPicks> = channelPicks.catch { emit(SportsLiveChannelPicks.NONE) }

    /** The profile's channel picks now: the dual picker's Channels are its favourites and recent ones only (live.26, #222). */
    val channelPicksNow: StateFlow<SportsLiveChannelPicks> =
        storedChannelPicks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportsLiveChannelPicks.NONE)
    private val channelBrowseState = MutableStateFlow<SportsLiveChannelBrowse?>(null)

    /** Channels' browse view (phase 2): null while the tab shows its own sections. */
    val channelBrowse: StateFlow<SportsLiveChannelBrowse?> = channelBrowseState

    private val channelLists: Flow<SportsLiveChannelLists> =
        combine(
            sportsLiveFrozenOn(channelOrderTakes, storedChannelPicks),
            storedChannelPicks,
            channelBrowseState,
            channelCountries.catch { emit(null) }
        ) { order, now, browse, countries ->
            SportsLiveChannelLists(order, now.favorites, browse, countries, tvRegion)
        }.distinctUntilChanged()

    /** "Sports ›", "All channels ›" or "See all popular ›" on Channels (phase 2): the browse view of that kind. */
    fun openChannelBrowse(kind: SportsLiveChannelBrowseKind) {
        channelBrowseState.value = SportsLiveChannelBrowse(kind)
    }

    /** Back from the browse view, or its All / Sports only switch (null kind: back to the tab's sections). */
    fun closeChannelBrowse() {
        channelBrowseState.value = null
    }

    /** The browse view's All / Sports only switch. */
    fun setChannelBrowseKind(kind: SportsLiveChannelBrowseKind) {
        channelBrowseState.update { it?.copy(kind = kind) ?: SportsLiveChannelBrowse(kind) }
    }

    /** Find a channel (phase 2): the browse view lists the channels matching [query]. */
    fun setChannelQuery(query: String) {
        channelBrowseState.update { it?.copy(query = query) ?: SportsLiveChannelBrowse(SportsLiveChannelBrowseKind.ALL, query) }
    }

    /** The countries panel's Back (phase 2): saves the countries ticked ([SportsLiveChannelCountries.ALL]; null: yours). */
    fun setChannelCountries(countries: Set<String>?) {
        viewModelScope.launch { runCatching { saveChannelCountries(countries) } }
    }

    private fun takeChannelOrder() = channelOrderTakes.update { it + 1 }

    /** Hold OK → Add to / Remove from favorites on a channel (Channels phase 1); [favorite]: it shows as one now. */
    fun toggleChannelFavorite(item: SportsLiveItem, favorite: Boolean) {
        viewModelScope.launch { runCatching { updateChannelPicks { SportsLiveChannelFavorites.toggle(it, item, favorite) } } }
    }

    /** A channel started from the section (Channels phase 1): first in Recent. */
    /** #1103: OK on Matchday starts a game once; the same game again within the window is ignored, another game is not. */
    fun allowMatchdayPlay(item: SportsLiveItem): Boolean = matchdayPlayGuard.allow(item.streamKey, nowMs())

    fun onChannelPlayed(item: SportsLiveItem) {
        if (!item.isChannel) return
        val at = nowMs()
        viewModelScope.launch { runCatching { updateChannelPicks { SportsLiveChannelFavorites.played(it, item, at) } } }
    }

    /**
     * Each view's last board (#143): a tab opened again shows it at once while the fresh one is built, builds nothing
     * when nothing it reads changed, and keeps the rows that did not change ([SportsLiveBoard.reusingRows]).
     */
    // #610: the view model's clock, so a kept Live now board ages with it (tests pass virtual time).
    private val boardCache = SportsLiveBoardCache(now = { nowMs() })

    /** Upcoming's last pre-game matches (live.23 RC upshift): a board built before its feeds answer again keeps its sections. */
    private val knownMatches = SportsLiveKnownMatches()

    /** The standings the last board read, for Upcoming built ahead (same inputs as its normal build). */
    @Volatile
    private var lastStandings: Map<EspnLeague, Map<String, TeamStanding>> = emptyMap()

    /** Debug timing (#143): the tab just selected and when, until its first board is shown. */
    @Volatile
    private var tabOpening: Pair<SportsLiveTab, Long>? = null

    /** Debug timing (#563, #615): back on the section (from the player or not) and when it composed, until Live now's next board. */
    @Volatile
    private var returnTiming: Pair<Boolean, Long>? = null

    /** Debug timing (#615): the same return, until the screen draws Live now's board ([onLiveNowDrawn]). */
    @Volatile
    private var drawnTiming: Pair<Boolean, Long>? = null

    /** Upcoming's board built ahead while Live now is browsed (#143), so its first open shows at once. */
    private var prewarmJob: Job? = null

    /**
     * #608: Upcoming's visit, part of its boards' key: bumped by a tab or chip chosen, a manual refresh on Upcoming and a
     * profile or setting change (the kept boards dropped). Every board of a visit keeps the order of its first one shown.
     */
    private val upcomingVisits = MutableStateFlow(0)
    private val upcomingVisit: Int get() = upcomingVisits.value

    /** #608: the visit whose cold open holds its first board ([UPCOMING_HOLD_MS]); -1 for none. */
    @Volatile
    private var upcomingHoldVisit = -1

    /** #608: the visit whose hold has run out: its board shows as it is (part of the key, so it is sent then). */
    private val upcomingHoldOver = MutableStateFlow(-1)
    private var upcomingHoldJob: Job? = null

    /** #608: the Upcoming board first shown in [upcomingVisit] (its order is kept), and that visit. */
    private var upcomingShown: Pair<Int, SportsLiveBoard>? = null
    private val upcomingLock = Any()

    /**
     * What a board is built for: its inputs; for Upcoming (#608) also its visit, the card keys the score feeds confirmed
     * they do not have (readiness, [upcomingReady]) and whether the visit's hold has run out. Other tabs: the inputs alone.
     */
    private data class BoardKey(
        val inputs: SportsLiveBoardInputs,
        val visit: Int = 0,
        val unmatched: Set<String> = emptySet(),
        val holdOver: Boolean = false
    )

    /**
     * #608: what a tab opened shows at once (#143). For Upcoming only a recent board of a real build (never the one built
     * ahead) of the very games listed now (a refresh's new or gone games show as built), judged ready by the scores it was
     * built from while the visit waits ([landUpcoming]). Its order is then kept for the visit.
     */
    private fun instantBoard(key: BoardKey): SportsLiveBoard? {
        val inputs = key.inputs
        if (inputs.tab != SportsLiveTab.UPCOMING) return boardCache.instantFor(inputs)
        val (kept, keptInputs) = boardCache.keptFor(inputs, UPCOMING_KEPT_MAX_AGE_MS) ?: return null
        if (keptInputs.logoRevision == PREWARM_LOGO_REVISION || keptInputs.items != inputs.items) return null
        return landUpcoming(key, kept) { keptInputs.scores.scores.keys }
    }

    /** #608: a new visit of Upcoming ([upcomingVisit]); [hold]: its cold open waits up to [UPCOMING_HOLD_MS] for its board. */
    private fun openUpcomingVisit(hold: Boolean) {
        upcomingVisits.update { it + 1 }
        upcomingHoldJob?.cancel()
        if (!hold) {
            upcomingHoldVisit = -1
            return
        }
        val visit = upcomingVisit
        upcomingHoldVisit = visit
        upcomingHoldJob = viewModelScope.launch {
            delay(UPCOMING_HOLD_MS)
            upcomingHoldOver.value = visit
        }
    }

    /**
     * #608: Upcoming's [built] board as the screen may show it in [key]'s visit: laid out as the visit's first board
     * shown ([upcomingKeptOn]); the first one held (null) while the visit's cold open waits and it is not ready.
     */
    private fun landUpcoming(key: BoardKey, built: SportsLiveBoard, matched: () -> Set<String>): SportsLiveBoard? = synchronized(upcomingLock) {
        val shown = upcomingShown?.takeIf { (visit, board) -> visit == key.visit && board.shows(built.tab, built.filter) }?.second
        if (shown != null) return upcomingKeptOn(built, shown).also { upcomingShown = key.visit to it }
        if (upcomingHoldVisit == key.visit && !key.holdOver && !upcomingReady(built, matched(), key.unmatched)) return null
        upcomingShown = key.visit to built
        built
    }

    /** Builds a board; tests swap it to see where it runs. */
    @VisibleForTesting
    internal var buildBoard: suspend (SportsLiveBoardInputs) -> SportsLiveBoard = { SportsLiveBoard.build(it) }

    /** The tab of the board last published ([keptBoardSharing]: a held Live now board expires while nothing watches). */
    @Volatile
    private var shownTab: SportsLiveTab? = null

    /** The active profile's id, for a look that keeps state per profile (Matchday's held layout, #990). */
    val activeProfileId: Flow<Int?> = activeProfile

    /**
     * What the list draws (#71): the selected tab's items in the order shown, with the Scoreboard's rows
     * and the cards' drawn art, built on the compute dispatcher and published ready.
     * Only a change of what it shows builds again: a focus move does not. Null until the first one is built.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val board: StateFlow<SportsLiveBoard?> =
        combine(
            // live.26 TV (settled screens): only a state the screen draws a list for. A board built from the placeholder
            // or a loading state (no rows yet) was still the board shown when the first list's state landed, and the
            // screen read its zero rows as "Nothing live right now" until the real board followed (1-2 s on the TV).
            // #558: only the tab the user is on. A state built for a tab focus has since left (it was the tab when its build
            // started) builds no board: on the TV each such board (5-7 s) took a compute thread from the chosen tab's build.
            // Coming back to that tab re-reads it here, so its board is built then.
            // #608: a new Upcoming visit (or its hold running out) builds its board again even when nothing else changed.
            combine(uiState.filter { sportsLiveListsBoard(it) }, chosenTabState, upcomingHoldOver, upcomingVisits) { state, chosen, holdOver, _ ->
                Triple(state, chosen, holdOver)
            },
            // live.25 #226: back from the player, the current scores right after the stale first value, never a window later.
            boardScores.firstThenCoalesce(scoresSettleMs, SCORES_CATCH_UP_MS),
            repo.followedTeams,
            logoRevision,
            combine(
                standings,
                combine(channelLists, unmatchedScores, ::Pair),
                combine(combine(repo.claimedCatalogs, mySports, hiddenTitles, ::Triple), activeProfile, protectionScope, ::Triple),
                ::Triple
            )
        ) { (state, chosen, holdOver), scores, followed, revision, (books, listsAndUnmatched, profileIdAndProtection) ->
            val (lists, unmatched) = listsAndUnmatched
            // #143: another profile or setting drops every tab's kept board before any is shown again; so does a
            // spoiler protection change (a Watch later save, Hide my teams' scores; review S2).
            val (profile, profileId, protection) = profileIdAndProtection
            val (claimed, sports, hidden) = profile
            val generationBefore = boardCache.generation
            boardCache.scopeTo(SportsLiveBoardScope(profileId, claimed.mapTo(HashSet()) { it.key }, sports, hidden, followed, scores.mode, protection))
            // #608: a dropped scope (follow, My sports, Scores, profile) is a new visit of Upcoming, laid out afresh.
            if (boardCache.generation != generationBefore) upcomingVisits.update { it + 1 }
            if (liveNowInPlayProfile != profileId) {
                liveNowInPlayProfile = profileId
                liveNowInPlay = emptySet()
            }
            lastStandings = books
            // #558 review F2: another input changing while the chosen tab's state is still being built never builds a
            // board for the tab left (the scope above still applies at once).
            if (state.selectedTab != chosen) return@combine null
            // #610: back after more than the live age (the player), the state kept from before it still has its LIVE
            // marks, scores and clocks: Live now waits on loading rows for the state built at the current time.
            // I2 (#1265): a stale state's board is built again from its inputs with every row unanswered (Checking).
            val stale = sportsLiveStaleLiveNow(state, nowMs())
            val inputs = sportsLiveBoardInputsOf(
                state = state,
                tab = state.selectedTab,
                filter = state.selectedFilter,
                items = state.visibleItems,
                scores = scores,
                followed = followed,
                logoRevision = revision,
                standings = books,
                channelLists = lists,
                unmatched = unmatched
            ).let {
                // #1265 r2 (review B1): nor any ESPN copy, final or badge of before the absence; the state built now reads them.
                if (stale) it.copy(unansweredAll = true, scores = it.scores.copy(scores = emptyMap()), ended = emptyMap(), truth = emptyMap(), why = emptyMap(), excitement = emptyMap()) else it
            }
            if (inputs.tab != SportsLiveTab.UPCOMING) return@combine BoardKey(inputs)
            // #608: Upcoming's visit is in its key, so a new visit always builds (or reuses) its board, even with the same
            // inputs (a quick hop off the tab and back, a setting change during the hold); never left on loading rows.
            val visit = upcomingVisit
            val keys = inputs.items.mapTo(HashSet()) { it.streamKey }
            BoardKey(inputs, visit, unmatched.filterTo(HashSet()) { it in keys }, holdOver = holdOver == visit)
        }
            .filterNotNull()
            .distinctUntilChanged()
            // F21: an update of the same tab and filter lets the board being built finish (the newest follows); another
            // tab, filter or Upcoming visit cancels it.
            // #143: a tab or filter opened again shows its last board at once ([SportsLiveBoardCache.shownFor]).
            .mapFinishing(
                supersedes = { running, next ->
                    running.inputs.tab != next.inputs.tab || running.inputs.filter != next.inputs.filter || running.visit != next.visit
                },
                instant = { key -> instantBoard(key) }
            ) { key ->
                val inputs = key.inputs
                val generation = boardCache.generation
                withContext(computeDispatcher) {
                    // Live.23 RC upshift: Upcoming's matches as last seen, so a board built before its feeds answer again
                    // keeps its Games to watch and times ([SportsLiveKnownMatches]).
                    knownMatches.learn(inputs.scores.scores, generation)
                    // Nothing it reads changed since it was built (back on a tab within the minute): no build at all. Not
                    // Channels, whose Popular now also reads the links found dead this session (outside the inputs).
                    val built = (if (inputs.tab != SportsLiveTab.CHANNELS) boardCache.reusable(inputs) else null) ?: run {
                        val startedAt = System.nanoTime()
                        // #143: unchanged rows keep their instances, so the list redraws only the rows that changed.
                        // live.26 settled screens: once Live now is settled, rows stay where the shown board had them.
                        // #510: a game ESPN had in play, or the focused one, ends in its place, after any gap in ESPN's answer.
                        buildBoard(knownMatches.fill(inputs)).let { built ->
                            if (inputs.settled) built.settledOn(settleBaseFor(inputs), liveNowInPlay, selectionState.value.itemId) else built
                        }
                            // #610 review F1: stamped, so the screen never draws a Live now board over 90 s old.
                            .reusingRows(boardCache.shownFor(inputs)).copy(builtAtMs = nowMs()).also {
                            boardCache.putIfCurrent(generation, inputs, it)
                            SportsLiveDebugTiming.log {
                                "sportsOpen stage=board ms=${(System.nanoTime() - startedAt) / 1_000_000} t=${sinceOpenMs()} tab=${inputs.tab.name} items=${inputs.items.size}"
                            }
                        }
                    }
                    // #608: Upcoming as first shown this visit (held while a cold open waits); content updates in place.
                    if (inputs.tab != SportsLiveTab.UPCOMING) built
                    else landUpcoming(key, built) { knownMatches.fill(inputs).scores.scores.keys }
                }
            }
            .filterNotNull()
            .onEach(::onBoardShown)
            // live.24 RC review H2: back from the player, never the Live now board from before the game.
            .stateIn(
                viewModelScope,
                keptBoardSharing(5_000, SportsLiveBoardCache.LIVE_MAX_AGE_MS) { shownTab == SportsLiveTab.LIVE_NOW },
                null
            )

    /** Each board as it is published: the tab-open timing line, and Upcoming built ahead from Live now. */
    private fun onBoardShown(shown: SportsLiveBoard) {
        shownTab = shown.tab
        lastShownBoard = shown
        if (shown.tab == SportsLiveTab.LIVE_NOW) shown.rows?.let { liveNowInPlay = SportsLiveSettledRows.rememberInPlay(liveNowInPlay, it) }
        // #628 A2: Live now's first board with rows: the other tabs' sorting and the truth hub's first pass go on.
        if (shown.tab == SportsLiveTab.LIVE_NOW && !shown.rows.isNullOrEmpty() && liveNowFirstBoard.complete(Unit)) truthSeam?.releaseFirstPass()
        // #26: Report a problem says how many channels each source loaded and how many the countries list.
        shown.channels?.let { SportsLiveReportTrail.onChannels(it.report) }
        // #563: Back from the player (or another screen) to Live now's first fresh board, with what the screen holds then.
        // The first board after a return ends the timing whatever its tab (review L2): a return onto another tab logs
        // nothing. #615: timed from the screen's composition ([onScreenEntered]); what the user sees first is
        // `sportsBack stage=drawn` (the screen's, often a kept board).
        returnTiming?.let { (fromPlayer, at) ->
            returnTiming = null
            if (shown.tab == SportsLiveTab.LIVE_NOW) SportsLiveDebugTiming.log {
                "sportsBack stage=fresh ms=${(System.nanoTime() - at) / 1_000_000} fromPlayer=$fromPlayer rows=${shown.rows?.size ?: 0}"
            }
        }
        val opening = tabOpening
        if (opening != null && opening.first == shown.tab) {
            tabOpening = null
            SportsLiveDebugTiming.log {
                "tab ${shown.tab.name} ready in ${(System.nanoTime() - opening.second) / 1_000_000} ms rows=${shown.items.size}"
            }
        }
        if (shown.tab == SportsLiveTab.LIVE_NOW) prewarmUpcoming()
    }

    /**
     * live.26 settled screens: the board a settled Live now board keeps its rows from: the last one built for [inputs]' view
     * (profile-scoped, [SportsLiveBoardCache.scopeTo]), only while that view is the one on screen.
     */
    private fun settleBaseFor(inputs: SportsLiveBoardInputs): SportsLiveBoard? {
        val shown = lastShownBoard ?: return null
        if (!shown.shows(inputs.tab, inputs.filter) || shown.moreLive) return null
        return boardCache.shownFor(inputs)
    }

    /**
     * Upcoming's board, built ahead (#143): a while after Live now's list shows, while it is still the tab and the section
     * is on screen, Upcoming (All, no browse) is built once off the main thread from what is known now, so opening it
     * shows its games at once; the fresh board (with Upcoming's own scores and standings) follows as before. Its inputs
     * never equal a real build's (the logo revision is left unknown), so it is never taken as up to date.
     */
    /** The Upcoming list last built ahead ([prewarmUpcoming]). */
    private var prewarmedItems: List<SportsLiveItem>? = null

    private fun prewarmUpcoming() {
        if (prewarmJob?.isActive == true || boardCache.has(SportsLiveTab.UPCOMING, null)) return
        prewarmJob = viewModelScope.launch {
            delay(PREWARM_DELAY_MS)
            val selection = selectionState.value
            if (selection.tab != SportsLiveTab.LIVE_NOW || !screenVisible || ambientShowing) return@launch
            if (selection.filterByTab[SportsLiveTab.UPCOMING] != null || boardCache.has(SportsLiveTab.UPCOMING, null)) return@launch
            // Upcoming's scoreboards for today and tomorrow too, so its games match at once on open (capped in the repository).
            // Not under Data saver (live.23 review F4), as the link prefetch.
            // #608: awaited (at most PREWARM_SCORES_WAIT_MS) before the build, so ESPN's answers are cached when Upcoming opens
            // (its cards are matched only then, quickly from them) and the fetch and the build never compete on a weak TV;
            // still only after Live now has drawn (fact-check (d)).
            if (SportsLiveDataSaver.prefetchAllowed(dataSaverActive)) {
                val asked = withTimeoutOrNull(PREWARM_SCORES_WAIT_MS) { prefetchUpcomingScores() }
                SportsLiveDebugTiming.log { "sportsOpen stage=prefetchScores requests=$asked" }
                val after = selectionState.value
                if (after.tab != SportsLiveTab.LIVE_NOW || !screenVisible || ambientShowing) return@launch
            }
            val generation = boardCache.generation
            val state = uiState.value
            val items = state.tabs[SportsLiveTab.UPCOMING].orEmpty()
            // Once per load (RC regression): a kept board dropped by a scope change is not built ahead again for it.
            if (items.isEmpty() || items === prewarmedItems) return@launch
            prewarmedItems = items
            // The same inputs as Upcoming's normal build (live.23 RC upshift): its scores as known, followed teams and
            // standings, so the board shown on open has the sections (Games to watch) the fresh one will have.
            val inputs = sportsLiveBoardInputsOf(
                state = state,
                tab = SportsLiveTab.UPCOMING,
                filter = null,
                items = items,
                scores = boardScores.value,
                followed = followedTeams.value,
                logoRevision = PREWARM_LOGO_REVISION,
                standings = lastStandings,
                channelLists = SportsLiveChannelLists.NONE,
                unmatched = emptySet()
            )
            val startedAt = System.nanoTime()
            val built = withContext(computeDispatcher) { buildBoard(knownMatches.fill(inputs)) }
            if (!boardCache.has(SportsLiveTab.UPCOMING, null)) boardCache.putIfCurrent(generation, inputs, built)
            SportsLiveDebugTiming.log { "sportsOpen stage=prewarm ms=${(System.nanoTime() - startedAt) / 1_000_000} tab=UPCOMING items=${items.size}" }
        }
    }

    /** The active profile's followed teams, for the card menu's Follow / Unfollow labels. */
    val followedTeams: StateFlow<List<FollowedTeam>> =
        repo.followedTeams.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // #714: declared before the init block that combines it (see setMatchdayPreview).
    private val matchdayPreview = MutableStateFlow<MainCardPreviewPlay?>(null)

    private val previewController = SportsLivePreviewController(viewModelScope, previewResolve).apply {
        onTab(selectionState.value.tab)
    }

    /** The details pane's hover preview. */
    val preview: StateFlow<SportsLivePreviewState> = previewController.state

    init {
        fullLoadJob = launchFullLoad(force = false)
        // I2 (#1265): no J1 / live.26 hold: a saved list shows at once, its rows unanswered (Checking) until this visit's load.
        // An active mini player counts as the setting off; once it stops, a fresh settle starts.
        viewModelScope.launch {
            // #714: while Matchday is drawn its main card setting decides instead of Classic's hover setting.
            combine(hoverPreviewEnabled, miniPlayerActive, matchdayPreview) { enabled, mini, matchday ->
                !mini && if (matchday == null) enabled else matchday != MainCardPreviewPlay.POSTER
            }.collect(previewController::onEnabled)
        }
        viewModelScope.launch { miniPlayingId.collect { miniPlayingNow = it } }
        viewModelScope.launch { dataSaver.collect { dataSaverActive = it } }
        viewModelScope.launch { addSportMemory.catch { }.collect { addSportMemoryNow = it } }
        viewModelScope.launch { runCatching { dropRetiredPrefs() } }
    }

    /**
     * The card the preview may play: the focused card while the list or the details pane holds
     * focus and no dialog, menu or pick mode is open; null otherwise.
     */
    fun setPreviewFocus(item: SportsLiveItem?) {
        previewFocus = item
        applyPreviewFocus()
        // B2: a live row rested on is looked up, so OK on it starts on a found link; never under Data saver.
        prefetcher?.onFocus(
            item?.takeIf {
                selectionState.value.tab == SportsLiveTab.LIVE_NOW && sportsLiveAutoPlayEligible(it) &&
                    SportsLiveDataSaver.prefetchAllowed(dataSaverActive) &&
                    // live.20 1b: only my games are checked ahead; a random row rested on sends nothing (RC regression).
                    // #1377: Matchday's main card (the one card it passes here) is too, or its preview never finds a stream.
                    (isMyGame(it) || matchdayPreview.value != null)
            }
        )
    }

    /**
     * #714 M4-C: Matchday's main card preview mode while Matchday is drawn ([MainCardPreviewPlay.POSTER] until its inputs
     * are read), null when Matchday is not drawn (Classic's hover setting decides). The card itself comes through
     * [setPreviewFocus] and the same #1299 gate.
     */
    fun setMatchdayPreview(play: MainCardPreviewPlay?) {
        matchdayPreview.value = play
    }

    /** #714: the main card preview setting and Data saver as read (null: not read yet, so the main card stays a poster). */
    val mainCardPreviewSetting: StateFlow<MainCardPreviewSetting?> =
        mainCardPreviewSetting.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val mainCardHintOpens: StateFlow<Int?> = mainCardHintOpens.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun noteMainCardHintOpen() {
        viewModelScope.launch { noteMainCardHintOpen.invoke() }
    }
    val dataSaverRead: StateFlow<Boolean?> = dataSaver.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The focused card as the screen reports it; the preview gets it only while [sportsLivePreviewSpoilerSafe] (#1299). */
    private var previewFocus: SportsLiveItem? = null

    private fun applyPreviewFocus() =
        previewController.onFocus(previewFocus?.takeIf { sportsLivePreviewSpoilerSafe(it, boardScores.value) })

    private val prefetcher = prefetchHooks?.let { SportsLiveStreamPrefetcher(viewModelScope, it) }

    fun onPreviewFirstFrame(item: SportsLiveItem) = previewController.onFirstFrame(item)

    /** A key pressed on the section: a playing preview's idle stop waits again (live.20). */
    fun onPreviewKey() {
        // live.29 step 6 (G5): the user acts: Live now's first cold open no longer waits for the first covered answers (a
        // build now shows the list, whatever else the key changes).
        if (!keySinceOpen) {
            keySinceOpen = true
            if (!truthSettleDone && truthSettleSinceMs != null) waitWakes.update { it + 1 }
        }
        previewController.onKey()
    }

    fun onPreviewError(item: SportsLiveItem) {
        // The previewed stream failed to play: drop its cached resolve so it is re-resolved next time.
        onResolveFailed(item)
        previewController.onError(item)
    }

    /** [item]'s preview when it is playing on screen, stopped so the full player can take its stream over. */
    fun takeOverPreview(item: SportsLiveItem): SportsLivePreviewState.Playing? = previewController.takeOver(item)

    /** More… → Follow ‹team› (#134): follows [target]'s ESPN team, or unfollows every followed team that is it. */
    fun toggleFollow(target: FollowTarget) {
        viewModelScope.launch { repo.toggleFollowTarget(target) }
    }

    /** More… → Hide from Live Now (#134): [item]'s title leaves Live Now; Settings → More → Hidden brings it back. */
    fun hideFromLiveNow(item: SportsLiveItem) {
        viewModelScope.launch { hideTitle(SportsLiveHiddenTitles.titleOf(item.meta.name)) }
    }

    /** Hold OK → More… → Report a problem on a row (TV QA: remotes with no Play/Pause or Info to hold). */
    fun reportProblem() {
        report(REPORT_TRIGGER)
    }

    fun selectTab(tab: SportsLiveTab) {
        // The tab opens on its last chip (#79) while that chip still has games there, else on All.
        val remembered = selectionState.value.filterByTab[tab]?.takeIf { value ->
            val tabItems = uiState.value.tabs[tab].orEmpty()
            tabItems.any { it.matchesZapFilter(value, tab) }
        }
        val changed = tab != selectionState.value.tab
        // F23: focus coming back to the tab already selected changes nothing (it used to clear the selection, and the
        // stage jumped to the addon's first item).
        if (!changed) return
        // J1 + #143: back on Live now from another tab, its kept board shows at once and stays calm (rows in place, new
        // ones behind "N new"), so the fresh build never reshuffles the list just shown; leaving the screen builds afresh.
        // The add-sport card shows on Live now only: leaving it unanswered counts; coming back to Live now shows it.
        if (tab != SportsLiveTab.LIVE_NOW) leaveAddSportCard()
        tabOpening = tab to System.nanoTime()
        noteUpcomingFilter(tab, remembered)
        // #608: a new visit of Upcoming: its first board waits until ready ([upcomingReady]: a kept board that is shows at
        // once), at most UPCOMING_HOLD_MS. Scores Off has no Games to watch to wait for.
        val scoresOn = boardScores.value.mode.let { it != null && it != ScoresMode.OFF }
        openUpcomingVisit(hold = tab == SportsLiveTab.UPCOMING && scoresOn)
        // #558 review F2: the chosen tab first, so no board is built for a state of the tab being left meanwhile.
        chosenTabState.value = tab
        if (tab == SportsLiveTab.CHANNELS) takeChannelOrder() else channelBrowseState.value = null
        selectionState.update {
            it.copy(
                tab = tab, filter = remembered, itemId = null, browsing = false, moreLiveOpen = false,
                addSportShown = it.addSport != null && tab == SportsLiveTab.LIVE_NOW, tabSeq = it.tabSeq + 1
            )
        }
        // live.26: Upcoming kept from an older team directory while another tab showed is sorted again, once it has stayed
        // chosen a moment (#558 review F4: a tab focus only passes through re-sorted Upcoming in full, 3-7 s on the TV).
        resortJob?.cancel()
        resortJob = if (tab == SportsLiveTab.UPCOMING) {
            viewModelScope.launch {
                delay(SPORTS_LIVE_TAB_REFRESH_SETTLE_MS)
                resortUpcomingIfStale()
            }
        } else {
            null
        }
        previewController.onTab(tab)
        // The new tab's catalogs on its own cadence (#71).
        // #558: once the tab has stayed chosen a moment, so a tab focus only passes through refreshes nothing.
        if (changed) restartAutoRefresh(settleMs = SPORTS_LIVE_TAB_REFRESH_SETTLE_MS)
    }

    /** [value] is a sport, a group on the Channels tab, or [SportsLiveUiState.MY_TEAMS_FILTER]; null means All. */
    fun selectFilter(value: String?) {
        // Another filter lists other cards: the preview stops until a card is focused again.
        if (value != selectionState.value.filter) previewController.onFocus(null)
        noteUpcomingFilter(selectionState.value.tab, value)
        // #608: another chip on Upcoming is a new visit, shown as built.
        if (selectionState.value.tab == SportsLiveTab.UPCOMING && value != selectionState.value.filter) openUpcomingVisit(hold = false)
        selectionState.update {
            val remembered = if (value == null) it.filterByTab - it.tab else it.filterByTab + (it.tab to value)
            // My sports or My teams picked in My sports ▾ leaves More live's or All sports' view (gemini review #4).
            it.copy(filter = value, filterByTab = remembered, moreLiveOpen = false, moreLiveAll = false)
        }
    }

    /** live.24: All sports picked on Upcoming sorts the games My sports left waiting, from then on this visit. */
    private fun noteUpcomingFilter(tab: SportsLiveTab, filter: String?) {
        if (tab == SportsLiveTab.UPCOMING && filter == SportsLiveUiState.ALL_SPORTS_FILTER) upcomingAsk.update { it.copy(allSports = true) }
    }

    /**
     * live.24: the viewer went to Upcoming's [date] (its day tab, Later › past the last sorted day, the list's end): that
     * day and every one before it are sorted, once per load. A day already sorted asks nothing.
     */
    fun showUpcomingDay(date: LocalDate) {
        val today = Instant.ofEpochMilli(nowMs()).atZone(zone).toLocalDate()
        val days = (ChronoUnit.DAYS.between(today, date) + 1).coerceIn(0L, MAX_UPCOMING_DAYS.toLong()).toInt()
        if (days > upcomingAsk.value.days) upcomingAsk.update { it.copy(days = maxOf(it.days, days)) }
    }

    /**
     * The user pressed a key on the section (#79): a selected chip whose games have all gone, kept
     * shown with 0 until now, falls back to All. True when it did.
     */
    fun onUserMoved(): Boolean {
        if (!uiState.value.selectedFilterEmpty) return false
        selectFilter(null)
        return true
    }

    /**
     * Live now's content (list, strip, stage) holds focus ([focused]) or lets it go (F6, TV QA BUG7): while it does,
     * the list keeps its rows, order and count; new rows wait behind "N new" on Refresh ([showNewRows]).
     */
    fun setBrowsing(focused: Boolean) {
        if (selectionState.value.browsing != focused) selectionState.update { it.copy(browsing = focused) }
    }

    /** Add on the "Add ‹sport› to My sports?" card: the sport goes into My sports; the card goes. */
    fun acceptAddSport() {
        val sport = selectionState.value.addSport ?: return
        selectionState.update { it.copy(addSport = null, addSportShown = false) }
        viewModelScope.launch { runCatching { addMySport(sport) } }
    }

    /** Not now on the card: that sport is not asked about again. */
    fun declineAddSport() {
        val sport = selectionState.value.addSport ?: return
        selectionState.update { it.copy(addSport = null, addSportShown = false) }
        viewModelScope.launch { runCatching { saveAddSportMemory { it.decline(sport) } } }
    }

    /**
     * The card left unanswered (another tab, the player, another screen): it shows again next time, until it was left
     * [SportsLiveAddSportPrompt.MAX_IGNORES] times; then that sport is not asked about again.
     */
    private fun leaveAddSportCard() {
        val selection = selectionState.value
        val sport = selection.addSport ?: return
        if (!selection.addSportShown) return
        val next = addSportMemoryNow.ignore(sport)
        addSportMemoryNow = next
        selectionState.update { it.copy(addSport = sport.takeIf { next.asks(it) }, addSportShown = false) }
        viewModelScope.launch { runCatching { saveAddSportMemory { it.ignore(sport) } } }
    }

    /** OK on Live now's "More live" row: its view, the games My sports leaves out by sport. */
    fun openMoreLive() {
        selectionState.update { it.copy(moreLiveOpen = true, moreLiveAll = false, itemId = null, filter = null, filterByTab = it.filterByTab - it.tab) }
    }

    /** OK on "All sports" in My sports ▾ (live.26 decision): the same view, with EVERY live game by sport. */
    fun openAllSports() {
        // ★ My teams gives way (gemini review #4): the view lists every live game, never only the followed ones.
        selectionState.update { it.copy(moreLiveOpen = true, moreLiveAll = true, itemId = null, filter = null, filterByTab = it.filterByTab - it.tab) }
    }

    /** Back from the "More live" view: Live now's own list again. */
    fun closeMoreLive() {
        selectionState.update { it.copy(moreLiveOpen = false, moreLiveAll = false, itemId = null) }
    }

    /** "N new" on Refresh (TV QA Q5): Live now as it is now, the waiting rows in their places; then frozen again. */
    fun showNewRows() {
        selectionState.update { it.copy(thaw = it.thaw + 1) }
    }

    /**
     * A Live now item the user settles on (selected for [FOCUS_PROBE_DELAY_MS]) has its streams
     * re-probed when the last probe is stale; scrolling past items probes nothing.
     */
    fun selectItem(id: String?) {
        returnAnchor = null
        selectionState.update { it.copy(itemId = id) }
        focusProbeJob?.cancel()
        if (id == null || selectionState.value.tab != SportsLiveTab.LIVE_NOW) return
        // Data saver: resolve/probe only on explicit play or zap-settle, never on mere focus.
        if (!SportsLiveDataSaver.onFocusProbeAllowed(dataSaverActive)) return
        focusProbeJob = viewModelScope.launch {
            delay(FOCUS_PROBE_DELAY_MS)
            val selection = selectionState.value
            if (selection.tab != SportsLiveTab.LIVE_NOW || selection.itemId != id) return@launch
            uiState.value.tabs[SportsLiveTab.LIVE_NOW]?.firstOrNull { it.id == id }?.let(repo::reprobeIfStale)
        }
    }

    /**
     * [target]'s player is opening: its zap session, as [startZapSession]; none for a replay (G4), which plays alone
     * under its clean title (no ▲▼ over the Replays list's raw titles, no live guide, no mini player on Back).
     */
    fun startZapSession(target: SportsLiveZapTarget, matchdayLineup: List<SportsLiveItem>? = null) {
        if (target.replay) SportsLiveZapSessions.clear() else startZapSession(target.item, matchdayLineup)
    }

    /**
     * Before [item] is played: the player may zap through this tab, the filter's games first. On Live
     * now the session has every game of the tab, whatever the filter, so the player's panel opens on
     * All (#68); other tabs keep the list shown. A game the list lacks still gets its session (#583). A replay starts
     * none, by whatever path it is played (the Stream screen too: G4, never a frozen lineup over replays' raw titles).
     */
    fun startZapSession(item: SportsLiveItem, matchdayLineup: List<SportsLiveItem>? = null) {
        if (item.kind == SportsLiveKind.REPLAY) {
            SportsLiveZapSessions.clear()
            return
        }
        val state = uiState.value
        // More live's games are zapped only among themselves, when one of them is played (user 2026-11-21).
        val moreLive = state.moreLive.flatMap { it.items }
        // A More live game played: the next Live now offers adding its sport to My sports, once per sport (never for an
        // Other stream, live.27: no game of any sport).
        val streamKeys = state.moreLive.filter { it.key == SportsLiveMoreLive.OTHER_STREAMS }.flatMap { it.items }.mapTo(HashSet()) { it.streamKey }
        if (item.streamKey !in streamKeys && moreLive.any { it.streamKey == item.streamKey }) {
            SportsLiveMoreLive.promptFor(item, lastMySports, addSportMemoryNow.notAsked)?.let { sport ->
                selectionState.update { it.copy(addSport = sport, addSportShown = false) }
            }
        }
        // All sports' view (gemini final review #9): a game played there zaps through every game it lists, in its order.
        val allSports = state.moreLiveViewGroups?.flatMap { it.items }
            ?.takeIf { shown -> state.moreLiveOpen && state.moreLiveAll && shown.any { it.streamKey == item.streamKey } }
        // #342: started from Matchday, the lineup is its screen as drawn (stage, then shelves), never Classic's list.
        val matchday = matchdayLineup?.takeIf { it.any { game -> game.streamKey == item.streamKey } }
        val playedFromMoreLive = matchday == null && allSports == null && moreLive.any { it.streamKey == item.streamKey }
        playerLaunchAtMs = nowMs()
        val (items, tab) = when {
            matchday != null -> matchday to SportsLiveTab.LIVE_NOW
            allSports != null -> allSports to state.selectedTab
            playedFromMoreLive -> moreLive to state.selectedTab
            else -> sportsLiveZapSource(state.selectedTab, item, state.zapItems, state.tabs[SportsLiveTab.LIVE_NOW].orEmpty())
        }
        // live.25 (#225): started from Live now's list, the panel, the guide and CH± follow it as shown (calm order kept).
        val seed = if (matchday != null || (allSports == null && !playedFromMoreLive && state.selectedTab == SportsLiveTab.LIVE_NOW)) items.map { it.streamKey } else null
        val session = SportsLiveZapSession.forPlay(
            items = items,
            item = item,
            tab = tab,
            // The All sports and More live views walk their own games (TV F4): the panel's list does not replace them.
            filter = if (matchday != null) null else if (allSports != null || playedFromMoreLive) SportsLiveUiState.ALL_SPORTS_FILTER else state.selectedFilter.takeIf { tab == state.selectedTab },
            returnToHomeOnBack = false
        ).copy(seed = seed)
        SportsLiveZapSessions.start(session)
    }

    fun refresh(force: Boolean = true) {
        // A manual refresh also forgets ended verdicts: those games show and are re-checked on focus.
        if (force) repo.clearEnded()
        // #608: a refresh asked for on Upcoming shows its result as built (a new visit).
        if (force && selectionState.value.tab == SportsLiveTab.UPCOMING) openUpcomingVisit(hold = false)
        takeChannelOrder()
        fullLoadJob = launchFullLoad(force)
    }

    /** Every claimed catalog (opening the section, a manual refresh); each kind counts as fetched now. */
    private fun launchFullLoad(force: Boolean): Job {
        // Set before launching so the first frame already shows loading rather than an empty section.
        selectionState.update { it.copy(isRefreshing = true) }
        return viewModelScope.launch {
            SportsLiveKind.entries.forEach { fetchedAtMs[it] = refreshClock() }
            load(force)
        }
    }

    /**
     * The section is on screen (resumed) or not. While it is, and no ambient mode or screensaver is up, the
     * selected tab's catalogs refresh on that tab's cadence ([SportsLiveRefreshPlan], #71): only its own
     * catalogs, and never while the last fetch is fresher than its interval. Hidden (the player, another
     * screen, the background), nothing refreshes.
     */
    fun onScreenVisible(visible: Boolean) {
        val wasWatched = watched()
        // The preview stops while the screen is hidden; coming back, it waits for a fresh settle.
        previewController.onVisible(visible)
        if (!visible) prefetcher?.stop()
        // Leaving the screen ends browsing (TV QA BUG7): Live now is as built when it comes back.
        if (!visible) {
            liveNowShown = false
            liveNowShownAtMs = null
            setBrowsing(false)
            leaveAddSportCard()
        } else {
            // Back on the section after a More live game: its card shows on Live now.
            selectionState.update { it.copy(addSportShown = it.addSport != null && it.tab == SportsLiveTab.LIVE_NOW) }
        }
        // live.29 step 5 (#532 review F8): hidden, Live now's rows are judged but no longer polled for the truth hub.
        truthSeam?.visible(visible)
        if (visible == screenVisible) return
        screenVisible = visible
        noteWatched(wasWatched)
        if (visible) takeChannelOrder()
        restartAutoRefresh(returning = visible)
    }

    /** Ambient mode, the screensaver or a dream shows over the section (#71): no preview, no refresh. */
    fun onAmbient(showing: Boolean) {
        previewController.onAmbient(showing)
        if (showing == ambientShowing) return
        val wasWatched = watched()
        ambientShowing = showing
        noteWatched(wasWatched)
        restartAutoRefresh()
    }

    private fun watched() = screenVisible && !ambientShowing

    /** O (live.25): watched again after a long absence, Live now's next fresh board shows as built ([freshAfterAbsence]). */
    private fun noteWatched(wasWatched: Boolean) {
        val watching = watched()
        if (watching == wasWatched) return
        val now = nowMs()
        if (!watching) {
            unwatchedSinceMs = now
            leftForPlayer = playerLaunchAtMs?.let { now - it in 0..PLAYER_LEAVE_MS } == true
            playerLaunchAtMs = null
            return
        }
        val since = unwatchedSinceMs ?: return
        unwatchedSinceMs = null
        // M3: back from the Player (any absence), focus goes to the game playing now (its nearest row if it is gone).
        val playingId = if (leftForPlayer) miniPlayingNow ?: SportsLiveZapSessions.current()?.current?.id else null
        leftForPlayer = false
        returnAnchor = playingId?.let { ReturnAnchor(it, shownLiveNow.map { row -> row.id }) }
        if (playingId != null && selectionState.value.tab == SportsLiveTab.LIVE_NOW) {
            selectionState.update { it.copy(itemId = playingId) }
        }
        if (SportsLiveCalmOpen.longAbsence(since, now, zone)) {
            absentListAtMs = lastListAtMs
            freshAfterAbsence = true
        }
        // I2 (#1265): a new visit; the list shown answers again only from a load of this visit (its rows read Checking till then).
        if (SportsLiveCalmOpen.newVisit(now - since)) {
            visitStartMs = now
            selectionState.update { it.copy(visit = it.visit + 1) }
        }
    }

    /**
     * O (live.25, review M2): the return refresh brought no newer load (it failed, or the list stayed): the fresh open ends,
     * and the list the absence left is calm again, so rows never move under focus for as long as no load lands.
     */
    private fun endFreshIfNothingNewer() {
        if (!freshAfterAbsence || repo.latest.value?.loadedAtMs != absentListAtMs) return
        freshAfterAbsence = false
    }

    /**
     * Debug timing (#615): the screen composed again at [atNanos] (Back from the player or another screen), before it
     * resumes: Live now's next fresh board ends it (`sportsBack stage=fresh`). From the resume, as before, the timing
     * missed the first frame (300-1000 ms on the onn) and, when the board shown had been kept, waited for the next one.
     */
    fun onScreenEntered(atNanos: Long) {
        screenEntered = true
        if (unwatchedSinceMs == null) return
        returnTiming = leftForPlayer to atNanos
        drawnTiming = leftForPlayer to atNanos
    }

    /**
     * Debug timing (#615): the screen drew Live now's board ([kept]: the one shown before the player) after a return:
     * `sportsBack stage=drawn`, the wait the user sees from the screen's composition (the #495 gate's number).
     */
    fun onLiveNowDrawn(kept: Boolean, rows: Int) {
        val (fromPlayer, at) = drawnTiming ?: return
        drawnTiming = null
        SportsLiveDebugTiming.log {
            "sportsBack stage=drawn ms=${(System.nanoTime() - at) / 1_000_000} kept=$kept fromPlayer=$fromPlayer rows=$rows"
        }
    }

    private val fullyDrawnLogged = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Debug timing (#628 stage A): the first frame drawn with Live now's [rows] since the section opened (this view model):
     * `sportsOpen stage=fullyDrawn t=<ms since open>`, the cold open's "fully drawn" as the user sees it. Home's own is
     * upstream's `ReportDrawnWhen` (logcat "Fully drawn"); the activity reports only one, so Live now logs its own.
     */
    fun onLiveNowFullyDrawn(rows: Int) {
        if (!fullyDrawnLogged.compareAndSet(false, true)) return
        val truthMode = liveNowTruthMode == true
        SportsLiveDebugTiming.log { "sportsOpen stage=fullyDrawn t=${sinceOpenMs()} rows=$rows espnFirst=$truthMode" }
    }

    /** [returning]: the section came back on screen (from the player, another screen, or the app in the background). */
    private fun restartAutoRefresh(returning: Boolean = false, settleMs: Long = 0L) {
        autoRefreshJob?.cancel()
        autoRefreshJob = null
        if (!screenVisible || ambientShowing) return
        val plan = SportsLiveRefreshPlan.of(selectionState.value.tab)
        val fresh = freshAfterAbsence
        if (plan == null && !returning && !fresh) return
        autoRefreshJob = viewModelScope.launch {
            // #558: a tab switch waits for the tab to settle (this job is cancelled when focus moves on).
            if (settleMs > 0L) delay(settleMs)
            // The section's opening load (or a manual refresh) first: it fetched this tab's catalogs too.
            fullLoadJob?.join()
            // live.20 C1: back on the section with a list over RETURN_STALE_MS old, the live catalogs (and the tab's own)
            // refresh at once, whatever the tab's cadence: the list must not wait minutes for its next round.
            // O (review M2): after a long absence whatever the age (a short one into another day too); if that refresh
            // brings nothing newer, the fresh open ends.
            if (returning || fresh) {
                val kinds = setOf(SportsLiveKind.EVENTS) + plan?.kinds.orEmpty()
                if (freshAfterAbsence || ageOf(kinds) >= RETURN_STALE_MS) {
                    refreshKinds(kinds)
                    endFreshIfNothingNewer()
                }
            }
            if (plan == null) return@launch
            val every = plan.everyMs
            if (every == null) {
                // Opened, not on a timer: only when its last fetch is older than its openStaleMs.
                if (ageOf(plan.kinds) >= plan.openStaleMs) refreshKinds(plan.kinds)
                return@launch
            }
            while (isActive) {
                val age = ageOf(plan.kinds)
                if (age >= every) {
                    refreshKinds(plan.kinds)
                    delay(every)
                } else {
                    delay(every - age)
                }
            }
        }
    }

    /** How long ago the least recently fetched of [kinds] was fetched; never: as old as can be. */
    private fun ageOf(kinds: Set<SportsLiveKind>): Long {
        var oldest = Long.MAX_VALUE
        for (kind in kinds) oldest = minOf(oldest, fetchedAtMs[kind] ?: return Long.MAX_VALUE)
        return refreshClock() - oldest
    }

    private suspend fun refreshKinds(kinds: Set<SportsLiveKind>) {
        // Stamped when asked, so a failing catalog is not asked again before its interval.
        kinds.forEach { fetchedAtMs[it] = refreshClock() }
        load(force = true, includeChannels = SportsLiveKind.CHANNELS in kinds, onlyKinds = kinds)
    }

    /** A failed load keeps the previous failures and items. */
    private suspend fun load(force: Boolean, includeChannels: Boolean = true, onlyKinds: Set<SportsLiveKind>? = null) {
        selectionState.update { it.copy(isRefreshing = true) }
        try {
            val result = repo.load(force, includeChannels, onlyKinds)
            selectionState.update {
                // A cached load (no fetch) counts once (#170).
                val sources = if (result.loadedAtMs == it.lastRefreshedMs) {
                    it.sources
                } else {
                    it.sources.after(
                        fetched = result.fetchedSources,
                        failed = result.failures.associate { failure -> failure.catalog.addon.id to failure.catalog.addon.displayName },
                        claimed = result.claimedSources,
                        nowMs = result.loadedAtMs
                    )
                }
                it.copy(failures = result.failures, lastRefreshedMs = result.loadedAtMs, sources = sources)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            selectionState.update { it.copy(isRefreshing = false) }
        }
    }

    /**
     * The last build's state for a selection that differs from its own only in the focused card (live.20: a D-pad move
     * rebuilt every tab's scoping, chips and counts): the same lists, with [selection]'s card selected. Null when anything
     * else changed, or when the new focus changes the rows Live now keeps ([sportsLiveKeepFocused]: a card a load dropped
     * leaves once focus moves off it), which takes a full build.
     */
    private fun stateForFocus(
        pinned: Bucketed,
        endedKeys: Set<String>,
        selection: Selection,
        inputs: EndedInputs,
        mode: ScoresMode?,
        linkDead: Map<String, SportsLiveLinkVerdicts.Dead>,
        mySports: MySports,
        tick: Long,
        truth: TruthSnapshot?
    ): SportsLiveUiState? {
        val last = lastBuild ?: return null
        if (last.pinned !== pinned || last.endedKeys !== endedKeys || last.inputs !== inputs || last.linkDead !== linkDead ||
            last.tick != tick || last.mode != mode || last.mySports != mySports || last.truth !== truth
        ) {
            return null
        }
        // #558: a tab switch's count alone (back on the tab built last, the one between skipped) changes nothing shown.
        if (last.selection.copy(itemId = null, tabSeq = 0L) != selection.copy(itemId = null, tabSeq = 0L)) return null
        // Report #25: Upcoming's started row kept for focus leaves once focus moves off it.
        if (upcomingHeldId != null && selection.itemId != upcomingHeldId) return null
        val built = last.builtLiveNow
        if (built != null) {
            val focusedId = selection.itemId.takeIf { selection.tab == SportsLiveTab.LIVE_NOW }
            // Same rule as the full build below (BUG7 freeze); any difference falls back to the full build.
            val kept = keptLiveNow(selection, built, last.builtLiveCount, focusedId, thawed = false, lateCatalogKeys = pinned.lateCatalogKeys).items
                .let { listed -> sportsLiveKeepFocused(shownLiveNow, listed, miniPlayingNow) }
            val shown = SportsLiveHiddenTitles.filter(kept, hiddenNow)
            val shownBefore = shownLiveNow
            if (shown.size != shownBefore.size || shown.indices.any { shown[it] !== shownBefore[it] }) return null
        }
        val visible = last.state.visibleItems
        val selectedId = selectedIdOf(selection, visible)
        return last.state.copy(selectedItemId = selectedId)
    }

    /**
     * Live now as shown after a build of [built] (F6, TV QA BUG7; J1): while it holds focus nothing moves at all
     * ([sportsLiveFreeze]); once it has been shown this visit, it stays calm ([sportsLiveCalm]: rows keep their order, a
     * row a load dropped goes, new rows wait for "N new"); otherwise as built. The focused card is never taken away.
     * [liveCount]: [built]'s first rows that are live; calm keeps their order, but a game that ended (or came back) still
     * moves between the live rows and the Just ended strip, which comes last as built.
     * [overIds]: the cards ESPN confirms over (O, live.25): browsed, they leave their rows at once, for the strip as built.
     * [lateCatalogKeys] (#657): the catalogs that answered after the early list; their new rows join below the focus
     * ([sportsLiveLateRows]) instead of waiting for "N new".
     */
    private fun keptLiveNow(
        selection: Selection,
        built: List<SportsLiveItem>,
        liveCount: Int,
        focusedId: String?,
        thawed: Boolean,
        overIds: Set<String> = emptySet(),
        lateCatalogKeys: Set<String> = emptySet()
    ): SportsLiveFrozenList {
        if (!thawed) {
            val lateIds = if (lateCatalogKeys.isEmpty()) {
                emptySet()
            } else {
                built.filter { item -> item.catalogKey in lateCatalogKeys || item.alternates.any { it.catalogKey in lateCatalogKeys } }
                    .mapTo(HashSet()) { it.id }
            }
            // The row the user is on (or last selected) on Live now; on another tab nothing of Live now is focused.
            val anchorId = selection.itemId.takeIf { selection.tab == SportsLiveTab.LIVE_NOW }
            fun withLate(list: SportsLiveFrozenList) = sportsLiveLateRows(list, built, liveCount, lateIds, anchorId)
            if (selection.tab == SportsLiveTab.LIVE_NOW && selection.browsing) {
                val frozen = sportsLiveFreeze(shownLiveNow, built)
                if (overIds.isEmpty()) return withLate(frozen)
                // O (live.25): a game ESPN confirms final is never held in a live row (it was, until a tab switch).
                val frozenIds = frozen.items.mapTo(HashSet()) { it.id }
                val items = frozen.items.filter { it.id !in overIds } +
                    built.drop(liveCount).filter { it.id in overIds && it.id in frozenIds }
                return withLate(frozen.copy(items = sportsLiveKeepFocused(shownLiveNow, items, focusedId)))
            }
            // Calm on another tab too (#143): Live now's kept board is what shows on return, so its rows keep their order.
            if (liveNowShown) {
                val calm = sportsLiveCalm(shownLiveNow, built)
                val liveIds = built.subList(0, liveCount.coerceIn(0, built.size)).mapTo(HashSet()) { it.id }
                val calmIds = calm.items.mapTo(HashSet()) { it.id }
                val items = calm.items.filter { it.id in liveIds } +
                    built.drop(liveCount).filter { it.id in calmIds && it.id !in liveIds }
                return withLate(calm.copy(items = sportsLiveKeepFocused(shownLiveNow, items, focusedId)))
            }
        }
        return SportsLiveFrozenList(sportsLiveKeepFocused(shownLiveNow, built, focusedId), emptyList())
    }

    /** Each tab's My sports scope as last worked out (RC regression: Upcoming's 2,000+ games scoped on every build). */
    private val scopeMemo = HashMap<SportsLiveTab, ScopeMemo>()

    private class ScopeMemo(val items: List<SportsLiveItem>, val mySports: MySports, val stamp: Long, val scoped: List<SportsLiveItem>)

    /**
     * [items] scoped to [mySports]: the same list (by identity) with the same My sports and team directory gives the last
     * answer. Only from the state build, which runs one at a time.
     */
    private fun scopedOnce(tab: SportsLiveTab, items: List<SportsLiveItem>, mySports: MySports, stamp: Long): List<SportsLiveItem> {
        scopeMemo[tab]?.let { memo -> if (memo.items === items && memo.mySports == mySports && memo.stamp == stamp) return memo.scoped }
        return SportsLiveMySportsScope.scope(items, mySports).also { scopeMemo[tab] = ScopeMemo(items, mySports, stamp, it) }
    }

    private fun buildState(
        bucketed: Bucketed,
        endedKeys: Set<String>,
        selection: Selection,
        inputs: EndedInputs,
        /** The Scores setting: only Show draws the excitement badges. */
        mode: ScoresMode? = null,
        /** Cards whose link check found them dead (#60 phase 2), with when. */
        linkDead: Map<String, SportsLiveLinkVerdicts.Dead> = emptyMap(),
        /** My sports (#146): scopes Live now, Upcoming and Replays. */
        mySports: MySports = MySports.DEFAULT,
        /** live.29 step 6 (#528): the truth snapshot under the ESPN-first list; null under the classic list. */
        truth: TruthSnapshot? = null,
        /** #579: the profile active when this build took its inputs ([SportsLiveTruthHub.Seam.profile]). */
        profileId: Int? = null
    ): SportsLiveUiState {
        lastMySports = mySports
        lastBuiltLiveNow = null
        lastBuiltLiveCount = 0
        val hasClaimed = bucketed.hasClaimed
        // A live game whose lookup found no streams is not over (#145): it stays where it is, dimmed as
        // "no streams yet", and is looked up again later. Games found over (#60: ESPN, or their addon) move
        // to the Just ended strip at the end: ESPN finals leave half an hour after they ended, estimated
        // ones stay (playable) until their addon drops them or six hours pass.
        val now = nowMs()
        var justEnded = emptyMap<String, EndedGame>()
        var heldBack = emptyList<SportsLiveItem>()
        var noStreams = emptySet<String>()
        var awaitingScore = emptySet<String>()
        var finals = emptySet<String>()
        var postponed = emptySet<String>()
        var notStarted = emptySet<String>()
        excitementHistory.observe(inputs.scores.values, now)
        var whyTags = emptyMap<String, WhyTag>()
        var otherEvents = emptyList<SportsLiveItem>()
        var otherStreams = emptyList<SportsLiveItem>()
        // #605 (review F5): the listed rows the truth pass calls Other streams (no game, or no sport and no start).
        var truthOthers = emptyList<SportsLiveItem>()
        var liveNowSettled = false
        // live.29 step 6: Live now's rows read from the truth pass (the ESPN-first list); null under classic.
        var truthRows: SportsLiveTruthRows? = null
        var truthHolding = false
        // I2 (#1265): no hold; Live now's rows show at once and read Checking until a load of this visit answers for them.
        val liveNowUnanswered = !SportsLiveCalmOpen.answered(
            bucketed.listAtMs.takeIf { bucketed.fromLoad },
            visitStartMs ?: now.also { visitStartMs = it }
        )
        // #628 stage A: the first cold open's settle counts from the section's first build under the ESPN-first list (its
        // loading rows, J1 included), not from its rows' first build: about 1 s from the open, then statuses fill in place.
        if (truth != null && truthSettleSinceMs == null && !truthSettleDone) truthSettleSinceMs = now
        val tabs = bucketed.tabs.mapValues { (tab, allItems) ->
            if (tab == SportsLiveTab.LIVE_NOW) {
                // live.29 step 5: every row Live now lists is the truth hub's LIVE_NOW demand; #579: for the profile this
                // build took its inputs under, so a build finishing after a profile switch never feeds the new profile.
                truthSeam?.invoke(allItems, profileId)
                // live.29 step 6 (#528): under the ESPN-first list the rows' statuses come from the truth pass (read at this
                // build's clock); classic keeps its own producers below.
                val truthNow = truth?.let { truthAt(it, now) }
                val fromTruth = truthNow?.let { snapshot ->
                    if (snapshot.profileId != truthEndedProfile) {
                        truthEndedProfile = snapshot.profileId
                        truthEndedSince = emptyMap()
                    }
                    SportsLiveTruthLiveNow.rows(allItems, snapshot, inputs.scores, now, truthEndedSince).also { truthEndedSince = it.endedSince }
                }
                // First cold open (G5): while no key was pressed, the loading rows stay until the first covered answers land,
                // at most SETTLE_MAX_MS from the section's first build (#628); once per view model, never on the way back from the player.
                if (fromTruth != null && !truthSettleDone && allItems.isNotEmpty()) {
                    val since = truthSettleSinceMs ?: now.also { truthSettleSinceMs = it }
                    if (SportsLiveTruthLiveNow.settleHolds(fromTruth.checking.size, keySinceOpen, since, now)) {
                        truthHolding = true
                        scheduleWaitWake(since + SportsLiveTruthLiveNow.SETTLE_MAX_MS)
                        return@mapValues emptyList<SportsLiveItem>()
                    }
                    truthSettleDone = true
                }
                truthRows = fromTruth
                // live.27: "A vs B" listings that are no game in progress (team channels, replays, passes) leave the list,
                // its counts and the strip for Other streams at its end, whatever My sports holds (SportsLiveOtherStreams).
                // #808: so do untimed listings no source confirms, past their sport's cap (the 30 s clock tick rebuilds the
                // list when one crosses it).
                val (listedGames, streams) = SportsLiveOtherStreams.split(allItems, now)
                otherStreams = SportsLiveHiddenTitles.filter(streams, hiddenNow)
                // H (live.23): listings that are no game and no event of their own leave the list for More live's Other.
                // With nothing picked in My sports there is no More live: they stay in the list, as before.
                val (tabItems, others) = if (mySports.isDefault) listedGames to emptyList<SportsLiveItem>() else SportsLiveOtherEvents.split(listedGames)
                otherEvents = SportsLiveHiddenTitles.filter(others, hiddenNow)
                val scores = inputs.scores
                noStreams = tabItems.filter { it.hasEnded(endedKeys) }.mapTo(HashSet()) { it.streamKey }
                val ranked: List<SportsLiveItem>
                val built: List<SportsLiveItem>
                // The cards ESPN confirms over (O, live.25), by card key.
                val overKeys: Set<String>
                if (fromTruth != null) {
                    // live.29 step 6: the truth pass decides every status; the hub checks the links. Rows it calls no game
                    // (a covered league answered without them) join Other streams.
                    val closedWorld = tabItems.filter { it.streamKey in fromTruth.otherStreams }
                    if (closedWorld.isNotEmpty()) otherStreams = otherStreams + SportsLiveHiddenTitles.filter(closedWorld, hiddenNow)
                    truthOthers = closedWorld
                    // Ended rows past their linger leave Live now, as classic (review #528 M1).
                    val games = tabItems.filter { it.streamKey !in fromTruth.otherStreams && it.streamKey !in fromTruth.dropped }
                    justEnded = fromTruth.ended
                    postponed = fromTruth.notPlaying
                    awaitingScore = fromTruth.checking
                    scheduleWaitWake(null)
                    // The excitement badge only on a game ESPN has in play (Scores shown).
                    if (mode == ScoresMode.SHOW) {
                        whyTags = buildMap {
                            games.forEach { item ->
                                if (item.streamKey !in fromTruth.confirmedLive) return@forEach
                                val snapshot = scores[item.streamKey]?.takeUnless { it.spoilerProtected }
                                excitementOf(item, snapshot, excitementHistory, now)?.tag?.let { put(item.streamKey, it) }
                            }
                        }
                    }
                    ranked = SportsLiveLineup.order(games.filter { it.streamKey !in fromTruth.ended }, mySports, scores, mode)
                    built = ranked + games.filter { it.streamKey in fromTruth.ended }
                    // #605 (review F3): a row the pass now calls an Other stream leaves a browsed list at once too, as a
                    // confirmed final does: Live now never holds one (no lane is its), and More live lists it once.
                    overKeys = fromTruth.confirmedOver + fromTruth.otherStreams
                } else {
                    val split = endedGames.split(tabItems, scores, now, inputs.canEstimate)
                    finals = split.finals.keys
                    // #357: a game ESPN has postponed or cancelled (not one that may resume) is no live game to count.
                    postponed = SportsLiveEndedGames.postponedKeys(split.live, scores)
                    // #659 (review): one whose ESPN game has not started reads its start: no live count counts it.
                    notStarted = split.notStarted
                    // Live far longer than its sport runs: moved to the strip, never hidden (a time estimate
                    // never hides a game), unless links were found lately or ESPN shows it in play.
                    // #275: one past its estimate whose every lookup found no stream has no link to check: "Probably ended" too.
                    // Shared with the player's panel (#354): SportsLiveEndedGames.moreEnds.
                    val more = endedGames.moreEnds(split.live, scores, now, noStreams, repo::hasRecentLinks)
                    val notOverdue = split.live.filter { it.streamKey !in more.moved }
                    val moreEnded = split.live.filter { it.streamKey in more.ended }
                    // #60 phase 2: a game past its estimated end that ESPN does not decide has its freshly resolved
                    // link looked at, while Live now is on screen; a dead link moves it to the strip as "Probably
                    // ended" (playable, never hidden). The verdict goes when fresh links come back (a later
                    // resolve) or a later check finds the link alive, and a game ESPN takes up again comes back.
                    // Checks go on under Scores Off: they make no ESPN request, only the stream host's.
                    val linkEnded = ArrayList<SportsLiveItem>()
                    val toCheck = ArrayList<LinkCheckRequest>()
                    val live = notOverdue.filter { item ->
                        if (endedGames.linkCheckEnd(item, scores[item.streamKey], now) == null) return@filter true
                        val request = linkCheckOf(item)
                        val superseded = request != null && linkChecker?.clearIfSuperseded(request) == true
                        if (item.streamKey in linkDead && !superseded) {
                            linkEnded += item
                            false
                        } else {
                            request?.let(toCheck::add)
                            true
                        }
                    }
                    // live.28 (user decision): an ESPN-covered game reads its start time, not LIVE, until its feed answers; at
                    // most SportsLiveScoreWait.MAX_WAIT_MS, then as before. The estimate gate is "answered or not covered".
                    // F2: only over the games the screen tracks for scores now (Live now shown: My sports' games, every game
                    // while More live / All sports is open), so a wait never runs out on a game no feed was asked for.
                    val tracked = when {
                        selection.tab != SportsLiveTab.LIVE_NOW -> emptyList()
                        mySports.isDefault || selection.moreLiveOpen -> live
                        else -> SportsLiveMySportsScope.scope(live, mySports)
                    }
                    awaitingScore = scoreWait.awaiting(tracked, scores, inputs.canEstimate, now, inputs.espnDown)
                    scheduleWaitWake(scoreWait.deadline)
                    // live.29 (#532 review F14): under the ESPN-first list the truth hub checks the links (one checker, shared verdicts).
                    if (toCheck.isNotEmpty() && screenVisible && selection.tab == SportsLiveTab.LIVE_NOW && truthSeam?.hubChecksLinks != true) {
                        linkChecker?.offer(toCheck, viewModelScope)
                    }
                    justEnded = split.ended + more.ended +
                        linkEnded.associate { it.streamKey to SportsLiveEndedGames.linkDead(linkDead.getValue(it.streamKey).atMs) }
                    // The excitement badge (#43, V2): shown with the scores only, and it never re-orders the list.
                    if (mode == ScoresMode.SHOW) {
                        whyTags = buildMap {
                            live.forEach { item ->
                                // A spoiler-protected game (#151) gets no "close game" badge either.
                                val snapshot = scores[item.streamKey]?.takeUnless { it.spoilerProtected }
                                excitementOf(item, snapshot, excitementHistory, now)?.tag?.let { put(item.streamKey, it) }
                            }
                        }
                    }
                    // The one shared order (live.25, #225): the panel, its table guide, CH± and the dual picker take the same
                    // (SportsLiveLineup). Followed teams first, league priority, matched to a feed inside the tier, then start;
                    // no key reads a score, so the excitement badge above never moves a row and Show and Hide list alike.
                    // Here, before the calm step (J1), not on the board: a match landing later never moves a shown row; the
                    // order is applied on the first build, a thaw ("N new") and a re-rank.
                    ranked = SportsLiveLineup.order(live, mySports, scores, mode)
                    built = ranked + split.justEnded + moreEnded + linkEnded
                    overKeys = endedGames.confirmedEndedKeys(tabItems, scores, now)
                }
                lastBuiltLiveNow = built
                lastBuiltLiveCount = ranked.size
                // The focused card is never taken from under the user: kept in place until focus moves on. While Live now
                // is browsed nothing moves at all (F6, TV QA BUG7): no row leaves, none re-orders, new ones wait for
                // "N new" on Refresh; once the user leaves it (or asks), the list is as built.
                val focusedId = selection.itemId.takeIf { selection.tab == SportsLiveTab.LIVE_NOW }
                // A follow or My sports change is the user's own: the list is ranked afresh, as "N new" does.
                val rankedFor = bucketed.followed to mySports
                val reranked = liveNowRankedFor.let { it != null && it != rankedFor }
                liveNowRankedFor = rankedFor
                // O (live.25): back after a long absence, a fresh open: as built until a newer load's board has shown.
                val fresh = freshAfterAbsence
                if (fresh && bucketed.fromLoad && bucketed.listAtMs != absentListAtMs) freshAfterAbsence = false
                lastListAtMs = bucketed.listAtMs
                // live.29 step 6: the classic list turned on or off is laid out afresh (its lanes differ).
                val truthMode = fromTruth != null
                val modeFlipped = liveNowTruthMode.let { it != null && it != truthMode }
                liveNowTruthMode = truthMode
                val thawed = selection.thaw != thawApplied || reranked || fresh || modeFlipped
                thawApplied = selection.thaw
                if (thawed) liveNowEpoch++
                // live.26 settled screens: kept as shown (not thawed, shown this visit) and past its landing window.
                liveNowSettled = !thawed && liveNowShown && SportsLiveSettledRows.settles(liveNowShownAtMs, now)
                // O: the games ESPN confirms over leave at once, even focused (kept, a dropped one would read as live); and a
                // fresh open after a long absence keeps no card of the list the absence left.
                // #605 (review F2): an Other stream ESPN's no-game verdict split off above (never in tabItems) leaves too.
                val overIds = (overKeys + streams.map { it.streamKey })
                    .let { keys -> allItems.filter { it.streamKey in keys }.mapTo(HashSet()) { it.id } }
                val keptId = focusedId?.takeUnless { fresh || it in overIds }
                val kept = keptLiveNow(selection, built, ranked.size, keptId, thawed, overIds, bucketed.lateCatalogKeys).also { heldBack = it.heldBack }.items.let { listed ->
                    // The game playing in the mini player stays listed while it plays (BUG7: its row vanished); an Other
                    // stream is listed under More live's Other streams instead (#605).
                    sportsLiveKeepFocused(shownLiveNow, listed, miniPlayingNow?.takeUnless { it in overIds })
                }
                // A title just hidden (#134) leaves at once, even with focus on it: the keep step must not bring it back.
                SportsLiveHiddenTitles.filter(kept, hiddenNow).also {
                    shownLiveNow = it
                    // J1: shown once this visit, Live now keeps its rows in place from now on; new ones wait for "N new".
                    if (selection.tab == SportsLiveTab.LIVE_NOW && it.isNotEmpty()) {
                        if (liveNowShownAtMs == null) liveNowShownAtMs = now
                        liveNowShown = true
                    }
                }
            } else if (tab == SportsLiveTab.UPCOMING) {
                // Report #25: a started game leaves at every build (each clock tick too), not only at the next sorting.
                val scores = inputs.scores
                // live.29 step 7c (#524): under the ESPN-first list, the games Live now shows in play are the truth pass's
                // ([upcomingTruthLiveEvents]), the one status; classic as before.
                val liveNowEvents = truth?.let { upcomingTruthLiveEvents(truthAt(it, now)) }
                    ?: bucketed.tabs[SportsLiveTab.LIVE_NOW].orEmpty()
                        .mapNotNullTo(HashSet()) { ScoreChips.matchedEvent(it, scores[it.streamKey])?.eventId }
                val focusedId = selection.itemId.takeIf { selection.tab == SportsLiveTab.UPCOMING }
                sportsLiveUpcomingShown(shownUpcoming, allItems, scores, now, focusedId, liveNowEvents).let {
                    shownUpcoming = it.items
                    upcomingHeldId = it.heldId
                    it.items
                }
            } else {
                allItems
            }
        }
        // #146: My sports scopes Live now, Upcoming and Replays (never Channels): followed teams' games stay, games of
        // no identifiable sport go (#167). All sports lifts it on the tab it is picked on; the chips and counts follow My sports.
        // More live (user 2026-11-21) replaces All sports on Live now: a stored All sports there reads as My sports.
        val onLiveNow = selection.tab == SportsLiveTab.LIVE_NOW
        val allSports = selection.filter == SportsLiveUiState.ALL_SPORTS_FILTER && !onLiveNow
        val stamp = directoryStamp()
        val scopedTabs = tabs.mapValues { (tab, items) ->
            if (tab in SCOPED_TABS) scopedOnce(tab, items, mySports, stamp) else items
        }
        val fullItems = tabs[selection.tab].orEmpty()
        // #168: the listed games of unknown sport (shown under All sports, counted as hidden under My sports) are
        // looked up in the background, only while the section is on screen and only for Live now and Upcoming.
        // #605 (review F5): Live now's rows the pass sent to Other streams for having no sport are looked up too, so a game
        // the lists learn the sport of comes back.
        if (screenVisible && (selection.tab == SportsLiveTab.LIVE_NOW || selection.tab == SportsLiveTab.UPCOMING)) {
            identify(if (selection.tab == SportsLiveTab.LIVE_NOW) fullItems + truthOthers else fullItems)
        }
        val scopedItems = scopedTabs[selection.tab].orEmpty()
        // I2 r4 (#1265): Live now's rows no load of this visit answers for (whatever tab is shown) count as the board reads
        // them ([panelGatedCounted]: the same status, gate and Scores mode), never from the saved or dropped listing.
        val uncounted = tabs[SportsLiveTab.LIVE_NOW].orEmpty().let { live ->
            val unlisted = if (liveNowUnanswered) null else sportsLiveUnlistedKeys(live, lastBuiltLiveNow)
            live.filter { item ->
                (unlisted == null || item.streamKey in unlisted) &&
                    !panelGatedCounted(item, inputs.scores[item.streamKey], truthRows?.statuses?.get(item.streamKey), mode, now)
            }.mapTo(HashSet()) { it.streamKey }
        }
        // live.24: Upcoming games My sports leaves waiting are not sorted yet (All sports sorts them): counted, not listed.
        val waiting = if (selection.tab == SportsLiveTab.UPCOMING) bucketed.upcomingWaiting else 0
        val mySportsScoped = scopedItems.size < fullItems.size || waiting > 0
        val tabItems = if (allSports) fullItems else scopedItems
        // Channels are filtered by region (P4: country codes, long names, the rest under Other), every other tab
        // by sport: one value per sport ("American Football" and "NFL" are both Football), a catch-all
        // ("Sports", a catalog's name) only under All (V2 P3).
        val channels = selection.tab == SportsLiveTab.CHANNELS
        val filterOf: (SportsLiveItem) -> String? =
            if (channels) SportsLiveChannelRegions::regionOf else ({ item -> SportsLiveSportKind.filterKeyOf(item) })
        val values = scopedItems.mapNotNull(filterOf).distinct()
        // The chips' counts (#79): Live now counts live, zappable games (#145), as the player's panel and CH banner
        // do: its Just ended strip, finals in their grace and "no streams yet" games are left out.
        fun counted(items: List<SportsLiveItem>) = if (selection.tab == SportsLiveTab.LIVE_NOW) {
            items.filter { it.streamKey !in justEnded && it.streamKey !in finals && it.streamKey !in noStreams && it.streamKey !in postponed && it.streamKey !in uncounted }
        } else {
            items
        }
        val shownCounts = sportsLiveFilterCounts(counted(scopedItems), filterOf, myTeams = selection.tab != SportsLiveTab.CHANNELS)
            .let { if (mySportsScoped && !onLiveNow) it + (SportsLiveUiState.ALL_SPORTS_FILTER to counted(fullItems).size + waiting) else it }
        // #470: the numbers leave out games still waiting for ESPN, as the LIVE header does; a chip still shows meanwhile
        // ([shownCounts]), so none appears or goes for a 10 s wait.
        val counts = if (onLiveNow && (awaitingScore.isNotEmpty() || notStarted.isNotEmpty())) {
            sportsLiveFilterCounts(counted(scopedItems).filter { it.streamKey !in awaitingScore && it.streamKey !in notStarted }, filterOf, myTeams = true)
        } else {
            shownCounts
        }
        // "★ My teams" leads whenever a followed team plays in the tab (never on Channels); chips with no
        // games hide, except the selected one, kept with 0 until the user moves (onUserMoved). All sports
        // follows it while My sports hides any of the tab's games (#146).
        val filter = selection.filter.takeUnless { onLiveNow && it == SportsLiveUiState.ALL_SPORTS_FILTER }
        val filters = sportsLiveShownFilters(values, shownCounts, filter.takeIf { !allSports })
            .let { if (channels) SportsLiveChannelRegions.ordered(it) else it }
            .let { shown -> if ((mySportsScoped || allSports) && !onLiveNow) withAllSports(shown) else shown }
        // More live (user 2026-11-21): under My sports, Live now ends with one row holding the live games it leaves out
        // (other sports, J3's unplaced games) and the listings that are no game (H), by sport; OK opens them. live.27: Other
        // streams join it last, with nothing picked too (the row then holds them alone).
        val hiddenLiveGroups = if (onLiveNow && (!mySports.isDefault || otherStreams.isNotEmpty())) {
            val scopedKeys = scopedItems.mapTo(HashSet()) { it.streamKey }
            // #605 (review F2): a row is listed once, under Other streams when it is one (a duplicate key crashes the list).
            val streamKeys = otherStreams.mapTo(HashSet()) { it.streamKey }
            SportsLiveMoreLive.groups(
                counted(fullItems).filter { it.streamKey !in scopedKeys && it.streamKey !in streamKeys }, otherEvents, streams = otherStreams
            )
        } else {
            emptyList()
        }
        // The row itself only under My sports with no filter picked.
        val moreLiveGroups = if (filter == null) hiddenLiveGroups else emptyList()
        // All sports (live.26 decision): every live game by sport, so its counts match the games listed; offered while
        // My sports hides something, whatever the filter (gemini final review #5: also from ★ My teams).
        val allSportsGroups = if (hiddenLiveGroups.isEmpty() || mySports.isDefault) {
            emptyList()
        } else {
            val live = counted(fullItems)
            val liveKeys = live.mapTo(HashSet()) { it.streamKey }
            SportsLiveMoreLive.groups(live, otherEvents.filter { it.streamKey !in liveKeys }, streams = otherStreams.filter { it.streamKey !in liveKeys })
        }
        val moreLiveOpen = selection.moreLiveOpen && moreLiveGroups.isNotEmpty()
        val moreLiveViewGroups = if (selection.moreLiveAll) allSportsGroups else moreLiveGroups
        val visible = when (filter) {
            null, SportsLiveUiState.ALL_SPORTS_FILTER -> if (moreLiveOpen) moreLiveViewGroups.flatMap { it.items } else tabItems
            SportsLiveUiState.MY_TEAMS_FILTER -> tabItems.filter { it.followed }
            else -> tabItems.filter { filterOf(it) == filter }
        }
        val selectedId = selectedIdOf(selection, visible)
        // I2 (#1265): rows kept on screen (browsed, focused) that this visit's load no longer lists answer for nothing.
        val unansweredKeys = if (onLiveNow && !liveNowUnanswered) sportsLiveUnlistedKeys(visible, lastBuiltLiveNow) else emptySet()
        // Q2 (owner 2026-12-11): "Updating…" replaces "Updated ‹time›" while unanswered rows show and a load runs.
        val updating = onLiveNow && selection.isRefreshing && visible.isNotEmpty() && (liveNowUnanswered || unansweredKeys.isNotEmpty())
        // "N new" (TV QA Q5): the waiting rows this tab and filter would list.
        val newList = if (heldBack.isEmpty() || selection.tab != SportsLiveTab.LIVE_NOW) {
            emptyList<SportsLiveItem>()
        } else {
            val scoped = if (allSports) heldBack else SportsLiveMySportsScope.scope(heldBack, mySports)
            when (filter) {
                null, SportsLiveUiState.ALL_SPORTS_FILTER -> scoped
                SportsLiveUiState.MY_TEAMS_FILTER -> scoped.filter { it.followed }
                else -> scoped.filter { filterOf(it) == filter }
            }
        }
        val newRows = newList.size
        // Sorting model (live.24), live.25 M: "Mavericks game started · 13 new" when a followed team's game is among them.
        val newFollowedTeam = newList.firstOrNull { it.followed }?.let { game ->
            bucketed.followed.orEmpty().firstOrNull { team -> SportsLiveTeams.followsAnySource(team, game) }
                ?.let { team -> sportsLiveTeamShortName(team, TeamDirectory.shared) }
        }
        return SportsLiveUiState(
            // Only a load with no data yet shows as loading, so a refresh does not blank the list.
            isLoading = hasClaimed && !bucketed.hasLoad && selection.isRefreshing,
            // #214: until the first load of this visit lands (or fails), an empty tab is loading, never "nothing here".
            firstLoadPending = (hasClaimed && !bucketed.fromLoad && selection.failures.isEmpty() &&
                (selection.isRefreshing || selection.lastRefreshedMs == null)) || selection.tab in bucketed.sortingTabs ||
                // live.29 step 6 (G5): the first cold open waits for the first covered answers behind its loading rows.
                (truthHolding && selection.tab == SportsLiveTab.LIVE_NOW),
            hasClaimedCatalogs = hasClaimed,
            tabs = if (allSports) scopedTabs + (selection.tab to fullItems) else scopedTabs,
            selectedTab = selection.tab,
            filters = filters,
            selectedFilter = filter,
            mySportsScoped = selection.tab in SCOPED_TABS && !mySports.isDefault,
            // #167's "hidden by My sports" line is More live's row now (user 2026-11-21).
            hiddenByMySports = 0,
            filterCounts = counts,
            visibleItems = visible,
            selectedItemId = selectedId,
            failures = selection.failures,
            lastRefreshedMs = selection.lastRefreshedMs,
            sources = selection.sources,
            justEnded = justEnded,
            noStreams = noStreams,
            awaitingScore = awaitingScore,
            postponed = postponed,
            notStarted = notStarted,
            nowMs = now,
            whyTags = whyTags,
            // Stale-while-revalidate (live.20 B1): a list over 5 minutes old shown while the refresh runs says when it is from.
            staleListAtMs = bucketed.listAtMs?.takeIf { selection.isRefreshing && now - it >= STALE_MARK_MS && !updating },
            liveNowUnanswered = liveNowUnanswered,
            liveNowUncounted = uncounted,
            liveNowUnansweredKeys = unansweredKeys,
            liveNowUpdating = updating,
            newLiveRows = newRows,
            newLiveFollowedTeam = newFollowedTeam,
            moreLive = moreLiveGroups,
            allSports = allSportsGroups,
            moreLiveViewGroups = moreLiveViewGroups,
            moreLiveOpen = moreLiveOpen,
            moreLiveAll = moreLiveOpen && selection.moreLiveAll,
            // Other streams (live.27) never say LIVE either: no ESPN game is theirs.
            moreLiveOther = (otherEvents + otherStreams).mapTo(HashSet()) { it.streamKey },
            // The add-sport card: on Live now's own list (not a chip, not More live's view) while shown.
            addSportPrompt = selection.addSport?.takeIf {
                selection.addSportShown && onLiveNow && filter == null && !moreLiveOpen && !mySports.isDefault
            },
            upcomingPendingDates = bucketed.upcomingPending,
            liveNowSettled = liveNowSettled,
            liveNowEpoch = liveNowEpoch,
            truthStatuses = truthRows?.statuses,
            truthOtherStreams = truthRows?.otherStreams.orEmpty(),
            truthScores = inputs.scores.takeIf { truthRows != null },
            truthWhy = truthRows?.why.orEmpty(),
            probablyLive = truthRows?.probably.orEmpty(),
            truthCounted = truthRows?.countedLive.orEmpty(),
            // live.29 step 6b (D6, #578): Live now's line for the bare league streams of the viewer's sports.
            leagueStreams = truthRows?.takeIf { onLiveNow && !moreLiveOpen }
                ?.let { SportsLiveLeagueStreams.forLine(it.leagueStreams, otherEvents + otherStreams, mySports, filter) }.orEmpty()
        ).also { state ->
            if (!state.isLoading && hasClaimed && firstStateLogged.compareAndSet(false, true)) {
                SportsLiveDebugTiming.log {
                    "sportsOpen stage=firstList t=${sinceOpenMs()} snapshot=${if (snapshotUsed) "used" else "none"} " +
                        "beforeLoadCall=${bucketed.listAtMs != null && selection.lastRefreshedMs == null} " +
                        "visible=${state.visibleItems.size}"
                }
            }
        }
    }

    private companion object {
        /** How long Live now's list shows before Upcoming is built ahead (#143): never during the opening rush. */
        const val PREWARM_DELAY_MS = 4_000L

        /** Debug duplicate log (#669): waits this long after a pinning so it never competes with the open or a return. */
        const val DUPES_LOG_DELAY_MS = 5_000L

        /** #608: how long Upcoming built ahead waits for its scoreboards' answers before it builds anyway. */
        const val PREWARM_SCORES_WAIT_MS = 5_000L

        /** A built-ahead board's logo revision: no real build has it, so the board is only shown, never reused. */
        const val PREWARM_LOGO_REVISION = Int.MIN_VALUE
        /** How long the team directory must be still before the load is merged again (live.18). */
        const val REBUCKET_DEBOUNCE_MS = 2_000L
        const val MINUTE_MS = 60_000L
        const val FOCUS_PROBE_DELAY_MS = 700L
        const val ENDED_TICK_MS = 30_000L

        /** The trigger a row's Report a problem writes in the report. */
        const val REPORT_TRIGGER = "Hold OK › More… › Report a problem (row)"

        /** After a tip-off, how long before the list is bucketed again (live.20 C1): clear of the start itself. */
        const val KICKOFF_SLACK_MS = 1_000L

        /** Coming back to the section, a list this old refreshes at once (live.20). */
        const val RETURN_STALE_MS = 3 * 60_000L
        /** M3: a section left this soon after a player was launched is a Player round trip. */
        const val PLAYER_LEAVE_MS = 30_000L

        /**
         * #143, tunable on the TV (NuvioTiming stage=pinned / stage=state / stage=board counts): a burst of learned logos
         * or of score updates rebuilds the lists once, this long after its first update.
         */
        const val LOGO_SETTLE_MS = 750L

        /**
         * RC regression (#143), TV-tunable: what score updates, the team directory and learned logos may cost. Each state
         * build is 1-2 s, a bucketing 4-6 s and a re-pin 3-4 s on the onn, so each window is longer than the work it gates.
         */
        const val STATE_SCORES_SETTLE_MS = 3_000L
        const val BOARD_SCORES_SETTLE_MS = 1_000L
        /**
         * The scores that follow the first ones within this time pass at once (live.25 #226, [firstThenCoalesce]): back
         * from the player, the section's cards are tracked again and their scores, finals included, land within it.
         */
        const val SCORES_CATCH_UP_MS = 1_500L
        const val REBUCKET_GAP_MS = 20_000L
        const val PIN_SETTLE_MS = 8_000L

        /** A shown list this old is marked "Updated ‹time›" while a refresh runs (live.20 B1); the 3-minute Live now refresh never is. */
        const val STALE_MARK_MS = 5 * 60_000L

        /** live.24: Upcoming never sorts further ahead than this many days, however far the viewer goes. */
        const val MAX_UPCOMING_DAYS = 60

        /** The tabs My sports scopes (#146); never Channels or Results (which has its own My sports). */
        val SCOPED_TABS = setOf(SportsLiveTab.LIVE_NOW, SportsLiveTab.UPCOMING, SportsLiveTab.REPLAYS)

        /** The tabs whose game cards take the league their teams name; never Channels or Results. */
        val INFERRED_TABS = setOf(SportsLiveTab.LIVE_NOW, SportsLiveTab.UPCOMING, SportsLiveTab.REPLAYS)
    }
}

/**
 * How a tab's addon catalogs refresh while it is on screen (#71): Live now every 3 minutes and Upcoming every
 * 10 (both from the events catalogs), Replays never on a timer (when opened, only if its last fetch is over
 * 10 minutes old), Channels and Results never (Results reads ESPN; channels reload on a manual refresh).
 * Scores keep their own cadence.
 */
internal data class SportsLiveRefreshPlan(
    val kinds: Set<SportsLiveKind>,
    /** The interval; null: no timer. */
    val everyMs: Long?,
    /** With no timer: opening the tab refreshes it when its last fetch is this old. */
    val openStaleMs: Long = Long.MAX_VALUE
) {
    companion object {
        const val LIVE_NOW_MS = 3 * 60_000L
        const val UPCOMING_MS = 10 * 60_000L

        /**
         * Back on a tab after this long away, it is stale: Replays refreshes on opening, and Results opens
         * afresh on Today (live.20: a quick hop keeps the chosen day, watching a game does not).
         */
        const val OPEN_STALE_MS = 10 * 60_000L

        fun of(tab: SportsLiveTab): SportsLiveRefreshPlan? = when (tab) {
            SportsLiveTab.LIVE_NOW -> SportsLiveRefreshPlan(setOf(SportsLiveKind.EVENTS), LIVE_NOW_MS)
            SportsLiveTab.UPCOMING -> SportsLiveRefreshPlan(setOf(SportsLiveKind.EVENTS), UPCOMING_MS)
            SportsLiveTab.REPLAYS -> SportsLiveRefreshPlan(setOf(SportsLiveKind.REPLAY), everyMs = null, openStaleMs = OPEN_STALE_MS)
            SportsLiveTab.CHANNELS, SportsLiveTab.RESULTS -> null
        }
    }
}

/**
 * Follow ‹team› (the section's and the player panel's menus, #134): unfollows every followed team that is
 * [target]'s team ([TeamFollows.followersOf]), or, when none is, follows it by ESPN's name, id and league
 * ([TeamFollows.teamToFollow]). Only real teams ([FollowTargets]) are ever offered, never a raw title's side.
 */
internal suspend fun SportsLiveRepository.toggleFollowTarget(target: FollowTarget) {
    val matching = TeamFollows.followersOf(followedTeams.first(), target.event, target.side)
    if (matching.isEmpty()) {
        TeamFollows.teamToFollow(target.event, target.side)?.let { follow(it) }
    } else {
        matching.forEach { unfollow(it) }
    }
}

/**
 * What every kept board was built for (#143, [SportsLiveBoardCache.scopeTo]): the profile (F3: two profiles with the same
 * catalogs and settings never share a board) and its catalogs and settings.
 */
internal data class SportsLiveBoardScope(
    val profileId: Int?,
    val claimed: Set<String>,
    val mySports: MySports,
    val hidden: Set<String>,
    val followed: List<FollowedTeam>,
    val mode: ScoresMode?,
    val protection: SportsLiveBoardCache.ProtectionScope = SportsLiveBoardCache.ProtectionScope.NONE
)

/** #628 stage A2: the longest a section open's other-tab sorting and first truth pass wait for Live now's first board. */
internal const val FIRST_BOARD_WAIT_MS = 2_000L
