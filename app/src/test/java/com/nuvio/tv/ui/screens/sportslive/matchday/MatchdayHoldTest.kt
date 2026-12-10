package com.nuvio.tv.ui.screens.sportslive.matchday

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.ScoreboardRow
import com.nuvio.tv.ui.screens.sportslive.SpoilerStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import org.junit.Test

/** M3-B (#262 #986): the layout holder (afresh until the first key), LIVE N from the layout, and the play guard. */
class MatchdayHoldTest {

    private val event = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first()
    private val live = GameStatus.Live(event)
    private val probably = GameStatus.ProbablyLive(NOW)
    private val stamp = SpoilerStamp(ScoresMode.SHOW, myTeams = false, myTeamsResults = false)

    private fun item(name: String) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = NOW - HOUR, sport = "Basketball", startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name)
    )

    private fun game(name: String, status: GameStatus): MatchdayGame {
        val row = ScoreboardRow(
            item = item(name), group = ScoreboardGroup.LIVE, chip = null, art = null,
            firstFollowed = false, secondFollowed = false, probablyEnded = false, status = status
        )
        return MatchdayGame(row, matchdayTierOf(row))
    }

    private fun hub(vararg games: Pair<String, GameStatus>) =
        MatchdayHub.Ready(games.map { (name, status) -> game(name, status) })

    private val MatchdayLayout.stageName get() = stage?.row?.item?.id

    @Test
    fun `a cold open with slow scores gets its stage if nothing was pressed`() {
        val holder = MatchdayLayoutHolder()
        // The list shows first: every game listed live, none confirmed, so no stage.
        val first = holder.update(hub("A" to GameStatus.Live(null), "B" to GameStatus.Live(null)), 0, stamp, held = false)!!
        assertNull(first.stage)
        // ESPN answers: nothing pressed, so the layout starts afresh and A takes the stage.
        val second = holder.update(hub("A" to live, "B" to GameStatus.Live(null)), 0, stamp, held = false)!!
        assertEquals("A", second.stageName)
    }

    @Test
    fun `after a key press the layout is held and the stage stays out`() {
        val holder = MatchdayLayoutHolder()
        holder.update(hub("A" to GameStatus.Live(null), "B" to GameStatus.Live(null)), 0, stamp, held = false)
        val later = holder.update(hub("A" to live, "B" to GameStatus.Live(null)), 0, stamp, held = true)!!
        assertNull(later.stage)
        assertEquals("A", later.shelves.first().games.first().row.item.id)
    }

    @Test
    fun `Loading keeps the layout to hold on and draws none`() {
        val holder = MatchdayLayoutHolder()
        val shown = holder.update(hub("A" to live, "B" to live), 0, stamp, held = true)!!
        assertNull(holder.update(MatchdayHub.Loading, 0, stamp, held = true))
        assertNull(holder.update(MatchdayHub.NoAddons, 0, stamp, held = true))
        assertEquals(shown, holder.current)
        // A board of the same epoch with a new game: the held layout keeps it back for "N new" (#1028).
        val back = holder.update(hub("A" to live, "B" to live, "C" to live), 0, stamp, held = true)!!
        assertEquals("A", back.stageName)
        assertEquals(listOf("B"), back.shelves.single().games.map { it.row.item.id })
        assertEquals(1, back.pending)
    }

    @Test
    fun `clear forgets the layout`() {
        val holder = MatchdayLayoutHolder()
        holder.update(hub("A" to live), 0, stamp, held = true)
        holder.clear()
        assertNull(holder.current)
    }

    @Test
    fun `another profile lays out afresh even when held`() {
        // #990: a game both profiles list keeps no place from the other profile's layout.
        val holder = MatchdayLayoutHolder()
        val first = holder.update(hub("A" to GameStatus.Live(null), "B" to GameStatus.Live(null)), 0, stamp, held = true, profile = 1)!!
        assertNull(first.stage)
        // Same profile, held: the stage stays out. Other profile: afresh, so A takes the stage.
        assertNull(holder.update(hub("A" to live, "B" to GameStatus.Live(null)), 0, stamp, held = true, profile = 1)!!.stage)
        assertEquals("A", holder.update(hub("A" to live, "B" to GameStatus.Live(null)), 0, stamp, held = true, profile = 2)!!.stageName)
    }

    @Test
    fun `a switch drops the layout kept through Loading`() {
        val holder = MatchdayLayoutHolder()
        holder.update(hub("A" to live), 0, stamp, held = true, profile = 1)
        holder.update(MatchdayHub.Loading, 0, stamp, held = true, profile = 2)
        assertNull(holder.current)
    }

    @Test
    fun `LIVE N drops when the stage game ends`() {
        val holder = MatchdayLayoutHolder()
        val before = holder.update(hub("A" to live, "B" to live, "P" to probably), 0, stamp, held = true)!!
        assertEquals(2, before.liveCount)
        val after = holder.update(hub("A" to GameStatus.Final(event), "B" to live, "P" to probably), 0, stamp, held = true)!!
        assertEquals("A", after.stageName)
        assertEquals(MatchdayTier.ENDED, after.stage!!.tier)
        assertEquals(1, after.liveCount)
    }

    @Test
    fun `a layout of one ended card on screen is not empty`() {
        val holder = MatchdayLayoutHolder()
        val shown = holder.update(hub("A" to live), 0, stamp, held = true)!!
        assertFalse(shown.isEmpty)
        val ended = holder.update(hub("A" to GameStatus.Final(event)), 0, stamp, held = true)!!
        assertFalse(ended.isEmpty)
        assertEquals(0, ended.liveCount)
        assertTrue(MatchdayLayout(null, emptyList(), 0, stamp).isEmpty)
    }

    @Test
    fun `the same game twice within the guard plays once`() {
        val guard = MatchdayPlayGuard(gapMs = 1_000)
        assertTrue(guard.allow("A", 5_000))
        assertFalse(guard.allow("A", 5_400))
        assertFalse(guard.allow("A", 5_999))
        assertTrue(guard.allow("A", 6_000))
    }

    @Test
    fun `game A then game B within 300 ms plays B`() {
        val guard = MatchdayPlayGuard()
        assertTrue(guard.allow("A", 5_000))
        assertTrue(guard.allow("B", 5_300))
        assertFalse(guard.allow("B", 5_400))
    }

    @Test
    fun `a key repeat never launches and does not start the guard`() {
        val guard = MatchdayPlayGuard()
        assertFalse(guard.allow("A", 5_000, repeatCount = 1))
        assertTrue(guard.allow("A", 5_010))
        assertTrue(matchdayIsOkRepeat(Key.DirectionCenter, KeyEventType.KeyDown, repeatCount = 1))
        assertTrue(matchdayIsOkRepeat(Key.Enter, KeyEventType.KeyDown, repeatCount = 3))
        assertFalse(matchdayIsOkRepeat(Key.DirectionCenter, KeyEventType.KeyDown, repeatCount = 0))
        assertFalse(matchdayIsOkRepeat(Key.DirectionRight, KeyEventType.KeyDown, repeatCount = 2))
    }

    @Test
    fun `OK on a game right after a different game or another press plays`() {
        val guard = MatchdayPlayGuard()
        // OK on "N new" or "Try again" never reaches the guard, so the next OK on a card is the first for its game.
        assertTrue(guard.allow("A", 1_000))
        assertTrue(guard.allow("B", 1_100))
        assertTrue(guard.allow("A", 1_200))
    }

    @Test
    fun `the first OK always plays`() {
        assertTrue(MatchdayPlayGuard().allow("A", 0L))
        assertTrue(MatchdayPlayGuard().allow("A", Long.MIN_VALUE + 1))
    }

    @Test
    fun `entry calls only what differs`() {
        assertEquals(emptyList<MatchdayEntryStep>(), matchdayEntrySteps(SportsLiveTab.LIVE_NOW, null, false))
        assertEquals(
            listOf(MatchdayEntryStep.SELECT_LIVE_NOW, MatchdayEntryStep.CLEAR_FILTER, MatchdayEntryStep.CLOSE_MORE_LIVE),
            matchdayEntrySteps(SportsLiveTab.UPCOMING, "Soccer", true)
        )
        assertEquals(listOf(MatchdayEntryStep.CLOSE_MORE_LIVE), matchdayEntrySteps(SportsLiveTab.LIVE_NOW, null, true))
    }

    @Test
    fun `only keys that move pick or leave count as the first key press`() {
        for (key in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.Back)) {
            assertTrue("$key", matchdayCountsAsKeyPress(key))
        }
        for (key in listOf(Key.VolumeUp, Key.VolumeDown, Key.VolumeMute, Key.MediaPlayPause, Key.A)) {
            assertFalse("$key", matchdayCountsAsKeyPress(key))
        }
    }

    @Test
    fun `a shelf says its count only when it runs off the screen`() {
        assertNull(matchdayShelfCount(0))
        assertNull(matchdayShelfCount(MATCHDAY_SHELF_VISIBLE))
        assertEquals(MATCHDAY_SHELF_VISIBLE + 1, matchdayShelfCount(MATCHDAY_SHELF_VISIBLE + 1))
        assertEquals(7, matchdayShelfCount(7))
    }

    @Test
    fun `hold timer does not start on an empty layout`() {
        assertFalse(matchdayColdOpenArmed(null))
        assertFalse(matchdayColdOpenArmed(matchdayLayoutOf(null, emptyList(), 0, stamp)))
        assertTrue(matchdayColdOpenArmed(matchdayLayoutOf(null, listOf(game("A", live)), 0, stamp)))
    }

    @Test
    fun `N new with only pending reflows once`() {
        assertEquals(MatchdayShowNew.PENDING_ONLY, matchdayShowNewOf(boardRows = 0, pending = 2))
    }

    @Test
    fun `N new with board and pending reflows once`() {
        // The board's own bump lays everything out afresh, pending games included: applying them as well would reflow twice.
        assertEquals(MatchdayShowNew.BOARD_ROWS, matchdayShowNewOf(boardRows = 1, pending = 2))
        assertEquals(MatchdayShowNew.BOARD_ROWS, matchdayShowNewOf(boardRows = 3, pending = 0))
        assertEquals(MatchdayShowNew.NONE, matchdayShowNewOf(boardRows = 0, pending = 0))
    }

    @Test
    fun `the cold open window is a few seconds`() {
        assertTrue(MATCHDAY_COLD_OPEN_MS in 3_000L..15_000L)
    }


    private companion object {
        const val NOW = 1_700_000_000_000L
        const val HOUR = 3_600_000L
    }
}
