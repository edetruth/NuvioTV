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
     * score (a re-open's, not an answer) never renews the hold. The caller starts afresh ([shown] and [memory] empty) on
     * a profile switch and when Scores turns Off: an empty [served] there is no silence.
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
        // A fresh answer for the event on another card (POST, OFF, PRE) ends any hold of it (review S2).
        val answeredOut = served.values.filter { !it.inPlay() }.mapTo(HashSet()) { it.eventId }
        for ((key, previous) in shown) {
            if (key in served || !previous.inPlay() || previous.eventId in answeredOut) continue
            // Shown in play until this moment: its silence starts now (an earlier silent one keeps its start), but only
            // if it was seen in play lately (the refresh wake below keeps that true while it is served): after hours
            // asleep, or a clock step, nothing is held (review S2).
            val last = lastInAt[previous.eventId]
            if (!previous.silent && !previous.kept && last != null && nowMs - last in 0..2 * liveHoldMs) {
                lastInAt[previous.eventId] = nowMs
            }
            val since = lastInAt[previous.eventId] ?: continue
            if (nowMs - since in 0 until liveHoldMs) out[key] = previous.copy(silent = true)
        }
        val inPlayIds = out.values.filter { it.inPlay() }.mapTo(HashSet()) { it.eventId }
        lastInAt.keys.retainAll(inPlayIds)
        if (wasIn.size > MAX_REMEMBERED) wasIn.retainAll(inPlayIds)
        // Silent ones wake when their hold runs out; a game served in play wakes once per hold to renew when it was
        // last seen in play, so a silence that starts later is measured from then, not from its last emission.
        val holdEnds = out.values.filter { it.silent }.map { lastInAt[it.eventId]?.plus(liveHoldMs) }
        val renewals = out.values.filter { it.inPlay() && !it.silent && !it.kept }.map { nowMs + liveHoldMs }
        val next = TruthMemory.nextWake(nowMs, holdEnds + renewals)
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
