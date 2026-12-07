package com.nuvio.tv.core.sportslive

/** How a switch goes while the viewer watches something (#804). */
enum class SportsLiveSwitchMode {
    /** Nothing plays that a switch would replace: it goes as it always did. */
    NONE,

    /** The game starts in a hidden player while what plays goes on, and shows at its first frame (approach A). */
    BACKGROUND,

    /** No background start may run here: the game's links are checked first, and links no probe can test stay (B). */
    CHECK
}

/**
 * #804 / #824: whether a switch may start the game in a second, hidden player on this TV now. Never with dual screen on
 * (that would be a third decoder), in picture-in-picture, on a TV that showed a decoder limit before (#106), when the
 * system says memory is low, or with the background start turned off ([enabled], the fallback B).
 */
object SportsLiveBackgroundStartRule {
    /** The background start is on (approach A); off, every switch uses the fallback B. */
    const val ENABLED = true

    fun allowed(
        enabled: Boolean,
        dual: Boolean,
        inPip: Boolean,
        decoderLimitSeen: Boolean,
        lowMemory: Boolean,
        sessionDecoderFailed: Boolean = false
    ): Boolean = enabled && !dual && !inPip && !decoderLimitSeen && !lowMemory && !sessionDecoderFailed

    /** The mode of a switch now: [protects] (something plays that it would replace) and whether a background start is [allowed]. */
    fun mode(protects: Boolean, allowed: Boolean): SportsLiveSwitchMode = when {
        !protects -> SportsLiveSwitchMode.NONE
        allowed -> SportsLiveSwitchMode.BACKGROUND
        else -> SportsLiveSwitchMode.CHECK
    }
}

/**
 * #848: the hidden player of a background start found no decoder: no more background starts in this app session (later
 * switches use the ordinary path). Session only, never saved: the hidden player's decoder failure is not proof of the
 * TV's limit (the saved limit, [com.nuvio.tv.ui.screens.sportslive.preview.SportsLiveDecoderLimit], is for preview and
 * dual failures, #106).
 */
object SportsLiveBackgroundSession {
    @Volatile
    var decoderFailed: Boolean = false
        private set

    fun noteDecoderFailure() {
        decoderFailed = true
    }

    internal fun reset() {
        decoderFailed = false
    }
}

/**
 * #804 Q2: a game that could not be checked while something played is switched to anyway when Watch is pressed on it again
 * within [windowMs]. Keyed by the game's stream key; the newest game noted replaces the one before.
 */
class SportsLiveForceSwitch(private val windowMs: Long = WINDOW_MS) {
    companion object {
        const val WINDOW_MS = 10_000L
    }

    private var key: String? = null
    private var atMs = 0L

    /** [key]'s switch could not be checked at [nowMs]: a second Watch on it within [windowMs] forces it. */
    fun note(key: String, nowMs: Long) {
        this.key = key
        atMs = nowMs
    }

    /** True (once) when Watch on [key] at [nowMs] comes within [windowMs] of its note: the switch goes as before #804. */
    fun take(key: String, nowMs: Long): Boolean {
        val forced = this.key == key && nowMs - atMs in 0 until windowMs
        if (forced) this.key = null
        return forced
    }
}
