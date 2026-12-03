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

    private val videos = LinkedHashMap<String, LinkedHashMap<String, State>>(16, 0.75f, true)

    fun set(type: String, videoId: String, addonName: String, state: State) = synchronized(this) {
        if (!enabled) return@synchronized
        videos.getOrPut(keyOf(type, videoId)) { LinkedHashMap() }[addonName] = state
        while (videos.size > maxVideos) videos.remove(videos.keys.first())
    }

    /** [addonName]'s state, unless it is already final or unknown (a cancelled search does not undo an answer). */
    fun setIfPending(type: String, videoId: String, addonName: String, state: State) = synchronized(this) {
        val states = videos[keyOf(type, videoId)] ?: return@synchronized
        if (states[addonName]?.pending == true) states[addonName] = state
    }

    /** Every add-on of [videoId] still pending becomes [State.CANCELLED] (its search was cancelled or evicted). */
    fun cancelPending(type: String, videoId: String) = synchronized(this) {
        val states = videos[keyOf(type, videoId)] ?: return@synchronized
        states.entries.forEach { if (it.value.pending) it.setValue(State.CANCELLED) }
    }

    fun of(type: String, videoId: String): Map<String, State> =
        synchronized(this) { videos[keyOf(type, videoId)]?.let { LinkedHashMap(it) }.orEmpty() }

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
