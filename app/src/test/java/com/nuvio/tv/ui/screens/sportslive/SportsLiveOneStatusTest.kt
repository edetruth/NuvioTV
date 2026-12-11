package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.GameStatusStrings
import com.nuvio.tv.core.sportslive.GameStatusText
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.GameArtTeam
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.home.HomeTruthWorkCache
import com.nuvio.tv.ui.screens.home.homeTruthFooter
import com.nuvio.tv.ui.screens.home.homeTruthWords
import com.nuvio.tv.ui.screens.home.homeTruthWorkFor
import com.nuvio.tv.ui.screens.home.homeTruthWork
import com.nuvio.tv.ui.screens.sportslive.dual.dualPickerBoards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 7 (#524, #496 one status source guard): one truth snapshot read by Live now, Home's row (cards, hero,
 * See all), the Your teams strip, the player panel and the dual picker gives every game the same status (so the same
 * words) and the same Live count everywhere, under the ESPN-first list. Classic is untouched (no truth: as before).
 */
class SportsLiveOneStatusTest {

    private val start = AlertFixtures.START
    private val now = start + 30 * AlertFixtures.MINUTE
    private val hour = 60 * AlertFixtures.MINUTE

    // One of each status the truth pass gives a listed row.
    private val live = AlertFixtures.item(name = "Pacers @ 76ers", isLive = true, followed = true)
    private val probably = AlertFixtures.item(name = "India vs Australia", sport = "Cricket", isLive = true, followed = true)
    private val checking = AlertFixtures.item(name = "Heat @ Magic", isLive = true, followed = true)
    private val notJudged = AlertFixtures.item(name = "Bulls @ Knicks", isLive = true)
    private val estimate = AlertFixtures.item(name = "Leinster vs Munster", sport = "Rugby", isLive = true, startMs = start - 4 * hour)
    private val postponed = AlertFixtures.item(name = "Celtics @ Nets", isLive = true)
    private val delayInPlay = AlertFixtures.item(name = "Suns @ Jazz", isLive = true, followed = true)
    private val notStarted = AlertFixtures.item(name = "Lakers @ Clippers", isLive = true, startMs = now + 2 * hour)
    private val noGame = AlertFixtures.item(name = "ISL", sport = "Soccer", isLive = true)
    private val channel = AlertFixtures.item(name = "Sports One", isChannel = true, isLive = true, startMs = null)
    private val all = listOf(live, probably, checking, notJudged, estimate, postponed, delayInPlay, notStarted, noGame, channel)

    private val inPlay: ScoreSnapshot = AlertFixtures.live(55, 48)
    private val spine = SpineEvent(inPlay.eventId, EspnLeagueMap.NBA, ScoreState.IN, start, "Indiana Pacers" to "Philadelphia 76ers", null)

    // A stale snapshot on the probably row: no surface may draw it.
    private val scores = mapOf(live.streamKey to inPlay, probably.streamKey to inPlay.copy(eventId = "stale"))

    private fun game(item: SportsLiveItem, status: TruthStatus, why: WhyCode = WhyCode.UNCOVERED, event: SpineEvent? = null) =
        TruthGame(item.streamKey, GameKey.of(item), emptySet(), event, status, why, item.startMs, item.startMs != null)

    private val snapshot = TruthSnapshot(
        builtAtMs = now - 1_000,
        profileId = 1,
        spineState = SpineState.UP,
        games = listOf(
            game(live, TruthStatus.Confirmed.Live, WhyCode.ATTACHED, spine),
            game(probably, TruthStatus.Probably.Live()),
            game(checking, TruthStatus.Checking(now + 3_000), WhyCode.ATTACHED),
            game(estimate, TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, now - AlertFixtures.MINUTE)),
            game(postponed, TruthStatus.Confirmed.Off("Postponed", mayResume = false), WhyCode.ATTACHED),
            game(delayInPlay, TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), WhyCode.ATTACHED),
            game(notStarted, TruthStatus.Probably.NotStarted(now + 2 * hour))
        ).associateBy { it.primaryKey },
        otherStreams = setOf(noGame.streamKey)
    )

    private val chipStrings = ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
    private val strings = GameStatusStrings(
        liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
        inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
        final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed", chip = chipStrings
    )
    private val timeOf: (Long, Boolean) -> String = { ms, _ -> "t${(ms - start) / AlertFixtures.MINUTE}" }

    private fun words(status: GameStatus?): String? = status?.let { GameStatusText.of(it, null, strings, timeOf) }

    private val liveNow = SportsLiveTruthLiveNow.rows(all, snapshot, scores, now)

    @Test
    fun `Live now - one status per game and the Live count is the games ESPN serves in play`() {
        assertEquals(GameStatus.Live(inPlay), liveNow.statuses[live.streamKey])
        assertEquals(GameStatus.ProbablyLive(start), liveNow.statuses[probably.streamKey])
        assertEquals(GameStatus.Checking(start), liveNow.statuses[checking.streamKey])
        assertEquals(GameStatus.Checking(start), liveNow.statuses[notJudged.streamKey])
        assertTrue(liveNow.statuses[estimate.streamKey] is GameStatus.JustEnded)
        assertTrue(liveNow.statuses[postponed.streamKey] is GameStatus.Postponed)
        assertTrue(liveNow.statuses[notStarted.streamKey] is GameStatus.StartingSoon)
        // MD3 (#1219, design B5): a delay in play keeps the LIVE lane but is not counted live.
        assertEquals(setOf(live.streamKey), liveNow.countedLive)
    }

    @Test
    fun `Home - the same status per card, the same Live count, the same words in the hero and on the card`() {
        val home = homeTruthWork(all.take(5), all, snapshot, scores, now)
        assertEquals(liveNow.statuses, home.statuses)
        assertEquals(liveNow.countedLive.size, home.liveCount)
        assertEquals(liveNow.probably, home.probablyLive)
        // Waiting reads its start (never red), Probably ended is labelled, both as on Live now.
        assertEquals(liveNow.checking, home.work.truth.awaiting)
        assertEquals(setOf(estimate.streamKey), home.work.truth.probablyEnded)
        // A no-game listing leaves the row; ended, not playing and no game leave the count and the zap list.
        assertTrue(noGame.streamKey in home.work.ended)
        assertEquals(setOf(estimate.streamKey, postponed.streamKey, noGame.streamKey), home.work.over)
        assertFalse(live.streamKey in home.work.over)
        // Every card judged: none waits for a pass of its own (#509), none is red before its pass.
        assertTrue(all.filterNot { it.isChannel }.all { it.streamKey in home.work.seen.orEmpty() })
    }

    @Test
    fun `Home's card is red only for the game ESPN serves in play, whatever its footer was built from`() {
        val red = DrawnCardFooter(lead = "Live", live = true)
        assertSame(red, homeTruthFooter(red, liveNow.statuses[live.streamKey], strings, timeOf))
        // Classic (no truth status): unchanged.
        assertSame(red, homeTruthFooter(red, null, strings, timeOf))
        for (item in listOf(probably, checking, estimate, postponed, notStarted)) {
            val status = liveNow.statuses.getValue(item.streamKey)
            val footer = homeTruthFooter(red, status, strings, timeOf)
            assertFalse(item.meta.name, footer.live)
            assertEquals(item.meta.name, words(status), footer.lead)
        }
    }

    @Test
    fun `review 524 M1 - Home's hero reads its card's words for a game not started, postponed or over`() {
        val home = homeTruthWork(all, all, snapshot, scores, now)
        val red = DrawnCardFooter(lead = "Live", live = true)
        val starts = com.nuvio.tv.ui.screens.home.SportsLiveHomeRow.starts(
            all, sportsLiveTruthScores(scores, home.statuses), "Starts %1\$s", "Tomorrow %1\$s", now,
            awaiting = home.work.truth.awaiting, checkingWord = "Checking score…",
            probablyEnded = home.work.truth.probablyEnded, probablyEndedWord = "Probably ended", postponedWord = "Postponed",
            probablyLive = home.probablyLive, probablyLiveWord = "Probably live",
            truthWords = { key -> homeTruthWords(home.statuses[key], strings, timeOf) }
        )
        for (item in listOf(notStarted, postponed, estimate)) {
            assertEquals(item.meta.name, homeTruthFooter(red, home.statuses[item.streamKey], strings, timeOf).lead, starts[item.streamKey])
        }
        assertEquals("Probably live", starts[probably.streamKey])
        // The game ESPN serves in play keeps "Live now" (no eyebrow word of its own).
        assertNull(starts[live.streamKey])
    }

    @Test
    fun `review 524 M3 and L1 - a return to Home starts from its last ESPN-first pass of this profile only, while recent`() {
        val home = homeTruthWork(all, all, snapshot, scores, now).copy(profileId = 1)
        val cache = HomeTruthWorkCache(home, now)
        assertSame(home, homeTruthWorkFor(cache, 1, now + 60_000))
        assertNull(homeTruthWorkFor(cache, 2, now + 60_000))
        assertNull(homeTruthWorkFor(cache, 1, now + com.nuvio.tv.ui.screens.home.HOME_LIVE_WORK_MAX_AGE_MS + 1))
        // Seeded from it, Home's cards draw its statuses at once: no classic verdict, no "Checking" flash.
        val seeded = com.nuvio.tv.ui.screens.home.SportsLiveHomeTruth(lastTruth = home)
        assertEquals(home.statuses, seeded.statuses.value)
        assertEquals(home.liveCount, seeded.liveCount.value)
        assertEquals(home.work.seen, seeded.seen.value)
    }

    @Test
    fun `Your teams - a followed probably live game is in the strip, grey and not counted, and the count is Live now's`() {
        val rows = all.filter { it.followed }.map { boardRow(it, liveNow.statuses.getValue(it.streamKey)) }
        val strip = YourTeams.strip(rows, emptyList(), emptyList(), now)
        assertEquals(
            listOf(live.streamKey, probably.streamKey, checking.streamKey, delayInPlay.streamKey),
            strip.map { (it as YourTeamsEntry.Live).row.item.streamKey }
        )
        // Live now counts the delay in play too; the followed ones here are the live game and the delay.
        assertEquals(2, YourTeams.summary(strip).live)
    }

    @Test
    fun `Your teams - classic rows are untouched (no PROBABLY LIVE lane, live rows counted as before)`() {
        val rows = listOf(boardRow(live, GameStatus.Live(null)))
        assertEquals(1, YourTeams.summary(YourTeams.strip(rows, emptyList(), emptyList(), now)).live)
    }

    @Test
    fun `617 - a stale live or final score never reaches a not-started row on Live now, Home or the panel`() {
        val soon = AlertFixtures.item(name = "Hawks @ Bucks", isLive = true, startMs = now + hour)
        val later = AlertFixtures.item(name = "Spurs @ Kings", isLive = true, startMs = now + 30 * hour)
        val preRow = AlertFixtures.item(name = "Nuggets @ Suns", isLive = true, startMs = now + 30 * hour)
        val items = listOf(soon, later, preRow)
        // ESPN down or a reused key: the pass reads them not started while the score map still holds old snapshots.
        val truth = snapshot.copy(
            games = listOf(soon, later, preRow).map { game(it, TruthStatus.Probably.NotStarted(it.startMs!!)) }.associateBy { it.primaryKey }
        )
        val pre = AlertFixtures.pre()
        val stale = mapOf(soon.streamKey to inPlay, later.streamKey to AlertFixtures.final(101, 99), preRow.streamKey to pre)
        val rows = SportsLiveTruthLiveNow.rows(items, truth, stale, now)
        assertTrue(rows.statuses[soon.streamKey] is GameStatus.StartingSoon)
        assertTrue(rows.statuses[later.streamKey] is GameStatus.Upcoming)
        // Live now's stage and rows.
        assertEquals(mapOf(preRow.streamKey to pre), sportsLiveTruthScores(stale, rows.statuses))
        // Home: the hero's map and each card (read one at a time).
        val home = homeTruthWork(items, items, truth, stale, now)
        assertEquals(mapOf(preRow.streamKey to pre), sportsLiveTruthScores(stale, home.statuses))
        for (item in items) assertEquals(item.meta.name, item == preRow, !sportsLiveTruthHides(stale.getValue(item.streamKey), home.statuses[item.streamKey]))
        // The player panel.
        assertEquals(mapOf(preRow.streamKey to pre), panelTruthSplit(items, items, rows, stale).scores)
    }

    @Test
    fun `panel - the same status per row, no stale score, and its chips count Live now's games only`() {
        val split = panelTruthSplit(all, all, liveNow, scores)
        val rows = groupPanelRows(split.live + split.justEnded, split.scores, ScoresMode.SHOW, emptySet(), now, split.ended, keepOrder = true, truth = liveNow.statuses)
        for (row in rows.filterNot { it.item.isChannel }) assertEquals(row.item.meta.name, liveNow.statuses[row.item.streamKey], row.status)
        // No-game listing out; estimate in Just ended; the stale snapshot is never drawn.
        assertFalse(rows.any { it.item.streamKey == noGame.streamKey })
        assertEquals(listOf(estimate.streamKey), split.justEnded.map { it.streamKey })
        assertNull(split.scores[probably.streamKey])
        assertNull(rows.first { it.item.streamKey == probably.streamKey }.chip)
        // Counted on the chips: Live now's count, plus the channel (not a game, counted as before).
        val uncounted = panelTruthUncounted(all, liveNow)
        val counted = all.filterNot { it.streamKey in split.finished || it.streamKey in liveNow.checking || it.streamKey in uncounted }
        // MD3 B5: the delay in play is not counted, as on Live now.
        assertEquals(setOf(live.streamKey, channel.streamKey), counted.mapTo(HashSet()) { it.streamKey })
        // Probably live, waiting and not started stay zappable.
        assertTrue(rows.first { it.item.streamKey == probably.streamKey }.zappable)
        assertTrue(rows.first { it.item.streamKey == checking.streamKey }.zappable)
        assertTrue(rows.first { it.item.streamKey == notStarted.streamKey }.zappable)
    }

    @Test
    fun `dual picker - the same status per row, and no score of an unconfirmed game`() {
        val candidates = all.filterNot { it.streamKey == noGame.streamKey }
        val boards = dualPickerBoards(candidates, scores, ScoresMode.SHOW, emptySet(), now, snapshot)
        for (item in candidates.filterNot { it.isChannel }) assertEquals(item.meta.name, liveNow.statuses[item.streamKey], boards.getValue(item.streamKey).status)
        assertNull(boards.getValue(probably.streamKey).chip)
        // Classic: no truth, the classic status (listed live, unmatched: MD3 #1219 Probably live, never a red Live).
        val classic = dualPickerBoards(listOf(probably), scores, ScoresMode.SHOW, emptySet(), now)
        assertTrue(classic.getValue(probably.streamKey).status is GameStatus.ProbablyLive)
        assertFalse(classic.getValue(probably.streamKey).redLive)
    }

    @Test
    fun `after a profile switch every surface waits (Checking) until the new profile's pass, never red`() {
        val warming = TruthSnapshot.warming(now, profileId = 2)
        val rows = SportsLiveTruthLiveNow.rows(all, warming, scores, now)
        val home = homeTruthWork(all, all, warming, scores, now)
        assertTrue(rows.confirmedLive.isEmpty() && rows.countedLive.isEmpty())
        assertEquals(0, home.liveCount)
        assertEquals(rows.statuses, home.statuses)
        assertTrue(rows.statuses.values.all { it is GameStatus.Checking })
        assertTrue(home.work.truth.awaiting.containsAll(all.filterNot { it.isChannel || it.streamKey == noGame.streamKey }.map { it.streamKey }))
    }

    private fun boardRow(item: SportsLiveItem, status: GameStatus) = ScoreboardRow(
        item = item,
        group = scoreboardGroupOf(status, item),
        chip = null,
        art = GameArt(
            first = GameArtTeam(name = "Home", short = "HOM", logo = null),
            second = GameArtTeam(name = "Away", short = "AWY", logo = null),
            league = null,
            startMs = item.startMs,
            hasTimeOfDay = item.startMs != null
        ),
        firstFollowed = item.followed,
        secondFollowed = false,
        probablyEnded = false,
        status = status
    )
}
