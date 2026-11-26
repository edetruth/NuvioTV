package com.nuvio.tv.core.sportslive.alerts

import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.MINUTE
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.START
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.final
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.item
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.live
import com.nuvio.tv.core.sportslive.alerts.AlertFixtures.pacersFinal
import com.nuvio.tv.core.sportslive.scores.ScoreSide
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.truth.EndSignal
import com.nuvio.tv.core.sportslive.truth.GameKey
import com.nuvio.tv.core.sportslive.truth.SpineEvent
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * live.29 step 8 (#533): alerts under "Live Now: ESPN-first" read the truth pass. The states x events table is in
 * specs/sports-live/alerts.md; each row and transition has a test here. Classic stays as SportsLiveAlertEngineTest pins it.
 */
class SportsLiveAlertTruthTest {

    private val engine = SportsLiveAlertEngine()
    private val card = item(followed = true)
    private val watchingOther = SportsLiveWatching(playingIds = setOf("movie"), inPlayer = true, streamStartedAtMs = START - 60 * MINUTE)
    private val eventId = pacersFinal.eventId

    /** [game]'s row in the truth snapshot: attached to the Pacers game ([attached]) or not, started at [startMs]. */
    private fun truth(
        status: TruthStatus,
        game: SportsLiveItem = card,
        attached: Boolean = status is TruthStatus.Confirmed,
        startMs: Long? = START,
        event: String = eventId
    ) = TruthGame(
        primaryKey = game.streamKey,
        gameKey = if (attached) GameKey.espn(event, pacersFinal.league, null) else GameKey.of(game),
        legacyKeys = GameKey.legacyKeys(game),
        event = if (attached) SpineEvent(event, pacersFinal.league, ScoreState.IN, startMs, sides = null, eventName = null) else null,
        status = status,
        why = if (attached) WhyCode.ATTACHED else WhyCode.UNCOVERED,
        startMs = startMs,
        startKnown = startMs != null
    )

    private fun step(
        at: Long,
        status: TruthStatus?,
        snapshot: ScoreSnapshot? = null,
        reminded: Boolean = true,
        followed: Set<ScoreSide> = emptySet(),
        watching: SportsLiveWatching = watchingOther,
        game: SportsLiveItem = card,
        truthGame: TruthGame? = status?.let { truth(it, game) },
        espnFirst: Boolean = true
    ): List<SportsLiveAlert> =
        engine.update(at, listOf(AlertGame(game, snapshot, reminded, followed, truthGame)), AlertFixtures.EVERY, ScoresMode.SHOW, watching, espnFirst)

    private fun kickoffs(alerts: List<SportsLiveAlert>) = alerts.filterIsInstance<SportsLiveAlert.Kickoff>()

    // Kickoff: confirmed games

    @Test
    fun `a confirmed game asks when it turns from Pre to Live, dated from that change`() {
        assertEquals(emptyList<SportsLiveAlert>(), step(START - 5 * MINUTE, TruthStatus.Confirmed.Pre))
        // ESPN's start slips by half an hour; the alerts keep seeing it Pre.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 29 * MINUTE, TruthStatus.Confirmed.Pre))
        val asked = kickoffs(step(START + 30 * MINUTE, TruthStatus.Confirmed.Live))
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, null, startedAtMs = START + 30 * MINUTE)), asked)
        assertEquals(KickoffHeader.JUST_STARTED, SportsLiveAlertTruthRules.header(asked.single(), START + 31 * MINUTE))
        // Asked once.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 31 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `a game first seen live within the window of ESPN's start asks, dated from that start`() {
        val asked = kickoffs(step(START + 3 * MINUTE, TruthStatus.Confirmed.Live))
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, null, startedAtMs = START)), asked)
    }

    @Test
    fun `back after a screensaver 25 minutes in, the Pre seen before is stale and nothing asks (#498, #569)`() {
        step(START - MINUTE, TruthStatus.Confirmed.Pre)
        // The app was stopped meanwhile: the next pass sees it live 25 minutes after its start.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 25 * MINUTE, TruthStatus.Confirmed.Live))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 26 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `the classic list still asks that game, as before`() {
        engine.update(START - MINUTE, listOf(AlertGame(card, AlertFixtures.pre(), true)), AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther)
        val alerts = engine.update(
            START + 25 * MINUTE, listOf(AlertGame(card, live(0, 0), true, truth = truth(TruthStatus.Confirmed.Live))),
            AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther
        )
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, live(0, 0))), alerts)
    }

    @Test
    fun `a confirmed game with no start known and no Pre seen never asks`() {
        val unknown = truth(TruthStatus.Confirmed.Live, startMs = null)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + MINUTE, TruthStatus.Confirmed.Live, truthGame = unknown))
    }

    @Test
    fun `a game graduating from Probably to Confirmed mid-match never asks (#498)`() {
        // Probably live past the kickoff window: too late to ask.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 21 * MINUTE, TruthStatus.Probably.Live()))
        // ESPN confirms it 40 minutes in.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 40 * MINUTE, TruthStatus.Confirmed.Live))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 41 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `a Probably game asked at its start is not asked again when it graduates (one per game)`() {
        assertEquals(1, kickoffs(step(START + 2 * MINUTE, TruthStatus.Probably.Live())).size)
        // Attached now: its truth key turns from teams to espn, the prompt is the same.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 10 * MINUTE, TruthStatus.Confirmed.Live))
    }

    // Kickoff: Probably live games

    @Test
    fun `a Probably live game asks as probable, dated by its listed start, its card says Stream ready`() {
        val asked = kickoffs(step(START + MINUTE, TruthStatus.Probably.Live()))
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, null, probable = true, startedAtMs = START)), asked)
        assertTrue(SportsLiveAlerts.holdsFirst(asked.single()))
        assertEquals(KickoffHeader.STREAM_READY, SportsLiveAlertTruthRules.header(asked.single(), START + MINUTE))
    }

    @Test
    fun `a Probably live game with no start time never asks`() {
        val untimed = truth(TruthStatus.Probably.Live(), startMs = null)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + MINUTE, TruthStatus.Probably.Live(), truthGame = untimed))
    }

    @Test
    fun `a Probably live teamless event asks once, by its listed start`() {
        val race = item(name = "Brazilian Grand Prix", sport = "Motorsport")
        val status = TruthStatus.Probably.Live(eventContext = "Brazilian Grand Prix")
        val asked = kickoffs(step(START + MINUTE, status, game = race))
        assertEquals(listOf(SportsLiveAlert.Kickoff(race, null, probable = true, startedAtMs = START)), asked)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 2 * MINUTE, status, game = race))
    }

    // Kickoff: waiting, ending

    @Test
    fun `it waits while not judged, Checking, Pre, not started or delayed in play, then asks once live`() {
        assertEquals(emptyList<SportsLiveAlert>(), step(START, null))
        assertEquals(emptyList<SportsLiveAlert>(), step(START, TruthStatus.Checking(untilMs = START + 4_000L)))
        assertEquals(emptyList<SportsLiveAlert>(), step(START, TruthStatus.Probably.NotStarted(START + MINUTE)))
        assertEquals(emptyList<SportsLiveAlert>(), step(START, TruthStatus.Confirmed.Off("Rain Delay", mayResume = true, wasIn = true)))
        assertEquals(1, kickoffs(step(START + 2 * MINUTE, TruthStatus.Confirmed.Live)).size)
    }

    @Test
    fun `a delay before play waits instead of ending the reminder, and its end is the kickoff`() {
        val delayed = TruthStatus.Confirmed.Off("Delayed", mayResume = true, wasIn = false)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 25 * MINUTE, delayed))
        val asked = kickoffs(step(START + 26 * MINUTE, TruthStatus.Confirmed.Live))
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, null, startedAtMs = START + 26 * MINUTE)), asked)
    }

    @Test
    fun `a final, a postponement or a Probably ended game ends the reminder`() {
        for (over in listOf(
            TruthStatus.Confirmed.Final,
            TruthStatus.Confirmed.Off("Postponed", mayResume = false),
            TruthStatus.Probably.Ended(EndSignal.OVERDUE)
        )) {
            val fresh = SportsLiveAlertEngine()
            fresh.update(START, listOf(AlertGame(card, null, true, truth = truth(over))), AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true)
            val after = fresh.update(
                START + MINUTE, listOf(AlertGame(card, null, true, truth = truth(TruthStatus.Confirmed.Live))),
                AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true
            )
            assertEquals("$over", emptyList<SportsLiveAlert>(), after)
        }
    }

    @Test
    fun `the game playing never asks`() {
        val playing = SportsLiveWatching(playingIds = setOf(card.id), inPlayer = true, streamStartedAtMs = START - MINUTE)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + MINUTE, TruthStatus.Confirmed.Live, watching = playing))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 2 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `two cards of one ESPN game are asked about once (D3)`() {
        // Another addon's copy listed on the next UTC day (a time zone slip): another card, the same ESPN game.
        val other = item(id = "b", addonId = "b", followed = true, startMs = START + 17 * 60 * MINUTE)
        assertNotEquals(SportsLiveAlertEngine.gameKey(card), SportsLiveAlertEngine.gameKey(other))
        val alerts = engine.update(
            START + MINUTE,
            listOf(
                AlertGame(card, null, true, truth = truth(TruthStatus.Confirmed.Live)),
                AlertGame(other, null, true, truth = truth(TruthStatus.Confirmed.Live, game = other))
            ),
            AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true
        )
        assertEquals(listOf(SportsLiveAlert.Kickoff(card, null, startedAtMs = START)), alerts)
        // Watch on the one asked answers the game for the other card too.
        engine.answered(card)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 2 * MINUTE, TruthStatus.Confirmed.Live, game = other))
    }

    @Test
    fun `two cards that each had a prompt before the truth judged them are asked once (review M1)`() {
        val other = item(id = "b", addonId = "b", followed = true, startMs = START + 17 * 60 * MINUTE)
        fun both(at: Long, status: TruthStatus?) = engine.update(
            at,
            listOf(
                AlertGame(card, null, true, truth = status?.let { truth(it) }),
                AlertGame(other, null, true, truth = status?.let { truth(it, game = other) })
            ),
            AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true
        )
        // Long before the start: not judged yet, each card gets its own prompt.
        assertEquals(emptyList<SportsLiveAlert>(), both(START - 30 * MINUTE, null))
        assertEquals(1, kickoffs(both(START + MINUTE, TruthStatus.Confirmed.Live)).size)
        assertEquals(emptyList<SportsLiveAlert>(), both(START + 2 * MINUTE, TruthStatus.Confirmed.Live))
        // Back on the one asked is the game's answer for both cards.
        engine.later(card, START + 2 * MINUTE)
        assertEquals(1, kickoffs(both(START + 8 * MINUTE, TruthStatus.Confirmed.Live)).size)
        assertEquals(emptyList<SportsLiveAlert>(), both(START + 9 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `a card asked before its attach keeps the game asked once its prompts merge (review M1)`() {
        val other = item(id = "b", addonId = "b", followed = true, startMs = START + 17 * 60 * MINUTE)
        // Card A asked as Probably (not attached), card B never seen.
        assertEquals(1, kickoffs(step(START + MINUTE, TruthStatus.Probably.Live())).size)
        step(START + 2 * MINUTE, null, game = other)
        // Both attached to one ESPN game now: nothing more.
        val alerts = engine.update(
            START + 3 * MINUTE,
            listOf(
                AlertGame(other, null, true, truth = truth(TruthStatus.Confirmed.Live, game = other)),
                AlertGame(card, null, true, truth = truth(TruthStatus.Confirmed.Live))
            ),
            AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true
        )
        assertEquals(emptyList<SportsLiveAlert>(), alerts)
    }

    @Test
    fun `every ask of a Probably game waits for a stream verified then, re-asks and deferred offers too (review M2)`() {
        step(START + MINUTE, TruthStatus.Confirmed.Live)
        engine.later(card, START + MINUTE)
        // Its feed went quiet: aged to Probably live by the re-ask.
        val again = kickoffs(step(START + 6 * MINUTE, TruthStatus.Probably.Live())).single()
        assertTrue(again.probable && again.again)
        assertTrue(SportsLiveAlerts.holdsFirst(again))
        // A confirmed re-ask shows as it comes, as before.
        assertEquals(false, SportsLiveAlerts.holdsFirst(again.copy(probable = false)))
        assertTrue(SportsLiveAlerts.holdsFirst(again.copy(again = false, deferred = true)))
        assertEquals(false, SportsLiveAlerts.holdsFirst(again.copy(noStreamYet = true)))
    }

    @Test
    fun `a start delayed while the app was away gets no card, never a late Just started (review L3)`() {
        step(START - 10 * MINUTE, TruthStatus.Confirmed.Pre)
        // Away through a 30-minute delay: seen live 31 minutes after the scheduled start.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 31 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `before the profile's list is read the alerts wait, the classic list reads none (review L1)`() {
        assertEquals(null, SportsLiveAlertTruth.read(com.nuvio.tv.core.sportslive.truth.LiveNowLogic.CLASSIC, null, START))
        val unknown = SportsLiveAlertTruth.read(null, null, START)
        assertTrue(unknown != null && unknown.games.isEmpty())
        val firstMoment = SportsLiveAlertTruth.read(com.nuvio.tv.core.sportslive.truth.LiveNowLogic.ESPN_FIRST, null, START)
        assertTrue(firstMoment != null && firstMoment.games.isEmpty())
        val snapshot = TruthSnapshot.warming(START, profileId = 1).copy(games = mapOf(card.streamKey to truth(TruthStatus.Confirmed.Live)))
        assertEquals(snapshot, SportsLiveAlertTruth.read(com.nuvio.tv.core.sportslive.truth.LiveNowLogic.ESPN_FIRST, snapshot, START))
        // A reminded Probably game at cold start: waiting (nothing judged) asks nothing, so no classic card.
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 2 * MINUTE, null))
        assertEquals(1, kickoffs(step(START + 3 * MINUTE, TruthStatus.Probably.Live())).size)
    }

    @Test
    fun `under ESPN-first the scores are polled while a game is judged for alerts, classic as before (review L2)`() {
        val reminded = listOf(item(name = "Lakers @ Celtics", id = "r"))
        assertTrue(SportsLiveAlerts.needsScores(emptyList(), reminded, espnFirst = true))
        assertEquals(false, SportsLiveAlerts.needsScores(emptyList(), reminded, espnFirst = false))
        assertTrue(SportsLiveAlerts.needsScores(listOf(card), emptyList(), espnFirst = false))
        assertEquals(false, SportsLiveAlerts.needsScores(emptyList(), emptyList(), espnFirst = true))
    }

    // Re-asks keep the date: no late "Just started"

    @Test
    fun `Later's re-ask keeps the start, and says LIVE alone once past the window`() {
        step(START + MINUTE, TruthStatus.Confirmed.Live)
        engine.later(card, START + MINUTE)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 5 * MINUTE, TruthStatus.Confirmed.Live))
        val again = kickoffs(step(START + 6 * MINUTE, TruthStatus.Confirmed.Live)).single()
        assertEquals(SportsLiveAlert.Kickoff(card, null, again = true, startedAtMs = START), again)
        assertEquals(KickoffHeader.JUST_STARTED, SportsLiveAlertTruthRules.header(again, START + 6 * MINUTE))
        // The card waited behind another one until 25 minutes in.
        assertEquals(KickoffHeader.LIVE, SportsLiveAlertTruthRules.header(again, START + 25 * MINUTE))
    }

    @Test
    fun `a re-ask waits while the game is not live and is dropped once it is over`() {
        step(START + MINUTE, TruthStatus.Confirmed.Live)
        engine.later(card, START + MINUTE)
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 7 * MINUTE, TruthStatus.Checking(untilMs = START + 8 * MINUTE)))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 8 * MINUTE, TruthStatus.Confirmed.Final))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 9 * MINUTE, TruthStatus.Confirmed.Live))
    }

    @Test
    fun `the deferred offer when a movie is paused 40 minutes in says LIVE, not Just started`() {
        val moviePlays = SportsLiveWatching(playingIds = setOf("movie"), inPlayer = true, streamStartedAtMs = START - 60 * MINUTE)
        val asked = kickoffs(step(START + MINUTE, TruthStatus.Confirmed.Live, watching = moviePlays)).single()
        // The passive card ran its time over the playing movie.
        engine.deferOffer(asked.item)
        val paused = moviePlays.copy(moviePaused = true)
        val offer = kickoffs(step(START + 40 * MINUTE, TruthStatus.Confirmed.Live, watching = paused)).single()
        assertTrue(offer.deferred)
        assertEquals(KickoffHeader.LIVE, SportsLiveAlertTruthRules.header(offer, START + 40 * MINUTE))
    }

    @Test
    fun `a Probably game's re-ask after it graduated is a confirmed card`() {
        step(START + MINUTE, TruthStatus.Probably.Live())
        engine.later(card, START + MINUTE)
        val again = kickoffs(step(START + 6 * MINUTE, TruthStatus.Confirmed.Live)).single()
        assertEquals(false, again.probable)
        assertEquals(START, again.startedAtMs)
    }

    @Test
    fun `a Probably card whose links can't be checked says so, no red and no Stream ready (#533 M3)`() {
        val unchecked = SportsLiveAlert.Kickoff(card, null, probable = true, startedAtMs = START, linksUnchecked = true)
        assertEquals(KickoffHeader.LINKS_UNCHECKED, SportsLiveAlertTruthRules.header(unchecked, START + MINUTE))
        assertEquals(KickoffHeader.LINKS_UNCHECKED, SportsLiveAlertTruthRules.header(unchecked, START + 40 * MINUTE))
        // A confirmed card never carries the mark's header.
        assertEquals(KickoffHeader.JUST_STARTED, SportsLiveAlertTruthRules.header(unchecked.copy(probable = false), START + MINUTE))
    }

    @Test
    fun `a classic kickoff card is undated and says Just started`() {
        assertEquals(KickoffHeader.JUST_STARTED, SportsLiveAlertTruthRules.header(SportsLiveAlert.Kickoff(card, null), START + 90 * MINUTE))
    }

    // Score, full time: only for a game the truth confirms

    @Test
    fun `a score is announced only while the truth confirms that ESPN game`() {
        val probably = truth(TruthStatus.Probably.Live())
        val wrongGame = truth(TruthStatus.Confirmed.Live, event = "other-event")
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 10 * MINUTE, TruthStatus.Probably.Live(), live(0, 0), reminded = false, followed = setOf(ScoreSide.AWAY), truthGame = probably))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 13 * MINUTE, TruthStatus.Probably.Live(), live(0, 2), reminded = false, followed = setOf(ScoreSide.AWAY), truthGame = probably))
        assertEquals(emptyList<SportsLiveAlert>(), step(START + 16 * MINUTE, TruthStatus.Confirmed.Live, live(0, 4), reminded = false, followed = setOf(ScoreSide.AWAY), truthGame = wrongGame))
        // Confirmed as this game: the next score is announced.
        val alerts = step(START + 19 * MINUTE, TruthStatus.Confirmed.Live, live(0, 6), reminded = false, followed = setOf(ScoreSide.AWAY))
        assertEquals(1, alerts.filterIsInstance<SportsLiveAlert.ScoreChange>().size)
    }

    @Test
    fun `a full time is announced for a confirmed final, never for a game the truth does not attach`() {
        step(START + 100 * MINUTE, TruthStatus.Confirmed.Live, live(98, 100), reminded = false, followed = setOf(ScoreSide.AWAY))
        val alerts = step(START + 130 * MINUTE, TruthStatus.Confirmed.Final, final(100, 101), reminded = false, followed = setOf(ScoreSide.AWAY))
        assertEquals(1, alerts.filterIsInstance<SportsLiveAlert.FullTime>().size)

        val other = SportsLiveAlertEngine()
        val unattached = truth(TruthStatus.Probably.Live())
        fun otherStep(at: Long, snapshot: ScoreSnapshot) = other.update(
            at, listOf(AlertGame(card, snapshot, false, setOf(ScoreSide.AWAY), unattached)), AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther, espnFirst = true
        )
        otherStep(START + 100 * MINUTE, live(98, 100))
        assertEquals(emptyList<SportsLiveAlert>(), otherStep(START + 130 * MINUTE, final(100, 101)))
    }

    @Test
    fun `under the classic list a score needs no truth`() {
        fun classic(at: Long, snapshot: ScoreSnapshot) = engine.update(
            at, listOf(AlertGame(card, snapshot, false, setOf(ScoreSide.AWAY))), AlertFixtures.EVERY, ScoresMode.SHOW, watchingOther
        )
        classic(START + 10 * MINUTE, live(0, 0))
        assertEquals(1, classic(START + 13 * MINUTE, live(0, 2)).filterIsInstance<SportsLiveAlert.ScoreChange>().size)
    }

    // The rules and the profile

    @Test
    fun `another profile's snapshot counts as nothing judged yet, the classic list as none`() {
        val snapshot = TruthSnapshot.warming(START, profileId = 1).copy(games = mapOf(card.streamKey to truth(TruthStatus.Confirmed.Live)))
        assertEquals(snapshot, SportsLiveAlertTruth.forProfile(snapshot, 1, START))
        val other = SportsLiveAlertTruth.forProfile(snapshot, 2, START)
        assertEquals(2, other?.profileId)
        assertTrue(other!!.games.isEmpty())
        assertNull(SportsLiveAlertTruth.forProfile(null, 1, START))
    }

    @Test
    fun `the reminded and followed games near their start are judged, whatever their league`() {
        val followed = item(name = "Bulls @ Nets", id = "f", followed = true, startMs = START + 10 * MINUTE)
        val reminded = item(name = "Lakers @ Celtics", id = "r", startMs = START - 10 * MINUTE)
        val neither = item(name = "Heat @ Magic", id = "n", startMs = START)
        val later = item(name = "Suns @ Jazz", id = "l", followed = true, startMs = START + 3 * 60 * MINUTE)
        val judged = SportsLiveAlertScope.gamesToJudge(listOf(followed, reminded, neither, later), { it.id == "r" }, START)
        assertEquals(listOf(reminded, followed), judged)
    }
}
