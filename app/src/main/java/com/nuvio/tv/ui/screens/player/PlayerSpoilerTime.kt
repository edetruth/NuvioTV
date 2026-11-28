package com.nuvio.tv.ui.screens.player

/**
 * Sports & Live #364: a replay whose result is hidden must not show how long the game ran (extra time, a long match hints
 * the result). Under [hideLength] the time text is the position only and "Ends at" is not shown; otherwise as before.
 */
internal fun playerTimeText(positionMs: Long, durationMs: Long, hideLength: Boolean): String =
    if (hideLength) formatTime(positionMs) else "${formatTime(positionMs)} / ${formatTime(durationMs)}"

internal fun playerShowsEndsAt(isLive: Boolean, hideLength: Boolean): Boolean = !isLive && !hideLength

/**
 * #364 (P3): chapter ticks, titles and the chapters panel (per-chapter progress and time left) show where a game's parts
 * and overtime fall, so a hidden replay shows none. Elapsed time stays the only length hint.
 */
internal fun <T> playerChaptersShown(chapters: List<T>, hideLength: Boolean): List<T> = if (hideLength) emptyList() else chapters

/** #364 (P4): a hidden replay offers no next-episode card and never auto-advances (it may be a later game's replay). */
internal fun playerNextEpisodeAllowed(hideLength: Boolean): Boolean = !hideLength
