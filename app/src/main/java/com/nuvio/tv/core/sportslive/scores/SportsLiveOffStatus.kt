package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.SportsLiveLiveDuration

/**
 * live.29 step 2c, Scores Off = "C-start": ESPN may tell an Off profile that a game HAS STARTED, nothing else. A game turns
 * red LIVE once ESPN says it is in play; it ends ONLY by the clock (the #454 formula: expected length + late start +
 * buffer), never early from a final, a grey or a feed that stops answering. No score, clock or result ever; the only other
 * words are the approved "Postponed" / "Cancelled". Pure: the repository keeps the [Seen] memory and calls [served].
 */
object SportsLiveOffStatus {

    /** Status-only reads of a started-but-unconfirmed game: at most this often (10-60 requests an hour). */
    const val CHECK_MS = 2 * 60_000L

    /** What ESPN told us about one card's game: first seen in play at [seenAt], or (never in play) postponed / cancelled. */
    data class Seen(
        val eventId: String,
        val league: EspnLeague,
        val startMs: Long?,
        val seenAt: Long,
        /** "Postponed" or "Cancelled" for a game never seen in play; null once it was seen in play. */
        val offWord: String?
    ) {
        val inPlay: Boolean get() = offWord == null
    }

    /** The only words an Off profile may be told about a game that is not on (nothing about delays or suspensions). */
    fun approvedOffWord(text: String?): String? {
        val t = text?.trim()?.lowercase().orEmpty()
        return when {
            t.startsWith("postponed") -> "Postponed"
            t.startsWith("canceled") || t.startsWith("cancelled") -> "Cancelled"
            else -> null
        }
    }

    /** The clock end: [league]'s expected length + late start + buffer (#454), from the game's start. */
    fun limitMs(sport: String?): Long = SportsLiveGameLength.ofEspnSport(sport.orEmpty()) + SportsLiveLiveDuration.OVERDUE_BUFFER_MS

    /** When [seen] is dropped: the clock end from its start (or from when it was first seen when ESPN gave no time). */
    fun endsAt(seen: Seen): Long = (seen.startMs ?: seen.seenAt) + limitMs(seen.league.sport)

    /** [event] (a schedule-only copy) as what ESPN told us, or null: only "in play" and the two approved words count. */
    fun observe(event: ScoreSnapshot, nowMs: Long): Seen? {
        val start = event.startMs?.takeIf { event.timeValid }
        return when (event.state) {
            ScoreState.IN -> Seen(event.eventId, event.league, start, nowMs, offWord = null)
            ScoreState.OFF -> approvedOffWord(event.clockText)?.let { Seen(event.eventId, event.league, start, nowMs, it) }
            else -> null
        }
    }

    /** [old] updated by a new [fresh] answer: in play wins over a postponement; a final or silence never ends it. */
    fun merge(old: Seen?, fresh: Seen?): Seen? = when {
        fresh == null -> old
        old == null -> fresh
        old.inPlay -> old
        fresh.inPlay -> fresh
        else -> old
    }

    /**
     * The status to serve for [seen] at [nowMs], and when it next changes (null: never). In play: served once the profile's
     * score delay [delayMs] has passed since it was first seen (a watched game's picture runs behind, F2: never ahead of the
     * picture), until the clock end, then dropped for good. Postponed / Cancelled: served at once (no result), until the
     * clock end. A status only: never a score, clock or final.
     */
    fun served(seen: Seen, nowMs: Long, delayMs: Long): Pair<SpineStatus?, Long?> {
        val end = endsAt(seen)
        if (nowMs >= end) return null to null
        val readyAt = if (seen.inPlay) seen.seenAt + delayMs else seen.seenAt
        if (nowMs < readyAt) return null to minOf(readyAt, end)
        val status = SpineStatus(
            eventId = seen.eventId,
            state = if (seen.inPlay) ScoreState.IN else ScoreState.OFF,
            held = false,
            startMs = seen.startMs,
            mayResume = false,
            kept = false,
            offText = seen.offWord
        )
        return status to end
    }
}
