package com.nuvio.tv.ui.screens.sportslive

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveCarriers
import com.nuvio.tv.core.sportslive.SportsLiveChannelBrowseKind
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The section's focus and return effects, moved out of [SportsLiveContent] as they were (#115 S2b: that method was over
 * the size ART compiles). Each value passed in is the section's local of the same name; the state they read or write is
 * passed as its State (`…State`), so a coroutine reads it live as before. Always composed, at the place of the return
 * effects: Results' Live now move and the entry focus first, then the Back handlers and the More live / Channels focus,
 * then the return effects, each group in its old order.
 */

/** Results' "N games live now →", the entry focus, Back on the list, More live / Channels focus and the returns. */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionFocusEffects(
    uiState: SportsLiveUiState,
    shownBoard: SportsLiveBoard?,
    items: List<SportsLiveItem>,
    itemKeys: List<String>,
    boardPending: Boolean,
    scoreboard: Boolean,
    moreLiveShown: Boolean,
    channelBarShown: Boolean,
    yourTeams: List<YourTeamsEntry>,
    filterKey: String,
    listState: LazyListState,
    keysBeforeReturn: List<String>,
    listFocusedAtChange: Boolean,
    liveNowEntry: LiveNowEntry,
    cardFocusRequesters: Map<String, FocusRequester>,
    activeTabFocusRequester: FocusRequester,
    contentEntryFocusRequester: FocusRequester?,
    entryCardFocusRequester: FocusRequester?,
    catchUpFocusRequester: FocusRequester,
    selectedCardFocusRequester: FocusRequester?,
    channelBarFocusRequester: FocusRequester,
    channelActions: SportsLiveChannelActions,
    focusLiveNowListState: MutableState<Boolean>,
    currentItemKeysState: State<List<String>>,
    currentListStateState: State<LazyListState>,
    entryFocusDoneState: MutableState<Boolean>,
    focusedCardKeyState: MutableState<String?>,
    listHasFocusState: MutableState<Boolean>,
    paneHasFocusState: MutableState<Boolean>,
    moreLiveFocusPendingState: MutableState<Boolean>,
    moreLiveFocusOpenState: MutableState<Boolean>,
    moreLiveFocusAllState: MutableState<Boolean>,
    moreLiveFocusGroupState: MutableState<String?>,
    moreLiveFocusKeyState: MutableState<String?>,
    channelBarHasFocusState: MutableState<Boolean>,
    channelFocusPendingState: MutableState<Boolean>,
    returnHandledState: MutableState<Boolean>,
    stripStageKeyState: MutableState<String?>,
    stripReturnPendingState: MutableState<Boolean>,
    leftKeysState: MutableState<List<String>>,
    shownListingState: MutableState<Pair<String, List<String>>>,
    followedCardKeyState: MutableState<String?>,
    listedFilterKeyState: MutableState<String>,
    lastMiniKeyState: MutableState<String?>,
    scrollToCard: suspend (String, Int, Boolean) -> Unit,
    cardFocusRequester: (SportsLiveItem) -> FocusRequester,
    focusMoreLiveView: (Boolean, Boolean) -> Unit,
    onCloseMoreLive: () -> Unit,
    onSelectItem: (String?) -> Unit
) {
    var focusLiveNowList by focusLiveNowListState
    val currentItemKeys by currentItemKeysState
    val currentListState by currentListStateState
    var entryFocusDone by entryFocusDoneState
    var focusedCardKey by focusedCardKeyState
    val listHasFocus by listHasFocusState
    val paneHasFocus by paneHasFocusState
    var moreLiveFocusPending by moreLiveFocusPendingState
    val moreLiveFocusOpen by moreLiveFocusOpenState
    val moreLiveFocusAll by moreLiveFocusAllState
    var moreLiveFocusGroup by moreLiveFocusGroupState
    var moreLiveFocusKey by moreLiveFocusKeyState
    val channelBarHasFocus by channelBarHasFocusState
    var channelFocusPending by channelFocusPendingState
    var returnHandled by returnHandledState
    val stripStageKey by stripStageKeyState
    var stripReturnPending by stripReturnPendingState
    var leftKeys by leftKeysState
    var shownListing by shownListingState
    var followedCardKey by followedCardKeyState
    var listedFilterKey by listedFilterKeyState
    var lastMiniKey by lastMiniKeyState
    // Results' "N games live now →" (#170): once Live now is the composed tab and its rows are drawn, focus goes
    // to its list (the column rule), else to its tab.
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

    BackHandler(enabled = listHasFocus) {
        runCatching { activeTabFocusRequester.requestFocus() }
    }
    // More live: Back from its view goes back to Live now's list (composed later, so it wins over the list's own Back);
    // from the stage's buttons too (gemini final review #8), never out of the section.
    BackHandler(enabled = uiState.moreLiveOpen && uiState.selectedTab == SportsLiveTab.LIVE_NOW && (listHasFocus || paneHasFocus)) {
        focusMoreLiveView(false, false)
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
            scrollToCard(first.listKey, items.indexOf(first), true)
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
                    scrollToCard(first.listKey, items.indexOf(first), true)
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

    // Back from another screen: put the list back on the game last played, else the card that had focus, once its
    // board is ready (it may be built again on return), wherever it sits ([sportsLiveReturnTarget]).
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
        if (liveNow && index < RETURN_ROWS_ON_SCREEN) listState.scrollToItem(0) else scrollToCard(target, index, false)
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
    // boardPending is a key: a board that lands genuinely empty changes neither filterKey nor itemKeys (#1226).
    LaunchedEffect(filterKey, itemKeys, boardPending) {
        val (shownFilterKey, shownKeys) = shownListing
        // #1226: a list still being built (back after 90 s, #610) is no change: the card left and the list it was in stay.
        val change = sportsLiveListChange(shownKeys, itemKeys, focusedCardKey, boardPending) { gone ->
            SportsLiveCarriers(items).ofKey(gone)?.listKey
        }
        if (change == SportsLiveListChange.Wait) return@LaunchedEffect
        shownListing = filterKey to itemKeys
        // A tab or filter change is not a removal; a follow refocus handles its own card.
        if (shownFilterKey != filterKey || followedCardKey != null) return@LaunchedEffect
        val key = focusedCardKey ?: return@LaunchedEffect
        if (change == SportsLiveListChange.Keep) {
            // Moved (into the Just ended strip, #60): keep the focused card in view.
            val index = itemKeys.indexOf(key)
            if (listFocusedAtChange && shownKeys.indexOf(key) != index) {
                scrollToCard(key, index, true)
                repeat(2) { withFrameNanos { } }
                runCatching { cardFocusRequesters[key]?.requestFocus() }
            }
            return@LaunchedEffect
        }
        // #785: a card a merge folded into another listed card is that card's game: focus goes there, not to the next row.
        val nextKey = (change as SportsLiveListChange.Move).key
        val next = items.firstOrNull { it.listKey == nextKey }
        focusedCardKey = nextKey
        onSelectItem(next?.id)
        if (!listFocusedAtChange) return@LaunchedEffect
        if (next == null) {
            runCatching { activeTabFocusRequester.requestFocus() }
            return@LaunchedEffect
        }
        scrollToCard(next.listKey, items.indexOf(next), true)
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
}


/** The list's actions (#115, #143), set as the section composes; moved out of [SportsLiveContent] as they were (S2b). */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionListActions(
    uiState: SportsLiveUiState,
    items: List<SportsLiveItem>,
    listActions: SportsLiveListActions,
    liveNowScope: CoroutineScope,
    addSportName: String?,
    listHasFocusState: MutableState<Boolean>,
    moreLiveFocusKeyState: MutableState<String?>,
    openChannelBrowse: (SportsLiveChannelBrowseKind) -> Unit,
    scrollToCard: suspend (String, Int, Boolean) -> Unit,
    cardFocusRequester: (SportsLiveItem) -> FocusRequester,
    cardClick: (SportsLiveItem) -> Unit,
    cardLongClick: (SportsLiveItem) -> Unit,
    cardFocused: (SportsLiveItem) -> Unit,
    focusMoreLiveView: (Boolean, Boolean) -> Unit,
    onCardFocus: (ScoreboardRow?) -> Unit,
    onSelectFilter: (String?) -> Unit,
    onAddSport: () -> Unit,
    onDeclineSport: () -> Unit,
    onOpenMoreLive: () -> Unit,
    onShowNewRows: () -> Unit
) {
    var listHasFocus by listHasFocusState
    var moreLiveFocusKey by moreLiveFocusKeyState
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
                scrollToCard(targetItem.listKey, target, false)
                withFrameNanos { }
                runCatching { cardFocusRequester(targetItem).requestFocus() }
            }
        }
    }
    listActions.onOpenBrowse = openChannelBrowse
    listActions.onShowAllSports = { onSelectFilter(SportsLiveUiState.ALL_SPORTS_FILTER) }
    // The add-sport card: Add says so in a toast.
    val addedText = addSportName?.let { stringResource(R.string.sports_live_add_sport_added, it) }
    listActions.onAddSport = {
        onAddSport()
        addedText?.let { SportsLiveToasts.show(SportsLiveToastKind.INFO, it) }
    }
    listActions.onDeclineSport = onDeclineSport
    listActions.onOpenMoreLive = {
        focusMoreLiveView(true, false)
        onOpenMoreLive()
    }
    listActions.onOpenLeagueStreams = {
        moreLiveFocusKey = uiState.leagueStreams.firstOrNull()?.streamKey
        focusMoreLiveView(true, false)
        onOpenMoreLive()
    }
    // "N new" (live.25 M): OK adds the games that waited; focus goes to the list's first row, as the line leaves.
    listActions.onShowNewRows = {
        focusMoreLiveView(false, false)
        onShowNewRows()
    }
}

/** How long Results' "N games live now" keeps focus on Live now's first row while its board settles. */
private const val LIVE_NOW_FOCUS_MS = 3_000L
private const val LIVE_NOW_SCROLL_MS = 300L

/** More live / All sports picked from the menu: focus must stay on its first row this many frames (of at most the second number). */
private const val MORE_LIVE_FOCUS_STEADY_FRAMES = 5
private const val MORE_LIVE_FOCUS_MAX_FRAMES = 45

/** On return to Live Now the list shows its top while the row returned to is among this many first rows. */
private const val RETURN_ROWS_ON_SCREEN = 4
