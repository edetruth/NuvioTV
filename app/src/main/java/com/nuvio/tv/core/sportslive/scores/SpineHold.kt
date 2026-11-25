package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.truth.TruthMemory

/**
 * live.29 #490: a game confirmed in play never flickers LIVE → Probably live on one failed poll, a stale board or a lost
 * feed slot. When a card served in play (IN, or a held final) is served no more, it stays in play, marked
 * [SpineStatus.silent], for [liveHoldMs] after it was last seen in play; a real answer (POST, OFF, PRE) replaces it at once.
 * Past the hold it is dropped: the truth pass shows it Probably live in place (WhyCode.HOLD_EXPIRED). Pure: the hub runs it
 * on every recompute and wakes at [Result.nextChangeAtMs].
 *
 * Note: the repository already serves a failing live board's last answer for up to [ScoreCadence.LIVE_STALE_MS] before it
 * drops the score, so a silent game reads in play for at most that plus [liveHoldMs] (feed lab Q3 tunes the hold).
 */
object SpineHold {

    /** The held statuses by card key, the memory to keep, and when a hold runs out next (null: none, no further work). */
    data class Result(val statuses: Map<String, SpineStatus>, val memory: TruthMemory, val nextChangeAtMs: Long?)

    /**
     * [served] now (by card key), [shown] the previous [Result.statuses], [memory] the previous [Result.memory]. A kept
     * score (a re-open's, not an answer) never renews the hold.
     */
    fun apply(
        served: Map<String, SpineStatus>,
        shown: Map<String, SpineStatus>,
        memory: TruthMemory,
        nowMs: Long,
        liveHoldMs: Long
    ): Result {
        val lastInAt = HashMap(memory.lastInAt)
        val wasIn = HashSet(memory.wasIn)
        val out = LinkedHashMap(served)
        for (status in served.values) {
            if (!status.inPlay()) continue
            wasIn += status.eventId
            if (!status.kept) lastInAt[status.eventId] = nowMs
        }
        for ((key, previous) in shown) {
            if (key in served || !previous.inPlay()) continue
            // Shown in play until this moment: its silence starts now (an earlier silent one keeps its start).
            if (!previous.silent && !previous.kept) lastInAt[previous.eventId] = nowMs
            val since = lastInAt[previous.eventId] ?: continue
            if (nowMs - since < liveHoldMs) out[key] = previous.copy(silent = true)
        }
        val inPlayIds = out.values.filter { it.inPlay() }.mapTo(HashSet()) { it.eventId }
        lastInAt.keys.retainAll(inPlayIds)
        if (wasIn.size > MAX_REMEMBERED) wasIn.retainAll(inPlayIds)
        val next = TruthMemory.nextWake(nowMs, out.values.filter { it.silent }.map { lastInAt[it.eventId]?.plus(liveHoldMs) })
        return Result(out, memory.copy(lastInAt = lastInAt, wasIn = wasIn), next)
    }

    private fun SpineStatus.inPlay(): Boolean = state == ScoreState.IN || held

    private const val MAX_REMEMBERED = 2_000
}

/** How a league's ESPN boards in the spine's window stand now (#489): an answer, a failure, or neither. */
enum class SpineFeedCondition {
    /** Asked, no answer yet (cold open, in flight). */
    WAITING,
    /** A board answered and is fresh. */
    ANSWERED,
    /** The latest request failed (and none of its boards is fresh). */
    FAILING,
    /** Answered before, stale now and not failing: nobody polls it (the player, Home away). Not a failure. */
    PAUSED;

    companion object {
        /** One board's condition: [failures] since its last answer, [fetched] once, [fresh] now. */
        fun of(failures: Int, fetched: Boolean, fresh: Boolean): SpineFeedCondition = when {
            failures > 0 -> FAILING
            fetched && fresh -> ANSWERED
            !fetched -> WAITING
            else -> PAUSED
        }

        /**
         * A league's condition (review S1): its ESPN today's board decides; with today not asked, yesterday's; else
         * WAITING. Tomorrow never stands in for today (a fresh tomorrow must not hide today waiting, failing or paused).
         */
        fun league(today: SpineFeedCondition?, yesterday: SpineFeedCondition?): SpineFeedCondition = today ?: yesterday ?: WAITING

        /** Several boards' condition: any answer counts; then failing, paused, waiting. */
        fun merge(conditions: Collection<SpineFeedCondition>): SpineFeedCondition = when {
            ANSWERED in conditions -> ANSWERED
            FAILING in conditions -> FAILING
            PAUSED in conditions -> PAUSED
            else -> WAITING
        }
    }
}
