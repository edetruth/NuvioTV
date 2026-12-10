package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.sportsLiveKeyAfterRemoval
import kotlinx.coroutines.delay

/** The Matchday screen's state (M3-C, #262 #333): what it draws besides the header. */
internal enum class MatchdayScreenState {
    /** Classic's no-add-ons card. */
    NO_ADDONS,
    /** Empty slots in the final layout. */
    LOADING,
    /** Loading for over [MATCHDAY_SLOW_LOADING_MS]: adds "Still loading" and Try again. */
    LOADING_SLOW,
    /** Every source failed and nothing is listed. */
    UNREACHABLE,
    /** Nothing at all: Classic's empty card, its buttons open the full guide there. */
    NOTHING_AT_ALL,
    /** No stage and no game that may be live, but some starting soon (or ended on screen): "Nothing live right now". */
    NOTHING_LIVE,
    /** Games to draw: a stage, or cards that may be live. */
    GAMES
}

internal const val MATCHDAY_SLOW_LOADING_MS = 10_000L

/**
 * The state for [hub] and its [layout] (null while loading or without add-ons). [unreachable]: Classic's empty-state verdict for
 * a list with nothing in it. "Nothing live right now" is said only when no game may be live: with Scores off every game sits
 * under Probably live, and saying nothing is live there would be a wrong claim. Decided from each game's own tier, never its
 * shelf's: a held layout keeps a game that went live on its old shelf (#997).
 */
internal fun matchdayScreenStateOf(hub: MatchdayHub, layout: MatchdayLayout?, unreachable: Boolean, slowLoading: Boolean): MatchdayScreenState = when {
    hub is MatchdayHub.NoAddons -> MatchdayScreenState.NO_ADDONS
    layout == null -> if (slowLoading) MatchdayScreenState.LOADING_SLOW else MatchdayScreenState.LOADING
    layout.isEmpty -> if (unreachable) MatchdayScreenState.UNREACHABLE else MatchdayScreenState.NOTHING_AT_ALL
    layout.stage == null && layout.games.none { it.tier == MatchdayTier.LIVE || it.tier == MatchdayTier.PROBABLY_LIVE } ->
        MatchdayScreenState.NOTHING_LIVE
    else -> MatchdayScreenState.GAMES
}

/** Where the card focus was when the screen was left (to play): its key, and the keys in layout order then. */
internal class MatchdayFocusMemory {
    var key: String? = null
    var order: List<String> = emptyList()

    /** The profile the memory is of; another one forgets the card (#998 F7). Null: not known yet, which changes nothing. */
    var profile: Int? = null

    fun forProfile(profile: Int?) {
        if (profile == null) return
        if (this.profile != null && this.profile != profile) {
            key = null
            order = emptyList()
        }
        this.profile = profile
    }

    fun restedOn(key: String, layout: MatchdayLayout) {
        this.key = key
        order = layout.games.map { it.row.item.streamKey }
    }
}

/** Where focus should go, once: nothing ([None]) when it must not move. */
internal sealed interface MatchdayFocus {
    data object None : MatchdayFocus
    data object FullGuide : MatchdayFocus
    /** The state's own button (no add-ons, unreachable, nothing at all). */
    data object StateButton : MatchdayFocus
    /** The stage or card of this game key. */
    data class Card(val key: String) : MatchdayFocus
}

/**
 * Where focus goes on entry and on a state change. Never after a key press ([keyPressed]) or once focus was placed
 * ([settled]): cards never take focus from the user. [backFromGuide]: Back from Full guide rests on its button. Games: the card
 * left for the player, else the nearest one still listed ([sportsLiveKeyAfterRemoval]), else the stage, else the first card;
 * Loading rests on Full guide, which a card takes over only while nothing was pressed.
 * [refocus]: the button that held focus (N new, Try again) went away, so focus goes to the stage, else the first card, even after
 * a key press (#998 F2, #1002); it waits while the screen is loading, and never reuses the remembered card.
 */
internal fun matchdayFocusOf(
    state: MatchdayScreenState,
    layout: MatchdayLayout?,
    memory: MatchdayFocusMemory,
    keyPressed: Boolean,
    settled: Boolean,
    backFromGuide: Boolean,
    refocus: Boolean = false
): MatchdayFocus {
    if (refocus) {
        if (state == MatchdayScreenState.LOADING || state == MatchdayScreenState.LOADING_SLOW) return MatchdayFocus.None
        // #1012: Try again on a state card goes with the card; its button is what is left to focus.
        if (state == MatchdayScreenState.NO_ADDONS || state == MatchdayScreenState.UNREACHABLE || state == MatchdayScreenState.NOTHING_AT_ALL)
            return MatchdayFocus.StateButton
        return layout?.games?.firstOrNull()?.let { MatchdayFocus.Card(it.row.item.streamKey) } ?: MatchdayFocus.None
    }
    if (keyPressed || settled) return MatchdayFocus.None
    if (backFromGuide) return MatchdayFocus.FullGuide
    return when (state) {
        MatchdayScreenState.LOADING, MatchdayScreenState.LOADING_SLOW -> MatchdayFocus.FullGuide
        MatchdayScreenState.NO_ADDONS, MatchdayScreenState.UNREACHABLE, MatchdayScreenState.NOTHING_AT_ALL -> MatchdayFocus.StateButton
        MatchdayScreenState.NOTHING_LIVE, MatchdayScreenState.GAMES -> {
            val keys = layout?.games?.map { it.row.item.streamKey }.orEmpty()
            val saved = memory.key
            val key = if (saved != null) sportsLiveKeyAfterRemoval(memory.order, keys, saved) else keys.firstOrNull()
            key?.let { MatchdayFocus.Card(it) } ?: MatchdayFocus.None
        }
    }
}

/** The reflows a redo of focus waits for: the board's settle [epoch] and the "N new" presses laid out here ([applied]). */
internal data class MatchdayReflow(val epoch: Int, val applied: Int)

/**
 * A redo of focus (after "N new", "Try again") ends once a card took focus after a reflow beyond [at], the one at the press;
 * null [at] (Try again from loading, where nothing reflows) ends it on the first card (#1012, #1058 F1).
 */
internal fun matchdayRefocusDone(at: MatchdayReflow?, now: MatchdayReflow): Boolean = at == null || at != now

/** Where a game's card is: the stage, or card [index] of shelf [shelf]. */
internal sealed interface MatchdayPlace {
    data object Stage : MatchdayPlace
    data class InShelf(val shelf: Int, val index: Int) : MatchdayPlace
}

internal fun MatchdayLayout.placeOf(key: String): MatchdayPlace? {
    if (stage?.row?.item?.streamKey == key) return MatchdayPlace.Stage
    shelves.forEachIndexed { shelf, s ->
        val index = s.games.indexOfFirst { it.row.item.streamKey == key }
        if (index >= 0) return MatchdayPlace.InShelf(shelf, index)
    }
    return null
}

/**
 * The lazy column's item index of shelf [shelf]: after the stage and, in [nothingLive], the "Nothing live right now" line
 * (the screen draws them as items of its own).
 */
internal fun MatchdayLayout.shelfItemIndex(shelf: Int, nothingLive: Boolean): Int =
    shelf + (if (stage != null) 1 else 0) + (if (nothingLive) 1 else 0)

/** Sets [setSlow] false at once, then true after [MATCHDAY_SLOW_LOADING_MS] of [loading]; the one timer of the screen, ending there. */
internal suspend fun matchdayWatchSlowLoading(loading: Boolean, setSlow: (Boolean) -> Unit) {
    setSlow(false)
    if (!loading) return
    delay(MATCHDAY_SLOW_LOADING_MS)
    setSlow(true)
}

/**
 * Back inside the Full guide (#1011, #1102): true when this Back leaves the guide for Matchday, false while the guide still has a
 * sub-view of its own to close (More live, a channel browse, a narrowed Results list), which its own Back handler then does.
 * Read from the state of the tab that is shown: a flag left set on another tab has no view to close.
 * On Upcoming, Back from the day bar moves focus to the list first (Classic's own handler, #1152): the day bar counts as a sub-view.
 */
internal fun matchdayGuideBackLeaves(tab: SportsLiveTab, moreLiveOpen: Boolean, channelBrowseOpen: Boolean, resultsNarrowed: Boolean, dayBarHasFocus: Boolean = false): Boolean =
    when (tab) {
        SportsLiveTab.LIVE_NOW -> !moreLiveOpen
        SportsLiveTab.CHANNELS -> !channelBrowseOpen
        SportsLiveTab.RESULTS -> !resultsNarrowed
        SportsLiveTab.UPCOMING -> !dayBarHasFocus
        SportsLiveTab.REPLAYS -> true
    }
