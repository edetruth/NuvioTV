package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.MINUTE
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.START
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.item
import com.nuvio.tv.core.sportslive.alerts.GameReminder
import com.nuvio.tv.core.sportslive.alerts.GameReminders
import com.nuvio.tv.core.sportslive.alerts.RemindersState
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertEngine
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.ui.screens.sportslive.SportsLiveZapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.29 #433: one game key for dedupe and marks; marks stored before live.29 stay readable. */
class GameKeyTest {

    private val day = START / (24 * 60 * MINUTE)

    @Test
    fun `the key table - espn when attached, else teams, else event, else stream`() {
        val game = item()
        assertEquals("espn:basketball/nba:401909985", GameKey.of(game, AlertFixtures.pacersFinal).value)
        assertEquals("teams:" + SportsLiveAlertEngine.gameKey(game), GameKey.of(game).value)
        assertEquals("teams:" + SportsLiveAlertEngine.sidesKey("Pacers", "76ers") + "|$day", GameKey.of(game).value)
        val race = item(name = "Formula 1  Grand Prix", sport = "Motorsport")
        assertEquals("event:formula 1 grand prix|$day", GameKey.of(race).value)
        assertEquals("stream:a|Formula 1", GameKey.of(item(name = "Formula 1", startMs = null, sport = null)).value)
        assertEquals("stream:a|Sky Sports", GameKey.of(item(name = "Sky Sports", isChannel = true)).value)
    }

    @Test
    fun `one game listed by two addons either way round has one key`() {
        val a = item(name = "Pacers @ 76ers", addonId = "a")
        val b = item(name = "76ers vs Pacers", addonId = "b", id = "other-id")
        assertEquals(GameKey.of(a), GameKey.of(b))
        assertNotEquals(a.streamKey, b.streamKey)
        // A rematch two days later is another game.
        assertNotEquals(GameKey.of(a), GameKey.of(item(startMs = START + 2 * 24 * 60 * MINUTE)))
    }

    @Test
    fun `a soccer-all game and its own league's copy have one espn key`() {
        val viaAll = AlertFixtures.pacersFinal.copy(league = EspnLeagueMap.SOCCER_ALL, leagueSlug = "eng.1", eventId = "77")
        val viaLeague = AlertFixtures.pacersFinal.copy(league = EspnLeague("soccer", "eng.1"), eventId = "77")
        assertEquals(GameKey.espn(viaLeague), GameKey.espn(viaAll))
        assertEquals("espn:soccer/eng.1:77", GameKey.espn(viaAll).value)
    }

    @Test
    fun `legacy keys hold every source's stream key and the old alert key`() {
        val merged = item(alternates = listOf(item(id = "b1", addonId = "b")))
        assertEquals(setOf("a|Pacers @ 76ers", "b|b1", SportsLiveAlertEngine.gameKey(merged)), GameKey.legacyKeys(merged))
    }

    @Test
    fun `a reminder saved before the update still fires, once, after it`() {
        val game = item()
        // As stored by live.28: the stream keys only.
        val old = GameReminder(keys = setOf(game.streamKey), title = game.meta.name, home = "Pacers", away = "76ers", startMs = START)
        val state = RemindersState(reminders = listOf(old), remindMyTeams = false)
        assertTrue(state.isReminded(game))
        // Listed again by another addon as the primary: still that game, by its sides.
        assertTrue(state.isReminded(item(addonId = "z", id = "new")))
        // Turning the bell off removes the old entry: nothing is left to fire a second time.
        val off = GameReminders.toggle(state, game, START - 60 * MINUTE)
        assertTrue(off.reminders.isEmpty())
        assertFalse(off.isReminded(game))
        // A new reminder carries the game's key beside the stream keys.
        assertTrue(GameKey.of(game).value in GameReminders.of(game)!!.keys)
    }

    @Test
    fun `a remembered final is read by stream key as stored before the update, else by the game key`() {
        val endedAt = START + 2 * 60 * MINUTE
        val first = item()
        // live.28's stored line: the stream key only.
        val games = SportsLiveEndedGames()
        games.install(mapOf(first.streamKey to SportsLiveEndedGames.FinalTime(endedAt, eventId = "401909985")), endedAt) { }
        assertEquals(endedAt, games.rememberedFinal(first, endedAt + MINUTE)?.atMs)
        // Seen final now: kept under the game key too, so a restart with another primary still finds it.
        val saved = ArrayList<Map<String, SportsLiveEndedGames.FinalTime>>()
        val before = SportsLiveEndedGames()
        before.install(emptyMap(), endedAt) { saved += it }
        before.verdict(first, AlertFixtures.final(110, 100), endedAt)
        val after = SportsLiveEndedGames()
        after.install(saved.last(), endedAt + MINUTE) { }
        val otherPrimary = item(addonId = "z", id = "new", alternates = listOf(first))
        assertEquals(after.rememberedFinal(first, endedAt + MINUTE), after.rememberedFinal(otherPrimary, endedAt + MINUTE))
        // Past the six hours: gone.
        assertNull(after.rememberedFinal(otherPrimary, endedAt + SportsLiveEndedGames.FORGET_AFTER_MS + MINUTE))
    }

    @Test
    fun `review S3 - a final ESPN takes back leaves no game-key copy, and a later or untimed game never takes it`() {
        val endedAt = START + 2 * 60 * MINUTE
        val saved = ArrayList<Map<String, SportsLiveEndedGames.FinalTime>>()
        val games = SportsLiveEndedGames()
        games.install(emptyMap(), endedAt) { saved += it }
        val game = item()
        games.verdict(game, AlertFixtures.final(110, 100), endedAt)
        assertTrue(GameKey.of(game).value in saved.last())
        // ESPN says in play again: both copies go.
        games.verdict(game, AlertFixtures.live(100, 98), endedAt + MINUTE)
        assertTrue(saved.last().isEmpty())
        assertNull(games.rememberedFinal(item(addonId = "z", id = "new"), endedAt + 2 * MINUTE))

        // A doubleheader: game 2 (same sides, same day) starts after game 1's final.
        val first = SportsLiveEndedGames()
        first.install(emptyMap(), endedAt) { }
        first.verdict(game, AlertFixtures.final(110, 100), endedAt)
        val second = item(addonId = "z", id = "game2", startMs = endedAt + 60 * MINUTE)
        assertEquals(GameKey.of(game), GameKey.of(second))
        assertNull(first.rememberedFinal(second, endedAt + 61 * MINUTE))
        // Untimed and channel cards never read a final by the game key.
        assertNull(first.rememberedFinal(item(addonId = "z", id = "u", startMs = null), endedAt + MINUTE))
        assertNull(first.rememberedFinal(item(addonId = "z", id = "c", isChannel = true), endedAt + MINUTE))
        // A merged card whose primary changed: read by an alternate's stream key as live.28 stored it.
        val old = SportsLiveEndedGames()
        old.install(mapOf(game.streamKey to SportsLiveEndedGames.FinalTime(endedAt, eventId = "401909985")), endedAt) { }
        val merged = item(name = "76ers vs Pacers", addonId = "z", id = "p", alternates = listOf(game))
        assertEquals(endedAt, old.rememberedFinal(merged, endedAt + MINUTE)?.atMs)
    }

    @Test
    fun `the zap target carries the game key`() {
        val game = item()
        val target = SportsLiveZapTarget(item = game, playback = null, returnToHomeOnBack = false)
        assertEquals(GameKey.of(game), target.gameKey)
    }
}
