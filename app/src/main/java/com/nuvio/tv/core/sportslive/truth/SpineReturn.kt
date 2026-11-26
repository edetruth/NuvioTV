package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * live.29 step 5 (plan §1.5, G8): back from the player. While a player plays, a game served in play whose board nobody
 * asks any more ([apply]'s `unpolled`: no screen collects the scores, or only a hidden screen lists it) is PAUSED, not
 * silent: the #490 hold ([com.nuvio.tv.core.sportslive.scores.SpineHold]) would end it after
 * [SportsLiveTruthConfig.liveHoldMs]. A board still polled (failing, over the feed budget) is never paused: the hold
 * decides (#532 review F1). A kept score (a re-open's, not an answer) is never paused either.
 *
 * - While a player plays, the game it plays keeps its last served status; every other paused game only while its start
 *   plus its usual length ([SportsLiveGameLength]) is ahead (unknown length: not at all), then it waits for the return.
 * - Once the player stops (the return): the game just watched keeps its last served status until its first answer, at
 *   most [SportsLiveTruthConfig.returnGraceMs], whatever its length (overtime, extra time or a rain delay never grey out
 *   at the peak); its answer still passes the score delay and the watch hold. Every other paused game stays in play only
 *   while its usual length runs; a game past it is RESUMING: Checking in place until its first answer, at most
 *   [SportsLiveTruthConfig.checkingMaxMs] ([TruthInputs.resuming]).
 * Any answer (in play, final, scheduled, delayed) ends the pause and the wait at once. Only in-play statuses are kept,
 * so nothing here ever shows a result early. A row no longer listed leaves. Pure: the hub runs it after the hold on
 * every recompute and wakes at [Result.nextChangeAtMs].
 */
object SpineReturn {

    /** A game paused in play: its last served [status], and when its usual length runs out (null: not known). */
    data class Paused(val status: SpineStatus, val endsAtMs: Long?)

    data class State(
        val paused: Map<String, Paused> = emptyMap(),
        /** A player plays now. */
        val playing: Boolean = false,
        /** The card keys of the last player session (the game just watched). */
        val watched: Set<String> = emptySet(),
        /** When the last player stopped; null while one plays, or before any played. */
        val returnedAt: Long? = null,
        /** Card key → since when it waits on its first answer after the return. */
        val resuming: Map<String, Long> = emptyMap(),
        /** Paused games whose usual length ran out while the player played: they wait on an answer at the return. */
        val expired: Set<String> = emptySet()
    )

    /**
     * [statuses]: the held statuses with the paused ones added; [resuming]: the card keys to show Checking until their
     * first answer; [nextChangeAtMs]: when a pause or a wait runs out (null: none, no further work).
     */
    data class Result(val statuses: Map<String, SpineStatus>, val resuming: Set<String>, val state: State, val nextChangeAtMs: Long?)

    /**
     * [held]: the hold's statuses now; [served]: what the repository serves now (each an answer); [previous]: the last
     * [Result.statuses]; [rows]: the listed rows by card key; [unpolled]: the card keys whose boards nobody asks now;
     * [playing]: the card keys the players play now; [anyPlaying]: a player plays (a film plays no card).
     */
    fun apply(
        held: Map<String, SpineStatus>,
        served: Map<String, SpineStatus>,
        previous: Map<String, SpineStatus>,
        rows: Map<String, SportsLiveItem>,
        unpolled: Set<String>,
        playing: Set<String>,
        anyPlaying: Boolean,
        state: State,
        nowMs: Long,
        config: SportsLiveTruthConfig
    ): Result {
        val returning = !anyPlaying && state.playing
        // The session: a new one starts its own watched set; its end is the return.
        val watched = when {
            anyPlaying && state.playing -> state.watched + playing
            anyPlaying -> playing
            else -> state.watched
        }
        val returnedAt = when {
            anyPlaying -> null
            returning -> nowMs
            else -> state.returnedAt
        }
        val paused = HashMap(state.paused)
        val resuming = HashMap(state.resuming)
        val expired = HashSet(state.expired)
        // An answer ends the pause and the wait; a row no longer listed leaves (#532 review F1).
        for (map in listOf<MutableMap<String, *>>(paused, resuming)) map.keys.removeAll { it in served || it !in rows }
        expired.removeAll { it in served || it !in rows }
        // Captured while a player plays, and at the return itself (a session shorter than the hold, review F2): a game
        // shown in play (still held, or just let go by the hold) whose board nobody asks.
        if (anyPlaying || returning) {
            for (key in previous.keys + held.keys) {
                if (key in served || key in paused || key in expired || key !in unpolled) continue
                val row = rows[key] ?: continue
                val status = held[key] ?: previous[key] ?: continue
                if (!status.inPlay() || status.kept) continue
                paused[key] = Paused(status.copy(silent = false), endsAt(row, status))
            }
        }
        if (returning) {
            for (key in expired) resuming.putIfAbsent(key, nowMs)
            expired.clear()
        }
        val out = LinkedHashMap(held)
        val wakes = ArrayList<Long?>()
        val iterator = paused.iterator()
        while (iterator.hasNext()) {
            val (key, entry) = iterator.next()
            val until = when {
                anyPlaying && key in playing -> null
                anyPlaying -> entry.endsAtMs ?: nowMs
                key in watched -> (returnedAt ?: nowMs) + config.returnGraceMs
                else -> entry.endsAtMs ?: nowMs
            }
            if (until == null || nowMs < until) {
                if (key !in out) out[key] = entry.status
                wakes += until
            } else {
                iterator.remove()
                if (anyPlaying) expired += key else resuming[key] = nowMs
            }
        }
        resuming.entries.removeAll { (key, since) -> key in out || nowMs >= since + config.checkingMaxMs }
        wakes += resuming.values.map { it + config.checkingMaxMs }
        val next = State(paused, anyPlaying, watched, returnedAt, resuming, expired)
        return Result(out, resuming.keys.toSet(), next, TruthMemory.nextWake(nowMs, wakes))
    }

    /** When [row]'s usual length runs out, from ESPN's kickoff when it gave one, else the row's; null when not known. */
    private fun endsAt(row: SportsLiveItem, status: SpineStatus): Long? {
        val start = status.startMs ?: SportsLiveEndedGames.timedStart(row) ?: return null
        val length = SportsLiveGameLength.of(row) ?: return null
        return start + length
    }

    private fun SpineStatus.inPlay(): Boolean = state == ScoreState.IN || held
}
