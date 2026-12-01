package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * Runs [playViewModel] for a screen that plays Sports & Live cards (the section, Home's Live now
 * row): its events navigate while the screen is started, its lookup and picker show as dialogs,
 * and leaving the screen cancels a lookup so it does not navigate on return. [onOpenStreamScreen]
 * gets whether the Stream screen opens for the user to pick (no autoplay there).
 */
@Composable
fun SportsLivePlayHost(
    playViewModel: SportsLivePlayViewModel,
    onOpenStreamScreen: (item: SportsLiveItem, manualSelection: Boolean) -> Unit,
    onPlayTarget: (SportsLiveZapTarget) -> Unit,
    /** Announces sources on a cool-down; off for a second host on screen (the alerts', #44), so it shows once. */
    cooldownToasts: Boolean = true,
    /** True for dual screen: the full player it opens names no source (#286). */
    hideSourceNames: Boolean = false
) {
    val context = LocalContext.current
    val playState by playViewModel.state.collectAsStateWithLifecycle()
    val currentOnOpenStreamScreen by rememberUpdatedState(onOpenStreamScreen)
    val currentOnPlayTarget by rememberUpdatedState(onPlayTarget)
    val lifecycleOwner = LocalLifecycleOwner.current
    // A source that answered with a rate-limit notice is announced once (C1).
    if (cooldownToasts) SportsLiveCooldownToasts()
    LaunchedEffect(playViewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playViewModel.events.collect { event ->
                when (event) {
                    is SportsLivePlayEvent.OpenStreamScreen -> {
                        if (event.noStreamFound) {
                            SportsLiveToasts.show(
                                SportsLiveToastKind.PROBLEM,
                                context.getString(R.string.sports_live_open_choose_stream_title),
                                context.getString(R.string.sports_live_open_choose_stream_line)
                            )
                        }
                        SportsLiveSourceNames.opened(event.item.id, null, hideSourceNames)
                        currentOnOpenStreamScreen(event.item, event.manualSelection)
                    }
                    is SportsLivePlayEvent.Play -> {
                        // Before the player opens: its starting card asks the same gate.
                        val announced = SportsLiveSourceNames.opened(event.target.item.id, event.source, hideSourceNames)
                        currentOnPlayTarget(event.target)
                        // Shown over the player for a few seconds: where the auto-picked stream comes from.
                        // The source by its clean name: no emoji or symbols (V2, live.19 QA F8).
                        announced?.let { com.nuvio.tv.core.sportslive.SportsLiveDisplayText.label(it) ?: it }?.let { source ->
                            SportsLiveToasts.show(SportsLiveToastKind.INFO, context.getString(R.string.sports_live_playing_from, source))
                        }
                    }
                    SportsLivePlayEvent.NothingFound -> SportsLiveToasts.show(
                        SportsLiveToastKind.PROBLEM,
                        context.getString(R.string.sports_live_no_streams_found),
                        context.getString(R.string.sports_live_no_streams_found_line)
                    )
                    is SportsLivePlayEvent.NoStream -> SportsLiveToasts.show(
                        SportsLiveToastKind.PROBLEM,
                        context.getString(R.string.sports_live_zap_no_stream, event.name)
                    )
                }
            }
        }
    }
    DisposableEffect(lifecycleOwner, playViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) playViewModel.dismiss()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    when (val state = playState) {
        is SportsLivePlayState.Resolving -> SportsLiveResolvingDialog(state.item, onDismiss = playViewModel::dismiss)
        is SportsLivePlayState.Picking -> SportsLiveStreamPickerDialog(
            item = state.item,
            streams = state.streams,
            onPick = playViewModel::pick,
            onDismiss = playViewModel::dismiss
        )
        is SportsLivePlayState.ResolvingReplay -> SportsLiveReplayResolvingDialog(state.title, onDismiss = playViewModel::dismiss)
        is SportsLivePlayState.PickingReplaySource -> SportsLiveReplaySourceDialog(
            title = state.title,
            sources = state.sources.map { it.first.addonName },
            onPick = playViewModel::pickReplaySource,
            onDismiss = playViewModel::dismiss
        )
        SportsLivePlayState.Idle -> Unit
    }
}
