package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.sportslive.SportsLiveAddonFetch
import com.nuvio.tv.domain.model.AddonStreams
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * One later round of a sports listing's search (#754 A2): only [addons] (display names) are asked again.
 * [fresh]: a forced caller's re-ask ("answers sent after now"; their attempts start over). Otherwise a top-up of
 * add-ons with no sure answer; [budgeted]: an automatic one, within each host's retry budget.
 */
internal data class StreamSearchRound(val addons: Set<String>, val fresh: Boolean, val budgeted: Boolean)

/**
 * A collector of a stream search that also follows its top-ups past "complete" (#754 A2): until no top-up is
 * pending ([limitMs] null, the sports surfaces), or only while one is due within [limitMs] of the first answer
 * ([withSportsLiveTopUps], the upstream list screens).
 */
class StreamTopUpWait(val limitMs: Long?) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<StreamTopUpWait>
}

/** How long an upstream list screen may stay open for a sports listing's top-up (#754 A2, F3). */
internal const val UPSTREAM_TOP_UP_WAIT_MS = 20_000L

/**
 * The player's Sources search and the Stream screen (#754 F3): for a sports id the search stays open past
 * "complete" only while a top-up is due within 20 s, then completes with the topped-up list. A longer wait completes
 * at the normal time. Other ids: unchanged.
 */
fun Flow<NetworkResult<List<AddonStreams>>>.withSportsLiveTopUps(type: String, videoId: String): Flow<NetworkResult<List<AddonStreams>>> =
    if (!SportsLiveAddonFetch.shared.isSports(videoId)) this else flowOn(StreamTopUpWait(UPSTREAM_TOP_UP_WAIT_MS))

/** The search followed until no top-up is pending (#754 A2: a screen that shows each source as it comes). */
fun Flow<NetworkResult<List<AddonStreams>>>.untilTopUpsSettled(): Flow<NetworkResult<List<AddonStreams>>> =
    flowOn(StreamTopUpWait(null))

/**
 * The results of one sports listing's search across its rounds (#754 A2): the first (every source), then top-ups and
 * fresh re-asks of single add-ons. A group is replaced by its add-on's newest answer and new groups are appended, so
 * nothing moves above what the viewer is on; an add-on re-asked that now answers "no links" loses its old group.
 * An add-on with no sure answer (refused, not sent, timed out, failed, cancelled) keeps whatever it had.
 * Thread-safe; holds no hosts.
 */
internal class StreamSearchTopUp(
    private val type: String,
    private val videoId: String,
    private val nowMs: () -> Long,
    private val states: () -> AddonSourceStates
) {
    /** One round; [addons] null for the first (every source). */
    inner class Round(val addons: Set<String>?) {
        val seen = HashSet<String>()
    }

    private val groups = ArrayList<AddonStreams>()
    private val answeredAtMs = HashMap<String, Long>()
    private val owner = HashMap<String, Round>()
    private val running = ArrayList<Round>()
    private var terminal: NetworkResult<List<AddonStreams>>? = null
    // States set before this search began belong to an earlier one (or an add-on no longer installed): never asked
    // again from here, so a caller joining before the first round marked its add-ons cannot ask one twice.
    private var since = Long.MAX_VALUE

    val isRunning: Boolean get() = synchronized(this) { running.isNotEmpty() }

    val hasLinks: Boolean get() = synchronized(this) { groups.isNotEmpty() }

    val hasUnknown: Boolean get() = states().hasUnknown(type, videoId)

    /** Starts a round asking [addons] (null: every source); from now on their answers come from it. */
    fun begin(addons: Set<String>?): Round = synchronized(this) {
        if (addons == null) since = states().stamp()
        Round(addons).also { round ->
            running += round
            addons?.forEach { owner[it] = round }
        }
    }

    /** Merges one emission of [round]; the search's result now. */
    fun onResult(round: Round, result: NetworkResult<List<AddonStreams>>): NetworkResult<List<AddonStreams>> = synchronized(this) {
        when (result) {
            is NetworkResult.Success -> {
                if (result.data.isEmpty() && round.addons == null) terminal = result
                result.data.forEach { merge(round, it) }
            }
            is NetworkResult.Error -> terminal = result
            NetworkResult.Loading -> Unit
        }
        resultLocked()
    }

    /** [round] is over: a re-asked add-on that now answered "no links" loses its old group. The search's result. */
    fun onEnd(round: Round): NetworkResult<List<AddonStreams>> = synchronized(this) {
        running.remove(round)
        val now = states().of(type, videoId)
        round.addons?.forEach { name ->
            if (owner[name] === round && name !in round.seen && now[name] == AddonSourceStates.State.EMPTY) {
                groups.removeAll { it.addonName == name }
                answeredAtMs.remove(name)
            }
        }
        resultLocked()
    }

    /**
     * [result] as a forced caller that asked at [sinceMs] sees it: an add-on's group only when it answered after
     * then (other sources' groups always). Nothing yet: loading while the search runs, else "busy" ([busyMessage]).
     */
    fun freshView(
        result: NetworkResult<List<AddonStreams>>,
        sinceMs: Long,
        complete: Boolean,
        busyMessage: String
    ): NetworkResult<List<AddonStreams>> {
        if (result !is NetworkResult.Success) return result
        val addons = states().of(type, videoId).keys
        val fresh = synchronized(this) {
            result.data.filter { it.addonName !in addons || (answeredAtMs[it.addonName] ?: Long.MIN_VALUE) >= sinceMs }
        }
        return when {
            fresh.isNotEmpty() -> NetworkResult.Success(fresh)
            !complete -> NetworkResult.Loading
            else -> NetworkResult.Error(busyMessage)
        }
    }

    /** The add-ons whose answer predates now and that no round is asking: a forced caller's re-ask. */
    fun answeredBefore(): Set<String> = notAsked().filterValues { !it.pending }.keys

    /** The add-ons with no sure answer that a new caller tops up now (their cool-down, if any, is over). */
    fun dueOnJoin(now: Long): Set<String> = notAsked()
        .filter { (name, state) -> state.unknown && (states().untilMs(type, videoId, name) ?: Long.MIN_VALUE) <= now }
        .keys

    /** When the next automatic top-up is due: the earliest cool-down end of a refused add-on with attempts left. */
    fun nextAutoDueAt(maxAttempts: Int): Long? = autoCandidates(maxAttempts).values.minOrNull()

    /** The refused add-ons whose cool-down is over at [now] and that have attempts left. */
    fun autoDueNow(now: Long, maxAttempts: Int): Set<String> = autoCandidates(maxAttempts).filterValues { it <= now }.keys

    private fun autoCandidates(maxAttempts: Int): Map<String, Long> = notAsked()
        .filterValues { it == AddonSourceStates.State.RATE_LIMITED }
        .keys
        .filter { states().attempts(type, videoId, it) < maxAttempts }
        .mapNotNull { name -> states().untilMs(type, videoId, name)?.let { name to it } }
        .toMap()

    /** The state of every add-on this search asked, except those a later round running now asks. */
    private fun notAsked(): Map<String, AddonSourceStates.State> {
        val (asking, stamp) = synchronized(this) { running.flatMap { it.addons.orEmpty() }.toSet() to since }
        return states().setSince(type, videoId, stamp).filterKeys { it !in asking }
    }

    private fun merge(round: Round, group: AddonStreams) {
        val name = group.addonName
        // A later round asked this add-on again: an older round's copy of its group is stale.
        owner[name]?.let { if (it !== round) return }
        val index = groups.indexOfFirst { it.addonName == name }
        val changed = index < 0 || groups[index] != group
        if (index >= 0) groups[index] = group else groups += group
        if (round.seen.add(name) || changed) answeredAtMs[name] = nowMs()
    }

    private fun resultLocked(): NetworkResult<List<AddonStreams>> {
        if (groups.isNotEmpty()) return NetworkResult.Success(groups.toList())
        return when (val last = terminal) {
            null -> NetworkResult.Loading
            // "No streams for this id" only when every add-on answered for sure (a later round may still find links).
            is NetworkResult.Error ->
                if (last.code == NetworkResult.STREAMS_NOT_FOUND_CODE && hasUnknown) NetworkResult.Error(last.message) else last
            else -> last
        }
    }
}
