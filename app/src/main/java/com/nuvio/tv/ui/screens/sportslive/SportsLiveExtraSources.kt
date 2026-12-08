package com.nuvio.tv.ui.screens.sportslive

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.SportsLiveAutoStart
import com.nuvio.tv.core.sportslive.SportsLiveSourceLabels
import com.nuvio.tv.core.sportslive.SportsLiveSourceReliability
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamAutoPlaySource
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.nextSourceFallbackCandidate
import com.nuvio.tv.ui.screens.player.sourceFallbackKey
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A lookup of a merged game's alternates' streams; one that is not [complete] (a source timed out or failed) is not cached. */
class SportsLiveExtraLookup(val streams: List<Stream>, val complete: Boolean)

/** The alternates' streams found so far for the Sources panel; [done] once every source has answered or timed out. */
class SportsLiveExtrasProgress(val streams: List<Stream>, val done: Boolean)

/**
 * The other addons' streams of a merged Sports & Live game, for the player playing its primary:
 * the source fallback tries them after the primary's own streams, and the Sources panel lists them
 * under their addon names. Players of content with nothing registered are unaffected.
 *
 * A merged game is registered under the player's content id (the primary's id) when it is played
 * from the section or zapped to, and cleared when that player exits or zaps on. At most
 * [MAX_ENTRIES] games are kept; registering another evicts the oldest.
 */
object SportsLiveExtraSources {
    const val MAX_ENTRIES = 4

    private class Entry(val item: SportsLiveItem) {
        val mutex = Mutex()

        @Volatile
        var streams: List<Stream>? = null

        // The labels of the alternates still being fetched for the Sources panel, best first.
        @Volatile
        var pending: List<String> = emptyList()

        // The alternates' streams of a running (or incomplete) lookup that have answered so far.
        @Volatile
        var partial: List<Stream>? = null
    }

    // The alternates' streams the play path already fetched, per card content id, so the Sources panel
    // opens from them; kept like a resolve-cache entry (see [seed]). Bounded like [entries].
    private class Seed(val streamKey: String, val streams: List<Stream>, val atMs: Long)

    private val seeds = LinkedHashMap<String, Seed>()

    @VisibleForTesting
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    // Insertion order is age order; guarded by itself.
    private val entries = LinkedHashMap<String, Entry>()

    // Content ids of Sports & Live games/channels being played, merged or single-addon, so the full
    // player can scope auto-failover and the error overlay to sports only. Bounded like [entries].
    private val sportsPlaybackIds = LinkedHashSet<String>()

    // #433: per played content id, the full game key its marks are kept under ([gameKeyFor]). Guarded by [sportsPlaybackIds].
    private val gameKeys = HashMap<String, String>()

    // Content ids of replays played spoiler-safe (#223): every list of their links masks scores. Bounded like [entries].
    private val spoilerSafeIds = LinkedHashSet<String>()

    // Per spoiler-safe replay team folder (#240): its videos' ids, so an episode's Stream screen and player mask as the
    // folder does. Guarded by [spoilerSafeIds], dropped with its folder.
    private val spoilerSafeVideos = HashMap<String, Set<String>>()

    // Per played content id: each source's Sources-panel name (its label, and the primary's addon name)
    // to its reliability key, so the full player can credit the source it plays. Bounded like [entries].
    private val sourceNames = LinkedHashMap<String, SourceNames>()

    private class SourceNames(val primaryKey: String, val byName: Map<String, String>)

    // (card content id, stream url) -> the reliability key of the source it was resolved from (the
    // resolver notes it), so a stream picked across a merged card's sources is credited to the right one.
    private val streamSources = LinkedHashMap<String, String>()
    private const val MAX_STREAM_SOURCES = 256

    // Fetches one alternate (second) of a card (first), its streams labeled as the Sources panel lists them.
    @Volatile
    private var fetcher: (suspend (SportsLiveItem, SportsLiveItem) -> SportsLiveExtraLookup)? = null

    // Drops the resolve cache for a content id; the full player uses it to evict a dead stream.
    @Volatile
    private var resolveInvalidator: ((String) -> Unit)? = null

    /** Sets how a registered game's alternates are resolved, one source at a time; the Application installs the zap resolver. */
    fun install(fetch: suspend (card: SportsLiveItem, source: SportsLiveItem) -> SportsLiveExtraLookup) {
        fetcher = fetch
    }

    /** Sets how a content id's resolve cache is evicted; the Application installs the zap resolver. */
    fun installResolveInvalidator(invalidate: (String) -> Unit) {
        resolveInvalidator = invalidate
    }

    /**
     * Evicts the resolve cache for [contentId] after a playback failure, so the next play/zap of this
     * game/channel re-resolves instead of serving the dead URL. No-op until the invalidator is installed.
     */
    fun invalidateResolve(contentId: String?) {
        if (contentId == null) return
        resolveInvalidator?.invoke(contentId)
        // Like the resolve cache, the play path's copy of the alternates is not re-served after a failure.
        synchronized(seeds) { seeds.remove(contentId) }
    }

    /**
     * The play path fetched every alternate of merged [item] (labeled as the Sources panel lists them):
     * the panel opens from [streams] instead of fetching them again. Only a [complete], non-empty
     * result is seeded. It fills the game's panel entry now when it is registered and not yet looked
     * up, and is kept (like a resolve-cache entry, [SportsLiveResolveCache.TTL_MS]) for when it is
     * registered next. A playback failure ([invalidateResolve]) or a panel reload drops it.
     */
    fun seed(item: SportsLiveItem, streams: List<Stream>, complete: Boolean) {
        if (!complete || streams.isEmpty() || item.alternates.isEmpty()) return
        synchronized(seeds) {
            seeds.remove(item.id)
            seeds[item.id] = Seed(item.streamKey, streams, nowMs())
            while (seeds.size > MAX_ENTRIES) seeds.remove(seeds.keys.first())
        }
        entry(item.id)?.takeIf { it.item.streamKey == item.streamKey && it.streams == null }?.streams = streams
    }

    /** The streams seeded for [item] (played as content id [item].id) while still fresh, else null. */
    private fun seededStreamsFor(item: SportsLiveItem): List<Stream>? = synchronized(seeds) {
        val seed = seeds[item.id] ?: return null
        if (nowMs() - seed.atMs >= SportsLiveResolveCache.TTL_MS) {
            seeds.remove(item.id)
            return null
        }
        seed.streams.takeIf { seed.streamKey == item.streamKey }
    }

    /** Registers merged [item] for the player showing [contentId]; a single-source item only clears it. */
    fun register(contentId: String, item: SportsLiveItem) {
        markSportsPlayback(contentId, item)
        synchronized(entries) {
            entries.remove(contentId)
            if (item.alternates.isEmpty()) return
            entries[contentId] = Entry(item).apply { streams = seededStreamsFor(item) }
            while (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
        }
    }

    /**
     * Marks [contentId] as a Sports & Live playback (merged or single-addon) so the full player
     * scopes auto-failover and the recovery overlay to sports. Set before the player opens. [gameKey]: the full game
     * key its ready marks, link marks and working links are kept under ([gameKeyFor], #433), [item]'s by default.
     */
    fun markSportsPlayback(contentId: String?, item: SportsLiveItem? = null, gameKey: String? = item?.streamKey) {
        if (contentId == null) return
        synchronized(sportsPlaybackIds) {
            sportsPlaybackIds.remove(contentId)
            sportsPlaybackIds.add(contentId)
            if (gameKey != null) gameKeys[contentId] = gameKey else gameKeys.remove(contentId)
            while (sportsPlaybackIds.size > MAX_ENTRIES) sportsPlaybackIds.remove(sportsPlaybackIds.first())
            gameKeys.keys.retainAll(sportsPlaybackIds)
        }
        saveMasks()
        if (item != null) {
            synchronized(sourceNames) {
                sourceNames.remove(contentId)
                sourceNames[contentId] = sourceNamesOf(item)
                while (sourceNames.size > MAX_ENTRIES) sourceNames.remove(sourceNames.keys.first())
            }
        }
    }

    /** Each of [item]'s sources' names (provider label; the primary's addon name too) to its reliability key. */
    private fun sourceNamesOf(item: SportsLiveItem): SourceNames {
        val labels = SportsLiveSourceLabels.of(item)
        val byName = LinkedHashMap<String, String>()
        (listOf(item) + item.alternates).forEach { source ->
            labels[source.streamKey]?.let { byName.putIfAbsent(it, SportsLiveSourceReliability.keyOf(source)) }
        }
        // The primary's streams come from the player's own search, under its addon name.
        byName.putIfAbsent(item.addonName, SportsLiveSourceReliability.keyOf(item))
        return SourceNames(SportsLiveSourceReliability.keyOf(item), byName)
    }

    /** Notes that [stream] was resolved from [source] for the card played as [contentId], so its plays credit that source. */
    fun noteStreamSource(contentId: String, stream: Stream, source: SportsLiveItem) {
        val url = stream.getStreamUrl() ?: return
        val key = streamSourceKey(contentId, url)
        synchronized(streamSources) {
            streamSources.remove(key)
            streamSources[key] = SportsLiveSourceReliability.keyOf(source)
            while (streamSources.size > MAX_STREAM_SOURCES) streamSources.remove(streamSources.keys.first())
        }
    }

    private fun streamSourceKey(contentId: String, url: String) = "$contentId $url"

    /** The reliability key of the source [url] was resolved from for card [contentId], or null when not noted. */
    private fun sourceOfUrl(contentId: String?, url: String?): String? =
        if (contentId == null || url.isNullOrBlank()) null
        else synchronized(streamSources) { streamSources[streamSourceKey(contentId, url)] }

    /**
     * The reliability key of the source the player for [contentId] plays: by its [url] when the
     * resolver noted it, else by its Sources-panel [addonName]; null outside Sports & Live.
     */
    fun sourceKeyFor(contentId: String?, url: String?, addonName: String?): String? {
        if (!isSportsPlayback(contentId)) return null
        sourceOfUrl(contentId, url)?.let { return it }
        if (addonName == null) return null
        return synchronized(sourceNames) { sourceNames[contentId]?.byName?.get(addonName) }
    }

    /** The reliability key of [stream] played for [item] on a light player: the source it came from, else [item]'s. */
    fun sourceKeyFor(item: SportsLiveItem, stream: Stream): String =
        sourceOfUrl(item.id, stream.getStreamUrl()) ?: SportsLiveSourceReliability.keyOf(item)

    /** The reliability score of [stream] in the player for [contentId]; neutral when its source is unknown. */
    fun reliabilityOf(contentId: String?, stream: Stream): Double =
        SportsLiveSourceReliability.scoreOf(sourceKeyFor(contentId, stream.getStreamUrl(), stream.addonName))

    /**
     * [groups] (the Sources panel's, in the player's order) with a Sports & Live card's source groups
     * ordered by reliability, best first; the primary's group keeps a small edge. Unchanged for content
     * that is not a Sports & Live playback, or with fewer than two of the card's groups. Groups already
     * [shown] (the panel's previous group names) keep their places; groups that arrive later go below them,
     * so rows do not move under the user as sources answer.
     */
    fun orderGroups(contentId: String?, groups: List<AddonStreams>, shown: List<String> = emptyList(), maskId: String? = contentId, inPlayer: Boolean = false): List<AddonStreams> =
        rankGroups(contentId, spoilerSafeGroups(maskId, groups, inPlayer), shown)

    private fun spoilerSafeGroups(contentId: String?, groups: List<AddonStreams>, inPlayer: Boolean): List<AddonStreams> =
        if (!masked(contentId, inPlayer)) groups else groups.map { it.copy(streams = it.streams.map(::spoilerSafeReplayStream)) }

    private fun rankGroups(contentId: String?, groups: List<AddonStreams>, shown: List<String>): List<AddonStreams> {
        if (!isSportsPlayback(contentId) || groups.size < 2) return groups
        val names = synchronized(sourceNames) { sourceNames[contentId] } ?: return groups
        // Only the card's own groups move, among the places they hold; any other group stays put.
        val slots = groups.indices.filter { names.byName[groups[it].addonName] != null }
        if (slots.size < 2) return groups
        val cardGroups = slots.map { groups[it] }
        val ranked = SportsLiveSourceReliability.rank(
            candidates = cardGroups,
            scoreOf = { SportsLiveSourceReliability.scoreOf(names.byName[it.addonName]) },
            primaryIndex = cardGroups.indexOfFirst { names.byName[it.addonName] == names.primaryKey }
        )
        // Shown groups first, in the order they are shown; then the newcomers, best first.
        val shownAt = shown.withIndex().associate { (i, name) -> name to i }
        val (kept, added) = ranked.partition { it.addonName in shownAt }
        val placed = kept.sortedBy { shownAt.getValue(it.addonName) } + added
        val ordered = groups.toMutableList()
        slots.forEachIndexed { i, slot -> ordered[slot] = placed[i] }
        return ordered
    }

    /**
     * [contentId] plays as a spoiler-safe replay ([safe]) or not (#223): set on every start from the section, so the
     * same item played as a game lists its links as they are.
     */
    fun markSpoilerSafe(contentId: String?, safe: Boolean) {
        if (contentId == null) return
        synchronized(sessionMarks) {
            if (safe) sessionMarks[contentId] = SportsLiveReplayGate.activeProfile() else sessionMarks.remove(contentId)
            while (sessionMarks.size > MAX_ENTRIES) sessionMarks.remove(sessionMarks.keys.first())
        }
        synchronized(spoilerSafeIds) {
            spoilerSafeIds.remove(contentId)
            spoilerSafeVideos.remove(contentId)
            if (safe) spoilerSafeIds.add(contentId)
            while (spoilerSafeIds.size > MAX_ENTRIES) {
                val oldest = spoilerSafeIds.first()
                spoilerSafeIds.remove(oldest)
                spoilerSafeVideos.remove(oldest)
            }
        }
        saveMasks()
    }

    // Where the masks are kept across process death (#458); null: memory only (tests, before app start).
    @Volatile
    private var maskStore: SportsLiveMaskStore? = null

    /**
     * App start (#458, #362): the masks saved by the last process, under a day old, are read back before any restored
     * Detail page, Stream screen or player reads them, and every change is saved to [store] from now on.
     */
    fun installMaskStore(store: SportsLiveMaskStore) {
        maskStore = store
        val masks = SportsLiveMasks.decode(store.read(), nowMs()) ?: return
        synchronized(spoilerSafeIds) {
            spoilerSafeIds.addAll(masks.spoilerSafe)
            masks.videos.forEach { (folder, ids) -> if (folder in spoilerSafeIds) spoilerSafeVideos[folder] = ids }
        }
        synchronized(sportsPlaybackIds) { sportsPlaybackIds.addAll(masks.sportsPlayback) }
    }

    private fun saveMasks() {
        val store = maskStore ?: return
        val (safe, videos) = synchronized(spoilerSafeIds) { spoilerSafeIds.toList() to spoilerSafeVideos.toMap() }
        val playback = synchronized(sportsPlaybackIds) { sportsPlaybackIds.toList() }
        store.write(SportsLiveMasks(nowMs(), safe, videos, playback).encode())
    }

    /**
     * [videoIds], the videos of [contentId] (a replay team folder the Detail page lists, #240): while its folder is
     * spoiler-safe, each of them is too, so the episode's Stream screen and player name its links with the score masked.
     * [contentId] is the folder, or one of its videos (the addon's own id for it, read again by the player: F8-1). Each
     * read adds to the folder's videos, never replaces them: another addon's answer with fewer videos must not unmask
     * an episode already open. Blank ids are never registered.
     */
    fun markSpoilerSafeVideos(contentId: String, videoIds: Collection<String>) {
        // #117: a known team folder's videos are masked with it wherever it is opened from.
        SportsLiveReplayGate.rememberVideos(contentId, videoIds)
        synchronized(spoilerSafeIds) {
            val folder = contentId.takeIf { it in spoilerSafeIds }
                ?: spoilerSafeVideos.entries.firstOrNull { contentId in it.value }?.key
                ?: return
            spoilerSafeVideos[folder] = spoilerSafeVideos[folder].orEmpty() + videoIds.filter { it.isNotBlank() }
        }
        saveMasks()
    }

    /**
     * Whether [contentId] (a replay, or a video of a spoiler-safe team folder) lists and plays its links score-masked: for
     * a replay seen in Sports & Live, as the active profile's rule decides wherever it is opened from ([SportsLiveReplayGate],
     * #117; #686: the gate alone, so a reveal, a window's end or a switch to a Show profile is never outlived by the
     * section's day-long mark); for any other, as the section marked it.
     */
    fun isSpoilerSafe(contentId: String?): Boolean {
        contentId ?: return false
        val gate = SportsLiveReplayGate.answer(contentId)
        if (gate == true) return true
        val folder = synchronized(spoilerSafeIds) {
            contentId.takeIf { it in spoilerSafeIds } ?: spoilerSafeVideos.entries.firstOrNull { contentId in it.value }?.key
        } ?: return false
        if (gate == null) return true
        // Review BLOCK-1: a replay the gate shows but the section opened hidden this process (Catch up, a Game page
        // hiding its result) stays masked for the profile that opened it; a day-long mark from disk or another profile's
        // never outlives the gate's answer (critique B4). #686: nor the profile's reveal or watch of it, wherever written
        // (its card, Results, the Game page, the Player card, the Full-Time alert, watched past half, another TV).
        val marked = synchronized(sessionMarks) { folder in sessionMarks && sessionMarks[folder] == SportsLiveReplayGate.activeProfile() }
        return marked && !SportsLiveReplayGate.revealed(folder)
    }

    // The ids the section opened hidden in this process, with the profile active then (review BLOCK-1).
    private val sessionMarks = LinkedHashMap<String, Int?>()

    // #686: the masked ids of the players open now, with how many players hold each.
    private val pinned = HashMap<String, Int>()

    /**
     * #686: the open player's own mask for [contentId]: masked now ([isSpoilerSafe]), or masked when a player that is
     * still open opened it ([pinPlaying]: a watch past half never unmasks the unwatched half). Only the player's own
     * reads use it; every other screen sees [isSpoilerSafe] alone, so it unmasks as soon as the result is known.
     */
    fun isMaskedInPlayer(contentId: String?): Boolean =
        contentId != null && (synchronized(pinned) { contentId in pinned } || isSpoilerSafe(contentId))

    /** [isMaskedInPlayer] for a read from inside the player ([inPlayer]), else [isSpoilerSafe]. */
    internal fun masked(contentId: String?, inPlayer: Boolean): Boolean = if (inPlayer) isMaskedInPlayer(contentId) else isSpoilerSafe(contentId)

    /**
     * #686: a player opens [ids] (its content id and video id): those masked now ([isSpoilerSafe]) stay masked until
     * [unpinPlaying], so its length and links never unmask mid-playback (a reveal or a watch past half ends the mask
     * at the next open, not in the open player). Returns the ids pinned, for [unpinPlaying].
     */
    fun pinPlaying(ids: Collection<String?>): List<String> {
        val masked = ids.filterNotNull().distinct().filter(::isSpoilerSafe)
        synchronized(pinned) { masked.forEach { pinned[it] = (pinned[it] ?: 0) + 1 } }
        return masked
    }

    /** #686: the player that [pinPlaying] [ids] is gone. */
    fun unpinPlaying(ids: Collection<String>) {
        synchronized(pinned) {
            ids.forEach { id -> val left = (pinned[id] ?: 0) - 1; if (left > 0) pinned[id] = left else pinned.remove(id) }
        }
    }

    /**
     * [stream] of [contentId] as the player names it, for a single link it shows or keeps (the next episode's, a redirect's
     * target: F2-1, F2-2): a spoiler-safe replay's with any score masked.
     */
    fun spoilerSafeStream(contentId: String?, stream: Stream, inPlayer: Boolean = false): Stream =
        if (!masked(contentId, inPlayer)) stream else spoilerSafeReplayStream(stream)

    /**
     * [text] about a link of [contentId] (its file name in Stream info, S7): a spoiler-safe replay's keeps only the allowed
     * link parts ([sportsLiveReplayLinkName], #683 item 4). A file name is read as words (R4-F2): URL encoding decoded, dots
     * and underscores as spaces, its extension kept (alone, without its dot, when no part is left); it shows that way only
     * when something was dropped, else as it is.
     */
    fun spoilerSafeText(contentId: String?, text: String?, inPlayer: Boolean = false): String? {
        if (text == null || !masked(contentId, inPlayer)) return text
        val extension = FILE_EXTENSION.find(text)?.value.orEmpty()
        val words = percentDecoded(text.removeSuffix(extension)).replace('_', ' ').replace('.', ' ')
        val masked = sportsLiveReplayLinkName(words).orEmpty()
        return if (masked == words.trim()) text else if (masked.isEmpty()) extension.removePrefix(".") else masked + extension
    }

    // An extension is kept only when it is a known container (#683 review): anything else after the last dot is read as
    // words, so a score there ("3x1", "2-0", "110.99") never stays as one.
    private val FILE_EXTENSION = Regex(
        """\.(?:mkv|mp4|m4v|mov|avi|webm|flv|wmv|ts|m2ts|mts|m3u8|m3u|mpd|mpg|mpeg|3gp|ogv|vob|divx|rmvb)$""",
        RegexOption.IGNORE_CASE
    )

    /** [text] with its %XX escapes decoded as UTF-8 ("+" stays: "HDR10+"); a "%" that starts none stays as it is (#471). */
    private fun percentDecoded(text: String): String {
        if ('%' !in text) return text
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val hex = if (c == '%' && i + 2 <= text.lastIndex) text.substring(i + 1, i + 3) else null
            val byte = hex?.takeIf { pair -> pair.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' } }?.toInt(16)
            if (byte != null) {
                bytes.write(byte)
                i += 3
            } else {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    /** [streams] of [contentId] as its lists name them: a spoiler-safe replay's with any score masked. */
    fun spoilerSafeStreams(contentId: String?, streams: List<Stream>, inPlayer: Boolean = false): List<Stream> =
        if (!masked(contentId, inPlayer)) streams else streams.map(::spoilerSafeReplayStream)

    /**
     * The full game key (#433) the player showing [contentId] keeps marks under: its card's
     * [SportsLiveItem.streamKey] (addon|id) as [markSportsPlayback] noted it, so a mark never lands on another addon's
     * game with the same raw id; [contentId] itself when no card was noted. The full player reads it once, when it opens.
     */
    fun gameKeyFor(contentId: String?): String? =
        contentId?.let { synchronized(sportsPlaybackIds) { gameKeys[it] } ?: it }

    /** Whether the player for [contentId] is playing a Sports & Live game/channel. */
    fun isSportsPlayback(contentId: String?): Boolean =
        contentId != null && synchronized(sportsPlaybackIds) { contentId in sportsPlaybackIds }

    fun clear(contentId: String?) {
        if (contentId == null) return
        synchronized(entries) { entries.remove(contentId) }
    }

    fun isRegistered(contentId: String?): Boolean =
        contentId != null && synchronized(entries) { contentId in entries }

    /** The extra streams resolved and cached for [contentId]; empty when not registered or not resolved yet. */
    fun cachedStreamsFor(contentId: String?): List<Stream> = spoilerSafeStreams(contentId, entry(contentId)?.streams.orEmpty())

    /**
     * The extra streams known for [contentId]: the cached ones, else those of a running (or incomplete)
     * lookup that have answered so far, so the failover treats them as extras before every source is in.
     */
    fun availableStreamsFor(contentId: String?, inPlayer: Boolean = false): List<Stream> =
        spoilerSafeStreams(contentId, entry(contentId)?.let { it.streams ?: it.partial }.orEmpty(), inPlayer)

    /** The alternates' streams of the game registered for [contentId], all at once; see [extraStreamsProgress]. */
    suspend fun extraStreamsFor(contentId: String?, refresh: Boolean = false): List<Stream> =
        extraStreamsProgress(contentId, refresh).last().streams

    /**
     * The alternates' streams of the game registered for [contentId] (not the primary's), with their
     * addon names and junk filtered out, growing as each source answers (each fetch keeps its own
     * timeout). Resolved once and cached, or seeded from the play path ([seed]); a concurrent caller
     * waits for the running lookup, then reads its cache. A cancelled, empty or incomplete (timed-out)
     * lookup caches nothing, so the next call tries again. [refresh] (the Sources panel's reload)
     * drops the cache and the play path's copy first. While it runs, [pendingSourcesFor] names the
     * sources still fetching. With nothing registered: one empty, done emission.
     */
    fun extraStreamsProgress(contentId: String?, refresh: Boolean = false): Flow<SportsLiveExtrasProgress> = channelFlow {
        val entry = entry(contentId)
        val fetch = fetcher
        if (refresh && entry != null) {
            entry.streams = null
            entry.partial = null
            synchronized(seeds) { seeds.remove(contentId) }
        }
        if (entry == null || fetch == null) {
            send(SportsLiveExtrasProgress(entry?.streams.orEmpty(), done = true))
            return@channelFlow
        }
        entry.streams?.let { send(SportsLiveExtrasProgress(it, done = true)); return@channelFlow }
        entry.mutex.withLock {
            entry.streams?.let { send(SportsLiveExtrasProgress(it, done = true)); return@withLock }
            val card = entry.item
            val labels = SportsLiveSourceLabels.of(card)
            fun labelOf(source: SportsLiveItem) = labels[source.streamKey] ?: source.addonName
            val sources = SportsLiveSourceReliability.rank(
                candidates = card.alternates,
                scoreOf = { SportsLiveSourceReliability.scoreOf(SportsLiveSourceReliability.keyOf(it)) },
                primaryIndex = -1
            )
            val answered = Channel<Pair<SportsLiveItem, SportsLiveExtraLookup>>(Channel.UNLIMITED)
            entry.pending = sources.map(::labelOf)
            entry.partial = null
            try {
                // Nothing yet: lets the panel show the sources' "loading" rows straight away.
                send(SportsLiveExtrasProgress(emptyList(), done = false))
                sources.forEach { source -> launch { answered.send(source to fetch(card, source)) } }
                val found = mutableListOf<Stream>()
                var complete = true
                repeat(sources.size) { index ->
                    val (source, lookup) = answered.receive()
                    found += lookup.streams
                    entry.partial = found.toList()
                    complete = complete && lookup.complete
                    entry.pending = entry.pending - labelOf(source)
                    send(SportsLiveExtrasProgress(found.toList(), done = index == sources.lastIndex))
                }
                if (complete && found.isNotEmpty()) entry.streams = found.toList()
            } finally {
                entry.pending = emptyList()
            }
        }
    }

    /**
     * The Sources-panel labels of [contentId]'s alternates still being fetched, best first, for their
     * "loading" rows; empty when none are, and always for content with nothing registered.
     */
    fun pendingSourcesFor(contentId: String?): List<String> = entry(contentId)?.pending.orEmpty()

    /**
     * How to relabel the primary's search group so the whole pooled set reads by provider: its addon's
     * display name (the group's name) mapped to its provider label, or null when the primary is its
     * addon's only source (then its addon name already labels it). The alternates are relabeled where
     * they are resolved; the primary's streams come from the player's own search, so they are relabeled
     * here, in [appendExtraGroups].
     */
    fun primaryGroupRelabel(contentId: String?): Pair<String, String>? {
        val item = entry(contentId)?.item ?: return null
        val label = SportsLiveSourceLabels.of(item)[item.streamKey] ?: return null
        return if (label == item.addonName) null else item.addonName to label
    }

    private fun entry(contentId: String?): Entry? =
        if (contentId == null) null else synchronized(entries) { entries[contentId] }

    @VisibleForTesting
    internal fun reset() {
        synchronized(entries) { entries.clear() }
        synchronized(sportsPlaybackIds) {
            sportsPlaybackIds.clear()
            gameKeys.clear()
        }
        synchronized(spoilerSafeIds) {
            spoilerSafeIds.clear()
            spoilerSafeVideos.clear()
        }
        synchronized(sessionMarks) { sessionMarks.clear() }
        synchronized(pinned) { pinned.clear() }
        synchronized(sourceNames) { sourceNames.clear() }
        synchronized(streamSources) { streamSources.clear() }
        synchronized(seeds) { seeds.clear() }
        nowMs = { System.currentTimeMillis() }
        maskStore = null
        fetcher = null
        resolveInvalidator = null
        SportsLiveReplayGate.reset()
    }
}

/**
 * The player's source search with the extra streams of the game registered for [contentId]
 * appended under their addon names, each source's as soon as it answers; unchanged when nothing
 * is registered. [refresh] (a forced reload) looks the extras up again rather than reusing the cached ones.
 */
fun Flow<NetworkResult<List<AddonStreams>>>.withSportsLiveExtras(
    contentId: String?,
    refresh: Boolean = false
): Flow<NetworkResult<List<AddonStreams>>> {
    if (!SportsLiveExtraSources.isRegistered(contentId)) return this
    val primaryRelabel = SportsLiveExtraSources.primaryGroupRelabel(contentId)
    // Null (pending) until a source has answered with streams or every source has answered.
    val extras = SportsLiveExtraSources.extraStreamsProgress(contentId, refresh)
        .map<SportsLiveExtrasProgress, List<Stream>?> { if (!it.done && it.streams.isEmpty()) null else it.streams }
        .onStart { emit(null) }
    return combine(this, extras) { result, ex -> withExtraStreams(result, ex, primaryRelabel) }
}

/**
 * [result] with [extras] appended, each under its addon's group; a failed search still shows them.
 * While the extras are pending ([extras] null) a failure is held back as loading, so the search
 * does not look finished before they arrive.
 */
internal fun withExtraStreams(
    result: NetworkResult<List<AddonStreams>>,
    extras: List<Stream>?,
    primaryRelabel: Pair<String, String>? = null
): NetworkResult<List<AddonStreams>> {
    if (extras == null && result is NetworkResult.Error) return NetworkResult.Loading
    if (extras.isNullOrEmpty() && primaryRelabel == null) return result
    return when (result) {
        is NetworkResult.Success -> NetworkResult.Success(appendExtraGroups(result.data, extras.orEmpty(), primaryRelabel))
        is NetworkResult.Error -> NetworkResult.Success(appendExtraGroups(emptyList(), extras.orEmpty(), primaryRelabel))
        NetworkResult.Loading -> result
    }
}

/**
 * [result]'s groups with the primary's group relabeled by provider ([primaryRelabel]) and the extras
 * appended under their own labels, so a single-addon multi-provider card reads consistently by
 * provider. Extras the search already lists are not added again.
 */
private fun appendExtraGroups(
    groups: List<AddonStreams>,
    extras: List<Stream>,
    primaryRelabel: Pair<String, String>? = null
): List<AddonStreams> {
    val relabeledGroups = if (primaryRelabel == null) {
        groups
    } else {
        val (from, to) = primaryRelabel
        groups.map { group ->
            if (group.addonName != from) group
            else group.copy(addonName = to, streams = group.streams.map { it.copy(addonName = to) })
        }
    }
    val listedKeys = relabeledGroups.flatMap { it.streams }.mapTo(HashSet()) { it.sourceFallbackKey() }
    val extraByAddon = extras.filterNot { it.sourceFallbackKey() in listedKeys }.groupBy { it.addonName }
    val names = relabeledGroups.mapTo(HashSet()) { it.addonName }
    return relabeledGroups.map { group ->
        extraByAddon[group.addonName]?.let { group.copy(streams = group.streams + it) } ?: group
    } + extraByAddon.filterKeys { it !in names }.map { (name, streams) ->
        AddonStreams(addonName = name, addonLogo = streams.first().addonLogo, streams = streams)
    }
}

/**
 * [streams] an automatic pick may choose from (#721). A pick that originates from Sports & Live (any of [ids], the
 * content or video id, marked by [SportsLiveExtraSources.markSportsPlayback] at every Sports & Live entry) only gets the
 * streams that [SportsLiveAutoStart.mayAutoStart]; any other content keeps its list (nuvio:// pages are intended there).
 */
internal fun sportsLiveAutoPickable(streams: List<Stream>, vararg ids: String?): List<Stream> =
    if (ids.any(SportsLiveExtraSources::isSportsPlayback)) streams.filter(SportsLiveAutoStart::mayAutoStart) else streams

/**
 * The sink guard (#721): whether an external link ([isExternal], a nuvio:// page) about to be opened must be refused
 * because nobody picked it ([userPicked] false) and the playback is Sports & Live (any of [ids] marked by
 * [SportsLiveExtraSources.markSportsPlayback]). Checked where the player and the Stream screen open external links, so
 * no automatic path can open one for Sports & Live, whichever list it picked from. Other content is unchanged.
 */
internal fun sportsLiveRefusesAutoExternal(isExternal: Boolean, userPicked: Boolean, vararg ids: String?): Boolean =
    isExternal && !userPicked && ids.any(SportsLiveExtraSources::isSportsPlayback)

/**
 * The source fallback's next candidate when [extras] (a merged game's other addons' streams) exist.
 * The card's sources (the primary's streams, and the extras grouped by addon/provider name) are
 * tried in reliability order ([sourceScore], see [SportsLiveSourceReliability.rank]; the primary
 * keeps a small edge, so with no evidence it goes first as before). Within a source, the stream is
 * the one [nextSourceFallbackCandidate] picks. Extras ranked below the primary wait until its search
 * is done ([extrasAllowed]). Extras that need server or YouTube preparation are left out, since the
 * fallback only prepares debrid links. With no extras, exactly [nextSourceFallbackCandidate], except
 * in manual mode, which has no choice of its own: there, as on the play path, the first playable
 * untried stream (#158; before, a game's own next link was never tried in manual mode).
 */
internal fun sportsLiveFallbackCandidate(
    streams: List<Stream>,
    extras: List<Stream>,
    extrasAllowed: Boolean,
    settings: PlayerSettings,
    installedAddonNames: Set<String>,
    triedKeys: Set<String>,
    failedAddonName: String?,
    failedInfoHash: String?,
    sourceScore: (Stream) -> Double = { SportsLiveSourceReliability.NEUTRAL }
): Stream? {
    fun pick(from: List<Stream>) = nextSourceFallbackCandidate(
        streams = from,
        settings = settings,
        installedAddonNames = installedAddonNames,
        triedKeys = triedKeys,
        failedAddonName = failedAddonName,
        failedInfoHash = failedInfoHash
    ) ?: from.takeIf { settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL }?.firstOrNull { stream ->
        stream.sourceFallbackKey() !in triedKeys &&
            !(failedInfoHash != null && stream.addonName == failedAddonName &&
                stream.getEffectiveInfoHash().equals(failedInfoHash, ignoreCase = true)) &&
            SportsLiveAutoStart.mayAutoStart(stream)
    }
    if (extras.isEmpty()) return pick(streams)
    // The Sources panel's list holds the extras too; they are tried as their own sources.
    val extraKeys = extras.mapTo(HashSet()) { it.sourceFallbackKey() }
    val primary = streams.filterNot { it.sourceFallbackKey() in extraKeys }
    val untried = extras.filterNot { stream ->
        stream.sourceFallbackKey() in triedKeys ||
            stream.isExternal() ||
            stream.serverTarget != null ||
            stream.youTubeIdToResolve() != null ||
            (failedInfoHash != null && stream.addonName == failedAddonName &&
                stream.getEffectiveInfoHash().equals(failedInfoHash, ignoreCase = true))
    }
    // Index 0 is the primary's group; each extra source is a group of its own.
    val groups = listOf(primary) + untried.groupBy { it.addonName }.values
    val ranked = SportsLiveSourceReliability.rank(
        candidates = groups.indices.toList(),
        scoreOf = { index -> groups[index].firstOrNull()?.let(sourceScore) ?: SportsLiveSourceReliability.NEUTRAL },
        primaryIndex = 0
    )
    // Extras ranked ahead of the primary may go first; the rest wait for the primary's search.
    val eligible = if (extrasAllowed) ranked else ranked.takeWhile { it != 0 } + 0
    // As on the play path: the user's autoplay choice, else the first playable stream, unless the
    // user's regex or source/addon choice rules streams out (then only a stream it picks is tried).
    eligible.forEach { index -> pick(groups[index])?.let { return it } }
    if (!extrasAllowed || honoursAutoPlayFilters(settings)) return null
    return ranked.filter { it != 0 }.firstNotNullOfOrNull { index ->
        groups[index].firstOrNull(SportsLiveAutoStart::mayAutoStart)
    }
}

/** True when the user's autoplay settings narrow which streams may play (a regex, or chosen sources). */
internal fun honoursAutoPlayFilters(settings: PlayerSettings): Boolean =
    settings.streamAutoPlayMode == StreamAutoPlayMode.REGEX_MATCH ||
        settings.streamAutoPlaySource != StreamAutoPlaySource.ALL_SOURCES ||
        settings.streamAutoPlaySelectedAddons.isNotEmpty() ||
        settings.streamAutoPlaySelectedPlugins.isNotEmpty()

/**
 * BUG15: whether the full player keeps upstream watch progress (Continue Watching, sync, Google TV's Watch Next) for
 * [contentId]. Not for a Sports & Live game or replay: it would go in as a "Movie" under the addon's id, and Home would
 * fill it from the addon's own name, blurb and art (which may carry the score, and mislabeled a tennis replay as
 * MotoGP). Live streams have no duration, so they also saved a fake 5%. Sports has its own resume and replay places.
 */
fun sportsLiveKeepsWatchProgress(contentId: String?): Boolean = !SportsLiveExtraSources.isSportsPlayback(contentId)

/**
 * #508, #511: whether a playback of [contentId] (its video [videoId]) is saved as watch progress or reported to the
 * trackers by any player, internal or external, or by the Stream screen's pre-play question. Not for a Sports & Live
 * game or replay ([sportsLiveKeepsWatchProgress]) nor any spoiler-safe replay or its episode: the item carries the
 * addon's title (it may name the result) and a hidden replay is never recorded.
 */
fun sportsLiveKeepsTracking(contentId: String?, videoId: String?, inPlayer: Boolean = false): Boolean =
    sportsLiveKeepsWatchProgress(contentId) &&
        !SportsLiveExtraSources.masked(contentId, inPlayer) &&
        !SportsLiveExtraSources.masked(videoId, inPlayer)

/**
 * Whether the player for [contentId] offers no post-play recommendations (S3): a Sports & Live game or replay, or any
 * spoiler-safe replay. Their lookups (the addon's raw meta, More like this, trailers) may show the result, and a film
 * after a match is no next step.
 */
fun sportsLiveSkipsPostPlayRecommendations(contentId: String?, videoId: String? = null, inPlayer: Boolean = false): Boolean =
    SportsLiveExtraSources.isSportsPlayback(contentId) || SportsLiveExtraSources.masked(contentId, inPlayer) ||
        SportsLiveExtraSources.masked(videoId, inPlayer) // #364 review B1: a hidden folder's episode, whatever its content id

/**
 * #1034 (#686): the ids one player pins as masked while it is open. Every video the player switches to (Episodes panel,
 * Next Episode, autoplay) is pinned too, so a hidden replay stays masked after a switch; all are released on close.
 */
class SportsLivePlayerPins {
    private val ids = mutableListOf<String>()

    /** Pins each not yet pinned id of [newIds] that is spoiler-safe now. */
    @Synchronized
    fun pin(newIds: Collection<String?>) {
        ids += SportsLiveExtraSources.pinPlaying(newIds.filterNotNull().filter { it !in ids })
    }

    @Synchronized
    fun unpinAll() {
        SportsLiveExtraSources.unpinPlaying(ids)
        ids.clear()
    }
}
