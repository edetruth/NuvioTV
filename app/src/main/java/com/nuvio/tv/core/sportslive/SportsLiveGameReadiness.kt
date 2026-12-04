package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a check found for a game (#147, 1b): a verified link is held ("▶ Ready"), or no working stream ("No stream yet"). Unknown has no mark. */
enum class SportsLiveReadyMark { READY, NO_STREAM }

/**
 * The "▶ Ready" / "No stream yet" marks (#147, live.20 1b), by full game key ([SportsLiveItem.streamKey], addon|id: two
 * addons may list different games under one raw id, #433; the full player carries it,
 * [com.nuvio.tv.ui.screens.sportslive.SportsLiveExtraSources.gameKeyFor]). In memory only. Thread-safe.
 *
 * HARD RULE (1b): a game is [SportsLiveReadyMark.READY] only while its verified link is held here ([ready]), for
 * [readyMs] from its last verification (the resolve cache's life); OK on it plays that link at once
 * ([heldLink], which the zap resolver's lookup serves first). The link failing anywhere ([linkFailed]) or the hold
 * lapsing takes the mark away. [SportsLiveReadyMark.NO_STREAM] holds no link and stands [noStreamMs].
 * Set by a start's probe race, a first frame (no probe), the my-games checks ([com.nuvio.tv.ui.screens.sportslive.SportsLiveReadyKeeper])
 * and the kickoff probe. Per game, not per link: the per-link marks of #156 are another thing.
 */
class SportsLiveGameReadiness(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val readyMs: Long = SportsLiveStreamThresholds.READY_HOLD_MS,
    private val noStreamMs: Long = SportsLiveStreamThresholds.CHECK_AHEAD_CACHE_MS
) {
    companion object {
        private const val MAX_GAMES = 500

        val shared = SportsLiveGameReadiness()
    }

    private data class Entry(val mark: SportsLiveReadyMark, val atMs: Long, val link: Stream?)

    private val entries = HashMap<String, Entry>()
    private val _marks = MutableStateFlow<Map<String, SportsLiveReadyMark>>(emptyMap())

    /** The marks standing now, by game key; expired ones leave at the next change or [prune]. Read a card through [of]. */
    val marks: StateFlow<Map<String, SportsLiveReadyMark>> = _marks.asStateFlow()

    // Game key -> checks of it running now (a refresh runs a full check inside it).
    private val running = HashMap<String, Int>()
    private val _checking = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The game keys whose link check runs now (live.20): rows show a faint "checking" mark meanwhile, so "not checked
     * yet" reads apart from "checked: no stream". Read a card through [isChecking].
     */
    val checking: StateFlow<Set<String>> = _checking.asStateFlow()

    /** Runs [block], a link check of [gameKey], with [gameKey] in [checking] meanwhile (also when it fails or is cancelled). */
    suspend fun <T> whileChecking(gameKey: String, block: suspend () -> T): T {
        if (gameKey.isBlank()) return block()
        synchronized(this) {
            running[gameKey] = (running[gameKey] ?: 0) + 1
            _checking.value = running.keys.toSet()
        }
        try {
            return block()
        } finally {
            synchronized(this) {
                val left = (running[gameKey] ?: 1) - 1
                if (left > 0) running[gameKey] = left else running.remove(gameKey)
                _checking.value = running.keys.toSet()
            }
        }
    }

    /** True while a link check of [item] (or, merged card, any of its sources) runs. */
    fun isChecking(item: SportsLiveItem): Boolean {
        val ids = _checking.value
        return ids.isNotEmpty() && (listOf(item) + item.alternates).any { it.streamKey in ids }
    }

    /** [link] was verified for [gameKey] now (a probe proved it live, or it reached its first frame): "▶ Ready", holding it. */
    fun ready(gameKey: String, link: Stream) = put(gameKey, Entry(SportsLiveReadyMark.READY, nowMs(), link))

    /** No working stream was found for [gameKey]: "No stream yet"; any held link goes. */
    fun noStream(gameKey: String) = put(gameKey, Entry(SportsLiveReadyMark.NO_STREAM, nowMs(), null))

    private fun put(gameKey: String, entry: Entry) {
        if (gameKey.isBlank()) return
        synchronized(this) {
            entries[gameKey] = entry
            if (entries.size > MAX_GAMES) entries.minByOrNull { it.value.atMs }?.key?.let(entries::remove)
            publish()
        }
    }

    /** [item]'s mark while it stands: READY when it (or, merged card, any of its sources) holds a link, else its own. */
    fun of(item: SportsLiveItem): SportsLiveReadyMark? = synchronized(this) {
        if (heldLinkLocked(item) != null) SportsLiveReadyMark.READY else standing(item.streamKey)?.mark
    }

    private val _mine = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The game keys of my games ([SportsLiveMyGames]) as the my-games keeper last saw them (BUG-F, the user's decision):
     * only their rows say "▶ Ready". Any other game may still be verified (zap-neighbour prefetch, a first frame) and
     * plays its held link, but its row shows nothing; the selected game's stage may still say "Stream ready" ([of]).
     */
    val mine: StateFlow<Set<String>> = _mine.asStateFlow()

    /** My games now ([SportsLiveMyGames.of]), by game key; set by the keeper on each pass. */
    fun setMine(gameKeys: Set<String>) {
        if (gameKeys != _mine.value) _mine.value = gameKeys
    }

    /**
     * [item]'s mark on a list row (Live now, Upcoming, Home, the in-player panel): [of], except "▶ Ready" shows only on
     * my games ([mine], it or a merged source); "No stream yet" is not gated.
     */
    fun rowOf(item: SportsLiveItem): SportsLiveReadyMark? {
        val mark = of(item)
        if (mark != SportsLiveReadyMark.READY) return mark
        val mineIds = _mine.value
        return mark.takeIf { (listOf(item) + item.alternates).any { it.streamKey in mineIds } }
    }

    /** The verified link [item] holds while it is READY (its own, else a merged source's); null otherwise. */
    fun heldLink(item: SportsLiveItem): Stream? = synchronized(this) { heldLinkLocked(item) }

    /** True when [item] (or, merged card, any of its sources) holds a link verified within [ms] (#481: fresh enough to switch on). */
    fun heldWithin(item: SportsLiveItem, ms: Long): Boolean = synchronized(this) {
        val now = nowMs()
        (listOf(item) + item.alternates).any { source ->
            standing(source.streamKey)?.takeIf { it.mark == SportsLiveReadyMark.READY && it.link != null }?.let { now - it.atMs < ms } == true
        }
    }

    /** When [gameKey]'s held link was last verified, while it is held; null otherwise. */
    fun heldAt(gameKey: String): Long? = synchronized(this) {
        standing(gameKey)?.takeIf { it.link != null }?.atMs
    }

    /** A link of [gameKey] failed: when it is the held one, "▶ Ready" goes at once (the hard rule). */
    fun linkFailed(gameKey: String, url: String?) {
        val key = SportsLiveWorkingLinks.linkKey(url) ?: return
        synchronized(this) {
            val held = entries[gameKey]?.link ?: return
            if (SportsLiveWorkingLinks.linkKey(held.getStreamUrl()) != key) return
            entries.remove(gameKey)
            publish()
        }
    }

    /** Drops the marks that no longer stand. */
    fun prune() = synchronized(this) { publish() }

    fun clear() = synchronized(this) {
        entries.clear()
        publish()
    }

    private fun lifeOf(entry: Entry): Long = if (entry.mark == SportsLiveReadyMark.READY) readyMs else noStreamMs

    private fun standing(gameKey: String): Entry? = entries[gameKey]?.takeIf { nowMs() - it.atMs < lifeOf(it) }

    private fun heldLinkLocked(item: SportsLiveItem): Stream? =
        (listOf(item) + item.alternates).firstNotNullOfOrNull { source ->
            standing(source.streamKey)?.takeIf { it.mark == SportsLiveReadyMark.READY }?.link
        }

    private fun publish() {
        val now = nowMs()
        entries.values.removeAll { now - it.atMs >= lifeOf(it) }
        val shown = entries.mapValues { it.value.mark }
        if (shown != _marks.value) _marks.value = shown
    }
}
