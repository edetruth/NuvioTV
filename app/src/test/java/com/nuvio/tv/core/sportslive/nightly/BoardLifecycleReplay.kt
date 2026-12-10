package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreFeed
import com.nuvio.tv.core.sportslive.scores.ScoreProvider
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.core.sportslive.scores.ScoreboardResult
import com.nuvio.tv.core.sportslive.scores.WatchingNow
import com.nuvio.tv.domain.model.SportsLiveItem
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

/**
 * #1222: replays a timeline through ONE real [LiveScoresRepository], so a board's life across polls (new on its first
 * cycle, revived on a re-track, evicted by the feed budget, a fallback board dropped, a board that fails or does not
 * answer) is the product's own, not a copy of its rules. Each [step] tracks the step's live cards on the section and
 * reads which cards the Finished line may end ([endable], injected: the rule under test), then tallies each card
 * against [Step.truth], every ESPN game at that time whether the repository asked its board or not.
 *
 * Use inside `runTest` (virtual time; the repository runs in its backgroundScope). A step is read [settleMs] after
 * it starts; the time between steps runs on the previous step's answers. Steps must be at least [settleMs] apart.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class BoardLifecycleReplay(
    private val scope: TestScope,
    private val startMs: Long,
    zone: ZoneId,
    private val endable: (LiveScoresRepository) -> Set<String>,
    private val settleMs: Long = 60_000L
) {
    /**
     * One capture. [answer] is what ESPN gives for a board at this time: a result, [ScoreboardResult.FAILED], or null
     * for a board that does not answer (the request hangs).
     */
    class Step(
        val atMs: Long,
        val cards: List<SportsLiveItem>,
        val answer: (ScoreFeed) -> ScoreboardResult?,
        val truth: List<ScoreSnapshot>
    )

    /**
     * Per card key, in steps: [wronglyEnded] endable while a like-named ESPN game is in play; [rightEnded] endable while
     * it is final; [lost] confirmed unmatched with a like-named final game, not endable (a right end held back);
     * [moved] endable, then not endable on the next step it is tracked (a status going backwards, #1224).
     */
    class CardTally {
        var wronglyEnded = 0
        var rightEnded = 0
        var lost = 0
        var moved = 0
        override fun toString() = "wrong=$wronglyEnded right=$rightEnded lost=$lost moved=$moved"
    }

    private var current: Step? = null

    /** Every board the repository asked, in order. */
    val asked = ArrayList<ScoreFeed>()

    val tally = LinkedHashMap<String, CardTally>()
    private var endableBefore: Set<String> = emptySet()

    private val provider = object : ScoreProvider {
        override suspend fun scoreboard(league: EspnLeague, date: LocalDate): ScoreboardResult {
            val feed = ScoreFeed(league, date)
            asked += feed
            return current?.answer?.invoke(feed) ?: awaitCancellation()
        }
    }

    private val clock = { startMs + scope.testScheduler.currentTime }

    val repository = LiveScoresRepository(
        provider = provider, settings = MutableStateFlow(ScoreSettings()), scope = scope.backgroundScope,
        now = clock, zone = { zone }, jitter = { 0L }, io = EmptyCoroutineContext, health = EspnFeedHealth(clock),
        watching = WatchingNow(), espnStarts = SportsLiveEspnStarts()
    )

    init {
        scope.backgroundScope.launch { repository.scores.collect {} }
    }

    /** Runs [step] and returns the endable set read for it. */
    fun step(step: Step): Set<String> {
        val gap = step.atMs - clock()
        require(gap >= 0) { "steps go forward: ${step.atMs} is before ${clock()}" }
        scope.advanceTimeBy(gap)
        scope.runCurrent()
        current = step
        repository.track(LiveScoresRepository.SCREEN_SECTION, step.cards)
        scope.runCurrent()
        scope.advanceTimeBy(settleMs)
        scope.runCurrent()
        val now = endable(repository)
        val unmatched = repository.unmatched.value
        for (card in step.cards) {
            if (card.isChannel) continue
            val key = card.streamKey
            val counts = tally.getOrPut(key) { CardTally() }
            val state = likeNamed(card.meta.name, step.truth)
            val ends = key in now
            if (ends && state == ScoreState.IN) counts.wronglyEnded++
            if (ends && state == ScoreState.POST) counts.rightEnded++
            if (!ends && state == ScoreState.POST && key in unmatched) counts.lost++
            if (!ends && key in endableBefore) counts.moved++
        }
        endableBefore = now.filterTo(HashSet()) { key -> step.cards.any { it.streamKey == key } }
        return now
    }

    /** Stops tracking, so no poller outlives the test. */
    fun close() {
        repository.untrack(LiveScoresRepository.SCREEN_SECTION)
        scope.runCurrent()
    }

    companion object {
        private val BREAK = Regex("[^a-z0-9]+")

        fun words(text: String): Set<String> = text.lowercase().split(BREAK).filterTo(HashSet()) { it.length > 2 }

        /** The loose yardstick of the #984 replays: the first word of the side's name is in the title. Outside the matcher. */
        fun named(team: ScoreTeam, title: Set<String>): Boolean =
            team.displayName.orEmpty().lowercase().split(BREAK).firstOrNull { it.length > 2 } in title

        /** IN if any like-named game in [truth] is in play, else POST if one is final, else null. */
        fun likeNamed(title: String, truth: List<ScoreSnapshot>): ScoreState? {
            val words = words(title)
            val games = truth.filter { named(it.home, words) && named(it.away, words) }
            return when {
                games.any { it.state == ScoreState.IN } -> ScoreState.IN
                games.any { it.state == ScoreState.POST } -> ScoreState.POST
                else -> null
            }
        }

        /**
         * The repository's published Finished-line set (`finishedEndable`, #984 r2-r5 on l37-984), or null on a tip
         * without one. Only for the reference proof; G1's per-card rule is passed as [endable] directly.
         */
        @Suppress("UNCHECKED_CAST")
        fun publishedEndable(repo: LiveScoresRepository): Set<String>? =
            repo.javaClass.methods.firstOrNull { it.name == "getFinishedEndable" && it.parameterCount == 0 }
                ?.let { (it.invoke(repo) as StateFlow<Set<String>>).value }

        /**
         * A feed-lab step as a [Step]: an ANSWERED board gives its league's games of that ESPN day, a FAILING or PAUSED
         * one fails, a WAITING one does not answer; every board fails while the spine is DOWN.
         */
        fun stepOf(
            step: NightlySeriesFormat.Step,
            cards: List<SportsLiveItem>,
            snapshot: (NightlySeriesFormat.Event) -> ScoreSnapshot = NightlySeriesFormat::snapshot
        ): Step {
            val truth = step.events.map(snapshot)
            val byId = step.events.zip(truth)
            return Step(step.atMs, cards, { feed ->
                when (if (step.spine == "DOWN") "FAILING" else step.feeds[feed.league.path] ?: step.feedDefault) {
                    "ANSWERED" -> ScoreboardResult(byId.filter { (event, _) ->
                        event.league.path == feed.league.path && event.startMs != null && EspnDay.of(event.startMs) == feed.date
                    }.map { it.second })
                    "WAITING" -> null
                    else -> ScoreboardResult.FAILED
                }
            }, truth)
        }
    }
}
