package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonPriorityHandle
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.AddonStreams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class StreamSearchRequestKey(
    val profileId: Int,
    val type: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val sourceConfiguration: String,
    val searchMode: String = "",
    val priorityBingeGroup: String = ""
)

/**
 * Keeps a small set of source searches alive independently of UI collectors.
 * Completed results are memory-only and short-lived because addon URLs may expire.
 */
internal class StreamSearchSessionCache(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val completedTtlMs: Long = DEFAULT_COMPLETED_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val sourceStates: AddonSourceStates = AddonSourceStates.shared
) {
    private data class Snapshot(
        val result: NetworkResult<List<AddonStreams>>,
        val version: Long,
        val isComplete: Boolean
    )

    private class Session(
        val state: MutableStateFlow<Snapshot>
    ) {
        lateinit var job: Job
        @Volatile var invalidated: Boolean = false
        var completedAtMs: Long? = null
        // #754: the session's requests go at the highest priority of its current callers.
        val priority = AddonPriorityHandle()
        // #754: a search that ended with an add-on unknown (refused, not sent, timed out) is kept only briefly.
        var ttlMs: Long? = null
        var startedAtMs: Long = 0L
        var lastSuccessfulResult: NetworkResult.Success<List<AddonStreams>>? = null
    }

    private val mutex = Mutex()
    private val sessions = LinkedHashMap<StreamSearchRequestKey, Session>(16, 0.75f, true)

    fun observe(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        priority: AddonPriorityRequest = AddonPriorityRequest(),
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        // Joined before the search starts, so its first requests go at this caller's priority (#754).
        val (session, leave) = acquireSession(key, forceRefresh, priority, producer)
        var emittedVersion = -1L
        try {
            emitAll(
                session.state.transformWhile { snapshot ->
                    if (snapshot.version != emittedVersion) {
                        emittedVersion = snapshot.version
                        emit(snapshot.result)
                    }
                    !snapshot.isComplete
                }
            )
        } finally {
            leave()
        }
    }

    /**
     * Streams already held for this episode, without starting a search.
     * The addon, plugin, and debrid setup must match. A different search mode for the
     * same preferred plugin is still visible. When the caller names a plugin priority,
     * another plugin's cache is not returned. When the caller does not, a single
     * cached priority is used; several competing priorities are left unresolved.
     */
    suspend fun peek(key: StreamSearchRequestKey): List<AddonStreams>? = mutex.withLock {
        removeExpiredLocked()
        val matches = sessions.filterKeys { it.matchesCachedRequest(key) }
        if (matches.isEmpty()) return@withLock null
        val samePriority = matches.filterKeys { it.priorityBingeGroup == key.priorityBingeGroup }
        val candidates = when {
            samePriority.isNotEmpty() -> samePriority
            key.priorityBingeGroup.isNotEmpty() -> return@withLock null
            matches.keys.map { it.priorityBingeGroup }.distinct().size == 1 -> matches
            else -> return@withLock null
        }
        val ordered = candidates.entries.sortedWith(
            compareByDescending<Map.Entry<StreamSearchRequestKey, Session>> { it.key == key }
                .thenByDescending { it.key.searchMode.isEmpty() }
        )
        ordered.firstNotNullOfOrNull { snapshotData(it.value)?.takeIf { streams -> streams.isNotEmpty() } }
            ?: ordered.firstNotNullOfOrNull { snapshotData(it.value) }
    }

    private suspend fun acquireSession(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        priority: AddonPriorityRequest,
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Pair<Session, () -> Unit> {
        var created: Session? = null
        var leave: () -> Unit = {}
        val selected = mutex.withLock {
            removeExpiredLocked()
            removeObsoleteSessionsLocked(key)

            // #754 S3: a forced refresh of a sports listing joins a search that started under 10 s ago instead of
            // cancelling it (the focus re-probe used to cancel the row prefetch 100 ms in).
            val recent = sessions[key]?.takeIf {
                forceRefresh && it.completedAtMs == null && !it.invalidated && nowMs() - it.startedAtMs < JOIN_RECENT_MS &&
                    com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.isSports(key.videoId)
            }
            if (recent != null) {
                leave = recent.priority.join(priority)
                return@withLock recent
            }
            if (forceRefresh) {
                sessions.remove(key)?.cancelAndComplete(key)
            } else {
                sessions[key]?.let { existing ->
                    leave = existing.priority.join(priority)
                    return@withLock existing
                }
            }

            createSession(key, producer).also { session ->
                session.startedAtMs = nowMs()
                leave = session.priority.join(priority)
                sessions[key] = session
                trimToSizeLocked()
                created = session
            }
        }
        withContext(NonCancellable) {
            created?.job?.start()
        }
        return selected to leave
    }

    private fun createSession(
        key: StreamSearchRequestKey,
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Session {
        val session = Session(
            MutableStateFlow(
                Snapshot(
                    result = NetworkResult.Loading,
                    version = 0L,
                    isComplete = false
                )
            )
        )
        session.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                producer(session.priority).collect { result ->
                    if (result is NetworkResult.Success && result.data.isNotEmpty()) {
                        session.lastSuccessfulResult = result
                    }
                    session.state.update { current ->
                        Snapshot(
                            result = result,
                            version = current.version + 1,
                            isComplete = false
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                session.state.update { current ->
                    Snapshot(
                        result = NetworkResult.Error(error.message ?: "Failed to fetch streams"),
                        version = current.version + 1,
                        isComplete = false
                    )
                }
            } finally {
                completeSession(key, session)
            }
        }
        return session
    }

    private suspend fun completeSession(key: StreamSearchRequestKey, session: Session) {
        if (session.invalidated) return
        session.state.update { current ->
            val lastSuccess = session.lastSuccessfulResult
            if (lastSuccess != null && current.result !is NetworkResult.Success) {
                Snapshot(
                    result = lastSuccess,
                    version = current.version + 1,
                    isComplete = true
                )
            } else {
                current.copy(isComplete = true)
            }
        }
        mutex.withLock {
            if (sessions[key] !== session) return@withLock
            if (session.lastSuccessfulResult != null) {
                session.completedAtMs = nowMs()
                // Sports ids only (#754 S1): movies and series keep upstream's cache time.
                if (com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.isSports(key.videoId) &&
                    sourceStates.hasUnknown(key.type, key.videoId)
                ) {
                    session.ttlMs = UNKNOWN_TTL_MS
                }
            } else {
                sessions.remove(key)
            }
        }
    }

    private fun removeObsoleteSessionsLocked(requestedKey: StreamSearchRequestKey) {
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val (existingKey, session) = iterator.next()
            val belongsToAnotherProfile = existingKey.profileId != requestedKey.profileId
            // Search mode and the preferred plugin are different sessions for the same
            // episode, not a new addon setup. Replacing one must not abort the other.
            val sourceConfigurationChanged = existingKey.matchesMediaRequest(requestedKey) &&
                existingKey.sourceConfiguration != requestedKey.sourceConfiguration
            if (belongsToAnotherProfile || sourceConfigurationChanged) {
                iterator.remove()
                session.cancelAndComplete(existingKey)
            }
        }
    }

    private fun removeExpiredLocked() {
        val now = nowMs()
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val session = iterator.next().value
            val completedAt = session.completedAtMs ?: continue
            if (now - completedAt >= (session.ttlMs ?: completedTtlMs)) {
                iterator.remove()
                session.cancelAndComplete(null)
            }
        }
    }

    private fun trimToSizeLocked() {
        // #754 (B6): only finished searches are evicted, least recently used first; a running one never is, so the
        // cache may hold more than [maxEntries] until one finishes.
        while (sessions.size > maxEntries) {
            val finished = sessions.entries.firstOrNull { it.value.completedAtMs != null } ?: return
            sessions.remove(finished.key)
            finished.value.cancelAndComplete(null)
        }
    }

    /** Ends the session for every collector; [key] given when it may still be running: its unanswered add-ons are unknown. */
    private fun Session.cancelAndComplete(key: StreamSearchRequestKey?) {
        if (key != null && completedAtMs == null) sourceStates.cancelPending(key.type, key.videoId)
        invalidated = true
        state.update { current -> current.copy(isComplete = true) }
        job.cancel()
    }

    private fun snapshotData(session: Session): List<AddonStreams>? =
        (session.state.value.result as? NetworkResult.Success)?.data
            ?: session.lastSuccessfulResult?.data

    private fun StreamSearchRequestKey.matchesMediaRequest(other: StreamSearchRequestKey): Boolean =
        profileId == other.profileId &&
            type == other.type &&
            videoId == other.videoId &&
            season == other.season &&
            episode == other.episode

    private fun StreamSearchRequestKey.matchesCachedRequest(other: StreamSearchRequestKey): Boolean =
        matchesMediaRequest(other) && sourceConfiguration == other.sourceConfiguration

    private companion object {
        const val DEFAULT_COMPLETED_TTL_MS = 15 * 60 * 1_000L
        // #754 (B6): a game with 5 listings is 5 searches.
        const val DEFAULT_MAX_ENTRIES = 48
        const val UNKNOWN_TTL_MS = 60_000L
        const val JOIN_RECENT_MS = 10_000L
    }
}
