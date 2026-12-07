package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.domain.model.SportsLiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #863 (a reused id inherits an old clock) and #867 (a card first seen after its game ended stays live): which game an untimed
 * listing's cap clock belongs to, and when that clock starts.
 * - R3: a source the app saw gone from complete loads of its add-on for [SportsLiveUnconfirmedCards.RELIST_GAP_MS] and then
 *   listed again is a new game (a new clock); shorter gaps, and gaps with no load (TV off), keep the clock (fail closed).
 * - R4: ESPN's kickoff of the pair's sole meeting moves the clock earlier, never later, never a score.
 * - R5: a card a score source matched is still sighted, so it keeps its real clock once the match lapses.
 */
class SportsLiveUnconfirmedCardsClockTest {
    private val t0 = AlertFixtures.START
    private val minute = AlertFixtures.MINUTE
    private val hour = 60 * minute
    private val gap = SportsLiveUnconfirmedCards.RELIST_GAP_MS

    private fun untimed(name: String = "Real Madrid vs Barcelona", sport: String? = null, addon: String = "a", id: String = "slot-1") =
        AlertFixtures.item(name = name, id = id, addonId = addon, startMs = null, isLive = true, sport = sport)

    private fun rule() = SportsLiveUnconfirmedCards(enabled = true)

    private fun capped(rule: SportsLiveUnconfirmedCards, card: SportsLiveItem, at: Long, matched: SportsLiveMatchedEvents = SportsLiveMatchedEvents()) =
        rule.capped(card, at, matched)

    // --- #863: R3, observed absence -------------------------------------------------------------------------------------

    @Test
    fun `same slot same sides listed again after the app saw it gone 12 h is a new clock`() {
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        // Complete loads of its add-on without it, from t0 + 1 h on.
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        rule.noteLoaded(setOf("a"), emptyList(), t0 + 6 * hour)
        val back = t0 + hour + gap
        assertFalse(capped(rule, card, back))
        // A new full cap from the re-listing.
        assertFalse(capped(rule, card, back + rule.capOf(card)))
        assertTrue(capped(rule, card, back + rule.capOf(card) + 1))
    }

    @Test
    fun `a load that lists it again after 12 h gone starts the new clock`() {
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        val back = t0 + hour + gap
        rule.noteLoaded(setOf("a"), listOf(card), back)
        assertFalse(capped(rule, card, back + minute))
        assertEquals(back + minute + rule.capOf(card) + 1, rule.nextChangeAt(listOf(card), back + minute))
    }

    @Test
    fun `same slot gone 6 h then listed again keeps its clock`() {
        // The flap band: the add-on drops a card for a few hours and lists it again.
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        rule.noteLoaded(setOf("a"), listOf(card), t0 + 7 * hour)
        assertTrue(capped(rule, card, t0 + 7 * hour))
        // Its absence is over: a later absence counts from its own first load.
        rule.noteLoaded(setOf("a"), emptyList(), t0 + 8 * hour)
        assertTrue(capped(rule, card, t0 + 8 * hour + gap - 1))
    }

    @Test
    fun `seen gone 6 h by the lists alone keeps its clock`() {
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        assertTrue(capped(rule, card, t0 + 7 * hour))
        // The re-listing ended its absence: 12 h after the first gone load it is still the same game.
        assertTrue(capped(rule, card, t0 + hour + gap + minute))
    }

    @Test
    fun `TV off overnight keeps the clock`() {
        // No load in the gap (TV off, process dead): nothing was seen gone, the clock stays.
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        assertTrue(capped(rule, card, t0 + 20 * hour))
    }

    @Test
    fun `a load that is not complete for its add-on never counts as gone`() {
        val rule = rule()
        val card = untimed()
        capped(rule, card, t0)
        // Only another add-on's catalogs all answered.
        rule.noteLoaded(setOf("b"), emptyList(), t0 + hour)
        assertTrue(capped(rule, card, t0 + hour + gap + minute))
    }

    @Test
    fun `an add-on id that starts like another is not the other's load`() {
        val rule = rule()
        val card = untimed(addon = "ab")
        capped(rule, card, t0)
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        assertTrue(capped(rule, card, t0 + hour + gap + minute))
    }

    @Test
    fun `other sides under the same id stay a new game`() {
        val rule = rule()
        capped(rule, untimed(), t0)
        val other = untimed(name = "Valencia vs Monaco")
        assertFalse(capped(rule, other, t0 + 5 * hour))
    }

    @Test
    fun `the gone mark survives a restart`() {
        val saved = HashMap<String, SportsLiveUnconfirmedCards.Sighting>()
        val before = rule()
        before.install(emptyMap(), t0) { saved.clear(); saved.putAll(it) }
        capped(before, untimed(), t0)
        before.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        val back = t0 + hour + gap
        val after = rule()
        after.install(SportsLiveUnconfirmedCards.decode(SportsLiveUnconfirmedCards.encode(saved)), back) { }
        assertFalse(capped(after, untimed(), back))
    }

    @Test
    fun `a line saved before the gone mark is still read`() {
        val card = untimed()
        val key = SportsLiveUnconfirmedCards.keyOf(card)
        val read = SportsLiveUnconfirmedCards.decode("$t0,${t0 + hour},${4 * hour},$key")
        assertEquals(SportsLiveUnconfirmedCards.Sighting(t0, t0 + hour, 4 * hour), read[key])
        val gone = SportsLiveUnconfirmedCards.Sighting(t0, t0 + hour, 4 * hour, goneSinceMs = t0 + 2 * hour)
        assertEquals(gone, SportsLiveUnconfirmedCards.decode(SportsLiveUnconfirmedCards.encode(mapOf(key to gone)))[key])
    }

    // --- #867: R4, ESPN's kickoff of the pair's sole meeting ------------------------------------------------------------

    private fun alaves() = untimed(name = "Alaves vs Espanyol", sport = "Soccer", id = "alaves-espanyol")

    @Test
    fun `first seen 5 h after ESPN's kickoff the card is capped at once`() {
        val rule = rule()
        val card = alaves()
        capped(rule, card, t0)
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - 5 * hour, t0)
        assertTrue(capped(rule, card, t0))
    }

    @Test
    fun `kickoff an hour before the first sighting caps it 2 h 45 later`() {
        val rule = rule()
        val card = alaves()
        assertEquals(3 * hour + 45 * minute, rule.capOf(card))
        capped(rule, card, t0)
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - hour, t0)
        assertFalse(capped(rule, card, t0))
        assertFalse(capped(rule, card, t0 + 2 * hour + 45 * minute))
        assertTrue(capped(rule, card, t0 + 2 * hour + 45 * minute + 1))
        assertEquals(t0 + 2 * hour + 45 * minute + 1, rule.nextChangeAt(listOf(card), t0))
    }

    @Test
    fun `a kickoff after the first sighting never moves the clock later`() {
        val rule = rule()
        val card = alaves()
        capped(rule, card, t0)
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 + 2 * hour, t0)
        assertTrue(capped(rule, card, t0 + 3 * hour + 46 * minute))
    }

    @Test
    fun `a kickoff heard before the lists sight the card starts its clock`() {
        // A fresh process (the nightly run, a new install, a restart days later): the scores answer first.
        val rule = rule()
        val card = alaves()
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - 5 * hour, t0)
        assertTrue(capped(rule, card, t0))
    }

    @Test
    fun `B7 a kickoff heard before the first sighting is the wake's clock too`() {
        val rule = rule()
        val card = alaves()
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - hour, t0)
        assertEquals(t0 + 2 * hour + 45 * minute + 1, rule.nextChangeAt(listOf(card), t0, unsighted = false))
    }

    @Test
    fun `B2 a restore arriving after the lists sighted a re-listed game never brings back the old clock`() {
        val rule = rule()
        val card = untimed()
        val back = t0 + hour + gap
        assertFalse(capped(rule, card, back))
        val saved = mapOf(SportsLiveUnconfirmedCards.keyOf(card) to SportsLiveUnconfirmedCards.Sighting(t0, t0, rule.capOf(card), goneSinceMs = t0 + hour))
        rule.install(saved, back) { }
        assertFalse(capped(rule, card, back))
    }

    @Test
    fun `B8 a new ESPN day that drops matches tells the lists once`() {
        val matched = SportsLiveMatchedEvents()
        val card = alaves()
        matched.record(listOf(card.streamKey), AlertFixtures.live(1, 0), t0)
        val before = matched.revision.value
        matched.record(listOf("other"), AlertFixtures.live(1, 0).copy(eventId = "x"), t0 + 30 * hour)
        assertEquals(before + 1, matched.revision.value)
    }

    @Test
    fun `a kickoff lowers only the listing that is current under the id`() {
        // An older listing under the same id (other sides, since gone) keeps its own clock.
        val rule = rule()
        val old = untimed(name = "Valencia vs Monaco", sport = "Soccer", id = "alaves-espanyol")
        val card = alaves()
        capped(rule, old, t0 - 10 * hour)
        capped(rule, card, t0)
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - 5 * hour, t0)
        assertTrue(capped(rule, card, t0))
        assertEquals(t0 - 10 * hour + rule.capOf(old) + 1, rule.nextChangeAt(listOf(old), t0 - 10 * hour))
    }

    @Test
    fun `a kickoff that moves a clock tells the lists once`() {
        val rule = rule()
        val card = alaves()
        capped(rule, card, t0)
        val before = rule.changes.value
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - hour, t0)
        assertEquals(before + 1, rule.changes.value)
        rule.noteStarted(listOf(SportsLiveUnconfirmedCards.keyOf(card)), t0 - hour, t0)
        assertEquals(before + 1, rule.changes.value)
    }

    // --- R5: a matched card is sighted too --------------------------------------------------------------------------------

    @Test
    fun `matched all evening then the match lapses at Eastern midnight - capped from its real first sighting`() {
        val rule = rule()
        val card = alaves()
        val matched = SportsLiveMatchedEvents()
        matched.record(listOf(card.streamKey), AlertFixtures.live(1, 0), t0)
        assertFalse(capped(rule, card, t0, matched))
        assertFalse(capped(rule, card, t0 + 2 * hour, matched))
        // Eastern midnight (t0 is 03:00 Eastern): the same store's match has lapsed.
        assertFalse(capped(rule, card, t0 + 21 * hour - 1, matched))
        assertTrue(capped(rule, card, t0 + 21 * hour, matched))
    }

    @Test
    fun `a matched card is waited for at its match's end`() {
        val rule = rule()
        val card = alaves()
        val matched = SportsLiveMatchedEvents()
        matched.record(listOf(card.streamKey), AlertFixtures.live(1, 0), t0)
        capped(rule, card, t0, matched)
        assertEquals(t0 + 21 * hour, rule.nextChangeAt(listOf(card), t0, matched = matched))
        // Lapsed and past its cap: nothing more to wait for.
        assertNull(rule.nextChangeAt(listOf(card), t0 + 21 * hour, matched = matched))
        // First seen 2 h before midnight: its match ends then, its cap later.
        val late = rule()
        val evening = t0 + 19 * hour
        matched.record(listOf(card.streamKey), AlertFixtures.live(1, 0), evening)
        capped(late, card, evening, matched)
        assertEquals(evening + late.capOf(card) + 1, late.nextChangeAt(listOf(card), evening, matched = matched))
    }

    // --- #885: a kickoff heard is for the game heard of only ----------------------------------------------------------------

    @Test
    fun `885 a kickoff heard before the restore never caps the next meeting`() {
        val rule = rule()
        val card = alaves()
        val key = SportsLiveUnconfirmedCards.keyOf(card)
        // The scores answer before the sightings are restored.
        rule.noteStarted(listOf(key), t0 - 3 * hour, t0)
        var saved = emptyMap<String, SportsLiveUnconfirmedCards.Sighting>()
        rule.install(mapOf(key to SportsLiveUnconfirmedCards.Sighting(t0 - 2 * hour, t0 - minute, rule.capOf(card))), t0) { saved = it }
        assertFalse(capped(rule, card, t0))
        // The restored sighting took the kickoff, and it is saved.
        assertEquals(t0 - 3 * hour, saved[key]?.firstMs)
        assertTrue(capped(rule, card, t0 + hour))
        // Gone 12 h, then the pair's next meeting.
        rule.noteLoaded(setOf("a"), emptyList(), t0 + hour)
        assertFalse(capped(rule, card, t0 + hour + gap))
    }

    @Test
    fun `885 a kickoff heard 12 h ago and never sighted is ignored`() {
        val key = SportsLiveUnconfirmedCards.keyOf(alaves())
        val recent = rule()
        recent.noteStarted(listOf(key), t0 - hour, t0)
        assertTrue(capped(recent, alaves(), t0 + gap - 1))
        val old = rule()
        old.noteStarted(listOf(key), t0 - hour, t0)
        assertFalse(capped(old, alaves(), t0 + gap))
        // The next meeting's kickoff replaces it.
        val next = rule()
        next.noteStarted(listOf(key), t0 - hour, t0)
        next.noteStarted(listOf(key), t0 + gap - hour, t0 + gap)
        assertEquals(t0 + gap - hour + next.capOf(alaves()) + 1, next.nextChangeAt(listOf(alaves()), t0 + gap))
    }
}
