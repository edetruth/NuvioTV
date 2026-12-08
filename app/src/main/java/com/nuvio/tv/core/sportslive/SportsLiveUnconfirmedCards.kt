package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 *
 * Which game a clock belongs to, and when it starts (#863, #867; owner 2026-12-05):
 * - R3: a source the app saw gone from complete loads of its add-on ([noteLoaded]) for [RELIST_GAP_MS] and then lists again
 *   is a new game: a new clock (an add-on reusing one id for the pair's next meeting). A shorter absence, or one in which the
 *   app made no load (TV off, process dead), keeps the clock (fails closed: the flap band).
 * - R4: the clock starts at the earlier of the first sighting and ESPN's kickoff of the pair's sole meeting in play or over
 *   on ESPN's yesterday or today ([noteStarted]): read for the clock only, never a score. It only ever moves earlier.
 * - R5: a card a score source matched is sighted too (never capped while matched), so it keeps its real clock once the match
 *   lapses (ESPN's Eastern midnight, an inferred-sport card).
 */
class SportsLiveUnconfirmedCards(
    private val enabled: Boolean = UNCONFIRMED_CARD_CAP,
    /** The lists' sport inference ([SportsLiveHomeLiveNow.infer]): what the cap is judged on. */
    private val infer: (SportsLiveItem) -> SportsLiveItem = { SportsLiveHomeLiveNow.infer(it) }
) {

    /**
     * A source's first sighting, when it was last listed, the cap its card was judged with then, and (R3) the first complete
     * load of its add-on without it since it was last listed (null: listed in every complete load since).
     */
    data class Sighting(val firstMs: Long, val lastMs: Long, val capMs: Long, val goneSinceMs: Long? = null)

    /** ESPN's kickoff [startMs] and when it was last heard (#885: it counts for [RELIST_GAP_MS], then it is another game's). */
    private class Kickoff(val startMs: Long, val heardMs: Long)

    private val seen = LinkedHashMap<String, Sighting>()
    // R4: ESPN kickoffs heard for a source ([keyOf]) before the lists sighted it (a fresh process: the scores answer first).
    private val kickoffs = HashMap<String, Kickoff>()
    // #886: the sources ([keyOf]) capped since a score source last matched them ([noteMatched]).
    private val cappedKeys = HashSet<String>()
    private val revision = MutableStateFlow(0)

    /**
     * Moves each time a kickoff moves a clock earlier ([noteStarted]) or a score source matches a capped card ([noteMatched]),
     * so the lists build again at once.
     */
    val changes: StateFlow<Int> = revision.asStateFlow()
    private var onChange: ((Map<String, Sighting>) -> Unit)? = null
    private var savedAtMs = Long.MIN_VALUE

    /** True when [card] (raw or inferred, the same verdict) is capped at [nowMs]; notes the sighting of each of its sources. */
    fun capped(card: SportsLiveItem, nowMs: Long, matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents.shared): Boolean {
        if (!enabled || !eligible(card)) return false
        // R5: sighted before the matched check, so a card confirmed all evening keeps its clock once the match lapses.
        val (first, cap) = sighted(card, nowMs)
        if (isMatched(card, nowMs, matched)) return false
        if (nowMs - first <= cap) return false
        noteCapped(card)
        return true
    }

    @Synchronized
    private fun noteCapped(card: SportsLiveItem) {
        if (cappedKeys.size >= MAX_KEPT) cappedKeys.clear()
        sourcesOf(card).mapTo(cappedKeys, ::keyOf)
    }

    /** #886: a score source matched the card's sources [keys] (each [keyOf]): a capped one is live again, told once. */
    @Synchronized
    fun noteMatched(keys: List<String>) {
        if (cappedKeys.removeAll(keys.toSet())) revision.value += 1
    }

    /**
     * When the next of [cards] not capped yet will be ([capped]), or null when none will. For a wake, never a poll. A card
     * not sighted yet counts as first seen at [nowMs] only when [unsighted]. A card a score source matched is waited for until
     * its match has run out too (#886).
     */
    @Synchronized
    fun nextChangeAt(
        cards: List<SportsLiveItem>,
        nowMs: Long,
        unsighted: Boolean = true,
        matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents.shared
    ): Long? {
        if (!enabled) return null
        return cards.asSequence().filter { eligible(it) }.mapNotNull { card ->
            val kept = keptOf(card, nowMs)
            val heard = heardOf(card, nowMs)
            if (kept == null && heard == null && !unsighted) return@mapNotNull null
            val first = minOf(kept?.first ?: nowMs, heard ?: Long.MAX_VALUE)
            val cap = kept?.second ?: capOf(card)
            val matchEnd = sourcesOf(card).mapNotNull { matched.untilOf(it.streamKey, nowMs) }.maxOrNull()
            maxOf(first + cap + 1, matchEnd ?: Long.MIN_VALUE).takeIf { it > nowMs }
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

    /**
     * R3: [addonIds]' claimed game catalogs all answered in a full load at [nowMs] (never the early list, a failed or carried
     * catalog), listing [listed]. Each kept source of those add-ons not listed is marked gone from this load on (kept if
     * already); one listed again after [RELIST_GAP_MS] gone is forgotten (a new game), sooner its absence ends.
     */
    @Synchronized
    fun noteLoaded(addonIds: Set<String>, listed: List<SportsLiveItem>, nowMs: Long) {
        if (!enabled || addonIds.isEmpty()) return
        val present = listed.asSequence().flatMap { sourcesOf(it).asSequence() }.filter { it.addonId in addonIds }.mapTo(HashSet(), ::keyOf)
        var changed = false
        val entries = seen.entries.iterator()
        while (entries.hasNext()) {
            val entry = entries.next()
            if (addonOf(entry.key) !in addonIds) continue
            val at = entry.value
            val gone = at.goneSinceMs
            when {
                entry.key !in present -> if (gone == null) entry.setValue(at.copy(goneSinceMs = nowMs)) else continue
                gone == null -> continue
                nowMs - gone >= RELIST_GAP_MS -> entries.remove()
                else -> entry.setValue(at.copy(goneSinceMs = null))
            }
            changed = true
        }
        if (changed) onChange?.invoke(HashMap(seen))
    }

    /**
     * R4 (#867): ESPN's kickoff [startMs] of the sole meeting of the pair the card's sources ([keys], each [keyOf]: stream key
     * and sides) play (in play or over, ESPN's yesterday or today). A source's standing sighting counts from it when that is
     * earlier; one not sighted (or no longer standing) counts from it once sighted. Never later, never a score.
     */
    @Synchronized
    fun noteStarted(keys: List<String>, startMs: Long, nowMs: Long) {
        if (!enabled) return
        var moved = false
        for (key in keys) {
            val current = seen[key]?.takeIf { it.holds(nowMs) }
            if (current == null) {
                if (kickoffs.size >= MAX_KEPT) kickoffs.clear()
                val old = kickoffs[key]?.takeIf { it.counts(nowMs) }
                if (old == null || startMs <= old.startMs) kickoffs[key] = Kickoff(startMs, nowMs)
            } else if (startMs < current.firstMs) {
                seen[key] = current.copy(firstMs = startMs)
                moved = true
            }
        }
        if (moved) {
            onChange?.invoke(HashMap(seen))
            revision.value += 1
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

    private fun heardOf(card: SportsLiveItem, nowMs: Long): Long? =
        sourcesOf(card).mapNotNull { kickoffs[keyOf(it)]?.takeIf { k -> k.counts(nowMs) }?.startMs }.minOrNull()?.takeIf { it <= nowMs }

    private fun Kickoff.counts(nowMs: Long): Boolean = nowMs - heardMs < RELIST_GAP_MS

    @Synchronized
    private fun sighted(card: SportsLiveItem, nowMs: Long): Pair<Long, Long> {
        val kept = keptOf(card, nowMs)
        // R4: a kickoff heard before the first sighting starts the clock.
        val heard = heardOf(card, nowMs)
        val first = minOf(kept?.first ?: nowMs, heard ?: Long.MAX_VALUE)
        val cap = kept?.second ?: capOf(card)
        var added = false
        for (source in sourcesOf(card)) {
            val key = keyOf(source)
            // #885: heard before the sightings were restored, a kickoff is the standing sighting's, never the next meeting's.
            val kickoff = kickoffs.remove(key)?.takeIf { it.counts(nowMs) && it.startMs <= nowMs }?.startMs
            var old = seen[key]?.takeIf { it.holds(nowMs) }
            if (old != null && kickoff != null && kickoff < old.firstMs) {
                old = old.copy(firstMs = kickoff)
                seen[key] = old
                added = true
            }
            if (old == null) {
                if (seen.size >= MAX_KEPT) prune(nowMs)
                seen[key] = Sighting(first, nowMs, cap)
                added = true
            } else if (nowMs > old.lastMs || old.goneSinceMs != null) {
                // R3: listed again within RELIST_GAP_MS: its absence ends, the clock stays.
                seen[key] = old.copy(lastMs = maxOf(nowMs, old.lastMs), goneSinceMs = null)
            }
        }
        // #857: saved on a new sighting, and at least every SAVE_EVERY_MS so a restart finds the last-seen times.
        if (added || nowMs - savedAtMs >= SAVE_EVERY_MS) {
            savedAtMs = nowMs
            onChange?.invoke(HashMap(seen))
        }
        return first to cap
    }

    // A sighting stands while its source was listed within FORGET_AFTER_MS, not dated after [nowMs] (a clock set back), and not
    // seen gone for RELIST_GAP_MS (R3: listed again, it is a new game).
    private fun Sighting.holds(nowMs: Long): Boolean =
        firstMs <= nowMs && nowMs - lastMs <= FORGET_AFTER_MS && (goneSinceMs == null || nowMs - goneSinceMs < RELIST_GAP_MS)

    /** Restores the sightings kept from an earlier run ([saved], [decode]) and hands every change to [onChange] from then on. */
    @Synchronized
    fun install(saved: Map<String, Sighting>, nowMs: Long, onChange: (Map<String, Sighting>) -> Unit) {
        var moved = false
        for ((key, at) in saved) {
            if (nowMs - at.lastMs > FORGET_AFTER_MS || at.goneSinceMs != null && nowMs - at.goneSinceMs >= RELIST_GAP_MS) continue
            val mine = seen[key]
            val merged = if (mine == null) at else Sighting(minOf(mine.firstMs, at.firstMs), maxOf(mine.lastMs, at.lastMs), maxOf(mine.capMs, at.capMs), mine.goneSinceMs)
            // #887: a source already judged whose clock or cap moves is told: the lists and Home's deadline were built on the old one.
            if (mine != null && (merged.firstMs != mine.firstMs || merged.capMs != mine.capMs)) moved = true
            seen[key] = merged
        }
        if (moved) revision.value += 1
        this.onChange = onChange
    }

    /** Forgets every sighting (tests: the shared instance holds them for the whole run, #858). */
    @Synchronized
    internal fun clear() {
        seen.clear()
        kickoffs.clear()
        cappedKeys.clear()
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

        /**
         * R3 (#863, owner 2026-12-05 Q1): a source seen gone from complete loads of its add-on this long, then listed again, is
         * a new game. Shorter absences are mostly the add-on dropping and re-listing one game (feed lab, 11-24..12-05).
         */
        const val RELIST_GAP_MS = 12 * 60 * 60_000L

        /** #857: the last-seen times are saved at least this often while cards are judged. */
        const val SAVE_EVERY_MS = 10 * 60_000L

        private const val MAX_KEPT = 2_000
        private const val NEWLINE = "\n"
        private const val GONE = "g"
        private val NOT_LETTERS = Regex("[^\\p{L}]+")

        /** What every surface uses (Live now, Home, the player panel, alerts), so they agree. */
        val shared = SportsLiveUnconfirmedCards()

        /** A listed-live game card with no time of day on any source, no channel, replay or live coverage. */
        fun eligible(card: SportsLiveItem): Boolean =
            card.kind == SportsLiveKind.EVENTS && !card.isChannel && card.isLive &&
                SportsLiveEndedGames.timedStart(card) == null &&
                !SportsLiveTruth.isLiveCoverage(card, SportsLiveTruthConfig.DEFAULT_LIVE_COVERAGE_WORDS)

        private fun sourcesOf(card: SportsLiveItem): List<SportsLiveItem> = (listOf(card) + card.alternates).filter { !it.isChannel }

        private fun isMatched(card: SportsLiveItem, nowMs: Long, matched: SportsLiveMatchedEvents): Boolean =
            sourcesOf(card).any { matched.leagueOf(it.streamKey, nowMs) != null }

        // The add-on of a kept key ([keyOf]: its stream key "addonId|metaId", a tab, the game).
        private fun addonOf(key: String): String = key.substringBefore('|')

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

        /** One line per sighting: "firstMs,lastMs,capMs,g<goneSinceMs or ->,key" (the key last: it may hold commas). */
        fun encode(seen: Map<String, Sighting>): String =
            seen.entries.joinToString(NEWLINE) { (key, at) -> "${at.firstMs},${at.lastMs},${at.capMs},$GONE${at.goneSinceMs ?: "-"},$key" }

        /** Reads [encode]'s text, and a line saved before the gone mark ("firstMs,lastMs,capMs,key"); a line it cannot read is skipped. */
        fun decode(stored: String?): Map<String, Sighting> = stored.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split(',', limit = 4)
            val first = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val last = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            val cap = parts.getOrNull(2)?.toLongOrNull() ?: return@mapNotNull null
            var rest = parts.getOrNull(3) ?: return@mapNotNull null
            var gone: Long? = null
            val mark = rest.substringBefore(',', missingDelimiterValue = "")
            if (mark == "$GONE-" || (mark.startsWith(GONE) && mark.drop(GONE.length).toLongOrNull() != null)) {
                gone = mark.drop(GONE.length).toLongOrNull()
                rest = rest.substringAfter(',')
            }
            val key = rest.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            key to Sighting(first, last, cap, gone)
        }.toMap()
    }
}
