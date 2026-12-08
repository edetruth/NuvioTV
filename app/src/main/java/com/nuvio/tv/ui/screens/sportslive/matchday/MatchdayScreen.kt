package com.nuvio.tv.ui.screens.sportslive.matchday

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.PublishSportsLiveBoardScores
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.spoilerStamp
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayHost
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveScoresViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapTarget
import com.nuvio.tv.ui.screens.sportslive.mayDrawUnder
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlacement
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.rememberGameStatusStrings
import com.nuvio.tv.ui.screens.sportslive.rememberSportsLiveScoreFeed
import com.nuvio.tv.ui.screens.sportslive.sectionTrackedCards
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButton
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButtonRole
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import com.nuvio.tv.ui.screens.sportslive.agendaTimeText

/**
 * The Matchday look of Live Now (M3-B, #262): a header, a poster stage for the top confirmed game and shelves of game cards.
 * Built on the shared view models, so it has the section's own engine ([SportsLiveMatchdayFace]'s contract items 1-9). M3-B
 * draws the games and plays; M3-C adds the states, focus restore and Full guide, and switches the preview on.
 *
 * Until the first key press every board lays out afresh (#986: a cold open with slow scores still gets its stage); from then
 * on the layout is held, so no card leaves a shelf under focus and a status changes in place.
 */
@Composable
internal fun MatchdayScreen(
    onPlay: (SportsLiveItem, Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    onOpenAddons: () -> Unit,
    /** Opens today's screen (M3-C wires it); null draws no Full guide button. */
    onFullGuide: (() -> Unit)? = null,
    viewModel: SportsLiveViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    scoresViewModel: SportsLiveScoresViewModel = hiltViewModel()
) {
    val uiState by viewModel.screenState.collectAsStateWithLifecycle()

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

    // Contract 7: Live now's own board must build (only the steps that differ, so Back from the player changes nothing).
    LaunchedEffect(uiState.selectedTab, uiState.selectedFilter, uiState.moreLiveOpen) {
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

    // Contract 3: the play host, and the zap session before the player opens, so Back starts the mini player.
    SportsLivePlayHost(
        playViewModel = playViewModel,
        onOpenStreamScreen = { item, manual ->
            viewModel.startZapSession(item)
            onPlay(item, manual)
        },
        onPlayTarget = { target ->
            viewModel.startZapSession(target)
            onPlayTarget(target)
        }
    )

    val guard = remember { MatchdayPlayGuard() }
    val play: (SportsLiveItem) -> Unit = { item ->
        if (guard.allow(SystemClock.elapsedRealtime())) {
            // J5: the mini player's game (or another addon's copy of it) goes back full screen, never a new stream.
            val mini = SportsLiveMiniPlayers.controller.state.value as? SportsLiveMiniState.Playing
            val backToGame = mini != null && SportsLivePlayingGame.isSameGame(item, mini.item) && SportsLiveMiniPlayers.controller.requestExpand()
            if (!backToGame) {
                viewModel.onChannelPlayed(item)
                playViewModel.playCard(item) { null }
            }
        }
    }

    // #986: afresh until the first key press, then held.
    var keyPressed by remember { mutableStateOf(false) }
    LaunchedEffect(keyPressed) { viewModel.setBrowsing(keyPressed) }
    DisposableEffect(Unit) { onDispose { viewModel.setBrowsing(false) } }

    val nowMs = uiState.nowMs.takeIf { it > 0L } ?: System.currentTimeMillis()
    val hub = matchdayHubOf(uiState, board, feed.spoilerStamp, nowMs)
    val holder = remember { MatchdayLayoutHolder() }
    val epoch = board?.settleEpoch ?: 0
    val layout = remember(hub, epoch, feed.spoilerStamp, keyPressed) { holder.update(hub, epoch, feed.spoilerStamp, keyPressed) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Colors.Background)
            .onPreviewKeyEvent { event ->
                if (!keyPressed && event.type == KeyEventType.KeyDown) keyPressed = true
                false
            }
            .padding(start = SportsLiveTokens.Size.SafeStart, end = SportsLiveTokens.Size.SafeEnd, top = SportsLiveTokens.Size.HeaderTop)
    ) {
        MatchdayHeader(
            liveCount = layout?.liveCount ?: 0,
            newRows = uiState.newLiveRows,
            onShowNew = viewModel::showNewRows,
            onFullGuide = onFullGuide
        )
        when {
            hub is MatchdayHub.NoAddons -> {
                // M3-C: Classic's no-add-ons card. Until then the way to the fix.
                MatchdayNote(stringResource(R.string.sports_live_no_addons_title))
                SportsLiveButton(onClick = onOpenAddons) { Text(stringResource(R.string.sports_live_open_addons)) }
            }
            layout == null -> MatchdayNote(stringResource(R.string.sports_live_matchday_loading))
            layout.isEmpty -> MatchdayNote(stringResource(R.string.sports_live_matchday_nothing_live))
            else -> MatchdayBody(layout, !keyPressed, play) { row -> scoresViewModel.onCardFocus(row, SportsLiveTab.LIVE_NOW) }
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

@Composable
private fun MatchdayHeader(liveCount: Int, newRows: Int, onShowNew: () -> Unit, onFullGuide: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = SportsLiveTokens.Size.HeaderBottomGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.ButtonGap)
    ) {
        Text(
            text = stringResource(R.string.sports_live_tab_live_now),
            style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle),
            color = Colors.TextPrimary,
            maxLines = 1
        )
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
        Box(Modifier.weight(1f))
        if (newRows > 0) {
            SportsLiveButton(onClick = onShowNew, role = SportsLiveButtonRole.PRIMARY) {
                Text(stringResource(R.string.sports_live_matchday_new, newRows), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button))
            }
        }
        if (onFullGuide != null) {
            SportsLiveButton(onClick = onFullGuide) {
                Text(stringResource(R.string.sports_live_matchday_full_guide), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button))
            }
        }
    }
}

/** The stage and the shelves; the first focusable one takes focus while nothing was pressed ([takesFocus]). */
@Composable
private fun MatchdayBody(
    layout: MatchdayLayout,
    takesFocus: Boolean,
    play: (SportsLiveItem) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit
) {
    val strings = rememberGameStatusStrings()
    val endedWord = stringResource(R.string.sports_live_matchday_ended)
    val nowMs = System.currentTimeMillis()
    val statusOf: (MatchdayGame) -> MatchdayStatus = { game ->
        val row = game.row
        val kickoff = (row.art?.let { art -> art.startMs?.takeIf { art.hasTimeOfDay } } ?: row.item.startMs?.takeIf { row.item.startHasTimeOfDay })
            ?.let { agendaTimeText(it) }
        matchdayStatusOf(game, strings, endedWord, kickoff, nowMs)
    }
    val first = remember { FocusRequester() }
    val firstKey = layout.stage?.row?.item?.streamKey ?: layout.shelves.firstOrNull()?.games?.firstOrNull()?.row?.item?.streamKey
    LaunchedEffect(firstKey, takesFocus) {
        if (!takesFocus || firstKey == null) return@LaunchedEffect
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    LazyColumn(
        state = rememberLazyListState(),
        contentPadding = PaddingValues(bottom = SportsLiveTokens.Size.SafeBottom),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        layout.stage?.let { stage ->
            item(key = "stage") {
                MatchdayStage(
                    game = stage,
                    status = statusOf(stage),
                    onClick = { play(stage.row.item) },
                    onFocus = { focused -> onCardFocus(stage.row.takeIf { focused }) },
                    modifier = Modifier.focusRequester(first)
                )
            }
        }
        layout.shelves.forEachIndexed { shelfIndex, shelf ->
            item(key = "shelf:${shelf.tier}") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = when (shelf.tier) {
                            MatchdayTier.LIVE -> stringResource(R.string.sports_live_matchday_shelf_live)
                            MatchdayTier.PROBABLY_LIVE -> stringResource(R.string.sports_live_probably_live)
                            else -> stringResource(R.string.sports_live_matchday_shelf_soon)
                        },
                        style = SportsLiveTokens.style(SportsLiveTokens.Type.SectionHeader),
                        color = Colors.TextMuted
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shelf.games, key = { it.row.item.streamKey }) { game ->
                            val takes = layout.stage == null && shelfIndex == 0 && game === shelf.games.first()
                            MatchdayCard(
                                game = game,
                                status = statusOf(game),
                                onClick = { play(game.row.item) },
                                onFocus = { focused -> onCardFocus(game.row.takeIf { focused }) },
                                modifier = if (takes) Modifier.focusRequester(first) else Modifier
                            )
                        }
                    }
                }
            }
        }
    }
}
