package com.nuvio.tv.ui.screens.sportslive

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.domain.model.SportsLiveTab

/*
 * The section's header (tabs, filter, Results' day, sources) with the values only it reads, moved out of
 * [SportsLiveContent] as they were (#115 S2b). Each value passed in is the section's local of the same name; the state
 * it writes is passed as its MutableState (`…State`). Always composed, where the header call was.
 */

/** The header and its filter, dropdown, Results day and sources sheet. */
@NonSkippableComposable
@Composable
internal fun SportsLiveSectionHeaderHost(
    uiState: SportsLiveUiState,
    chosenTab: SportsLiveTab,
    shownTabs: List<SportsLiveTab>,
    tabFocusRequesters: Map<SportsLiveTab, FocusRequester>,
    tabSwitch: SportsLiveTabSwitch,
    results: SportsLiveResultsUiState,
    resultsActions: ResultsActions,
    showingResults: Boolean,
    stageColumnShown: Boolean,
    allSportsLabel: String,
    filterLabels: Map<String, String>,
    context: Context,
    resultsTopFocusRequester: FocusRequester,
    resultsDateFocusRequester: FocusRequester,
    resultsStageFocusRequester: FocusRequester,
    entryCardFocusRequester: FocusRequester?,
    contentEntryFocusRequester: FocusRequester?,
    filterFocusRequester: FocusRequester,
    controlsFocusRequester: FocusRequester,
    watchFocusRequester: FocusRequester,
    stripStageKeyState: MutableState<String?>,
    focusedCardKeyState: MutableState<String?>,
    returnHandledState: MutableState<Boolean>,
    followedCardKeyState: MutableState<String?>,
    moreLiveFocusGroupState: MutableState<String?>,
    resultsStageShownState: MutableState<Boolean>,
    refreshedFromState: MutableState<SportsLiveSources?>,
    failuresOpenState: MutableState<Boolean>,
    focusMoreLiveView: (Boolean, Boolean) -> Unit,
    onSelectTab: (SportsLiveTab) -> Unit,
    onSelectFilter: (String?) -> Unit,
    onSelectResultsDay: (Int) -> Unit,
    onEditMySports: () -> Unit,
    onOpenAllSports: () -> Unit,
    onRefresh: () -> Unit,
    onBrowsing: (Boolean) -> Unit,
    onOpenAddons: () -> Unit
) {
    var stripStageKey by stripStageKeyState
    var focusedCardKey by focusedCardKeyState
    val returnHandled by returnHandledState
    var followedCardKey by followedCardKeyState
    var moreLiveFocusGroup by moreLiveFocusGroupState
    val resultsStageShown by resultsStageShownState
    var refreshedFrom by refreshedFromState
    var failuresOpen by failuresOpenState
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
    // live.26 (#223, A5): My sports ▾ keeps My sports and adds All sports, then each other sport with its game count
    // (the More live row's own groups); OK opens More live's view on that sport.
    val allSportsEntries = if (uiState.selectedTab == SportsLiveTab.LIVE_NOW) sportsLiveAllSportsEntries(uiState.allSports) else emptyList()
    val allSportsActions = allSportsEntries.map { entry ->
        val label = entry.group?.let { stringResource(R.string.sports_live_all_sports_entry, moreLiveGroupLabel(it), entry.count ?: 0) } ?: allSportsLabel
        label to {
            moreLiveFocusGroup = entry.group
            focusMoreLiveView(true, true)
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
    val userRefresh: () -> Unit = {
        refreshedFrom = uiState.sources
        onRefresh()
    }
    LaunchedEffect(uiState.sources) {
        val before = refreshedFrom ?: return@LaunchedEffect
        if (before == uiState.sources) return@LaunchedEffect
        refreshedFrom = null
        uiState.sources.stillFailing(before)?.let {
            SportsLiveToasts.show(
                SportsLiveToastKind.INFO,
                context.getString(R.string.sports_live_source_still_failing),
                context.getString(R.string.sports_live_source_still_failing_hint)
            )
        }
    }
    if (failuresOpen && sourceBadge != SportsLiveSourceBadge.NONE) {
        SportsLiveSourcesSheet(
            flagged = uiState.sources.flagged(),
            onRetry = userRefresh,
            onOpenSources = onOpenAddons,
            onDismiss = { failuresOpen = false }
        )
    }
    // #551: OK on a tab whose state is still being built stays on the tab, never in the old tab's list.
    // Review F2: on Results, its first stop (Results has no list card of its own).
    val openList: () -> Unit = {
        tabSwitch.okTarget(resultsTop = resultsTopFocusRequester, listEntry = entryCardFocusRequester)
            ?.let { target -> runCatching { target.requestFocus() } }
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
            // #1266: focus landing on the tab row while the return after Details is still waiting for its board is not a choice.
            if (sportsLiveTabFocusClearsCard(tab == uiState.selectedTab, returnHandled)) focusedCardKey = null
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
        updatedAtMs = uiState.staleListAtMs.takeIf { !showingResults && !tabSwitch.pending },
        updating = uiState.liveNowUpdating && !showingResults && !tabSwitch.pending
    )
}
