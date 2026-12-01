package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.CoveredLeagues
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * #683 item 1 (LIVE too early, the class): a source's clock offset, learned from the games ESPN does match, applied to its
 * listings ESPN cannot match. Feed lab 2026-11-29: one addon stamped whole catalogs 5 h early (local time written as UTC),
 * every sport, while it marked the rows live; the next day it was right. A listing ESPN matches gets ESPN's start through
 * its own match ([SportsLiveEspnStarts], live.20); the same catalog's cricket, youth or no-league rows had nothing.
 *
 * A source is an addon's catalog ([SportsLiveSourceReliability.keyOf]). Each match the score repository makes (any tracked
 * card, Scores on or off) is one sample per listing: its listed start minus ESPN's ([note]). The source's offset is the
 * samples' median rounded to half an hour, used only when all of these hold ([offsetOf]):
 * - at least [MIN_SAMPLES] listings, each sampled within the last [SAMPLE_TTL_MS] (newest sample per listing);
 * - at least [AGREEMENT] of them within [TOLERANCE_MS] of it (a catalog with some rows right and some wrong is left alone);
 * - the listings are early by [MIN_OFFSET_MS] to [MAX_OFFSET_MS]. Never a source that lists late.
 * Otherwise nothing changes. An offset only ever holds a LIVE back: a listing is moved ([shiftedStart]) only while its
 * listing has it live (a row it has ended or upcoming is never made live by it), when its own source has an offset, it has
 * a timed start, no match of its own was seen ([SAMPLE_TTL_MS]: a game ESPN matched, in play or not, keeps what its own match says),
 * and ESPN can say nothing of it: no covered league and no tennis tour, or ESPN's boards for it answered without it
 * ([noteUnmatched]). A listing ESPN may still match is never moved before it was asked, so it is tracked and matched as
 * listed: the evidence stays fresh, and a source that fixes its clock stops agreeing within a few matches.
 * Never a score, never stored on the device. Thread-safe.
 */
class SportsLiveSourceClock {

    private class Sample(val deltaMs: Long, val atMs: Long)

    /** Source key to (listing key to its newest sample), oldest listing first. */
    private val samples = HashMap<String, LinkedHashMap<String, Sample>>()
    /** Listing key to when ESPN last matched it. */
    private val anchored = LinkedHashMap<String, Long>()
    /** Listing key to when ESPN's boards for it last answered without it. */
    private val unmatched = LinkedHashMap<String, Long>()
    /** Source key to its offset as last worked out, and until when that holds without a new sample. */
    private val cache = HashMap<String, Pair<Long?, Long>>()
    private val revisionFlow = MutableStateFlow(0L)
    /** Any sample at all: the lists' common case (no source has one) costs one read. */
    @Volatile
    private var any = false

    /** Bumped when a source's offset changes (comes, goes or moves): lists are built again. */
    val revision: StateFlow<Long> = revisionFlow.asStateFlow()

    /** One listing of a matched card: its source ([SportsLiveSourceReliability.keyOf]), its key and its own timed start. */
    data class Listing(val sourceKey: String, val listingKey: String, val listedStartMs: Long)

    /** ESPN matched the card of [listings] to [event] at [nowMs]: one sample per listing, when ESPN has a kick-off time. */
    @Synchronized
    fun note(listings: Collection<Listing>, event: ScoreSnapshot, nowMs: Long) {
        val espnStart = event.startMs?.takeIf { event.timeValid } ?: return
        if (listings.isEmpty()) return
        any = true
        val touched = HashSet<String>()
        for (listing in listings) {
            unmatched.remove(listing.listingKey)
            anchored.remove(listing.listingKey)
            if (anchored.size >= MAX_LISTINGS) anchored.remove(anchored.keys.first())
            anchored[listing.listingKey] = nowMs
            val delta = listing.listedStartMs - espnStart
            // A sample further off than any offset is another game of the same names, not a clock.
            if (abs(delta) > MAX_OFFSET_MS) continue
            val bySource = samples[listing.sourceKey] ?: run {
                if (samples.size >= MAX_SOURCES) samples.remove(samples.keys.first())?.let { cache.clear() }
                LinkedHashMap<String, Sample>().also { samples[listing.sourceKey] = it }
            }
            bySource.remove(listing.listingKey)
            if (bySource.size >= MAX_SAMPLES_PER_SOURCE) bySource.remove(bySource.keys.first())
            bySource[listing.listingKey] = Sample(delta, nowMs)
            touched += listing.sourceKey
        }
        var changed = false
        for (source in touched) {
            val before = cache.remove(source)?.first
            if (offsetLocked(source, nowMs) != before) changed = true
        }
        if (changed) revisionFlow.value += 1
    }

    /** Every board ESPN has for the card of [listings] answered at [nowMs] without its game. */
    @Synchronized
    fun noteUnmatched(listings: Collection<Listing>, nowMs: Long) {
        var changed = false
        for (listing in listings) {
            val known = unmatched.remove(listing.listingKey) != null
            if (unmatched.size >= MAX_LISTINGS) unmatched.remove(unmatched.keys.first())
            unmatched[listing.listingKey] = nowMs
            if (!known && samples.containsKey(listing.sourceKey) && offsetLocked(listing.sourceKey, nowMs) != null) changed = true
        }
        if (changed) revisionFlow.value += 1
    }

    /** [sourceKey]'s learned offset at [nowMs] (negative: its listings are that early), or null when it has none. */
    @Synchronized
    fun offsetOf(sourceKey: String, nowMs: Long): Long? = offsetLocked(sourceKey, nowMs)

    /** True when ESPN matched the listing [listingKey] within [SAMPLE_TTL_MS] of [nowMs]. */
    @Synchronized
    fun isAnchored(listingKey: String, nowMs: Long): Boolean = anchored[listingKey]?.let { nowMs - it <= SAMPLE_TTL_MS } == true

    /** True when ESPN's boards answered without the listing [listingKey] within [SAMPLE_TTL_MS] of [nowMs]. */
    @Synchronized
    fun isUnmatched(listingKey: String, nowMs: Long): Boolean = unmatched[listingKey]?.let { nowMs - it <= SAMPLE_TTL_MS } == true

    /**
     * [item]'s start corrected by its source's offset, or null when it stays as listed: a channel, a replay, no timed start
     * of its own, a source with no offset ([offsetOf]), a listing ESPN matched, or one ESPN routes and has not yet answered
     * without (it decides that one).
     */
    fun shiftedStart(item: SportsLiveItem, nowMs: Long): Long? {
        if (!any) return null
        if (item.isChannel || item.kind != SportsLiveKind.EVENTS) return null
        val listed = item.listedStartMs ?: return null
        // Live by its own listing now: its status or marker, or its listed clock.
        if (if (item.liveByClock) !SportsLiveItemBucketer.liveByClockAt(listed, nowMs) else !item.isLive) return null
        val offset = offsetOf(SportsLiveSourceReliability.keyOf(item), nowMs) ?: return null
        if (isAnchored(item.streamKey, nowMs)) return null
        if (isUnmatched(item.streamKey, nowMs)) return listed - offset
        if (EspnLeagueMap.tennisLeaguesFor(item).isNotEmpty() || CoveredLeagues.ofSource(item, compute = false).isNotEmpty()) return null
        return listed - offset
    }

    private fun offsetLocked(source: String, nowMs: Long): Long? {
        cache[source]?.let { (offset, validUntil) -> if (nowMs < validUntil) return offset }
        val bySource = samples[source] ?: return null
        bySource.values.removeAll { nowMs - it.atMs > SAMPLE_TTL_MS }
        if (bySource.isEmpty()) {
            samples.remove(source)
            cache.remove(source)
            return null
        }
        val offset = offsetOf(bySource.values.map { it.deltaMs })
        // Holds until the oldest sample expires (or a new one comes, which clears it).
        cache[source] = offset to (bySource.values.minOf { it.atMs } + SAMPLE_TTL_MS + 1)
        return offset
    }

    @Synchronized
    internal fun clear() {
        samples.clear()
        anchored.clear()
        unmatched.clear()
        cache.clear()
        any = false
        revisionFlow.value += 1
    }

    companion object {
        const val SAMPLE_TTL_MS = 6 * 60 * 60_000L
        const val MIN_SAMPLES = 10
        const val AGREEMENT = 0.95
        const val TOLERANCE_MS = 20 * 60_000L
        const val MIN_OFFSET_MS = 60 * 60_000L
        const val MAX_OFFSET_MS = 14 * 60 * 60_000L
        private const val STEP_MS = 30 * 60_000L
        private const val MAX_SOURCES = 200
        private const val MAX_SAMPLES_PER_SOURCE = 64
        private const val MAX_LISTINGS = 2_000

        /** What every list uses. */
        val shared = SportsLiveSourceClock()

        /** The offset [deltas] (listed minus ESPN start) agree on, or null; see the class rules. */
        internal fun offsetOf(deltas: List<Long>): Long? {
            if (deltas.size < MIN_SAMPLES) return null
            val sorted = deltas.sorted()
            val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
            val offset = (median.toDouble() / STEP_MS).roundToLong() * STEP_MS
            if (offset > -MIN_OFFSET_MS || offset < -MAX_OFFSET_MS) return null
            val agree = deltas.count { abs(it - offset) <= TOLERANCE_MS }
            return offset.takeIf { agree >= AGREEMENT * deltas.size }
        }
    }
}
