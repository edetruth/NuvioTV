package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.SportsLiveTab

/**
 * A tab switch while the section's state for the new tab is still being built (#551). The build runs off the main
 * thread and can take seconds on a TV that also decodes a game (the docked mini player): until it lands, the header
 * already shows the tab the user chose, the content area shows loading rows, and OK on the tab waits instead of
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

    /** OK on the tab enters its list only once that list is the one on screen. */
    val okEntersList: Boolean get() = !pending
}
