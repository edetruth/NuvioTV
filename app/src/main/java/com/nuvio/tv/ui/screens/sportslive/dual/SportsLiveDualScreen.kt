package com.nuvio.tv.ui.screens.sportslive.dual

import com.nuvio.tv.core.sportslive.displayName
import android.view.KeyEvent
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreWatch
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.WatchingNow
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.GameInfoKeyAction
import com.nuvio.tv.ui.screens.sportslive.SportsLiveGameInfoKeys
import com.nuvio.tv.ui.screens.sportslive.SportsLiveGameInfoOverlay
import com.nuvio.tv.ui.screens.sportslive.SportsLiveGameInfoViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveScoresViewModel
import com.nuvio.tv.ui.screens.sportslive.TeamLogoSlot
import com.nuvio.tv.ui.screens.sportslive.TrackLiveScores
import com.nuvio.tv.ui.screens.sportslive.rememberSportsLiveClockMs
import com.nuvio.tv.ui.screens.sportslive.rememberScoreChipStrings
import com.nuvio.tv.ui.screens.sportslive.rememberTeamLogoPair
import com.nuvio.tv.ui.screens.sportslive.rankedName
import com.nuvio.tv.ui.screens.sportslive.rememberSportWord
import com.nuvio.tv.ui.screens.sportslive.sportsLiveBold
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.sportslive.SportsLiveMenuButton
import com.nuvio.tv.ui.screens.sportslive.SportsLiveReporterEntryPoint
import com.nuvio.tv.core.sportslive.alerts.DualPanes
import com.nuvio.tv.ui.screens.sportslive.RegisterSportsLiveAlertSurface
import com.nuvio.tv.ui.screens.sportslive.SportsLiveAlertSurface
import com.nuvio.tv.ui.screens.sportslive.SportsLiveAlertSurfaces
import com.nuvio.tv.ui.screens.sportslive.SportsLivePeekHost
import com.nuvio.tv.ui.screens.sportslive.SportsLiveFullScreenHold
import com.nuvio.tv.ui.screens.sportslive.SportsLiveHandOffCover
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayHost
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayState
import com.nuvio.tv.ui.screens.sportslive.SportsLivePlayViewModel
import com.nuvio.tv.ui.screens.sportslive.SportsLiveEndAction
import com.nuvio.tv.ui.screens.sportslive.SportsLiveEndCardView
import com.nuvio.tv.ui.screens.sportslive.SportsLiveReconnectingChip
import com.nuvio.tv.ui.screens.sportslive.sportsLiveEndActions
import com.nuvio.tv.ui.screens.sportslive.SportsLiveStartingAction
import com.nuvio.tv.ui.screens.sportslive.SportsLiveStartingCard
import com.nuvio.tv.ui.screens.sportslive.SportsLiveToastsAt
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapTarget
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Opens dual screen on the session just put in [SportsLiveDualSessions], leaving the player that
 * asks; provided around the player by the nav host, null elsewhere (no action is offered).
 */
val LocalOpenSportsLiveDual = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Two Sports & Live games side by side; only the highlighted pane has sound. The keys follow the D-pad model in
 * DualKeyModel.kt (research 8: no Menu or channel keys needed): Left/Right highlight a pane side by side (the sound
 * follows), or in big + small swap which game is big (live.24), Up/Down change its game (through a pane card's
 * buttons first), OK plays the highlighted game in the full player (its playing stream as is; a pane not playing
 * takes the section's path: Stream screen, or a merged game's best stream; Back there comes back here) or, on the
 * small pane of big + small, makes it the big one; Hold OK opens the menu (Report a problem, Layout, Swap panes,
 * Change the other game, Full screen). MENU (swap; held: layout, #123), CH+/CH- and INFO
 * (the game info for the game with sound, #139) are shortcuts. Back closes a pane's end card, else plays the game
 * with sound full screen and stops the other.
 * Each pane has a score strip under it (#124). Both layouts use the same two players: no third decoder.
 *
 * Each pane is a [PlayerView] with its default SurfaceView: two SurfaceViews are composited by the
 * display hardware directly, cheaper than TextureViews (no GPU copy per frame) and the right surface
 * for video on TV; the Compose overlays draw over them in the window.
 *
 * The [DualPlayers] live only while the screen is on: ON_STOP (Home, Back, another screen), leaving
 * the composition and OK release them, and ON_RESUME creates them again and replays the state.
 */
@OptIn(UnstableApi::class)
@Composable
fun SportsLiveDualScreen(
    onBack: () -> Unit,
    onOpenStreamScreen: (item: SportsLiveItem, manualSelection: Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    viewModel: SportsLiveDualViewModel = hiltViewModel(),
    playViewModel: SportsLivePlayViewModel = hiltViewModel(),
    scoresViewModel: SportsLiveScoresViewModel = hiltViewModel(),
    gameInfo: SportsLiveGameInfoViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val layoutReady by viewModel.layoutReady.collectAsStateWithLifecycle()
    val keysHint by viewModel.keysHint.collectAsStateWithLifecycle()
    val pairHint by viewModel.pairHint.collectAsStateWithLifecycle()
    val pairPicker by viewModel.pairPicker.collectAsStateWithLifecycle()
    // Read while the screen shows, so the picker's Channels are known as it opens (live.26).
    val channelPicks by viewModel.channelPicksNow.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // The pane views by side; a swap moves the players between them.
    val views = remember { mutableMapOf<Side, PlayerView>() }
    var players by remember { mutableStateOf<DualPlayers?>(null) }
    // A pane went to the full player (live.23 TV test): the screen is covered until it leaves.
    var handedOff by remember { mutableStateOf(false) }

    fun releasePlayers() {
        val current = players ?: return
        views.values.forEach { it.player = null }
        current.release()
        players = null
    }

    // Full screen for [item] (#39): its pane, playing with sound, plays on (held) until the full player's first
    // frame; the other pane stops. Otherwise both stop, as before (also when this TV ran out of decoders).
    fun handOverPlayers(item: SportsLiveItem) {
        val current = players ?: return
        val state = viewModel.state.value
        val side = state?.sideOf(item)
        val audible = state != null && side != null && state.keepsPlayerOnHandOver(side)
        // The kept pane's frame is copied before its view lets the player go (live.23 TV test): it shows full screen
        // at once, never the panes; it is kept only once that player is held.
        if (audible && side != null) current.player(side)?.let { SportsLiveFullScreenHold.captureStill(it, views[side]?.videoSurfaceView) }
        handedOff = true
        views.values.forEach { it.player = null }
        players = null
        val kept = if (side != null) current.handOver(side, audible = audible) else null
        SportsLiveDebugTiming.log { "dualHandOver kept=${kept != null} side=$side audible=$audible" }
        if (kept == null) current.release() else SportsLiveFullScreenHold.holdPlayer(item.id, kept)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // Resumed, not started: a screen being navigated to resumes once its transition has
                // ended, by when the full player it may come from has let its decoder go.
                Lifecycle.Event.ON_RESUME -> if (players == null) {
                    handedOff = false
                    players = DualPlayers(
                        context = context,
                        onFirstFrame = viewModel::onFirstFrame,
                        onError = viewModel::onPlayerError,
                        onIsPlaying = viewModel::onIsPlayingChanged,
                        onUnhealthy = viewModel::onUnhealthy,
                        onMoving = viewModel::onMoving,
                        onRequestFailed = viewModel::onRequestFailed,
                        onLoadProgress = viewModel::onLoadProgress,
                        onBehindLive = viewModel::onBehindLive,
                        onPaused = viewModel::onPaused
                    )
                    viewModel.onPlayersCreated()
                }
                Lifecycle.Event.ON_STOP -> {
                    releasePlayers()
                    viewModel.onScreenStopped()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            releasePlayers()
        }
    }

    // No session (process death): nothing to show.
    LaunchedEffect(state == null) {
        if (state == null) currentOnBack()
    }
    val dual = state ?: return

    // The panes' games are scored while the screen is started and Scores is not Off (#124); the highlighted
    // pane counts as focused for Hide until focused.
    val scores by scoresViewModel.scores.collectAsStateWithLifecycle()
    val scoresMode by scoresViewModel.mode.collectAsStateWithLifecycle()
    // #1082: an ended pane's card draws in the player's mode: no final score while a viewer is behind live.
    val scoresBehind by WatchingNow.shared.scoresBehind.collectAsStateWithLifecycle(initialValue = WatchingNow.shared.behindNow)
    // #1085: what the panes draw (end card, score strip, the pair picker's scores): the player's mode, Off while behind live.
    val drawnMode = scoresMode?.let { ScoreWatch.playerMode(it, scoresBehind) }
    val revealed by scoresViewModel.revealed.collectAsStateWithLifecycle()
    // The open picker's games are scored too (live.23 TV test): its rows show their logos and scores.
    val paneItems = remember(dual.left.item, dual.right.item, pairPicker) { listOf(dual.left.item, dual.right.item) + pairPicker.orEmpty() }
    TrackLiveScores(SCREEN_DUAL, paneItems, enabled = scoresMode != null && scoresMode != ScoresMode.OFF, tracking = scoresViewModel.tracking)
    val highlightedKey = dual.pane(dual.highlighted).item.streamKey
    // The picker's focused row counts as focused while it is open; the highlighted pane again once it closes.
    LaunchedEffect(highlightedKey, pairPicker == null) { if (pairPicker == null) scoresViewModel.onPaneFocus(highlightedKey) }

    // The game info overlay (#139) is about the game with sound, and follows it while open.
    val info by gameInfo.info.collectAsStateWithLifecycle()
    val infoItem = dual.pane(dual.infoSide).item
    LaunchedEffect(infoItem) { gameInfo.follow(infoItem) }
    val menuKey = remember { DualMenuKey() }
    // Hold OK opens the menu on its release, so the menu never takes that release as a click.
    val okKey = remember { DualHoldKey(ViewConfiguration.getLongPressTimeout().toLong(), heldOnRelease = true) }
    var menuOpen by remember { mutableStateOf(false) }
    // Report a problem in the Hold OK menu (#172): the same report path as the player's Hold OK, "From: Hold OK (dual)".
    val reporter = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, SportsLiveReporterEntryPoint::class.java)
            .sportsLiveReporter()
    }
    // A snapshot that fails to build never breaks the keys (live.23 review L6): the report is then built when picked.
    val captureReport: () -> (() -> Unit) = {
        try {
            reporter.capture(DUAL_HOLD_TRIGGER)
        } catch (_: Exception) {
            { reporter.report(DUAL_HOLD_TRIGGER) }
        }
    }
    var heldReport by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(players, dual) {
        val current = players ?: return@LaunchedEffect
        current.sync(dual)
        Side.entries.forEach { side -> views[side]?.player = current.player(side) }
    }

    // Set once Back from dual is what plays a game full screen (the game with sound, Close this side).
    var backPlayed by remember { mutableStateOf(false) }
    // OK plays the pane's stream (or takes the section's path); the players stop before the full
    // player (or Stream screen) opens, but a playing pane with sound plays on until the full player's
    // first frame (#39), and the zap session runs over the dual list.
    SportsLivePlayHost(
        playViewModel = playViewModel,
        onOpenStreamScreen = { item, manual ->
            releasePlayers()
            // Back from that full screen returns here, unless Back itself is what plays it (no ping-pong).
            viewModel.startZapSession(item, returnToDual = !backPlayed)
            onOpenStreamScreen(item, manual)
        },
        onPlayTarget = { target ->
            handOverPlayers(target.item)
            viewModel.startZapSession(target.item, returnToDual = !backPlayed)
            onPlayTarget(target)
        }
    )

    // Back from dual screen (user, 2026-11-21) plays the game with sound full screen, in place of dual
    // screen as OK does (#27), and stops the other; a second Back while it starts leaves.
    val handleBack: () -> Unit = handleBack@{
        // The game info overlay closes first.
        if (gameInfo.hide()) return@handleBack
        // A pane's end card (its countdown with it, #161) (coordinator decision 4: no Stay in a pane): Back closes it: the
        // ringed pane's, in big + small else the other's; side by side Back acts on the ringed pane, as OK (live.24 RC2 R3).
        if (viewModel.closeEndCard()) return@handleBack
        // Any key stops a countdown left on the other pane (#161), and Back still does what it does.
        viewModel.cancelEndCountdowns()
        // "Close this side" (#138): the highlighted pane gave up; the other game plays full screen.
        viewModel.closeFailedSide()?.takeUnless { backPlayed }?.let { (item, stream) ->
            backPlayed = true
            playViewModel.playResolved(item, stream, prechecked = true)
            return@handleBack
        }
        val back = viewModel.keepOnBack()?.takeUnless { backPlayed }
        SportsLiveDebugTiming.log {
            val kept = dual.pane(dual.audibleSide)
            "dualBack keep=${back != null} status=${kept.status} stream=${back?.second != null} backPlayed=$backPlayed"
        }
        if (back == null) {
            currentOnBack()
        } else {
            backPlayed = true
            val (item, stream) = back
            if (stream != null) playViewModel.playResolved(item, stream, prechecked = true) else playViewModel.play(item, prechecked = !dual.anyPlaying)
        }
    }
    BackHandler { handleBack() }

    // Two decoders failed (live.26 item 3): the game that plays goes on alone, full screen, with one line saying why;
    // Back from it never returns to dual screen (as Close this side).
    val fallback = dualDecoderFallback(dual)
    LaunchedEffect(fallback?.item?.streamKey) {
        val pane = fallback ?: return@LaunchedEffect
        val stream = pane.okStream ?: return@LaunchedEffect
        if (backPlayed) return@LaunchedEffect
        backPlayed = true
        viewModel.closePairPicker()
        menuOpen = false
        SportsLiveToasts.show(SportsLiveToastKind.INFO, context.getString(R.string.sports_live_dual_fallback))
        playViewModel.playResolved(pane.item, stream, prechecked = true)
    }

    // The highlighted pane's starting card (#138): Up/Down move through its buttons, OK presses one.
    val highlightedPane = dual.pane(dual.highlighted)
    var startingSelection by remember { mutableStateOf(SportsLiveStartingAction.TRY_NEXT_LINK) }
    LaunchedEffect(dual.highlighted, highlightedPane.stream) { startingSelection = SportsLiveStartingAction.TRY_NEXT_LINK }
    // The highlighted ended pane's card (#161): Up/Down move through its buttons, OK presses one.
    var endSelection by remember { mutableStateOf(SportsLiveEndAction.WATCH_NEXT) }
    val endActions = highlightedPane.end?.takeIf { highlightedPane.status == PaneStatus.Ended }?.let { sportsLiveEndActions(it, pane = true) }
    LaunchedEffect(dual.highlighted, highlightedPane.end?.item?.streamKey, endActions) {
        endSelection = endActions?.firstOrNull() ?: SportsLiveEndAction.WATCH_NEXT
    }

    // Opened from the full player (live.20): its last frame stays in the game's pane until the pane's first frame.
    val handoffFrame by SportsLiveDualHandoffFrame.frame.collectAsStateWithLifecycle()
    val handoffKey = remember { dual.left.item.streamKey }
    val handoffPane = listOf(dual.left, dual.right).firstOrNull { it.item.streamKey == handoffKey }
    LaunchedEffect(handoffPane?.status, handoffPane?.reconnecting) {
        if (handoffPane == null || handoffPane.status != PaneStatus.Loading || handoffPane.reconnecting) SportsLiveDualHandoffFrame.clear()
    }
    DisposableEffect(Unit) { onDispose { SportsLiveDualHandoffFrame.clear() } }

    // OK on the ringed pane, or Full screen in the menu: a playing pane's stream goes straight to the full player.
    fun playFullScreen(side: Side = dual.highlighted) {
        val pane = dual.pane(side)
        // The device limit card's link is fine (audit G11): only the second decoder was missing, so no new lookup.
        val stream = pane.okStream ?: pane.stream?.takeIf { pane.status == PaneStatus.DeviceLimit }
        if (stream != null) playViewModel.playResolved(pane.item, stream, prechecked = true) else playViewModel.play(pane.item, prechecked = !dual.anyPlaying)
    }

    // Focus starts on the screen and comes back to it when OK's lookup or stream picker closes.
    val focusRequester = remember { FocusRequester() }
    val playState by playViewModel.state.collectAsStateWithLifecycle()

    // Alerts (#136): a card sits over the pane it is not about, and OK on it plays its game in the
    // highlighted pane, unless the picker, OK's lookup or a starting card is up.
    LaunchedEffect(dual.left.item, dual.right.item, dual.highlighted, dual.layout) {
        SportsLiveAlertSurfaces.setDualPanes(
            DualPanes(dual.left.item, dual.right.item, dual.highlighted == Side.LEFT, bigSmall = dual.layout == DualLayout.BIG_SMALL)
        )
    }
    DisposableEffect(Unit) { onDispose { SportsLiveAlertSurfaces.setDualPanes(null) } }
    val alertBusy by rememberUpdatedState(
        menuOpen || pairPicker != null || playState != SportsLivePlayState.Idle || dual.pane(dual.highlighted).isStarting
    )
    val alertSurface = remember(viewModel) {
        object : SportsLiveAlertSurface {
            override fun watch(item: SportsLiveItem): Boolean = viewModel.watchFromAlert(item)
            override fun busy(): Boolean = alertBusy
            override val peek: SportsLivePeekHost? = null
        }
    }
    RegisterSportsLiveAlertSurface(alertSurface)
    LaunchedEffect(playState == SportsLivePlayState.Idle, pairPicker == null, menuOpen) {
        if (playState == SportsLivePlayState.Idle && pairPicker == null && !menuOpen) runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                // MENU (#123): a short press swaps the panes on release; held, it changes the layout.
                if (native.keyCode == KeyEvent.KEYCODE_MENU) {
                    val action = when (native.action) {
                        KeyEvent.ACTION_DOWN -> menuKey.onDown(native.repeatCount)
                        KeyEvent.ACTION_UP -> menuKey.onUp()
                        else -> null
                    }
                    when (action) {
                        DualMenuAction.SWAP -> viewModel.swap()
                        DualMenuAction.TOGGLE_LAYOUT -> viewModel.toggleLayout()
                        null -> Unit
                    }
                    return@onKeyEvent true
                }
                // OK (research 8): a short press acts on its release; held, the menu (the app-wide Hold OK, #88).
                if (native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || native.keyCode == KeyEvent.KEYCODE_ENTER ||
                    native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                ) {
                    val press = when (native.action) {
                        KeyEvent.ACTION_DOWN -> {
                            // Any key stops an ended pane's countdown (#161), and still does what it does.
                            if (native.repeatCount == 0) viewModel.cancelEndCountdowns()
                            okKey.onDown(native.repeatCount)
                        }
                        KeyEvent.ACTION_UP -> okKey.onUp(native.eventTime - native.downTime)
                        else -> null
                    }
                    if (press != null) viewModel.hideKeysHint()
                    when (press) {
                        DualPress.HELD -> {
                            // #172 as in the player (#218): the report's snapshot now, before the menu draws.
                            heldReport = captureReport()
                            menuOpen = true
                        }
                        DualPress.SHORT -> {
                            // The pane whose card owns OK (audit G1): the ringed one, or the other's error or end card.
                            val keySide = dualKeySide(dual)
                            val pane = dual.pane(keySide)
                            when (dualOkRoute(dual)) {
                                DualOk.CARD_BUTTON -> if (pane.isStarting) {
                                    when (startingSelection) {
                                        SportsLiveStartingAction.TRY_NEXT_LINK -> viewModel.tryNextLink()
                                        SportsLiveStartingAction.SOURCES -> playViewModel.chooseStream(pane.item)
                                    }
                                } else {
                                    // Watch next, its one button; with nothing next, OK closes the card as Back does.
                                    if (!viewModel.endWatchNext(keySide)) viewModel.endStay(keySide)
                                }
                                // A pane whose recovery gave up offers its streams to choose from (#138).
                                DualOk.CHOOSE_STREAM -> playViewModel.chooseStream(pane.item)
                                DualOk.MAKE_BIG -> viewModel.swap()
                                // A playing pane's stream goes straight to the full player.
                                // The ringed pane, or the device limit card's pane (audit G11), wherever it sits.
                                DualOk.FULL_SCREEN -> playFullScreen(keySide)
                            }
                        }
                        null -> Unit
                    }
                    return@onKeyEvent true
                }
                if (native.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
                // Any key stops an ended pane's countdown (#161), and still does what it does.
                if (native.keyCode != KeyEvent.KEYCODE_BACK) viewModel.cancelEndCountdowns()
                // INFO (#139): the game info overlay for the game with sound.
                when (SportsLiveGameInfoKeys.dual(native.keyCode, gameInfo.shown, gameInfo.available(infoItem))) {
                    GameInfoKeyAction.SHOW -> {
                        if (native.repeatCount == 0) gameInfo.show(infoItem)
                        return@onKeyEvent true
                    }
                    GameInfoKeyAction.HIDE -> {
                        if (native.repeatCount == 0) gameInfo.hide()
                        return@onKeyEvent true
                    }
                    GameInfoKeyAction.PASS, GameInfoKeyAction.HIDE_AND_PASS -> if (native.keyCode == KeyEvent.KEYCODE_INFO) {
                        // F13: a game with no ESPN match has no info to show; say so rather than do nothing.
                        if (native.repeatCount == 0) {
                            SportsLiveToasts.show(SportsLiveToastKind.INFO, context.getString(R.string.sports_live_dual_no_info))
                        }
                        return@onKeyEvent true
                    }
                }
                // The D-pad and the zap keys (DualKeyModel.kt): Left/Right the ring and the sound, Up/Down a card's
                // buttons, then the pane's game. Every pane zaps, its error card included: flipping on never sticks.
                val cardSelected = if (highlightedPane.isStarting) startingSelection.ordinal else endActions?.indexOf(endSelection) ?: 0
                when (val route = dualKeyRoute(dual, native.keyCode, cardSelected) ?: return@onKeyEvent false) {
                    is DualKeyRoute.Highlight -> {
                        viewModel.hideKeysHint()
                        viewModel.highlight(route.side)
                    }
                    // Big + small (live.24): the other game becomes the big one, with the sound. Never the picker.
                    DualKeyRoute.SwapBig -> if (native.repeatCount == 0) {
                        viewModel.hideKeysHint()
                        viewModel.swap()
                    }
                    is DualKeyRoute.CardButton -> if (highlightedPane.isStarting) {
                        startingSelection = SportsLiveStartingAction.entries[route.index]
                    } else {
                        endActions?.getOrNull(route.index)?.let { endSelection = it }
                    }
                    is DualKeyRoute.Zap -> if (native.repeatCount == 0 && !viewModel.zap(route.forward)) {
                        SportsLiveToasts.show(SportsLiveToastKind.INFO, context.getString(R.string.sports_live_no_other_live_game))
                    }
                }
                true
            },
        contentAlignment = Alignment.Center
    ) {
        // Both layouts place the same two pane views (#123): only their size and spot change, so the
        // players keep playing through a layout change.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Toasts and alert cards (live.20): one corner, over video, the left (big) tile's bottom left.
            SportsLiveToastsAt(DualGeometry.corner(Side.LEFT, dual.layout, maxWidth, maxHeight))
            val chipStrings = rememberScoreChipStrings()
            val sportWord = rememberSportWord()
            // Not before the layout is known: a pane view is first laid out at its real tile (see layoutReady).
            if (layoutReady) Side.entries.forEach { side ->
                val tile = DualGeometry.tile(side, dual.layout, maxWidth, maxHeight)
                // An ended pane's card reads the game's latest final (live.23 TV test: it said Game over only).
                val pane = dual.pane(side).withLatestEndScore(scores[dual.pane(side).item.streamKey], scoresMode?.let { ScoreWatch.playerMode(it, scoresBehind) })
                DualPaneView(
                    pane = pane,
                    handoff = handoffFrame?.takeIf { dualShowsHandoffFrame(it.atMs, handoffKey, pane, System.currentTimeMillis()) }?.image,
                    highlighted = side == dual.highlighted,
                    // The card OK and Back act on shows its buttons: the ringed pane's, or the small pane's error or end
                    // card in big + small (live.24 RC review H3: it took OK with its buttons hidden).
                    cardActions = side == dual.highlighted || side == dualKeySide(dual),
                    small = dual.layout == DualLayout.BIG_SMALL && side == Side.RIGHT,
                    startingSelection = startingSelection,
                    endSelection = endSelection,
                    sound = dual.paneSound(side, players?.isPlaying(side) == true),
                    // The one game identity (live.24): logos, codes, rank, score and tag, kept until one of them changes.
                    strip = run {
                        val snapshot = scores[pane.item.streamKey]
                        val paneRevealed = pane.item.streamKey in revealed
                        remember(pane.item, snapshot, drawnMode, paneRevealed, sportWord) {
                            DualScoreStrip.of(pane.item, snapshot, drawnMode, paneRevealed, sportWord)
                        }
                    },
                    chipStrings = chipStrings,
                    onViewCreated = { view ->
                        views[side] = view
                        view.player = players?.player(side)
                    },
                    modifier = Modifier
                        .offset(x = tile.start, y = tile.top)
                        .width(tile.width)
                )
            }
            // Split: under the sound pane's strip; big + small: the column under the small tile.
            val infoTile = DualGeometry.tile(
                if (dual.layout == DualLayout.BIG_SMALL) Side.RIGHT else dual.infoSide, dual.layout, maxWidth, maxHeight
            )
            val captionHeight = if (dual.layout == DualLayout.BIG_SMALL) SportsLiveTokens.Size.DualCaptionStacked else SportsLiveTokens.Size.DualCaption
            SportsLiveGameInfoOverlay(
                info = info,
                compact = true,
                modifier = Modifier
                    .offset(x = infoTile.start, y = infoTile.bottom + captionHeight + 4.dp)
                    .width(infoTile.width)
            )
            // Big + small (design audit A4): the keys hint in the free column under the small game's caption and the
            // game info's room, never over the big game.
            DualGeometry.smallColumn(dual.layout, maxWidth, maxHeight)?.let { column ->
                AnimatedVisibility(
                    visible = keysHint,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .offset(x = column.start, y = column.top + SportsLiveTokens.Size.DualInfoRoom)
                        .width(column.width)
                ) {
                    DualKeysHint(dualKeyHints(dual), vertical = true)
                }
            }
        }
        // Not focusable: keys stay with the screen.
        // Split: under the tiles, inside the safe area.
        AnimatedVisibility(
            visible = keysHint && dual.layout != DualLayout.BIG_SMALL,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        ) {
            DualKeysHint(dualKeyHints(dual))
        }
        // "Watch with another game" paired the right pane by itself (#57); not focusable either. The
        // last name stays while the hint fades out.
        var lastPairHint by remember { mutableStateOf("") }
        LaunchedEffect(pairHint) { pairHint?.let { lastPairHint = it } }
        AnimatedVisibility(
            visible = pairHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
        ) {
            Text(
                text = stringResource(R.string.sports_live_dual_paired_hint, pairHint ?: lastPairHint),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }
        // Handed to the full player (live.23 TV test): over everything until the screen leaves.
        if (handedOff) SportsLiveHandOffCover(Modifier.fillMaxSize())
    }

    if (menuOpen) {
        DualMenu(
            // Change the other game only while another live game can go beside the two (live.26).
            entries = dualMenuEntries(dual, canChange = remember { viewModel.offersPairPicker() }),
            onPick = { entry ->
                menuOpen = false
                val report = heldReport
                heldReport = null
                when (entry) {
                    // The snapshot taken as OK was held: the report says what was on screen then.
                    DualMenuEntry.REPORT_PROBLEM -> (report ?: captureReport()).invoke()
                    DualMenuEntry.LAYOUT_BIG_SMALL, DualMenuEntry.LAYOUT_SIDE_BY_SIDE -> viewModel.toggleLayout()
                    DualMenuEntry.SWAP -> viewModel.swap()
                    DualMenuEntry.CHANGE_OTHER_GAME -> viewModel.openPairPicker(dual.highlighted.other)
                    DualMenuEntry.FULL_SCREEN -> playFullScreen()
                }
            },
            onDismiss = {
                menuOpen = false
                heldReport = null
            }
        )
    }

    pairPicker?.let { candidates ->
        val nowMs = rememberSportsLiveClockMs().value
        SportsLiveDualPickerDialog(
            candidates = candidates,
            // Each row as Live now draws it, under the one spoiler gate (live.26, #222).
            boards = rememberDualPickerBoards(candidates, scores, scoresMode, revealed, nowMs, channelPicks, drawn = drawnMode),
            onPick = viewModel::pickPair,
            onDismiss = viewModel::closePairPicker,
            onFocus = { row -> scoresViewModel.onCardFocus(row, SportsLiveTab.LIVE_NOW) },
            anchor = remember(candidates) { viewModel.pairPickerAnchor() },
            scores = scores,
            channelPicks = channelPicks
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun DualPaneView(
    pane: DualPane,
    /** The full player's last frame (live.20), shown over the pane's still black video until its first frame. */
    handoff: ImageBitmap?,
    highlighted: Boolean,
    /** Whether the pane's card shows its buttons: OK and Back act on it ([dualKeySide]). */
    cardActions: Boolean,
    /** The corner tile of big + small (#123): a smaller strip. */
    small: Boolean,
    startingSelection: SportsLiveStartingAction,
    endSelection: SportsLiveEndAction,
    sound: PaneSound,
    /** The score strip (#124); null: the pane's clean name. */
    strip: DualScoreStrip?,
    chipStrings: ScoreChipStrings,
    onViewCreated: (PlayerView) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    val ring = SportsLiveTokens.Focus.RingWidth
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                // The V2 ring (white, 4 px) marks the pane the keys act on, which has the sound.
                .border(
                    width = ring,
                    color = if (highlighted) SportsLiveTokens.Colors.FocusWhite else Color.Transparent,
                    shape = shape
                )
                .padding(ring),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        // Keys go to the Compose screen, never to the view.
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        // The TV stays awake while the panes are on screen.
                        keepScreenOn = true
                        // A recovery switching links keeps the last frame, not a black pane (#138).
                        setKeepContentOnPlayerReset(true)
                    }.also(onViewCreated)
                },
                modifier = Modifier.fillMaxSize()
            )
            handoff?.let { Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            PaneStatusOverlay(pane, cardActions, small, startingSelection, endSelection)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, start = 4.dp, end = 4.dp)
        ) {
            PaneSoundIndicator(sound)
            val textColor = if (highlighted) SportsLiveTokens.Colors.TextPrimary else SportsLiveTokens.Colors.TextSecondary
            if (strip == null) {
                Text(
                    text = dualPaneCaption(pane.item),
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor,
                    maxLines = if (small) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                )
            } else {
                // Big + small (design audit A4): the small game's whole caption on two lines in the free column.
                if (small) {
                    PaneScoreStripStacked(strip, textColor, chipStrings, Modifier.weight(1f).padding(start = 8.dp))
                } else {
                    PaneScoreStrip(strip, small, textColor, chipStrings, Modifier.weight(1f).padding(start = 8.dp))
                }
            }
        }
    }
}

/**
 * "[logo] BOS 91–88 NYK [logo]  ● 4:12 Q4 · NBA" (live.24: the game identity): both codes, never cut, with a ranked
 * college team's small "#12"; the score only when the chip shows one ("–" between the codes otherwise); the clock or
 * status, with the dot only while live; the league tag on the big pane (the small one stays short). The logos only once
 * both have loaded.
 */
@Composable
private fun PaneScoreStrip(
    strip: DualScoreStrip,
    small: Boolean,
    textColor: Color,
    chipStrings: ScoreChipStrings,
    modifier: Modifier = Modifier
) {
    val logos = rememberTeamLogoPair(strip.first.logo, strip.second.logo)?.takeUnless { it.failed }
    val logoSize = if (small) 12.dp else 16.dp
    val style = SportsLiveTokens.style(if (small) SportsLiveTokens.Type.PanelScore else SportsLiveTokens.Type.DualStrip)
    val rankSize = SportsLiveTokens.Type.Pill.fontSize
    val score = strip.score
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier) {
        logos?.let { TeamLogoSlot(it.first, it.shown, logoSize) }
        Text(text = rankedName(strip.first.code, strip.first.rank, rankSize), style = style.sportsLiveBold(), color = textColor, maxLines = 1, softWrap = false)
        Text(
            text = if (score != null) String.format(chipStrings.score, score.first, score.second) else DUAL_SIDES_GAP,
            style = style.sportsLiveBold(),
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
        Text(text = rankedName(strip.second.code, strip.second.rank, rankSize), style = style.sportsLiveBold(), color = textColor, maxLines = 1, softWrap = false)
        logos?.let { TeamLogoSlot(it.second, it.shown, logoSize) }
        strip.status(chipStrings)?.let { status ->
            if (strip.live) Box(Modifier.size(6.dp).background(SportsLiveTokens.Colors.LiveRed, CircleShape))
            Text(
                text = status,
                style = style,
                color = if (strip.live) SportsLiveTokens.Colors.LiveText else SportsLiveTokens.Colors.TextMuted,
                maxLines = 1,
                softWrap = false
            )
        }
        // The tag last, the first thing to give way (only it may be cut): the big pane only.
        if (!small && strip.tag.isNotEmpty()) {
            Text(
                text = strip.tag,
                style = SportsLiveTokens.style(SportsLiveTokens.Type.LeagueTag),
                color = SportsLiveTokens.Colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

/**
 * The small pane's caption in big + small (live.24, design audit A4): the same identity as [PaneScoreStrip] at the big
 * pane's size, on two lines in the free column under the tile: "[logo] BOS 91–88 NYK [logo]", then "● 4:12 Q4 · NBA".
 * Spoiler rules are the strip's own (no score unless the chip shows one).
 */
@Composable
private fun PaneScoreStripStacked(
    strip: DualScoreStrip,
    textColor: Color,
    chipStrings: ScoreChipStrings,
    modifier: Modifier = Modifier
) {
    val logos = rememberTeamLogoPair(strip.first.logo, strip.second.logo)?.takeUnless { it.failed }
    val style = SportsLiveTokens.style(SportsLiveTokens.Type.DualStrip)
    val rankSize = SportsLiveTokens.Type.Tag.fontSize
    val score = strip.score
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            logos?.let { TeamLogoSlot(it.first, it.shown, 16.dp) }
            Text(text = rankedName(strip.first.code, strip.first.rank, rankSize), style = style.sportsLiveBold(), color = textColor, maxLines = 1, softWrap = false)
            Text(
                text = if (score != null) String.format(chipStrings.score, score.first, score.second) else DUAL_SIDES_GAP,
                style = style.sportsLiveBold(),
                color = textColor,
                maxLines = 1,
                softWrap = false
            )
            Text(text = rankedName(strip.second.code, strip.second.rank, rankSize), style = style.sportsLiveBold(), color = textColor, maxLines = 1, softWrap = false)
            logos?.let { TeamLogoSlot(it.second, it.shown, 16.dp) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            strip.status(chipStrings)?.let { status ->
                if (strip.live) Box(Modifier.size(6.dp).background(SportsLiveTokens.Colors.LiveRed, CircleShape))
                Text(
                    text = status,
                    style = style,
                    color = if (strip.live) SportsLiveTokens.Colors.LiveText else SportsLiveTokens.Colors.TextMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (strip.tag.isNotEmpty()) {
                Text(
                    text = strip.tag,
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Tag),
                    color = SportsLiveTokens.Colors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}

/** Between two codes with no score shown ("BYU – KU"). */
private const val DUAL_SIDES_GAP = "–"

/** A speaker on the pane with sound (with moving bars while it plays), a faint muted one on the other. */
@Composable
private fun PaneSoundIndicator(sound: PaneSound) {
    val audible = sound != PaneSound.MUTED
    val color = if (audible) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextPrimary.copy(alpha = 0.4f)
    Icon(
        imageVector = if (audible) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
        contentDescription = stringResource(
            if (audible) R.string.sports_live_dual_sound_on else R.string.sports_live_dual_sound_off
        ),
        tint = color,
        modifier = Modifier.size(20.dp)
    )
    if (sound == PaneSound.AUDIBLE_PLAYING) SoundBars(color = color, modifier = Modifier.padding(start = 4.dp))
}

/**
 * Three bars moving like an equaliser. The phase is read only while drawing, so the animation
 * redraws this small canvas and recomposes nothing.
 */
@Composable
private fun SoundBars(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "soundBars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing)),
        label = "soundBarsPhase"
    )
    Canvas(modifier = modifier.size(width = 14.dp, height = 14.dp)) {
        val barWidth = size.width / 5f
        repeat(3) { i ->
            val fraction = 0.25f + 0.75f * abs(sin((phase + i / 3f) * PI.toFloat()))
            val barHeight = size.height * fraction
            drawRect(
                color = color,
                topLeft = Offset(x = i * 2 * barWidth, y = size.height - barHeight),
                size = Size(barWidth, barHeight)
            )
        }
    }
}

@Composable
private fun BoxScope.PaneStatusOverlay(
    pane: DualPane,
    /** The card's buttons show: OK and Back act on this pane ([dualKeySide]). */
    highlighted: Boolean,
    small: Boolean,
    startingSelection: SportsLiveStartingAction,
    endSelection: SportsLiveEndAction
) {
    // A link starting (#138): its card; the highlighted pane's has the buttons the keys move through.
    if (pane.isStarting) {
        val startedAtMs = remember(pane.stream, pane.attempt) { System.currentTimeMillis() }
        SportsLiveStartingCard(
            game = pane.item.displayName,
            linkNumber = pane.linkNumber,
            linkCount = pane.linkCount,
            startedAtMs = startedAtMs,
            onAction = {},
            selected = startingSelection,
            compact = true,
            showActions = highlighted,
            modifier = Modifier.align(Alignment.Center)
        )
        return
    }
    // A recovery (#138): the last frame stays, with a small chip at its top-left, clear of the scorebug.
    if (pane.reconnecting && pane.status == PaneStatus.Playing) {
        SportsLiveReconnectingChip(
            small = true,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
        )
        return
    }
    when (pane.status) {
        PaneStatus.Loading -> LoadingIndicator()
        PaneStatus.Playing -> Unit
        PaneStatus.Error -> PaneMessage(
            text = stringResource(R.string.sports_live_dual_stream_error),
            // Its keys only while OK and Back act on it: side by side, the ring moves to it first.
            hint = if (highlighted) stringResource(R.string.sports_live_dual_recovery_choices) else null,
            small = small
        )
        // Audit G11: the next step, on the pane OK and Back act on (its game alone full screen, or the other game).
        PaneStatus.DeviceLimit -> PaneMessage(
            text = stringResource(R.string.sports_live_dual_device_limit),
            hint = if (highlighted) stringResource(R.string.sports_live_dual_device_limit_choices) else null,
            small = small
        )
        // The game ended (#161): the end card in the pane; once closed (Stay), "Game over".
        PaneStatus.Ended -> pane.end?.let { card ->
            SportsLiveEndCardView(
                card = card,
                onAction = {},
                onAnyKey = {},
                pane = true,
                selected = endSelection,
                showActions = highlighted,
                modifier = Modifier.align(Alignment.Center)
            )
        } ?: PaneMessage(text = stringResource(R.string.sports_live_end_game_over), hint = null, small = small)
    }
}

/**
 * A pane's message (V2): a scrim over the pane's last frame and a card like the pane's end card, never bare text on
 * video. The title takes up to two lines; each key hint ("OK  Choose stream") has its own line. The corner tile of
 * big + small ([small]) has smaller type and padding, so all of it fits.
 */
@Composable
private fun BoxScope.PaneMessage(text: String, hint: String?, small: Boolean) {
    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = PANE_SCRIM_ALPHA)))
    val shape = RoundedCornerShape(SportsLiveTokens.Alert.Radius)
    Column(
        verticalArrangement = Arrangement.spacedBy(if (small) 2.dp else 4.dp),
        modifier = Modifier
            .align(Alignment.Center)
            .padding(if (small) 6.dp else 16.dp)
            .widthIn(max = 320.dp)
            .clip(shape)
            .background(SportsLiveTokens.Colors.Surface.copy(alpha = 0.94f))
            .border(1.dp, SportsLiveTokens.Colors.Outline, shape)
            .padding(horizontal = if (small) 8.dp else 14.dp, vertical = if (small) 6.dp else 12.dp)
    ) {
        Text(
            text = text,
            style = SportsLiveTokens.style(if (small) SportsLiveTokens.Toast.Title else SportsLiveTokens.Type.PanelTitle),
            color = SportsLiveTokens.Colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        // One line per key: the hints are joined with a middle dot.
        hint?.split('\u00B7')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { line ->
            Text(
                text = line,
                style = SportsLiveTokens.style(if (small) SportsLiveTokens.Type.Tag else SportsLiveTokens.Type.PanelLine),
                color = SportsLiveTokens.Colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** How dark a pane's message makes its last frame. */
private const val PANE_SCRIM_ALPHA = 0.6f

/**
 * The keys hint (research 8), shown briefly on the profile's first entries: three V2 key-cap pairs ("◀ ▶  Swap big ·
 * OK  Full screen · Hold OK  More"), on the alert card surface, never focusable. Words for what each key does; the key itself in a cap.
 */
@Composable
private fun DualKeysHint(hints: List<DualHint>, vertical: Boolean = false) {
    val shape = RoundedCornerShape(SportsLiveTokens.Alert.Radius)
    val surface = Modifier
        .clip(shape)
        .background(SportsLiveTokens.Colors.Surface)
        .border(1.dp, SportsLiveTokens.Alert.Border, shape)
        .padding(horizontal = 16.dp, vertical = 10.dp)
    // In the small game's column (big + small) one key per line; under split's tiles one row.
    val pairs: @Composable () -> Unit = {
        hints.forEach { hint ->
            val (key, label) = when (hint) {
                DualHint.MOVE -> R.string.sports_live_dual_hint_key_move to R.string.sports_live_dual_hint_move
                DualHint.SWAP_BIG -> R.string.sports_live_dual_hint_key_move to R.string.sports_live_dual_hint_swap_big
                DualHint.OK_FULL_SCREEN -> R.string.sports_live_dual_hint_key_ok to R.string.sports_live_dual_hint_full_screen
                DualHint.OK_MAKE_BIG -> R.string.sports_live_dual_hint_key_ok to R.string.sports_live_dual_hint_make_big
                DualHint.HOLD_OK_MORE -> R.string.sports_live_dual_hint_key_hold_ok to R.string.sports_live_dual_hint_more
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val cap = SportsLiveTokens.Radius.ButtonShape
                Text(
                    text = stringResource(key),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.ControlSelected),
                    color = SportsLiveTokens.Colors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier
                        .border(1.dp, SportsLiveTokens.Colors.OutlineStrong, cap)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Text(
                    text = stringResource(label),
                    style = SportsLiveTokens.style(SportsLiveTokens.Type.Meta),
                    color = SportsLiveTokens.Colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    if (vertical) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = surface) { pairs() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically, modifier = surface) { pairs() }
    }
}

/**
 * Hold OK in dual screen (the app-wide "more" meaning, #88): a small V2 menu, the first entry focused. Layout
 * names the other layout; Change the other game opens the picker for the pane without the ring.
 */
@Composable
private fun DualMenu(entries: List<DualMenuEntry>, onPick: (DualMenuEntry) -> Unit, onDismiss: () -> Unit) {
    val firstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocusRequester.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.sports_live_dual_menu_title)) {
        entries.forEachIndexed { index, entry ->
            SportsLiveMenuButton(
                text = stringResource(
                    when (entry) {
                        DualMenuEntry.REPORT_PROBLEM -> R.string.sports_live_setting_report_problem
                        DualMenuEntry.LAYOUT_BIG_SMALL -> R.string.sports_live_dual_menu_layout_big_small
                        DualMenuEntry.LAYOUT_SIDE_BY_SIDE -> R.string.sports_live_dual_menu_layout_side_by_side
                        DualMenuEntry.SWAP -> R.string.sports_live_dual_menu_swap
                        DualMenuEntry.CHANGE_OTHER_GAME -> R.string.sports_live_dual_menu_change_other
                        DualMenuEntry.FULL_SCREEN -> R.string.sports_live_dual_menu_full_screen
                    }
                ),
                onClick = { onPick(entry) },
                modifier = if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier
            )
        }
    }
}

/** The report's "From:" for Report a problem in dual screen's Hold OK menu. */
private const val DUAL_HOLD_TRIGGER = "Hold OK (dual)"
