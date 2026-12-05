package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameLength
import com.nuvio.tv.core.sportslive.SportsLiveLiveDuration
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.AttachKind
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.ScoreboardGroup
import com.nuvio.tv.ui.screens.sportslive.scoreboardGroupOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * live.29 step 4 (#531): the truth pass's rules table (plan §1.4) at the plan's pinned clocks, the clock turns and their
 * wakes ("no further work" per timer), `at(nowMs)`, the untimed memory across a restart, and red only from a served IN.
 */
class SportsLiveTruthTest {

    private fun et(y: Int, m: Int, d: Int, h: Int, min: Int) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    /** Saturday 2026-11-22 19:30 ET (busy). */
    private val busy = et(2026, 11, 22, 19, 30)
    private val beforeMidnight = et(2026, 11, 22, 23, 55)
    private val afterMidnight = et(2026, 11, 23, 0, 5)
    private val earlyMorning = et(2026, 11, 23, 4, 0)

    private val config = SportsLiveTruthConfig.DEFAULT

    private fun row(
        name: String = "Pacers @ 76ers",
        sport: String? = "Basketball",
        start: Long? = busy - 30 * MIN,
        live: Boolean = true,
        isChannel: Boolean = false
    ): SportsLiveItem = AlertFixtures.item(name = name, id = name, startMs = start, isLive = live, sport = sport, isChannel = isChannel)

    private val nba = row()
    private val cricket = row(name = "India vs Australia", sport = "Cricket")
    private val ufc = row(name = "UFC 310", sport = "MMA")

    private fun served(
        state: ScoreState,
        eventId: String = "e1",
        held: Boolean = false,
        final: Boolean = false,
        offText: String? = null,
        mayResume: Boolean = false,
        silent: Boolean = false,
        start: Long? = busy - 30 * MIN
    ) = SpineStatus(eventId, state, held, start, mayResume, kept = false, silent = silent, isFinal = final, offText = offText)

    private fun attach(eventId: String = "e1") = SpineAttachment(eventId, EspnLeagueMap.NBA, AttachKind.FEED)

    private fun leaguesOf(item: SportsLiveItem): List<EspnLeague> = SpineBudget.leaguesOf(listOf(item)).map { it.league }

    private fun feeds(item: SportsLiveItem, condition: SpineFeedCondition) = leaguesOf(item).associateWith { condition }

    private fun attached(item: SportsLiveItem, status: SpineStatus, more: TruthInputs.() -> TruthInputs = { this }) =
        TruthInputs(
            profileId = 1, rows = listOf(item), served = mapOf(item.streamKey to status),
            attachments = mapOf(item.streamKey to attach(status.eventId)), feeds = feeds(item, SpineFeedCondition.ANSWERED),
            untagged = untaggedOf(item)
        ).more()

    private fun unattached(item: SportsLiveItem, condition: SpineFeedCondition = SpineFeedCondition.ANSWERED, more: TruthInputs.() -> TruthInputs = { this }) =
        TruthInputs(profileId = 1, rows = listOf(item), feeds = feeds(item, condition), untagged = untaggedOf(item)).more()

    /** #605: what the hub hands the pass, the lists' "no sport" reading of [item]. */
    private fun untaggedOf(item: SportsLiveItem): Set<String> = setOfNotNull(item.streamKey.takeIf { SportsLiveUnidentified.isUntagged(item) })

    private fun pass(inputs: TruthInputs, nowMs: Long = busy, memory: TruthMemory = TruthMemory()) =
        SportsLiveTruth.compute(inputs, memory, config, nowMs)

    private fun gameOf(result: SportsLiveTruth.Result, item: SportsLiveItem): TruthGame =
        result.snapshot.games[item.streamKey] ?: throw AssertionError("no game for ${item.streamKey}")

    private fun statusOf(inputs: TruthInputs, item: SportsLiveItem, nowMs: Long = busy, memory: TruthMemory = TruthMemory()) =
        gameOf(pass(inputs, nowMs, memory), item).status

    // ---- The rules table (plan §1.4) ----

    @Test
    fun `a served IN is the only red, attached`() {
        val game = gameOf(pass(attached(nba, served(ScoreState.IN))), nba)
        assertEquals(TruthStatus.Confirmed.Live, game.status)
        assertEquals(WhyCode.ATTACHED, game.why)
        assertEquals(GameKey("espn:basketball/nba:e1"), game.gameKey)
        assertEquals("e1", game.event?.eventId)
        assertTrue(game.turns.isEmpty())
    }

    @Test
    fun `served PRE, final, postponed and an in-play silence each keep ESPN's word`() {
        assertEquals(TruthStatus.Confirmed.Pre, statusOf(attached(nba, served(ScoreState.PRE)), nba))
        assertEquals(TruthStatus.Confirmed.Final, statusOf(attached(nba, served(ScoreState.POST, final = true)), nba))
        assertEquals(
            TruthStatus.Confirmed.Off("Postponed", mayResume = false, wasIn = false),
            statusOf(attached(nba, served(ScoreState.OFF, offText = "Postponed")), nba)
        )
        // #490: kept in play by the hold, still red.
        assertEquals(TruthStatus.Confirmed.Live, statusOf(attached(nba, served(ScoreState.IN, silent = true)), nba))
    }

    @Test
    fun `a final the delay or the watch hold still holds back stays red until released (G1)`() {
        assertEquals(TruthStatus.Confirmed.Live, statusOf(attached(nba, served(ScoreState.POST, held = true, final = true)), nba))
    }

    @Test
    fun `a delay in play is Delayed under LIVE, a pre-game delay is not`() {
        val delayed = served(ScoreState.OFF, offText = "Rain Delay", mayResume = true)
        val inPlay = TruthMemory(wasIn = setOf("e1"))
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), statusOf(attached(nba, delayed), nba, memory = inPlay))
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = false), statusOf(attached(nba, delayed), nba))
        // Seen in play on an earlier pass: remembered by the pass's own memory.
        val first = pass(attached(nba, served(ScoreState.IN)))
        assertTrue("e1" in first.memory.wasIn)
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), statusOf(attached(nba, delayed), nba, busy + MIN, first.memory))
    }

    @Test
    fun `a POST ESPN does not call final is no final - the row is shown by start time`() {
        val game = gameOf(pass(attached(nba, served(ScoreState.POST, final = false))), nba)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.COVERED_NO_MATCH, game.why)
    }

    @Test
    fun `a covered league not answered yet is Checking for at most checkingMaxMs, never counted live`() {
        val game = gameOf(pass(unattached(nba, SpineFeedCondition.WAITING)), nba)
        assertEquals(TruthStatus.Checking(busy + config.checkingMaxMs), game.status)
        assertEquals(TruthTurn(busy + config.checkingMaxMs, TruthStatus.Probably.Live()), game.turns.first())
        // Its feed never answers: Probably live once the wait is over, without restarting the wait.
        val first = pass(unattached(nba, SpineFeedCondition.WAITING))
        assertEquals(busy, first.memory.trackedSince[nba.streamKey])
        val later = gameOf(pass(unattached(nba, SpineFeedCondition.WAITING), busy + config.checkingMaxMs, first.memory), nba)
        assertEquals(TruthStatus.Probably.Live(), later.status)
        assertEquals(WhyCode.SPINE_DOWN, later.why)
    }

    @Test
    fun `a failing feed shows its rows Probably live at once with the unavailable reason`() {
        val game = gameOf(pass(unattached(nba, SpineFeedCondition.FAILING)), nba)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.SPINE_DOWN, game.why)
    }

    @Test
    fun `D1 - a covered league answered without the game, two sides and a timed start past - Probably live`() {
        val game = gameOf(pass(unattached(nba) { copy(unmatched = setOf(nba.streamKey)) }), nba)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.COVERED_NO_MATCH, game.why)
    }

    @Test
    fun `closed world - a covered no-match with no timed start is no game`() {
        val untimed = row(start = null)
        val result = pass(unattached(untimed) { copy(unmatched = setOf(untimed.streamKey)) })
        assertTrue(untimed.streamKey in result.snapshot.otherStreams)
        assertFalse(untimed.streamKey in result.snapshot.games)
        // A league outside the closed-world list keeps it as a game.
        val open = SportsLiveTruth.compute(
            unattached(untimed) { copy(unmatched = setOf(untimed.streamKey)) }, TruthMemory(),
            config.copy(closedWorldLeagues = setOf("soccer/eng.1")), busy
        )
        assertEquals(TruthStatus.Probably.Live(), open.snapshot.games.getValue(untimed.streamKey).status)
    }

    @Test
    fun `an uncovered league is Probably live by its start, with its own reason`() {
        assertTrue(leaguesOf(cricket).isEmpty())
        val game = gameOf(pass(unattached(cricket)), cricket)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.UNCOVERED, game.why)
        assertEquals(busy - 30 * MIN, game.startMs)
        assertTrue(game.startKnown)
    }

    @Test
    fun `a teamless known event is Probably live with its name, never Checking`() {
        val game = gameOf(pass(unattached(ufc, SpineFeedCondition.WAITING)), ufc)
        assertEquals(TruthStatus.Probably.Live(ufc.displayName), game.status)
        assertEquals(WhyCode.TEAMLESS_EVENT, game.why)
    }

    @Test
    fun `channels and listings that are no game are not games`() {
        val channel = row(name = "Sports Channel 1", isChannel = true)
        val promotion = row(name = "BKFC", sport = "MMA", start = null)
        val result = pass(TruthInputs(profileId = 1, rows = listOf(channel, promotion)))
        assertEquals(setOf(channel.streamKey), result.snapshot.channels)
        assertEquals(setOf(promotion.streamKey), result.snapshot.otherStreams)
        assertTrue(result.snapshot.games.isEmpty())
        // A stateful no-game verdict too.
        val verdict = pass(unattached(cricket) { copy(notGames = setOf(cricket.streamKey)) })
        assertEquals(setOf(cricket.streamKey), verdict.snapshot.otherStreams)
    }

    @Test
    fun `untimed row past its untimed max is an other stream, never dropped`() {
        // #808 (owner 2026-12-04): an untimed row the pass ends goes to the neutral group, as classic's capped listings.
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        val first = pass(unattached(untimed))
        assertFalse(untimed.streamKey in first.snapshot.otherStreams)
        val later = pass(unattached(untimed), busy + config.untimedMaxMs + MIN, first.memory)
        assertTrue(untimed.streamKey in later.snapshot.otherStreams)
        // A timed row past its cap keeps its Probably ended course (no change).
        val timed = pass(unattached(nba), busy + 30 * HOUR)
        assertFalse(nba.streamKey in timed.snapshot.otherStreams)
    }

    @Test
    fun `an untimed live row is Probably live with no start time and remembers when it was first seen`() {
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        val result = pass(unattached(untimed))
        val game = gameOf(result, untimed)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.NO_START, game.why)
        assertFalse(game.startKnown)
        assertNull(game.startMs)
        assertEquals(busy, result.memory.firstSeenUntimed[untimed.streamKey])
        val end = busy + config.untimedMaxMs
        assertEquals(listOf(TruthTurn(end, TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, end))), game.turns)
    }

    @Test
    fun `a row neither listed live nor timed is not judged`() {
        val result = pass(unattached(row(start = null, live = false)))
        assertTrue(result.snapshot.games.isEmpty())
        assertTrue(result.snapshot.otherStreams.isEmpty())
    }

    @Test
    fun `listed live with a start a little ahead is not started yet and turns Probably live at its start`() {
        val early = row(name = "India vs Australia", sport = "Cricket", start = busy + 30 * MIN)
        val game = gameOf(pass(unattached(early)), early)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 30 * MIN), game.status)
        assertEquals(TruthTurn(busy + 30 * MIN, TruthStatus.Probably.Live()), game.turns.first())
    }

    @Test
    fun `a not-listed row whose start passed is a late start still waiting`() {
        val late = row(name = "India vs Australia", sport = "Cricket", live = false)
        val game = gameOf(pass(unattached(late)), late)
        assertEquals(TruthStatus.Probably.NotStarted(busy - 30 * MIN), game.status)
        assertTrue(game.turns.isEmpty())
    }

    @Test
    fun `503 - listed live with its start an exact quarter-hour multiple at least an hour ahead stays Probably live with no start time`() {
        // +5:30: a zone error (India), not a start five hours away.
        assertEquals(0L, (busy + 5 * HOUR + 30 * MIN) % config.zoneSuspectStepMs)
        val shifted = row(name = "India vs Australia", sport = "Cricket", start = busy + 5 * HOUR + 30 * MIN)
        val game = gameOf(pass(unattached(shifted)), shifted)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.ZONE_SUSPECT, game.why)
        assertFalse(game.startKnown)
        assertNull(game.startMs)
        // +5:45 (Nepal) too.
        val nepal = row(name = "India vs Nepal", sport = "Cricket", start = busy + 5 * HOUR + 45 * MIN)
        assertEquals(WhyCode.ZONE_SUSPECT, gameOf(pass(unattached(nepal)), nepal).why)
        // Inside the trusted window (startAheadTrustMs, 3 h): its own start stands.
        val odd = row(name = "India vs Australia", sport = "Cricket", start = busy + 2 * HOUR + 7 * MIN)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 2 * HOUR + 7 * MIN), statusOf(unattached(odd), odd))
        val soon = row(name = "India vs Australia", sport = "Cricket", start = busy + 45 * MIN)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 45 * MIN), statusOf(unattached(soon), soon))
        // Live by the clock alone (no live mark of its own) is no explicit live mark.
        val byClock = shifted.copy(liveByClock = true)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 5 * HOUR + 30 * MIN), statusOf(unattached(byClock), byClock))
    }

    @Test
    fun `past its sport cap an unconfirmed game is probably ended, unless its links were found recently`() {
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(cricket)
        val old = row(name = "India vs Australia", sport = "Cricket", start = busy - cap - MIN)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy - MIN), statusOf(unattached(old), old))
        val linked = unattached(old) { copy(recentLinks = setOf(old.streamKey)) }
        assertEquals(TruthStatus.Probably.Live(), statusOf(linked, old))
    }

    @Test
    fun `a covered no-match past its estimate is probably ended - overdue`() {
        val length = SportsLiveGameLength.of(nba)!!
        val old = row(start = busy - length - MIN)
        val status = statusOf(unattached(old) { copy(unmatched = setOf(old.streamKey)) }, old)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.OVERDUE, busy - MIN), status)
        // A covered game merely waiting is never estimated: only its cap ends it.
        assertEquals(TruthStatus.Probably.Live(), statusOf(unattached(old, SpineFeedCondition.FAILING), old))
    }

    @Test
    fun `a dead link or no link ends an unconfirmed live row, never one not started`() {
        assertEquals(
            TruthStatus.Probably.Ended(EndSignal.DEAD_LINK, busy - MIN),
            statusOf(unattached(cricket) { copy(deadLinks = mapOf(cricket.streamKey to busy - MIN)) }, cricket)
        )
        assertEquals(TruthStatus.Probably.Ended(EndSignal.NO_LINK), statusOf(unattached(cricket) { copy(noLinks = setOf(cricket.streamKey)) }, cricket))
        val early = row(name = "India vs Australia", sport = "Cricket", start = busy + 30 * MIN)
        assertEquals(
            TruthStatus.Probably.NotStarted(busy + 30 * MIN),
            statusOf(unattached(early) { copy(deadLinks = mapOf(early.streamKey to busy)) }, early)
        )
    }

    @Test
    fun `spine DOWN - no red anywhere, covered rows by start time`() {
        val game = gameOf(pass(attached(nba, served(ScoreState.IN)) { copy(spineState = SpineState.DOWN) }), nba)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.SPINE_DOWN, game.why)
        // Only what can no longer change stands (review F4): a final, a postponement.
        val down: TruthInputs.() -> TruthInputs = { copy(spineState = SpineState.DOWN) }
        assertEquals(TruthStatus.Confirmed.Final, statusOf(attached(nba, served(ScoreState.POST, final = true), down), nba))
        assertEquals(
            TruthStatus.Confirmed.Off("Postponed", mayResume = false, wasIn = false),
            statusOf(attached(nba, served(ScoreState.OFF, offText = "Postponed"), down), nba)
        )
    }

    @Test
    fun `490 - served no more past the hold, Probably live in place, never back to Checking`() {
        val first = pass(attached(nba, served(ScoreState.IN)))
        assertEquals("e1", first.memory.attachedTo[nba.streamKey])
        val silent = gameOf(pass(unattached(nba, SpineFeedCondition.WAITING), busy + 5 * MIN, first.memory), nba)
        assertEquals(TruthStatus.Probably.Live(), silent.status)
        assertEquals(WhyCode.HOLD_EXPIRED, silent.why)
        // A final served last is an answer, not a silence: #793, it stays the final it was (never the hold's silence).
        val ended = pass(attached(nba, served(ScoreState.POST, final = true)))
        assertTrue(ended.memory.attachedTo.isEmpty())
        val after = gameOf(pass(unattached(nba, SpineFeedCondition.FAILING), busy + 5 * MIN, ended.memory), nba)
        assertEquals(TruthStatus.Confirmed.Final, after.status)
        assertEquals(WhyCode.ATTACHED, after.why)
    }

    @Test
    fun `a remembered final counts only after this profile's delay, and never under Off`() {
        val remembered = unattached(nba) { copy(rememberedFinals = mapOf(nba.streamKey to busy - 30_000L), delayMs = 60_000L) }
        val early = gameOf(pass(remembered), nba)
        assertEquals(TruthStatus.Probably.Live(), early.status)
        assertEquals(TruthTurn(busy + 30_000L, TruthStatus.Confirmed.Final), early.turns.last())
        assertEquals(TruthStatus.Confirmed.Final, statusOf(remembered, nba, busy + 30_000L))
        val off = remembered.copy(scoresOff = true)
        assertEquals(TruthStatus.Probably.Live(), statusOf(off, nba, busy + HOUR))
        assertTrue(gameOf(pass(off, busy + HOUR), nba).turns.none { it.status == TruthStatus.Confirmed.Final })
    }

    @Test
    fun `Scores Off - no wait for a feed, Probably live at once`() {
        val off = unattached(nba, SpineFeedCondition.WAITING) { copy(scoresOff = true) }
        assertEquals(TruthStatus.Probably.Live(), statusOf(off, nba))
        // ESPN said it started (C-start): red.
        assertEquals(TruthStatus.Confirmed.Live, statusOf(attached(nba, served(ScoreState.IN)) { copy(scoresOff = true) }, nba))
    }

    @Test
    fun `the plan's pinned clocks - midnight and the small hours`() {
        // A West-coast game started 22:30 ET, still listed live past Eastern midnight: no day rule ends it.
        val west = row(name = "Lakers @ Kings", start = et(2026, 11, 22, 22, 30))
        assertEquals(TruthStatus.Probably.Live(), statusOf(unattached(west, SpineFeedCondition.FAILING), west, beforeMidnight))
        assertEquals(TruthStatus.Probably.Live(), statusOf(unattached(west, SpineFeedCondition.FAILING), west, afterMidnight))
        // ESPN serves it in play across midnight: red on both sides.
        assertEquals(TruthStatus.Confirmed.Live, statusOf(attached(west, served(ScoreState.IN)), west, afterMidnight))
        // 04:00 ET: last evening's 19:30 game, still listed live, is past its cap.
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(nba)
        val stale = row(start = busy)
        assertTrue(earlyMorning - busy > cap)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy + cap), statusOf(unattached(stale, SpineFeedCondition.FAILING), stale, earlyMorning))
    }

    @Test
    fun `memory keeps only the rows still listed`() {
        val first = pass(TruthInputs(profileId = 1, rows = listOf(nba, cricket), feeds = feeds(nba, SpineFeedCondition.WAITING)))
        assertTrue(nba.streamKey in first.memory.trackedSince)
        val second = pass(TruthInputs(profileId = 1, rows = listOf(cricket)), busy + MIN, first.memory)
        assertTrue(second.memory.trackedSince.isEmpty())
        assertTrue(second.memory.attachedTo.isEmpty())
    }

    // ---- Untimed memory across a restart (F11) ----

    @Test
    fun `an untimed row after a restart keeps its first sighting`() {
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        val before = pass(unattached(untimed), busy)
        val stored = TruthMemory.encodeUntimed(before.memory.firstSeenUntimed)
        val restored = TruthMemory.restored(stored)
        assertEquals(mapOf(untimed.streamKey to busy), restored.firstSeenUntimed)
        assertTrue(restored.wasIn.isEmpty() && restored.trackedSince.isEmpty() && restored.lastInAt.isEmpty())
        // Three hours later, a cold open: still ends at the first sighting plus the max, not four hours from now.
        val later = gameOf(pass(unattached(untimed), busy + 3 * HOUR, restored), untimed)
        assertEquals(TruthStatus.Probably.Live(), later.status)
        assertEquals(busy + config.untimedMaxMs, later.turns.single().atMs)
        assertEquals(
            TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs),
            statusOf(unattached(untimed), untimed, busy + config.untimedMaxMs, restored)
        )
    }

    @Test
    fun `the untimed store reads keys with commas and skips bad lines`() {
        val map = mapOf("a|x,y" to 5L, "b|z" to 7L)
        assertEquals(map, TruthMemory.decodeUntimed(TruthMemory.encodeUntimed(map)))
        assertEquals(mapOf("k" to 3L), TruthMemory.decodeUntimed("junk\n3,k\n,nokey\n4,"))
        assertTrue(TruthMemory.decodeUntimed(null).isEmpty())
    }

    @Test
    fun `an untimed row that leaves the list is remembered while it could still be live`() {
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        val first = pass(unattached(untimed), busy)
        val gone = pass(TruthInputs(profileId = 1, rows = emptyList()), busy + HOUR, first.memory)
        assertEquals(busy, gone.memory.firstSeenUntimed[untimed.streamKey])
        // An empty pass says nothing: the memory stands (review F8).
        assertEquals(first.memory, gone.memory)
        // Another scope's pass past the max keeps it too (two maxes), so it comes back over, not live again.
        val partial = pass(TruthInputs(profileId = 1, rows = listOf(nba)), busy + config.untimedMaxMs + MIN, gone.memory)
        assertEquals(busy, partial.memory.firstSeenUntimed[untimed.streamKey])
        val back = gameOf(pass(unattached(untimed), busy + config.untimedMaxMs + 2 * MIN, partial.memory), untimed)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs), back.status)
        val longGone = pass(TruthInputs(profileId = 1, rows = listOf(nba)), busy + 2 * config.untimedMaxMs + MIN, partial.memory)
        assertTrue(longGone.memory.firstSeenUntimed.isEmpty())
    }

    // ---- Timers: each runs to idle at pinned clocks, with no further work ----

    /** Runs passes at each wake until none is left (at most [maxSteps]); the statuses seen, one per pass. */
    private fun runToIdle(inputs: TruthInputs, item: SportsLiveItem, start: Long = busy, maxSteps: Int = 6): List<TruthStatus> {
        var now = start
        var memory = TruthMemory()
        val seen = ArrayList<TruthStatus>()
        repeat(maxSteps) {
            val result = SportsLiveTruth.compute(inputs, memory, config, now)
            val game = result.snapshot.games.getValue(item.streamKey)
            seen += game.status
            // at() of the previous snapshot agrees with a fresh pass at the wake (clock turns only).
            val next = result.snapshot.nextChangeAtMs ?: return seen
            assertTrue("a wake is strictly ahead", next >= now + TruthMemory.MIN_WAKE_MS)
            assertEquals(
                SportsLiveTruth.compute(inputs, result.memory, config, next).snapshot.games.getValue(item.streamKey).status,
                result.snapshot.at(next, config).games.getValue(item.streamKey).status
            )
            memory = result.memory
            now = next
        }
        throw AssertionError("still waking after $maxSteps passes: $seen")
    }

    @Test
    fun `timer - Checking expires once, then the cap, then no further work`() {
        val seen = runToIdle(unattached(nba, SpineFeedCondition.WAITING), nba)
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(nba)
        assertEquals(
            listOf(
                TruthStatus.Checking(busy + config.checkingMaxMs),
                TruthStatus.Probably.Live(),
                TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy - 30 * MIN + cap)
            ),
            seen
        )
    }

    @Test
    fun `timer - not started, then live at its start, then the cap, then no further work`() {
        val early = row(name = "India vs Australia", sport = "Cricket", start = busy + 30 * MIN)
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(early)
        assertEquals(
            listOf(
                TruthStatus.Probably.NotStarted(busy + 30 * MIN),
                TruthStatus.Probably.Live(),
                TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy + 30 * MIN + cap)
            ),
            runToIdle(unattached(early), early)
        )
    }

    @Test
    fun `timer - the estimate ends a covered no-match once, then no further work`() {
        val length = SportsLiveGameLength.of(nba)!!
        assertEquals(
            listOf(TruthStatus.Probably.Live(), TruthStatus.Probably.Ended(EndSignal.OVERDUE, busy - 30 * MIN + length)),
            runToIdle(unattached(nba) { copy(unmatched = setOf(nba.streamKey)) }, nba)
        )
    }

    @Test
    fun `timer - an untimed row ends at its max once, then no further work`() {
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        assertEquals(
            listOf(TruthStatus.Probably.Live(), TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs)),
            runToIdle(unattached(untimed), untimed)
        )
    }

    @Test
    fun `timer - a zone suspect ends like an untimed row, then no further work`() {
        val shifted = row(name = "India vs Australia", sport = "Cricket", start = busy + 5 * HOUR + 30 * MIN)
        val seen = runToIdle(unattached(shifted), shifted)
        assertEquals(TruthStatus.Probably.Live(), seen.first())
        assertEquals(TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs), seen.last())
    }

    @Test
    fun `timer - a remembered final's release, then no further work`() {
        val remembered = unattached(cricket) { copy(rememberedFinals = mapOf(cricket.streamKey to busy - 30_000L), delayMs = 60_000L) }
        assertEquals(listOf(TruthStatus.Probably.Live(), TruthStatus.Confirmed.Final), runToIdle(remembered, cricket))
    }

    @Test
    fun `confirmed games want no wake of their own`() {
        listOf(served(ScoreState.IN), served(ScoreState.PRE), served(ScoreState.POST, final = true), served(ScoreState.OFF, offText = "Postponed"))
            .forEach { status -> assertNull(pass(attached(nba, status)).snapshot.nextChangeAtMs) }
    }

    // ---- at(nowMs) ----

    @Test
    fun `at - a confirmed live snapshot no pass refreshed ages to Checking, then Probably live, in place`() {
        val snapshot = pass(attached(nba, served(ScoreState.IN))).snapshot
        val staleAfter = busy + 2 * config.liveHoldMs
        assertEquals(TruthStatus.Confirmed.Live, snapshot.at(staleAfter, config).games.getValue(nba.streamKey).status)
        val checking = snapshot.at(staleAfter + 1, config).games.getValue(nba.streamKey)
        assertEquals(TruthStatus.Checking(staleAfter + config.checkingMaxMs), checking.status)
        assertEquals(WhyCode.HOLD_EXPIRED, checking.why)
        val hoursLater = snapshot.at(busy + 6 * HOUR, config).games.getValue(nba.streamKey)
        assertEquals(TruthStatus.Probably.Live(), hoursLater.status)
        assertEquals(WhyCode.HOLD_EXPIRED, hoursLater.why)
        // A clock stepped back: as built.
        assertTrue(snapshot.at(busy - HOUR, config) === snapshot)
    }

    @Test
    fun `at - applies every due turn, the latest wins`() {
        val early = row(name = "India vs Australia", sport = "Cricket", start = busy + 30 * MIN)
        val snapshot = pass(unattached(early)).snapshot
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(early)
        val read = snapshot.at(busy + 30 * MIN + cap + HOUR, config)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy + 30 * MIN + cap), read.games.getValue(early.streamKey).status)
        assertNull(read.nextChangeAtMs)
        assertEquals(busy + 30 * MIN + cap, snapshot.at(busy + 31 * MIN, config).nextChangeAtMs)
    }

    // ---- Red only from a served IN (property) ----

    @Test
    fun `red LIVE only from a served IN, in any pass and any later read`() {
        val random = Random(531)
        val states = ScoreState.values().toList()
        val rows = listOf(nba, cricket, ufc, row(name = "Celtics @ Knicks"), row(name = "Lakers @ Suns", start = null), row(name = "Heat @ Magic", start = busy + 2 * HOUR))
        repeat(400) {
            val servedMap = rows.filter { random.nextBoolean() }.associate { item ->
                item.streamKey to served(
                    states.random(random), eventId = "e${random.nextInt(4)}", held = random.nextInt(5) == 0,
                    final = random.nextBoolean(), mayResume = random.nextBoolean(), silent = random.nextInt(4) == 0
                )
            }
            val inputs = TruthInputs(
                profileId = 1, rows = rows, served = servedMap,
                attachments = servedMap.mapValues { attach(it.value.eventId) },
                feeds = rows.flatMap { leaguesOf(it) }.associateWith { SpineFeedCondition.values().random(random) },
                unmatched = rows.filter { random.nextBoolean() }.mapTo(HashSet()) { it.streamKey },
                spineState = SpineState.values().random(random),
                scoresOff = random.nextBoolean(),
                rememberedFinals = rows.filter { random.nextInt(4) == 0 }.associate { it.streamKey to busy - random.nextLong(HOUR) },
                delayMs = random.nextLong(120_000L)
            )
            val memory = TruthMemory(wasIn = setOf("e0", "e1"), attachedTo = rows.associate { it.streamKey to "e${random.nextInt(4)}" })
            val now = busy + random.nextLong(-HOUR, HOUR)
            val snapshot = SportsLiveTruth.compute(inputs, memory, config, now).snapshot
            for ((key, game) in snapshot.games) {
                assertTrue("no turn is ever red", game.turns.none { it.status == TruthStatus.Confirmed.Live })
                assertTrue("turns are ahead and in order", game.turns.zipWithNext().all { (a, b) -> a.atMs <= b.atMs } && game.turns.all { it.atMs > now })
                if (game.status != TruthStatus.Confirmed.Live) continue
                val status = servedMap[key]
                assertNotNull("red with nothing served: $key", status)
                assertTrue("red from ${status!!.state}", status.state == ScoreState.IN || status.held)
                assertTrue("red while the spine is down", inputs.spineState != SpineState.DOWN)
            }
            for (later in listOf(now + MIN, now + config.liveHoldMs * 3, now + 12 * HOUR)) {
                for ((key, game) in snapshot.at(later, config).games) {
                    if (game.status == TruthStatus.Confirmed.Live) {
                        assertEquals("a read made $key red", TruthStatus.Confirmed.Live, snapshot.games.getValue(key).status)
                    }
                }
            }
        }
    }

    // ---- GameStatus.of(truthGame) ----

    @Test
    fun `GameStatus of a truth game - only Confirmed Live is Live`() {
        fun of(status: TruthStatus, startMs: Long? = busy - 30 * MIN, known: Boolean = true) = GameStatus.of(
            TruthGame(nba.streamKey, GameKey.of(nba), emptySet(), null, status, WhyCode.UNCOVERED, startMs, known), busy
        )
        assertEquals(GameStatus.Live(null), of(TruthStatus.Confirmed.Live))
        assertEquals(GameStatus.StartingSoon(busy + 30 * MIN, 0 to 30), of(TruthStatus.Confirmed.Pre, busy + 30 * MIN))
        assertEquals(GameStatus.Upcoming(busy + 5 * HOUR, hasTimeOfDay = true), of(TruthStatus.Probably.NotStarted(busy + 5 * HOUR), busy + 5 * HOUR))
        assertEquals(GameStatus.Postponed("Postponed", mayResume = false), of(TruthStatus.Confirmed.Off("Postponed", mayResume = false)))
        assertEquals(GameStatus.Checking(busy - 30 * MIN), of(TruthStatus.Checking(busy + 4_000L)))
        assertEquals(GameStatus.ProbablyLive(busy - 30 * MIN), of(TruthStatus.Probably.Live()))
        assertEquals(GameStatus.ProbablyLive(null, "UFC 310"), of(TruthStatus.Probably.Live("UFC 310"), startMs = null, known = false))
        // A start not known (zone suspect) is never shown.
        assertEquals(GameStatus.ProbablyLive(null), of(TruthStatus.Probably.Live(), startMs = busy + 5 * HOUR, known = false))
        // G7 (review F5): a delay keeps whether play had started.
        assertEquals(GameStatus.Postponed("Rain Delay", mayResume = true, wasIn = false), of(TruthStatus.Confirmed.Off("Rain Delay", true, wasIn = false)))
        assertEquals(GameStatus.Postponed("Rain Delay", mayResume = true, wasIn = true), of(TruthStatus.Confirmed.Off("Rain Delay", true, wasIn = true)))
        val ended = of(TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy - MIN))
        assertTrue(ended is GameStatus.JustEnded && ended.estimate && ended.ended.endedAtMs == busy - MIN)
        val final = of(TruthStatus.Confirmed.Final)
        assertTrue(final is GameStatus.JustEnded && !final.estimate)
        val statuses = listOf(
            TruthStatus.Confirmed.Pre, TruthStatus.Confirmed.Final, TruthStatus.Confirmed.Off(null, true, wasIn = true),
            TruthStatus.Checking(busy), TruthStatus.Probably.Live(), TruthStatus.Probably.Ended(EndSignal.DEAD_LINK),
            TruthStatus.Probably.NotStarted(busy + MIN)
        )
        statuses.forEach { assertFalse("$it read as Live", of(it) is GameStatus.Live) }
    }

    // ---- Review #531 (Gemini, 2026-11-25): each finding reproduced ----

    @Test
    fun `F1 - under DOWN a held watched final never turns Final from a remembered final`() {
        val held = attached(nba, served(ScoreState.POST, held = true, final = true)) {
            copy(spineState = SpineState.DOWN, rememberedFinals = mapOf(nba.streamKey to busy - 2 * MIN), delayMs = 60_000L)
        }
        val game = gameOf(pass(held), nba)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertTrue(game.turns.none { it.status == TruthStatus.Confirmed.Final })
        // A game served in play is ESPN's to end, spine up or down.
        val inPlay = attached(nba, served(ScoreState.IN)) { copy(rememberedFinals = mapOf(nba.streamKey to busy - 2 * MIN)) }
        assertEquals(TruthStatus.Confirmed.Live, statusOf(inPlay, nba))
        assertEquals(TruthStatus.Probably.Live(), statusOf(inPlay.copy(spineState = SpineState.DOWN), nba))
    }

    @Test
    fun `F1 - under DOWN an overtime game ESPN serves in play is never estimated over`() {
        val length = SportsLiveGameLength.of(nba)!!
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(nba)
        val overtimeStart = busy - length - 10 * MIN
        assertTrue(busy - overtimeStart < cap)
        val overtime = row(start = overtimeStart)
        val game = gameOf(pass(attached(overtime, served(ScoreState.IN, start = overtimeStart)) { copy(spineState = SpineState.DOWN) }), overtime)
        assertEquals(TruthStatus.Probably.Live(), game.status)
        assertEquals(WhyCode.SPINE_DOWN, game.why)
        // ESPN's kickoff wins over the row's own.
        val untimed = row(start = null)
        val withEspnStart = gameOf(pass(attached(untimed, served(ScoreState.IN)) { copy(spineState = SpineState.DOWN) }), untimed)
        assertEquals(busy - 30 * MIN, withEspnStart.startMs)
        assertTrue(withEspnStart.startKnown)
    }

    @Test
    fun `F2 - a held final's event never says POST, and only that game's final carries a result`() {
        val game = gameOf(pass(attached(nba, served(ScoreState.POST, held = true, final = true))), nba)
        assertEquals(ScoreState.IN, game.event?.state)
        // An attach of another event (the two flows skewed): no event, no espn key of the other game.
        val skewed = TruthInputs(
            profileId = 1, rows = listOf(nba), served = mapOf(nba.streamKey to served(ScoreState.IN, eventId = "e1")),
            attachments = mapOf(nba.streamKey to attach("e2"))
        )
        val skewedGame = gameOf(pass(skewed), nba)
        assertNull(skewedGame.event)
        assertFalse(skewedGame.gameKey.value.endsWith(":e2"))
        // GameStatus.of: another game's final, or a POST ESPN does not call final, carries no result.
        val finalGame = gameOf(pass(attached(nba, served(ScoreState.POST, eventId = "401909985", final = true))), nba)
        val otherFinal = AlertFixtures.final(101, 99).copy(eventId = "e2")
        assertFalse(GameStatus.of(finalGame, busy, otherFinal) is GameStatus.Final)
        assertFalse(GameStatus.of(finalGame, busy, AlertFixtures.final(101, 99).copy(isFinal = false)) is GameStatus.Final)
        assertTrue(GameStatus.of(finalGame, busy, AlertFixtures.final(101, 99)) is GameStatus.Final)
    }

    @Test
    fun `F3 - a start inside the trusted window or beyond any zone offset is not a zone error`() {
        val twoHours = row(name = "India vs Australia", sport = "Cricket", start = busy + 2 * HOUR)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 2 * HOUR), statusOf(unattached(twoHours), twoHours))
        val tomorrow = row(name = "India vs Australia", sport = "Cricket", start = busy + 24 * HOUR)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 24 * HOUR), statusOf(unattached(tomorrow), tomorrow))
        // A 19:05 start shifted +5:30 is not on a quarter hour: still a zone suspect.
        val shifted = row(name = "India vs Australia", sport = "Cricket", start = busy + 5 * HOUR + 35 * MIN)
        assertEquals(WhyCode.ZONE_SUSPECT, gameOf(pass(unattached(shifted)), shifted).why)
    }

    @Test
    fun `F3 - a covered zone suspect the feeds answered without stays a game, never Other streams`() {
        val shifted = row(start = busy + 5 * HOUR + 30 * MIN)
        val result = pass(unattached(shifted) { copy(unmatched = setOf(shifted.streamKey)) })
        assertFalse(shifted.streamKey in result.snapshot.otherStreams)
        assertEquals(TruthStatus.Probably.Live(), result.snapshot.games.getValue(shifted.streamKey).status)
    }

    @Test
    fun `F4 - under DOWN a scheduled game or a delay that may resume is shown by start time`() {
        val down: TruthInputs.() -> TruthInputs = { copy(spineState = SpineState.DOWN) }
        // Its feed is down at kickoff: listed live past ESPN's start, Probably live.
        val kicked = gameOf(pass(attached(nba, served(ScoreState.PRE, start = busy - 5 * MIN), down)), nba)
        assertEquals(TruthStatus.Probably.Live(), kicked.status)
        assertEquals(WhyCode.SPINE_DOWN, kicked.why)
        assertEquals(busy - 5 * MIN, kicked.startMs)
        // Still before ESPN's start: not started.
        val early = row(start = busy - 5 * MIN)
        assertEquals(
            TruthStatus.Probably.NotStarted(busy + 20 * MIN),
            statusOf(attached(early, served(ScoreState.PRE, start = busy + 20 * MIN), down), early)
        )
        val delayed = served(ScoreState.OFF, offText = "Rain Delay", mayResume = true)
        val status = statusOf(attached(nba, delayed, down), nba, memory = TruthMemory(wasIn = setOf("e1")))
        assertFalse(status is TruthStatus.Confirmed)
    }

    @Test
    fun `F5 - a pre-game delay waits under Starting soon, a delay in play stays under LIVE`() {
        fun group(wasIn: Boolean) = scoreboardGroupOf(
            GameStatus.of(gameOf(pass(attached(nba, served(ScoreState.OFF, offText = "Rain Delay", mayResume = true)), memory = TruthMemory(wasIn = if (wasIn) setOf("e1") else emptySet())), nba), busy),
            nba
        )
        assertEquals(ScoreboardGroup.STARTING_SOON, group(wasIn = false))
        assertEquals(ScoreboardGroup.LIVE, group(wasIn = true))
        // Classic (no wasIn known): unchanged, a delay that may resume stays live.
        assertEquals(ScoreboardGroup.LIVE, scoreboardGroupOf(GameStatus.Postponed("Rain Delay", mayResume = true), nba))
    }

    @Test
    fun `F6 - a card on two leagues waits until both answer, and a paused feed waits too`() {
        val college = row(name = "Illinois vs Iowa", sport = "American Football")
        val leagues = leaguesOf(college)
        assertTrue("routes to $leagues", leagues.size >= 2)
        val partly = TruthInputs(
            profileId = 1, rows = listOf(college),
            feeds = leagues.mapIndexed { i, league -> league to if (i == 0) SpineFeedCondition.ANSWERED else SpineFeedCondition.WAITING }.toMap()
        )
        assertEquals(TruthStatus.Checking(busy + config.checkingMaxMs), statusOf(partly, college))
        val failing = partly.copy(feeds = leagues.mapIndexed { i, league -> league to if (i == 0) SpineFeedCondition.ANSWERED else SpineFeedCondition.FAILING }.toMap())
        assertEquals(WhyCode.SPINE_DOWN, gameOf(pass(failing), college).why)
        // Back from the player: a paused feed is no answer.
        val paused = unattached(nba, SpineFeedCondition.PAUSED)
        assertEquals(TruthStatus.Checking(busy + config.checkingMaxMs), statusOf(paused, nba))
        val later = gameOf(pass(paused, busy + MIN, pass(paused).memory), nba)
        assertEquals(WhyCode.SPINE_DOWN, later.why)
    }

    @Test
    fun `F7 - at() agrees with a fresh pass on an estimable game not started yet`() {
        val early = row(start = busy + 30 * MIN)
        val inputs = unattached(early) { copy(scoresOff = true) }
        val snapshot = pass(inputs).snapshot
        val length = SportsLiveGameLength.of(early)!!
        val cap = SportsLiveLiveDuration.cardMaxLiveMs(early)
        for (t in listOf(busy + 30 * MIN + length, busy + 30 * MIN + cap + MIN)) {
            assertEquals(statusOf(inputs, early, t), snapshot.at(t, config).games.getValue(early.streamKey).status)
        }
        assertEquals(TruthStatus.Probably.Ended(EndSignal.OVERDUE, busy + 30 * MIN + length), statusOf(inputs, early, busy + 30 * MIN + cap + MIN))
    }

    @Test
    fun `F7 - a row live by its clock alone wakes at kickoff and is live past it, reclocked or not`() {
        val upcoming = row(name = "India vs Australia", sport = "Cricket", start = busy + 30 * MIN, live = false).copy(liveByClock = true)
        val result = pass(unattached(upcoming))
        assertEquals(busy + 30 * MIN, result.snapshot.nextChangeAtMs)
        assertEquals(TruthStatus.Probably.Live(), result.snapshot.at(busy + 35 * MIN, config).games.getValue(upcoming.streamKey).status)
        // The same row not reclocked yet (isLive still false) five minutes after its start.
        assertEquals(TruthStatus.Probably.Live(), statusOf(unattached(upcoming), upcoming, busy + 35 * MIN))
        // A late start with no clock rule (a "soon" mark) still waits.
        val soonMark = upcoming.copy(liveByClock = false)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 30 * MIN), statusOf(unattached(soonMark), soonMark, busy + 35 * MIN))
    }

    @Test
    fun `F9 - a row not started yet does not use up its Checking wait`() {
        val later = row(start = busy + HOUR, live = false)
        val first = pass(unattached(later, SpineFeedCondition.WAITING), busy)
        assertNull(first.memory.trackedSince[later.streamKey])
        val atKickoff = row(start = busy + HOUR, live = true)
        assertEquals(
            TruthStatus.Checking(busy + HOUR + config.checkingMaxMs),
            statusOf(unattached(atKickoff, SpineFeedCondition.WAITING), atKickoff, busy + HOUR, first.memory)
        )
    }

    @Test
    fun `F10 - a silent hold the repository no longer attaches keeps its key and event`() {
        val first = pass(attached(nba, served(ScoreState.IN)))
        val silent = TruthInputs(profileId = 1, rows = listOf(nba), served = mapOf(nba.streamKey to served(ScoreState.IN, silent = true)))
        val game = gameOf(pass(silent, busy + MIN, first.memory), nba)
        assertEquals(TruthStatus.Confirmed.Live, game.status)
        assertEquals(GameKey("espn:basketball/nba:e1"), game.gameKey)
        assertEquals("e1", game.event?.eventId)
    }

    @Test
    fun `F10 - a game with no league of its own that falls silent reads hold expired, never uncovered`() {
        assertTrue(leaguesOf(cricket).isEmpty())
        val first = pass(attached(cricket, served(ScoreState.IN)))
        val game = gameOf(pass(unattached(cricket), busy + 5 * MIN, first.memory), cricket)
        assertEquals(WhyCode.HOLD_EXPIRED, game.why)
        assertEquals(GameKey("espn:basketball/nba:e1"), game.gameKey)
    }

    @Test
    fun `F11 - under Off a stale no-match never hides a game, and nothing is remembered`() {
        val untimed = row(start = null)
        val result = pass(unattached(untimed) { copy(scoresOff = true, unmatched = setOf(untimed.streamKey)) })
        assertFalse(untimed.streamKey in result.snapshot.otherStreams)
        assertTrue(untimed.streamKey in result.snapshot.games)
        val off = pass(attached(nba, served(ScoreState.IN)) { copy(scoresOff = true) })
        assertTrue(off.memory.wasIn.isEmpty())
        assertTrue(off.memory.attachedTo.isEmpty())
    }

    @Test
    fun `F11 - remembered in-play events stay bounded`() {
        val many = TruthMemory(wasIn = (0 until 2_500).mapTo(HashSet()) { "old$it" })
        val result = pass(attached(nba, served(ScoreState.IN)), memory = many)
        assertTrue(result.memory.wasIn.size <= 2_000)
        assertTrue("e1" in result.memory.wasIn)
    }

    @Test
    fun `F12 - a configured cap reads the right sport, never soccer's for a bare Football card`() {
        val soccerCap = config.copy(sportCapMs = mapOf("soccer" to 2 * HOUR + 15 * MIN))
        val football = row(name = "Chiefs vs Bills", sport = "Football", start = busy - 2 * HOUR - 30 * MIN)
        val status = SportsLiveTruth.compute(unattached(football, SpineFeedCondition.FAILING), TruthMemory(), soccerCap, busy)
            .snapshot.games.getValue(football.streamKey).status
        assertEquals(TruthStatus.Probably.Live(), status)
        // An uncovered league reads its own sport's configured cap.
        val cricketCap = config.copy(sportCapMs = mapOf("cricket" to HOUR))
        val old = row(name = "India vs Australia", sport = "Cricket", start = busy - 2 * HOUR)
        assertEquals(
            TruthStatus.Probably.Ended(EndSignal.SPORT_CAP, busy - HOUR),
            SportsLiveTruth.compute(unattached(old), TruthMemory(), cricketCap, busy).snapshot.games.getValue(old.streamKey).status
        )
    }

    @Test
    fun `F13 - no start time reads so, and a no-game verdict counts per source`() {
        val strings = com.nuvio.tv.core.sportslive.GameStatusStrings(
            liveClock = "● %1\$s", live = "LIVE", clockPeriod = "%1\$s · %2\$s", timeCountdown = "%1\$s · %2\$s",
            inHoursMinutes = "in %1\$d h %2\$d m", inHours = "in %1\$d h", inMinutes = "in %1\$d min",
            final = "Final", fullTime = "FT", probablyEnded = "Probably ended", postponed = "Postponed",
            chip = com.nuvio.tv.core.sportslive.scores.ScoreChipStrings("%1\$d–%2\$d", "%1\$s · %2\$s", "%1\$s %2\$s", "Final", "Postponed", "Score hidden")
        )
        assertEquals("No start time", com.nuvio.tv.core.sportslive.GameStatusText.of(GameStatus.ProbablyLive(null), null, strings, { _, _ -> "3:30 PM" }))
        // A merged card whose other source is a real game: not every source is no game.
        val other = row(name = "India vs Australia", sport = "Cricket").copy(addonId = "b")
        val merged = cricket.copy(alternates = listOf(other))
        val partly = pass(unattached(merged) { copy(notGames = setOf(merged.streamKey)) })
        assertTrue(merged.streamKey in partly.snapshot.games)
        val all = pass(unattached(merged) { copy(notGames = setOf(merged.streamKey, other.streamKey)) })
        assertTrue(merged.streamKey in all.snapshot.otherStreams)
    }

    // ---- Review #531 round 2 (Gemini, 2026-11-25): each finding reproduced ----

    @Test
    fun `D1 - with no event known no snapshot lends its clock or result - a wrong score is worse than none`() {
        // The two flows skewed: served e1, attached e2.
        val skewed = TruthInputs(
            profileId = 1, rows = listOf(nba),
            served = mapOf(nba.streamKey to served(ScoreState.POST, eventId = "e1", final = true)),
            attachments = mapOf(nba.streamKey to attach("e2"))
        )
        val skewedGame = gameOf(pass(skewed), nba)
        assertEquals(TruthStatus.Confirmed.Final, skewedGame.status)
        assertNull(skewedGame.event)
        assertFalse(GameStatus.of(skewedGame, busy, AlertFixtures.final(101, 99).copy(eventId = "e2")) is GameStatus.Final)
        assertFalse(GameStatus.of(skewedGame, busy, AlertFixtures.final(101, 99).copy(eventId = "e1")) is GameStatus.Final)
        // Live: no clock from another game either.
        val skewedLive = gameOf(pass(skewed.copy(served = mapOf(nba.streamKey to served(ScoreState.IN, eventId = "e1")))), nba)
        assertEquals(GameStatus.Live(null), GameStatus.of(skewedLive, busy, AlertFixtures.live(55, 48).copy(eventId = "e2")))
        // A remembered final has no event: no score lent.
        val remembered = gameOf(pass(unattached(nba) { copy(rememberedFinals = mapOf(nba.streamKey to busy - 2 * MIN)) }), nba)
        assertEquals(TruthStatus.Confirmed.Final, remembered.status)
        assertFalse(GameStatus.of(remembered, busy, AlertFixtures.final(101, 99)) is GameStatus.Final)
    }

    @Test
    fun `D2 - a zone suspect stays one past its wrong start and never comes back live`() {
        // UTC+4: ended by its untimed max at the very moment its wrong start comes round.
        val utc4 = row(name = "India vs Australia", sport = "Cricket", start = busy + 4 * HOUR)
        assertEquals(
            listOf(TruthStatus.Probably.Live(), TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs)),
            runToIdle(unattached(utc4), utc4)
        )
        // UTC+5:30: ended at +4 h, still listed live at its wrong start: stays ended.
        val utc530 = row(name = "India vs Australia", sport = "Cricket", start = busy + 5 * HOUR + 30 * MIN)
        val first = pass(unattached(utc530), busy)
        val ended = TruthStatus.Probably.Ended(EndSignal.UNTIMED_MAX, busy + config.untimedMaxMs)
        val atStart = pass(unattached(utc530), busy + 4 * HOUR, first.memory)
        assertEquals(ended, gameOf(atStart, utc530).status)
        assertEquals(ended, statusOf(unattached(utc530), utc530, busy + 5 * HOUR + 30 * MIN, atStart.memory))
        assertEquals(ended, statusOf(unattached(utc530), utc530, busy + 6 * HOUR, atStart.memory))
        // First seen with no start, later given one inside the trusted window: no suspect.
        val untimed = row(name = "India vs Australia", sport = "Cricket", start = null)
        val seen = pass(unattached(untimed), busy)
        val timed = row(name = "India vs Australia", sport = "Cricket", start = busy + 2 * HOUR)
        assertEquals(TruthStatus.Probably.NotStarted(busy + 2 * HOUR), statusOf(unattached(timed), timed, busy + MIN, seen.memory))
    }

    @Test
    fun `D3 - a wait after an answer gets its own Checking moment, back from the player`() {
        val cold = pass(unattached(nba, SpineFeedCondition.WAITING), busy)
        assertEquals(busy, cold.memory.trackedSince[nba.streamKey])
        val answered = pass(attached(nba, served(ScoreState.PRE)), busy + 2_000L, cold.memory)
        assertNull(answered.memory.trackedSince[nba.streamKey])
        assertEquals(
            TruthStatus.Checking(busy + 10 * MIN + config.checkingMaxMs),
            statusOf(unattached(nba, SpineFeedCondition.PAUSED), nba, busy + 10 * MIN, answered.memory)
        )
        // An answered board without the game ends the wait too.
        val noMatch = pass(unattached(nba, SpineFeedCondition.ANSWERED), busy + 3_000L, cold.memory)
        assertNull(noMatch.memory.trackedSince[nba.streamKey])
        // Under Off there is no wait to keep.
        val off = pass(unattached(nba, SpineFeedCondition.WAITING) { copy(scoresOff = true) }, busy + 3_000L, cold.memory)
        assertNull(off.memory.trackedSince[nba.streamKey])
    }

    @Test
    fun `D4 - a delay after play started is never estimated over while ESPN is down`() {
        val length = SportsLiveGameLength.of(nba)!!
        val startedAt = busy - length - 10 * MIN
        assertTrue(length + 10 * MIN < SportsLiveLiveDuration.cardMaxLiveMs(nba))
        val old = row(start = startedAt)
        val delayed = served(ScoreState.OFF, offText = "Rain Delay", mayResume = true, start = startedAt)
        val status = statusOf(attached(old, delayed) { copy(spineState = SpineState.DOWN) }, old, memory = TruthMemory(wasIn = setOf("e1")))
        assertEquals(TruthStatus.Probably.Live(), status)
    }

    @Test
    fun `D4 - a delay in play survives the cap on remembered in-play events`() {
        val many = TruthMemory(wasIn = (0 until 2_500).mapTo(HashSet()) { "old$it" } + "e1")
        val delayed = served(ScoreState.OFF, offText = "Rain Delay", mayResume = true)
        val first = pass(attached(nba, delayed), memory = many)
        assertTrue(first.memory.wasIn.size <= 2_000)
        assertTrue("e1" in first.memory.wasIn)
        assertEquals(TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true), statusOf(attached(nba, delayed), nba, busy + MIN, first.memory))
    }

    @Test
    fun `D5 - under Off a remembered attach is not used`() {
        val memory = TruthMemory(
            wasIn = setOf("e1"), attachedTo = mapOf(cricket.streamKey to "e1"), lastAttachment = mapOf(cricket.streamKey to attach("e1"))
        )
        val game = gameOf(pass(unattached(cricket) { copy(scoresOff = true) }, busy, memory), cricket)
        assertFalse(game.gameKey.value.startsWith("espn:"))
        assertEquals(WhyCode.UNCOVERED, game.why)
    }

    @Test
    fun `a title stating another day never kicks off by its clock`() {
        val stated = row(name = "India vs Australia 2026-01-31", sport = "Cricket", start = busy + 30 * MIN, live = false).copy(liveByClock = true)
        val result = pass(unattached(stated))
        assertNull(result.snapshot.nextChangeAtMs)
        val later = result.snapshot.games[stated.streamKey]
        if (later != null) {
            assertTrue(later.turns.isEmpty())
            assertEquals(TruthStatus.Probably.NotStarted(busy + 30 * MIN), statusOf(unattached(stated), stated, busy + 35 * MIN))
        }
    }

    @Test
    fun `the untimed store skips keys with line breaks`() {
        val map = mapOf("a\rb" to 1L, "c\nd" to 2L, "ok" to 3L)
        assertEquals(mapOf("ok" to 3L), TruthMemory.decodeUntimed(TruthMemory.encodeUntimed(map)))
    }

    // ---- Back from the player (step 5, #532): a game waiting on its first answer ----

    @Test
    fun `back from the player a game seen in play waits on its first answer as Checking, not as a silence`() {
        val memory = TruthMemory(
            wasIn = setOf("e1"), attachedTo = mapOf(nba.streamKey to "e1"), lastAttachment = mapOf(nba.streamKey to attach("e1"))
        )
        val back = unattached(nba, SpineFeedCondition.PAUSED) { copy(resuming = setOf(nba.streamKey)) }
        val first = pass(back, busy, memory)
        assertEquals(TruthStatus.Checking(busy + config.checkingMaxMs), gameOf(first, nba).status)
        assertEquals(busy + config.checkingMaxMs, first.snapshot.nextChangeAtMs)
        // Its wait over: Probably live in place, never red.
        assertEquals(TruthStatus.Probably.Live(), first.snapshot.at(busy + config.checkingMaxMs).games.getValue(nba.streamKey).status)
        // Without the return the same quiet board is the #490 hold run out.
        val silent = gameOf(pass(unattached(nba, SpineFeedCondition.PAUSED), busy, memory), nba)
        assertEquals(WhyCode.HOLD_EXPIRED, silent.why)
        assertEquals(TruthStatus.Probably.Live(), silent.status)
    }

    @Test
    fun `review F3 - back from the player past its cap it still waits on ESPN first, then ends by its cap`() {
        val memory = TruthMemory(wasIn = setOf("e1"), attachedTo = mapOf(nba.streamKey to "e1"))
        val late = busy + 6 * HOUR
        assertTrue(late > busy - 30 * MIN + SportsLiveLiveDuration.cardMaxLiveMs(nba))
        val first = pass(unattached(nba, SpineFeedCondition.PAUSED) { copy(resuming = setOf(nba.streamKey)) }, late, memory)
        assertEquals(TruthStatus.Checking(late + config.checkingMaxMs), gameOf(first, nba).status)
        val after = first.snapshot.at(late + config.checkingMaxMs).games.getValue(nba.streamKey).status
        assertTrue(after is TruthStatus.Probably.Ended && after.signal == EndSignal.SPORT_CAP)
        assertNull(first.snapshot.at(late + config.checkingMaxMs).nextChangeAtMs)
    }

    @Test
    fun `fix-check r3 - a game silent past the hold never starts a wait, so its wait back from the player is whole`() {
        val memory = TruthMemory(wasIn = setOf("e1"), attachedTo = mapOf(nba.streamKey to "e1"))
        val during = pass(unattached(nba, SpineFeedCondition.PAUSED), busy, memory)
        assertEquals(WhyCode.HOLD_EXPIRED, gameOf(during, nba).why)
        assertNull(during.memory.trackedSince[nba.streamKey])
        val back = busy + 2 * HOUR
        val returned = pass(unattached(nba, SpineFeedCondition.PAUSED) { copy(resuming = setOf(nba.streamKey)) }, back, during.memory)
        assertEquals(TruthStatus.Checking(back + config.checkingMaxMs), gameOf(returned, nba).status)
    }

    @Test
    fun `back from the player a board that already answered without the game is no wait`() {
        val memory = TruthMemory(wasIn = setOf("e1"), attachedTo = mapOf(nba.streamKey to "e1"))
        val game = gameOf(pass(unattached(nba) { copy(resuming = setOf(nba.streamKey)) }, busy, memory), nba)
        assertFalse(game.status is TruthStatus.Checking)
        assertEquals(WhyCode.HOLD_EXPIRED, game.why)
    }

    // ---- live.29 #581 (review #524a L3): one end time per game, kept by the pass ----

    @Test
    fun `live 29 581 - a served final keeps the time the pass first saw it, on every later pass`() {
        val first = pass(attached(nba, served(ScoreState.POST, final = true)), busy)
        assertEquals(busy, gameOf(first, nba).endedAtMs)
        assertEquals(busy, first.memory.endedSince[nba.streamKey])
        val later = pass(attached(nba, served(ScoreState.POST, final = true)), busy + 20 * MIN, first.memory)
        assertEquals(busy, gameOf(later, nba).endedAtMs)
        // In play again (a correction): no end time, and none kept.
        val back = pass(attached(nba, served(ScoreState.IN)), busy + 21 * MIN, later.memory)
        assertNull(gameOf(back, nba).endedAtMs)
        assertNull(back.memory.endedSince[nba.streamKey])
    }

    @Test
    fun `live 29 581 - a served final first seen by the pass takes the remembered final's time, never a later one`() {
        val remembered = attached(nba, served(ScoreState.POST, final = true)) { copy(rememberedFinals = mapOf(nba.streamKey to busy - 10 * MIN)) }
        assertEquals(busy - 10 * MIN, gameOf(pass(remembered, busy), nba).endedAtMs)
        // Review #581 L1: counted for this profile after its delay, as an unserved remembered final.
        assertEquals(busy - 9 * MIN, gameOf(pass(remembered.copy(delayMs = MIN), busy), nba).endedAtMs)
        // A remembered time ahead of the clock is no first sighting: now.
        val ahead = attached(nba, served(ScoreState.POST, final = true)) { copy(rememberedFinals = mapOf(nba.streamKey to busy + MIN)) }
        assertEquals(busy, gameOf(pass(ahead, busy), nba).endedAtMs)
    }

    @Test
    fun `live 29 581 - a remembered final ends at its release for this profile, also while its turn still holds it`() {
        val remembered = unattached(nba) { copy(rememberedFinals = mapOf(nba.streamKey to busy - 30_000L), delayMs = 60_000L) }
        val early = pass(remembered, busy)
        assertEquals(TruthStatus.Probably.Live(), gameOf(early, nba).status)
        assertEquals(busy + 30_000L, gameOf(early, nba).endedAtMs)
        // Its turn applied by the clock alone keeps the same time.
        val released = early.snapshot.at(busy + 30_000L).games.getValue(nba.streamKey)
        assertEquals(TruthStatus.Confirmed.Final, released.status)
        assertEquals(busy + 30_000L, released.endedAtMs)
        assertEquals(busy + 30_000L, gameOf(pass(remembered, busy + 5 * MIN), nba).endedAtMs)
    }

    @Test
    fun `live 29 581 - an end with no time of its own (no link) keeps its first sighting, an estimate its own time`() {
        val noLink = unattached(cricket) { copy(noLinks = setOf(cricket.streamKey)) }
        val first = pass(noLink, busy)
        assertEquals(TruthStatus.Probably.Ended(EndSignal.NO_LINK), gameOf(first, cricket).status)
        assertEquals(busy, gameOf(first, cricket).endedAtMs)
        assertEquals(busy, gameOf(pass(noLink, busy + HOUR, first.memory), cricket).endedAtMs)
        val dead = pass(unattached(cricket) { copy(deadLinks = mapOf(cricket.streamKey to busy - MIN)) }, busy)
        assertEquals(busy - MIN, gameOf(dead, cricket).endedAtMs)
        assertNull(dead.memory.endedSince[cricket.streamKey])
        // Live, not started and waiting rows have none.
        assertNull(gameOf(pass(attached(nba, served(ScoreState.IN))), nba).endedAtMs)
        assertNull(gameOf(pass(unattached(cricket)), cricket).endedAtMs)
    }

    @Test
    fun `live 29 581 - a game over that leaves the pass keeps its end time while it may linger, then forgets it`() {
        val first = pass(attached(nba, served(ScoreState.POST, final = true)), busy)
        // Another surface's rows only: the final is not in this pass.
        val away = pass(unattached(cricket), busy + 10 * MIN, first.memory)
        assertEquals(busy, away.memory.endedSince[nba.streamKey])
        val back = pass(attached(nba, served(ScoreState.POST, final = true)), busy + 20 * MIN, away.memory)
        assertEquals(busy, gameOf(back, nba).endedAtMs)
        // Past the longest linger it is forgotten: no further work, the memory stays bounded.
        val late = pass(unattached(cricket), busy + SportsLiveEndedGames.ESTIMATE_LINGER_MS + MIN, away.memory)
        assertNull(late.memory.endedSince[nba.streamKey])
    }

    // ---- #605 (user 2026-11-26): no sport and no start: an Other stream, never Probably live ----

    /** The TV's row: an addon's catch-all, no sport, no start, two sides. */
    private val blind = row(name = "BG Pathum United vs Lion City Sailors", sport = null, start = null)

    private fun SportsLiveItem.withTexts(catalog: String = catalogName, sport: String? = this.sport, genres: List<String> = meta.genres) =
        copy(catalogName = catalog, sport = sport, meta = meta.copy(genres = genres))

    private fun isOther(item: SportsLiveItem, nowMs: Long = busy, memory: TruthMemory = TruthMemory()): Boolean {
        val result = pass(unattached(item), nowMs, memory)
        return item.streamKey in result.snapshot.otherStreams && item.streamKey !in result.snapshot.games
    }

    @Test
    fun `605 an untagged untimed two-team row is an Other stream from its first sighting, no timer, no memory`() {
        assertTrue(leaguesOf(blind).isEmpty())
        val first = pass(unattached(blind), busy)
        assertTrue(blind.streamKey in first.snapshot.otherStreams)
        assertFalse(blind.streamKey in first.snapshot.games)
        // No clock turn and no first sighting kept: nothing can bring it back as Probably live or Probably ended.
        assertNull(first.snapshot.nextChangeAtMs)
        assertFalse(blind.streamKey in first.memory.firstSeenUntimed)
        for (later in listOf(2 * HOUR, config.untimedMaxMs, 10 * HOUR)) assertTrue(isOther(blind, busy + later, first.memory))
        // A link check changes nothing (no pull-back as Probably ended), nor does ESPN down or Scores Off.
        val noLink = pass(unattached(blind) { copy(noLinks = setOf(blind.streamKey), deadLinks = mapOf(blind.streamKey to busy)) }, busy + MIN)
        assertTrue(blind.streamKey in noLink.snapshot.otherStreams)
        assertTrue(blind.streamKey in pass(unattached(blind) { copy(spineState = SpineState.DOWN) }).snapshot.otherStreams)
        assertTrue(blind.streamKey in pass(unattached(blind) { copy(scoresOff = true) }).snapshot.otherStreams)
        // A teamless one and an addon's catch-all ("Other", a genreless catalog's own name) are no sport either.
        assertTrue(isOther(row(name = "Big Night Live", sport = null, start = null)))
        assertTrue(isOther(blind.withTexts(sport = "Other", genres = listOf("Other"))))
        assertTrue(isOther(blind.withTexts(catalog = "Live Events (tv)", sport = "Live Events (tv)", genres = emptyList())))
    }

    @Test
    fun `605 a row naming any sport anywhere, or with a start, keeps its own rules`() {
        val sides = row(name = "Sporting CP vs Benfica", sport = null, start = null)
        // A sport outside our kinds in the title, a genre or the catalog: a game of that sport.
        val named = listOf(
            row(name = "Handball - Sporting CP vs Benfica", sport = "Other", start = null),
            sides.withTexts(sport = "Live", genres = listOf("Live", "Handball")),
            sides.withTexts(catalog = "Volleyball Live"),
            // One of ours: its sport word, a single-sport catalog, its teams (cricket franchises).
            row(name = "Sporting CP vs Benfica", sport = "Soccer", start = null),
            blind.withTexts(catalog = "Soccer"),
            row(name = "Sydney Sixers vs Perth Scorchers", sport = null, start = null)
        )
        for (item in named) {
            val result = pass(unattached(item))
            assertFalse(item.meta.name, item.streamKey in result.snapshot.otherStreams)
            assertTrue(item.meta.name, gameOf(result, item).status is TruthStatus.Probably.Live || gameOf(result, item).status is TruthStatus.Checking)
        }
        // A start of its own: shown by start time as before.
        val timed = row(name = "BG Pathum United vs Lion City Sailors", sport = null, start = busy - 30 * MIN)
        val timedPass = pass(unattached(timed))
        assertFalse(timed.streamKey in timedPass.snapshot.otherStreams)
        assertEquals(TruthStatus.Probably.Live(), gameOf(timedPass, timed).status)
        // Not listed live: Upcoming's own rules, as before (in no set).
        val unlisted = row(name = "BG Pathum United vs Lion City Sailors", sport = null, start = null, live = false)
        val skipped = pass(unattached(unlisted))
        assertFalse(unlisted.streamKey in skipped.snapshot.otherStreams || unlisted.streamKey in skipped.snapshot.games)
    }

    @Test
    fun `605 a row ESPN serves keeps ESPN's word, never moved by this rule`() {
        assertEquals(TruthStatus.Confirmed.Live, statusOf(attached(blind, served(ScoreState.IN)), blind))
        assertEquals(TruthStatus.Confirmed.Final, statusOf(attached(blind, served(ScoreState.POST, final = true)), blind))
        // Seen in play, then silent past the hold: ESPN's game, not an Other stream.
        val seen = pass(attached(blind, served(ScoreState.IN)))
        assertFalse(isOther(blind, busy + 10 * MIN, seen.memory))
    }

    @Test
    fun `605 review F6 - one ESPN saw in play, its attach not kept, back from the player is never an Other stream`() {
        // Served in play while its attach had not landed yet (the flows skew a moment): no attach is remembered.
        val seen = pass(unattached(blind) { copy(served = mapOf(blind.streamKey to served(ScoreState.IN))) })
        assertTrue(blind.streamKey in seen.memory.attachedTo)
        assertFalse(blind.streamKey in seen.memory.lastAttachment)
        // Back from the player, nothing served yet: still ESPN's game, waiting on its answer.
        val back = pass(unattached(blind) { copy(resuming = setOf(blind.streamKey)) }, busy + MIN, seen.memory)
        assertFalse(blind.streamKey in back.snapshot.otherStreams)
        assertTrue(blind.streamKey in back.snapshot.games)
    }

    @Test
    fun `605 review F5 - the pass reads no sport only from its inputs, never from shared state`() {
        // The lists place it (the hub hands no "no sport" for it): a game, shown by its listing as before.
        val placed = pass(unattached(blind) { copy(untagged = emptySet()) })
        assertFalse(blind.streamKey in placed.snapshot.otherStreams)
        assertEquals(TruthStatus.Probably.Live(), gameOf(placed, blind).status)
        assertTrue(isOther(blind))
    }

    companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
