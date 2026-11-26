package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.LinkCheckRequest
import com.nuvio.tv.core.sportslive.SportsLiveLinkChecker
import com.nuvio.tv.core.sportslive.SportsLiveLinkVerdicts
import com.nuvio.tv.core.sportslive.SportsLiveManifestVerdict
import com.nuvio.tv.core.sportslive.truth.TruthLinks
import com.nuvio.tv.data.repository.SportsLiveManifestFetcher
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.repository.SportsLiveRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * live.29 step 5: the truth hub's link verdicts and checks (#60 phase 2, #275), the same rules as Live now's classic list:
 * only a fresh resolve is looked at (never a resolve just to test), a dead verdict goes once fresh links come back, and
 * the verdicts are the shared ones ([SportsLiveLinkVerdicts.shared]). The hub calls [check] only under the ESPN-first
 * list, so the classic list's own checks are unchanged.
 */
@Singleton
class SportsLiveTruthLinks @Inject constructor(
    private val repo: SportsLiveRepository,
    private val resolveCache: SportsLiveResolveCache,
    manifestFetcher: SportsLiveManifestFetcher
) : TruthLinks {

    private val checker = SportsLiveLinkChecker(fetch = manifestFetcher::fetch, verdicts = SportsLiveLinkVerdicts.shared)

    override val dead: Flow<Map<String, Long>> = checker.dead.map { verdicts -> verdicts.mapValues { (_, dead) -> dead.atMs } }

    override val endedKeys: Flow<Set<String>> = repo.endedKeys

    override fun hasRecentLinks(row: SportsLiveItem): Boolean = repo.hasRecentLinks(row)

    override fun clearSuperseded(rows: List<SportsLiveItem>) {
        for (row in rows) requestOf(row)?.let(checker::clearIfSuperseded)
    }

    private fun requestOf(row: SportsLiveItem): LinkCheckRequest? =
        resolveCache.getFresh(row.streamKey)?.let { (stream, resolvedAtMs) -> SportsLiveManifestVerdict.requestFor(row, stream, resolvedAtMs) }

    override fun check(rows: List<SportsLiveItem>, scope: CoroutineScope) {
        val dead = checker.dead.value
        val requests = ArrayList<LinkCheckRequest>()
        for (row in rows) {
            val request = requestOf(row) ?: continue
            val superseded = checker.clearIfSuperseded(request)
            if (row.streamKey in dead && !superseded) continue
            requests += request
        }
        if (requests.isNotEmpty()) checker.offer(requests, scope)
    }
}
