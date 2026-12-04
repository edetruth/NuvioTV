package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveCarriers
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #785 (TV pass #784): Live now and its Your teams strip listed "Trail Blazers vs Jazz" twice, one row with Ready and
 * one without. The lists that keep rows from an earlier build (Live now while browsed or once shown, the focused card,
 * the mini player's game, the open player panel) kept a copy a later merge had folded into another card, as a second
 * row of the same game. The class: a kept row whose source a card of the new build now carries IS that card.
 */
class SportsLiveOneRowPerGameTest {

    private val now = 1_764_806_400_000L

    private val nba = TeamDirectory().apply {
        put(EspnLeagueMap.NBA, TeamDirectory.parse(EspnFixtures.json("espn_teams_nba_20261118.json"), EspnFixtures.moshi)!!, fetchedAt = 1L)
    }

    // The TV case: one addon's short names, another's full names, the same NBA game.
    private val short = game("streams", "por-uta", "Trail Blazers vs Jazz")
    private val full = game("bridge", "nba-77", "Portland Trail Blazers vs Utah Jazz")
    private val kings = game("streams", "lak-min", "Kings vs Wild")
    private val kraken = game("streams", "sea-dal", "Seattle Kraken vs Dallas Stars")

    /** The new build: the two copies merged into one card (the real merge, by ESPN team ids), the other games as they were. */
    private fun mergedBuild(): List<SportsLiveItem> =
        SportsLiveItemBucketer.merge(listOf(short, kings, kraken, full), listOf("streams", "bridge"), now, nba)

    private fun blazers(rows: List<SportsLiveItem>) = rows.filter { it.meta.name.contains("Jazz") }

    @Test
    fun `the real merge folds the TV case's two copies into one card`() {
        val built = mergedBuild()
        val card = blazers(built).single()
        assertEquals(short.streamKey, card.streamKey)
        assertEquals(listOf(full.streamKey), card.alternates.map { it.streamKey })
    }

    @Test
    fun `while browsed a copy folded into a shown card leaves, never a second row of the game`() {
        // As on the TV: both copies were shown as rows before the merge landed; the focus is elsewhere.
        val shown = listOf(short, kings, kraken, full)
        val frozen = sportsLiveFreeze(shown, mergedBuild())
        assertEquals(1, blazers(frozen.items).size)
        assertEquals(listOf(short.id, kings.id, kraken.id), frozen.items.map { it.id })
        // The row left is the merged card (its Ready reads every source), refreshed in place.
        assertEquals(1, frozen.items.first().alternates.size)
        assertTrue(frozen.heldBack.isEmpty())
    }

    @Test
    fun `while browsed a copy folded into a card not shown yet becomes that card in its place`() {
        // Only the full-name copy was shown; the new build's card is headed by the other copy.
        val shown = listOf(kings, full, kraken)
        val frozen = sportsLiveFreeze(shown, mergedBuild())
        assertEquals(listOf(kings.id, short.id, kraken.id), frozen.items.map { it.id })
        assertEquals(listOf(full.streamKey), frozen.items[1].alternates.map { it.streamKey })
        // Shown already, so it does not wait for "N new" too.
        assertTrue(frozen.heldBack.none { it.id == short.id })
    }

    @Test
    fun `a dropped row with no carrier is still kept in place while browsed`() {
        val gone = game("streams", "bos-col", "Boston Bruins vs Colorado Avalanche")
        val frozen = sportsLiveFreeze(listOf(gone, short, full), mergedBuild())
        assertEquals(listOf(gone.id, short.id), frozen.items.map { it.id })
    }

    @Test
    fun `once shown the calm list keeps the game once, as the card carrying it`() {
        val calm = sportsLiveCalm(listOf(full, kings, short), mergedBuild())
        // The card keeps its own place; the folded copy's row goes. Kraken, new to the list, waits for "N new".
        assertEquals(listOf(kings.id, short.id), calm.items.map { it.id })
        assertEquals(listOf(kraken.id), calm.heldBack.map { it.id })
    }

    @Test
    fun `calm with only the folded copy shown keeps the game in its place, never hidden until N new`() {
        val calm = sportsLiveCalm(listOf(full, kings), mergedBuild())
        assertEquals(listOf(short.id, kings.id), calm.items.map { it.id })
        assertTrue(calm.heldBack.none { it.id == short.id })
    }

    @Test
    fun `the focused or playing copy is not added back when another card carries its game`() {
        val built = mergedBuild()
        // The user is on the full-name copy (or it plays in the mini player) when the merge folds it.
        val kept = sportsLiveKeepFocused(listOf(short, kings, full), built, full.id)
        assertEquals(1, blazers(kept).size)
        assertEquals(built.map { it.id }, kept.map { it.id })
        // A card a load really dropped is still kept for the focus (#145).
        val gone = game("streams", "bos-col", "Boston Bruins vs Colorado Avalanche")
        assertEquals(gone.id, sportsLiveKeepFocused(listOf(gone, short), built, gone.id).first().id)
    }

    @Test
    fun `Upcoming does not keep a focused copy a merge folded into a listed card`() {
        fun later(item: SportsLiveItem) = item.copy(isLive = false, startMs = now + 60 * 60_000L, listedStartMs = now + 60 * 60_000L)
        val shortLater = later(short)
        val fullLater = later(full)
        val sorted = SportsLiveItemBucketer.merge(listOf(shortLater, later(kings), fullLater), listOf("streams", "bridge"), now, nba)
        assertEquals(1, blazers(sorted).size)
        val shown = sportsLiveUpcomingShown(listOf(shortLater, later(kings), fullLater), sorted, emptyMap(), now, fullLater.id, emptySet())
        assertEquals(sorted.map { it.id }, shown.items.map { it.id })
        assertNull(shown.heldId)
    }

    @Test
    fun `the open player panel keeps the game on one line when a merge folds a copy`() {
        val opened = listOf(short, kings, full).map { ZapPanelRow(it, ZapPanelGroup.LIVE_NOW, chip = null, art = null) }
        val (_, frozen) = freezePanelLineup(opened, null)
        val fresh = mergedBuild().map { ZapPanelRow(it, ZapPanelGroup.LIVE_NOW, chip = null, art = null) }
        val (rows, next) = freezePanelLineup(fresh, frozen)
        assertEquals(listOf(short.id, kings.id, kraken.id), rows.map { it.item.id })
        assertTrue(rows.none { it.gone })
        assertEquals(listOf(false, false, true), rows.map { it.isNew })
        // It stays that way on the next update.
        val (again, _) = freezePanelLineup(fresh, next)
        assertEquals(rows.map { it.item.id }, again.map { it.item.id })
    }

    @Test
    fun `the open panel puts the carrying card in the folded copy's place when it had no line`() {
        val opened = listOf(kings, full).map { ZapPanelRow(it, ZapPanelGroup.LIVE_NOW, chip = null, art = null) }
        val (_, frozen) = freezePanelLineup(opened, null)
        val fresh = mergedBuild().map { ZapPanelRow(it, ZapPanelGroup.LIVE_NOW, chip = null, art = null) }
        val (rows, _) = freezePanelLineup(fresh, frozen)
        assertEquals(listOf(kings.id, short.id, kraken.id), rows.map { it.item.id })
        assertEquals(listOf(false, false, true), rows.map { it.isNew })
        assertTrue(rows.none { it.gone })
    }

    @Test
    fun `carriers find a source as a card or as a merged copy, and nothing else`() {
        val built = mergedBuild()
        val carriers = SportsLiveCarriers(built)
        val card = blazers(built).single()
        assertSame(card, carriers.of(full))
        assertSame(card, carriers.of(short))
        assertSame(card, carriers.ofKey(full.streamKey))
        assertNull(carriers.of(game("streams", "bos-col", "Boston Bruins vs Colorado Avalanche")))
        // A split (the copies no longer merge): each copy is its own card again.
        val split = SportsLiveCarriers(listOf(short, full))
        assertEquals(short.streamKey, split.of(card)?.streamKey)
        assertEquals(full.streamKey, split.of(full)?.streamKey)
    }

    private fun game(addon: String, id: String, name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = addon, addonName = addon, addonBaseUrl = "https://example.invalid", catalogKey = "$addon:tv:live",
        catalogName = "Live", kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = now - 2 * 60 * 60_000L, startHasTimeOfDay = true, sport = "Basketball",
        teams = SportsLiveTeams.parse(name), followed = name.contains("Jazz")
    )
}
