package com.nuvio.tv.ui.screens.sportslive

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowse
import com.nuvio.tv.core.sportslive.SportsLiveChannelFavorites
import com.nuvio.tv.core.sportslive.SportsLiveChannelList
import com.nuvio.tv.core.sportslive.SportsLiveChannelSummary
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.SportsLivePlayingGame
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.scores.CatchUpItem
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreDetails
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniFocus
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewVideo
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.dpadRepeatThrottle
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens

/*
 * The section's content branches and its Resume row / Your teams strip, moved out of [SportsLiveContent] as they were
 * (#115 S2a: that method was over the size ART compiles, so it always ran interpreted). Each value passed in is the
 * section's local of the same name; the state a branch writes is passed as its MutableState (`…State`).
 * All are non-skippable: they run whenever the section does, as when they were inline (skipping is #115 S4's job).
 */

/** Live now's and Channels' Resume row (#148), when [resumeChip] offers one. */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionResumeRow(
    resumeChip: SportsLiveResumeChip?,
    resumeLabel: String?,
    resumeFocusRequester: FocusRequester,
    aboveContentFocusRequester: FocusRequester,
    belowResumeFocusRequester: FocusRequester?,
    resumeHoldsFocusState: MutableState<Boolean>,
    onRejoin: (SportsLiveItem, Stream) -> Unit,
    onOpenGame: (SportsLiveItem, ScoreSnapshot) -> Unit,
    modifier: Modifier
) {
    var resumeHoldsFocus by resumeHoldsFocusState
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

/** Live now's Your teams strip (#155). */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionYourTeamsStrip(
    stageShown: Boolean,
    yourTeams: List<YourTeamsEntry>,
    stripRequesterOf: (String) -> FocusRequester,
    catchUpFocusRequester: FocusRequester,
    aboveCatchUpFocusRequester: FocusRequester,
    entryCardFocusRequester: FocusRequester?,
    watchFocusRequester: FocusRequester,
    stripStageKeyState: MutableState<String?>,
    paneHasFocus: Boolean,
    scoresMode: ScoresMode?,
    reminders: RemindersState,
    replayResume: Map<String, Long>,
    playing: SportsLiveItem?,
    menuCardKey: String?,
    catchUpMenuKeyState: MutableState<String?>,
    catchUpHoldsFocusState: MutableState<Boolean>,
    followedCardKeyState: MutableState<String?>,
    /** The strip's own row: with a sport filter on, its game may not be on the board. */
    cardFocused: (ScoreboardRow) -> Unit,
    cardClick: (SportsLiveItem) -> Unit,
    cardLongClick: (SportsLiveItem) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    onPlayCatchUp: (CatchUpItem) -> Unit,
    modifier: Modifier
) {
    var stripStageKey by stripStageKeyState
    var catchUpMenuKey by catchUpMenuKeyState
    var catchUpHoldsFocus by catchUpHoldsFocusState
    var followedCardKey by followedCardKeyState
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
        playing = playing,
        onFocus = { entry ->
            if (entry is YourTeamsEntry.Live) cardFocused(entry.row) else onCardFocus(null)
            stripStageKey = entry.key
        },
        onClick = { entry ->
            when (entry) {
                is YourTeamsEntry.Live -> cardClick(entry.row.item)
                // OK on a later-today card is Remind me (#155), the bell showing the state; once "▶ Ready" it is
                // Watch now: the held verified link plays at once (live.20 1b HARD RULE).
                is YourTeamsEntry.LaterToday ->
                    if (YourTeams.okPlays(entry, com.nuvio.tv.core.sportslive.SportsLiveGameReadiness.shared.of(entry.row.item), System.currentTimeMillis())) {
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

/** V2 Replays (P4, #90): by day under sticky headers, spoiler-free rows, and the fixed stage. */
@OptIn(ExperimentalFoundationApi::class)
@NonSkippableComposable
@Composable
internal fun SportsLiveReplaysBody(
    uiState: SportsLiveUiState,
    agenda: SportsLiveAgenda,
    selected: SportsLiveItem,
    selectedRow: ScoreboardRow,
    boardRowOf: Map<String, ScoreboardRow>,
    replayMatches: Map<String, ScoreSnapshot>,
    filterKey: String,
    listState: LazyListState,
    liveNowScope: CoroutineScope,
    paneHasFocusState: MutableState<Boolean>,
    listHasFocusState: MutableState<Boolean>,
    menuCardKeyState: MutableState<String?>,
    entryCardFocusRequester: FocusRequester?,
    selectedCardFocusRequester: FocusRequester,
    aboveListFocusRequester: FocusRequester,
    watchFocusRequester: FocusRequester,
    controlsFocusRequester: FocusRequester,
    miniDocked: Boolean,
    nowPlaying: SportsLiveItem?,
    cardFocusRequester: (SportsLiveItem) -> FocusRequester,
    cardLongClick: (SportsLiveItem) -> Unit,
    cardFocused: (SportsLiveItem) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit,
    onOpenDetail: (SportsLiveItem) -> Unit,
    onWatchReplay: (SportsLiveItem, String, ScoreSnapshot?) -> Unit,
    /** #686 W3: a replay left part-way reads "Resume …" on its row and stage. */
    replayWayBack: SportsLiveReplayWayBack = SportsLiveReplayWayBack.None
) {
    val context = LocalContext.current
    var paneHasFocus by paneHasFocusState
    var listHasFocus by listHasFocusState
    var menuCardKey by menuCardKeyState
    // A strict ESPN game names the teams as ESPN does, with its logos and league (never its score).
    val replayRowOf: (ScoreboardRow) -> ScoreboardRow = { row ->
        replayMatches[row.item.streamKey]?.let { event -> row.copy(art = GameArt.ofEvent(event, records = false), twoSided = true) } ?: row
    }
    val replayTitleOf: (ScoreboardRow) -> String = { row -> agendaStageTitleText(replayRowOf(row), context) }
    // A team folder opens its page: never "Resume".
    val replayResumeOf: (SportsLiveItem) -> Long? = { item -> if (item.apiType == "series") null else replayWayBack.resumeAt(item) }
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
        if (item.apiType == "series") onOpenDetail(item) else onWatchReplay(item, replayTitleOf(boardRowOf[item.listKey] ?: selectedRow), null)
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
                                is AgendaEntry.Day -> stickyHeader(key = "day_${entry.day}", contentType = SportsLiveLazyType.HEADER) {
                                    SportsLiveAgendaDayHeader(agenda.days[entry.day])
                                }
                                is AgendaEntry.Game -> {
                                    val gameIndex = entry.game
                                    val row = replayRowOf(agenda.games[gameIndex].row)
                                    val item = row.item
                                    item(key = item.listKey, contentType = SportsLiveLazyType.ROW) {
                                        SportsLiveScoreboardRow(
                                            row = row,
                                            selected = item.listKey == replayStageKey,
                                            onClick = { currentWatchReplay(item) },
                                            onLongClick = { cardLongClick(item) },
                                            onFocus = { cardFocused(item) },
                                            menuOpen = item.listKey == menuCardKey,
                                            // #686 W3: "Resume 40:00" in place of the time on a replay left part-way.
                                            agenda = AgendaRowSide(
                                                bell = AgendaBell.NONE,
                                                trailing = replayResumeText(replayResumeOf(item), short = true) ?: replayTimeText(item)
                                            ),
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
            watchLabel = replayResumeText(replayResumeOf(selected)),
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
}

/**
 * V2 Upcoming (#132, P3): the Agenda (sticky day headers, time-slot headers) and the fixed 360 dp stage.
 * OK on a row does the stage's primary: Remind me while the start is over 15 min away, else Watch.
 */
@OptIn(ExperimentalFoundationApi::class)
@NonSkippableComposable
@Composable
internal fun SportsLiveUpcomingBody(
    uiState: SportsLiveUiState,
    agenda: SportsLiveAgenda,
    agendaRow: ScoreboardRow,
    selected: SportsLiveItem,
    selectedPreview: SportsLivePreviewState.Playing?,
    previewPlayer: SportsLivePreviewPlayer,
    noStreamKey: String?,
    reminders: RemindersState,
    nowPlaying: SportsLiveItem?,
    miniDocked: Boolean,
    stageHeader: SportsLiveStageHeader,
    filterKey: String,
    listState: LazyListState,
    liveNowScope: CoroutineScope,
    focusedCardKeyState: MutableState<String?>,
    awaitedAgendaDateState: MutableState<LocalDate?>,
    paneHasFocusState: MutableState<Boolean>,
    dayBarHasFocusState: MutableState<Boolean>,
    listHasFocusState: MutableState<Boolean>,
    menuCardKeyState: MutableState<String?>,
    currentAgendaDay: Int,
    currentAgendaGame: Int?,
    dayRequester: (Int) -> FocusRequester,
    dayBarFocusRequester: FocusRequester?,
    aboveContentFocusRequester: FocusRequester,
    aboveListFocusRequester: FocusRequester,
    entryCardFocusRequester: FocusRequester?,
    selectedCardFocusRequester: FocusRequester,
    watchFocusRequester: FocusRequester,
    controlsFocusRequester: FocusRequester,
    cardFocusRequester: (SportsLiveItem) -> FocusRequester,
    pickFocusRequester: (SportsLiveItem) -> FocusRequester,
    cardClick: (SportsLiveItem) -> Unit,
    cardLongClick: (SportsLiveItem) -> Unit,
    cardFocused: (SportsLiveItem) -> Unit,
    remindable: (SportsLiveItem) -> Boolean,
    remindedCard: (SportsLiveItem) -> Boolean,
    rowReadyOf: (SportsLiveItem) -> Boolean,
    readyOf: (SportsLiveItem) -> Boolean,
    stageWatch: () -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    onSelectItem: (String?) -> Unit,
    onUpcomingDay: (LocalDate) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit
) {
    var focusedCardKey by focusedCardKeyState
    var awaitedAgendaDate by awaitedAgendaDateState
    var paneHasFocus by paneHasFocusState
    var dayBarHasFocus by dayBarHasFocusState
    var listHasFocus by listHasFocusState
    var menuCardKey by menuCardKeyState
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
                dayFocusRequester = dayRequester,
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
                                is AgendaEntry.Day -> stickyHeader(key = "day_${entry.day}", contentType = SportsLiveLazyType.HEADER) {
                                    SportsLiveAgendaDayHeader(agenda.days[entry.day])
                                }
                                is AgendaEntry.Game -> {
                                    val gameIndex = entry.game
                                    val game = agenda.games[gameIndex]
                                    val item = game.row.item
                                    item(key = if (game.pick) "pick|${item.listKey}" else item.listKey, contentType = SportsLiveLazyType.ROW) {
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
}

/** V2 Live Now (#132) and Channels: the Scoreboard list (400 dp, faded edges) and the fixed 360 dp stage. */
@NonSkippableComposable
@Composable
internal fun SportsLiveLiveNowBody(
    uiState: SportsLiveUiState,
    shownBoard: SportsLiveBoard?,
    items: List<SportsLiveItem>,
    boardRowOf: Map<String, ScoreboardRow>,
    selected: SportsLiveItem,
    selectedRow: ScoreboardRow,
    selectedPreview: SportsLivePreviewState.Playing?,
    previewPlayer: SportsLivePreviewPlayer,
    noStreamKey: String?,
    channelBrowse: SportsLiveChannelBrowse?,
    channelSummary: SportsLiveChannelSummary?,
    channelLetters: List<String>?,
    otherRegionLabel: String,
    moreLiveShown: Boolean,
    addSportName: String?,
    leagueLineCount: Int,
    leagueLineSport: String?,
    reminders: RemindersState,
    replayKeys: Set<String>,
    replayResume: Map<String, Long>,
    yourTeams: List<YourTeamsEntry>,
    stripStage: YourTeamsStage?,
    catchUpShown: Boolean,
    nowPlaying: SportsLiveItem?,
    miniDocked: Boolean,
    stageHeader: SportsLiveStageHeader,
    filterKey: String,
    listState: LazyListState,
    listActions: SportsLiveListActions,
    listHasFocus: Boolean,
    focusedCardKey: String?,
    stripStageKey: String?,
    paneHasFocusState: MutableState<Boolean>,
    menuCardKeyState: MutableState<String?>,
    catchUpMenuKeyState: MutableState<String?>,
    entryCardFocusRequester: FocusRequester?,
    selectedCardFocusRequester: FocusRequester,
    aboveListFocusRequester: FocusRequester,
    watchFocusRequester: FocusRequester,
    controlsFocusRequester: FocusRequester,
    stripRequesterOf: (String) -> FocusRequester,
    remindedCard: (SportsLiveItem) -> Boolean,
    rowReadyOf: (SportsLiveItem) -> Boolean,
    readyOf: (SportsLiveItem) -> Boolean,
    detailsOf: (SportsLiveItem) -> ScoreDetails?,
    situationOf: (SportsLiveItem) -> String,
    scoreWithheldOf: (ScoreboardRow) -> Boolean,
    open: (SportsLiveItem) -> Unit,
    stageWatch: () -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    onPlayCatchUp: (CatchUpItem) -> Unit,
    resumeRow: @Composable (Modifier) -> Unit,
    yourTeamsStrip: @Composable (stageShown: Boolean, modifier: Modifier) -> Unit
) {
    var paneHasFocus by paneHasFocusState
    var menuCardKey by menuCardKeyState
    var catchUpMenuKey by catchUpMenuKeyState
    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .width(SportsLiveTokens.Size.ListWidth + LIST_FOCUS_ROOM * 2)
                .offset(x = -LIST_FOCUS_ROOM)
                .fillMaxHeight()
        ) {
            resumeRow(Modifier.padding(start = LIST_FOCUS_ROOM, end = LIST_FOCUS_ROOM, bottom = NuvioTheme.spacing.sm))
            if (catchUpShown) {
                // The strip keeps its own room for the focus ring (BUG10): its cards line up with the rows.
                yourTeamsStrip(true, Modifier.padding(start = LIST_FOCUS_ROOM - YOUR_TEAMS_FOCUS_ROOM, end = LIST_FOCUS_ROOM - YOUR_TEAMS_FOCUS_ROOM, bottom = NuvioTheme.spacing.xs))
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
}
