package com.nuvio.tv.data.repository

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.SportsLiveCalmOpen
import com.nuvio.tv.core.sportslive.SportsLiveCatalogOptions
import com.nuvio.tv.core.sportslive.SportsLiveCatalogPolicy
import com.nuvio.tv.core.sportslive.debug.ShownGamesLog
import com.nuvio.tv.core.sportslive.SportsLiveChannelRegions
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.sportslive.SportsLiveSharedBuckets
import com.nuvio.tv.core.sportslive.SportsLiveAddonBudget
import com.nuvio.tv.core.sportslive.SportsLiveSourceBudget
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveHomeLiveNow
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.CatalogOption
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.CatalogStats
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.SportsLiveFailure
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SportsLiveRepositoryImpl @Inject constructor(
    addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository,
    private val prefs: SportsLivePreferencesDataStore,
    private val streamProbe: SportsLiveStreamProbe
) : SportsLiveRepository {
    private companion object {
        /** #1173: as long as the section's own return rule (RETURN_STALE_MS), so a short trip to the player reuses the load. */
        const val CACHE_MS = 3 * 60_000L
        const val REBUCKET_DEBOUNCE_MS = 2_000L
    }

    @VisibleForTesting
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    /** #657: each addon's wait per catalog (15 s; shorter for an addon that keeps timing out). */
    @VisibleForTesting
    internal var sourceBudget = SportsLiveSourceBudget { nowMs() }

    /** #109: one add-on gets [SportsLiveAddonBudget.CATALOG_FAN_OUT] catalog loads at once; its wait starts when the slot is taken. */
    internal var addonBudget = SportsLiveAddonBudget.shared

    /** The one sorting per load the section, Home and the player share (live.20). */
    @VisibleForTesting
    internal var sharedBuckets: SportsLiveSharedBuckets = SportsLiveSharedBuckets.shared

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    /** Describing and bucketing thousands of channels is too much work for the caller's (main) thread. */
    @VisibleForTesting
    internal var computeDispatcher: CoroutineDispatcher = Dispatchers.Default

    private val _latest = MutableStateFlow<SportsLiveLoad?>(null)
    private val loadMutex = Mutex()

    /** The most recent load, whether or not every catalog succeeded. */
    override val latest: StateFlow<SportsLiveLoad?> = _latest.asStateFlow()

    private val _catalogStats = MutableStateFlow<Map<String, CatalogStats>>(emptyMap())

    override val catalogStats: StateFlow<Map<String, CatalogStats>> = _catalogStats.asStateFlow()

    override val enabled: Flow<Boolean> = prefs.showSection

    override val claimedCatalogs: Flow<List<ClaimedCatalog>> = combine(
        enabled,
        addonRepository.getInstalledAddons().map { it.enabledAddons() },
        prefs.overrides,
        prefs.catalogOptions
    ) { enabled, addons, overrides, options ->
        if (!enabled) return@combine emptyList()
        addons.flatMap { addon ->
            addon.catalogs.mapNotNull { catalog ->
                SportsLiveCatalogPolicy.classify(addon, catalog, overrides)?.let {
                    val key = SportsLiveCatalogPolicy.keyFor(addon, catalog)
                    ClaimedCatalog(
                        addon = addon,
                        catalog = catalog,
                        key = key,
                        kind = it.kind,
                        viaOverride = it.reason == SportsLiveCatalogPolicy.REASON_INCLUDE,
                        option = SportsLiveCatalogOptions.effectiveOption(catalog, options[key])
                    )
                }
            }
        }
    }.distinctUntilChanged()

    override val claimedCatalogKeys: Flow<Set<String>> =
        claimedCatalogs.map { claimed -> claimed.map { it.key }.toSet() }

    override val sectionAvailable: Flow<Boolean> =
        combine(enabled, claimedCatalogs) { enabled, claimed -> enabled && claimed.isNotEmpty() }

    /**
     * Loads are serialised. The result is published to [latest] only if the claimed catalogs (which
     * follow the active profile, the overrides and the pinned options) did not change while it was
     * fetching, so a load started for one profile never overwrites the cache after a switch to another.
     */
    override suspend fun load(force: Boolean, includeChannels: Boolean, onlyKinds: Set<SportsLiveKind>?): SportsLiveLoad = loadMutex.withLock {
        // Debug builds (live.20 B1): each stage's time, to measure the open on a slow box.
        val startedAt = System.nanoTime()
        fun elapsedMs() = (System.nanoTime() - startedAt) / 1_000_000
        val claimed = claimedCatalogs.first()
        val claimedKeys = claimed.map { it.key }.toSet()
        val options = optionsOf(claimed)
        val baseUrls = baseUrlsOf(claimed)
        // #256: a claimed addon is now another install of it (a profile switch to a profile with its own address for the
        // same addon): the list in memory is the other install's, so it goes at once, not after this load.
        val cached = _latest.value?.let { load ->
            if (load.servesInstallsOf(claimed)) {
                load
            } else {
                _latest.value = null
                _catalogStats.value = emptyMap()
                null
            }
        }
        if (!force && cached != null && !cached.partial && nowMs() - cached.loadedAtMs < CACHE_MS &&
            cached.claimedKeys == claimedKeys && cached.catalogOptions == options && cached.catalogBaseUrls == baseUrls
        ) {
            return@withLock cached
        }
        // A channels catalog is carried over from the cached load, rather than refetched, only when that
        // load covered exactly the catalogs claimed now, loaded this one with the same pinned option, and
        // its items came from the same addon install: keys have no base URL, and two profiles can install
        // one addon under different manifest URLs.
        // A tab's refresh (#71) carries over every catalog of another kind the same way.
        fun carried(catalog: ClaimedCatalog): Boolean =
            (onlyKinds != null && catalog.kind !in onlyKinds) || (!includeChannels && catalog.kind == SportsLiveKind.CHANNELS)
        // What the last load listed for each claimed catalog, from the same addon install and pinned option (#1172: also
        // what a refresh shows for a catalog that has not answered or timed out yet).
        val previousItems: Map<String, List<SportsLiveItem>> =
            if (cached == null || cached.claimedKeys != claimedKeys) {
                emptyMap()
            } else {
                val cachedByKey = cached.items.groupBy { it.catalogKey }
                claimed.filter { cached.catalogOptions[it.key] == it.option }
                    .mapNotNull { catalog ->
                        cachedByKey[catalog.key]
                            ?.takeIf { items -> items.all { it.addonBaseUrl == catalog.addon.baseUrl } }
                            ?.let { catalog.key to it }
                    }.toMap()
            }
        fun itemsAtMs(key: String): Long = cached?.let { it.catalogItemsAtMs[key] ?: it.loadedAtMs } ?: nowMs()
        // #1172: only what a load of the last 10 min listed (the section's own "fresh open" age, LONG_ABSENCE_MS) is shown
        // in place of an answer that has not come; older, it is dropped, so last night's LIVE rows never come back.
        val keptItems: Map<String, List<SportsLiveItem>> =
            previousItems.filterKeys { nowMs() - itemsAtMs(it) in 0 until SportsLiveCalmOpen.LONG_ABSENCE_MS }
        val carriedItems: Map<String, List<SportsLiveItem>> =
            if (includeChannels && onlyKinds == null) {
                emptyMap()
            } else {
                val carriedKeys = claimed.filter { carried(it) }.mapTo(HashSet()) { it.key }
                previousItems.filterKeys { it in carriedKeys }
            }
        // #657: the catalogs that ran out of their wait (#1172: a refresh keeps their last items).
        val timedOut = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        SportsLiveDebugTiming.log { "sportsOpen stage=loadStart t=${elapsedMs()} catalogs=${claimed.size} carried=${carriedItems.size} force=$force" }
        // #657: a catalog the early list described is not described again by the full load (the same answer, seconds
        // later; a load is reused for CACHE_MS anyway). On the TV describing every catalog took 2-7 s after the last answer.
        val describedOnce = java.util.concurrent.ConcurrentHashMap<String, Pair<NetworkResult<CatalogRow>, List<SportsLiveItem>>>()
        // The load's items, failures and stats from [fetched] (every catalog, or most of them for the early list).
        suspend fun built(
            fetched: Map<String, NetworkResult<CatalogRow>>,
            partial: Boolean,
            lateCatalogKeys: Set<String> = emptySet()
        ): Pair<SportsLiveLoad, Map<String, CatalogStats>> {
            val now = nowMs()
            val items = mutableListOf<SportsLiveItem>()
            val failures = mutableListOf<SportsLiveFailure>()
            val stats = mutableMapOf<String, CatalogStats>()
            val itemsAt = mutableMapOf<String, Long>()
            withContext(computeDispatcher) {
                // In claimed order, as the bucketer keeps an item's first occurrence.
                for (catalog in claimed) {
                    // The early list's pass stops when the full load no longer needs it (live.23 review L4): the full
                    // list waited on a describe pass that was thrown away.
                    ensureActive()
                    var keptAtMs: Long? = null
                    val catalogItems = when (val result = fetched[catalog.key]) {
                        null -> (carriedItems[catalog.key] ?: keptItems[catalog.key].orEmpty()).also { keptAtMs = itemsAtMs(catalog.key) }
                        is NetworkResult.Success -> describedOnce[catalog.key]?.takeIf { it.first === result }?.second
                            ?: SportsLiveItemBucketer.describeCatalog(result.data.items, catalog, now)
                                .also { describedOnce[catalog.key] = result to it }
                        is NetworkResult.Error -> {
                            failures += SportsLiveFailure(catalog, result.message)
                            // #1172: a refresh that ran out of time keeps what the catalog listed last time.
                            (if (catalog.key in timedOut) keptItems[catalog.key] else null)?.also { keptAtMs = itemsAtMs(catalog.key) }
                                ?: continue
                        }
                        NetworkResult.Loading -> continue
                    }
                    items += catalogItems
                    itemsAt[catalog.key] = keptAtMs ?: now
                    stats[catalog.key] = SportsLiveItemBucketer.stats(catalogItems, now)
                    // live.24: how many channels each catalog gives Channels ("kind=EVENTS" with channels: by its items).
                    SportsLiveDebugTiming.log {
                        val channels = catalogItems.count { it.isChannel }
                        "sportsOpen stage=channels source=${SportsLiveDebugTiming.label(catalog.addon.displayName)} " +
                            "kind=${catalog.kind.name} channels=$channels games=${catalogItems.size - channels}"
                    }
                }
            }
            SportsLiveDebugTiming.log {
                val channels = items.filter { it.isChannel }
                "sportsOpen stage=channelCountries channels=${channels.size} " +
                    "inferredUs=${channels.count(SportsLiveChannelRegions::inferred)} " +
                    "noCountry=${channels.count { SportsLiveChannelRegions.regionOf(it) == SportsLiveChannelRegions.OTHER }}"
            }
            val load = SportsLiveLoad(
                items, failures, loadedAtMs = now, claimedKeys = claimedKeys, catalogOptions = options,
                fetchedSources = claimed.filter { it.key in fetched }.associate { it.addon.id to it.addon.displayName },
                claimedSources = claimed.mapTo(HashSet()) { it.addon.id },
                partial = partial,
                lateCatalogKeys = lateCatalogKeys,
                catalogBaseUrls = baseUrls,
                catalogItemsAtMs = itemsAt
            )
            return load to stats
        }

        suspend fun publish(load: SportsLiveLoad, stats: Map<String, CatalogStats>): Boolean {
            val claimedNow = claimedCatalogs.first()
            if (claimedNow.map { it.key }.toSet() == claimedKeys && optionsOf(claimedNow) == options && baseUrlsOf(claimedNow) == baseUrls) {
                _latest.value = load
                _catalogStats.value = stats
                return true
            }
            return false
        }

        // J1's early list of this load, while it is the one published: withdrawn if the claims change before the end.
        val statsBefore = _catalogStats.value
        var earlyPublished: SportsLiveLoad? = null
        // #657: the catalogs the published early list held; the full load's others are its late ones.
        var earlyKeys: Set<String> = emptySet()

        val toFetch = claimed.filterNot { it.key in carriedItems }
        val answered = java.util.concurrent.ConcurrentHashMap<String, NetworkResult<CatalogRow>>()
        val answeredCount = MutableStateFlow(0)
        // #657: each addon's wait per catalog, read once per load.
        // #1172: an addon whose last items are kept (a refresh) gets REFRESH_MS, not FULL_MS.
        val keptBaseUrls = toFetch.filter { it.key in keptItems }.mapTo(HashSet()) { it.addon.baseUrl }
        val budgets = toFetch.associate { it.addon.baseUrl to sourceBudget.budgetMs(it.addon.baseUrl, refresh = it.addon.baseUrl in keptBaseUrls) }
        SportsLiveDebugTiming.log {
            val short = toFetch.filter { budgets.getValue(it.addon.baseUrl) < SportsLiveSourceBudget.REFRESH_MS }
                .map { SportsLiveDebugTiming.label(it.addon.displayName) }.distinct()
            "sportsOpen stage=budget short=${short.size}${short.joinToString("") { " source=$it" }}"
        }
        val sources = toFetch.mapTo(HashSet()) { it.addon.baseUrl }.size
        fun pendingSources(): Int = toFetch.filter { !answered.containsKey(it.key) }.mapTo(HashSet()) { it.addon.baseUrl }.size
        val fetched = coroutineScope {
            // J1 (live.23): the list goes out once most catalogs have
            // answered, or every addon but one (#657), so one slow addon never holds the whole list; the rest follow
            // with the full load.
            val early = if (SportsLiveCalmOpen.offersEarlyList(toFetch.size)) {
                launch {
                    answeredCount.first { SportsLiveCalmOpen.earlyListDue(it, toFetch.size, pendingSources(), sources) }
                    val snapshot = HashMap(answered)
                    val (load, stats) = built(snapshot, partial = true)
                    SportsLiveDebugTiming.log { "sportsOpen stage=early t=${elapsedMs()} answered=${snapshot.size}/${toFetch.size}" }
                    if (publish(load, stats)) {
                        earlyPublished = load
                        earlyKeys = snapshot.keys
                    }
                }
            } else {
                null
            }
            val results = toFetch
                .map { catalog ->
                    async(ioDispatcher) {
                        val fetchedAt = System.nanoTime()
                        val result = addonBudget.catalogSlot(catalog.addon.baseUrl) {
                            fetchFirstPage(catalog, budgets.getValue(catalog.addon.baseUrl)) { timedOut += catalog.key }
                        }
                        SportsLiveDebugTiming.log {
                            val size = if (result is NetworkResult.Success) result.data.items.size else null
                            "sportsOpen stage=catalog ms=${(System.nanoTime() - fetchedAt) / 1_000_000} source=${SportsLiveDebugTiming.label(catalog.addon.displayName)} " +
                                "kind=${catalog.kind.name} items=${size ?: "error"}"
                        }
                        answered[catalog.key] = result
                        answeredCount.update { it + 1 }
                        catalog.key to result
                    }
                }
                .awaitAll()
            // Every catalog answered before the early list went out: none is needed.
            early?.cancel()
            results
        }.toMap()
        SportsLiveDebugTiming.log { "sportsOpen stage=fetched t=${elapsedMs()} timedOut=${timedOut.size}" }
        // #657: every addon asked tells its budget whether it ran out of time in this load.
        toFetch.groupBy { it.addon.baseUrl }.forEach { (baseUrl, catalogs) ->
            sourceBudget.noteLoad(baseUrl, timedOut = catalogs.any { it.key in timedOut }, waitedMs = budgets.getValue(baseUrl))
        }
        val lateKeys = if (earlyPublished != null) toFetch.mapNotNullTo(HashSet()) { it.key.takeIf { key -> key !in earlyKeys } } else emptySet()
        val (load, stats) = built(fetched, partial = false, lateCatalogKeys = lateKeys)
        SportsLiveDebugTiming.log { "sportsOpen stage=described t=${elapsedMs()} items=${load.items.size} failures=${load.failures.size}" }
        if (!publish(load, stats)) {
            // The profile, the overrides or a pin changed mid-load: no part of this load stays published, not even its
            // early list (it would show another profile's or option's games), so the list is as it was before it.
            val early = earlyPublished
            if (early != null && _latest.value === early) {
                _latest.value = cached
                _catalogStats.value = statsBefore
            }
        } else {
            // #863 R3: the add-ons whose game catalogs all answered in this full load say which listings they no longer list.
            SportsLiveUnconfirmedCards.shared.noteLoaded(claimed.groupBy { it.addon.id }.filterValues { catalogs ->
                catalogs.any { it.kind == SportsLiveKind.EVENTS } && catalogs.all { it.kind != SportsLiveKind.EVENTS || fetched[it.key] is NetworkResult.Success }
            }.keys, load.items, load.loadedAtMs)
        }
        load
    }

    private fun optionsOf(claimed: List<ClaimedCatalog>): Map<String, CatalogOption> =
        claimed.mapNotNull { catalog -> catalog.option?.let { catalog.key to it } }.toMap()

    /** #256: each claimed catalog's addon address; with the keys and options, which list a load is. */
    private fun baseUrlsOf(claimed: List<ClaimedCatalog>): Map<String, String> =
        claimed.associate { it.key to it.addon.baseUrl }

    /**
     * The catalog's first non-loading result within [timeoutMs]; a timeout (reported to [onTimeout]) or exception becomes
     * an [NetworkResult.Error].
     */
    private suspend fun fetchFirstPage(claimed: ClaimedCatalog, timeoutMs: Long, onTimeout: () -> Unit): NetworkResult<CatalogRow> {
        val addon = claimed.addon
        val catalog = claimed.catalog
        return runCatching {
            withTimeoutOrNull(timeoutMs) {
                catalogRepository.getCatalog(
                    addonBaseUrl = addon.baseUrl,
                    addonId = addon.id,
                    addonName = addon.name,
                    catalogId = catalog.id,
                    catalogName = catalog.name,
                    type = catalog.apiType,
                    skip = 0,
                    extraArgs = claimed.option?.let { mapOf(it.extra to it.value) }.orEmpty(),
                    supportsSkip = false
                ).filter { it !is NetworkResult.Loading }.first()
            } ?: run {
                onTimeout()
                NetworkResult.Error("Timed out")
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            NetworkResult.Error(error.message ?: error::class.java.simpleName)
        }
    }

    override val endedKeys: StateFlow<Set<String>> = streamProbe.ended

    override val followedTeams: Flow<List<FollowedTeam>> = prefs.followedTeams

    override suspend fun follow(team: FollowedTeam) = prefs.follow(team)

    override suspend fun unfollow(team: FollowedTeam) = prefs.unfollow(team)

    // A merged game ends only when every source has, so each source is probed.
    override fun hasRecentLinks(item: SportsLiveItem): Boolean =
        (listOf(item) + item.alternates).any(streamProbe::hasRecentLinks)

    override fun clearEnded() = streamProbe.clearEnded()

    override fun reprobeIfStale(item: SportsLiveItem) {
        streamProbe.reprobeIfStale(item)
        item.alternates.forEach(streamProbe::reprobeIfStale)
    }

    /** The team directory or a #168 identity changed, 2 s after the last change; once at the start (live.18). */
    @OptIn(FlowPreview::class)
    private val directoryChanges: Flow<Unit> =
        SportsLiveSharedBuckets.stampChanges()
            .debounce(REBUCKET_DEBOUNCE_MS)
            .map { }
            .onStart { emit(Unit) }

    /**
     * Only items of catalogs claimed right now, so a profile switch or an exclusion hides stale items at once. Built again
     * when an untimed listing no source confirms reaches its cap (#808: then an Other stream, never on the row).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun liveNow(limit: Int, forHomeRow: Boolean): Flow<List<SportsLiveItem>> =
        combine(
            latest,
            combine(prefs.showHomeRow, enabled) { showHomeRow, enabled -> (showHomeRow || !forHomeRow) && enabled },
            claimedCatalogs,
            endedKeys,
            // A team list landing merges copies of one game by their teams (live.18): the row is built again.
            // #867: so is it when ESPN's kickoff moves an untimed card's cap clock earlier.
            combine(followedTeams, prefs.mySports, prefs.hiddenTitles, directoryChanges, SportsLiveUnconfirmedCards.shared.changes) { followed, mySports, hidden, _, _ ->
                Triple(followed, mySports, hidden)
            }
        ) { load, shown, claimed, ended, (followed, mySports, hidden) ->
            { build(load, shown, claimed, ended, followed, mySports, hidden, limit) }
        }.transformLatest { build ->
            // #886: each cap or match end is woken for once, as the panel's wake (SportsLiveUnconfirmedCards.wakes, #871).
            var woken = Long.MIN_VALUE
            while (true) {
                val (live, row) = build()
                emit(row)
                val now = nowMs()
                val next = SportsLiveUnconfirmedCards.shared.nextChangeAt(live, maxOf(now, woken), unsighted = woken == Long.MIN_VALUE) ?: break
                delay(next - now)
                woken = next
            }
        }.flowOn(computeDispatcher)

    // Home's row of [load] and the Live now cards it was made from.
    private fun build(
        load: SportsLiveLoad?,
        shown: Boolean,
        claimed: List<ClaimedCatalog>,
        ended: Set<String>,
        followed: List<FollowedTeam>,
        mySports: MySports,
        hidden: Set<String>,
        limit: Int
    ): Pair<List<SportsLiveItem>, List<SportsLiveItem>> =
            // #256: never another install's list (a profile switch), before this profile's own load replaces it.
            if (load == null || !shown || !load.servesInstallsOf(claimed)) {
                emptyList<SportsLiveItem>() to emptyList()
            } else {
                val keys = claimed.mapTo(HashSet()) { it.key }
                // The user's addon order picks a merged game's primary.
                val addonOrder = claimed.map { it.addon.id }.distinct()
                // The section's own sorting of this load, when it has one (live.20): never a second merge of the same games.
                val live = sharedBuckets.tab(load, keys, addonOrder, SportsLiveTab.LIVE_NOW, nowMs())
                // Live Now's own rules and order (RC TV finding): no listing that is no game, nothing More live holds,
                // the section's league tags, followed teams first (SportsLiveHomeLiveNow).
                live to SportsLiveHomeLiveNow.of(live, followed, mySports, hidden, nowMs = nowMs())
                    .filterNot { it.hasEnded(ended) }
                    .take(limit)
                    .also { ShownGamesLog.noteItems(ShownGamesLog.HOME_ROW, it, null) }
            }
}
