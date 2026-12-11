package com.nuvio.tv.ui.screens.sportslive.matchday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayEntry
import com.nuvio.tv.ui.screens.sportslive.CatchUpTodayKind

/** #263 (MD1): Matchday's two panes, picked by the header pills. Local to the screen: never the section's selected tab. */
internal enum class MatchdayPane { LIVE_NOW, CATCH_UP }

/** One-flag rollback of Catch Up (M11): false draws Live now only, with no pills. */
internal const val MATCHDAY_CATCH_UP_ON = true

/** What OK on a Catch Up card does: play its replay, or say its word (a final with no replay yet). */
internal enum class MatchdayCatchUpOk { PLAY, INFO }

/** OK plays only an entry with a replay to play; anything else informs (fail closed). */
internal fun matchdayCatchUpOk(entry: CatchUpTodayEntry): MatchdayCatchUpOk =
    if (entry.kind == CatchUpTodayKind.REPLAY && entry.replays.isNotEmpty()) MatchdayCatchUpOk.PLAY else MatchdayCatchUpOk.INFO

/**
 * A Catch Up card's one word (#263, #1249): "Replay", where a replay left part-way picks up ([resumeMs], [resumeAt]), or
 * "Final · No replay yet". Never a game status, score, clock or duration: Catch Up has only these.
 */
internal fun matchdayCatchUpWord(
    entry: CatchUpTodayEntry,
    resumeMs: Long?,
    replay: String,
    noReplay: String,
    resumeAt: (Long) -> String
): String = when {
    entry.kind == CatchUpTodayKind.FINAL_NO_REPLAY -> noReplay
    resumeMs != null -> resumeAt(resumeMs)
    else -> replay
}

/** Catch Up's finals load and its replays are matched only while it is shown and the screen resumed. */
internal fun matchdayCatchUpActive(pane: MatchdayPane, resumed: Boolean): Boolean = pane == MatchdayPane.CATCH_UP && resumed

/**
 * The pane shown, kept across the player (saved with the screen) for the profile that chose it: another profile starts on
 * Live now (#998 F7's rule for the card left). The profile reads null for a moment after the player: that changes nothing.
 */
internal class MatchdayPaneState(pane: MatchdayPane = MatchdayPane.LIVE_NOW, private var profile: Int? = null) {
    private var pane by mutableStateOf(pane)

    fun forProfile(id: Int?) {
        if (id == null) return
        if (profile != null && profile != id) pane = MatchdayPane.LIVE_NOW
        profile = id
    }

    fun select(next: MatchdayPane) {
        pane = next
    }

    fun shown(catchUpOn: Boolean = MATCHDAY_CATCH_UP_ON): MatchdayPane = if (catchUpOn) pane else MatchdayPane.LIVE_NOW

    /** Back on Catch Up goes to Live now (true: used); on Live now it is the screen's own Back. */
    fun back(catchUpOn: Boolean = MATCHDAY_CATCH_UP_ON): Boolean {
        if (shown(catchUpOn) != MatchdayPane.CATCH_UP) return false
        pane = MatchdayPane.LIVE_NOW
        return true
    }

    fun save(): List<String> = listOf(pane.name, profile?.toString().orEmpty())

    companion object {
        fun restore(saved: List<String>): MatchdayPaneState = MatchdayPaneState(
            pane = MatchdayPane.entries.firstOrNull { it.name == saved.getOrNull(0) } ?: MatchdayPane.LIVE_NOW,
            profile = saved.getOrNull(1)?.toIntOrNull()
        )
    }
}
