package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveScoreWait
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.components.LocalDrawnCardArt
import com.nuvio.tv.ui.screens.sportslive.SportsLiveCatchUpHomeRow
import com.nuvio.tv.ui.screens.sportslive.SportsLiveCatchUpMenu
import com.nuvio.tv.ui.screens.sportslive.SportsLiveCatchUpViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveGameRequests
import com.nuvio.tv.ui.screens.sportslive.SportsLiveScoresViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveTruthViewModel
import com.nuvio.tv.ui.screens.sportslive.TrackLiveScores
import com.nuvio.tv.ui.screens.sportslive.catchUpGameRequest
import com.nuvio.tv.ui.screens.sportslive.catchUpTitle
import com.nuvio.tv.ui.screens.sportslive.rememberCatchUpCardArt
import com.nuvio.tv.ui.screens.sportslive.rememberScoreChipStrings
import com.nuvio.tv.ui.screens.sportslive.rememberSportsLiveClockMs
import com.nuvio.tv.ui.screens.sportslive.sportsLiveTruthScores

/*
 * Home's Sports & Live hooks (Live now and Catch up rows), kept out of HomeScreen.kt (#113) so upstream
 * merges of that file meet only one-line seams.
 */

/** Where Home's Sports & Live cards lead; NuvioNavHost fills it (see sportsLiveHomeNav). */
data class SportsLiveHomeNav(
    /** See all on the Live now row: the Sports & Live section. */
    val onNavigateToSportsLive: () -> Unit = {},
    val onLiveNowItemClick: (SportsLiveItem) -> Unit = {},
    /** Opens the Game page on the request just put in [SportsLiveGameRequests] (a Catch up card's menu). */
    val onOpenSportsLiveGame: () -> Unit = {},
    /** OK on a Catch up card (#58): its replay plays at once ([SportsLivePlayViewModel.playReplay]), titled by ESPN's matchup. */
    val onPlayCatchUpReplay: (replays: List<SportsLiveItem>, title: String) -> Unit = { _, _ -> },
    /** Dual screen, on the session just put in SportsLiveDualSessions (a Live now card's Watch with another game, G10). */
    val onOpenSportsLiveDual: () -> Unit = {}
)

/** Home's click routing for the Sports & Live rows. */
internal class SportsLiveHomeRouter(
    private val viewModel: HomeViewModel,
    private val catchUpViewModel: SportsLiveCatchUpViewModel,
    private val context: Context,
    menuKey: MutableState<String?>,
    liveMenuKey: MutableState<String?>
) {
    /** The Catch up card whose menu is open. */
    var catchUpMenuKey: String? by menuKey

    /** The Live now card (its id) whose menu is open (audit G10). */
    var liveNowMenuId: String? by liveMenuKey

    fun onResume() {
        catchUpViewModel.onOpened()
    }

    /** True when the long press is the Sports & Live rows' (upstream's poster options are skipped). */
    fun onLongPress(item: MetaPreview, addonBaseUrl: String): Boolean {
        // A Catch up card's offers Game stats (score behind Reveal) and Mark as watched. A Live now card's is the
        // section's game menu (audit G10), never upstream's poster options.
        if (SportsLiveCatchUpHomeRow.isCatchUpRow(addonBaseUrl)) {
            catchUpMenuKey = SportsLiveCatchUpHomeRow.eventIdOf(item.id)
            return true
        }
        if (SportsLiveHomeRow.isLiveNowRow(addonBaseUrl)) {
            liveNowMenuId = item.id
            return true
        }
        return false
    }

    /** True when the card is the Sports & Live rows' (it opens the Sports & Live item, not an addon detail page). */
    fun onCardClick(itemId: String, addonBaseUrl: String, nav: SportsLiveHomeNav): Boolean {
        if (SportsLiveCatchUpHomeRow.isCatchUpRow(addonBaseUrl)) {
            // OK plays the replay at once: never the addon's page or Stream screen (spoilers).
            viewModel.findCatchUpItem(itemId)?.let { item ->
                // Where it was left, as its card says (coordinator 2026-11-20).
                catchUpViewModel.prepareReplay(item)
                nav.onPlayCatchUpReplay(item.replays, catchUpTitle(context, item))
            }
            return true
        }
        if (SportsLiveHomeRow.isLiveNowRow(addonBaseUrl)) {
            viewModel.findLiveNowItem(itemId)?.let { item ->
                viewModel.startLiveNowZapSession(item)
                nav.onLiveNowItemClick(item)
            }
            return true
        }
        return false
    }
}

/**
 * What HomeScreen gets from [sportsLiveHome], new each composition. Every [router] shares one menu state,
 * so a remembered lambda may keep an older one, as it kept HomeScreen's locals before.
 */
internal class SportsLiveHome(
    val router: SportsLiveHomeRouter,
    /** Catch up cards (#58) and Live now games (V2 phase 10) carry no image: the section's drawn game card stands in. */
    val cardArt: (String) -> (@Composable () -> Unit)?,
    /** Live now's See all line: every live game counted. */
    val seeAll: String?
) {
    fun onResume() = router.onResume()
    fun onLongPress(item: MetaPreview, addonBaseUrl: String): Boolean = router.onLongPress(item, addonBaseUrl)
    fun onCardClick(itemId: String, addonBaseUrl: String, nav: SportsLiveHomeNav): Boolean =
        router.onCardClick(itemId, addonBaseUrl, nav)
}

/** See all on the Live now row opens the section; every other row keeps upstream's See all. */
internal fun sportsLiveSeeAll(
    onNavigateToCatalogSeeAll: (String, String, String) -> Unit,
    nav: SportsLiveHomeNav
): (String, String, String) -> Unit = { catalogId, addonId, type ->
    if (addonId == SportsLiveHomeRow.ADDON_ID) {
        nav.onNavigateToSportsLive()
    } else {
        onNavigateToCatalogSeeAll(catalogId, addonId, type)
    }
}

/** Composes Home's Sports & Live state (Catch up row and menu, Live now scores) and returns its hooks. */
@Composable
internal fun sportsLiveHome(viewModel: HomeViewModel, uiState: HomeUiState, nav: SportsLiveHomeNav): SportsLiveHome {
    val liveScoresViewModel: SportsLiveScoresViewModel = hiltViewModel()
    val catchUpViewModel: SportsLiveCatchUpViewModel = hiltViewModel()

    // The Catch up row (#58): worked out when Home resumes, never on a timer.
    val catchUpItems by catchUpViewModel.items.collectAsStateWithLifecycle()
    val keptReplays by catchUpViewModel.kept.collectAsStateWithLifecycle()
    val replayResume by catchUpViewModel.resume.collectAsStateWithLifecycle()
    val catchUpContext = LocalContext.current
    val catchUpMenuKey = remember { mutableStateOf<String?>(null) }
    val liveNowMenuKey = remember { mutableStateOf<String?>(null) }
    val router = remember(viewModel, catchUpViewModel, catchUpContext) {
        SportsLiveHomeRouter(viewModel, catchUpViewModel, catchUpContext, catchUpMenuKey, liveNowMenuKey)
    }
    // Hold OK on a Live now card (audit G10): the section's game menu.
    router.liveNowMenuId?.let(viewModel::findLiveNowItem)?.let { item ->
        SportsLiveHomeCardMenu(
            item = item,
            all = viewModel.liveNowAllItems,
            // #469: every source of the games Home knows over (finals, Probably ended, postponed), as the picker reads them.
            ended = sportsLiveHomeOverSourceKeys(viewModel.liveNowAllItems, uiState.liveNowEnded + uiState.liveNowOver),
            scoresViewModel = liveScoresViewModel,
            nav = nav,
            onDismiss = { router.liveNowMenuId = null }
        )
    }
    LaunchedEffect(catchUpItems) { viewModel.setCatchUpItems(catchUpItems) }
    // P14: the row under Continue Watching never changes title as it loads: its place is held while it loads. The
    // hold ends a moment after loading does, so the cards arrive in the held place instead of the row leaving first.
    val catchUpLoading by catchUpViewModel.loading.collectAsStateWithLifecycle()
    LaunchedEffect(catchUpLoading, catchUpItems.isEmpty()) {
        if (!catchUpLoading && catchUpItems.isEmpty()) kotlinx.coroutines.delay(CATCH_UP_HOLD_GRACE_MS)
        viewModel.setCatchUpPending(catchUpLoading)
    }
    val catchUpCardArt = rememberCatchUpCardArt(uiState.catchUpItems, replayResume)
    uiState.catchUpItems.firstOrNull { it.key == router.catchUpMenuKey }?.let { item ->
        SportsLiveCatchUpMenu(
            item = item,
            onOpenGame = {
                router.catchUpMenuKey = null
                SportsLiveGameRequests.open(catchUpGameRequest(item))
                nav.onOpenSportsLiveGame()
            },
            onMarkWatched = {
                router.catchUpMenuKey = null
                catchUpViewModel.markWatched(item)
            },
            onDismiss = { router.catchUpMenuKey = null },
            kept = item.key in keptReplays,
            onToggleKeep = {
                router.catchUpMenuKey = null
                catchUpViewModel.toggleKeep(item, item.key in keptReplays)
            },
            onStartOver = if (item.key in replayResume) {
                {
                    router.catchUpMenuKey = null
                    catchUpViewModel.prepareReplay(item, startOver = true)
                    nav.onPlayCatchUpReplay(item.replays, catchUpTitle(catchUpContext, item))
                }
            } else null
        )
    }

    // Live now cards get a score label under Show only (Home has no focus reveal), polled only while
    // Home is started. #207: the scores (and the clock) are read in [SportsLiveHomeScores] and by each drawn card,
    // never here: this function shares Home's recomposition scope, so a read here redrew all of Home on every update.
    val liveScores = liveScoresViewModel.scores.collectAsStateWithLifecycle()
    val liveScoresMode by liveScoresViewModel.mode.collectAsStateWithLifecycle()
    TrackLiveScores(
        screenId = LiveScoresRepository.SCREEN_HOME,
        cards = uiState.liveNowItems,
        // Under Hide too: the matched game gives the cards their logos (#182); the score stays hidden. Under Off, only
        // the start of games listed live is read, never a score (live.20, a wrong LIVE).
        enabled = liveScoresMode != null,
        tracking = liveScoresViewModel.tracking
    )
    val unmatchedScores = liveScoresViewModel.unmatched.collectAsStateWithLifecycle()
    // #375: which cards wait for ESPN and which Live Now calls Probably ended, worked out in the scores' own scope.
    // G7b: the profile as a state, so a switch while Home stays composed drops the other profile's pass at once.
    val profileId by viewModel.profileManager.activeProfileId.collectAsStateWithLifecycle()
    // live.29 step 7a (#524): under the ESPN-first list Home reads the truth pass; Home demands every game it lists (HOME).
    val truthViewModel: SportsLiveTruthViewModel = hiltViewModel()
    // Review M3: a return to Home starts from the last pass of its own list: the ESPN-first pass under the ESPN-first list
    // (never a classic verdict there), the classic one under classic (#509).
    val truth = remember {
        val nowMs = System.currentTimeMillis()
        if (truthViewModel.truth.value != null) {
            SportsLiveHomeTruth(lastTruth = homeTruthWorkFor(lastHomeTruthWork, profileId, nowMs))
        } else {
            SportsLiveHomeTruth(homeLiveWorkFor(lastHomeLiveWork, profileId, liveScoresMode, nowMs))
        }
    }
    SportsLiveHomeTruthDemand(viewModel, truthViewModel)
    SportsLiveHomeScores(viewModel, uiState.liveNowItems, liveScores, liveScoresMode, unmatchedScores, truth, liveScoresViewModel::espnUnreachable, profileId, truthViewModel)
    // V2 phase 10: Live now games are drawn as the section's game card; See all counts every live game.
    val liveNowCardArt = rememberLiveNowCardArt(uiState.liveNowItems, liveScores, liveScoresMode, unmatchedScores, truth)
    val sportsCardArt = remember(catchUpCardArt, liveNowCardArt) { drawnArtOf(catchUpCardArt, liveNowCardArt) }
    val liveNowOver = uiState.liveNowOver
    // #470: games still waiting for ESPN read their start, so the "N live" line leaves them out, as Live Now's counts do.
    // #509: no count until Home's first pass has landed (See all alone), never one that counts the waiting games.
    val waitingNow = truth.awaiting.value
    val seenNow = truth.seen.value
    val notStartedNow = truth.notStarted.value
    val liveGameCount = remember(uiState.liveNowItems, liveNowOver, waitingNow, seenNow, liveScoresMode, notStartedNow) {
        homeLiveGameCount(
            viewModel.liveNowAllItems, liveNowOver, uiState.liveNowItems, waitingNow, seenNow, scoresOff = liveScoresMode == ScoresMode.OFF,
            notStarted = notStartedNow
        )
    }
    // live.29 step 7a: under the ESPN-first list, Live now's own count (confirmed in play only, §1.7: never "0 live").
    val shownCount = truth.liveCount.value ?: liveGameCount
    val liveNowSeeAll = if (shownCount != null && shownCount > 0) stringResource(R.string.sports_live_home_see_all_live, shownCount) else null
    return SportsLiveHome(router = router, cardArt = sportsCardArt, seeAll = liveNowSeeAll)
}

/**
 * Live now's score labels and the games ESPN confirmed final, from the scores and the 30 s clock, handed to Home's view
 * model. In a recomposition scope of its own (#207): a score update or a clock tick reruns only this, not all of Home.
 */
@Composable
private fun SportsLiveHomeScores(
    viewModel: HomeViewModel,
    items: List<SportsLiveItem>,
    scores: State<Map<String, ScoreSnapshot>>,
    mode: ScoresMode?,
    unmatched: State<Set<String>>,
    truth: SportsLiveHomeTruth,
    espnDown: (SportsLiveItem) -> Boolean,
    profileId: Any?,
    truthViewModel: SportsLiveTruthViewModel
) {
    val current = scores.value
    val clockMs by rememberSportsLiveClockMs()
    var wake by remember { mutableStateOf(0) }
    // live.29 step 7a (#524): under the ESPN-first list every verdict comes from the truth pass, read at the moment, with
    // Live now's one producer ([homeTruthWork]); null under the classic list, which keeps every rule below unchanged.
    val truthSnapshot by truthViewModel.truth.collectAsStateWithLifecycle()
    // Review M2: every live game, so a change past the row's first cards re-judges the count.
    val allLive by viewModel.liveNowAll.collectAsStateWithLifecycle()
    // Review M3: a return to Home starts from its last ESPN-first pass (this profile, recent), never from nothing.
    var truthPass by remember { mutableStateOf(homeTruthWorkFor(lastHomeTruthWork, profileId, System.currentTimeMillis())) }
    // Each ended row's first-seen end, kept per profile (Live now's linger rule), handed from pass to pass.
    val truthEnded = remember { HomeTruthEnded() }
    LaunchedEffect(truthSnapshot, items, allLive, current, clockMs, wake, profileId) {
        val snapshot = truthSnapshot
        if (snapshot == null) {
            truthPass = null
            viewModel.clearLiveNowOrder()
            return@LaunchedEffect
        }
        // Review L1: another profile's snapshot (a switch not rebuilt yet) is never judged for this one.
        if (snapshot.profileId != profileId) return@LaunchedEffect
        val all = allLive.ifEmpty { viewModel.liveNowAllItems }
        val since = truthEnded.of(snapshot.profileId)
        val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val nowMs = System.currentTimeMillis()
            homeTruthWork(items, all, truthViewModel.at(snapshot, nowMs), current, nowMs, since).copy(profileId = snapshot.profileId)
        }
        truthEnded.keep(snapshot.profileId, done.endedSince)
        truthPass = done
        lastHomeTruthWork = HomeTruthWorkCache(done, System.currentTimeMillis())
    }
    // #580 (decision #487): confirmed games first, Probably live after, the rest last; recomputed only while the row is not
    // focused (a card never moves under focus), once the row's own cards are judged.
    val rowFocused by viewModel.liveNowRowFocused.collectAsStateWithLifecycle()
    LaunchedEffect(truthPass, allLive, rowFocused, profileId) {
        val done = truthPass ?: return@LaunchedEffect
        if (rowFocused || done.profileId != profileId) return@LaunchedEffect
        val all = allLive.ifEmpty { viewModel.liveNowAllItems }
        if (all.any { it.streamKey in done.work.truth.awaiting }) return@LaunchedEffect
        viewModel.settleLiveNowOrder(done.profileId, homeConfirmedFirstKeys(all, done.countedLive, done.probablyLive))
    }
    // Review L1: only a pass made for the active profile.
    val truthWork = truthPass?.takeIf { truthSnapshot != null && it.profileId == profileId }
    // Under the ESPN-first list a row the pass does not confirm shows no score of its own (Live now's rule).
    val shownScores = remember(current, truthWork) { truthWork?.let { sportsLiveTruthScores(current, it.statuses) } ?: current }
    val scoreChipStrings = rememberScoreChipStrings()
    val liveScoreFormat = stringResource(R.string.sports_live_chip_home_live)
    val labels = remember(items, shownScores, mode, scoreChipStrings, liveScoreFormat) {
        SportsLiveHomeRow.scoreLabels(items, shownScores, mode, scoreChipStrings, liveScoreFormat)
    }
    // The hero's eyebrow tag as the focused card reads it (live.24, one game identity).
    val sportWord = com.nuvio.tv.ui.screens.sportslive.rememberSportWord()
    val tags = remember(items, current, sportWord) { SportsLiveHomeRow.tags(items, current, sportWord) }
    // live.25 #226: a game not started yet reads "Starts 7:00 PM" in the hero's eyebrow, as its card does.
    val startsFormat = stringResource(R.string.sports_live_waiting_starts)
    val tomorrowFormat = stringResource(R.string.sports_live_tomorrow)
    // #375: the games Live Now calls Probably ended (an estimate, overdue) are labelled so on their card and in the hero,
    // never hidden, and leave the "N live" count and the zap list as Live Now's strip does. An ESPN-covered game reads its
    // start, not "Live", until ESPN answers (at most SportsLiveScoreWait.MAX_WAIT_MS, then as before), as on Live Now; a game
    // no feed covers and Scores Off are unchanged. One update at the wait's deadline.
    // #465: the verdicts over every live game ([homeLiveWork]) are worked out off the main thread, then handed back.
    val unmatchedNow = unmatched.value
    val wait = remember { SportsLiveScoreWait() }
    // #509: a return to Home starts from the last pass (cards it saw keep their verdict); a live card no pass has seen yet
    // reads as waiting ([homeShownTruth]) until its own lands, never "Live" for the first frames.
    // G7: only this profile's pass under the same Scores setting, from the last few minutes.
    // G7b: each pass with the profile and setting it was made for; one made for another is never shown ([homeLiveWorkOf]).
    var pass by remember { mutableStateOf(lastHomeLiveWork?.takeIf { homeLiveWorkFor(it, profileId, mode, System.currentTimeMillis()) != null }) }
    val classic = truthSnapshot == null
    LaunchedEffect(items, current, mode, unmatchedNow, clockMs, wake, profileId, classic) {
        // live.29 step 7a: the classic pass runs only under the classic list.
        if (!classic) return@LaunchedEffect
        val runProfile = profileId
        val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            homeLiveWork(
                items, viewModel.liveNowAllItems, current, mode, unmatchedNow, clockMs, System.currentTimeMillis(), wait,
                SportsLiveEndedGames.shared, viewModel.sportsLiveRepository::hasRecentLinks, espnDown
            )
        }
        val made = HomeLiveWorkCache(done, runProfile, mode, System.currentTimeMillis())
        pass = made
        // G6: a pass made while the Scores setting was still loading judged nothing: never kept.
        if (mode != null) lastHomeLiveWork = made
    }
    val work = if (classic) homeLiveWorkOf(pass, profileId, mode) else truthWork?.work
    val homeTruth = remember(work, items, mode) { homeShownTruth(work, items, scoresOff = mode == ScoresMode.OFF) }
    LaunchedEffect(work) { work?.let { viewModel.setLiveNowEnded(it.ended, it.over) } }
    LaunchedEffect(homeTruth.deadline) {
        val at = homeTruth.deadline ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 1)
        wake++
    }
    // The hero's eyebrow says what the focused card says: its start while it waits, Probably ended, "Starts 7:00 PM".
    val checkingWord = stringResource(R.string.sports_live_checking_score)
    val startedFormat = stringResource(R.string.sports_live_stage_started)
    val probablyEndedWord = stringResource(R.string.sports_live_probably_ended)
    val postponedWord = stringResource(R.string.sports_live_chip_postponed)
    val probablyLiveWord = stringResource(R.string.sports_live_probably_live)
    val probablyLive = truthWork?.probablyLive.orEmpty()
    val statusStrings = com.nuvio.tv.ui.screens.sportslive.rememberGameStatusStrings()
    val truthStatuses = truthWork?.statuses
    val starts = remember(items, shownScores, clockMs, startsFormat, tomorrowFormat, homeTruth, checkingWord, startedFormat, probablyEndedWord, postponedWord, scoreChipStrings, probablyLive, probablyLiveWord, truthStatuses, statusStrings) {
        SportsLiveHomeRow.starts(
            items, shownScores, startsFormat, tomorrowFormat, clockMs,
            awaiting = homeTruth.awaiting, checkingWord = checkingWord, startedFormat = startedFormat,
            probablyEnded = homeTruth.probablyEnded, probablyEndedWord = probablyEndedWord, postponedWord = postponedWord,
            chipStrings = scoreChipStrings,
            probablyLive = probablyLive, probablyLiveWord = probablyLiveWord,
            // Review M1: a game the pass calls not started, postponed or over reads the card's own words in the hero.
            truthWords = truthStatuses?.let { statuses -> { key: String -> homeTruthWords(statuses[key], statusStrings, homeTruthTimeOf) } }
        )
    }
    LaunchedEffect(labels, tags, starts) { viewModel.setLiveNowScoreLabels(labels, tags, starts) }
    DisposableEffect(viewModel) { onDispose { viewModel.clearLiveNowScoreLabels() } }
    SideEffect {
        truth.awaiting.value = homeTruth.awaiting
        truth.probablyEnded.value = homeTruth.probablyEnded
        truth.seen.value = work?.seen
        truth.notStarted.value = work?.notStarted.orEmpty()
        truth.statuses.value = truthWork?.statuses
        truth.probablyLive.value = probablyLive
        truth.liveCount.value = truthWork?.liveCount
    }
}

/**
 * live.29 step 7a: Home's ended rows' first-seen end times under the ESPN-first list, for one profile at a time (a switch
 * starts afresh). Main thread only.
 */
private class HomeTruthEnded {
    private var profileId: Int? = null
    private var since: Map<String, Long> = emptyMap()

    fun of(profile: Int?): Map<String, Long> = if (profile == profileId) since else emptyMap()

    fun keep(profile: Int?, endedSince: Map<String, Long>) {
        profileId = profile
        since = endedSince
    }
}

/**
 * live.29 step 7a (#524): Home demands every game it lists from the truth hub (HOME: the row, the hero and the count),
 * shown while Home is on screen; hidden (judged, not polled) while another screen covers it. The demand is cleared when
 * Home's view models go ([SportsLiveTruthViewModel]).
 */
@Composable
private fun SportsLiveHomeTruthDemand(viewModel: HomeViewModel, truthViewModel: SportsLiveTruthViewModel) {
    val seam = remember(truthViewModel) { truthViewModel.seam(DemandScope.HOME) }
    // Review M2: every live game Home lists (the row is its first cards), keyed on the whole list, so a game listed or
    // gone past the row's first cards is demanded or dropped too, and See all's count reads judged games.
    val all by viewModel.liveNowAll.collectAsStateWithLifecycle()
    LaunchedEffect(all, seam) { seam(all) }
    // Review M4 (as Live now, #532 F8): shown only while Home is resumed; paused (the HOME key, another app, the
    // screensaver) or gone, its games stay judged but are neither polled nor link-checked.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(seam, lifecycle) {
        seam.visible(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> seam.visible(true)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> seam.visible(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            seam.visible(false)
        }
    }
}

/**
 * #465: one off-main-thread pass of Home's Live now verdicts: the live [truth] ([homeLiveTruth]), the row's ESPN finals
 * ([ended], they leave the row at once, in the postgame grace too: a final never reads "Live now") and what the "N live"
 * count and the zap list leave out ([over]: finals past the grace, Probably ended, postponed or cancelled).
 */
internal data class HomeLiveWork(
    val truth: HomeLiveTruth,
    val ended: Set<String>,
    val over: Set<String>,
    /** #509: the row cards this pass judged; null (G6) while the Scores setting is still loading: nothing judged. */
    val seen: Set<String>? = null,
    /** #659 (review): classic, live games whose ESPN match has not started (they read its start): not in the "N live" count. */
    val notStarted: Set<String> = emptySet()
)

/** G7: Home's last [HomeLiveWork] with whose it is: the profile, the Scores setting it was made under, when. */
internal data class HomeLiveWorkCache(val work: HomeLiveWork, val profile: Any?, val mode: ScoresMode?, val atMs: Long)

/** G7b: the pass [cache] on screen while it was made for this [profile] and Scores [mode]; else none (the cards wait). */
internal fun homeLiveWorkOf(cache: HomeLiveWorkCache?, profile: Any?, mode: ScoresMode?): HomeLiveWork? =
    cache?.takeIf { it.profile == profile && it.mode == mode }?.work

/** #509: Home's last pass, so a return to Home starts from it ([homeLiveWorkFor]); null before the first of this process. */
@Volatile
internal var lastHomeLiveWork: HomeLiveWorkCache? = null

/** How old a kept pass may be to start Home from (G7): past it, Home waits for a fresh one. */
internal const val HOME_LIVE_WORK_MAX_AGE_MS = 10 * 60_000L

/**
 * G7: the kept pass [cache] when it belongs to this [profile] and Scores [mode] and is at most
 * [HOME_LIVE_WORK_MAX_AGE_MS] old at [nowMs]; else null (the cards wait for their own pass, [homeCardWaits]).
 */
internal fun homeLiveWorkFor(cache: HomeLiveWorkCache?, profile: Any?, mode: ScoresMode?, nowMs: Long): HomeLiveWork? =
    cache?.takeIf { it.profile == profile && it.mode == mode && nowMs - it.atMs in 0..HOME_LIVE_WORK_MAX_AGE_MS }?.work

/**
 * #509: whether Home's row card [item] reads as waiting for ESPN (its start or "Checking score...", never "Live"): it is
 * in the pass's [awaiting], or it is a live game with a score feed that no pass has judged yet ([seen]; null: no pass).
 */
internal fun homeCardWaits(item: SportsLiveItem, awaiting: Set<String>, seen: Set<String>?, scoresOff: Boolean = false): Boolean =
    item.streamKey in awaiting ||
        // G10: under Scores Off nothing waits for a score (red LIVE once started, no other live-state hint).
        (!scoresOff && item.isLive && !item.isChannel && item.streamKey !in seen.orEmpty() && LiveScoresRepository.hasScoreFeed(item))

/** #509: [work]'s live truth for the row [items] as shown now: the cards it has not judged yet wait ([homeCardWaits]). */
internal fun homeShownTruth(work: HomeLiveWork?, items: List<SportsLiveItem>, scoresOff: Boolean = false): HomeLiveTruth {
    val truth = work?.truth ?: HomeLiveTruth(emptySet(), emptySet(), null)
    val unseen = items.filter { homeCardWaits(it, truth.awaiting, work?.seen, scoresOff) }.mapTo(HashSet()) { it.streamKey }
    return if (unseen.all { it in truth.awaiting }) truth else truth.copy(awaiting = truth.awaiting + unseen)
}

/**
 * #470, #509: the "N live" count on Home's See all: every live game [allItems] but channels, those [over] and the row
 * [rowItems] that wait ([homeCardWaits]); null (no count shown) until the first pass has landed ([seen] null).
 */
internal fun homeLiveGameCount(
    allItems: List<SportsLiveItem>,
    over: Set<String>,
    rowItems: List<SportsLiveItem>,
    awaiting: Set<String>,
    seen: Set<String>?,
    scoresOff: Boolean = false,
    notStarted: Set<String> = emptySet()
): Int? {
    if (seen == null) return null
    val waiting = rowItems.filter { homeCardWaits(it, awaiting, seen, scoresOff) }.mapTo(HashSet(awaiting)) { it.streamKey }
    return sportsLiveHomeLiveGames(allItems, over).count { !it.isChannel && it.streamKey !in waiting && it.streamKey !in notStarted }
}

/** #465: [HomeLiveWork] for the row [items] and every live game [allItems]; [clockMs] the 30 s clock, [nowMs] the wait's. */
internal fun homeLiveWork(
    items: List<SportsLiveItem>,
    allItems: List<SportsLiveItem>,
    scores: Map<String, ScoreSnapshot>,
    mode: ScoresMode?,
    unmatched: Set<String>,
    clockMs: Long,
    nowMs: Long,
    wait: SportsLiveScoreWait,
    endedGames: SportsLiveEndedGames,
    hasRecentLinks: (SportsLiveItem) -> Boolean,
    espnDown: (SportsLiveItem) -> Boolean = { false }
): HomeLiveWork {
    val ended = endedGames.finalKeys(items, scores, clockMs)
    val truth = homeLiveTruth(items, allItems, scores, mode, unmatched, nowMs, wait, endedGames, hasRecentLinks, espnDown)
    val over = endedGames.confirmedEndedKeys(allItems, scores, clockMs) + truth.probablyEnded +
        // L5: a game ESPN has postponed or cancelled is no live game in the count or the zap list either.
        SportsLiveEndedGames.postponedKeys(allItems, scores)
    return HomeLiveWork(
        truth, ended, over, seen = if (mode == null) null else items.mapTo(HashSet()) { it.streamKey },
        notStarted = endedGames.split(allItems, scores, clockMs).notStarted
    )
}

/** #469: every source key (a merged card's alternates too) of the cards of [items] whose card key is in [overKeys]. */
internal fun sportsLiveHomeOverSourceKeys(items: List<SportsLiveItem>, overKeys: Set<String>): Set<String> =
    items.filter { it.streamKey in overKeys }.flatMapTo(HashSet(overKeys)) { item -> (listOf(item) + item.alternates).map { it.streamKey } }

/** #375: what Home's Live now row reads of the live truth: the cards waiting for ESPN, the Probably ended ones, the wait's deadline. */
internal data class HomeLiveTruth(val awaiting: Set<String>, val probablyEnded: Set<String>, val deadline: Long?)

/**
 * #375: Home's Live now [items] (the row; [allItems] every live game, for the count) as Live Now reads them at [nowMs]: the
 * games it shows Probably ended ([SportsLiveEndedGames.probablyEndedKeys]) and the ESPN-covered ones still waiting for
 * ESPN ([SportsLiveScoreWait]; none while the Scores setting is unknown, [mode] null, or Off). Pure but for [wait]'s clock.
 */
internal fun homeLiveTruth(
    items: List<SportsLiveItem>,
    allItems: List<SportsLiveItem>,
    scores: Map<String, ScoreSnapshot>,
    mode: ScoresMode?,
    unmatched: Set<String>,
    nowMs: Long,
    wait: SportsLiveScoreWait,
    endedGames: SportsLiveEndedGames,
    hasRecentLinks: (SportsLiveItem) -> Boolean,
    /** #462: ESPN known unreachable for the card: it never waits. */
    espnDown: (SportsLiveItem) -> Boolean = { false }
): HomeLiveTruth {
    val gate = SportsLiveEndedGames.estimateGate(mode == ScoresMode.OFF, unmatched)
    val probablyEnded = endedGames.probablyEndedKeys(allItems, scores, nowMs, gate, hasRecentLinks)
    val tracked = if (mode == null) emptyList() else items.filter { it.isLive && !it.isChannel && it.streamKey !in probablyEnded }
    val awaiting = wait.awaiting(tracked, scores, gate, nowMs, espnDown)
    return HomeLiveTruth(awaiting, probablyEnded, wait.deadline)
}

/** #375: Home's Live now cards' waiting and Probably ended keys, written by [SportsLiveHomeScores], read by each card. */
internal class SportsLiveHomeTruth(classic: HomeLiveWork? = null, lastTruth: HomeTruthWork? = null) {
    private val last: HomeLiveWork? = lastTruth?.work ?: classic
    val awaiting: MutableState<Set<String>> = mutableStateOf(last?.truth?.awaiting.orEmpty())
    val probablyEnded: MutableState<Set<String>> = mutableStateOf(last?.truth?.probablyEnded.orEmpty())
    /** #509: the row cards the last pass judged; null before any pass ([homeCardWaits]). */
    val seen: MutableState<Set<String>?> = mutableStateOf(last?.seen)
    /** #659 (review): classic, the live games whose ESPN match has not started ([HomeLiveWork.notStarted]). */
    val notStarted: MutableState<Set<String>> = mutableStateOf(last?.notStarted.orEmpty())
    /**
     * live.29 step 7a: each card's status from the truth pass under the ESPN-first list ([homeTruthWork]); null under the
     * classic list, whose cards keep their classic rules.
     */
    val statuses: MutableState<Map<String, com.nuvio.tv.core.sportslive.GameStatus>?> = mutableStateOf(lastTruth?.statuses)
    /** live.29 step 7a: the cards reading "Probably live" (ESPN-first only). */
    val probablyLive: MutableState<Set<String>> = mutableStateOf(lastTruth?.probablyLive.orEmpty())
    /** live.29 step 7a: See all's "N live" under the ESPN-first list (Live now's count); null under the classic list. */
    val liveCount: MutableState<Int?> = mutableStateOf(lastTruth?.liveCount)
}

/** Provides Home's content the Sports & Live drawn card art, Live now's See all line and My games today. */
@Composable
internal fun SportsLiveHomeLocals(sportsLive: SportsLiveHome, content: @Composable () -> Unit) {
    // My games today (live.20 1b extra a): the quiet line above Live now.
    val myGamesTodayViewModel: SportsLiveMyGamesTodayViewModel = hiltViewModel()
    val myGamesToday by myGamesTodayViewModel.today.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalDrawnCardArt provides sportsLive.cardArt,
        LocalSportsLiveSeeAll provides sportsLive.seeAll,
        LocalSportsLiveMyGamesToday provides myGamesToday,
        content = content
    )
}

/** P14: how long Home keeps the Catch up row's place after it finished loading with nothing, so its cards land there. */
private const val CATCH_UP_HOLD_GRACE_MS = 400L
