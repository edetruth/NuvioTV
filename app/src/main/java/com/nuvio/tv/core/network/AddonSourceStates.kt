package com.nuvio.tv.core.network

/**
 * Each add-on's state in the latest stream search of a video (#754), beside the search's result flow so the upstream
 * result type stays as it is. An add-on that has not answered for sure (refused, cooling down, not sent, timed out,
 * failed, or its search cancelled) is UNKNOWN: never "no links", never cached as final, never a verdict.
 * Keyed by type and video id; bounded; names are add-on display names (never hosts).
 */
class AddonSourceStates(private val maxVideos: Int = 200) {
    /** Off, nothing is kept: the process-wide [shared] states are switched on by the application (tests stay apart). */
    @Volatile
    var enabled: Boolean = true

    enum class State(val unknown: Boolean) {
        QUEUED(false),
        LOADING(false),
        OK(false),
        EMPTY(false),
        RATE_LIMITED(true),
        DEFERRED(true),
        TIMED_OUT(true),
        FAILED(true),
        CANCELLED(true);

        /** Still running: neither final nor unknown. */
        val pending: Boolean get() = this == QUEUED || this == LOADING
    }

    /** One add-on's [state]; [untilMs]: when a [State.RATE_LIMITED] add-on may be asked again (A2 top-up). */
    private class Entry(var state: State, var untilMs: Long? = null, var attempts: Int = 0, var stamp: Long = 0L)

    private val videos = LinkedHashMap<String, LinkedHashMap<String, Entry>>(16, 0.75f, true)
    private var generation = 0L

    /**
     * [addonName]'s [state]. [untilMs] is kept for [State.RATE_LIMITED] only: when its host's cool-down ends (#754 A2,
     * the time of its automatic top-up); a refused add-on with none is not topped up automatically.
     */
    fun set(type: String, videoId: String, addonName: String, state: State, untilMs: Long? = null) = synchronized(this) {
        if (!enabled) return@synchronized
        val entry = videos.getOrPut(keyOf(type, videoId)) { LinkedHashMap() }.getOrPut(addonName) { Entry(state) }
        entry.state = state
        entry.untilMs = untilMs.takeIf { state == State.RATE_LIMITED }
        entry.stamp = ++generation
        while (videos.size > maxVideos) videos.remove(videos.keys.first())
    }

    /** [addonName]'s state, unless it is already final or unknown (a cancelled search does not undo an answer). */
    fun setIfPending(type: String, videoId: String, addonName: String, state: State) = synchronized(this) {
        val entry = videos[keyOf(type, videoId)]?.get(addonName) ?: return@synchronized
        if (entry.state.pending) entry.state = state
    }

    /** Every add-on of [videoId] still pending becomes [State.CANCELLED] (its search was cancelled or evicted). */
    fun cancelPending(type: String, videoId: String) = synchronized(this) {
        val states = videos[keyOf(type, videoId)] ?: return@synchronized
        states.values.forEach { if (it.state.pending) it.state = State.CANCELLED }
    }

    fun of(type: String, videoId: String): Map<String, State> =
        synchronized(this) { videos[keyOf(type, videoId)]?.mapValuesTo(LinkedHashMap()) { it.value.state }.orEmpty() }

    /** A mark of "now" for [setSince]: every state set later is newer than it (#754 A2). */
    fun stamp(): Long = synchronized(this) { generation }

    /** The states of [videoId] set after [stamp] (by a search that started then), in search order. */
    fun setSince(type: String, videoId: String, stamp: Long): Map<String, State> = synchronized(this) {
        videos[keyOf(type, videoId)]?.filterValues { it.stamp > stamp }?.mapValuesTo(LinkedHashMap()) { it.value.state }.orEmpty()
    }

    /** When refused [addonName] of [videoId] may be asked again; null when unknown or not refused (#754 A2). */
    fun untilMs(type: String, videoId: String, addonName: String): Long? =
        synchronized(this) { videos[keyOf(type, videoId)]?.get(addonName)?.untilMs }

    /** One more request of [addonName] for [videoId] was sent (#754 A2: attempts per add-on per search). */
    fun noteAttempt(type: String, videoId: String, addonName: String) = synchronized(this) {
        if (!enabled) return@synchronized
        videos.getOrPut(keyOf(type, videoId)) { LinkedHashMap() }.getOrPut(addonName) { Entry(State.LOADING) }.attempts++
    }

    /** How many requests of [addonName] the current search of [videoId] has sent. */
    fun attempts(type: String, videoId: String, addonName: String): Int =
        synchronized(this) { videos[keyOf(type, videoId)]?.get(addonName)?.attempts ?: 0 }

    /** A new search of [videoId] asks [addonName] afresh: its attempts start over. */
    fun resetAttempts(type: String, videoId: String, addonName: String) = synchronized(this) {
        videos[keyOf(type, videoId)]?.get(addonName)?.attempts = 0
    }

    /** Names of [videoId]'s add-ons whose answer is unknown (or still pending), in search order. */
    fun unknownOrPending(type: String, videoId: String): List<String> =
        of(type, videoId).filterValues { it.unknown || it.pending }.keys.toList()

    /**
     * True when an add-on of [videoId] has no sure answer: unknown, or still pending (#754 S3: a newer search of the
     * same game reset it while this one was cut off). A search of it cannot be final.
     */
    fun hasUnknown(type: String, videoId: String): Boolean = of(type, videoId).values.any { it.unknown || it.pending }

    internal fun clear() = synchronized(this) { videos.clear() }

    private fun keyOf(type: String, videoId: String) = "${type.lowercase()}\u0000$videoId"

    companion object {
        /**
         * The code of an add-on request with no sure answer (#754 B1): not sent by the pacer, or its meta fallback was
         * not answered. Never "no streams".
         */
        const val UNANSWERED_CODE = -754

        /** The process-wide states the app uses; off until the application switches them on. */
        val shared = AddonSourceStates().also { it.enabled = false }
    }
}
