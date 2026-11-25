package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.SportsLiveLiveCheck
import com.nuvio.tv.core.sportslive.SportsLiveNoticeEntries
import com.nuvio.tv.core.sportslive.SportsLiveSourceCooldown
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.ui.screens.sportslive.SportsLiveResolveCache
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The kickoff alerts' link probe (#162): a fresh stream search for the game (and its merged sources), one
 * request per addon as any search, then one manifest probe per addon ([SportsLiveLiveCheck]). A live
 * link found is verified once more as the player opens it ([SportsLiveZapResolver.verifyAndHold], the DRM rule
 * of #166 included): then it is held, the game is "▶ Ready" (1b) and Watch plays that link first. One found dead
 * there (a DRM playlist this TV cannot play) counts as no live link. Addons cooling down after a rate limit are
 * left out. Null when the search itself failed (no verdict).
 */
@Singleton
class SportsLiveKickoffProbe @Inject constructor(
    private val streamRepository: StreamRepository,
    private val resolveCache: SportsLiveResolveCache,
    private val resolver: SportsLiveZapResolver
) {
    suspend fun probe(item: SportsLiveItem): SportsLiveLiveCheck.Outcome? {
        val streams = streamsOf(item) ?: return null
        val outcome = liveCheck.firstLive(streams)
        val live = outcome.live ?: return outcome
        if (resolver.verifyAndHold(item, live) == ProbeVerdict.DEAD) return outcome.copy(live = null)
        resolveCache.put(item.streamKey, live)
        return outcome
    }

    /**
     * #516, G4: whether an alert's Watch may leave what plays for [item]: a live link verified and held ([WatchProbe.LIVE]),
     * links found that the manifest check cannot judge (not HLS, a torrent, a prepared or debrid link: playable as far
     * as anyone can tell, [WatchProbe.PLAYABLE]), or nothing to play ([WatchProbe.NONE]: no link, every check said not
     * live, or the search failed).
     */
    suspend fun probeForWatch(item: SportsLiveItem): WatchProbe {
        val streams = streamsOf(item) ?: return WatchProbe.NONE
        if (streams.isEmpty()) return WatchProbe.NONE
        val outcome = liveCheck.firstLive(streams)
        val live = outcome.live
        val held = live != null && resolver.verifyAndHold(item, live) != ProbeVerdict.DEAD
        if (held && live != null) resolveCache.put(item.streamKey, live)
        return watchProbeOf(live = held, checkable = outcome.checkable, unreadable = streams.any { !SportsLiveLiveCheck.readable(it) })
    }

    /** The sources' searches run side by side (G4: one slow addon no longer starves the next source's search). */
    private suspend fun streamsOf(item: SportsLiveItem): List<Stream>? = kotlinx.coroutines.coroutineScope {
        val found = (listOf(item) + item.alternates).map { source -> async { search(source) } }.awaitAll()
        if (found.all { it == null }) null else found.flatMap { it.orEmpty() }
    }

    private suspend fun search(source: SportsLiveItem): List<Stream>? {
        val cooling = SportsLiveSourceCooldown.shared.coolingBaseUrls()
        var last: NetworkResult<List<AddonStreams>>? = null
        try {
            withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                val flow = if (cooling.isEmpty()) {
                    streamRepository.getStreamsFromAllAddons(source.apiType, source.id, forceRefresh = true)
                } else {
                    streamRepository.getStreamsFromAllAddonsExcept(source.apiType, source.id, cooling, true)
                }
                flow.collect { last = it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val data = (last as? NetworkResult.Success)?.data ?: return null
        return data.flatMap { it.streams }.filterNot { SportsLiveNoticeEntries.isNotice(it) || SportsLiveZapResolver.isNonStream(it) }
    }

    /** What [probeForWatch] found. */
    enum class WatchProbe { LIVE, PLAYABLE, NONE }

    companion object {
        private const val SEARCH_TIMEOUT_MS = 10_000L

        /**
         * G4: [probeForWatch]'s verdict from the check: a [live] link held; else, with no link the check could judge
         * ([checkable] false) or any link it cannot read at all ([unreadable]), playable; else (every judged link not live)
         * none.
         */
        fun watchProbeOf(live: Boolean, checkable: Boolean, unreadable: Boolean): WatchProbe = when {
            live -> WatchProbe.LIVE
            !checkable || unreadable -> WatchProbe.PLAYABLE
            else -> WatchProbe.NONE
        }

        /** The live check every sports player shares (the full player's waiting card too). */
        val liveCheck: SportsLiveLiveCheck by lazy { SportsLiveLiveCheck(SportsLiveManifestFetcher()::fetch) }
    }
}
