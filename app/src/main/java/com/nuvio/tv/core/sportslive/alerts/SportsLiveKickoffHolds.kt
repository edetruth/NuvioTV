package com.nuvio.tv.core.sportslive.alerts

import com.nuvio.tv.core.sportslive.SportsLiveLiveCheck
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream

/**
 * Kickoff alerts wait for a live stream (#162). At kickoff the game's links are probed
 * ([SportsLiveLiveCheck], one link per addon) before "Watch now?" shows:
 * - a live link: the alert fires at once with that link ([Event.Fire]), which Watch plays first;
 * - no link can be checked (none is HLS, e.g. only torrents): the alert fires as before, unchecked; a Probably live
 *   game's (ESPN-first, #533 M3) fires marked [SportsLiveAlert.Kickoff.linksUnchecked], so its card says so;
 * - otherwise it is held and probed again every [RECHECK_MS], for up to [GIVE_UP_MS]; then a quiet note
 *   ([Event.GiveUp]) "‹game› started, but no stream is live yet", whose Remind me in 10 min asks for one
 *   more probe ([remindLater]); that probe always answers, with the prompt or the note again (research 4: a
 *   promise is always kept, even when the answer is "still nothing").
 * - The tip-off heads-up (1b): the first probe of a hold that finds nothing live says so once ([Event.HeadsUp],
 *   "No working stream yet for ‹game› — I'll tell you when one is up"). Every hold that gave it ends in [Event.Fire]
 *   or [Event.GiveUp], unless the game is on screen (the viewer is watching it): never in silence.
 * - A held game with a verified link held elsewhere ([heldLink]: the my-games checks, 1b) fires on the next tick,
 *   unprobed: the prompt comes the moment a link is verified, not at the next minute's probe.
 * A probe that failed outright is retried on the next tick. One game is held once. Main-thread or
 * otherwise serialised use only; [tick] may suspend for the probes.
 */
class SportsLiveKickoffHolds(
    private val probe: suspend (SportsLiveItem) -> SportsLiveLiveCheck.Outcome?,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    /** The verified link [SportsLiveItem] holds now ("▶ Ready", 1b); null: none. */
    private val heldLink: (SportsLiveItem) -> Stream? = { null }
) {
    sealed interface Event {
        val alert: SportsLiveAlert.Kickoff

        /** Show [alert]; [stream] is the live link Watch plays first (null: unchecked). */
        data class Fire(override val alert: SportsLiveAlert.Kickoff, val stream: Stream?) : Event

        /** Nothing came up within [GIVE_UP_MS]: the quiet note. */
        data class GiveUp(override val alert: SportsLiveAlert.Kickoff) : Event

        /** The tip-off heads-up (1b): kickoff, and no working stream yet; the hold goes on. Once per hold. */
        data class HeadsUp(override val alert: SportsLiveAlert.Kickoff) : Event
    }

    private class Held(
        val alert: SportsLiveAlert.Kickoff,
        val sinceMs: Long,
        var nextAtMs: Long,
        /** A last probe asked by Remind me in 10 min: nothing more after it. */
        val last: Boolean = false,
        /** The heads-up was given (or is not for this hold). */
        var headsUpGiven: Boolean = last
    )

    private val held = LinkedHashMap<String, Held>()

    val isEmpty: Boolean get() = held.isEmpty()

    /** Whether [item]'s game is being held. */
    fun isHeld(item: SportsLiveItem): Boolean = SportsLiveAlertEngine.gameKey(item) in held

    /** Holds [alert] until its game has a live link; its first probe runs on the next [tick]. */
    fun hold(alert: SportsLiveAlert.Kickoff) {
        val key = SportsLiveAlertEngine.gameKey(alert.item)
        if (key in held) return
        val now = nowMs()
        held[key] = Held(alert, sinceMs = now, nextAtMs = now)
    }

    /** Remind me in 10 min on the note: one more probe then, firing the alert when a link is live. */
    fun remindLater(alert: SportsLiveAlert.Kickoff) {
        val now = nowMs()
        held[SportsLiveAlertEngine.gameKey(alert.item)] = Held(alert.copy(again = true, noStreamYet = false), sinceMs = now, nextAtMs = now + REMIND_LATER_MS, last = true)
    }

    /** Every hold goes (#256: a profile switch; they were the profile before's). */
    fun clear() {
        held.clear()
    }

    /** [item]'s game no longer needs a probe (it plays, or the viewer opened it). */
    fun drop(item: SportsLiveItem) {
        held.remove(SportsLiveAlertEngine.gameKey(item))
    }

    /**
     * Probes the held games that are due and returns what to show. A game [onScreen] (playing in any player) is
     * dropped unprobed: its reminder is satisfied.
     */
    suspend fun tick(onScreen: (SportsLiveAlert.Kickoff) -> Boolean = { false }): List<Event> {
        val events = ArrayList<Event>()
        held.values.removeAll { onScreen(it.alert) }
        // A link verified meanwhile (1b): the prompt fires now, with that link.
        for ((key, entry) in held.entries.toList()) {
            val link = heldLink(entry.alert.item) ?: continue
            held.remove(key)
            events += Event.Fire(entry.alert, link)
        }
        val due = held.filterValues { nowMs() >= it.nextAtMs }
        for ((key, entry) in due) {
            val outcome = probe(entry.alert.item)
            if (held[key] !== entry) continue
            val now = nowMs()
            when {
                outcome?.live != null -> {
                    held.remove(key)
                    events += Event.Fire(entry.alert, outcome.live)
                }
                // A Probably live game (ESPN-first, #533 M3) fires too, after this one search, saying its links can't be
                // checked: no 20 minutes of silence and searches, no "no stream yet" note that isn't true (Remind me in
                // 10 min's probe included).
                outcome != null && !outcome.checkable && (!entry.last || entry.alert.probable) -> {
                    held.remove(key)
                    events += Event.Fire(if (entry.alert.probable) entry.alert.copy(linksUnchecked = true) else entry.alert, null)
                }
                // Remind me in 10 min's probe: still nothing, so the note says so again (never silence).
                entry.last -> {
                    held.remove(key)
                    events += Event.GiveUp(entry.alert)
                }
                now - entry.sinceMs >= GIVE_UP_MS -> {
                    held.remove(key)
                    events += Event.GiveUp(entry.alert)
                }
                else -> {
                    entry.nextAtMs = now + RECHECK_MS
                    if (outcome != null && !entry.headsUpGiven) {
                        entry.headsUpGiven = true
                        events += Event.HeadsUp(entry.alert)
                    }
                }
            }
        }
        return events
    }

    companion object {
        const val RECHECK_MS = 60_000L
        const val GIVE_UP_MS = 20 * 60_000L
        const val REMIND_LATER_MS = 10 * 60_000L
    }
}
