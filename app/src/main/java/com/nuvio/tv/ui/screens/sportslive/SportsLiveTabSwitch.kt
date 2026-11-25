package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.SportsLiveTab

/**
 * A tab switch while the section's state for the new tab is still being built (#551). The build runs off the main
 * thread and can take seconds on a TV that also decodes a game (the docked mini player): until it lands, the header
 * already shows the tab the user chose, the content area shows loading rows, and OK or Down on the tab wait instead of
 * entering the old tab's list (which sent focus to Live now's first row, the game playing).
 */
internal data class SportsLiveTabSwitch(
    /** The tab the user chose (focus on its label); the ViewModel's selection, updated at once. */
    val chosen: SportsLiveTab,
    /** The tab the state on screen was built for. */
    val built: SportsLiveTab
) {
    /** The chosen tab's state is not on screen yet. */
    val pending: Boolean get() = chosen != built

    /** OK on the tab enters its content only once that content is the one on screen. */
    val okEntersList: Boolean get() = !pending

    /**
     * Where OK on the tab label sends focus: nothing while pending; on Results its first stop ([resultsTop]), which has
     * no list card of its own; else the tab's list ([listEntry]).
     */
    fun <T : Any> okTarget(resultsTop: T, listEntry: T?): T? = when {
        pending -> null
        built == SportsLiveTab.RESULTS -> resultsTop
        else -> listEntry
    }

    /**
     * Where Down from the header goes: [cancel] (stay) while pending, never a free 2D search that could land on the
     * docked mini player, where OK expands the game playing; on Results [resultsTop]; else [contentEntry].
     */
    fun <T : Any> downTarget(cancel: T, resultsTop: T, contentEntry: T?): T? = when {
        pending -> cancel
        built == SportsLiveTab.RESULTS -> resultsTop
        else -> contentEntry
    }

    /**
     * The docked mini player keeps its stage slot (no corner jump, no Now playing card over the tabs) while the new
     * tab's stage is not drawn yet: while pending, while Results still loads ([resultsLoading]), or while another
     * tab's board is being built ([boardPending]).
     */
    fun awaitingStage(boardPending: Boolean, resultsLoading: Boolean): Boolean =
        pending || if (built == SportsLiveTab.RESULTS) resultsLoading else boardPending
}

/**
 * The tab the header treats as active (#551): [selected] when it is shown, else the first shown tab. Results is hidden
 * under Scores Off, so a choice of it (an empty Replays' "See results") never points focus at a tab that is not there.
 */
internal fun sportsLiveActiveTab(selected: SportsLiveTab, shown: List<SportsLiveTab>): SportsLiveTab =
    if (selected in shown || shown.isEmpty()) selected else shown.first()
