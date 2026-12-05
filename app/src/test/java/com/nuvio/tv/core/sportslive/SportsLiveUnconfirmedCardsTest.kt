package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertScope
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #808 (+ #825): an untimed add-on "live" card no score source confirms leaves the live lists for the neutral group (Other
 * streams) once it has been listed longer than its sport's cap, from one rule every surface reads.
 */
class SportsLiveUnconfirmedCardsTest {
    private val t0 = AlertFixtures.START
    private val hour = 60 * AlertFixtures.MINUTE

    private fun untimed(name: String = "Real Madrid vs Barcelona", sport: String? = null, addon: String = "a", id: String = name) =
        AlertFixtures.item(name = name, id = id, addonId = addon, startMs = null, isLive = true, sport = sport)

    /** [card] judged at [at] by [rule], after being first seen at [t0]. */
    private fun cappedAt(rule: SportsLiveUnconfirmedCards, card: SportsLiveItem, at: Long, matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents()): Boolean {
        rule.capped(card, t0, matched)
        return rule.capped(card, at, matched)
    }

    @Test
    fun `untimed card capped per sport`() {
        val table = listOf(
            "Soccer" to (3 * hour + 45 * AlertFixtures.MINUTE),
            "Basketball" to (3 * hour + 50 * AlertFixtures.MINUTE),
            null to (4 * hour + 50 * AlertFixtures.MINUTE),
            "Boxing" to 6 * hour,
            "Tennis" to 8 * hour,
            "Cricket" to 9 * hour,
            "Golf" to 12 * hour
        )
        for ((sport, cap) in table) {
            val card = untimed(name = "Side A vs Side B", sport = sport, id = "id-$sport")
            assertEquals("$sport cap", cap, SportsLiveUnconfirmedCards.capOf(card))
            val rule = SportsLiveUnconfirmedCards(enabled = true)
            assertFalse("$sport at its cap", cappedAt(rule, card, t0 + cap))
            assertTrue("$sport past its cap", rule.capped(card, t0 + cap + 1, SportsLiveMatchedEvents()))
        }
    }

    @Test
    fun `cricket card within its cap stays`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val test = untimed(name = "India vs Australia", sport = "Cricket")
        assertFalse(cappedAt(rule, test, t0 + 7 * hour))
    }

    @Test
    fun `channel cards not capped`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val channel = AlertFixtures.item(name = "Sports 1", startMs = null, isLive = true, isChannel = true, sport = null)
        assertFalse(cappedAt(rule, channel, t0 + 48 * hour))
    }

    @Test
    fun `live coverage stream not capped`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val redZone = AlertFixtures.item(name = "NFL RedZone", startMs = null, isLive = true, sport = "Football")
        assertFalse(cappedAt(rule, redZone, t0 + 12 * hour))
    }

    @Test
    fun `timed card keeps the overdue rule`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val timed = AlertFixtures.item(name = "Real Madrid vs Barcelona", startMs = t0, isLive = true, sport = null)
        assertFalse(cappedAt(rule, timed, t0 + 30 * hour))
        // A merged card one source of which has a time of day is timed.
        val merged = untimed().copy(alternates = listOf(timed.copy(addonId = "b")))
        assertFalse(cappedAt(rule, merged, t0 + 30 * hour))
    }

    @Test
    fun `capped card returns when confirmed`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        val matched = SportsLiveMatchedEvents()
        assertTrue(cappedAt(rule, card, t0 + 6 * hour, matched))
        matched.record(listOf(card.streamKey), AlertFixtures.live(10, 8), t0 + 6 * hour)
        assertFalse(rule.capped(card, t0 + 6 * hour, matched))
    }

    @Test
    fun `relisted id with the same title keeps its clock`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        rule.capped(card, t0, SportsLiveMatchedEvents())
        // A new load gives a new item of the same source and title: the clock runs on.
        assertTrue(rule.capped(card.copy(), t0 + 5 * hour, SportsLiveMatchedEvents()))
    }

    @Test
    fun `retitled source restarts its clock`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed(name = "Real Madrid vs Barcelona", id = "slot-1")
        rule.capped(card, t0, SportsLiveMatchedEvents())
        val retitled = untimed(name = "Valencia vs Monaco", id = "slot-1")
        assertFalse(rule.capped(retitled, t0 + 5 * hour, SportsLiveMatchedEvents()))
        assertTrue(rule.capped(retitled, t0 + 10 * hour, SportsLiveMatchedEvents()))
    }

    @Test
    fun `merged card uses its earliest sighting`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val first = untimed(addon = "a")
        rule.capped(first, t0, SportsLiveMatchedEvents())
        // A second source of the same game appears 3 h later: the card keeps the first source's clock.
        val merged = untimed(addon = "b").copy(alternates = listOf(first))
        assertTrue(rule.capped(merged, t0 + 5 * hour, SportsLiveMatchedEvents()))
    }

    @Test
    fun `sighting survives a restart`() {
        val saved = HashMap<String, SportsLiveUnconfirmedCards.Sighting>()
        val before = SportsLiveUnconfirmedCards(enabled = true)
        before.install(emptyMap(), t0) { saved.clear(); saved.putAll(it) }
        before.capped(untimed(), t0, SportsLiveMatchedEvents())
        val text = SportsLiveUnconfirmedCards.encode(saved)
        val after = SportsLiveUnconfirmedCards(enabled = true)
        after.install(SportsLiveUnconfirmedCards.decode(text), t0 + 5 * hour) { }
        assertTrue(after.capped(untimed(), t0 + 5 * hour, SportsLiveMatchedEvents()))
    }

    @Test
    fun `left source keeps its sighting for twice its cap`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        val cap = SportsLiveUnconfirmedCards.capOf(card)
        rule.capped(card, t0, SportsLiveMatchedEvents())
        // Gone from the list for a while, back within twice its cap: still capped, not live again.
        assertTrue(rule.capped(card, t0 + 2 * cap, SportsLiveMatchedEvents()))
        // Gone longer than that: a new listing, a new clock.
        assertFalse(rule.capped(card, t0 + 2 * cap + 2 * cap + 1, SportsLiveMatchedEvents()))
    }

    @Test
    fun `no stream on every source goes neutral at once`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        assertTrue(rule.capped(card, t0, SportsLiveMatchedEvents(), noStreamKeys = setOf(card.streamKey)))
        val merged = card.copy(alternates = listOf(untimed(addon = "b")))
        assertFalse(rule.capped(merged, t0, SportsLiveMatchedEvents(), noStreamKeys = setOf(card.streamKey)))
    }

    @Test
    fun `flag off keeps today's lists`() {
        val rule = SportsLiveUnconfirmedCards(enabled = false)
        assertFalse(cappedAt(rule, untimed(), t0 + 48 * hour))
        assertNull(rule.nextChangeAt(listOf(untimed()), t0))
    }

    @Test
    fun `other streams split moves a capped card out of the games`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val stale = untimed()
        val fresh = untimed(name = "Arsenal vs Chelsea", sport = "Soccer")
        rule.capped(stale, t0 - 6 * hour, SportsLiveMatchedEvents())
        val (games, others) = SportsLiveOtherStreams.split(listOf(stale, fresh), t0, SportsLiveNoEspnGames(), SportsLiveMatchedEvents(), rule)
        assertEquals(listOf(fresh), games)
        assertEquals(listOf(stale), others)
    }

    @Test
    fun `all surfaces read one rule`() {
        // The shared rule: Live now's and the panel's split, Home's row and the alerts drop the same card at the same instant.
        val stale = untimed(name = "Olympiacos vs Panathinaikos", id = "surfaces-808").copy(followed = true)
        val fresh = untimed(name = "Partizan vs Crvena zvezda", id = "surfaces-808-fresh").copy(followed = true)
        val now = t0 + 40 * hour
        SportsLiveUnconfirmedCards.shared.capped(stale, now - 6 * hour)
        val (games, others) = SportsLiveOtherStreams.split(listOf(stale, fresh), now, SportsLiveNoEspnGames(), SportsLiveMatchedEvents())
        assertEquals(listOf(fresh), games)
        assertEquals(listOf(stale), others)
        val home = SportsLiveHomeLiveNow.of(listOf(stale, fresh), emptyList(), MySports.DEFAULT, emptySet(), inferSport = { it }, nowMs = now)
        assertEquals(listOf(fresh.streamKey), home.map { it.streamKey })
        assertEquals(listOf(fresh), SportsLiveAlertScope.gamesToJudge(listOf(stale, fresh), { false }, now))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `pinned clock wakes once at the cap then idles`() = runTest {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        val cap = SportsLiveUnconfirmedCards.capOf(card)
        val start = currentTime
        rule.capped(card, start, SportsLiveMatchedEvents())
        val wakes = rule.wakes(listOf(card)) { currentTime }.toList()
        // The first build, then one wake just past the cap; then nothing more to wait for: the flow ends (idle).
        assertEquals(2, wakes.size)
        assertEquals(start + cap + 1, currentTime)
        assertTrue(rule.capped(card, currentTime, SportsLiveMatchedEvents()))
        assertNull(rule.nextChangeAt(listOf(card), currentTime))
    }
}
