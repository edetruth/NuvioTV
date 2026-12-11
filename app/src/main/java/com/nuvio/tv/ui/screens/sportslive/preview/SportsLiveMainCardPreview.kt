package com.nuvio.tv.ui.screens.sportslive.preview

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
