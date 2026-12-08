package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.repository.SportsLiveLoad
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #686 stage A: gate data v2 (what is kept per replay, across a restart), the D1 rule as one pure function
 * ([ReplayRule.hidden]), the decision clock, every profile's rule (D6) and the cold-start profile seam (D3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveReplayGateV2Test {

    private class MemoryStore(var text: String? = null, private val delayMs: Long = 0L) : SportsLiveMaskStore {
        var writes = 0
        override fun read(): String? {
            if (delayMs > 0) Thread.sleep(delayMs)
            return text
        }

        override fun write(text: String) {
            writes++
            this.text = text
        }
    }

    private val h = 60 * 60_000L
    private val day = 24 * h
    private val t0 = AlertFixtures.START
    private var now = t0
    private var profile: Int? = 1

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
    }

    @After
    fun tearDown() = SportsLiveExtraSources.reset()

    // --- Fixtures ---

    private fun game(id: String = "g1", name: String = "Team A vs Team B", start: Long? = t0, sport: String? = "Soccer", addon: String = "a") =
        AlertFixtures.item(name = name, id = id, addonId = addon, startMs = start, sport = sport).copy(kind = SportsLiveKind.REPLAY)

    private fun folder(id: String = "f1", name: String = "Team A replays", sport: String? = "Soccer") =
        AlertFixtures.item(name = name, id = id, sport = sport).let {
            it.copy(kind = SportsLiveKind.REPLAY, teams = null, meta = it.meta.copy(type = ContentType.SERIES, rawType = "series"))
        }

    private val teamA = listOf(FollowedTeam(name = "Team A", sport = "Soccer"))

    private fun ended(eventId: String, start: Long?, at: Long, home: String = "Team A", away: String = "Team B") =
        ProtectedGame(eventId = eventId, home = home, away = away, startMs = start, savedAtMs = at, endedAtMs = at)

    private fun savedGame(eventId: String, start: Long?, at: Long) =
        ProtectedGame(eventId = eventId, home = "Team B", away = "Team A", startMs = start, savedAtMs = at)

    private fun rule(
        mode: ScoresMode,
        followed: List<FollowedTeam> = emptyList(),
        myTeams: Boolean = true,
        games: List<ProtectedGame> = emptyList(),
        sectionOn: Boolean = true,
        profileId: Int = 1
    ) = SportsLiveReplayGate.Rule(
        profileId, mode,
        SpoilerProtection(games = games, followed = followed, myTeamsResults = myTeams && followed.isNotEmpty(), nowMs = now),
        sectionOn
    )

    private fun record(item: SportsLiveItem, firstSeen: Long = t0, espn: String? = null) =
        KnownReplay.of(item, firstSeen).copy(espnEventId = espn)

    private val showMine = rule(ScoresMode.SHOW, teamA)

    // --- A.1: the D1 table, one row per case ---

    private data class Row(val name: String, val r: KnownReplay, val rule: SportsLiveReplayGate.Rule?, val asOf: Long, val hidden: Boolean)

    private fun rows(): List<Row> {
        val g = game()
        val key = replayKeyOf(g.streamKey)
        val copy = game(id = "g1-copy", addon = "b")
        val backToBack = game(id = "g2", start = t0 + 24 * h)
        val undated = game(id = "u1", start = null)
        val future = game(id = "fut", start = t0 + 5 * day)
        val archive = record(game(id = "old", start = t0 - 10 * day))
        val revealedMatched = listOf(ended("401", t0, t0 + 3 * h))
        val revealedOwn = listOf(ended(SpoilerProtection.REPLAY_PREFIX + key, t0, t0 + 3 * h))
        val revealedOther = listOf(ended(SpoilerProtection.REPLAY_PREFIX + replayKeyOf(copy.streamKey), t0 + h, t0 + 3 * h))
        val savedAndEnded = revealedOwn + savedGame("402", t0, t0 + h)
        val inWin = t0 + 47 * h
        val past = t0 + 49 * h
        val show = rule(ScoresMode.SHOW)
        val hide = rule(ScoresMode.HIDE_UNTIL_FOCUSED)
        val off = rule(ScoresMode.OFF)
        return listOf(
            // Show (nothing followed or saved)
            Row("show in window", record(g), show, inWin, false),
            Row("show saved for later", record(g), rule(ScoresMode.SHOW, games = listOf(savedGame("402", t0, t0))), inWin, true),
            // Show + my teams
            Row("mine in window", record(g), showMine, inWin, true),
            Row("mine past window", record(g), showMine, past, false),
            Row("mine my-teams switches off", record(g), rule(ScoresMode.SHOW, teamA, myTeams = false), inWin, false),
            Row("mine posted late (48 h from first listed)", record(g, firstSeen = t0 + 30 * h), showMine, t0 + 70 * h, true),
            Row("mine posted late, past its 48 h", record(g, firstSeen = t0 + 30 * h), showMine, t0 + 79 * h, false),
            Row("mine no start", record(undated), showMine, inWin, true),
            Row("mine no start past window", record(undated), showMine, past, false),
            Row("mine revealed matched", record(g, espn = "401"), rule(ScoresMode.SHOW, teamA, games = revealedMatched), inWin, false),
            Row("mine revealed unmatched", record(g), rule(ScoresMode.SHOW, teamA, games = revealedOwn), inWin, false),
            Row("mine other add-on's copy revealed", record(g), rule(ScoresMode.SHOW, teamA, games = revealedOther), inWin, false),
            Row("mine watched (ended entry)", record(g), rule(ScoresMode.SHOW, teamA, games = revealedOwn), inWin, false),
            Row("mine saved wins over ended", record(g), rule(ScoresMode.SHOW, teamA, games = savedAndEnded), inWin, true),
            Row("mine back-to-back game after game 1 revealed", record(backToBack, firstSeen = t0 + 26 * h), rule(ScoresMode.SHOW, teamA, games = revealedOwn), t0 + 30 * h, true),
            Row("mine undated pair revealed once", record(undated), rule(ScoresMode.SHOW, teamA, games = listOf(ended("x", null, t0 + h))), inWin, true),
            Row("mine add-on start in the future (window from first seen)", record(future), showMine, inWin, true),
            Row("mine add-on start in the future, past window", record(future), showMine, past, false),
            Row("mine archive game", archive, showMine, t0 + h, false),
            Row("mine Sports & Live off", record(g), rule(ScoresMode.SHOW, teamA, sectionOn = false), inWin, false),
            // Hide until I reveal
            Row("hide in window", record(g), hide, inWin, true),
            Row("hide past window (no window)", record(g), hide, t0 + 10 * day, true),
            Row("hide revealed", record(g), rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = revealedOwn), inWin, false),
            Row("hide revealed matched", record(g, espn = "401"), rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = revealedMatched), inWin, false),
            Row("hide undated pair revealed once", record(undated), rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = listOf(ended("x", null, t0 + h))), inWin, true),
            Row("hide Sports & Live off", record(g), rule(ScoresMode.HIDE_UNTIL_FOCUSED, sectionOn = false), inWin, false),
            // Never show
            Row("off", record(g), off, inWin, true),
            Row("off revealed or watched", record(g), rule(ScoresMode.OFF, games = revealedOwn), inWin, true),
            Row("off archive", archive, off, t0 + h, true),
            Row("off Sports & Live off", record(g), rule(ScoresMode.OFF, sectionOn = false), inWin, false),
            // Folders
            Row("folder show nothing followed", record(folder()), show, inWin, false),
            Row("folder show a saved game", record(folder()), rule(ScoresMode.SHOW, games = listOf(savedGame("402", t0, t0))), inWin, true),
            Row("folder mine, followed team's sport", record(folder()), showMine, t0 + 10 * day, true),
            Row("folder mine, another sport", record(folder(sport = "Basketball")), showMine, inWin, false),
            Row("folder mine, unknown sport", record(folder(sport = null)), showMine, inWin, true),
            Row("folder mine never ends by a reveal", record(folder()), rule(ScoresMode.SHOW, teamA, games = revealedOwn), inWin, true),
            Row("folder hide", record(folder()), hide, inWin, true),
            Row("folder hide revealed", record(folder()), rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = revealedOwn), inWin, true),
            Row("folder off", record(folder()), off, inWin, true),
            Row("folder Sports & Live off", record(folder()), rule(ScoresMode.OFF, sectionOn = false), inWin, false),
            // Fail closed and keep
            Row("rule not read", record(g), null, inWin, true),
            Row("past the keep", record(g), off, t0 + SportsLiveReplayGate.KEEP_MS, false),
            // Read back from a v1 file (no card)
            Row("v1 show nothing followed", KnownReplay("v1", false, t0, t0), show, inWin, false),
            Row("v1 show another team followed", KnownReplay("v1", false, t0, t0), rule(ScoresMode.SHOW, listOf(FollowedTeam("Team C"))), inWin, true),
            Row("v1 show a saved game", KnownReplay("v1", false, t0, t0), rule(ScoresMode.SHOW, games = listOf(savedGame("402", t0, t0))), inWin, true),
            Row("v1 hide", KnownReplay("v1", false, t0, t0), hide, inWin, true)
        )
    }

    @Test
    fun `the D1 rule gives the written answer for every mode, case and kind`() {
        for (row in rows()) assertEquals(row.name, row.hidden, ReplayRule.hidden(row.r, row.rule, row.asOf))
    }

    // --- A.2: restart gives the same answers ---

    @Test
    fun `a restart reads every replay back as it was, with the same answers`() {
        val store = MemoryStore()
        SportsLiveReplayGate.install(store)
        val items = listOf(game(), game(id = "g2", name = "Team C vs Team D", start = t0 + h), folder(), game(id = "u1", start = null))
        SportsLiveReplayGate.remember(items)
        SportsLiveReplayGate.attachEspnMatches(mapOf("g1" to "401"))
        val before = items.associate { it.id to SportsLiveReplayGate.recordOf(it.id) }
        restart(store)
        for ((id, record) in before) assertEquals(id, record, SportsLiveReplayGate.recordOf(id))
        // The critique B3 case: a followed team's replay hidden, another team's not, after the restart too.
        SportsLiveReplayGate.onRule(showMine)
        assertTrue(SportsLiveReplayGate.hides("g1"))
        assertFalse(SportsLiveReplayGate.hides("g2"))
        // A reveal of its matched ESPN game ends it exactly.
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, teamA, games = listOf(ended("401", t0, now))))
        assertFalse(SportsLiveReplayGate.hides("g1"))
    }

    private fun restart(store: MemoryStore, legacy: MemoryStore? = null) {
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
        SportsLiveReplayGate.install(store, legacy)
    }

    // --- A.3: no re-stamp ---

    @Test
    fun `listing again never moves a replay's window, only its keep`() {
        SportsLiveReplayGate.onRule(showMine)
        SportsLiveReplayGate.remember(listOf(game()))
        now = t0 + 25 * h
        SportsLiveReplayGate.remember(listOf(game()))
        now = t0 + 47 * h
        SportsLiveReplayGate.onForeground(now)
        assertTrue(SportsLiveReplayGate.hides("g1"))
        now = t0 + 49 * h
        SportsLiveReplayGate.remember(listOf(game()))
        assertFalse(SportsLiveReplayGate.hides("g1"))
        assertNotNull("still known", SportsLiveReplayGate.answer("g1"))
        assertEquals(t0, SportsLiveReplayGate.recordOf("g1")!!.firstSeenMs)
    }

    // --- A.4: v1 migration, corrupt v2 ---

    @Test
    fun `a v1 file's replays are known and fail closed until listed again, and v1 goes only after a good v2 write`() {
        val legacy = MemoryStore("v1\ng1\u001F$t0\u001Fg")
        val store = MemoryStore()
        restart(store, legacy)
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, listOf(FollowedTeam("Team C", sport = "Soccer"))))
        assertTrue("no card: hidden for any follow", SportsLiveReplayGate.hides("g1"))
        assertTrue("v1 kept until a v2 write", legacy.text!!.startsWith("v1"))
        SportsLiveReplayGate.remember(listOf(game()))
        assertFalse("listed again: the D1 answer (Team C does not play)", SportsLiveReplayGate.hides("g1"))
        assertEquals(t0, SportsLiveReplayGate.recordOf("g1")!!.firstSeenMs)
        assertEquals("", legacy.text)
        assertTrue(store.text!!.startsWith("v2"))
    }

    @Test
    fun `a v2 file cut short starts empty and learns again`() {
        val store = MemoryStore("v2\ng1\u001Fg\u001F1")
        restart(store)
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        assertNull(SportsLiveReplayGate.answer("g1"))
        SportsLiveReplayGate.remember(listOf(game()))
        assertTrue(SportsLiveReplayGate.hides("g1"))
    }

    // --- A.5: a clock ahead or behind loses nothing ---

    @Test
    fun `replays stamped in the future are kept and can still end once listed again (688)`() {
        val ahead = KnownReplay.of(game(), t0 + 30 * day)
        val store = MemoryStore(KnownReplayCodec.encode(listOf(ahead)))
        restart(store)
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveReplayGate.hides("g1"))
        SportsLiveReplayGate.remember(listOf(game(id = "other")))
        assertTrue("nothing written lost", KnownReplayCodec.decode(store.text)!!.any { it.id == "g1" })
        SportsLiveReplayGate.remember(listOf(game()))
        assertEquals(now, SportsLiveReplayGate.recordOf("g1")!!.firstSeenMs)
        assertEquals(now, SportsLiveReplayGate.recordOf("g1")!!.lastSeenMs)
    }

    // --- A.6: cap ---

    @Test
    fun `over the cap the replays listed longest ago go, never the listing, one write per real change`() {
        val store = MemoryStore()
        SportsLiveReplayGate.install(store)
        SportsLiveReplayGate.remember((0 until SportsLiveReplayGate.MAX_KNOWN).map { game(id = "r$it") })
        now += day
        val fresh = (0 until 100).map { game(id = "n$it") }
        SportsLiveReplayGate.remember(fresh)
        assertEquals(SportsLiveReplayGate.MAX_KNOWN, KnownReplayCodec.decode(store.text)!!.size)
        fresh.forEach { assertNotNull(it.id, SportsLiveReplayGate.recordOf(it.id)) }
        assertEquals(2, store.writes)
        now += h
        SportsLiveReplayGate.remember(fresh)
        assertEquals("listed again: nothing to write", 2, store.writes)
    }

    // --- A.7: folder videos ---

    @Test
    fun `a team folder's videos survive a restart and hide with it`() {
        val store = MemoryStore()
        SportsLiveReplayGate.install(store)
        SportsLiveReplayGate.remember(listOf(folder()))
        SportsLiveReplayGate.rememberVideos("f1", listOf("f1:ep1", "f1:ep2"))
        restart(store)
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("f1:ep1"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("f1:ep2"))
    }

    // --- A.8: cold start and switch (D3) ---

    @Test
    fun `before the active profile is known, or while its rule is not read, a known replay is hidden`() {
        SportsLiveReplayGate.remember(listOf(game()))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, profileId = 1))
        profile = null
        assertTrue(SportsLiveReplayGate.hides("g1"))
        // The store says profile 2 is active while only profile 1's Show rule was read: still hidden, with no bump.
        profile = 2
        assertTrue(SportsLiveReplayGate.hides("g1"))
        val before = SportsLiveReplayGate.stamp()
        profile = 3
        assertNotEquals("a switch changes the stamp at once", before, SportsLiveReplayGate.stamp())
    }

    // --- A.9: a failed settings read ---

    @Test
    fun `a profile whose settings read fails has no rule (hidden) and is read again`() = runTest {
        var calls = 0
        val good = showMine
        val rules = mutableListOf<Map<Int, SportsLiveReplayGate.Rule?>?>()
        val job = launch {
            sportsLiveGateRules(flowOf(listOf(1)), {
                flow {
                    calls++
                    if (calls == 1) error("settings unreadable")
                    emit(good)
                }
            }, retryMs = 1_000L).collect { rules += it }
        }
        runCurrent()
        assertEquals(mapOf(1 to null), rules.last())
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(mapOf(1 to good), rules.last())
        job.cancel()
    }

    // --- A.10: background learning and ESPN matches ---

    @Test
    fun `a load published without the section opening teaches the gate its replays, an early one too`() = runTest {
        val catalog = CatalogDescriptor(type = ContentType.fromString("sport"), rawType = "sport", id = "k", name = "Replays")
        val addon = Addon(
            id = "a", name = "Addon a", version = "1.0.0", description = null, logo = null,
            baseUrl = "https://example.invalid", catalogs = listOf(catalog), types = listOf(catalog.type), resources = emptyList()
        )
        val claimed = MutableStateFlow(listOf(ClaimedCatalog(addon, catalog, "k", SportsLiveKind.REPLAY, false)))
        val latest = MutableStateFlow<SportsLiveLoad?>(
            SportsLiveLoad(items = listOf(game()), failures = emptyList(), loadedAtMs = t0, claimedKeys = setOf("k"), partial = true)
        )
        val job = launch { sportsLiveReplayLearner(latest, claimed) { now }.collect { SportsLiveReplayGate.remember(it) } }
        runCurrent()
        assertNotNull("partial load learned", SportsLiveReplayGate.recordOf("g1"))
        latest.value = SportsLiveLoad(items = listOf(game(), game(id = "g2", start = t0 + h)), failures = emptyList(), loadedAtMs = t0 + 1, claimedKeys = setOf("k"))
        runCurrent()
        assertNotNull(SportsLiveReplayGate.recordOf("g2"))
        job.cancel()
        // A strict match fills its ESPN game; a Results reveal of that game then ends the hide.
        SportsLiveReplayGate.attachEspnMatches(mapOf("g1" to "401"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveReplayGate.hides("g1"))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = listOf(ended("401", null, now))))
        assertFalse(SportsLiveReplayGate.hides("g1"))
    }

    // --- A.11: one decision clock ---

    @Test
    fun `answers move only at a change or when the app comes to the front, which bumps only when one changed`() {
        SportsLiveReplayGate.onRule(showMine)
        SportsLiveReplayGate.remember(listOf(game()))
        now = t0 + 49 * h
        // Two surfaces asking between changes agree (both before the window's end was noticed).
        assertTrue(SportsLiveReplayGate.hides("g1"))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("g1"))
        val changes = SportsLiveReplayGate.changes.value
        SportsLiveReplayGate.onForeground(t0 + 47 * h + 1)
        assertEquals("before the window's end: no bump", changes, SportsLiveReplayGate.changes.value)
        SportsLiveReplayGate.onForeground(now)
        assertEquals("after it: one bump", changes + 1, SportsLiveReplayGate.changes.value)
        assertFalse(SportsLiveReplayGate.hides("g1"))
        SportsLiveReplayGate.onForeground(now + h)
        assertEquals(changes + 1, SportsLiveReplayGate.changes.value)
    }

    // --- A.12: D6, every profile ---

    @Test
    fun `the launcher hides a replay any profile hides, and every one while profiles or rules are not read`() {
        SportsLiveReplayGate.remember(listOf(game()))
        assertTrue("profile list not read", SportsLiveReplayGate.hidesForAnyProfile("g1"))
        SportsLiveReplayGate.onRules(mapOf(1 to rule(ScoresMode.SHOW, profileId = 1), 2 to rule(ScoresMode.HIDE_UNTIL_FOCUSED, profileId = 2)))
        assertTrue(SportsLiveReplayGate.hidesForAnyProfile("g1"))
        assertFalse(SportsLiveReplayGate.hides("g1"))
        SportsLiveReplayGate.onRules(mapOf(1 to rule(ScoresMode.SHOW, profileId = 1), 2 to null))
        assertTrue("unread profile", SportsLiveReplayGate.hidesForAnyProfile("g1"))
        SportsLiveReplayGate.onRules(mapOf(1 to rule(ScoresMode.SHOW, profileId = 1)))
        assertFalse(SportsLiveReplayGate.hidesForAnyProfile("g1"))
        // A profile created later is read and counted without a restart.
        SportsLiveReplayGate.onRules(mapOf(1 to rule(ScoresMode.SHOW, profileId = 1), 3 to rule(ScoresMode.OFF, profileId = 3)))
        assertTrue(SportsLiveReplayGate.hidesForAnyProfile("g1"))
        assertFalse(SportsLiveReplayGate.hidesForAnyProfile("never-listed"))
    }

    @Test
    fun `every profile's rule is read, profiles added later too, none before the list is read`() = runTest {
        val profiles = MutableStateFlow<List<Int>?>(null)
        val seen = mutableListOf<Map<Int, SportsLiveReplayGate.Rule?>?>()
        val job = launch { sportsLiveGateRules(profiles, { pid -> flowOf(rule(ScoresMode.SHOW, profileId = pid)) }).collect { seen += it } }
        runCurrent()
        assertNull(seen.last())
        profiles.value = listOf(1)
        runCurrent()
        assertEquals(setOf(1), seen.last()!!.keys)
        profiles.value = listOf(1, 2)
        runCurrent()
        assertEquals(setOf(1, 2), seen.last()!!.keys)
        job.cancel()
    }

    // --- A.13: the lean card answers as the card ---

    @Test
    fun `a followed team follows the kept lean card exactly as the card it was taken from`() {
        val cards = listOf(
            game(name = "Team A vs Team B"), game(name = "Team B @ Team A", sport = null), game(name = "Pacers @ 76ers", sport = "Basketball"),
            game(name = "Toledo Rockets vs Houston Rockets", sport = "NCAAF"), game(name = "Arsenal Women vs Chelsea Women", sport = "Soccer"),
            game(name = "Lakers vs Kings", sport = "NBA"), game(name = "Sydney Kings vs Perth Wildcats", sport = "NBL"),
            game(name = "Panthers vs Bruins", sport = "NHL"), game(name = "Carolina Panthers vs Atlanta Falcons", sport = "NFL"),
            game(name = "Team A vs Team B", sport = "Sports"), folder(), folder(sport = null)
        )
        val teams = listOf(
            FollowedTeam("Team A"), FollowedTeam("Team A", sport = "Soccer"), FollowedTeam("Philadelphia 76ers", sport = "Basketball"),
            FollowedTeam("Toledo Rockets", sport = "NCAAF"), FollowedTeam("Arsenal Women", sport = "Soccer"),
            FollowedTeam("Sacramento Kings", espnId = "23", league = "basketball/nba"), FollowedTeam("Florida Panthers", espnId = "26", league = "hockey/nhl"),
            FollowedTeam("Carolina Panthers", espnId = "29", league = "football/nfl")
        )
        var compared = 0
        for (card in cards) {
            val lean = LeanReplay.of(card).toItem()
            for (team in teams) {
                assertEquals("${card.meta.name} / ${team.name}", SportsLiveTeams.follows(team, card), SportsLiveTeams.follows(team, lean))
                assertEquals("${card.meta.name} / ${team.name} folder", ReplayRule.folderMayHold(team, card), ReplayRule.folderMayHold(team, lean))
                compared++
            }
        }
        assertEquals(cards.size * teams.size, compared)
    }

    // --- A.15: the gate alone decides for the ids it knows ---

    @Test
    fun `the section's day-long mark never outlives a reveal or a switch for a replay the gate knows`() {
        SportsLiveReplayGate.remember(listOf(game()))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        SportsLiveExtraSources.markSpoilerSafe("g1", true)
        SportsLiveExtraSources.markSpoilerSafe("not-known", true)
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("g1"))
        // Revealed, then a switch to another (Show) profile: the first profile's mark never holds for it.
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = listOf(ended(SpoilerProtection.REPLAY_PREFIX + replayKeyOf(game().streamKey), t0, now))))
        profile = 2
        SportsLiveReplayGate.onRules(mapOf(2 to rule(ScoresMode.SHOW, profileId = 2)))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("g1"))
        // A day-long mark read back from disk (a new process) never outlives the gate's answer either.
        val masks = MemoryStore()
        SportsLiveExtraSources.installMaskStore(masks)
        SportsLiveExtraSources.markSpoilerSafe("g1", true)
        SportsLiveExtraSources.markSpoilerSafe("not-known", true)
        val saved = masks.text
        SportsLiveExtraSources.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
        SportsLiveReplayGate.remember(listOf(game()))
        SportsLiveReplayGate.onRules(mapOf(2 to rule(ScoresMode.SHOW, profileId = 2)))
        SportsLiveExtraSources.installMaskStore(MemoryStore(saved))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("g1"))
        // An id the gate does not know keeps the section's mark.
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("not-known"))
    }

    // --- Review fixes (2026-12-01 Gemini, stage A) ---

    @Test
    fun `a replay the section opens hidden this process stays masked for that profile although the gate shows it (BLOCK-1)`() {
        SportsLiveReplayGate.remember(listOf(game()))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("g1"))
        // Catch up or a Game page hiding its result opens it hidden.
        SportsLiveExtraSources.markSpoilerSafe("g1", true)
        assertTrue(SportsLiveExtraSources.isSpoilerSafe("g1"))
        SportsLiveExtraSources.markSpoilerSafe("g1", false)
        assertFalse(SportsLiveExtraSources.isSpoilerSafe("g1"))
    }

    @Test
    fun `a team folder stays hidden unless its sport clearly differs from every followed team's (BLOCK-2)`() {
        val cases = listOf(
            Triple(folder(name = "Lakers Replays", sport = "NBA"), FollowedTeam("Lakers", sport = "Basketball"), true),
            Triple(folder(name = "Basketball Replays", sport = "Basketball"), FollowedTeam("Duke", sport = "Basketball", espnId = "150", league = "basketball/mens-college-basketball"), true),
            Triple(folder(name = "Tennis Replays", sport = "Tennis"), FollowedTeam("Player", espnId = "1", league = "tennis/atp"), true),
            Triple(folder(name = "Football Replays", sport = "Football"), FollowedTeam("Carolina Panthers", espnId = "29", league = "football/nfl"), true),
            Triple(folder(name = "Hockey Replays", sport = "NHL"), FollowedTeam("Lakers", sport = "Basketball"), false),
            Triple(folder(name = "Lakers Replays", sport = "Basketball"), FollowedTeam("Arsenal", sport = "Soccer"), false)
        )
        for ((f, team, hidden) in cases) {
            assertEquals("${f.meta.name} / ${team.name}", hidden, ReplayRule.hidden(record(f), rule(ScoresMode.SHOW, listOf(team)), t0 + h))
        }
    }

    @Test
    fun `questions asked while the file is slow share one 2 s wait, never one each (BLOCK-3)`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val store = object : SportsLiveMaskStore {
            override fun read(): String? {
                gate.await()
                return null
            }

            override fun write(text: String) = Unit
        }
        SportsLiveReplayGate.install(store, readOn = { Thread(it).start() })
        val started = System.nanoTime()
        repeat(3) { SportsLiveReplayGate.hides("g$it") }
        val tookMs = (System.nanoTime() - started) / 1_000_000
        gate.countDown()
        assertTrue("took $tookMs ms", tookMs < SportsLiveReplayGate.INSTALL_WAIT_MS + 1_000L)
    }

    @Test
    fun `a save asked while one is writing is written after it (BLOCK-4)`() {
        val worker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        try {
            val saves = SportsLiveReplayGateFeed.Debounced(worker, 10L)
            val writing = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            val done = java.util.concurrent.CountDownLatch(2)
            saves {
                writing.countDown()
                release.await()
                done.countDown()
            }
            writing.await()
            saves { done.countDown() }
            release.countDown()
            assertTrue(done.await(2, java.util.concurrent.TimeUnit.SECONDS))
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun `a clock set back after a boot clock ahead judges every replay again at once (BLOCK-6)`() {
        val store = MemoryStore(KnownReplayCodec.encode(listOf(KnownReplay.of(game(), t0))))
        now = t0 + SportsLiveReplayGate.KEEP_MS + day
        restart(store)
        SportsLiveReplayGate.onRule(rule(ScoresMode.OFF))
        assertFalse(SportsLiveReplayGate.hides("g1"))
        now = t0 + h
        SportsLiveReplayGate.onForeground(now)
        assertTrue(SportsLiveReplayGate.hides("g1"))
    }

    @Test
    fun `a collector whose read fails is collected again, never ending the process (BLOCK-7)`() = runTest {
        var calls = 0
        keepCollecting(retryMs = 10L) {
            calls++
            if (calls < 3) throw java.io.IOException("datastore")
        }
        assertEquals(3, calls)
    }

    @Test
    fun `the section judges a listed card whose record is past its keep as listed now (BLOCK-8)`() {
        SportsLiveReplayGate.remember(listOf(game()))
        now = t0 + SportsLiveReplayGate.KEEP_MS
        SportsLiveReplayGate.onForeground(now)
        assertTrue(sportsLiveHidesReplayLinks(game(), true, ScoresMode.OFF, null, SpoilerProtection(nowMs = now)))
    }

    @Test
    fun `a reveal before a late-posted replay still ends it (F2)`() {
        val late = record(game(), firstSeen = t0 + 12 * h)
        val revealed = rule(ScoresMode.HIDE_UNTIL_FOCUSED, games = listOf(ended(SpoilerProtection.REPLAY_PREFIX + "other", t0, t0 + 2 * h)))
        assertFalse(ReplayRule.hidden(late, revealed, t0 + 13 * h))
    }

    // --- A.16: the file is read off the main thread ---

    @Test
    fun `a question asked before the file is read waits for it and answers from it`() {
        val store = MemoryStore(KnownReplayCodec.encode(listOf(KnownReplay.of(game(), t0))), delayMs = 200L)
        SportsLiveReplayGate.install(store, readOn = { Thread(it).start() })
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveReplayGate.hides("g1"))
        assertTrue(SportsLiveReplayGate.installMs >= 0L)
    }

    // --- The section asks the same rule ---

    @Test
    fun `the section's link rule and the gate agree for a known replay`() {
        SportsLiveReplayGate.remember(listOf(game(), folder()))
        for (r in listOf(rule(ScoresMode.SHOW), showMine, rule(ScoresMode.HIDE_UNTIL_FOCUSED), rule(ScoresMode.OFF))) {
            SportsLiveReplayGate.onRule(r)
            for (item in listOf(game(), folder())) {
                assertEquals("${r.mode} ${item.id}", SportsLiveReplayGate.hides(item.id), sportsLiveHidesReplayLinks(item, true, r.mode, null, r.protection))
            }
        }
    }

    // --- #743 B4: Catch up's match made before the replay is listed ---

    @Test
    fun `743 B4 - a match attached before the replay is listed is applied when it is`() {
        SportsLiveReplayGate.attachEspnMatches(mapOf("g743" to "401743"))
        assertNull(SportsLiveReplayGate.recordOf("g743"))
        SportsLiveReplayGate.remember(listOf(game(id = "g743")))
        assertEquals("401743", SportsLiveReplayGate.recordOf("g743")!!.espnEventId)
        // Applied once: a later listing keeps it, a later attach still wins.
        SportsLiveReplayGate.remember(listOf(game(id = "g743")))
        assertEquals("401743", SportsLiveReplayGate.recordOf("g743")!!.espnEventId)
        SportsLiveReplayGate.attachEspnMatches(mapOf("g743" to "401744"))
        assertEquals("401744", SportsLiveReplayGate.recordOf("g743")!!.espnEventId)
    }

    @Test
    fun `743 B4 - waiting matches are bounded, the oldest go first`() {
        val over = SportsLiveReplayGate.MAX_PENDING_ESPN + 5
        SportsLiveReplayGate.attachEspnMatches((0 until over).associate { "p$it" to "40$it" })
        SportsLiveReplayGate.remember(listOf(game(id = "p0"), game(id = "p${over - 1}")))
        assertNull("over the cap: the oldest dropped", SportsLiveReplayGate.recordOf("p0")!!.espnEventId)
        assertEquals("40${over - 1}", SportsLiveReplayGate.recordOf("p${over - 1}")!!.espnEventId)
    }
}
