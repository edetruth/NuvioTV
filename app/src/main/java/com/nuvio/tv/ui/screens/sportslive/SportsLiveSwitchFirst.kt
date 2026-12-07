package com.nuvio.tv.ui.screens.sportslive

import android.app.ActivityManager
import android.content.Context
import android.view.KeyEvent
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveBackgroundSession
import com.nuvio.tv.core.sportslive.SportsLiveBackgroundStartRule
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.sportslive.SportsLiveForceSwitch
import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSwitchGate
import com.nuvio.tv.core.sportslive.alerts.SportsLiveWatching
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniPlayers
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniState
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLiveMiniStop
import com.nuvio.tv.ui.screens.sportslive.mini.SportsLivePip
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLiveDecoderLimit
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLiveSecondDecoders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/**
 * #804: what a Watch, a zap or a pick does while the viewer watches something it would replace. [mode] says whether the
 * game starts in the background ([startFirst]), is checked first (the fallback B), or goes as always (nothing plays).
 */
internal interface SportsLiveSwitchFirstPort {
    fun mode(): SportsLiveSwitchMode

    /** True (once) when Watch on [item] comes again soon after it could not be checked (Q2): it switches as before #804. */
    fun forced(item: SportsLiveItem): Boolean

    /** [item] could not be checked while something played: a second Watch on it soon forces the switch (Q2). */
    fun noteUnverifiable(item: SportsLiveItem)

    /**
     * Starts [item] in a hidden player on [first] and then [nextLink]'s links, while what plays goes on; at the first frame,
     * when [mayReveal] still holds, the game is handed to the full player about to open ([SportsLiveStartFirst.Go]).
     */
    suspend fun startFirst(
        item: SportsLiveItem,
        first: Stream?,
        playable: suspend (Stream) -> Boolean,
        nextLink: suspend (tried: Set<String>) -> Stream?,
        mayReveal: () -> Boolean
    ): SportsLiveStartFirst

    /**
     * [job] (a quiet lookup and start, no dialog over the video) ends on Back, like the attempt itself: Back then runs
     * [onCancel] (the screen's own dismiss, so no dialog or state is left behind).
     */
    fun track(job: Job?, onCancel: () -> Unit)

    /** #841: the switch to [item] ended after its game was shown but before its player opened: that game is let go, unheard. */
    fun abandon(item: SportsLiveItem)
}

/**
 * The app's one background start (#804, #824): its rule inputs, the hidden player and the exits that end it (Back, a screen
 * change, the app leaving, picture-in-picture, a profile switch). [watching] is what plays now (set by the alerts host).
 */
@OptIn(UnstableApi::class)
internal object SportsLiveSwitchFirst : SportsLiveSwitchFirstPort {

    /** What plays now, as the alerts host reads it ([SportsLiveAlertSwitchGate.protects]). */
    @Volatile
    var watching: SportsLiveWatching = SportsLiveWatching()

    private var appContext: Context? = null
    private val force = SportsLiveForceSwitch()
    private var tracked: Job? = null
    private var onTrackedCancel: (() -> Unit)? = null
    private val exits = SportsLiveSwitchExits()

    private val runner = SportsLiveBackgroundStart(
        newPlayer = { SportsLiveExoHiddenPlayer(checkNotNull(appContext)) },
        // #840/#848: the first decoder this TV cannot give a hidden player ends background starts for this session only
        // (later switches use the fallback B); it is not saved, the hidden player's report is no proof of the TV's limit.
        onDecoderLimit = SportsLiveBackgroundSession::noteDecoderFailure
    )

    /** The hidden player under way, for its invisible video view. */
    val hidden = runner.player

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** Whether a background start may run now (#824); false before the app's layer started it. */
    fun backgroundAllowed(): Boolean {
        val context = appContext ?: return false
        return SportsLiveBackgroundStartRule.allowed(
            enabled = SportsLiveBackgroundStartRule.ENABLED && !debugForcedOff(),
            dual = watching.dual,
            inPip = SportsLivePip.inPip.value,
            decoderLimitSeen = SportsLiveDecoderLimit.seen,
            lowMemory = lowMemory(context),
            sessionDecoderFailed = SportsLiveBackgroundSession.decoderFailed
        )
    }

    override fun mode(): SportsLiveSwitchMode =
        SportsLiveBackgroundStartRule.mode(SportsLiveAlertSwitchGate.protects(watching), backgroundAllowed())

    override fun forced(item: SportsLiveItem): Boolean = force.take(item.streamKey, System.currentTimeMillis())

    override fun noteUnverifiable(item: SportsLiveItem) = force.note(item.streamKey, System.currentTimeMillis())

    override fun track(job: Job?, onCancel: () -> Unit) {
        tracked = job
        onTrackedCancel = onCancel
    }

    override suspend fun startFirst(
        item: SportsLiveItem,
        first: Stream?,
        playable: suspend (Stream) -> Boolean,
        nextLink: suspend (tried: Set<String>) -> Stream?,
        mayReveal: () -> Boolean
    ): SportsLiveStartFirst {
        exits.begin()
        sayTrying(item)
        SportsLiveDebugTiming.log { "bgStart begin heapMb=${Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) shr 20 }}" }
        var shown = false
        val outcome = try {
            runner.attempt(item, first, playable, nextLink) { _, player ->
                if (!mayReveal()) return@attempt false
                reveal(item, player)
                shown = true
                true
            }
        } catch (e: CancellationException) {
            // #841: the caller was cancelled as the game was shown: it is let go, never left playing unseen.
            if (shown) abandon(item)
            throw e
        }
        SportsLiveDebugTiming.log { "bgStart end ${outcome::class.simpleName}" }
        return outcome
    }

    override fun abandon(item: SportsLiveItem) {
        SportsLiveFullScreenHold.releaseUnclaimed(item.id)
    }

    /** Ends what is under way (the quiet lookup and the attempt); nothing switches. */
    fun cancel() {
        val dismiss = onTrackedCancel.takeIf { tracked?.isActive == true }
        tracked?.cancel()
        tracked = null
        onTrackedCancel = null
        dismiss?.invoke()
        runner.cancel()
    }

    private fun busy(): Boolean = runner.active || tracked?.isActive == true

    /** Back while a switch is under way only ends it (consumed, its key-up too); false otherwise. */
    fun onKey(event: KeyEvent): Boolean =
        exits.onKey(event.keyCode, event.action == KeyEvent.ACTION_DOWN, busy(), ::cancel)

    /** The screen on top is [entryId] now: an attempt begun on another screen ends (the viewer moved on). */
    fun onScreen(entryId: String?) {
        if (exits.onScreen(entryId) && runner.active) runner.cancel()
    }

    /**
     * The game drew its first frame: its picture is copied and the player is held, still silent, for the game's full
     * player (#39 hold, shared with #814). Only when that player opens and claims it does its sound come on; the opening
     * player stops the mini player itself (#839, #841). Never claimed: let go unheard.
     */
    private fun reveal(item: SportsLiveItem, player: SportsLiveExoHiddenPlayer) {
        val context = appContext
        val exo = player.handOver()
        SportsLiveFullScreenHold.captureStill(exo, player.view)
        SportsLiveFullScreenHold.holdForSwitch(item.id, exo) {
            exo.trackSelectionParameters = sportsLiveHiddenTracks(exo.trackSelectionParameters, silent = false)
            exo.volume = 1f
            if (context != null) com.nuvio.tv.core.debug.TestMute.applyTo(context, exo, "bgstart") // debug-only test mute
        }
    }

    private fun sayTrying(item: SportsLiveItem) {
        val context = appContext ?: return
        val still = (SportsLiveMiniPlayers.controller.state.value as? SportsLiveMiniState.Playing)?.item?.displayName
            ?: watching.playingTitle
        val title = if (still.isNullOrBlank()) {
            context.getString(R.string.sports_live_trying, item.displayName)
        } else {
            context.getString(R.string.sports_live_trying_still_on, item.displayName, still)
        }
        SportsLiveToasts.show(SportsLiveToastKind.INFO, title)
    }

    private fun lowMemory(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        // The system's own low-memory state, not isLowRamDevice: a 2 GB TV is not a "Go" device and must not lose A for good.
        return runCatching { ActivityManager.MemoryInfo().also(manager::getMemoryInfo).lowMemory }.getOrDefault(false)
    }

    /** Debug builds only: `adb shell setprop debug.nuvio.bg_start 0` forces the fallback B (#804 Q6). */
    private fun debugForcedOff(): Boolean = BuildConfig.IS_DEBUG_BUILD && runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "debug.nuvio.bg_start") as? String
    }.getOrNull() == "0"
}

/** The hidden ExoPlayer of a background start (#804): the light player, silent, no audio focus, drawing into an invisible view. */
@OptIn(UnstableApi::class)
internal class SportsLiveExoHiddenPlayer(private val appContext: Context) : SportsLiveHiddenPlayer {
    private val exo: ExoPlayer = buildSportsLiveLightPlayer(appContext).apply {
        // No setAudioAttributes(..., handleAudioFocus = true) (SportsLiveHiddenAudio.HANDLES_AUDIO_FOCUS): it never takes
        // the focus from what plays (#824).
        volume = SportsLiveHiddenAudio.VOLUME
        // #838: passthrough audio ignores the volume, so the audio track is off until the game is shown.
        trackSelectionParameters = sportsLiveHiddenTracks(trackSelectionParameters, silent = true)
    }
    private var onNoDecoderNow: (() -> Unit)? = null
    private var listener: Player.Listener? = null
    private var handedOver = false

    /** The invisible view it draws into while hidden. */
    var view: TextureView? = null
        private set

    fun attach(textureView: TextureView) {
        view = textureView
        if (!handedOver) exo.setVideoTextureView(textureView)
    }

    fun detach(textureView: TextureView) {
        if (view === textureView) view = null
        runCatching { exo.clearVideoTextureView(textureView) }
    }

    override fun play(stream: Stream, onFirstFrame: () -> Unit, onFailed: () -> Unit, onNoDecoder: () -> Unit): Boolean {
        val url = stream.getStreamUrl() ?: return false
        listener?.let(exo::removeListener)
        onNoDecoderNow = onNoDecoder
        // #840: a second decoder beside what plays: the full player's decoder recovery may take it back (ends this start).
        SportsLiveSecondDecoders.hold(this) { onNoDecoderNow?.invoke() }
        val next = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (listener === this) onFirstFrame()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (listener !== this) return
                // #840: no decoder for it is this TV's limit, never the link's fault: no link mark.
                if (error.isDecoderInitFailure()) {
                    onNoDecoder()
                    return
                }
                // Why the link failed, for the stream lists' marks (#166); never a "no stream" mark for the game.
                noteSportsLiveLinkError(stream, url, error)
                onFailed()
            }
        }
        listener = next
        exo.addListener(next)
        exo.playSportsLiveStream(appContext, PlayerMediaSourceFactory(appContext), stream, url)
        return true
    }

    /** The player, now the full player's to hold (no longer released here). */
    fun handOver(): ExoPlayer {
        handedOver = true
        // Held now: the full player's recovery lets the hold go itself.
        SportsLiveSecondDecoders.drop(this)
        listener?.let(exo::removeListener)
        listener = null
        return exo
    }

    override fun release() {
        SportsLiveSecondDecoders.drop(this)
        if (handedOver) return
        listener?.let(exo::removeListener)
        listener = null
        exo.release()
    }
}

/**
 * The hidden player's view (#804), app-wide above the screens: full size but all but invisible, so the decoder draws real
 * frames (the first frame is the proof) and its picture can be copied at the switch. [screenId] is the screen on top.
 */
@Composable
fun SportsLiveSwitchFirstLayer(screenId: String?) {
    SportsLiveSwitchFirst.init(LocalContext.current)
    LaunchedEffect(screenId) { SportsLiveSwitchFirst.onScreen(screenId) }
    val player by SportsLiveSwitchFirst.hidden.collectAsState()
    val hidden = player ?: return
    key(hidden) {
        AndroidView(
            factory = { context -> TextureView(context).also(hidden::attach) },
            onRelease = { view -> hidden.detach(view) },
            // Not 0: a fully transparent view may not be drawn at all, and its decoder would then draw no frame.
            modifier = Modifier.fillMaxSize().alpha(HIDDEN_ALPHA)
        )
    }
}

private const val HIDDEN_ALPHA = 0.01f

/**
 * #804 / #732: the exits a switch under way watches. Back (key-down while [onKey] is told it is busy) ends it and is
 * consumed with its key-up, so the screen under it never sees that Back; a screen change after [begin] ends it too.
 */
internal class SportsLiveSwitchExits {
    private var screen: String? = null
    private var screenAtStart: String? = null
    private var eatBackUp = false

    /** A switch starts now, on the screen on top. */
    fun begin() {
        screenAtStart = screen
    }

    /** [keyCode] down ([down]) or up; true when consumed. A Back down while [busy] runs [cancel]. */
    fun onKey(keyCode: Int, down: Boolean, busy: Boolean, cancel: () -> Unit): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return false
        if (!down) {
            if (!eatBackUp) return false
            eatBackUp = false
            return true
        }
        if (!busy) return false
        eatBackUp = true
        cancel()
        return true
    }

    /** The screen on top is [entryId] now; true when it is not the one the switch began on. */
    fun onScreen(entryId: String?): Boolean {
        screen = entryId
        return screenAtStart != entryId
    }
}
