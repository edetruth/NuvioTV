package com.nuvio.tv.core.network

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * What an add-on request is sent for (#754), highest first: the pacer ([AddonHostPacer]) serves a host's waiting
 * requests in this order, then oldest first.
 * - [PLAY]: OK/Watch, a settled zap, a list the user opened, recovery of what plays, every movie or series search.
 * - [FOCUS]: a row the user rests on, a hover preview.
 * - [NEAR]: zap neighbours, Up Next, kickoff alerts, the ready check near kickoff.
 * - [BACKGROUND]: re-probes, ended re-checks, the periodic ready keeper.
 */
enum class AddonRequestPriority {
    PLAY, FOCUS, NEAR, BACKGROUND;

    /**
     * How many requests one search may send to one add-on at this priority (#754 A2, 3.4): the first ask and its
     * retries. Background asks once: the next real ask tops it up.
     */
    val maxAttempts: Int
        get() = when (this) {
            PLAY, FOCUS -> 3
            NEAR -> 2
            BACKGROUND -> 1
        }
}

/**
 * One caller's wish for a search (#754): its [priority], which can be raised while the search runs (OK joining a
 * prefetch makes it [AddonRequestPriority.PLAY]), and [essential] for the checks that must not starve (the focused
 * game's ended re-probe, the kickoff probe): they are served as FOCUS after a wait and are not paused after a refusal.
 */
class AddonPriorityRequest(
    priority: AddonRequestPriority = AddonRequestPriority.PLAY,
    val essential: Boolean = false
) {
    @Volatile
    var priority: AddonRequestPriority = priority
        private set

    /** Raises (never lowers) this caller's priority. */
    fun raiseTo(wanted: AddonRequestPriority) {
        synchronized(this) { if (wanted.ordinal < priority.ordinal) priority = wanted }
    }
}

/**
 * The caller's [request] carried in the coroutine context (#754), so a lookup's priority reaches its searches
 * through every layer in between. With none, a search is [AddonRequestPriority.PLAY].
 */
class AddonPriorityElement(val request: AddonPriorityRequest) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AddonPriorityElement>

    constructor(priority: AddonRequestPriority, essential: Boolean = false) : this(AddonPriorityRequest(priority, essential))
}

/** The caller's request in [context], or a new PLAY one. */
fun addonPriorityOf(context: CoroutineContext): AddonPriorityRequest = context[AddonPriorityElement]?.request ?: AddonPriorityRequest()

/**
 * The priority a shared search's requests are sent with (#754): the highest of its current callers ([join]). When
 * every caller has left, what is not sent yet falls to [AddonRequestPriority.BACKGROUND], and [hasCallers] is false.
 */
class AddonPriorityHandle {
    private val joined = ArrayList<AddonPriorityRequest>()

    /** [request] collects the search from now on; the returned function is called when it stops. */
    fun join(request: AddonPriorityRequest): () -> Unit {
        synchronized(joined) { joined += request }
        return { synchronized(joined) { joined.remove(request) } }
    }

    val current: AddonRequestPriority
        get() = synchronized(joined) { joined.minByOrNull { it.priority.ordinal }?.priority } ?: AddonRequestPriority.BACKGROUND

    val essential: Boolean get() = synchronized(joined) { joined.any { it.essential } }

    val hasCallers: Boolean get() = synchronized(joined) { joined.isNotEmpty() }

    companion object {
        /** A handle with one PLAY caller that never leaves: a search outside the session cache, or a test. */
        fun play(): AddonPriorityHandle = AddonPriorityHandle().also { it.join(AddonPriorityRequest()) }
    }
}
