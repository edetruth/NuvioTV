package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.scores.MyLeague
import com.nuvio.tv.core.sportslive.scores.MySport
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ScoreDelayChoices
import com.nuvio.tv.core.sportslive.scores.ScoresChoice
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.ui.screens.settings.pressAllCompetitions
import com.nuvio.tv.ui.screens.settings.pressLeague
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** First-run setup's steps (#134 phase 7), in order. */
enum class SetupStep {
    WELCOME, SPORTS, TEAMS, SCORES, DONE;

    val number: Int get() = ordinal + 1
    val previous: SetupStep? get() = entries.getOrNull(ordinal - 1)
    val next: SetupStep? get() = entries.getOrNull(ordinal + 1)
}

/** How setup ended: Skip setup (or Back on Welcome), or Go to Live Now on Done. */
enum class SetupExit { SKIPPED, FINISHED }

/** Where setup goes when it ends: back to what opened it, or Live Now. */
enum class SportsLiveSetupExitTarget { BACK, LIVE_NOW }

/**
 * Opened by the section, setup returns to it (it opens on Live Now). Run again from Settings, Skip returns to
 * Settings and Go to Live Now opens the section.
 */
fun sportsLiveSetupExitTarget(exit: SetupExit, fromSettings: Boolean): SportsLiveSetupExitTarget =
    if (fromSettings && exit == SetupExit.FINISHED) SportsLiveSetupExitTarget.LIVE_NOW else SportsLiveSetupExitTarget.BACK

/**
 * Step 4's cards (live.20): Show, Only my teams, Hide until I reveal, Never show; each is a Scores choice as
 * Settings stores it ([ScoresChoice]: Only my teams is "Hide scores for my teams only").
 */
enum class SetupScoresOption(val choice: ScoresChoice) {
    SHOW(ScoresChoice(ScoresMode.SHOW)),
    MY_TEAMS(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED, myTeamsOnly = true)),
    HIDE(ScoresChoice(ScoresMode.HIDE_UNTIL_FOCUSED)),
    NEVER(ScoresChoice(ScoresMode.OFF));

    companion object {
        fun of(choice: ScoresChoice): SetupScoresOption = entries.firstOrNull { it.choice == choice } ?: SHOW
    }
}

/** What first-run setup draws. Steps 2 and 4 edit a draft that their Next saves. */
data class SportsLiveSetupUiState(
    val step: SetupStep = SetupStep.WELCOME,
    /** Step 2's sports and leagues, from My sports as saved. */
    val sports: MySports = MySports.DEFAULT,
    /** Step 4: Show / Only my teams / Hide until I reveal / Never show, and the score delay in seconds. */
    val scoresOption: SetupScoresOption = SetupScoresOption.SHOW,
    val delaySeconds: Int = 0,
    /** For Done's summary: the followed teams and whether kickoff reminders are on for them. */
    val followed: List<FollowedTeam> = emptyList(),
    val remindMyTeams: Boolean = true,
    /** Set once: the screen leaves. */
    val exit: SetupExit? = null
)

private data class SetupDraft(
    val step: SetupStep = SetupStep.WELCOME,
    val sports: MySports = MySports.DEFAULT,
    val scores: ScoresChoice = ScoresChoice(),
    val delaySeconds: Int = 0,
    val exit: SetupExit? = null
) {
    /**
     * This draft once the saved settings went from [before] to [now] (#572): a field the user has not changed
     * (still as [before]) follows [now], so settings a sync brings while setup is open show in its steps; a
     * field the user picked stays theirs. [before] null: the first read, every field starts from it.
     */
    fun follow(before: SetupSaved?, now: SetupSaved): SetupDraft = copy(
        sports = if (before == null || sports == before.sports) now.sports else sports,
        scores = if (before == null || scores == before.scores) now.scores else scores,
        delaySeconds = if (before == null || delaySeconds == before.delaySeconds) now.delaySeconds else delaySeconds
    )
}

/** What setup's steps edit, as saved. */
private data class SetupSaved(val sports: MySports, val scores: ScoresChoice, val delaySeconds: Int)

/**
 * First-run setup (#134 phase 7): five skippable steps. Each Next saves its step (My sports on step 2, the
 * score settings on step 4; teams are followed in place on step 3), so leaving halfway keeps what was picked.
 * Skip saves nothing more, so what was not reached keeps today's defaults.
 *
 * Next saves only what the user changed from the saved settings (#572): on a new TV setup can open before the
 * account's settings arrive, and an untouched step saved then would be stamped as the newest change, so the
 * sync would copy plain defaults (Scores: Show) over the account's choices on every TV. Untouched drafts also
 * follow the saved settings while setup is open, so settings the sync brings show in the steps.
 */
@HiltViewModel
class SportsLiveSetupViewModel @Inject constructor(
    private val prefs: SportsLivePreferencesDataStore
) : ViewModel() {

    private val draft = MutableStateFlow(SetupDraft())
    private var saving = false

    /** The settings as last read; null until the first read. */
    private var saved: SetupSaved? = null

    val uiState: StateFlow<SportsLiveSetupUiState> = combine(draft, prefs.followedTeams, prefs.alertSettings) { d, followed, alerts ->
        SportsLiveSetupUiState(
            step = d.step,
            sports = d.sports,
            scoresOption = SetupScoresOption.of(d.scores),
            delaySeconds = d.delaySeconds,
            followed = followed,
            remindMyTeams = alerts.remindMyTeams,
            exit = d.exit
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SportsLiveSetupUiState())

    init {
        // The drafts start from what is saved, so a re-run from Settings shows the current choices, and keep
        // following it where the user changed nothing (a sync arriving while setup is open, #572).
        viewModelScope.launch {
            savedSettings().distinctUntilChanged().collect { now ->
                val before = saved
                saved = now
                draft.update { it.follow(before, now) }
            }
        }
    }

    private fun savedSettings() = combine(prefs.mySports, prefs.scoresChoice, prefs.scoreSettings) { sports, choice, scores ->
        SetupSaved(sports, choice, scores.delaySeconds)
    }

    /** Step 2: a sport on or off (the last sport stays on). */
    fun toggleSport(sport: MySport) = draft.update { it.copy(sports = it.sports.toggleSport(sport)) }

    /** Step 2: a league pressed; no league left turns its sport off, as in Settings. */
    fun pressLeague(league: MyLeague) = draft.update { it.copy(sports = it.sports.pressLeague(league)) }

    /** Step 2: soccer's "All competitions" pressed. */
    fun pressAllCompetitions() = draft.update { it.copy(sports = it.sports.pressAllCompetitions()) }

    /** Step 4: the scores card picked. */
    fun selectScoresMode(mode: ScoresMode) = draft.update { it.copy(scores = ScoresChoice(mode)) }

    /** Step 4: a scores card picked, Only my teams included. */
    fun selectScoresOption(option: SetupScoresOption) = draft.update { it.copy(scores = option.choice) }

    /** Step 4: the score delay picked. */
    fun selectDelay(seconds: Int) = draft.update { it.copy(delaySeconds = ScoreDelayChoices.coerce(seconds)) }

    /**
     * Next: saves this step, then shows the next one; on Done, leaves for Live Now. Ignored until the saved settings
     * were first read (a slow box), as the drafts would still be the defaults (#572).
     */
    fun next() {
        if (saving || draft.value.exit != null || saved == null) return
        saving = true
        viewModelScope.launch {
            try {
                val current = draft.value
                save(current)
                draft.update { it.copy(step = current.step.next ?: it.step, exit = if (current.step.next == null) SetupExit.FINISHED else null) }
            } finally {
                saving = false
            }
        }
    }

    /** Back: the previous step (its picks kept); on Welcome, the same as Skip. */
    fun back() {
        if (saving || draft.value.exit != null) return
        val previous = draft.value.step.previous ?: return skip()
        draft.update { it.copy(step = previous) }
    }

    /** Skip setup: leaves without saving this step; what earlier Nexts saved stays. */
    fun skip() {
        if (saving) return
        draft.update { if (it.exit == null) it.copy(exit = SetupExit.SKIPPED) else it }
    }

    /** Saves the step's fields the user changed; an unchanged one is not written, so never stamped newer (#572). */
    private suspend fun save(current: SetupDraft) {
        val stored = saved ?: return
        when (current.step) {
            SetupStep.SPORTS -> if (current.sports != stored.sports) prefs.updateMySports { current.sports }
            SetupStep.SCORES -> {
                if (current.scores != stored.scores) prefs.updateScoresChoice { current.scores }
                if (current.delaySeconds != stored.delaySeconds) prefs.setScoreDelaySeconds(current.delaySeconds)
            }
            SetupStep.WELCOME, SetupStep.TEAMS, SetupStep.DONE -> Unit
        }
    }
}

/** Sports & Live opening: claims first-run setup for the active profile ([SportsLivePreferencesDataStore.claimFirstRunSetup]). */
@HiltViewModel
class SportsLiveSetupGateViewModel @Inject constructor(
    private val prefs: SportsLivePreferencesDataStore
) : ViewModel() {
    suspend fun claim(): Boolean = prefs.claimFirstRunSetup()
}
