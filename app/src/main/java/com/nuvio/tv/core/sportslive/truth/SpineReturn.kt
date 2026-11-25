package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * live.29 step 5 (plan §1.5, G8): back from the player. While a player plays nobody polls the boards (PAUSED, never
 * failed), so a game served in play that stops being served then is PAUSED here, not silent: it keeps its last served
 * status for as long as the player plays (the #490 hold would end it after [SportsLiveTruthConfig.liveHoldMs]).
 *
 * Once the player stops (the return):
 * - the game just watched keeps its last served status until its first answer, at most
 *   [SportsLiveTruthConfig.returnGraceMs], whatever its length: overtime, extra time or a rain delay never grey out at the
 *   peak. Its answer still passes the score delay and the watch hold, so an end during playback shows only once the
 *   picture got there;
 * - every other paused game stays in play only while its start plus its usual length ([SportsLiveGameLength]) is ahead,
 *   and is then RESUMING: Checking in place until its first answer, at most [SportsLiveTruthConfig.checkingMaxMs]
 *   ([TruthInputs.resuming]).
 * Any answer (in play, final, scheduled, delayed) ends the pause at once. Only in-play statuses are kept, so nothing
 * here ever shows a result early. Pure: the hub runs it after [com.nuvio.tv.core.sportslive.scores.SpineHold] on every
 * recompute and wakes at [Result.nextChangeAtMs].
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
        val resuming: Map<String, Long> = emptyMap()
    )

    /**
     * [statuses]: the held statuses with the paused ones added; [resuming]: the card keys to show Checking until their
     * first answer; [nextChangeAtMs]: when a pause or a wait runs out (null: none, no further work).
     */
    data class Result(val statuses: Map<String, SpineStatus>, val resuming: Set<String>, val state: State, val nextChangeAtMs: Long?)

    /**
     * [held]: SpineHold's statuses now; [previous]: the last [Result.statuses]; [rows]: the rows by card key (for the usual
     * lengths); [playing]: the card keys the players play now; [anyPlaying]: a player plays (a movie plays no card).
     */
    fun apply(
        held: Map<String, SpineStatus>,
        previous: Map<String, SpineStatus>,
        rows: Map<String, SportsLiveItem>,
        playing: Set<String>,
        anyPlaying: Boolean,
        state: State,
        nowMs: Long,
        config: SportsLiveTruthConfig
    ): Result {
        // The session: a new one starts its own watched set; its end is the return.
        val watched = when {
            anyPlaying && state.playing -> state.watched + playing
            anyPlaying -> playing
            else -> state.watched
        }
        val returnedAt = when {
            anyPlaying -> null
            state.playing -> nowMs
            else -> state.returnedAt
        }
        val paused = HashMap(state.paused)
        val resuming = HashMap(state.resuming)
        // An answer ends the pause and the wait.
        paused.keys.removeAll(held.keys)
        resuming.keys.removeAll(held.keys)
        if (anyPlaying) {
            for ((key, status) in previous) {
                if (key in held || key in paused || !status.inPlay()) continue
                paused[key] = Paused(status.copy(silent = false), endsAt(rows[key], status))
            }
        }
        val out = LinkedHashMap(held)
        val wakes = ArrayList<Long?>()
        val iterator = paused.iterator()
        while (iterator.hasNext()) {
            val (key, entry) = iterator.next()
            val until = when {
                anyPlaying -> null
                key in watched -> (returnedAt ?: nowMs) + config.returnGraceMs
                else -> entry.endsAtMs ?: nowMs
            }
            if (until == null || nowMs < until) {
                out[key] = entry.status
                wakes += until
            } else {
                iterator.remove()
                if (!anyPlaying) resuming[key] = nowMs
            }
        }
        resuming.entries.removeAll { (key, since) -> key in out || nowMs >= since + config.checkingMaxMs }
        wakes += resuming.values.map { it + config.checkingMaxMs }
        val next = State(paused, anyPlaying, watched, returnedAt, resuming)
        return Result(out, resuming.keys.toSet(), next, TruthMemory.nextWake(nowMs, wakes))
    }

    /** When [row]'s usual length runs out, from ESPN's kickoff when it gave one, else the row's; null when not known. */
    private fun endsAt(row: SportsLiveItem?, status: SpineStatus): Long? {
        row ?: return null
        val start = status.startMs ?: SportsLiveEndedGames.timedStart(row) ?: return null
        val length = SportsLiveGameLength.of(row) ?: return null
        return start + length
    }

    private fun SpineStatus.inPlay(): Boolean = state == ScoreState.IN || held
}
