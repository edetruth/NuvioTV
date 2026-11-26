package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveMySportsScope
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * Live now's "Other streams for your sports · N ›" line (live.29 step 6b, D6, #578; design call #506; spec live-now
 * "Other streams for your sports"): under the ESPN-first list, the bare league streams ("ISL") the truth pass sets aside
 * as no game stay one press away for the fans of their sport, instead of only at the end of More live.
 */
internal object SportsLiveLeagueStreams {

    /**
     * The streams the line counts, in [candidates]' order. [leagueStreams]: the truth pass's bare league streams by sport
     * chip key ([com.nuvio.tv.core.sportslive.truth.TruthSnapshot.leagueStreams]); [candidates]: the streams More live's
     * view lists (its Other and Other streams, hidden titles already out), so OK always finds them there.
     * - No chip ([filter] null): those of a sport in [mySports]; none with nothing picked (they are on the Other streams
     *   row at the list's end).
     * - A sport chip: those of that chip's sport, on any profile (a sport My sports cannot hold, such as cricket).
     * - ★ My teams or All sports: none.
     */
    fun forLine(
        leagueStreams: Map<String, Set<String>>,
        candidates: List<SportsLiveItem>,
        mySports: MySports,
        filter: String?
    ): List<SportsLiveItem> {
        if (leagueStreams.isEmpty() || candidates.isEmpty()) return emptyList()
        return when (filter) {
            null -> {
                if (mySports.isDefault) return emptyList()
                val keys = leagueStreams.values.flatMapTo(HashSet()) { it }
                candidates.filter { item ->
                    item.streamKey in keys && SportsLiveMySportsScope.sportsOf(item).any { it in mySports.effectiveSports }
                }
            }
            SportsLiveUiState.MY_TEAMS_FILTER, SportsLiveUiState.ALL_SPORTS_FILTER -> emptyList()
            else -> leagueStreams[filter]?.let { keys -> candidates.filter { it.streamKey in keys } }.orEmpty()
        }
    }

    /**
     * The number the line shows (0: no line) from the one it [shown] and the one it would show [now] (settled screens):
     * while the settled list is browsed ([frozen]) the line neither appears nor leaves, only its number changes in place;
     * otherwise it follows [now].
     */
    fun held(shown: Int, now: Int, frozen: Boolean): Int = when {
        !frozen -> now
        shown == 0 -> 0
        now == 0 -> shown
        else -> now
    }

    /**
     * Where the line goes among the list's rows by their [groups]: right under the last LIVE or PROBABLY LIVE row
     * ([Anchor.below]), else above the first row; null for no rows.
     */
    fun anchor(groups: List<ScoreboardGroup?>): Anchor? {
        if (groups.isEmpty()) return null
        val last = groups.indexOfLast { it == ScoreboardGroup.LIVE || it == ScoreboardGroup.PROBABLY_LIVE }
        return if (last >= 0) Anchor(last, below = true) else Anchor(0, below = false)
    }

    /** The row the line rides on (by list index) and whether it sits under it (else above it, before its header). */
    data class Anchor(val index: Int, val below: Boolean)
}
