package com.nuvio.tv.ui.screens.sportslive.preview

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * #714 M4-C: Settings -> Sports & Live -> "Main card preview" (this TV, all profiles; ruling Q-D): what Matchday's main
 * card plays while it has focus. Stored by name; absent or unknown reads as [WITH_SOUND] (owner 2026-12-10 23:28).
 */
enum class MainCardPreviewSetting {
    WITH_SOUND,
    MUTED,
    OFF;

    companion object {
        fun fromStored(name: String?): MainCardPreviewSetting = values().firstOrNull { it.name == name } ?: WITH_SOUND
    }
}

/** What the main card does once its spoiler gate ([sportsLivePreviewSpoilerSafe]) and focus allow a preview. */
enum class MainCardPreviewPlay {
    /** Still poster: no lookup, no player. */
    POSTER,

    /** Picture only: the audio track is disabled before the stream is prepared. */
    MUTED,

    /** Picture and sound, with audio focus. */
    SOUND
}

/**
 * The weak-box check (design 3.5) has passed on a low-class box: until it has, such boxes keep the poster. A build
 * constant, turned on only with the recorded check.
 */
internal const val LOW_CLASS_PREVIEW_PASSED = false

/** Design 3.5: `ActivityManager.isLowRamDevice` or at most 2 GB of memory. */
fun isLowClassBox(lowRamDevice: Boolean, totalMemBytes: Long): Boolean =
    lowRamDevice || totalMemBytes <= 2L * 1024L * 1024L * 1024L

/**
 * The one rule for the main card preview's mode. Fail closed: the setting or Data saver not read yet (null) keeps the
 * poster, as do Off, Data saver and a low-class box (until [LOW_CLASS_PREVIEW_PASSED]). A screen reader (read at each
 * start) or the debug test mute ([com.nuvio.tv.core.debug.TestMute]) turns With sound into Muted, so commentary never
 * talks over TalkBack and silent TV tests stay silent.
 */
fun mainCardPreviewPlay(
    setting: MainCardPreviewSetting?,
    dataSaver: Boolean?,
    lowClassBox: Boolean,
    screenReader: Boolean,
    testMute: Boolean
): MainCardPreviewPlay = when {
    setting == null || setting == MainCardPreviewSetting.OFF -> MainCardPreviewPlay.POSTER
    dataSaver != false -> MainCardPreviewPlay.POSTER
    lowClassBox && !LOW_CLASS_PREVIEW_PASSED -> MainCardPreviewPlay.POSTER
    setting == MainCardPreviewSetting.MUTED || screenReader || testMute -> MainCardPreviewPlay.MUTED
    else -> MainCardPreviewPlay.SOUND
}

/** #1364 (design 3.2): the "Sound on" hint shows on this many opens, counted on this TV. */
const val MAIN_CARD_HINT_OPENS = 3

/** The hint shows only when the card plays with sound (never muted, never under a screen reader) and has been shown fewer than [MAIN_CARD_HINT_OPENS] times. */
fun mainCardPreviewHint(play: MainCardPreviewPlay, opensShown: Int): Boolean =
    play == MainCardPreviewPlay.SOUND && opensShown < MAIN_CARD_HINT_OPENS

/** The card's TalkBack label says "with sound" only when it plays with sound (design 3.2). */
fun mainCardPreviewSpokenWithSound(play: MainCardPreviewPlay): Boolean = play == MainCardPreviewPlay.SOUND

/** What the main card's video box draws (#1292 r2). */
enum class MainCardVideo {
    /** No box: nothing plays for this card. */
    NONE,

    /** The box is mounted (the player needs its surface for the first frame) but the poster covers it: no tag, no sound hint. */
    COVERED,

    /** The first frame came: the video and its "Preview" tag show. */
    SHOWING
}

/**
 * The one rule for the main card's video box: mounted as soon as [card]'s stream is loaded (a player with no surface never
 * renders a first frame, so the sound played over a still poster; Gemini BLOCK 1), covered by the poster until that
 * frame, as Classic's pane does. Another card's preview (a re-picked main card) is never drawn here.
 */
fun mainCardVideoOf(state: SportsLivePreviewState, card: SportsLiveItem?): MainCardVideo {
    val playing = state as? SportsLivePreviewState.Playing ?: return MainCardVideo.NONE
    if (card == null || playing.item.previewKey != card.previewKey) return MainCardVideo.NONE
    return if (playing.rendering) MainCardVideo.SHOWING else MainCardVideo.COVERED
}

/**
 * The single "stage obscured" signal (design 3.1, 3.2: focus leaving and any overlay stop it): the main card may preview
 * only while it has focus, the All N grid is closed, this screen's window has focus (a Dialog window is up for the stream
 * picker, the Resolving dialog and every menu or sheet), the play host is idle (OK pressed: no preview behind its lookup or
 * picker, hand-over or not) and the Hold OK sheet is closed. The same overlay inputs as the alert host's busy check.
 */
fun mainCardStageFree(stageFocused: Boolean, gridOpen: Boolean, windowFocused: Boolean, playHostIdle: Boolean, holdOkSheet: Boolean): Boolean =
    stageFocused && !gridOpen && windowFocused && playHostIdle && !holdOkSheet

/** What the main card's player does now. */
enum class MainCardPlayer { PLAY, STOP, RELEASE }

/** An obscured stage frees the player at once (design 3.2 "stops and releases"); a card still settling only stops it (#167). */
fun mainCardPlayerAction(playing: Boolean, stageFree: Boolean): MainCardPlayer = when {
    !stageFree -> MainCardPlayer.RELEASE
    playing -> MainCardPlayer.PLAY
    else -> MainCardPlayer.STOP
}
