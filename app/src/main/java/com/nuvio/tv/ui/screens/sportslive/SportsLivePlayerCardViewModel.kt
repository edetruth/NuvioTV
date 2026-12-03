package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.HeldFinal
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.PlayerCard
import com.nuvio.tv.core.sportslive.scores.PlayerCardRepository
import com.nuvio.tv.core.sportslive.scores.PlayerCardTarget
import com.nuvio.tv.core.sportslive.scores.PlayerCards
import com.nuvio.tv.core.sportslive.scores.PlayerGame
import com.nuvio.tv.core.sportslive.scores.ResultSeen
import com.nuvio.tv.core.sportslive.scores.ResultsRepository
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.core.sportslive.scores.SpoilerContext
import com.nuvio.tv.core.sportslive.scores.SpoilerPolicy
import com.nuvio.tv.core.sportslive.scores.SpoilerSurface
import com.nuvio.tv.core.sportslive.scores.SpoilerVisibility
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * What opens a Player card (#63): the athlete, and [spoilerSafe] when the Game page it came from was
 * (Catch up, #58): the last games then stay behind Reveal even under Scores Show. [revealed] when the page it
 * came from already shows the score (live.20 BUG19, Q11): the card starts revealed, no second Reveal.
 */
data class SportsLivePlayerCardRequest(
    val target: PlayerCardTarget,
    val spoilerSafe: Boolean = false,
    val revealed: Boolean = false
)

/** Hands the request to the Player card's ViewModel, once (like the Game page's). */
internal object SportsLivePlayerCardRequests {
    @Volatile
    private var request: SportsLivePlayerCardRequest? = null

    fun open(request: SportsLivePlayerCardRequest) {
        this.request = request
    }

    fun take(): SportsLivePlayerCardRequest? = request.also { request = null }
}

enum class PlayerCardStatus {
    /** Scores are Off and Reveal has not been pressed: nothing was requested. */
    WAITING_REVEAL,
    LOADING,
    READY,
    FAILED
}

data class SportsLivePlayerCardUiState(
    /** The player as opened (null: nothing to show, the card closes). */
    val target: PlayerCardTarget? = null,
    val card: PlayerCard? = null,
    val status: PlayerCardStatus = PlayerCardStatus.LOADING,
    val mode: ScoresMode = ScoresMode.SHOW,
    val revealed: Boolean = false,
    val spoilerSafe: Boolean = false,
    /**
     * Spoiler protection (#151, tier 1 H6): a protected game's result and line stay hidden, as on the Team page. Null
     * until the profile's is read: no last game shows meanwhile, so a protected one never flashes.
     */
    val protection: SpoilerProtection? = null,
    /** Try again was pressed and the load is running (#97). */
    val retrying: Boolean = false,
    /** Last games whose protection the viewer ended here with Reveal result (#550): they show at once. */
    val revealedGames: Set<String> = emptySet(),
    /**
     * #632: last games whose final the score delay still holds back ([ResultsRepository.heldFinals], as on Results and
     * the Team page): hidden, with no Reveal result, until each is due.
     */
    val held: Set<String> = emptySet(),
    /** #632 B2: games the lists still serve as not final (#361), held as on the Team page. */
    val inPlay: Set<String> = emptySet(),
    /**
     * #651: Reveal was pressed on this card. A held final waits for it, never for the Reveal or Scores Show state the
     * card was opened with ([revealed] starts from the opener's, [SportsLivePlayerCardRequest.revealed]).
     */
    val revealedHere: Boolean = false
) {
    /** [game]'s final is still held back, until the card's own Reveal shows it (#646, #651: [HeldFinal]). */
    private fun heldBack(game: PlayerGame): Boolean =
        HeldFinal.hides(game.eventId in held || game.eventId in inPlay, revealedHere = revealedHere)

    private val spoilers: SpoilerVisibility
        get() = SpoilerPolicy.visibility(mode, revealed, SpoilerContext(SpoilerSurface.PLAYER_CARD, spoilerSafe = spoilerSafe))

    /** The last games' results and stat lines show: Scores Show (unless [spoilerSafe]), or revealed. */
    val showsLastGames: Boolean get() = spoilers.showsScore

    /** Hide until focused (#134): each last game's result and line show while its row has focus; no Reveal needed. */
    val revealsOnFocus: Boolean get() = spoilers.revealsOnFocus

    /** Whether a last game's result and stat line show, its row [focused] or not. */
    fun showsGame(focused: Boolean): Boolean = spoilers.showsRow(focused)

    /** Whether [game]'s result and stat line show: as [showsGame] ([focused]: its row held focus for the dwell, #549), never a spoiler-protected game's, whatever Reveal, until its Reveal result ([revealedGames]). */
    fun showsGame(game: PlayerGame, focused: Boolean): Boolean {
        if (game.eventId in revealedGames) return true
        if (heldBack(game)) return false
        val known = protection ?: return false
        val event = snapshotOf(game) ?: return false
        return !known.protects(event) && showsGame(focused)
    }

    /** [game] as the protection rules read it: the player's team with its ESPN id once the card has loaded (#550 F1). */
    internal fun snapshotOf(game: PlayerGame): ScoreSnapshot? {
        val opened = target ?: return null
        val bio = card?.bio
        return PlayerCards.snapshotOf(opened.league, bio?.team ?: opened.team, game, bio?.teamId, bio?.teamAbbreviation)
    }

    /**
     * [game] is spoiler-protected (Watch later, or a followed team's under "Hide my teams' ..."), so focus and Reveal
     * never show it: OK on its row offers Reveal result, as Results' More… does (#550). False once revealed here.
     */
    fun offersRevealResult(game: PlayerGame): Boolean {
        if (game.eventId in revealedGames || heldBack(game)) return false
        val known = protection ?: return false
        val event = snapshotOf(game) ?: return false
        return known.protects(event)
    }

    /** [game] was saved with Watch later (the row says so); else a protected game is the viewer's team's. */
    fun savedForLater(game: PlayerGame): Boolean = protection?.isSaved(game.eventId) == true

    /** Reveal is offered while something is hidden (Off, or spoiler-safe) and not known to be unavailable. */
    val showsReveal: Boolean get() = !showsLastGames && !revealsOnFocus && status != PlayerCardStatus.FAILED
}

/**
 * The Player card (#63): one ESPN athlete + game log, requested only once the card is open, through
 * [PlayerCardRepository] (kept 10 min). Scores Off: no request until Reveal. Hide until focused: season
 * stats show, each last game's result and line show while its row has focus.
 */
@HiltViewModel
class SportsLivePlayerCardViewModel internal constructor(
    private val request: SportsLivePlayerCardRequest?,
    private val loadCard: suspend (EspnLeague, String) -> PlayerCard?,
    settings: Flow<ScoreSettings>,
    protection: Flow<SpoilerProtection> = flowOf(SpoilerProtection()),
    /** Ends a game's spoiler protection for good, on every surface and TV ([SpoilerProtectionStore.reveal]). */
    private val endProtection: suspend (ScoreSnapshot) -> Unit = {},
    /** The revealed final is known now ([ResultSeen.finalScoreShown]): its replay leaves Catch up (#550 review F8). */
    private val resultSeen: (String) -> Unit = {},
    /** #632: the finals the score delay still holds back, by event id with when each is due ([ResultsRepository.heldFinals]). */
    private val heldFinals: suspend (List<ScoreSnapshot>) -> Map<String, Long> = { emptyMap() },
    private val now: () -> Long = System::currentTimeMillis,
    /** #632 B2: the ids of the games the lists serve as in play ([inPlayIds]), as on the Team page. */
    private val inPlay: Flow<Set<String>> = flowOf(emptySet())
) : ViewModel() {

    @Inject
    constructor(
        cards: PlayerCardRepository,
        prefs: SportsLivePreferencesDataStore,
        spoilers: SpoilerProtectionStore,
        results: ResultsRepository,
        liveScores: LiveScoresRepository
    ) : this(
        request = SportsLivePlayerCardRequests.take(),
        // The athlete and game log JSON parse off the main thread (#107).
        loadCard = { league, athleteId ->
            withContext(Dispatchers.Default) {
                cards.load(league, athleteId)?.let { PlayerCards.namedOpponents(it, TeamDirectory.shared.teams(league)) }
            }
        },
        settings = prefs.scoreSettings,
        protection = prefs.spoilerProtection,
        endProtection = { spoilers.reveal(it) },
        resultSeen = { ResultSeen.shared.finalScoreShown(it) },
        heldFinals = results::heldFinals,
        inPlay = inPlayIds(liveScores)
    )

    private val state = MutableStateFlow(
        SportsLivePlayerCardUiState(target = request?.target, spoilerSafe = request?.spoilerSafe == true)
    )
    val uiState: StateFlow<SportsLivePlayerCardUiState> = state.asStateFlow()

    private val revealRequested = MutableStateFlow(request?.revealed == true)

    // #549: under Hide until I reveal a last game shows its result after 1 s of focus, once a key was pressed in the
    // list (the screen's [ResultsRevealGuard]), as on Results and the Team page; a revealed game stays revealed.
    private val gameReveal = ResultSpoilerReveal(viewModelScope, settings.map { it.mode })

    /** The last games revealed by focus, by event id. */
    val gamesRevealed: StateFlow<Set<String>> = gameReveal.revealed
    private val retryTick = MutableStateFlow(0)

    init {
        val target = request?.target
        if (target != null) {
            viewModelScope.launch { protection.collect { latest -> state.update { it.copy(protection = latest) } } }
            viewModelScope.launch { inPlay.collect { ids -> state.update { it.copy(inPlay = ids) } } }
            viewModelScope.launch {
                revealGatedLoad(
                    settings = settings.map { it.mode },
                    revealed = revealRequested,
                    retry = retryTick,
                    mode = { it },
                    context = SpoilerContext(SpoilerSurface.PLAYER_CARD, spoilerSafe = request?.spoilerSafe == true),
                    onChange = { mode, revealed, mayLoad ->
                        state.update { it.copy(mode = mode, revealed = revealed) }
                        // A retry cut short by this (Scores Off) is over: no "Trying..." left behind (review R7).
                        if (!mayLoad) state.update { it.copy(retrying = false) }
                        // A card already loaded stays (Scores turned Off while it is open).
                        if (!mayLoad && state.value.card == null) state.update { it.copy(status = PlayerCardStatus.WAITING_REVEAL) }
                    }
                ) {
                    if (state.value.card != null) return@revealGatedLoad
                    state.update { it.copy(status = PlayerCardStatus.LOADING) }
                    val card = loadCard(target.league, target.athleteId)
                    // #632: the held finals are set with the card, so none flashes before the gate answers.
                    val events = card?.let { loaded -> state.value.copy(card = loaded).let { s -> loaded.lastGames.mapNotNull(s::snapshotOf) } }.orEmpty()
                    val held = if (events.isEmpty()) emptyMap() else heldFinalsOrNone(heldFinals, events)
                    state.update {
                        if (card != null) it.copy(card = card, status = PlayerCardStatus.READY, retrying = false, held = held.keys)
                        else it.copy(status = PlayerCardStatus.FAILED, retrying = false)
                    }
                    if (held.isNotEmpty()) {
                        viewModelScope.launch { releaseHeldFinals(held, events, heldFinals, now) { ids -> state.update { it.copy(held = ids) } } }
                    }
                }
            }
        }
    }

    /** Try again on the failure card (#97): the load runs afresh; the button reads "Trying..." until it ends. */
    fun retry() {
        if (state.value.retrying || state.value.status != PlayerCardStatus.FAILED) return
        state.update { it.copy(retrying = true) }
        retryTick.update { it + 1 }
    }

    /**
     * A last game's row took focus and may start its reveal ([ResultsRevealGuard.focusTarget]); null: none may (and a
     * pending one stops). Only while a focused row reveals (Hide until I reveal, not spoiler-safe) and the game is
     * known not to be protected: a dwell on a protected game would leave it revealed once its protection ends.
     */
    fun onGameFocus(eventId: String?) {
        val now = state.value
        val game = eventId?.let { id -> now.card?.lastGames?.firstOrNull { it.eventId == id } }
        val reveals = game != null && now.revealsOnFocus && now.protection != null && now.snapshotOf(game) != null &&
            !now.offersRevealResult(game) && game.eventId !in now.revealedGames && game.eventId !in now.held &&
            game.eventId !in now.inPlay
        gameReveal.onFocus(game?.eventId?.takeIf { reveals })
    }

    /** Reveal: the last games show; under Scores Off this is when the card is first requested. */
    fun reveal() {
        state.update { it.copy(revealedHere = true) }
        revealRequested.value = true
    }

    /**
     * OK on a protected last game → Reveal result (#550), as Results' More… → Reveal result and the Game page's: it
     * shows here at once and its protection ends for good ([SpoilerProtection.ended]), so every surface shows it.
     */
    fun revealResult(game: PlayerGame) {
        val current = state.value
        if (!current.offersRevealResult(game)) return
        val event = current.snapshotOf(game) ?: return
        state.update { it.copy(revealedGames = it.revealedGames + game.eventId) }
        resultSeen(game.eventId)
        // A Back right after Reveal result clears this view model: the write still completes (#550 review F6).
        viewModelScope.launch { withContext(NonCancellable) { endProtection(event) } }
    }
}
