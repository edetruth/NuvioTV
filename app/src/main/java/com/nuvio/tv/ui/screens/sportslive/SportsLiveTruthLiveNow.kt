package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.EndedGame
import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.confirmedLive
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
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
    val otherStreams: Set<String>,
    /**
     * The rows the Live count counts (review #528 M3): in play by ESPN, or a delay after play started (it stays under
     * LIVE). Never one not started, waiting, probably live or over.
     */
    val countedLive: Set<String> = emptySet(),
    /** Ended rows past their linger ([EndedGame.dropsAtMs], as classic): gone from Live now (review #528 M1). */
    val dropped: Set<String> = emptySet(),
    /** When each ended row was first seen ended, by card key: hand it to the next build ([SportsLiveTruthLiveNow.rows]). */
    val endedSince: Map<String, Long> = emptyMap(),
    /**
     * Live coverage the pass puts with the channels (RedZone, Court 1: step 6b, Q-G10): a Channel status, Live now's
     * CHANNELS lane, until its pass ends it (then in [dropped]); never counted, never on Home's row nor in the panel.
     */
    val coverage: Set<String> = emptySet(),
    /** The pass's bare league streams by sport chip key (D6): Live now's "Other streams for your sports" line. */
    val leagueStreams: Map<String, Set<String>> = emptyMap()
)

internal object SportsLiveTruthLiveNow {

    /**
     * First cold open (plan §1.5, G5): the longest Live now waits for the first covered answers behind its loading rows,
     * from the section's first build. #628 stage A (user 2026-11-29): about 1 s, then the list shows and its statuses
     * fill in place (3 s before: it ended before ESPN's first full answer anyway, 8.5-15.6 s on the onn).
     */
    const val SETTLE_MAX_MS = 1_000L

    /**
     * [items] (Live now's listed rows) read from [snapshot] (already read at [nowMs], the active profile's). [scores] are
     * the served snapshots by card key: they lend a live clock or a final only to the very event a row is attached to
     * ([GameStatus.of]). A row the snapshot does not judge yet is Checking: never red before its pass.
     *
     * Each ended row ends at the pass's time ([com.nuvio.tv.core.sportslive.truth.TruthGame.endedAtMs], #581): a Probably
     * ended row at its turn's time, a final when the pass first saw it final. [endedSince] (the last build's
     * [SportsLiveTruthRows.endedSince]) keeps it stable for a row the pass gave no time (review #528 M1, L1). An ended row
     * leaves Live now at [EndedGame.dropsAtMs] (30 min after a final, 6 h after an estimate), as classic.
     */
    fun rows(
        items: List<SportsLiveItem>,
        snapshot: TruthSnapshot,
        scores: Map<String, ScoreSnapshot>,
        nowMs: Long,
        endedSince: Map<String, Long> = emptyMap()
    ): SportsLiveTruthRows {
        val statuses = HashMap<String, GameStatus>(items.size * 2)
        val why = HashMap<String, WhyCode>()
        val ended = HashMap<String, EndedGame>()
        val over = HashSet<String>()
        val notPlaying = HashSet<String>()
        val checking = HashSet<String>()
        val probably = HashSet<String>()
        val live = HashSet<String>()
        val others = HashSet<String>()
        val counted = HashSet<String>()
        val dropped = HashSet<String>()
        val since = HashMap<String, Long>()
        val coverage = HashSet<String>()
        for (item in items) {
            val key = item.streamKey
            if (item.isChannel) continue
            if (key in snapshot.otherStreams) {
                others += key
                // #605: the status the Other streams list draws (no start, no score), never left to a surface's classic
                // fallback (a row listed live reads red LIVE there): the dual picker and Now playing read it too.
                statuses[key] = GameStatus.Upcoming(null, hasTimeOfDay = false)
                continue
            }
            if (key in snapshot.channels) {
                coverage += key
                // Live coverage ends as other rows do (review #578 M1): once its pass says it is over, it leaves Live now.
                if (snapshot.games[key]?.status is TruthStatus.Probably.Ended) dropped += key else statuses[key] = GameStatus.Channel
                continue
            }
            val game = snapshot.games[key]
            val status = if (game == null) {
                GameStatus.Checking(item.startMs?.takeIf { item.startHasTimeOfDay })
            } else {
                why[key] = game.why
                GameStatus.of(game, nowMs, scores[key])
            }
            // An ended row's verdict with its stable end time; past its linger it leaves the list.
            val verdict = when (status) {
                is GameStatus.Final -> EndedGame(EndedSignal.FINAL, 0L, status.event, graced = false)
                is GameStatus.JustEnded -> status.ended
                else -> null
            }?.let { raw ->
                // live.29 #581 (review #524a L3): the pass's one end time first (an estimate's own, else the game's), so every
                // surface, the dual picker too, lingers a game alike; this surface's own first sighting only without one.
                val truthAt = (game?.status as? TruthStatus.Probably.Ended)?.atMs ?: game?.endedAtMs
                val at = truthAt ?: endedSince[key] ?: nowMs
                since[key] = at
                raw.copy(endedAtMs = at)
            }
            if (verdict != null && nowMs >= verdict.dropsAtMs) {
                dropped += key
                continue
            }
            // A JustEnded status carries the stable verdict too, so equal builds give equal statuses (L1).
            statuses[key] = if (status is GameStatus.JustEnded && verdict != null) GameStatus.JustEnded(verdict) else status
            when (status) {
                // MD3 N1: counted live only when ESPN's game is attached; a confirmed game with none reads Probably live.
                is GameStatus.Live -> if (status.confirmedLive) {
                    live += key
                    counted += key
                } else {
                    probably += key
                }
                is GameStatus.ProbablyLive -> probably += key
                is GameStatus.Checking -> checking += key
                is GameStatus.Final -> {
                    ended[key] = verdict!!
                    over += key
                }
                is GameStatus.JustEnded -> {
                    ended[key] = verdict!!
                    if (!status.estimate) over += key
                }
                is GameStatus.Postponed -> {
                    if (!status.mayResume) notPlaying += key
                    // MD3 (design B5): a delay after play started stays under LIVE, drawn plain and not counted.
                }
                is GameStatus.StartingSoon, is GameStatus.Upcoming, GameStatus.Channel -> Unit
            }
        }
        return SportsLiveTruthRows(statuses, why, ended, over, notPlaying, checking, probably, live, others, counted, dropped, since, coverage, snapshot.leagueStreams)
    }

    /**
     * First cold open (G5): while no key was pressed since the section opened ([keyPressed]), Live now keeps its loading
     * rows while [checking] rows wait for their first answer, at most [SETTLE_MAX_MS] from [firstBuildAtMs] (the section's
     * first ESPN-first build, its loading rows included: #628), so the list paints once in the right lanes when ESPN is quick.
     */
    fun settleHolds(checking: Int, keyPressed: Boolean, firstBuildAtMs: Long, nowMs: Long): Boolean =
        // Review B1 (#628 A2): bounded both ways, so a wall clock stepped back never keeps the loading rows.
        checking > 0 && !keyPressed && nowMs - firstBuildAtMs in 0 until SETTLE_MAX_MS

    /** Rows in the PROBABLY LIVE lane that ESPN has confirmed since it was laid out: the "N confirmed" line's count. */
    fun confirmedInPlace(rows: List<ScoreboardRow>?): Int =
        rows.orEmpty().count { it.group == ScoreboardGroup.PROBABLY_LIVE && it.status.confirmedLive }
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
 * live.29 #581: whether a row whose truth status is [status] is over for the next-game pickers (Second game, the dual
 * picks): an ESPN final, Just ended (a final or Probably ended), or postponed or cancelled. Never a delay that may resume,
 * a held final (it reads Live), Checking or Probably live. Mirrors
 * [com.nuvio.tv.core.sportslive.truth.SportsLiveTruthOver.isOver] for a status already turned into a [GameStatus].
 */
internal fun sportsLiveTruthOver(status: GameStatus?): Boolean = when (status) {
    is GameStatus.Final, is GameStatus.JustEnded -> true
    is GameStatus.Postponed -> !status.mayResume
    else -> false
}

/**
 * More…'s "Why “probably”?" line (step 6b, brief #487 §5.1): the stage's why text ([sportsLiveWhyText]) for a row whose
 * [status] reads Probably live or Probably ended; null for any other row (red, final, Checking, a channel, no status).
 */
internal fun sportsLiveWhyProbablyText(status: GameStatus?, why: WhyCode?): Int? {
    val probably = status is GameStatus.ProbablyLive || (status is GameStatus.JustEnded && status.estimate)
    return if (probably && why != null) sportsLiveWhyText(why) else null
}

/**
 * [scores] as Live now may show them under the ESPN-first list ([statuses]: the truth pass's, null under classic): a row
 * the pass does not confirm (Probably live, Checking, Probably ended) has no snapshot, so no stale score of it is drawn on
 * the row, the stage or the chips (#487 decision C: no score without a feed's answer). A red or final row keeps only the
 * snapshot of the very event its status names (review #528 L3). The same map when nothing drops.
 */
internal fun sportsLiveTruthScores(scores: Map<String, ScoreSnapshot>, statuses: Map<String, GameStatus>?): Map<String, ScoreSnapshot> {
    if (statuses.isNullOrEmpty() || scores.isEmpty()) return scores
    val hidden = scores.keys.filterTo(HashSet()) { key -> sportsLiveTruthHides(scores.getValue(key), statuses[key]) }
    if (hidden.isEmpty()) return scores
    return scores.filterKeys { it !in hidden }
}

/**
 * Whether a row whose truth status is [status] (null: none, classic) must not show [snapshot] ([sportsLiveTruthScores]'s
 * rule for one row; live.29 step 7: Home's cards and every other surface read it one card at a time). A row not started
 * (Upcoming, Starting soon) keeps only a PRE snapshot (#617).
 */
internal fun sportsLiveTruthHides(snapshot: ScoreSnapshot, status: GameStatus?): Boolean = when {
    status == null -> false
    status is GameStatus.ProbablyLive || status is GameStatus.Checking -> true
    status is GameStatus.JustEnded && status.estimate -> true
    // #605: an Other stream's status (no start): no score of it anywhere (Home, Now playing).
    status is GameStatus.Upcoming && status.startMs == null -> true
    status is GameStatus.Live || status is GameStatus.Final || status is GameStatus.JustEnded -> snapshot.eventId != truthEventId(status)
    // #617: a game not started yet never shows a live or final score (ESPN down, a reused key's old game, a skew); only
    // ESPN's pre-game snapshot (logos, records, ranks, no score) is kept.
    status is GameStatus.Upcoming || status is GameStatus.StartingSoon -> !GameStatus.isPreGame(snapshot)
    else -> false
}
