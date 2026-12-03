package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonPriorityHandle
import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonRequestPriority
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.withTimeoutOrNull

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
    internal var sourceStates: AddonSourceStates = AddonSourceStates.shared,
    private val busyMessage: () -> String = { "Sources are busy" }
) {
    private data class Snapshot(
        val result: NetworkResult<List<AddonStreams>>,
        val version: Long,
        val isComplete: Boolean,
        // #754 A2: when the next automatic top-up is due (a follower keeps collecting for it); null when none is.
        val topUpDueAtMs: Long? = null
    )

    private class Session(
        val state: MutableStateFlow<Snapshot>,
        // #754 A2: a sports listing's later rounds and their timer run under this job.
        val rounds: Job
    ) {
        lateinit var job: Job
        @Volatile var invalidated: Boolean = false
        var completedAtMs: Long? = null
        // #754: the session's requests go at the highest priority of its current callers.
        val priority = AddonPriorityHandle()
        var startedAtMs: Long = 0L
        var lastSuccessfulResult: NetworkResult.Success<List<AddonStreams>>? = null
        // #754 A2: a sports listing's rounds (null for other ids) and how to ask single add-ons again.
        var topUp: StreamSearchTopUp? = null
        var refresh: ((AddonPriorityHandle, StreamSearchRound) -> Flow<NetworkResult<List<AddonStreams>>>)? = null
        var timer: Job? = null

        /** Still searching: its first search, or a later round (#754 A2), or a top-up is due. Never evicted or expired. */
        val busy: Boolean
            get() = completedAtMs == null || topUp?.isRunning == true || state.value.topUpDueAtMs != null
    }

    private class Joined(val session: Session, val leave: () -> Unit, val freshSinceMs: Long?)

    private val mutex = Mutex()
    private val sessions = LinkedHashMap<StreamSearchRequestKey, Session>(16, 0.75f, true)

    /**
     * The search for [key], shared by every caller of it. [refresh] asks single add-ons again: a sports listing's
     * search is then topped up instead of restarted (#754 A2). A forced caller of an older sports search gets answers
     * sent after it asked, without ending anyone else's search; a collector with [StreamTopUpWait] in its context
     * follows the top-ups past "complete".
     */
    fun observe(
        key: StreamSearchRequestKey,
        forceRefresh: Boolean,
        priority: AddonPriorityRequest = AddonPriorityRequest(),
        refresh: ((AddonPriorityHandle, StreamSearchRound) -> Flow<NetworkResult<List<AddonStreams>>>)? = null,
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        val wait = currentCoroutineContext()[StreamTopUpWait]
        // Joined before the search starts, so its first requests go at this caller's priority (#754).
        val joined = acquireSession(key, forceRefresh, priority, refresh, producer)
        val session = joined.session
        var emittedVersion = -1L
        fun view(snapshot: Snapshot): NetworkResult<List<AddonStreams>> {
            val since = joined.freshSinceMs ?: return snapshot.result
            return session.topUp?.freshView(snapshot.result, since, snapshot.isComplete, busyMessage()) ?: snapshot.result
        }
        try {
            emitAll(
                session.state.transformWhile { snapshot ->
                    if (snapshot.version != emittedVersion) {
                        emittedVersion = snapshot.version
                        emit(view(snapshot))
                    }
                    !snapshot.isComplete
                }
            )
            if (wait != null && session.topUp != null) {
                // #754 A2: past "complete", while a top-up is due (within the wait's limit).
                val deadline = wait.limitMs?.let { nowMs() + it }
                withTimeoutOrNull(wait.limitMs ?: Long.MAX_VALUE) {
                    emitAll(
                        session.state.transformWhile { snapshot ->
                            if (snapshot.version != emittedVersion) {
                                emittedVersion = snapshot.version
                                emit(view(snapshot))
                            }
                            !snapshot.isComplete || snapshot.topUpDueAtMs?.let { deadline == null || it <= deadline } == true
                        }
                    )
                }
            }
        } finally {
            joined.leave()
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
        refresh: ((AddonPriorityHandle, StreamSearchRound) -> Flow<NetworkResult<List<AddonStreams>>>)?,
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Joined {
        var created: Session? = null
        var leave: () -> Unit = {}
        var freshSinceMs: Long? = null
        val selected = mutex.withLock {
            removeExpiredLocked()
            removeObsoleteSessionsLocked(key)
            val existing = sessions[key]

            // #754 S3: a forced refresh of a sports listing joins a search that started under 10 s ago instead of
            // cancelling it (the focus re-probe used to cancel the row prefetch 100 ms in).
            val recent = existing?.takeIf {
                forceRefresh && it.completedAtMs == null && !it.invalidated && nowMs() - it.startedAtMs < JOIN_RECENT_MS &&
                    com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.isSports(key.videoId)
            }
            if (recent != null) {
                leave = recent.priority.join(priority)
                topUpOnJoinLocked(key, recent, priority)
                return@withLock recent
            }
            // #754 A2 (B3): a forced caller of an older sports search needs answers sent after now. Inside the same
            // search, each add-on that answered before is asked again; nobody else's search is ended.
            val reask = if (forceRefresh) existing?.topUp?.answeredBefore().orEmpty() else emptySet()
            if (existing != null && reask.isNotEmpty()) {
                leave = existing.priority.join(priority)
                freshSinceMs = nowMs()
                launchRoundLocked(key, existing, StreamSearchRound(reask, fresh = true, budgeted = false))
                return@withLock existing
            }
            if (forceRefresh) {
                sessions.remove(key)?.cancelAndComplete(key)
            } else if (existing != null) {
                leave = existing.priority.join(priority)
                topUpOnJoinLocked(key, existing, priority)
                return@withLock existing
            }

            createSession(key, refresh, producer).also { session ->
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
        return Joined(selected, leave, freshSinceMs)
    }

    private fun createSession(
        key: StreamSearchRequestKey,
        refresh: ((AddonPriorityHandle, StreamSearchRound) -> Flow<NetworkResult<List<AddonStreams>>>)?,
        producer: (AddonPriorityHandle) -> Flow<NetworkResult<List<AddonStreams>>>
    ): Session {
        val session = Session(
            MutableStateFlow(
                Snapshot(
                    result = NetworkResult.Loading,
                    version = 0L,
                    isComplete = false
                )
            ),
            rounds = SupervisorJob(scope.coroutineContext[Job])
        )
        if (refresh != null && com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.isSports(key.videoId)) {
            // #754 A2: a sports listing's search runs in rounds: this first one asks every source.
            val topUp = StreamSearchTopUp(key.type, key.videoId, nowMs) { sourceStates }
            session.topUp = topUp
            session.refresh = refresh
            val first = topUp.begin(null)
            session.job = scope.launch(session.rounds, start = CoroutineStart.LAZY) {
                runRound(key, session, first, producer(session.priority))
            }
            return session
        }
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
            } else {
                sessions.remove(key)
            }
        }
    }

    // ---- #754 A2: a sports listing's rounds ----

    /** A caller joined [session]: the add-ons with no sure answer whose cool-down is over are asked again now. */
    private fun topUpOnJoinLocked(key: StreamSearchRequestKey, session: Session, joiner: AddonPriorityRequest) {
        val due = session.topUp?.dueOnJoin(nowMs()).orEmpty()
        if (due.isEmpty()) return
        // OK/Watch is the user waiting: never held back by the retry budget. Prefetch is.
        launchRoundLocked(key, session, StreamSearchRound(due, fresh = false, budgeted = joiner.priority != AddonRequestPriority.PLAY))
    }

    /** Re-opens [session] (not complete) and asks [round]'s add-ons again, at its callers' priority. */
    private fun launchRoundLocked(key: StreamSearchRequestKey, session: Session, round: StreamSearchRound) {
        val topUp = session.topUp ?: return
        val refresh = session.refresh ?: return
        val started = topUp.begin(round.addons)
        session.timer?.cancel()
        session.timer = null
        session.state.update { it.copy(isComplete = false, topUpDueAtMs = null) }
        scope.launch(session.rounds) { runRound(key, session, started, refresh(session.priority, round)) }
    }

    private suspend fun runRound(key: StreamSearchRequestKey, session: Session, round: StreamSearchTopUp.Round, results: Flow<NetworkResult<List<AddonStreams>>>) {
        val topUp = session.topUp ?: return
        try {
            results.collect { result -> publish(session, topUp.onResult(round, result)) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            publish(session, topUp.onResult(round, NetworkResult.Error(error.message ?: "Failed to fetch streams")))
        } finally {
            withContext(NonCancellable) { endRound(key, session, round) }
        }
    }

    private fun publish(session: Session, result: NetworkResult<List<AddonStreams>>) {
        // A sports search's result is its add-ons' current answers (#754 A2 review B1): a list with no link left (links
        // withdrawn, now empty, or an error) clears the held one, so peek, the cache and every caller agree. An add-on
        // with no sure answer keeps its group inside [result] (StreamSearchTopUp), so a refusal still keeps its links.
        session.lastSuccessfulResult = (result as? NetworkResult.Success)?.takeIf { it.data.isNotEmpty() }
        session.state.update { current -> current.copy(result = result, version = current.version + 1) }
    }

    private suspend fun endRound(key: StreamSearchRequestKey, session: Session, round: StreamSearchTopUp.Round) {
        if (session.invalidated) return
        val topUp = session.topUp ?: return
        val result = topUp.onEnd(round)
        mutex.withLock {
            if (session.invalidated) return@withLock
            publish(session, result)
            if (topUp.isRunning) return@withLock
            // Every round is over: complete, with the next automatic top-up for a follower to wait for.
            val due = if (session.priority.hasCallers) topUp.nextAutoDueAt(session.priority.current.maxAttempts) else null
            session.state.update { it.copy(isComplete = true, topUpDueAtMs = due) }
            if (sessions[key] !== session) return@withLock
            if (session.completedAtMs == null) session.completedAtMs = nowMs()
            // No link and nothing unknown: removed as before. An unknown add-on keeps the search for its top-up.
            if (!topUp.hasLinks && !topUp.hasUnknown) {
                sessions.remove(key)
                session.rounds.cancel()
                return@withLock
            }
            if (due != null) scheduleTopUpLocked(key, session, due)
        }
    }

    private fun scheduleTopUpLocked(key: StreamSearchRequestKey, session: Session, dueAtMs: Long) {
        session.timer?.cancel()
        session.timer = scope.launch(session.rounds) {
            delay((dueAtMs - nowMs()).coerceAtLeast(0L))
            mutex.withLock { autoTopUpLocked(key, session) }
        }
    }

    /**
     * A refused add-on's cool-down is over: asked again only while someone still follows the search, and within
     * the attempts of its callers' priority (the host's retry budget is checked when the request goes).
     */
    private fun autoTopUpLocked(key: StreamSearchRequestKey, session: Session) {
        session.timer = null
        val topUp = session.topUp ?: return
        if (session.invalidated || sessions[key] !== session || topUp.isRunning) return
        val following = session.priority.hasCallers
        val maxAttempts = session.priority.current.maxAttempts
        val due = if (following) topUp.autoDueNow(nowMs(), maxAttempts) else emptySet()
        if (due.isNotEmpty()) {
            launchRoundLocked(key, session, StreamSearchRound(due, fresh = false, budgeted = true))
            return
        }
        val next = if (following) topUp.nextAutoDueAt(maxAttempts)?.takeIf { it > nowMs() } else null
        session.state.update { it.copy(topUpDueAtMs = next) }
        if (next != null) scheduleTopUpLocked(key, session, next)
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
            if (session.busy) continue
            if (now - completedAt >= completedTtlMs) {
                iterator.remove()
                session.cancelAndComplete(null)
            }
        }
    }

    private fun trimToSizeLocked() {
        // #754 (B6): only finished searches are evicted, least recently used first; a running one (or one with a
        // top-up pending, A2) never is, so the cache may hold more than [maxEntries] until one finishes.
        while (sessions.size > maxEntries) {
            val finished = sessions.entries.firstOrNull { !it.value.busy } ?: return
            sessions.remove(finished.key)
            finished.value.cancelAndComplete(null)
        }
    }

    /** Ends the session for every collector; [key] given when it may still be running: its unanswered add-ons are unknown. */
    private fun Session.cancelAndComplete(key: StreamSearchRequestKey?) {
        if (key != null && (completedAtMs == null || topUp?.isRunning == true)) sourceStates.cancelPending(key.type, key.videoId)
        invalidated = true
        state.update { current -> current.copy(isComplete = true, topUpDueAtMs = null) }
        job.cancel()
        rounds.cancel()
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
        const val JOIN_RECENT_MS = 10_000L
    }
}
