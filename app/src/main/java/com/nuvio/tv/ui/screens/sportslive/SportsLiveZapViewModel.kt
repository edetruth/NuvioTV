package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveChannelFavorites
import com.nuvio.tv.core.sportslive.SportsLiveChannelPicks
import com.nuvio.tv.core.sportslive.debug.ShownGamesLog
import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.SportsLiveJustWatched
import com.nuvio.tv.core.sportslive.SportsLiveOtherEvents
import com.nuvio.tv.core.sportslive.SportsLiveOtherStreams
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.scores.FollowTarget
import com.nuvio.tv.core.sportslive.scores.WatchingNow
import com.nuvio.tv.core.sportslive.scores.ScoreWatch
import com.nuvio.tv.core.sportslive.scores.FollowTargets
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveDupes
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.sportslive.identify.SportsLiveTeamIdentity
import com.nuvio.tv.core.sportslive.identify.TeamIdentifier
import com.nuvio.tv.core.sportslive.identify.TeamIdentityBook
import com.nuvio.tv.core.sportslive.SportsLiveMySportsScope
import com.nuvio.tv.core.sportslive.report.SportsLiveReportTrail
import com.nuvio.tv.core.sportslive.SportsLiveTriedGames
import com.nuvio.tv.core.sportslive.SportsLiveDataSaver
import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.core.sportslive.displayName
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.GameEndReason
import com.nuvio.tv.core.sportslive.SportsLiveEndCountdown
import com.nuvio.tv.core.sportslive.SportsLiveEndMove
import com.nuvio.tv.core.sportslive.SportsLiveMyGames
import com.nuvio.tv.core.sportslive.SportsLiveStillWatching
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.SportsLiveGameEndAction
import com.nuvio.tv.core.sportslive.SportsLiveGuideStyle
import com.nuvio.tv.core.sportslive.SportsLiveOkOnLive
import com.nuvio.tv.core.sportslive.SportsLiveGameWatch
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlerts
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveNextGame
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveNoStreamIds
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveSavedForLater
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveScoreWait
import com.nuvio.tv.core.sportslive.SportsLiveSharedBuckets
import com.nuvio.tv.core.sportslive.SportsLiveFullTimeAnnouncements
import com.nuvio.tv.core.sportslive.SportsLiveFullTimeToasts
import com.nuvio.tv.core.sportslive.SportsLiveLineup
import com.nuvio.tv.core.sportslive.SportsLiveLinkVerdicts
import com.nuvio.tv.core.sportslive.SportsLiveWorkingLinks
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthOver
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamLogoBook
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.SportsLiveRepository
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualPick
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSession
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveSecondGame
import com.nuvio.tv.ui.screens.sportslive.dual.offersDual
import com.nuvio.tv.ui.screens.sportslive.dual.sourceKeys
import com.nuvio.tv.ui.screens.stream.StreamPlaybackInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/**
 * Where a zap goes. [playback] is the Player route's stream; null when the stream needs the
 * Stream screen's preparation (server, YouTube or debrid resolve), so the item's Stream screen opens.
 * [autoPicked]: the stream was picked by autoplay settings for a merged game, so the player's
 * source fallback (which includes the other addons' streams) applies to it.
 */
data class SportsLiveZapTarget(
    val item: SportsLiveItem,
    val playback: StreamPlaybackInfo?,
    val returnToHomeOnBack: Boolean,
    val autoPicked: Boolean = false,
    /** "Choose stream" (#140): the item's Stream screen opens to pick from, with no autoplay. */
    val manualSelection: Boolean = false,
    /** 830: the Stream screen opens over the player that plays now (Back returns to it); a pick replaces both. */
    val keepPlayer: Boolean = false,
    /** Live now's Resume (#148): the player starts at the live edge, never at a saved position. */
    val liveEdge: Boolean = false,
    /**
     * A replay (catch up, Results, Replays) under its clean title (G4): it starts no zap session, so no ▲▼ over other
     * replays' raw addon titles (they can carry the result), no live guide over it and no mini player on Back.
     */
    val replay: Boolean = false
) {
    /** live.29 #433: the game's key ([com.nuvio.tv.core.sportslive.truth.GameKey]), for marks that outlive a primary change. */
    val gameKey: com.nuvio.tv.core.sportslive.truth.GameKey get() = com.nuvio.tv.core.sportslive.truth.GameKey.of(item)
}

sealed interface SportsLiveZapEvent {
    data class Navigate(val target: SportsLiveZapTarget) : SportsLiveZapEvent
    data class NoStream(val name: String) : SportsLiveZapEvent

    /** A zap skipped game [name], which had no stream, and went on in the same direction (#138). */
    data class Skipped(val name: String) : SportsLiveZapEvent

    /** #804: [name] found links but none drew a picture in the background in time; the game playing stays. */
    data class NoWorkingStream(val name: String) : SportsLiveZapEvent

    /** #804 Q2: [name]'s links cannot be checked in the background; the game playing stays, the same zap again switches. */
    data class CannotCheck(val name: String) : SportsLiveZapEvent
}

/** Zap state of one Player back stack entry, whose route arguments it reads. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SportsLiveZapViewModel internal constructor(
    savedStateHandle: SavedStateHandle,
    resolver: SportsLiveZapResolver,
    private val directDebridResolver: DirectDebridResolver,
    profileManager: ProfileManager,
    private val repo: SportsLiveRepository,
    private val liveScores: LiveScoresRepository,
    // Where the panel's list is built and grouped; tests pass their dispatcher, so it runs in virtual time.
    computeDispatcher: CoroutineDispatcher,
    // The stream this player plays, handed to dual screen (#65); cleared when the player leaves.
    private val workingLinks: SportsLiveWorkingLinks = SportsLiveWorkingLinks.shared,
    // The persistent logo map the rows draw from; observed, so logos learned while the panel is open appear.
    private val logos: TeamLogoBook = TeamLogoBook.shared,
    // Games whose link check found them over (#60): "Next live game" never goes to one while that stands.
    private val linkVerdicts: SportsLiveLinkVerdicts = SportsLiveLinkVerdicts.shared,
    // My sports (#146): the panel and CH+/CH- list only its games, unless the panel's All sports is picked.
    private val mySports: Flow<MySports> = flowOf(MySports.DEFAULT),
    // Games tried and failed this session (#138 follow-up): Next live game and the CH± auto-skip never go back to one.
    private val tried: SportsLiveTriedGames = SportsLiveTriedGames.shared,
    // "When a game ends" (#161): Move to the next game, Ask, or Stay.
    private val gameEndAction: Flow<SportsLiveGameEndAction> = flowOf(SportsLiveGameEndAction.DEFAULT),
    // The nothing-live state's Remind me on the upcoming game (#161): reminded now?
    private val toggleReminder: suspend (SportsLiveItem) -> Boolean = { false },
    // What every sports player knows about its game (#161): its snapshot, and a stream stopping at the game's end.
    private val gameWatch: SportsLiveGameWatch = SportsLiveGameWatch.shared,
    // #147, 1b: "▶ Ready" / "No stream yet", shown on the panel's rows and read by Next live game. The panel checks no
    // game itself (1b: only my games are checked ahead, by [SportsLiveReadyKeeper]).
    private val readiness: SportsLiveGameReadiness = SportsLiveGameReadiness.shared,
    // live.20: the panel's keys hint, claimed per opening (the profile's first few show it).
    private val claimPanelKeysHint: suspend () -> Boolean = { false },
    // live.20 B2: looks up a focused panel row and the zap neighbours ahead of OK and CH±; null (tests): none.
    prefetchHooks: SportsLivePrefetchHooks? = null,
    // Data saver: nothing is looked up ahead while it is on (B2).
    dataSaver: Flow<Boolean> = flowOf(false),
    // #161, research 6: the end card moves by itself only into my games (followed teams, reminders) showing "▶ Ready".
    private val reminders: Flow<RemindersState> = flowOf(RemindersState()),
    // #161: "Are you still watching?" after a few automatic moves or hours with no key press.
    private val stillWatching: SportsLiveStillWatching = SportsLiveStillWatching.shared,
    // "OK on live" (research Q19): Show controls (default) or Pause.
    okOnLive: Flow<SportsLiveOkOnLive> = flowOf(SportsLiveOkOnLive.DEFAULT),
    // Q18 (#85): "Scores ahead? +15 s" for a source (addon id); its new seconds.
    private val nudgeScores: suspend (String) -> Int = { 0 },
    // live.20 (#168): the panel's games whose sport is unknown are looked up too, also when the section was never opened.
    private val identify: (List<SportsLiveItem>) -> Unit = {},
    // #172, TV QA: Hold OK → More… → Report a problem saves a report by its trigger ([SportsLiveReporter.report]).
    private val report: (String) -> Unit = {},
    // live.21 B2: "In-player guide (beta)": the side panel, or the new table (smooth or jump); OK opens the table.
    guideStyleSetting: Flow<SportsLiveGuideStyle> = flowOf(SportsLiveGuideStyle.PANEL), // no settings (tests): the side panel
    // #218: Hold OK in the player takes the report's snapshot at once ([SportsLiveReporter.capture]); the function it
    // returns saves it when the menu's Report a problem is picked.
    private val captureReport: (String) -> (() -> Unit) = { trigger -> { report(trigger) } },
    // Channels phase 1: the profile's favorite channels, first and starred in the panel and the guide.
    channelPicks: Flow<SportsLiveChannelPicks> = flowOf(SportsLiveChannelPicks.NONE),
    // Saves a change of the profile's channel picks (Hold OK on a channel row: Add to / Remove from favorites).
    private val updateChannelPicks: suspend ((SportsLiveChannelPicks) -> SportsLiveChannelPicks) -> Unit = {},
    // live.26 (#223): the clock key events' down times count in, for the held-key guard ([SportsLiveHeldKeyGuard]).
    private val uptimeMs: () -> Long = { android.os.SystemClock.uptimeMillis() },
    private val heldKeys: SportsLiveHeldKeyGuard = SportsLiveHeldKeyGuard.shared,
    // live.29 step 7b (#524): the truth snapshot the ESPN-first list draws; null under the classic list (the panel's own
    // rules, unchanged).
    panelTruth: Flow<TruthSnapshot?> = flowOf(null),
    // Reads a truth snapshot at a clock, with the hub's config ([TruthSnapshot.at]).
    private val truthAt: (TruthSnapshot, Long) -> TruthSnapshot = { snapshot, nowMs -> snapshot.at(nowMs) },
    // live.29 step 7b: the panel's seam to the truth hub (its PANEL demand); null (tests): none.
    private val panelSeam: SportsLiveTruthHub.Seam? = null
) : ViewModel() {

    @Inject constructor(
        savedStateHandle: SavedStateHandle,
        resolver: SportsLiveZapResolver,
        directDebridResolver: DirectDebridResolver,
        profileManager: ProfileManager,
        repo: SportsLiveRepository,
        liveScores: LiveScoresRepository,
        // My sports (#146); null in tests that do not scope.
        prefs: SportsLivePreferencesDataStore? = null,
        // The team lookup (#168); null in tests.
        identifier: TeamIdentifier? = null,
        // Report a problem (#172); null in tests.
        reporter: SportsLiveReporter? = null,
        // live.29 step 7b (#524): the truth hub; null in tests.
        truthHub: SportsLiveTruthHub? = null
    ) : this(
        savedStateHandle, resolver, directDebridResolver, profileManager, repo, liveScores, Dispatchers.Default,
        mySports = prefs?.mySports ?: flowOf(MySports.DEFAULT),
        gameEndAction = prefs?.gameEndAction ?: flowOf(SportsLiveGameEndAction.DEFAULT),
        toggleReminder = { item ->
            prefs?.updateReminders { GameReminders.toggle(it, item, System.currentTimeMillis()) }?.isReminded(item) == true
        },
        claimPanelKeysHint = { prefs?.claimPanelKeysHint() == true },
        prefetchHooks = SportsLivePrefetchHooks.of(resolver),
        dataSaver = prefs?.dataSaver ?: flowOf(false),
        reminders = prefs?.reminders ?: flowOf(RemindersState()),
        okOnLive = prefs?.okOnLive ?: flowOf(SportsLiveOkOnLive.DEFAULT),
        nudgeScores = { source -> prefs?.nudgeScores(source) ?: 0 },
        identify = { items -> identifier?.offer(items) },
        report = { trigger -> reporter?.report(trigger) },
        guideStyleSetting = prefs?.guideStyle ?: flowOf(SportsLiveGuideStyle.PANEL),
        // L6: a snapshot that fails at the hold saves one built when Report a problem is picked, never a crash.
        captureReport = { trigger ->
            reporter?.let { r ->
                val save: () -> Unit = try {
                    r.capture(trigger)
                } catch (_: Exception) {
                    { r.report(trigger) }
                }
                save
            } ?: {}
        },
        channelPicks = prefs?.channelPicks ?: flowOf(SportsLiveChannelPicks.NONE),
        updateChannelPicks = { change -> prefs?.updateChannelPicks(change) },
        panelTruth = truthHub?.liveNowTruth ?: flowOf(null),
        truthAt = { snapshot, nowMs -> truthHub?.at(snapshot, nowMs) ?: snapshot.at(nowMs) },
        panelSeam = truthHub?.let { SportsLiveTruthHub.Seam(it, DemandScope.PANEL) }
    )

    /**
     * The in-player guide is the new table (live.21, design B2) rather than the side panel: the same panel state, drawn
     * as [SportsLiveGuideTable] with the video squeezed to a corner.
     */
    val guideStyle: StateFlow<SportsLiveGuideStyle> = guideStyleSetting.stateIn(viewModelScope, SharingStarted.Eagerly, SportsLiveGuideStyle.DEFAULT)

    /** The new table is the guide ([guideStyle], either squeeze). */
    val guideTable: StateFlow<Boolean> = guideStyle.map { it.table }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // B2: OK opens the guide (on its release); the guide closes itself after GUIDE_IDLE_CLOSE_MS with no key.
    private val playerOk = SportsLivePlayerOkKey()

    /**
     * The player's own OK (#218), set by [rememberSportsLiveOkHandler] while the player shows: a short OK the key
     * preview held back to tell it from a hold is replayed through it on the release (it shows the controls on live).
     */
    @Volatile
    internal var shortOk: ((KeyEvent) -> Boolean)? = null

    /** The player's own Sources panel (the cloud icon's), set by the player screen: Choose stream on the game playing opens it in place (#818). */
    internal var openSources: (() -> Unit)? = null

    private val _playerMenu = MutableStateFlow(false)

    /** The player menu is up (#218: Hold OK while watching, nothing else open): Report a problem, Choose stream, Scores ahead. */
    val playerMenu: StateFlow<Boolean> = _playerMenu.asStateFlow()

    // The report snapshot Hold OK took (#218), saved only if Report a problem is picked.
    private var heldReport: (() -> Unit)? = null
    private val guideIdle = SportsLiveGuideIdle(viewModelScope) { closePanel() }

    /** "OK on live" is Pause (research Q19): a bare OK pauses a live game at once, as Google's TV-PC says. */
    val okPausesLive: StateFlow<Boolean> = okOnLive.map { it == SportsLiveOkOnLive.PAUSE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val contentId: String? = savedStateHandle.get<String>("contentId").also { id ->
        // A player for other content ends the session; zap targets match because the
        // controller moves the session before navigating.
        SportsLiveZapSessions.keepOnlyFor(id)
    }

    // The player's profile, resolved the way PlayerViewModel resolves it.
    private val profileId: Int = savedStateHandle.get<String>("profileId")?.toIntOrNull()
        ?: profileManager.activeProfileId.value

    private val _events = Channel<SportsLiveZapEvent>(Channel.BUFFERED)
    val events: Flow<SportsLiveZapEvent> = _events.receiveAsFlow()

    private val controller = PlayerZapController(
        scope = viewModelScope,
        resolve = resolver::resolve,
        onNavigate = { item, stream ->
            val target = targetFor(item, stream)
            // The player zapped to gets the target's other addons' streams; this player's go.
            if (contentId != item.id) SportsLiveExtraSources.clear(contentId)
            SportsLiveExtraSources.register(item.id, item)
            SportsLiveZapSessions.markZapArrival()
            _events.send(SportsLiveZapEvent.Navigate(target))
        },
        onNoStream = { item ->
            tried.noteFailed(item)
            _events.trySend(SportsLiveZapEvent.NoStream(item.displayName))
        },
        onSkipped = { item ->
            tried.noteFailed(item)
            _events.trySend(SportsLiveZapEvent.Skipped(item.displayName))
        },
        endedKeys = { repo.endedKeys.value },
        triedIds = { tried.ids() },
        // #142: CH+/CH- walk the panel's own list.
        lineup = { lineup.value?.rows },
        // B2: a zap on a game being prefetched waits for that prefetch instead of skipping it.
        prefetching = { item -> prefetchHooks?.isPrefetching?.invoke(item) == true },
        // #804 make before break: the game starts in the background while this one plays, and shows at its first frame.
        // #894: where no background start may run, or the TV had no second decoder for it, the game is checked first
        // (sportsLiveZapStartFirst, the rule Watch uses), never navigated to blind.
        startFirst = { item, stream, mayReveal ->
            val first = switchFirst
            sportsLiveZapStartFirst(
                mode = first.mode(),
                forced = { first.forced(item) },
                stream = stream,
                startInBackground = {
                    first.startFirst(
                        item = item,
                        first = stream,
                        playable = { sportsLiveLightPlayable(it, directDebridResolver) },
                        nextLink = { tried -> resolver.recoveryStream(item, tried) },
                        mayReveal = mayReveal
                    )
                },
                check = { resolver.checkForSwitch(item) }
            )
        },
        onAbandon = { item -> switchFirst.abandon(item) },
        onStartFailed = { item, start ->
            if (start == SportsLiveStartFirst.Unverifiable) {
                switchFirst.noteUnverifiable(item)
                _events.trySend(SportsLiveZapEvent.CannotCheck(item.displayName))
            } else {
                tried.noteFailed(item)
                _events.trySend(SportsLiveZapEvent.NoWorkingStream(item.displayName))
            }
        }
    )

    /** #804: how a zap goes while this player plays ([SportsLiveSwitchFirst]), replaced in tests. */
    internal var switchFirst: SportsLiveSwitchFirstPort = SportsLiveSwitchFirst

    /** True when this player was opened with a zap session for its content; only then is the overlay shown. */
    val hasSession: Boolean = SportsLiveZapSessions.activeFor(contentId) != null

    // G-C10: a sports replay plays with no session (so no player menu); the app-wide Hold OK sheet serves it.
    private val replayPlayer = !hasSession && SportsLiveExtraSources.isSportsPlayback(contentId)
    init {
        SportsLiveHoldOk.playerOpened(this, replayPlayer)
    }

    // live.20 B2: streams resolved before OK or CH± asks (a panel row rested on, the games ▲ and ▼ go to).
    private val prefetcher = prefetchHooks?.takeIf { hasSession }?.let { SportsLiveStreamPrefetcher(viewModelScope, it) }
    private var neighbourJob: Job? = null

    @Volatile
    private var dataSaverOn = false

    // The Scores setting as last read: the end card's next game is picked for how close it is under Show only.
    @Volatile
    private var scoresModeNow: ScoresMode? = null

    init {
        viewModelScope.launch { liveScores.mode.catch { }.collect { scoresModeNow = it } }
        if (prefetcher != null) viewModelScope.launch { dataSaver.collect { dataSaverOn = it } }
        // The TV's decoder list is read once, off the main thread, as the player starts (live.23 review L4): a peek weighed
        // later reads the kept count instead of building MediaCodecList on the main thread (100 ms or more on the box).
        if (hasSession) viewModelScope.launch(computeDispatcher) { com.nuvio.tv.ui.screens.sportslive.preview.SportsLiveSecondDecoders.warm() }
    }

    /** The prefetcher, unless Data saver is on (B2). */
    private val activePrefetcher: SportsLiveStreamPrefetcher?
        get() = prefetcher?.takeIf { SportsLiveDataSaver.prefetchAllowed(dataSaverOn) }

    init {
        // Watch from outside Sports & Live (#173 follow-up): the shared list may not be loaded; the panel fills once it is.
        if (hasSession && repo.latest.value == null) {
            viewModelScope.launch {
                try {
                    repo.load(force = false, includeChannels = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The panel shows Now playing alone; opening it tries again.
                }
            }
        }
    }

    // A player reached by a zap shows the banner for BANNER_MS.
    private val arrival = MutableStateFlow(
        SportsLiveZapSessions.activeFor(contentId)?.takeIf { SportsLiveZapSessions.consumeZapArrival() }
    )

    /**
     * #739 (owner 2026-12-02): the viewer is paused or more than 10 s behind live. Every score the player's own surfaces draw
     * (banner chip, panel rows, Now playing, the end card) is hidden meanwhile: one rule, read here.
     */
    val scoresHidden: StateFlow<Boolean> = combine(WatchingNow.shared.scoresBehind, liveScores.mode) { behind, mode -> behind && mode != ScoresMode.OFF }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * What the player DRAWS ([ScoreWatch.playerMode]): Never show while [scoresHidden]. Only draw code reads it. Status
     * (live, over, estimated end, order) reads the real `liveScores.mode`, so hiding a score never changes a game's status (#739 B3).
     */
    private val shownMode: Flow<ScoresMode> =
        combine(liveScores.mode, WatchingNow.shared.scoresBehind, ScoreWatch::playerMode)

    /**
     * The zap banner (#76): "Switching to …" while a stream is looked up, then the arrival banner, with
     * logos, the score chip under the Scores setting (no score until it is read) and the next game.
     */
    val banner: StateFlow<SportsLiveZapBanner?> = combine(
        combine(controller.resolving, controller.looking) { resolving, looking -> resolving to looking },
        arrival,
        liveScores.scores,
        shownMode.map<ScoresMode, ScoresMode?> { it }.onStart { emit(null) },
        repo.endedKeys
    ) { (resolving, looking), arrived, scores, mode, ended ->
        resolving?.banner(switching = true, scores = scores, mode = mode, endedKeys = ended, known = logos)
            // #158: a CH± zap's slow lookup reads "Looking for streams…" with Skip.
            ?.let { banner -> if (looking != null && looking.streamKey == resolving.current.streamKey) banner.copy(looking = true) else banner }
            ?: arrived?.banner(switching = false, scores = scores, mode = mode, endedKeys = ended, known = logos)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** OK (or Skip) on the Looking for streams card (#158): the zap moves on now. False when no card shows. */
    fun skipLookup(): Boolean = controller.skip()

    // The session when the panel opened; null while it is closed.
    private val panelSession = MutableStateFlow<SportsLiveZapSession?>(null)

    // The panel's chip (null is All): the session's picked chip, or All until one is picked (#68). Kept while the
    // panel is closed, since CH+/CH- walk the panel's list under it (#142).
    private val panelChip = MutableStateFlow(SportsLiveZapSessions.activeFor(contentId)?.let(::openingChip))

    private val _panelOpen = MutableStateFlow(false)

    // #375: the open panel's ESPN-covered games waiting for ESPN, as on Live Now; one lineup update at the wait's deadline.
    private val panelWait = SportsLiveScoreWait()
    private val panelWaitWakes = MutableStateFlow(0L)
    private var panelWaitJob: Job? = null
    private var panelWaitAt: Long? = null
    // The latest deadline already woken for: never armed again, so a clock that has not moved past it never loops.
    private var panelWaitFired = Long.MIN_VALUE

    /** How many times the wait's one-shot update fired; tests read it (it must never loop). */
    @androidx.annotation.VisibleForTesting
    internal var panelWaitWakeCount = 0

    @Synchronized
    private fun schedulePanelWaitWake(deadline: Long?) {
        if (deadline == panelWaitAt && panelWaitJob?.isActive == true) return
        panelWaitJob?.cancel()
        panelWaitAt = deadline
        panelWaitJob = deadline?.takeIf { it > panelWaitFired }?.let { at ->
            viewModelScope.launch {
                delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 1)
                synchronized(this@SportsLiveZapViewModel) { panelWaitFired = maxOf(panelWaitFired, at) }
                panelWaitWakeCount++
                panelWaitWakes.update { it + 1 }
            }
        }
    }
    val panelOpen: StateFlow<Boolean> = _panelOpen.asStateFlow()

    // live.20: "OK switch · Hold OK more · Back close" under the panel, for the profile's first few openings only.
    private val _panelKeysHint = MutableStateFlow(false)
    val panelKeysHint: StateFlow<Boolean> = _panelKeysHint.asStateFlow()

    /**
     * The guide's and the panel's "Scores held 1:15 to match your stream" hold (TV report #14), m:ss; null when no hold
     * applies or Scores is not Show ([scoreHoldText]).
     */
    val scoreHold: StateFlow<String?> = combine(liveScores.scoreHoldMs, liveScores.mode) { holdMs, mode -> scoreHoldText(holdMs, mode) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // The panel's games are tracked for live scores only while it is open: the section stops its own
    // tracking when the player covers it (ON_STOP), so the player has its own scope.
    private val scoreTracker = LiveScoresTracker(LiveScoresRepository.SCREEN_PLAYER_PANEL, liveScores)

    // Hide until focused: a row's score shows after it has been focused for a second.
    private val reveal = ResultSpoilerReveal(viewModelScope, liveScores.mode)

    // The focused panel row (Hide until focused reveal).
    @Volatile
    private var focusedRowKey: String? = null

    // #164: the open panel's frozen order and the chip it was taken under; null while closed.
    @Volatile
    private var frozenOrder: FrozenPanelOrder? = null
    @Volatile
    private var frozenChip: String? = null

    // live.29 step 7b: each ended game's first-seen end under the ESPN-first list, for one profile (Live now's linger rule).
    // Written only by the lineup's one collector.
    private var panelEndedSince: Map<String, Long> = emptyMap()
    private var panelEndedProfile: Int? = null

    // live.29 #581: the truth snapshot the lineup last read (this profile's, as built); null under the classic list. The
    // next-game pickers read it at their own clock ([truthNow]).
    @Volatile
    private var panelTruthBuilt: TruthSnapshot? = null

    // Review L2: set first in onCleared; the lineup's build demands nothing after it.
    @Volatile
    private var panelCleared = false

    // When a key was last pressed in the open panel: after PANEL_IDLE_REORDER_MS without one, the order is taken afresh.
    @Volatile
    private var lastPanelKeyAtMs = 0L

    /**
     * The live games panel's one ordered list (#142): the list the panel shows and CH+/CH- walk, kept current
     * for a player with a session, open or not. Grouped by V2 group with followed teams first ([panelLineup]),
     * under the panel's chip, its order frozen while the panel is open (#164). Ticks only while the panel is open
     * (while closed, an order change comes with the next list or score); scores are polled only while open.
     */
    private val lineup: StateFlow<PanelLineup?> = if (!hasSession) {
        MutableStateFlow(null)
    } else {
        // A game's teams identified in the background (#168, by the section) list it under its sport here too, and a
        // team list landing merges copies of one game by their teams (live.18): both build the list again, 2 s after
        // the last change and only once the panel is closed (an open panel keeps its snapshot).
        val rebucket = SportsLiveSharedBuckets.stampChanges()
            .debounce(REBUCKET_DEBOUNCE_MS)
            .transform<Any, Unit> {
                _panelOpen.first { open -> !open }
                emit(Unit)
            }
            .onStart { emit(Unit) }
        val all = combine(
            repo.latest, repo.claimedCatalogs, repo.endedKeys, repo.followedTeams, rebucket
        ) { load, claimed, ended, followed, _ ->
            liveGamesPanelItems(
                items = load?.items.orEmpty(),
                claimedKeys = claimed.mapTo(HashSet()) { it.key },
                endedKeys = ended,
                followed = followed,
                nowMs = System.currentTimeMillis(),
                addonOrder = claimed.map { it.addon.id }.distinct(),
                // The section's and Home's sorting of this load (live.20): no second merge of the same games.
                load = load
                // Unrouted two-team games take their teams' league here too (P4), as in the section's lists.
            ).map { SportsLiveTeamIdentity.identified(SportsLiveSportInference.infer(it, TeamDirectory.shared)) }
                // Debug builds: rows that look like one game but did not merge (live.18).
                .also { if (BuildConfig.IS_DEBUG_BUILD) SportsLiveDupes.log("PANEL", it, System.currentTimeMillis()) }
                .also(identify) to followed
        }.flowOn(computeDispatcher)
        // The games under the chip are the ones listed and tracked: My sports' (#146), or every game under All sports.
        // Scoped again when the team directory changes (#159: a league's team list landing tells games apart).
        // #808: built again when an untimed listing no source confirms reaches its cap (then an Other stream), never polled.
        // #867: and again when ESPN's kickoff moves a card's cap clock earlier.
        val capWakes = combine(all, SportsLiveUnconfirmedCards.shared.changes) { loaded, _ -> loaded }
            .flatMapLatest { (loaded, _) -> SportsLiveUnconfirmedCards.shared.wakes(loaded) }
        val items = combine(all, panelChip, mySports, logos.revision, capWakes) { (loaded, followed), chip, sports, _, _ ->
            // #218: every report says what My sports holds.
            SportsLiveReportTrail.onMySports(mySportsReportLine(sports))
            // Audit G15: a session started on Channels lists its channels, in the order CH± walks them, never Live now's games.
            controller.session(contentId)?.channelGuideItems()?.let { channels ->
                return@combine PanelList(channels, chip, filterPanelItems(channels, chip), followed, channels, channels = true, mySports = sports)
            }
            // live.27: "A vs B" listings that are no game in progress (Live now's Other streams) are never in the lineup or
            // its counts (SportsLiveOtherStreams).
            val list = SportsLiveOtherStreams.split(loaded, System.currentTimeMillis()).first
            // More live (user 2026-11-21): under My sports the listings that are no game (H) are never in the lineup, and the
            // All sports value shows More live's games, by sport (the games My sports leaves out), not everything.
            val (games, others) = if (sports.isDefault) list to emptyList<SportsLiveItem>() else SportsLiveOtherEvents.split(list)
            val scoped = SportsLiveMySportsScope.scope(games, sports)
            val scopedKeys = scoped.mapTo(HashSet()) { it.streamKey }
            val moreLive = SportsLiveMoreLive.groups(games.filter { it.streamKey !in scopedKeys }, others)
            val base = if (chip == SportsLiveUiState.ALL_SPORTS_FILTER) moreLive.flatMap { it.items } else scoped
            PanelList(list, chip, filterPanelItems(base, chip), followed, scoped, moreLive, mySportsPicked = !sports.isDefault, mySports = sports)
        }
        // Ticks while the panel is open, so a grace or an estimate running out regroups its games.
        // A logo learned while open (a score feed answering, the map loading) redraws the rows.
        val ticks = _panelOpen.flatMapLatest { open ->
            if (open) kotlinx.coroutines.flow.merge(panelTicks(), panelWaitWakes.drop(1).map { }) else flowOf(Unit)
        }
        val storedPicks = channelPicks.catch { emit(SportsLiveChannelPicks.NONE) }
        val ticking = combine(items, ticks, logos.revision, liveScores.logosLoaded, storedPicks) { panelList, _, _, loaded, picks ->
            Triple(panelList, loaded, picks)
        }
        // The real Scores setting (status) and what is drawn (hidden while behind live): never swapped (#739 B3).
        val modes = combine(liveScores.mode, shownMode) { real, shown -> real to shown }
        val unmatchedAndTruth = combine(liveScores.unmatched, panelTruth) { unmatched, truth -> unmatched to truth }
        combine(ticking, liveScores.scores, modes, reveal.revealed, unmatchedAndTruth) { (panelList, loaded, picks), scores, (scoresMode, shownScoresMode), revealed, (unmatched, truthSnapshot) ->
            val list = panelList.shown
            // live.29 #581 (review #524a L4): the game playing is judged too when the panel's lists leave it out.
            val judged = panelTruthItems(panelList.all, SportsLiveZapSessions.current()?.current)
            // live.29 step 7b (#524): the panel's games are the truth hub's PANEL demand (judged; polled while it is open).
            // Review L2: never again once the player is gone (a build in flight as it closes).
            if (!panelCleared) panelSeam?.invoke(judged.filterNot { it.isChannel })
            // Channels phase 1: the favorites among the panel's channels, by stream key.
            val favorites = if (picks.favorites.isEmpty()) {
                emptySet()
            } else {
                SportsLiveChannelFavorites.resolve(picks.favorites, panelList.all.filter { it.isChannel }).mapTo(HashSet()) { it.streamKey }
            }
            val nowMs = System.currentTimeMillis()
            // live.29 step 7b (#524): under the ESPN-first list every status comes from the truth pass, through Live now's one
            // producer ([SportsLiveTruthLiveNow.rows]), so a game reads the same and counts the same on Live now and here
            // (#496). Null under the classic list: the rules below, unchanged.
            val fromTruth = truthSnapshot?.let { built ->
                // Review L1: another profile's snapshot (a switch not rebuilt yet) is never this player's: wait (Checking).
                val snapshot = if (built.profileId == profileId) built else TruthSnapshot.warming(nowMs, profileId)
                // Review #581 L2: a warming snapshot (another profile's not rebuilt yet, a cold open) says nothing is over;
                // the pickers keep the classic rules until a pass has answered.
                panelTruthBuilt = snapshot.takeUnless { it.spineState == SpineState.WARMING && it.games.isEmpty() }
                val read = truthAt(snapshot, nowMs)
                if (read.profileId != panelEndedProfile) {
                    panelEndedProfile = read.profileId
                    panelEndedSince = emptyMap()
                }
                SportsLiveTruthLiveNow.rows(judged, read, scores, nowMs, panelEndedSince).also { panelEndedSince = it.endedSince }
            }
            if (truthSnapshot == null) panelTruthBuilt = null
            // Ended games (#60) go to the last group; ESPN finals leave the panel half an hour on.
            val canEstimate = SportsLiveEndedGames.estimateGate(scoresMode == ScoresMode.OFF, unmatched)
            // #354: Live now's further end rules too (overdue, no stream at all past the estimate), so the panel never calls
            // LIVE a game Live now shows as Probably ended. Dead-link checks stay Live now's.
            // F8: no #275 rule here: the panel's list already leaves out every game whose lookups found no stream.
            // The game playing here streams now: never "overdue" in its own panel, whatever its listed start (a long watch
            // outlives the resolve cache that hasRecentLinks reads; an addon's start can be days old).
            val playingKey = SportsLiveZapSessions.current()?.current?.streamKey
            val streaming: (SportsLiveItem) -> Boolean = { item ->
                item.streamKey == playingKey || item.alternates.any { it.streamKey == playingKey } || repo.hasRecentLinks(item)
            }
            fun splitOf(items: List<SportsLiveItem>) = SportsLiveEndedGames.shared.split(items, scores, nowMs, canEstimate).let { split ->
                split.with(SportsLiveEndedGames.shared.moreEnds(split.live, scores, nowMs, emptySet(), streaming))
            }
            val panelSplit = if (fromTruth != null) {
                panelTruthSplit(list, panelList.all, fromTruth, scores)
            } else {
                val split = splitOf(list)
                // The chips count live, zappable games (#145): finals and just ended games of every chip are left out.
                val allSplit = if (list === panelList.all) split else splitOf(panelList.all)
                // F4: a dropped game (past its drop time) is in no group either: it counts as finished too.
                // L5: a postponed or cancelled game is no live game either, under every chip.
                PanelSplit(
                    live = split.live,
                    justEnded = split.justEnded,
                    ended = split.ended,
                    finished = allSplit.overKeys(panelList.all) + SportsLiveEndedGames.postponedKeys(panelList.all, scores),
                    scores = split.scoresWithFinals(scores),
                    notStarted = allSplit.notStarted
                )
            }
            val splitFinished = panelSplit.finished
            // A final in its grace is grouped (and chipped) as the final it is, never as live (C3).
            // Spoiler protection (#151): a kept Just ended final is stamped too, as on Live Now's board.
            val protection = liveScores.protection.value
            val boardScores = protection.stampAll(panelSplit.scores)
            val ended = panelSplit.ended.mapValues { (_, game) -> game.event?.let { game.copy(event = protection.stamp(it)) } ?: game }
            // H: a listing that is no game (More live's Other) says LIVE only when ESPN has it in play.
            val unconfirmed = panelList.moreLive.firstOrNull { it.key == SportsLiveMoreLive.OTHER }?.items
                ?.filter(SportsLiveOtherEvents::isOtherEvent)?.mapTo(HashSet()) { it.streamKey }.orEmpty()
            // The one shared order (live.25, #225): Live now's, the guide's and CH±'s ([SportsLiveLineup], same inputs), kept
            // inside each status group. More live (the All sports value) keeps its own grouping by sport, as on Live now.
            // A Channels session's list (G15) keeps the order CH± walks.
            val ordered = if (panelList.chip == SportsLiveUiState.ALL_SPORTS_FILTER || panelList.channels) {
                panelSplit.live
            } else {
                SportsLiveLineup.order(panelSplit.live, panelList.mySports, panelSplit.scores, scoresMode)
            }
            val truthStatuses = fromTruth?.statuses.orEmpty()
            val grouped = groupPanelRows(
                ordered + panelSplit.justEnded, boardScores, scoresMode, revealed, nowMs, ended, logos, keepOrder = true, unconfirmed = unconfirmed,
                truth = truthStatuses, shown = shownScoresMode
            )
            // #164: while the panel is open its order stays as it opened (rows update in place, new ones go to the end of
            // their group, gone ones stay dimmed); a new chip or two idle minutes take the fresh order. Closed: fresh.
            val open = _panelOpen.value
            val keep = frozenOrder?.takeIf {
                open && frozenChip == panelList.chip && nowMs - lastPanelKeyAtMs < PANEL_IDLE_REORDER_MS
            }
            // Started from Live now's list: its order as shown (the calm order) leads inside each group (live.25, #225).
            val seed = SportsLiveZapSessions.current()?.takeIf { it.tab == SportsLiveTab.LIVE_NOW }?.seed
            // Favorites lead a Live now list only: a Channels session's list is CH±'s, as it is (G15).
            val (rows, frozen) = freezePanelLineup(panelLineup(grouped, if (panelList.channels) emptySet() else favorites, seed), keep)
            if (open) {
                frozenOrder = frozen
                frozenChip = panelList.chip
                // Idle: the fresh order was just taken, and is kept from here.
                if (keep == null) lastPanelKeyAtMs = nowMs
            } else {
                frozenOrder = null
            }
            // The rows CH± passes over count as finished too, so the chip's count is the banner's "of N".
            val finished = splitFinished + rows.filterNot { it.zappable }.map { it.item.streamKey }
            // #375: while open (its games tracked for scores then), covered games no feed has answered for yet wait, at
            // most SportsLiveScoreWait.MAX_WAIT_MS; closed, nothing waits (the wait starts again when it opens).
            val awaiting = if (fromTruth != null) {
                // live.29 step 7b: the truth pass's own wait (Checking), open or not; a new snapshot rebuilds the panel.
                fromTruth.checking
            } else {
                panelWait.awaiting(if (open) panelSplit.live else emptyList(), scores, canEstimate, nowMs, liveScores::espnUnreachable).also {
                    schedulePanelWaitWake(panelWait.deadline)
                }
            }
            PanelLineup(
                panelList, rows, scoresMode, shownScoresMode, boardScores, ended, revealed, nowMs, loaded, finished, favorites, awaiting,
                // live.29 step 7b (§1.7): probably live, waiting or not-started games are listed and zapped to, never counted
                // live on the chips: their count is Live now's.
                // #659 (review): classic, a game whose ESPN match has not started reads its start: listed, never counted live.
                uncounted = fromTruth?.let { panelTruthUncounted(panelList.all, it) } ?: panelSplit.notStarted,
                truth = truthStatuses
            )
        }.flowOn(computeDispatcher)
            // An update that throws is retried, never the end of the lineup (TV report #14: `.catch { }` here ended it for the
            // player's life, and the guide's scores and clocks stood still). Until it recovers, the last lineup stays; a
            // player whose sources cannot be read keeps the session's own order (null).
            .retryAfterError(LINEUP_RETRY_MS) { error ->
                if (BuildConfig.IS_DEBUG_BUILD) android.util.Log.w("SportsLiveZap", "panel lineup update failed, retrying", com.nuvio.tv.core.LogRedact.error(error))
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    init {
        // live.29 step 7b: the panel's games are polled for the truth hub only while it is open (classic: its scores too);
        // closed, they stay judged for CH± and the banner.
        val seam = panelSeam
        if (seam != null) viewModelScope.launch { _panelOpen.collect { open -> seam.visible(open) } }
    }

    /**
     * The live games panel while it is open: [lineup]'s rows, each drawn as the Scoreboard draws it (#83).
     * Nothing is shown before the kept logo map is read (I3): known teams never show as letters first; nor
     * before the Scores setting is read. Its games are tracked for scores while it shows.
     */
    val panel: StateFlow<SportsLiveZapPanelState?> = combine(lineup, panelSession, liveScores.watchedScores) { current, session, watchedScores ->
        if (session == null || current == null || !current.logosLoaded) {
            null
        } else {
            val playingKey = session.current.streamKey
            // live.29 #581 (review #524a L4): Now playing's truth status, also for a game the panel's lists leave out (judged
            // beside them, [panelTruthItems]) or one playing a merged card's other source.
            val playingTruth = current.truth[panelPlayingTruthKey(current.list.all, playingKey)]
            val nowTruth = if (playingTruth == null || playingKey in current.truth) current.truth else current.truth + (playingKey to playingTruth)
            // #213: the game playing is served with no score or clock (Q18); Now playing, beside the picture, shows its
            // delayed score and clock as the rows do. Only its own row reads it: its other copies are never drawn.
            val watchedScore = watchedScores[playingKey]?.takeIf { current.shownMode != ScoresMode.OFF }
                // live.29 step 7b: under the ESPN-first list only for a game the truth pass serves (Live now's rule).
                ?.takeUnless { sportsLiveTruthHides(it, playingTruth) }
            val boardScores = if (watchedScore == null) current.boardScores else current.boardScores + (playingKey to watchedScore)
            val listed = current.rows.firstOrNull { it.item.streamKey == playingKey }
            // #140: Now playing is pinned above the list; a game the chip or My sports leaves out gets its own row.
            val nowRow = listed?.takeIf { watchedScore == null }
                ?: groupPanelRows(
                    listOf(listed?.item ?: current.list.all.firstOrNull { it.streamKey == playingKey } ?: session.current),
                    boardScores, current.mode, current.revealed, current.nowMs, current.ended, logos, truth = nowTruth, shown = current.shownMode
                ).firstOrNull()?.let { built -> listed?.let { built.copy(placed = it.placed, isNew = it.isNew, gone = it.gone) } ?: built }
            // J7: the game played before this one, while it is still live and in the panel's filter, under Now playing.
            val backItem = SportsLiveJustWatched.shared.justWatched(
                session.current,
                justWatchedPool(current.list.shown, current.finished)
            )
            val backRow = backItem?.let { item ->
                current.rows.firstOrNull { it.item.streamKey == item.streamKey }
                    ?: groupPanelRows(listOf(item), boardScores, current.mode, current.revealed, current.nowMs, current.ended, logos, truth = current.truth, shown = current.shownMode).firstOrNull()
            }
            val drawn = (if (nowRow == null || nowRow in current.rows) current.rows else current.rows + nowRow)
                .let { rows -> if (backRow == null || backRow in rows) rows else rows + backRow }
            val state = SportsLiveZapPanelState(
                rows = current.rows,
                currentKey = playingKey,
                chips = panelChips(current.list.all, current.list.chip, current.list.scoped),
                chip = current.list.chip,
                allItems = current.list.all,
                // #470: games waiting for ESPN read their start: not counted live, as on Live Now.
                counts = panelChipCounts(
                    current.list.all.filterNot { current.notCounted(it.streamKey) },
                    current.list.scoped.filterNot { current.notCounted(it.streamKey) }
                ).let { counts ->
                    // live.29 step 7b (§1.7): under the ESPN-first list a chip with no confirmed game shows no number, never
                    // "0" while probably live games are listed.
                    if (current.truth.isEmpty()) counts else counts.filterValues { it > 0 }
                },
                // #83: each row drawn as the Scoreboard draws it.
                boards = panelBoards(drawn, boardScores, current.mode, current.revealed, current.nowMs, current.ended, current.list.followed, liveScores.unmatched.value, current.favorites, shown = current.shownMode)
                    .let { boards -> withPanelAwaiting(boards, current.awaiting) }
                    .associateBy { it.board.item.streamKey },
                boxScores = current.rows
                    .filter { panelRowOk(it, strictGame(current, it.item)) == PanelRowOk.BOX_SCORE }
                    .mapTo(HashSet()) { it.item.streamKey },
                nowPlayingRow = nowRow,
                justWatchedRow = backRow,
                // #167: under My sports (All picked), the list ends with the live games it hides, one press from All sports.
                // More live (user 2026-11-21): under My sports (All picked), the list ends with its row.
                hiddenByMySports = if (current.list.chip == null) {
                    current.list.moreLive.sumOf { group -> group.items.count { it.streamKey !in current.finished } }
                } else {
                    0
                },
                moreLive = if (current.list.chip == null) {
                    SportsLiveMoreLive.summary(
                        current.list.moreLive.map { group -> group.copy(items = group.items.filter { it.streamKey !in current.finished }) }
                            .filter { it.items.isNotEmpty() }
                    )
                } else {
                    emptyList()
                },
                loading = repo.latest.value == null,
                mySportsPicked = current.list.mySportsPicked
            )
            // Laid out here, off the main thread.
            state.guide
            ShownGamesLog.noteItems(if (guideTable.value) ShownGamesLog.TABLE else ShownGamesLog.PANEL, current.rows.map { it.item }, current.boardScores.takeIf { current.shownMode != ScoresMode.OFF })
            ShownPanel(current, state, session)
        }
    }.flowOn(computeDispatcher)
        // A lineup built under another chip is never drawn (#216): opening resets All sports to My sports, and the
        // lineup kept from before would show the old scope (and its rows) until the new one lands; the old state stays.
        .filter { shown -> shown == null || shown.lineup.list.chip == panelChip.value }
        .map { shown ->
        shown ?: return@map null
        // A list built before closePanel can arrive after it: it must not become the tracker's cards, or
        // the next open would start tracking this session's list.
        if (panelSession.value !== shown.session) return@map null
        // Under Off too: only the start of games listed live is read then, never a score (live.20, a wrong LIVE).
        // The game playing too, when the chip or My sports leaves it out: its pinned row gets its score (live.20).
        scoreTracker.update(panelTrackedCards(shown.lineup.list.shown, shown.state.nowPlayingRow?.item), enabled = true)
        // #218: a report says what the panel showed: its scope, and each row's tag and whether its score showed.
        SportsLiveReportTrail.onPanel(
            panelReportScope(shown.lineup.list.chip),
            shown.state.rows.take(SportsLiveReportTrail.MAX_PANEL_ROWS).mapNotNull { row -> shown.state.boards[row.item.streamKey]?.board?.let(::panelReportRow) }
        )
        shown.state
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The open panel's "▶ Ready" / "No stream yet" marks (#147, 1b), by stream key; none for a game with no mark.
     * "▶ Ready" only on my games' rows (BUG-F): a zap neighbour's prefetch verifies links without marking its row.
     */
    val panelReadiness: StateFlow<Map<String, SportsLiveReadyMark>> = combine(panel, readiness.marks, readiness.mine) { state, _, _ ->
        state?.rows.orEmpty().mapNotNull { row -> readiness.rowOf(row.item)?.let { row.item.streamKey to it } }.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // Hide until focused: rows reveal only once the user has pressed a key in the panel, so opening it
    // (focus lands on the game playing) never reveals a score by itself.
    private var panelKeyPressed = false
    /** The focused panel row's stream key, or null when no row is focused (Hide until focused reveal). */
    fun onPanelRowFocus(key: String?) {
        focusedRowKey = key
        if (panelKeyPressed) reveal.onFocus(revealable(key))
        // B2: a row rested on is looked up, so OK on it starts at once; never the game playing.
        activePrefetcher?.onFocus(
            key?.takeIf { it != nowPlaying?.streamKey }
                ?.let { focused -> lineup.value?.rows?.firstOrNull { it.item.streamKey == focused }?.item }
                ?.takeIf(::sportsLiveAutoPlayEligible)
        )
    }

    /** Panel rows revealed under Hide until focused (for tests). */
    internal val revealedRows: Set<String> get() = reveal.revealed.value

    /** A key was pressed inside the panel: from now on a row focused for a second reveals its score. */
    fun onPanelKey(keyCode: Int = 0) {
        lastPanelKeyAtMs = System.currentTimeMillis()
        // B2: any key keeps the guide open another GUIDE_IDLE_CLOSE_MS.
        if (_panelOpen.value && guideTable.value) guideIdle.kick()
        // Research 8: Info brings the keys hint back, whenever the viewer wants it.
        if (keyCode == android.view.KeyEvent.KEYCODE_INFO) _panelKeysHint.value = true
        if (panelKeyPressed) return
        panelKeyPressed = true
        reveal.onFocus(revealable(focusedRowKey))
    }

    /**
     * #916: the row as drawn decides ([ScoreboardRow.revealable]); one that could not show the score reveals nothing. Read
     * from the drawn boards: the game playing is Now playing's row there, not the list's copy with its score masked.
     */
    private fun revealable(key: String?): String? = key?.takeIf { panel.value?.boards?.get(it)?.board?.revealable == true }

    private val shortPressKeys = SportsLiveShortPressKeys()

    // The game this player plays, for "Ended while you're watching" (#60).
    internal val nowPlaying: SportsLiveItem? = SportsLiveZapSessions.activeFor(contentId)?.current

    // Only the game playing is scored for the toast, while the player is started and Scores is not Off.
    private val nowTracker = LiveScoresTracker(LiveScoresRepository.SCREEN_PLAYER_NOW, liveScores)

    // ESPN's delayed view showed the game playing in play: only then may it say it ended here.
    private var nowSeenLive = false

    // The Scores setting as the game playing was last scored: the end card's title follows it.
    @Volatile
    private var nowMode: ScoresMode? = null

    // "When a game ends" as last read (#161).
    @Volatile
    private var endAction: SportsLiveGameEndAction = SportsLiveGameEndAction.DEFAULT

    // The reminders as last read: which games are mine for the end card's automatic move (#161).
    @Volatile
    private var remindersNow: RemindersState = RemindersState()

    private val _endCard = MutableStateFlow<SportsLiveEndCard?>(null)

    // #1085: one raise at a time, so a final card still being built never overwrites the stopped card raised meanwhile.
    private val raiseEndLock = Mutex()

    /**
     * The end-of-game card (#161), one end-of-game experience in place of the full-time toast (#60): raised
     * when ESPN's delayed view says the game playing is over, or when its stream stopped as the game ended
     * ([SportsLiveGameWatch.ends]: the recovery ladder never runs then). The overlay shows it when nothing
     * else is up and says so ([onEndCardVisible]): only then is an ESPN final claimed
     * ([SportsLiveFullTimeAnnouncements], shared with the followed-team alerts, #42), and only then does its
     * 10 s Up next countdown start. Under Stay, while the stream still plays, it is a toast only.
     */
    val endCard: StateFlow<SportsLiveEndCard?> = _endCard.asStateFlow()

    /**
     * #1079: an end card raised at live but not on screen yet (the controls or the panel were up) waits while the viewer is
     * behind live ([scoresHidden]): it carries the score as it was drawn at live. Once back at live it shows as raised.
     * A stopped card is drawn in the player's mode when raised ([raiseEnd]), so it never waits: the viewer can move on.
     */
    val endCardHeld: StateFlow<Boolean> = combine(_endCard, scoresHidden) { card, hidden -> hidden && card != null && !card.streamStopped }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private var endJob: Job? = null
    private val countdown = SportsLiveEndCountdown()

    // The player is started: only then is the game playing scored and its end looked for.
    private val playerStarted = MutableStateFlow(false)

    // The card's ESPN final was claimed (it showed), and the card is on screen now.
    private var endClaimed = false
    private var endVisible = false

    // The ESPN event a card was raised for: one card per game per player.
    private var endEventId: String? = null

    // #1125: a stopped card was raised: the last word for this game, also once the viewer closed it.
    // #1131: set as the stopped raise is asked for, so a final card still being built ahead of it never shows.
    private var endStopped = false

    init {
        if (arrival.value != null) {
            viewModelScope.launch {
                delay(BANNER_MS)
                arrival.value = null
            }
        }
        viewModelScope.launch { gameEndAction.collect { endAction = it } }
        viewModelScope.launch { reminders.collect { remindersNow = it } }
        nowPlaying?.let { item ->
            gameWatch.watch(item)
            viewModelScope.launch {
                // Paused while the player is stopped: nothing is scored or raised behind Home.
                // The directory moving re-places the game (live.20): an untagged game is tracked once its league is known.
                playerStarted.flatMapLatest { started ->
                    if (started) {
                        combine(liveScores.scores, liveScores.mode, TeamDirectory.shared.revision, scoresHidden) { scores, mode, _, hidden ->
                            Triple(scores[item.streamKey], mode, hidden)
                        }
                    } else {
                        emptyFlow()
                    }
                }.collect { (snapshot, mode, hidden) ->
                    nowMode = mode
                    nowTracker.update(listOf(playerTrackedCard(item)), enabled = mode != ScoresMode.OFF)
                    // #739: no end card while behind live; it comes when the viewer is back at live (this runs again then).
                    // #1048: the bookkeeping runs hidden too; only the end card waits.
                    gameWatch.note(item.id, ScoreChips.matchedEvent(item, snapshot))
                    if (SportsLiveFullTimeToasts.isLive(item, snapshot)) nowSeenLive = true
                    if (hidden) return@collect
                    val toast = SportsLiveFullTimeToasts.of(item, snapshot, mode, nowSeenLive) ?: return@collect
                    raiseEnd(GameEndReason.FINAL, streamStopped = false, eventId = toast.eventId)
                }
            }
            // The player stopped the stream because the game ended (#161): the card, never an error.
            viewModelScope.launch {
                gameWatch.ends.collect { (gameId, reason) ->
                    if (gameId == item.id) raiseEnd(reason, streamStopped = true, eventId = null)
                }
            }
        }
    }

    /** The player started (true) or stopped: the game playing is scored only meanwhile. */
    fun onPlayerStarted(started: Boolean) {
        if (started) nowTracker.onStart() else nowTracker.onStop()
        playerStarted.value = started
        // Q18 (#85): while it plays, its game shows no score or clock from us and the others' scores wait.
        val item = nowPlaying
        if (started && item != null) {
            WatchingNow.shared.watch(watchOwner, (listOf(item) + item.alternates).mapTo(HashSet()) { it.streamKey }, item.addonId)
        } else {
            WatchingNow.shared.stop(watchOwner)
        }
        neighbourJob?.cancel()
        neighbourJob = null
        val prefetch = activePrefetcher ?: return
        if (!started) return
        // B2: the games ▲ and ▼ zap to are resolved (and their links probed once) after this one had time to start,
        // so its own start never shares the box's bandwidth with them.
        neighbourJob = viewModelScope.launch {
            delay(NEIGHBOUR_PREFETCH_DELAY_MS)
            prefetch.prefetchNow(
                listOfNotNull(controller.nextTarget(contentId, forward = true), controller.nextTarget(contentId, forward = false))
                    .filter(::sportsLiveAutoPlayEligible)
            )
        }
    }

    // This player's key in [WatchingNow].
    private val watchOwner: String get() = "player:" + (contentId ?: "")

    /** How far the player is behind its live edge (its live window, polled by the overlay; null: unknown). */
    fun onBehindLive(ms: Long?) {
        WatchingNow.shared.behindLive(watchOwner, ms)
    }

    /** The viewer paused (true) or resumed the game playing (#739): while paused, every score in the player hides. */
    fun onPaused(paused: Boolean) {
        WatchingNow.shared.paused(watchOwner, paused)
    }

    /** "Scores ahead? +15 s" (Q18, #85): one more press for the source playing; its new seconds, or null. */
    fun onScoresAhead(onNudged: (Int) -> Unit) {
        val source = nowPlaying?.addonId ?: return
        viewModelScope.launch { onNudged(nudgeScores(source)) }
    }

    /**
     * The game playing ended ([reason]); [streamStopped]: its stream is gone too. Once per ESPN game per player
     * (a stream stopping afterwards still turns the card into its stopped form); never for one the alerts
     * already announced while the stream plays.
     */
    private suspend fun raiseEnd(reason: GameEndReason, streamStopped: Boolean, eventId: String?) {
        // #1079 #1085: behind live as the game ends, read before waiting for the lock (a raise queued behind another
        // waits through its look-up, and a stopped player may clear its pause meanwhile).
        val behindAtEnd = WatchingNow.shared.behindNow
        // #1131: the stopped card is the last word from the moment it is asked for: a final still being built ahead of it
        // may have missed a pause that started and cleared while it waited, so it never shows.
        if (streamStopped) {
            if (endStopped) return
            endStopped = true
        }
        raiseEndLock.withLock { raiseEndLocked(reason, streamStopped, eventId, behindAtEnd) }
    }

    private suspend fun raiseEndLocked(reason: GameEndReason, streamStopped: Boolean, eventId: String?, behindAtEnd: Boolean) {
        val item = nowPlaying ?: return
        // The OR rule: behind as the game ended, once this raise has its turn, or as the card is made (below).
        val behind = behindAtEnd || WatchingNow.shared.behindNow
        val shown = _endCard.value
        // #1085 #1125: a stopped card is the last word for this game: a final arriving later never replaces it, nor
        // raises a card of its own once the viewer closed it (it may have been built behind live).
        if (endStopped && !streamStopped) return
        if (!streamStopped) {
            if (eventId != null && (endEventId == eventId || SportsLiveFullTimeAnnouncements.isAnnounced(eventId))) return
            endEventId = eventId
        }
        val session = controller.session(contentId)
        val lineupItems = lineup.value?.rows?.map { it.item } ?: session?.items.orEmpty()
        val scores = liveScores.scores.value
        val nowMs = System.currentTimeMillis()
        val truth = truthNow(nowMs)
        val finished = overKeys(lineupItems, scores, nowMs, truth)
        val savedForLater = sportsLiveSavedForLater(liveScores.protection.value, scores)
        val reminded = remindersNow
        val isMine = { game: SportsLiveItem ->
            SportsLiveMyGames.isMine(game, reminded, savedForLater, ScoreChips.matchedEvent(game, scores[game.streamKey]))
        }
        val isReady = { game: SportsLiveItem -> readiness.of(game) == SportsLiveReadyMark.READY }
        // #183: a ✓ ready game first within each step; never one with no working stream, nor one saved for later (#184).
        // One of my games showing "▶ Ready" before all: the only kind the card moves to by itself (research 6).
        val next = SportsLiveNextGame.pick(
            item, lineupItems, scores, finished, tried.ids(),
            knownGood = { game -> readiness.of(game) == SportsLiveReadyMark.READY || workingLinks.goodStream(game.streamKey) != null },
            noStream = noStreamIds(lineupItems),
            savedForLater = savedForLater,
            mineReady = { game -> isReady(game) && isMine(game) },
            mode = scoresModeNow,
            truthOver = truth != null
        ).takeUnless { gameWatch.debugNoNext }
        val upcoming = if (next != null) null else upcomingGame(nowMs)
        val snapshot = ScoreChips.matchedEvent(item, scores[item.streamKey]) ?: gameWatch.snapshot(item.id)
        val action = endAction
        val move = SportsLiveEndCountdown.move(
            action, next, hasSound = true, isMine = isMine, isReady = isReady, mayAutoMove = stillWatching.mayAutoMove()
        )
        // #1079: drawn in the player's mode, so a card raised behind live (the stream stopped meanwhile) has no score or Box score.
        // #1083: the pause read at the start and again now (not the flow catching up): behind at either read hides the score;
        // no Box score while the mode is not known yet.
        val drawnMode = nowMode?.let { ScoreWatch.playerMode(it, behind || WatchingNow.shared.behindNow) }
        val card = SportsLiveEndCard(
            item = item,
            reason = reason,
            // #1131: a stopped card that won over a final still being built carries its event (claimed once shown).
            eventId = eventId ?: shown?.eventId ?: endEventId,
            snapshot = snapshot,
            mode = drawnMode,
            next = next,
            upcoming = upcoming,
            boxScore = drawnMode != null && drawnMode != ScoresMode.OFF && snapshot != null,
            streamStopped = streamStopped,
            toastOnly = action == SportsLiveGameEndAction.STAY && !streamStopped,
            countdown = move == SportsLiveEndMove.COUNTDOWN,
            stillWatching = move == SportsLiveEndMove.STILL_WATCHING
        )
        // #1131: a stopped raise asked for while this final card was being built wins: this one never shows.
        if (endStopped && !streamStopped) return
        // A new card (or its stopped form) is claimed and timed afresh once on screen.
        endClaimed = false
        _endCard.value = card
        endJob?.cancel()
        countdown.cancel()
        // Not on screen within a minute (the controls or the panel stayed up): dropped, unless nothing plays.
        if (!streamStopped) {
            endJob = viewModelScope.launch {
                delay(FULL_TIME_PENDING_MS)
                if (!endClaimed) _endCard.value = null
            }
        }
        if (endVisible) onEndCardVisible(true)
    }

    /** The game the nothing-live state names: the soonest still to start among the loaded games. */
    private suspend fun upcomingGame(nowMs: Long): SportsLiveItem? = try {
        val candidates = SportsLiveAlerts.candidates(repo.latest.value, repo.claimedCatalogs.first(), repo.followedTeams.first())
        SportsLiveNextGame.upcoming(candidates, nowMs)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * The overlay shows the card ([visible]) or not (controls, the panel or the zap banner are up, or the player
     * left). The first time it shows, its ESPN final is claimed; one the alerts announced meanwhile goes at once
     * while the stream plays. Shown: the countdown starts when it runs; a card over a stream still playing with
     * no countdown leaves after [FULL_TIME_TOAST_MS].
     */
    fun onEndCardVisible(visible: Boolean) {
        endVisible = visible
        val card = _endCard.value ?: return
        if (!visible || endClaimed) return
        val eventId = card.eventId
        if (eventId != null && !SportsLiveFullTimeAnnouncements.claim(eventId) && !card.streamStopped) {
            dismissEndCard()
            return
        }
        endClaimed = true
        endJob?.cancel()
        endJob = null
        when {
            card.countdown -> {
                countdown.start(System.currentTimeMillis())
                _endCard.value = card.copy(countdownEndsAtMs = countdown.endsAtMs)
                endJob = viewModelScope.launch {
                    delay(SportsLiveEndCountdown.DURATION_MS)
                    // The delay is the clock (a cancel clears the countdown and this job), not the wall time.
                    if (countdown.running && endWatchNext()) stillWatching.onAutoMove()
                }
            }
            !card.streamStopped -> endJob = viewModelScope.launch {
                delay(FULL_TIME_TOAST_MS)
                _endCard.value = null
            }
        }
    }

    /** Back or any key on the card (#161): the countdown stops and the card waits for OK. True when one ran. */
    fun cancelEndCountdown(): Boolean {
        if (!countdown.cancel()) return false
        endJob?.cancel()
        endJob = null
        _endCard.update { it?.copy(countdown = false, countdownEndsAtMs = null) }
        return true
    }

    /** Back with the card on screen (#161): its countdown stops, else it closes. False when no card shows. */
    fun endCardOnBack(): Boolean {
        val card = _endCard.value ?: return false
        if (!endVisible || card.toastOnly) return false
        if (!cancelEndCountdown()) dismissEndCard()
        return true
    }

    /** Stay (or Back with no countdown): the card goes; the postgame stream plays on if it still does. */
    fun dismissEndCard() {
        endJob?.cancel()
        endJob = null
        countdown.cancel()
        _endCard.value = null
    }

    /** Watch next on the card, or its countdown running out: the zap to Up next. False when there is none. */
    internal fun endWatchNext(): Boolean {
        val card = _endCard.value ?: return false
        val next = card.next ?: return false
        val session = controller.session(contentId) ?: return false
        dismissEndCard()
        val lineupItems = lineup.value?.rows?.map { it.item } ?: session.items
        return controller.pick(contentId, next, if (lineupItems.any { it.streamKey == next.streamKey }) lineupItems else session.items + next)
    }

    /** Box score on the card: the Game page on its Box Score tab (#145). Null without a strict ESPN match. */
    internal fun endBoxScore(): SportsLiveGameRequest? {
        // #1085: as drawn now: no Box score (a final score page) while the viewer is behind live.
        val card = _endCard.value?.drawnBehind(WatchingNow.shared.behindNow) ?: return null
        val event = card.snapshot?.takeIf { card.boxScore } ?: return null
        dismissEndCard()
        return SportsLiveGameRequest(
            event,
            revealed = card.mode == ScoresMode.SHOW,
            homeFirst = sportsLiveGameHomeFirst(card.item, event),
            card = card.item,
            section = GameSection.BOX_SCORE
        )
    }

    /** Remind me on the nothing-live state's upcoming game. */
    fun endRemindUpcoming() {
        val upcoming = _endCard.value?.upcoming ?: return
        viewModelScope.launch {
            val on = toggleReminder(upcoming)
            _endCard.update { card -> if (card?.upcoming?.streamKey == upcoming.streamKey) card.copy(upcomingReminded = on) else card }
        }
    }

    /**
     * A short Right with the card on screen (#60's "Next live game →"): Watch next. False when the card is not
     * on screen or has no next game.
     */
    internal fun nextLiveGame(): Boolean {
        if (_endCard.value == null || !endClaimed || !endVisible) return false
        return endWatchNext()
    }

    private val _nextExhausted = MutableStateFlow(false)

    /**
     * Next live game found every other game used up (#138 follow-up): "No other live game is playing right now",
     * with Try again ([retryNextLiveGame]) and Back to Live Now.
     */
    val nextExhausted: StateFlow<Boolean> = _nextExhausted.asStateFlow()

    /**
     * "Next live game" on the player's recovery panel (#138), once the stream could not be recovered: the game
     * playing counts as tried and failed, and the zap goes forward in the lineup to the next live game never tried
     * this session, a known-good one first ([SportsLiveSecondGame.nextAfterFailure]). False, with [nextExhausted]
     * set, when none is left (or false with no zap session).
     */
    internal fun nextLiveGameAfterFailure(): Boolean {
        val session = controller.session(contentId) ?: return false
        tried.noteFailed(session.current)
        val lineupItems = lineup.value?.rows?.map { it.item } ?: session.items
        val scores = liveScores.scores.value
        val nowMs = System.currentTimeMillis()
        val truth = truthNow(nowMs)
        val finished = overKeys(lineupItems, scores, nowMs, truth)
        val next = SportsLiveSecondGame.nextAfterFailure(
            current = session.current,
            lineup = lineupItems,
            scores = scores,
            finishedKeys = finished,
            tried = tried.ids(),
            // #147: ✓ ready (a check, a race, a first frame) or a link that played; ⚠ only when no other is left.
            knownGood = { item -> readiness.of(item) == SportsLiveReadyMark.READY || workingLinks.goodStream(item.streamKey) != null },
            noStream = noStreamIds(lineupItems),
            // #184: never a game saved with Watch later, which would play live.
            savedForLater = sportsLiveSavedForLater(liveScores.protection.value, scores),
            truthOver = truth != null
        )
        if (next == null) {
            _nextExhausted.value = true
            return false
        }
        _nextExhausted.value = false
        return controller.pick(contentId, next, lineupItems)
    }

    /**
     * Card keys of the games over at [nowMs] (live.19 QA F2): the probe's ended games, the open panel's Just ended,
     * dead link checks, and every game of [lineupItems] Live now shows final, ended or "Probably ended" (an estimate,
     * gated as the panel gates it), with every source of a merged card. Up next and "Next live game" never pick one.
     * live.29 #581: under the ESPN-first list ([truth], read at [nowMs]) only what the truth pass calls over
     * ([SportsLiveTruthOver]): an ESPN final, Probably ended, postponed or cancelled; the classic rules are not read.
     */
    private fun overKeys(lineupItems: List<SportsLiveItem>, scores: Map<String, ScoreSnapshot>, nowMs: Long, truth: TruthSnapshot?): Set<String> {
        if (truth != null) return SportsLiveTruthOver.sourceKeys(lineupItems, truth)
        val canEstimate = SportsLiveEndedGames.estimateGate(lineup.value?.mode == ScoresMode.OFF, liveScores.unmatched.value)
        return repo.endedKeys.value + panelEndedKeys() + linkVerdicts.deadKeys +
            SportsLiveEndedGames.shared.overSourceKeys(lineupItems, scores, nowMs, hasRecentLinks = repo::hasRecentLinks, canEstimate = canEstimate)
    }

    /** live.29 #581: the truth snapshot the lineup last read, read at [nowMs]; null under the classic list. */
    private fun truthNow(nowMs: Long): TruthSnapshot? = panelTruthBuilt?.let { truthAt(it, nowMs) }

    /** Game ids marked ⚠ no working stream (#147), and those of [lineupItems] whose every known link failed this session. */
    private fun noStreamIds(lineupItems: List<SportsLiveItem>): Set<String> = sportsLiveNoStreamIds(lineupItems, readiness, workingLinks)

    /** Try again on "No other live game is playing right now": the tried games may be tried again. */
    internal fun retryNextLiveGame(): Boolean {
        tried.clear()
        _nextExhausted.value = false
        return nextLiveGameAfterFailure()
    }

    /** The exhausted card was left (Back to Live Now). */
    internal fun dismissNextExhausted() {
        _nextExhausted.value = false
    }

    /**
     * True when the key was used: a zap. ▼ zaps on even while the arrival banner shows (BUG6/Q10: the banner names the
     * game ▼ goes to; ◀ opens the live games panel). No zaps while a watch party is active.
     */
    fun onKey(keyCode: Int, partyActive: Boolean): Boolean {
        val forward = zapDirection(keyCode, partyActive) ?: return false
        return controller.zap(contentId, forward)
    }

    /**
     * Left or Right, pressed with the controls hidden: a short Left opens the live games panel, a
     * short Right is returned as [SportsLiveShortPress.SHOW_CONTROLS] (both on release). A long press
     * is left to the player, so it gets the repeats and the release. Inactive during a watch party.
     */
    fun onShortPressKey(event: KeyEvent, partyActive: Boolean): SportsLiveShortPress {
        val active = !partyActive && controller.session(contentId) != null
        val result = shortPressKeys.onKey(event, active)
        if (result == SportsLiveShortPress.OPEN_PANEL) openPanel()
        // The full-time toast's "Next live game →" (#60): a short Right moves on instead of showing the controls.
        if (result == SportsLiveShortPress.SHOW_CONTROLS && nextLiveGame()) return SportsLiveShortPress.CONSUMED
        return result
    }

    /**
     * OK opens the new guide (B2) only where the player's OK would show the controls: a live game (not a replay), "OK on
     * live" left on Show controls (Pause keeps its pause; ◀ still opens the guide), and no "Looking for streams…" card
     * wanting OK for its Skip.
     */
    private fun guideOkOpens(): Boolean = guideTable.value && playerOkOffered()

    /**
     * Where OK is the player's live-game OK at all (#218: Hold OK opens the player menu there): a live game (not a
     * replay), "OK on live" left on Show controls (Pause keeps its pause, which the key preview cannot replay), and no
     * card wanting OK for its own buttons.
     */
    private fun playerOkOffered(): Boolean =
        nowPlaying != null && nowPlaying.kind != com.nuvio.tv.domain.model.SportsLiveKind.REPLAY &&
            !okPausesLive.value && banner.value?.looking != true &&
            // The end card and the "no next game" card hold OK for their own buttons.
            _endCard.value?.toastOnly != false && !_nextExhausted.value

    /**
     * The open table's key handler, set by the table while it shows ([SportsLiveGuideTable]): the player's key preview
     * routes the keys to it ([onGuidePreviewKey]), so the table works whatever holds focus (TV test, live.21: OK on a
     * row did not switch).
     */
    @Volatile
    internal var guideKeyHandler: ((KeyEvent) -> Boolean)? = null

    /**
     * Every key the full player sees, first (its key preview, B2): with the table open, the rest of the OK press that
     * opened it is taken and every other key goes to the table ([guideKeyHandler]; false lets the player have it, Back
     * included). With it closed, OK on a live game opens it at once, on its press, while the player is [playerIdle]
     * (no controls, panel, dialog, card or error) and no watch party runs ([partyActive]). True when the key was taken.
     */
    fun onGuidePreviewKey(event: KeyEvent, playerIdle: Boolean, partyActive: Boolean): Boolean {
        if (_panelOpen.value || _playerMenu.value) {
            // The rest of the OK press that opened the guide or the menu is taken (its release never picks a row).
            val rest = playerOk.onKey(event.keyCode, event.action, event.repeatCount, event.downTime, guide = false, menu = false)
            if (rest == SportsLivePlayerOk.CONSUMED) return true
            if (_playerMenu.value || !guideTable.value) return false
            return guideKeyHandler?.invoke(event) ?: false
        }
        // The rest of a ▲ ▼ / CH± press held as the table closed: taken, never a zap (#223, A4).
        if (heldKeys.swallows(event.keyCode, event.downTime)) return true
        val idle = playerIdle && !partyActive && controller.session(contentId) != null
        val menu = idle && playerOkOffered()
        // Audit G9 (live.24): in every other player state (a replay, OK = Pause, the end card, the controls) the press
        // stays the player's, and only a hold of it opens the player menu, Report a problem last.
        val lateMenu = !partyActive && nowPlaying != null
        return when (playerOk.onKey(event.keyCode, event.action, event.repeatCount, event.downTime, guide = idle && guideOkOpens(), menu = menu, lateMenu = lateMenu)) {
            SportsLivePlayerOk.OPEN_GUIDE -> {
                openPanel()
                true
            }
            // A short OK held back to tell it from a hold: the player's own OK now.
            SportsLivePlayerOk.SHORT -> shortOk?.invoke(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_DOWN, event.keyCode, 0)) ?: false
            // #218: the snapshot as the hold starts, before the menu draws; the menu on the release.
            SportsLivePlayerOk.HOLD -> {
                heldReport = captureReport(PLAYER_HOLD_TRIGGER)
                true
            }
            SportsLivePlayerOk.MENU -> {
                _playerMenu.value = true
                true
            }
            SportsLivePlayerOk.CONSUMED -> true
            SportsLivePlayerOk.NONE -> false
        }
    }

    /** The guide's Hold OK menu is up ([held]): it stays open meanwhile, and the idle wait starts again after. */
    fun onGuideMenu(held: Boolean) {
        if (!_panelOpen.value || !guideTable.value) return
        if (held) guideIdle.stop() else guideIdle.kick()
    }

    internal fun openPanel() {
        var session = controller.session(contentId) ?: return
        scoreTracker.onStart()
        panelKeyPressed = false
        focusedRowKey = null
        // #164: the order is taken afresh as the panel opens, then kept while it is open.
        frozenOrder = null
        // CH± keep the zap order frozen at the session's first zap (user, live.24: ▲ then ▼ always returns to the game
        // you were on); opening the guide no longer re-takes it, picking a game from it does ([PlayerZapController.pick]).
        lastPanelKeyAtMs = System.currentTimeMillis()
        // The panel takes over from the arrival banner (#76).
        arrival.value = null
        // Opens on All, or on the chip picked earlier in this playback (#68); never on All sports (#216: it is for one look,
        // and CH± go back to My sports with it).
        if (onAllSports(session)) {
            controller.pickChip(contentId, null)
            session = controller.session(contentId) ?: session
        }
        panelChip.value = openingChip(session)
        panelSession.value = session
        _panelOpen.value = true
        if (guideTable.value) guideIdle.kick()
        _panelKeysHint.value = false
        viewModelScope.launch {
            _panelKeysHint.value = try {
                claimPanelKeysHint()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
        viewModelScope.launch {
            try {
                repo.load(force = false, includeChannels = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The panel keeps showing the last load.
            }
        }
    }

    /** Closes the live games panel; false when it was not open. */
    fun closePanel(): Boolean {
        if (!_panelOpen.value) return false
        _panelOpen.value = false
        heldKeys.onClosed(uptimeMs())
        guideIdle.stop()
        panelSession.value = null
        // #164: the next open (and CH± meanwhile) takes the fresh order.
        frozenOrder = null
        // Untracked now, and the next open starts from no cards rather than this list.
        scoreTracker.update(emptyList(), enabled = false)
        scoreTracker.onStop()
        panelKeyPressed = false
        focusedRowKey = null
        reveal.onFocus(null)
        prefetcher?.stop()
        return true
    }

    // Uptime at which Back closed the panel; see isBackKeyOfPanelClose.
    private var panelClosedOnBackAtMs = Long.MIN_VALUE

    /**
     * Back while the panel is open closes it; false when it was not open. One Back press reaches the
     * player twice on recent Android (the back callback, then the key event), so the press is remembered.
     */
    fun closePanelOnBack(): Boolean {
        if (!closePanel()) return false
        panelClosedOnBackAtMs = SystemClock.uptimeMillis()
        return true
    }

    /** True for the key events of the Back press that has already closed the panel. */
    fun isBackKeyOfPanelClose(event: KeyEvent): Boolean =
        event.keyCode == KeyEvent.KEYCODE_BACK && event.downTime <= panelClosedOnBackAtMs

    /**
     * "Watch with another game" in the live games panel, for the game playing: the second-game picker
     * over the panel's list (the session's before it is grouped), its finals left out (M11). Null (no
     * action) when the session is neither Live now nor Channels.
     */
    fun dualPick(): SportsLiveDualPick? = dualPick({ session -> panel.value?.items ?: session.items }, { session -> panel.value?.allItems ?: session.items })

    // The panel's Just ended games, with every source of each (M11): never offered for dual screen.
    private fun panelEndedKeys(): Set<String> =
        // L5: by the Scoreboard section, Just ended or (#515) Not playing for a postponed game (its panel group is Other).
        panel.value?.rows.orEmpty().filter { it.section.over }.flatMapTo(HashSet()) { it.item.sourceKeys() }

    private inline fun dualPick(
        items: (SportsLiveZapSession) -> List<SportsLiveItem>,
        zapItems: (SportsLiveZapSession) -> List<SportsLiveItem>
    ): SportsLiveDualPick? {
        val session = panelSession.value ?: controller.session(contentId) ?: return null
        if (!session.tab.offersDual()) return null
        return SportsLiveDualPick(
            chosen = session.current,
            items = items(session),
            zapItems = zapItems(session),
            filter = session.filter,
            tab = session.tab,
            // ESPN finals past their grace are left out too (C3), as remembered across restarts.
            // The panel's Just ended games (M11) are left out as well.
            // live.29 #581: under the ESPN-first list only what the truth pass calls over ([SportsLiveTruthOver]).
            endedKeys = truthNow(System.currentTimeMillis())?.let { truth -> SportsLiveTruthOver.sourceKeys(items(session), truth) }
                ?: (repo.endedKeys.value + panelEndedKeys() +
                    SportsLiveEndedGames.shared.confirmedEndedSourceKeys(items(session), liveScores.scores.value, System.currentTimeMillis())),
            // The game playing keeps its working stream in dual screen, with no new lookup (#65).
            chosenStream = workingLinks.playing(session.current.streamKey),
            // The picker draws each game's logos and score chip as the panel row did (M11).
            rows = panel.value?.rows?.associateBy { it.item.streamKey }.orEmpty(),
            // Back from dual screen plays this game full screen again (M11).
            fromPlayer = true
        )
    }

    /**
     * Long-press on [item] in the live games panel: dual screen with the game playing on the left,
     * [item] on the right, over the panel's list. Null when the panel offers no dual screen, or when
     * [item] is the game playing, shares a source with it, or has ended.
     */
    fun dualSessionWith(item: SportsLiveItem): SportsLiveDualSession? =
        dualPick({ session -> panel.value?.items ?: session.items }, { session -> panel.value?.allItems ?: session.items })
            ?.pairWith(item)

    /**
     * A chip was picked in the live games panel (null is All): the rows are narrowed to it, and Up/Down
     * follow it for the rest of this playback (#68).
     */
    fun onPanelChip(chip: String?) {
        if (!_panelOpen.value || panelChip.value == chip) return
        panelChip.value = chip
        controller.pickChip(contentId, chip)
    }

    /**
     * [item] was picked in the live games panel: the panel closes and the player zaps to it. The game playing, or another
     * addon's copy of it (J5), only closes the panel while [streamHealthy]: the stream plays on, never started again.
     * A buffering, stalled or failed stream is started again (or the copy's link played) so OK recovers it (M1).
     */
    fun onPanelPick(item: SportsLiveItem, streamHealthy: Boolean = true) {
        val items = panel.value?.allItems.orEmpty()
        val playing = panel.value?.nowPlayingRow?.item
        closePanel()
        if (panelPickKeepsPlaying(item, playing, streamHealthy)) return
        controller.pick(contentId, item, items)
    }

    /**
     * ▲ Both on an alert or kickoff card for [item]: dual screen with the game playing on the left (its working link
     * and the sound, as "Watch both" in the panel) and [item] on the right, muted, over the panel's list ([item]
     * added when the list leaves it out). Null when dual screen cannot pair them (the same game, a shared source,
     * a game over, or no zap session).
     */
    fun bothFromAlert(item: SportsLiveItem): SportsLiveDualSession? {
        fun withItem(list: List<SportsLiveItem>) = if (list.any { it.streamKey == item.streamKey }) list else list + item
        return dualPick(
            { session -> withItem(lineup.value?.list?.all ?: session.items) },
            { session -> withItem(panel.value?.allItems ?: lineup.value?.list?.all ?: session.items) }
        )?.pairWith(item)
    }

    /**
     * OK on an alert card (or during its peek) for [item] (#136): the player zaps to it as a panel pick does,
     * over the panel's list (with [item] added when the list leaves it out). False with no zap session.
     */
    fun watchFromAlert(item: SportsLiveItem): Boolean {
        val session = controller.session(contentId) ?: return false
        val listed = panel.value?.allItems ?: lineup.value?.list?.all ?: session.items
        val items = if (listed.any { it.streamKey == item.streamKey }) listed else listed + item
        closePanel()
        return controller.pick(contentId, item, items)
    }

    /**
     * Hold OK on [item] in the live games panel (#140): **Watch both** first where dual screen pairs it with
     * the game playing, then Choose stream, Game stats (a strict ESPN match) and Follow for each side.
     */
    internal fun panelMenu(item: SportsLiveItem): SportsLivePanelMenu {
        val current = lineup.value
        val game = current?.let { strictGame(it, item) }
        val row = current?.rows?.firstOrNull { it.item.streamKey == item.streamKey }
        val followed = lineup.value?.list?.followed.orEmpty()
        // Follow only real teams (#134): the strict game's, else the team directory's; never a raw title's side.
        val targets = FollowTargets.of(item, game, homeFirst = game?.let { sportsLiveGameHomeFirst(item, it) } ?: false)
        val sides = targets.map { it.label to it.isFollowed(followed) }
        val entries = panelMenuEntries(
            watchBoth = dualSessionWith(item) != null,
            chooseStream = sportsLiveAutoPlayEligible(item),
            strictMatch = game != null,
            sides = sides.size
        )
        val postgame = row != null && panelRowOk(row, game) == PanelRowOk.BOX_SCORE
        val favorite = if (item.isChannel) item.streamKey in current?.favorites.orEmpty() else null
        return SportsLivePanelMenu(item, entries, sides, game, postgame, targets, favorite)
    }

    /**
     * Hold OK on a channel row → Add to / Remove from favorites (Channels phase 1, the in-player guide): [favorite] is
     * whether it is one now. The panel's order stays as it is while open; the ★ shows at once.
     */
    fun onPanelToggleFavorite(item: SportsLiveItem, favorite: Boolean) {
        viewModelScope.launch { updateChannelPicks { picks -> SportsLiveChannelFavorites.toggle(picks, item, favorite) } }
    }

    /**
     * OK on [item] in the panel (#140): a Just ended game with a strict ESPN match opens its box score (the Game
     * page's request is returned, the panel closed) where the player can open it ([canOpenGame]); any other row
     * zaps to its game as before ([onPanelPick]) and null is returned.
     */
    internal fun onPanelOk(item: SportsLiveItem, canOpenGame: Boolean, streamHealthy: Boolean = true): SportsLiveGameRequest? {
        val current = lineup.value
        val row = current?.rows?.firstOrNull { it.item.streamKey == item.streamKey }
        val game = current?.let { strictGame(it, item) }
        if (canOpenGame && row != null && panelRowOk(row, game) == PanelRowOk.BOX_SCORE) {
            // "Box score ›" (#145): the page opens on its Box Score tab.
            return panelGameRequest(SportsLivePanelMenu(item, emptyList(), emptyList(), game), GameSection.BOX_SCORE)
        }
        onPanelPick(item, streamHealthy)
        return null
    }

    /**
     * [item]'s strict ESPN match in [current] (a final's own event included), the one Game stats and the box
     * score open; null without one or under Scores Off.
     */
    private fun strictGame(current: PanelLineup, item: SportsLiveItem): ScoreSnapshot? {
        if (current.shownMode == ScoresMode.OFF) return null
        val snapshot = current.boardScores[item.streamKey] ?: liveScores.scores.value[item.streamKey]
        // A tennis match (#160) has a score but no Game page.
        return ScoreChips.matchedEvent(item, snapshot)?.takeIf { it.individual == null }
    }

    /**
     * Choose stream on [item] in the panel (#140): the panel closes. On the game playing it opens the player's own Sources
     * panel over the video (#818: Back closes it, the game plays on); on another game it opens that game's Stream screen.
     */
    fun onPanelChooseStream(item: SportsLiveItem, wasPlaying: Boolean = false) {
        val items = panel.value?.allItems.orEmpty()
        closePanel()
        val sources = openSources
        if (sources != null && item.streamKey == nowPlaying?.streamKey) {
            sources()
            return
        }
        val moved = controller.chooseStream(contentId, item, items) ?: return
        // 830 (owner (c)): the game playing stays (its extra sources too) under the picker; Back returns to it.
        onGameOpened(wasPlaying)
        SportsLiveExtraSources.register(item.id, item)
        _events.trySend(
            SportsLiveZapEvent.Navigate(
                SportsLiveZapTarget(
                    item, playback = null, returnToHomeOnBack = moved.returnToHomeOnBack, manualSelection = true, keepPlayer = true
                )
            )
        )
    }

    /** Game stats on [menu]'s game (#140): the panel closes; the Game page's request, null with no strict ESPN match. */
    internal fun panelGameRequest(menu: SportsLivePanelMenu, section: GameSection? = null): SportsLiveGameRequest? {
        val event = menu.game ?: return null
        val item = menu.item
        val current = lineup.value
        closePanel()
        // A replay's page is spoiler-free (#151): its result shows only on Reveal.
        val replay = item.kind == com.nuvio.tv.domain.model.SportsLiveKind.REPLAY
        return SportsLiveGameRequest(
            event,
            revealed = !replay && (current?.shownMode == ScoresMode.SHOW || item.streamKey in current?.revealed.orEmpty()),
            spoilerSafe = replay,
            homeFirst = sportsLiveGameHomeFirst(item, event),
            card = item,
            section = section
        )
    }

    // The Game page was opened over the game while it played (#145): coming back to the player resumes it.
    private var resumeOnReturn = false

    /** The Game page opens over the player; [wasPlaying]: the game was playing, so the return resumes it. */
    fun onGameOpened(wasPlaying: Boolean) {
        resumeOnReturn = wasPlaying
    }

    /** True once after [onGameOpened] over a playing game: the player should play again now. */
    fun consumeResumeOnReturn(): Boolean = resumeOnReturn.also { resumeOnReturn = false }

    /** The player is on screen again (Back from another game's picker, #830): the game playing gets its session back. */
    fun onPlayerShownAgain() = SportsLiveZapSessions.restoreFor(contentId)

    /** Follow (or unfollow) [target]'s team from the panel's Hold OK menu (#140, #134). */
    fun onPanelToggleFollow(target: FollowTarget) {
        viewModelScope.launch { repo.toggleFollowTarget(target) }
    }

    /**
     * Report a problem from the panel's Hold OK menu (TV QA: the onn remote has no Play/Pause or Info to hold): saved
     * as a held key saves it, with the "Report #N saved" toast (a video plays, so never the QR dialog).
     */
    fun onPanelReport() {
        report("Hold OK › More… › Report a problem (player)")
    }

    /** The player menu's Report a problem (#218): the snapshot Hold OK took is saved, with the "Report #N saved" toast. */
    fun onPlayerMenuReport() {
        _playerMenu.value = false
        (heldReport ?: captureReport(PLAYER_HOLD_TRIGGER)).invoke()
        heldReport = null
    }

    /** The player menu's Choose stream (#218): the game playing's streams. */
    fun onPlayerMenuChooseStream() {
        _playerMenu.value = false
        heldReport = null
        nowPlaying?.let(::onPanelChooseStream)
    }

    /** The player menu closed with nothing picked (or Scores ahead, which acts on its own): its snapshot is dropped. */
    fun dismissPlayerMenu() {
        _playerMenu.value = false
        heldReport = null
    }

    override fun onCleared() {
        // live.29 step 7b: the player is gone: the panel demands nothing from the truth hub any more.
        panelCleared = true
        panelSeam?.invoke(emptyList())
        SportsLiveHoldOk.playerClosed(this)
        scoreTracker.onStop()
        nowTracker.onStop()
        WatchingNow.shared.stop(watchOwner)
        // This player left: its stream no longer plays, so dual screen cannot take it over (#65).
        contentId?.let(workingLinks::stoppedPlaying)
        super.onCleared()
    }

    private suspend fun targetFor(item: SportsLiveItem, stream: Stream): SportsLiveZapTarget =
        sportsLiveZapTarget(
            item = item,
            stream = stream,
            profileId = profileId,
            returnToHomeOnBack = SportsLiveZapSessions.current()?.returnToHomeOnBack == true,
            directDebridResolver = directDebridResolver,
            autoPicked = item.alternates.isNotEmpty()
        )
}

private const val BANNER_MS = 3_000L

/**
 * The zap neighbours are looked up this long after the player started (B2): the live.19 TV start took 3.8 s from the
 * stream found to playing, so 5 s leaves the start its bandwidth and still has them ready long before a viewer
 * usually zaps on (tens of seconds).
 */
internal const val NEIGHBOUR_PREFETCH_DELAY_MS = 5_000L

/**
 * The game playing as the score tracker gets it (live.20): placed in its inferred league with its teams identified, as
 * the panel and My sports place it, so an untagged game still gets its score while the panel is closed. Same stream key.
 */
internal fun playerTrackedCard(item: SportsLiveItem, directory: TeamDirectory = TeamDirectory.shared): SportsLiveItem =
    SportsLiveTeamIdentity.identified(SportsLiveSportInference.infer(item, directory), directory = directory)

/** How long the end card stays over a stream still playing with no countdown (#60, #161); then the postgame plays on. */
internal const val FULL_TIME_TOAST_MS = 10_000L

/** An end card the overlay could not show this long (controls or the panel up) is dropped, unless nothing plays. */
internal const val FULL_TIME_PENDING_MS = 60_000L

/**
 * The panel's one ordered list (#142) and what its rows are drawn from: [list] (the games under the chip),
 * [rows] in the order shown and zapped, the Scores [mode], the [boardScores] and [ended] verdicts, the
 * [revealed] rows at [nowMs]; [logosLoaded] once the kept logo map is read (the panel waits for it).
 */
private data class PanelLineup(
    val list: PanelList,
    val rows: List<ZapPanelRow>,
    /** The real Scores setting: status logic only. */
    val mode: ScoresMode,
    /** What is drawn ([ScoreWatch.playerMode]): draw code only. */
    val shownMode: ScoresMode,
    val boardScores: Map<String, ScoreSnapshot>,
    val ended: Map<String, EndedGame>,
    val revealed: Set<String>,
    val nowMs: Long,
    val logosLoaded: Boolean,
    /** Finals and just ended games among every game listed (stream keys): not counted on the chips (#145). */
    val finished: Set<String> = emptySet(),
    /** The profile's favorite channels among the listed ones, by stream key (Channels phase 1). */
    val favorites: Set<String> = emptySet(),
    /** #375: games waiting for ESPN's first answer ([SportsLiveScoreWait]): their start, not LIVE. */
    val awaiting: Set<String> = emptySet(),
    /** live.29 step 7b: listed and zapped to but never counted live (ESPN-first list only: not in play by ESPN). */
    val uncounted: Set<String> = emptySet(),
    /** live.29 step 7b: each row's status from the truth pass (ESPN-first list); empty under the classic list. */
    val truth: Map<String, com.nuvio.tv.core.sportslive.GameStatus> = emptyMap()
) {
    /** Not counted on the chips: finished, waiting for ESPN, or not confirmed by it. */
    fun notCounted(key: String): Boolean = key in finished || key in awaiting || key in uncounted
}

/** The open panel's [state], built from [lineup] for [session]. */
private class ShownPanel(val lineup: PanelLineup, val state: SportsLiveZapPanelState, val session: SportsLiveZapSession)

/** The panel's games: [all] of them, and those [shown] under [chip]; [followed] stars their sides (#83). */
private data class PanelList(
    val all: List<SportsLiveItem>,
    val chip: String?,
    val shown: List<SportsLiveItem>,
    val followed: List<FollowedTeam> = emptyList(),
    /** [all] as My sports lists them (#146). */
    val scoped: List<SportsLiveItem> = all,
    /** More live's groups (user 2026-11-21): the live games My sports leaves out and the listings that are no game. */
    val moreLive: List<SportsLiveMoreLive.Group> = emptyList(),
    /** My sports is picked (not the default): the first chip reads "My sports" (TV report #14). */
    val mySportsPicked: Boolean = false,
    /** The profile's My sports: the shared order's league priority (live.25, [SportsLiveLineup]). */
    val mySports: MySports = MySports.DEFAULT,
    /** A Channels session's channels (audit G15, [channelGuideItems]), in CH±'s order: no shared order, no favorites lift. */
    val channels: Boolean = false
)

/**
 * OK on [item] in the panel or guide only closes it (J5) when [item] is the game [playing] (or another addon's copy of
 * it) and the stream is healthy: playing, not buffering, stalled or failed. Otherwise the pick restarts or switches (M1).
 */
/**
 * The stream playing is healthy for a panel pick of its own game (M1; review L1, live.24): playing, or paused by the
 * viewer (not buffering), with no error. Only a buffering, stalled or failed stream is started again; a pause is kept,
 * with its place.
 */
internal fun panelStreamHealthy(isBuffering: Boolean, hasError: Boolean): Boolean = !isBuffering && !hasError

internal fun panelPickKeepsPlaying(item: SportsLiveItem, playing: SportsLiveItem?, streamHealthy: Boolean): Boolean =
    streamHealthy && playing != null && SportsLivePlayingGame.isSameGame(item, playing)

/**
 * The chip the panel opens on (#68): the sport or My teams chip picked earlier in this playback, else All (My sports).
 * Never All sports (#216: it stayed on after one press, listing sports the user never picked), wherever it was picked.
 */
internal fun openingChip(session: SportsLiveZapSession): String? =
    session.panelChip?.filter?.takeUnless { it == SportsLiveUiState.ALL_SPORTS_FILTER }

/** The session walks All sports (picked in the panel, or the game started under it in the section): the panel resets it. */
private fun onAllSports(session: SportsLiveZapSession): Boolean {
    val chip = session.panelChip ?: return session.filter == SportsLiveUiState.ALL_SPORTS_FILTER && session.tab == SportsLiveTab.LIVE_NOW
    return chip.filter == SportsLiveUiState.ALL_SPORTS_FILTER
}

/** The report trigger of Hold OK in the player (#218). */
private const val PLAYER_HOLD_TRIGGER = "Hold OK in the player › Report a problem"

/** true = next game, false = previous game, null = not a zap key or a watch party is active. */
internal fun zapDirection(keyCode: Int, partyActive: Boolean): Boolean? = if (partyActive) null else when (keyCode) {
    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT -> true
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> false
    else -> null
}

/**
 * The player's zap key handler: returns true when a key (pressed with the controls hidden) zapped
 * to another Sports & Live game. Players without a session for their content get false for every key.
 */
@Composable
fun rememberSportsLiveZapKeyHandler(
    onZap: (SportsLiveZapTarget) -> Unit
): (keyCode: Int, partyActive: Boolean) -> Boolean {
    val viewModel: SportsLiveZapViewModel = hiltViewModel()
    val context = LocalContext.current
    val currentOnZap by rememberUpdatedState(onZap)
    // A source that answered with a rate-limit notice while zapping is announced once (C1).
    SportsLiveCooldownToasts()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SportsLiveZapEvent.Navigate -> currentOnZap(event.target)
                is SportsLiveZapEvent.NoStream -> SportsLiveToasts.show(
                    SportsLiveToastKind.PROBLEM,
                    context.getString(R.string.sports_live_zap_no_stream, event.name)
                )
                is SportsLiveZapEvent.Skipped -> SportsLiveToasts.show(
                    SportsLiveToastKind.PROBLEM,
                    context.getString(R.string.sports_live_zap_no_stream, event.name),
                    context.getString(R.string.sports_live_zap_skipped_line)
                )
                is SportsLiveZapEvent.NoWorkingStream -> SportsLiveToasts.show(
                    SportsLiveToastKind.INFO,
                    context.getString(R.string.sports_live_no_working_stream_yet, event.name)
                )
                is SportsLiveZapEvent.CannotCheck -> SportsLiveToasts.show(
                    SportsLiveToastKind.INFO,
                    context.getString(R.string.sports_live_cant_check, event.name),
                    context.getString(R.string.sports_live_cant_check_line)
                )
            }
        }
    }
    return remember(viewModel) { viewModel::onKey }
}

/** A tick every [PANEL_TICK_MS] while collected (the open live games panel). */
private fun panelTicks(): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(PANEL_TICK_MS)
    }
}

private const val PANEL_TICK_MS = 30_000L

/** How long the team directory must be still before the panel list is merged again (live.18). */
private const val REBUCKET_DEBOUNCE_MS = 2_000L

/** The panel lineup is computed again this long after an update threw (doubling, [retryAfterError]). */
private const val LINEUP_RETRY_MS = 1_000L
