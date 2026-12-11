package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLivePillTime
import com.nuvio.tv.core.sportslive.SportsLiveScoreWait
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** #375: Home's Live now row reads the live truth as Live Now does: waiting for ESPN, Probably ended, the hero's eyebrow. */
class SportsLiveHomeLiveTruthTest {

    private val nowMs = Instant.parse("2026-11-15T20:00:00Z").toEpochMilli()
    private val hour = 3_600_000L

    private fun item(id: String, name: String, sport: String, startMs: Long?) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = listOf(sport)
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false,
        startMs = startMs, sport = sport, startHasTimeOfDay = startMs != null, teams = SportsLiveTeams.parse(name)
    )

    // An NBA game (covered by ESPN), a rugby game (no feed covers it), one over long ago (no feed, past its length).
    private val covered = item("nba", "Indiana Pacers at Philadelphia 76ers", "Basketball", nowMs - hour)
    private val uncovered = item("rugby", "Leinster vs Munster", "Rugby", nowMs - hour)
    private val over = item("over", "Saracens vs Harlequins", "Rugby", nowMs - 5 * hour)
    private val all = listOf(covered, uncovered, over)

    private fun truth(mode: ScoresMode?, wait: SportsLiveScoreWait = SportsLiveScoreWait(), at: Long = nowMs, scores: Map<String, com.nuvio.tv.core.sportslive.scores.ScoreSnapshot> = emptyMap()) =
        homeLiveTruth(all, all, scores, mode, emptySet(), at, wait, SportsLiveEndedGames(), hasRecentLinks = { false })

    @Test
    fun `a covered game waits for ESPN on Home, an uncovered one is live as before, one over long ago reads Probably ended`() {
        val truth = truth(ScoresMode.SHOW)
        assertEquals(setOf(covered.streamKey), truth.awaiting)
        assertEquals(setOf(over.streamKey), truth.probablyEnded)
        assertEquals(nowMs + SportsLiveScoreWait.MAX_WAIT_MS, truth.deadline)
    }

    @Test
    fun `#465 - one off-main-thread pass gives the row's finals, the live truth and what the count leaves out`() {
        val fixture = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
        val final = fixture.copy(startMs = covered.startMs)
        val work = homeLiveWork(all, all, mapOf(covered.streamKey to final), ScoresMode.SHOW, emptySet(), nowMs, nowMs, SportsLiveScoreWait(), SportsLiveEndedGames(), hasRecentLinks = { false })
        // ESPN final: out of the row at once (in its grace too), and no longer waiting.
        assertEquals(setOf(covered.streamKey), work.ended)
        assertTrue(work.truth.awaiting.isEmpty())
        // The count leaves out the game over long ago (Probably ended); the final is still in its grace there.
        assertEquals(setOf(over.streamKey), work.over)
        assertEquals(setOf(over.streamKey), work.truth.probablyEnded)
    }

    @Test
    fun `#509 - before Home's pass lands a covered live card reads as waiting, never Live, and the count is held`() {
        val channel = item("ch", "Sky Sports Main Event", "Football", null).copy(isChannel = true)
        val row = listOf(covered, channel)
        // No pass yet (cold open): the covered game waits, a channel never does, and See all shows no count.
        assertTrue(homeCardWaits(covered, emptySet(), seen = null))
        assertTrue(!homeCardWaits(channel, emptySet(), seen = null))
        assertEquals(setOf(covered.streamKey), homeShownTruth(null, row).awaiting)
        assertNull(homeLiveGameCount(row, emptySet(), row, emptySet(), seen = null))
        // The pass with ESPN's live answer: Live, and counted.
        val live = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
            .copy(state = ScoreState.IN, isFinal = false, startMs = covered.startMs)
        val work = homeLiveWork(row, row, mapOf(covered.streamKey to live), ScoresMode.SHOW, emptySet(), nowMs, nowMs, SportsLiveScoreWait(), SportsLiveEndedGames(), hasRecentLinks = { false })
        assertTrue(homeShownTruth(work, row).awaiting.isEmpty())
        assertEquals(1, homeLiveGameCount(row, emptySet(), row, work.truth.awaiting, work.seen))
        // A card new since that pass waits until its own pass lands; the one already seen keeps its verdict (no flicker).
        val fresh = item("nba2", "Indiana Pacers at Philadelphia 76ers", "Basketball", nowMs - hour)
        assertEquals(setOf(fresh.streamKey), homeShownTruth(work, row + fresh).awaiting)
        assertEquals(1, homeLiveGameCount(row + fresh, emptySet(), row + fresh, work.truth.awaiting, work.seen))
        // The Scores setting still loading: nothing is seen, so nothing reads Live yet.
        val loading = homeLiveWork(row, row, emptyMap(), null, emptySet(), nowMs, nowMs, SportsLiveScoreWait(), SportsLiveEndedGames(), hasRecentLinks = { false })
        assertEquals(setOf(covered.streamKey), homeShownTruth(loading, row).awaiting)
        // G6: and the count stays held, not counted from a pass that judged nothing.
        assertNull(loading.seen)
        assertNull(homeLiveGameCount(row, emptySet(), row, loading.truth.awaiting, loading.seen))
    }

    @Test
    fun `G10 - under Scores Off no card waits for a score, not even before Home's first pass`() {
        assertTrue(!homeCardWaits(covered, emptySet(), seen = null, scoresOff = true))
        assertTrue(homeShownTruth(null, listOf(covered), scoresOff = true).awaiting.isEmpty())
    }

    @Test
    fun `G7 - Home starts from a kept pass only of the same profile and Scores setting, a few minutes old at most`() {
        val work = homeLiveWork(all, all, emptyMap(), ScoresMode.SHOW, emptySet(), nowMs, nowMs, SportsLiveScoreWait(), SportsLiveEndedGames(), hasRecentLinks = { false })
        val kept = HomeLiveWorkCache(work, profile = 1, mode = ScoresMode.SHOW, atMs = nowMs)
        assertEquals(work, homeLiveWorkFor(kept, 1, ScoresMode.SHOW, nowMs + HOME_LIVE_WORK_MAX_AGE_MS))
        assertNull(homeLiveWorkFor(kept, 2, ScoresMode.SHOW, nowMs))
        assertNull(homeLiveWorkFor(kept, 1, ScoresMode.OFF, nowMs))
        assertNull(homeLiveWorkFor(kept, 1, null, nowMs))
        assertNull(homeLiveWorkFor(kept, 1, ScoresMode.SHOW, nowMs + HOME_LIVE_WORK_MAX_AGE_MS + 1))
        assertNull(homeLiveWorkFor(null, 1, ScoresMode.SHOW, nowMs))
        // G7b: on screen, a switch of profile or Scores setting drops the pass at once, before the next one lands.
        assertEquals(work, homeLiveWorkOf(kept, 1, ScoresMode.SHOW))
        assertNull(homeLiveWorkOf(kept, 2, ScoresMode.SHOW))
        assertNull(homeLiveWorkOf(kept, 1, ScoresMode.OFF))
    }

    @Test
    fun `#469 - Hold OK on a Home card Live now has over offers no Watch with, and the picker leaves out every source`() {
        val merged = covered.copy(alternates = listOf(item("alt", "Indiana Pacers at Philadelphia 76ers", "Basketball", nowMs - hour)))
        val keys = sportsLiveHomeOverSourceKeys(listOf(merged, uncovered), setOf(merged.streamKey))
        assertEquals(setOf(merged.streamKey, "a|alt"), keys)
        assertTrue(merged.hasEnded(keys))
        assertTrue(!homeCardMenuEntries(merged, null, followSides = 0, partners = 2, over = true).watchWith)
    }

    @Test
    fun `Scores Off or not read yet - nothing waits, and the wait ends with ESPN's answer or its deadline`() {
        assertTrue(truth(ScoresMode.OFF).awaiting.isEmpty())
        assertTrue(truth(null).awaiting.isEmpty())
        val wait = SportsLiveScoreWait()
        truth(ScoresMode.SHOW, wait)
        assertTrue(truth(ScoresMode.SHOW, wait, at = nowMs + SportsLiveScoreWait.MAX_WAIT_MS).awaiting.isEmpty())
        val answered = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
            .copy(state = ScoreState.IN, isFinal = false)
        val fresh = truth(ScoresMode.SHOW, scores = mapOf(covered.streamKey to answered))
        assertTrue(fresh.awaiting.isEmpty())
        assertNull(fresh.deadline)
    }

    @Test
    fun `L5 - a postponed game's hero eyebrow reads ESPN's word, never Live now`() {
        val off = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
            .copy(state = ScoreState.OFF, isFinal = false, clockText = "Canceled", mayResume = false)
        val starts = SportsLiveHomeRow.starts(
            listOf(covered), mapOf(covered.streamKey to off), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            postponedWord = "Postponed"
        )
        assertEquals(mapOf(covered.streamKey to "Canceled"), starts)
        // G12: a suspended game (it may resume) reads its word too, as its card does, never Live now; in our words.
        val delayed = off.copy(clockText = "Rain Delay", mayResume = true)
        val chipStrings = com.nuvio.tv.core.sportslive.scores.ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
        val paused = SportsLiveHomeRow.starts(
            listOf(covered), mapOf(covered.streamKey to delayed), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            postponedWord = "Postponed", chipStrings = chipStrings
        )
        assertEquals(mapOf(covered.streamKey to "Delayed"), paused)
    }

    @Test
    fun `the hero's eyebrow follows the card - its start while it waits, Probably ended, Checking score with no start`() {
        val time = (SportsLivePillTime.of(covered.startMs!!, true, nowMs, ZoneOffset.UTC, Locale.US) as SportsLivePillTime.Today).time
        val untimed = item("untimed", "Boston Celtics at New York Knicks", "Basketball", null)
        val starts = SportsLiveHomeRow.starts(
            listOf(covered, uncovered, over, untimed), emptyMap(), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            awaiting = setOf(covered.streamKey, untimed.streamKey), checkingWord = "Checking score…",
            probablyEnded = setOf(over.streamKey), probablyEndedWord = "Probably ended"
        )
        assertEquals(
            // #513: "Started 7:00 PM", never a bare time that reads as not started.
            mapOf(covered.streamKey to "Started $time", untimed.streamKey to "Checking score…", over.streamKey to "Probably ended"),
            starts
        )
        // G3b: a waiting game with only a date reads "Checking score…", never the bare date.
        val dateOnly = covered.copy(meta = covered.meta.copy(id = "dated"), startHasTimeOfDay = false)
        val dated = SportsLiveHomeRow.starts(
            listOf(dateOnly), emptyMap(), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            awaiting = setOf(dateOnly.streamKey), checkingWord = "Checking score…"
        )
        assertEquals(mapOf(dateOnly.streamKey to "Checking score…"), dated)
        // The hero reads it in place of "Live now".
        val words = SportsLiveHomeRow.Words(liveNow = "Live now", yourTeam = "★ Your team", streams = { "$it streams" })
        val eyebrow = SportsLiveHomeRow.build(listOf(covered), "Live now", emptyMap(), words, emptyMap(), starts).items.single().genres.single()
        assertTrue(eyebrow, eyebrow.endsWith(time))
    }

    @Test
    fun `live 29 step 7a - the hero of a probably live game reads Probably live, never Live now`() {
        val starts = SportsLiveHomeRow.starts(
            listOf(covered, uncovered), emptyMap(), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            probablyLive = setOf(uncovered.streamKey), probablyLiveWord = "Probably live",
            // The ESPN-first path (truth words given, none for these games): the classic label rule is not applied (#1337).
            truthWords = { null }
        )
        assertEquals(mapOf(uncovered.streamKey to "Probably live"), starts)
        // Classic (no word given): as before, no eyebrow word of its own.
        val classic = SportsLiveHomeRow.starts(listOf(uncovered), emptyMap(), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US, probablyLive = setOf(uncovered.streamKey))
        assertTrue(classic.isEmpty())
    }

    @Test
    fun `#1337 - the classic hero of a listed live game ESPN does not confirm reads Probably live, as its card, never Live now`() {
        // No ESPN game for the rugby card (no truth words, no probablyLive set: the classic path): the hero's label is the card's.
        val starts = SportsLiveHomeRow.starts(
            listOf(uncovered), emptyMap(), "Starts %1\$s", "Tomorrow %1\$s", nowMs, ZoneOffset.UTC, Locale.US,
            probablyLiveWord = "Probably live"
        )
        assertEquals(mapOf(uncovered.streamKey to "Probably live"), starts)
        val words = SportsLiveHomeRow.Words(liveNow = "Live now", yourTeam = "Your team", streams = { "$it streams" })
        val eyebrow = SportsLiveHomeRow.build(listOf(uncovered), "Live now", emptyMap(), words, emptyMap(), starts).items.single().genres.single()
        assertTrue(eyebrow, eyebrow.endsWith("Probably live"))
    }

    @Test
    fun `#659 - a live-listed card whose ESPN game is still scheduled stays listed but no live count counts it, classic`() {
        // A card listed live (start passed) that ESPN has scheduled hours later: its row reads ESPN's start under Starting
        // soon, so Home's "N live", Live now's tab count, Results' line and the panel's chips leave it out.
        val scheduled = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }
            .copy(state = ScoreState.PRE, isFinal = false, clockText = null, startMs = nowMs + 5 * hour,
                home = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }.home.copy(score = null),
                away = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA).first { it.eventId == "401909985" }.away.copy(score = null))
        val row = listOf(covered, uncovered)
        val scores = mapOf(covered.streamKey to scheduled)
        assertEquals(setOf(covered.streamKey), SportsLiveEndedGames().split(row, scores, nowMs).notStarted)
        val work = homeLiveWork(row, row, scores, ScoresMode.SHOW, emptySet(), nowMs, nowMs, SportsLiveScoreWait(), SportsLiveEndedGames(), hasRecentLinks = { false })
        assertEquals(setOf(covered.streamKey), work.notStarted)
        // Still on Home's row (not over, not ended): only the count leaves it out.
        assertTrue(covered.streamKey !in work.over && covered.streamKey !in work.ended)
        assertEquals(1, homeLiveGameCount(row, work.over, row, work.truth.awaiting, work.seen, notStarted = work.notStarted))
        // In play: counted again.
        val inPlay = scheduled.copy(state = ScoreState.IN, startMs = nowMs - hour)
        assertTrue(SportsLiveEndedGames().split(row, mapOf(covered.streamKey to inPlay), nowMs).notStarted.isEmpty())
        // Live now's own counts (tab, Results' line) read the same set.
        val state = com.nuvio.tv.ui.screens.sportslive.SportsLiveUiState(
            tabs = mapOf(com.nuvio.tv.domain.model.SportsLiveTab.LIVE_NOW to row), notStarted = work.notStarted
        )
        assertEquals(1, state.liveGameCount)
        assertEquals(1, state.countOf(com.nuvio.tv.domain.model.SportsLiveTab.LIVE_NOW))
        assertEquals(2, com.nuvio.tv.ui.screens.sportslive.SportsLiveUiState(tabs = mapOf(com.nuvio.tv.domain.model.SportsLiveTab.LIVE_NOW to row)).liveGameCount)
    }
}
