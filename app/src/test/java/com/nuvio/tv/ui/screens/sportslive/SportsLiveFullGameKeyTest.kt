package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveChannelList
import com.nuvio.tv.core.sportslive.SportsLiveGameReadiness
import com.nuvio.tv.core.sportslive.SportsLiveLinkMarks
import com.nuvio.tv.core.sportslive.SportsLiveReadyMark
import com.nuvio.tv.core.sportslive.SportsLiveWorkingLinks
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.sportslive.dual.SportsLiveSecondGame
import com.nuvio.tv.ui.screens.sportslive.dual.dualItem
import com.nuvio.tv.ui.screens.sportslive.dual.sportsLiveNoStreamIds
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #433 (Gemini C1, rest of #278): two addons can list different games under the same raw id. Ready marks, link marks
 * and the working links are kept by the full game key ([SportsLiveItem.streamKey], addon|id), and the full player
 * carries that key ([SportsLiveExtraSources.gameKeyFor]), so a mark never lands on the other addon's game.
 */
class SportsLiveFullGameKeyTest {

    // Same raw id "123", two addons, two different games.
    private val a: SportsLiveItem = dualItem("123")
    private val b: SportsLiveItem = dualItem("123").copy(addonId = "other", addonName = "other")
    private var now = 5_000_000L
    private val readiness = SportsLiveGameReadiness(nowMs = { now })

    private fun link(name: String) = Stream(
        name = name, title = null, description = null, url = "https://cdn.example.invalid/$name.m3u8", ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "addon", addonLogo = null
    )

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveLinkMarks.shared.clear()
    }

    @After
    fun tearDown() {
        SportsLiveExtraSources.reset()
        SportsLiveLinkMarks.shared.clear()
    }

    @Test
    fun `a Ready mark stays on its own addon's game when another addon uses the same raw id (433)`() {
        assertEquals(a.id, b.id)
        readiness.ready(a.streamKey, link("a"))
        assertEquals(SportsLiveReadyMark.READY, readiness.of(a))
        assertEquals(link("a"), readiness.heldLink(a))
        assertNull(readiness.of(b))
        assertNull(readiness.heldLink(b))

        readiness.noStream(b.streamKey)
        assertEquals(SportsLiveReadyMark.NO_STREAM, readiness.of(b))
        assertEquals(SportsLiveReadyMark.READY, readiness.of(a))
    }

    @Test
    fun `checking and my games are kept by the full game key (433)`() = runTest {
        readiness.whileChecking(a.streamKey) {
            assertTrue(readiness.isChecking(a))
            assertFalse(readiness.isChecking(b))
        }
        readiness.ready(a.streamKey, link("a"))
        readiness.ready(b.streamKey, link("b"))
        readiness.setMine(setOf(b.streamKey))
        assertNull(readiness.rowOf(a))
        assertEquals(SportsLiveReadyMark.READY, readiness.rowOf(b))
    }

    @Test
    fun `a failed link takes away only its own game's Ready mark (433)`() {
        val links = SportsLiveWorkingLinks(nowMs = { now }, readiness = readiness)
        val shared = link("shared")
        readiness.ready(a.streamKey, shared)
        readiness.ready(b.streamKey, shared)
        links.failed(b.streamKey, shared.url)
        assertEquals(SportsLiveReadyMark.READY, readiness.of(a))
        assertNull(readiness.of(b))
    }

    @Test
    fun `the full player carries the game key of the card it plays, not its raw id (433)`() {
        SportsLiveExtraSources.markSportsPlayback(b.id, b)
        assertEquals(b.streamKey, SportsLiveExtraSources.gameKeyFor(b.id))
        // Content with no card behind it keeps its own id.
        SportsLiveExtraSources.markSportsPlayback("detail-only")
        assertEquals("detail-only", SportsLiveExtraSources.gameKeyFor("detail-only"))
        assertNull(SportsLiveExtraSources.gameKeyFor(null))
    }

    @Test
    fun `a Detail page playing under another id carries its card's game key (433)`() {
        SportsLiveExtraSources.markSportsPlayback(b.id, b)
        SportsLiveExtraSources.markSportsPlayback("meta-id", gameKey = SportsLiveExtraSources.gameKeyFor(b.id))
        assertEquals(b.streamKey, SportsLiveExtraSources.gameKeyFor("meta-id"))
    }

    @Test
    fun `a dead channel by its link marks is judged by the full game key (433)`() {
        SportsLiveLinkMarks.shared.failed(a.streamKey, link("a").url)
        assertTrue(SportsLiveChannelList.deadByMarks(a))
        assertFalse(SportsLiveChannelList.deadByMarks(b))
    }

    @Test
    fun `No stream yet on one addon's game never skips the other addon's game with the same raw id (433)`() {
        val current = dualItem("now")
        readiness.noStream(a.streamKey)
        val noStream = sportsLiveNoStreamIds(listOf(a, b), readiness, SportsLiveWorkingLinks(nowMs = { now }))
        assertEquals(setOf(a.streamKey), noStream)
        val next = SportsLiveSecondGame.nextAfterFailure(
            current = current,
            lineup = listOf(current, a, b),
            scores = emptyMap(),
            finishedKeys = emptySet(),
            tried = setOf(current.id),
            noStream = noStream
        )
        assertEquals(b.streamKey, next?.streamKey)
    }
}
