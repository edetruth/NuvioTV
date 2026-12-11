package com.nuvio.tv.ui.screens.sportslive.matchday

import android.app.ActivityManager
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.nuvio.tv.ui.screens.sportslive.SportsLiveViewModel
import com.nuvio.tv.ui.screens.sportslive.preview.MainCardPreviewPlay
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewLabel
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewPlayer
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewState
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLivePreviewVideo
import com.nuvio.tv.ui.screens.sportslive.theme.SportsLiveTokens
import com.nuvio.tv.ui.screens.sportslive.preview.isLowClassBox
import com.nuvio.tv.ui.screens.sportslive.preview.mainCardPreviewPlay
import com.nuvio.tv.ui.screens.sportslive.preview.previewKey

/** The main card's preview as drawn: [player] shows [showing]'s video once its first frame came (null: the poster). */
internal class MatchdayStagePreview(val player: SportsLivePreviewPlayer, val showing: SportsLiveItem?)

/**
 * #714 M4-C (design 3.1-3.3): Matchday's one preview player, owned here and nowhere else in matchday/ (MatchdaySeamTest).
 * The view model's hover preview controller decides (settle, idle stop, visible, ambient, mini player) and the #1299 gate
 * ([com.nuvio.tv.ui.screens.sportslive.preview.sportsLivePreviewSpoilerSafe]) lets the card through; this only tells it
 * which card has focus ([stageItem] while [focused], read from the current layout so a re-picked main card never keeps the
 * old game) and the mode ([mainCardPreviewPlay]: poster until this TV's setting and Data saver are read). Sound is fixed
 * when the player is built, so a change of sound builds a new one; the player is freed on pause, on leaving and when the
 * mode changes. Leaving Matchday hands the controller back to Classic's hover setting.
 */
@Composable
internal fun rememberMatchdayStagePreview(viewModel: SportsLiveViewModel, stageItem: SportsLiveItem?, focused: Boolean): MatchdayStagePreview {
    val context = LocalContext.current
    val setting by viewModel.mainCardPreviewSetting.collectAsStateWithLifecycle()
    val dataSaver by viewModel.dataSaverRead.collectAsStateWithLifecycle()
    val lowClass = remember { matchdayLowClassBox(context) }
    // The screen reader and the test mute are read again each time focus lands on the card (design 3.2: "read at each start").
    val play = remember(setting, dataSaver, focused) {
        mainCardPreviewPlay(setting, dataSaver, lowClass, matchdayScreenReaderOn(context), TestMute.isActive(context))
    }
    LaunchedEffect(play) { viewModel.setMatchdayPreview(play) }
    val card = stageItem?.takeIf { focused }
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
    LaunchedEffect(player, playing?.item?.previewKey, playing?.stream) {
        // A stop keeps the player for the next focus (#167); it lets go of the codec and the audio focus.
        if (playing != null) player.play(playing.item, playing.stream) else player.stop()
    }
    return MatchdayStagePreview(player, playing?.takeIf { it.rendering }?.item)
}

/**
 * The main card's video once its first frame came, over the poster's end (16:9, the card's height less a margin), with the
 * "Preview" tag; nothing while [item] is not the one [preview] shows. It never takes focus.
 */
@Composable
internal fun MatchdayStageVideo(preview: MatchdayStagePreview, item: SportsLiveItem, modifier: Modifier = Modifier) {
    if (preview.showing?.previewKey != item.previewKey) return
    Box(
        modifier
            .padding(8.dp)
            .fillMaxHeight()
            .aspectRatio(16f / 9f)
            .clip(SportsLiveTokens.Radius.RowShape)
    ) {
        SportsLivePreviewVideo(preview.player)
        SportsLivePreviewLabel(Modifier.align(Alignment.TopStart).padding(8.dp))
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
