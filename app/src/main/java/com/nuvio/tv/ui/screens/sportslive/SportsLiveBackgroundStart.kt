package com.nuvio.tv.ui.screens.sportslive

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import com.nuvio.tv.core.sportslive.SportsLiveStreamThresholds
import com.nuvio.tv.core.sportslive.SportsLiveWorkingLinks
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/** What starting a game in the background while something plays came to (#804). */
sealed interface SportsLiveStartFirst {
    /** Switch now, on [stream]: it drew its first frame in the hidden player (now held for the full player), or nothing needed protecting. */
    data class Go(val stream: Stream) : SportsLiveStartFirst

    /** Links were tried and none drew a frame within the cap: what plays stays ("No working stream for X yet"). */
    data object Failed : SportsLiveStartFirst

    /** No link a hidden player can try (debrid, server, YouTube only): what plays stays, Watch again forces (Q2). */
    data object Unverifiable : SportsLiveStartFirst

    /** A newer switch, Back, a screen change, the app leaving or a stale start ended it: nothing happens. */
    data object Cancelled : SportsLiveStartFirst

    /**
     * This TV could not run a second decoder beside what plays (#840): the limit is noted, no link is marked, and this
     * switch goes the fallback B way (checked first, or as before #804).
     */
    data object NoDecoder : SportsLiveStartFirst
}

/**
 * The hidden player of a background start (#804): silent and without audio focus until it is shown ([SportsLiveHiddenAudio]).
 * [play] starts a link and reports its first rendered frame ([onFirstFrame]), a failure of the link ([onFailed]) or no
 * decoder for it on this TV ([onNoDecoder], the device's fault, never the link's, #840); false when the link has no url.
 * [release] frees it.
 */
internal interface SportsLiveHiddenPlayer {
    fun play(stream: Stream, onFirstFrame: () -> Unit, onFailed: () -> Unit, onNoDecoder: () -> Unit): Boolean
    fun release()
}

/** #824: how a hidden player sounds until it is shown: silent, and it never asks for audio focus. */
internal object SportsLiveHiddenAudio {
    const val VOLUME = 0f
    const val HANDLES_AUDIO_FOCUS = false
}

/**
 * #838: [params] with the audio track off while the hidden player is [silent] (passthrough AC3/E-AC3 ignores the volume),
 * on again once it is shown.
 */
internal fun sportsLiveHiddenTracks(params: TrackSelectionParameters, silent: Boolean): TrackSelectionParameters =
    params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, silent).build()

/**
 * #804 true make before break: [attempt] plays a game's links one after another in a hidden player ([newPlayer]) while what
 * plays goes on, until one draws its first frame; [reveal] then gets that player (true: it took it over, so it is not
 * released here). Each link gets up to [linkMs] to start, the whole attempt [capMs] (#824). One attempt at a time: a newer
 * one, or [cancel], ends the one before ([SportsLiveStartFirst.Cancelled]). The player is released exactly once unless
 * revealed. Main thread only.
 */
internal class SportsLiveBackgroundStart<P : SportsLiveHiddenPlayer>(
    private val newPlayer: () -> P,
    private val capMs: Long = CAP_MS,
    private val linkMs: Long = LINK_MS,
    /** This TV showed it cannot run a second decoder (#840, #106): noted once for every later switch. */
    private val onDecoderLimit: () -> Unit = {},
    private val keyOf: (Stream) -> String? = { SportsLiveWorkingLinks.linkKey(it.getStreamUrl()) }
) {
    companion object {
        /** The longest a background start may take before what plays simply stays (#824). */
        const val CAP_MS = 12_000L

        /** The longest one link may take to draw its first frame before the next is tried. */
        const val LINK_MS = SportsLiveStreamThresholds.NO_FIRST_FRAME_AFTER_FAILED_REQUEST_MS
    }

    private var running: Job? = null

    private val _player = MutableStateFlow<P?>(null)

    /** The hidden player of the attempt under way, for its (invisible) video view; null when none runs. */
    val player: StateFlow<P?> = _player.asStateFlow()

    private val _trying = MutableStateFlow<SportsLiveItem?>(null)

    /** The game being started in the background; null when none is. */
    val trying: StateFlow<SportsLiveItem?> = _trying.asStateFlow()

    val active: Boolean get() = running?.isActive == true

    /** Ends the attempt under way, if any: nothing switches, its player is released. */
    fun cancel() {
        running?.cancel()
    }

    /**
     * Starts [item] in the background: [first] (the lookup's link) when [playable], then the next links from [nextLink]
     * (given the links tried). [reveal] is called at the first frame with the link and the player; it returns false when
     * the switch went stale meanwhile.
     */
    suspend fun attempt(
        item: SportsLiveItem,
        first: Stream?,
        playable: suspend (Stream) -> Boolean,
        nextLink: suspend (tried: Set<String>) -> Stream?,
        reveal: suspend (Stream, P) -> Boolean
    ): SportsLiveStartFirst = coroutineScope {
        val work = async { run(item, first, playable, nextLink, reveal) }
        running?.cancel()
        running = work
        try {
            work.await()
        } catch (e: CancellationException) {
            // Only this attempt was ended (a newer one, cancel()); the caller's own cancellation passes on.
            if (!currentCoroutineContext().isActive) throw e
            SportsLiveStartFirst.Cancelled
        } finally {
            if (running === work) running = null
        }
    }

    private suspend fun run(
        item: SportsLiveItem,
        first: Stream?,
        playable: suspend (Stream) -> Boolean,
        nextLink: suspend (tried: Set<String>) -> Stream?,
        reveal: suspend (Stream, P) -> Boolean
    ): SportsLiveStartFirst {
        val player = newPlayer()
        var kept = false
        _player.value = player
        _trying.value = item
        try {
            val tried = HashSet<String>()
            var anyTried = false
            var noDecoder = false
            val drew = withTimeoutOrNull(capMs) {
                var link: Stream? = first?.takeIf { lead -> orNull { playable(lead) } == true }
                if (link == null) first?.let(keyOf)?.let(tried::add)
                if (link == null) link = orNull { nextLink(tried) }
                while (link != null) {
                    anyTried = true
                    keyOf(link)?.let(tried::add)
                    when (tryLink(player, link)) {
                        LinkStart.DREW -> return@withTimeoutOrNull link
                        LinkStart.NO_DECODER -> {
                            noDecoder = true
                            return@withTimeoutOrNull null
                        }
                        LinkStart.FAILED -> link = orNull { nextLink(tried) }
                    }
                }
                null
            }
            if (noDecoder) {
                onDecoderLimit()
                return SportsLiveStartFirst.NoDecoder
            }
            if (drew == null) return if (anyTried) SportsLiveStartFirst.Failed else SportsLiveStartFirst.Unverifiable
            kept = orNull { reveal(drew, player) } == true
            return if (kept) SportsLiveStartFirst.Go(drew) else SportsLiveStartFirst.Cancelled
        } finally {
            if (_player.value === player) _player.value = null
            if (_trying.value === item) _trying.value = null
            if (!kept) player.release()
        }
    }

    /** [block], or null when it fails: a broken lookup ends the attempt quietly, never the screen's scope. Cancellation passes. */
    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private enum class LinkStart { DREW, FAILED, NO_DECODER }

    /** Whether [link] drew its first frame within [linkMs], failed (or took longer), or found no decoder on this TV. */
    private suspend fun tryLink(player: P, link: Stream): LinkStart {
        val result = CompletableDeferred<LinkStart>()
        val started = player.play(
            link,
            onFirstFrame = { result.complete(LinkStart.DREW) },
            onFailed = { result.complete(LinkStart.FAILED) },
            onNoDecoder = { result.complete(LinkStart.NO_DECODER) }
        )
        if (!started) return LinkStart.FAILED
        return withTimeoutOrNull(linkMs) { result.await() } ?: LinkStart.FAILED
    }
}
