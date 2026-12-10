package com.nuvio.tv.core.sportslive

import androidx.annotation.VisibleForTesting

/**
 * live.36 T1 (#682, #1094): the switch for the general title cleanup. OFF = the live.35 cleanup; a bad match in the
 * field is a one-line hotfix (flip [TITLE_CLEANUP_V2]). Behind it:
 * - a date/time glued to the end of a title with no "@" / "at" ([SportsLiveTitleNoise.withoutDateTail]);
 * - a heading written as the first side of a whole game, "<heading> vs A vs. B" ([SportsLiveTeams.parse]);
 * - a known league heading on a side read also by the team lists and the copy merge, not only the score matcher
 *   ([com.nuvio.tv.core.sportslive.scores.ScoreMatcher.leagueHeadingTeam]).
 * Read on every call, never kept: no reader holds a copy that could disagree with another.
 */
object SportsLiveTitleCleanup {
    const val TITLE_CLEANUP_V2 = true

    /** [TITLE_CLEANUP_V2] unless a test or the replay harness sets it (and restores it); the app never sets it. */
    @Volatile
    @VisibleForTesting
    internal var on: Boolean = TITLE_CLEANUP_V2

    /**
     * #930: the feed-tag cut ([com.nuvio.tv.core.sportslive.scores.ScoreMatcher.feedTagTeam]) within the cleanup; only the
     * replay harness sets it off (and restores it), to diff the cut alone. Read on every call.
     */
    @Volatile
    @VisibleForTesting
    internal var feedTags: Boolean = true
}
