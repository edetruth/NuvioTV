package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.HeldFinal
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.SpoilerContext
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerSurface
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamFollows
import com.nuvio.tv.core.sportslive.scores.TeamPageData
import com.nuvio.tv.core.sportslive.scores.TeamPageLoad
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.TeamPageRepository
import com.nuvio.tv.core.sportslive.scores.TeamPageSpoilers
import com.nuvio.tv.core.sportslive.scores.TeamPages
import com.nuvio.tv.core.sportslive.scores.TeamRef
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * What opens a Team page (#62): the team and the game it was opened from. [spoilerSafe]: that Game page was
 * spoiler-safe (Catch up), so the page keeps results and record behind Reveal, whatever the Scores setting.
 */
data class SportsLiveTeamRequest(val team: TeamRef, val spoilerSafe: Boolean = false)

/**
 * Hold OK → Team page on a card of [tab]: spoiler-safe from Replays, as its Game stats is ([sportsLiveReplayGameRequest]):
 * the team's last results and record would tell the replay's result.
 */
internal fun sportsLiveCardTeamRequest(team: TeamRef, tab: SportsLiveTab): SportsLiveTeamRequest =
    SportsLiveTeamRequest(team, spoilerSafe = tab == SportsLiveTab.REPLAYS)

/** Hands the request to the Team page's ViewModel, once (like [SportsLiveGameRequests]). */
internal object SportsLiveTeamRequests {
    @Volatile
    private var request: SportsLiveTeamRequest? = null

    fun open(request: SportsLiveTeamRequest) {
        this.request = request
    }

    fun take(): SportsLiveTeamRequest? = request.also { request = null }
}

data class SportsLiveTeamUiState(
    /** The team as opened (null: nothing to show, the page closes). */
    val team: TeamRef? = null,
    val data: TeamPageData? = null,
    val status: GameLoadStatus = GameLoadStatus.LOADING,
    /** ESPN could not be reached: the finals saved last time, nothing upcoming. */
    val stale: Boolean = false,
    val mode: ScoresMode = ScoresMode.SHOW,
    val revealed: Boolean = false,
    /** Opened from a spoiler-safe Game page: hidden until revealed, even under Show. */
    val spoilerSafe: Boolean = false,
    val followed: Boolean = false,
    /** The strict replay match of each of the last results, by event id (the Replay pill). */
    val replays: Map<String, SportsLiveItem> = emptyMap(),
    /** The card of each upcoming game (strict match), by event id: Watch and Remind me. */
    val cards: Map<String, SportsLiveItem> = emptyMap(),
    /** Spoiler protection (#151): a protected game's result row stays hidden. */
    val protection: SpoilerProtection = SpoilerProtection(),
    /**
     * #361: games the lists still serve as not final (the score delay holds their final back): ESPN's schedule already
     * lists them final, so their result row and the record line wait until the lists serve the final too. With them the
     * finals the score delay holds by its own gate (C3: [ResultsRepository.heldFinals]), tracked by any list or not.
     */
    val inPlay: Set<String> = emptySet(),
    /** Try again was pressed and the load is running (#97). */
    val retrying: Boolean = false
) {
    /** Record, standing, upcoming games and leaders (decision 5: shown under Hide until focused). */
    val showsRecord: Boolean get() = TeamPageSpoilers.showsRecord(mode, revealed, spoilerSafe)

    /** The last results' W/L and scores: Show, or once revealed. */
    val showsResults: Boolean get() = TeamPageSpoilers.showsResults(mode, revealed, spoilerSafe)

    /**
     * Whether one of the last results shows (#538): as [showsResults], and under Hide until I reveal once its row has
     * held focus for the dwell after a key press ([focusRevealed]: [SportsLiveTeamViewModel.recentRevealed]), as on Results.
     */
    fun showsResult(event: ScoreSnapshot, focusRevealed: Set<String>): Boolean =
        TeamPageSpoilers.showsResult(
            mode, revealed, event.eventId in focusRevealed, protection.protects(event) || held(event), spoilerSafe
        )

    /** One of the last results is spoiler-protected (#151): whatever sums it up would give it away. */
    val hasProtectedResult: Boolean get() = data?.recent.orEmpty().any { protection.protects(it) || held(it) }

    /**
     * [event]'s final is still held back ([inPlay]), until the page's Reveal shows it (#646, [HeldFinal]); the Team page
     * opens unrevealed ([SportsLiveTeamRequest] has no inherited Reveal), so [revealed] is the one pressed here.
     */
    private fun held(event: ScoreSnapshot): Boolean = HeldFinal.hides(event.eventId in inPlay, revealedHere = revealed)

    /**
     * The header's record · standing · streak line (G5): as [showsRecord], never while one of the last results is
     * protected ("L1" would tell yesterday's loss), whatever the page's Reveal, as the result row itself.
     */
    val showsRecordLine: Boolean get() = showsRecord && !hasProtectedResult
}

/**
 * The Team page (#62): one team's record, standing, last results, next games and leaders, through
 * [TeamPageRepository] (cached 10 min; the finals also on disk). It loads when the page is on screen and
 * never polls. Scores Off: no request until Reveal. Follow writes the profile's My Teams list, as the
 * Game page does; the replays and the cards of the next games come from the section's latest load.
 */
@HiltViewModel
class SportsLiveTeamViewModel internal constructor(
    private val request: SportsLiveTeamRequest?,
    private val loadTeam: suspend (EspnLeague, String) -> TeamPageLoad,
    settings: Flow<ScoreSettings>,
    private val followedTeams: Flow<List<FollowedTeam>>,
    private val follow: suspend (FollowedTeam) -> Unit,
    private val unfollow: suspend (FollowedTeam) -> Unit,
    /** The section's items (claimed catalogs) from its latest load. */
    items: Flow<List<SportsLiveItem>>,
    private val now: () -> Long,
    /** Where the replay and card matching runs: off the main thread in the app (#107). */
    matchContext: CoroutineContext = EmptyCoroutineContext,
    protection: Flow<SpoilerProtection> = flowOf(SpoilerProtection()),
    /** The ids of the games the lists serve as in play (#361). */
    inPlay: Flow<Set<String>> = flowOf(emptySet()),
    /** #361 C3: the finals the score delay still holds back, by event id with when each is due ([ResultsRepository.heldFinals]). */
    private val heldFinals: suspend (List<ScoreSnapshot>) -> Map<String, Long> = { emptyMap() }
) : ViewModel() {

    @Inject
    constructor(
        repository: TeamPageRepository,
        prefs: SportsLivePreferencesDataStore,
        sportsLive: SportsLiveRepository,
        liveScores: LiveScoresRepository,
        results: ResultsRepository
    ) : this(
        request = SportsLiveTeamRequests.take(),
        // The team and schedule JSON parse off the main thread (#107).
        loadTeam = { league, teamId -> withContext(Dispatchers.Default) { repository.load(league, teamId) } },
        settings = prefs.scoreSettings,
        followedTeams = prefs.followedTeams,
        follow = prefs::follow,
        unfollow = prefs::unfollow,
        items = combine(sportsLive.latest, sportsLive.claimedCatalogs) { load, claimed ->
            val keys = claimed.mapTo(HashSet()) { it.key }
            load?.items.orEmpty().filter { it.catalogKey in keys }
        },
        now = System::currentTimeMillis,
        matchContext = Dispatchers.Default,
        protection = prefs.spoilerProtection,
        inPlay = inPlayIds(liveScores),
        heldFinals = results::heldFinals
    )

    private data class Page(
        val data: TeamPageData? = null,
        val status: GameLoadStatus = GameLoadStatus.LOADING,
        val stale: Boolean = false,
        val mode: ScoresMode = ScoresMode.SHOW,
        val revealed: Boolean = false,
        val retrying: Boolean = false,
        /** #361 C3: the last results the score delay still holds back (set with [data], so none flashes). */
        val held: Set<String> = emptySet()
    )

    private val page = MutableStateFlow(Page())
    private val visible = MutableStateFlow(false)
    private val retryTick = MutableStateFlow(0)
    private val revealRequested = MutableStateFlow(false)

    // #538: the Last 5 rows reveal under Hide until I reveal as Results rows do: after 1 s of focus, and only once a
    // key was pressed in the list (the screen's [ResultsRevealGuard]); a revealed row stays revealed while the page lives.
    private val recentReveal = ResultSpoilerReveal(viewModelScope, settings.map { it.mode })

    /** The last results revealed by focus, by event id. */
    val recentRevealed: StateFlow<Set<String>> = recentReveal.revealed

    val uiState: StateFlow<SportsLiveTeamUiState> = combine(page, followedTeams, items, protection, inPlay) { page, followed, items, protection, inPlayIds ->
        val team = request?.team
        val isFollowed = team != null && TeamFollows.followersOf(followed, team.event, team.team).isNotEmpty()
        val data = page.data
        val nowMs = now()
        SportsLiveTeamUiState(
            team = team,
            data = data,
            status = page.status,
            stale = page.stale,
            mode = page.mode,
            revealed = page.revealed,
            spoilerSafe = request?.spoilerSafe == true,
            followed = isFollowed,
            replays = data?.let { TeamPages.replaysFor(it.recent, SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.REPLAYS, nowMs), nowMs) }.orEmpty(),
            cards = data?.let { teamPageCards(it.upcoming, items, isFollowed, nowMs) }.orEmpty(),
            protection = protection,
            inPlay = inPlayIds + page.held,
            retrying = page.retrying
        )
    }.flowOn(matchContext).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SportsLiveTeamUiState(team = request?.team, spoilerSafe = request?.spoilerSafe == true))

    init {
        val team = request?.team
        if (team != null) {
            viewModelScope.launch {
                revealGatedLoad(
                    settings = settings.map { it.mode },
                    revealed = revealRequested,
                    visible = visible,
                    retry = retryTick,
                    mode = { it },
                    context = SpoilerContext(SpoilerSurface.TEAM, spoilerSafe = request.spoilerSafe),
                    onChange = { mode, revealed, mayLoad ->
                        page.update { it.copy(mode = mode, revealed = revealed) }
                        // #538 round 2 F3: a setting or Reveal change that ends reveal-on-focus stops a pending dwell.
                        if (!TeamPageSpoilers.visibility(mode, revealed, spoilerSafe = request?.spoilerSafe == true).revealsOnFocus) {
                            recentReveal.onFocus(null)
                        }
                        if (!mayLoad) {
                            // A retry cut short by this (Scores Off) is over: no "Trying..." left behind (review R7).
                            page.update { it.copy(status = GameLoadStatus.WAITING_REVEAL, retrying = false) }
                        } else if (page.value.status == GameLoadStatus.WAITING_REVEAL) {
                            page.update { it.copy(status = GameLoadStatus.LOADING) }
                        }
                    }
                ) {
                    // Loaded once per open; the repository serves a return from a Game page.
                    if (page.value.status == GameLoadStatus.READY) return@revealGatedLoad
                    when (val load = loadTeam(team.league, team.teamId)) {
                        is TeamPageLoad.Loaded -> {
                            val held = heldFinalsOrNone(heldFinals, load.data.recent)
                            page.update { it.copy(data = load.data, stale = load.stale, status = GameLoadStatus.READY, retrying = false, held = held.keys) }
                            viewModelScope.launch {
                                releaseHeldFinals(held, load.data.recent, heldFinals, now) { ids -> page.update { it.copy(held = ids) } }
                            }
                        }
                        TeamPageLoad.Failed -> page.update { it.copy(status = GameLoadStatus.FAILED, retrying = false) }
                    }
                }
            }
        }
    }

    /** Try again on the failure card (#97): the load runs afresh; the button reads "Trying..." until it ends. */
    fun retry() {
        if (page.value.retrying || page.value.status != GameLoadStatus.FAILED) return
        page.update { it.copy(retrying = true) }
        retryTick.update { it + 1 }
    }

    /** The page is on screen (started): only then does it load. */
    fun setVisible(isVisible: Boolean) {
        visible.value = isVisible
        // Off screen (a Game page opened, Home pressed): a pending reveal never lands on a row no one is looking at.
        if (!isVisible) recentReveal.onFocus(null)
    }

    /**
     * A Last 5 row took focus and may start its reveal ([ResultsRevealGuard.focusTarget]); null: none may (and a pending
     * one stops). Only while the row reveals on focus (Hide until I reveal, not spoiler-safe, no Reveal yet, #538 F4,
     * and not a protected game, round 2 F1): a dwell under Show, Off, spoiler-safe or protection would leave the row
     * revealed for a later switch to Hide, an unfollow or the protection ending.
     */
    fun onRecentFocus(eventId: String?) {
        val now = page.value
        val event = eventId?.let { id -> now.data?.recent?.firstOrNull { it.eventId == id } }
        val reveals = event != null && TeamPageSpoilers.visibility(
            now.mode, now.revealed, spoilerProtected = uiState.value.protection.protects(event) || event.eventId in uiState.value.inPlay, spoilerSafe = request?.spoilerSafe == true
        ).revealsOnFocus
        recentReveal.onFocus(event?.eventId?.takeIf { reveals })
    }

    /** Reveal: Off → the page loads and shows; Hide until focused → the last results show. */
    fun reveal() {
        revealRequested.value = true
    }

    /** Follow the team, or unfollow every followed team that is it. */
    fun toggleFollow() {
        val team = request?.team ?: return
        viewModelScope.launch {
            val matching = TeamFollows.followersOf(followedTeams.first(), team.event, team.team)
            if (matching.isEmpty()) {
                TeamFollows.teamToFollow(team.event, team.team)?.let { follow(it) }
            } else {
                matching.forEach { unfollow(it) }
            }
        }
    }
}

/** #361: the ids of the games the lists serve as not final (the score delay holds their final back). */
internal fun inPlayIds(liveScores: LiveScoresRepository): Flow<Set<String>> =
    liveScores.scores.map { served -> served.values.filter { !it.isFinal }.mapTo(HashSet()) { it.eventId } }.distinctUntilChanged()

/**
 * #361 C3 / #632: [publish]es [events]' held finals again as each comes due ([heldFinals]: the score delay's gate, as on
 * Results), until none is held. [first]: the held finals published with the load.
 */
internal suspend fun releaseHeldFinals(
    first: Map<String, Long>,
    events: List<ScoreSnapshot>,
    heldFinals: suspend (List<ScoreSnapshot>) -> Map<String, Long>,
    now: () -> Long,
    publish: (Set<String>) -> Unit
) {
    var held = first
    while (true) {
        val next = held.values.minOrNull() ?: return
        delay((next - now()).coerceAtLeast(1L))
        // #649 L2/B2: a failed read (F6 class) releases only the finals due by now; later ones stay held to their own
        // time (the cutoff is at least [next], so the loop always moves on). A cancel stays a cancel.
        held = try {
            heldFinals(events)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val cutoff = maxOf(now(), next)
            held.filterValues { it > cutoff }
        }
        publish(held.keys)
    }
}

/** #649 B3: the first held-final read on a page; a failed read holds none instead of crashing the page (#654: the gate's own settings read already fails closed). */
internal suspend fun heldFinalsOrNone(
    heldFinals: suspend (List<ScoreSnapshot>) -> Map<String, Long>,
    events: List<ScoreSnapshot>
): Map<String, Long> = try {
    heldFinals(events)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyMap()
}

/**
 * The card each of [upcoming] plays and reminds from: a live or upcoming card of the section whose
 * BOTH teams match strongly ([ScoreMatcher.BOTH_STRONG]), in its time window, with its sides on the game
 * one way round. A wrong game is worse than none, so a tie gives none. [followed]: the page's team is
 * followed, so its games get the automatic reminder (#44), as on the section's cards.
 */
internal fun teamPageCards(
    upcoming: List<ScoreSnapshot>,
    items: List<SportsLiveItem>,
    followed: Boolean,
    nowMs: Long
): Map<String, SportsLiveItem> {
    if (upcoming.isEmpty() || items.isEmpty()) return emptyMap()
    val matcher = ScoreMatcher(minScore = ScoreMatcher.BOTH_STRONG)
    val cards = SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, nowMs) +
        SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, nowMs)
    val found = LinkedHashMap<String, SportsLiveItem>()
    for (card in cards) {
        if (card.isChannel) continue
        val scoreCard = ScoreCard.from(card) ?: continue
        val event = matcher.match(scoreCard, upcoming, nowMs) ?: continue
        if (ScoreChips.matchedEvent(card, event) == null) continue
        found.putIfAbsent(event.eventId, if (followed) card.copy(followed = true) else card)
    }
    return found
}
