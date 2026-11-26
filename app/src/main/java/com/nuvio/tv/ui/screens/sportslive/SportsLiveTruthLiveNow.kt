package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * Live now's rows as the truth pass sees them (live.29 step 6, #528; spec live-now "ESPN-first list"): each listed row's
 * [GameStatus] from its [com.nuvio.tv.core.sportslive.truth.TruthGame], and the sets the view model's classic producers
 * used to make (Just ended, Not playing, the rows still waiting). Only under the ESPN-first list; classic never builds it.
 */
internal data class SportsLiveTruthRows(
    /** Each game row's status by card key; a channel is left to the board (its own Channel status). */
    val statuses: Map<String, GameStatus>,
    /** Why each judged row reads as it does, by card key: the stage's why line ([sportsLiveWhyText]). */
    val why: Map<String, WhyCode>,
    /** The rows over (an ESPN final, Probably ended), by card key: the Just ended strip. */
    val ended: Map<String, EndedGame>,
    /** ESPN finals among [ended]: confirmed over, they leave a browsed list at once (O, live.25). */
    val confirmedOver: Set<String>,
    /** Postponed or cancelled (not a delay that may resume): Not playing, never counted. */
    val notPlaying: Set<String>,
    /** Waiting for ESPN's first answer, or not judged yet (a profile just switched to): never counted. */
    val checking: Set<String>,
    /** Probably live: listed and playable, never counted live. */
    val probably: Set<String>,
    /** Rows ESPN serves in play: the only red ones. */
    val confirmedLive: Set<String>,
    /** Listed rows the pass calls no game (a covered league answered without them): Other streams. */
    val otherStreams: Set<String>
)

internal object SportsLiveTruthLiveNow {

    /** First cold open (plan §1.5, G5): the longest Live now waits for the first covered answers behind its loading rows. */
    const val SETTLE_MAX_MS = 3_000L

    /**
     * [items] (Live now's listed rows) read from [snapshot] (already read at [nowMs], the active profile's). [scores] are
     * the served snapshots by card key: they lend a live clock or a final only to the very event a row is attached to
     * ([GameStatus.of]). A row the snapshot does not judge yet is Checking: never red before its pass.
     */
    fun rows(items: List<SportsLiveItem>, snapshot: TruthSnapshot, scores: Map<String, ScoreSnapshot>, nowMs: Long): SportsLiveTruthRows {
        val statuses = HashMap<String, GameStatus>(items.size * 2)
        val why = HashMap<String, WhyCode>()
        val ended = HashMap<String, EndedGame>()
        val over = HashSet<String>()
        val notPlaying = HashSet<String>()
        val checking = HashSet<String>()
        val probably = HashSet<String>()
        val live = HashSet<String>()
        val others = HashSet<String>()
        for (item in items) {
            val key = item.streamKey
            if (item.isChannel) continue
            if (key in snapshot.otherStreams) {
                others += key
                continue
            }
            val game = snapshot.games[key]
            val status = if (game == null) {
                GameStatus.Checking(item.startMs?.takeIf { item.startHasTimeOfDay })
            } else {
                why[key] = game.why
                GameStatus.of(game, nowMs, scores[key])
            }
            statuses[key] = status
            when (status) {
                is GameStatus.Live -> live += key
                is GameStatus.ProbablyLive -> probably += key
                is GameStatus.Checking -> checking += key
                // The final's time is the snapshot's (stable across builds), not the clock's.
                is GameStatus.Final -> {
                    ended[key] = EndedGame(EndedSignal.FINAL, snapshot.builtAtMs, status.event, graced = false)
                    over += key
                }
                is GameStatus.JustEnded -> {
                    ended[key] = status.ended
                    if (!status.estimate) over += key
                }
                is GameStatus.Postponed -> if (!status.mayResume) notPlaying += key
                is GameStatus.StartingSoon, is GameStatus.Upcoming, GameStatus.Channel -> Unit
            }
        }
        return SportsLiveTruthRows(statuses, why, ended, over, notPlaying, checking, probably, live, others)
    }

    /**
     * First cold open (G5): while no key was pressed since the section opened ([keyPressed]), Live now keeps its loading
     * rows while [checking] rows wait for their first answer, at most [SETTLE_MAX_MS] from [firstBuildAtMs] (its first
     * ESPN-first build), so the list paints once in the right lanes.
     */
    fun settleHolds(checking: Int, keyPressed: Boolean, firstBuildAtMs: Long, nowMs: Long): Boolean =
        checking > 0 && !keyPressed && nowMs - firstBuildAtMs < SETTLE_MAX_MS

    /** Rows in the PROBABLY LIVE lane that ESPN has confirmed since it was laid out: the "N confirmed" line's count. */
    fun confirmedInPlace(rows: List<ScoreboardRow>?): Int =
        rows.orEmpty().count { it.group == ScoreboardGroup.PROBABLY_LIVE && it.status is GameStatus.Live }
}

/**
 * The stage's why line for an unconfirmed row (plan §1.4, G3): one text per [WhyCode]; null for a row ESPN decides
 * ([WhyCode.ATTACHED]) or one that is no game ([WhyCode.CLOSED_WORLD]). A covered league never reads "No live score feed
 * for this league".
 */
internal fun sportsLiveWhyText(why: WhyCode): Int? = when (why) {
    WhyCode.UNCOVERED -> R.string.sports_live_why_uncovered
    WhyCode.COVERED_NO_MATCH -> R.string.sports_live_why_no_match
    WhyCode.HOLD_EXPIRED, WhyCode.SPINE_DOWN -> R.string.sports_live_why_unavailable
    WhyCode.TEAMLESS_EVENT -> R.string.sports_live_why_teamless
    WhyCode.NO_START, WhyCode.ZONE_SUSPECT -> R.string.sports_live_why_listed
    WhyCode.ATTACHED, WhyCode.CLOSED_WORLD -> null
}

/**
 * [scores] as Live now may show them under the ESPN-first list ([statuses]: the truth pass's, null under classic): a row
 * the pass does not confirm (Probably live, Checking, Probably ended) has no snapshot, so no stale score of it is drawn on
 * the row, the stage or the chips (#487 decision C: no score without a feed's answer). The same map when nothing drops.
 */
internal fun sportsLiveTruthScores(scores: Map<String, ScoreSnapshot>, statuses: Map<String, GameStatus>?): Map<String, ScoreSnapshot> {
    if (statuses.isNullOrEmpty() || scores.isEmpty()) return scores
    val unconfirmed = statuses.filterValues { status ->
        status is GameStatus.ProbablyLive || status is GameStatus.Checking || (status is GameStatus.JustEnded && status.estimate)
    }.keys
    if (unconfirmed.none { it in scores }) return scores
    return scores.filterKeys { it !in unconfirmed }
}
