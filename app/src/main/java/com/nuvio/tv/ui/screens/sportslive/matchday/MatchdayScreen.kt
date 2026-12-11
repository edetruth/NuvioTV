package com.nuvio.tv.ui.screens.sportslive.matchday

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayEntry
import com.nuvio.tv.ui.screens.sportslive.PublishSportsLiveBoardScores
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.spoilerStamp
import com.nuvio.tv.ui.screens.sportslive.SportsLiveEmptyKind
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayHost
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayState
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveScoresViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveRemindersViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveStateAction
import com.nuvio.tv.ui.screens.sportslive.sportsLiveReminderAction
import com.nuvio.tv.ui.screens.sportslive.SportsLiveStateCard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveCatchUpViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveResultsViewModel
import com.nuvio.tv.ui.screens.sportslive.rememberSportsLiveCatchUpToday
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapTarget
import com.nuvio.tv.ui.screens.sportslive.mayDrawUnder
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlacement
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.rememberGameStatusStrings
import com.nuvio.tv.ui.screens.sportslive.rememberSportsLiveScoreFeed
import com.nuvio.tv.ui.screens.sportslive.sectionTrackedCards
import com.nuvio.tv.ui.screens.sportslive.sportsLiveEmptyState
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButton
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButtonRole
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import com.nuvio.tv.ui.screens.sportslive.agendaTimeText

/**
 * The Matchday look of Live Now (M3, #262): a header, a poster stage for the top confirmed game and shelves of game cards, every
 * state ([MatchdayScreenState]), focus that returns to the card left for the player, and Full guide (today's screen). Built on
 * the shared view models, so it has the section's own engine ([SportsLiveMatchdayFace]'s contract items 1-9).
 *
 * Until the first key press every board lays out afresh (#986: a cold open with slow scores still gets its stage); from then
 * on the layout is held, so no card leaves a shelf under focus and a status changes in place. Focus is placed by
 * [matchdayFocusOf], never after a key press.
 */
@Composable
internal fun MatchdayScreen(
    onPlay: (SportsLiveItem, Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    onOpenAddons: () -> Unit,
    /** Opens today's screen; null draws no Full guide button. */
    onFullGuide: (() -> Unit)? = null,
    /** Back from the full guide: focus rests on its button. */
    startOnFullGuide: Boolean = false,
    viewModel: SportsLiveViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    scoresViewModel: SportsLiveScoresViewModel = hiltViewModel(),
    remindersViewModel: SportsLiveRemindersViewModel = hiltViewModel(),
    resultsViewModel: SportsLiveResultsViewModel = hiltViewModel(),
    catchUpViewModel: SportsLiveCatchUpViewModel = hiltViewModel()
) {
    val uiState by viewModel.screenState.collectAsStateWithLifecycle()
    val profileId by viewModel.activeProfileId.collectAsStateWithLifecycle(initialValue = null)
    val reminders by remindersViewModel.state.collectAsStateWithLifecycle()
    // #1292 r2: OK pressed (lookup, picker): the main card's preview stops behind it, hand-over or not.
    val playHostState by playViewModel.state.collectAsStateWithLifecycle()

    // Contract 1 and trap 7: no docking slot here, so the mini player takes the corner.
    val miniSection = remember { Any() }
    DisposableEffect(miniSection) {
        SportsLiveMiniPlacement.enterSection(miniSection)
        onDispose { SportsLiveMiniPlacement.leaveSection(miniSection) }
    }
    SideEffect { SportsLiveMiniPlacement.setAwaitingStage(false) }

    // Contract 6: the one score feed (and its board inputs); without them no game is ever confirmed live.
    val feed = rememberSportsLiveScoreFeed(scoresViewModel, uiState, sectionTrackedCards(uiState, emptyList()))
    PublishSportsLiveBoardScores(viewModel, feed)
    val keptBoard by viewModel.board.collectAsStateWithLifecycle()
    val board = keptBoard?.takeIf { it.spoilerStamp.mayDrawUnder(feed.spoilerStamp) }

    // #263 (MD1): the pane the header pills chose, kept across the player for its profile; Catch Up is local, never a tab.
    val paneState = rememberSaveable(saver = MatchdayPaneSaver) { MatchdayPaneState() }
    paneState.forProfile(profileId)
    val pane = paneState.shown()
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val catchUp = rememberSportsLiveCatchUpToday(
        active = matchdayCatchUpActive(pane, resumed),
        replays = uiState.tabs[SportsLiveTab.REPLAYS].orEmpty(),
        feed = feed,
        nowMs = uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        resultsViewModel = resultsViewModel,
        catchUpViewModel = catchUpViewModel
    )
    // The Catch Up card left for the player (focused again on the way back); a pill press starts the pane afresh.
    var catchUpKey by rememberSaveable { mutableStateOf<String?>(null) }
    val livePillRequester = remember { FocusRequester() }
    var focusLivePill by remember { mutableStateOf(0) }
    val selectPane: (MatchdayPane) -> Unit = { next ->
        if (next != pane) catchUpKey = null
        paneState.select(next)
    }
    BackHandler(enabled = pane == MatchdayPane.CATCH_UP) {
        if (paneState.back()) focusLivePill++
    }
    LaunchedEffect(focusLivePill) { if (focusLivePill > 0) focusWhenDrawn(livePillRequester) }

    // Set before the full guide opens on a tab: the guide's tab must not be taken back by the entry steps below.
    var leaving by remember { mutableStateOf(false) }

    // Contract 7: Live now's own board must build (only the steps that differ, so Back from the player changes nothing).
    LaunchedEffect(uiState.selectedTab, uiState.selectedFilter, uiState.moreLiveOpen, leaving) {
        if (leaving) return@LaunchedEffect
        matchdayEntrySteps(uiState.selectedTab, uiState.selectedFilter, uiState.moreLiveOpen).forEach { step ->
            when (step) {
                MatchdayEntryStep.SELECT_LIVE_NOW -> viewModel.selectTab(SportsLiveTab.LIVE_NOW)
                MatchdayEntryStep.CLEAR_FILTER -> viewModel.selectFilter(null)
                MatchdayEntryStep.CLOSE_MORE_LIVE -> viewModel.closeMoreLive()
            }
        }
    }

    // The same three timing hooks as Classic (#615 #628): open to a drawn list, and Back from the player.
    val enteredAt = remember { System.nanoTime() }
    val enteredBoard = remember { board }
    DisposableEffect(Unit) {
        viewModel.onScreenEntered(enteredAt)
        onDispose { }
    }
    val liveNowBoard = board?.takeIf { it.tab == SportsLiveTab.LIVE_NOW && it.rows != null }
    LaunchedEffect(liveNowBoard != null) {
        val drawn = liveNowBoard ?: return@LaunchedEffect
        withFrameNanos { }
        viewModel.onLiveNowDrawn(kept = drawn === enteredBoard, rows = drawn.rows?.size ?: 0)
    }
    val liveNowRows = liveNowBoard?.rows?.size ?: 0
    LaunchedEffect(liveNowRows > 0) {
        if (liveNowRows == 0) return@LaunchedEffect
        withFrameNanos { }
        viewModel.onLiveNowFullyDrawn(liveNowRows)
    }

    // Contract 2: visible only while resumed.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onScreenVisible(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.onScreenVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenVisible(false)
        }
    }

    // #998 F6: the screensaver or ambient mode over the section stops its refreshes, as in Classic (#71).
    val ambientController = LocalAmbientIdleController.current
    val ambientShowing by (ambientController?.isShowing ?: remember { MutableStateFlow(false) }).collectAsState()
    LaunchedEffect(ambientShowing) { viewModel.onAmbient(ambientShowing) }

    // #342: the games on screen in drawn order, read when the player opens (set below, once the layout is known).
    var zapLineup by remember { mutableStateOf<List<SportsLiveItem>?>(null) }

    // Contract 3: the play host, and the zap session before the player opens, so Back starts the mini player.
    SportsLivePlayHost(
        playViewModel = playViewModel,
        onOpenStreamScreen = { item, manual ->
            viewModel.startZapSession(item, zapLineup)
            onPlay(item, manual)
        },
        onPlayTarget = { target ->
            viewModel.startZapSession(target, zapLineup)
            onPlayTarget(target)
        }
    )

    val play: (SportsLiveItem) -> Unit = { item ->
        if (viewModel.allowMatchdayPlay(item)) {
            // J5: the mini player's game (or another addon's copy of it) goes back full screen, never a new stream.
            val mini = SportsLiveMiniPlayers.controller.state.value as? SportsLiveMiniState.Playing
            val backToGame = mini != null && SportsLivePlayingGame.isSameGame(item, mini.item) && SportsLiveMiniPlayers.controller.requestExpand()
            if (!backToGame) {
                viewModel.onChannelPlayed(item)
                // #714: the main card's preview on screen hands its stream over (no new lookup); any other card: null.
                playViewModel.playCard(item) { viewModel.takeOverPreview(item)?.stream }
            }
        }
    }

    // #263 #344: a Catch Up replay plays full screen through the masked replay path (no zap session, so no mini player and
    // the app-wide Hold OK sheet), behind the one play guard; its start is recorded first for resume.
    val playCatchUp: (CatchUpTodayEntry) -> Unit = { entry ->
        if (entry.replays.isNotEmpty() && viewModel.allowMatchdayPlay(entry.replays.first())) {
            catchUp.startReplay(entry)
            playViewModel.playReplay(entry.replays, entry.title)
        }
    }

    // #986: afresh until the first key press, then held. A viewer who presses nothing gets the same hold once the first games
    // have been on screen for MATCHDAY_COLD_OPEN_MS (#1002: rows must not reflow under someone just looking).
    var keyPressed by remember { mutableStateOf(false) }
    var coldOpenOver by remember { mutableStateOf(false) }
    val held = keyPressed || coldOpenOver
    LaunchedEffect(held) { viewModel.setBrowsing(held) }
    DisposableEffect(Unit) { onDispose { viewModel.setBrowsing(false) } }

    val nowMs = uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis()
    val hub = matchdayHubOf(uiState, board, feed.spoilerStamp, nowMs)
    val holder = remember { MatchdayLayoutHolder() }
    val epoch = board?.settleEpoch ?: 0
    // #990: another profile drops the held layout.
    // #1028: "N new" also lays out the games a held layout withheld ([applied] counts its presses).
    var applied by remember { mutableStateOf(0) }
    // #1292: a game's row is its league, the tag Classic draws (the game identity's).
    val sportWord = com.nuvio.tv.ui.screens.sportslive.rememberSportWord()
    val layout = remember(hub, epoch, feed.spoilerStamp, held, profileId, applied, sportWord) {
        holder.update(hub, epoch, feed.spoilerStamp, held, profileId, applied) { row ->
            com.nuvio.tv.ui.screens.sportslive.GameIdentities.of(row, sportWord, com.nuvio.tv.core.sportslive.SportsLiveSportKind.plainTagOf(row.item)).tag
        }
    }
    SideEffect { zapLineup = layout?.zapLineup() }
    val coldOpenArmed = matchdayColdOpenArmed(layout)
    LaunchedEffect(coldOpenArmed) {
        if (!coldOpenArmed || coldOpenOver) return@LaunchedEffect
        delay(MATCHDAY_COLD_OPEN_MS)
        coldOpenOver = true
    }

    var slowLoading by remember { mutableStateOf(false) }
    val loading = hub is MatchdayHub.Loading
    LaunchedEffect(loading) { matchdayWatchSlowLoading(loading) { slowLoading = it } }

    val empty = if (layout?.isEmpty == true) sportsLiveEmptyState(uiState, nowMs) else null
    val state = matchdayScreenStateOf(hub, layout, empty?.kind == SportsLiveEmptyKind.UNREACHABLE, slowLoading)

    // Focus: where it was left for the player (kept across the visit), else the first useful place, once.
    val memory = rememberSaveable(saver = MatchdayFocusMemorySaver) { MatchdayFocusMemory() }
    // #998 F7: another profile forgets the card left.
    memory.forProfile(profileId)
    var settled by remember { mutableStateOf(false) }
    // #998 F2: OK on "N new" or "Try again" removes the focused button; focus then goes to the stage, else the first card.
    // [refocusAt]: the reflow at the press (null: any), the redo ends once a card took focus after a later one; never for long.
    var refocus by remember { mutableStateOf(false) }
    var refocusAt by remember { mutableStateOf<MatchdayReflow?>(null) }
    val reflow = MatchdayReflow(epoch, applied)
    // [fromLoading]: nothing reflows after Try again there, the first card to draw ends the redo (#1012).
    val startRefocus: (Boolean) -> Unit = { fromLoading ->
        refocusAt = reflow.takeUnless { fromLoading }
        refocus = true
    }
    LaunchedEffect(refocus) {
        if (!refocus) return@LaunchedEffect
        delay(REFOCUS_WINDOW_MS)
        refocus = false
    }
    val target = matchdayFocusOf(state, layout, memory, keyPressed, settled, startOnFullGuide, refocus)
    val fullGuideRequester = remember { FocusRequester() }
    val stateRequester = remember { FocusRequester() }
    val cardRequesters = remember { HashMap<String, FocusRequester>() }
    // #1292 M4-B: a game only the grid draws is reached through its row's All N tile; one grid open at a time.
    val allTiles = remember { HashMap<MatchdayRowKey, FocusRequester>() }
    var gridRow by remember { mutableStateOf<MatchdayRowKey?>(null) }
    BackHandler(enabled = gridRow != null) { gridRow = null }
    val columnState = remember { LazyListState() }
    val rowStates = remember { HashMap<MatchdayRowKey, LazyListState>() }
    LaunchedEffect(target, epoch, applied, pane) {
        // #263: Live now's focus steps only while Live now is shown; Catch Up places its own.
        if (pane != MatchdayPane.LIVE_NOW) return@LaunchedEffect
        when (target) {
            MatchdayFocus.None -> Unit
            MatchdayFocus.FullGuide ->
                if (focusWhenDrawn(fullGuideRequester) && (startOnFullGuide || !loading)) settled = true
            MatchdayFocus.StateButton -> if (focusWhenDrawn(stateRequester)) {
                settled = true
                refocus = false
            }
            is MatchdayFocus.Card -> {
                layout?.let { revealCard(it, target.key, state == MatchdayScreenState.NOTHING_LIVE, columnState, rowStates) }
                if (focusWhenDrawn(layout?.requesterOf(target.key, cardRequesters, allTiles) ?: cardRequesters.getOrPut(target.key) { FocusRequester() })) {
                    settled = true
                    if (refocus && matchdayRefocusDone(refocusAt, reflow)) refocus = false
                }
            }
        }
    }
    // #998 F1: with no key pressed, focus follows its game when the layout moves it (a Probably live card ESPN confirms late
    // becomes the stage, and the card it left is disposed with focus on it).
    val lastFocusPlace = remember { arrayOfNulls<MatchdayPlace>(1) }
    val restKey = memory.key
    val restPlace = restKey?.let { layout?.placeOf(it) }
    LaunchedEffect(restPlace) {
        val now = layout ?: return@LaunchedEffect
        if (pane != MatchdayPane.LIVE_NOW || keyPressed || !settled || restKey == null || restPlace == null || restPlace == lastFocusPlace[0]) return@LaunchedEffect
        revealCard(now, restKey, state == MatchdayScreenState.NOTHING_LIVE, columnState, rowStates)
        focusWhenDrawn(now.requesterOf(restKey, cardRequesters, allTiles))
    }

    // The guide opens on a tab (Upcoming from the empty card) or on More live: set first, then leave.
    val openGuide: (SportsLiveTab?, Boolean) -> Unit = { tab, moreLive ->
        leaving = true
        if (moreLive) viewModel.openMoreLive() else tab?.let(viewModel::selectTab)
        onFullGuide?.invoke()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Colors.Background)
            .onPreviewKeyEvent { event ->
                if (!keyPressed && event.type == KeyEventType.KeyDown && matchdayCountsAsKeyPress(event.key)) keyPressed = true
                // #714: a key restarts the main card preview's idle stop (#71).
                if (event.type == KeyEventType.KeyDown) viewModel.onPreviewKey()
                // #1103: a held OK is one press; its repeats are eaten before they click a card.
                matchdayIsOkRepeat(event.key, event.type, event.nativeKeyEvent.repeatCount)
            }
            .padding(start = SportsLiveTokens.Size.SafeStart, end = SportsLiveTokens.Size.SafeEnd, top = SportsLiveTokens.Size.HeaderTop)
    ) {
        MatchdayHeader(
            liveCount = layout?.liveCount ?: 0,
            // "N new" is Live now's.
            newRows = if (pane == MatchdayPane.LIVE_NOW) uiState.newLiveRows + (layout?.pending ?: 0) else 0,
            onShowNew = {
                startRefocus(false)
                // #1058 F1: one reflow per press; the board's bump also lays out the games the held layout withheld.
                when (matchdayShowNewOf(uiState.newLiveRows, layout?.pending ?: 0)) {
                    MatchdayShowNew.BOARD_ROWS -> viewModel.showNewRows()
                    MatchdayShowNew.PENDING_ONLY -> applied++
                    MatchdayShowNew.NONE -> Unit
                }
            },
            onFullGuide = onFullGuide?.let { { openGuide(null, false) } },
            fullGuideModifier = Modifier.focusRequester(fullGuideRequester),
            pane = pane.takeIf { MATCHDAY_CATCH_UP_ON },
            onPane = selectPane,
            livePillModifier = Modifier.focusRequester(livePillRequester)
        )
        if (pane == MatchdayPane.CATCH_UP) {
            val today = catchUp.today
            when {
                today == null -> MatchdayLoading(slow = false, onRetry = {})
                today.entries.isEmpty() -> SportsLiveStateCard(
                    title = stringResource(R.string.sports_live_matchday_catch_up_empty),
                    line = stringResource(R.string.sports_live_matchday_catch_up_empty_line),
                    primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_upcoming), { openGuide(SportsLiveTab.UPCOMING, false) })
                )
                else -> MatchdayCatchUpShelves(
                    today = today,
                    resumeAt = catchUp.resumeAt,
                    onPlay = playCatchUp,
                    restoreKey = catchUpKey,
                    onRested = { catchUpKey = it }
                )
            }
            return@Column
        }
        val stateModifier = Modifier.focusRequester(stateRequester)
        when (state) {
            MatchdayScreenState.NO_ADDONS -> SportsLiveStateCard(
                title = stringResource(R.string.sports_live_no_addons_title),
                line = stringResource(R.string.sports_live_no_addons_subtitle),
                primary = SportsLiveStateAction(stringResource(R.string.sports_live_open_addons), onOpenAddons),
                primaryModifier = stateModifier
            )
            MatchdayScreenState.LOADING, MatchdayScreenState.LOADING_SLOW ->
                MatchdayLoading(slow = state == MatchdayScreenState.LOADING_SLOW, onRetry = {
                    startRefocus(true)
                    viewModel.refresh()
                })
            MatchdayScreenState.UNREACHABLE -> SportsLiveStateCard(
                title = stringResource(R.string.sports_live_state_unreachable),
                line = stringResource(R.string.sports_live_state_unreachable_line),
                primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_try_again), {
                    startRefocus(true)
                    viewModel.refresh()
                }),
                secondary = SportsLiveStateAction(stringResource(R.string.sports_live_state_sources), onOpenAddons),
                problem = true,
                primaryModifier = stateModifier
            )
            MatchdayScreenState.NOTHING_AT_ALL -> {
                // Classic's empty card; its next steps live in the full guide.
                val moreLive = empty?.moreLive.orEmpty().takeIf { it.isNotEmpty() }
                val next = empty?.next
                val seeUpcoming = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_upcoming), { openGuide(SportsLiveTab.UPCOMING, false) })
                SportsLiveStateCard(
                    title = stringResource(R.string.sports_live_state_nothing_live),
                    line = next?.let { stringResource(R.string.sports_live_state_next, it.displayName, agendaTimeText(it.startMs ?: nowMs)) }
                        ?: stringResource(R.string.sports_live_state_nothing_live_line),
                    primary = if (moreLive != null) {
                        val label = if (moreLive.singleOrNull()?.first == SportsLiveMoreLive.OTHER_STREAMS) R.string.sports_live_more_live_other_streams
                        else R.string.sports_live_more_live_title
                        SportsLiveStateAction(stringResource(label), { openGuide(null, true) })
                    } else {
                        seeUpcoming
                    },
                    // #995: as Classic's card, Remind me for the next game when there are no streams to offer first.
                    secondary = if (moreLive != null) seeUpcoming else sportsLiveReminderAction(next, nowMs, reminders, remindersViewModel::toggle),
                    primaryModifier = stateModifier
                )
            }
            MatchdayScreenState.NOTHING_LIVE, MatchdayScreenState.GAMES -> MatchdayBody(
                layout = layout!!,
                nothingLive = state == MatchdayScreenState.NOTHING_LIVE,
                nowMs = nowMs,
                play = play,
                memory = memory,
                lastFocusPlace = lastFocusPlace,
                cardRequesters = cardRequesters,
                allTiles = allTiles,
                gridRow = gridRow,
                onGrid = { gridRow = it },
                scoresOff = feed.spoilerStamp.scoresOff,
                columnState = columnState,
                rowStates = rowStates,
                onCardFocus = { row -> scoresViewModel.onCardFocus(row, SportsLiveTab.LIVE_NOW) },
                playHostIdle = playHostState == SportsLivePlayState.Idle,
                viewModel = viewModel
            )
        }
    }
}

/** How long a redo of focus (after "N new" or "Try again") may wait for the new layout. */
private const val REFOCUS_WINDOW_MS = 3_000L

/** Remembers [MatchdayFocusMemory] across the player (the saved state of the destination). */
private val MatchdayFocusMemorySaver = listSaver<MatchdayFocusMemory, String>(
    save = { memory -> listOf(memory.profile?.toString().orEmpty(), memory.key.orEmpty()) + memory.order },
    restore = { saved ->
        MatchdayFocusMemory().also { memory ->
            memory.profile = saved.getOrNull(0)?.toIntOrNull()
            memory.key = saved.getOrNull(1)?.takeIf { it.isNotEmpty() }
            memory.order = saved.drop(2)
        }
    }
)

/** Takes focus once [requester] is on screen (a lazy item needs a frame or two after it was scrolled to). */
internal suspend fun focusWhenDrawn(requester: FocusRequester): Boolean {
    repeat(4) {
        withFrameNanos { }
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) return true
    }
    return false
}

/** Scrolls the shelf and the card of [key] into view, so its item exists to take focus. */
private suspend fun revealCard(
    layout: MatchdayLayout,
    key: String,
    nothingLive: Boolean,
    columnState: LazyListState,
    rowStates: MutableMap<MatchdayRowKey, LazyListState>
) {
    when (val place = layout.placeOf(key)) {
        null -> Unit
        MatchdayPlace.Stage -> if (columnState.layoutInfo.visibleItemsInfo.none { it.index == 0 }) columnState.scrollToItem(0)
        is MatchdayPlace.InShelf -> {
            val item = layout.shelfItemIndex(place.shelf, nothingLive)
            if (columnState.layoutInfo.visibleItemsInfo.none { it.index == item }) {
                columnState.scrollToItem(item)
                withFrameNanos { }
            }
            val row = rowStates.getOrPut(layout.shelves[place.shelf].key) { LazyListState() }
            val at = place.index.coerceAtMost(MATCHDAY_ROW_CAP)
            if (row.layoutInfo.visibleItemsInfo.none { it.index == at }) row.scrollToItem(at)
        }
    }
}

@Composable
private fun MatchdayNote(text: String) {
    Text(
        text = text,
        style = SportsLiveTokens.style(SportsLiveTokens.Type.PanelTitle),
        color = Colors.TextSecondary,
        modifier = Modifier.padding(top = 24.dp)
    )
}

/** Loading: empty slots where the stage and the first shelf will be, so nothing moves when the games arrive. */
@Composable
private fun MatchdayLoading(slow: Boolean, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().height(MatchdayStageHeight).background(Colors.Surface, SportsLiveTokens.Radius.RowShape))
        Row(horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Matchday.CardGap)) {
            repeat(4) {
                Box(Modifier.width(MatchdayCardWidth).height(MatchdayCardHeight).background(Colors.Surface, SportsLiveTokens.Radius.RowShape))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.ButtonGap), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (slow) R.string.sports_live_matchday_still_loading else R.string.sports_live_matchday_loading),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                color = Colors.TextMuted
            )
            if (slow) {
                SportsLiveButton(onClick = onRetry) {
                    Text(stringResource(R.string.sports_live_state_try_again), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button))
                }
            }
        }
    }
}

@Composable
private fun MatchdayHeader(
    liveCount: Int,
    newRows: Int,
    onShowNew: () -> Unit,
    onFullGuide: (() -> Unit)?,
    fullGuideModifier: Modifier,
    /** #263: the pane shown, null draws Live now's title with no pills (Catch Up rolled back). */
    pane: MatchdayPane?,
    onPane: (MatchdayPane) -> Unit,
    livePillModifier: Modifier
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = SportsLiveTokens.Size.HeaderBottomGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.ButtonGap)
    ) {
        if (pane == null) {
            Text(
                text = stringResource(R.string.sports_live_tab_live_now),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle),
                color = Colors.TextPrimary,
                maxLines = 1
            )
        } else {
            // OK picks a pill (never focus alone, #328: a plain OK path); the chosen one is filled.
            MatchdayPanePill(R.string.sports_live_tab_live_now, pane == MatchdayPane.LIVE_NOW, livePillModifier) { onPane(MatchdayPane.LIVE_NOW) }
        }
        if (liveCount > 0) {
            Box(Modifier.background(Colors.LiveRed.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text(
                    text = stringResource(R.string.sports_live_matchday_live_count, liveCount),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Pill),
                    color = Colors.LiveText,
                    maxLines = 1
                )
            }
        }
        if (pane != null) {
            MatchdayPanePill(R.string.sports_live_matchday_catch_up, pane == MatchdayPane.CATCH_UP, Modifier) { onPane(MatchdayPane.CATCH_UP) }
        }
        Box(Modifier.weight(1f))
        if (newRows > 0) {
            SportsLiveButton(onClick = onShowNew, role = SportsLiveButtonRole.PRIMARY) {
                Text(stringResource(R.string.sports_live_matchday_new, newRows), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button))
            }
        }
        if (onFullGuide != null) {
            SportsLiveButton(onClick = onFullGuide, modifier = fullGuideModifier) {
                Text(stringResource(R.string.sports_live_matchday_full_guide), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button))
            }
        }
    }
}

@Composable
private fun MatchdayPanePill(label: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    SportsLiveButton(onClick = onClick, modifier = modifier, role = if (selected) SportsLiveButtonRole.PRIMARY else SportsLiveButtonRole.SECONDARY) {
        Text(stringResource(label), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button), maxLines = 1)
    }
}

/** Saves [MatchdayPaneState] across the player. */
private val MatchdayPaneSaver = listSaver<MatchdayPaneState, String>(
    save = { it.save() },
    restore = { MatchdayPaneState.restore(it) }
)

/** [game] is the one the mini player plays (or another addon's copy of it); [playing] is the mini player's game, null when it plays none. */
internal fun isWatching(game: MatchdayGame, playing: SportsLiveItem?): Boolean =
    playing != null && SportsLivePlayingGame.isSameGame(game.row.item, playing)

/** The stage and the shelves; every card has its own requester (by key) so focus can return to it. */
@Composable
private fun MatchdayBody(
    layout: MatchdayLayout,
    nothingLive: Boolean,
    nowMs: Long,
    play: (SportsLiveItem) -> Unit,
    memory: MatchdayFocusMemory,
    lastFocusPlace: Array<MatchdayPlace?>,
    cardRequesters: MutableMap<String, FocusRequester>,
    allTiles: MutableMap<MatchdayRowKey, FocusRequester>,
    gridRow: MatchdayRowKey?,
    onGrid: (MatchdayRowKey?) -> Unit,
    scoresOff: Boolean,
    columnState: LazyListState,
    rowStates: MutableMap<MatchdayRowKey, LazyListState>,
    onCardFocus: (ScoreboardRow?) -> Unit,
    playHostIdle: Boolean,
    viewModel: SportsLiveViewModel
) {
    // #714 M4-C, #1292 r2: the main card previews only while it has focus and nothing covers it (design 3.1, 3.2); the one
    // "stage obscured" signal also reads any Dialog window and the Hold OK sheet.
    var stageFocused by remember { mutableStateOf(false) }
    val stagePreview = rememberMatchdayStagePreview(viewModel, layout.stage?.row?.item, stageFocused, gridOpen = gridRow != null, playHostIdle = playHostIdle)
    val strings = rememberGameStatusStrings()
    val endedWord = stringResource(R.string.sports_live_matchday_ended)
    // #1027: the game our mini player plays has its score and clock withheld on purpose; its card says so (Classic's "Watching").
    val watchingWord = stringResource(R.string.sports_live_row_watching)
    val miniPlaying by SportsLiveMiniPlayers.controller.state.collectAsStateWithLifecycle()
    val statusOf: (MatchdayGame) -> MatchdayStatus = { game ->
        val row = game.row
        val kickoff = (row.art?.let { art -> art.startMs?.takeIf { art.hasTimeOfDay } } ?: row.item.startMs?.takeIf { row.item.startHasTimeOfDay })
            ?.let { agendaTimeText(it) }
        matchdayStatusOf(game, strings, endedWord, kickoff, nowMs, watchingWord.takeIf { isWatching(game, (miniPlaying as? SportsLiveMiniState.Playing)?.item) })
    }
    // #1002 (#998 F5, #1057 F3 F4): OK on a game that ended or was called off says its word (the app's toast), it does not try to
    // play; the game our mini player plays goes back full screen first, whatever its card reads.
    val openGame: (MatchdayGame) -> Unit = { game ->
        val playingNow = isWatching(game, (miniPlaying as? SportsLiveMiniState.Playing)?.item)
        if (matchdayOkOf(game, playingNow) == MatchdayOk.PLAY) play(game.row.item) else SportsLiveToasts.show(SportsLiveToastKind.INFO, statusOf(game).word)
    }
    // #1292 M4-B: where focus is, for "n of N" (derived on read from the key, never stored per row).
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val focusOf: (MatchdayGame, Boolean) -> Unit = { game, focused ->
        focusedKey = game.row.item.streamKey.takeIf { focused } ?: focusedKey.takeIf { it != game.row.item.streamKey }
        if (focused) {
            memory.restedOn(game.row.item.streamKey, layout)
            lastFocusPlace[0] = layout.placeOf(game.row.item.streamKey)
        }
        onCardFocus(game.row.takeIf { focused })
    }
    val rowName: @Composable (MatchdayRowKey) -> String = { key ->
        when (key) {
            MatchdayRowKey.YourTeams -> stringResource(R.string.sports_live_your_teams_title)
            is MatchdayRowKey.League -> key.tag
            MatchdayRowKey.MoreLive -> stringResource(R.string.sports_live_more_live_title)
            MatchdayRowKey.Soon -> stringResource(R.string.sports_live_matchday_shelf_soon)
        }
    }
    val cardOf: @Composable (MatchdayGame, String) -> Unit = { game, name ->
        MatchdayCard(
            game = game,
            status = statusOf(game),
            onClick = { openGame(game) },
            onFocus = { focused -> focusOf(game, focused) },
            modifier = Modifier.focusRequester(cardRequesters.getOrPut(game.row.item.streamKey) { FocusRequester() }),
            shelfName = name
        )
    }
    // #1292 M4-B: the grid replaces the column while open; Back closes it with focus on the row's All N tile.
    var gridWas by remember { mutableStateOf<MatchdayRowKey?>(null) }
    LaunchedEffect(gridRow) {
        val open = gridRow
        if (open != null) {
            gridWas = open
            layout.shelves.firstOrNull { it.key == open }?.games?.firstOrNull()?.let { focusWhenDrawn(cardRequesters.getOrPut(it.row.item.streamKey) { FocusRequester() }) }
        } else gridWas?.let { was ->
            gridWas = null
            rowStates.getOrPut(was) { LazyListState() }.scrollToItem(MATCHDAY_ROW_CAP)
            focusWhenDrawn(allTiles.getOrPut(was) { FocusRequester() })
        }
    }
    val gridShelf = gridRow?.let { open -> layout.shelves.firstOrNull { it.key == open } }
    if (gridShelf != null) {
        val name = rowName(gridShelf.key)
        MatchdayGrid(name = stringResource(R.string.sports_live_matchday_row_title, stringResource(R.string.sports_live_matchday_all_tile, gridShelf.games.size), name), shelf = gridShelf) { game -> cardOf(game, name) }
        return
    }
    LazyColumn(
        state = columnState,
        modifier = Modifier.matchdayFocusRoom(),
        contentPadding = PaddingValues(
            start = SportsLiveTokens.Focus.MatchdayRoom,
            top = SportsLiveTokens.Focus.MatchdayRoom,
            end = SportsLiveTokens.Focus.MatchdayRoom,
            bottom = SportsLiveTokens.Size.SafeBottom + SportsLiveTokens.Focus.MatchdayRoom
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        layout.stage?.let { stage ->
            item(key = "stage", contentType = com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType.CARD) {
                // The stage scrolled out and disposed takes its focus with it: the preview stops.
                DisposableEffect(Unit) { onDispose { stageFocused = false } }
                Box {
                    MatchdayStage(
                        game = stage,
                        status = statusOf(stage),
                        onClick = { openGame(stage) },
                        onFocus = { focused ->
                            stageFocused = focused
                            focusOf(stage, focused)
                        },
                        modifier = Modifier.focusRequester(cardRequesters.getOrPut(stage.row.item.streamKey) { FocusRequester() })
                    )
                    // The stage's own size: the video's 16:9 comes from its height, so the card never grows (#1292 r2).
                    Box(Modifier.matchParentSize()) { MatchdayStageVideo(stagePreview, stage.row.item, Modifier.align(Alignment.CenterEnd)) }
                }
            }
        }
        if (nothingLive) item(key = "nothing-live", contentType = com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType.NOTE) { MatchdayNote(stringResource(R.string.sports_live_matchday_nothing_live)) }
        layout.shelves.forEach { shelf ->
            item(key = "shelf:${shelf.key}", contentType = com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType.ROW) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val name = rowName(shelf.key)
                    // #1292 M4-B: subtitle and "n of N" read the row's full list; at most ten cards are drawn, then All N.
                    val at = focusedKey?.let { key -> shelf.games.indexOfFirst { it.row.item.streamKey == key }.takeIf { it >= 0 } }
                    MatchdayRowHeader(name, matchdayRowSubtitleOf(shelf.games, scoresOff), at?.let { matchdayPositionOf(shelf.games.size, it) })
                    val drawn = matchdayDrawnOf(shelf.games.distinctBy { it.row.item.streamKey })
                    LazyRow(
                        state = rowStates.getOrPut(shelf.key) { LazyListState() },
                        modifier = Modifier.matchdayFocusRoom(endRoom = 0.dp),
                        contentPadding = PaddingValues(SportsLiveTokens.Focus.MatchdayRoom),
                        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Matchday.CardGap)
                    ) {
                        items(drawn.cards, key = { it.row.item.streamKey }, contentType = { com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType.CARD }) { game -> cardOf(game, name) }
                        drawn.allCount?.let { all ->
                            item(key = "all", contentType = com.nuvio.tv.ui.screens.sportslive.SportsLiveLazyType.CARD) {
                                MatchdayAllTile(all, name, { onGrid(shelf.key) }, Modifier.focusRequester(allTiles.getOrPut(shelf.key) { FocusRequester() }))
                            }
                        }
                    }
                }
            }
        }
    }
}
