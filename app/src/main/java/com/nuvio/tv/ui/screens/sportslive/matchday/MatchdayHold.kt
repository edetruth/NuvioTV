package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp

/**
 * The layout on screen, kept between boards (M3-B, #262 #986). Until the first key press ([held] false) every board lays out
 * afresh, so a cold open whose scores come late still gets its stage and focus follows its card's key; from the first key on
 * the layout is held ([matchdayLayoutOf]: nothing leaves a shelf under focus).
 */
internal class MatchdayLayoutHolder {
    /** The last layout drawn; kept through Loading and No add-ons, so the next board holds on it (never drawn from here). */
    var current: MatchdayLayout? = null
        private set

    private var profile: Int? = null

    /**
     * The layout for [hub], or null when it has no games to lay out (Loading, No add-ons). Another [profile] than the one the
     * layout was made for drops it first (#990): the first board of a new profile lays out afresh, held or not.
     */
    fun update(hub: MatchdayHub, epoch: Int, spoilers: SpoilerStamp, held: Boolean, profile: Int? = this.profile): MatchdayLayout? {
        if (profile != this.profile) {
            this.profile = profile
            current = null
        }
        val ready = hub as? MatchdayHub.Ready ?: return null
        return matchdayLayoutOf(current.takeIf { held }, ready.games, epoch, spoilers).also { current = it }
    }

    /** Another profile or a new visit: nothing to hold on. */
    fun clear() {
        current = null
    }
}

/** Every game the layout draws: the stage's, then the shelves'. */
internal val MatchdayLayout.games: List<MatchdayGame> get() = listOfNotNull(stage) + shelves.flatMap { it.games }

/** LIVE N: confirmed games on screen, each by its own tier, so it drops when the stage game ends. */
internal val MatchdayLayout.liveCount: Int get() = games.count { it.tier == MatchdayTier.LIVE }

/** Nothing to draw: no stage and no card (the hub's games may still hold ENDED ones that were never on screen). */
internal val MatchdayLayout.isEmpty: Boolean get() = stage == null && shelves.isEmpty()

/** A held or double OK starts one play only: the first press in [gapMs] counts. */
internal class MatchdayPlayGuard(private val gapMs: Long = 1_500L) {
    private var lastMs: Long? = null

    fun allow(nowMs: Long): Boolean {
        val last = lastMs
        if (last != null && nowMs - last in 0 until gapMs) return false
        lastMs = nowMs
        return true
    }
}

/** What the shared view model must be told on entry so Live now's own board builds (contract item 7, trap 6). */
internal enum class MatchdayEntryStep { SELECT_LIVE_NOW, CLEAR_FILTER, CLOSE_MORE_LIVE }

/**
 * The steps [selectedTab], [filter] and [moreLiveOpen] still need: only those that differ, since closing More live also clears
 * the selected card, and Back from the player runs this again on a state that is already right.
 */
internal fun matchdayEntrySteps(selectedTab: SportsLiveTab, filter: String?, moreLiveOpen: Boolean): List<MatchdayEntryStep> = buildList {
    if (selectedTab != SportsLiveTab.LIVE_NOW) add(MatchdayEntryStep.SELECT_LIVE_NOW)
    if (filter != null) add(MatchdayEntryStep.CLEAR_FILTER)
    if (moreLiveOpen) add(MatchdayEntryStep.CLOSE_MORE_LIVE)
}
