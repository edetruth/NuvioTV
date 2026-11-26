package com.nuvio.tv.ui.screens.player

/**
 * Sports & Live #364: a replay whose result is hidden must not show how long the game ran (extra time, a long match hints
 * the result). Under [hideLength] the time text is the position only and "Ends at" is not shown; otherwise as before.
 */
internal fun playerTimeText(positionMs: Long, durationMs: Long, hideLength: Boolean): String =
    if (hideLength) formatTime(positionMs) else "${formatTime(positionMs)} / ${formatTime(durationMs)}"

internal fun playerShowsEndsAt(isLive: Boolean, hideLength: Boolean): Boolean = !isLive && !hideLength
