package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveBackgroundSession
import com.nuvio.tv.core.sportslive.SportsLiveBackgroundStartRule
import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveDualAvailable
import com.nuvio.tv.ui.screens.sportslive.preview.SportsLiveDecoderLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #804 / #824: a game starts in a hidden player while what plays goes on, and is shown only at its first frame. */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveBackgroundStartTest {

    /** What a link does in the fake player: draws its first frame or fails after [afterMs]; never: neither. */
    private sealed interface Behaviour {
        val afterMs: Long

        data class Frame(override val afterMs: Long) : Behaviour
        data class Fail(override val afterMs: Long) : Behaviour
        data class NoDecoder(override val afterMs: Long) : Behaviour
        data object Never : Behaviour {
            override val afterMs = 0L
        }
    }

    private class FakePlayer(private val scope: CoroutineScope, private val script: Map<String, Behaviour>) : SportsLiveHiddenPlayer {
        val played = mutableListOf<String>()
        var releases = 0
        private var pending: Job? = null

        override fun play(stream: Stream, onFirstFrame: () -> Unit, onFailed: () -> Unit, onNoDecoder: () -> Unit): Boolean {
            val url = stream.url ?: return false
            played += url
            pending?.cancel()
            pending = when (val behaviour = script[url] ?: Behaviour.Never) {
                is Behaviour.Frame -> scope.launch { delay(behaviour.afterMs); onFirstFrame() }
                is Behaviour.Fail -> scope.launch { delay(behaviour.afterMs); onFailed() }
                is Behaviour.NoDecoder -> scope.launch { delay(behaviour.afterMs); onNoDecoder() }
                Behaviour.Never -> null
            }
            return true
        }

        override fun release() {
            releases++
            pending?.cancel()
        }
    }

    private val players = mutableListOf<FakePlayer>()
    private val revealed = mutableListOf<Pair<Stream, FakePlayer>>()
    private var mayReveal = true
    private var limitsNoted = 0

    private fun TestScope.runner(script: Map<String, Behaviour>) = SportsLiveBackgroundStart(
        newPlayer = { FakePlayer(backgroundScope, script).also { players += it } },
        onDecoderLimit = { limitsNoted++ }
    )

    /** The links after the first, in order, each once. */
    private fun next(vararg links: Stream): suspend (Set<String>) -> Stream? = { tried ->
        links.firstOrNull { it.url!! !in tried }
    }

    private suspend fun SportsLiveBackgroundStart<FakePlayer>.go(
        first: Stream?,
        nextLink: suspend (Set<String>) -> Stream? = { null },
        playable: suspend (Stream) -> Boolean = { it !== NEEDS_PREPARATION }
    ) = attempt(GAME, first, playable, nextLink) { stream, player ->
        if (!mayReveal) return@attempt false
        revealed += stream to player
        true
    }

    @Test
    fun `switch_reveals_only_on_target_first_frame`() = runTest {
        val start = runner(mapOf(A.url!! to Behaviour.Frame(2_000)))
        val outcome = async { start.go(A) }
        advanceTimeBy(1_999)
        runCurrent()
        assertTrue("nothing shown before the first frame", revealed.isEmpty())
        assertEquals(GAME, start.trying.value)
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Go(A), outcome.await())
        assertEquals(listOf(A to players.single()), revealed)
        assertEquals("a shown player is the full player's now, never released here", 0, players.single().releases)
        assertNull(start.trying.value)
        assertNull(start.player.value)
    }

    @Test
    fun `a link that fails moves on to the next, which is shown at its first frame`() = runTest {
        val start = runner(mapOf(A.url!! to Behaviour.Fail(500), B.url!! to Behaviour.Frame(1_000)))
        val outcome = async { start.go(A, next(A, B)) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Go(B), outcome.await())
        assertEquals(listOf(A.url, B.url), players.single().played)
        assertEquals(1, players.size)
    }

    @Test
    fun `a link that never draws is given up after its own limit and the next is tried`() = runTest {
        val start = runner(mapOf(B.url!! to Behaviour.Frame(100)))
        val outcome = async { start.go(A, next(A, B)) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Go(B), outcome.await())
        assertEquals(SportsLiveBackgroundStart.LINK_MS + 100, currentTime)
    }

    @Test
    fun `background_attempt_cap_keeps_current`() = runTest {
        // Every link fails slowly: the whole attempt stops at its cap, what plays stays, and nothing runs after.
        val links = (1..10).map { link("https://cdn.example.invalid/$it.m3u8") }
        val start = runner(links.associate { it.url!! to Behaviour.Fail(5_000) })
        val outcome = async { start.go(links.first(), next(*links.toTypedArray())) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Failed, outcome.await())
        assertEquals(SportsLiveBackgroundStart.CAP_MS, currentTime)
        assertTrue(revealed.isEmpty())
        assertEquals("released exactly once", 1, players.single().releases)
        val tried = players.single().played.size
        advanceTimeBy(60_000)
        assertEquals("no work after the cap", tried, players.single().played.size)
    }

    @Test
    fun `a first frame after the cap is never shown`() = runTest {
        val start = runner(mapOf(A.url!! to Behaviour.Frame(SportsLiveBackgroundStart.CAP_MS + 1)))
        val outcome = async { start.go(A) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Failed, outcome.await())
        assertTrue(revealed.isEmpty())
        assertEquals(1, players.single().releases)
    }

    @Test
    fun `every link failing ends with no working stream, and the player is released once`() = runTest {
        val start = runner(mapOf(A.url!! to Behaviour.Fail(100), B.url!! to Behaviour.Fail(100)))
        val outcome = async { start.go(A, next(A, B)) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Failed, outcome.await())
        assertEquals(1, players.single().releases)
    }

    @Test
    fun `links that need preparation are never tried, and with nothing else the game cannot be checked (Q2)`() = runTest {
        val start = runner(emptyMap())
        val outcome = async { start.go(NEEDS_PREPARATION) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Unverifiable, outcome.await())
        assertTrue(players.single().played.isEmpty())
        assertEquals(1, players.single().releases)
    }

    @Test
    fun `a link that needs preparation is passed over for the next playable one`() = runTest {
        val start = runner(mapOf(B.url!! to Behaviour.Frame(10)))
        var asked: Set<String>? = null
        val outcome = async {
            start.go(NEEDS_PREPARATION, { tried -> asked = tried; B.takeIf { B.url!! !in tried } })
        }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Go(B), outcome.await())
        assertEquals(listOf(B.url), players.single().played)
        assertTrue("the passed-over link counts as tried", NEEDS_PREPARATION.url!! in asked.orEmpty())
    }

    @Test
    fun `background_attempt_cancelled_on_back and the player is released once`() = runTest {
        val start = runner(emptyMap())
        val outcome = async { start.go(A) }
        runCurrent()
        assertTrue(start.active)
        start.cancel()
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Cancelled, outcome.await())
        assertEquals(1, players.single().releases)
        assertFalse(start.active)
        assertTrue(revealed.isEmpty())
    }

    @Test
    fun `background_attempt_on_second_watch_latest_wins`() = runTest {
        val start = runner(mapOf(B.url!! to Behaviour.Frame(1_000)))
        val first = async { start.go(A) }
        runCurrent()
        val second = async { start.go(B) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Cancelled, first.await())
        assertEquals(SportsLiveStartFirst.Go(B), second.await())
        assertEquals(1, players[0].releases)
        assertEquals(0, players[1].releases)
        assertEquals(listOf(B to players[1]), revealed)
    }

    @Test
    fun `a switch gone stale at the first frame shows nothing and lets the player go`() = runTest {
        mayReveal = false
        val start = runner(mapOf(A.url!! to Behaviour.Frame(10)))
        val outcome = async { start.go(A) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.Cancelled, outcome.await())
        assertTrue(revealed.isEmpty())
        assertEquals(1, players.single().releases)
    }

    @Test
    fun `the caller's own cancellation ends the attempt and releases the player`() = runTest {
        val start = runner(emptyMap())
        val caller = launch { start.go(A) }
        runCurrent()
        caller.cancel()
        advanceUntilIdle()
        assertEquals(1, players.single().releases)
        assertFalse(start.active)
    }

    @Test
    fun `a missing decoder ends the start at once as this TV's limit, never as a dead link, and tries no other link (840)`() = runTest {
        val start = runner(mapOf(A.url!! to Behaviour.NoDecoder(300), B.url!! to Behaviour.Frame(10)))
        val outcome = async { start.go(A, next(A, B)) }
        advanceUntilIdle()
        assertEquals(SportsLiveStartFirst.NoDecoder, outcome.await())
        assertEquals(1, limitsNoted)
        assertEquals("no other link tried", listOf(A.url), players.single().played)
        assertEquals(1, players.single().releases)
        assertTrue(revealed.isEmpty())
    }

    @Test
    fun `the hidden player plays with its audio track off until it is shown, so passthrough sound is off too (838)`() {
        val base = androidx.media3.common.TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
        val hidden = sportsLiveHiddenTracks(base, silent = true)
        assertTrue(androidx.media3.common.C.TRACK_TYPE_AUDIO in hidden.disabledTrackTypes)
        val shown = sportsLiveHiddenTracks(hidden, silent = false)
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in shown.disabledTrackTypes)
    }

    @Test
    fun `hidden_player_never_takes_audio_focus`() {
        // The hidden player is silent and never asks for the audio focus until it is shown (824).
        assertEquals(0f, SportsLiveHiddenAudio.VOLUME)
        assertFalse(SportsLiveHiddenAudio.HANDLES_AUDIO_FOCUS)
    }

    @Test
    fun `Back while a switch runs only ends it, its key-up is eaten too, and Back otherwise goes to the screen`() {
        val exits = SportsLiveSwitchExits()
        var cancels = 0
        assertFalse(exits.onKey(BACK, down = true, busy = false) { cancels++ })
        assertFalse(exits.onKey(BACK, down = false, busy = false) { cancels++ })
        assertTrue(exits.onKey(BACK, down = true, busy = true) { cancels++ })
        assertTrue("its key-up never reaches the screen", exits.onKey(BACK, down = false, busy = false) { cancels++ })
        assertEquals(1, cancels)
        assertFalse("another key", exits.onKey(OK, down = true, busy = true) { cancels++ })
        assertEquals(1, cancels)
    }

    @Test
    fun `background_attempt_cancelled_on_screen_change, home, mini expand or dual included`() {
        val exits = SportsLiveSwitchExits()
        exits.onScreen("section")
        exits.begin()
        assertFalse("same screen", exits.onScreen("section"))
        assertTrue("the player opened (mini expand), dual, Home or Back to another screen", exits.onScreen("player"))
    }

    @Test
    fun `a hidden player with no decoder ends background starts for the session and saves no limit`() = runTest {
        SportsLiveBackgroundSession.reset()
        SportsLiveDecoderLimit.reset()
        try {
            val start = SportsLiveBackgroundStart(
                newPlayer = { FakePlayer(backgroundScope, mapOf(A.url!! to Behaviour.NoDecoder(10))).also { players += it } },
                onDecoderLimit = SportsLiveBackgroundSession::noteDecoderFailure
            )
            assertTrue(SportsLiveBackgroundStartRule.allowed(true, false, false, false, false, SportsLiveBackgroundSession.decoderFailed))
            val outcome = async { start.go(A) }
            advanceUntilIdle()
            assertEquals(SportsLiveStartFirst.NoDecoder, outcome.await())
            // Dual screen and the saved limit are not touched by the hidden player's failure (#848).
            assertFalse(SportsLiveDecoderLimit.seen)
            assertTrue(sportsLiveDualAvailable())
            // The second background start in the same session is skipped: the switch takes the ordinary path.
            assertTrue(SportsLiveBackgroundSession.decoderFailed)
            val allowed = SportsLiveBackgroundStartRule.allowed(true, false, false, false, false, SportsLiveBackgroundSession.decoderFailed)
            assertFalse(allowed)
            assertEquals(SportsLiveSwitchMode.CHECK, SportsLiveBackgroundStartRule.mode(protects = true, allowed = allowed))
        } finally {
            SportsLiveBackgroundSession.reset()
        }
    }

    @Test
    fun `a preview decoder failure still saves the limit and turns the dual offers off`() {
        SportsLiveDecoderLimit.reset()
        try {
            SportsLiveDecoderLimit.note()
            assertTrue(SportsLiveDecoderLimit.seen)
            assertFalse(sportsLiveDualAvailable())
            assertFalse(SportsLiveBackgroundSession.decoderFailed)
        } finally {
            SportsLiveDecoderLimit.reset()
        }
    }

    private companion object {
        const val BACK = 4 // KeyEvent.KEYCODE_BACK
        const val OK = 23 // KeyEvent.KEYCODE_DPAD_CENTER

        fun link(url: String) = Stream(
            name = "Live", title = null, description = null, url = url, ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "a", addonLogo = null
        )

        val A = link("https://cdn.example.invalid/a.m3u8")
        val B = link("https://cdn.example.invalid/b.m3u8")
        val NEEDS_PREPARATION = link("https://server.example.invalid/prepare")

        val GAME = SportsLiveItem(
            meta = MetaPreview(
                id = "game", type = ContentType.UNKNOWN, rawType = "sport", name = "A vs B", poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
                releaseInfo = "LIVE", imdbRating = null, genres = emptyList()
            ),
            addonId = "a", addonName = "a", addonBaseUrl = "https://a.example.invalid", catalogKey = "a_sport_live",
            catalogName = "Live", kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = null
        )
    }
}
