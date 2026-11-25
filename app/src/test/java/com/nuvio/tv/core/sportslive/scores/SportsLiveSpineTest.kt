package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** live.29 step 2b: the spine's demand, window and budget (D4, #491, #494), at pinned clocks. */
class SportsLiveSpineTest {

    private fun et(y: Int, m: Int, d: Int, h: Int, min: Int) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    /** Saturday 2026-11-22 19:30 ET (the plan's busy clock). */
    private val busy = et(2026, 11, 22, 19, 30)
    private val sat = LocalDate.of(2026, 11, 22)

    private fun league(i: Int) = EspnLeague("soccer", "l$i")

    @Test
    fun `a busy Saturday of 40 leagues - followed and in-play leagues always get their slot, within 32 feeds`() {
        val followed = setOf(37, 38, 39)
        val leagues = (0 until 40).map { SpineLeague(league(it), followed = it in followed) }
        val inPlay = (30..34).mapTo(HashSet(), ::league)
        val mine = (10..14).mapTo(HashSet(), ::league)
        val plan = SpineBudget.plan(leagues, { it in mine }, inPlay, emptySet(), busy, maxFeeds = 32)
        // Followed first, then in play: their ESPN today, before any card's feeds.
        assertEquals(
            (37..39).map { ScoreFeed(league(it), sat) } + (30..34).map { ScoreFeed(league(it), sat) },
            plan.always
        )
        // Then My sports' today, before the other demanded leagues.
        assertEquals((10..14).map { ScoreFeed(league(it), sat) }, plan.rest.take(5))
        assertTrue(plan.always.size + plan.rest.size <= 32)
        assertTrue(plan.rest.none { it in plan.always })
    }

    @Test
    fun `always is capped too, followed leagues first`() {
        val leagues = (0 until 40).map { SpineLeague(league(it), followed = true) }
        val plan = SpineBudget.plan(leagues, { false }, emptySet(), emptySet(), busy, maxFeeds = 32)
        assertEquals(32, plan.always.size)
        assertTrue(plan.rest.isEmpty())
        assertEquals(ScoreFeed(league(0), sat), plan.always.first())
    }

    @Test
    fun `yesterday comes before today for a league that wants it, and tomorrow comes last`() {
        val nba = SpineLeague(EspnLeagueMap.NBA, followed = true)
        val nhl = SpineLeague(EspnLeagueMap.NHL, followed = false)
        val plan = SpineBudget.plan(listOf(nba, nhl), { false }, emptySet(), setOf(EspnLeagueMap.NBA, EspnLeagueMap.NHL), busy, 32)
        assertEquals(listOf(ScoreFeed(EspnLeagueMap.NBA, sat.minusDays(1)), ScoreFeed(EspnLeagueMap.NBA, sat)), plan.always)
        assertEquals(
            listOf(
                ScoreFeed(EspnLeagueMap.NHL, sat),
                ScoreFeed(EspnLeagueMap.NHL, sat.minusDays(1)),
                ScoreFeed(EspnLeagueMap.NBA, sat.plusDays(1)),
                ScoreFeed(EspnLeagueMap.NHL, sat.plusDays(1))
            ),
            plan.rest
        )
    }

    @Test
    fun `no demand plans nothing`() {
        assertEquals(SpinePlan(emptyList(), emptyList()), SpineBudget.plan(emptyList(), { true }, emptySet(), emptySet(), busy, 32))
    }

    @Test
    fun `alerts only over a movie - the spine asks only for the followed teams' leagues`() {
        val demand = SpineDemand()
        val followedGame = AlertFixtures.item(name = "Pacers @ 76ers", followed = true)
        val otherFollowed = AlertFixtures.item(name = "Celtics @ Knicks", id = "g2", followed = true)
        assertTrue(demand.set(DemandScope.ALERTS, listOf(followedGame, otherFollowed)))
        val leagues = SpineBudget.leaguesOf(demand.rows())
        assertTrue(leagues.isNotEmpty())
        assertTrue(leagues.all { it.followed })
        val plan = SpineBudget.plan(leagues, { true }, emptySet(), emptySet(), busy, 32)
        val asked = (plan.always + plan.rest).map { it.league }.toSet()
        assertEquals(leagues.map { it.league }.toSet(), asked)
        assertTrue(plan.always.size + plan.rest.size <= 2 * leagues.size)
    }

    @Test
    fun `demand scopes - union by stream key, a channel demands no league, unchanged sets report no change`() {
        val demand = SpineDemand()
        val game = AlertFixtures.item()
        val channel = AlertFixtures.item(name = "Sports channel", id = "c", isChannel = true)
        assertTrue(demand.set(DemandScope.LIVE_NOW, listOf(game, channel)))
        assertTrue(demand.set(DemandScope.HOME, listOf(game)))
        assertFalse(demand.set(DemandScope.HOME, listOf(game)))
        assertEquals(listOf(game.streamKey, channel.streamKey), demand.rows().map { it.streamKey })
        assertTrue(SpineBudget.leaguesOf(listOf(channel)).isEmpty())
        // A followed row anywhere makes its league followed.
        val leagues = SpineBudget.leaguesOf(listOf(game, game.copy(addonId = "b", followed = true)))
        assertTrue(leagues.isNotEmpty())
        assertTrue(leagues.all { it.followed })
        assertTrue(demand.set(DemandScope.LIVE_NOW, emptyList()))
        assertEquals(listOf(game.streamKey), demand.rows().map { it.streamKey })
    }

    @Test
    fun `review S7 - a follow, kickoff or merge on the same rows is a change, and the followed copy wins`() {
        val demand = SpineDemand()
        val game = AlertFixtures.item()
        assertTrue(demand.set(DemandScope.HOME, listOf(game)))
        assertTrue(demand.set(DemandScope.HOME, listOf(game.copy(followed = true))))
        assertTrue(demand.set(DemandScope.HOME, listOf(game.copy(followed = true, isLive = true))))
        assertTrue(demand.set(DemandScope.HOME, listOf(game.copy(followed = true, isLive = true, alternates = listOf(AlertFixtures.item(addonId = "b"))))))
        assertFalse(demand.set(DemandScope.HOME, listOf(game.copy(followed = true, isLive = true, alternates = listOf(AlertFixtures.item(addonId = "b"))))))
        // LIVE_NOW holds an older, unfollowed copy: the followed one is demanded.
        demand.set(DemandScope.LIVE_NOW, listOf(game))
        assertTrue(demand.rows().single().followed)
    }

    @Test
    fun `review S11 - an American Football row demands college football, a named soccer league never soccer-all`() {
        val football = AlertFixtures.item(name = "Illinois vs Iowa", sport = "American Football", followed = true)
        val footballLeagues = SpineBudget.leaguesOf(listOf(football)).map { it.league }
        assertEquals(listOf(EspnLeagueMap.NFL), EspnLeagueMap.leaguesFor(football))
        assertEquals(listOf(EspnLeagueMap.NFL, EspnLeagueMap.COLLEGE_FOOTBALL), footballLeagues)
        val generic = AlertFixtures.item(name = "Arsenal vs Chelsea", addonId = "g", sport = "Football")
        val named = AlertFixtures.item(name = "Arsenal vs Chelsea", sport = "Premier League", alternates = listOf(generic))
        val soccer = SpineBudget.leaguesOf(listOf(named)).map { it.league }
        assertTrue(soccer.any { it.sport == "soccer" && it != EspnLeagueMap.SOCCER_ALL })
        assertFalse(EspnLeagueMap.SOCCER_ALL in soccer)
    }

    @Test
    fun `ESPN yesterday - once at cold open and once after the Eastern rollover, else only while a game there is in play`() {
        val nba = EspnLeagueMap.NBA
        val nhl = EspnLeagueMap.NHL
        val late = et(2026, 11, 22, 23, 59)
        // Cold open: nothing asked yet.
        assertEquals(setOf(nba), SpineWindow.yesterdayWanted(setOf(nba), emptySet(), emptyMap(), late))
        // Answered for this ESPN day: not again.
        val asked = mapOf(nba to sat.minusDays(1))
        assertTrue(SpineWindow.yesterdayWanted(setOf(nba), emptySet(), asked, late).isEmpty())
        // A game still in play on yesterday's board (West coast past Eastern midnight): kept.
        assertEquals(setOf(nhl), SpineWindow.yesterdayWanted(setOf(nba), setOf(nhl), asked, late))
        // 00:01 ET: a new yesterday, asked once more.
        assertEquals(setOf(nba), SpineWindow.yesterdayWanted(setOf(nba), emptySet(), asked, et(2026, 11, 23, 0, 1)))
    }
}
