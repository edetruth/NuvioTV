package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.sportslive.EndedSignal
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.DrawnCardFooter
import com.nuvio.tv.ui.screens.sportslive.SportsLiveTruthLiveNow

/**
 * live.29 step 7a (#524; spec home-live-row "ESPN-first row"): Home's Live now verdicts read from the truth pass, under
 * the ESPN-first list only. The one producer is Live now's ([SportsLiveTruthLiveNow.rows]), so a game reads the same
 * status, and counts the same, on Live now and on Home (#496). [work] feeds the classic knobs Home's cards and hero
 * already read (waiting, Probably ended, the finals that leave the row, what the count and zap list leave out).
 */
internal data class HomeTruthWork(
    val work: HomeLiveWork,
    /** Each game card's status, by card key (channels have none: their own art). */
    val statuses: Map<String, GameStatus>,
    /** Probably live: listed and playable, never red, never counted ("Probably live" on the card and the hero). */
    val probablyLive: Set<String>,
    /** See all's "N live": the games ESPN serves in play (and a delay after play started), Live now's own count. */
    val liveCount: Int,
    /** Each ended game's first-seen end time, handed to the next pass (Live now's linger rule). */
    val endedSince: Map<String, Long>,
    /** The profile whose snapshot this pass read (review L1): shown only for that profile. */
    val profileId: Int? = null,
    /** Games ESPN serves in play (and a delay after play started): the row's first tier (#580). */
    val countedLive: Set<String> = emptySet()
)

/** Review M3: Home's last ESPN-first pass and when it was made, so a return to Home starts from it (#509's rule). */
internal data class HomeTruthWorkCache(val work: HomeTruthWork, val atMs: Long)

/** Review M3: Home's last ESPN-first pass of this process; null before the first. */
@Volatile
internal var lastHomeTruthWork: HomeTruthWorkCache? = null

/**
 * Review M3: the kept ESPN-first pass when it was made for [profile] and is at most [HOME_LIVE_WORK_MAX_AGE_MS] old at
 * [nowMs]; else null (the cards wait for a fresh pass, never red).
 */
internal fun homeTruthWorkFor(cache: HomeTruthWorkCache?, profile: Any?, nowMs: Long): HomeTruthWork? =
    cache?.takeIf { it.work.profileId == profile && nowMs - it.atMs in 0..HOME_LIVE_WORK_MAX_AGE_MS }?.work

/**
 * Review M1: the hero's eyebrow for a card whose truth [status] reads neither live nor waiting (not started, postponed,
 * over): the one status formatter's words, the same as its card's footer ([homeTruthFooter]). Null for Live, Probably
 * live, Checking and no status: the hero's other rules decide.
 */
internal fun homeTruthWords(status: GameStatus?, strings: GameStatusStrings, timeOf: (Long, Boolean) -> String): String? = when (status) {
    null, is GameStatus.Live, is GameStatus.ProbablyLive, is GameStatus.Checking -> null
    else -> GameStatusText.of(status, null, strings, timeOf).ifEmpty { strings.noStartTime }
}

/** The time words Home's card and hero use for a truth status (the Agenda's short time). */
internal val homeTruthTimeOf: (Long, Boolean) -> String = { startMs, _ -> com.nuvio.tv.ui.screens.sportslive.agendaTimeText(startMs) }

/**
 * [allItems] (every game Home lists and counts; [rowItems] the row's cards among them) read from [snapshot] (the
 * active profile's, already read at [nowMs]). [scores] lend a clock or a final only to the very event a row is attached
 * to. A card the pass has not judged yet is Checking: never red before its pass.
 *
 * - **Leaves the row at once**: an ESPN final (never "Live now" over a final, l24 P1), a row past its linger, and a row
 *   the pass calls no game (Live now's Other streams).
 * - **Stays, labelled**: Probably ended, postponed or cancelled (as classic), Probably live, Checking.
 * - **Left out of the count and the zap list** ([HomeLiveWork.over]): every ended row, postponed or cancelled, no game.
 *   The count itself is the positive list ([liveCount]).
 */
internal fun homeTruthWork(
    rowItems: List<SportsLiveItem>,
    allItems: List<SportsLiveItem>,
    snapshot: TruthSnapshot,
    scores: Map<String, ScoreSnapshot>,
    nowMs: Long,
    endedSince: Map<String, Long> = emptyMap()
): HomeTruthWork {
    val keys = allItems.mapTo(HashSet()) { it.streamKey }
    val judged = allItems + rowItems.filter { it.streamKey !in keys }
    val rows = SportsLiveTruthLiveNow.rows(judged, snapshot, scores, nowMs, endedSince)
    val estimates = rows.ended.filterValues { it.signal == EndedSignal.ESTIMATE }.keys
    // Live coverage (step 6b, Q-G10) is no game: never on Home's row nor in its count, as Other streams.
    val leaves = rows.confirmedOver + rows.dropped + rows.otherStreams + rows.coverage
    val over = rows.ended.keys + rows.notPlaying + rows.dropped + rows.otherStreams + rows.coverage
    val truth = HomeLiveTruth(awaiting = rows.checking, probablyEnded = estimates, deadline = snapshot.nextChangeAtMs)
    val work = HomeLiveWork(truth, ended = leaves, over = over, seen = judged.mapTo(HashSet()) { it.streamKey })
    return HomeTruthWork(
        work = work,
        statuses = rows.statuses,
        probablyLive = rows.probably,
        liveCount = allItems.count { it.streamKey in rows.countedLive },
        endedSince = rows.endedSince,
        countedLive = rows.countedLive
    )
}

/**
 * live.29 step 7a: a card's [footer] made safe for its truth [status] (ESPN-first list): a game the pass does not serve in
 * play is never drawn red ("● Live") whatever its snapshot or listing says; it reads the one status formatter's words
 * ([GameStatusText]: "3:30 PM · in 2 h", "Postponed", "Probably ended"). Null [status] (the classic list, a channel) or
 * [GameStatus.Live] keeps [footer] as it is.
 */
internal fun homeTruthFooter(
    footer: DrawnCardFooter,
    status: GameStatus?,
    strings: GameStatusStrings,
    timeOf: (startMs: Long, hasTimeOfDay: Boolean) -> String
): DrawnCardFooter =
    if (status == null || status is GameStatus.Live || !footer.live) {
        footer
    } else {
        DrawnCardFooter(lead = GameStatusText.of(status, null, strings, timeOf).ifEmpty { strings.noStartTime })
    }
