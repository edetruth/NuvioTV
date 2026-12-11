package com.nuvio.tv.ui.screens.sportslive

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.scores.PlayerCardTarget
import com.nuvio.tv.core.sportslive.scores.PlayerCards
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamLeader
import com.nuvio.tv.core.sportslive.scores.TeamOutcome
import com.nuvio.tv.core.sportslive.scores.TeamPages
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButton
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveButtonRole
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens.Colors
import com.nuvio.tv.ui.util.dpadRepeatThrottle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The Team page (#62; V2 #134, `TeamPage-PlayerCard.dc.html`): a header with no card (logo, league, name, one
 * line of record · standing · streak · home, and Follow as the PRIMARY: ★ Following turns it SECONDARY), then
 * rows, not tiles: Next games (OK: Watch when live, else Remind me / Cancel reminder, #44) and Last 5 (OK opens
 * the Game page; the Replay pill on a strict replay match) on the left, Leaders on the right (the name is the
 * headline; OK opens the Player card). Every row takes focus, so ↓ always scrolls. Scores: Show = all; Hide until
 * focused = a last result shows once its row held focus for 1 s after a key press in the list, as on Results (#538);
 * Off = nothing loads or shows until Reveal
 * (decision 5). Back returns, and focus comes back to the row that opened a page.
 */
@Composable
fun SportsLiveTeamScreen(
    viewModel: SportsLiveTeamViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    remindersViewModel: SportsLiveRemindersViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onPlay: (SportsLiveItem, Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    /** Opens the Game page on the request just put in [SportsLiveGameRequests]. */
    onOpenGame: () -> Unit,
    /** Opens the Player card just put in [SportsLivePlayerCardRequests] (#63). */
    onOpenPlayerCard: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recentRevealed by viewModel.recentRevealed.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    val team = state.team
    if (team == null) {
        LaunchedEffect(Unit) { currentOnBack() }
        return
    }
    BackHandler { currentOnBack() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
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
    val reminders by remindersViewModel.state.collectAsStateWithLifecycle()
    // live.29 step 7c (#524): under the ESPN-first list a next game with a card the truth pass judges reads the lists' red
    // (the Game page's rule, [gamePageTruthStatus]); null under the classic list.
    val truthViewModel: SportsLiveTruthViewModel = hiltViewModel()
    val truthSnapshot by truthViewModel.truth.collectAsStateWithLifecycle()
    val truthNow = remember(truthSnapshot) { truthSnapshot?.let { truthViewModel.at(it, System.currentTimeMillis()) } }

    val headerFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    // Back from a Game page or a Player card: focus returns to the row that opened it.
    var returnKey by rememberSaveable { mutableStateOf<String?>(null) }
    var returnPending by rememberSaveable { mutableStateOf(false) }
    val returnFocus = remember { FocusRequester() }
    // The failure card (#97): its Try again is the header's Down and the first focus while it shows (review R2).
    val failureFocus = remember { FocusRequester() }
    val failed = state.status == GameLoadStatus.FAILED
    val failedNow by rememberUpdatedState(failed)
    val offRevealNow by rememberUpdatedState(state.offReveal)
    var headerHasFocus by remember { mutableStateOf(false) }
    // #461: whether anything on the page holds focus, and whether Try again did while the card showed.
    var pageHasFocus by remember { mutableStateOf(false) }
    var failureHadFocus by remember { mutableStateOf(false) }
    // First focus: Reveal under Off, else Follow. A Reveal goes away once pressed: focus moves to Follow.
    // Keyed on offReveal too: the Scores mode can arrive after the first frames, inserting Reveal (review F5).
    LaunchedEffect(state.revealed, state.offReveal) {
        repeat(2) { withFrameNanos { } }
        if (returnPending) {
            returnPending = false
            withFrameNanos { }
            if (runCatching { returnFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        requestFirstFocus(failureFocus, bodyFocus, headerFocus, failedNow, state.hasGames, offRevealNow)
    }
    // The page opened before its games arrived (focus waited on the header): content takes it once they are here, unless
    // the user moved on (#561). Only the first arrival.
    var movedToBody by remember { mutableStateOf(false) }
    LaunchedEffect(state.hasGames) {
        if (!state.hasGames || movedToBody) return@LaunchedEffect
        if (!headerHasFocus || returnPending || offRevealNow) return@LaunchedEffect
        movedToBody = true
        withFrameNanos { }
        runCatching { bodyFocus.requestFocus() }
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
        requestFirstFocus(failureFocus, bodyFocus, headerFocus, false, state.hasGames, offRevealNow)
    }
    fun Modifier.returning(key: String): Modifier = if (key == returnKey) focusRequester(returnFocus) else this
    fun opening(key: String) {
        returnKey = key
        returnPending = true
    }

    val data = state.data
    val waiting = state.status == GameLoadStatus.WAITING_REVEAL
    // #538: Results' key-press guard. A Last 5 row focused by itself (the page opening on it, focus coming back from a
    // Game page) never starts its reveal; only after a key press in the list does a newly focused row count.
    val revealGuard = remember { ResultsRevealGuard() }
    // The Last 5 row holding focus, if any: a key press that arms the guard starts its reveal (#538 F3).
    var focusedRecent by remember { mutableStateOf<String?>(null) }
    fun openGame(event: ScoreSnapshot, card: SportsLiveItem? = null, revealed: Boolean = state.showsResults) {
        // #538 F1: a reveal pending on the row being opened never lands during the exit fade (Back would show it).
        revealGuard.onLeave()
        viewModel.onRecentFocus(null)
        opening(teamGameKey(event.eventId))
        SportsLiveGameRequests.open(teamGameRequest(event, state, card, revealed))
        onOpenGame()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged { pageHasFocus = it.hasFocus }
            .background(Colors.Background)
            .padding(start = PAGE_SIDE, end = PAGE_SIDE, top = PAGE_TOP)
    ) {
        TeamHeader(
            state = state,
            modifier = Modifier.onFocusChanged { headerHasFocus = it.hasFocus },
            firstFocus = headerFocus,
            downFocus = if (state.hasGames) bodyFocus else if (failed) failureFocus else null,
            onReveal = viewModel::reveal,
            onToggleFollow = viewModel::toggleFollow
        )
        Spacer(Modifier.height(20.dp))
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                waiting -> SportsLivePageMessage(stringResource(R.string.sports_live_team_hidden_off))
                state.status == GameLoadStatus.FAILED ->
                    SportsLivePageFailure(
                        stringResource(R.string.sports_live_team_failed_title), state.retrying, viewModel::retry, focus = failureFocus,
                        takeFocus = SportsLivePageFocus.failureTakesFocus(pageHasFocus),
                        onFocused = { focused -> if (failedNow) failureHadFocus = focused }
                    )
                data == null -> SportsLiveRowsSkeleton()
                // Scrolling only when a row nears an edge, so the list opens at its top with its heading showing (the TV
                // default pivot would scroll a row returned to from a Game page up to a third of the height).
                else -> SportsLiveKeepFromEdge(margin = TEAM_EDGE_KEEP) { Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    val listModifier = Modifier.weight(1f).fillMaxSize().dpadRepeatThrottle()
                    val rowsPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp)
                    // As on Results, the guard's key handler sits before dpadRepeatThrottle, which takes every held
                    // repeat (#538 F2: a held Down from the header must still arm it).
                    val gamesModifier = Modifier.weight(1f).fillMaxSize()
                        .onFocusChanged { focus ->
                            if (!focus.hasFocus) {
                                revealGuard.onLeave()
                                focusedRecent = null
                                viewModel.onRecentFocus(null)
                            }
                        }
                        // A key pressed in the list arms the reveal (before focus moves on).
                        .onPreviewKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                                teamListKeyDown(revealGuard, focusedRecent, native.keyCode) { viewModel.onRecentFocus(it) }
                            }
                            false
                        }
                        .dpadRepeatThrottle()
                    LazyColumn(modifier = gamesModifier, verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap), contentPadding = rowsPadding) {
                        // The first row of the left column takes the header's Down.
                        var firstTaken = false
                        fun first(): Modifier = if (firstTaken) Modifier else Modifier.focusRequester(bodyFocus).also { firstTaken = true }
                        if (state.stale) item(key = "stale", contentType = SportsLiveLazyType.NOTE) { SportsLivePageMessage(stringResource(R.string.sports_live_team_stale)) }
                        item(key = "next_title", contentType = SportsLiveLazyType.HEADER) { TeamHeading(stringResource(R.string.sports_live_team_next)) }
                        if (data.upcoming.isEmpty()) {
                            item(key = "no_games", contentType = SportsLiveLazyType.NOTE) { SportsLivePageMessage(stringResource(R.string.sports_live_team_no_games)) }
                        }
                        data.upcoming.distinctBy { it.eventId }.forEach { event ->
                            // A next game has no result: focus on it stops a Last 5 row's pending reveal.
                            val modifier = first().returning(teamGameKey(event.eventId))
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        focusedRecent = null
                                        viewModel.onRecentFocus(null)
                                    }
                                }
                            item(key = "n|${event.eventId}", contentType = SportsLiveLazyType.ROW) {
                                val card = state.cards[event.eventId]
                                NextGameRow(
                                    event = event,
                                    teamId = team.teamId,
                                    card = card,
                                    truthStatus = truthNow?.let { gamePageTruthStatus(card, event, it, System.currentTimeMillis()) },
                                    reminders = reminders,
                                    modifier = modifier,
                                    onClick = {
                                        when (upcomingAction(event, card, System.currentTimeMillis())) {
                                            UpcomingAction.WATCH -> card?.let { playViewModel.play(it) }
                                            // A card's reminder, else the ESPN game's own (matched by its sides at kickoff).
                                            UpcomingAction.REMIND -> if (card != null) remindersViewModel.toggle(card) else remindersViewModel.toggle(event)
                                            UpcomingAction.GAME_PAGE -> openGame(event, card)
                                        }
                                    }
                                )
                            }
                        }
                        item(key = "last_title", contentType = SportsLiveLazyType.HEADER) { TeamHeading(stringResource(R.string.sports_live_team_last, TeamPages.RECENT)) }
                        if (data.recent.isEmpty()) {
                            item(key = "no_results", contentType = SportsLiveLazyType.NOTE) { SportsLivePageMessage(stringResource(R.string.sports_live_team_no_results)) }
                        }
                        data.recent.distinctBy { it.eventId }.forEach { event ->
                            val modifier = first().returning(teamGameKey(event.eventId))
                            item(key = "r|${event.eventId}", contentType = SportsLiveLazyType.ROW) {
                                val shown = state.showsResult(event, recentRevealed)
                                RecentRow(
                                    event = event,
                                    teamId = team.teamId,
                                    showsResult = shown,
                                    hasReplay = event.eventId in state.replays,
                                    pillRoom = data.recent.any { it.eventId in state.replays },
                                    modifier = modifier,
                                    onFocus = {
                                        focusedRecent = event.eventId
                                        viewModel.onRecentFocus(revealGuard.focusTarget(event.eventId))
                                    },
                                    // The Game page opens revealed exactly when the row shows its result.
                                    onClick = { openGame(event, revealed = shown) }
                                )
                            }
                        }
                    }
                    if (data.leaders.isNotEmpty()) {
                        LazyColumn(modifier = listModifier, verticalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.RowGap), contentPadding = rowsPadding) {
                            item(key = "leaders_title", contentType = SportsLiveLazyType.HEADER) { TeamHeading(stringResource(R.string.sports_live_team_leaders)) }
                            val leaderKeys = data.leaders.uniqueLazyKeys { it.category }
                            itemsIndexed(data.leaders, key = { index, _ -> leaderKeys[index] }, contentType = { _, _ -> SportsLiveLazyType.ROW }) { _, leader ->
                                val target = PlayerCards.targetFor(leader, team)
                                LeaderRow(
                                    leader = leader,
                                    modifier = Modifier.returning(teamLeaderKey(leader.category)),
                                    onClick = target?.let { open ->
                                        {
                                            opening(teamLeaderKey(leader.category))
                                            SportsLivePlayerCardRequests.open(teamPlayerCardRequest(open, state))
                                            onOpenPlayerCard()
                                        }
                                    }
                                )
                            }
                        }
                    }
                } }
            }
        }
    }
}

/**
 * The Game page a Team page row opens. A game with no score to reveal yet (not started) opened from a page that hides
 * a protected result is spoiler-safe too, so its records and places stay hidden as on the page it came from (#914,
 * as [teamPlayerCardRequest]); a game under way or over keeps the page's own flag.
 */
internal fun teamGameRequest(event: ScoreSnapshot, state: SportsLiveTeamUiState, card: SportsLiveItem?, revealed: Boolean): SportsLiveGameRequest =
    SportsLiveGameRequest(
        event = event,
        replay = state.replays[event.eventId],
        revealed = revealed,
        homeFirst = false,
        spoilerSafe = state.spoilerSafe || (state.hasProtectedResult && !event.hasScoreToReveal),
        card = card
    )

/**
 * The Player card a Team page leader opens. The page's results already show (Show, or revealed) and none is
 * protected: the card inherits it (as BUG19). One of the last results protected (G6): the card is spoiler-safe,
 * so its last games stay behind Reveal even under Scores Show, as from a protected Game page.
 */
internal fun teamPlayerCardRequest(target: PlayerCardTarget, state: SportsLiveTeamUiState): SportsLivePlayerCardRequest {
    val anyProtected = state.hasProtectedResult
    return SportsLivePlayerCardRequest(target, spoilerSafe = anyProtected || state.spoilerSafe, revealed = state.showsResults && !anyProtected)
}

/** Under Off, or a spoiler-safe page not yet revealed: Reveal is the header's PRIMARY action. */
internal val SportsLiveTeamUiState.offReveal: Boolean get() = (mode == ScoresMode.OFF || spoilerSafe) && !revealed

/** A game row exists, so the body's first-row focus target is attached (an off-season team has none, review F2). */
internal val SportsLiveTeamUiState.hasGames: Boolean get() = data?.let { it.upcoming.isNotEmpty() || it.recent.isNotEmpty() } == true

internal enum class TeamFirstFocus { FAILURE, REVEAL, BODY, HEADER }

/**
 * Where a Team page opens focus (#561). On content, as the Player card does and leading TV apps do: the first game row,
 * so a reflex OK never follows the team (Follow changes Results, alerts and spoiler protection). Reveal keeps it under
 * Off (the Player card's rule: it is what the page asks for); the failure card keeps it while shown. While the games
 * load, the header holds focus and [BODY] takes it on arrival.
 */
internal fun teamFirstFocus(failed: Boolean, hasGames: Boolean, offReveal: Boolean): TeamFirstFocus = when {
    failed -> TeamFirstFocus.FAILURE
    offReveal -> TeamFirstFocus.REVEAL
    hasGames -> TeamFirstFocus.BODY
    else -> TeamFirstFocus.HEADER
}

/** The first focus per [teamFirstFocus]; the header when the target is not attached after all. */
private fun requestFirstFocus(
    failure: FocusRequester, body: FocusRequester, header: FocusRequester, failed: Boolean, hasGames: Boolean, offReveal: Boolean
) {
    val first = teamFirstFocusRequester(teamFirstFocus(failed, hasGames, offReveal), failure, body, header)
    if (runCatching { first.requestFocus() }.isFailure && first !== header) runCatching { header.requestFocus() }
}

private fun teamFirstFocusRequester(target: TeamFirstFocus, failure: FocusRequester, body: FocusRequester, header: FocusRequester) = when (target) {
    TeamFirstFocus.FAILURE -> failure
    TeamFirstFocus.BODY -> body
    TeamFirstFocus.REVEAL, TeamFirstFocus.HEADER -> header
}

private fun teamGameKey(eventId: String) = "g|$eventId"
private fun teamLeaderKey(category: String) = "l|$category"

/** What OK on a next game does: Watch a live game with a card, toggle the reminder of an upcoming one, else its Game page. */
internal enum class UpcomingAction { WATCH, REMIND, GAME_PAGE }

internal fun upcomingAction(event: ScoreSnapshot, card: SportsLiveItem?, nowMs: Long): UpcomingAction = when {
    event.state == ScoreState.IN || card?.isLive == true -> if (card != null) UpcomingAction.WATCH else UpcomingAction.GAME_PAGE
    card != null -> if (GameReminders.canRemind(card, nowMs)) UpcomingAction.REMIND else UpcomingAction.GAME_PAGE
    // No card plays it yet: the ESPN game itself is reminded, and matched by its sides at kickoff.
    GameReminders.canRemind(event, nowMs) -> UpcomingAction.REMIND
    else -> UpcomingAction.GAME_PAGE
}

/**
 * Board ①: the logo (140 px), "NFL" in 22 px caps, the 52 px name, one 28 px line (record · standing · streak ·
 * home); Follow is the PRIMARY and stays visible (decision 1); ★ Following is SECONDARY with a gold star. Under
 * Off, Reveal is the PRIMARY and Follow sits beside it.
 */
@Composable
private fun TeamHeader(
    state: SportsLiveTeamUiState,
    modifier: Modifier,
    firstFocus: FocusRequester,
    downFocus: FocusRequester?,
    onReveal: () -> Unit,
    onToggleFollow: () -> Unit
) {
    val team = state.team ?: return
    val header = state.data?.header
    val name = header?.name ?: team.name
    val separator = stringResource(R.string.sports_live_game_info_separator)
    // #600: while the mini player's "Playing" chip is on (top right, taller when focused or at a large font), the header starts
    // below it, with or without a logo; no clearance when nothing plays.
    val miniPlaying by com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers.controller.state.collectAsStateWithLifecycle()
    val chipClear = if (miniPlaying is com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState.Playing) 40.dp else 0.dp
    Row(modifier = modifier.fillMaxWidth().padding(top = chipClear), verticalAlignment = Alignment.CenterVertically) {
        // The logo when the team has one, else nothing (#130): the name block moves left.
        rememberTeamLogo(header?.logo ?: team.team.logo, px = 280)?.let {
            TeamLogoSlot(it.painter, it.shown, TEAM_LOGO)
            Spacer(Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            team.event.leagueName?.takeIf { it.isNotBlank() }?.let { SportsLivePageHeading(it, color = Colors.TextMuted) }
            Text(
                text = name,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.PageTitle).sportsLiveBold(),
                color = Colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Not while a last result is protected (G5): the streak or record would tell it.
            if (header != null && state.showsRecordLine) {
                val streak = header.streak?.let { value ->
                    if (value > 0) stringResource(R.string.sports_live_team_streak_won, value)
                    else stringResource(R.string.sports_live_team_streak_lost, -value)
                }
                val home = header.homeRecord?.let { stringResource(R.string.sports_live_team_home_record, it) }
                val line = listOfNotNull(header.record, header.standing, streak, home)
                if (line.isNotEmpty()) {
                    Text(
                        line.joinToString(separator),
                        style = SportsLiveTokens.style(HEADER_LINE),
                        color = Colors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(SportsLiveTokens.Size.ButtonGap), verticalAlignment = Alignment.CenterVertically) {
            val offReveal = state.offReveal
            val leaves = Modifier.focusProperties { down = downFocus ?: FocusRequester.Cancel }
            if (offReveal) {
                SportsLiveButton(onClick = onReveal, role = SportsLiveButtonRole.PRIMARY, modifier = Modifier.focusRequester(firstFocus).then(leaves)) {
                    Text(stringResource(R.string.sports_live_team_reveal_all), style = SportsLiveTokens.style(SportsLiveTokens.Type.Button), maxLines = 1, softWrap = false)
                }
            }
            SportsLiveButton(
                onClick = onToggleFollow,
                role = if (state.followed || offReveal) SportsLiveButtonRole.SECONDARY else SportsLiveButtonRole.PRIMARY,
                modifier = Modifier
                    .widthIn(min = SportsLiveTokens.Size.ButtonMinWidth)
                    .then(if (offReveal) Modifier else Modifier.focusRequester(firstFocus))
                    .then(leaves)
            ) {
                Icon(
                    imageVector = if (state.followed) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = null,
                    tint = if (state.followed) Colors.FollowedGold else LocalContentColor.current,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(if (state.followed) R.string.sports_live_team_following else R.string.sports_live_team_follow),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Button),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun TeamHeading(text: String) {
    SportsLivePageHeading(text, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

/** "vs Pacers" / "@ Celtics" with the opponent's logo; the slot keeps its room so names line up row to row. */
@Composable
private fun OpponentName(event: ScoreSnapshot, teamId: String, modifier: Modifier = Modifier) {
    val opponent = TeamPages.opponentOf(event, teamId)
    val name = opponent.shortDisplayName ?: opponent.displayName ?: opponent.abbreviation.orEmpty()
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(ROW_LOGO), contentAlignment = Alignment.Center) {
            rememberTeamLogo(opponent.logo, px = 64)?.let { TeamLogoSlot(it.painter, it.shown, ROW_LOGO) }
        }
        Text(
            text = stringResource(if (TeamPages.isAway(event, teamId)) R.string.sports_live_team_at else R.string.sports_live_team_vs, name),
            style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName).sportsLiveBold(),
            color = Colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** "Sun 29 Nov", and the local "3:05 PM" when the start time is known. */
@Composable
private fun dayAndTime(event: ScoreSnapshot): Pair<String?, String?> {
    val locale = Locale.getDefault()
    return remember(event.startMs, event.timeValid, locale) {
        val zoned = event.startMs?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) } ?: return@remember null to null
        DateTimeFormatter.ofPattern("EEE d MMM", locale).format(zoned) to
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(zoned).takeIf { event.timeValid }
    }
}

/** Board ②: a next game, 96 px: the date and time, the opponent, and what OK does (Watch, or the reminder bell). */
@Composable
private fun NextGameRow(
    event: ScoreSnapshot,
    teamId: String,
    card: SportsLiveItem?,
    /** live.29 step 7c: the card's truth status (ESPN-first list), the lists' red; null: the team feed's own state. */
    truthStatus: com.nuvio.tv.core.sportslive.GameStatus?,
    reminders: RemindersState,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val live = com.nuvio.tv.core.sportslive.GameStatus.redWithTruth(event.state, truthStatus)
    SportsLivePageRow(height = NEXT_ROW, modifier = modifier, onClick = onClick, container = if (live) Colors.LiveRow else Colors.Row) {
        Column(modifier = Modifier.width(DATE_COLUMN)) {
            if (live) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    SportsLiveLiveDot()
                    Text(stringResource(R.string.sports_live_team_live), style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta), color = Colors.LiveText, maxLines = 1)
                }
            } else {
                val (day, time) = dayAndTime(event)
                day?.let { Text(it, style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta), color = Colors.TextPrimary, maxLines = 1) }
                time?.let { Text(it, style = SportsLiveTokens.style(SportsLiveTokens.Type.Tag), color = Colors.TextMuted, maxLines = 1) }
            }
        }
        OpponentName(event, teamId, Modifier.weight(1f))
        when (upcomingAction(event, card, System.currentTimeMillis())) {
            UpcomingAction.WATCH -> RowAction(Icons.Rounded.PlayArrow, stringResource(R.string.sports_live_watch), Colors.TextPrimary, Colors.TextPrimary)
            UpcomingAction.REMIND -> {
                val reminded = if (card != null) reminders.isReminded(card) else reminders.isReminded(event)
                // The bell is blue once set: blue means "you set this", never live (red) or followed (gold).
                if (reminded) {
                    RowAction(Icons.Rounded.NotificationsActive, stringResource(R.string.sports_live_team_reminder_set), Colors.WhyTagBlue, Colors.WhyTagText)
                } else {
                    RowAction(Icons.Rounded.Notifications, stringResource(R.string.sports_live_remind_me), Colors.TextMuted, Colors.TextMuted)
                }
            }
            UpcomingAction.GAME_PAGE -> Unit
        }
    }
}

@Composable
private fun RowAction(icon: ImageVector, text: String, tint: Color, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(text, style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta), color = color, maxLines = 1)
    }
}

/**
 * Board ②: a last result, 72 px: the date, the opponent, "W 31–13" (a win in bold white) and the Replay pill.
 * [showsResult]: [SportsLiveTeamUiState.showsResult] (under Hide until focused, once the row's focus reveal landed, #538).
 */
@Composable
private fun RecentRow(
    event: ScoreSnapshot,
    teamId: String,
    showsResult: Boolean,
    hasReplay: Boolean,
    pillRoom: Boolean,
    modifier: Modifier,
    /** The row took focus: it may start its reveal. */
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    SportsLivePageRow(
        height = RECENT_ROW,
        modifier = modifier.onFocusChanged { if (it.isFocused) onFocus() },
        onClick = onClick
    ) {
        Text(
            dayAndTime(event).first.orEmpty(),
            style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
            color = Colors.TextSecondary,
            maxLines = 1,
            modifier = Modifier.width(DATE_COLUMN)
        )
        OpponentName(event, teamId, Modifier.weight(1f))
        val result = TeamPages.resultOf(event, teamId)
        val shown = showsResult && result != null
        val win = shown && result?.outcome == TeamOutcome.WIN
        Text(
            text = if (shown && result != null) {
                val letter = stringResource(
                    when (result.outcome) {
                        TeamOutcome.WIN -> R.string.sports_live_team_win
                        TeamOutcome.LOSS -> R.string.sports_live_team_loss
                        TeamOutcome.DRAW -> R.string.sports_live_team_draw
                    }
                )
                stringResource(R.string.sports_live_team_result, letter, result.teamScore, result.opponentScore) +
                    result.note?.let { " $it" }.orEmpty()
            } else {
                stringResource(R.string.sports_live_results_score_hidden)
            },
            // Hidden: the quieter 26 px, so "Score hidden" fits the result column.
            style = SportsLiveTokens.style(if (shown) SportsLiveTokens.Type.RowName else SportsLiveTokens.Type.Meta)
                .copy(fontFeatureSettings = "tnum").let { if (win) it.sportsLiveBold() else it },
            color = when {
                !shown -> Colors.TextMuted
                win -> Colors.TextPrimary
                else -> Colors.TextSecondary
            },
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.widthIn(min = RESULT_COLUMN)
        )
        // The pill's room is kept only while some row of the list has a replay, so results line up then; else the
        // opponent's name takes it (#561: names were cut with the column empty).
        if (pillRoom) {
            Box(modifier = Modifier.widthIn(min = pillColumnWidth(LocalDensity.current.fontScale)), contentAlignment = Alignment.CenterEnd) {
                if (hasReplay) SportsLiveReplayPill()
            }
        }
    }
}

/** Board ③: a leader, the name the 30 px headline over a 24 px "Passing · 2,330 yds" line; OK opens the Player card. */
@Composable
private fun LeaderRow(leader: TeamLeader, modifier: Modifier, onClick: (() -> Unit)?) {
    val separator = stringResource(R.string.sports_live_game_info_separator)
    SportsLivePageRow(height = LEADER_ROW, modifier = modifier, onClick = onClick ?: {}) {
        Text(
            leader.position.orEmpty(),
            style = SportsLiveTokens.style(SportsLiveTokens.Type.Tag),
            color = Colors.TextMuted,
            maxLines = 1,
            modifier = Modifier.width(POSITION_COLUMN)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                leader.player,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.RowName).sportsLiveBold(),
                color = Colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(leader.category, leader.value).joinToString(separator),
                style = SportsLiveTokens.style(LEADER_STAT),
                color = Colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The header's one line: 28 px. */
private val HEADER_LINE = SportsLiveTokens.Type.Meta.copy(fontSize = 14.sp, lineHeight = 18.sp)
/** A leader's stat line: 24 px. */
private val LEADER_STAT = SportsLiveTokens.Type.Control.copy(fontWeight = FontWeight.Normal)
private val TEAM_LOGO = 70.dp
/**
 * Whether a key pressed in the Team page's games list may start the focused Last 5 row's reveal as it arms the guard
 * (#538 F3): the D-pad moves only. OK opens the row (the Game page carries the reveal), Back leaves the page.
 */
internal fun teamKeyStartsReveal(keyCode: Int): Boolean = keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP ||
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN || keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT ||
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT

/**
 * A key going down in the Team page's games list, before focus moves (#538): a D-pad move arms [guard] and may start
 * the reveal of [focusedRecent] (the Last 5 row holding focus, if any); any other key (OK, Back, volume, media) stops a
 * pending reveal at once, so OK held late in the dwell never reveals the row before its release opens the Game page
 * (round 2 F2). [onRecentFocus]: [SportsLiveTeamViewModel.onRecentFocus].
 */
internal fun teamListKeyDown(guard: ResultsRevealGuard, focusedRecent: String?, keyCode: Int, onRecentFocus: (String?) -> Unit) {
    val starts = teamKeyStartsReveal(keyCode)
    val target = guard.onKey(focusedRecent, startsReveal = starts)
    if (target != null || !starts) onRecentFocus(target)
}

/** How close to the list's top or bottom a focused row may come before it scrolls: one next-game row. */
private val TEAM_EDGE_KEEP = 48.dp
private val ROW_LOGO = 16.dp
private val NEXT_ROW = 48.dp
private val RECENT_ROW = 36.dp
private val LEADER_ROW = 44.dp
private val DATE_COLUMN = 84.dp
private val RESULT_COLUMN = 104.dp
private val PILL_COLUMN = 64.dp

/** #600: the Replay pill's column grows with the font scale, so replay and no-replay rows keep one width (the pill's text scales too). */
internal fun pillColumnWidth(fontScale: Float): Dp = PILL_COLUMN * fontScale.coerceAtLeast(1f)
private val POSITION_COLUMN = 24.dp
