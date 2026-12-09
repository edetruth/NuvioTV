package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.scores.CollegeRankingsRepository
import com.nuvio.tv.core.sportslive.scores.DelayedValues
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.core.sportslive.scores.GameSummary
import com.nuvio.tv.core.sportslive.scores.GameSummaryLoad
import com.nuvio.tv.core.sportslive.scores.GameSummaryRepository
import com.nuvio.tv.core.sportslive.scores.HeldFinal
import com.nuvio.tv.core.sportslive.scores.RankDisplay
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerContext
import com.nuvio.tv.core.sportslive.scores.SpoilerPolicy
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.core.sportslive.scores.SpoilerSurface
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveReplayStarts
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * What opens a Game page: the ESPN [event] (from a Results row or a strictly matched card), the
 * strictly matched [replay] when there is one, whether the score was already revealed where the
 * page was opened (Hide until focused), and [homeFirst]: the card it was opened from names the home
 * team first, so the page does too (N10). Results rows are away first, as ESPN lists them.
 * [spoilerSafe] (from the Catch up row, #58): the score stays behind Reveal whatever the Scores setting.
 */
data class SportsLiveGameRequest(
    val event: ScoreSnapshot,
    val replay: SportsLiveItem? = null,
    val revealed: Boolean = false,
    val homeFirst: Boolean = false,
    /** The card the page was opened from (Game stats); an upcoming one offers Remind me (#44). */
    val card: SportsLiveItem? = null,
    val spoilerSafe: Boolean = false,
    /** Opened on a live Live now game: "Watch with another game" pairs it when pressed (#57); null: not offered. */
    val watchWith: (() -> SportsLiveDualSession?)? = null,
    /** The section the page opens on when it has one (a Just ended panel row's "Box score ›", #145); null: the first. */
    val section: GameSection? = null,
    /** Told when the page comes on screen and leaves it (opened from Results: its time is not time away, live.20). */
    val onShown: ((Boolean) -> Unit)? = null
)

/**
 * The Game page of a replay's game (#151: Replays' Game stats, a replay in the player): spoiler-free, its
 * result behind Reveal result whatever the Scores setting.
 */
internal fun sportsLiveReplayGameRequest(event: ScoreSnapshot, replay: SportsLiveItem?): SportsLiveGameRequest =
    SportsLiveGameRequest(event = event, replay = replay, revealed = false, spoilerSafe = true)

/** Whether [item]'s card names [event]'s home team first (N10); away first when that is not known. */
internal fun sportsLiveGameHomeFirst(item: SportsLiveItem, event: ScoreSnapshot): Boolean =
    ScoreChips.firstIsHome(item, event) == true

/**
 * Opens the Game page on the request just put in [SportsLiveGameRequests], from the player (its live games
 * panel's Game stats, #140); provided around the player by the nav host, null elsewhere (not offered).
 */
val LocalOpenSportsLiveGame = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** Hands the request to the Game page's ViewModel, once (like dual screen's session). */
internal object SportsLiveGameRequests {
    @Volatile
    private var request: SportsLiveGameRequest? = null

    @Volatile
    private var pending: SportsLivePendingPreview? = null

    fun open(request: SportsLiveGameRequest) {
        this.request = request
        pending = null
    }

    fun take(): SportsLiveGameRequest? = request.also { request = null }

    /** #846: a Game page for a card with no ESPN game yet. */
    fun openPending(pending: SportsLivePendingPreview) {
        this.pending = pending
        request = null
    }

    fun takePending(): SportsLivePendingPreview? = pending.also { pending = null }
}

enum class GameLoadStatus {
    /** Scores are Off and Reveal has not been pressed: nothing was requested. */
    WAITING_REVEAL,
    LOADING,
    READY,
    FAILED
}

data class SportsLiveGameUiState(
    /** The game as opened (null: nothing to show, the page closes). */
    val event: ScoreSnapshot? = null,
    /** The summary shown: one not final is at least the score delay old. */
    val summary: GameSummary? = null,
    val status: GameLoadStatus = GameLoadStatus.LOADING,
    val mode: ScoresMode = ScoresMode.SHOW,
    val revealed: Boolean = false,
    val selected: GameSection? = null,
    val replay: SportsLiveItem? = null,
    val awayFollowed: Boolean = false,
    val homeFollowed: Boolean = false,
    /** The header and team stats name the home team first, as the card the page was opened from (N10). */
    val homeFirst: Boolean = false,
    /** The card the page was opened from, when any. */
    val card: SportsLiveItem? = null,
    /** Opened from the Catch up row (#58): the score shows only once revealed, even under Show. */
    val spoilerSafe: Boolean = false,
    /** "Watch with another game" shows (#57): opened on a live Live now game, while it is live. */
    val offersWatchWith: Boolean = false,
    /** Opened on a chosen section (a panel row's "Box score ›", #145): its tab takes the first focus. */
    val openedOnSection: Boolean = false,
    /** Spoiler-protected (#151): nothing shows until Reveal result, which ends the protection. */
    val spoilerProtected: Boolean = false,
    /**
     * The Scores setting and the spoiler protection have been read. Before that nothing is known to be safe to
     * show, so the score stays hidden and the page has no actions yet (live.19 F18: a protected game opened from
     * Results first drew as a plain final, with its score and only More…).
     */
    val settled: Boolean = true,
    /** Try again was pressed and the load is running (#97): the failure card's button reads "Trying...". */
    val retrying: Boolean = false,
    /** A replay team folder opened from here is masked ([sportsLiveReplayFolderHides], F5); true until protection is read. */
    val replayFoldersHidden: Boolean = true,
    /**
     * live.29 step 7c (#524): the card's status from the truth pass under the ESPN-first list, when the pass judges that
     * card on this very game ([gamePageTruthStatus]); null under the classic list or for a game it does not judge (opened
     * from Results, the Agenda, a replay): the page's own summary decides, as before.
     */
    val truthStatus: GameStatus? = null,
    /**
     * #632 B1: the game's final is one the score delay still holds back ([ResultsRepository.heldFinals], the gate of
     * Results, the Team page and the Player card): nothing of the result shows until it is due or Reveal is pressed (#646).
     */
    val heldBack: Boolean = false,
    /**
     * #651: Reveal was pressed on this page. A held final waits for it, never for the Reveal or Scores Show state the page
     * was opened with ([revealed] starts from the opener's, [SportsLiveGameRequest.revealed]).
     */
    val revealedHere: Boolean = false,
    /** #1049: the game is being watched and the viewer is behind live: nothing of the result shows (as in the player). */
    val behindLive: Boolean = false,
    /** #1049: Reveal was pressed while behind ("You're behind live: reveal anyway"): shows until back at live. */
    val revealedBehind: Boolean = false
) {
    /**
     * #1049 B3: Reveal reads "You're behind live: reveal anyway" (shown until back at live). Never on a spoiler-protected or
     * spoiler-safe page: its Reveal ends the protection for good, so it keeps saying "Reveal result".
     */
    val revealsBehindLive: Boolean
        get() = behindLive && !spoilerProtected && !spoilerSafe

    /**
     * The header's red dot and clock (#524, plan §1.6: the Game page's label is the list's label for a game the truth pass
     * judges): red only while the summary has the game in play and, under the ESPN-first list, the pass serves it in play
     * too. A game the list reads Probably live or Checking shows its clock in grey, never a red dot the list does not show.
     */
    val showsLive: Boolean
        get() = GameStatus.redWithTruth(summary?.state ?: event?.state, truthStatus)

    /**
     * Whether [item]'s Detail page (Watch replay on a team folder, More… > Details) opens masked (#240, #243): a replay
     * while this page hides the result, and a team folder also while any other game in it could be hidden (F5); a
     * game's card as the addon gives it.
     */
    fun hidesDetailOf(item: SportsLiveItem): Boolean = when {
        item != replay && item.kind != SportsLiveKind.REPLAY -> false
        item.apiType == "series" -> !showsScore || replayFoldersHidden
        else -> !showsScore
    }

    /** Score, records and stats show: Scores Show (unless [spoilerSafe]), or revealed; never while [spoilerProtected]. */
    val showsScore: Boolean
        get() = SpoilerPolicy.visibility(
            mode.takeIf { settled }, revealed,
            SpoilerContext(
                SpoilerSurface.GAME, spoilerSafe = spoilerSafe,
                spoilerProtected = spoilerProtected || HeldFinal.hides(heldBack, revealedHere = revealedHere)
            )
        ).showsScore && (!behindLive || revealedBehind)

    /** The summary as the page may show it: while the score is hidden the Preview has no form or head-to-head results (H5). */
    val shownSummary: GameSummary?
        get() = if (showsScore) summary else summary?.withPreviewResultsHidden(keepRecords = showsUpcomingRecords)

    /**
     * #888 B4: an upcoming game's records and places show with the score hidden (they tell nothing of this game), except on
     * a spoiler-safe or protected page, where they could tell how the game being saved ended (as the Team page hides them).
     */
    val showsUpcomingRecords: Boolean get() = !spoilerSafe && !spoilerProtected

    /**
     * The sections with something to show. While the score is hidden only an upcoming game's Preview (#171), without
     * form and head-to-head results; the rest wait for Reveal.
     */
    val sections: List<GameSection>
        get() = if (showsScore) summary?.sections.orEmpty() else shownSummary?.sections.orEmpty().filter { it == GameSection.PREVIEW }

    val section: GameSection? get() = selected?.takeIf { it in sections } ?: sections.firstOrNull()

    /**
     * The body is the failure card (#97): the load failed with nothing to show, and neither the unsettled page nor the
     * hidden-score card wins over it. Its Try again then takes the header's Down and the first focus (review R2).
     */
    val showsFailure: Boolean
        get() = settled && (showsScore || section == GameSection.PREVIEW || showsPreview) && status == GameLoadStatus.FAILED && shownSummary == null

    /**
     * #474: an upcoming game whose summary was asked for (not Scores Off waiting for Reveal): its spoiler-neutral Preview is
     * what the page shows under a hidden score, so while it loads or after it failed the page shows the skeleton or the
     * failure card (Try again), never the "Score hidden" card. Before the summary lands its sections are empty, so
     * [section] alone could never say so.
     */
    val showsPreview: Boolean
        get() = event?.state == ScoreState.PRE && status != GameLoadStatus.WAITING_REVEAL
}

/**
 * The Game page (#18): one ESPN summary, loaded through [GameSummaryRepository] (finals cached for good,
 * a live game at most 30 s old) and refreshed every [REFRESH_MS] only while the page is visible and the
 * game is live. Scores Off: no request until Reveal. Every summary not final (and a final that follows
 * one) shows only once the score delay has passed. Follow ‹team› writes the profile's My Teams list (#54).
 */
@HiltViewModel
class SportsLiveGameViewModel internal constructor(
    private val request: SportsLiveGameRequest?,
    private val loadSummary: suspend (EspnLeague, String) -> GameSummaryLoad,
    settings: Flow<ScoreSettings>,
    private val followedTeams: Flow<List<FollowedTeam>>,
    private val follow: suspend (FollowedTeam) -> Unit,
    private val unfollow: suspend (FollowedTeam) -> Unit,
    private val now: () -> Long,
    /** Highlight clips that failed to play this session (#61): hidden. */
    failedHighlights: Flow<Set<String>> = SportsLiveHighlights.failedClipIds,
    /** Spoiler protection (#151) of the active profile. */
    protection: Flow<SpoilerProtection> = flowOf(SpoilerProtection()),
    /** Reveal result on a protected game: its protection ends. */
    private val endProtection: suspend (ScoreSnapshot) -> Unit = {},
    /** Watch later (no spoilers) from the page's More… (F22): the game is protected from now on. */
    private val saveForLater: suspend (ScoreSnapshot) -> Unit = {},
    /** Watch replay pressed: played to its end, it ends the game's protection. */
    private val replayStarted: suspend (SportsLiveItem, ScoreSnapshot) -> Unit = { _, _ -> },
    /** A college league's AP ranks by team id (BUG18), for every standings row. */
    private val loadRanks: suspend (EspnLeague) -> Map<String, Int> = { emptyMap() },
    /** The summary read under Scores Off after Reveal (live.20): no feed-health entry, no disk copy. */
    private val loadSummaryScoresOff: suspend (EspnLeague, String) -> GameSummaryLoad = loadSummary,
    /** Saves a report (#172) asked for by its trigger: [SportsLiveReporter.report]. */
    private val report: (String) -> Unit = {},
    /** live.29 step 7c (#524): the ESPN-first truth snapshot (null: the classic list). */
    truth: Flow<TruthSnapshot?> = flowOf(null),
    /** Reads a truth snapshot at a clock, with the hub's config ([TruthSnapshot.at]). */
    private val truthAt: (TruthSnapshot, Long) -> TruthSnapshot = { snapshot, nowMs -> snapshot.at(nowMs) },
    /** #632 B1: the finals the score delay still holds back, by event id with when each is due ([ResultsRepository.heldFinals]). */
    private val heldFinals: suspend (List<ScoreSnapshot>) -> Map<String, Long> = { emptyMap() },
    /** #643: the score delay now, as the live scores apply it ([LiveScoresRepository.currentDelayMs]: longer while video plays). */
    private val delayOf: suspend (ScoreSettings) -> Long = { it.effectiveDelayMs },
    /** #646: when the opened game's final is due by the held-final gate ([ResultsRepository.heldFinalDue]); null: not held. */
    private val heldFinalDue: suspend (ScoreSnapshot) -> Long? = { null },
    /** #846: opened before the card has an ESPN game: [request] is null and the page shows [pending]. */
    internal val pending: SportsLivePendingPreview? = null,
    /** #1049: this game is being watched while the viewer is behind live (paused or more than 10 s): its score is held. */
    behindWatched: (String) -> Flow<Boolean> = { flowOf(false) }
) : ViewModel() {

    @Inject
    constructor(
        summaries: GameSummaryRepository,
        prefs: SportsLivePreferencesDataStore,
        protection: SpoilerProtectionStore,
        rankings: CollegeRankingsRepository,
        reporter: SportsLiveReporter,
        truthHub: SportsLiveTruthHub,
        results: ResultsRepository,
        liveScores: LiveScoresRepository,
        replayStarts: SportsLiveReplayStarts
    ) : this(
        request = SportsLiveGameRequests.take(),
        // Parsing a summary (hundreds of KB of JSON) stays off the main thread (#107).
        loadSummary = { league, eventId -> withContext(Dispatchers.Default) { summaries.load(league, eventId) } },
        settings = prefs.scoreSettings,
        followedTeams = prefs.followedTeams,
        follow = prefs::follow,
        unfollow = prefs::unfollow,
        now = System::currentTimeMillis,
        protection = protection.protection,
        endProtection = protection::reveal,
        saveForLater = protection::saveForLater,
        // #686: through the one replay entry point (resume under the game's id, as Catch up; watched record).
        replayStarted = { replay, event -> replayStarts.startResuming(listOf(replay) + replay.alternates, event) },
        loadRanks = rankings::ranks,
        loadSummaryScoresOff = { league, eventId ->
            withContext(Dispatchers.Default) { summaries.load(league, eventId, scoresOff = true) }
        },
        report = reporter::report,
        truth = truthHub.liveNowTruth,
        truthAt = truthHub::at,
        heldFinals = results::heldFinals,
        delayOf = liveScores::currentDelayMs,
        heldFinalDue = results::heldFinalDue,
        pending = SportsLiveGameRequests.takePending(),
        behindWatched = liveScores::behindWatched
    )

    private val ranks = MutableStateFlow<Map<String, Int>>(emptyMap())
    private var ranksAsked = false

    /** Every ranked college team's AP rank by ESPN team id (BUG18): asked for once the Standings tab shows. */
    val standingRanks: StateFlow<Map<String, Int>> = ranks.asStateFlow()

    /** The Standings tab is showing: a college league's poll is asked for once (one cached request a day). */
    fun onStandingsShown() {
        val league = page.value.summary?.league ?: return
        if (ranksAsked || !RankDisplay.isCollege(league)) return
        ranksAsked = true
        viewModelScope.launch { ranks.value = loadRanks(league) }
    }

    private data class Page(
        val summary: GameSummary? = null,
        val status: GameLoadStatus = GameLoadStatus.LOADING,
        /** Null until the Scores setting has been read. */
        val mode: ScoresMode? = null,
        val revealed: Boolean = false,
        val selected: GameSection? = null,
        val retrying: Boolean = false,
        /** #632 B1: the opened final is held back by the score delay; [heldChecked] once the gate has answered. */
        val heldBack: Boolean = false,
        val heldChecked: Boolean = false,
        /** #651: Reveal pressed on this page ([SportsLiveGameUiState.revealedHere]). */
        val revealedHere: Boolean = false,
        /** #764: the held-final gate said the final shown on a page opened not final is not held ([finalHeldOnPage]). */
        val finalCleared: Boolean = false,
        /** #1049: behind live on this game now, and a Reveal pressed while so (it ends with the lag, never outlasts it). */
        val behind: Boolean = false,
        val revealedBehind: Boolean = false,
        /** #1049 B2: [behind] has been read once; the page is not settled before, so it never flashes a score on open. */
        val behindChecked: Boolean = false
    )

    /**
     * #764: a final summary shown on a page opened on a game not final is held until the gate clears it ([Page.finalCleared]).
     * Derived from the shown summary, never from which fetch brought it, so no reload or restart can show it early.
     */
    private fun finalHeldOnPage(page: Page): Boolean =
        request?.event?.isFinal == false && page.summary?.isFinal == true && !page.finalCleared

    /**
     * #888: the opener's reveal (Scores Show, or a card rested on under Hide until I reveal) carries over only to a game
     * under way or over (B3: not a delayed or unknown one either). An upcoming game has no score to reveal yet, so its page opens hidden: the Preview without form or
     * head-to-head, and a kick-off while the page is open asks for Reveal. Scores Show still shows all (its own setting).
     */
    private val openedRevealed = request?.revealed == true && request.event.hasScoreToReveal

    private val page = MutableStateFlow(Page(revealed = openedRevealed, selected = request?.section))
    private val visible = MutableStateFlow(false)
    private val retryTick = MutableStateFlow(0)
    private val revealRequested = MutableStateFlow(openedRevealed)

    val uiState: StateFlow<SportsLiveGameUiState> = combine(page, followedTeams, failedHighlights, protection, truth) { page, followed, failed, protection, snapshot ->
        val event = request?.event
        SportsLiveGameUiState(
            event = event,
            // A clip that failed is gone; with none left the Highlights tab hides.
            summary = page.summary?.let { summary ->
                val kept = summary.highlights.filterNot { it.id in failed }
                if (kept.size == summary.highlights.size) summary else summary.copy(highlights = kept)
            },
            status = page.status,
            mode = page.mode ?: ScoresMode.SHOW,
            revealed = page.revealed,
            selected = page.selected,
            replay = request?.replay,
            awayFollowed = event != null && TeamFollows.followersOf(followed, event, event.away).isNotEmpty(),
            homeFollowed = event != null && TeamFollows.followersOf(followed, event, event.home).isNotEmpty(),
            homeFirst = request?.homeFirst == true,
            card = request?.card,
            spoilerSafe = request?.spoilerSafe == true,
            // Live games only: gone once the page's summary says the game is over.
            offersWatchWith = request?.watchWith != null && (page.summary?.state ?: event?.state) == ScoreState.IN,
            openedOnSection = request?.section != null,
            spoilerProtected = event != null && protection.protects(event),
            // Not before the held-final gate has answered: a held final never flashes (#632 B1).
            settled = page.mode != null && page.heldChecked && page.behindChecked,
            heldBack = page.heldBack || finalHeldOnPage(page),
            revealedHere = page.revealedHere,
            behindLive = page.behind,
            revealedBehind = page.revealedBehind,
            retrying = page.retrying,
            replayFoldersHidden = sportsLiveReplayFolderHides(page.mode, protection),
            truthStatus = snapshot?.let { built ->
                val nowMs = now()
                gamePageTruthStatus(request?.card, event, truthAt(built, nowMs), nowMs)
            }
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SportsLiveGameUiState(
            event = request?.event,
            replay = request?.replay,
            revealed = openedRevealed,
            homeFirst = request?.homeFirst == true,
            card = request?.card,
            spoilerSafe = request?.spoilerSafe == true,
            offersWatchWith = request?.watchWith != null && request.event.state == ScoreState.IN,
            selected = request?.section,
            openedOnSection = request?.section != null,
            // As stamped where the page was opened, until the protection is read.
            spoilerProtected = request?.event?.spoilerProtected == true,
            settled = false
        )
    )

    /** "Watch with another game" pressed (#57): the pair is picked now, from the section's games; null: none. */
    fun watchWithSession(): SportsLiveDualSession? = request?.watchWith?.invoke()

    // Summaries waiting out the score delay; kept across visibility changes.
    private val buffer = DelayedValues<GameSummary>()

    // A summary not yet final was fetched: the game may have ended while the page was open, so its
    // final is held for the delay too (a final that was already final when opened shows at once, unless the held-final
    // gate holds it: [Page.heldBack]).
    private var sawUnfinished = false

    // Opened on a game not final (a Live now card the delay still shows in play): a final summary that arrives first
    // waits until the held-final gate releases it, the same moment as on the cards (#632 B1, #646).
    private val openedUnfinished = request?.event?.isFinal == false

    init {
        val event = request?.event
        if (event != null) {
            // #1049: derived from the players now; a Reveal pressed while behind ends with the lag.
            viewModelScope.launch {
                behindWatched(event.eventId).collect { behind -> page.update { it.copy(behind = behind, revealedBehind = it.revealedBehind && behind, behindChecked = true) } }
            }
            // #632 B1: a just-ended final (opened from a Team page's held row, Results, a card) waits out the score delay
            // as on every other surface, then shows.
            viewModelScope.launch {
                // F6 (#646): a failed read never leaves the page on its skeleton; #654: a cancel stays a cancel.
                val held = heldFinalsOrNone(heldFinals, listOf(event))
                page.update { it.copy(heldBack = event.eventId in held, heldChecked = true) }
                releaseHeldFinals(held, listOf(event), heldFinals, now) { ids -> page.update { it.copy(heldBack = event.eventId in ids) } }
            }
            // #764: a page opened not final asks the gate again for its final at each answer's due time (15 s while the game
            // is watched) until the gate releases it, as Live now; Reveal on the page shows it meanwhile ([HeldFinal]).
            if (openedUnfinished) viewModelScope.launch {
                page.first { it.summary?.isFinal == true }
                while (!page.value.finalCleared) {
                    // Asked only while the page is on screen: a hidden page never spins on a gate that keeps failing.
                    visible.first { it }
                    val until = finalHeldUntil(event) ?: break
                    delay(until - now())
                }
                page.update { it.copy(finalCleared = true) }
            }
            viewModelScope.launch {
                revealGatedLoad(
                    settings = settings,
                    revealed = revealRequested,
                    visible = visible,
                    retry = retryTick,
                    mode = { it.mode },
                    context = SpoilerContext(SpoilerSurface.GAME, spoilerSafe = request?.spoilerSafe == true),
                    onChange = { current, revealed, mayLoad ->
                        page.update { it.copy(mode = current.mode, revealed = revealed) }
                        if (!mayLoad) {
                            // A retry cut short by this (Scores Off) is over: no "Trying..." left behind (review R7).
                            page.update { it.copy(status = GameLoadStatus.WAITING_REVEAL, retrying = false) }
                        } else if (page.value.status == GameLoadStatus.WAITING_REVEAL) {
                            page.update { it.copy(status = GameLoadStatus.LOADING) }
                        }
                    }
                ) { current -> refreshWhileVisible(event, { delayOf(current) }, scoresOff = current.mode == ScoresMode.OFF) }
            }
        }
    }

    /**
     * Loads, then (while the game is live) reloads every [REFRESH_MS]; shows each summary once it is due.
     * The delay is decided per summary from its own state: every summary not final is held [delayMs]
     * (a card opened right after kick-off may still say "scheduled" while ESPN says "in play"), read at each fetch as
     * the live scores apply it (#643: longer while video plays, so the page never runs ahead of the picture).
     */
    private suspend fun refreshWhileVisible(event: ScoreSnapshot, delayMs: suspend () -> Long, scoresOff: Boolean) {
        val fetch: suspend (EspnLeague, String) -> GameSummaryLoad = if (scoresOff) loadSummaryScoresOff else loadSummary
        val values = buffer
        var nextFetchAt = now()
        var kickoffAt: Long? = null
        while (true) {
            if (now() >= nextFetchAt) {
                val live = when (val load = fetch(event.league, event.eventId)) {
                    is GameSummaryLoad.Loaded -> {
                        val wait = when {
                            // #811: a game not started yet has no result to protect: its Preview shows at once.
                            notStarted(load.summary) -> 0L
                            !load.final || sawUnfinished -> delayMs()
                            // #649 B1: a failed read holds the full delay (never 0, the safe side); a cancel stays a cancel.
                            openedUnfinished -> try {
                                heldFinalDue(event)?.let { (it - now()).coerceAtLeast(0L) } ?: 0L
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                delayMs()
                            }
                            else -> 0L
                        }
                        if (!load.final) sawUnfinished = true
                        values.push(load.summary, now(), wait)
                        // A retry that worked waits out the score delay on the skeleton, not on "Trying..." (review R5).
                        if (page.value.status == GameLoadStatus.FAILED) page.update { it.copy(status = GameLoadStatus.LOADING, retrying = false) }
                        kickoffAt = load.summary.startMs.takeIf { GameStatus.isPreGame(load.summary) }
                        !load.final && (load.summary.isLive || preStartWatch(load.summary))
                    }
                    GameSummaryLoad.Failed -> {
                        if (page.value.summary == null && values.nextDueAt(now()) == null) {
                            page.update { it.copy(status = GameLoadStatus.FAILED, retrying = false) }
                        }
                        // #890: one failed fetch never freezes the page (a stuck screen): it asks again at the next refresh
                        // unless the page already shows a final (nothing left to change).
                        page.value.summary?.isFinal != true
                    }
                }
                nextFetchAt = if (live) kickoffAt?.takeIf { it > now() } ?: (now() + REFRESH_MS) else Long.MAX_VALUE
            }
            values.current(now())?.let { shown ->
                // #764: the gate is asked as a final shows, so one it does not hold shows at once (no "Score hidden" frame).
                val cleared = page.value.finalCleared || (openedUnfinished && shown.isFinal && finalHeldUntil(event) == null)
                page.update { it.copy(summary = shown, status = GameLoadStatus.READY, retrying = false, finalCleared = cleared) }
            }
            val wake = minOf(nextFetchAt, values.nextDueAt(now()) ?: Long.MAX_VALUE)
            if (wake == Long.MAX_VALUE) return
            delay((wake - now()).coerceAtLeast(0))
        }
    }

    /**
     * #764: until when the held-final gate holds [event]'s final ([heldFinalDue]: Live now's hold, the game read as final);
     * null when not held. A failed read holds until the next ask ([LiveScoresRepository.WATCHED_RECHECK_MS]); a cancel stays a cancel.
     */
    private suspend fun finalHeldUntil(event: ScoreSnapshot): Long? = try {
        heldFinalDue(event)?.takeIf { it > now() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        now() + LiveScoresRepository.WATCHED_RECHECK_MS
    }

    /** #811: ESPN says not started and the scheduled start is not past by [LATE_START_MS] (a late flip counts as started, #826). */
    private fun notStarted(summary: GameSummary): Boolean =
        GameStatus.isPreGame(summary) && (summary.startMs?.let { now() < it + LATE_START_MS } ?: true)

    /**
     * #826: an upcoming page asks again at kick-off, then every [REFRESH_MS] for [PRE_WATCH_MS], so a game that starts
     * while the page is open is seen and its new summaries wait the usual hold.
     */
    private fun preStartWatch(summary: GameSummary): Boolean =
        GameStatus.isPreGame(summary) && summary.startMs?.let { now() < it + PRE_WATCH_MS } == true

    /** Try again on the failure card (#97): the load runs afresh; the button reads "Trying..." until it ends. */
    fun retry() {
        if (page.value.retrying || page.value.status != GameLoadStatus.FAILED) return
        page.update { it.copy(retrying = true) }
        retryTick.update { it + 1 }
    }

    /** The page is on screen (started): only then does it load and refresh. */
    fun setVisible(isVisible: Boolean) {
        visible.value = isVisible
        request?.onShown?.invoke(isVisible)
    }

    /** Reveal: score and stats show; under Scores Off this is when the first request is made. */
    fun reveal() {
        page.update { it.copy(revealedHere = true, revealedBehind = it.behind) }
        revealRequested.value = true
        val event = request?.event ?: return
        if (uiState.value.spoilerProtected) viewModelScope.launch { endProtection(event) }
    }

    /** Watch later (no spoilers) from More… (F22): score, records and stats hide until Reveal result. */
    fun watchLater() {
        val event = request?.event ?: return
        viewModelScope.launch { saveForLater(event) }
    }

    /** Watch replay pressed on this page (#151). */
    fun onReplayStarted(replay: SportsLiveItem) {
        val event = request?.event ?: return
        viewModelScope.launch { replayStarted(replay, event) }
    }

    fun selectSection(section: GameSection) {
        page.update { it.copy(selected = section) }
    }

    /** More… → Report a problem on the Game page (TV QA: remotes with no Play/Pause or Info to hold). */
    fun reportProblem() {
        report("Hold OK › More… › Report a problem (game page)")
    }

    /** Follow [side]'s team, or unfollow every followed team that is that side. */
    fun toggleFollow(side: ScoreSide) {
        val event = request?.event ?: return
        val team = if (side == ScoreSide.HOME) event.home else event.away
        viewModelScope.launch {
            val matching = TeamFollows.followersOf(followedTeams.first(), event, team)
            if (matching.isEmpty()) {
                TeamFollows.teamToFollow(event, team)?.let { follow(it) }
            } else {
                matching.forEach { unfollow(it) }
            }
        }
    }

    companion object {
        /** A live game's summary is fetched again this often while the page is visible. */
        const val REFRESH_MS = 30_000L

        /** A game ESPN still calls upcoming this long after its scheduled start counts as started (#826). */
        const val LATE_START_MS = 5 * 60_000L

        /** How long past its scheduled start an upcoming page keeps asking whether the game began (#826). */
        const val PRE_WATCH_MS = 30 * 60_000L
    }
}

/**
 * live.29 step 7c (#524, plan §1.6): the Game page's status from the truth pass for the [card] it was opened from, when
 * the pass judges that card on this very ESPN game ([event]): the list's label. Null (the page's own summary decides,
 * as before) with no card, a card the pass does not judge (opened from Results, the Agenda, Upcoming), or a card it
 * attaches to another game (never lend one game's status to another, review #531 D1).
 */
internal fun gamePageTruthStatus(card: SportsLiveItem?, event: ScoreSnapshot?, snapshot: TruthSnapshot, nowMs: Long): GameStatus? {
    val game = snapshot.games[card?.streamKey ?: return null] ?: return null
    if (event == null || (game.event != null && game.event.eventId != event.eventId)) return null
    return GameStatus.of(game, nowMs)
}
