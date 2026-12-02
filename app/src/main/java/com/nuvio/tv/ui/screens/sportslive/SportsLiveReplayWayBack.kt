package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab

/*
 * #686 stage B (the way back, owner D1): a replay the gate keeps out of the rest of the app comes back when its result
 * is revealed on its Replays card, when it is watched past half, or when its window ends; and it resumes where it was
 * left from the Replays tab as from Catch up.
 */

/**
 * Where [item]'s place is kept and what its watched / revealed record is named by: its strict ESPN game's id ([match]:
 * the place Catch up keeps for the same game), else its own key ([SpoilerProtection.REPLAY_PREFIX] + a hash of its
 * stream key: never an add-on id in synced settings).
 */
internal fun sportsLiveReplayResumeKey(item: SportsLiveItem, match: ScoreSnapshot?): String =
    match?.eventId ?: (SpoilerProtection.REPLAY_PREFIX + SpoilerProtection.replayKeyOf(item.streamKey))

/**
 * "Reveal result" on a Replays-tab card (#686 W1): a game (never a team folder, which holds future games too) whose
 * result is hidden for the profile ([hidden]: the gate's rule, [sportsLiveHidesReplayLinks]); never under Never show
 * ([mode] OFF: no result is ever revealed there) nor before the Scores setting is read; and not where Watch later
 * already reads "Reveal result" ([savedMatched]: a strictly matched game saved for later).
 */
internal fun sportsLiveOffersReplayReveal(
    tab: SportsLiveTab,
    item: SportsLiveItem,
    mode: ScoresMode?,
    hidden: Boolean,
    savedMatched: Boolean
): Boolean =
    tab == SportsLiveTab.REPLAYS && hidden && !savedMatched && !item.isChannel &&
        item.apiType != SERIES && mode != null && mode != ScoresMode.OFF

/**
 * An open stream list (Choose stream, a merged replay's picker) whose item became hidden while it was open ([hiddenNow],
 * e.g. the profile's rule read late or synced from another TV): the same list masked ([masked]: the item as Watch replay
 * names it, every link's score masked); null while nothing has to change, so a list never shows raw link names of a
 * replay whose result is now hidden.
 */
internal fun sportsLiveRemaskedPick(
    state: SportsLivePlayState,
    hiddenNow: (SportsLiveItem) -> Boolean,
    masked: (SportsLiveItem) -> SportsLiveItem
): SportsLivePlayState.Picking? {
    val picking = state as? SportsLivePlayState.Picking ?: return null
    if (picking.spoilerSafe || !hiddenNow(picking.item)) return null
    return SportsLivePlayState.Picking(masked(picking.item), picking.streams.map(::spoilerSafeReplayStream), spoilerSafe = true)
}

private const val SERIES = "series"

/** What a Replays card needs for the way back (#686 stage B), built by the section screen (its card menu and stage). */
internal class SportsLiveReplayWayBack(
    /** The Scores setting (null: not read yet). */
    val mode: ScoresMode?,
    /** The card's result is hidden for the profile (the gate's rule: [sportsLiveHidesReplayLinks]). */
    val hidden: (SportsLiveItem) -> Boolean = { false },
    /** Where the card resumes ([sportsLiveReplayResumeKey]); null: from the start. */
    val resumeAt: (SportsLiveItem) -> Long? = { null },
    /** Reveal result on the card. */
    val onReveal: (SportsLiveItem) -> Unit = {},
    /** Start over: the card plays from the beginning, its place forgotten. */
    val onStartOver: (SportsLiveItem) -> Unit = {}
) {
    companion object {
        val None = SportsLiveReplayWayBack(mode = null)
    }
}
