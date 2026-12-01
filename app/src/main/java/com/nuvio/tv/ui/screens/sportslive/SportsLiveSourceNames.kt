package com.nuvio.tv.ui.screens.sportslive

/**
 * #286: a game opened from dual screen shows no source name in the full player, neither in the "Playing from"
 * toast nor on its starting card, until another screen opens it again. In memory only.
 */
internal class SportsLiveSourceNameGate {
    private val hidden = mutableSetOf<String>()

    /** A screen opens [contentId]'s player or Stream screen; returns the [source] it may announce. */
    @Synchronized
    fun opened(contentId: String, source: String?, hide: Boolean): String? {
        if (hide) hidden.add(contentId) else hidden.remove(contentId)
        return source.takeUnless { hide }
    }

    /** [sourceName] as [contentId]'s starting card may show it. */
    @Synchronized
    fun shown(contentId: String?, sourceName: String?): String? = sourceName.takeUnless { contentId in hidden }
}

/** The app's one gate: the play hosts tell it what they open, the full player asks it. */
internal val SportsLiveSourceNames = SportsLiveSourceNameGate()
