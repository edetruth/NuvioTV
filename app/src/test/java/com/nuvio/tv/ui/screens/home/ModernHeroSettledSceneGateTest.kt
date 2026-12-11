package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate
import com.nuvio.tv.ui.screens.sportslive.SportsLiveSettledScene
import com.nuvio.tv.ui.util.StableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * #1281: Modern Home's settled hero (heroSceneStateLambda's stableHeroRef) after a gate change. Cases from the plan on
 * the issue; each test names its case.
 */
class ModernHeroSettledSceneGateTest {
    private var stamp = SportsLiveReplayGate.Stamp(changes = 1, activeProfile = 1, ruleEpoch = 1)
    private val ref = SportsLiveSettledScene<ModernHeroSceneState>({ it.preview to it.heroBackdrop }) { stamp }

    private val replay = scene(backdrop = "https://example.invalid/replay.jpg", title = "Hidden Replay")
    private val other = scene(backdrop = "https://example.invalid/other.jpg", title = "Other Movie")
    private val empty = scene(backdrop = null, title = null)

    private fun gateChanges() {
        stamp = stamp.copy(changes = stamp.changes + 1)
    }

    @Test
    fun `case 1 - a settled replay is gone on the read after a gate change and on the next frame`() {
        ref[0] = replay
        gateChanges()
        assertNull(ref[0])
        assertNull(ref[0])
    }

    @Test
    fun `case 1b - a profile switch withdraws the settled scene too`() {
        ref[0] = replay
        stamp = stamp.copy(activeProfile = 2)
        assertNull(ref[0])
    }

    @Test
    fun `case 2 - scrolling after the gate hid the settled replay shows the live scene`() {
        ref[0] = replay
        gateChanges()
        val shown = resolveHeroSceneState(currentLive = empty, stable = ref[0], isScrolling = true, isRapidNav = false)
        assertSame(empty, shown)
    }

    @Test
    fun `case 3 - rapid horizontal nav after the gate hid the settled replay shows the live scene`() {
        ref[0] = replay
        gateChanges()
        val shown = resolveHeroSceneState(currentLive = empty, stable = ref[0], isScrolling = false, isRapidNav = true)
        assertSame(empty, shown)
    }

    @Test
    fun `case 4 - the replay still shown before Home is filtered is not settled again and the next scene is`() {
        ref[0] = replay
        gateChanges()
        // The lambda reads, then settles the live scene that still carries the replay (filtered state not here yet).
        assertNull(ref[0])
        ref[0] = replay
        assertNull(ref[0])
        // Filtered state arrives: live is empty, then focus lands on another card.
        val scrolled = resolveHeroSceneState(currentLive = empty, stable = ref[0], isScrolling = true, isRapidNav = false)
        assertSame(empty, scrolled)
        ref[0] = other
        assertEquals(other, ref[0])
    }

    @Test
    fun `case 5 - with no gate change the settled scene stays frozen as upstream`() {
        ref[0] = replay
        assertEquals(replay, ref[0])
        val shown = resolveHeroSceneState(currentLive = empty, stable = ref[0], isScrolling = true, isRapidNav = false)
        assertEquals(replay.preview, shown.preview)
        assertEquals(replay.heroBackdrop, shown.heroBackdrop)
    }

    @Test
    fun `case 5b - a scene settled after the gate change is kept under the new stamp`() {
        ref[0] = replay
        gateChanges()
        ref[0] = other
        assertEquals(other, ref[0])
        assertEquals(other, ref[0])
    }

    private fun scene(backdrop: String?, title: String?) = ModernHeroSceneState(
        heroBackdrop = backdrop,
        preview = title?.let {
            HeroPreview(
                title = it,
                logo = null,
                description = null,
                contentTypeText = null,
                yearText = null,
                imdbText = null,
                genres = StableList(),
                poster = null,
                backdrop = backdrop,
                imageUrl = backdrop
            )
        },
        enrichmentActive = false,
        shouldPlayTrailer = false,
        trailerFirstFrameRendered = false,
        trailerUrl = null,
        trailerAudioUrl = null,
        trailerPlaybackKey = null,
        trailerMuted = false,
        fullScreenBackdrop = false
    )
}
