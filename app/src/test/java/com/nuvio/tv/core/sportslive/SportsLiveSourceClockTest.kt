package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #683 item 1: a source whose clock is hours early (feed lab 2026-11-29: one addon's whole catalogs 5 h early, every sport,
 * rows marked live) has its offset learned from the games ESPN matches, and its listings ESPN cannot match (cricket here)
 * wait on Upcoming at the corrected start on every list. Nothing changes when the evidence is thin or mixed, for a listing
 * ESPN routes or matched itself, for other catalogs, channels, or a source that lists late.
 */
class SportsLiveSourceClockTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private val minute = 60_000L
    private val hour = 60 * minute

    // Sunday 18:10Z: the source lists its games at 18:00Z, ESPN has them at 23:00Z (local 18:00 written as UTC).
    private val now = ms("2026-11-29T18:10:00Z")
    private val listed = ms("2026-11-29T18:00:00Z")
    private val clock = SportsLiveSourceClock.shared
    private val live = claimed("live", "Live Events")

    @After
    fun tearDown() {
        clock.clear()
        SportsLiveEspnStarts.shared.clear()
    }

    private fun item(id: String, name: String, genre: String, catalog: ClaimedCatalog = live, released: String = "2026-11-29T18:00:00.000Z") =
        SportsLiveItemBucketer.describe(meta(id, name, genre, released), catalog, now)

    private fun cricket(catalog: ClaimedCatalog = live) = item("cricket", "🔴 LIVE: South Africa vs Bangladesh", "🏏 Cricket", catalog)

    /** [count] of the source's NBA games matched by ESPN, each listed [early] before ESPN's start. */
    private fun learn(count: Int = 10, early: Long = 5 * hour, at: Long = now, catalog: ClaimedCatalog = live, from: Int = 0) {
        for (i in from until from + count) {
            val game = item("nba$i", "🔴 LIVE: Home $i vs Away $i", "🏀 Basketball", catalog)
            clock.note(listOf(listingOf(game)), event(listed + early), at)
        }
    }

    private fun listingOf(item: SportsLiveItem) =
        SportsLiveSourceClock.Listing(SportsLiveSourceReliability.keyOf(item), item.streamKey, item.listedStartMs!!)

    @Test
    fun `the offset is the samples' half hour when nearly all agree, else none`() {
        val h5 = -5 * hour
        assertEquals(h5, SportsLiveSourceClock.offsetOf(List(10) { h5 }))
        // Pre-show listings a quarter of an hour either side still agree.
        assertEquals(h5, SportsLiveSourceClock.offsetOf(listOf(h5, h5 - 15 * minute, h5 + 15 * minute, h5, h5, h5 + 10 * minute, h5, h5, h5, h5)))
        assertEquals(-(5 * hour + 30 * minute), SportsLiveSourceClock.offsetOf(List(10) { -(5 * hour + 30 * minute) }))
        // Too few listings.
        assertNull(SportsLiveSourceClock.offsetOf(List(9) { h5 }))
        // A catalog with some rows right: 19 of 20 agree (95 %) is enough, 18 of 19 is not.
        assertEquals(h5, SportsLiveSourceClock.offsetOf(List(19) { h5 } + 0L))
        assertNull(SportsLiveSourceClock.offsetOf(List(18) { h5 } + 0L))
        // On time, half an hour early, late, or further off than any clock: nothing.
        assertNull(SportsLiveSourceClock.offsetOf(List(10) { 0L }))
        assertNull(SportsLiveSourceClock.offsetOf(List(10) { -30 * minute }))
        assertNull(SportsLiveSourceClock.offsetOf(List(10) { 5 * hour }))
        assertNull(SportsLiveSourceClock.offsetOf(List(10) { -15 * hour }))
    }

    @Test
    fun `a listing ESPN cannot match waits on Upcoming at its source's corrected start, on every list`() {
        val card = cricket()
        assertTrue(card.isLive)
        assertEquals(listOf("cricket"), SportsLiveItemBucketer.bucket(listOf(card), now).getValue(SportsLiveTab.LIVE_NOW).map { it.id })

        learn()
        val corrected = listed + 5 * hour
        val tabs = SportsLiveItemBucketer.bucket(listOf(card), now)
        assertTrue(tabs.getValue(SportsLiveTab.LIVE_NOW).isEmpty())
        val upcoming = tabs.getValue(SportsLiveTab.UPCOMING).single()
        assertEquals(corrected, upcoming.startMs)
        assertFalse(upcoming.isLive)
        // The listing itself is kept, so a list built again from a corrected row never moves it twice.
        assertEquals(listed, upcoming.listedStartMs)
        assertEquals(upcoming, SportsLiveItemBucketer.reclock(upcoming, now))
        // Home's row and the player's panel (one tab), the alerts (reclock) and the next tick read the same start.
        assertTrue(SportsLiveItemBucketer.bucketTab(listOf(card), SportsLiveTab.LIVE_NOW, now).isEmpty())
        assertFalse(SportsLiveItemBucketer.reclock(card, now).isLive)
        assertEquals(corrected, SportsLiveItemBucketer.nextClockChange(listOf(card), now))
        // Live from the corrected start, for a live window.
        val later = corrected + minute
        assertEquals(listOf("cricket"), SportsLiveItemBucketer.bucket(listOf(card), later).getValue(SportsLiveTab.LIVE_NOW).map { it.id })
    }

    @Test
    fun `the offset only holds a LIVE back, never makes a row live its listing has ended or not started`() {
        learn()
        // Live by its listed clock alone (no status): held back now, as a 🔴 row is.
        val clocked = item("clocked", "South Africa vs Bangladesh", "🏏 Cricket")
        assertTrue(clocked.liveByClock && clocked.isLive)
        assertFalse(SportsLiveItemBucketer.reclock(clocked, now).isLive)
        // Once its listed window is over it is not made live by the corrected clock (a finished game's row stays ended).
        val afterListedWindow = listed + 4 * hour + minute
        assertFalse(SportsLiveItemBucketer.reclock(clocked, afterListedWindow).isLive)
        assertEquals(listed, SportsLiveItemBucketer.reclock(clocked, afterListedWindow).startMs)
        // An upcoming listing keeps its listed time until its listing has it live.
        val upcoming = item("later", "India vs Australia", "🏏 Cricket", released = "2026-11-29T20:00:00.000Z")
        assertEquals(upcoming.startMs, SportsLiveItemBucketer.reclock(upcoming, now).startMs)
    }

    @Test
    fun `thin or mixed evidence changes nothing`() {
        val card = cricket()
        learn(count = 9)
        assertTrue(SportsLiveItemBucketer.reclock(card, now).isLive)
        // Ten early and one on time: the catalog is not all of one clock.
        learn(count = 1, from = 9)
        learn(count = 1, early = 0L, from = 20)
        assertNull(clock.offsetOf(SportsLiveSourceReliability.keyOf(card), now))
        assertTrue(SportsLiveItemBucketer.reclock(card, now).isLive)
        assertEquals(listed, SportsLiveItemBucketer.reclock(card, now).startMs)
    }

    @Test
    fun `a listing ESPN routes or matched itself, another catalog, a channel and a late source keep their listing`() {
        // Twenty early games: the on-time match below still leaves 20 of 21 agreeing.
        learn(count = 20)
        // ESPN routes it (its own match, or none, decides): an NBA listing nobody matched yet.
        val routed = item("routed", "🔴 LIVE: Home 99 vs Away 99", "🏀 Basketball")
        assertTrue(SportsLiveItemBucketer.reclock(routed, now).isLive)
        // ESPN matched this cricket listing itself (in play): its own match stands.
        val matched = cricket()
        clock.note(listOf(listingOf(matched)), event(listed), now)
        assertTrue(SportsLiveItemBucketer.reclock(matched, now).isLive)
        assertEquals(-5 * hour, clock.offsetOf(SportsLiveSourceReliability.keyOf(matched), now))
        // ...while the same source's next cricket listing, unmatched, does move.
        assertFalse(SportsLiveItemBucketer.reclock(item("cricket2", "🔴 LIVE: India vs Australia", "🏏 Cricket"), now).isLive)
        // The same addon's other catalog has its own clock.
        val other = cricket(claimed("other", "Other Events"))
        assertTrue(SportsLiveItemBucketer.reclock(other, now).isLive)
        // A channel never moves.
        val channel = SportsLiveItemBucketer.describe(meta("ch", "Sports 1 [South Africa vs Bangladesh]", "🏏 Cricket", null), claimed("ch", "Channels", SportsLiveKind.CHANNELS), now)
        assertEquals(channel, SportsLiveItemBucketer.reclock(channel, now))
        // A source listing five hours late is never moved earlier.
        val lateCatalog = claimed("late", "Late Events")
        learn(early = -5 * hour, catalog = lateCatalog, from = 40)
        assertNull(clock.offsetOf("a|a_tv_late", now))
    }

    @Test
    fun `a routed listing moves once ESPN's boards answered without it, and not when ESPN then matches it`() {
        learn(count = 20)
        val routed = item("routed", "🔴 LIVE: Home 99 vs Away 99", "🏀 Basketball")
        assertTrue(SportsLiveItemBucketer.reclock(routed, now).isLive)
        val before = clock.revision.value
        clock.noteUnmatched(listOf(listingOf(routed)), now)
        assertTrue(clock.revision.value > before)
        val moved = SportsLiveItemBucketer.reclock(routed, now)
        assertFalse(moved.isLive)
        assertEquals(listed + 5 * hour, moved.startMs)
        // ESPN finds it after all (in play): its own match stands.
        clock.note(listOf(listingOf(routed)), event(listed), now)
        assertEquals(-5 * hour, clock.offsetOf(SportsLiveSourceReliability.keyOf(routed), now))
        assertTrue(SportsLiveItemBucketer.reclock(routed, now).isLive)
    }

    @Test
    fun `the offset goes when the source fixes its clock or the evidence gets old`() {
        val card = cricket()
        learn()
        assertFalse(SportsLiveItemBucketer.reclock(card, now).isLive)
        // Two of its next games matched on time: 10 of 12 agree, under 95 %.
        learn(count = 2, early = 0L, at = now + 30 * minute, from = 20)
        assertTrue(SportsLiveItemBucketer.reclock(card, now + 30 * minute).isLive)

        clock.clear()
        learn()
        assertFalse(SportsLiveItemBucketer.reclock(card, now).isLive)
        // Six hours on with no new match, the samples are too old: nothing is kept on the device or for the next day.
        val stale = now + SportsLiveSourceClock.SAMPLE_TTL_MS + minute
        assertNull(clock.offsetOf(SportsLiveSourceReliability.keyOf(card), stale))
        assertEquals(listed, SportsLiveItemBucketer.reclock(card, stale).startMs)
    }

    @Test
    fun `a change of offset bumps the revision once, a repeat match does not`() {
        val before = clock.revision.value
        learn(count = 9)
        assertEquals(before, clock.revision.value)
        learn(count = 1, from = 9)
        val learned = clock.revision.value
        assertTrue(learned > before)
        learn()
        assertEquals(learned, clock.revision.value)
    }

    private fun event(start: Long) = ScoreSnapshot(
        eventId = "e$start", league = EspnLeague("basketball", "nba"), startMs = start, state = ScoreState.PRE, clockText = null,
        isFinal = false, home = team("Home"), away = team("Away")
    )

    private fun team(name: String) = ScoreTeam(
        id = name, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = name,
        logo = null, score = null, linescores = emptyList()
    )

    private fun claimed(id: String, name: String, kind: SportsLiveKind = SportsLiveKind.EVENTS): ClaimedCatalog {
        val catalog = CatalogDescriptor(type = ContentType.fromString("tv"), rawType = "tv", id = id, name = name)
        val addon = Addon(
            id = "a",
            name = "Source A",
            version = "1.0.0",
            description = null,
            logo = null,
            baseUrl = "https://a.example.invalid",
            catalogs = listOf(catalog),
            types = listOf(catalog.type),
            resources = emptyList()
        )
        return ClaimedCatalog(addon, catalog, "a_tv_$id", kind)
    }

    private fun meta(id: String, name: String, genre: String, released: String?) = MetaPreview(
        id = id,
        type = ContentType.UNKNOWN,
        rawType = "tv",
        name = name,
        poster = null,
        posterShape = PosterShape.LANDSCAPE,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = null,
        genres = listOf(genre),
        released = released
    )
}
