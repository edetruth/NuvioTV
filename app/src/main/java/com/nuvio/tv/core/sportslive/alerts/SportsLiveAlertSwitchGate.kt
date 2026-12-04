package com.nuvio.tv.core.sportslive.alerts

import com.nuvio.tv.core.sportslive.SportsLiveReadyMark

/** What a check of a game's stream found before an alert switches to it (#481). */
enum class SwitchCheck {
    /** A link proved live and is held: the switch plays it. */
    READY,

    /** Every source was searched to the end and nothing playable came back, or every best link proved dead. */
    DEAD,

    /** No sure answer in time: an add-on busy, cooling down or slow, or the search did not finish. */
    BUSY,

    /** Links came back, but none the probe can test (debrid, server, YouTube, torrent) or none answered for sure. */
    UNVERIFIABLE
}

/** What an alert's Watch does (#481). */
enum class SwitchStep { SWITCH, STAY_DEAD, STAY_BUSY, CHECK }

/**
 * Make before break (#481): the one rule every alert Watch / Watch both goes through, on every screen (the full player, a
 * movie, dual screen, the mini player, browsing). A game known dead never replaces what plays (nor opens while browsing);
 * a game Ready with a freshly verified link switches at once; otherwise, while something plays, the game is checked first
 * and the switch happens only when the check allows it. With nothing playing there is nothing to protect: no extra check.
 */
object SportsLiveAlertSwitchGate {
    /** The longest the viewer waits for the check (6 s search + 3 s probe, and a margin); past it: [SwitchCheck.BUSY]. */
    const val CHECK_CAP_MS = 10_000L

    /** The longest the fresh card's load may take, inside [CHECK_CAP_MS]; past it nothing switches (busy, stay). */
    const val FRESH_CARD_MS = 2_000L

    /** A held link verified longer ago than this is probed again before it replaces what plays. */
    const val READY_FRESH_MS = 60_000L

    /** Something plays that the switch would replace: the full player (a game or a movie), dual screen, the mini player. */
    fun protects(watching: SportsLiveWatching): Boolean = watching.inPlayer || watching.dual || watching.miniPlaying

    /** The step before any check, from the game's [mark], whether its held link is [readyFresh], and [protects]. */
    fun before(mark: SportsLiveReadyMark?, readyFresh: Boolean, protects: Boolean): SwitchStep = when {
        mark == SportsLiveReadyMark.NO_STREAM -> SwitchStep.STAY_DEAD
        !protects -> SwitchStep.SWITCH
        mark == SportsLiveReadyMark.READY && readyFresh -> SwitchStep.SWITCH
        else -> SwitchStep.CHECK
    }

    /** The step once the check found [check]. */
    fun after(check: SwitchCheck): SwitchStep = when (check) {
        SwitchCheck.READY, SwitchCheck.UNVERIFIABLE -> SwitchStep.SWITCH
        SwitchCheck.DEAD -> SwitchStep.STAY_DEAD
        SwitchCheck.BUSY -> SwitchStep.STAY_BUSY
    }
}
