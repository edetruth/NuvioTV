package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.alerts.AlertGame
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlert
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertEngine
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertScope
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertSettings
import com.nuvio.tv.core.sportslive.alerts.SportsLiveWatching
import com.nuvio.tv.core.sportslive.scores.DirectoryTeam
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.MySports
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/**
 * #808 (+ #825, review B1, #857, #858): an untimed add-on "live" card no score source confirms leaves the live lists for the
 * neutral group (Other streams) once it has been listed longer than its sport's cap, from one rule every surface reads.
 */
class SportsLiveUnconfirmedCardsTest {
    private val t0 = AlertFixtures.START
    private val hour = 60 * AlertFixtures.MINUTE

    @Before
    fun clearShared() {
        SportsLiveUnconfirmedCards.shared.clear()
        SportsLiveMatchedEvents.shared.clear()
    }

    @After
    fun clearAfter() = clearShared()

    private fun untimed(name: String = "Real Madrid vs Barcelona", sport: String? = null, addon: String = "a", id: String = name) =
        AlertFixtures.item(name = name, id = id, addonId = addon, startMs = null, isLive = true, sport = sport)

    /** [card] judged at [at] by [rule], after being first seen at [t0]. */
    private fun cappedAt(rule: SportsLiveUnconfirmedCards, card: SportsLiveItem, at: Long, matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents()): Boolean {
        rule.capped(card, t0, matched)
        return rule.capped(card, at, matched)
    }

    private fun capped(rule: SportsLiveUnconfirmedCards, card: SportsLiveItem, at: Long) = rule.capped(card, at, SportsLiveMatchedEvents())

    // A soccer list holding both clubs (no sport on the card: the lists infer La Liga) and the lists' inference over it.
    private val laLiga = EspnLeague("soccer", "esp.1")
    private val directory = TeamDirectory().apply {
        put(laLiga, listOf(team("86", "Real Madrid"), team("83", "Barcelona")), t0 - hour)
    }
    private val listsInfer: (SportsLiveItem) -> SportsLiveItem = { SportsLiveSportInference.infer(it, directory) }

    private fun team(id: String, name: String) = DirectoryTeam(
        id = id, displayName = name, shortName = name, abbreviation = null, location = null, nickname = name,
        logo = "https://example.invalid/i/$id.png"
    )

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
            val rule = SportsLiveUnconfirmedCards(enabled = true)
            assertEquals("$sport cap", cap, rule.capOf(card))
            assertFalse("$sport at its cap", cappedAt(rule, card, t0 + cap))
            assertTrue("$sport past its cap", capped(rule, card, t0 + cap + 1))
        }
    }

    @Test
    fun `cricket card within its cap stays`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        assertFalse(cappedAt(rule, untimed(name = "India vs Australia", sport = "Cricket"), t0 + 7 * hour))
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
        capped(rule, card, t0)
        assertTrue(capped(rule, card.copy(), t0 + 5 * hour))
    }

    @Test
    fun `a title whose minute changes keeps the clock`() {
        // #857: the same game, its title carrying the add-on's clock or a tag, keeps its first sighting.
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        capped(rule, untimed(name = "Real Madrid vs Barcelona 12'", id = "slot-1"), t0)
        assertTrue(capped(rule, untimed(name = "Real Madrid vs Barcelona 87'", id = "slot-1"), t0 + 5 * hour))
        assertTrue(capped(rule, untimed(name = "Barcelona vs Real Madrid", id = "slot-1"), t0 + 5 * hour))
    }

    @Test
    fun `retitled source restarts its clock`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        capped(rule, untimed(name = "Real Madrid vs Barcelona", id = "slot-1"), t0)
        val retitled = untimed(name = "Valencia vs Monaco", id = "slot-1")
        assertFalse(capped(rule, retitled, t0 + 5 * hour))
        assertTrue(capped(rule, retitled, t0 + 10 * hour))
    }

    @Test
    fun `merged card uses its earliest sighting`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val first = untimed(addon = "a")
        capped(rule, first, t0)
        val merged = untimed(addon = "b").copy(alternates = listOf(first))
        assertTrue(capped(rule, merged, t0 + 5 * hour))
    }

    @Test
    fun `sighting survives a restart`() {
        val saved = HashMap<String, SportsLiveUnconfirmedCards.Sighting>()
        val before = SportsLiveUnconfirmedCards(enabled = true)
        before.install(emptyMap(), t0) { saved.clear(); saved.putAll(it) }
        capped(before, untimed(), t0)
        val after = SportsLiveUnconfirmedCards(enabled = true)
        after.install(SportsLiveUnconfirmedCards.decode(SportsLiveUnconfirmedCards.encode(saved)), t0 + 5 * hour) { }
        assertTrue(capped(after, untimed(), t0 + 5 * hour))
    }

    @Test
    fun `887 a restore that moves a clock earlier moves changes`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        capped(rule, card, t0)
        val before = rule.changes.value
        val key = SportsLiveUnconfirmedCards.keyOf(card)
        // The saved run saw the same source 3 h earlier: its clock (and cap) is the one that stands now.
        rule.install(mapOf(key to SportsLiveUnconfirmedCards.Sighting(t0 - 3 * hour, t0 - hour, rule.capOf(card))), t0) { }
        assertEquals(before + 1, rule.changes.value)
        // A restore that moves nothing tells nobody.
        rule.install(mapOf(key to SportsLiveUnconfirmedCards.Sighting(t0 - 3 * hour, t0 - hour, rule.capOf(card))), t0) { }
        assertEquals(before + 1, rule.changes.value)
    }

    @Test
    fun `restart after a quiet period keeps the clock`() {
        // #857: judged every 30 s for 30 h with nothing new (no new sighting), then the process dies: the saved last-seen
        // time is recent, so the next start still knows the card.
        val saved = HashMap<String, SportsLiveUnconfirmedCards.Sighting>()
        val before = SportsLiveUnconfirmedCards(enabled = true)
        before.install(emptyMap(), t0) { saved.clear(); saved.putAll(it) }
        var now = t0
        while (now <= t0 + 30 * hour) {
            capped(before, untimed(), now)
            now += 30_000L
        }
        val restart = t0 + 30 * hour + 2 * hour
        val after = SportsLiveUnconfirmedCards(enabled = true)
        after.install(SportsLiveUnconfirmedCards.decode(SportsLiveUnconfirmedCards.encode(saved)), restart) { }
        assertTrue(capped(after, untimed(), restart))
    }

    @Test
    fun `daily open keeps the clock`() {
        // #857: a card listed for days, the TV on each evening for an hour: never LIVE again after its first evening's cap.
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        capped(rule, untimed(), t0)
        assertFalse(capped(rule, untimed(), t0 + hour))
        for (day in 1..3) assertTrue("evening $day", capped(rule, untimed(), t0 + day * 24 * hour))
    }

    @Test
    fun `a source gone two days is a new listing`() {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        capped(rule, untimed(), t0)
        assertFalse(capped(rule, untimed(), t0 + SportsLiveUnconfirmedCards.FORGET_AFTER_MS + 1))
    }

    @Test
    fun `an empty stream lookup is no end`() {
        // #145: "no streams yet" keeps the row (dimmed); only the cap moves an untimed card.
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        assertTrue(SportsLiveOtherStreams.split(listOf(untimed()), t0, SportsLiveNoEspnGames(), SportsLiveMatchedEvents(), rule).second.isEmpty())
    }

    @Test
    fun `flag off keeps today's lists`() {
        val rule = SportsLiveUnconfirmedCards(enabled = false)
        assertFalse(cappedAt(rule, untimed(), t0 + 48 * hour))
        assertNull(rule.nextChangeAt(listOf(untimed()), t0))
    }

    @Test
    fun `raw and inferred card get one verdict`() {
        // Review B1: Live now and the panel judge the inferred card (La Liga, soccer's 3 h 45), Home and the alerts the raw
        // one (no sport, 4 h 50). One rule: the same cap and the same verdict, whoever asks first.
        val raw = untimed()
        val inferred = listsInfer(raw)
        assertEquals("La Liga", inferred.sport)
        for (firstAsked in listOf(raw, inferred)) {
            val rule = SportsLiveUnconfirmedCards(enabled = true, infer = listsInfer)
            assertEquals(rule.capOf(raw), rule.capOf(inferred))
            capped(rule, firstAsked, t0)
            val at = t0 + 4 * hour
            assertTrue(capped(rule, raw, at))
            assertTrue(capped(rule, inferred, at))
            assertEquals(rule.nextChangeAt(listOf(raw), t0), rule.nextChangeAt(listOf(inferred), t0))
        }
    }

    @Test
    fun `a team list landing later never moves the cap`() {
        // The cap is kept with the first sighting: a surface that reads the card after a list landed agrees with one before.
        var lists: (SportsLiveItem) -> SportsLiveItem = { it }
        val rule = SportsLiveUnconfirmedCards(enabled = true, infer = { lists(it) })
        capped(rule, untimed(), t0)
        lists = listsInfer
        assertFalse(capped(rule, untimed(), t0 + 4 * hour))
        assertTrue(capped(rule, untimed(), t0 + 5 * hour))
    }

    @Test
    fun `all surfaces read one rule`() {
        // Every surface through its own entry point, the lists' inference where the surface infers (Live now, the panel), raw
        // where it does not (Home before its own inference, the alerts), at one instant: all agree.
        val rule = SportsLiveUnconfirmedCards(enabled = true, infer = listsInfer)
        val stale = untimed().copy(followed = true)
        val fresh = untimed(name = "Partizan vs Crvena zvezda").copy(followed = true)
        val now = t0 + 4 * hour
        rule.capped(stale, t0)
        rule.capped(fresh, now)
        val inferredList = listOf(stale, fresh).map(listsInfer)
        // Live now and the panel: the inferred list.
        assertEquals(listOf(fresh.streamKey), SportsLiveOtherStreams.split(inferredList, now, SportsLiveNoEspnGames(), SportsLiveMatchedEvents(), rule).first.map { it.streamKey })
        // Home: the raw list, inferred after the split.
        val home = SportsLiveHomeLiveNow.of(listOf(stale, fresh), emptyList(), MySports.DEFAULT, emptySet(), inferSport = listsInfer, nowMs = now, unconfirmed = rule)
        assertEquals(listOf(fresh.streamKey), home.map { it.streamKey })
        // Alerts: the raw card; the deferred kickoff offer is not made for the capped one.
        val engine = SportsLiveAlertEngine(rule)
        engine.deferOffer(stale)
        engine.deferOffer(fresh)
        val offers = engine.update(now, listOf(AlertGame(stale, null, true), AlertGame(fresh, null, true)), SportsLiveAlertSettings(), ScoresMode.SHOW, SportsLiveWatching())
        assertEquals(listOf(fresh.streamKey), offers.filterIsInstance<SportsLiveAlert.Kickoff>().map { it.item.streamKey })
    }

    @Test
    fun `shared rule drops the card from Home and the alert scope`() {
        // The defaults the app runs with (Home's split, the alert scope) read the shared rule.
        val stale = untimed(name = "Olympiacos vs Panathinaikos", sport = "Basketball").copy(followed = true)
        val fresh = untimed(name = "Partizan vs Crvena zvezda", sport = "Basketball").copy(followed = true)
        val now = t0 + 5 * hour
        SportsLiveUnconfirmedCards.shared.capped(stale, t0)
        val home = SportsLiveHomeLiveNow.of(listOf(stale, fresh), emptyList(), MySports.DEFAULT, emptySet(), inferSport = { it }, nowMs = now)
        assertEquals(listOf(fresh.streamKey), home.map { it.streamKey })
        assertEquals(listOf(fresh), SportsLiveAlertScope.gamesToJudge(listOf(stale, fresh), { false }, now))
    }

    @Test
    fun `an untimed card never gets a classic kickoff`() {
        val engine = SportsLiveAlertEngine(SportsLiveUnconfirmedCards(enabled = true))
        val card = untimed()
        for (at in listOf(t0, t0 + 10 * AlertFixtures.MINUTE, t0 + hour)) {
            assertTrue(engine.update(at, listOf(AlertGame(card, null, true)), SportsLiveAlertSettings(), ScoresMode.SHOW, SportsLiveWatching()).isEmpty())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `pinned clock wakes once at the cap then idles`() = runTest {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        val cap = rule.capOf(card)
        val start = currentTime
        rule.capped(card, start, SportsLiveMatchedEvents())
        val wakes = rule.wakes(listOf(card)) { currentTime }.toList()
        // The first build, then one wake just past the cap; then nothing more to wait for: the flow ends (idle).
        assertEquals(2, wakes.size)
        assertEquals(start + cap + 1, currentTime)
        assertTrue(rule.capped(card, currentTime, SportsLiveMatchedEvents()))
        assertNull(rule.nextChangeAt(listOf(card), currentTime))
    }

    // #871: the player panel waits on the wall clock with the scheduler's delay. Under a test scheduler the wall clock stands
    // still while the delay passes, so the wait for one cap came round again for ever and the full suite hung.
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a wall clock that stands still wakes once for each cap then ends`() = runTest(timeout = 30.seconds) {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val soccer = untimed()
        val cricket = untimed(name = "India vs Australia", sport = "Cricket")
        assertTrue(rule.capOf(cricket) > rule.capOf(soccer))
        rule.capped(soccer, t0, SportsLiveMatchedEvents())
        rule.capped(cricket, t0, SportsLiveMatchedEvents())
        // Bounded, so the old endless wait fails here instead of hanging: the first build, then one wake per cap.
        val wakes = rule.wakes(listOf(soccer, cricket)) { t0 }.take(10).toList()
        assertEquals(3, wakes.size)
    }

    // #871: a card no list sights (a score source matched it, so [SportsLiveUnconfirmedCards.capped] never notes it) was
    // waited for again one cap after every wake, for ever: the player panel's test never went idle.
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a card never sighted is waited for once then the wakes end`() = runTest(timeout = 30.seconds) {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val wakes = rule.wakes(listOf(untimed())) { t0 }.take(10).toList()
        assertEquals(2, wakes.size)
    }

    @Test
    fun `886 the panel's wake on the real clock ends for a matched card`() = runTest(timeout = 10.seconds) {
        val rule = SportsLiveUnconfirmedCards(enabled = true)
        val card = untimed()
        val now = System.currentTimeMillis()
        SportsLiveMatchedEvents.shared.record(listOf(card.streamKey), AlertFixtures.live(1, 0), now)
        rule.capped(card, now)
        // The first build, then one wake once its match and its cap have both run out.
        assertEquals(2, rule.wakes(listOf(card)).take(10).toList().size)
    }
}
