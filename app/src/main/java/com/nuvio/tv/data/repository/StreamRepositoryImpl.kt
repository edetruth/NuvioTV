package com.nuvio.tv.data.repository

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.LogRedact
import com.nuvio.tv.R
import com.nuvio.tv.core.network.AddonHostPacer
import com.nuvio.tv.core.network.AddonPriorityHandle
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.SportsLiveAddonFetch
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.network.safeApiCall
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.domain.model.pluginBingeGroup
import com.nuvio.tv.core.plugin.resolvePluginSeasonEpisode
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.UnplayableReleases
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.data.mediaserver.ServerStreamSource
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.data.mediaserver.messageRes
import com.nuvio.tv.data.mediaserver.serverFailure
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.LocalScraperResult
import com.nuvio.tv.domain.model.PluginRepository
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.core.streams.supportsStreamResource
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.StreamRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.security.MessageDigest
import javax.inject.Inject

private const val TAG = "StreamRepositoryImpl"

/** #754: the code of an add-on request the pacer did not send (its host cooling down, or deferred): unknown. */
internal const val PACER_NOT_SENT_CODE = AddonSourceStates.UNANSWERED_CODE
private const val FAKE_429_ADDON = "fake429_addon"
private const val FAKE_429_RETRY_AFTER_S = "30"

class StreamRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AddonApi,
    private val addonRepository: AddonRepository,
    private val pluginManager: PluginManager,
    private val profileManager: ProfileManager,
    private val debridSettingsDataStore: DebridSettingsDataStore,
    private val tmdbService: TmdbService,
    private val debridStreamPresentation: DebridStreamPresentation,
    private val localDebridAvailabilityService: LocalDebridAvailabilityService,
    private val usenetSourceSettings: UsenetSourceSettings,
    private val builtInUsenetService: BuiltInUsenetService,
    private val serverStreams: ServerStreams
) : StreamRepository {
    // #754: add-on requests are paced per host; each add-on's answer state is kept beside the results.
    internal var pacer: AddonHostPacer = AddonHostPacer.shared
    internal var sourceStates: AddonSourceStates = AddonSourceStates.shared
        set(value) {
            field = value
            streamSearchSessions.sourceStates = value
        }
    private val streamSearchSessions = StreamSearchSessionCache(
        busyMessage = { context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_busy) }
    )
    private val localPluginSearchPaused = MutableStateFlow(false)

    override fun setLocalPluginSearchPaused(paused: Boolean) {
        localPluginSearchPaused.value = paused
    }

    private enum class StreamFailureKind {
        MISSING,
        REQUEST_FAILED
    }

    private data class StreamAttemptFailure(
        val addonName: String,
        val kind: StreamFailureKind,
        val detail: String
    )

    private sealed interface StreamSourceUpdate {
        data class Addon(val group: AddonStreams) : StreamSourceUpdate
        data class Usenet(val groups: List<AddonStreams>) : StreamSourceUpdate
    }

    private data class StreamSourceConfigurationSnapshot(
        val profileId: Int,
        val addons: List<Addon>,
        val pluginsEnabled: Boolean,
        val enabledScrapers: List<ScraperInfo>,
        val groupPluginsByRepository: Boolean,
        val pluginRepositories: List<PluginRepository>,
        val debridSettings: DebridSettings,
        val usenetSources: UsenetSourceConfiguration
    )

    override fun getStreamsFromAllAddons(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        continuePluginOnly: Boolean,
        contentId: String?,
        priority: AddonPriorityRequest
    ): Flow<NetworkResult<List<AddonStreams>>> = searchStreams(
        type, videoId, season, episode, forceRefresh, priorityBingeGroup, preferredPluginOnly, continuePluginOnly,
        contentId = contentId, priority = priority
    )

    /**
     * The shared search behind [getStreamsFromAllAddons]. Every caller of one video and add-on setup shares one
     * session (#754: an add-on cooling down is decided inside the search, per add-on, never by a narrower key);
     * the session's requests are paced at the highest [priority] of its current callers.
     */
    private fun searchStreams(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        continuePluginOnly: Boolean,
        contentId: String?,
        priority: AddonPriorityRequest
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        val sourceConfiguration = captureSourceConfiguration()
        val isNativeServerRequest = serverStreams.isNativeRequest(videoId)
        val requestKey = buildStreamSearchRequestKey(
            sourceConfiguration,
            type,
            videoId,
            season,
            episode,
            preferredPluginOnly,
            continuePluginOnly,
            priorityBingeGroup
        )

        emitAll(
            streamSearchSessions.observe(
                key = requestKey,
                forceRefresh = forceRefresh,
                priority = priority,
                // #754 A2: a sports listing's later rounds ask single add-ons again (top-ups, fresh re-asks).
                refresh = { handle, round ->
                    fetchStreamsFromAllSources(
                        handle = handle,
                        type = type,
                        videoId = videoId,
                        season = season,
                        episode = episode,
                        addons = if (isNativeServerRequest) emptyList() else sourceConfiguration.addons,
                        debridSettings = sourceConfiguration.debridSettings,
                        usenetSources = UsenetSourceConfiguration(),
                        hasCompatiblePlugins = false,
                        serverSources = emptyList(),
                        priorityBingeGroup = priorityBingeGroup,
                        preferredPluginOnly = preferredPluginOnly,
                        continuePluginOnly = continuePluginOnly,
                        contentId = contentId,
                        round = round
                    )
                }
            ) { handle ->
                fetchStreamsFromAllSources(
                    handle = handle,
                    type = type,
                    videoId = videoId,
                    season = season,
                    episode = episode,
                    addons = if (isNativeServerRequest) emptyList() else sourceConfiguration.addons,
                    debridSettings = sourceConfiguration.debridSettings,
                    usenetSources = if (isNativeServerRequest) UsenetSourceConfiguration() else sourceConfiguration.usenetSources,
                    hasCompatiblePlugins = !isNativeServerRequest &&
                        sourceConfiguration.pluginsEnabled &&
                        sourceConfiguration.enabledScrapers.any { scraper -> scraper.supportsType(type) },
                    serverSources = if (continuePluginOnly) {
                        emptyList()
                    } else {
                        serverStreams.sources(type, videoId, season, episode, forceRefresh,
                            sourceConfiguration.debridSettings)
                    },
                    priorityBingeGroup = priorityBingeGroup,
                    preferredPluginOnly = preferredPluginOnly,
                    continuePluginOnly = continuePluginOnly,
                    contentId = contentId
                )
            }.map { result ->
                // Cached results predate releases tried since: label and arrange them on every delivery.
                if (result !is NetworkResult.Success) result
                else NetworkResult.Success(BuiltInUsenetService.arrangeOutcomes(result.data, unplayable::contains, unplayable::played,
                    sourceConfiguration.usenetSources.availableFirst, unplayable::sibling))
            }
        )
    }

    private val unplayable by lazy { UnplayableReleases.get(context) }
    override suspend fun getCachedStreamsFromAllAddons(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?
    ): List<AddonStreams>? = streamSearchSessions.peek(
        buildStreamSearchRequestKey(captureSourceConfiguration(), type, videoId, season, episode)
    )

    private fun buildStreamSearchRequestKey(
        sourceConfiguration: StreamSourceConfigurationSnapshot,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        preferredPluginOnly: Boolean = false,
        continuePluginOnly: Boolean = false,
        priorityBingeGroup: String? = null
    ): StreamSearchRequestKey = StreamSearchRequestKey(
        profileId = sourceConfiguration.profileId,
        type = type.lowercase(),
        videoId = videoId,
        season = season,
        episode = episode,
        sourceConfiguration = buildSourceConfigurationKey(
            addons = sourceConfiguration.addons,
            pluginsEnabled = sourceConfiguration.pluginsEnabled,
            enabledScrapers = sourceConfiguration.enabledScrapers,
            groupPluginsByRepository = sourceConfiguration.groupPluginsByRepository,
            pluginRepositories = sourceConfiguration.pluginRepositories,
            debridPresentationConfiguration = sourceConfiguration.debridSettings
                .withoutRawCredentials()
                .toString(),
            usenetConfiguration = Json.encodeToString(sourceConfiguration.usenetSources).sha256(),
            serverRevision = serverStreams.revision
        ),
        searchMode = when {
            continuePluginOnly -> "continuePluginOnly"
            preferredPluginOnly -> "preferredPluginOnly"
            else -> ""
        },
        // A full search returns every source; the priority only changes which scraper
        // starts first. Keying on it would make the player's source list search again
        // instead of reusing the stream screen's results.
        priorityBingeGroup = if (continuePluginOnly || preferredPluginOnly) {
            priorityBingeGroup?.trim().orEmpty()
        } else {
            ""
        }
    )

    private suspend fun captureSourceConfiguration(): StreamSourceConfigurationSnapshot {
        while (true) {
            val profileId = profileManager.activeProfileId.value
            val addons = addonRepository.getInstalledAddons().first().enabledAddons()
            val pluginsEnabled = pluginManager.pluginsEnabled.first()
            val enabledScrapers = if (pluginsEnabled) pluginManager.enabledScrapers.first() else emptyList()
            val groupPluginsByRepository = pluginsEnabled && pluginManager.groupStreamsByRepository.first()
            val pluginRepositories = if (groupPluginsByRepository) pluginManager.repositories.first() else emptyList()
            val debridSettings = debridSettingsDataStore.settings.first()
            // Reading the sources decrypts them with the keystore: keep it off the collector's thread.
            val usenetSources = withContext(Dispatchers.IO) { runCatching { usenetSourceSettings.read(profileId) } }
                .getOrDefault(UsenetSourceConfiguration())

            if (profileManager.activeProfileId.value != profileId) continue

            return StreamSourceConfigurationSnapshot(
                profileId = profileId,
                addons = addons,
                pluginsEnabled = pluginsEnabled,
                enabledScrapers = enabledScrapers,
                groupPluginsByRepository = groupPluginsByRepository,
                pluginRepositories = pluginRepositories,
                debridSettings = debridSettings,
                usenetSources = usenetSources
            )
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun fetchStreamsFromAllSources(
        handle: AddonPriorityHandle,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        addons: List<Addon>,
        debridSettings: DebridSettings,
        usenetSources: UsenetSourceConfiguration,
        hasCompatiblePlugins: Boolean,
        serverSources: List<ServerStreamSource>,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        continuePluginOnly: Boolean,
        contentId: String? = null,
        round: StreamSearchRound? = null
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        emit(NetworkResult.Loading)

        try {
            // A series started from a plugin keeps the next episode on that plugin.
            // Addon and server results are what the prefetch was selecting instead.
            val streamAddons = if (continuePluginOnly) {
                emptyList()
            } else {
                addons.filter { addon ->
                    addon.supportsStreamResource(type, videoId)
                }.let { supported -> if (round == null) supported else roundAddons(supported, round, type, videoId) }
            }

            val usenetAddonName = usenetSources.customAddonName.ifBlank { BuiltInUsenetService.GROUP_NAME }
            val attemptedAddonNames = streamAddons.map { it.displayName } + serverSources.map { it.name } +
                if (usenetSources.ready) listOf(usenetAddonName) else emptyList()
            val attemptedFailures = java.util.Collections.synchronizedList(
                mutableListOf<StreamAttemptFailure>()
            )

            // Accumulate results as they arrive
            val accumulatedResults = mutableListOf<AddonStreams>()
            var usenetResults = emptyList<AddonStreams>()

            coroutineScope {
                // Channel to receive results as they complete
                val resultChannel = Channel<StreamSourceUpdate>(Channel.UNLIMITED)
                
                // Track number of pending jobs
                val totalJobs = streamAddons.size + 2 + serverSources.size
                val completedJobs = java.util.concurrent.atomic.AtomicInteger(0)

                launch {
                    try {
                        if (!usenetSources.ready) return@launch
                        builtInUsenetService.search(usenetSources, type, videoId, season, episode, contentId,
                            debridSettings).collect { result ->
                            result.groups?.let { resultChannel.send(StreamSourceUpdate.Usenet(it)) }
                            result.failure?.let {
                                attemptedFailures += StreamAttemptFailure(usenetAddonName,
                                    StreamFailureKind.REQUEST_FAILED, it)
                            }
                        }
                    } catch (e: Exception) {
                        // Like addon jobs: a failure here must not cancel the sibling searches.
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Built-in Usenet search failed: ${e.javaClass.simpleName}")
                        attemptedFailures += StreamAttemptFailure(usenetAddonName,
                            StreamFailureKind.REQUEST_FAILED,
                            context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed))
                    } finally {
                        if (completedJobs.incrementAndGet() >= totalJobs) resultChannel.close()
                    }
                }

                // Launch addon jobs
                // A Sports & Live game's search (#138): each addon gets a few seconds, and its meta
                // fallback is asked alongside the streams instead of after an empty answer.
                val sportsFetch = SportsLiveAddonFetch.shared.takeIf { it.isSports(videoId) }
                streamAddons.forEach { addon ->
                    sourceStates.set(type, videoId, addon.displayName, AddonSourceStates.State.QUEUED)
                    // #754 A2: a new search (or a forced re-ask) starts the add-on's attempts over; a top-up does not.
                    if (round == null || round.fresh) sourceStates.resetAttempts(type, videoId, addon.displayName)
                }
                streamAddons.forEachIndexed { index, addon ->
                    launch {
                        try {
                            // #754: paced per host; a refused or unsent request is unknown, never empty.
                            val streamsResult = pacedAddonStreams(addon, index, type, videoId, sportsFetch, handle)
                            when (streamsResult) {
                                is NetworkResult.Success -> {
                                    if (streamsResult.data.isNotEmpty()) {
                                        sourceStates.set(type, videoId, addon.displayName, AddonSourceStates.State.OK)
                                        val namedStreams = streamsResult.data.map {
                                            it.copy(addonName = addon.displayName, addonLogo = addon.logo)
                                        }
                                        resultChannel.send(
                                            StreamSourceUpdate.Addon(AddonStreams(
                                                addonName = addon.displayName,
                                                addonLogo = addon.logo,
                                                streams = namedStreams,
                                                addonBaseUrl = addon.baseUrl
                                            ))
                                        )
                                    } else {
                                        // Stream endpoint returned empty - try inline
                                        // streams from meta response as fallback (a sports
                                        // search already asked it alongside).
                                        val inlineStreams = if (sportsFetch != null) emptyList() else pacedInlineMeta(
                                            addon, type, videoId, handle
                                        )
                                        // #754 B1: a meta request with no sure answer is unknown, never "no streams".
                                        sourceStates.set(
                                            type, videoId, addon.displayName,
                                            when {
                                                inlineStreams == null -> AddonSourceStates.State.DEFERRED
                                                inlineStreams.isNotEmpty() -> AddonSourceStates.State.OK
                                                else -> AddonSourceStates.State.EMPTY
                                            }
                                        )
                                        if (inlineStreams == null) {
                                            attemptedFailures += StreamAttemptFailure(
                                                addonName = addon.displayName,
                                                kind = StreamFailureKind.REQUEST_FAILED,
                                                detail = context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_busy)
                                            )
                                        } else if (inlineStreams.isNotEmpty()) {
                                            resultChannel.send(
                                                StreamSourceUpdate.Addon(AddonStreams(
                                                    addonName = addon.displayName,
                                                    addonLogo = addon.logo,
                                                    streams = inlineStreams,
                                                    addonBaseUrl = addon.baseUrl
                                                ))
                                            )
                                        } else {
                                            attemptedFailures += buildMissingStreamFailure(addon)
                                        }
                                    }
                                }
                                is NetworkResult.Error -> {
                                    attemptedFailures += buildAddonFailure(addon, streamsResult)
                                }
                                NetworkResult.Loading -> Unit
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) {
                                sourceStates.setIfPending(type, videoId, addon.displayName, AddonSourceStates.State.CANCELLED)
                                throw e
                            }
                            sourceStates.set(type, videoId, addon.displayName, AddonSourceStates.State.FAILED)
                            Log.e(TAG, "Addon ${addon.name} failed: ${LogRedact.text(e.message)}")
                            attemptedFailures += StreamAttemptFailure(
                                addonName = addon.displayName,
                                kind = StreamFailureKind.REQUEST_FAILED,
                                detail = e.message ?: context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed)
                            )
                        } finally {
                            if (completedJobs.incrementAndGet() >= totalJobs) {
                                resultChannel.close()
                            }
                        }
                    }
                }

                serverSources.forEach { source ->
                    launch {
                        try {
                            val streams = source.load()
                            if (streams.isNotEmpty()) {
                                resultChannel.send(StreamSourceUpdate.Addon(AddonStreams(source.name, null, streams)))
                            } else {
                                attemptedFailures += StreamAttemptFailure(
                                    addonName = source.name,
                                    kind = StreamFailureKind.MISSING,
                                    detail = context.getString(R.string.stream_error_detail_no_streams_for_id)
                                )
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            attemptedFailures += StreamAttemptFailure(
                                addonName = source.name,
                                kind = StreamFailureKind.REQUEST_FAILED,
                                detail = context.getString(e.serverFailure().messageRes())
                            )
                        } finally {
                            if (completedJobs.incrementAndGet() >= totalJobs) {
                                resultChannel.close()
                            }
                        }
                    }
                }

                launch {
                    try {
                        if (!hasCompatiblePlugins) return@launch

                        val tmdbId = tmdbService.ensureTmdbId(videoId, type)
                        Log.d(TAG, "Video ID: $videoId -> TMDB ID: $tmdbId (type: $type)")
                        val pluginRequest = buildPluginRequest(tmdbId, type, videoId)
                            ?: return@launch
                        val (pluginSeason, pluginEpisode) = resolvePluginSeasonEpisode(
                            videoId = videoId,
                            season = season,
                            episode = episode
                        )
                        val runPlugins: suspend () -> Unit = {
                            streamLocalPlugins(
                                pluginId = pluginRequest.id,
                                mediaType = pluginRequest.mediaType,
                                pluginSource = pluginRequest.source,
                                season = pluginSeason,
                                episode = pluginEpisode,
                                priorityBingeGroup = priorityBingeGroup,
                                preferredPluginOnly = preferredPluginOnly,
                                resultChannel = resultChannel
                            )
                        }
                        if (continuePluginOnly) {
                            // Playback pause and closing the episode list suspend ordinary
                            // plugin work. The next-episode scraper has to keep running.
                            runPlugins()
                        } else {
                            localPluginSearchPaused
                                .transformLatest { paused ->
                                    if (!paused) {
                                        runPlugins()
                                        emit(Unit)
                                    }
                                }
                                .first()
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Plugin execution failed: ${e.message}")
                    } finally {
                        if (completedJobs.incrementAndGet() >= totalJobs) {
                            resultChannel.close()
                        }
                    }
                }

                // Emit results as they arrive
                for (result in resultChannel) {
                    when (result) {
                        is StreamSourceUpdate.Addon -> {
                            val group = result.group
                            val checking = localDebridAvailabilityService.markChecking(listOf(group)).firstOrNull() ?: group
                            val checked = localDebridAvailabilityService.annotateCachedAvailability(listOf(checking)).firstOrNull() ?: checking
                            mergePresentedResult(accumulatedResults, checked, debridSettings)
                        }
                        // Each update replaces the entire snapshot: sorting, deduplication or the
                        // result limit can remove releases from a previously emitted group.
                        is StreamSourceUpdate.Usenet -> usenetResults = result.groups
                    }
                    val groups = accumulatedResults.associateByTo(linkedMapOf()) { it.addonName }
                    usenetResults.forEach { group ->
                        val existing = groups[group.addonName]
                        groups[group.addonName] = existing?.copy(streams = existing.streams + group.streams) ?: group
                    }
                    emit(NetworkResult.Success(groups.values.toList()))
                }
            }

            // Emit final result (even if empty)
            if (accumulatedResults.isEmpty() && usenetResults.isEmpty()) {
                val failures = attemptedFailures.toList()
                val errorMessage = buildAggregateFailureMessage(
                    type = type,
                    id = videoId,
                    attemptedAddonNames = attemptedAddonNames,
                    failures = failures
                )
                // Every source answered and none had a stream: final, not a transport failure.
                val noStreams = attemptedAddonNames.isNotEmpty() &&
                    failures.all { it.kind == StreamFailureKind.MISSING }
                if (errorMessage != null) {
                    emit(
                        NetworkResult.Error(
                            errorMessage,
                            code = if (noStreams) NetworkResult.STREAMS_NOT_FOUND_CODE else null
                        )
                    )
                } else {
                    emit(NetworkResult.Success(emptyList()))
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to fetch streams: ${e.message}", e)
            emit(NetworkResult.Error(e.message ?: context.getString(com.nuvio.tv.R.string.stream_error_fetch_failed)))
        }
    }

    private fun buildSourceConfigurationKey(
        addons: List<Addon>,
        pluginsEnabled: Boolean,
        enabledScrapers: List<ScraperInfo>,
        groupPluginsByRepository: Boolean,
        pluginRepositories: List<PluginRepository>,
        debridPresentationConfiguration: String,
        usenetConfiguration: String,
        serverRevision: Int
    ): String = buildString {
        append("addons:")
        addons.forEach { addon ->
            append("|addon:").append(addon)
        }
        append("plugins:").append(pluginsEnabled)
        append("|grouped:").append(groupPluginsByRepository)
        enabledScrapers.forEach { scraper ->
            append("|scraper:").append(scraper)
        }
        if (groupPluginsByRepository) {
            pluginRepositories.forEach { repository ->
                append("|repo:").append(repository)
            }
        }
        append("|debrid:").append(debridPresentationConfiguration)
        append("|usenet:").append(usenetConfiguration)
        append("|servers:").append(serverRevision)
    }.sha256()

    private fun DebridSettings.withoutRawCredentials(): DebridSettings = copy(
        torboxApiKey = torboxApiKey.sha256(),
        premiumizeApiKey = premiumizeApiKey.sha256(),
        realDebridApiKey = realDebridApiKey.sha256()
    )

    private fun String.sha256(): String =
        MessageDigest.getInstance("SHA-256")
            .digest(toByteArray(Charsets.UTF_8))
            .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private data class PluginRequest(
        val id: String,
        val mediaType: String,
        val source: String
    )

    private fun buildPluginRequest(tmdbId: String?, type: String, videoId: String): PluginRequest? {
        if (tmdbId != null) {
            return PluginRequest(
                id = tmdbId,
                mediaType = normalizeTmdbPluginType(type),
                source = "TMDB"
            )
        }

        if (!videoId.canRunLocalPlugins()) return null

        return PluginRequest(
            id = if (videoId.startsWith("kitsu:", ignoreCase = true)) {
                cleanKitsuPluginId(videoId)
            } else {
                videoId
            },
            mediaType = type.lowercase(),
            source = videoId.substringBefore(":").uppercase()
        )
    }

    private fun normalizeTmdbPluginType(type: String): String {
        return when (type.lowercase()) {
            "series", "tv", "show" -> "tv"
            else -> type.lowercase()
        }
    }

    private fun cleanKitsuPluginId(videoId: String): String {
        val parts = videoId.split(":")
        return if (parts.size > 2 && parts.last().toIntOrNull() != null) {
            parts.dropLast(1).joinToString(":")
        } else {
            videoId
        }
    }

    private fun mergePresentedResult(
        accumulatedResults: MutableList<AddonStreams>,
        result: AddonStreams,
        debridSettings: DebridSettings
    ) {
        val existingIndex = accumulatedResults.indexOfFirst { it.addonName == result.addonName }
        if (existingIndex >= 0) {
            val existing = accumulatedResults[existingIndex]
            val merged = existing.copy(
                streams = mergeStreams(existing.streams, result.streams)
            )
            accumulatedResults[existingIndex] = presentStreams(merged, debridSettings)
        } else {
            accumulatedResults.add(presentStreams(result, debridSettings))
        }
    }

    private fun presentStreams(result: AddonStreams, debridSettings: DebridSettings): AddonStreams {
        return debridStreamPresentation.apply(
            groups = listOf(result),
            settings = debridSettings,
            includeBadgeMatches = false
        ).firstOrNull() ?: result
    }

    private fun mergeStreams(existing: List<Stream>, incoming: List<Stream>): List<Stream> {
        val streamsByKey = LinkedHashMap<String, Stream>()
        existing.forEach { stream -> streamsByKey[stream.dedupKey()] = stream }
        incoming.forEach { stream -> streamsByKey[stream.dedupKey()] = stream }
        return streamsByKey.values.toList()
    }

    /**
     * Stream local plugin results - each scraper sends results individually
     */
    private fun String.canRunLocalPlugins(): Boolean {
        return startsWith("kitsu:", ignoreCase = true) ||
            startsWith("anilist:", ignoreCase = true) ||
            startsWith("mal:", ignoreCase = true)
    }

    private suspend fun streamLocalPlugins(
        pluginId: String,
        mediaType: String,
        pluginSource: String,
        season: Int?,
        episode: Int?,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        resultChannel: Channel<StreamSourceUpdate>
    ) {
        // Check if plugins are enabled
        if (!pluginManager.pluginsEnabled.first()) {
            Log.d(TAG, "Plugins are disabled")
            return
        }

        Log.d(TAG, "Streaming plugins for $pluginSource: $pluginId, type: $mediaType")

        try {
            val groupByRepository = pluginManager.groupStreamsByRepository.first()
            val repositoriesById = if (groupByRepository) {
                pluginManager.repositories.first().associateBy { it.id }
            } else {
                emptyMap()
            }

            // Collect streaming results from each scraper
            pluginManager.executeScrapersStreaming(
                tmdbId = pluginId,
                mediaType = mediaType,
                season = season,
                episode = episode,
                priorityBingeGroup = priorityBingeGroup,
                preferredPluginOnly = preferredPluginOnly
            ).collect { (scraper, results) ->
                if (results.isNotEmpty()) {
                    val addonName = scraper.pluginAddonName(groupByRepository, repositoriesById)
                    val addonStreams = AddonStreams(
                        addonName = addonName,
                        addonLogo = null,
                        streams = results.map { result -> result.toPluginStream(scraper, addonName) }
                    )
                    resultChannel.send(StreamSourceUpdate.Addon(addonStreams))
                    Log.d(TAG, "Streamed ${results.size} results from ${scraper.name}")
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to stream plugins: ${e.message}", e)
        }
    }

    private fun ScraperInfo.pluginAddonName(
        groupByRepository: Boolean,
        repositoriesById: Map<String, PluginRepository>
    ): String {
        if (!groupByRepository) return name
        return repositoriesById[repositoryId]?.name?.takeIf { it.isNotBlank() } ?: name
    }

    private fun LocalScraperResult.toPluginStream(scraper: ScraperInfo, addonName: String): Stream {
        val baseTitle = title.takeIf { it.isNotBlank() }
        val baseName = name?.takeIf { it.isNotBlank() }
        val quality = quality?.takeIf { it.isNotBlank() }
        val qualityLabel = quality ?: context.getString(com.nuvio.tv.R.string.stream_quality_unknown)
        val displayName = buildString {
            append(baseName ?: baseTitle ?: scraper.name)
            if (!toString().contains(qualityLabel)) {
                append(" - ").append(qualityLabel)
            }
        }.takeIf { it.isNotBlank() }
        val displayTitle = (baseTitle ?: baseName ?: scraper.name).takeIf { it.isNotBlank() }

        return Stream(
            name = displayName,
            title = displayTitle,
            url = url,
            addonName = addonName,
            pluginSourceName = scraper.name,
            addonLogo = null,
            description = buildDescription(this),
            behaviorHints = StreamBehaviorHints(
                notWebReady = null,
                bingeGroup = pluginBingeGroup(scraperId = scraper.id, url = url, name = name, title = title, language = language, quality = quality),
                countryWhitelist = null,
                proxyHeaders = headers?.let { ProxyHeaders(request = it, response = null) },
                audioDelayMs = audioDelayMs,
                audioDelayLanguage = audioDelayLanguage,
                clearKeys = clearKeys
            ),
            infoHash = infoHash,
            fileIdx = null,
            ytId = null,
            externalUrl = null,
            quality = quality,
            qualityValue = parseQualityValue(quality),
            subtitles = subtitles,
            declaredType = type
        )
    }

    private fun Stream.dedupKey(): String {
        val base = infoHash?.lowercase()?.let { hash -> "$hash:${fileIdx ?: ""}" }
            ?: clientResolve?.infoHash?.lowercase()?.let { hash -> "$hash:${clientResolve.fileIdx}" }
            ?: url
            ?: externalUrl
            ?: ytId
            ?: serverTarget?.key()
            ?: "${addonName}:${name}:${title}"
        val nameSuffix = if (base == url) {
            val discriminator = name?.takeIf { it.isNotBlank() }
            if (discriminator != null) "|$discriminator" else ""
        } else ""
        return "$base$nameSuffix"
    }

    /**
     * Build a description string from scraper result
     */
    private fun buildDescription(result: com.nuvio.tv.domain.model.LocalScraperResult): String? {
        // Quality is shown in the stream name — only show size/language in description
        val parts = mutableListOf<String>()
        result.size?.let { parts.add(it) }
        result.language?.let { parts.add(it) }
        return if (parts.isNotEmpty()) parts.joinToString(" • ") else null
    }

    private fun parseQualityValue(quality: String?): Int {
        if (quality == null) return -1
        val lower = quality.lowercase()
        return when {
            lower.contains("4k") || lower.contains("2160") -> 2160
            lower.contains("1080") -> 1080
            lower.contains("800") -> 800
            lower.contains("720") -> 720
            lower.contains("480") -> 480
            lower.contains("360") -> 360
            else -> -1
        }
    }

    /**
     * [addon]'s streams for [videoId], paced per host (#754) at [handle]'s priority. A request the pacer does not send
     * (its host cooling down, or deferred) and a refused one are unknown ([AddonSourceStates]), never "no links"; a
     * refusal whose cool-down is at most a few seconds is waited for and asked once more inside the search.
     * A sports id goes through [sportsFetch] (its time limit counts from the send, not from the queue).
     */
    private suspend fun pacedAddonStreams(
        addon: Addon,
        index: Int,
        type: String,
        videoId: String,
        sportsFetch: SportsLiveAddonFetch?,
        handle: AddonPriorityHandle
    ): NetworkResult<List<Stream>> {
        val url = streamUrlOf(addon, type, videoId)
        pacer.label(url, addon.displayName)
        fun state(state: AddonSourceStates.State, untilMs: Long? = null) = sourceStates.set(type, videoId, addon.displayName, state, untilMs)
        // #754 A2 (3.4): one retry inside the search, only within the attempts of the callers' priority and the
        // host's retry budget.
        fun mayRetry(attempt: Int) = attempt == 1 &&
            sourceStates.attempts(type, videoId, addon.displayName) < handle.current.maxAttempts && pacer.tryRetry(url)
        var attempt = 0
        while (true) {
            attempt++
            var timedOut = false
            val outcome = pacer.withPermit(url, handle) {
                state(AddonSourceStates.State.LOADING)
                sourceStates.noteAttempt(type, videoId, addon.displayName)
                // Debug builds (#754): `setprop debug.nuvio.fake429_addon <n>` refuses the n-th asked add-on.
                if (SportsLiveDebugTiming.override(FAKE_429_ADDON) == (index + 1).toLong()) {
                    pacer.onResponse(url, 429, FAKE_429_RETRY_AFTER_S, fromCache = false, kind = "stream")
                    NetworkResult.Error("fake 429", 429)
                } else if (sportsFetch == null) {
                    getStreamsFromAddon(addon, type, videoId)
                } else {
                    sportsFetch.fetch(
                        addonKey = addon.baseUrl,
                        streams = { getStreamsFromAddon(addon, type, videoId) },
                        inlineFromMeta = { pacedInlineMeta(addon, type, videoId, handle) },
                        label = addon.displayName
                    ) ?: run {
                        timedOut = true
                        NetworkResult.Error(context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_timeout))
                    }
                }
            }
            val result = when (outcome) {
                is AddonHostPacer.Outcome.NotSent -> {
                    if (outcome.reason == AddonHostPacer.Reason.RATE_LIMITED) state(AddonSourceStates.State.RATE_LIMITED, outcome.untilMs)
                    else state(AddonSourceStates.State.DEFERRED)
                    return NetworkResult.Error(context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_busy), PACER_NOT_SENT_CODE)
                }
                is AddonHostPacer.Outcome.Sent -> outcome.value
            }
            if (result is NetworkResult.Error && (result.code == 429 || result.code == 503)) {
                if (result.code == 429) pacer.noteRefusedUnlessSeen(url)
                val until = pacer.coolingUntil(url)
                val refused = result.code == 429 || until != null
                if (pacer.enabled && refused && pacer.coolingLeftMs(url) <= pacer.config.inSearchWaitMs && mayRetry(attempt)) {
                    SportsLiveDebugTiming.log { "addonRetry source=${SportsLiveDebugTiming.label(addon.displayName)}" }
                    continue
                }
                if (!refused && pacer.enabled && mayRetry(attempt)) {
                    // A 503 without Retry-After: one retry after a short jittered wait (3.4), then unknown.
                    delay(pacer.serverErrorBackoffMs())
                    continue
                }
                if (refused) state(AddonSourceStates.State.RATE_LIMITED, pacer.coolingUntil(url)) else state(AddonSourceStates.State.FAILED)
                return result
            }
            if (result is NetworkResult.Error && (result.code == 502 || result.code == 504) && pacer.enabled && mayRetry(attempt)) {
                // #754 A2 (3.4): a gateway error is asked once more after a short jittered wait, then unknown.
                delay(pacer.serverErrorBackoffMs())
                continue
            }
            if (result is NetworkResult.Error) {
                // #754 S1: a client error (404 "no streams for this id", 400...) is the add-on's answer; a server or
                // network failure, a timeout, a refusal or an unanswered meta request is unknown.
                state(
                    when {
                        timedOut -> AddonSourceStates.State.TIMED_OUT
                        result.code == AddonSourceStates.UNANSWERED_CODE -> AddonSourceStates.State.DEFERRED
                        isFinalClientError(result) -> AddonSourceStates.State.EMPTY
                        else -> AddonSourceStates.State.FAILED
                    }
                )
                if (timedOut) SportsLiveDebugTiming.log { "addonTimeout source=${SportsLiveDebugTiming.label(addon.displayName)}" }
            }
            if (attempt > 1) SportsLiveDebugTiming.log { "addonRetry ok=${result is NetworkResult.Success} source=${SportsLiveDebugTiming.label(addon.displayName)}" }
            return result
        }
    }

    /**
     * The add-ons of [supported] that [round] asks again (#754 A2). An automatic top-up beyond a host's retry budget
     * is not sent: that add-on stays refused, with no automatic top-up of its own (the next real ask tops it up).
     */
    private fun roundAddons(supported: List<Addon>, round: StreamSearchRound, type: String, videoId: String): List<Addon> =
        supported.filter { addon ->
            addon.displayName in round.addons &&
                (!round.budgeted || pacer.tryRetry(streamUrlOf(addon, type, videoId)).also { allowed ->
                    if (!allowed) sourceStates.set(type, videoId, addon.displayName, AddonSourceStates.State.RATE_LIMITED)
                })
        }

    /**
     * [addon]'s inline streams from its meta (the stream fallback), as its own paced request (#754); null when the
     * request got no sure answer (not sent, refused, failed: B1).
     */
    private suspend fun pacedInlineMeta(addon: Addon, type: String, videoId: String, handle: AddonPriorityHandle): List<Stream>? =
        when (val outcome = pacer.withPermit(addon.baseUrl, handle) { fetchInlineStreamsFromMeta(addon, type, videoId) }) {
            is AddonHostPacer.Outcome.Sent -> outcome.value
            is AddonHostPacer.Outcome.NotSent -> null
        }

    /** A client error other than a refusal or a request timeout: the add-on's own answer (#754 S1). */
    private fun isFinalClientError(error: NetworkResult.Error): Boolean =
        error.message.equals("Not Found", ignoreCase = true) ||
            (error.code != null && error.code in 400..499 && error.code != 408 && error.code != 429)

    /** [addon]'s stream url for [videoId] of [type]. */
    private fun streamUrlOf(addon: Addon, type: String, videoId: String): String {
        val cleanBaseUrl = addon.baseUrl.trimEnd('/')
        val queryStart = cleanBaseUrl.indexOf('?')
        val basePath = if (queryStart >= 0) cleanBaseUrl.substring(0, queryStart).trimEnd('/') else cleanBaseUrl
        val baseQuery = if (queryStart >= 0) cleanBaseUrl.substring(queryStart) else ""
        val encodedType = encodePathSegment(type)
        val encodedVideoId = encodePathSegment(videoId)
        return "$basePath/stream/$encodedType/$encodedVideoId.json$baseQuery"
    }

    override suspend fun getStreamsFromAddon(
        addon: Addon,
        type: String,
        videoId: String
    ): NetworkResult<List<Stream>> {
        val streamUrl = streamUrlOf(addon, type, videoId)
        Log.d(TAG, "Fetching streams type=$type videoId=$videoId url=${LogRedact.url(streamUrl)}")

        // Display info comes from the installed addon the caller already holds. Calling
        // addonRepository.fetchAddon() here caused an unconditional manifest GET ahead of every
        // queried addon's stream request: fetchAddon is the low-level fetch that does not consult
        // the cache, so this sidestepped the manifest-cache policy in AddonRepositoryImpl.
        val addonName = addon.displayName
        val addonLogo = addon.logo

        return when (val result = safeApiCall(context) { api.getStreams(streamUrl) }) {
            is NetworkResult.Success -> {
                val streams = result.data.streams?.map { 
                    it.toDomain(addonName, addonLogo) 
                } ?: emptyList()
                Log.d(TAG, "Streams success addon=$addonName count=${streams.size} url=${LogRedact.url(streamUrl)}")
                NetworkResult.Success(streams)
            }
            is NetworkResult.Error -> {
                Log.w(
                    TAG,
                    "Streams failed addon=$addonName code=${result.code} message=${LogRedact.text(result.message)} url=${LogRedact.url(streamUrl)}"
                )
                result
            }
            NetworkResult.Loading -> NetworkResult.Loading
        }
    }

    /**
     * Fetch meta for the given content and extract inline streams from the
     * matching video entry.  Returns an empty list when the addon doesn't
     * support meta or the video has no inline streams.
     * Fork #754 B1: null when the request got no sure answer (refused, server or network failure).
     */
    private suspend fun fetchInlineStreamsFromMeta(
        addon: Addon,
        type: String,
        videoId: String
    ): List<Stream>? {
        // For inline streams the meta is fetched using the content-level ID
        // (everything before the video-specific suffix).  For "other" type
        // the videoId IS the content ID; for series it is contentId:S:E.
        // Video ID formats:
        //   tt1234567:1:5      → metaId = tt1234567
        //   mal:63375:1:5      → metaId = mal:63375
        //   kitsu:12345:2      → metaId = kitsu:12345
        // Strategy: drop up to 2 trailing numeric segments (season, episode)
        // but never reduce below 2 segments for prefixed IDs (mal:X, kitsu:X).
        val metaId = run {
            val parts = videoId.split(":")
            if (parts.size <= 1) return@run videoId
            // Count trailing numeric segments
            val trailingNumericCount = parts.reversed().takeWhile { it.toIntOrNull() != null }.size
            // Keep at least 2 segments for prefixed IDs (e.g. "mal:63375"),
            // or 1 segment for IMDB-style IDs (e.g. "tt1234567")
            val firstSegment = parts.first()
            val minSegments = if (firstSegment.startsWith("tt") || firstSegment.toIntOrNull() != null) 1 else 2
            val segmentsToDrop = trailingNumericCount.coerceAtMost((parts.size - minSegments).coerceAtLeast(0))
            if (segmentsToDrop > 0) {
                parts.dropLast(segmentsToDrop).joinToString(":")
            } else {
                videoId
            }
        }
        val cleanBaseUrl = addon.baseUrl.trimEnd('/')
        val queryStart = cleanBaseUrl.indexOf('?')
        val basePath = if (queryStart >= 0) cleanBaseUrl.substring(0, queryStart).trimEnd('/') else cleanBaseUrl
        val baseQuery = if (queryStart >= 0) cleanBaseUrl.substring(queryStart) else ""
        val encodedType = encodePathSegment(type)
        val encodedMetaId = encodePathSegment(metaId)
        val metaUrl = "$basePath/meta/$encodedType/$encodedMetaId.json$baseQuery"
        Log.d(TAG, "Fetching inline streams via meta type=$type metaId=$metaId videoId=$videoId url=${LogRedact.url(metaUrl)}")
        return try {
            when (val result = safeApiCall(context) { api.getMeta(metaUrl) }) {
                is NetworkResult.Success -> {
                    val metaDto = result.data.meta ?: return emptyList()
                    val matchingVideo = metaDto.videos?.firstOrNull { it.id == videoId }
                    val streams = matchingVideo?.streams
                        ?.mapNotNull { it.toDomain(addon.displayName, addon.logo) }
                        ?: emptyList()
                    Log.d(TAG, "Inline streams from meta: addon=${addon.displayName} videoId=$videoId found=${streams.size}")
                    streams
                }
                is NetworkResult.Error -> if (isFinalClientError(result)) emptyList() else null
                NetworkResult.Loading -> null
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to fetch inline streams from meta for ${addon.displayName}: ${e.message}")
            null
        }
    }

    private fun buildMissingStreamFailure(addon: Addon): StreamAttemptFailure {
        return StreamAttemptFailure(
            addonName = addon.displayName,
            kind = StreamFailureKind.MISSING,
            detail = context.getString(com.nuvio.tv.R.string.stream_error_detail_no_streams_for_id)
        )
    }

    private fun buildAddonFailure(addon: Addon, error: NetworkResult.Error): StreamAttemptFailure {
        if (error.code == 404 || error.message.equals("Not Found", ignoreCase = true)) {
            return buildMissingStreamFailure(addon)
        }
        val normalizedReason = when {
            error.message.contains("Unable to resolve host", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_unreachable)
            error.message.contains("Failed to connect", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_connection_failed)
            error.message.contains("timeout", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_timeout)
            error.message.contains("CLEARTEXT communication", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_cleartext_blocked)
            error.message.isBlank() ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed)
            else -> error.message.replaceFirstChar { char ->
                if (char.isLowerCase()) char.titlecase() else char.toString()
            }
        }
        val httpSuffix = error.code?.takeIf { it > 0 }?.let { " (HTTP $it)" } ?: "" // Fork #754: no code for an unsent request
        return StreamAttemptFailure(
            addonName = addon.displayName,
            kind = StreamFailureKind.REQUEST_FAILED,
            detail = "$normalizedReason$httpSuffix"
        )
    }

    private fun buildAggregateFailureMessage(
        type: String,
        id: String,
        attemptedAddonNames: List<String>,
        failures: List<StreamAttemptFailure>
    ): String? {
        if (attemptedAddonNames.isEmpty()) {
            return context.getString(R.string.error_stream_no_supported_addon, type)
        }

        val triedAddons = attemptedAddonNames.joinToString(", ")
        val missingOnly = failures.isNotEmpty() && failures.all { it.kind == StreamFailureKind.MISSING }
        if (failures.isEmpty() || missingOnly) {
            return context.getString(R.string.error_stream_tried_none, triedAddons, id, type)
        }

        val issueSummary = failures
            .filter { it.kind == StreamFailureKind.REQUEST_FAILED }
            .distinctBy { it.addonName to it.detail }
            .take(3)
            .joinToString("; ") { "${it.addonName}: ${it.detail}" }

        return if (issueSummary.isBlank()) {
            context.getString(R.string.error_stream_tried_generic, triedAddons, id, type)
        } else {
            context.getString(R.string.error_stream_tried_issues, triedAddons, id, type, issueSummary)
        }
    }

    private fun encodePathSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
