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
 * never counted, still playable, never dropped while its add-on lists it. An empty stream lookup is no end (#145: the row
 * stays, dimmed "no streams yet"; Q2's early move is for a dead-link verdict only, #856).
 *
 * Never capped: channels, live-coverage streams (RedZone, Court 1: channels in all but kind), replays, a card with a timed
 * start on any source (timed cards keep the overdue rule, [SportsLiveLiveDuration.isOverdue]), or a card a score source
 * matched ([SportsLiveMatchedEvents]): it comes back as soon as a source confirms it.
 *
 * One verdict whatever the caller holds (review B1): the cap is judged on the card as the lists infer it ([infer]: Live now
 * and the panel hand in inferred cards, Home and the alerts raw ones) and is kept with the first sighting, so a team list
 * landing later never moves one surface's cap before another's.
 *
 * First sightings are kept per source, keyed by its stream key and its two sides (#857: a title whose minute or tag changes
 * keeps its clock; a source retitled for another game starts again); a merged card counts from its earliest source. A
 * sighting is forgotten only after [FORGET_AFTER_MS] unseen, so a card listed for days is not live again each evening the
 * TV is switched on. Kept across restarts ([install]), the last-seen time saved at least every [SAVE_EVERY_MS]. Thread-safe.
 */
class SportsLiveUnconfirmedCards(
    private val enabled: Boolean = UNCONFIRMED_CARD_CAP,
    /** The lists' sport inference ([SportsLiveHomeLiveNow.infer]): what the cap is judged on. */
    private val infer: (SportsLiveItem) -> SportsLiveItem = { SportsLiveHomeLiveNow.infer(it) }
) {

    /** A source's first sighting, when it was last listed, and the cap its card was judged with then. */
    data class Sighting(val firstMs: Long, val lastMs: Long, val capMs: Long)

    private val seen = LinkedHashMap<String, Sighting>()
    private var onChange: ((Map<String, Sighting>) -> Unit)? = null
    private var savedAtMs = Long.MIN_VALUE

    /** True when [card] (raw or inferred, the same verdict) is capped at [nowMs]; notes the sighting of each of its sources. */
    fun capped(card: SportsLiveItem, nowMs: Long, matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents.shared): Boolean {
        if (!enabled || !eligible(card)) return false
        if (sourcesOf(card).any { matched.leagueOf(it.streamKey) != null }) return false
        val (first, cap) = sighted(card, nowMs)
        return nowMs - first > cap
    }

    /**
     * When the next of [cards] not capped yet will be ([capped]), or null when none will. For a wake, never a poll. A card
     * not sighted yet counts as first seen at [nowMs] only when [unsighted] (a card a source matched is never sighted).
     */
    @Synchronized
    fun nextChangeAt(cards: List<SportsLiveItem>, nowMs: Long, unsighted: Boolean = true): Long? {
        if (!enabled) return null
        return cards.asSequence().filter(::eligible).mapNotNull { card ->
            val kept = keptOf(card, nowMs)
            if (kept == null && !unsighted) return@mapNotNull null
            val first = kept?.first ?: nowMs
            val cap = kept?.second ?: capOf(card)
            (first + cap + 1).takeIf { it > nowMs }
        }.minOrNull()
    }

    /** Emits once, then each time one of [cards] becomes capped ([nextChangeAt]); ends when none will. */
    fun wakes(cards: List<SportsLiveItem>, clock: () -> Long = System::currentTimeMillis): Flow<Unit> = flow {
        emit(Unit)
        // #871: each cap is woken for once, and only from a kept sighting after the first wait (a card no list sighted, as
        // one a score source matched, would otherwise be waited for again a cap later, for ever). The wait is read off
        // [clock] but runs on the scheduler's delay; a clock that has not reached a cap already woken for (a test
        // scheduler, a clock set back) never waits for it again.
        var woken = Long.MIN_VALUE
        while (true) {
            val now = clock()
            val next = nextChangeAt(cards, maxOf(now, woken), unsighted = woken == Long.MIN_VALUE) ?: break
            delay(next - now)
            woken = next
            emit(Unit)
        }
    }

    /** [card]'s cap: the longest its sport, as the lists infer it, plausibly stays live (#454 table). */
    fun capOf(card: SportsLiveItem): Long =
        SportsLiveLiveDuration.cardMaxLiveMs(infer(card).copy(alternates = card.alternates.map(infer)))

    // The card's earliest kept sighting and the longest cap kept with its sources; null when none is kept.
    private fun keptOf(card: SportsLiveItem, nowMs: Long): Pair<Long, Long>? {
        val kept = sourcesOf(card).mapNotNull { seen[keyOf(it)]?.takeIf { s -> s.holds(nowMs) } }
        if (kept.isEmpty()) return null
        return kept.minOf { it.firstMs } to kept.maxOf { it.capMs }
    }

    @Synchronized
    private fun sighted(card: SportsLiveItem, nowMs: Long): Pair<Long, Long> {
        val kept = keptOf(card, nowMs)
        val first = kept?.first ?: nowMs
        val cap = kept?.second ?: capOf(card)
        var added = false
        for (source in sourcesOf(card)) {
            val key = keyOf(source)
            val old = seen[key]?.takeIf { it.holds(nowMs) }
            if (old == null) {
                if (seen.size >= MAX_KEPT) prune(nowMs)
                seen[key] = Sighting(first, nowMs, cap)
                added = true
            } else if (nowMs > old.lastMs) {
                seen[key] = old.copy(lastMs = nowMs)
            }
        }
        // #857: saved on a new sighting, and at least every SAVE_EVERY_MS so a restart finds the last-seen times.
        if (added || nowMs - savedAtMs >= SAVE_EVERY_MS) {
            savedAtMs = nowMs
            onChange?.invoke(HashMap(seen))
        }
        return first to cap
    }

    // A sighting stands while its source was listed within FORGET_AFTER_MS, and not dated after [nowMs] (a clock set back).
    private fun Sighting.holds(nowMs: Long): Boolean = firstMs <= nowMs && nowMs - lastMs <= FORGET_AFTER_MS

    /** Restores the sightings kept from an earlier run ([saved], [decode]) and hands every change to [onChange] from then on. */
    @Synchronized
    fun install(saved: Map<String, Sighting>, nowMs: Long, onChange: (Map<String, Sighting>) -> Unit) {
        for ((key, at) in saved) {
            if (nowMs - at.lastMs > FORGET_AFTER_MS) continue
            val mine = seen[key]
            seen[key] = if (mine == null) at else Sighting(minOf(mine.firstMs, at.firstMs), maxOf(mine.lastMs, at.lastMs), maxOf(mine.capMs, at.capMs))
        }
        this.onChange = onChange
    }

    /** Forgets every sighting (tests: the shared instance holds them for the whole run, #858). */
    @Synchronized
    internal fun clear() {
        seen.clear()
        savedAtMs = Long.MIN_VALUE
    }

    // Sightings no longer kept go; then the oldest, to stay bounded.
    private fun prune(nowMs: Long) {
        seen.values.removeAll { nowMs - it.lastMs > FORGET_AFTER_MS }
        while (seen.size >= MAX_KEPT) seen.remove(seen.keys.first())
    }

    companion object {
        /** #808 rollback switch (plan-live34 2d): false keeps today's lists. */
        const val UNCONFIRMED_CARD_CAP = true

        /** The why line of a capped card (Q1). */
        const val WHY = "Listed by add-on, not confirmed"

        /**
         * #857: a source unseen this long is forgotten (a new listing then starts a new clock). Two days, so a card listed
         * for days keeps its clock across a TV switched off between evenings.
         */
        const val FORGET_AFTER_MS = 48 * 60 * 60_000L

        /** #857: the last-seen times are saved at least this often while cards are judged. */
        const val SAVE_EVERY_MS = 10 * 60_000L

        private const val MAX_KEPT = 2_000
        private const val NEWLINE = "\n"
        private val NOT_LETTERS = Regex("[^\\p{L}]+")

        /** What every surface uses (Live now, Home, the player panel, alerts), so they agree. */
        val shared = SportsLiveUnconfirmedCards()

        /** A listed-live game card with no time of day on any source, no channel, replay or live coverage. */
        fun eligible(card: SportsLiveItem): Boolean =
            card.kind == SportsLiveKind.EVENTS && !card.isChannel && card.isLive &&
                SportsLiveEndedGames.timedStart(card) == null &&
                !SportsLiveTruth.isLiveCoverage(card, SportsLiveTruthConfig.DEFAULT_LIVE_COVERAGE_WORDS)

        private fun sourcesOf(card: SportsLiveItem): List<SportsLiveItem> = (listOf(card) + card.alternates).filter { !it.isChannel }

        /**
         * #857: a source's stream key and its two sides, folded and in either order ("Real Madrid vs Barcelona 45'" is the
         * same game as "Real Madrid vs Barcelona"); a teamless listing by its title's letters only (a clock or count in it
         * changes nothing).
         */
        internal fun keyOf(source: SportsLiveItem): String {
            val teams = source.teams ?: SportsLiveTeams.parse(source.meta.name)
            val game = teams?.let { listOf(fold(it.home), fold(it.away)).sorted().joinToString("|") } ?: fold(source.meta.name)
            return source.streamKey + "\t" + game
        }

        private fun fold(text: String): String = NOT_LETTERS.replace(text.lowercase(Locale.ROOT), " ").trim()

        /** One line per sighting: "firstMs,lastMs,capMs,key" (the key last: it may hold commas). */
        fun encode(seen: Map<String, Sighting>): String =
            seen.entries.joinToString(NEWLINE) { (key, at) -> "${at.firstMs},${at.lastMs},${at.capMs},$key" }

        /** Reads [encode]'s text; a line it cannot read is skipped. */
        fun decode(stored: String?): Map<String, Sighting> = stored.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split(',', limit = 4)
            val first = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val last = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            val cap = parts.getOrNull(2)?.toLongOrNull() ?: return@mapNotNull null
            val key = parts.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to Sighting(first, last, cap)
        }.toMap()
    }
}
