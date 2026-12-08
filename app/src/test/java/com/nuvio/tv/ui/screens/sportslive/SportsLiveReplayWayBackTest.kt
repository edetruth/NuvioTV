package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLivePlayedTime
import com.nuvio.tv.core.sportslive.SportsLiveReplayPositions
import com.nuvio.tv.core.sportslive.SportsLiveReplayResume
import com.nuvio.tv.core.sportslive.SportsLiveReplayStarts
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.model.Stream
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * #686 stage B (the way back, owner D1): Reveal result on a Replays card, watched by time actually played, resume from
 * the Replays tab, saved for later beating a reveal of the same teams' other game, the section's folder rule = the
 * gate's, an open link list masked when its replay becomes hidden, and the D4 line in Settings.
 */
class SportsLiveReplayWayBackTest {

    private val min = 60_000L
    private val h = 60 * min
    private val t0 = AlertFixtures.START
    private var now = t0 + 3 * h
    private var profile: Int? = 1

    @Before
    fun setUp() {
        SportsLiveExtraSources.reset()
        SportsLiveReplayResume.reset()
        SportsLiveExtraSources.nowMs = { now }
        SportsLiveReplayGate.nowMs = { now }
        SportsLiveReplayGate.activeProfile = { profile }
    }

    @After
    fun tearDown() {
        SportsLiveExtraSources.reset()
        SportsLiveReplayResume.reset()
    }

    // --- Fixtures (ids that differ from every name, so a leak of the id is visible) ---

    private fun game(id: String, name: String = "Team A vs Team B", start: Long? = t0, addon: String = "a", alternates: List<SportsLiveItem> = emptyList()) =
        AlertFixtures.item(name = name, id = id, addonId = addon, startMs = start, sport = "Soccer", alternates = alternates)
            .copy(kind = SportsLiveKind.REPLAY)

    private fun folder(id: String, name: String, sport: String?) =
        AlertFixtures.item(name = name, id = id, sport = sport).let {
            it.copy(kind = SportsLiveKind.REPLAY, teams = null, meta = it.meta.copy(type = ContentType.SERIES, rawType = "series"))
        }

    private val teamA = listOf(FollowedTeam(name = "Team A", sport = "Soccer"))

    private fun rule(mode: ScoresMode, followed: List<FollowedTeam> = emptyList(), games: List<ProtectedGame> = emptyList()) =
        SportsLiveReplayGate.Rule(1, mode, SpoilerProtection(games = games, followed = followed, myTeamsResults = followed.isNotEmpty(), nowMs = now))

    private class Profiles(val active: MutableStateFlow<Int>, val prefs: SportsLivePreferencesDataStore, val one: TestPreferencesStore, val two: TestPreferencesStore)

    private fun profiles(): Profiles {
        val one = TestPreferencesStore()
        val two = TestPreferencesStore()
        val active = MutableStateFlow(1)
        val factory = mockk<ProfileDataStoreFactory> {
            every { get(1, SportsLivePreferencesDataStore.FEATURE) } returns one
            every { get(2, SportsLivePreferencesDataStore.FEATURE) } returns two
        }
        val manager = mockk<ProfileManager> { every { activeProfileId } returns active }
        return Profiles(active, SportsLivePreferencesDataStore(factory, manager).also { it.nowMs = { now } }, one, two)
    }

    private fun TestScope.store(p: Profiles, played: SportsLivePlayedTime) = SpoilerProtectionStore(p.prefs, played, { now }, backgroundScope)

    // --- B.1: Reveal result is offered where the gate hides a game, never elsewhere; the menu stays within its cap ---

    @Test
    fun `Reveal result is offered on a hidden Replays game card only`() {
        val card = game("rv-1")
        val teamFolder = folder("rv-f", "Team A replays", "Soccer")
        data class Row(val name: String, val tab: SportsLiveTab, val item: SportsLiveItem, val mode: ScoresMode?, val hidden: Boolean, val saved: Boolean, val offered: Boolean)
        val rows = listOf(
            Row("unmatched followed game under Show and my teams", SportsLiveTab.REPLAYS, card, ScoresMode.SHOW, hidden = true, saved = false, offered = true),
            Row("any hidden game under Hide until I reveal", SportsLiveTab.REPLAYS, card, ScoresMode.HIDE_UNTIL_FOCUSED, hidden = true, saved = false, offered = true),
            Row("Never show", SportsLiveTab.REPLAYS, card, ScoresMode.OFF, hidden = true, saved = false, offered = false),
            Row("a team folder", SportsLiveTab.REPLAYS, teamFolder, ScoresMode.HIDE_UNTIL_FOCUSED, hidden = true, saved = false, offered = false),
            Row("a card not hidden", SportsLiveTab.REPLAYS, card, ScoresMode.SHOW, hidden = false, saved = false, offered = false),
            Row("a saved matched game (Watch later reads Reveal result)", SportsLiveTab.REPLAYS, card, ScoresMode.SHOW, hidden = true, saved = true, offered = false),
            Row("Scores setting not read yet", SportsLiveTab.REPLAYS, card, null, hidden = true, saved = false, offered = false),
            Row("another tab", SportsLiveTab.LIVE_NOW, card, ScoresMode.HIDE_UNTIL_FOCUSED, hidden = true, saved = false, offered = false)
        )
        rows.forEach { r ->
            assertEquals(r.name, r.offered, sportsLiveOffersReplayReveal(r.tab, r.item, r.mode, r.hidden, r.saved))
        }
    }

    @Test
    fun `the Replays menu keeps its 7-entry cap with Start over, Watch later and Reveal result, and Reveal never takes first focus`() {
        val full = SportsLiveMenuOffer(
            report = true, chooseStream = true, gameStats = true, teamPages = 1, watchLater = true,
            revealReplay = true, startOver = true, details = true
        )
        val slots = sportsLiveMenuSlots(full)
        assertEquals(
            listOf(
                SportsLiveMenuSlot.START_OVER, SportsLiveMenuSlot.CHOOSE_STREAM, SportsLiveMenuSlot.GAME_STATS, SportsLiveMenuSlot.WATCH_LATER,
                SportsLiveMenuSlot.REVEAL_REPLAY, SportsLiveMenuSlot.TEAM_PAGE, SportsLiveMenuSlot.REPORT
            ),
            slots
        )
        assertTrue(slots.size <= SPORTS_LIVE_MENU_MAX)
        // An unmatched card: Reveal result and Details only (with Report); Details takes the first focus.
        assertEquals(
            listOf(SportsLiveMenuSlot.DETAILS, SportsLiveMenuSlot.REVEAL_REPLAY, SportsLiveMenuSlot.REPORT),
            sportsLiveMenuSlots(SportsLiveMenuOffer(report = true, revealReplay = true, details = true))
        )
        // Within the cap, Details stays.
        assertTrue(SportsLiveMenuSlot.DETAILS in sportsLiveMenuSlots(SportsLiveMenuOffer(report = true, revealReplay = true, chooseStream = true, details = true)))
    }

    // --- B.2: Reveal on an unmatched card: one hashed record, no add-on id, the card and its other copy come back ---

    @Test
    fun `Reveal on an unmatched card writes one hashed replay record and the card and its other add-on copy come back`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        val copy = game("rv-other-addon-copy-77", name = "Team B vs Team A", start = t0 + 30 * min, addon = "b")
        val card = game("rv-secret-content-id-42", alternates = listOf(copy))
        SportsLiveReplayGate.remember(listOf(card))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveReplayGate.hides(card.id))
        assertTrue(SportsLiveReplayGate.hides(copy.id))

        store.revealReplay(card, matched = null)

        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertEquals(1, protection.games.size)
        val record = protection.games.single()
        assertEquals(SpoilerProtection.REPLAY_PREFIX + replayKeyOf(card.streamKey), record.eventId)
        assertNotNull(record.endedAtMs)
        // Nothing of the add-on id or address in the profile's (synced) settings.
        val stored = p.one.data.first().asMap().values.joinToString(" ")
        assertFalse(stored.contains(card.id))
        assertFalse(stored.contains("example.invalid"))
        assertFalse(stored.contains(card.streamKey))

        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.HIDE_UNTIL_FOCUSED, protection.copy(nowMs = now)))
        assertFalse(SportsLiveReplayGate.hides(card.id))
        assertFalse(SportsLiveReplayGate.hides(copy.id))
    }

    @Test
    fun `Reveal on a matched card ends its ESPN game, as Results' Reveal does`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        val final = AlertFixtures.final(101, 99)
        val card = AlertFixtures.item(id = "rv-matched-9").copy(kind = SportsLiveKind.REPLAY)
        store.revealReplay(card, matched = final)
        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertEquals(listOf(final.eventId), protection.games.map { it.eventId })
        assertTrue(protection.revealed(final.eventId))
    }

    // --- Saved for later beats a reveal / watch of the same two teams' other game ---

    @Test
    fun `a reveal of game 1 never ends game 2 of the same two teams saved for later a day later`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        val game2Start = t0 + 24 * h
        p.prefs.updateProtectedGames(1) {
            listOf(ProtectedGame(eventId = "402", home = "Team B", away = "Team A", startMs = game2Start, savedAtMs = now))
        }
        val game1 = game("rv-series-g1", start = t0)
        val game2 = game("rv-series-g2", start = game2Start)
        store.revealReplay(game1, matched = null)

        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertEquals(listOf("402"), protection.saved.map { it.eventId })
        now = game2Start + 3 * h
        SportsLiveReplayGate.remember(listOf(game2, game1))
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.SHOW, protection.copy(nowMs = now)))
        assertTrue(SportsLiveReplayGate.hides(game2.id))
        // The same game's replay (start within 6 h) does end the saved entry.
        store.revealReplay(game("rv-series-g2-copy", start = game2Start + h), matched = null)
        assertTrue(p.prefs.spoilerProtectionOf(1).first().saved.isEmpty())
    }

    // --- B.3: watched by time actually played (past half), or to its end; for the profile that started it ---

    @Test
    fun `a replay counts as watched only once half its length was actually played, or at its natural end`() = runTest {
        val p = profiles()
        var clock = 0L
        val played = SportsLivePlayedTime { clock }
        val store = store(p, played)
        runCurrent()
        val length = 100 * min
        fun play(id: String, ms: Long) {
            played.onPlaying(id, true)
            clock += ms
            played.onPlaying(id, false)
        }
        suspend fun records() = p.prefs.spoilerProtectionOf(1).first().games.map { it.eventId }

        val a = game("rv-watch-a")
        store.onReplayStarted(listOf(a))
        play(a.id, 49 * min)
        store.onProgress(a.id, length)
        runCurrent()
        assertTrue("49% played: nothing", records().isEmpty())

        val b = game("rv-watch-b", name = "Team C vs Team D")
        store.onReplayStarted(listOf(b))
        play(b.id, 5 * min)
        // A seek to 60%: the playhead is far, the time played is not.
        store.onProgress(b.id, length)
        runCurrent()
        assertTrue("seek past half: nothing", records().isEmpty())

        play(a.id, 2 * min)
        store.onProgress(a.id, length)
        runCurrent()
        assertEquals("51% played: watched", listOf(SpoilerProtection.REPLAY_PREFIX + replayKeyOf(a.streamKey)), records())

        played.onFinished(b.id)
        runCurrent()
        assertEquals("natural end: watched", 2, records().size)

        val live = game("rv-live-c", name = "Team E vs Team F")
        store.onReplayStarted(listOf(live))
        play(live.id, 90 * min)
        store.onProgress(live.id, 0L)
        runCurrent()
        assertEquals("a live stream (no length): nothing", 2, records().size)
    }

    @Test
    fun `a replay started under profile 1 and finished after a switch to profile 2 is watched for profile 1`() = runTest {
        val p = profiles()
        val played = SportsLivePlayedTime { 0L }
        val store = store(p, played)
        runCurrent()
        val card = game("rv-switch-1")
        store.onReplayStarted(listOf(card))
        p.active.value = 2
        played.onFinished(card.id)
        runCurrent()
        assertTrue(p.prefs.spoilerProtectionOf(2).first().games.isEmpty())
        assertEquals(listOf(SpoilerProtection.REPLAY_PREFIX + replayKeyOf(card.streamKey)), p.prefs.spoilerProtectionOf(1).first().games.map { it.eventId })
    }

    // --- B.4: resume from the Replays tab ---

    @Test
    fun `a replay's place is kept by its ESPN game when matched, else by its hashed key`() {
        val card = game("rv-resume-secret-5")
        val key = sportsLiveReplayResumeKey(card, null)
        assertTrue(key.startsWith(SpoilerProtection.REPLAY_PREFIX))
        assertEquals(SpoilerProtection.REPLAY_PREFIX.length + 16, key.length)
        assertFalse(key.contains(card.id))
        val final = AlertFixtures.final(101, 99)
        // Catch up keeps a matched game's place by its event id: both lists share it.
        assertEquals(final.eventId, sportsLiveReplayResumeKey(card, final))
    }

    @Test
    fun `the Replays tab resumes at 40 min, Start over plays from 0, and the place goes to the profile that started it`() {
        val p = profiles()
        val positions = SportsLiveReplayPositions(p.prefs)
        val card = game("rv-resume-1")
        val key = sportsLiveReplayResumeKey(card, null)
        positions.register(listOf(card.id), key, startMs = 40 * min)
        assertEquals(40 * min, SportsLiveReplayResume.startFor(card.id))

        // A switch while it plays: the place still goes to profile 1.
        p.active.value = 2
        SportsLiveReplayResume.onProgress(card.id, 41 * min, 100 * min)
        runBlocking {
            p.active.value = 1
            val saved = withTimeout(5_000) { p.prefs.replayPositions.first { key in it } }
            assertEquals(41 * min, SportsLiveReplayResume.resumeAt(saved[key]))
            p.active.value = 2
            assertTrue(p.prefs.replayPositions.first().isEmpty())
        }

        // Start over: from the beginning.
        positions.register(listOf(card.id), key, startMs = null)
        assertNull(SportsLiveReplayResume.startFor(card.id))
    }

    // --- B.6: the section's folder rule is the gate's (sport-scoped) ---

    @Test
    fun `team folders hide in the section exactly as the gate hides them`() {
        val inSport = folder("rv-f-soccer", "Team A replays", "Soccer")
        val otherSport = folder("rv-f-hoops", "Lakers replays", "Basketball")
        val unknown = folder("rv-f-unknown", "Replays archive", null)
        data class Row(val name: String, val rule: SportsLiveReplayGate.Rule, val item: SportsLiveItem, val hidden: Boolean)
        val showMine = rule(ScoresMode.SHOW, teamA)
        val rows = listOf(
            Row("followed team's sport, Show + my teams", showMine, inSport, true),
            Row("another sport, Show + my teams", showMine, otherSport, false),
            Row("unknown sport, Show + my teams", showMine, unknown, true),
            Row("nothing followed, Show", rule(ScoresMode.SHOW), inSport, false),
            Row("Hide until I reveal", rule(ScoresMode.HIDE_UNTIL_FOCUSED), otherSport, true),
            Row("Never show", rule(ScoresMode.OFF), otherSport, true)
        )
        rows.forEach { r ->
            val section = sportsLiveHidesReplayLinks(r.item, replay = true, mode = r.rule.mode, match = null, protection = r.rule.protection)
            assertEquals(r.name, r.hidden, section)
            assertEquals(r.name + " (gate)", r.hidden, ReplayRule.hidden(KnownReplay.of(r.item, now), r.rule, now))
        }
    }

    // --- Inside the section: an open link list never keeps a newly hidden replay's raw link names ---

    @Test
    fun `an open link list is masked when its replay becomes hidden, and left alone otherwise`() {
        val card = game("rv-pick-1", name = "Team A 2-1 Team B")
        val scored = Stream(
            name = "Team A 2-1 Team B", title = null, description = null, url = "https://cdn.example.invalid/r.m3u8", ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Sports", addonLogo = null
        )
        val open = SportsLivePlayState.Picking(card, listOf(scored), spoilerSafe = false)
        val masked = sportsLiveRemaskedPick(open, { true }) { spoilerSafeReplay(it, "Team A vs Team B") }
        assertNotNull(masked)
        assertTrue(masked!!.spoilerSafe)
        assertFalse(masked.streams.single().name.orEmpty().contains("2-1"))
        assertFalse(masked.item.meta.name.contains("2-1"))
        assertNull(sportsLiveRemaskedPick(open, { false }) { it })
        assertNull(sportsLiveRemaskedPick(open.copy(spoilerSafe = true), { true }) { it })
        assertNull(sportsLiveRemaskedPick(SportsLivePlayState.Idle, { true }) { it })
    }

    // --- Stage B fix round: one entry point for every replay start ---

    @Test
    fun `the one replay entry point keeps the place under the ESPN game and writes the watched record for it`() = runTest {
        val p = profiles()
        val played = SportsLivePlayedTime { 0L }
        val store = store(p, played)
        runCurrent()
        val starts = SportsLiveReplayStarts(SportsLiveReplayPositions(p.prefs, backgroundScope), store)
        val final = AlertFixtures.final(101, 99)
        val card = game("rv-start-matched-1")
        val key = sportsLiveReplayResumeKey(card, final)
        starts.start(listOf(card), final, key, resumeAt = 40 * min)
        assertEquals(final.eventId, SportsLiveReplayResume.eventFor(card.id))
        assertEquals(40 * min, SportsLiveReplayResume.startFor(card.id))
        starts.start(listOf(card), final, key, resumeAt = 40 * min, startOver = true)
        assertNull("Start over plays from 0", SportsLiveReplayResume.startFor(card.id))
        runCurrent()
        assertFalse("Start over forgot the place", key in p.prefs.replayPositions.first())

        played.onFinished(card.id)
        runCurrent()
        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertTrue("watched: its ESPN game ended, as Results reads it", protection.revealed(final.eventId))
        assertTrue(protection.games.none { it.eventId.startsWith(SpoilerProtection.REPLAY_PREFIX) })
    }

    @Test
    fun `every replay start in the app goes through the one entry point, and Results' Watch replay names its own game`() {
        val root = java.io.File("src/main/java/com/nuvio/tv")
        assertTrue("run from the app module", root.isDirectory)
        val plays = Regex("""\b(playReplay|onPlayCatchUpReplay)\(""")
        val entry = Regex("""\b(startReplay|prepareReplay|replayStarts\.start|replayStarts\.startResuming|onReplayStarted)\(""")
        val missing = ArrayList<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "SportsLiveNavGraph.kt" }.forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { i, line ->
                if (!plays.containsMatchIn(line) || line.contains("fun playReplay(")) return@forEachIndexed
                if ((maxOf(0, i - 8)..i).none { entry.containsMatchIn(lines[it]) }) missing += "${file.name} line ${i + 1}"
            }
        }
        assertEquals(emptyList<String>(), missing)
        // Results' row passes its game: Replays' own matches are read only while the Replays tab is shown.
        val column = java.io.File(root, "ui/screens/sportslive/SportsLiveSectionColumn.kt").readText()
        assertTrue(column.contains("onWatchReplay(replay, resultsReplayTitle(row), row.event)"))
    }

    // --- Stage B fix round: Reveal is never a dead button ---

    @Test
    fun `Reveal on game 1 or an undated card brings it back though the same teams' game a day later stays saved`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        val game2Start = t0 + 24 * h
        p.prefs.updateProtectedGames(1) {
            listOf(ProtectedGame(eventId = "402", home = "Team B", away = "Team A", startMs = game2Start, savedAtMs = now))
        }
        val game1 = game("rv-dead-g1", start = t0)
        val game2 = game("rv-dead-g2", start = game2Start)
        val undated = game("rv-dead-undated", start = null)
        SportsLiveReplayGate.remember(listOf(game1, game2, undated))
        suspend fun protection() = p.prefs.spoilerProtectionOf(1).first().copy(nowMs = now)
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.SHOW, protection()))
        // Saved game 2 names the same two sides within a day and a half: both cards are hidden and offer Reveal.
        assertTrue(SportsLiveReplayGate.hides(game1.id))
        assertTrue(SportsLiveReplayGate.hides(undated.id))

        store.revealReplay(game1, matched = null)
        store.revealReplay(undated, matched = null)

        val after = protection()
        assertEquals("game 2 stays saved", listOf("402"), after.saved.map { it.eventId })
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.SHOW, after))
        assertFalse(SportsLiveReplayGate.hides(game1.id))
        assertFalse(SportsLiveReplayGate.hides(undated.id))
        assertTrue(SportsLiveReplayGate.hides(game2.id))
        listOf(game1, undated).forEach { card ->
            val hidden = sportsLiveHidesReplayLinks(card, replay = true, mode = ScoresMode.SHOW, match = null, protection = after)
            assertFalse("no Reveal offered again", sportsLiveOffersReplayReveal(SportsLiveTab.REPLAYS, card, ScoresMode.SHOW, hidden, savedMatched = false))
        }
    }

    // --- Stage B fix round: the session's "opened hidden" mark ends with every reveal or watch ---

    @Test
    fun `a replay opened hidden this session is unmasked by its reveal or watch, wherever that was written`() {
        val card = game("rv-mark-1")
        val other = game("rv-mark-2", name = "Team C vs Team D")
        SportsLiveReplayGate.remember(listOf(card, other))
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW))
        SportsLiveExtraSources.markSpoilerSafe(card.id, true)
        SportsLiveExtraSources.markSpoilerSafe(other.id, true)
        assertTrue("opened hidden while the gate shows it: masked this session", SportsLiveExtraSources.isSpoilerSafe(card.id))
        assertTrue(SportsLiveExtraSources.isSpoilerSafe(other.id))

        // Its own record (Reveal on its card, watched past half) and an ESPN game ended elsewhere (Results, the Game page,
        // the Player card, the Full-Time alert, watched live).
        val espnReveal = ProtectedGame(eventId = "401", home = "Team C", away = "Team D", startMs = t0, savedAtMs = now, endedAtMs = now)
        SportsLiveReplayGate.onRule(rule(ScoresMode.SHOW, games = listOf(SpoilerProtection.replayRecord(card, now), espnReveal)))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(card.id))
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(other.id))
    }

    // --- Fix-check: an open player keeps its mask; Saved for later is the gate's own rule ---

    @Test
    fun `an in-player switch to a hidden replay pins the new video until the player closes`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        runCurrent()
        val first = game("rv-sw-1")
        val second = game("rv-sw-2")
        SportsLiveReplayGate.remember(listOf(first, second))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        SportsLiveExtraSources.markSpoilerSafe(first.id, true)
        val pins = SportsLivePlayerPins().also { it.pin(listOf(first.id, null)) }
        // Switch (Episodes panel, Next Episode, autoplay) to a second hidden replay: it is pinned at the switch.
        SportsLiveExtraSources.markSpoilerSafe(second.id, true)
        pins.pin(listOf(second.id))
        pins.pin(listOf(second.id))
        // Its mask ends in the gate (revealed): the open player still masks both.
        SportsLiveExtraSources.markSpoilerSafe(second.id, false)
        assertTrue(SportsLiveExtraSources.isMaskedInPlayer(first.id))
        assertTrue("the switched-to video stays masked", SportsLiveExtraSources.isMaskedInPlayer(second.id))
        pins.unpinAll()
        assertFalse(SportsLiveExtraSources.isMaskedInPlayer(first.id))
        assertFalse("closing releases every pin", SportsLiveExtraSources.isMaskedInPlayer(second.id))
    }

    @Test
    fun `a replay watched past half keeps its mask in the open player and drops it only at the next open`() = runTest {
        val p = profiles()
        var clock = 0L
        val played = SportsLivePlayedTime { clock }
        val store = store(p, played)
        runCurrent()
        val card = game("rv-pin-1")
        SportsLiveReplayGate.remember(listOf(card))
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        SportsLiveExtraSources.markSpoilerSafe(card.id, true)
        val pins = SportsLiveExtraSources.pinPlaying(listOf(card.id, null))
        assertEquals(listOf(card.id), pins)

        store.onReplayStarted(listOf(card))
        played.onPlaying(card.id, true)
        clock += 60 * min
        played.onPlaying(card.id, false)
        store.onProgress(card.id, 100 * min)
        runCurrent()
        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertTrue("60% played: watched", protection.games.isNotEmpty())
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.HIDE_UNTIL_FOCUSED, protection.copy(nowMs = now)))
        assertFalse("the gate shows it everywhere else", SportsLiveReplayGate.hides(card.id))
        assertTrue("the open player stays masked", SportsLiveExtraSources.isMaskedInPlayer(card.id))
        val link = Stream(
            name = "Team A 2-1 Team B", title = null, description = null, url = "https://cdn.example.invalid/r.m3u8", ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Sports", addonLogo = null
        )
        val maskId = sportsLiveSpoilerMaskId(card.id, null, inPlayer = true)
        assertFalse(SportsLiveExtraSources.spoilerSafeStream(maskId, link, inPlayer = true).name.orEmpty().contains("2-1"))
        // The pin never leaks outside the player: Detail or the Stream screen under it redraws unmasked at once.
        assertFalse("other screens see the gate alone", SportsLiveExtraSources.isSpoilerSafe(card.id))
        assertTrue(SportsLiveExtraSources.spoilerSafeStream(card.id, link).name.orEmpty().contains("2-1"))
        // The player's Episodes panel and detail meta (loadEpisodesIfNeeded, fetchMetaDetails) stay masked too.
        val meta = com.nuvio.tv.domain.model.Meta(
            id = card.id, type = ContentType.MOVIE, rawType = "movie", name = "Team A 2-1 Team B", poster = null,
            posterShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, background = null, logo = null,
            description = "Team A won 2-1", releaseInfo = "Final 2-1", imdbRating = null, genres = emptyList(),
            runtime = null, director = emptyList(), cast = emptyList(), videos = emptyList(), country = null, awards = null,
            language = null, links = emptyList()
        )
        assertFalse(sportsLiveDetailMeta(card.id, meta, inPlayer = true).name.contains("2-1"))
        assertTrue("other screens read the gate", sportsLiveDetailMeta(card.id, meta).name.contains("2-1"))

        SportsLiveExtraSources.unpinPlaying(pins)
        assertFalse("the next open is unmasked", SportsLiveExtraSources.isMaskedInPlayer(card.id))
    }

    @Test
    fun `a card revealed itself is not pinned under Saved for later, the same teams' saved game a day later is`() {
        val game2Start = t0 + 24 * h
        val save = ProtectedGame(eventId = "402", home = "Team B", away = "Team A", startMs = game2Start, savedAtMs = now)
        val game1 = game("rv-pinned-g1", start = t0)
        val game2 = game("rv-pinned-g2", start = game2Start)
        val before = SpoilerProtection(games = listOf(save), nowMs = now)
        assertEquals(setOf(game1.streamKey, game2.streamKey), sportsLiveSavedReplayKeys(listOf(game1, game2), emptyMap(), before))
        val after = SpoilerProtection(games = listOf(save, SpoilerProtection.replayRecord(game1, now)), nowMs = now)
        assertEquals(setOf(game2.streamKey), sportsLiveSavedReplayKeys(listOf(game1, game2), emptyMap(), after))
    }

    // --- #743: one identity per replay (resume, watched record, Reveal) on every surface ---

    private fun ownKey(item: SportsLiveItem) = SpoilerProtection.REPLAY_PREFIX + SpoilerProtection.replayKeyOf(item.streamKey)

    @Test
    fun `743 - a replay Catch up matched keys its place by that game on the Replays tab too, past Today and Yesterday`() {
        val card = game("rv743-key-1")
        SportsLiveReplayGate.remember(listOf(card))
        assertEquals("no game known: its own key", ownKey(card), sportsLiveReplayResumeKey(card, null))
        SportsLiveReplayGate.attachEspnMatches(mapOf(card.id to "401743"))
        assertEquals("401743", sportsLiveReplayEventId(card, null))
        assertEquals("the Replays tab's empty match reads the gate's game", "401743", sportsLiveReplayResumeKey(card, null))
        val final = AlertFixtures.final(101, 99)
        assertEquals("a surface's own strict match wins", final.eventId, sportsLiveReplayResumeKey(card, final))
        // A merged card whose other copy was the one Catch up matched.
        val copy = game("rv743-key-copy", addon = "b")
        SportsLiveReplayGate.remember(listOf(copy))
        SportsLiveReplayGate.attachEspnMatches(mapOf(copy.id to "401744"))
        val merged = game("rv743-key-merged", alternates = listOf(copy))
        assertEquals("401744", sportsLiveReplayResumeKey(merged, null))
    }

    @Test
    fun `743 - a place saved under the old hashed key still resolves under the game's id, the new key winning`() {
        val card = game("rv743-old-1")
        SportsLiveReplayGate.remember(listOf(card))
        SportsLiveReplayGate.attachEspnMatches(mapOf(card.id to "401745"))
        val old = sportsLiveReplayPlace(listOf(card), null, mapOf(ownKey(card) to 40 * min))
        assertEquals(SportsLiveReplayPlace("401745", 40 * min, listOf(ownKey(card))), old)
        val both = sportsLiveReplayPlace(listOf(card), null, mapOf(ownKey(card) to 40 * min, "401745" to 50 * min))
        assertEquals("the new key wins; the old one is still moved away", SportsLiveReplayPlace("401745", 50 * min, listOf(ownKey(card))), both)
        assertEquals(SportsLiveReplayPlace("401745", null, emptyList()), sportsLiveReplayPlace(listOf(card), null, emptyMap()))
    }

    @Test
    fun `743 - Home's Catch up card shows the place the Replays tab kept under the old key`() {
        val final = AlertFixtures.final(101, 99)
        val card = game("rv743-catchup-1")
        val item = com.nuvio.tv.core.sportslive.scores.CatchUpItem(final, listOf(card))
        val offered = mapOf(ownKey(card) to 40 * min)
        assertEquals(40 * min, sportsLiveCatchUpResume(offered, listOf(item))[item.key])
        assertEquals("its own place wins", 50 * min, sportsLiveCatchUpResume(offered + (item.key to 50 * min), listOf(item))[item.key])
        assertEquals(emptyMap<String, Long>(), sportsLiveCatchUpResume(emptyMap(), listOf(item)))
    }

    @Test
    fun `743 - a start moves the old place to the game's id and the watch ends the gate's game`() = runTest {
        val p = profiles()
        val played = SportsLivePlayedTime { 0L }
        val store = store(p, played)
        runCurrent()
        val starts = SportsLiveReplayStarts(SportsLiveReplayPositions(p.prefs, backgroundScope), store)
        val card = game("rv743-start-1")
        SportsLiveReplayGate.remember(listOf(card))
        SportsLiveReplayGate.attachEspnMatches(mapOf(card.id to "401746"))
        p.prefs.updateReplayPositions(1) { mapOf(ownKey(card) to com.nuvio.tv.core.sportslive.ReplayPosition(40 * min, 100 * min, now)) }

        starts.startResuming(listOf(card), null)

        assertEquals("401746", SportsLiveReplayResume.eventFor(card.id))
        assertEquals("resumes where the Replays tab left it", 40 * min, SportsLiveReplayResume.startFor(card.id))
        runCurrent()
        assertFalse("the old place moved", ownKey(card) in p.prefs.replayPositions.first())
        played.onFinished(card.id)
        runCurrent()
        val protection = p.prefs.spoilerProtectionOf(1).first()
        assertTrue("watched: the game Catch up and Results read ended", protection.revealed("401746"))
        assertTrue(protection.games.none { it.eventId.startsWith(SpoilerProtection.REPLAY_PREFIX) })
    }

    @Test
    fun `743 - Reveal on a Replays card the gate knows ends its ESPN game and a save of it`() = runTest {
        val p = profiles()
        val store = store(p, SportsLivePlayedTime { 0L })
        val card = game("rv743-reveal-1")
        SportsLiveReplayGate.remember(listOf(card))
        SportsLiveReplayGate.attachEspnMatches(mapOf(card.id to "401747"))
        p.prefs.updateProtectedGames(1) {
            listOf(ProtectedGame(eventId = "401747", home = "Team A", away = "Team B", startMs = t0, savedAtMs = now))
        }
        SportsLiveReplayGate.onRule(rule(ScoresMode.HIDE_UNTIL_FOCUSED))
        assertTrue(SportsLiveReplayGate.hides(card.id))

        store.revealReplay(card, matched = null, eventId = sportsLiveReplayEventId(card, null))

        val protection = p.prefs.spoilerProtectionOf(1).first().copy(nowMs = now)
        assertEquals(listOf("401747"), protection.games.map { it.eventId })
        assertTrue("Catch up, Results and the Game page read it revealed", protection.revealed("401747"))
        assertFalse(protection.isSaved("401747"))
        SportsLiveReplayGate.onRule(SportsLiveReplayGate.Rule(1, ScoresMode.HIDE_UNTIL_FOCUSED, protection))
        assertFalse(SportsLiveReplayGate.hides(card.id))
        // Again: an ended game stays as it is.
        assertEquals(protection.games, SpoilerProtection.endedReplay(protection.games, card, null, now + h, "401747"))
    }

    @Test
    fun `the player's Sources list masks by the video of a hidden folder when its content id is not known (638)`() {
        val folderId = "rv-638-folder"
        val videoId = "rv-638-episode-7"
        SportsLiveExtraSources.markSpoilerSafe(folderId, true)
        SportsLiveExtraSources.markSpoilerSafeVideos(folderId, listOf(videoId))
        val contentId = "rv-638-other-content-id"
        assertFalse(SportsLiveExtraSources.isSpoilerSafe(contentId))
        val link = Stream(
            name = "Team A 2-1 Team B", title = null, description = null, url = "https://cdn.example.invalid/e.m3u8", ytId = null,
            infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Sports", addonLogo = null
        )
        val groups = listOf(com.nuvio.tv.domain.model.AddonStreams("Sports", null, listOf(link)))
        val maskId = sportsLiveSpoilerMaskId(contentId, videoId, inPlayer = true)
        assertEquals(videoId, maskId)
        val shown = SportsLiveExtraSources.orderGroups(contentId, groups, maskId = maskId, inPlayer = true)
        assertFalse(shown.single().streams.single().name.orEmpty().contains("2-1"))
        // The player's Sources loader passes that id (as its neighbouring sites do).
        val streams = java.io.File("src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerStreams.kt").readText()
        assertTrue(streams.contains("maskId = com.nuvio.tv.ui.screens.sportslive.sportsLiveSpoilerMaskId(contentId, currentVideoId, inPlayer = true)"))
    }
}
