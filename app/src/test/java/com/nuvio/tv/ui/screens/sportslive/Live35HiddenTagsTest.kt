package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.WhyKind
import com.nuvio.tv.core.sportslive.scores.WhyTag
import com.nuvio.tv.domain.model.SportsLiveTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.35 (#1032 item 1): a tag that is derived from the score (Close game, Close - late, Just scored, ...) shows only where
 * the score itself shows (the row's chip is Live or Final), so a hidden row never says how the game is going.
 */
class Live35HiddenTagsTest {

    private val card = AlertFixtures.item(isLive = true)
    private val close = AlertFixtures.live(home = 98, away = 100, clock = "1:00 - 4th")
    private val now = AlertFixtures.START + 60 * 60_000L
    private val tag = WhyTag(WhyKind.CLOSE_LATE, 1)

    private fun row(mode: ScoresMode, revealed: Set<String> = emptySet()) = scoreboardRows(
        listOf(card), SportsLiveTab.LIVE_NOW, mapOf(card.streamKey to close), mode, revealed, now,
        excitement = mapOf(card.streamKey to tag)
    ).single()

    @Test
    fun `under Show a close game carries its tags`() {
        val shown = row(ScoresMode.SHOW)
        assertTrue(shown.closeGame)
        assertNotNull(shown.excitement)
    }

    @Test
    fun `under Hide a row not yet revealed carries no score-derived tag`() {
        val hidden = row(ScoresMode.HIDE_UNTIL_FOCUSED)
        assertFalse("Close game tells how the game is going", hidden.closeGame)
        assertNull(hidden.excitement)
    }

    @Test
    fun `under Hide the tags come with the reveal, as the score does`() {
        val revealed = row(ScoresMode.HIDE_UNTIL_FOCUSED, setOf(card.streamKey))
        assertTrue(revealed.closeGame)
        assertEquals(tag, revealed.excitement)
    }
}
