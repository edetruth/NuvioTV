package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnFixtures
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreFeed
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #1222: the lifecycle replay drives the real repository, so boards that live across polls are measured. */
@OptIn(ExperimentalCoroutinesApi::class)
class BoardLifecycleReplayTest {

    private val nbaFixture = EspnFixtures.events(EspnFixtures.NBA_20261115, EspnLeagueMap.NBA)
    private val pacers = nbaFixture.first { it.eventId == "401909985" } // IND @ PHI, 18:00Z
    private val day = LocalDate.of(2026, 11, 15)
    private val college15 = ScoreFeed(EspnLeagueMap.COLLEGE_BASKETBALL, day)
    private val base = ms("2026-11-15T19:00:00Z")

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun item(name: String, sport: String?, start: String, followed: Boolean = false) = SportsLiveItem(
        meta = MetaPreview(
            id = name, type = ContentType.UNKNOWN, rawType = "sport", name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "a", addonName = "a", addonBaseUrl = "https://example.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = ms(start), sport = sport,
        startHasTimeOfDay = true, teams = SportsLiveTeams.parse(name), followed = followed
    )

    /** A bare "Basketball" card ESPN cannot match (it names a squad ESPN does not): pro board plus the college fallback. */
    private val youth = item("Indiana Pacers U17 at Philadelphia 76ers U17", "Basketball", "2026-11-15T18:00:00Z")

    /** Followed live games on later days: they claim every slot of the feed budget but one before the youth card's boards. */
    private val fillers = (1 until LiveScoresRepository.MAX_FEEDS).map { n ->
        item("Team$n A vs Team$n B", "NBA", "${LocalDate.of(2026, 11, 17).plusDays(n.toLong())}T18:00:00Z", followed = true)
    }

    private fun nba(state: ScoreState) = nbaFixture.map { it.copy(state = state, isFinal = state == ScoreState.POST) }

    /** The youth game as the college board lists it, in play: the same two sides, squad aside. */
    private val youthInPlay: ScoreSnapshot = pacers.copy(eventId = "c-1", league = EspnLeagueMap.COLLEGE_BASKETBALL, state = ScoreState.IN, isFinal = false)

    private fun answers(college: List<ScoreSnapshot>): (ScoreFeed) -> ScoreboardResult? = { feed ->
        when {
            feed.league == EspnLeagueMap.NBA -> ScoreboardResult(nba(ScoreState.PRE))
            feed == college15 -> ScoreboardResult(college)
            else -> ScoreboardResult(emptyList())
        }
    }

    /**
     * B1 (#984 r5 review): the youth card is confirmed unmatched; the budget fills, so its college fallback board is no
     * longer asked; then its game goes in play on that board. Returns the replay and the boards asked after the fill.
     */
    private fun TestScope.evictedFallback(endable: (LiveScoresRepository) -> Set<String>): Pair<BoardLifecycleReplay, List<ScoreFeed>> {
        val replay = BoardLifecycleReplay(this, base, ZoneOffset.UTC, endable)
        replay.step(BoardLifecycleReplay.Step(base, listOf(youth), answers(emptyList()), nba(ScoreState.PRE)))
        assertTrue("precondition: its college board was asked", college15 in replay.asked)
        assertTrue("precondition: confirmed unmatched", youth.streamKey in replay.repository.unmatched.value)
        replay.step(BoardLifecycleReplay.Step(base + 2 * 60_000L, fillers + youth, answers(emptyList()), nba(ScoreState.PRE)))
        val fill = replay.asked.size
        replay.step(
            BoardLifecycleReplay.Step(base + 32 * 60_000L, fillers + youth, answers(listOf(youthInPlay)), nba(ScoreState.PRE) + youthInPlay)
        )
        val after = replay.asked.subList(fill, replay.asked.size).toList()
        assertTrue("after the fill: still unmatched", youth.streamKey in replay.repository.unmatched.value)
        replay.close()
        return replay to after
    }

    @Test
    fun `#1222 the replay sees a fallback board the budget evicted, which a per-step gate cannot`() = runTest(timeout = 60.seconds) {
        // No hold at all (every confirmed unmatched card endable, the r1 rule): the replay must count the wrong end.
        val (replay, after) = evictedFallback { repo -> repo.unmatched.value }
        assertTrue("the college board is no longer asked after the fill", college15 !in after)
        val counts = replay.tally.getValue(youth.streamKey)
        assertEquals(1, counts.wronglyEnded)
        assertEquals(0, counts.rightEnded)
    }

    @Test
    fun `#1222 a card endable and then held while tracked counts a move, a held final counts lost, an untracked step neither`() = runTest(timeout = 60.seconds) {
        val script = ArrayDeque(listOf(setOf(youth.streamKey), emptySet(), emptySet(), emptySet()))
        val replay = BoardLifecycleReplay(this, base, ZoneOffset.UTC, { script.removeFirst() })
        val over: (ScoreFeed) -> ScoreboardResult? = { feed ->
            if (feed.league == EspnLeagueMap.NBA) ScoreboardResult(nba(ScoreState.POST)) else ScoreboardResult(emptyList())
        }
        val truth = nba(ScoreState.POST)
        replay.step(BoardLifecycleReplay.Step(base, listOf(youth), over, truth))
        assertTrue("precondition: confirmed unmatched", youth.streamKey in replay.repository.unmatched.value)
        val counts = replay.tally.getValue(youth.streamKey)
        assertEquals("ended right", 1, counts.rightEnded)
        // Held on the next step while still tracked: a move back, and a right end lost.
        replay.step(BoardLifecycleReplay.Step(base + 2 * 60_000L, listOf(youth), over, truth))
        assertEquals(1, counts.moved)
        assertEquals(1, counts.lost)
        // Not tracked: not counted.
        replay.step(BoardLifecycleReplay.Step(base + 4 * 60_000L, emptyList(), over, truth))
        assertEquals(1, counts.lost)
        // Tracked again and still held: lost again, but no move (it was not endable on the screen before).
        replay.step(BoardLifecycleReplay.Step(base + 6 * 60_000L, listOf(youth), over, truth))
        assertEquals(1, counts.moved)
        assertEquals(2, counts.lost)
        assertEquals(0, counts.wronglyEnded)
        replay.close()
    }

    private val pro = item("Indiana Pacers at Philadelphia 76ers", "NBA", "2026-11-15T18:00:00Z")

    private fun nbaOnly(state: ScoreState): (ScoreFeed) -> ScoreboardResult? = { feed ->
        ScoreboardResult(if (feed.league == EspnLeagueMap.NBA) nba(state) else emptyList())
    }

    /**
     * Base (feature before #1219): a listed live game ESPN has not placed draws red LIVE, the bug #1219 fixes; with the
     * one-label rule (`ScoreboardRow.redLive`) it never does. The expectation follows the build under test.
     */
    @Test
    fun `#1287 label hook counts a red row with no ESPN game in play`() = runTest(timeout = 60.seconds) {
        val replay = BoardLifecycleReplay(this, base, ZoneOffset.UTC, { emptySet() })
        val truth = nba(ScoreState.PRE)
        replay.step(BoardLifecycleReplay.Step(base, listOf(youth), answers(emptyList()), truth))
        replay.step(BoardLifecycleReplay.Step(base + 2 * 60_000L, listOf(youth), answers(emptyList()), truth))
        assertTrue("precondition: confirmed unmatched", youth.streamKey in replay.repository.unmatched.value)
        assertEquals(2, replay.labels.rowSteps)
        if (BoardLifecycleReplay.readsRedLive) {
            assertEquals(replay.labels.toString(), 0, replay.labels.redWithoutEspn)
        } else {
            println("#1287 BASE red without ESPN: ${replay.labels} keys=${replay.labels.redKeys.size}")
            assertEquals(replay.labels.toString(), -1, replay.labels.redWithoutEspn)
            assertEquals(setOf(youth.streamKey), replay.labels.redKeys)
        }
        replay.close()
    }

    @Test
    fun `#1287 label hook never counts a red row whose game ESPN has in play, and counts a move when it goes in play`() = runTest(timeout = 60.seconds) {
        val replay = BoardLifecycleReplay(this, base, ZoneOffset.UTC, { emptySet() })
        replay.step(BoardLifecycleReplay.Step(base, listOf(pro), nbaOnly(ScoreState.PRE), nba(ScoreState.PRE)))
        assertEquals("not started on the feed: nothing red yet", 0, replay.labels.red)
        replay.step(BoardLifecycleReplay.Step(base + 2 * 60_000L, listOf(pro), nbaOnly(ScoreState.IN), nba(ScoreState.IN)))
        assertTrue("it drew red with ESPN IN: ${replay.labels}", replay.labels.red >= 1)
        assertEquals(replay.labels.toString(), 0, replay.labels.redWithoutEspn)
        assertTrue("its label moved when it went in play: ${replay.labels}", replay.labels.moves >= 1)
        replay.close()
    }
}
