package com.nuvio.tv.ui.screens.sportslive

import android.content.Context
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowse
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.CatchUpItem
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.core.sportslive.scores.ResultRow
import com.nuvio.tv.core.sportslive.scores.ScoreDetails
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniDock
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniFocus
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniStop
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveNowPlayingCard
import com.nuvio.tv.ui.screens.sportslive.mini.rememberSportsLiveMiniDock
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.theme.NuvioTheme
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope

/*
 * The section's Column (the docked mini player's state, the header host and every content branch), moved out of
 * [SportsLiveContent] as it was (#115 S2b). Each value passed in is the section's local of the same name; the state it
 * writes is passed as its MutableState (`…State`). Always composed, where the Column was (the last thing the section draws).
 */

/** The section's Column: header, then the Results, channel bar, loading, empty or tab content. */
@OptIn(ExperimentalFoundationApi::class)
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionColumn(
    uiState: SportsLiveUiState,
    chosenTab: SportsLiveTab,
    followedTeams: List<FollowedTeam>,
    shownBoard: SportsLiveBoard?,
    items: List<SportsLiveItem>,
    boardRowOf: Map<String, ScoreboardRow>,
    agenda: SportsLiveAgenda?,
    selected: SportsLiveItem?,
    preview: SportsLivePreviewState.Playing?,
    previewPlayer: SportsLivePreviewPlayer,
    noStreamKey: String?,
    results: SportsLiveResultsUiState,
    resultsActions: ResultsActions,
    replayMatches: Map<String, ScoreSnapshot>,
    reminders: RemindersState,
    replayResume: Map<String, Long>,
    replayKeys: Set<String>,
    channelBrowse: SportsLiveChannelBrowse?,
    channelSummary: SportsLiveChannelSummary?,
    channelLetters: List<String>?,
    channelActions: SportsLiveChannelActions,
    yourTeams: List<YourTeamsEntry>,
    stripStage: YourTeamsStage?,
    tabSwitch: SportsLiveTabSwitch,
    shownTabs: List<SportsLiveTab>,
    tabFocusRequesters: Map<SportsLiveTab, FocusRequester>,
    liveNowScope: CoroutineScope,
    listActions: SportsLiveListActions,
    listState: LazyListState,
    filterKey: String,
    staleLiveNow: Boolean,
    moreLiveShown: Boolean,
    boardPending: Boolean,
    scoreboard: Boolean,
    showingResults: Boolean,
    channelBarShown: Boolean,
    catchUpShown: Boolean,
    currentAgendaDay: Int,
    currentAgendaGame: Int?,
    otherRegionLabel: String,
    allSportsLabel: String,
    filterLabels: Map<String, String>,
    leagueLineCount: Int,
    leagueLineSport: String?,
    addSportName: String?,
    context: Context,
    activeTabFocusRequester: FocusRequester,
    watchFocusRequester: FocusRequester,
    channelBarFocusRequester: FocusRequester,
    selectedCardFocusRequester: FocusRequester?,
    entryCardFocusRequester: FocusRequester?,
    emptyStateFocusRequester: FocusRequester,
    dayBarFocusRequester: FocusRequester?,
    contentEntryFocusRequester: FocusRequester?,
    resultsDateFocusRequester: FocusRequester,
    resultsTopFocusRequester: FocusRequester,
    resultsStageFocusRequester: FocusRequester,
    filterFocusRequester: FocusRequester,
    aboveContentFocusRequester: FocusRequester,
    controlsFocusRequester: FocusRequester,
    aboveListFocusRequester: FocusRequester,
    listHasFocusState: MutableState<Boolean>,
    paneHasFocusState: MutableState<Boolean>,
    focusedCardKeyState: MutableState<String?>,
    returnHandledState: MutableState<Boolean>,
    stripStageKeyState: MutableState<String?>,
    channelBarHasFocusState: MutableState<Boolean>,
    countriesOpenState: MutableState<Boolean>,
    findOpenState: MutableState<Boolean>,
    channelFocusPendingState: MutableState<Boolean>,
    catchUpMenuKeyState: MutableState<String?>,
    dayBarHasFocusState: MutableState<Boolean>,
    awaitedAgendaDateState: MutableState<LocalDate?>,
    focusLiveNowListState: MutableState<Boolean>,
    resultsStageShownState: MutableState<Boolean>,
    menuCardKeyState: MutableState<String?>,
    followedCardKeyState: MutableState<String?>,
    moreLiveFocusGroupState: MutableState<String?>,
    refreshedFromState: MutableState<SportsLiveSources?>,
    failuresOpenState: MutableState<Boolean>,
    currentSelectedFilterEmptyState: State<Boolean>,
    currentOnPreviewKeyState: State<() -> Unit>,
    resumeRow: @Composable (Modifier) -> Unit,
    yourTeamsStrip: @Composable (stageShown: Boolean, modifier: Modifier) -> Unit,
    cardFocusRequester: (SportsLiveItem) -> FocusRequester,
    pickFocusRequester: (SportsLiveItem) -> FocusRequester,
    stripRequesterOf: (String) -> FocusRequester,
    dayRequester: (Int) -> FocusRequester,
    readyOf: (SportsLiveItem) -> Boolean,
    rowReadyOf: (SportsLiveItem) -> Boolean,
    remindable: (SportsLiveItem) -> Boolean,
    remindedCard: (SportsLiveItem) -> Boolean,
    situationOf: (SportsLiveItem) -> String,
    detailsOf: (SportsLiveItem) -> ScoreDetails?,
    scoreWithheldOf: (ScoreboardRow) -> Boolean,
    open: (SportsLiveItem) -> Unit,
    openCard: (SportsLiveItem) -> Unit,
    cardClick: (SportsLiveItem) -> Unit,
    cardLongClick: (SportsLiveItem) -> Unit,
    cardFocused: (SportsLiveItem) -> Unit,
    focusMoreLiveView: (Boolean, Boolean) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit,
    onSelectTab: (SportsLiveTab) -> Unit,
    onSelectFilter: (String?) -> Unit,
    onUserMoved: () -> Boolean,
    onSelectItem: (String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenDetail: (SportsLiveItem) -> Unit,
    onSelectResultsDay: (Int) -> Unit,
    onExpandResultsGroup: (String) -> Unit,
    onEditMySports: () -> Unit,
    onResultFocus: (String?) -> Unit,
    onOpenResult: (ResultRow, GameSection?) -> Unit,
    onToggleResultFollow: (ResultRow, ScoreSide) -> Unit,
    onWatchReplay: (SportsLiveItem, String, ScoreSnapshot?) -> Unit,
    replayWayBack: SportsLiveReplayWayBack = SportsLiveReplayWayBack.None,
    onOpenTeam: (SportsLiveTeamRequest) -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    onPlayCatchUp: (CatchUpItem) -> Unit,
    onOpenAddons: () -> Unit,
    onReport: () -> Unit,
    onSaveForLater: (ScoreSnapshot) -> Unit,
    onBrowsing: (Boolean) -> Unit,
    onOpenMoreLive: () -> Unit,
    onOpenAllSports: () -> Unit,
    onUpcomingDay: (LocalDate) -> Unit
) {
    val listHasFocus by listHasFocusState
    var focusedCardKey by focusedCardKeyState
    val stripStageKey by stripStageKeyState
    var channelBarHasFocus by channelBarHasFocusState
    var countriesOpen by countriesOpenState
    var findOpen by findOpenState
    var channelFocusPending by channelFocusPendingState
    var focusLiveNowList by focusLiveNowListState
    var resultsStageShown by resultsStageShownState
    val currentSelectedFilterEmpty by currentSelectedFilterEmptyState
    val currentOnPreviewKey by currentOnPreviewKeyState
    // Results' Watch replay names the player after ESPN's matchup, never the addon's title.
    fun resultsReplayTitle(row: ResultRow): String =
        context.getString(R.string.sports_live_results_menu_title, row.event.away.catchUpName, row.event.home.catchUpName)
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
        SportsLiveSectionHeaderHost(
            returnHandledState = returnHandledState,
            uiState = uiState,
            chosenTab = chosenTab,
            shownTabs = shownTabs,
            tabFocusRequesters = tabFocusRequesters,
            tabSwitch = tabSwitch,
            results = results,
            resultsActions = resultsActions,
            showingResults = showingResults,
            stageColumnShown = stageColumnShown,
            allSportsLabel = allSportsLabel,
            filterLabels = filterLabels,
            context = context,
            resultsTopFocusRequester = resultsTopFocusRequester,
            resultsDateFocusRequester = resultsDateFocusRequester,
            resultsStageFocusRequester = resultsStageFocusRequester,
            entryCardFocusRequester = entryCardFocusRequester,
            contentEntryFocusRequester = contentEntryFocusRequester,
            filterFocusRequester = filterFocusRequester,
            controlsFocusRequester = controlsFocusRequester,
            watchFocusRequester = watchFocusRequester,
            stripStageKeyState = stripStageKeyState,
            focusedCardKeyState = focusedCardKeyState,
            followedCardKeyState = followedCardKeyState,
            moreLiveFocusGroupState = moreLiveFocusGroupState,
            resultsStageShownState = resultsStageShownState,
            refreshedFromState = refreshedFromState,
            failuresOpenState = failuresOpenState,
            focusMoreLiveView = focusMoreLiveView,
            onSelectTab = onSelectTab,
            onSelectFilter = onSelectFilter,
            onSelectResultsDay = onSelectResultsDay,
            onEditMySports = onEditMySports,
            onOpenAllSports = onOpenAllSports,
            onRefresh = onRefresh,
            onBrowsing = onBrowsing,
            onOpenAddons = onOpenAddons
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
                    onWatchReplay(replay, resultsReplayTitle(row), row.event)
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
        if (!stageShown && !staleLiveNow) resumeRow(Modifier.padding(top = NuvioTheme.spacing.sm))
        if (catchUpShown && !stageShown && !staleLiveNow) {
            yourTeamsStrip(false, Modifier.padding(top = NuvioTheme.spacing.sm))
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
                        focusMoreLiveView(true, false)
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
            SportsLiveReplaysBody(
                uiState = uiState,
                agenda = agenda,
                selected = selected,
                selectedRow = selectedRow,
                boardRowOf = boardRowOf,
                replayMatches = replayMatches,
                filterKey = filterKey,
                listState = listState,
                liveNowScope = liveNowScope,
                paneHasFocusState = paneHasFocusState,
                listHasFocusState = listHasFocusState,
                menuCardKeyState = menuCardKeyState,
                entryCardFocusRequester = entryCardFocusRequester,
                selectedCardFocusRequester = selectedCardFocusRequester,
                aboveListFocusRequester = aboveListFocusRequester,
                watchFocusRequester = watchFocusRequester,
                controlsFocusRequester = controlsFocusRequester,
                miniDocked = miniDocked,
                nowPlaying = nowPlaying,
                cardFocusRequester = cardFocusRequester,
                cardLongClick = cardLongClick,
                cardFocused = cardFocused,
                onCardFocus = onCardFocus,
                onOpenDetail = onOpenDetail,
                onWatchReplay = onWatchReplay,
                replayWayBack = replayWayBack
            )
            return@Column
        }
        if (agenda != null && agendaRow != null) {
            SportsLiveUpcomingBody(
                uiState = uiState,
                agenda = agenda,
                agendaRow = agendaRow,
                selected = selected,
                selectedPreview = selectedPreview,
                previewPlayer = previewPlayer,
                noStreamKey = noStreamKey,
                reminders = reminders,
                nowPlaying = nowPlaying,
                miniDocked = miniDocked,
                stageHeader = stageHeader,
                filterKey = filterKey,
                listState = listState,
                liveNowScope = liveNowScope,
                focusedCardKeyState = focusedCardKeyState,
                awaitedAgendaDateState = awaitedAgendaDateState,
                paneHasFocusState = paneHasFocusState,
                dayBarHasFocusState = dayBarHasFocusState,
                listHasFocusState = listHasFocusState,
                menuCardKeyState = menuCardKeyState,
                currentAgendaDay = currentAgendaDay,
                currentAgendaGame = currentAgendaGame,
                dayRequester = dayRequester,
                dayBarFocusRequester = dayBarFocusRequester,
                aboveContentFocusRequester = aboveContentFocusRequester,
                aboveListFocusRequester = aboveListFocusRequester,
                entryCardFocusRequester = entryCardFocusRequester,
                selectedCardFocusRequester = selectedCardFocusRequester,
                watchFocusRequester = watchFocusRequester,
                controlsFocusRequester = controlsFocusRequester,
                cardFocusRequester = cardFocusRequester,
                pickFocusRequester = pickFocusRequester,
                cardClick = cardClick,
                cardLongClick = cardLongClick,
                cardFocused = cardFocused,
                remindable = remindable,
                remindedCard = remindedCard,
                rowReadyOf = rowReadyOf,
                readyOf = readyOf,
                stageWatch = stageWatch,
                onToggleReminder = onToggleReminder,
                onSelectItem = onSelectItem,
                onUpcomingDay = onUpcomingDay,
                onCardFocus = onCardFocus
            )
            return@Column
        }

        if (scoreboard && selectedRow != null) {
            SportsLiveLiveNowBody(
                uiState = uiState,
                shownBoard = shownBoard,
                items = items,
                boardRowOf = boardRowOf,
                selected = selected,
                selectedRow = selectedRow,
                selectedPreview = selectedPreview,
                previewPlayer = previewPlayer,
                noStreamKey = noStreamKey,
                channelBrowse = channelBrowse,
                channelSummary = channelSummary,
                channelLetters = channelLetters,
                otherRegionLabel = otherRegionLabel,
                moreLiveShown = moreLiveShown,
                addSportName = addSportName,
                leagueLineCount = leagueLineCount,
                leagueLineSport = leagueLineSport,
                reminders = reminders,
                replayKeys = replayKeys,
                replayResume = replayResume,
                yourTeams = yourTeams,
                stripStage = stripStage,
                catchUpShown = catchUpShown,
                nowPlaying = nowPlaying,
                miniDocked = miniDocked,
                stageHeader = stageHeader,
                filterKey = filterKey,
                listState = listState,
                listActions = listActions,
                listHasFocus = listHasFocus,
                focusedCardKey = focusedCardKey,
                stripStageKey = stripStageKey,
                paneHasFocusState = paneHasFocusState,
                menuCardKeyState = menuCardKeyState,
                catchUpMenuKeyState = catchUpMenuKeyState,
                entryCardFocusRequester = entryCardFocusRequester,
                selectedCardFocusRequester = selectedCardFocusRequester,
                aboveListFocusRequester = aboveListFocusRequester,
                watchFocusRequester = watchFocusRequester,
                controlsFocusRequester = controlsFocusRequester,
                stripRequesterOf = stripRequesterOf,
                remindedCard = remindedCard,
                rowReadyOf = rowReadyOf,
                readyOf = readyOf,
                detailsOf = detailsOf,
                situationOf = situationOf,
                scoreWithheldOf = scoreWithheldOf,
                open = open,
                stageWatch = stageWatch,
                onToggleReminder = onToggleReminder,
                onPlayCatchUp = onPlayCatchUp,
                resumeRow = resumeRow,
                yourTeamsStrip = yourTeamsStrip
            )
            return@Column
        }
    }
}
