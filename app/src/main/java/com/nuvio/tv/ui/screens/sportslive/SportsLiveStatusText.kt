package com.nuvio.tv.ui.screens.sportslive

import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings

/**
 * The status formatter's words ([com.nuvio.tv.core.sportslive.GameStatusText]) from string resources.
 *
 * #115 S1: built once per resources and configuration ([SportsLiveStringsMemo]), not per row: every row of a list
 * asked for the same ~28 strings on the section's first row frame. A language or other configuration change gives a
 * new configuration ([LocalConfiguration] hands out a new copy on every change), so the words follow it at once, as
 * `stringResource` did.
 */
@Composable
internal fun rememberGameStatusStrings(): GameStatusStrings {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    return GAME_STATUS_STRINGS.get(resources, configuration) {
        gameStatusStringsOf(scoreChipStringsFor(resources, configuration), resources::getString)
    }
}

/** The chip's words from string resources, once per resources and configuration (#115 S1, as [rememberGameStatusStrings]). */
@Composable
internal fun rememberScoreChipStrings(): ScoreChipStrings =
    scoreChipStringsFor(LocalContext.current.resources, LocalConfiguration.current)

private fun scoreChipStringsFor(resources: Resources, configuration: Configuration): ScoreChipStrings =
    SCORE_CHIP_STRINGS.get(resources, configuration) { scoreChipStringsOf(resources::getString) }

/** [GameStatusStrings] read through [getString] (a string resource id to its text). */
internal fun gameStatusStringsOf(chip: ScoreChipStrings, getString: (Int) -> String): GameStatusStrings = GameStatusStrings(
    liveClock = getString(R.string.sports_live_status_live_clock),
    live = getString(R.string.sports_live_live_pill),
    clockPeriod = getString(R.string.sports_live_status_clock_period),
    timeCountdown = getString(R.string.sports_live_status_time_countdown),
    inHoursMinutes = getString(R.string.sports_live_status_in_hm),
    inHours = getString(R.string.sports_live_status_in_h),
    inMinutes = getString(R.string.sports_live_status_in_m),
    final = getString(R.string.sports_live_chip_final_note),
    fullTime = getString(R.string.sports_live_results_note_ft),
    probablyEnded = getString(R.string.sports_live_probably_ended),
    postponed = getString(R.string.sports_live_chip_postponed),
    chip = chip,
    listedLive = getString(R.string.sports_live_listed_live),
    checkingScore = getString(R.string.sports_live_checking_score),
    startedAt = getString(R.string.sports_live_stage_started),
    startsAt = getString(R.string.sports_live_waiting_starts),
    // live.29 step 6 (#528): the ESPN-first list's unconfirmed rows.
    noStartTime = getString(R.string.sports_live_no_start_time),
    probablyLive = getString(R.string.sports_live_probably_live)
)

/** [ScoreChipStrings] read through [getString]. */
internal fun scoreChipStringsOf(getString: (Int) -> String): ScoreChipStrings = ScoreChipStrings(
    score = getString(R.string.sports_live_chip_score),
    live = getString(R.string.sports_live_chip_live),
    final = getString(R.string.sports_live_chip_final),
    finalNote = getString(R.string.sports_live_chip_final_note),
    postponed = getString(R.string.sports_live_chip_postponed),
    hidden = getString(R.string.sports_live_results_score_hidden),
    cancelled = getString(R.string.sports_live_chip_cancelled),
    suspended = getString(R.string.sports_live_chip_suspended),
    delayed = getString(R.string.sports_live_chip_delayed),
    abandoned = getString(R.string.sports_live_chip_abandoned),
    tennisSets = getString(R.string.sports_live_tennis_sets),
    tennisScore = getString(R.string.sports_live_tennis_score)
)

/**
 * One value for the last resources and configuration it was built for (#115 S1). The same resources object (compared
 * by identity) with an equal configuration gives the value already built; anything else builds it again and keeps the
 * new one. Composition runs on the main thread only, which is the only caller.
 */
internal class SportsLiveStringsMemo<T : Any> {
    private var resources: Any? = null
    private var configuration: Any? = null
    private var value: T? = null

    fun get(resources: Any, configuration: Any, build: () -> T): T {
        val kept = value
        if (kept != null && resources === this.resources && configuration == this.configuration) return kept
        return build().also {
            this.resources = resources
            this.configuration = configuration
            value = it
        }
    }
}

private val GAME_STATUS_STRINGS = SportsLiveStringsMemo<GameStatusStrings>()
private val SCORE_CHIP_STRINGS = SportsLiveStringsMemo<ScoreChipStrings>()
