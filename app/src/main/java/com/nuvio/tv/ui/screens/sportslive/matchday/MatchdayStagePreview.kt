package com.nuvio.tv.ui.screens.sportslive.matchday

import android.app.ActivityManager
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardPreviewHint
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardPreviewSpokenWithSound
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.debug.TestMute
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.SportsLiveHoldOk
import com.nuvio.tv.ui.screens.sportslive.SportsLiveViewModel
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardStageFree
import androidx.compose.ui.platform.LocalWindowInfo
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewPlay
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewLabel
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewVideo
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveFocus
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardVideo
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardPlayerAction
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardVideoOf
import com.nuvio.tv.ui.screens.sportslive.preview.isLowClassBox
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardPreviewPlay
import com.nuvio.tv.ui.screens.sportslive.preview.previewKey

/**
 * The main card's preview as drawn: [player]'s box is mounted for [card] while [video] is not NONE (under the poster until
 * the first frame, #1292 r2); [showing] is the card whose video shows (null: the poster).
 */
internal class MatchdayStagePreview(
    val player: SportsLivePreviewPlayer,
    val showing: SportsLiveItem?,
    val card: SportsLiveItem? = null,
    val video: MainCardVideo = MainCardVideo.NONE,
    /** The "Sound on" hint is up (#1364: the first 3 opens with sound, 4 s). */
    val hint: Boolean = false,
    /** What the card plays now: its TalkBack label says "with sound" only for [MainCardPreviewPlay.SOUND]. */
    val play: MainCardPreviewPlay = MainCardPreviewPlay.POSTER
)

/**
 * #714 M4-C (design 3.1-3.3): Matchday's one preview player, owned here and nowhere else in matchday/ (MatchdaySeamTest).
 * The view model's hover preview controller decides (settle, idle stop, visible, ambient, mini player) and the #1299 gate
 * ([com.nuvio.tv.ui.screens.sportslive.preview.sportsLivePreviewSpoilerSafe]) lets the card through; this only tells it
 * which card has focus ([stageItem] while the stage is free, read from the current layout so a re-picked main card never
 * keeps the old game; free is the one "stage obscured" signal, [mainCardStageFree], fed by [stageFocused], [gridOpen], this
 * window's focus (any Dialog: picker, Resolving, menus, sheets), [playHostIdle] and the Hold OK sheet)
 * and the mode ([mainCardPreviewPlay]: poster until this TV's setting and Data saver are read). Sound is fixed
 * when the player is built, so a change of sound builds a new one; the player is freed on pause, on leaving, when the
 * mode changes and whenever the stage is obscured (focus off, grid, dialog, menu, OK pressed). Leaving Matchday hands the controller back to Classic's hover setting.
 */
@Composable
internal fun rememberMatchdayStagePreview(
    viewModel: SportsLiveViewModel,
    stageItem: SportsLiveItem?,
    stageFocused: Boolean,
    gridOpen: Boolean,
    playHostIdle: Boolean
): MatchdayStagePreview {
    val context = LocalContext.current
    val holdOkSheet by SportsLiveHoldOk.sheet.collectAsStateWithLifecycle()
    val stageFree = mainCardStageFree(stageFocused, gridOpen, LocalWindowInfo.current.isWindowFocused, playHostIdle, holdOkSheet != null)
    val setting by viewModel.mainCardPreviewSetting.collectAsStateWithLifecycle()
    val dataSaver by viewModel.dataSaverRead.collectAsStateWithLifecycle()
    val lowClass = remember { matchdayLowClassBox(context) }
    // The screen reader and the test mute are read again each time focus lands on the card (design 3.2: "read at each start").
    val play = remember(setting, dataSaver, stageFree) {
        mainCardPreviewPlay(setting, dataSaver, lowClass, matchdayScreenReaderOn(context), TestMute.isActive(context))
    }
    LaunchedEffect(play) { viewModel.setMatchdayPreview(play) }
    val card = stageItem?.takeIf { stageFree }
    LaunchedEffect(card?.previewKey) { viewModel.setPreviewFocus(card) }
    DisposableEffect(viewModel) {
        onDispose {
            viewModel.setPreviewFocus(null)
            viewModel.setMatchdayPreview(null)
        }
    }

    val withSound = play == MainCardPreviewPlay.SOUND
    val player = remember(withSound) {
        SportsLivePreviewPlayer(context, viewModel::onPreviewFirstFrame, viewModel::onPreviewError, withSound = withSound, audioFocus = withSound)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    player.suspended = true
                    player.release()
                }
                Lifecycle.Event.ON_RESUME -> player.suspended = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val playing = (preview as? SportsLivePreviewState.Playing)?.takeIf { it.item.previewKey == card?.previewKey }
    LaunchedEffect(player, playing?.item?.previewKey, playing?.stream, stageFree) {
        // A stop keeps the player for the card still settling (#167); an obscured stage frees it (design 3.2).
        when (mainCardPlayerAction(playing != null, stageFree)) {
            MainCardPlayer.PLAY -> playing?.let { player.play(it.item, it.stream) }
            MainCardPlayer.STOP -> player.stop()
            MainCardPlayer.RELEASE -> player.release()
        }
    }
    val video = mainCardVideoOf(preview, card)
    val showing = card?.takeIf { video == MainCardVideo.SHOWING }
    // #1364: once per Matchday visit, when the video really shows with sound; the count is this TV's, three opens.
    val opens by viewModel.mainCardHintOpens.collectAsStateWithLifecycle()
    var noted by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(showing != null, play) {
        val shown = opens
        if (showing != null && !noted && shown != null && mainCardPreviewHint(play, shown)) {
            noted = true
            viewModel.noteMainCardHintOpen()
            hint = true
            try {
                delay(MAIN_CARD_HINT_MS)
            } finally {
                hint = false
            }
        }
    }
    return MatchdayStagePreview(player, showing, card, video, hint, play)
}

/**
 * The main card's video over the poster's end (16:9 solved from the card's height less a margin, so the stage never grows
 * and rows never move: the caller gives it the stage's own size), mounted as soon as its stream loads so the first frame
 * can come, under a poster cover until then; the "Preview" tag and hint from the first frame. Nothing while [item] is not
 * the card [preview] plays. It never takes focus.
 */
@Composable
internal fun MatchdayStageVideo(preview: MatchdayStagePreview, item: SportsLiveItem, modifier: Modifier = Modifier) {
    if (preview.video == MainCardVideo.NONE || preview.card?.previewKey != item.previewKey) return
    val showing = preview.video == MainCardVideo.SHOWING
    val spoken = if (showing && mainCardPreviewSpokenWithSound(preview.play)) stringResource(R.string.sports_live_main_card_preview_spoken) else null
    Box(
        modifier
            .padding(8.dp)
            .fillMaxHeight()
            .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            .clip(SportsLiveTokens.Radius.RowShape)
            .then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
    ) {
        SportsLivePreviewVideo(preview.player)
        // Until the first frame the poster stays: the focused card's own fill over the player's black shutter.
        if (!showing) Box(Modifier.fillMaxSize().background(SportsLiveFocus.focusedFill(SportsLiveTokens.Colors.Surface)))
        if (showing) SportsLivePreviewLabel(Modifier.align(Alignment.TopStart).padding(8.dp))
        if (showing && preview.hint) {
            Text(
                stringResource(R.string.sports_live_main_card_preview_hint),
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
            )
        }
    }
}

private fun matchdayScreenReaderOn(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
        ?.let { it.isEnabled && it.isTouchExplorationEnabled } == true

private fun matchdayLowClassBox(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return isLowClassBox(manager.isLowRamDevice, memory.totalMem)
}

/** How long the "Sound on" hint stays (design 3.2). */
private const val MAIN_CARD_HINT_MS = 4_000L
