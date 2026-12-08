package com.nuvio.tv.ui.screens.sportslive

import android.os.SystemClock
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowse
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowseKind
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.scores.FollowTarget
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusText
import androidx.compose.foundation.background
import com.nuvio.tv.core.sportslive.displayName
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.scores.GameSituations
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.TeamLogoBook
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ResultRow
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreDetails
import com.nuvio.tv.core.sportslive.scores.ScoreDetailsBuilder
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.CatchUpItem
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.model.Stream
import java.time.LocalDate
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSession
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSessions
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveSavedForLater
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniGeometry
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlacement
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniSpot
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualPick
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualPickerDialog
import com.nuvio.tv.ui.screens.sportslive.dual.rememberDualPickerBoards
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.previewKey
import kotlinx.coroutines.delay

@Composable
fun SportsLiveScreen(
    viewModel: SportsLiveViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    resultsViewModel: SportsLiveResultsViewModel = hiltViewModel(),
    scoresViewModel: SportsLiveScoresViewModel = hiltViewModel(),
    remindersViewModel: SportsLiveRemindersViewModel = hiltViewModel(),
    catchUpViewModel: SportsLiveCatchUpViewModel = hiltViewModel(),
    /** Opens the item's Stream screen; the Boolean: the user picks there (no autoplay). */
    onPlay: (SportsLiveItem, Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    onOpenDetail: (SportsLiveItem) -> Unit,
    onOpenAddons: () -> Unit,
    /** Opens Settings → Sports & Live → My sports (Results' "Edit my sports"). */
    onOpenMySports: () -> Unit = {},
    /** Opens dual screen on the session just put in [SportsLiveDualSessions]. */
    onOpenDual: () -> Unit,
    /** Opens the Game page on the request just put in [SportsLiveGameRequests]. */
    onOpenGame: () -> Unit = {},
    /** Opens the Team page (#62) on the request just put in [SportsLiveTeamRequests]. */
    onOpenTeam: () -> Unit = {}
) {
    // #143: the state as drawn; a focus move alone (the selected id) does not recompose the section again.
    val uiState by viewModel.screenState.collectAsStateWithLifecycle()
    // #551: the tab chosen, ahead of the state built for it.
    val chosenTab by viewModel.chosenTab.collectAsStateWithLifecycle()
    val channelBrowse by viewModel.channelBrowse.collectAsStateWithLifecycle()
    // While Sports Live shows, the mini player stays docked in its stage on every tab (#157).
    val miniSection = remember { Any() }
    DisposableEffect(miniSection) {
        SportsLiveMiniPlacement.enterSection(miniSection)
        onDispose { SportsLiveMiniPlacement.leaveSection(miniSection) }
    }
    val followedTeams by viewModel.followedTeams.collectAsStateWithLifecycle()
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val playState by playViewModel.state.collectAsStateWithLifecycle()
    val resultsState by resultsViewModel.uiState.collectAsStateWithLifecycle()
    val reminders by remindersViewModel.state.collectAsStateWithLifecycle()
    // The Catch up strip (#58) at the top of Live Now: worked out when the screen resumes, never on a timer.
    val catchUpItems by catchUpViewModel.items.collectAsStateWithLifecycle()
    val keptReplays by catchUpViewModel.kept.collectAsStateWithLifecycle()
    val replayResume by catchUpViewModel.resume.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Live scores for the Live now and Upcoming cards on screen, polled only while the screen is
    // started and Scores is not Off. Followed teams' games come first in these lists.
    val allScores by scoresViewModel.scores.collectAsStateWithLifecycle()
    // live.29 step 6 (#528): under the ESPN-first list a Live now row the truth pass does not confirm shows no score of a
    // stale snapshot anywhere (row, stage, chips): no score without a feed's answer.
    // Spoiler protection (#151): the scores come stamped with it; a kept Just ended final is stamped here.
    val protection by scoresViewModel.protection.collectAsStateWithLifecycle()
    // #562: the state build's own scores (statuses and scores from one answer), so the stage matches its row; protected
    // by the protection now (review M1).
    val scores = remember(allScores, uiState.truthScores, uiState.truthStatuses, protection) {
        sportsLiveTruthScores(uiState.truthScores?.let { sportsLiveProtectedNow(it, protection) } ?: allScores, uiState.truthStatuses)
    }
    val scoresMode by scoresViewModel.mode.collectAsStateWithLifecycle()
    val revealed by scoresViewModel.revealed.collectAsStateWithLifecycle()
    val scoredTab = uiState.selectedTab == SportsLiveTab.LIVE_NOW || uiState.selectedTab == SportsLiveTab.UPCOMING
    // Your teams (#155): followed teams' games on Upcoming, for the strip's "later today" (a few rows at most).
    val upcomingFollowed = remember(uiState.tabs) { uiState.tabs[SportsLiveTab.UPCOMING].orEmpty().filter { it.followed } }
    // Only those the strip may list later today are tracked (live.23 RC): a week of them took every live game's feed.
    val laterTodayTracked = remember(upcomingFollowed, uiState.nowMs) {
        YourTeams.laterTodayTracked(upcomingFollowed, uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis())
    }
    TrackLiveScores(
        screenId = LiveScoresRepository.SCREEN_SECTION,
        // Live now tracks the whole tab (every filter), so each game's feed answers before it may be
        // estimated as ended (#60) and the tab count does not change with the filter. J4: and the strip's later-today
        // games, so their cards get ESPN's logos and names (Mavericks vs Clippers drew "Da… Lo…" untracked).
        cards = sectionTrackedCards(uiState, laterTodayTracked),
        // Under Off too: only the start of games listed live is read then, never a score (live.20, a wrong LIVE).
        enabled = scoresMode != null,
        tracking = scoresViewModel.tracking
    )
    // Worked out once per card for each scores update (or setting / reveal change), not per recomposition.
    val chipOf: (SportsLiveItem) -> ScoreChip? = remember(scores, scoresMode, revealed, scoredTab, uiState.justEnded, protection) {
        val cache = HashMap<SportsLiveItem, ScoreChip?>()
        val chip: (SportsLiveItem) -> ScoreChip? = { item ->
            if (!scoredTab) {
                null
            } else {
                cache.getOrPut(item) {
                    // A Just ended card keeps the final it was moved on, whatever is tracked now.
                    val snapshot = scores[item.streamKey] ?: uiState.endedOf(item)?.event?.let(protection::stamp)
                    ScoreChips.of(item, snapshot, scoresMode, item.streamKey in revealed)
                }
            }
        }
        chip
    }
    // The pane's score block: the same match, side order and spoiler rule as the chip.
    val detailsOf: (SportsLiveItem) -> ScoreDetails? = remember(scores, scoresMode, revealed, scoredTab) {
        { item ->
            if (scoredTab) ScoreDetailsBuilder.of(item, scores[item.streamKey], scoresMode, item.streamKey in revealed) else null
        }
    }
    // #621 F2/F3: Q18 withheld this row's score (its game is being watched): the stage and More… say "Score on the video".
    val scoreWithheldOf: (ScoreboardRow) -> Boolean = remember(scores, scoresMode, revealed, scoredTab) {
        { row -> scoredTab && watchedScoreHidden(row, scores[row.item.streamKey], scoresMode, row.item.streamKey in revealed) }
    }
    // The ESPN game behind a card, only for a strict match (as the chip needs): "Game stats" opens it.
    val gameOf: (SportsLiveItem) -> ScoreSnapshot? = remember(scores, scoredTab) {
        // An individual sport's match (a tennis score, #160) has no Game page.
        { item -> if (scoredTab) ScoreChips.matchedEvent(item, scores[item.streamKey])?.takeIf { it.individual == null } else null }
    }
    // The list's model (#71): the Scoreboard's rows and the drawn cards, built by the view model off the main thread
    // from the scores shown here; the list draws the board once it is ready.
    val board by viewModel.board.collectAsStateWithLifecycle()
    // #615 (debug timing): Back to Live now as the user sees it, from this screen's composition to the first frame drawn
    // with Live now's board (often the one kept from before the player; `sportsBack stage=drawn`).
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
    // #628 (debug timing): the first frame drawn with Live now's rows this view model (`sportsOpen stage=fullyDrawn`).
    val liveNowRows = liveNowBoard?.rows?.size ?: 0
    LaunchedEffect(liveNowRows > 0) {
        if (liveNowRows == 0) return@LaunchedEffect
        withFrameNanos { }
        viewModel.onLiveNowFullyDrawn(liveNowRows)
    }
    // The situation line follows the score: only while the card would show its live score.
    val situationStrings = rememberGameSituationStrings()
    val situationOf: (SportsLiveItem) -> String = remember(scores, scoresMode, revealed, scoredTab, situationStrings) {
        { item ->
            val event = scores[item.streamKey]
            val situation = if (scoredTab) GameSituations.of(item, event, scoresMode, item.streamKey in revealed) else null
            if (situation != null && event != null) GameSituations.situationLine(situation, event, situationStrings) else ""
        }
    }
    // The drawn cards come with the board (#71); a card it does not hold yet is drawn as before.
    val logoRevision by TeamLogoBook.shared.revision.collectAsState()
    val boardArts = board?.arts
    val artOf: (SportsLiveItem) -> GameArt? = remember(scores, logoRevision, boardArts) {
        val cache = HashMap<SportsLiveItem, GameArt?>()
        val art: (SportsLiveItem) -> GameArt? = { item ->
            if (boardArts != null && item.streamKey in boardArts) boardArts[item.streamKey]
            else cache.getOrPut(item) { GameArt.of(item, scores[item.streamKey]) }
        }
        art
    }

    // Ambient mode or the screensaver over the section (#71): no hover preview and no catalog refresh under it.
    val ambientController = LocalAmbientIdleController.current
    val ambientShowing by (ambientController?.isShowing ?: remember { MutableStateFlow(false) }).collectAsState()
    LaunchedEffect(ambientShowing) { viewModel.onAmbient(ambientShowing) }

    // Results loads only while its tab is selected and the screen is started (Today refreshes then, never
    // behind the player, the Game page or in the background); Scores Off hides the tab (and requests nothing).
    val screenLifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val screenStarted = screenLifecycle.isAtLeast(Lifecycle.State.STARTED)
    // #551: from the moment Results is chosen, so its day loads while the section's state is still being built.
    LaunchedEffect(chosenTab, screenStarted) {
        resultsViewModel.setActive(chosenTab == SportsLiveTab.RESULTS && screenStarted)
    }
    // #551 (review F3): keyed on the chosen tab, so a choice of the hidden tab is redirected at once, not after its build.
    LaunchedEffect(resultsState.mode, chosenTab) {
        if (resultsState.modeKnown && resultsState.mode == ScoresMode.OFF && chosenTab == SportsLiveTab.RESULTS) {
            viewModel.selectTab(SportsLiveTab.LIVE_NOW)
        }
    }
    // Replays are what a result opens.
    LaunchedEffect(uiState.tabs) {
        resultsViewModel.setReplays(uiState.tabs[SportsLiveTab.REPLAYS].orEmpty())
    }
    // Replays' strict ESPN games (P4): Game stats and the Team pages in More…, never a score.
    LaunchedEffect(uiState.selectedTab, screenStarted) {
        resultsViewModel.setReplaysActive(uiState.selectedTab == SportsLiveTab.REPLAYS && screenStarted)
    }
    val replayMatches by resultsViewModel.replayMatches.collectAsStateWithLifecycle()
    val upcomingFollowedRows = remember(upcomingFollowed, scores, scoresMode, revealed, uiState.nowMs) {
        if (upcomingFollowed.isEmpty()) emptyList() else scoreboardRows(upcomingFollowed, SportsLiveTab.UPCOMING, scores, scoresMode, revealed, uiState.nowMs)
    }
    // The board's inputs from here (#71), with the Replays of games saved for later (#151) listed first.
    val replaysTabItems = uiState.tabs[SportsLiveTab.REPLAYS].orEmpty()
    LaunchedEffect(scores, scoresMode, revealed, protection, replayMatches, replaysTabItems) {
        val saved = sportsLiveSavedReplayKeys(replaysTabItems, replayMatches, protection)
        viewModel.setBoardScores(SportsLiveBoardScores(scores, scoresMode, revealed, protection, saved, replayMatches))
    }
    // A replay whose result is hidden for the user lists and plays its links with the score masked (#223), as its Results
    // row hides it (#241: the same rule, Results' reveals by ESPN event id): the Scores setting, Reveal and the game's
    // protection (saved for later, my teams).
    val hidesReplayLinks: (SportsLiveItem) -> Boolean = { item ->
        sportsLiveHidesReplayLinks(
            item = item,
            replay = item.kind == SportsLiveKind.REPLAY || uiState.selectedTab == SportsLiveTab.REPLAYS,
            mode = scoresMode,
            match = replayMatches[item.streamKey],
            protection = protection
        )
    }
    // ... and opens its Stream screen and player as Watch replay does: under ESPN's matchup (as Results names it), with
    // no addon title or artwork; with its result shown, the addon's own header.
    val cardToPlay: (SportsLiveItem, Boolean) -> SportsLiveItem = { item, hidden ->
        sportsLiveCardToPlay(item, hidden) {
            replayMatches[item.streamKey]?.let { context.getString(R.string.sports_live_results_menu_title, it.away.catchUpName, it.home.catchUpName) }
                ?: singleLineTitle(item)
        }
    }
    // #686: the gate's answers change on its own clock (a replay learned, a rule read, the app back in front): the
    // section's replay decisions read it, so they are taken again on each change.
    val gateChanges by SportsLiveReplayGate.changes.collectAsStateWithLifecycle()
    // #686: an open stream list whose replay became hidden meanwhile is masked in place (never raw link names on screen).
    LaunchedEffect(playState, scoresMode, protection, replayMatches, gateChanges) {
        val shown = playState as? SportsLivePlayState.Picking ?: return@LaunchedEffect
        sportsLiveRemaskedPick(shown, hidesReplayLinks) { cardToPlay(it, true) }?.let { playViewModel.remask(shown, it) }
    }

    // The hover preview's one player: it plays while the preview does, and is freed the moment the
    // screen pauses or leaves, or OK hands its stream to the full player.
    val previewPlayer = remember {
        SportsLivePreviewPlayer(context, viewModel::onPreviewFirstFrame, viewModel::onPreviewError)
    }
    // #686 stage B, the way back on the Replays tab: Reveal result, resume and Start over (keyed as Catch up keys a
    // matched game, else by the replay's own hashed key).
    val replayTitle: (SportsLiveItem) -> String = { item ->
        replayMatches[item.streamKey]?.let { context.getString(R.string.sports_live_results_menu_title, it.away.catchUpName, it.home.catchUpName) }
            ?: singleLineTitle(item)
    }
    val replayWayBack = SportsLiveReplayWayBack(
        mode = scoresMode,
        hidden = hidesReplayLinks,
        resumeAt = { item -> sportsLiveReplayPlace(listOf(item) + item.alternates, replayMatches[item.streamKey], replayResume).resumeAt },
        // The process's "opened hidden" marks yield to the ended entry this writes (SportsLiveExtraSources.isSpoilerSafe).
        onReveal = { item -> scoresViewModel.revealReplay(item, replayMatches[item.streamKey]) },
        onStartOver = { item ->
            val replays = listOf(item) + item.alternates
            catchUpViewModel.startReplay(replays, replayMatches[item.streamKey], startOver = true)
            previewPlayer.release()
            playViewModel.playReplay(replays, replayTitle(item))
        }
    )
    val playing = preview as? SportsLivePreviewState.Playing
    LaunchedEffect(playing?.item?.previewKey, playing?.stream) {
        // #143, as the panel (#167): a focus move only stops the preview, keeping the player; releasing and building
        // one per move held the main thread. It is released when the screen pauses or leaves, or hands its stream over,
        // and at once when the mini player took over (it wants the decoder now).
        when {
            playing != null -> previewPlayer.play(playing.item, playing.stream)
            SportsLiveMiniPlayers.controller.isActive -> previewPlayer.release()
            else -> previewPlayer.stop()
        }
    }

    // A live game or channel plays its best stream (#56); other cards keep their behaviour.
    SportsLivePlayHost(
        playViewModel = playViewModel,
        onOpenStreamScreen = { item, manual ->
            viewModel.startZapSession(item)
            onPlay(item, manual)
        },
        onPlayTarget = { target ->
            previewPlayer.release()
            viewModel.startZapSession(target)
            onPlayTarget(target)
        }
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    catchUpViewModel.onOpened()
                    previewPlayer.suspended = false
                    viewModel.onScreenVisible(true)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    previewPlayer.suspended = true
                    viewModel.onScreenVisible(false)
                    previewPlayer.release()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenVisible(false)
            previewPlayer.release()
        }
    }

    // "Watch with another game" (#57): the picker ([dualPick]) for a game or a channel (F13); the pick starts
    // dual screen with the card in slot 1, with no lookup until the panes start.
    // live.26 (#222): offered only while another live game can go beside it (never an empty picker).
    val canWatchWith: (SportsLiveItem) -> Boolean = { item -> uiState.offersWatchWith(item, scores[item.streamKey]) && uiState.watchWithFor(item, scores) != null }
    val channelPicks by viewModel.channelPicksNow.collectAsStateWithLifecycle()
    var dualPick by remember { mutableStateOf<SportsLiveDualPick?>(null) }
    fun startDual(session: SportsLiveDualSession) {
        // Slot 1 keeps the stream its preview plays, with no lookup (#65); freed before dual starts.
        val handOff = viewModel.takeOverPreview(session.left)?.stream
        previewPlayer.release()
        SportsLiveDualSessions.start(if (handOff != null) session.copy(leftStream = handOff) else session)
        onOpenDual()
    }
    dualPick?.let { pick ->
        SportsLiveDualPickerDialog(
            candidates = pick.candidates,
            // Each row as Live Now draws it, under the one spoiler gate (live.26, #222).
            boards = rememberDualPickerBoards(pick.candidates, scores, scoresMode, revealed, uiState.nowMs, channelPicks),
            onFocus = { row -> scoresViewModel.onCardFocus(row, SportsLiveTab.LIVE_NOW) },
            anchor = pick.chosen,
            scores = scores,
            channelPicks = channelPicks,
            onPick = { second ->
                dualPick = null
                startDual(pick.session(second))
            },
            onDismiss = { dualPick = null }
        )
    }

    fun gameRequestFor(item: SportsLiveItem, event: ScoreSnapshot): SportsLiveGameRequest {
        // A finished game carries its strict replay match (Watch replay), as from Results.
        val replay = event.takeIf(SportsLiveEndedGames::isFinalWithScore)?.let {
            SportsLiveEndedGames.replayFor(it, uiState.tabs[SportsLiveTab.REPLAYS].orEmpty(), System.currentTimeMillis())
        }
        return SportsLiveGameRequest(
            event,
            replay = replay,
            revealed = scoresMode == ScoresMode.SHOW || item.streamKey in revealed,
            // The page names the teams in the card's order (N10).
            homeFirst = sportsLiveGameHomeFirst(item, event),
            card = item,
            // A live game's page offers "Watch with another game" (#57), paired when pressed.
            watchWith = if (event.state == ScoreState.IN && !item.isChannel && canWatchWith(item)) {
                {
                    val scoresNow = scoresViewModel.scores.value
                    viewModel.uiState.value.watchWithSession(
                        item, scoresNow, sportsLiveSavedForLater(scoresViewModel.protection.value, scoresNow), scoresMode
                    )
                }
            } else {
                null
            }
        )
    }

    // #846: a card with no ESPN game yet ([event] null) opens the page loading; it says No preview only once ESPN answered.
    fun openGamePage(item: SportsLiveItem, event: ScoreSnapshot?) {
        if (event != null) SportsLiveGameRequests.open(gameRequestFor(item, event))
        else SportsLiveGameRequests.openPending(SportsLivePendingPreview(item) { matched -> gameRequestFor(item, matched) })
    }

    val showNoAddons = !uiState.hasClaimedCatalogs && !uiState.isLoading && uiState.lastRefreshedMs != null
    when {
        showNoAddons -> {
            // Review F4: no stage will come, so the mini player takes the corner after the usual hold.
            SideEffect { SportsLiveMiniPlacement.setAwaitingStage(false) }
            NoAddonsState(onOpenAddons)
        }
        // Until the first refresh completes, "no claimed catalogs" may only mean addons are still resolving.
        // Skeleton rows where the list and the stage will be (#134), never a lone spinner.
        uiState.isLoading || !uiState.hasClaimedCatalogs -> {
            // Review F4: the stage is coming, so the mini player keeps its slot (or waits hidden) meanwhile.
            SideEffect { SportsLiveMiniPlacement.setAwaitingStage(true) }
            SportsLiveLoadingSkeleton()
        }
        else -> SportsLiveContent(
            uiState = uiState,
            chosenTab = chosenTab,
            followedTeams = followedTeams,
            board = board,
            situationOf = situationOf,
            chipOf = chipOf,
            artOf = artOf,
            detailsOf = detailsOf,
            scoreWithheldOf = scoreWithheldOf,
            gameOf = gameOf,
            onOpenGame = { item, event ->
                openGamePage(item, event)
                onOpenGame()
            },
            onRejoin = { item, stream ->
                // Freed before the full player starts, so the two never hold decoders together.
                previewPlayer.release()
                playViewModel.rejoin(item, stream)
            },
            onCardFocus = { row -> scoresViewModel.onCardFocus(row, uiState.selectedTab) },
            onSelectTab = viewModel::selectTab,
            onSelectFilter = viewModel::selectFilter,
            onUserMoved = viewModel::onUserMoved,
            onSelectItem = viewModel::selectItem,
            onRefresh = { viewModel.refresh() },
            onPlay = { item ->
                // J5: the mini player's game (or another addon's copy of it) goes back full screen, never a new stream.
                val mini = SportsLiveMiniPlayers.controller.state.value as? SportsLiveMiniState.Playing
                val backToGame = mini != null && SportsLivePlayingGame.isSameGame(item, mini.item) && SportsLiveMiniPlayers.controller.requestExpand()
                if (!backToGame) {
                    viewModel.onChannelPlayed(item)
                    // A saved game's replay played to its end ends its protection (#151).
                    if (item.kind == SportsLiveKind.REPLAY) catchUpViewModel.startReplay(listOf(item) + item.alternates, replayMatches[item.streamKey])
                    // OK on a playing preview: its stream plays full screen at once (unless the stored
                    // setting lets the user choose); otherwise the best stream is looked up.
                    val hidden = hidesReplayLinks(item)
                    playViewModel.playCard(cardToPlay(item, hidden), spoilerSafe = hidden) {
                        viewModel.takeOverPreview(item)?.let { previewed ->
                            // Freed before the full player starts, so the two never hold decoders together.
                            previewPlayer.release()
                            previewed.stream
                        }
                    }
                }
            },
            onChooseStream = { item ->
                viewModel.onChannelPlayed(item)
                // #686 W2 / W3: a replay picked from its links resumes and counts as watched as Watch replay does.
                if (item.apiType != "series" && (item.kind == SportsLiveKind.REPLAY || uiState.selectedTab == SportsLiveTab.REPLAYS)) {
                    catchUpViewModel.startReplay(listOf(item) + item.alternates, replayMatches[item.streamKey])
                }
                val hidden = hidesReplayLinks(item)
                playViewModel.chooseStream(cardToPlay(item, hidden), spoilerSafe = hidden)
            },
            preview = playing,
            noStreamKey = (preview as? SportsLivePreviewState.NoStream)?.item?.listKey,
            previewPlayer = previewPlayer,
            dialogOpen = playState != SportsLivePlayState.Idle || dualPick != null,
            onPreviewFocus = viewModel::setPreviewFocus,
            onPreviewKey = viewModel::onPreviewKey,
            // #240, #243: a replay whose result is hidden (as its links) opens its Detail page masked.
            onOpenDetail = { item -> sportsLiveOpenDetail(item, hidesReplayLinks(item), onOpenDetail) },
            onToggleFollow = { _, target -> viewModel.toggleFollow(target) },
            canWatchWith = canWatchWith,
            onWatchWith = { item ->
                // Always the picker (F13): the viewer sees and picks what goes beside the game or channel.
                val pick = uiState.watchWithFor(item, scores)
                if (pick != null) {
                    dualPick = pick
                } else {
                    SportsLiveToasts.show(SportsLiveToastKind.PROBLEM, context.getString(R.string.sports_live_dual_no_pair))
                }
            },
            // "Watch with the ‹team› game" (live.26 item 4): the picker's own games and rules, never a Watch later game.
            teamPairPool = { item -> uiState.watchWithFor(item, scores)?.candidates.orEmpty() },
            teamPairSaved = sportsLiveSavedForLater(protection, scores),
            onWatchWithTeam = { item, second ->
                // One press: the session the picker starts for this pick, with no picker.
                val session = uiState.watchWithFor(item, scores)?.pairWith(second)
                if (session != null) {
                    startDual(session)
                } else {
                    SportsLiveToasts.show(SportsLiveToastKind.PROBLEM, context.getString(R.string.sports_live_dual_no_pair))
                }
            },
            results = resultsState,
            onSelectResultsDay = resultsViewModel::selectDay,
            resultsActions = resultsViewModel,
            onExpandResultsGroup = resultsViewModel::expandGroup,
            onEditMySports = onOpenMySports,
            onResultFocus = resultsViewModel::onRowFocus,
            onOpenResult = { row, section ->
                // The Game page (#18), which carries the strict replay match (Watch replay) and Follow; the
                // stage's Game stats opens it on its Box score.
                SportsLiveGameRequests.open(resultsState.gameRequestFor(row).copy(section = section, onShown = resultsViewModel::onGamePageShown))
                onOpenGame()
            },
            onToggleResultFollow = resultsViewModel::toggleFollow,
            // Results' and Replays' Watch replay (P4): the replay plays at once under a clean title, never through
            // the addon's page or Stream screen (spoilers).
            onWatchReplay = { replay, title, event ->
                // #686 W3: it starts where it was left (the Replays tab's "Resume from …"), and saves its place as it plays;
                // Results' row names its own game ([event]: Replays' matches are read only while that tab is shown).
                catchUpViewModel.startReplay(listOf(replay) + replay.alternates, event ?: replayMatches[replay.streamKey])
                previewPlayer.release()
                playViewModel.playReplay(listOf(replay) + replay.alternates, title)
            },
            replayMatches = replayMatches,
            onOpenReplayGame = { replay, event ->
                SportsLiveGameRequests.open(sportsLiveReplayGameRequest(event, replay))
                onOpenGame()
            },
            onOpenTeam = { request ->
                SportsLiveTeamRequests.open(request)
                onOpenTeam()
            },
            reminders = reminders,
            onToggleReminder = remindersViewModel::toggle,
            onToggleTeamReminder = remindersViewModel::toggleTeam,
            catchUpItems = catchUpItems,
            upcomingFollowedRows = upcomingFollowedRows,
            scoresMode = scoresMode,
            replayResume = replayResume,
            replayWayBack = replayWayBack,
            onStartOverCatchUp = { item ->
                catchUpViewModel.prepareReplay(item, startOver = true)
                previewPlayer.release()
                playViewModel.playReplay(item.replays, catchUpTitle(context, item))
            },
            onPlayCatchUp = { item ->
                // Where it was left, as its card says (coordinator 2026-11-20).
                catchUpViewModel.prepareReplay(item)
                // OK plays the replay at once: never the addon's page or Stream screen (spoilers).
                previewPlayer.release()
                playViewModel.playReplay(item.replays, catchUpTitle(context, item))
            },
            onOpenCatchUpGame = { item ->
                SportsLiveGameRequests.open(catchUpGameRequest(item))
                onOpenGame()
            },
            onMarkCatchUpWatched = catchUpViewModel::markWatched,
            keptReplays = keptReplays,
            onToggleKeep = catchUpViewModel::toggleKeep,
            onOpenAddons = onOpenAddons,
            onHide = viewModel::hideFromLiveNow,
            onReport = viewModel::reportProblem,
            protection = protection,
            onSaveForLater = scoresViewModel::saveForLater,
            onRevealResult = scoresViewModel::revealResult,
            onBrowsing = viewModel::setBrowsing,
            onShowNewRows = viewModel::showNewRows,
            onOpenMoreLive = viewModel::openMoreLive,
            onOpenAllSports = viewModel::openAllSports,
            onAddSport = viewModel::acceptAddSport,
            onDeclineSport = viewModel::declineAddSport,
            onCloseMoreLive = viewModel::closeMoreLive,
            onToggleChannelFavorite = viewModel::toggleChannelFavorite,
            onUpcomingDay = viewModel::showUpcomingDay,
            channelBrowse = channelBrowse,
            channelActions = remember(viewModel) {
                SportsLiveChannelActions(
                    onOpenBrowse = viewModel::openChannelBrowse,
                    onCloseBrowse = viewModel::closeChannelBrowse,
                    onBrowseKind = viewModel::setChannelBrowseKind,
                    onQuery = viewModel::setChannelQuery,
                    onCountries = viewModel::setChannelCountries
                )
            }
        )
    }
}

@Composable
private fun NoAddonsState(onOpenAddons: () -> Unit) {
    // The one state card (#134), where the list would start: what is missing, and the way to fix it.
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }
    SportsLiveStateCard(
        title = stringResource(R.string.sports_live_no_addons_title),
        line = stringResource(R.string.sports_live_no_addons_subtitle),
        primary = SportsLiveStateAction(stringResource(R.string.sports_live_open_addons), onOpenAddons),
        primaryModifier = Modifier.focusRequester(focusRequester),
        modifier = Modifier.padding(
            start = SportsLiveTokens.Size.SafeStart,
            top = SportsLiveTokens.Size.HeaderTop + SportsLiveTokens.Size.HeaderHeight + SportsLiveTokens.Size.HeaderBottomGap
        )
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SportsLiveContent(
    uiState: SportsLiveUiState,
    /** #551: the tab the user chose; ahead of [uiState]'s while its state is being built. */
    chosenTab: SportsLiveTab,
    followedTeams: List<FollowedTeam>,
    /** The list's model, built off the main thread (#71); null or another tab's until ready. */
    board: SportsLiveBoard?,
    /** A game's situation line ("" when none or hidden with the score). */
    situationOf: (SportsLiveItem) -> String,
    /** A card's score chip (Live now / Upcoming only, spoiler setting applied). */
    chipOf: (SportsLiveItem) -> ScoreChip?,
    /** A game's drawn card; null keeps the addon's art. */
    artOf: (SportsLiveItem) -> GameArt?,
    /** A card's score block for the details pane (Live now / Upcoming only, spoiler setting applied). */
    detailsOf: (SportsLiveItem) -> ScoreDetails?,
    /** #621: Q18 withheld a row's score ([watchedScoreHidden]): the stage and More… say "Score on the video". */
    scoreWithheldOf: (ScoreboardRow) -> Boolean,
    /** A card's strictly matched ESPN game (Live now / Upcoming only); null offers no "Game stats". */
    gameOf: (SportsLiveItem) -> ScoreSnapshot?,
    onOpenGame: (SportsLiveItem, ScoreSnapshot?) -> Unit,
    /** OK on Live now's Resume chip (#148): the game's link again, at the live edge. */
    onRejoin: (SportsLiveItem, Stream) -> Unit,
    /** The focused card's row as drawn (null: none), for Hide until focused. */
    onCardFocus: (ScoreboardRow?) -> Unit,
    onSelectTab: (SportsLiveTab) -> Unit,
    onSelectFilter: (String?) -> Unit,
    /** A key pressed on the section: an emptied selected chip falls back to All (#79); true when it did. */
    onUserMoved: () -> Boolean,
    onSelectItem: (String?) -> Unit,
    onRefresh: () -> Unit,
    onPlay: (SportsLiveItem) -> Unit,
    /** "Choose stream": the card's streams to pick from, whatever "When I open a game" says. */
    onChooseStream: (SportsLiveItem) -> Unit,
    preview: SportsLivePreviewState.Playing?,
    /** The card whose stream lookup found nothing to play. */
    noStreamKey: String?,
    previewPlayer: SportsLivePreviewPlayer,
    /** OK's stream lookup or picker is open. */
    dialogOpen: Boolean,
    onPreviewFocus: (SportsLiveItem?) -> Unit,
    /** Any key pressed on the section: a playing preview stops only after a while with no key. */
    onPreviewKey: () -> Unit = {},
    onOpenDetail: (SportsLiveItem) -> Unit,
    /** More… → Follow ‹team› (#134): a side matched to a real team. */
    onToggleFollow: (SportsLiveItem, FollowTarget) -> Unit,
    /** "Watch with another game" is offered on a card (#57). */
    canWatchWith: (SportsLiveItem) -> Boolean,
    /** "Watch with another game": dual screen with the card in slot 1 and a game picked for it (#57). */
    onWatchWith: (SportsLiveItem) -> Unit,
    /** The games "Watch with another game" offers beside a card (the picker's), for "Watch with the ‹team› game". */
    teamPairPool: (SportsLiveItem) -> List<SportsLiveItem> = { emptyList() },
    /** A game saved with Watch later (#151): never the one-press pair. */
    teamPairSaved: (SportsLiveItem) -> Boolean = { false },
    /** "Watch with the ‹team› game" (live.26 item 4): dual screen with the card and that game, in one press. */
    onWatchWithTeam: (SportsLiveItem, SportsLiveItem) -> Unit = { _, _ -> },
    results: SportsLiveResultsUiState,
    onSelectResultsDay: (Int) -> Unit,
    /** Results' Jump to and reveals (results redesign). */
    resultsActions: ResultsActions,
    onExpandResultsGroup: (String) -> Unit,
    onEditMySports: () -> Unit,
    onResultFocus: (String?) -> Unit,
    /** A result's Game page, on [GameSection] when given (the stage's Game stats: the Box score). */
    onOpenResult: (ResultRow, GameSection?) -> Unit,
    onToggleResultFollow: (ResultRow, ScoreSide) -> Unit,
    /** Watch replay (Results, Replays): [SportsLiveItem] plays at once as the clean title [String]. */
    onWatchReplay: (SportsLiveItem, String, ScoreSnapshot?) -> Unit,
    /** Replays' strict ESPN games by the replay's stream key (P4). */
    replayMatches: Map<String, ScoreSnapshot>,
    /** Replays' More… → Game stats: the replay's game, spoiler-safe. */
    onOpenReplayGame: (SportsLiveItem, ScoreSnapshot) -> Unit,
    /** Hold OK → Team page ‹team› (#62) on a card or Results row with a strict ESPN match. */
    onOpenTeam: (SportsLiveTeamRequest) -> Unit = {},
    /** Reminders (#44): the bell on upcoming games, and Remind me / Cancel reminder. */
    reminders: RemindersState = RemindersState(),
    onToggleReminder: (SportsLiveItem) -> Unit = {},
    /** "Remind me for every ‹team› game" in More… (#154). */
    onToggleTeamReminder: (FollowTarget) -> Unit = {},
    /** The catch-up replays (#58): the last part of Live Now's Your teams strip (#155). */
    catchUpItems: List<CatchUpItem>,
    /** Followed teams' games on Upcoming: Your teams' "later today" (#155). */
    upcomingFollowedRows: List<ScoreboardRow> = emptyList(),
    scoresMode: ScoresMode? = null,
    onPlayCatchUp: (CatchUpItem) -> Unit,
    /** Where each replay resumes, by ESPN event id (its card's "Resume from …"). */
    replayResume: Map<String, Long> = emptyMap(),
    /** More… → Start over on a replay with a place to resume. */
    onStartOverCatchUp: (CatchUpItem) -> Unit = {},
    onOpenCatchUpGame: (CatchUpItem) -> Unit,
    onMarkCatchUpWatched: (CatchUpItem) -> Unit,
    /** Replays the user kept (research 7), by ESPN event id: they stay in the strip until watched. */
    keptReplays: Set<String> = emptySet(),
    /** Watch later / Reveal result on a replay (its saved state now). */
    onToggleKeep: (CatchUpItem, Boolean) -> Unit = { _, _ -> },
    /** The empty card's "Sources" (#134): the addons screen. */
    onOpenAddons: () -> Unit = {},
    /** More… → Hide from Live Now (#134). */
    onHide: (SportsLiveItem) -> Unit = {},
    /** More… → Report a problem (#172, TV QA): on Live now, Upcoming, Replays, Channels and Results rows. */
    onReport: () -> Unit = {},
    /** Spoiler protection (#151): More… offers Watch later (no spoilers), or Reveal result on a saved game. */
    protection: SpoilerProtection = SpoilerProtection(),
    onSaveForLater: (ScoreSnapshot) -> Unit = {},
    onRevealResult: (ScoreSnapshot) -> Unit = {},
    /** #686 stage B: Reveal result, resume and Start over on Replays cards. */
    replayWayBack: SportsLiveReplayWayBack = SportsLiveReplayWayBack.None,
    /** Live now's content holds focus (F6, TV QA BUG7): its rows, order and count hold meanwhile. */
    onBrowsing: (Boolean) -> Unit = {},
    /** "N new" on Refresh (TV QA Q5): the rows that waited while Live now was browsed. */
    onShowNewRows: () -> Unit = {},
    /** OK on Live now's "More live" row, and Back from its view (user 2026-11-21). */
    onOpenMoreLive: () -> Unit = {},
    onOpenAllSports: () -> Unit = {},
    onCloseMoreLive: () -> Unit = {},
    /** The add-sport card's Add and Not now (after a More live game was played). */
    onAddSport: () -> Unit = {},
    onDeclineSport: () -> Unit = {},
    /** Hold OK → Add to / Remove from favorites on a Channels row (phase 1): the channel, and whether it is one now. */
    onToggleChannelFavorite: (SportsLiveItem, Boolean) -> Unit = { _, _ -> },
    /** Channels' browse view (phase 2); null while the tab shows its own sections. */
    channelBrowse: SportsLiveChannelBrowse? = null,
    channelActions: SportsLiveChannelActions = SportsLiveChannelActions(),
    /** live.24: the viewer went to an Upcoming day (its tab, Later ›, the list's end): it is sorted if it was not yet. */
    onUpcomingDay: (LocalDate) -> Unit = {}
) {
    val context = LocalContext.current
    val tabFocusRequesters = remember { SportsLiveTab.entries.associateWith { FocusRequester() } }
    val liveNowScope = rememberCoroutineScope()
    // #551: the chosen tab, shown at once; its content waits (loading rows) until its state lands.
    val tabSwitch = SportsLiveTabSwitch(chosen = chosenTab, built = uiState.selectedTab)
    // Scores Off: no Results tab at all.
    // Shown only once the setting is read, so a Scores-Off user never sees it flash in.
    val shownTabs = SportsLiveTab.entries.filter { it != SportsLiveTab.RESULTS || (results.modeKnown && results.mode != ScoresMode.OFF) }
    // Review F3: never a hidden tab's requester (Results under Scores Off), which no tab label attaches.
    val activeTabFocusRequester = tabFocusRequesters.getValue(sportsLiveActiveTab(chosenTab, shownTabs))
    val watchFocusRequester = remember { FocusRequester() }
    // One requester per card, keyed like the LazyColumn: two addons can list the same meta id, and a
    // requester shared by two cards sends focus to whichever of them attached last.
    // Held by the list's actions (#115), which its rows reach them through.
    val listActions = remember { SportsLiveListActions() }
    val cardFocusRequesters = listActions.requesters
    fun cardFocusRequester(item: SportsLiveItem) = cardFocusRequesters.getOrPut(item.listKey) { FocusRequester() }
    // A game listed twice on Upcoming (#137: in its day's Games to watch and in its time slot): its pick row has its own.
    fun pickFocusRequester(item: SportsLiveItem) = cardFocusRequesters.getOrPut("pick|${item.listKey}") { FocusRequester() }
    // #115 S2a: the state the moved branches write is passed to them as its MutableState (`…State`).
    val listHasFocusState = remember { mutableStateOf(false) }
    var listHasFocus by listHasFocusState
    val paneHasFocusState = remember { mutableStateOf(false) }
    var paneHasFocus by paneHasFocusState
    // Saved with the back stack entry, so returning from the stream or detail page refocuses this card.
    val focusedCardKeyState = rememberSaveable { mutableStateOf<String?>(null) }
    var focusedCardKey by focusedCardKeyState
    // One scroll position per tab and filter: switching opens the list at the top, while coming back
    // from a game, Details or the player restores the position saved with the back stack entry.
    // The board for this tab and filter (#71): until it is built, the list waits (a frame or two), never
    // holding the main thread.
    // Channels (phase 2): a board of the view shown, the tab's sections or a browse kind.
    val channelViewKey = SportsLiveChannelSummary.viewKey(channelBrowse).takeIf { uiState.selectedTab == SportsLiveTab.CHANNELS }
    // #610: back after more than 90 s, Live now's kept board and rows wait for the state built now (loading rows).
    val clockNowMs = System.currentTimeMillis()
    val staleLiveNow = sportsLiveStaleLiveNow(uiState, clockNowMs)
    val shownBoard = board?.takeIf {
        !staleLiveNow && !sportsLiveStaleBoard(it, clockNowMs) && it.shows(uiState.selectedTab, uiState.selectedFilter) && (channelViewKey == null || it.channels?.view == channelViewKey) &&
            it.moreLive == (uiState.selectedTab == SportsLiveTab.LIVE_NOW && uiState.moreLiveOpen) &&
            it.moreLiveAll == (uiState.selectedTab == SportsLiveTab.LIVE_NOW && uiState.moreLiveAll)
    }
    // More live's view (user 2026-11-21) is its own list: it opens at its top, and Back returns to Live now's.
    val moreLiveShown = shownBoard?.moreLive == true
    val boardPending = sportsLiveBoardPending(uiState.selectedTab, shownBoard?.items, uiState.visibleItems)
    // A tab switch whose list is still being built keeps the mini player docked (no corner flash over the tabs).
    // Results draws no board of its own here, so it never waits for one.
    // #551 (review F5): also while the chosen tab's state is built, and while Results itself still loads.
    val awaitingStage = tabSwitch.awaitingStage(boardPending = boardPending, resultsLoading = results.status == ResultsStatus.LOADING)
    SideEffect { SportsLiveMiniPlacement.setAwaitingStage(awaitingStage) }
    DisposableEffect(Unit) { onDispose { SportsLiveMiniPlacement.setAwaitingStage(false) } }
    // V2 (#132): Live now and Upcoming are the Scoreboard + stage; Channels and Replays list cards.
    val scoreboard = shownBoard?.rows != null
    // V2 Upcoming (P3): the Agenda, whose list has a sticky day header above each day's games.
    val agenda = shownBoard?.agenda
    val filterKey = "${uiState.selectedTab.name}|${uiState.selectedFilter.orEmpty()}" + channelViewKey?.let { "|$it" }.orEmpty() +
        (if (uiState.selectedTab == SportsLiveTab.LIVE_NOW && uiState.moreLiveOpen) "|more" else "") +
        (if (uiState.selectedTab == SportsLiveTab.LIVE_NOW && uiState.moreLiveAll) "|all" else "")
    val listState = rememberSaveable(filterKey, saver = LazyListState.Saver) { LazyListState() }
    val baseStateLabelOf = rememberSportsLiveStateLabeler(uiState.selectedTab)
    val liveLabel = stringResource(R.string.sports_live_live_pill)
    val finalLabel = stringResource(R.string.sports_live_chip_final_note)
    val probablyEndedLabel = stringResource(R.string.sports_live_probably_ended)
    // One status source (#102): the same answer as the Scoreboard and the player's panel.
    // live.29 step 6: the truth pass's status under the ESPN-first list.
    val statusOf: (SportsLiveItem) -> GameStatus = { item ->
        uiState.truthStatusOf(item) ?: GameStatus.of(item, gameOf(item), uiState.endedOf(item), uiState.nowMs)
    }
    // ESPN says the game is over (C3): labelled final, never LIVE, even in the postgame grace.
    val espnFinalOf: (SportsLiveItem) -> Boolean = { item -> statusOf(item) is GameStatus.Final }
    // A Just ended card (#60) or an ESPN final: "Final" (left to the chip when it already says it) or "Probably ended".
    val stateLabelOf: (SportsLiveItem) -> String? = { item ->
        when (val status = statusOf(item)) {
            // live.28: an ESPN-covered game whose feed has not answered yet reads its kickoff, as a scheduled one does.
            is GameStatus.Live -> if (status.event == null && item.streamKey in uiState.awaitingScore) baseStateLabelOf(item.copy(isLive = false)) else liveLabel
            is GameStatus.JustEnded, is GameStatus.Final -> when {
                status is GameStatus.JustEnded && status.estimate -> probablyEndedLabel
                chipOf(item) is ScoreChip.Final -> null
                else -> finalLabel
            }
            GameStatus.Channel -> baseStateLabelOf(item)
            // Not started: an addon-live card ESPN still has as scheduled reads its kickoff, never LIVE (F5).
            is GameStatus.StartingSoon, is GameStatus.Upcoming, is GameStatus.Postponed -> baseStateLabelOf(item.copy(isLive = false))
            // live.29: truth-pass statuses (not built here before step 6): never LIVE, its kickoff as a waiting card reads.
            is GameStatus.ProbablyLive, is GameStatus.Checking -> baseStateLabelOf(item.copy(isLive = false))
        }
    }
    // Just ended cards with a strict replay match carry the Replay tag.
    val replaysTab = uiState.tabs[SportsLiveTab.REPLAYS].orEmpty()
    val replayKeys = remember(uiState.justEnded, replaysTab) { sportsLiveReplayTaggedKeys(uiState.justEnded, replaysTab) }

    // The Scoreboard's rows come ready from the view model (#71), grouped LIVE → STARTING SOON → CHANNELS → JUST ENDED.
    val boardRowOf = shownBoard?.rowOf.orEmpty()
    val items = shownBoard?.items.orEmpty()
    // Channels phase 2: the browse view's bar, its letters (◂ ▸ jump between them) and the panels it opens.
    val channelSummary = shownBoard?.channels
    val channelBarShown = channelViewKey != null && channelBrowse != null
    val channelBarFocusRequester = remember { FocusRequester() }
    val channelBarHasFocusState = remember { mutableStateOf(false) }
    // Once per list (#143): a new list each composition made every browse row's key handler new.
    val channelLetters = remember(channelBarShown, channelBrowse?.kind, items, boardRowOf) {
        if (channelBarShown && channelBrowse?.kind != SportsLiveChannelBrowseKind.POPULAR) {
            items.map { boardRowOf[it.listKey]?.section.orEmpty() }
        } else {
            null
        }
    }
    // The rows' keys, once per list (#143).
    val itemKeys = remember(items) { items.map { it.listKey } }
    val countriesOpenState = remember { mutableStateOf(false) }
    var countriesOpen by countriesOpenState
    val findOpenState = remember { mutableStateOf(false) }
    var findOpen by findOpenState
    // Opening or leaving the browse view puts focus on the new list's first row once its board is drawn.
    val channelFocusPendingState = remember { mutableStateOf(false) }
    var channelFocusPending by channelFocusPendingState
    val openChannelBrowse: (SportsLiveChannelBrowseKind) -> Unit = { kind ->
        channelFocusPending = true
        channelActions.onOpenBrowse(kind)
    }
    // The tab and filter the list was last opened on: until the change below resets [focusedCardKey], it names a row
    // of the list before.
    val listedFilterKeyState = rememberSaveable { mutableStateOf(filterKey) }
    val listedFilterKey by listedFilterKeyState
    // The mini player's game (playing, else the one last stopped), which the stage falls back to (F23).
    val stageMiniState by SportsLiveMiniPlayers.controller.state.collectAsStateWithLifecycle()
    val playingKey = (stageMiniState as? SportsLiveMiniState.Playing)?.item?.listKey
    val lastMiniKeyState = remember { mutableStateOf<String?>(null) }
    var lastMiniKey by lastMiniKeyState
    LaunchedEffect(playingKey) { if (playingKey != null) lastMiniKey = playingKey }
    // F23: the focused row, else the mini player's game, else the first row (the first live game); never the view
    // model's selection alone, which a tab focus once reset to the addon's first item.
    val stageKey = sportsLiveStageKey(
        keys = itemKeys,
        focusedKey = focusedCardKey.takeIf { listedFilterKey == filterKey },
        miniKey = playingKey ?: lastMiniKey
    )
    val selected = items.firstOrNull { it.listKey == stageKey }
    // "▶ Ready" (live.20 1b): the stage says it for any verified game; rows only for my games (BUG-F). Read once per
    // change of the marks or of my games.
    val readyMarks by SportsLiveGameReadiness.shared.marks.collectAsStateWithLifecycle()
    val myGameIds by SportsLiveGameReadiness.shared.mine.collectAsStateWithLifecycle()
    val readyOf: (SportsLiveItem) -> Boolean = remember(readyMarks) {
        { item -> SportsLiveGameReadiness.shared.of(item) == SportsLiveReadyMark.READY }
    }
    val rowReadyOf: (SportsLiveItem) -> Boolean = remember(readyMarks, myGameIds) {
        { item -> SportsLiveGameReadiness.shared.rowOf(item) == SportsLiveReadyMark.READY }
    }
    val selectedCardFocusRequester = selected?.let(::cardFocusRequester)
    // Brings the card [key] (at [index] in [items]) on screen.
    suspend fun scrollToCard(key: String, index: Int, onlyIfHidden: Boolean = true) {
        if (index < 0) return
        // The Agenda's list position counts its day headers too.
        val listIndex = agenda?.listIndexOf(index) ?: index
        // #596 review L1: the scoreboard's rows sit after up to two entries ("N new / N confirmed", the add-sport card), so
        // whether the card is on screen is read by its key there; scrolling to its row index then lands it at most two
        // entries lower, still on screen.
        val visible = listState.layoutInfo.visibleItemsInfo.any { if (agenda == null) it.key == key else it.index == listIndex }
        if (!onlyIfHidden || !visible) listState.scrollToItem(listIndex)
    }
    // Where a move into the list lands: the focused card while on screen, else the first card on
    // screen. Read from the layout, so Down never aims at a card scrolled away (which traps focus).
    val currentItemKeysState = rememberUpdatedState(itemKeys)
    val currentItemKeys by currentItemKeysState
    val currentAgenda by rememberUpdatedState(agenda)
    val entryKey by remember(listState) {
        derivedStateOf {
            val positions = listState.layoutInfo.visibleItemsInfo.map { it.index }
            sportsLiveListEntryKey(
                keys = currentItemKeys,
                focusedKey = focusedCardKey,
                // The Agenda's positions include its day headers: read back as game indices.
                visibleIndices = currentAgenda?.let { agenda -> positions.mapNotNull(agenda::gameAt) } ?: positions
            )
        }
    }
    // Upcoming lists a big game twice (#137: its day's Games to watch and its time slot): the way in is the copy on
    // screen (the focused game's when shown, else the first game shown), by its own requester.
    val agendaEntryGame by remember(listState) {
        derivedStateOf {
            val shown = currentAgenda ?: return@derivedStateOf null
            val visible = listState.layoutInfo.visibleItemsInfo.mapNotNull { shown.gameAt(it.index) }
            visible.firstOrNull { shown.games.getOrNull(it)?.row?.item?.listKey == focusedCardKey } ?: visible.firstOrNull()
        }
    }
    val agendaEntryRequester = agendaEntryGame?.let { agenda?.games?.getOrNull(it) }?.let { game ->
        if (game.pick) pickFocusRequester(game.row.item) else cardFocusRequester(game.row.item)
    }
    val entryCardFocusRequester = agendaEntryRequester
        ?: items.firstOrNull { it.listKey == entryKey }?.let(::cardFocusRequester) ?: selectedCardFocusRequester
    // The Your teams strip (#155) sits between the header (and the Resume row) and Live Now's games: live now,
    // later today, then catch-up replays (#58). Up from the first game goes back to it.
    val liveNowShown = uiState.selectedTab == SportsLiveTab.LIVE_NOW
    val liveBoardRows = if (liveNowShown) shownBoard?.rows.orEmpty() else emptyList()
    val builtYourTeams = remember(liveNowShown, liveBoardRows, upcomingFollowedRows, catchUpItems, uiState.nowMs, followedTeams, keptReplays) {
        if (liveNowShown) {
            YourTeams.strip(
                liveBoardRows, upcomingFollowedRows, catchUpItems, uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                followed = followedTeams,
                kept = keptReplays
            )
        } else {
            emptyList()
        }
    }
    // Settled screens (live.26 TV): a strip that arrives after Live now's rows settled (its later-today games came ~15 s
    // after opening) is held back instead of pushing every row down; it shows at the next fresh layout ([YourTeamsStripHold]).
    val stripHold = remember { YourTeamsStripHold() }
    val listRowsShown = liveBoardRows.isNotEmpty()
    val yourTeams = remember(builtYourTeams, listRowsShown, uiState.liveNowEpoch) {
        stripHold.shown(builtYourTeams, listShown = listRowsShown, epoch = uiState.liveNowEpoch, nowMs = SystemClock.uptimeMillis())
    }
    val catchUpShown = yourTeams.isNotEmpty()
    val catchUpFocusRequester = remember { FocusRequester() }
    val stripRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val stripRequesterOf: (String) -> FocusRequester = { key -> stripRequesters.getOrPut(key) { FocusRequester() } }
    // The strip card focus was last on (#155), cleared when a list row takes focus: a later-today or replay card
    // takes the stage over, a live card selects its list row; Left from the stage goes back to it.
    // Saved, so Back from a page opened from a strip card returns to that card (BUG9).
    val stripStageKeyState = rememberSaveable { mutableStateOf<String?>(null) }
    var stripStageKey by stripStageKeyState
    var stripTab by rememberSaveable { mutableStateOf(uiState.selectedTab) }
    LaunchedEffect(uiState.selectedTab) {
        if (stripTab == uiState.selectedTab) return@LaunchedEffect
        stripTab = uiState.selectedTab
        stripStageKey = null
    }
    // Back from another screen with focus last on a strip card: it takes focus again once the strip lists it (BUG9),
    // unless the user moved first or it does not come back within a few seconds.
    val stripReturnPendingState = remember { mutableStateOf(stripStageKey != null) }
    var stripReturnPending by stripReturnPendingState
    LaunchedEffect(stripReturnPending) {
        if (!stripReturnPending) return@LaunchedEffect
        delay(STRIP_RETURN_WAIT_MS)
        stripReturnPending = false
    }
    val stripStage = YourTeams.stageFor(yourTeams, stripStageKey)?.takeIf { it !is YourTeamsStage.ListRow }
    val catchUpMenuKeyState = remember { mutableStateOf<String?>(null) }
    SportsLiveSectionCatchUpMenuHost(
        catchUpItems = catchUpItems,
        keptReplays = keptReplays,
        replayResume = replayResume,
        catchUpMenuKeyState = catchUpMenuKeyState,
        onOpenCatchUpGame = onOpenCatchUpGame,
        onMarkCatchUpWatched = onMarkCatchUpWatched,
        onToggleKeep = onToggleKeep,
        onStartOverCatchUp = onStartOverCatchUp
    )
    // The strip held focus and has emptied (its last game watched): focus goes to the games, else the tab.
    val catchUpHoldsFocusState = remember { mutableStateOf(false) }
    var catchUpHoldsFocus by catchUpHoldsFocusState
    LaunchedEffect(catchUpShown) {
        if (catchUpShown || !catchUpHoldsFocus) return@LaunchedEffect
        catchUpHoldsFocus = false
        withFrameNanos { }
        runCatching { (entryCardFocusRequester ?: activeTabFocusRequester).requestFocus() }
    }
    // BUG9: the strip card focus was on when another page opened takes it back as soon as the strip lists it again.
    val stripKeys = remember(yourTeams) { yourTeams.map { it.key } }
    LaunchedEffect(stripReturnPending, stripKeys) {
        if (!stripReturnPending) return@LaunchedEffect
        val key = stripStageKey ?: run { stripReturnPending = false; return@LaunchedEffect }
        if (key !in stripKeys) return@LaunchedEffect
        stripReturnPending = false
        repeat(2) { withFrameNanos { } }
        repeat(RETURN_FOCUS_FRAMES) {
            runCatching { stripRequesterOf(key).requestFocus() }
            withFrameNanos { }
            if (catchUpHoldsFocus) return@LaunchedEffect
        }
    }
    // Back from a paused game (#148): Live now's and Channels' first row offers Resume while it is live, its final
    // once it ended (live.19 F15).
    val resumeOffer by SportsLiveMiniPlayers.controller.resume.collectAsStateWithLifecycle()
    val resumeListed = remember(resumeOffer, uiState.tabs) { sportsLiveResumeListed(resumeOffer, uiState.tabs) }
    val resumeChip = if (sportsLiveResumeShownOn(uiState.selectedTab)) {
        sportsLiveResumeChip(resumeOffer, resumeListed, statusOf, uiState.nowMs)
    } else {
        null
    }
    val statusStrings = rememberGameStatusStrings()
    val resumeLabel = when (resumeChip) {
        is SportsLiveResumeChip.Live -> stringResource(R.string.sports_live_resume_live, resumeChip.item.displayName)
        is SportsLiveResumeChip.Final -> stringResource(
            R.string.sports_live_resume_final,
            resumeChip.item.displayName,
            // The one status formatter: "Final 2–3", "FT 2–1", or "Score hidden" under Hide until focused.
            GameStatusText.of(resumeChip.status, chipOf(resumeChip.item), statusStrings, { _, _ -> "" })
        )
        null -> null
    }
    val resumeShown = resumeLabel != null
    val resumeFocusRequester = remember { FocusRequester() }
    // The row held focus and went away (expired, or its game left Live now): focus goes to the games.
    val resumeHoldsFocusState = remember { mutableStateOf(false) }
    var resumeHoldsFocus by resumeHoldsFocusState
    LaunchedEffect(resumeShown) {
        if (resumeShown || !resumeHoldsFocus) return@LaunchedEffect
        resumeHoldsFocus = false
        withFrameNanos { }
        runCatching { (if (catchUpShown) catchUpFocusRequester else entryCardFocusRequester ?: activeTabFocusRequester).requestFocus() }
    }
    // An empty tab (#134): Down lands on its card's first button.
    val emptyStateFocusRequester = remember { FocusRequester() }
    val belowResumeFocusRequester = if (catchUpShown) {
        catchUpFocusRequester
    } else {
        entryCardFocusRequester ?: emptyStateFocusRequester.takeIf { selected == null && uiState.selectedTab != SportsLiveTab.RESULTS && !uiState.firstLoadPending }
    }
    // Down from the header (#155, live.20 1c): Resume, else the strip's first card (a followed team's live game comes
    // first; a replay may take it), else the list.
    val liveNowEntry = YourTeams.entry(resumeShown, yourTeams, listHasRows = entryCardFocusRequester != null)
    // Upcoming's day tabs (research 3): the row between the header and the Agenda, where Down from the header lands
    // (on the tab of the day the stage shows) and Up from the first game goes back to.
    val dayBarAgenda = agenda?.takeIf { uiState.selectedTab == SportsLiveTab.UPCOMING && selected != null && boardRowOf[selected.listKey] != null }
    val dayRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    fun dayRequester(day: Int) = dayRequesters.getOrPut(day) { FocusRequester() }
    val shownKey = selected?.listKey
    val currentAgendaGame = dayBarAgenda?.slotGameOf { it.listKey == shownKey }
    val currentAgendaDay = currentAgendaGame?.let { game -> dayBarAgenda?.games?.getOrNull(game)?.day } ?: 0
    val dayBarFocusRequester = dayBarAgenda?.let { dayRequester(currentAgendaDay) }
    val dayBarHasFocusState = remember { mutableStateOf(false) }
    var dayBarHasFocus by dayBarHasFocusState
    // live.24: an Upcoming day asked to be sorted (a pending tab, Later ›), whose first game the stage shows on arrival.
    val awaitedAgendaDateState = remember { mutableStateOf<LocalDate?>(null) }
    BackHandler(enabled = dayBarHasFocus) {
        runCatching { activeTabFocusRequester.requestFocus() }
    }
    val contentEntryFocusRequester = if (channelBarShown) channelBarFocusRequester else when (liveNowEntry) {
        LiveNowEntry.RESUME -> resumeFocusRequester
        LiveNowEntry.STRIP -> catchUpFocusRequester
        LiveNowEntry.LIST -> dayBarFocusRequester ?: entryCardFocusRequester
        LiveNowEntry.EMPTY -> emptyStateFocusRequester.takeIf { selected == null && uiState.selectedTab != SportsLiveTab.RESULTS && !uiState.firstLoadPending }
    }
    // Results' "N games live now →" (#170) moves focus to Live now's list ([SportsLiveSectionFocusEffects]).
    // Saved: the section's content can be composed again as Live now's board arrives, and the move must survive it.
    val focusLiveNowListState = rememberSaveable { mutableStateOf(false) }
    // Read live: a filter change on arrival (Live now drops a sport filter) gives the list a new state.
    val currentListStateState = rememberUpdatedState(listState)
    // Entry focus (live.24, audit A7), once per visit ([SportsLiveSectionFocusEffects]): saved, so a return from the
    // player keeps its own focus.
    val entryFocusDoneState = rememberSaveable { mutableStateOf(false) }
    // On the Results tab: the day in the title (P4), and where the header's Down lands in its content.
    val resultsDateFocusRequester = remember { FocusRequester() }
    val resultsTopFocusRequester = remember { FocusRequester() }
    val resultsStageFocusRequester = remember { FocusRequester() }
    val showingResults = uiState.selectedTab == SportsLiveTab.RESULTS
    val filterFocusRequester = remember { FocusRequester() }
    // The columns (#170, [sportsLiveColumnTarget]): Up from the list column's top goes to the selected tab, on
    // every tab, never to the control above it on the right.
    val aboveContentFocusRequester = activeTabFocusRequester
    // The stage column's Up lands on the first header control over it; the controls' Down on the stage's primary.
    val controlsFocusRequester = remember { FocusRequester() }
    val resultsStageShownState = remember { mutableStateOf(false) }
    val aboveListFocusRequester = when {
        channelBarShown -> channelBarFocusRequester
        catchUpShown -> catchUpFocusRequester
        resumeShown -> resumeFocusRequester
        else -> aboveContentFocusRequester
    }
    val aboveCatchUpFocusRequester = if (resumeShown) resumeFocusRequester else aboveContentFocusRequester
    val resumeRow: @Composable (Modifier) -> Unit = { modifier ->
        SportsLiveSectionResumeRow(
            resumeChip = resumeChip,
            resumeLabel = resumeLabel,
            resumeFocusRequester = resumeFocusRequester,
            aboveContentFocusRequester = aboveContentFocusRequester,
            belowResumeFocusRequester = belowResumeFocusRequester,
            resumeHoldsFocusState = resumeHoldsFocusState,
            onRejoin = onRejoin,
            onOpenGame = onOpenGame,
            modifier = modifier
        )
    }
    val allSportsLabel = stringResource(R.string.sports_live_filter_all_sports)
    // Short sport names (V2 P3): "Football", "Soccer"; a channel region by its code or name (P4).
    val otherRegionLabel = stringResource(R.string.sports_live_region_other)
    val filterLabels = uiState.filters.associateWith { value ->
        when {
            value == SportsLiveUiState.ALL_SPORTS_FILTER -> allSportsLabel
            uiState.selectedTab == SportsLiveTab.CHANNELS -> channelRegionLabel(value, otherRegionLabel)
            else -> sportFilterLabel(value)
        }
    }
    // More live's view takes focus once drawn (its first row, or [moreLiveFocusGroup]'s first game).
    val moreLiveFocusPendingState = remember { mutableStateOf(false) }
    var moreLiveFocusPending by moreLiveFocusPendingState
    val moreLiveFocusGroupState = remember { mutableStateOf<String?>(null) }
    // D6 (#578): the "Other streams for your sports" line lands on the first of its streams in More live's view.
    val moreLiveFocusKeyState = remember { mutableStateOf<String?>(null) }
    // D6 (settled screens): while the settled list is browsed the line neither comes nor goes; its number changes in place.
    var leagueLineHeld by remember { mutableStateOf(0) }
    var leagueLineEpoch by remember { mutableStateOf(uiState.liveNowEpoch) }
    val leagueLineCount = SportsLiveLeagueStreams.held(
        shown = leagueLineHeld,
        now = uiState.leagueStreams.size,
        frozen = listHasFocus && uiState.liveNowSettled && uiState.liveNowEpoch == leagueLineEpoch
    )
    SideEffect {
        leagueLineHeld = leagueLineCount
        leagueLineEpoch = uiState.liveNowEpoch
    }
    val leagueLineSport = uiState.selectedFilter?.let { filterLabels[it] ?: it }
    // The view that focus waits for (gemini review #5): on a slow box the old list's board stays a while.
    val moreLiveFocusOpenState = remember { mutableStateOf(false) }
    var moreLiveFocusOpen by moreLiveFocusOpenState
    val moreLiveFocusAllState = remember { mutableStateOf(false) }
    var moreLiveFocusAll by moreLiveFocusAllState
    fun focusMoreLiveView(open: Boolean, all: Boolean = false) {
        moreLiveFocusOpen = open
        moreLiveFocusAll = all
        moreLiveFocusPending = true
    }
    // The header's refresh asked for and its sources sheet (#170, [SportsLiveSectionHeaderHost]).
    val refreshedFromState = remember { mutableStateOf<SportsLiveSources?>(null) }
    val failuresOpenState = remember { mutableStateOf(false) }
    // Replay "series" items are team folders; the detail page lists their videos.
    val open: (SportsLiveItem) -> Unit = { item ->
        if (item.kind == SportsLiveKind.REPLAY && item.apiType == "series") onOpenDetail(item) else onPlay(item)
    }
    // OK on a card: an ESPN-ended game in Just ended opens its Game page; every other card (an estimate
    // too: its stream may still work) opens as usual. Hold OK keeps Choose stream.
    val openCard: (SportsLiveItem) -> Unit = { item ->
        when (val ok = sportsLiveSettledOk(shownBoard?.rowOf?.get(item.streamKey), uiState.endedOf(item))) {
            is SportsLiveCardOk.OpenGame -> onOpenGame(item, ok.event)
            SportsLiveCardOk.Play -> open(item)
        }
    }

    // The card whose long-press menu is open; the menu closes if a refresh drops the card.
    val menuCardKeyState = remember { mutableStateOf<String?>(null) }
    var menuCardKey by menuCardKeyState
    // A follow moves the card (to the top, or back down); focus and the scroll go with it. The
    // reorder lands a moment after the menu closes, so the card is followed for a short while, or
    // until focus lands anywhere else in the screen or the tab or filter changes.
    val followedCardKeyState = remember { mutableStateOf<String?>(null) }
    var followedCardKey by followedCardKeyState
    // Where the followed card last was, for when an unfollow drops it (under "★ My teams").
    val followedCardIndexState = remember { mutableIntStateOf(0) }
    var followedCardIndex by followedCardIndexState
    LaunchedEffect(followedCardKey) {
        if (followedCardKey == null) return@LaunchedEffect
        delay(FOLLOW_REFOCUS_WINDOW_MS)
        followedCardKey = null
    }
    LaunchedEffect(followedCardKey, items) {
        val key = followedCardKey ?: return@LaunchedEffect
        val index = items.indexOfFirst { it.listKey == key }
        val gone = index < 0
        if (!gone) followedCardIndex = index
        // Gone from the list: the card that took its place (or the last one) gets focus instead.
        val targetIndex = if (gone) followedCardIndex.coerceAtMost(items.lastIndex) else index
        val target = items.getOrNull(targetIndex)
        if (target == null) {
            runCatching { activeTabFocusRequester.requestFocus() }
        } else {
            scrollToCard(target.listKey, targetIndex)
            repeat(2) { withFrameNanos { } }
            runCatching { cardFocusRequester(target).requestFocus() }
        }
        // Cleared last: clearing restarts this effect, which would cancel the focus request above.
        if (gone) followedCardKey = null
    }
    // OK on a card (list card or Scoreboard row).
    fun cardClick(item: SportsLiveItem) = openCard(item)
    // "Remind me" (#44) on a game not started yet; the bell on its card while reminded.
    fun remindable(item: SportsLiveItem) = GameReminders.canRemind(item, uiState.nowMs)
    fun remindedCard(item: SportsLiveItem) = remindable(item) && reminders.isReminded(item)
    // Hold OK on a row opens the same menu as More… (V2): Details is always in it.
    fun cardLongClick(item: SportsLiveItem) {
        menuCardKey = item.listKey
    }
    fun cardFocused(item: SportsLiveItem, row: ScoreboardRow?) {
        stripStageKey = null
        onCardFocus(row)
        if (item.listKey != followedCardKey) followedCardKey = null
        focusedCardKey = item.listKey
        onSelectItem(item.id)
        com.nuvio.tv.core.sportslive.report.SportsLiveReportTrail.onFocused(com.nuvio.tv.core.sportslive.SportsLiveDisplayText.name(item.meta.name), item)
    }
    // A later-today strip card (#155) opens the same menu as its Upcoming row.
    val stripRowOf: (String) -> ScoreboardRow? = { key ->
        yourTeams.firstNotNullOfOrNull { entry -> (entry as? YourTeamsEntry.LaterToday)?.row?.takeIf { it.item.listKey == key } }
    }
    (items.firstOrNull { it.listKey == menuCardKey } ?: menuCardKey?.let(stripRowOf)?.item)?.let { item ->
        SportsLiveCardMenuHost(
            item = item,
            uiState = uiState,
            items = items,
            boardRowOf = boardRowOf,
            stripRowOf = stripRowOf,
            yourTeams = yourTeams,
            replayMatches = replayMatches,
            followedTeams = followedTeams,
            reminders = reminders,
            protection = protection,
            menuCardKeyState = menuCardKeyState,
            followedCardKeyState = followedCardKeyState,
            followedCardIndexState = followedCardIndexState,
            gameOf = gameOf,
            scoreWithheldOf = scoreWithheldOf,
            remindable = ::remindable,
            canWatchWith = canWatchWith,
            teamPairPool = teamPairPool,
            teamPairSaved = teamPairSaved,
            onWatchWith = onWatchWith,
            onWatchWithTeam = onWatchWithTeam,
            onChooseStream = onChooseStream,
            onOpenGame = onOpenGame,
            onOpenReplayGame = onOpenReplayGame,
            onToggleFollow = onToggleFollow,
            onOpenDetail = onOpenDetail,
            onToggleReminder = onToggleReminder,
            onToggleTeamReminder = onToggleTeamReminder,
            onSaveForLater = onSaveForLater,
            onRevealResult = onRevealResult,
            onOpenTeam = onOpenTeam,
            onHide = onHide,
            onToggleChannelFavorite = onToggleChannelFavorite,
            onReport = onReport,
            replayWayBack = replayWayBack
        )
    }

    val yourTeamsStrip: @Composable (Boolean, Modifier) -> Unit = { stageShown, modifier ->
        SportsLiveSectionYourTeamsStrip(
            stageShown = stageShown,
            yourTeams = yourTeams,
            stripRequesterOf = stripRequesterOf,
            catchUpFocusRequester = catchUpFocusRequester,
            aboveCatchUpFocusRequester = aboveCatchUpFocusRequester,
            entryCardFocusRequester = entryCardFocusRequester,
            watchFocusRequester = watchFocusRequester,
            stripStageKeyState = stripStageKeyState,
            paneHasFocus = paneHasFocus,
            scoresMode = scoresMode,
            reminders = reminders,
            replayResume = replayResume,
            playing = (stageMiniState as? SportsLiveMiniState.Playing)?.item,
            menuCardKey = menuCardKey,
            catchUpMenuKeyState = catchUpMenuKeyState,
            catchUpHoldsFocusState = catchUpHoldsFocusState,
            followedCardKeyState = followedCardKeyState,
            cardFocused = { row -> cardFocused(row.item, row) },
            cardClick = ::cardClick,
            cardLongClick = ::cardLongClick,
            onCardFocus = onCardFocus,
            onToggleReminder = onToggleReminder,
            onPlayCatchUp = onPlayCatchUp,
            modifier = modifier
        )
    }
    if (countriesOpen && channelSummary != null) {
        SportsLiveCountriesSheet(summary = channelSummary, onSave = channelActions.onCountries, onDismiss = { countriesOpen = false })
    }
    if (findOpen && channelBrowse != null) {
        SportsLiveFindChannelSheet(
            query = channelBrowse.query,
            matches = items.size,
            onQuery = channelActions.onQuery,
            onDismiss = {
                findOpen = false
                channelFocusPending = true
            }
        )
    }
    // F6, TV QA BUG7 / Q5: once the user moves into Live now's content (the list, the strip, the Resume row, the stage)
    // nothing moves under them, on the tabs too (no row leaves, none re-orders, new ones wait behind "N new" on
    // Refresh); Refresh, another tab or leaving the screen lets it go. Before that (the first loads) rows land freely.
    val currentOnBrowsing by rememberUpdatedState(onBrowsing)
    val contentHasFocus = listHasFocus || paneHasFocus || catchUpHoldsFocus || resumeHoldsFocus
    LaunchedEffect(contentHasFocus) { if (contentHasFocus) currentOnBrowsing(true) }
    // The preview follows the focused card (in the list, or its pane's buttons) while no menu or
    // dialog is open; anything else stops it.
    // A live Your teams card previews its game too; a later-today or replay stage has no preview (#155).
    val previewItem = selected?.takeIf {
        (listHasFocus || paneHasFocus || catchUpHoldsFocus) && stripStage == null && menuCardKey == null && !dialogOpen
    }
    val currentOnPreviewFocus by rememberUpdatedState(onPreviewFocus)
    LaunchedEffect(previewItem?.listKey) { currentOnPreviewFocus(previewItem) }
    DisposableEffect(Unit) { onDispose { currentOnPreviewFocus(null) } }

    // Back from another screen ([SportsLiveSectionFocusEffects]): the return runs once per visit.
    val returnHandledState = remember { mutableStateOf(false) }
    // The list's rows as the user left this screen (BUG-E): a watched game gone from it hands focus to its nearest row.
    val leftKeysState = rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val leftKeys by leftKeysState
    val keysBeforeReturn = remember { leftKeys }
    // A refresh or an ended verdict can drop the focused card ([SportsLiveSectionFocusEffects]): the list last shown.
    val shownListingState = remember { mutableStateOf(filterKey to itemKeys) }
    // Read while composing the change, before the removed card's focus is gone.
    val listFocusedAtChange = remember(itemKeys) { listHasFocus }
    SportsLiveSectionFocusEffects(
        uiState = uiState,
        shownBoard = shownBoard,
        items = items,
        itemKeys = itemKeys,
        boardPending = boardPending,
        scoreboard = scoreboard,
        moreLiveShown = moreLiveShown,
        channelBarShown = channelBarShown,
        yourTeams = yourTeams,
        filterKey = filterKey,
        listState = listState,
        keysBeforeReturn = keysBeforeReturn,
        listFocusedAtChange = listFocusedAtChange,
        liveNowEntry = liveNowEntry,
        cardFocusRequesters = cardFocusRequesters,
        activeTabFocusRequester = activeTabFocusRequester,
        contentEntryFocusRequester = contentEntryFocusRequester,
        entryCardFocusRequester = entryCardFocusRequester,
        catchUpFocusRequester = catchUpFocusRequester,
        selectedCardFocusRequester = selectedCardFocusRequester,
        channelBarFocusRequester = channelBarFocusRequester,
        channelActions = channelActions,
        focusLiveNowListState = focusLiveNowListState,
        currentItemKeysState = currentItemKeysState,
        currentListStateState = currentListStateState,
        entryFocusDoneState = entryFocusDoneState,
        focusedCardKeyState = focusedCardKeyState,
        listHasFocusState = listHasFocusState,
        paneHasFocusState = paneHasFocusState,
        moreLiveFocusPendingState = moreLiveFocusPendingState,
        moreLiveFocusOpenState = moreLiveFocusOpenState,
        moreLiveFocusAllState = moreLiveFocusAllState,
        moreLiveFocusGroupState = moreLiveFocusGroupState,
        moreLiveFocusKeyState = moreLiveFocusKeyState,
        channelBarHasFocusState = channelBarHasFocusState,
        channelFocusPendingState = channelFocusPendingState,
        returnHandledState = returnHandledState,
        stripStageKeyState = stripStageKeyState,
        stripReturnPendingState = stripReturnPendingState,
        leftKeysState = leftKeysState,
        shownListingState = shownListingState,
        followedCardKeyState = followedCardKeyState,
        listedFilterKeyState = listedFilterKeyState,
        lastMiniKeyState = lastMiniKeyState,
        scrollToCard = ::scrollToCard,
        cardFocusRequester = ::cardFocusRequester,
        focusMoreLiveView = ::focusMoreLiveView,
        onCloseMoreLive = onCloseMoreLive,
        onSelectItem = onSelectItem
    )

    val addSportName = uiState.addSportPrompt?.let { mySportLabel(it) }
    SportsLiveSectionListActions(
        uiState = uiState,
        items = items,
        listActions = listActions,
        liveNowScope = liveNowScope,
        addSportName = addSportName,
        listHasFocusState = listHasFocusState,
        moreLiveFocusKeyState = moreLiveFocusKeyState,
        openChannelBrowse = openChannelBrowse,
        scrollToCard = ::scrollToCard,
        cardFocusRequester = ::cardFocusRequester,
        cardClick = ::cardClick,
        cardLongClick = ::cardLongClick,
        cardFocused = { item -> cardFocused(item, boardRowOf[item.listKey]) },
        focusMoreLiveView = ::focusMoreLiveView,
        onCardFocus = onCardFocus,
        onSelectFilter = onSelectFilter,
        onAddSport = onAddSport,
        onDeclineSport = onDeclineSport,
        onOpenMoreLive = onOpenMoreLive,
        onShowNewRows = onShowNewRows
    )
    val currentSelectedFilterEmptyState = rememberUpdatedState(uiState.selectedFilterEmpty)
    val currentOnPreviewKeyState = rememberUpdatedState(onPreviewKey)
    SportsLiveSectionColumn(
        uiState = uiState,
        chosenTab = chosenTab,
        followedTeams = followedTeams,
        shownBoard = shownBoard,
        items = items,
        boardRowOf = boardRowOf,
        agenda = agenda,
        selected = selected,
        preview = preview,
        previewPlayer = previewPlayer,
        noStreamKey = noStreamKey,
        results = results,
        resultsActions = resultsActions,
        replayMatches = replayMatches,
        reminders = reminders,
        replayResume = replayResume,
        replayKeys = replayKeys,
        channelBrowse = channelBrowse,
        channelSummary = channelSummary,
        channelLetters = channelLetters,
        channelActions = channelActions,
        yourTeams = yourTeams,
        stripStage = stripStage,
        tabSwitch = tabSwitch,
        shownTabs = shownTabs,
        tabFocusRequesters = tabFocusRequesters,
        liveNowScope = liveNowScope,
        listActions = listActions,
        listState = listState,
        filterKey = filterKey,
        staleLiveNow = staleLiveNow,
        moreLiveShown = moreLiveShown,
        boardPending = boardPending,
        scoreboard = scoreboard,
        showingResults = showingResults,
        channelBarShown = channelBarShown,
        catchUpShown = catchUpShown,
        currentAgendaDay = currentAgendaDay,
        currentAgendaGame = currentAgendaGame,
        otherRegionLabel = otherRegionLabel,
        allSportsLabel = allSportsLabel,
        filterLabels = filterLabels,
        leagueLineCount = leagueLineCount,
        leagueLineSport = leagueLineSport,
        addSportName = addSportName,
        context = context,
        activeTabFocusRequester = activeTabFocusRequester,
        watchFocusRequester = watchFocusRequester,
        channelBarFocusRequester = channelBarFocusRequester,
        selectedCardFocusRequester = selectedCardFocusRequester,
        entryCardFocusRequester = entryCardFocusRequester,
        emptyStateFocusRequester = emptyStateFocusRequester,
        dayBarFocusRequester = dayBarFocusRequester,
        contentEntryFocusRequester = contentEntryFocusRequester,
        resultsDateFocusRequester = resultsDateFocusRequester,
        resultsTopFocusRequester = resultsTopFocusRequester,
        resultsStageFocusRequester = resultsStageFocusRequester,
        filterFocusRequester = filterFocusRequester,
        aboveContentFocusRequester = aboveContentFocusRequester,
        controlsFocusRequester = controlsFocusRequester,
        aboveListFocusRequester = aboveListFocusRequester,
        listHasFocusState = listHasFocusState,
        paneHasFocusState = paneHasFocusState,
        focusedCardKeyState = focusedCardKeyState,
        stripStageKeyState = stripStageKeyState,
        channelBarHasFocusState = channelBarHasFocusState,
        countriesOpenState = countriesOpenState,
        findOpenState = findOpenState,
        channelFocusPendingState = channelFocusPendingState,
        catchUpMenuKeyState = catchUpMenuKeyState,
        dayBarHasFocusState = dayBarHasFocusState,
        awaitedAgendaDateState = awaitedAgendaDateState,
        focusLiveNowListState = focusLiveNowListState,
        resultsStageShownState = resultsStageShownState,
        menuCardKeyState = menuCardKeyState,
        followedCardKeyState = followedCardKeyState,
        moreLiveFocusGroupState = moreLiveFocusGroupState,
        refreshedFromState = refreshedFromState,
        failuresOpenState = failuresOpenState,
        currentSelectedFilterEmptyState = currentSelectedFilterEmptyState,
        currentOnPreviewKeyState = currentOnPreviewKeyState,
        resumeRow = resumeRow,
        yourTeamsStrip = yourTeamsStrip,
        cardFocusRequester = ::cardFocusRequester,
        pickFocusRequester = ::pickFocusRequester,
        stripRequesterOf = stripRequesterOf,
        dayRequester = ::dayRequester,
        readyOf = readyOf,
        rowReadyOf = rowReadyOf,
        remindable = ::remindable,
        remindedCard = ::remindedCard,
        situationOf = situationOf,
        detailsOf = detailsOf,
        scoreWithheldOf = scoreWithheldOf,
        open = open,
        openCard = openCard,
        cardClick = ::cardClick,
        cardLongClick = ::cardLongClick,
        cardFocused = { item -> cardFocused(item, boardRowOf[item.listKey]) },
        focusMoreLiveView = ::focusMoreLiveView,
        onCardFocus = onCardFocus,
        onSelectTab = onSelectTab,
        onSelectFilter = onSelectFilter,
        onUserMoved = onUserMoved,
        onSelectItem = onSelectItem,
        onRefresh = onRefresh,
        onOpenDetail = onOpenDetail,
        onSelectResultsDay = onSelectResultsDay,
        onExpandResultsGroup = onExpandResultsGroup,
        onEditMySports = onEditMySports,
        onResultFocus = onResultFocus,
        onOpenResult = onOpenResult,
        onToggleResultFollow = onToggleResultFollow,
        onWatchReplay = onWatchReplay,
        replayWayBack = replayWayBack,
        onOpenTeam = onOpenTeam,
        onToggleReminder = onToggleReminder,
        onPlayCatchUp = onPlayCatchUp,
        onOpenAddons = onOpenAddons,
        onReport = onReport,
        onSaveForLater = onSaveForLater,
        onBrowsing = onBrowsing,
        onOpenMoreLive = onOpenMoreLive,
        onOpenAllSports = onOpenAllSports,
        onUpcomingDay = onUpcomingDay
    )
}

private const val FOLLOW_REFOCUS_WINDOW_MS = 1_500L

internal const val RETURN_FOCUS_FRAMES = 10

/** How long Back's return waits for the strip card it left from to be listed again (BUG9). */
private const val STRIP_RETURN_WAIT_MS = 3_000L

/** The Your teams strip's own room round its cards ([SportsLiveYourTeamsStrip]'s FOCUS_ROOM). */
internal val YOUR_TEAMS_FOCUS_ROOM = 4.dp

/** Room round the list's rows for the focus ring and lift, so neither is clipped. */
internal val LIST_FOCUS_ROOM = 8.dp

/** The list's scroll edges fade over 80 px (V2) instead of a hard cut. */
internal val LIST_FADE = 40.dp

/** Focus keeps about two rows from the list's top and bottom edges (V2). */
internal val LIST_EDGE_KEEP = 100.dp

/**
 * The Agenda's move for a remote [keyCode]: ⏪ ⏩ (rewind / fast-forward, previous / next) a time slot, CH+ (up) /
 * CH− (down) a day, as CH zaps in the player. ← → are left to focus (#134): → enters the stage from any row.
 */
internal fun agendaKeyOf(keyCode: Int): AgendaKey? = when (keyCode) {
    AndroidKeyEvent.KEYCODE_MEDIA_REWIND, AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> AgendaKey.SLOT_BACK
    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> AgendaKey.SLOT_FORWARD
    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP -> AgendaKey.DAY_BACK
    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN -> AgendaKey.DAY_FORWARD
    else -> null
}

/** Unique within a tab: the bucketer keeps one copy of an item per addon. */
internal val SportsLiveItem.listKey: String get() = "$addonId|$id"

/** The Just ended cards ([justEnded], by key) with a strict replay match among [replays]: they carry the Replay tag. */
private fun sportsLiveReplayTaggedKeys(justEnded: Map<String, EndedGame>, replays: List<SportsLiveItem>): Set<String> {
    val nowMs = System.currentTimeMillis()
    return justEnded.filterValues { ended -> ended.event?.let { SportsLiveEndedGames.replayFor(it, replays, nowMs) } != null }.keys
}
