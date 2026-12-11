package com.nuvio.tv.ui.screens.sportslive.matchday

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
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
     * layout was made for drops it first (#990): the first board of a new profile lays out afresh, held or not. [leagueOf]: a
     * game's league tag for its row (#1292), read only when laying out afresh.
     */
    fun update(
        hub: MatchdayHub,
        epoch: Int,
        spoilers: SpoilerStamp,
        held: Boolean,
        profile: Int? = this.profile,
        applied: Int = 0,
        leagueOf: (ScoreboardRow) -> String = { "" }
    ): MatchdayLayout? {
        if (profile != this.profile) {
            this.profile = profile
            current = null
        }
        val ready = hub as? MatchdayHub.Ready ?: return null
        return matchdayLayoutOf(current.takeIf { held }, ready.games, epoch, spoilers, applied, leagueOf).also { current = it }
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

/** The cold-open hold starts once games are on screen, not on an empty layout (#1013): later games lay out afresh. */
internal fun matchdayColdOpenArmed(layout: MatchdayLayout?): Boolean = layout != null && !layout.isEmpty

/** What "N new" does: the board's rows (its own bump lays out everything, pending included), else only the withheld games. */
internal enum class MatchdayShowNew { BOARD_ROWS, PENDING_ONLY, NONE }

/** One reflow per press (#1058 F1): [boardRows] new on Live now's board, [pending] withheld by the held layout. */
internal fun matchdayShowNewOf(boardRows: Int, pending: Int): MatchdayShowNew = when {
    boardRows > 0 -> MatchdayShowNew.BOARD_ROWS
    pending > 0 -> MatchdayShowNew.PENDING_ONLY
    else -> MatchdayShowNew.NONE
}

/**
 * A double OK on one game starts one play (#326, #1103): the same [target] again within [gapMs] is ignored. A different game is
 * never swallowed, and a key repeat ([repeatCount] > 0) never launches and never starts the window.
 */
internal class MatchdayPlayGuard(private val gapMs: Long = 1_500L) {
    private var lastTarget: String? = null
    private var lastMs: Long? = null

    fun allow(target: String, nowMs: Long, repeatCount: Int = 0): Boolean {
        if (repeatCount > 0) return false
        val last = lastMs
        if (target == lastTarget && last != null && nowMs - last in 0 until gapMs) return false
        lastTarget = target
        lastMs = nowMs
        return true
    }
}

/** A held OK (CEC bridges, phone remotes) repeats KeyDown with repeatCount > 0: only the first press may click a card. */
internal fun matchdayIsOkRepeat(key: Key, type: KeyEventType, repeatCount: Int): Boolean =
    type == KeyEventType.KeyDown && repeatCount > 0 && (key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter)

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

/**
 * A passive viewer sees the layout settle for this long after the first games are drawn (a late ESPN answer still gets its
 * stage, #986); after it the layout is held as after a key press, so nothing moves under someone just looking (#1002).
 */
internal const val MATCHDAY_COLD_OPEN_MS = 8_000L

/** Only a key that moves, picks or leaves counts as the first key press (#998 F3): volume and mute keys do not hold the layout. */
internal fun matchdayCountsAsKeyPress(key: Key): Boolean = key in NAVIGATION_KEYS

private val NAVIGATION_KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter,
    Key.Enter, Key.NumPadEnter, Key.Back, Key.Escape
)

/** Cards that fit on one screen width of a shelf; a longer shelf says how many games it holds (#1002). */
internal const val MATCHDAY_SHELF_VISIBLE = 4

/** The count to say beside a shelf's name: only when the shelf runs off the screen. */
internal fun matchdayShelfCount(cards: Int): Int? = cards.takeIf { it > MATCHDAY_SHELF_VISIBLE }
