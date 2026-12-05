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

    /** Links came back, but none the probe can test (debrid, server, YouTube, torrent). */
    UNVERIFIABLE
}

/**
 * What an alert's Watch does (#481). [SWITCH_ON_FIRST_FRAME] (#804): the game starts in a hidden player while what plays
 * goes on, and is shown only once it draws its first frame. [STAY_UNVERIFIABLE] (#804, the stop-rule split): links no probe
 * can test, with no background start allowed, never replace what plays.
 */
enum class SwitchStep { SWITCH, SWITCH_ON_FIRST_FRAME, STAY_DEAD, STAY_BUSY, STAY_UNVERIFIABLE, CHECK }

/**
 * Make before break (#481): the one rule every alert Watch / Watch both goes through while something plays (the full
 * player, a movie, dual screen, the mini player). A game known dead never replaces what plays; a game Ready with a freshly
 * verified link switches at once; otherwise the game is checked first and the switch happens only when the check allows
 * it. With nothing playing there is nothing to protect: Watch goes as it did before #481 (Q4).
 *
 * #804: while something plays, a switch the gate allows starts the game in the background ([backgroundStart]: allowed on
 * this screen, [com.nuvio.tv.core.sportslive.SportsLiveBackgroundStartRule]) and shows it at its first frame; where no
 * background start may run, links no probe can test stay ([SwitchStep.STAY_UNVERIFIABLE]).
 */
object SportsLiveAlertSwitchGate {
    /**
     * The longest the viewer waits for the whole decision: the fresh card's load ([FRESH_CARD_MS]) and the check (up to a 6 s
     * search and a 3 s probe, so a slow one is cut); past it: [SwitchCheck.BUSY].
     */
    const val CHECK_CAP_MS = 10_000L

    /** The longest the fresh card's load may take, inside [CHECK_CAP_MS]; past it nothing switches (busy, stay). */
    const val FRESH_CARD_MS = 2_000L

    /** A held link verified longer ago than this is probed again before it replaces what plays. */
    const val READY_FRESH_MS = 60_000L

    /** Something plays that the switch would replace: the full player (a game or a movie), dual screen, the mini player. */
    fun protects(watching: SportsLiveWatching): Boolean = watching.inPlayer || watching.dual || watching.miniPlaying

    /**
     * The step before any check, from the game's [mark], whether its held link is [readyFresh], [protects], and whether a
     * [backgroundStart] may run (#804).
     */
    fun before(mark: SportsLiveReadyMark?, readyFresh: Boolean, protects: Boolean, backgroundStart: Boolean = false): SwitchStep = when {
        !protects -> SwitchStep.SWITCH
        mark == SportsLiveReadyMark.NO_STREAM -> SwitchStep.STAY_DEAD
        mark == SportsLiveReadyMark.READY && readyFresh -> switch(backgroundStart)
        else -> SwitchStep.CHECK
    }

    /**
     * The step once the check found [check], while something plays. Ready goes, at its first frame when a
     * [backgroundStart] may run (#804 Q1); links no probe can test go only that way, else stay (#804, stop-rule split).
     */
    fun after(check: SwitchCheck, backgroundStart: Boolean = false): SwitchStep = when (check) {
        SwitchCheck.READY -> switch(backgroundStart)
        SwitchCheck.UNVERIFIABLE -> if (backgroundStart) SwitchStep.SWITCH_ON_FIRST_FRAME else SwitchStep.STAY_UNVERIFIABLE
        SwitchCheck.DEAD -> SwitchStep.STAY_DEAD
        SwitchCheck.BUSY -> SwitchStep.STAY_BUSY
    }

    private fun switch(backgroundStart: Boolean): SwitchStep =
        if (backgroundStart) SwitchStep.SWITCH_ON_FIRST_FRAME else SwitchStep.SWITCH
}
