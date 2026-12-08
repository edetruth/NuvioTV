package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.scores.LiveScoreTracking
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Live scores for a screen that lists Sports & Live cards (the section, Home's Live now row). Collect
 * [scores] with the lifecycle (`collectAsStateWithLifecycle`): the repository polls only while someone
 * does. Hide until focused reveals a card's score after [ResultSpoilerReveal.REVEAL_AFTER_MS] of focus.
 */
@HiltViewModel
class SportsLiveScoresViewModel @Inject constructor(
    private val repo: LiveScoresRepository,
    private val spoilers: SpoilerProtectionStore
) : ViewModel() {

    /** Delayed scores by card key (a merged card's primary streamKey); empty while Scores is Off. */
    val scores: StateFlow<Map<String, ScoreSnapshot>> = repo.scores

    /** Card keys the score feeds confirmed they do not have (#215): an addon-live one reads "Listed live". */
    val unmatched: StateFlow<Set<String>> = repo.unmatched

    /** #462: ESPN known unreachable for [item] (its leagues' feeds failing): Home skips the wait for ESPN's answer. */
    fun espnUnreachable(item: SportsLiveItem): Boolean = repo.espnUnreachable(item)

    /**
     * The Scores setting; null until read, so nothing is tracked or shown before it is known. #954: read also while no
     * screen watches, so a return from Settings never starts from the old setting.
     */
    val mode: StateFlow<ScoresMode?> = repo.mode.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val tracking: LiveScoreTracking get() = repo

    // #744: tied to the Scores setting: a dwell counts only under Hide, and a setting change hides every card again.
    private val reveal = ResultSpoilerReveal(viewModelScope, repo.mode)

    /** Card keys revealed under Hide until focused; they stay revealed while the screen lives and the setting holds. */
    val revealed: StateFlow<Set<String>> = reveal.revealed

    /**
     * The focused card's row as [tab] draws it, or null when no card is focused. #915, #916: the row decides. Only a Live now
     * row a rest can reveal ([ScoreboardRow.revealable]) starts the dwell: never an Upcoming one, a protected game, one the
     * truth pass has not confirmed, or (#888 B1) one not started, so its score stays hidden once that changes.
     */
    fun onCardFocus(row: ScoreboardRow?, tab: SportsLiveTab) =
        reveal.onFocus(row?.takeIf { tab == SportsLiveTab.LIVE_NOW && it.revealable }?.item?.streamKey)

    /** Dual screen's highlighted pane, by its game's card key: a pane has no row, so its served score decides (#916). */
    fun onPaneFocus(key: String?) = reveal.onFocus(key?.takeIf { scores.value[it]?.revealsOnRest == true })

    /** Spoiler protection (#151), as the scores are stamped with it. */
    val protection: StateFlow<SpoilerProtection> = repo.protection

    /** More… → Watch later (no spoilers) on [event]'s game. */
    fun saveForLater(event: ScoreSnapshot) {
        viewModelScope.launch { spoilers.saveForLater(event) }
    }

    /** More… → Reveal result: [event]'s protection ends. */
    fun revealResult(event: ScoreSnapshot) {
        viewModelScope.launch { spoilers.reveal(event) }
    }

    /**
     * #686 W1: Reveal result on a Replays card ([replay], [event] its strict ESPN game when it has one). #743: the game
     * the gate knows for it ([sportsLiveReplayEventId]) ends too, so Catch up, Results and the Game page follow.
     */
    fun revealReplay(replay: SportsLiveItem, event: ScoreSnapshot?) {
        viewModelScope.launch { spoilers.revealReplay(replay, event, sportsLiveReplayEventId(replay, event)) }
    }
}

/**
 * A screen's tracked cards, gated by its lifecycle and the Scores setting: the cards are tracked only
 * while the screen is started and Scores is not Off; stopping, disposing or turning Scores Off
 * untracks the screen, so nothing polls for a screen no one sees.
 */
internal class LiveScoresTracker(private val screenId: String, private val target: LiveScoreTracking) {
    private var cards: List<SportsLiveItem> = emptyList()
    private var enabled = false
    private var started = false
    private var trackedCards: List<SportsLiveItem>? = null

    fun update(cards: List<SportsLiveItem>, enabled: Boolean) {
        this.cards = cards
        this.enabled = enabled
        sync()
    }

    fun onStart() {
        started = true
        sync()
    }

    fun onStop() {
        started = false
        sync()
    }

    private fun sync() {
        val wanted = cards.takeIf { started && enabled && it.isNotEmpty() }
        if (wanted == trackedCards) return
        trackedCards = wanted
        if (wanted == null) target.untrack(screenId) else target.track(screenId, wanted)
    }
}

/**
 * Tracks [cards] for [screenId] while this composition's lifecycle is started (ON_START tracks, ON_STOP
 * and disposal untrack) and [enabled] (Scores not Off).
 */
@Composable
internal fun TrackLiveScores(screenId: String, cards: List<SportsLiveItem>, enabled: Boolean, tracking: LiveScoreTracking) {
    val tracker = remember(screenId, tracking) { LiveScoresTracker(screenId, tracking) }
    SideEffect { tracker.update(cards, enabled) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, tracker) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> tracker.onStart()
                Lifecycle.Event.ON_STOP -> tracker.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tracker.onStop()
        }
    }
}

/** What the section's score feed gives its screen: Classic's, and the Matchday look's (M2, #266). */
internal data class SportsLiveScoreFeed(
    val scores: Map<String, ScoreSnapshot>,
    val mode: ScoresMode?,
    val revealed: Set<String>,
    val protection: SpoilerProtection
) {
    /** #954: what may be shown now: a kept list that shows more is not drawn ([mayDrawUnder]). */
    val spoilerStamp: SpoilerStamp get() = SpoilerStamp.of(mode, protection)
}

/**
 * The section's score feed (M2, #266; moved from the Classic screen, same code): collects the scores, merges the state
 * build's own, and tracks [cards] for SCREEN_SECTION. Both looks call it: without it no game is ever confirmed live.
 */
@Composable
internal fun rememberSportsLiveScoreFeed(
    scoresViewModel: SportsLiveScoresViewModel,
    uiState: SportsLiveUiState,
    cards: List<SportsLiveItem>
): SportsLiveScoreFeed {
    // Live scores for the Live now and Upcoming cards on screen, polled only while the screen is
    // started and Scores is not Off. Followed teams' games come first in these lists.
    val allScores by scoresViewModel.scores.collectAsStateWithLifecycle()
    // live.29 step 6 (#528): under the ESPN-first list a Live now row the truth pass does not confirm shows no score of a
    // stale snapshot anywhere (row, stage, chips): no score without a feed's answer.
    // Spoiler protection (#151): the scores come stamped with it; a kept Just ended final is stamped here.
    val protection by scoresViewModel.protection.collectAsStateWithLifecycle()
    // #562: the state build's own scores (statuses and scores from one answer), so the stage matches its row; protected
    // by the protection now (review M1).
    val scores = remember(allScores, uiState.truthScores, uiState.truthStatuses, protection) {
        sportsLiveTruthScores(uiState.truthScores?.let { sportsLiveProtectedNow(it, protection) } ?: allScores, uiState.truthStatuses)
    }
    val scoresMode by scoresViewModel.mode.collectAsStateWithLifecycle()
    val revealed by scoresViewModel.revealed.collectAsStateWithLifecycle()
    TrackLiveScores(
        screenId = LiveScoresRepository.SCREEN_SECTION,
        // Live now tracks the whole tab (every filter), so each game's feed answers before it may be
        // estimated as ended (#60) and the tab count does not change with the filter. J4: and the strip's later-today
        // games, so their cards get ESPN's logos and names (Mavericks vs Clippers drew "Da… Lo…" untracked).
        cards = cards,
        // Under Off too: only the start of games listed live is read then, never a score (live.20, a wrong LIVE).
        enabled = scoresMode != null,
        tracking = scoresViewModel.tracking
    )
    return SportsLiveScoreFeed(scores, scoresMode, revealed, protection)
}

/** The board's score inputs (#71), pushed to the view model; both looks call it (M2, #266; moved from the Classic screen). */
@Composable
internal fun PublishSportsLiveBoardScores(
    viewModel: SportsLiveViewModel,
    scores: Map<String, ScoreSnapshot>,
    scoresMode: ScoresMode?,
    revealed: Set<String>,
    protection: SpoilerProtection,
    replayMatches: Map<String, ScoreSnapshot>,
    replaysTabItems: List<SportsLiveItem>
) {
    LaunchedEffect(scores, scoresMode, revealed, protection, replayMatches, replaysTabItems) {
        val saved = sportsLiveSavedReplayKeys(replaysTabItems, replayMatches, protection)
        viewModel.setBoardScores(SportsLiveBoardScores(scores, scoresMode, revealed, protection, saved, replayMatches))
    }
}

/**
 * The board's score inputs from the whole [feed] (M3-B, #262): the Matchday look has no Replays, so it names none. A seam test
 * keeps Matchday files from reading the feed's score map, so they hand over the feed itself.
 */
@Composable
internal fun PublishSportsLiveBoardScores(viewModel: SportsLiveViewModel, feed: SportsLiveScoreFeed) =
    PublishSportsLiveBoardScores(viewModel, feed.scores, feed.mode, feed.revealed, feed.protection, emptyMap(), emptyList())

/** The wall clock, updated every [stepMs] while composed: moves Live now cards whose game ended (#60). */
@Composable
internal fun rememberSportsLiveClockMs(stepMs: Long = 30_000L): State<Long> =
    produceState(System.currentTimeMillis(), stepMs) {
        while (true) {
            delay(stepMs)
            value = System.currentTimeMillis()
        }
    }

/**
 * The section's cards to track for scores: Live now's whole tab (every filter) and the strip's later-today games
 * ([laterToday], J4); while More live's view is open, its games too (live.23 review M2: they are outside Live now's My
 * sports list, so they never got a score, and a final never moved them out of LIVE). They are live games outside My
 * sports, so they take the feed budget after My sports' own. live.27: Other streams too (More live's last group), as when
 * they were Live now's rows: ESPN is asked again for them, so one ESPN gets a game for comes back. Upcoming tracks what
 * it shows too.
 *
 * #559: Live now's games and the strip's later-today ones are tracked on every tab while the section is open. The state
 * builds Live now on every tab (its live / final split, the LIVE count, the board shown at once on return), so dropping
 * them on a tab switch served a scores map without them, and Live now's rows lost their ESPN game: no score, a final
 * back to LIVE, the count jumping, until their feeds answered again after the return. Their feeds poll at the pace they
 * had on Live now (Results' Today reuses those answers, #67); nothing is tracked once the section stops.
 */
internal fun sectionTrackedCards(state: SportsLiveUiState, laterToday: List<SportsLiveItem>): List<SportsLiveItem> {
    val listed = state.tabs[SportsLiveTab.LIVE_NOW].orEmpty()
    return when (state.selectedTab) {
        SportsLiveTab.LIVE_NOW -> {
            val moreLive = if (state.moreLiveOpen) {
                val keys = listed.mapTo(HashSet()) { it.streamKey }
                state.visibleItems.filter { it.streamKey !in keys }
            } else {
                emptyList()
            }
            val listedKeys = (listed + moreLive).mapTo(HashSet()) { it.streamKey }
            val streams = state.moreLive.filter { it.key == SportsLiveMoreLive.OTHER_STREAMS }.flatMap { it.items }
                .filter { it.streamKey !in listedKeys }
            listed + moreLive + laterToday + streams
        }
        else -> {
            val core = listed + laterToday
            val shown = if (state.selectedTab == SportsLiveTab.UPCOMING) state.visibleItems else emptyList()
            if (core.isEmpty()) {
                shown
            } else {
                val keys = core.mapTo(HashSet()) { it.streamKey }
                core + shown.filter { it.streamKey !in keys }
            }
        }
    }
}
