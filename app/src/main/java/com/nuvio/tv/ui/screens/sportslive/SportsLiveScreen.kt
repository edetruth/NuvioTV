package com.nuvio.tv.ui.screens.sportslive

import android.os.SystemClock
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowse
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowseKind
import com.nuvio.tv.core.sportslive.SportsLiveChannelFavorites
import com.nuvio.tv.core.sportslive.SportsLiveChannelList
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.scores.FollowTarget
import com.nuvio.tv.core.sportslive.scores.FollowTargets
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusText
import androidx.compose.foundation.background
import com.nuvio.tv.core.sportslive.displayName
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
import androidx.tv.material3.Text
import com.nuvio.tv.R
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
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.core.sportslive.scores.TeamPages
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
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveSecondGame
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveSavedForLater
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniGeometry
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniDock
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniFocus
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlacement
import com.nuvio.tv.ui.screens.sportslive.mini.rememberSportsLiveMiniDock
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniSpot
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniStop
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveNowPlayingCard
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualPick
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualPickerDialog
import com.nuvio.tv.ui.screens.sportslive.dual.rememberDualPickerBoards
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewVideo
import com.nuvio.tv.ui.screens.sportslive.preview.previewKey
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.dpadRepeatThrottle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
        val saved = protection.savedReplayKeys(replaysTabItems, replayMatches)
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
            revealed = resultsState.revealed,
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

    // The hover preview's one player: it plays while the preview does, and is freed the moment the
    // screen pauses or leaves, or OK hands its stream to the full player.
    val previewPlayer = remember {
        SportsLivePreviewPlayer(context, viewModel::onPreviewFirstFrame, viewModel::onPreviewError)
    }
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
            onFocus = scoresViewModel::onCardFocus,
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
                // A finished game carries its strict replay match (Watch replay), as from Results.
                val replay = event.takeIf(SportsLiveEndedGames::isFinalWithScore)?.let {
                    SportsLiveEndedGames.replayFor(it, uiState.tabs[SportsLiveTab.REPLAYS].orEmpty(), System.currentTimeMillis())
                }
                SportsLiveGameRequests.open(
                    SportsLiveGameRequest(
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
                )
                onOpenGame()
            },
            onRejoin = { item, stream ->
                // Freed before the full player starts, so the two never hold decoders together.
                previewPlayer.release()
                playViewModel.rejoin(item, stream)
            },
            onCardFocus = scoresViewModel::onCardFocus,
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
                    if (item.kind == SportsLiveKind.REPLAY) scoresViewModel.onReplayStarted(listOf(item) + item.alternates, replayMatches[item.streamKey])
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
            onWatchReplay = { replay, title ->
                scoresViewModel.onReplayStarted(listOf(replay) + replay.alternates, replayMatches[replay.streamKey])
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
            onStartOverCatchUp = { item ->
                catchUpViewModel.prepareReplay(item, startOver = true)
                previewPlayer.release()
                scoresViewModel.onReplayStarted(item.replays, item.event)
                playViewModel.playReplay(item.replays, catchUpTitle(context, item))
            },
            onPlayCatchUp = { item ->
                // Where it was left, as its card says (coordinator 2026-11-20).
                catchUpViewModel.prepareReplay(item)
                // OK plays the replay at once: never the addon's page or Stream screen (spoilers).
                previewPlayer.release()
                scoresViewModel.onReplayStarted(item.replays, item.event)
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
    onOpenGame: (SportsLiveItem, ScoreSnapshot) -> Unit,
    /** OK on Live now's Resume chip (#148): the game's link again, at the live edge. */
    onRejoin: (SportsLiveItem, Stream) -> Unit,
    /** The focused card's key (null: none), for Hide until focused. */
    onCardFocus: (String?) -> Unit,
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
    onWatchReplay: (SportsLiveItem, String) -> Unit,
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
    var listHasFocus by remember { mutableStateOf(false) }
    var paneHasFocus by remember { mutableStateOf(false) }
    // Saved with the back stack entry, so returning from the stream or detail page refocuses this card.
    var focusedCardKey by rememberSaveable { mutableStateOf<String?>(null) }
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
    val replayKeys = remember(uiState.justEnded, replaysTab) {
        val nowMs = System.currentTimeMillis()
        uiState.justEnded.filterValues { ended ->
            ended.event?.let { SportsLiveEndedGames.replayFor(it, replaysTab, nowMs) } != null
        }.keys
    }

    // The Scoreboard's rows come ready from the view model (#71), grouped LIVE → STARTING SOON → CHANNELS → JUST ENDED.
    val boardRowOf = shownBoard?.rowOf.orEmpty()
    val items = shownBoard?.items.orEmpty()
    // Channels phase 2: the browse view's bar, its letters (◂ ▸ jump between them) and the panels it opens.
    val channelSummary = shownBoard?.channels
    val channelBarShown = channelViewKey != null && channelBrowse != null
    val channelBarFocusRequester = remember { FocusRequester() }
    var channelBarHasFocus by remember { mutableStateOf(false) }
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
    var countriesOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    // Opening or leaving the browse view puts focus on the new list's first row once its board is drawn.
    var channelFocusPending by remember { mutableStateOf(false) }
    val openChannelBrowse: (SportsLiveChannelBrowseKind) -> Unit = { kind ->
        channelFocusPending = true
        channelActions.onOpenBrowse(kind)
    }
    // The tab and filter the list was last opened on: until the change below resets [focusedCardKey], it names a row
    // of the list before.
    var listedFilterKey by rememberSaveable { mutableStateOf(filterKey) }
    // The mini player's game (playing, else the one last stopped), which the stage falls back to (F23).
    val stageMiniState by SportsLiveMiniPlayers.controller.state.collectAsStateWithLifecycle()
    val playingKey = (stageMiniState as? SportsLiveMiniState.Playing)?.item?.listKey
    var lastMiniKey by remember { mutableStateOf<String?>(null) }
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
    val currentItemKeys by rememberUpdatedState(itemKeys)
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
    var stripStageKey by rememberSaveable { mutableStateOf<String?>(null) }
    var stripTab by rememberSaveable { mutableStateOf(uiState.selectedTab) }
    LaunchedEffect(uiState.selectedTab) {
        if (stripTab == uiState.selectedTab) return@LaunchedEffect
        stripTab = uiState.selectedTab
        stripStageKey = null
    }
    // Back from another screen with focus last on a strip card: it takes focus again once the strip lists it (BUG9),
    // unless the user moved first or it does not come back within a few seconds.
    var stripReturnPending by remember { mutableStateOf(stripStageKey != null) }
    LaunchedEffect(stripReturnPending) {
        if (!stripReturnPending) return@LaunchedEffect
        delay(STRIP_RETURN_WAIT_MS)
        stripReturnPending = false
    }
    val stripStage = YourTeams.stageFor(yourTeams, stripStageKey)?.takeIf { it !is YourTeamsStage.ListRow }
    var catchUpMenuKey by remember { mutableStateOf<String?>(null) }
    catchUpItems.firstOrNull { it.key == catchUpMenuKey }?.let { item ->
        SportsLiveCatchUpMenu(
            item = item,
            onOpenGame = {
                catchUpMenuKey = null
                onOpenCatchUpGame(item)
            },
            onMarkWatched = {
                catchUpMenuKey = null
                onMarkCatchUpWatched(item)
            },
            onDismiss = { catchUpMenuKey = null },
            fromYourTeams = true,
            kept = item.key in keptReplays,
            onToggleKeep = {
                catchUpMenuKey = null
                onToggleKeep(item, item.key in keptReplays)
            },
            onStartOver = if (item.key in replayResume) {
                {
                    catchUpMenuKey = null
                    onStartOverCatchUp(item)
                }
            } else null
        )
    }
    // The strip held focus and has emptied (its last game watched): focus goes to the games, else the tab.
    var catchUpHoldsFocus by remember { mutableStateOf(false) }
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
    var resumeHoldsFocus by remember { mutableStateOf(false) }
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
    var dayBarHasFocus by remember { mutableStateOf(false) }
    // live.24: an Upcoming day asked to be sorted (a pending tab, Later ›), whose first game the stage shows on arrival.
    var awaitedAgendaDate by remember { mutableStateOf<LocalDate?>(null) }
    BackHandler(enabled = dayBarHasFocus) {
        runCatching { activeTabFocusRequester.requestFocus() }
    }
    val contentEntryFocusRequester = if (channelBarShown) channelBarFocusRequester else when (liveNowEntry) {
        LiveNowEntry.RESUME -> resumeFocusRequester
        LiveNowEntry.STRIP -> catchUpFocusRequester
        LiveNowEntry.LIST -> dayBarFocusRequester ?: entryCardFocusRequester
        LiveNowEntry.EMPTY -> emptyStateFocusRequester.takeIf { selected == null && uiState.selectedTab != SportsLiveTab.RESULTS && !uiState.firstLoadPending }
    }
    // Results' "N games live now →" (#170): once Live now is the composed tab and its rows are drawn, focus goes
    // to its list (the column rule), else to its tab.
    // Saved: the section's content can be composed again as Live now's board arrives, and the move must survive it.
    var focusLiveNowList by rememberSaveable { mutableStateOf(false) }
    // Read live: a filter change on arrival (Live now drops a sport filter) gives the list a new state.
    val currentListState by rememberUpdatedState(listState)
    LaunchedEffect(focusLiveNowList, uiState.selectedTab, boardPending) {
        if (!focusLiveNowList) return@LaunchedEffect
        if (uiState.selectedTab != SportsLiveTab.LIVE_NOW) {
            if (uiState.selectedTab != SportsLiveTab.RESULTS) focusLiveNowList = false
            return@LaunchedEffect
        }
        if (boardPending) return@LaunchedEffect
        // The Resume row when shown, else Your teams' first card (#155, live.20 1c), else the list's first row,
        // scrolled in.
        if (liveNowEntry == LiveNowEntry.RESUME || liveNowEntry == LiveNowEntry.STRIP || items.isEmpty()) {
            withFrameNanos { }
            focusLiveNowList = false
            runCatching { (contentEntryFocusRequester ?: activeTabFocusRequester).requestFocus() }
            return@LaunchedEffect
        }
        // The board can still be rebuilt in the first frames (games re-sorted, rows added above): the list then
        // keeps the focused row and scrolls with it. So the move follows the current first row for a moment, and
        // stops as soon as the user moves elsewhere. The flag (a key) is cleared last, so it never cancels this.
        var asked: String? = null
        val until = SystemClock.uptimeMillis() + LIVE_NOW_FOCUS_MS
        while (SystemClock.uptimeMillis() < until) {
            val first = currentItemKeys.firstOrNull()
            if (asked != null && focusedCardKey != asked && focusedCardKey != first) {
                focusLiveNowList = false
                return@LaunchedEffect
            }
            if (first != null && (focusedCardKey != first || !listHasFocus)) {
                withTimeoutOrNull(LIVE_NOW_SCROLL_MS) { currentListState.scrollToItem(0) }
                withFrameNanos { }
                asked = first
                runCatching { cardFocusRequesters[first]?.requestFocus() }
            }
            withFrameNanos { }
        }
        focusLiveNowList = false
    }
    // Entry focus (live.24, audit A7): when the section opens on Live now, focus lands in the content, never left on the
    // side rail with no ring: the first live "Your teams" card when one exists (one press to watch my team), else the
    // list's first row. Once per visit (saved, so a return from the player keeps its own focus).
    var entryFocusDone by rememberSaveable { mutableStateOf(false) }
    val entryTarget = when {
        uiState.selectedTab != SportsLiveTab.LIVE_NOW || boardPending -> null
        YourTeams.opensOnStrip(yourTeams) -> catchUpFocusRequester
        else -> entryCardFocusRequester
    }
    // Not keyed on the flag: setting it must not cancel the move it marks.
    LaunchedEffect(entryTarget != null, uiState.selectedTab) {
        if (entryFocusDone) return@LaunchedEffect
        // Opened on (or moved to) another tab first: the header keeps focus, and Live now never takes it later.
        if (uiState.selectedTab != SportsLiveTab.LIVE_NOW) {
            entryFocusDone = true
            return@LaunchedEffect
        }
        if (entryTarget == null) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { entryTarget.requestFocus() }
        entryFocusDone = true
    }
    // On the Results tab: the day in the title (P4), and where the header's Down lands in its content.
    val resultsDateFocusRequester = remember { FocusRequester() }
    val resultsTopFocusRequester = remember { FocusRequester() }
    val resultsStageFocusRequester = remember { FocusRequester() }
    val showingResults = uiState.selectedTab == SportsLiveTab.RESULTS
    // The tab's filter (V2): one focus stop in the header. Upcoming inline; Channels' regions, Replays' sports
    // and Results' sports as one dropdown each (P4).
    // Results' Jump to ▾ (results redesign): whenever a day has loaded, so Other sports is always reachable.
    val resultsFilterShown = showingResults && results.status == ResultsStatus.READY
    // #146: while My sports hides games, All sports is offered (on Live now too, as its only option).
    val allSportsOffered = SportsLiveUiState.ALL_SPORTS_FILTER in uiState.filters
    // Live now (More live replaced All sports there): "My sports ▾" while My sports scopes it, with ★ My teams when a
    // followed team plays.
    val liveNowChoice = uiState.selectedTab == SportsLiveTab.LIVE_NOW &&
        (uiState.mySportsScoped || SportsLiveUiState.MY_TEAMS_FILTER in uiState.filters)
    // Channels phase 2: no region dropdown; the browse view's Countries panel filters instead.
    val filterShown = if (showingResults) {
        resultsFilterShown
    } else {
        uiState.selectedTab != SportsLiveTab.CHANNELS && sportsLiveHeaderFilterShown(uiState.selectedTab, uiState.filters.size, allSportsOffered || liveNowChoice)
    }
    val filterFocusRequester = remember { FocusRequester() }
    // The columns (#170, [sportsLiveColumnTarget]): Up from the list column's top goes to the selected tab, on
    // every tab, never to the control above it on the right.
    val aboveContentFocusRequester = activeTabFocusRequester
    // The stage column's Up lands on the first header control over it; the controls' Down on the stage's primary.
    val controlsFocusRequester = remember { FocusRequester() }
    var resultsStageShown by remember { mutableStateOf(false) }
    val aboveListFocusRequester = when {
        channelBarShown -> channelBarFocusRequester
        catchUpShown -> catchUpFocusRequester
        resumeShown -> resumeFocusRequester
        else -> aboveContentFocusRequester
    }
    val aboveCatchUpFocusRequester = if (resumeShown) resumeFocusRequester else aboveContentFocusRequester
    @Composable
    fun ResumeRow(modifier: Modifier) {
        val chip = resumeChip ?: return
        SportsLiveResumeRow(
            label = resumeLabel ?: return,
            live = chip is SportsLiveResumeChip.Live,
            focusRequester = resumeFocusRequester,
            upFocusRequester = aboveContentFocusRequester,
            downFocusRequester = belowResumeFocusRequester,
            onOpen = {
                SportsLiveMiniPlayers.controller.dismissResume()
                when (val ok = sportsLiveResumeOk(chip)) {
                    is SportsLiveResumeOk.RejoinLiveEdge -> onRejoin(ok.item, ok.stream)
                    is SportsLiveResumeOk.OpenGame -> onOpenGame(ok.item, ok.event)
                }
            },
            onDismiss = SportsLiveMiniPlayers.controller::dismissResume,
            modifier = modifier.onFocusChanged {
                // Losing focus because the row is being removed keeps the flag (see above).
                if (it.hasFocus || SportsLiveMiniPlayers.controller.resume.value != null) resumeHoldsFocus = it.hasFocus
            }
        )
    }
    val myTeamsLabel = stringResource(R.string.sports_live_filter_my_teams_star)
    val allLabel = stringResource(
        when {
            // #146: All is My sports' games while it scopes the tab; All sports is its own option.
            uiState.mySportsScoped -> R.string.sports_live_filter_my_sports
            uiState.selectedTab == SportsLiveTab.CHANNELS -> R.string.sports_live_filter_all_regions
            uiState.selectedTab == SportsLiveTab.REPLAYS -> R.string.sports_live_filter_all_sports
            else -> R.string.sports_live_filter_all
        }
    )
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
    // Live now has no sport filter (V2): ★ My teams and My sports (More live replaced All sports there).
    val headerFilters = if (uiState.selectedTab == SportsLiveTab.LIVE_NOW) uiState.filters.filter { it == SportsLiveUiState.MY_TEAMS_FILTER } else uiState.filters
    val filterOptions = remember(filterShown, showingResults, headerFilters, myTeamsLabel, allLabel, filterLabels) {
        when {
            !filterShown -> null
            // Jump to ▾ draws its own menu (results redesign).
            showingResults -> emptyList()
            else -> sportsLiveFilterOptions(headerFilters, myTeamsLabel, allLabel) { filterLabels[it] ?: it }
        }
    }
    // More live's view takes focus once drawn (its first row, or [moreLiveFocusGroup]'s first game).
    var moreLiveFocusPending by remember { mutableStateOf(false) }
    var moreLiveFocusGroup by remember { mutableStateOf<String?>(null) }
    // D6 (#578): the "Other streams for your sports" line lands on the first of its streams in More live's view.
    var moreLiveFocusKey by remember { mutableStateOf<String?>(null) }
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
    var moreLiveFocusOpen by remember { mutableStateOf(false) }
    var moreLiveFocusAll by remember { mutableStateOf(false) }
    fun focusMoreLiveView(open: Boolean, all: Boolean = false) {
        moreLiveFocusOpen = open
        moreLiveFocusAll = all
        moreLiveFocusPending = true
    }
    // live.26 (#223, A5): My sports ▾ keeps My sports and adds All sports, then each other sport with its game count
    // (the More live row's own groups); OK opens More live's view on that sport.
    val allSportsEntries = if (uiState.selectedTab == SportsLiveTab.LIVE_NOW) sportsLiveAllSportsEntries(uiState.allSports) else emptyList()
    val allSportsActions = allSportsEntries.map { entry ->
        val label = entry.group?.let { stringResource(R.string.sports_live_all_sports_entry, moreLiveGroupLabel(it), entry.count ?: 0) } ?: allSportsLabel
        label to {
            moreLiveFocusGroup = entry.group
            focusMoreLiveView(open = true, all = true)
            onOpenAllSports()
        }
    }
    val filterDropdown = when (uiState.selectedTab) {
        // The pill and menu say which view shows (gemini review #4): All sports, More live, else the picked option.
        SportsLiveTab.LIVE_NOW -> SportsLiveHeaderDropdown(
            stringResource(R.string.sports_live_filter_title_sport),
            actions = allSportsActions,
            viewLabel = when {
                !uiState.moreLiveOpen -> null
                uiState.moreLiveAll -> allSportsLabel
                else -> stringResource(R.string.sports_live_more_live_title)
            }
        )
        // F16: Upcoming's sports as one dropdown too; the inline strip clipped its last option ("G…").
        SportsLiveTab.UPCOMING -> SportsLiveHeaderDropdown(stringResource(R.string.sports_live_filter_title_sport))
        SportsLiveTab.CHANNELS -> SportsLiveHeaderDropdown(stringResource(R.string.sports_live_filter_title_region))
        SportsLiveTab.REPLAYS -> SportsLiveHeaderDropdown(stringResource(R.string.sports_live_filter_title_sport))
        // "Edit my sports" closes the menu (F7: no chip runs under it any more).
        SportsLiveTab.RESULTS -> resultsJumpDropdown(results, resultsActions, onEditMySports)
        else -> null
    }
    // Results' day in the title: OK on ‹ older, on › newer (#153).
    val resultsDay = results.dates.firstOrNull { it.daysAgo == results.daysAgo }
    val resultsDate = if (showingResults && resultsDay != null) {
        SportsLiveHeaderDate(
            label = resultsDayText(resultsDay),
            canOlder = resultsDayStep(results.dates, results.daysAgo, newer = false) != null,
            canNewer = resultsDayStep(results.dates, results.daysAgo, newer = true) != null,
            onStep = { newer -> resultsDayStep(results.dates, results.daysAgo, newer)?.let(onSelectResultsDay) }
        )
    } else {
        null
    }
    // Live now has no sport filter (V2): a filter left from earlier falls back to All; ★ My teams stays.
    LaunchedEffect(uiState.selectedTab, uiState.selectedFilter) {
        val filter = uiState.selectedFilter
        if (uiState.selectedTab == SportsLiveTab.LIVE_NOW && filter != null && filter != SportsLiveUiState.MY_TEAMS_FILTER) onSelectFilter(null)
    }
    // #170: a one-off miss says nothing; a source failing on shows a dot on Refresh, whose Hold OK opens the sheet.
    val sourcesNowMs = uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis()
    val sourceBadge = uiState.sources.badge(sourcesNowMs)
    // A refresh the user asked for (Refresh, Retry): when a flagged source still fails, a toast says so (#170).
    var refreshedFrom by remember { mutableStateOf<SportsLiveSources?>(null) }
    val userRefresh: () -> Unit = {
        refreshedFrom = uiState.sources
        onRefresh()
    }
    LaunchedEffect(uiState.sources) {
        val before = refreshedFrom ?: return@LaunchedEffect
        if (before == uiState.sources) return@LaunchedEffect
        refreshedFrom = null
        uiState.sources.stillFailing(before)?.let { source ->
            SportsLiveToasts.show(
                SportsLiveToastKind.INFO,
                context.getString(R.string.sports_live_source_still_failing, source.name),
                context.getString(R.string.sports_live_source_still_failing_hint)
            )
        }
    }
    var failuresOpen by remember { mutableStateOf(false) }
    if (failuresOpen && sourceBadge != SportsLiveSourceBadge.NONE) {
        SportsLiveSourcesSheet(
            flagged = uiState.sources.flagged(),
            onRetry = userRefresh,
            onOpenSources = onOpenAddons,
            onDismiss = { failuresOpen = false }
        )
    }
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
    var menuCardKey by remember { mutableStateOf<String?>(null) }
    // A follow moves the card (to the top, or back down); focus and the scroll go with it. The
    // reorder lands a moment after the menu closes, so the card is followed for a short while, or
    // until focus lands anywhere else in the screen or the tab or filter changes.
    var followedCardKey by remember { mutableStateOf<String?>(null) }
    // Where the followed card last was, for when an unfollow drops it (under "★ My teams").
    var followedCardIndex by remember { mutableIntStateOf(0) }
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
    // Results' Watch replay names the player after ESPN's matchup, never the addon's title.
    fun resultsReplayTitle(row: ResultRow): String =
        context.getString(R.string.sports_live_results_menu_title, row.event.away.catchUpName, row.event.home.catchUpName)
    // "Remind me" (#44) on a game not started yet; the bell on its card while reminded.
    fun remindable(item: SportsLiveItem) = GameReminders.canRemind(item, uiState.nowMs)
    fun remindedCard(item: SportsLiveItem) = remindable(item) && reminders.isReminded(item)
    // Hold OK on a row opens the same menu as More… (V2): Details is always in it.
    fun cardLongClick(item: SportsLiveItem) {
        menuCardKey = item.listKey
    }
    fun cardFocused(item: SportsLiveItem) {
        stripStageKey = null
        onCardFocus(item.streamKey)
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
        // Replays (P4): Game stats and the Team pages from the replay's strict ESPN game; no Follow there or on
        // Channels, whose More… is Watch with another game, Choose stream and Details.
        val replayGame = if (uiState.selectedTab == SportsLiveTab.REPLAYS) replayMatches[item.streamKey] else null
        val game = gameOf(item) ?: replayGame
        val followSides = uiState.selectedTab != SportsLiveTab.REPLAYS && !item.isChannel
        // Follow ‹team› only for sides matched to a real team (#134): the strict ESPN game's, else the team
        // directory's, named as ESPN names them; never a side read from the raw title.
        val targets = remember(item, game, uiState.selectedTab) {
            if (!followSides) emptyList() else FollowTargets.of(item, gameOf(item), homeFirst = gameOf(item)?.let { sportsLiveGameHomeFirst(item, it) } ?: false)
        }
        // "Not sure what sport? Hide this" (live.20): a row no source gives a sport lists Hide first.
        val untagged = remember(item) { SportsLiveUnidentified.isUntagged(item) }
        val hideFirst = sportsLiveHidesFirst(uiState.selectedTab, item, untagged)
        val entries = sportsLiveMoreEntries(
            watchWith = canWatchWith(item),
            chooseStream = sportsLiveAutoPlayEligible(item),
            strictMatch = game != null,
            sides = targets.size,
            remindable = remindable(item),
            hide = sportsLiveOffersHide(uiState.selectedTab, item, strictMatch = game != null, followable = targets.isNotEmpty(), untagged = untagged),
            hideFirst = hideFirst
        )
        val watchWith = SportsLiveMoreEntry.WATCH_WITH in entries
        // live.26 item 4: a followed team's live game from Your teams, one press into dual screen beside this one.
        val teamPair = if (watchWith) SportsLiveSecondGame.teamPair(yourTeams, teamPairPool(item), teamPairSaved) else null
        val teamPairName = teamPair?.let { pair ->
            SportsLiveSecondGame.teamPairName(pair) { a, b -> context.getString(R.string.sports_live_matchup, a, b) }
        }
        val canRemind = SportsLiveMoreEntry.REMIND in entries
        val heading = rememberMoreHeading(item, boardRowOf[item.listKey] ?: stripRowOf(item.listKey))
        // #154: per matched side, hidden for a followed team while "Remind me for my teams" is On.
        val teamReminderTargets = targets.filter { GameReminders.offersTeamReminder(reminders, followedTeams, it.event, it.side) }
        // Gone from the list (hidden), or followed under ★ My teams: focus goes to the card in its place.
        fun refocusAfter() {
            followedCardKey = item.listKey
            followedCardIndex = items.indexOf(item).coerceAtLeast(0)
        }
        // live.29 step 6b (#578): "Why “probably”?" on a Probably live / Probably ended row of the ESPN-first list.
        val whyProbably = uiState.truthStatuses?.takeIf { uiState.selectedTab == SportsLiveTab.LIVE_NOW }?.let { statuses ->
            sportsLiveWhyProbablyText(boardRowOf[item.listKey]?.status ?: statuses[item.streamKey], uiState.truthWhy[item.streamKey])
        }?.let { stringResource(R.string.sports_live_why_probably, stringResource(it)) }
        // #621 F4: the watched game's sheet says why its score is missing, as its stage does; never over the why line.
        val scoreOnVideo = boardRowOf[item.listKey]?.takeIf(scoreWithheldOf)?.let { stringResource(R.string.sports_live_score_on_video) }
        SportsLiveCardMenu(
            title = heading.title,
            status = heading.status,
            statusLive = heading.live,
            note = whyProbably ?: scoreOnVideo,
            sides = targets.map { it.label to it.isFollowed(followedTeams) },
            onWatchWith = if (watchWith) {
                {
                    menuCardKey = null
                    onWatchWith(item)
                }
            } else {
                null
            },
            onWatchWithTeam = teamPair?.let { pair ->
                {
                    menuCardKey = null
                    onWatchWithTeam(item, pair.item)
                }
            },
            watchWithTeamName = teamPairName,
            onChooseStream = if (SportsLiveMoreEntry.CHOOSE_STREAM in entries) {
                {
                    menuCardKey = null
                    onChooseStream(item)
                }
            } else {
                null
            },
            gamePreview = game?.state == ScoreState.PRE,
            onGameStats = game?.takeIf { SportsLiveMoreEntry.GAME_STATS in entries }?.let { event ->
                {
                    menuCardKey = null
                    if (replayGame != null) onOpenReplayGame(item, event) else onOpenGame(item, event)
                }
            },
            onToggleFollow = { index ->
                menuCardKey = null
                refocusAfter()
                targets.getOrNull(index)?.let { onToggleFollow(item, it) }
            },
            onDetails = {
                menuCardKey = null
                onOpenDetail(item)
            },
            onDismiss = { menuCardKey = null },
            onToggleReminder = if (canRemind) {
                {
                    menuCardKey = null
                    onToggleReminder(item)
                }
            } else {
                null
            },
            reminded = canRemind && reminders.isReminded(item),
            teamReminders = teamReminderTargets.map { it.label to GameReminders.isTeamReminded(reminders, it.event, it.side) },
            onToggleTeamReminder = { index ->
                menuCardKey = null
                teamReminderTargets.getOrNull(index)?.let(onToggleTeamReminder)
            },
            // Watch later (no spoilers) (#151): a game with its strict ESPN match, on any tab but Channels.
            onWatchLater = game?.takeIf { !item.isChannel }?.let { event ->
                {
                    menuCardKey = null
                    if (protection.isSaved(event.eventId)) {
                        onRevealResult(event)
                    } else {
                        onSaveForLater(event)
                        SportsLiveToasts.show(
                            SportsLiveToastKind.INFO,
                            context.getString(R.string.sports_live_watch_later_toast, heading.title),
                            context.getString(R.string.sports_live_watch_later_toast_line)
                        )
                    }
                }
            },
            savedForLater = game != null && protection.isSaved(game.eventId),
            // Team page ‹team› (Decision 6): from the strict ESPN game, else (no game listed yet) from the team
            // directory, for pro leagues with ESPN's team id.
            teamPages = (
                replayGame?.let { event -> TeamPages.refsOf(event, homeFirst = false) }
                    ?: gameOf(item)?.let { event -> TeamPages.refsOf(event, sportsLiveGameHomeFirst(item, event)) }
                    ?: TeamPages.refsForCard(item)
                ).map { ref ->
                    (ref.team.shortDisplayName ?: ref.name) to {
                        menuCardKey = null
                        onOpenTeam(sportsLiveCardTeamRequest(ref, uiState.selectedTab))
                    }
                },
            onHide = if (SportsLiveMoreEntry.HIDE in entries) {
                {
                    menuCardKey = null
                    refocusAfter()
                    onHide(item)
                    // Where to undo it: the one place hidden titles are listed.
                    SportsLiveToasts.show(
                        SportsLiveToastKind.INFO,
                        context.getString(R.string.sports_live_hidden_toast, heading.title),
                        context.getString(R.string.sports_live_hidden_toast_line)
                    )
                }
            } else {
                null
            },
            hideFirst = hideFirst,
            // Channels phase 1: first in a channel's menu; the row keeps its place until the tab is opened again.
            favorite = boardRowOf[item.listKey]?.favorite == true,
            onToggleFavorite = if (item.isChannel && uiState.selectedTab == SportsLiveTab.CHANNELS) {
                {
                    menuCardKey = null
                    val wasFavorite = boardRowOf[item.listKey]?.favorite == true
                    onToggleChannelFavorite(item, wasFavorite)
                    if (wasFavorite) {
                        SportsLiveToasts.show(
                            SportsLiveToastKind.INFO,
                            context.getString(R.string.sports_live_channel_favorite_removed_toast, heading.title),
                            context.getString(R.string.sports_live_channel_favorite_removed_toast_line)
                        )
                    } else {
                        SportsLiveToasts.show(
                            SportsLiveToastKind.FOLLOWED,
                            context.getString(R.string.sports_live_channel_favorite_added_toast, heading.title),
                            context.getString(R.string.sports_live_channel_favorite_added_toast_line)
                        )
                    }
                }
            } else {
                null
            },
            onReport = if (SportsLiveMoreEntry.REPORT in entries) {
                {
                    menuCardKey = null
                    onReport()
                }
            } else {
                null
            }
        )
    }

    @Composable
    fun YourTeamsStrip(stageShown: Boolean, modifier: Modifier) {
        SportsLiveYourTeamsStrip(
            entries = yourTeams,
            requesterOf = stripRequesterOf,
            firstFocusRequester = catchUpFocusRequester,
            upFocusRequester = aboveCatchUpFocusRequester,
            downFocusRequester = entryCardFocusRequester,
            stageFocusRequester = watchFocusRequester.takeIf { stageShown },
            selectedKey = stripStageKey?.takeIf { paneHasFocus },
            scoresMode = scoresMode,
            reminded = { item -> reminders.isReminded(item) },
            resumeOf = { item -> replayResume[item.key] },
            playing = (stageMiniState as? SportsLiveMiniState.Playing)?.item,
            onFocus = { entry ->
                if (entry is YourTeamsEntry.Live) cardFocused(entry.row.item) else onCardFocus(null)
                stripStageKey = entry.key
            },
            onClick = { entry ->
                when (entry) {
                    is YourTeamsEntry.Live -> cardClick(entry.row.item)
                    // OK on a later-today card is Remind me (#155), the bell showing the state; once "▶ Ready" it is
                    // Watch now: the held verified link plays at once (live.20 1b HARD RULE).
                    is YourTeamsEntry.LaterToday ->
                        if (YourTeams.okPlays(entry, com.nuvio.tv.core.sportslive.SportsLiveGameReadiness.shared.of(entry.row.item))) {
                            cardClick(entry.row.item)
                        } else {
                            onToggleReminder(entry.row.item)
                        }
                    is YourTeamsEntry.Replay -> onPlayCatchUp(entry.item)
                }
            },
            onLongClick = { entry ->
                when (entry) {
                    is YourTeamsEntry.Live -> cardLongClick(entry.row.item)
                    is YourTeamsEntry.LaterToday -> cardLongClick(entry.row.item)
                    is YourTeamsEntry.Replay -> catchUpMenuKey = entry.item.key
                }
            },
            menuOpen = catchUpMenuKey != null || menuCardKey != null,
            onHoldsFocus = { catchUpHoldsFocus = it },
            modifier = modifier.onFocusChanged { if (it.hasFocus) followedCardKey = null }
        )
    }
    BackHandler(enabled = listHasFocus) {
        runCatching { activeTabFocusRequester.requestFocus() }
    }
    // More live: Back from its view goes back to Live now's list (composed later, so it wins over the list's own Back);
    // from the stage's buttons too (gemini final review #8), never out of the section.
    BackHandler(enabled = uiState.moreLiveOpen && uiState.selectedTab == SportsLiveTab.LIVE_NOW && (listHasFocus || paneHasFocus)) {
        focusMoreLiveView(open = false)
        onCloseMoreLive()
    }
    LaunchedEffect(moreLiveFocusPending, shownBoard) {
        if (!moreLiveFocusPending || shownBoard == null) return@LaunchedEffect
        // The view asked for, not the list still shown while its board is built (runs again as it comes).
        if (moreLiveShown != moreLiveFocusOpen || shownBoard.moreLiveAll != moreLiveFocusAll) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        // live.26 (#223): a sport picked in My sports ▾ lands on its first game in More live's view, once that view shows
        // (this runs again as its board comes).
        if ((moreLiveFocusGroup != null || moreLiveFocusKey != null) && !moreLiveShown) return@LaunchedEffect
        val group = moreLiveFocusGroup
        moreLiveFocusGroup = null
        val streamKey = moreLiveFocusKey
        moreLiveFocusKey = null
        val first = streamKey?.let { key -> items.firstOrNull { it.streamKey == key } }
            ?: sportsLiveMoreLiveFocusTarget(items, uiState.moreLiveGroupOf, group)
        // All sports picked again while its view is scrolled down: its first row is brought back on screen too (gemini
        // final review #8); scrollToCard leaves a row already on screen alone.
        if (first != null) {
            scrollToCard(first.listKey, items.indexOf(first))
            withFrameNanos { }
        }
        runCatching { (if (first != null) cardFocusRequester(first) else activeTabFocusRequester).requestFocus() }
        // TV F3: the list's jump to the top and the menu closing can still move focus after this request (a row below the
        // first took it); it is asked again until it has stayed on the row for a few frames.
        if (first != null) {
            var steady = 0
            var frames = 0
            while (steady < MORE_LIVE_FOCUS_STEADY_FRAMES && frames < MORE_LIVE_FOCUS_MAX_FRAMES) {
                withFrameNanos { }
                frames++
                if (focusedCardKey == first.listKey && listHasFocus) {
                    steady++
                } else {
                    steady = 0
                    scrollToCard(first.listKey, items.indexOf(first))
                    runCatching { cardFocusRequester(first).requestFocus() }
                }
            }
        }
        moreLiveFocusPending = false
    }
    // Channels phase 2: Back from the browse view goes back to the tab's sections (composed later, so it wins).
    BackHandler(enabled = channelBarShown && (listHasFocus || channelBarHasFocus)) {
        channelFocusPending = true
        channelActions.onCloseBrowse()
    }
    LaunchedEffect(channelFocusPending, shownBoard) {
        if (!channelFocusPending || shownBoard == null) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        val first = items.firstOrNull()
        runCatching { (if (first != null) cardFocusRequester(first) else if (channelBarShown) channelBarFocusRequester else activeTabFocusRequester).requestFocus() }
        channelFocusPending = false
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

    // Back from another screen: put the list back on the game last played, else the card that had focus, once its
    // board is ready (it may be built again on return), wherever it sits ([sportsLiveReturnTarget]).
    var returnHandled by remember { mutableStateOf(false) }
    // The list's rows as the user left this screen (BUG-E): a watched game gone from it hands focus to its nearest row.
    var leftKeys by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val keysBeforeReturn = remember { leftKeys }
    LaunchedEffect(boardPending) {
        if (boardPending || returnHandled) return@LaunchedEffect
        returnHandled = true
        // Back to a Your teams card the user left from (BUG9): the strip's own return below takes it.
        if (stripStageKey?.let { key -> yourTeams.any { it.key == key } } == true) return@LaunchedEffect
        // Not listed (any more): the list takes focus, and the strip does not take it later.
        stripReturnPending = false
        // The game last played (BUG9, BUG-E): playing on in the mini player, else the one Resume offers.
        val mini = SportsLiveMiniPlayers.controller
        val watchedKey = (mini.state.value as? SportsLiveMiniState.Playing)?.item?.listKey ?: mini.resume.value?.item?.listKey
        val keys = items.map { it.listKey }
        val liveNow = uiState.selectedTab == SportsLiveTab.LIVE_NOW && scoreboard
        val target = sportsLiveReturnTarget(keys, keysBeforeReturn, focusedCardKey, watchedKey)
            ?: return@LaunchedEffect
        val index = keys.indexOf(target)
        if (index < 0) return@LaunchedEffect
        // Live now shows its top (the LIVE group) while the row returned to is in the first screenful.
        if (liveNow && index < RETURN_ROWS_ON_SCREEN) listState.scrollToItem(0) else scrollToCard(target, index, onlyIfHidden = false)
        // The stage (and its Watch) shows the row returned to at once, never the card focused before (BUG-E).
        if (target != focusedCardKey) {
            focusedCardKey = target
            onSelectItem(items[index].id)
        }
        repeat(2) { withFrameNanos { } }
        // Back from the player the card gets focus, not the stage's Watch it was played from (N3): asked
        // again for a few frames until the target row itself holds it. The list's focus restorer answers the
        // first request with the row played from, so the list holding focus is not enough (M3, live.26).
        sportsLiveFocusReturnRow(
            target = target,
            attempts = RETURN_FOCUS_FRAMES,
            focusedKey = { focusedCardKey.takeIf { listHasFocus } },
            request = { runCatching { cardFocusRequesters[target]?.requestFocus() } },
            awaitFrame = { withFrameNanos { } }
        )
    }

    LaunchedEffect(boardPending, items) {
        if (!boardPending) leftKeys = items.map { it.listKey }
    }

    // A refresh or an ended verdict can drop the focused card. The selection (and with it the pane
    // and preview) moves to the card that took its place, never staying on a card no longer listed,
    // and focus follows when it was in the list, instead of falling onto the filter chips.
    var shownListing by remember { mutableStateOf(filterKey to itemKeys) }
    // Read while composing the change, before the removed card's focus is gone.
    val listFocusedAtChange = remember(itemKeys) { listHasFocus }
    LaunchedEffect(filterKey, itemKeys) {
        val (shownFilterKey, shownKeys) = shownListing
        shownListing = filterKey to itemKeys
        // A tab or filter change is not a removal; a follow refocus handles its own card.
        if (shownFilterKey != filterKey || followedCardKey != null) return@LaunchedEffect
        val key = focusedCardKey ?: return@LaunchedEffect
        if (key in itemKeys) {
            // Moved (into the Just ended strip, #60): keep the focused card in view.
            val index = itemKeys.indexOf(key)
            if (listFocusedAtChange && shownKeys.indexOf(key) != index) {
                scrollToCard(key, index)
                repeat(2) { withFrameNanos { } }
                runCatching { cardFocusRequesters[key]?.requestFocus() }
            }
            return@LaunchedEffect
        }
        val nextKey = sportsLiveKeyAfterRemoval(shownKeys, itemKeys, key)
        val next = items.firstOrNull { it.listKey == nextKey }
        focusedCardKey = nextKey
        onSelectItem(next?.id)
        if (!listFocusedAtChange) return@LaunchedEffect
        if (next == null) {
            runCatching { activeTabFocusRequester.requestFocus() }
            return@LaunchedEffect
        }
        scrollToCard(next.listKey, items.indexOf(next))
        repeat(2) { withFrameNanos { } }
        runCatching { cardFocusRequester(next).requestFocus() }
    }

    // Rows that arrive while the list has no focus (a slower addon's games) land above the first row shown:
    // the list keeps its top, so the LIVE group stays in view instead of anchoring on the old first row.
    LaunchedEffect(itemKeys) {
        if (scoreboard && !listHasFocus && !paneHasFocus && focusedCardKey == null && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
    }

    // Only a real tab or filter change scrolls to the top; the saved value survives navigation.
    LaunchedEffect(filterKey) {
        if (filterKey == listedFilterKey) return@LaunchedEffect
        listedFilterKey = filterKey
        // A stopped mini player's game is the stage's fallback only on the list it was stopped on (F23).
        lastMiniKey = null
        // A follow refocus still pending means the change came from the unfollow itself (it cleared
        // "★ My teams"), not from a chip, so focus goes to the new list's first card.
        val refocus = followedCardKey != null
        followedCardKey = null
        // The new list starts at its first card: nothing restores the old list's card or scroll.
        focusedCardKey = null
        listState.scrollToItem(0)
        if (refocus) {
            repeat(2) { withFrameNanos { } }
            runCatching { selectedCardFocusRequester?.requestFocus() }
        }
    }

    // The list's actions (#115, #143): set as the section composes, read when a row is pressed or focused, so the rows'
    // own lambdas stay the same across focus moves and score polls.
    listActions.onClick = { item -> cardClick(item) }
    listActions.onLongClick = { item -> cardLongClick(item) }
    listActions.onFocus = { item -> cardFocused(item) }
    listActions.onListFocus = { focused ->
        listHasFocus = focused
        if (!focused) onCardFocus(null)
    }
    listActions.onJump = { target ->
        items.getOrNull(target)?.let { targetItem ->
            liveNowScope.launch {
                scrollToCard(targetItem.listKey, target, onlyIfHidden = false)
                withFrameNanos { }
                runCatching { cardFocusRequester(targetItem).requestFocus() }
            }
        }
    }
    listActions.onOpenBrowse = openChannelBrowse
    listActions.onShowAllSports = { onSelectFilter(SportsLiveUiState.ALL_SPORTS_FILTER) }
    // The add-sport card: Add says so in a toast.
    val addSportName = uiState.addSportPrompt?.let { mySportLabel(it) }
    val addedText = addSportName?.let { stringResource(R.string.sports_live_add_sport_added, it) }
    listActions.onAddSport = {
        onAddSport()
        addedText?.let { SportsLiveToasts.show(SportsLiveToastKind.INFO, it) }
    }
    listActions.onDeclineSport = onDeclineSport
    listActions.onOpenMoreLive = {
        focusMoreLiveView(open = true)
        onOpenMoreLive()
    }
    listActions.onOpenLeagueStreams = {
        moreLiveFocusKey = uiState.leagueStreams.firstOrNull()?.streamKey
        focusMoreLiveView(open = true)
        onOpenMoreLive()
    }
    // "N new" (live.25 M): OK adds the games that waited; focus goes to the list's first row, as the line leaves.
    listActions.onShowNewRows = {
        focusMoreLiveView(open = false)
        onShowNewRows()
    }
    val currentSelectedFilterEmpty by rememberUpdatedState(uiState.selectedFilterEmpty)
    val currentOnPreviewKey by rememberUpdatedState(onPreviewKey)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SportsLiveTokens.Colors.Background)
            // #79: a selected filter whose games have gone stays shown until the user moves; the first key
            // falls back to All (the filter control keeps focus).
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN) {
                    currentOnPreviewKey()
                    if (currentSelectedFilterEmpty) onUserMoved()
                }
                false
            }
            .padding(
                start = SportsLiveTokens.Size.SafeStart,
                // live.20 (the user's TV photos): the tab labels sit on the 5 % safe line, not below it.
                top = SportsLiveTokens.Size.HeaderTop,
                end = SportsLiveTokens.Size.SafeEnd,
                bottom = SportsLiveTokens.Size.SafeBottom
            )
    ) {
        // #551: OK on a tab whose state is still being built stays on the tab, never in the old tab's list.
        // Review F2: on Results, its first stop (Results has no list card of its own).
        val openList: () -> Unit = {
            tabSwitch.okTarget(resultsTop = resultsTopFocusRequester, listEntry = entryCardFocusRequester)
                ?.let { target -> runCatching { target.requestFocus() } }
        }
        val miniPlayer = SportsLiveMiniPlayers.controller
        val miniState by miniPlayer.state.collectAsStateWithLifecycle()
        val nowPlaying = (miniState as? SportsLiveMiniState.Playing)?.item
        // The stage's header with the mini player docked (#157): Selected, or merged on its own game, where Watch expands it.
        val stageHeader = sportsLiveStageHeader(nowPlaying?.listKey, selected?.listKey)
        val stageWatch: () -> Unit = {
            if (stageHeader == SportsLiveStageHeader.MERGED) miniPlayer.requestExpand() else selected?.let(openCard)
        }
        val miniDock = rememberSportsLiveMiniDock()
        val miniDocked = nowPlaying != null && miniDock is SportsLiveMiniDock.Docked
        // #170: Up from the docked mini player goes to the header controls over the stage.
        SideEffect { SportsLiveMiniFocus.up = controlsFocusRequester.takeIf { miniDocked } }
        DisposableEffect(Unit) {
            onDispose {
                SportsLiveMiniFocus.up = null
                SportsLiveMiniFocus.back = null
            }
        }
        // A card that goes away (idle timeout, profile switch) while focused hands focus to the active tab.
        var nowPlayingHasFocus by remember { mutableStateOf(false) }
        LaunchedEffect(nowPlaying == null) {
            if (nowPlaying != null || !nowPlayingHasFocus) return@LaunchedEffect
            nowPlayingHasFocus = false
            withFrameNanos { }
            runCatching { activeTabFocusRequester.requestFocus() }
        }
        // On the Scoreboard the Live Now / Channels stage shows (V2).
        val stageShown = scoreboard && !showingResults && uiState.selectedTab != SportsLiveTab.REPLAYS && selected != null && boardRowOf[selected.listKey] != null
        // The stage column is drawn (#170): Live now, Channels, Upcoming and Replays with a selected row.
        val stageColumnShown = !showingResults && selected != null && boardRowOf[selected.listKey] != null && (scoreboard || agenda != null)
        // F23: Back on the docked mini player stops it and gives focus back to the stage's Watch it was reached from.
        SideEffect { SportsLiveMiniFocus.back = watchFocusRequester.takeIf { miniDocked && stageColumnShown } }
        // Docked in a stage (every tab's, #157) the mini player needs no card; only in the corner (a tab with no
        // stage, after the hold) does it show, so a tab switch never flashes it.
        if (nowPlaying != null && miniDock == SportsLiveMiniDock.Corner) {
            SportsLiveNowPlayingCard(
                name = nowPlaying.displayName,
                onExpand = { miniPlayer.requestExpand() },
                onStop = {
                    runCatching { activeTabFocusRequester.requestFocus() }
                    miniPlayer.stop(SportsLiveMiniStop.USER_STOP)
                },
                modifier = Modifier
                    .padding(bottom = NuvioTheme.spacing.xs)
                    // Losing focus because the card is being removed keeps the flag.
                    .onFocusChanged { if (it.hasFocus || miniPlayer.isActive) nowPlayingHasFocus = it.hasFocus }
            )
        }
        SportsLiveHeader(
            tabs = shownTabs,
            selectedTab = sportsLiveActiveTab(chosenTab, shownTabs),
            tabFocusRequesters = tabFocusRequesters,
            // Review F1: while pending Down stays (Cancel), never a free search onto the docked mini player.
            downFocusRequester = tabSwitch.downTarget(
                cancel = FocusRequester.Cancel,
                resultsTop = resultsTopFocusRequester,
                contentEntry = contentEntryFocusRequester
            ),
            onSelectTab = { tab ->
                // TV QA BUG8 / Q12: focus on the tab row shows the list's own first game (or the mini player's), never
                // the strip card or row focused last, whose stage (a Remind me) was one stray OK from a toggle.
                stripStageKey = null
                if (tab == uiState.selectedTab) focusedCardKey = null
                onSelectTab(tab)
            },
            onOpenTab = openList,
            // Review F4: the previous tab's filter, day and "Updated" line leave with it; the chosen tab's come with its state.
            filterOptions = filterOptions.takeUnless { tabSwitch.pending },
            filterFocusRequester = filterFocusRequester,
            selectedFilter = uiState.selectedFilter,
            onSelectFilter = onSelectFilter,
            filterDropdown = filterDropdown,
            date = resultsDate.takeUnless { tabSwitch.pending },
            dateFocusRequester = resultsDateFocusRequester,
            sourceBadge = sourceBadge,
            controlsFocusRequester = controlsFocusRequester,
            controlsDownFocusRequester = when {
                tabSwitch.pending -> FocusRequester.Cancel
                showingResults -> resultsStageFocusRequester.takeIf { resultsStageShown }
                stageColumnShown -> watchFocusRequester
                else -> null
            },
            onShowFailures = { failuresOpen = true },
            // "N new" (Q5) is the list's first line (live.25 M), never on Refresh.
            onRefresh = {
                // A refresh asked for shows its result as it lands, until the user moves into the list again.
                onBrowsing(false)
                userRefresh()
            },
            modifier = Modifier.onFocusChanged { if (it.hasFocus) followedCardKey = null },
            updatedAtMs = uiState.staleListAtMs.takeIf { !showingResults && !tabSwitch.pending }
        )
        // #551: the chosen tab's state is still being built: loading rows at once, never the old tab's content.
        if (tabSwitch.pending) {
            // Review F6: at the content's own top gap, where the rows will be.
            SportsLiveSkeletonRows(modifier = Modifier.padding(top = SportsLiveTokens.Size.HeaderBottomGap))
            return@Column
        }
        if (showingResults) {
            SportsLiveResultsView(
                state = results,
                tabFocusRequester = activeTabFocusRequester,
                headerFocusRequester = aboveContentFocusRequester,
                topFocusRequester = resultsTopFocusRequester,
                controlsFocusRequester = controlsFocusRequester,
                stageFocusRequester = resultsStageFocusRequester,
                onStageShown = { resultsStageShown = it },
                onSelectDay = onSelectResultsDay,
                // Today's "N games live now →": the Live Now tab, focus on its list once drawn (#170's columns).
                onOpenLiveNow = {
                    // Never focus the Live Now tab straight away: until the header recomposes, the tab row's
                    // onEnter still sends focus to the Results tab, which selects Results again (the line then
                    // seemed to do nothing). The move waits for the new tab, below.
                    onSelectTab(SportsLiveTab.LIVE_NOW)
                    // No card to return to: the list's first row takes focus, not the card it last had.
                    focusedCardKey = null
                    focusLiveNowList = true
                },
                onExpandGroup = onExpandResultsGroup,
                onRowFocus = onResultFocus,
                onOpen = { row -> onOpenResult(row, null) },
                actions = resultsActions,
                onWatchReplay = { row, replay ->
                    onWatchReplay(replay, resultsReplayTitle(row))
                },
                isFollowed = { row, side ->
                    TeamFollows.followersOf(followedTeams, row.event, if (side == ScoreSide.HOME) row.event.home else row.event.away).isNotEmpty()
                },
                onToggleFollow = onToggleResultFollow,
                onOpenTeam = { ref -> onOpenTeam(SportsLiveTeamRequest(ref)) },
                liveGames = uiState.liveGameCount,
                onEditMySports = onEditMySports,
                onSaveForLater = onSaveForLater,
                onReport = onReport,
                modifier = Modifier.padding(top = SportsLiveTokens.Size.HeaderBottomGap)
            )
            return@Column
        }
        // With the stage shown the row and the strip sit at the top of the list's column (the stage keeps its place).
        if (!stageShown && !staleLiveNow) ResumeRow(Modifier.padding(top = NuvioTheme.spacing.sm))
        if (catchUpShown && !stageShown && !staleLiveNow) {
            YourTeamsStrip(stageShown = false, modifier = Modifier.padding(top = NuvioTheme.spacing.sm))
        }
        Spacer(modifier = Modifier.height(SportsLiveTokens.Size.HeaderBottomGap))
        if (channelBarShown && channelBrowse != null) {
            SportsLiveChannelBrowseBar(
                browse = channelBrowse,
                summary = channelSummary,
                shownCount = items.size,
                firstFocus = channelBarFocusRequester,
                upFocus = activeTabFocusRequester,
                downFocus = entryCardFocusRequester,
                onCountries = { countriesOpen = true },
                onKind = { kind ->
                    channelFocusPending = true
                    channelActions.onBrowseKind(kind)
                },
                onFind = { findOpen = true },
                modifier = Modifier.onFocusChanged { channelBarHasFocus = it.hasFocus }
            )
            if (!boardPending && items.isEmpty()) {
                Text(
                    text = if (channelBrowse.query.isBlank()) {
                        stringResource(R.string.sports_live_state_no_channels)
                    } else {
                        stringResource(R.string.sports_live_channels_no_match, channelBrowse.query.trim())
                    },
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                    color = SportsLiveTokens.Colors.TextMuted
                )
                return@Column
            }
        }

        // The board is being built (#71): nothing to draw for a moment, and never "nothing here". Before the section's
        // first board (live.26 TV, settled screens) its loading rows stay until the list shows, never a blank list area.
        if (boardPending && (uiState.visibleItems.isNotEmpty() || staleLiveNow)) {
            // #551 (review F6): loading rows go on from the tab switch's until the board lands, never a blank gap between.
            SportsLiveSkeletonRows()
            return@Column
        }
        if (selected == null || selectedCardFocusRequester == null) {
            // One empty card (#134) that always offers the next step.
            SportsLiveEmptyCard(
                empty = sportsLiveEmptyState(uiState, uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis()),
                nowMs = uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                reminders = reminders,
                onSelectTab = onSelectTab,
                onShowAll = {
                    // Live now has no All sports (user 2026-11-21): its More live view instead.
                    if (uiState.selectedTab == SportsLiveTab.LIVE_NOW && uiState.moreLive.isNotEmpty()) {
                        focusMoreLiveView(open = true)
                        onOpenMoreLive()
                    } else {
                        onSelectFilter(if (uiState.selectedFilter == null && uiState.mySportsScoped) SportsLiveUiState.ALL_SPORTS_FILTER else null)
                    }
                },
                onRetry = onRefresh,
                onOpenAddons = onOpenAddons,
                onToggleReminder = onToggleReminder,
                primaryModifier = Modifier
                    .focusRequester(emptyStateFocusRequester)
                    .focusProperties { up = aboveListFocusRequester }
            )
            return@Column
        }

        val selectedPreview = preview?.takeIf { it.item.listKey == selected.listKey }
        val selectedRow = boardRowOf[selected.listKey]
        val agendaRow = selectedRow
        if (uiState.selectedTab == SportsLiveTab.REPLAYS && agenda != null && selectedRow != null) {
            // V2 Replays (P4, #90): by day under sticky headers, spoiler-free rows, and the fixed stage.
            // A strict ESPN game names the teams as ESPN does, with its logos and league (never its score).
            val replayRowOf: (ScoreboardRow) -> ScoreboardRow = { row ->
                replayMatches[row.item.streamKey]?.let { event -> row.copy(art = GameArt.ofEvent(event, records = false), twoSided = true) } ?: row
            }
            val replayTitleOf: (ScoreboardRow) -> String = { row -> agendaStageTitleText(replayRowOf(row), context) }
            fun replayJump(target: Int) {
                val item = agenda.games.getOrNull(target)?.row?.item ?: return
                liveNowScope.launch {
                    val listIndex = agenda.listIndexOf(target)
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == listIndex }) listState.scrollToItem(listIndex)
                    withFrameNanos { }
                    runCatching { cardFocusRequester(item).requestFocus() }
                }
            }
            val watchReplay: (SportsLiveItem) -> Unit = { item ->
                // A team folder lists its videos on the detail page; a replay plays at once, spoiler-safe.
                if (item.apiType == "series") onOpenDetail(item) else onWatchReplay(item, replayTitleOf(boardRowOf[item.listKey] ?: selectedRow))
            }
            // The row with the stage's bar and OK's action, read outside the list (#143): a focus move in the list leaves
            // its rows alone.
            val replayStageKey = selected.listKey.takeIf { paneHasFocus }
            val currentWatchReplay by rememberUpdatedState(watchReplay)
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(SportsLiveTokens.Size.ListWidth + LIST_FOCUS_ROOM * 2)
                        .offset(x = -LIST_FOCUS_ROOM)
                        .fillMaxHeight()
                ) {
                    key(filterKey) {
                        SportsLiveKeepFromEdge(margin = LIST_EDGE_KEEP) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .sportsLiveFadingEdges(listState, LIST_FADE, top = false)
                                    .onFocusChanged {
                                        listHasFocus = it.hasFocus
                                        if (!it.hasFocus) onCardFocus(null)
                                    }
                                    .focusRestorer(entryCardFocusRequester ?: selectedCardFocusRequester)
                                    .dpadRepeatThrottle(),
                                contentPadding = PaddingValues(horizontal = LIST_FOCUS_ROOM, vertical = LIST_FOCUS_ROOM),
                                verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap)
                            ) {
                                agenda.entries.forEach { entry ->
                                    when (entry) {
                                        is AgendaEntry.Day -> stickyHeader(key = "day_${entry.day}") {
                                            SportsLiveAgendaDayHeader(agenda.days[entry.day])
                                        }
                                        is AgendaEntry.Game -> {
                                            val gameIndex = entry.game
                                            val row = replayRowOf(agenda.games[gameIndex].row)
                                            val item = row.item
                                            item(key = item.listKey) {
                                                SportsLiveScoreboardRow(
                                                    row = row,
                                                    selected = item.listKey == replayStageKey,
                                                    onClick = { currentWatchReplay(item) },
                                                    onLongClick = { cardLongClick(item) },
                                                    onFocus = { cardFocused(item) },
                                                    menuOpen = item.listKey == menuCardKey,
                                                    agenda = AgendaRowSide(bell = AgendaBell.NONE, trailing = replayTimeText(item)),
                                                    modifier = Modifier
                                                        .focusRequester(cardFocusRequester(item))
                                                        .focusProperties {
                                                            right = watchFocusRequester
                                                            if (gameIndex == 0) up = aboveListFocusRequester
                                                        }
                                                        .onPreviewKeyEvent { event ->
                                                            if (event.nativeKeyEvent.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                                            // CH+ / CH− a day, as on Upcoming; ← → are left alone (→ the stage).
                                                            val key = agendaKeyOf(event.nativeKeyEvent.keyCode)
                                                                ?.takeIf { it == AgendaKey.DAY_BACK || it == AgendaKey.DAY_FORWARD } ?: return@onPreviewKeyEvent false
                                                            agenda.target(gameIndex, key)?.let(::replayJump)
                                                            true
                                                        }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(SportsLiveTokens.Size.StageGap - LIST_FOCUS_ROOM * 2))
                val stageRow = replayRowOf(selectedRow)
                SportsLiveReplayStage(
                    row = stageRow,
                    title = replayTitleOf(selectedRow),
                    nowMs = uiState.nowMs,
                    day = agenda.dayOf(selectedRow.item),
                    onWatch = { watchReplay(selected) },
                    onMore = { menuCardKey = selected.listKey },
                    modifier = Modifier
                        .padding(top = LIST_FOCUS_ROOM)
                        .onFocusChanged { paneHasFocus = it.hasFocus }
                        .sportsLiveStageColumn(controlsFocusRequester, SportsLiveMiniFocus.requester.takeIf { miniDocked }),
                    watchModifier = Modifier
                        .focusRequester(watchFocusRequester)
                        .focusProperties {
                            left = entryCardFocusRequester ?: selectedCardFocusRequester
                            // Up reaches the docked mini player (#157), whose Back stops it.
                            if (miniDocked) up = SportsLiveMiniFocus.requester
                        },
                    miniPlaying = nowPlaying != null
                )
            }
            return@Column
        }
        if (agenda != null && agendaRow != null) {
            // V2 Upcoming (#132, P3): the Agenda (sticky day headers, time-slot headers) and the fixed 360 dp stage.
            // OK on a row does the stage's primary: Remind me while the start is over 15 min away, else Watch.
            fun agendaOk(item: SportsLiveItem, row: ScoreboardRow) {
                if (upcomingStageButtons(item, agendaStartOf(row), uiState.nowMs).first() == UpcomingStageButton.REMIND) {
                    onToggleReminder(item)
                } else {
                    cardClick(item)
                }
            }
            // ⏪ ⏩ a time slot, CH+ / CH− a day: focus moves to that slot's or day's first game, scrolled in first.
            fun agendaJump(target: Int) {
                val game = agenda.games.getOrNull(target) ?: return
                val item = game.row.item
                liveNowScope.launch {
                    val listIndex = agenda.listIndexOf(target)
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == listIndex }) listState.scrollToItem(listIndex)
                    withFrameNanos { }
                    runCatching { (if (game.pick) pickFocusRequester(item) else cardFocusRequester(item)).requestFocus() }
                }
            }
            // The stage shows game [target] (a day tab or Earlier / Later, research 3): its row scrolled in, focus kept.
            fun agendaShow(target: Int) {
                val item = agenda.games.getOrNull(target)?.row?.item ?: return
                focusedCardKey = item.listKey
                onSelectItem(item.id)
                liveNowScope.launch {
                    val listIndex = agenda.listIndexOf(target)
                    // A day opens under its own header; a slot only scrolls when its game is off screen.
                    if (agenda.firstGameOf(agenda.games[target].day) == target) {
                        listState.scrollToItem(listIndex - 1)
                    } else if (listState.layoutInfo.visibleItemsInfo.none { it.index == listIndex }) {
                        listState.scrollToItem(listIndex)
                    }
                }
            }
            // live.24: a later day is sorted when the viewer goes to it (its tab, Later ›, or the last sorted day's games);
            // once its games arrive the stage shows its first one, focus staying where it is.
            val nextPendingDate = remember(agenda) { agenda.days.firstOrNull { it.pending }?.date }
            val lastSortedDay = remember(agenda) {
                nextPendingDate?.let { next -> agenda.days.indexOfLast { !it.pending && it.date != null && it.date < next } } ?: -1
            }
            LaunchedEffect(agenda, awaitedAgendaDate) {
                val date = awaitedAgendaDate ?: return@LaunchedEffect
                val day = agenda.days.indexOfFirst { it.date == date && !it.pending }
                if (day < 0) return@LaunchedEffect
                awaitedAgendaDate = null
                agenda.firstGameOf(day)?.let(::agendaShow)
            }
            // The row with the stage's bar, read outside the list (#143): a focus move in the list leaves its rows alone.
            val agendaStageKey = selected.listKey.takeIf { paneHasFocus || dayBarHasFocus }
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(SportsLiveTokens.Size.ListWidth + LIST_FOCUS_ROOM * 2)
                        .offset(x = -LIST_FOCUS_ROOM)
                        .fillMaxHeight()
                ) {
                    SportsLiveAgendaDayBar(
                        days = agenda.days,
                        currentDay = currentAgendaDay,
                        canEarlier = currentAgendaGame?.let { agenda.timeSlotJump(it, forward = false) } != null,
                        canLater = currentAgendaGame?.let { agenda.timeSlotJump(it, forward = true) } != null || nextPendingDate != null,
                        dayFocusRequester = ::dayRequester,
                        upFocusRequester = aboveContentFocusRequester,
                        downFocusRequester = entryCardFocusRequester,
                        // Selection follows focus (TV tab rows); the day already shown keeps its game in view.
                        onDayFocused = { day ->
                            val tab = agenda.days.getOrNull(day)
                            // live.24: a day not sorted yet is sorted now; its first game shows once it arrives.
                            awaitedAgendaDate = if (tab != null && tab.pending) tab.date else null
                            tab?.date?.let(onUpcomingDay)
                            if (day != currentAgendaDay) agenda.firstGameOf(day)?.let(::agendaShow)
                        },
                        onDayOk = { day ->
                            val target = if (day == currentAgendaDay) currentAgendaGame else agenda.firstGameOf(day)
                            target?.let(::agendaJump)
                        },
                        onStep = { later ->
                            val target = currentAgendaGame?.let { agenda.timeSlotJump(it, forward = later) }
                            val targetDay = target?.let { agenda.days.getOrNull(agenda.games[it].day) }
                            // live.24: Later past the last sorted day goes to the next day once it is sorted (not to Any time).
                            val shownDate = currentAgendaGame?.let { agenda.days.getOrNull(agenda.games[it].day)?.date }
                            val next = nextPendingDate?.takeIf {
                                later && shownDate != null && shownDate < it && (targetDay == null || targetDay.date == null || targetDay.date > it)
                            }
                            if (next != null) {
                                awaitedAgendaDate = next
                                onUpcomingDay(next)
                            } else {
                                target?.let(::agendaShow)
                            }
                        },
                        modifier = Modifier.onFocusChanged { dayBarHasFocus = it.hasFocus }
                    )
                    key(filterKey) {
                        SportsLiveKeepFromEdge(margin = LIST_EDGE_KEEP) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .sportsLiveFadingEdges(listState, LIST_FADE, top = false)
                                    .onFocusChanged {
                                        listHasFocus = it.hasFocus
                                        if (!it.hasFocus) onCardFocus(null)
                                    }
                                    .focusRestorer(entryCardFocusRequester ?: selectedCardFocusRequester)
                                    .dpadRepeatThrottle(),
                                contentPadding = PaddingValues(horizontal = LIST_FOCUS_ROOM, vertical = LIST_FOCUS_ROOM),
                                verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap)
                            ) {
                                agenda.entries.forEach { entry ->
                                    when (entry) {
                                        is AgendaEntry.Day -> stickyHeader(key = "day_${entry.day}") {
                                            SportsLiveAgendaDayHeader(agenda.days[entry.day])
                                        }
                                        is AgendaEntry.Game -> {
                                            val gameIndex = entry.game
                                            val game = agenda.games[gameIndex]
                                            val item = game.row.item
                                            item(key = if (game.pick) "pick|${item.listKey}" else item.listKey) {
                                                Column {
                                                    if (agenda.opensSlot(gameIndex)) {
                                                        SportsLiveAgendaSlotHeader(agenda.slots[game.slot], uiState.nowMs, day = agenda.days.getOrNull(game.day))
                                                    }
                                                    SportsLiveScoreboardRow(
                                                        row = game.row,
                                                        // The row the stage shows keeps its bar while focus is on the stage or the day tabs.
                                                        selected = item.listKey == agendaStageKey,
                                                        onClick = { agendaOk(item, game.row) },
                                                        onLongClick = { cardLongClick(item) },
                                                        onFocus = {
                                                            cardFocused(item)
                                                            // live.24: on the last sorted day, the next day is sorted ahead of the scroll.
                                                            if (game.day == lastSortedDay) nextPendingDate?.let(onUpcomingDay)
                                                        },
                                                        menuOpen = item.listKey == menuCardKey,
                                                        agenda = AgendaRowSide(
                                                            bell = agendaBellOf(remindable(item), reminders.isReminded(item)),
                                                            // A Games to watch row sits under no time header (P7): it says its own start.
                                                            trailing = if (game.pick) agendaStartOf(game.row)?.let { agendaTimeText(it) } else null,
                                                            bigGame = !game.pick && game.row.bigGame != null
                                                        ),
                                                        watching = item.listKey == nowPlaying?.listKey,
                                                        ready = rowReadyOf(item),
                                                        modifier = Modifier
                                                            .focusRequester(if (game.pick) pickFocusRequester(item) else cardFocusRequester(item))
                                                            .focusProperties {
                                                                // → enters the stage from any row (#134), as on Live Now; Hold OK opens More….
                                                                right = watchFocusRequester
                                                                // ↑ from the first game: the day tabs (research 3).
                                                                if (gameIndex == 0) up = dayBarFocusRequester ?: aboveListFocusRequester
                                                            }
                                                            .onPreviewKeyEvent { event ->
                                                                if (event.nativeKeyEvent.action != AndroidKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                                                val key = agendaKeyOf(event.nativeKeyEvent.keyCode) ?: return@onPreviewKeyEvent false
                                                                val target = agenda.target(gameIndex, key)
                                                                if (target != null) agendaJump(target)
                                                                // A day or slot key at either end does nothing (media keys never move focus).
                                                                true
                                                            }
                                                    )
                                                    // A Games to watch row (#137): why, under it.
                                                    if (game.pick) game.row.bigGame?.let { SportsLiveAgendaReasonLine(it) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(SportsLiveTokens.Size.StageGap - LIST_FOCUS_ROOM * 2))
                SportsLiveUpcomingStage(
                    row = agendaRow,
                    nowMs = uiState.nowMs,
                    reminded = remindedCard(selected),
                    preview = if (selectedPreview != null) {
                        { SportsLivePreviewVideo(previewPlayer) }
                    } else {
                        null
                    },
                    previewShowing = selectedPreview?.rendering == true,
                    miniInStage = nowPlaying != null,
                    noStream = noStreamKey == selected.listKey,
                    ready = readyOf(selected),
                    onRemind = { onToggleReminder(selected) },
                    onWatch = stageWatch,
                    onMore = { menuCardKey = selected.listKey },
                    modifier = Modifier
                        .padding(top = LIST_FOCUS_ROOM)
                        .onFocusChanged { paneHasFocus = it.hasFocus }
                        .sportsLiveStageColumn(controlsFocusRequester, SportsLiveMiniFocus.requester.takeIf { miniDocked }),
                    primaryModifier = Modifier
                        .focusRequester(watchFocusRequester)
                        .focusProperties {
                            left = entryCardFocusRequester ?: selectedCardFocusRequester
                            // Up reaches the docked mini player (#157), whose Back stops it.
                            if (miniDocked) up = SportsLiveMiniFocus.requester
                        },
                    header = stageHeader
                )
            }
            return@Column
        }

        if (scoreboard && selectedRow != null) {
            // V2 Live Now (#132): the Scoreboard list (400 dp, faded edges) and the fixed 360 dp stage.
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(SportsLiveTokens.Size.ListWidth + LIST_FOCUS_ROOM * 2)
                        .offset(x = -LIST_FOCUS_ROOM)
                        .fillMaxHeight()
                ) {
                    ResumeRow(Modifier.padding(start = LIST_FOCUS_ROOM, end = LIST_FOCUS_ROOM, bottom = NuvioTheme.spacing.sm))
                    if (catchUpShown) {
                        // The strip keeps its own room for the focus ring (BUG10): its cards line up with the rows.
                        YourTeamsStrip(stageShown = true, modifier = Modifier.padding(start = LIST_FOCUS_ROOM - YOUR_TEAMS_FOCUS_ROOM, bottom = NuvioTheme.spacing.xs))
                    }
                    // Channels (P4): one list, under a header per region while more than one region shows.
                    val channelsTab = uiState.selectedTab == SportsLiveTab.CHANNELS
                    // What the list shows, once per board, tab and filter (#115).
                    val listModel = remember(
                        shownBoard, channelsTab, channelBrowse, uiState.selectedFilter, uiState.hiddenByMySports, otherRegionLabel, channelLetters,
                        uiState.moreLive, moreLiveShown, addSportName, uiState.newLiveRows, uiState.newLiveFollowedTeam,
                        leagueLineCount, leagueLineSport
                    ) {
                        val liveNowList = uiState.selectedTab == SportsLiveTab.LIVE_NOW && !moreLiveShown
                        val rows = shownBoard?.rows.orEmpty()
                        val sectionCounts = rows.mapNotNull { it.section }.groupingBy { it }.eachCount()
                        SportsLiveListModel(
                            items = items,
                            rowOf = boardRowOf,
                            channelsTab = channelsTab,
                            groupCounts = sportsLiveGroupCounts(rows),
                            sectionCounts = sectionCounts,
                            // Phase 1: on the tab's own view with no favorite listed, the Favorites heading and its hint lead.
                            favoritesHint = channelBrowse == null && uiState.selectedFilter == null &&
                                SportsLiveChannelFavorites.FAVORITES !in sectionCounts,
                            otherRegionLabel = otherRegionLabel,
                            channelEntries = channelSummary?.takeIf { channelsTab && channelBrowse == null && uiState.selectedFilter == null && !it.fallback },
                            hiddenByMySports = if (channelsTab) 0 else uiState.hiddenByMySports,
                            channelLetters = channelLetters,
                            moreLive = if (channelsTab) emptyList() else SportsLiveMoreLive.summary(uiState.moreLive),
                            moreLiveOpen = moreLiveShown,
                            addSportLabel = addSportName.takeIf { !channelsTab && !moreLiveShown },
                            newRows = if (liveNowList) uiState.newLiveRows else 0,
                            newRowsTeam = uiState.newLiveFollowedTeam,
                            // live.29 step 6: probably-live rows ESPN confirmed in their place (graduation), until a fresh order.
                            confirmedRows = if (liveNowList) SportsLiveTruthLiveNow.confirmedInPlace(shownBoard?.rows) else 0,
                            // live.29 step 6b (D6, #578): "Other streams for your sports · N ›" under the on-now lanes.
                            leagueStreams = if (liveNowList) leagueLineCount else 0,
                            leagueStreamsSport = leagueLineSport
                        )
                    }
                    // The rows' marks (#143): equal from one D-pad move to the next while the list holds focus.
                    // Never on Channels (live.24): no channel is reminded or Ready, and thousands of rows would be walked on
                    // the main thread at every clock tick.
                    val remindedKeys = remember(items, reminders, uiState.nowMs, channelsTab) {
                        if (channelsTab) emptySet() else items.asSequence().filter { remindedCard(it) }.map { it.listKey }.toSet()
                    }
                    val readyKeys = remember(items, rowReadyOf, uiState.nowMs, channelsTab) {
                        if (channelsTab) emptySet() else items.asSequence().filter(rowReadyOf).map { it.listKey }.toSet()
                    }
                    val rowMarks = SportsLiveRowMarks(
                        stageKey = selected.listKey.takeIf { paneHasFocus && stripStageKey == null },
                        menuKey = menuCardKey,
                        watchingKey = nowPlaying?.listKey,
                        reminded = remindedKeys,
                        replays = replayKeys,
                        ready = readyKeys
                    )
                    val railLetters = channelLetters?.takeIf { listHasFocus }?.let { letters ->
                        SportsLiveChannelList.around(letters, items.indexOfFirst { it.listKey == focusedCardKey })
                    }
                    // Recreated per tab and filter, so its focus restorer never brings back another list's card.
                    key(filterKey) {
                        SportsLiveKeepFromEdge(margin = LIST_EDGE_KEEP) {
                            SportsLiveBoardList(
                                model = listModel,
                                marks = rowMarks,
                                actions = listActions,
                                listState = listState,
                                restoreFocusRequester = entryCardFocusRequester ?: selectedCardFocusRequester,
                                upFocusRequester = aboveListFocusRequester,
                                stageFocusRequester = watchFocusRequester,
                                railLetters = railLetters,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(SportsLiveTokens.Size.StageGap - LIST_FOCUS_ROOM * 2))
                // The stage follows the strip (#155): a later-today card shows Upcoming's stage, a replay Watch replay.
                val stripCardFocusRequester = stripStageKey?.takeIf { key -> yourTeams.any { it.key == key } }?.let(stripRequesterOf)
                val stripStageModifier = Modifier
                    .focusRequester(watchFocusRequester)
                    .focusProperties {
                        stripCardFocusRequester?.let { left = it }
                        if (miniDocked) up = SportsLiveMiniFocus.requester
                    }
                when (val stage = stripStage) {
                    is YourTeamsStage.Upcoming -> SportsLiveUpcomingStage(
                        row = stage.row,
                        nowMs = uiState.nowMs,
                        reminded = remindedCard(stage.row.item),
                        preview = null,
                        previewShowing = false,
                        miniInStage = nowPlaying != null,
                        noStream = false,
                        ready = readyOf(stage.row.item),
                        onRemind = { onToggleReminder(stage.row.item) },
                        onWatch = { open(stage.row.item) },
                        onMore = { menuCardKey = stage.row.item.listKey },
                        modifier = Modifier
                            .padding(top = LIST_FOCUS_ROOM)
                            .onFocusChanged { paneHasFocus = it.hasFocus }
                            .sportsLiveStageColumn(controlsFocusRequester, SportsLiveMiniFocus.requester.takeIf { miniDocked }),
                        primaryModifier = stripStageModifier,
                        header = sportsLiveStageHeader(nowPlaying?.listKey, stage.row.item.listKey)
                    )
                    is YourTeamsStage.Replay -> SportsLiveReplayStage(
                        row = YourTeams.replayStageRow(stage.item),
                        title = catchUpMatchup(stage.item),
                        nowMs = uiState.nowMs,
                        onWatch = { onPlayCatchUp(stage.item) },
                        watchLabel = replayResumeText(replayResume[stage.item.key]),
                        onMore = { catchUpMenuKey = stage.item.key },
                        modifier = Modifier
                            .padding(top = LIST_FOCUS_ROOM)
                            .onFocusChanged { paneHasFocus = it.hasFocus }
                            .sportsLiveStageColumn(controlsFocusRequester, SportsLiveMiniFocus.requester.takeIf { miniDocked }),
                        watchModifier = stripStageModifier,
                        miniPlaying = nowPlaying != null,
                        whenText = catchUpReplayWhen(stage.item, uiState.nowMs)
                    )
                    else -> SportsLiveStage(
                        row = selectedRow,
                        details = detailsOf(selected),
                        situation = situationOf(selected),
                        preview = if (selectedPreview != null) {
                            { SportsLivePreviewVideo(previewPlayer) }
                        } else {
                            null
                        },
                        previewShowing = selectedPreview?.rendering == true,
                        miniInStage = nowPlaying != null,
                        noStream = noStreamKey == selected.listKey,
                        onWatch = stageWatch,
                        onMore = { menuCardKey = selected.listKey },
                        facts = sportsLiveStageFacts(
                            selectedRow,
                            readyOf(selected),
                            uiState.nowMs,
                            // #621 F1/F3: a copy of the game playing is it (as OK on it and the strip), and a masked score says why.
                            watching = nowPlaying != null && SportsLivePlayingGame.isSameGame(selected, nowPlaying),
                            scoreWithheld = scoreWithheldOf(selectedRow)
                        ),
                        modifier = Modifier
                            .padding(top = LIST_FOCUS_ROOM)
                            .onFocusChanged { paneHasFocus = it.hasFocus }
                            .sportsLiveStageColumn(controlsFocusRequester, SportsLiveMiniFocus.requester.takeIf { miniDocked }),
                        watchModifier = Modifier
                            .focusRequester(watchFocusRequester)
                            .focusProperties {
                                left = stripCardFocusRequester ?: entryCardFocusRequester ?: selectedCardFocusRequester
                                // Up reaches the docked mini player (#157), whose Back stops it.
                                if (miniDocked) up = SportsLiveMiniFocus.requester
                            },
                        header = stageHeader
                    )
                }
            }
            return@Column
        }
    }
}

private const val FOLLOW_REFOCUS_WINDOW_MS = 1_500L

private const val RETURN_FOCUS_FRAMES = 10

/** How long Back's return waits for the strip card it left from to be listed again (BUG9). */
private const val STRIP_RETURN_WAIT_MS = 3_000L

/** How long Results' "N games live now" keeps focus on Live now's first row while its board settles. */
private const val LIVE_NOW_FOCUS_MS = 3_000L
private const val LIVE_NOW_SCROLL_MS = 300L

/** More live / All sports picked from the menu: focus must stay on its first row this many frames (of at most the second number). */
private const val MORE_LIVE_FOCUS_STEADY_FRAMES = 5
private const val MORE_LIVE_FOCUS_MAX_FRAMES = 45

/** On return to Live Now the list shows its top while the row returned to is among this many first rows. */
private const val RETURN_ROWS_ON_SCREEN = 4

/** The Your teams strip's own room round its cards ([SportsLiveYourTeamsStrip]'s FOCUS_ROOM). */
private val YOUR_TEAMS_FOCUS_ROOM = 4.dp

/** Room round the list's rows for the focus ring and lift, so neither is clipped. */
internal val LIST_FOCUS_ROOM = 8.dp

/** The list's scroll edges fade over 80 px (V2) instead of a hard cut. */
internal val LIST_FADE = 40.dp

/** Focus keeps about two rows from the list's top and bottom edges (V2). */
private val LIST_EDGE_KEEP = 100.dp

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
