package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate
import com.nuvio.tv.ui.screens.sportslive.SportsLiveSettledScene
import com.nuvio.tv.ui.screens.sportslive.sportsLiveSettledScene
import com.nuvio.tv.ui.util.StableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #1281 round 2 (review B1, B2): what Modern Home's hero keeps showing from before a gate change, read the way the hero
 * reads it. B1: HeroTitleBlock's held title while paging fast. B2: derivedStateOf around the settled hero scene.
 * Cases from the round 2 plan on the issue; each test names its case.
 */
class ModernHeroGateReadsTest {
    private var stamp = SportsLiveReplayGate.Stamp(changes = 1, activeProfile = 1, ruleEpoch = 1)
    // The gate's change count as Compose state (what collectAsState gives the composable).
    private val changes = mutableLongStateOf(1L)

    private val replay = scene(backdrop = "https://example.invalid/replay.jpg", title = "Hidden Replay")
    private val other = scene(backdrop = "https://example.invalid/other.jpg", title = "Other Movie")
    // The focused card the user paged to: still loading (no preview, no backdrop yet).
    private val loading = scene(backdrop = null, title = null).copy(enrichmentActive = true)

    private fun gateChanges() {
        stamp = stamp.copy(changes = stamp.changes + 1)
        changes.longValue = stamp.changes
    }

    // B1: HeroTitleBlock's held title (upstream stablePreview), judged as the block shows it.
    private val heldTitle = SportsLiveSettledScene<HeroPreview>({ it }) { stamp }

    @Test
    fun `B1a - the held title is gone after a gate change while paging fast and on the next frame`() {
        val title = replay.preview!!
        assertEquals(title, heldTitle.settle(title))
        // Rapid nav: the block gets no preview and shows its held one.
        assertEquals(title, heldTitle.settle(title))
        gateChanges()
        assertNull(heldTitle.settle(title))
        assertNull(heldTitle.settle(title))
    }

    @Test
    fun `B1b - a new title after the gate change is held again`() {
        heldTitle.settle(replay.preview)
        gateChanges()
        assertNull(heldTitle.settle(replay.preview))
        assertEquals(other.preview, heldTitle.settle(other.preview))
        assertEquals(other.preview, heldTitle.settle(other.preview))
    }

    @Test
    fun `B1c - with no gate change the held title stays while paging fast`() {
        heldTitle.settle(replay.preview)
        assertEquals(replay.preview, heldTitle.settle(replay.preview))
        assertEquals(replay.preview, heldTitle.settle(replay.preview))
    }

    // B2: the settled hero scene, read through derivedStateOf like ModernHeroMediaLayer's rawBackdrop.
    private val ref = sportsLiveSettledScene<ModernHeroSceneState>(changes, { it.preview to it.heroBackdrop }) { stamp }

    private fun derivedBackdrop(isScrolling: Boolean, isRapidNav: Boolean) = derivedStateOf {
        resolveHeroSceneState(currentLive = loading, stable = ref[0], isScrolling = isScrolling, isRapidNav = isRapidNav)
            .heroBackdrop
    }

    @Test
    fun `B2a - paging fast the derived hero backdrop drops the replay after a gate change`() {
        ref[0] = replay
        val backdrop = derivedBackdrop(isScrolling = false, isRapidNav = true)
        assertEquals(replay.heroBackdrop, backdrop.value)
        gateChanges()
        assertNotEquals(replay.heroBackdrop, backdrop.value)
        assertNotEquals(replay.heroBackdrop, backdrop.value)
    }

    @Test
    fun `B2b - scrolling the derived hero backdrop drops the replay after a gate change`() {
        ref[0] = replay
        val backdrop = derivedBackdrop(isScrolling = true, isRapidNav = false)
        assertEquals(replay.heroBackdrop, backdrop.value)
        gateChanges()
        assertNull(backdrop.value)
    }

    @Test
    fun `B2c - with no gate change the derived hero backdrop stays frozen`() {
        ref[0] = replay
        val backdrop = derivedBackdrop(isScrolling = false, isRapidNav = true)
        assertEquals(replay.heroBackdrop, backdrop.value)
        assertEquals(replay.heroBackdrop, backdrop.value)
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
