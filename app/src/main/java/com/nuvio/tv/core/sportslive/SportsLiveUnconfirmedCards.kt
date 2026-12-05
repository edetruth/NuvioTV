package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.Locale

/**
 * #808 (owner 2026-12-04, plan-live34 Q4): an add-on "live" card that has no time of day and no score source confirming it
 * has an end of life. Once it has been listed longer than its sport's longest plausible run ([capOf], the #454 table,
 * #825: cricket 9 h, golf 12 h, an unknown sport 4 h 50), counted from when it was first seen, it is **capped**: it moves to
 * the neutral group (Live now's Other streams, [SportsLiveOtherStreams]; why line [WHY]), never LIVE, never Probably live,
 * never counted, still playable, never dropped while its add-on lists it. Q2: one whose every source's lookups found no
 * stream goes there at once.
 *
 * Never capped: channels, live-coverage streams (RedZone, Court 1: channels in all but kind), replays, a card with a timed
 * start on any source (timed cards keep the overdue rule, [SportsLiveLiveDuration.isOverdue]), or a card a score source
 * matched ([SportsLiveMatchedEvents]): it comes back as soon as a source confirms it.
 *
 * First sightings are kept per source, keyed by its stream key and its title, so a re-listed id with the same title keeps
 * its clock and a retitled one starts again; a merged card counts from its earliest source. A source no longer listed
 * keeps its sighting for twice its cap (as the truth pass's untimed memory). Kept across restarts ([install]). Thread-safe.
 */
class SportsLiveUnconfirmedCards(private val enabled: Boolean = UNCONFIRMED_CARD_CAP) {

    /** A source's first sighting and when it was last listed (a gone source's sighting is forgotten after twice its cap). */
    data class Sighting(val firstMs: Long, val lastMs: Long)

    private val seen = LinkedHashMap<String, Sighting>()
    private var onChange: ((Map<String, Sighting>) -> Unit)? = null

    /**
     * True when [card] is capped at [nowMs] (see the class doc). Notes the sighting of each of its sources.
     * [noStreamKeys]: source keys whose every lookup found no stream (Q2).
     */
    fun capped(
        card: SportsLiveItem,
        nowMs: Long,
        matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents.shared,
        noStreamKeys: Set<String> = emptySet()
    ): Boolean {
        if (!enabled || !eligible(card)) return false
        if (sourcesOf(card).any { matched.leagueOf(it.streamKey) != null }) return false
        val first = firstSeen(card, nowMs)
        if (card.hasEnded(noStreamKeys)) return true
        return nowMs - first > capOf(card)
    }

    /** When the next of [cards] not capped yet will be ([capped]), or null when none will. For a wake, never a poll. */
    @Synchronized
    fun nextChangeAt(cards: List<SportsLiveItem>, nowMs: Long): Long? {
        if (!enabled) return null
        return cards.asSequence().filter(::eligible).mapNotNull { card ->
            val first = sourcesOf(card).mapNotNull { seen[keyOf(it)]?.takeIf { s -> s.holds(card, nowMs) }?.firstMs }.minOrNull() ?: nowMs
            (first + capOf(card) + 1).takeIf { it > nowMs }
        }.minOrNull()
    }

    /** Emits once, then each time one of [cards] becomes capped ([nextChangeAt]); ends when none will. */
    fun wakes(cards: List<SportsLiveItem>, clock: () -> Long = System::currentTimeMillis): Flow<Unit> = flow {
        emit(Unit)
        while (true) {
            val now = clock()
            val next = nextChangeAt(cards, now) ?: break
            delay(next - now)
            emit(Unit)
        }
    }

    @Synchronized
    private fun firstSeen(card: SportsLiveItem, nowMs: Long): Long {
        var changed = false
        val first = sourcesOf(card).minOf { source ->
            val key = keyOf(source)
            val old = seen[key]?.takeIf { it.holds(card, nowMs) }
            if (old == null) {
                if (seen.size >= MAX_KEPT) prune(nowMs)
                seen[key] = Sighting(nowMs, nowMs)
                changed = true
                nowMs
            } else {
                // Saved only now and then: what matters is that a listed source is not forgotten.
                if (nowMs - old.lastMs > SAVE_LAST_EVERY_MS) changed = true
                if (nowMs > old.lastMs) seen[key] = old.copy(lastMs = nowMs)
                old.firstMs
            }
        }
        if (changed) onChange?.invoke(HashMap(seen))
        return first
    }

    // A sighting stands while its source was listed within twice its cap, and not dated after [nowMs] (a clock set back).
    private fun Sighting.holds(card: SportsLiveItem, nowMs: Long): Boolean = firstMs <= nowMs && nowMs - lastMs <= 2 * capOf(card)

    /** Restores the sightings kept from an earlier run ([saved], [decode]) and hands every change to [onChange] from then on. */
    @Synchronized
    fun install(saved: Map<String, Sighting>, nowMs: Long, onChange: (Map<String, Sighting>) -> Unit) {
        for ((key, at) in saved) {
            if (nowMs - at.lastMs > FORGET_AFTER_MS) continue
            val mine = seen[key]
            seen[key] = if (mine == null) at else Sighting(minOf(mine.firstMs, at.firstMs), maxOf(mine.lastMs, at.lastMs))
        }
        this.onChange = onChange
    }

    // Sightings older than any cap could use go; then the oldest, to stay bounded.
    private fun prune(nowMs: Long) {
        seen.values.removeAll { nowMs - it.lastMs > FORGET_AFTER_MS }
        while (seen.size >= MAX_KEPT) seen.remove(seen.keys.first())
    }

    companion object {
        /** #808 rollback switch (plan-live34 2d): false keeps today's lists. */
        const val UNCONFIRMED_CARD_CAP = true

        /** The why line of a capped card (Q1). */
        const val WHY = "Listed by add-on, not confirmed"

        /** Twice the longest cap (golf's 12 h): a source gone this long is forgotten whatever its sport. */
        const val FORGET_AFTER_MS = 24 * 60 * 60_000L
        private const val MAX_KEPT = 2_000
        private const val SAVE_LAST_EVERY_MS = 10 * 60_000L
        private const val NEWLINE = "\n"

        /** What every surface uses (Live now, Home, the player panel, alerts), so they agree. */
        val shared = SportsLiveUnconfirmedCards()

        /** [card]'s cap: the longest its sport plausibly stays live ([SportsLiveLiveDuration.cardMaxLiveMs], #454). */
        fun capOf(card: SportsLiveItem): Long = SportsLiveLiveDuration.cardMaxLiveMs(card)

        /** A listed-live game card with no time of day on any source, no channel, replay or live coverage. */
        fun eligible(card: SportsLiveItem): Boolean =
            card.kind == SportsLiveKind.EVENTS && !card.isChannel && card.isLive &&
                SportsLiveEndedGames.timedStart(card) == null &&
                !SportsLiveTruth.isLiveCoverage(card, SportsLiveTruthConfig.DEFAULT_LIVE_COVERAGE_WORDS)

        private fun sourcesOf(card: SportsLiveItem): List<SportsLiveItem> = (listOf(card) + card.alternates).filter { !it.isChannel }

        private fun keyOf(source: SportsLiveItem): String =
            source.streamKey + "\t" + source.meta.name.trim().lowercase(Locale.ROOT)

        /** One line per sighting: "firstMs,lastMs,key" (the key last: it may hold commas). */
        fun encode(seen: Map<String, Sighting>): String =
            seen.entries.joinToString(NEWLINE) { (key, at) -> "${at.firstMs},${at.lastMs},$key" }

        /** Reads [encode]'s text; a line it cannot read is skipped. */
        fun decode(stored: String?): Map<String, Sighting> = stored.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split(',', limit = 3)
            val first = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val last = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            val key = parts.getOrNull(2)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to Sighting(first, last)
        }.toMap()
    }
}
