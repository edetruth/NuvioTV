package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * The ESPN game each source ([com.nuvio.tv.domain.model.SportsLiveItem.streamKey]) was matched to, by the score repository
 * (live.23, TV report #10: the WSL game Chelsea at Liverpool showed as three rows, two labelled Premier League). Copies
 * matched to one ESPN event are one game whatever their addons call it: the next list build merges them
 * ([SportsLiveItemBucketer.merge]), shown as the copy that names the event's league. Bounded, thread-safe.
 *
 * A match lasts while its source is listed ([retain], live.23 review B3) and until ESPN's day changes: an addon that
 * re-uses an item id for a later game must never merge it by yesterday's match. Read, it counts only until the next Eastern
 * midnight after ESPN last confirmed it, or [SportsLiveNoEspnGames.ACROSS_MIDNIGHT_MS] after that when later (#886), so one
 * left over while no score is polled (Scores off, ESPN down) never keeps a card live.
 */
class SportsLiveMatchedEvents {

    private class Match(val eventId: String, val league: EspnLeague, val untilMs: Long)

    private val matches = LinkedHashMap<String, Match>()
    private val revisionFlow = MutableStateFlow(0L)
    /** ESPN's (US Eastern) day of the matches kept. */
    private var day: LocalDate? = null

    /**
     * Bumped when a source joins an ESPN game another source already holds (copies that now merge): lists are built
     * again ([SportsLiveSharedBuckets.matchChanges], debounced). A poll that matches the same game again changes nothing.
     */
    val revision: StateFlow<Long> = revisionFlow.asStateFlow()

    @Synchronized
    fun record(sourceKeys: Collection<String>, event: ScoreSnapshot, nowMs: Long = System.currentTimeMillis()) {
        val today = espnDay(nowMs)
        // #863 B8: a new ESPN day drops yesterday's matches: the lists build again once (a lapsed match may now be capped).
        if (day != today && matches.isNotEmpty()) {
            matches.clear()
            revisionFlow.value += 1
        }
        day = today
        var changed = false
        val untilMs = maxOf(EspnDay.startMs(today.plusDays(1)), nowMs + SportsLiveNoEspnGames.ACROSS_MIDNIGHT_MS)
        // Soccer/all's games keep their own competition: the league a copy would name.
        val league = if (event.league == com.nuvio.tv.core.sportslive.scores.EspnLeagueMap.SOCCER_ALL &&
            event.leagueSlug != event.league.league
        ) EspnLeague("soccer", event.leagueSlug) else event.league
        for (key in sourceKeys) {
            val old = matches[key]
            if (old?.eventId == event.eventId) {
                matches[key] = Match(old.eventId, old.league, untilMs)
                continue
            }
            matches.remove(key)
            if (matches.size >= MAX_KEPT) matches.remove(matches.keys.first())
            matches[key] = Match(event.eventId, league, untilMs)
            changed = true
        }
        if (changed && matches.values.count { it.eventId == event.eventId } > 1) revisionFlow.value += 1
    }

    private fun held(key: String, nowMs: Long): Match? = matches[key]?.takeIf { nowMs < it.untilMs }

    /** True when the sources [a] and [b] are matched to the same ESPN event at [nowMs]. */
    @Synchronized
    fun sameEvent(a: String, b: String, nowMs: Long): Boolean {
        val x = held(a, nowMs) ?: return false
        val y = held(b, nowMs) ?: return false
        return x.eventId == y.eventId
    }

    /** The league of the ESPN event source [key] is matched to at [nowMs]; null when none. */
    @Synchronized
    fun leagueOf(key: String, nowMs: Long): EspnLeague? = held(key, nowMs)?.league

    /** Until when the match of source [key] holds; null when none holds at [nowMs]. */
    @Synchronized
    fun untilOf(key: String, nowMs: Long): Long? = held(key, nowMs)?.untilMs

    /** Forgets the matches of [sourceKeys] (#1228: a sole-meeting match withdrawn, so its copies no longer merge). */
    @Synchronized
    fun forget(sourceKeys: Collection<String>) {
        matches.keys.removeAll(sourceKeys.toSet())
    }

    /** Forgets the matches of sources no longer listed: [listed] are the source keys of the newest load. */
    @Synchronized
    fun retain(listed: Set<String>, unread: (String) -> Boolean = { false }) {
        // [unread]: a source whose catalog failed this load (live.23 review L3) is not gone, only unread: it stays.
        matches.keys.retainAll { it in listed || unread(it) }
    }

    @Synchronized
    internal fun clear() = matches.clear()

    companion object {
        private const val MAX_KEPT = 2_000

        /** ESPN's day at [nowMs]: its scoreboards are filed by US Eastern date ([EspnDay]). */
        internal fun espnDay(nowMs: Long): LocalDate = EspnDay.of(nowMs)

        /** What every list uses. */
        val shared = SportsLiveMatchedEvents()
    }
}
