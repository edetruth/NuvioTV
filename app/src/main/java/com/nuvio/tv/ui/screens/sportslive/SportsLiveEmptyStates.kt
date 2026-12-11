package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow

/** Why a tab's list is empty (#134): each one names its own next step. */
internal enum class SportsLiveEmptyKind {
    /** The tab has games, but not under the chip picked: Show all. */
    FILTER_EMPTY,
    /** The first load has not landed yet (#214): loading rows, never an empty card. */
    LOADING,
    /** Every source failed and nothing is listed anywhere: Try again, or the addons. */
    UNREACHABLE,
    /** Live Now: the next game with See Upcoming (and Remind me). */
    NOTHING_LIVE,
    NOTHING_UPCOMING,
    NO_CHANNELS,
    NO_REPLAYS
}

/**
 * Whether the list area still waits for its board ([boardItems]: the shown board's rows, null when none is built for the tab
 * and filter yet). #597: on Live now, a board built while the list was held back (the first cold open's loading rows, J1)
 * that is still shown while the listed rows' board is built waits too: loading rows, never "Nothing live right now" over
 * a list the state already has ([visibleItems]).
 */
/**
 * #610: Live now's state judged more than [SportsLiveBoardCache.LIVE_MAX_AGE_MS] before [nowMs] (back from the player):
 * its LIVE marks, scores and clocks may have moved on, so neither its board nor its rows are drawn until the state
 * built now lands (a stale status is worse than a late one).
 */
/** I2 r6 (#1265): [state] built more than [SportsLiveBoardCache.LIVE_MAX_AGE_MS] before [nowMs], on any tab (its live counts are as old). */
internal fun sportsLiveStateAged(state: SportsLiveUiState, nowMs: Long): Boolean =
    state.nowMs > 0L && nowMs - state.nowMs > SportsLiveBoardCache.LIVE_MAX_AGE_MS

internal fun sportsLiveStaleLiveNow(state: SportsLiveUiState, nowMs: Long): Boolean =
    state.selectedTab == SportsLiveTab.LIVE_NOW && state.nowMs > 0L && nowMs - state.nowMs > SportsLiveBoardCache.LIVE_MAX_AGE_MS

/**
 * #610 review F1: a Live now [board] built more than [SportsLiveBoardCache.LIVE_MAX_AGE_MS] before [nowMs] (kept through a
 * short absence while the state it came from aged): not drawn, even once a fresh state landed, until its own board is built.
 */
internal fun sportsLiveStaleBoard(board: SportsLiveBoard, nowMs: Long): Boolean =
    board.tab == SportsLiveTab.LIVE_NOW && board.builtAtMs > 0L && nowMs - board.builtAtMs > SportsLiveBoardCache.LIVE_MAX_AGE_MS

/**
 * I2 r4 (#1265 review r2 B-c): [state] as the screen reads its counts at [nowMs]. Over a stale Live now state (its board is
 * drawn with every row Checking and no ESPN copy, [sportsLiveStaleLiveNow]) no game counts live: the tab, chips, Results'
 * line, More live and All sports agree with that board until the state built now lands. Derived on each read, never stored.
 * I2 r5 (Q2): the same while "Updating…" shows (unanswered rows while a load runs): counts come with the answered build.
 */
internal fun sportsLiveCountedAt(state: SportsLiveUiState, nowMs: Long): SportsLiveUiState {
    if (!sportsLiveStateAged(state, nowMs) && !state.liveNowUpdating) return state
    fun List<SportsLiveMoreLive.Group>.uncounted() = mapNotNull { group ->
        group.copy(items = group.items.filter { it.streamKey in state.moreLiveOther }).takeIf { it.items.isNotEmpty() }
    }
    return state.copy(
        liveNowUncounted = state.tabs[SportsLiveTab.LIVE_NOW].orEmpty().mapTo(HashSet()) { it.streamKey },
        filterCounts = state.filterCounts.mapValues { 0 },
        moreLive = state.moreLive.uncounted(),
        allSports = state.allSports.uncounted()
    )
}

/**
 * I2 r5 (#1265): [source] as the screen reads it, [sportsLiveCountedAt] at the clock of each read ([value] and every
 * collected value). Never a stored gated copy: a state kept through an absence is gated again when the screen returns.
 */
internal fun sportsLiveCountedStateFlow(source: StateFlow<SportsLiveUiState>, nowMs: () -> Long): StateFlow<SportsLiveUiState> =
    object : StateFlow<SportsLiveUiState> {
        override val value: SportsLiveUiState get() = sportsLiveCountedAt(source.value, nowMs())
        override val replayCache: List<SportsLiveUiState> get() = listOf(value)
        override suspend fun collect(collector: FlowCollector<SportsLiveUiState>): Nothing =
            source.collect { collector.emit(sportsLiveCountedAt(it, nowMs())) }
    }

/** I2 (#1265): card keys of the [shown] rows that [listed] (Live now as built from the current load) no longer has. */
internal fun sportsLiveUnlistedKeys(shown: List<SportsLiveItem>, listed: List<SportsLiveItem>?): Set<String> {
    if (listed == null) return emptySet()
    val ids = listed.mapTo(HashSet()) { it.id }
    return shown.filter { it.id !in ids }.mapTo(HashSet()) { it.streamKey }
}

/**
 * Whether the screen (Classic and Matchday) may draw Live now's [board] over [state] at [nowMs]: never a board built over
 * 90 s ago (#610 F1); over a state judged over 90 s ago (#610) only a board built with every row unanswered (I2, #1265:
 * Checking, no mark of that state), so the rows come back at once without their old LIVE marks, scores or clocks.
 */
internal fun sportsLiveBoardDrawable(board: SportsLiveBoard, state: SportsLiveUiState, nowMs: Long): Boolean =
    !sportsLiveStaleBoard(board, nowMs) && (board.unansweredAll || !sportsLiveStaleLiveNow(state, nowMs))

/**
 * #954: what a kept list (a board, Results) was built under: the Scores setting (null: not read yet, so it holds no score)
 * and the two my-teams switches ("Hide scores for my teams only" is Show plus [myTeams], so the mode alone misses it).
 */
internal data class SpoilerStamp(val mode: ScoresMode?, val myTeams: Boolean, val myTeamsResults: Boolean) {
    companion object {
        fun of(mode: ScoresMode?, protection: SpoilerProtection) = SpoilerStamp(mode, protection.myTeams, protection.myTeamsResults)
    }
}

/** #954: a list built under this may be drawn under [now]: it shows no more than [now] allows. */
internal fun SpoilerStamp.mayDrawUnder(now: SpoilerStamp): Boolean = mode == null ||
    ((mode == now.mode || now.mode == ScoresMode.SHOW) &&
        (myTeams || !now.myTeams) && (myTeamsResults || !now.myTeamsResults))

/** #954: what this board was built under. */
internal val SportsLiveBoard.spoilerStamp: SpoilerStamp get() = SpoilerStamp(mode, myTeams, myTeamsResults)

/** #954: Results as it may be drawn under [now]: kept from before more was hidden, it reads as loading until built again. */
internal fun SportsLiveResultsUiState.drawableUnder(now: SpoilerStamp): SportsLiveResultsUiState =
    if (SpoilerStamp.of(mode.takeIf { modeKnown }, protection).mayDrawUnder(now)) this
    else copy(status = ResultsStatus.LOADING, items = emptyList())

internal fun sportsLiveBoardPending(tab: SportsLiveTab, boardItems: List<SportsLiveItem>?, visibleItems: List<SportsLiveItem>): Boolean =
    boardItems == null || (tab == SportsLiveTab.LIVE_NOW && boardItems.isEmpty() && visibleItems.isNotEmpty())

/**
 * An empty tab's card: its [kind], and on Live Now the [next] game listed on Upcoming (null when none is) and the
 * [moreLive] summary (#703 F1: every Live now row can sit in More live / Other streams, so the card links there).
 */
internal data class SportsLiveEmptyState(
    val kind: SportsLiveEmptyKind,
    val next: SportsLiveItem? = null,
    val moreLive: List<Pair<String, Int>> = emptyList()
)

/**
 * What an empty tab says (#134), never just "Nothing here": a chip that hides the tab's games offers Show all;
 * sources that all failed with nothing loaded say so; otherwise each tab points at the next useful one. Live Now
 * names the next game Upcoming lists ([nowMs]: only one not started yet).
 */
internal fun sportsLiveEmptyState(state: SportsLiveUiState, nowMs: Long): SportsLiveEmptyState {
    val tab = state.selectedTab
    if (state.tabs[tab].orEmpty().isNotEmpty() && state.visibleItems.isEmpty()) return SportsLiveEmptyState(SportsLiveEmptyKind.FILTER_EMPTY)
    if (state.firstLoadPending) return SportsLiveEmptyState(SportsLiveEmptyKind.LOADING)
    if (state.failures.isNotEmpty() && state.tabs.values.all { it.isEmpty() } && state.moreLive.isEmpty()) return SportsLiveEmptyState(SportsLiveEmptyKind.UNREACHABLE)
    return when (tab) {
        SportsLiveTab.LIVE_NOW -> SportsLiveEmptyState(
            SportsLiveEmptyKind.NOTHING_LIVE,
            next = state.tabs[SportsLiveTab.UPCOMING].orEmpty()
                .filter { !it.isChannel && (it.startMs ?: 0L) > nowMs }
                .minByOrNull { it.startMs ?: Long.MAX_VALUE },
            moreLive = SportsLiveMoreLive.summary(state.moreLive)
        )
        SportsLiveTab.UPCOMING -> SportsLiveEmptyState(SportsLiveEmptyKind.NOTHING_UPCOMING)
        SportsLiveTab.CHANNELS -> SportsLiveEmptyState(SportsLiveEmptyKind.NO_CHANNELS)
        // Results draws its own card; Replays and anything else.
        SportsLiveTab.REPLAYS, SportsLiveTab.RESULTS -> SportsLiveEmptyState(SportsLiveEmptyKind.NO_REPLAYS)
    }
}

/** "Remind me" / "Cancel reminder" for [next], the game the empty card names; null when it cannot be reminded (Matchday's card too, #995). */
@Composable
internal fun sportsLiveReminderAction(
    next: SportsLiveItem?,
    nowMs: Long,
    reminders: RemindersState,
    onToggleReminder: (SportsLiveItem) -> Unit
): SportsLiveStateAction? {
    if (next == null || !GameReminders.canRemind(next, nowMs)) return null
    val reminded = reminders.isReminded(next)
    return SportsLiveStateAction(
        stringResource(if (reminded) R.string.sports_live_cancel_reminder else R.string.sports_live_remind_me),
        { onToggleReminder(next) },
        bell = true
    )
}

/**
 * The empty tab's card ([sportsLiveEmptyState]). [onSelectTab] / [onShowAll] / [onRetry] / [onOpenAddons] are its
 * next steps.
 */
@Composable
internal fun SportsLiveEmptyCard(
    empty: SportsLiveEmptyState,
    nowMs: Long,
    reminders: RemindersState,
    onSelectTab: (SportsLiveTab) -> Unit,
    onShowAll: () -> Unit,
    onRetry: () -> Unit,
    onOpenAddons: () -> Unit,
    onToggleReminder: (SportsLiveItem) -> Unit,
    modifier: Modifier = Modifier,
    primaryModifier: Modifier = Modifier
) {
    when (empty.kind) {
        SportsLiveEmptyKind.LOADING -> SportsLiveSkeletonRows(modifier = modifier)
        SportsLiveEmptyKind.FILTER_EMPTY -> SportsLiveStateCard(
            title = stringResource(R.string.sports_live_state_filter_empty),
            line = stringResource(R.string.sports_live_state_filter_empty_line),
            primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_show_all), onShowAll),
            modifier = modifier,
            primaryModifier = primaryModifier
        )
        SportsLiveEmptyKind.UNREACHABLE -> SportsLiveStateCard(
            title = stringResource(R.string.sports_live_state_unreachable),
            line = stringResource(R.string.sports_live_state_unreachable_line),
            primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_try_again), onRetry),
            secondary = SportsLiveStateAction(stringResource(R.string.sports_live_state_sources), onOpenAddons),
            problem = true,
            modifier = modifier,
            primaryModifier = primaryModifier
        )
        SportsLiveEmptyKind.NOTHING_LIVE -> {
            val next = empty.next
            // #703 F1: live streams that sit in More live come first; the reminder gives way (it stays when there are none).
            val moreLiveLabel = empty.moreLive.takeIf { it.isNotEmpty() }?.let {
                stringResource(
                    if (it.singleOrNull()?.first == SportsLiveMoreLive.OTHER_STREAMS) R.string.sports_live_more_live_other_streams
                    else R.string.sports_live_more_live_title
                )
            }
            val seeUpcoming = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_upcoming), { onSelectTab(SportsLiveTab.UPCOMING) })
            SportsLiveStateCard(
                title = stringResource(R.string.sports_live_state_nothing_live),
                line = next?.let { stringResource(R.string.sports_live_state_next, it.displayName, agendaTimeText(it.startMs ?: nowMs)) }
                    ?: stringResource(R.string.sports_live_state_nothing_live_line),
                primary = if (moreLiveLabel != null) SportsLiveStateAction(moreLiveLabel, onShowAll) else seeUpcoming,
                secondary = if (moreLiveLabel != null) seeUpcoming else sportsLiveReminderAction(next, nowMs, reminders, onToggleReminder),
                modifier = modifier,
                primaryModifier = primaryModifier
            )
        }
        SportsLiveEmptyKind.NOTHING_UPCOMING -> SportsLiveStateCard(
            title = stringResource(R.string.sports_live_state_nothing_upcoming),
            line = stringResource(R.string.sports_live_state_nothing_upcoming_line),
            primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_live_now), { onSelectTab(SportsLiveTab.LIVE_NOW) }),
            modifier = modifier,
            primaryModifier = primaryModifier
        )
        SportsLiveEmptyKind.NO_CHANNELS -> SportsLiveStateCard(
            title = stringResource(R.string.sports_live_state_no_channels),
            line = stringResource(R.string.sports_live_state_no_channels_line),
            primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_live_now), { onSelectTab(SportsLiveTab.LIVE_NOW) }),
            modifier = modifier,
            primaryModifier = primaryModifier
        )
        SportsLiveEmptyKind.NO_REPLAYS -> SportsLiveStateCard(
            title = stringResource(R.string.sports_live_state_no_replays),
            line = stringResource(R.string.sports_live_state_no_replays_line),
            primary = SportsLiveStateAction(stringResource(R.string.sports_live_state_see_results), { onSelectTab(SportsLiveTab.RESULTS) }),
            modifier = modifier,
            primaryModifier = primaryModifier
        )
    }
}
