package com.nuvio.tv.ui.screens.sportslive

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.scores.GameSection
import com.nuvio.tv.core.sportslive.scores.GameSummary
import com.nuvio.tv.core.sportslive.scores.GameTeam
import com.nuvio.tv.core.sportslive.scores.RankDisplay
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.TeamPages
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.components.AutoResizeText
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveDualSessions
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButton
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButtonRole
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTextTab
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The Game page (#18; V2 #134, `GamePage.dc.html`): a centred header with no card (logos, short names, the hero
 * score, status and venue), one action row (a PRIMARY from [gameActions] + More…, which holds Follow, Watch with
 * another game, Team pages and Details), text tabs (Game · Box score · Standings · Highlights, empty ones
 * hidden) and the chosen section. ← → move between tabs only; in the body they never switch section. Every row
 * of the body takes focus, so ↓ always scrolls. Scores hidden: the body is a calm card over greyed
 * placeholders. Back returns to where the page was opened (the player resumes, #153).
 */
@Composable
fun SportsLiveGameScreen(
    viewModel: SportsLiveGameViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    remindersViewModel: SportsLiveRemindersViewModel = hiltViewModel(),
    onBack: () -> Unit,
    /** Opens a replay's Stream screen; the Boolean: the user picks there (no autoplay). */
    onPlay: (SportsLiveItem, Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    onOpenDetail: (SportsLiveItem) -> Unit,
    /** Plays the first clip of a highlights playlist just started (SportsLiveHighlights). */
    onPlayHighlight: (HighlightClipPlay) -> Unit,
    /** Opens dual screen on the session just put in [SportsLiveDualSessions] (#57). */
    onOpenDual: () -> Unit = {},
    /** Opens the Team page (#62) on the request just put in [SportsLiveTeamRequests]. */
    onOpenTeam: () -> Unit = {},
    /** Opens the Player card just put in [SportsLivePlayerCardRequests] (#63). */
    onOpenPlayerCard: () -> Unit = {},
    /** #846: reopens the Game page on the request just put in [SportsLiveGameRequests], in place of this page. */
    onReplaceGame: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val currentOnBack by rememberUpdatedState(onBack)
    val event = state.event
    if (event == null) {
        viewModel.pending?.let { pending ->
            SportsLivePendingPreviewPage(pending, onBack = currentOnBack, onMatched = onReplaceGame)
            return
        }
        // Nothing to show (the app was restored without the request): back to where it was opened.
        LaunchedEffect(Unit) { currentOnBack() }
        return
    }
    BackHandler { currentOnBack() }

    // Loads and refreshes only while the page is on screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, lifecycleEvent ->
            when (lifecycleEvent) {
                Lifecycle.Event.ON_START -> viewModel.setVisible(true)
                Lifecycle.Event.ON_STOP -> viewModel.setVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setVisible(false)
        }
    }
    SportsLivePlayHost(playViewModel = playViewModel, onOpenStreamScreen = onPlay, onPlayTarget = onPlayTarget)

    val sections = state.sections
    val section = state.section
    // College standings: every ranked team's "#N" (BUG18), asked for once the tab shows.
    val standingRanks by viewModel.standingRanks.collectAsStateWithLifecycle()
    LaunchedEffect(section) { if (section == GameSection.STANDINGS) viewModel.onStandingsShown() }
    val showsScore = state.showsScore
    // Remind me (#44): an upcoming game, by the card it was opened from, else by ESPN's game itself (live.19 F18:
    // opened from Upcoming or Results with no card, an upcoming game had no PRIMARY), as the Team page does.
    val reminders by remindersViewModel.state.collectAsStateWithLifecycle()
    val nowMs = System.currentTimeMillis()
    val remindCard = state.card?.takeIf { event.state == ScoreState.PRE && GameReminders.canRemind(it, nowMs) }
    val remindEvent = event.takeIf { remindCard == null && state.card?.isChannel != true && GameReminders.canRemind(it, nowMs) }
    val gameState = state.summary?.state ?: event.state
    // Watch: a live game opened from a card that plays it.
    val liveCard = state.card?.takeIf { gameState == ScoreState.IN && !it.isChannel }
    // Nothing until the Scores setting and the spoiler protection are read: the row then appears once, as it stays.
    val actions = if (!state.settled) emptyList() else gameActions(
        showsScore = showsScore,
        hasReplay = state.replay != null,
        canWatchLive = liveCard != null,
        canRemind = remindCard != null || remindEvent != null
    )

    val actionFocus = remember { GameAction.entries.associateWith { FocusRequester() } }
    val moreFocus = remember { FocusRequester() }
    // The header team the action row's Up lands on (BUG12): the first one with a Team page.
    val heroTeamFocus = remember { FocusRequester() }
    val tabFocus = remember { GameSection.entries.associateWith { FocusRequester() } }
    val bodyFocus = remember { FocusRequester() }
    // The first action, else More…: the header's first focus.
    val headerFirst = actions.firstOrNull()?.let(actionFocus::getValue) ?: moreFocus
    val selectedTab = section?.let(tabFocus::getValue)
    // The failure card (#97): its Try again is the header's Down and the first focus while it shows (review R2).
    val failureFocus = remember { FocusRequester() }
    val failed = state.showsFailure
    val failedNow by rememberUpdatedState(failed)
    // #461: whether anything on the page holds focus, and whether Try again did while the card showed.
    var pageHasFocus by remember { mutableStateOf(false) }
    var failureHadFocus by remember { mutableStateOf(false) }

    // Back from a clip or a Player card: focus returns to what opened it (a highlight, Watch all, a performer).
    // The key stays (the element keeps its requester); [returnPending] says to use it once.
    var returnKey by rememberSaveable { mutableStateOf<String?>(null) }
    var returnPending by rememberSaveable { mutableStateOf(false) }
    // Opened on a section ("Box score ›" from the player's panel, #145): its tab takes focus once it shows, so
    // ↓ reads it at once. The header holds focus until the summary has loaded.
    var sectionFocusPending by rememberSaveable { mutableStateOf(state.openedOnSection) }
    val returnFocus = remember { FocusRequester() }
    // A key pressed on the page: from then on focus moves only when the user moves it.
    var keyPressed by remember { mutableStateOf(false) }
    var firstFocusDone by remember { mutableStateOf(false) }
    // The first focus waits for the page to settle (the PRIMARY, live.19 F18: hidden mode focused More… because
    // Reveal result was not there yet). Until a key is pressed it follows the first action as the row fills in.
    LaunchedEffect(state.settled, headerFirst) {
        if (!state.settled || (firstFocusDone && keyPressed)) return@LaunchedEffect
        firstFocusDone = true
        withFrameNanos { }
        if (returnPending) {
            returnPending = false
            repeat(2) { withFrameNanos { } }
            // An element scrolled out of the list has no focus target: the header instead.
            if (runCatching { returnFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        // Opened on a section: its tab takes focus instead (below).
        if (state.openedOnSection && !sectionFocusPending) return@LaunchedEffect
        runCatching { (if (failedNow) failureFocus else headerFirst).requestFocus() }
    }
    // Try again worked: the card that held focus is gone, so the header takes it, as on a first load.
    var wasFailed by remember { mutableStateOf(false) }
    LaunchedEffect(failed) {
        if (failed) {
            wasFailed = true
            return@LaunchedEffect
        }
        if (!wasFailed) return@LaunchedEffect
        wasFailed = false
        // #461: only when focus was on the card that went away; elsewhere it stays where the user is.
        if (!SportsLivePageFocus.recoveryMovesFocus(failureHadFocus)) return@LaunchedEffect
        failureHadFocus = false
        withFrameNanos { }
        runCatching { headerFirst.requestFocus() }
    }
    LaunchedEffect(selectedTab, showsScore) {
        if (!sectionFocusPending) return@LaunchedEffect
        // Hidden scores have no tabs until Reveal, and Reveal's own focus rule wins then.
        if (!showsScore) {
            sectionFocusPending = false
            return@LaunchedEffect
        }
        val tab = selectedTab ?: return@LaunchedEffect
        sectionFocusPending = false
        repeat(2) { withFrameNanos { } }
        runCatching { tab.requestFocus() }
    }
    // Reveal goes away once pressed: focus moves to the new first action.
    var revealPressed by remember { mutableStateOf(false) }
    LaunchedEffect(showsScore, revealPressed) {
        if (!showsScore || !revealPressed) return@LaunchedEffect
        revealPressed = false
        withFrameNanos { }
        runCatching { headerFirst.requestFocus() }
    }

    var menuOpen by remember { mutableStateOf(false) }
    // BUG9: the sheet closed on this page (Back, or an entry that stays here): focus goes back to More…, which opened
    // it, never to whatever the window's focus search finds first (the Box score tab). Reveal moves it on itself.
    var menuWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            menuWasOpen = true
            return@LaunchedEffect
        }
        if (!menuWasOpen) return@LaunchedEffect
        menuWasOpen = false
        withFrameNanos { }
        if (!revealPressed) runCatching { moreFocus.requestFocus() }
    }
    val (awaySide, homeSide) = headerSides(state.summary, event)
    val (firstSide, secondSide) = inCardOrder(ScoreSide.AWAY, ScoreSide.HOME, state.homeFirst)
    fun sideOf(side: ScoreSide) = if (side == ScoreSide.HOME) homeSide else awaySide
    fun followedOf(side: ScoreSide) = if (side == ScoreSide.HOME) state.homeFollowed else state.awayFollowed

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Colors.Background)
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) keyPressed = true; false }
            .onFocusChanged { pageHasFocus = it.hasFocus }
            .padding(start = PAGE_SIDE, end = PAGE_SIDE, top = PAGE_TOP)
    ) {
        // A team with a page (#62): its header name and logo take focus, OK opens it (BUG12, Q9).
        fun teamOpener(side: ScoreSide): (() -> Unit)? = TeamPages.refOf(event, side)?.let { ref ->
            {
                SportsLiveTeamRequests.open(SportsLiveTeamRequest(ref, spoilerSafe = state.spoilerSafe || state.spoilerProtected))
                onOpenTeam()
            }
        }
        val firstTeam = teamOpener(firstSide)
        val secondTeam = teamOpener(secondSide)
        GameHero(
            state = state,
            event = event,
            first = sideOf(firstSide),
            second = sideOf(secondSide),
            onFirstTeam = firstTeam,
            onSecondTeam = secondTeam,
            teamFocus = heroTeamFocus,
            downFocus = headerFirst
        )
        Spacer(Modifier.height(10.dp))
        GameActionRow(
            actions = actions,
            actionFocus = actionFocus,
            moreFocus = moreFocus,
            // No tabs (scores hidden, or nothing to show): Down stays put; the failure card's Try again (review R2).
            downFocus = if (failed) failureFocus else selectedTab,
            reminded = remindCard?.let { reminders.isReminded(it) } ?: remindEvent?.let { reminders.isReminded(it) } ?: false,
            // A replay's or a saved game's page (#151): "Reveal result".
            revealResult = state.spoilerProtected || state.spoilerSafe,
            revealBehind = state.revealsBehindLive,
            onAction = { action ->
                when (action) {
                    GameAction.WATCH -> liveCard?.let { playViewModel.play(it) }
                    GameAction.REMIND -> remindCard?.let { remindersViewModel.toggle(it) } ?: remindEvent?.let { remindersViewModel.toggle(it) }
                    GameAction.REPLAY -> state.replay?.let { replay ->
                        viewModel.onReplayStarted(replay)
                        // As Results' and Replays' Watch replay: at once under ESPN's matchup, links named without the score.
                        if (replay.apiType == "series") {
                            // #240: a team folder's episodes, masked while this page hides the result.
                            sportsLiveOpenDetail(replay, hidden = state.hidesDetailOf(replay), open = onOpenDetail)
                        } else {
                            playViewModel.playReplay(
                                listOf(replay) + replay.alternates,
                                context.getString(R.string.sports_live_results_menu_title, event.away.catchUpName, event.home.catchUpName)
                            )
                        }
                    }
                    GameAction.REVEAL -> {
                        revealPressed = true
                        viewModel.reveal()
                    }
                }
            },
            onMore = { menuOpen = true },
            upFocus = if (TeamPages.refsOf(event, homeFirst = false).isNotEmpty()) heroTeamFocus else null
        )
        if (sections.isNotEmpty() && section != null) {
            Spacer(Modifier.height(18.dp))
            GameTabs(
                sections = sections,
                selected = section,
                tabFocus = tabFocus,
                upFocus = headerFirst,
                downFocus = bodyFocus,
                onSelect = viewModel::selectSection
            )
            Spacer(Modifier.height(8.dp))
        } else {
            Spacer(Modifier.height(24.dp))
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            GameBody(
                state = state,
                section = section,
                entryFocus = bodyFocus,
                upFocus = selectedTab ?: headerFirst,
                returnKey = returnKey,
                returnFocus = returnFocus,
                onPlayHighlights = { clips ->
                    SportsLiveHighlights.start(clips)?.let { clip ->
                        // One card: back on it; Watch all: back on the button.
                        returnKey = clips.singleOrNull()?.let { gameHighlightKey(it.id) } ?: GAME_ALL_HIGHLIGHTS_KEY
                        returnPending = true
                        onPlayHighlight(clip)
                    }
                },
                onOpenPlayer = { key, target ->
                    returnKey = key
                    returnPending = true
                    SportsLivePlayerCardRequests.open(
                        // The score already shows here (Show, or revealed): the card inherits it (BUG19).
                        SportsLivePlayerCardRequest(target, spoilerSafe = state.spoilerSafe || state.spoilerProtected, revealed = state.showsScore)
                    )
                    onOpenPlayerCard()
                },
                onOpenTeam = { ref ->
                    SportsLiveTeamRequests.open(SportsLiveTeamRequest(ref, spoilerSafe = state.spoilerSafe || state.spoilerProtected))
                    onOpenTeam()
                },
                onRetry = viewModel::retry,
                failureFocus = failureFocus,
                failureTakesFocus = SportsLivePageFocus.failureTakesFocus(pageHasFocus),
                onFailureFocused = { focused -> if (failedNow) failureHadFocus = focused },
                standingRanks = standingRanks
            )
        }
    }

    if (menuOpen) {
        val order = listOf(firstSide, secondSide)
        val names = order.map { sideOf(it).name }
        SportsLiveCardMenu(
            title = stringResource(R.string.sports_live_matchup, names[0], names[1]),
            sides = order.map { sideOf(it).name to followedOf(it) },
            onToggleFollow = { index -> order.getOrNull(index)?.let(viewModel::toggleFollow) },
            // #243: a replay's Details masked while this page hides the result; a game's card as the addon gives it.
            onDetails = (state.replay ?: state.card)?.let { item ->
                {
                    menuOpen = false
                    sportsLiveOpenDetail(item, hidden = state.hidesDetailOf(item), open = onOpenDetail)
                }
            },
            onDismiss = { menuOpen = false },
            onWatchWith = if (state.offersWatchWith) {
                {
                    menuOpen = false
                    val session = viewModel.watchWithSession()
                    if (session == null) {
                        SportsLiveToasts.show(SportsLiveToastKind.PROBLEM, context.getString(R.string.sports_live_dual_no_pair))
                    } else {
                        SportsLiveDualSessions.start(session)
                        onOpenDual()
                    }
                }
            } else null,
            followingLabel = true,
            // Watch later (no spoilers) and its undo, Reveal result, worded as on Results and Live Now (#151, F22):
            // a game under way or over whose score is not already behind Reveal for another reason.
            onWatchLater = if (state.settled && !state.spoilerSafe && event.individual == null && gameState != ScoreState.PRE) {
                {
                    menuOpen = false
                    if (state.spoilerProtected) {
                        revealPressed = true
                        viewModel.reveal()
                    } else {
                        viewModel.watchLater()
                        SportsLiveToasts.show(
                            SportsLiveToastKind.INFO,
                            context.getString(R.string.sports_live_watch_later_toast, context.getString(R.string.sports_live_matchup, names[0], names[1])),
                            context.getString(R.string.sports_live_watch_later_toast_line)
                        )
                    }
                }
            } else null,
            savedForLater = state.spoilerProtected,
            // A pro team with ESPN's id only (#62).
            teamPages = order.mapNotNull { side ->
                TeamPages.refOf(event, side)?.let { ref ->
                    sideOf(side).name to {
                        menuOpen = false
                        SportsLiveTeamRequests.open(SportsLiveTeamRequest(ref, spoilerSafe = state.spoilerSafe || state.spoilerProtected))
                        onOpenTeam()
                    }
                }
            },
            // TV QA: the one way to report on a remote with no Play/Pause or Info to hold.
            onReport = {
                menuOpen = false
                viewModel.reportProblem()
            }
        )
    }
}

/** One side of the header: from the summary when loaded, else from the event as opened. */
internal data class HeaderSide(val name: String, val logo: String?, val record: String?, val score: Int?, val rank: Int? = null) {
    /**
     * The record the header shows: none while the score is hidden (#184), as a record after the game tells how it
     * ended; before an [upcoming] game it gives nothing away (its Preview lists it too), so it stays.
     */
    fun shownRecord(showsScore: Boolean, upcoming: Boolean = false): String? = record.takeIf { showsScore || upcoming }
}

internal fun headerSides(summary: GameSummary?, event: ScoreSnapshot): Pair<HeaderSide, HeaderSide> {
    if (summary != null) {
        // The short name ("Celtics", as the design): the summary's, else the scoreboard's for the same side.
        fun side(team: GameTeam, listed: ScoreTeam) = HeaderSide(
            (team.shortDisplayName ?: listed.shortDisplayName ?: team.fullName).trim(),
            team.logo,
            team.record,
            team.score,
            // A ranked college team's "#3" (#137), from the summary, else the scoreboard.
            RankDisplay.rank(summary.league, team.rank ?: listed.rank)
        )
        return side(summary.away, event.away) to side(summary.home, event.home)
    }
    fun side(team: ScoreTeam) = HeaderSide(
        name = (team.shortDisplayName ?: team.displayName ?: team.name ?: team.abbreviation.orEmpty()).trim(),
        logo = team.logo,
        record = null,
        score = team.score,
        rank = RankDisplay.rank(event.league, team.rank)
    )
    return side(event.away) to side(event.home)
}

/** [away] and [home] in the order the page shows them: home first when [homeFirst] (N10). */
internal fun <T> inCardOrder(away: T, home: T, homeFirst: Boolean): Pair<T, T> = if (homeFirst) home to away else away to home

/**
 * The centred hero (board ①): each team a column (110 px logo, no circle; the short name at 40 px, shrinking to
 * 32 px and never wrapping, #145; the record, hidden with the score), and between them the 96 px score, the
 * status (28 px) and the venue (24 px).
 */
@Composable
private fun GameHero(
    state: SportsLiveGameUiState,
    event: ScoreSnapshot,
    first: HeaderSide,
    second: HeaderSide,
    /** Opens [first]'s Team page; null: no page, the team is plain text. */
    onFirstTeam: (() -> Unit)? = null,
    onSecondTeam: (() -> Unit)? = null,
    /** On the first team with a page (the action row's Up). */
    teamFocus: FocusRequester? = null,
    /** Where Down from a header team goes: the first action. */
    downFocus: FocusRequester? = null
) {
    val summary = state.summary
    val showsScore = state.showsScore
    val logos = rememberTeamLogoPair(first.logo, second.logo, px = HERO_LOGO_PX)
    val gameState = summary?.state ?: event.state
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.Top
    ) {
        val upcoming = gameState == ScoreState.PRE && state.showsUpcomingRecords
        HeroTeam(
            first, logos?.first, logos?.shown == true, showsScore, upcoming,
            onClick = onFirstTeam, focus = teamFocus.takeIf { onFirstTeam != null }, downFocus = downFocus
        )
        Column(
            modifier = Modifier.width(HERO_MIDDLE_WIDTH),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val firstScore = first.score
            val secondScore = second.score
            val played = gameState == ScoreState.IN || gameState == ScoreState.POST
            val scoreShown = showsScore && played && firstScore != null && secondScore != null
            // The final score on screen: its result is known, its replay leaves Your teams (live.20 1c).
            if (scoreShown && gameState == ScoreState.POST) LaunchedEffect(event.eventId) { com.nuvio.tv.core.sportslive.scores.ResultSeen.shared.finalScoreShown(event.eventId) }
            Box(modifier = Modifier.height(HERO_SCORE_HEIGHT), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        // Not known yet whether the score may show: nothing, rather than a flash of either.
                        !state.settled -> ""
                        // Before tip-off there is no score to hide: "vs" (#171).
                        !showsScore && played -> stringResource(R.string.sports_live_results_score_hidden)
                        !showsScore -> stringResource(R.string.sports_live_art_vs)
                        scoreShown -> stringResource(R.string.sports_live_details_sides, firstScore.toString(), secondScore.toString())
                        else -> stringResource(R.string.sports_live_art_vs)
                    },
                    style = SportsLiveTokens.style(if (scoreShown) SportsLiveTokens.Type.HeroScore else SportsLiveTokens.Type.StageScore)
                        .let { if (scoreShown) it.sportsLiveBold() else it.copy(fontWeight = FontWeight.Medium) },
                    color = if (scoreShown) Colors.TextPrimary else Colors.TextMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
            // live.29 step 7c: red only as the list shows it ([SportsLiveGameUiState.showsLive]).
            GameStatusLine(summary = summary, event = event, showsScore = showsScore, live = gameState == ScoreState.IN && state.showsLive)
        }
        HeroTeam(
            second, logos?.second, logos?.shown == true, showsScore, upcoming,
            onClick = onSecondTeam, focus = teamFocus.takeIf { onFirstTeam == null && onSecondTeam != null }, downFocus = downFocus
        )
    }
}

@Composable
private fun HeroTeam(
    side: HeaderSide,
    logo: Painter?,
    logoShown: Boolean,
    showRecord: Boolean,
    upcoming: Boolean,
    /** Opens the team's page (BUG12): the name and logo become one focusable block with the V2 ring. */
    onClick: (() -> Unit)? = null,
    focus: FocusRequester? = null,
    downFocus: FocusRequester? = null
) {
    if (onClick == null) {
        HeroTeamContent(side, logo, logoShown, showRecord, upcoming, Modifier.width(HERO_TEAM_WIDTH))
        return
    }
    SportsLivePageSurface(
        modifier = Modifier
            .width(HERO_TEAM_WIDTH)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .focusProperties {
                up = FocusRequester.Cancel
                downFocus?.let { down = it }
            },
        onClick = onClick,
        container = Colors.Background
    ) {
        HeroTeamContent(side, logo, logoShown, showRecord, upcoming, Modifier.fillMaxWidth().padding(vertical = 4.dp))
    }
}

@Composable
private fun HeroTeamContent(side: HeaderSide, logo: Painter?, logoShown: Boolean, showRecord: Boolean, upcoming: Boolean, modifier: Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // The logo's room stays, so both names sit on one line whether or not logos load (#130).
        Box(modifier = Modifier.height(HERO_LOGO), contentAlignment = Alignment.Center) {
            if (logo != null) TeamLogoSlot(painter = logo, shown = logoShown, size = HERO_LOGO)
        }
        Spacer(Modifier.height(6.dp))
        // One line, never broken mid-word ("Mammo/th", #145): a long name shrinks to 32 px, then is cut.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
            // A ranked college team (#137): a small muted "#3" before the name.
            side.rank?.let { rank ->
                Text(
                    text = RankDisplay.label(rank),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta).copy(fontFeatureSettings = "tnum"),
                    color = Colors.TextMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
            AutoResizeText(
                text = side.name,
                color = Colors.TextPrimary,
                style = SportsLiveTokens.style(HERO_NAME).sportsLiveBold(),
                minFontSize = HERO_NAME_MIN,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        // The record after the game would tell how it ended: hidden with the score.
        side.shownRecord(showRecord, upcoming)?.let { record ->
            Text(
                // "8–5", with the en dash the Preview and the Team page use.
                record.replace('-', '–'),
                style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta).copy(fontFeatureSettings = "tnum"),
                color = Colors.TextMuted,
                maxLines = 1
            )
        }
    }
}

/** "Final · Sat 15 Nov" over "TD Garden", the live clock in red, or the local kickoff. The ending hides with the score. */
@Composable
private fun GameStatusLine(summary: GameSummary?, event: ScoreSnapshot, showsScore: Boolean, live: Boolean) {
    val separator = stringResource(R.string.sports_live_game_info_separator)
    val finalNote = stringResource(R.string.sports_live_chip_final_note)
    val postponed = stringResource(R.string.sports_live_chip_postponed)
    val chipStrings = rememberScoreChipStrings()
    val state = summary?.state ?: event.state
    val clock = summary?.clockText ?: event.clockText
    val startMs = summary?.startMs ?: event.startMs
    val locale = Locale.getDefault()
    val date = remember(startMs, state, locale) {
        startMs?.let { start ->
            val zoned = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())
            val day = gameDayText(start, locale = locale)
            if (state == ScoreState.PRE) day + " " + DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(zoned) else day
        }
    }
    val status = when {
        // G12 (#468): postponed, cancelled, suspended: its word whatever the Scores setting (it carries no score).
        state == ScoreState.OFF -> chipStrings.offWord(clock, postponed)
        !showsScore -> null
        state == ScoreState.IN -> clock
        state == ScoreState.POST -> clock ?: finalNote
        else -> null
    }
    val style = SportsLiveTokens.style(STATUS_STYLE)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (status != null && live) {
            SportsLiveLiveDot()
            Text(status, style = style, color = Colors.LiveText, maxLines = 1)
        }
        val rest = listOfNotNull(status.takeUnless { live }, date)
        if (rest.isNotEmpty()) {
            Text(
                text = (if (status != null && live) separator else "") + rest.joinToString(separator),
                style = style,
                color = Colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    // The venue on a line of its own, so a long one never pushes the status out of the middle column.
    summary?.venue?.let { venue ->
        Text(
            text = venue,
            style = SportsLiveTokens.style(SportsLiveTokens.Type.Control),
            color = Colors.TextMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Board ②: the PRIMARY, the other actions as SECONDARY buttons, then More…; centred under the hero. */
@Composable
private fun GameActionRow(
    actions: List<GameAction>,
    actionFocus: Map<GameAction, FocusRequester>,
    moreFocus: FocusRequester,
    downFocus: FocusRequester?,
    reminded: Boolean,
    onAction: (GameAction) -> Unit,
    onMore: () -> Unit,
    revealResult: Boolean = false,
    /** #1049: scores hold because the viewer is behind live: Reveal says so. */
    revealBehind: Boolean = false,
    /** Up from the row: a header team with a Team page (BUG12); null stays put. */
    upFocus: FocusRequester? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.ButtonGap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        fun Modifier.leaves(): Modifier = focusProperties { down = downFocus ?: FocusRequester.Cancel; up = upFocus ?: FocusRequester.Cancel }
        actions.forEachIndexed { index, action ->
            val primary = index == 0
            SportsLiveButton(
                onClick = { onAction(action) },
                role = if (primary) SportsLiveButtonRole.PRIMARY else SportsLiveButtonRole.SECONDARY,
                modifier = Modifier
                    .then(if (primary) Modifier.widthIn(min = SportsLiveTokens.Size.ButtonMinWidth) else Modifier)
                    .focusRequester(actionFocus.getValue(action))
                    .leaves()
            ) {
                val icon = when (action) {
                    GameAction.WATCH, GameAction.REPLAY -> Icons.Rounded.PlayArrow
                    GameAction.REMIND -> if (reminded) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications
                    GameAction.REVEAL -> null
                }
                if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = stringResource(
                        when (action) {
                            GameAction.WATCH -> R.string.sports_live_watch
                            GameAction.REMIND -> if (reminded) R.string.sports_live_cancel_reminder else R.string.sports_live_remind_me
                            GameAction.REPLAY -> R.string.sports_live_game_watch_replay
                            GameAction.REVEAL -> when {
                                revealBehind -> R.string.sports_live_game_reveal_behind
                                revealResult -> R.string.sports_live_game_reveal_result
                                else -> R.string.sports_live_game_reveal
                            }
                        }
                    ),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Button),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        SportsLiveButton(onClick = onMore, modifier = Modifier.focusRequester(moreFocus).leaves()) {
            Text(stringResource(R.string.sports_live_more), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button), maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Board ③: the text tabs. A tab selects on focus; ← → step through the tabs ([gameTabKey]) and stop at the ends.
 * Coming in from above or below always lands on the selected tab, so passing through never switches section.
 */
@Composable
private fun GameTabs(
    sections: List<GameSection>,
    selected: GameSection,
    tabFocus: Map<GameSection, FocusRequester>,
    upFocus: FocusRequester,
    downFocus: FocusRequester,
    onSelect: (GameSection) -> Unit
) {
    val current by rememberUpdatedState(selected)
    Row(
        modifier = Modifier
            .focusProperties { onEnter = { tabFocus.getValue(current).requestFocus() } }
            .focusGroup()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                when (val result = gameTabKey(sections, current, native.keyCode)) {
                    GameTabKey.Pass -> false
                    GameTabKey.Stay -> true
                    is GameTabKey.Move -> {
                        if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                            onSelect(result.section)
                            runCatching { tabFocus.getValue(result.section).requestFocus() }
                        }
                        true
                    }
                }
            },
        horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.TabGap)
    ) {
        sections.forEach { section ->
            SportsLiveTextTab(
                label = stringResource(section.labelRes()),
                selected = section == selected,
                onFocused = { onSelect(section) },
                onClick = { onSelect(section) },
                modifier = Modifier
                    .focusRequester(tabFocus.getValue(section))
                    .focusProperties {
                        up = upFocus
                        down = downFocus
                    }
            )
        }
    }
}

private fun GameSection.labelRes(): Int = when (this) {
    GameSection.PREVIEW -> R.string.sports_live_game_section_preview
    GameSection.GAME -> R.string.sports_live_game_section_game
    GameSection.BOX_SCORE -> R.string.sports_live_game_section_box_score
    GameSection.STANDINGS -> R.string.sports_live_game_section_standings
    GameSection.HIGHLIGHTS -> R.string.sports_live_game_section_highlights
}

/** The 40 px short name; it shrinks to [HERO_NAME_MIN] (32 px) before it is cut, never wrapped. */
private val HERO_NAME = SportsLiveTokens.Type.RowName.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
private val HERO_NAME_MIN = 16.sp
/** Status: 28 px. */
private val STATUS_STYLE = SportsLiveTokens.Type.Meta.copy(fontSize = 14.sp, lineHeight = 18.sp)
/** Logos: 110 px, decoded at 220. */
private val HERO_LOGO = 55.dp
private const val HERO_LOGO_PX = 220
/** The board's team centres sit 540 px either side of the score. */
private val HERO_TEAM_WIDTH = 240.dp
private val HERO_MIDDLE_WIDTH = 300.dp
private val HERO_SCORE_HEIGHT = 56.dp
