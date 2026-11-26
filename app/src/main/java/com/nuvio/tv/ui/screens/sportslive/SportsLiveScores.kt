package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.SportsLiveMoreLive
import com.nuvio.tv.core.sportslive.scores.LiveScoreTracking
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreCadence
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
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

    /** The Scores setting; null until read, so nothing is tracked or shown before it is known. */
    val mode: StateFlow<ScoresMode?> = repo.mode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val tracking: LiveScoreTracking get() = repo

    private val reveal = ResultSpoilerReveal(viewModelScope)

    /** Card keys revealed under Hide until focused; they stay revealed while the screen lives. */
    val revealed: StateFlow<Set<String>> = reveal.revealed

    /** The focused card's key, or null when no card is focused. */
    fun onCardFocus(key: String?) = reveal.onFocus(key)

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

    /** [replays] of [event] (when known) start: one played to its end ends a saved game's protection. */
    fun onReplayStarted(replays: List<SportsLiveItem>, event: ScoreSnapshot? = null) {
        viewModelScope.launch { spoilers.onReplayStarted(replays, event) }
    }
}

/**
 * A screen's tracked cards, gated by its lifecycle and the Scores setting: the cards are tracked only
 * while the screen is started and Scores is not Off; stopping, disposing or turning Scores Off
 * untracks the screen, so nothing polls for a screen no one sees.
 */
internal class LiveScoresTracker(
    private val screenId: String,
    private val target: LiveScoreTracking,
    /**
     * #559: how long a card the screen stops listing stays tracked (0: it leaves at once). The section tracks the tab it
     * shows: a quick hop from Live now to Upcoming and back dropped Live now's games for a moment, and the scores published
     * without them reached Live now's list after the return (a final back to LIVE with no score, the LIVE count jumping).
     * Lingering, they keep their scores through the hop. Stopping or Scores Off still untracks at once.
     */
    private val lingerMs: Long = 0L,
    private val now: () -> Long = System::currentTimeMillis
) {
    private var cards: List<SportsLiveItem> = emptyList()
    private var enabled = false
    private var started = false
    private var trackedCards: List<SportsLiveItem>? = null
    // #559: the cards listed at the last sync while tracking, and those since dropped that still linger (until when).
    private var listed: List<SportsLiveItem> = emptyList()
    private val lingering = LinkedHashMap<String, Pair<SportsLiveItem, Long>>()
    private val expiry = MutableStateFlow<Long?>(null)

    /** When the first lingering card is due to leave ([expire] then); null while none lingers. */
    val nextExpiry: StateFlow<Long?> = expiry

    /** Lets the lingering cards whose time is up leave. */
    fun expire() = sync()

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
        val active = started && enabled
        if (!active || lingerMs <= 0L) {
            lingering.clear()
        } else {
            val nowMs = now()
            val keys = cards.mapTo(HashSet()) { it.streamKey }
            for (item in listed) if (item.streamKey !in keys && item.streamKey !in lingering) lingering[item.streamKey] = item to nowMs + lingerMs
            lingering.keys.removeAll(keys)
            lingering.values.removeAll { (_, until) -> until <= nowMs }
        }
        listed = if (active) cards else emptyList()
        expiry.value = lingering.values.minOfOrNull { it.second }
        val shown = if (lingering.isEmpty()) cards else cards + lingering.values.map { it.first }
        val wanted = shown.takeIf { active && it.isNotEmpty() }
        if (wanted == trackedCards) return
        trackedCards = wanted
        if (wanted == null) target.untrack(screenId) else target.track(screenId, wanted)
    }
}

/**
 * Tracks [cards] for [screenId] while this composition's lifecycle is started (ON_START tracks, ON_STOP
 * and disposal untrack) and [enabled] (Scores not Off). [lingerMs]: see [LiveScoresTracker] (#559).
 */
@Composable
internal fun TrackLiveScores(
    screenId: String,
    cards: List<SportsLiveItem>,
    enabled: Boolean,
    tracking: LiveScoreTracking,
    lingerMs: Long = 0L
) {
    val tracker = remember(screenId, tracking) { LiveScoresTracker(screenId, tracking, lingerMs) }
    SideEffect { tracker.update(cards, enabled) }
    // #559: a lingering card leaves once its time is up, whether or not anything recomposes.
    if (lingerMs > 0L) {
        LaunchedEffect(tracker) {
            tracker.nextExpiry.collectLatest { at ->
                if (at == null) return@collectLatest
                delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 1)
                tracker.expire()
            }
        }
    }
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

/** The wall clock, updated every [stepMs] while composed: moves Live now cards whose game ended (#60). */
@Composable
internal fun rememberSportsLiveClockMs(stepMs: Long = 30_000L): State<Long> =
    produceState(System.currentTimeMillis(), stepMs) {
        while (true) {
            delay(stepMs)
            value = System.currentTimeMillis()
        }
    }

/** #559: how long the section keeps tracking the cards a tab switch dropped: one live poll. */
internal const val SECTION_TRACK_LINGER_MS = ScoreCadence.LIVE_MS

/**
 * The section's cards to track for scores: Live now's whole tab (every filter) and the strip's later-today games
 * ([laterToday], J4); while More live's view is open, its games too (live.23 review M2: they are outside Live now's My
 * sports list, so they never got a score, and a final never moved them out of LIVE). They are live games outside My
 * sports, so they take the feed budget after My sports' own. live.27: Other streams too (More live's last group), as when
 * they were Live now's rows: ESPN is asked again for them, so one ESPN gets a game for comes back. Upcoming tracks what
 * it shows; other tabs nothing. Cards a tab switch drops stay tracked [SECTION_TRACK_LINGER_MS] longer (#559).
 */
internal fun sectionTrackedCards(state: SportsLiveUiState, laterToday: List<SportsLiveItem>): List<SportsLiveItem> =
    when (state.selectedTab) {
        SportsLiveTab.LIVE_NOW -> {
            val listed = state.tabs[SportsLiveTab.LIVE_NOW].orEmpty()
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
        SportsLiveTab.UPCOMING -> state.visibleItems
        else -> emptyList()
    }
