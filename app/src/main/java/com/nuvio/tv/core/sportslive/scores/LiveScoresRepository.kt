package com.nuvio.tv.core.sportslive.scores

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.sportslive.SportsLiveAppForeground
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveEspnStarts
import com.nuvio.tv.core.sportslive.SportsLiveSourceClock
import com.nuvio.tv.core.sportslive.SportsLiveSourceReliability
import com.nuvio.tv.core.sportslive.SportsLiveNations
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveUnconfirmedCards
import com.nuvio.tv.core.sportslive.SportsLiveToastKind
import com.nuvio.tv.core.sportslive.SportsLiveToasts
import com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents
import com.nuvio.tv.core.sportslive.SportsLiveWomenGames
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random

/**
 * Live and final scores for the cards on screen, keyed by card key (a merged card's PRIMARY
 * [SportsLiveItem.streamKey]; its alternates share that score).
 *
 * - Each surface calls [track] with its own screen id and the cards it shows, and collects [scores].
 *   The repository polls the union of every surface's cards, so Home and the section never replace
 *   each other's set. Nothing is fetched while
 *   no one collects [scores] (collect it with the lifecycle, e.g. `collectAsStateWithLifecycle`), or
 *   while the Scores setting is Off, but the start of games an addon lists live ([checkSchedules], never a score).
 * - Cards are routed to ESPN feeds by [EspnLeagueMap] and grouped by (league, date): one poller per
 *   feed, shared by all its cards, at the [ScoreCadence] rules, with in-flight requests coalesced.
 * - The [ScoreDelay] is applied here, once, so every surface gets the delayed view.
 * - Failure-silent: a feed failing three times in a row is paused and its scores hidden until a success.
 * - Scope (#66): every tracked card on screen, whatever My sports says; My sports only orders the
 *   feed budget. At most [MAX_FEEDS] feeds poll at once (in parallel): followed teams' live games claim
 *   theirs first, then every other live game (My sports first), then games not live yet (followed teams', then
 *   My sports): a game later in the week never takes a live game's score (live.23 RC). A card routed by a
 *   bare "Basketball" / "Football" that its pro feed does not list also tries the college feed ([EspnLeagueMap.collegeFallbackFor]), only while
 *   it is tracked.
 * - Logos (#66): each matched side's logo is learned into [logos] (kept in app storage) so cards draw
 *   it on the next launch before any feed answers, and tracked games' logos are prefetched.
 * - Warm start (#66): a feed's first fetch after a restart is preceded by the provider's copy of it
 *   from the last two minutes, if any ([ScoreProvider.recentScoreboard]); the network fetch follows at once.
 *   live.23: when scores are first collected (Home's first show), today's feeds of followed teams' leagues and
 *   My sports are fetched before any card asks ([prewarmFeeds]); and the scores last shown are kept on disk
 *   ([KeptScores]), drawn on a reopen until each card's own feed answers, at most one poll ([ScoreCadence.LIVE_MS]).
 *   So is a card's last score when its screen stops tracking it (the player's guide closing): a reopen draws it
 *   at once until the feed answers again ([keptLocked]).
 * - Logo directory (#82): while Scores is not Off and someone collects [scores], the team lists of the
 *   leagues on screen, in My sports and of followed teams are fetched in the background, one league at a
 *   time after a short wait, at most weekly ([TeamDirectorySync]); never on the poll path or under its lock.
 * - Health (#70): after a failed fetch, if every ESPN feed in use has failed for 10 minutes while the
 *   section or the player panel is tracked, [notifyOutage] is called, once per app session.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LiveScoresRepository internal constructor(
    private val provider: ScoreProvider,
    /** The active profile's score settings. */
    val settings: Flow<ScoreSettings>,
    private val scope: CoroutineScope,
    /** My sports (#55) with followed teams' sports added: which games claim the feed budget first. */
    private val mySports: Flow<MySports> = flowOf(MySports.DEFAULT),
    private val now: () -> Long,
    private val zone: () -> ZoneId,
    private val jitter: () -> Long,
    /** Team logos learned from matches (#66). */
    val logos: TeamLogoBook = TeamLogoBook(),
    /** Where [logos] is kept; null: memory only. */
    private val logoFile: TeamLogoFile? = null,
    /** Loads logo URLs into the image disk cache. */
    private val prefetch: (List<String>) -> Unit = {},
    /** Where the logo file is read and written. */
    private val io: CoroutineContext = Dispatchers.IO,
    /** ESPN feed health (#70): read for the outage toast and "Retry now". */
    private val health: EspnFeedHealth = EspnFeedHealth(now),
    /** Shows the one-time "Live scores aren't available right now" toast. */
    private val notifyOutage: () -> Unit = {},
    /** Where the logo directory's lists are kept (#82); null: memory only. */
    directoryStore: TeamDirectoryStore? = null,
    /** Followed teams' ESPN leagues ("soccer/eng.1"): their lists are kept too (#82). */
    private val followedLeagues: Flow<List<EspnLeague>> = flowOf(emptyList()),
    /** Spoiler protection (#151): every score served is stamped with it ([SpoilerProtection.stamp]). */
    protectionSource: Flow<SpoilerProtection> = flowOf(SpoilerProtection()),
    /** What plays now (live.20 Q18, #85): its games are served masked, the others delayed ([ScoreWatch]). */
    private val watching: WatchingNow = WatchingNow(),
    /** Each stream source's "Scores ahead? +15 s" seconds, by addon id. */
    private val nudges: Flow<Map<String, Int>> = flowOf(emptyMap()),
    /** Where ESPN's start goes for a game an addon lists live that ESPN schedules later (live.20, a wrong LIVE). */
    private val espnStarts: SportsLiveEspnStarts = SportsLiveEspnStarts.shared,
    /** Where the scores last shown are kept (live.23, [KeptScores]); null: not kept. */
    private val keptFile: TeamLogoFile? = null,
    /** Fetch followed teams' and My sports' feeds when scores are first collected (live.23, [prewarmFeeds]). */
    private val prewarm: Boolean = false,
    /** The active profile's id: kept scores belong to it, and its spoiler settings are read again on a switch (live.23). */
    private val profile: Flow<Int?> = flowOf(null),
    /** Where live listings ESPN has no game for go (live.27, [SportsLiveOtherStreams]): team channels, replays, passes. */
    private val noEspnGames: SportsLiveNoEspnGames = SportsLiveNoEspnGames.shared,
    /** #683: where each match's listed start against ESPN's goes, to learn a source's clock offset. */
    private val sourceClock: SportsLiveSourceClock = SportsLiveSourceClock.shared,
    /** #867: where an unmatched untimed card's ESPN kickoff goes, for its cap clock only ([SportsLiveUnconfirmedCards.noteStarted]). */
    private val unconfirmed: SportsLiveUnconfirmedCards = SportsLiveUnconfirmedCards.shared,
    /**
     * #1209: how long the tracked cards keep being polled after the last screen stops collecting [scores] (and an
     * untracked screen's cards stay tracked), so a return from Game Details or the like finds fresh scores; 0: stop at once.
     */
    private val returnGraceMs: Long = 0L,
    /** #1209: the app has a started activity; going to the background ends the grace at once. */
    private val foreground: StateFlow<Boolean> = MutableStateFlow(true),
    /**
     * #1178: the first poll of an app session (the warm start and every feed) waits this long after scores were first
     * collected, so Home's own start-up is not shared with ESPN requests (pattern: Nuvio One's AppSettled, 35 s). It does not
     * wait once any screen but Home tracks cards (Sports & Live, the alerts' own tracking, the player): they poll at once.
     * 0: no wait.
     */
    private val settleMs: Long = 0L,
    /**
     * #1176: a small heap or a nearly full one ([MemoryBudget.optionalWorkOneAtATime]): optional work (the warm start,
     * Upcoming's feeds ahead, logo prefetch) goes one league at a time. Read when the work starts, never stored. The
     * pollers of tracked cards are not optional work and never wait on it.
     */
    private val optionalWorkOneAtATime: () -> Boolean = { false }
) : LiveScoreTracking {
    @Inject
    constructor(
        provider: ScoreProvider,
        prefs: SportsLivePreferencesDataStore,
        @ApplicationContext context: Context,
        health: EspnFeedHealth,
        profiles: ProfileManager
    ) : this(
        provider = provider,
        settings = prefs.scoreSettings,
        mySports = combine(prefs.mySports, prefs.followedTeams) { sports, followed -> sports.withFollowed(followed) },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        now = System::currentTimeMillis,
        zone = ZoneId::systemDefault,
        jitter = { Random.nextLong(-ScoreCadence.JITTER_MS, ScoreCadence.JITTER_MS + 1) },
        logos = TeamLogoBook.shared,
        logoFile = TeamLogoFile(File(context.filesDir, "sportslive/team_logos.tsv")),
        prefetch = { urls -> TeamLogoPrefetch.enqueue(context, urls) },
        health = health,
        notifyOutage = {
            SportsLiveToasts.show(
                SportsLiveToastKind.PROBLEM,
                context.getString(R.string.sports_live_scores_outage_toast),
                context.getString(R.string.sports_live_scores_outage_line)
            )
        },
        directoryStore = TeamDirectoryStore(File(context.filesDir, "sportslive/team_directory")),
        followedLeagues = prefs.followedTeams.map { teams -> teams.mapNotNull { leagueOfPath(it.league) } },
        protectionSource = prefs.spoilerProtection,
        watching = WatchingNow.shared,
        nudges = prefs.scoreNudges,
        keptFile = TeamLogoFile(File(context.filesDir, "sportslive/last_scores.json")),
        prewarm = true,
        profile = profiles.activeProfileId,
        returnGraceMs = RETURN_GRACE_MS,
        foreground = SportsLiveAppForeground.started,
        settleMs = SETTLE_MS,
        optionalWorkOneAtATime = { MemoryBudget.optionalWorkOneAtATime() }
    )

    /** What the settings screen and surfaces read: Show / Hide until focused / Off. */
    val mode: Flow<ScoresMode> = settings.map { it.mode }.distinctUntilChanged()

    private val output = MutableStateFlow<Map<String, ScoreSnapshot>>(emptyMap())

    /**
     * Delayed scores of the tracked cards that matched a game, by card key. Empty when Scores is Off. Each is
     * stamped [ScoreSnapshot.spoilerProtected] (#151), so every surface hides a protected game's score.
     */
    val scores: StateFlow<Map<String, ScoreSnapshot>> = output.asStateFlow()

    private val watchedOutput = MutableStateFlow<Map<String, ScoreSnapshot>>(emptyMap())

    /**
     * The games being watched (Q18) as [scores] would serve them unmasked: their delayed score and clock, by card key,
     * stamped as [scores] are. Only for the in-player guide's Now playing (#213), drawn beside the picture; every other
     * surface keeps [scores]' masked reading.
     */
    val watchedScores: StateFlow<Map<String, ScoreSnapshot>> = watchedOutput.asStateFlow()

    /**
     * #1049: whether [eventId] is being watched while the viewer is behind live ([ScoreWatch.behindOnWatched]), for its Game
     * page. From the playing cards' last match ([watchedLocked]'s source), never [watchedScores]: those are dropped while no
     * screen collects [scores] (the mini player under the Game page).
     */
    fun behindWatched(eventId: String): Flow<Boolean> =
        combine(watching.state, lastMatched) { sessions, matched -> ScoreWatch.behindOnWatched(sessions.values, matched, eventId) }
            .distinctUntilChanged()

    private val holdOutput = MutableStateFlow<Long?>(null)

    /**
     * How long every score is held back now for the stream playing ([ScoreWatch.delayMs], TV report #14: the guide's
     * scores trail ESPN by this on purpose, and say so); null while nothing plays, under Real time or Scores Off.
     */
    val scoreHoldMs: StateFlow<Long?> = holdOutput.asStateFlow()

    private val protectionState = MutableStateFlow(SpoilerProtection())

    /** The active profile's spoiler protection (#151), as the scores were last stamped with it. */
    val protection: StateFlow<SpoilerProtection> = protectionState.asStateFlow()

    private val unmatchedOutput = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Card keys confirmed to get no score (#60): every feed they route to has answered afresh (never a stale or
     * paused feed, live.23 review H1, nor a card asked on part of its feeds, M4) without their game (its college feed too, for a bare "Basketball" / "Football" card). Remembered
     * while the card is not tracked; a card that later matches leaves it. Only these cards (and cards
     * no feed covers, or every card while Scores is Off) may be estimated as ended.
     */
    val unmatched: StateFlow<Set<String>> = unmatchedOutput.asStateFlow()

    private val awaitingOutput = MutableStateFlow<Set<String>>(emptySet())

    /**
     * live.29 #596 (fix-check F1): card keys with no match yet whose own feeds are all being asked this round (within the
     * budget, none failing or paused): an answer for them can still come. A card outside it and without a match or an
     * [unmatched] verdict gets no answer now (over the budget, its board failing or paused, or not tracked at all).
     */
    val awaiting: StateFlow<Set<String>> = awaitingOutput.asStateFlow()

    private val attachmentsOutput = MutableStateFlow<Map<String, SpineAttachment>>(emptyMap())

    /**
     * live.29 (F1, the one attach): the ESPN game each card [scores] serves is on, by card key (the score chip's game; a
     * kept score on a re-open too, review S4). Empty while [scores] is empty for the profile (Scores Off, no one collecting, before its
     * spoiler settings are read). Read-only: nothing here changes what is polled or served.
     */
    val attachments: StateFlow<Map<String, SpineAttachment>> = attachmentsOutput.asStateFlow()

    private val spineOutput = MutableStateFlow<Map<String, SpineStatus>>(emptyMap())

    /**
     * live.29 (F2): each served card's game status by card key, read from [scores] after the delay, the watch mask and
     * the spoiler stamp ([SportsLiveSpineView.project]); a score-only change emits nothing. Fetched only while someone
     * collects [scores].
     */
    val spineStatus: StateFlow<Map<String, SpineStatus>> = spineOutput.asStateFlow()

    private val spineProfileOutput = MutableStateFlow<Int?>(null)

    /**
     * live.29 step 5 (#532 review F5): the profile [spineStatus], [attachments] and [unmatched] belong to: set once they
     * were cleared for it on a profile switch. The truth hub reads nothing while it names another profile.
     */
    val spineProfile: StateFlow<Int?> = spineProfileOutput.asStateFlow()

    private val spineFeedsVersionOutput = MutableStateFlow(0L)

    /**
     * live.29 step 5 (#532 review F11): bumped after each fetch's answer or failure is recorded ([spineFeeds] reads it
     * then), so the truth hub reads a board's new condition, not the one before.
     */
    val spineFeedsVersion: StateFlow<Long> = spineFeedsVersionOutput.asStateFlow()

    private val pollingOutput = MutableStateFlow(false)

    /** #1209: untracked screens whose cards stay tracked for the grace ([untrack]); written under [trackedCards]. */
    private val lingering = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /**
     * live.29 step 5 (#532 review F1): someone collects [scores], so the tracked cards' boards are polled. While false
     * (the player over every screen) a game that stops being served is not answered, not silent.
     */
    val polling: StateFlow<Boolean> = pollingOutput.asStateFlow()

    /**
     * #462: ESPN is known unreachable for [item]: every league it routes to has its latest scoreboard request failed
     * ([EspnFeedHealth.failingLeagues]). Live now, Home and the panel then skip the "not LIVE until ESPN answers" wait for
     * it (an answer is not coming); the wait comes back once a request of its league answers.
     */
    fun espnUnreachable(item: SportsLiveItem): Boolean {
        val failing = health.failingLeagues()
        if (failing.isEmpty()) return false
        val leagues = CoveredLeagues.of(item, logos.directory, compute = false)
        return leagues.isNotEmpty() && leagues.all { it in failing }
    }

    private val logosLoadedFlow = MutableStateFlow(logoFile == null)

    /**
     * True once the kept logo map has been read into [logos] (at once with no file): the player panel
     * waits for it, so its rows never draw letters for teams known from an earlier run (I3).
     */
    val logosLoaded: StateFlow<Boolean> = logosLoadedFlow.asStateFlow()

    /** A card waiting for its college fallback until every card's own feeds are budgeted. */
    private class Deferral(val entry: TrackedCard, val dates: List<LocalDate>, val cardFeeds: List<ScoreFeed>, val fallback: EspnLeague)

    private class TrackedCard(
        val card: ScoreCard,
        val leagues: List<EspnLeague>,
        val followed: Boolean,
        /** An addon lists the game live (not a channel): it claims the feed budget before any game not live yet. */
        val live: Boolean,
        /** The college feed to try when [leagues] answer without the game (#66); null for most cards. */
        val fallback: EspnLeague?,
        /** A tennis card (#160): matched by surname on its tour's live copy ([TennisMatcher]). */
        val tennis: Boolean = false,
        /**
         * The source keys of a game its addon lists live (not a channel), else empty: when ESPN schedules its game
         * later, they go to [espnStarts] (live.20).
         */
        val liveKeys: List<String> = emptyList(),
        /**
         * A two-team card that names no sport and no feed covers (#206: "Troyes vs Le Havre", untagged): matched, both
         * sides STRONG, only on the feeds other cards already poll, so it never asks for a feed of its own.
         */
        val piggyback: Boolean = false,
        /** A [piggyback] card's ESPN sports when a source names one no feed covers; null: told by its teams. */
        val piggybackSports: Set<String>? = null,
        /**
         * #659: a [piggyback] card no source names any sport on ([namesNoSport]) and not two nations: the only kind the
         * pair's game hours after its listed start may be matched to ([slippedMatch]).
         */
        val slips: Boolean = false,
        /**
         * The college feed that is one of a generic card's own feeds (live.24, TV report #18): a card whose only sport is
         * "American Football", or a "Basketball" card whose two teams the loaded lists name as schools. Its games are
         * matched with both sides STRONG, the pro feed's as usual. Also a card on its college or women's fallback alone, every
         * routed league vetoed (#629; a women's league only for its game near the card's start). Null for every other card.
         */
        val strictLeague: EspnLeague? = null,
        /** #683: the card's sources with a timed listing of their own: each match is a sample of their clocks ([sourceClock]). */
        val listings: List<SportsLiveSourceClock.Listing> = emptyList(),
        /** #867: a live card's sources as the cap rule keys them ([SportsLiveUnconfirmedCards.keyOf]). */
        val capKeys: List<String> = emptyList()
    )

    private class FeedState {
        var events: List<ScoreSnapshot> = emptyList()
        var fetched = false
        var lastAttemptAt: Long? = null
        /** When the last successful fetch landed. */
        var lastSuccessAt: Long? = null
        /** The polling interval last worked out for the feed; null once it stopped (all final, past day). */
        var intervalMs: Long? = null
        var jitterMs = 0L
        var failures = 0
        var retryAfterMs: Long? = null
        /** When no card needed it any more; it is kept a while so a re-track waits out its interval. */
        var retiredAt: Long? = null
        /** The warm-start copy was looked for (once per feed state). */
        var warmTried = false
        val paused: Boolean get() = failures >= ScoreCadence.PAUSE_AFTER_FAILURES
    }

    /** Each surface's tracked cards, by screen id; the pollers serve their union. */
    private val tracked = MutableStateFlow<Map<String, List<TrackedCard>>>(emptyMap())

    /** live.29 spine: the leagues the truth hub demands ([demandSpine]); empty under the classic Live Now. */
    private val spineLeagues = MutableStateFlow<List<SpineLeague>>(emptyList())

    /** The ESPN yesterday each spine league's board last answered for (#491): asked once per ESPN day. Guarded by [lock]. */
    private val spineYesterdayAsked = HashMap<EspnLeague, LocalDate>()

    // Guarded by [lock].
    private val lock = Mutex()
    private val feeds = HashMap<ScoreFeed, FeedState>()
    private val pollers = HashMap<ScoreFeed, Job>()
    private val inFlight = HashMap<ScoreFeed, Deferred<ScoreboardResult>>()
    /**
     * Failures (and ESPN's Retry-After) of feeds fetched before any poller had them ([prewarmFeeds]), by feed: the feed's
     * state starts from it, so its poller waits out the backoff instead of asking again at once (L7, live.23 review).
     */
    private val earlyFailures = HashMap<ScoreFeed, ScoreboardResult>()
    private val earlyFailureAt = HashMap<ScoreFeed, Long>()
    /** A soccer/all card's own league, learned from its match, polled instead next time (by card key). */
    private val remembered = HashMap<String, EspnLeague>()
    /** #646: event id → when a fetched feed first served it final ([LiveFinal]). Guarded by [lock]. */
    private val finalsSeen = HashMap<String, LiveFinal>()
    /** #646: event id → when a fetched feed last served it not final. Guarded by [lock]. */
    private val unfinishedSeen = HashMap<String, Long>()
    private var raw: Map<String, ScoreSnapshot> = emptyMap()
    /**
     * #1020: the cards last matched, and those still playing, as [raw] had them. Unlike [raw] it stays when no screen
     * collects [scores], so [withheldResults] keeps holding a game being watched (the mini player under a Game page).
     * Read for the hold only, never served. Guarded by [lock].
     */
    private val lastMatched = MutableStateFlow<Map<String, ScoreSnapshot>>(emptyMap())
    /** The keys of [raw] matched as piggyback cards (#206), for [attachments]. */
    private var piggybackKeys: Set<String> = emptySet()

    /**
     * #749 B4/B6: this pass's sole-meeting matches ([soleMeetingNear]), by card key, with the boards each rests on
     * ([ScoreMatcher.soleBoards]): those stay polled, and such a match is kept nowhere beyond this pass. Guarded by [lock].
     */
    private val soleBoards = HashMap<String, List<ScoreFeed>>()

    /**
     * #1228: the source keys a sole-meeting or no-sport near match recorded on its ESPN game ([SportsLiveMatchedEvents]), so
     * copies of one game are one row; forgotten on the first pass that gives the card no match (fail closed). Guarded by [lock].
     */
    private val soleRecorded = HashSet<String>()
    /** The profile's Score delay, and Real-time scores (Q18): the delay while no video plays. */
    private var settingDelayMs = 0L
    private var realTime = false
    /**
     * The players playing now (Q18, #85): masked games, the delay while video plays. Read from [watching] at each decision
     * (#1031 B): a copy made by a collector lags a player that just started.
     */
    private val playing: Collection<WatchingNow.Session> get() = watching.state.value.values
    /** The sources' nudges (Q18, #85). */
    private var nudgeSeconds: Map<String, Int> = emptyMap()
    private var sports: MySports = MySports.DEFAULT
    /** Logo URLs already handed to [prefetch]. */
    private val prefetched = HashSet<String>()
    private var logoWrite: Job? = null
    /** See [unmatched]. */
    private val unmatchedKeys = HashSet<String>()
    private val matcher = ScoreMatcher(zone)
    /** For the college fallback: both sides must match STRONG (a plain card's sport is only a guess). */
    private val strictMatcher = ScoreMatcher(zone, minScore = ScoreMatcher.BOTH_STRONG)
    /**
     * Card key to (the college fetch last counted, consecutive college fetches without the game): after
     * [COLLEGE_MAX_MISSES] the card's college feed is dropped until the tracked cards change.
     */
    private val collegeMisses = HashMap<String, Pair<Long, Int>>()
    /** Live card key to when ESPN's today and tomorrow last answered for it: asked again only after [SCHEDULE_CHECK_MS]. */
    private val laterLookups = HashMap<String, Long>()
    @Volatile
    private var logosDirty = false
    private val scoreDelay = ScoreDelay()
    /** live.29 2c: what ESPN told a Scores Off profile, by card key ([SportsLiveOffStatus]); empty while Scores is on. */
    private val offSeen = HashMap<String, SportsLiveOffStatus.Seen>()
    /** live.29 2c: timed cards whose game ESPN already calls final: never in play, so never asked every 2 min (review F6). Never served. */
    private val offEnded = HashSet<String>()
    /** Bumped on every profile read: the Off check starts afresh, so a late kept-file read never leaves it wiped (review F3). */
    private val offProfileRevision = MutableStateFlow(0L)
    /** When the next [offSeen] status is due to appear or leave; null: none. */
    private var offWakeAt: Long? = null
    private val nextRelease = MutableStateFlow<Long?>(null)
    /**
     * The matched games' states by event id, as of the last refresh: what a feed's polling pace hangs on.
     * A poller waiting out its interval is woken when it changes, so a game matched live after the feed's
     * own fetch (an undated card's other day landing, a live card tracked onto a feed at the upcoming
     * pace) is polled at the live pace at once, not after the 5-minute wait (#81).
     */
    private val matchedStates = MutableStateFlow<Map<String, ScoreState>>(emptyMap())
    private val outage = ScoresOutageNotice(health)
    private val directorySync = TeamDirectorySync(logos.directory, provider::teamList, directoryStore, now, provider::teamNames)
    /** The running pollers' scope while someone collects [scores] and Scores is not Off. */
    @Volatile
    private var activePollerScope: CoroutineScope? = null
    /** The Scores setting as the pollers last saw it; OFF until read. */
    private var scoresMode = ScoresMode.OFF
    /** When "Retry now" last fetched. */
    private var lastRetryAt: Long? = null
    /** A card's last score shown ([at]), kept for a re-track (live.23); [servedAt]: when it was first drawn again. */
    private class KeptCard(val snapshot: ScoreSnapshot, val at: Long, var servedAt: Long? = null)

    /**
     * The scores kept for a re-track (live.23), by card key: read back from [keptFile] at start, and each card's last
     * delayed score when no screen tracks it any more. A card's entry goes once its own feed answers after [KeptCard.at].
     */
    private val kept = HashMap<String, KeptCard>()
    /** The [kept] scores of tracked cards no feed has answered for since ([refreshLocked]), by card key. */
    private var keptShown: Map<String, KeptCard> = emptyMap()
    /** The delayed scores last published, by card key: what an untracked card keeps. */
    private var lastDelayed: Map<String, ScoreSnapshot> = emptyMap()
    /** The active profile's spoiler protection has been read since it became active: until then no score is served. */
    private var protectionLoaded = false
    /** The profile the [kept] scores (and the file's next copy) belong to. */
    private var keptProfile: Int? = null
    /** The scores to write to [keptFile] next: when they were shown, and to which profile. */
    private class KeptWrite(val games: Map<String, ScoreSnapshot>, val at: Long, val profile: Int?)
    private var keptPending: KeptWrite? = null
    private var keptWrite: Job? = null
    /** #1178: the app session's first poll may start (settled, or another screen than Home asked); stays true. */
    @Volatile
    private var settled = false
    /** #1178: when scores were first collected this app session. */
    private var settleStartedAt: Long? = null
    /** [prewarmFeeds] ran this app session. */
    private var prewarmed = false

    init {
        logoFile?.let { file ->
            scope.launch(io) {
                try {
                    file.read()?.let(logos::load)
                } finally {
                    logosLoadedFlow.value = true
                }
            }
        }
        // Reading the kept lists is no request: they show once Scores is known not to be Off.
        scope.launch(io) { directorySync.load() }
        // No learned logo is drawn before the Scores setting is known, nor while it is Off.
        scope.launch { mode.collect { logos.active = it != ScoresMode.OFF } }
        // A player starting or stopping, its distance behind live, or a nudge: served again at once (Q18, #85).
        scope.launch {
            combine(watching.state, nudges) { sessions, perSource -> sessions.values.toList() to perSource }
                .distinctUntilChanged()
                .collect { (_, perSource) ->
                    lock.withLock {
                        nudgeSeconds = perSource
                        if (scoresMode != ScoresMode.OFF && raw.isNotEmpty()) publishLocked()
                    }
                }
        }
        // Spoilers first (live.23): no score is served until the active profile's spoiler protection has been read, on
        // start and after a profile switch, so a protected game (my teams', Watch later) never flashes. Kept scores
        // belong to the profile that saw them: a switch drops them, and the file's copy is read for its own profile only.
        // A game saved for later (or revealed) is stamped again at once, not at the next fetch.
        scope.launch {
            profile.distinctUntilChanged()
                .flatMapLatest { pid -> protectionOrDefaults(protectionSource).map<SpoilerProtection, SpoilerProtection?> { it }.onStart { emit(null) }.map { pid to it } }
                .collect { (pid, latest) ->
                    if (latest == null) {
                        // #256 C2: the profile before's scores go before the file is read, not after it.
                        lock.withLock {
                            protectionLoaded = false
                            output.value = emptyMap()
                            watchedOutput.value = emptyMap()
                        }
                        val read = keptFile?.let { file -> withContext(io) { file.read() }?.let { KeptScores.decode(it, now()) } }
                        lock.withLock {
                            protectionLoaded = false
                            keptProfile = pid
                            kept.clear()
                            keptShown = emptyMap()
                            lastDelayed = emptyMap()
                            keptPending = null
                            read?.takeIf { it.profile == pid }?.let { copy ->
                                copy.games.forEach { (key, snapshot) -> kept[key] = KeptCard(snapshot, copy.savedAt) }
                            }
                            output.value = emptyMap()
                            watchedOutput.value = emptyMap()
                            // Truth is per profile (F3): the Off profile's started games go and are read again at once.
                            offSeen.clear()
                            offEnded.clear()
                            clearSpineLocked()
                            // Cleared for this profile: from now on the spine's outputs are its own (review F5).
                            spineProfileOutput.value = pid
                        }
                        offProfileRevision.value += 1
                        return@collect
                    }
                    lock.withLock {
                        // A write still waiting was made under the old protection (live.23 review L4): it may hold a game
                        // protected now. It goes; the next publish writes what is keepable under the new one.
                        if (latest != protectionState.value) keptPending = null
                        protectionState.value = latest
                        if (!protectionLoaded) {
                            protectionLoaded = true
                            activePollerScope?.let { refreshLocked(it, restartStopped = false) }
                        } else {
                            if (output.value.isNotEmpty()) output.value = latest.stampAll(output.value)
                            if (watchedOutput.value.isNotEmpty()) watchedOutput.value = latest.stampAll(watchedOutput.value)
                        }
                    }
                }
        }
        scope.launch {
            var collected = false
            output.subscriptionCount.map { it > 0 }.distinctUntilChanged()
                .transformLatest { active ->
                    if (active) {
                        collected = true
                        emit(true)
                    } else {
                        // #1209: the last screen left (Game Details, the player's own page, another screen): polling goes
                        // on for the grace, so a return finds fresh scores, never old ones. Not in the background.
                        if (collected && returnGraceMs > 0 && foreground.value) {
                            emit(true)
                            withTimeoutOrNull(returnGraceMs) { foreground.first { !it } }
                        }
                        emit(false)
                    }
                }
                .distinctUntilChanged()
                .collectLatest { active ->
                    pollingOutput.value = active
                    if (active) {
                        run()
                    } else {
                        dropLingering()
                        // No one looks: drop the shown scores, so a screen coming back never shows the
                        // score from when polling stopped (fresh fetches bring them back).
                        lock.withLock {
                            raw = emptyMap()
                            nextRelease.value = null
                            output.value = emptyMap()
                            watchedOutput.value = emptyMap()
                            clearSpineLocked()
                        }
                    }
                }
        }
        // #1209: in the background no untracked screen's cards stay polled.
        scope.launch { foreground.collect { if (!it) dropLingering() } }
    }

    /**
     * The cards now on [screenId] (e.g. [SCREEN_HOME], [SCREEN_SECTION]); replaces that screen's
     * previous set only. An empty list stops tracking for the screen. Non-game cards and cards no feed
     * covers are ignored. A merged card is tracked by its primary and routed by the first source with
     * a feed.
     */
    override fun track(screenId: String, cards: List<SportsLiveItem>) {
        // On the caller's thread (often the main one) the veto is only read from what is remembered ([compute] false); a
        // pass on [io] then remembers the rest and corrects the tracked set (#536).
        commit(screenId, cards, buildEntries(cards, compute = false), onlyIfChanged = false)
        if (cards.isNotEmpty() && logos.directory.loadedLeagues().isNotEmpty()) scope.launch(io) { settle(screenId, cards) }
    }

    /** The cards each screen last asked to track, kept to route them again when a league's list or learned teams change (#536). */
    private val trackedCards = HashMap<String, List<SportsLiveItem>>()

    /** Routes [cards] with the full veto (off the main thread) and replaces [screenId]'s tracked set where a card's feeds changed. */
    private fun settle(screenId: String, cards: List<SportsLiveItem>) {
        commit(screenId, cards, buildEntries(cards, compute = true), onlyIfChanged = true)
    }

    /**
     * #536: a vetoed card is routed again when [TeamDirectory.learn] or a list adds the teams of its league: every screen's
     * cards are routed once more, off the main thread, and the tracked set replaced only where a card's feeds changed.
     */
    private fun retrackAll() {
        val screens = synchronized(trackedCards) { trackedCards.toMap() }
        screens.forEach { (screenId, cards) -> settle(screenId, cards) }
        screens[SCREEN_SPINE]?.let { rows ->
            val demanded = SpineBudget.leaguesOf(rows, logos.directory)
            // Not over a newer demand (or an emptied one) that came in meanwhile.
            synchronized(trackedCards) { if (trackedCards[SCREEN_SPINE] === rows) spineLeagues.value = demanded }
        }
    }

    /**
     * Stores [cards] and [entries] for [screenId] as one step. A pass that started from older cards ([onlyIfChanged]: the
     * re-route) writes nothing when the screen has been given other cards or stopped meanwhile, so it never overwrites a
     * newer [track] nor brings a closed screen back.
     */
    private fun commit(screenId: String, cards: List<SportsLiveItem>, entries: List<TrackedCard>, onlyIfChanged: Boolean) {
        synchronized(trackedCards) {
            if (onlyIfChanged) {
                if (trackedCards[screenId] !== cards) return
            } else {
                lingering.remove(screenId)?.cancel()
                if (cards.isEmpty()) trackedCards.remove(screenId) else trackedCards[screenId] = cards
            }
            tracked.update { current ->
                if (onlyIfChanged && current[screenId]?.let { same(it, entries) } == true) current
                else if (entries.isEmpty()) current - screenId else current + (screenId to entries)
            }
        }
    }

    private fun buildEntries(cards: List<SportsLiveItem>, compute: Boolean): List<TrackedCard> {
        val entries = cards.mapNotNull { item ->
            val card = ScoreCard.from(item) ?: return@mapNotNull null
            val live = item.isLive && !item.isChannel
            val sources = listOf(item) + item.alternates
            val listings = sources.mapNotNull { source ->
                source.listedStartMs?.takeIf { !source.isChannel }
                    ?.let { SportsLiveSourceClock.Listing(SportsLiveSourceReliability.keyOf(source), source.streamKey, it) }
            }
            // #536: the leagues the loaded lists leave covered; a card routed only to vetoed leagues is uncovered, as every reader says.
            val routed = sources.asSequence().map { it to CoveredLeagues.ofSource(it, logos.directory, compute) }.firstOrNull { it.second.isNotEmpty() }
            if (routed == null) {
                // A tennis match (#160): its tour's feeds, matched by the players' surnames.
                val tennis = sources.asSequence().map(EspnLeagueMap::tennisLeaguesFor).firstOrNull { it.isNotEmpty() }
                if (tennis != null) return@mapNotNull TrackedCard(card, tennis, item.followed, live, fallback = null, tennis = true, listings = listings)
                // No sport anywhere on the card (#206): only the feeds already polled for others.
                if (item.isChannel || item.teams == null || sources.any { SportsLiveSportKind.tagOf(it) != null }) return@mapNotNull null
                val liveKeys = if (item.isLive) sources.filter { !it.isChannel }.map { it.streamKey } else emptyList()
                val sports = sources.firstNotNullOfOrNull { source -> SportsLiveTeams.knownSport(source)?.let(EspnLeagueMap::espnSportsOf) }
                // #719 review B2: a sport its sources state that no feed covers ("Handball"): never another sport's game by the
                // team lists, whatever their clubs also play.
                if (sports == null && sources.any(ScoreCard::statesOwnSport)) return@mapNotNull null
                val slips = namesNoSport(item) && !SportsLiveNations.isNationalPair(card.teams.home, card.teams.away)
                return@mapNotNull TrackedCard(
                    card, emptyList(), item.followed, live, fallback = null, liveKeys = liveKeys, piggyback = true, piggybackSports = sports,
                    slips = slips, listings = listings
                )
            }
            val (source, leagues) = routed
            val liveKeys = if (item.isLive && !item.isChannel) sources.filter { !it.isChannel }.map { it.streamKey } else emptyList()
            val capKeys = if (liveKeys.isEmpty()) emptyList() else sources.filter { !it.isChannel }.map(SportsLiveUnconfirmedCards::keyOf)
            val college = EspnLeagueMap.collegeFallbackFor(source)
            // A card that says only "American Football" (live.24, TV report #18: "Illinois vs Iowa" on a busy Saturday): the
            // NFL and college football are both its own feeds, budgeted as any live game's, college football's games matched
            // with both sides STRONG. As a fallback, college football came after every other game's feeds and found no slot.
            // A "Basketball" card goes so only when the loaded lists name both sides as schools, not as NBA teams: addons
            // tag most NBA games "Basketball", which would otherwise poll college basketball for each. So does a bare
            // "Football" card (live.25, TV report #21: FOOTBALL rows among NCAAF ones, no score) whose two sides the college
            // football list names as schools: most such cards are soccer, whose clubs that list never holds.
            val unvetoed = EspnLeagueMap.leaguesFor(source)
            val bothOwn = (unvetoed == listOf(EspnLeagueMap.NFL) && college == EspnLeagueMap.COLLEGE_FOOTBALL) ||
                (unvetoed == listOf(EspnLeagueMap.NBA) && college == EspnLeagueMap.COLLEGE_BASKETBALL &&
                    schoolsOnly(EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.NBA, card.teams)) ||
                (unvetoed == listOf(EspnLeagueMap.SOCCER_ALL) && college == EspnLeagueMap.COLLEGE_FOOTBALL &&
                    schoolsOnly(EspnLeagueMap.COLLEGE_FOOTBALL, null, card.teams))
            if (bothOwn && college != null) {
                return@mapNotNull TrackedCard(card, (leagues + college).distinct(), item.followed, live, fallback = null, liveKeys = liveKeys, strictLeague = college, listings = listings, capKeys = capKeys)
            }
            // #629: every routed league vetoed, the card is on its college or women's counterpart alone: held to both sides
            // STRONG there (and the women's league to its game near the card's start), as that fallback always is.
            if (leagues.none { it in unvetoed }) {
                return@mapNotNull TrackedCard(card, leagues, item.followed, live, fallback = null, liveKeys = liveKeys, strictLeague = leagues.first(), listings = listings, capKeys = capKeys)
            }
            // A bare sport word's college feed (#66), else a men's soccer league's women's counterpart (live.23).
            val fallback = CoveredLeagues.fallbackFor(source, logos.directory, compute)?.takeIf { it !in leagues }
            TrackedCard(card, leagues, item.followed, live, fallback, liveKeys = liveKeys, listings = listings, capKeys = capKeys)
        }.distinctBy { it.card.key }
        return entries
    }

    private fun same(a: List<TrackedCard>, b: List<TrackedCard>): Boolean = a.size == b.size && a.indices.all { i ->
        val x = a[i]
        val y = b[i]
        x.card == y.card && x.leagues == y.leagues && x.fallback == y.fallback && x.strictLeague == y.strictLeague &&
            x.piggyback == y.piggyback && x.tennis == y.tennis && x.followed == y.followed && x.live == y.live &&
            x.slips == y.slips
    }

    /**
     * Stops tracking for [screenId]: call it when the screen is disposed (S4: from a DisposableEffect's
     * onDispose), so a closed screen's cards never keep a feed polling. The other screens are unaffected.
     */
    override fun untrack(screenId: String) {
        synchronized(trackedCards) {
            trackedCards.remove(screenId)
            lingering.remove(screenId)?.cancel()
            // #1209: a screen left while scores are polled keeps its cards tracked for the grace (a return re-tracks them),
            // so the grace polls what the user comes back to. The spine's demand is the hub's own: dropped at once.
            if (returnGraceMs > 0 && screenId != SCREEN_SPINE && pollingOutput.value && foreground.value && screenId in tracked.value) {
                val linger = scope.launch(start = CoroutineStart.LAZY) {
                    delay(returnGraceMs)
                    synchronized(trackedCards) {
                        if (lingering[screenId] === coroutineContext[Job]) {
                            lingering.remove(screenId)
                            tracked.update { it - screenId }
                        }
                    }
                }
                lingering[screenId] = linger
                linger.start()
            } else {
                tracked.update { it - screenId }
            }
        }
    }

    /** #1209: polling stopped or the app went to the background: every lingering screen's cards go now. */
    private fun dropLingering() {
        // Read first: none lingers before the first [untrack] (and [trackedCards] may not exist yet while constructing).
        if (lingering.isEmpty()) return
        synchronized(trackedCards) {
            val screens = lingering.keys.toSet()
            lingering.values.forEach { it.cancel() }
            lingering.clear()
            tracked.update { it - screens }
        }
    }

    /**
     * live.29 ESPN schedule spine (#491, #494, D4): [rows] are the truth hub's demand, the union of its scopes
     * ([SpineDemand]). They are tracked as [SCREEN_SPINE] (scored and attached like any screen's cards), and their leagues'
     * ESPN days are polled by [SpineBudget.plan]: followed and in-play leagues before any card's feeds, the rest after them,
     * within [MAX_FEEDS]. An empty list stops it. Never called under the classic Live Now, so its polling is unchanged.
     */
    fun demandSpine(rows: List<SportsLiveItem>) {
        spineLeagues.value = SpineBudget.leaguesOf(rows, logos.directory)
        if (rows.isEmpty()) untrack(SCREEN_SPINE) else track(SCREEN_SPINE, rows)
    }

    /**
     * #632 B2: the delay every game not being watched gets now ([ScoreWatch.delayMs]): [settings]' Score delay while
     * nothing plays, longer while video plays (its distance behind live, the nudges); none under Real-time scores.
     */
    suspend fun currentDelayMs(settings: ScoreSettings): Long = lock.withLock {
        ScoreWatch.delayMs(settings.delaySeconds * 1_000L, settings.realTime, playing, nudgeSeconds)
    }

    /**
     * [feed]'s events as last fetched, when that fetch answered within [maxAgeMs] and the feed is not
     * paused; else null (#67: Results' Today reuses them instead of asking again). Never a request; a
     * warm-start copy does not count.
     */
    suspend fun recentEvents(feed: ScoreFeed, maxAgeMs: Long): List<ScoreSnapshot>? = lock.withLock {
        val state = feeds[feed] ?: return@withLock null
        val at = state.lastSuccessAt
        if (!state.fetched || state.paused || at == null || now() - at >= maxAgeMs) null else state.events
    }

    /**
     * live.29 (#489): how each league's ESPN today (else yesterday) board stands now ([SpineFeedCondition.league]). A failing request
     * reads FAILING; a board answered before but polled no more (the player, a screen away) reads PAUSED, never failed.
     * Read by the truth hub; never a request.
     */
    suspend fun spineFeeds(): Map<EspnLeague, SpineFeedCondition> = lock.withLock {
        val nowMs = now()
        val (yesterday, today) = EspnDay.window(nowMs)
        feeds.entries.filter { it.key.date == today || it.key.date == yesterday }
            .groupBy({ it.key.league }) { (feed, state) -> feed.date to SpineFeedCondition.of(state.failures, state.fetched, state.isFresh(nowMs)) }
            .mapValues { (_, days) -> SpineFeedCondition.league(days.toMap()[today], days.toMap()[yesterday]) }
    }

    /**
     * Every screen's tracked cards, one entry per card key (the same card on two screens is one), in the order they
     * claim the feed budget: followed teams' live games, the other live games, then games not live yet; followed teams'
     * games, then games in My sports within each. Live before not live (live.23 RC, TV: Live now also tracks followed
     * teams' Upcoming games, and a week of them took every feed, so Serie A, Bundesliga, La Liga and college football
     * games in play showed no score): a later game only costs its logos, a live one its score.
     */
    private fun trackedUnion(): List<TrackedCard> =
        tracked.value.values.flatten().distinctBy { it.card.key }
            .sortedWith(
                compareByDescending<TrackedCard> { it.followed && it.live }
                    .thenByDescending { it.live }
                    .thenByDescending { it.followed }
                    .thenByDescending { entry -> entry.leagues.any(::inMySports) }
            )

    // While someone collects [scores]: settings, then the tracked cards, drive the pollers.
    private suspend fun run() {
        combine(settings.distinctUntilChanged(), mySports.distinctUntilChanged(), ::Pair).collectLatest { (current, picked) ->
            lock.withLock { scoresMode = current.mode }
            if (current.mode == ScoresMode.OFF) {
                lock.withLock {
                    publishLocked(off = true)
                    publishOffStatusLocked()
                }
                checkSchedules()
                return@collectLatest
            }
            coroutineScope {
                val pollerScope = this
                lock.withLock {
                    offSeen.clear()
                    offEnded.clear()
                    settingDelayMs = current.delaySeconds * 1_000L
                    realTime = current.realTime
                    sports = picked
                }
                try {
                    // #1178 review B1: the poller scope is set only after the settle wait, inside the try, so a wait
                    // cancelled by Scores Off or by the collector stopping never leaves it set for a profile switch to use.
                    awaitSettled()
                    lock.withLock { activePollerScope = pollerScope }
                    if (prewarm && !prewarmed) {
                        prewarmed = true
                        launch { prewarmFeeds(picked) }
                    }
                    // The logo directory (#82): low priority, off the poll path, one league at a time.
                    launch(io) {
                        delay(DIRECTORY_START_DELAY_MS)
                        combine(tracked, followedLeagues) { cards, followed -> directoryLeagues(cards, picked, followed) }
                            .distinctUntilChanged()
                            .conflate()
                            .collect { directorySync.refresh(it) }
                    }
                    // #536: teams learned or a list fetched may uncover a vetoed card's league: route the cards again.
                    launch(io) { logos.directory.coverageRevision.drop(1).collect { retrackAll() } }
                    launch {
                        nextRelease.collectLatest { at ->
                            if (at == null) return@collectLatest
                            delay((at - now()).coerceAtLeast(0))
                            lock.withLock { publishLocked() }
                        }
                    }
                    // live.29 (review S6): a spine demand change refreshes too (a teamless row tracks no card). Classic: the
                    // spine never changes, so this is the tracked cards' collect as before.
                    combine(tracked, spineLeagues) { cards, _ -> cards }.collect {
                        lock.withLock {
                            collegeMisses.clear()
                            refreshLocked(pollerScope, restartStopped = true)
                        }
                    }
                } finally {
                    if (activePollerScope === pollerScope) activePollerScope = null
                }
            }
        }
    }

    /**
     * #1178: holds the session's first poll until [settleMs] after scores were first collected, or until a screen other than
     * Home tracks cards (Sports & Live, the alerts' own tracking, the player, the truth hub), whichever comes first. Nothing
     * is fetched or published meanwhile (not even kept scores: no poller scope is set yet). Once passed, never again this
     * app session. A wall clock set back meanwhile never stretches the wait past [settleMs].
     */
    private suspend fun awaitSettled() {
        if (settled || settleMs <= 0L) return
        val started = settleStartedAt ?: now().also { settleStartedAt = it }
        val remaining = (settleMs - (now() - started)).coerceIn(0L, settleMs)
        if (remaining > 0L) withTimeoutOrNull(remaining) { tracked.first { screens -> screens.keys.any { it != SCREEN_HOME } } }
        settled = true
    }

    /**
     * Warm start (live.23): once per app session, when scores are first collected (Home's first show) and Scores is not
     * Off, today's (ESPN's Eastern day) scoreboards of followed teams' leagues, then My sports' team leagues, at most
     * [PREWARM_FEEDS] and none a poller already has: the cards tracked a moment later find them in the provider's
     * recent copy ([warmStart]) instead of waiting on the network. Shared with any request in flight for the feed.
     */
    private suspend fun prewarmFeeds(picked: MySports) {
        try {
            prewarmFeedsUnguarded(picked)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A settings read or a record() error never stops the poller this runs beside (L7).
        }
    }

    private suspend fun prewarmFeedsUnguarded(picked: MySports) {
        val date = Instant.ofEpochMilli(now()).atZone(EASTERN).toLocalDate()
        val leagues = (followedLeagues.first() + picked.feeds())
            .filter { it != EspnLeagueMap.SOCCER_ALL && !EspnIndividualResults.covers(it) }
            .distinct()
        val oneAtATime = optionalWorkOneAtATime()
        val wanted = lock.withLock {
            leagues.map { ScoreFeed(it, date) }.filter { it !in feeds && it !in earlyFailures }.take(PREWARM_FEEDS)
        }
        if (oneAtATime) {
            // #1176: one league at a time; a feed a poller took meanwhile is not asked again.
            var asked = false
            for (feed in wanted) {
                val request = lock.withLock { if (feed in feeds || feed in earlyFailures) null else fetchLocked(feed) } ?: continue
                asked = true
                request.await()
            }
            if (!asked) return
        } else {
            val requests = lock.withLock { wanted.map { fetchLocked(it) } }
            if (requests.isEmpty()) return
            requests.awaitAll()
        }
        // A card tracked meanwhile has its answer recorded: shown now, not at its next poll.
        lock.withLock { activePollerScope?.let { refreshLocked(it, restartStopped = false) } }
    }

    /**
     * Scores Off (live.20, a wrong LIVE): ESPN's start for the games an addon lists live, so one listed live too early
     * still waits on Upcoming. Only the start is kept ([espnStarts]); no score, state or logo is kept or served, and
     * nothing is published. Each live card's own days and ESPN's today and tomorrow, within [MAX_FEEDS], asked when the
     * tracked cards change and every [SCHEDULE_CHECK_MS]; a feed is asked at most once in that time.
     */
    private suspend fun checkSchedules() {
        // Feed to (when it answered, its games stripped to their schedule).
        val answered = HashMap<ScoreFeed, Pair<Long, List<ScoreSnapshot>>>()
        combine(tracked, offProfileRevision) { cards, _ -> cards }.collectLatest {
            while (true) {
                val wait = checkSchedulesOnce(answered)
                delay(wait)
            }
        }
    }

    /**
     * One check; returns how long until the next. live.29 2c (Scores Off "C-start"): a live-listed card ESPN has not yet
     * said is in play ([needsStatusLocked]) has its feed asked again every [SportsLiveOffStatus.CHECK_MS]; once ESPN says
     * it started it is kept red until the clock end ([offSeen]) and never asked for a status again.
     */
    private suspend fun checkSchedulesOnce(answered: HashMap<ScoreFeed, Pair<Long, List<ScoreSnapshot>>>): Long {
        val nowMs = now()
        val needed = LinkedHashSet<ScoreFeed>()
        val statusFeeds = HashSet<ScoreFeed>()
        val cards = ArrayList<Pair<TrackedCard, List<ScoreFeed>>>()
        // #649 L1: only the ESPN-first truth hub reads the status ([spineStatus], [attachments]); under the classic Live Now
        // (no spine demand) the 2 min status check would be traffic nobody reads, so the 15 min check stands.
        val statusRead = tracked.value.containsKey(SCREEN_SPINE)
        for (entry in trackedUnion()) {
            if (entry.liveKeys.isEmpty() || entry.tennis) continue
            val cardFeeds = feedsOf(entry.leagues, (datesFor(entry.card) + laterDates(nowMs)).distinct())
            if (needed.size + cardFeeds.count { it !in needed } > MAX_FEEDS) continue
            needed += cardFeeds
            cards += entry to cardFeeds
            if (statusRead && lock.withLock { needsStatusLocked(entry, nowMs) }) statusFeeds += feedsOf(entry.leagues, (datesFor(entry.card) + laterDates(nowMs).first()).distinct())
        }
        answered.entries.removeAll { (feed, answer) ->
            val age = nowMs - answer.first
            age >= SCHEDULE_CHECK_MS || (feed in statusFeeds && age >= SportsLiveOffStatus.CHECK_MS)
        }
        val results = coroutineScope {
            needed.filter { it !in answered }.map { feed -> async { feed to provider.scheduleScoreboard(feed.league, feed.date) } }.awaitAll()
        }
        for ((feed, result) in results) if (!result.failed) answered[feed] = nowMs to result.events.filter { it.individual == null }.map(::statusOnly)
        return lock.withLock {
            // Read again after the network: a slow feed never shortens a hold or stretches a wake (review F2).
            val afterMs = now()
            for ((entry, cardFeeds) in cards) {
                // An undated card reads a league only when every one of its days answered: yesterday's postponement alone never stands for today (F8).
                val events = entry.leagues.flatMap { league ->
                    if (entry.card.startMs == null && feedsOf(listOf(league), datesFor(entry.card)).any { it !in answered }) emptyList()
                    else cardFeeds.filter { it.league == league }.flatMap { answered[it]?.second.orEmpty() }
                }.distinctBy { it.eventId }
                if (events.isEmpty()) continue
                // A generic American football card's college feed is held to both sides STRONG, as with Scores on (review F1).
                val strictLeague = entry.strictLeague
                val match = if (strictLeague == null) matcher.match(entry.card, events, afterMs)
                else matcher.match(entry.card, events.filter { it.league != strictLeague }, afterMs)
                    ?: strictMatcher.match(entry.card, events.filter { it.league == strictLeague }, afterMs)
                        ?.takeIf { !EspnLeagueMap.isWomenFallback(strictLeague) || nearCardStart(entry.card, it) }
                val later = if (match != null) SportsLiveEspnStarts.laterStart(match, afterMs) else matcher.laterMeeting(entry.card, events, afterMs)?.startMs
                if (match != null && later == null && match.state == ScoreState.POST && entry.card.startMs != null) offEnded += entry.card.key
                if (match != null) {
                    noteClock(entry, match, afterMs)
                } else if (later == null && entry.card.startMs != null && cardFeeds.all { it in answered }) {
                    // Every league's board on the card's days answered without it.
                    sourceClock.noteUnmatched(entry.listings, afterMs)
                }
                if (match != null && later == null) {
                    SportsLiveOffStatus.merge(offSeen[entry.card.key], SportsLiveOffStatus.observe(match, afterMs))?.let { offSeen[entry.card.key] = it }
                }
                when {
                    later != null -> espnStarts.record(entry.liveKeys, later, afterMs)
                    // A game moved before: kept on ESPN's start as it changes (as with Scores on).
                    match != null && match.timeValid && match.startMs != null && espnStarts.has(entry.card.key) ->
                        espnStarts.record(listOf(entry.card.key), match.startMs, afterMs)
                }
            }
            publishOffStatusLocked()
            val statusDue = statusRead && cards.any { (entry, _) -> needsStatusLocked(entry, afterMs) }
            val base = if (statusDue) SportsLiveOffStatus.CHECK_MS else SCHEDULE_CHECK_MS
            offWakeAt?.let { minOf(base, maxOf(1_000L, it - afterMs)) } ?: base
        }
    }

    /**
     * live.29 2c: whether the Off profile still waits to hear that [entry]'s game started: an addon lists it live, ESPN has
     * said nothing of it yet, its clock end has not come and ESPN's own start (if later than listed) is near.
     */
    private fun needsStatusLocked(entry: TrackedCard, nowMs: Long): Boolean {
        if (entry.card.key in offSeen || entry.card.key in offEnded) return false
        val start = entry.card.startMs
        if (start != null && entry.card.hasTimeOfDay && nowMs >= start + SportsLiveOffStatus.limitMs(entry.leagues.firstOrNull()?.sport)) return false
        val espnStart = entry.liveKeys.firstNotNullOfOrNull { espnStarts.startOf(it, nowMs) }
        return espnStart == null || espnStart <= nowMs + ScoreMatcher.LATER_LEAD_MS
    }

    /**
     * live.29 2c: serves the Off profile's started games ([offSeen]) as statuses and attachments until each one's clock
     * end ([SportsLiveOffStatus.served]); never a score. No score delay: under Scores Off the setting is disabled and
     * "has started" needs no sync with a picture (coordinator decision, review F9). Sets [offWakeAt].
     */
    private fun publishOffStatusLocked() {
        val nowMs = now()
        val statuses = HashMap<String, SpineStatus>()
        val attached = HashMap<String, SpineAttachment>()
        var wake: Long? = null
        val trackedKeys by lazy { tracked.value.values.flatMapTo(HashSet()) { cards -> cards.map { it.card.key } } }
        val iterator = offSeen.entries.iterator()
        while (iterator.hasNext()) {
            val (key, seen) = iterator.next()
            val (status, next) = SportsLiveOffStatus.served(seen, nowMs, delayMs = 0L)
            if (status != null) {
                statuses[key] = status
                attached[key] = SpineAttachment(seen.eventId, seen.league, AttachKind.FEED)
            } else if (next == null && key !in trackedKeys) {
                // Past its clock end a game stays remembered while its card is tracked: never revived, never asked again (F5).
                iterator.remove()
            }
            if (next != null) wake = minOf(wake ?: next, next)
        }
        offWakeAt = wake
        spineOutput.value = statuses
        attachmentsOutput.value = attached
    }

    private suspend fun poll(feed: ScoreFeed, pollerScope: CoroutineScope) {
        warmStart(feed, pollerScope)
        while (true) {
            val (wait, seen, staleIn) = lock.withLock {
                waitLocked(feed)?.let { Triple(it, matchedStates.value, liveStaleInLocked(feed)) }
            } ?: return
            // Tier 1 H1: a failing feed's live score goes once it is too old to stand for now, not at the next fetch a
            // long backoff or Retry-After away. Nothing is fetched for it.
            if (staleIn != null && staleIn < wait) {
                if (withTimeoutOrNull(staleIn) { matchedStates.first { it != seen } } == null) {
                    lock.withLock { refreshLocked(pollerScope, restartStopped = false) }
                }
                continue
            }
            // Woken when the matched games change: the wait is worked out again from the last fetch (#81).
            if (wait > 0 && withTimeoutOrNull(wait) { matchedStates.first { it != seen } } != null) continue
            val request = lock.withLock { fetchLocked(feed) }
            request.await()
            lock.withLock { refreshLocked(pollerScope, restartStopped = false) }
            spineFeedsVersionOutput.value += 1
        }
    }

    /**
     * [feed]'s request in flight, or a new one: in the repository scope, it outlives a poller restart and is
     * shared. A failed [retry] leaves the feed's failures and backoff as they were: the provider has counted
     * it once in [health], and the poller keeps its own schedule.
     */
    private fun fetchLocked(feed: ScoreFeed, retry: Boolean = false): Deferred<ScoreboardResult> = inFlight.getOrPut(feed) {
        scope.async {
            val result = provider.scoreboard(feed.league, feed.date)
            // live.29 step 3: the teams it names keep their league for cards later (TeamDirectory.foreignTo); no request.
            if (!result.failed) logos.directory.learn(feed.league, result.events)
            lock.withLock {
                inFlight.remove(feed)
                if (!retry || !result.failed) {
                    val state = feeds[feed]
                    if (state != null) {
                        record(state, result)
                    } else if (result.failed && !retry) {
                        earlyFailures[feed] = result
                        earlyFailureAt[feed] = now()
                    } else {
                        earlyFailures.remove(feed)
                        earlyFailureAt.remove(feed)
                    }
                }
                if (result.failed) checkOutageLocked()
            }
            result
        }
    }

    // The section or the player panel in use, and every feed failing for 10 minutes: the toast, once.
    private fun checkOutageLocked() {
        val inUse = tracked.value.keys.any { (it == SCREEN_SECTION || it == SCREEN_PLAYER_PANEL) && !lingering.containsKey(it) }
        if (outage.check(now(), scoresMode, inUse)) notifyOutage()
    }

    /** When each feed was last asked for by [prefetchUpcoming] (#143). */
    private val upcomingPrefetchedAt = HashMap<ScoreFeed, Long>()

    /**
     * Upcoming's scoreboards asked for ahead (#143): while Live now shows, My sports' feeds for ESPN's (US Eastern) today
     * and tomorrow are fetched once, so opening Upcoming matches its games (times, logos) from the HTTP cache's recent
     * copy ([ScoreProvider.recentScoreboard], the pollers' warm start) instead of waiting on each feed. Capped: each feed
     * at most once per [UPCOMING_PREFETCH_EVERY_MS] (and not when anything asked for it within that time), never inside
     * its Retry-After or after a failure, never under Scores Off; shared with a request in flight. At most
     * [PREWARM_FEEDS] per call (live.23 review F4), followed teams' leagues first. Returns how many requests it made.
     */
    suspend fun prefetchUpcoming(): Int {
        val followed = try {
            followedLeagues.first().toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptySet()
        }
        val oneAtATime = optionalWorkOneAtATime()
        val chosen = lock.withLock {
            if (scoresMode == ScoresMode.OFF) return@withLock emptyList()
            val at = now()
            val lastAsked = health.feeds.value
            val leagues = sports.feeds().distinct().sortedBy { it !in followed }
            feedsOf(leagues, laterDates(at)).filter { feed ->
                val prefetched = upcomingPrefetchedAt[feed]
                if (prefetched != null && at - prefetched < UPCOMING_PREFETCH_EVERY_MS) return@filter false
                val asked = lastAsked[EspnFeedKey.scoreboard(feed.league, feed.date)]?.lastAttemptAt
                if (asked != null && at - asked < UPCOMING_PREFETCH_EVERY_MS) return@filter false
                val state = feeds[feed]
                val retryAfter = state?.retryAfterMs?.let { wait -> state.lastAttemptAt?.let { at - it < wait } } == true
                !retryAfter && (state?.failures ?: 0) == 0 && feed !in earlyFailures
            }.take(PREWARM_FEEDS).onEach { feed -> upcomingPrefetchedAt[feed] = at }
        }
        // #1176: one league at a time on a small or full heap, else all at once.
        val requests = if (oneAtATime) emptyList() else lock.withLock { chosen.map { fetchLocked(it) } }
        for (request in requests) {
            try {
                request.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        if (oneAtATime) {
            for (feed in chosen) {
                try {
                    lock.withLock { fetchLocked(feed) }.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
        return chosen.size
    }

    /**
     * Settings → Scores status → Retry now (#70): one immediate fetch of each live scoreboard in use (today's
     * and yesterday's, never a past day), shared with any request in flight. At most one per
     * [RETRY_MIN_INTERVAL_MS]; a feed asked for within that time, or inside ESPN's Retry-After, is skipped.
     * Nothing while Scores is Off.
     */
    fun retryNow(): Job = scope.launch {
        // #654: a failed settings read (F6 class) skips this retry instead of crashing the app.
        val mode = try {
            settings.first().mode
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@launch
        }
        if (mode == ScoresMode.OFF) return@launch
        val requests = lock.withLock {
            val at = now()
            if (lastRetryAt?.let { at - it < RETRY_MIN_INTERVAL_MS } == true) return@withLock emptyList()
            lastRetryAt = at
            val lastAsked = health.feeds.value
            health.scoreboardsInUse(at).distinct().filter { feed ->
                val asked = lastAsked[EspnFeedKey.scoreboard(feed.league, feed.date)]?.lastAttemptAt
                val state = feeds[feed]
                val retryAfter = state?.retryAfterMs?.let { wait -> state.lastAttemptAt?.let { at - it < wait } } == true
                !retryAfter && (asked == null || at - asked >= RETRY_MIN_INTERVAL_MS)
            }.map { fetchLocked(it, retry = true) }
        }
        if (requests.isEmpty()) return@launch
        requests.awaitAll()
        lock.withLock { activePollerScope?.let { refreshLocked(it, restartStopped = false) } }
    }

    /**
     * A feed polled for the first time since the app started: the provider's copy from the last two
     * minutes, if it has one, shows while the network fetch (which follows at once) is in flight. It
     * never counts as an answer ([FeedState.fetched] stays false), so no card is confirmed unmatched
     * and no fallback is tried on it. The score delay applies to it as to any fetch.
     */
    private suspend fun warmStart(feed: ScoreFeed, pollerScope: CoroutineScope) {
        val first = lock.withLock {
            val state = feeds[feed]
            val untried = state != null && !state.warmTried && state.lastAttemptAt == null
            if (untried) state!!.warmTried = true
            untried
        }
        if (!first) return
        val warm = provider.recentScoreboard(feed.league, feed.date) ?: return
        if (warm.failed || warm.events.isEmpty()) return
        lock.withLock {
            val state = feeds[feed] ?: return
            if (state.lastSuccessAt != null) return
            // Stamped when ESPN's copy arrived, not now: shown only while younger than RECENT_MS.
            state.lastSuccessAt = warm.receivedAtMs?.coerceAtMost(now()) ?: return
            state.events = warm.events
            // #649 L3: a final the kept copy shows counts as served now, so the held-final gate agrees with Live now.
            if (now() - state.lastSuccessAt!! <= ScoreProvider.RECENT_MS) noteFinals(warm.events)
            refreshLocked(pollerScope, restartStopped = false)
        }
    }

    /** A new [state] for [feed] picks up a failure of an early fetch ([earlyFailures]) still inside its backoff window. */
    private fun seedEarlyFailureLocked(feed: ScoreFeed, state: FeedState) {
        val result = earlyFailures.remove(feed) ?: return
        val at = earlyFailureAt.remove(feed) ?: return
        if (now() - at > RETAIN_RETIRED_MS) return
        state.lastAttemptAt = at
        state.jitterMs = jitter()
        state.failures = 1
        state.retryAfterMs = result.retryAfterMs
    }

    private fun record(state: FeedState, result: ScoreboardResult) {
        state.lastAttemptAt = now()
        state.jitterMs = jitter()
        if (result.failed) {
            state.failures++
            state.retryAfterMs = result.retryAfterMs
            if (state.paused) state.events = emptyList()
            // A warm copy past its limit never lasts through the backoff.
            if (!state.fetched && state.lastSuccessAt?.let { now() - it > ScoreProvider.RECENT_MS } == true) {
                state.events = emptyList()
                state.lastSuccessAt = null
            }
        } else {
            state.failures = 0
            state.retryAfterMs = null
            state.events = result.events
            noteFinals(result.events)
            state.fetched = true
            state.lastSuccessAt = state.lastAttemptAt
        }
    }

    /**
     * #646: notes when each game is first served final, and whether it was served not final before (as [ScoreDelay] holds
     * a final that follows another state for the delay, and shows a game first seen final at once).
     */
    private fun noteFinals(events: List<ScoreSnapshot>) {
        val nowMs = now()
        if (finalsSeen.size >= MAX_REMEMBERED) finalsSeen.values.removeAll { nowMs - it.at > FINALS_KEEP_MS }
        if (unfinishedSeen.size >= MAX_REMEMBERED) unfinishedSeen.values.removeAll { nowMs - it > FINALS_KEEP_MS }
        for (event in events) {
            if (!event.isFinal) {
                unfinishedSeen[event.eventId] = nowMs
            } else if (event.eventId !in finalsSeen) {
                finalsSeen[event.eventId] = LiveFinal(nowMs, afterUnfinished = unfinishedSeen.remove(event.eventId) != null)
            }
        }
    }

    /**
     * #646: when the live scores first served each of [eventIds] final ([LiveFinal]); absent when no fetched feed has.
     * The held-final gate ([ResultsRepository.heldFinals]) starts from it, so a final Live now already shows is due
     * everywhere, and one still held is due at the same moment as on the cards.
     */
    suspend fun finalsSeen(eventIds: Collection<String>): Map<String, LiveFinal> = lock.withLock {
        eventIds.mapNotNull { id -> finalsSeen[id]?.let { id to it } }.toMap()
    }

    /**
     * #650/#651: until when the live scores withhold the result of each of [eventIds] (absent: not withheld), the hold
     * Live now applies, for every other surface's held-final gate ([ResultsRepository.heldFinals]): a final the score
     * delay still serves withheld or not yet final ([ScoreDelay.finalsDue]), and a game being watched now for
     * [WATCHED_RECHECK_MS] more, asked again while it is watched, so it stays held until the viewer stops watching.
     * Never under Real-time scores (owner 2026-12-03, #650/#651): the profile chose no delay, so no surface holds a final.
     * [settings] are the caller's, read now (#1031 A): the copy [run] keeps is stale while no screen collects [scores].
     */
    suspend fun withheldResults(eventIds: Collection<String>, settings: ScoreSettings): Map<String, Long> = lock.withLock {
        if (settings.realTime) return@withLock emptyMap()
        val nowMs = now()
        // #1031 E: a due time already past is no hold (it stays in [ScoreDelay.finalsDue] while no screen collects).
        val due = scoreDelay.finalsDue.filterValues { it > nowMs }
        // #1020: from what plays, not from who collects the scores ([raw] is dropped while no screen looks).
        val watched = watchedLocked()
        if (due.isEmpty() && watched.isEmpty()) return@withLock emptyMap()
        val watchedUntil = nowMs + WATCHED_RECHECK_MS
        eventIds.mapNotNull { id ->
            listOfNotNull(due[id], watchedUntil.takeIf { id in watched }).maxOrNull()?.let { id to it }
        }.toMap()
    }

    /**
     * The games being watched now (#1031): the playing cards' games as last matched ([lastMatched]: fresh matches, kept
     * scores drawn, and the playing cards' last match after they left [raw]). The one answer for Live now's mask, the kept
     * scores, the disk copy and every other surface's hold.
     */
    private fun watchedLocked(): Set<String> {
        val sessions = playing
        return if (sessions.isEmpty()) emptySet() else ScoreWatch.watchedEvents(sessions, lastMatched.value)
    }

    /**
     * #650 B1: until when Live now still serves each of [eventIds] in play (absent: not): the score delay's hold of its final
     * ([ScoreDelay.finalsDue]), without the hold of a game being watched, which Live now shows Final (masked). Results counts
     * a held final as live now only by this, so the two never disagree. Never under Real-time scores, as [withheldResults].
     */
    suspend fun finalsInPlay(eventIds: Collection<String>, settings: ScoreSettings): Map<String, Long> = lock.withLock {
        if (settings.realTime) return@withLock emptyMap()
        val nowMs = now()
        val due = scoreDelay.finalsDue
        eventIds.mapNotNull { id -> due[id]?.takeIf { it > nowMs }?.let { id to it } }.toMap()
    }

    /** The matched games of followed teams' cards, by event id: their feeds poll at [ScoreCadence.FOLLOWED_LIVE_MS]. */
    private fun followedEventIds(): Set<String> =
        trackedUnion().filter { it.followed }.mapNotNullTo(HashSet()) { raw[it.card.key]?.eventId }

    /** Millis to wait before [feed]'s next fetch, or null when it stops (or is no longer needed). */
    private fun waitLocked(feed: ScoreFeed): Long? {
        val state = feeds[feed] ?: return null
        val last = state.lastAttemptAt ?: return 0L
        val eventIds = state.events.mapTo(HashSet()) { it.eventId }
        // A tracked card drawing its kept score counts as matched (live.23): its game is polled at its own pace, so a
        // guide reopened after a minute is asked again at once, not at the 5-minute pace of a feed with no match.
        val matched = (raw.values.asSequence() + keptShown.values.asSequence().map { it.snapshot })
            .filter { it.eventId in eventIds }.distinctBy { it.eventId }.toList()
        val interval = ScoreCadence.nextIntervalMs(
            feed = feed,
            matched = matched,
            events = state.events,
            failures = state.failures,
            retryAfterMs = state.retryAfterMs,
            today = today(),
            nowMs = now(),
            followed = followedEventIds()
        )
        state.intervalMs = interval
        if (interval == null) return null
        return (last + interval + state.jitterMs - now()).coerceAtLeast(0L)
    }

    /**
     * Routes and matches every tracked card, starts pollers for new feeds (and, after [track] or a
     * restart, re-evaluates stopped ones), cancels pollers no card needs, and publishes.
     */
    private fun refreshLocked(pollerScope: CoroutineScope, restartStopped: Boolean) {
        // In card order (followed first), so the budget goes to followed teams' feeds first.
        val needed = LinkedHashSet<ScoreFeed>()
        fun fits(extra: Collection<ScoreFeed>) = needed.size + extra.count { it !in needed } <= MAX_FEEDS
        // #751: the boards holding a no-start card's [final] ([soleFinalToday]): those already asked, else one within the budget.
        fun holding(final: ScoreSnapshot): List<ScoreFeed> {
            val boards = feeds.entries.filter { (_, state) -> state.events.any { it.eventId == final.eventId } }.map { it.key }
            return boards.filter { it in needed }.ifEmpty { boards.take(1).filter { fits(listOf(it)) } }
        }
        val matched = HashMap<String, ScoreSnapshot>()
        soleBoards.clear()
        val learnedBefore = logos.revision.value
        val nowMs = now()
        val deferred = ArrayList<Deferral>()
        // Cards asked on only some of their feeds this round, over the budget (live.23 review M4): never confirmed unmatched.
        val partial = HashSet<String>()
        // #596: unmatched cards whose own feeds are all asked this round, none failing or paused ([awaiting]).
        val awaiting = HashSet<String>()
        // live.29 spine (D4): followed and in-play leagues' ESPN days claim slots before any card's feeds. Nothing under the
        // classic Live Now (no demand).
        val spinePlan = spineLeagues.value.takeIf { it.isNotEmpty() }?.let { spinePlanLocked(it, nowMs) }
        spinePlan?.always?.forEach { feed -> if (fits(listOf(feed))) needed += feed }

        // live.20 (a wrong LIVE is worse than none): a game its addon lists live that ESPN schedules more than half an
        // hour from now leaves Live now for Upcoming at ESPN's start. Its own match says so; with none on its own days,
        // ESPN's today and tomorrow are asked too (budget allowing), read for the start only, never for a score.
        fun noteStart(entry: TrackedCard, cardFeeds: List<ScoreFeed>, match: ScoreSnapshot?) {
            val keys = entry.liveKeys
            if (match != null) {
                // #749 B6: a sole-meeting match leaves no start behind (it holds only while the slate says so).
                if (entry.card.key in soleBoards) return
                val later = SportsLiveEspnStarts.laterStart(match, nowMs)
                when {
                    later != null && keys.isNotEmpty() -> espnStarts.record(keys, later, nowMs)
                    // A game moved before: kept on ESPN's start as it changes.
                    match.timeValid && match.startMs != null && espnStarts.has(entry.card.key) ->
                        espnStarts.record(listOf(entry.card.key), match.startMs, nowMs)
                }
                return
            }
            if (keys.isEmpty() || entry.tennis) return
            // Only once its own feeds have answered (fresh, not paused) without it, and at most once per SCHEDULE_CHECK_MS: a matched or
            // still-loading card costs no extra request, and the extra days are not polled while it stays unmatched.
            if (!cardFeeds.all { feed -> feeds[feed]?.let { it.fetched && !it.paused && it.isFresh(nowMs) } == true }) return
            val key = entry.card.key
            if (laterLookups[key]?.let { nowMs - it < SCHEDULE_CHECK_MS } == true) return
            val leagues = remembered[key]?.let(::listOf) ?: entry.leagues
            val extra = feedsOf(leagues, laterDates(nowMs)).filter { it !in cardFeeds }
            if (extra.isEmpty() || !fits(extra)) return
            needed += extra
            // Read once every extra day has answered (or paused) since this lookup was due.
            if (!extra.all { feed -> feeds[feed]?.let { it.paused || it.fetched && it.isFresh(nowMs) } == true }) return
            if (laterLookups.size >= MAX_REMEMBERED) laterLookups.clear()
            laterLookups[key] = nowMs
            val events = (cardFeeds + extra).flatMap { feed -> feeds[feed]?.takeIf { it.isFresh(nowMs) && !it.paused }?.events.orEmpty() }
                .distinctBy { it.eventId }
            matcher.laterMeeting(entry.card, events, nowMs)?.let { espnStarts.record(keys, it.startMs!!, nowMs) }
        }

        // #867: an unmatched live card with no start counts its cap from ESPN's kickoff of the pair's sole meeting in play or
        // over (yesterday or today, boards already loaded only), when earlier than its first sighting. Never a score.
        fun noteKickoff(entry: TrackedCard) {
            if (entry.card.startMs != null || entry.capKeys.isEmpty() || entry.tennis) return
            val leagues = remembered[entry.card.key]?.let(::listOf) ?: entry.leagues
            soleKickoff(entry.card, leagues)?.let { unconfirmed.noteStarted(entry.capKeys, it, nowMs) }
        }

        // A card's outcome: its feeds polled, and its match published, or it confirmed unmatched.
        fun settle(entry: TrackedCard, dates: List<LocalDate>, cardFeeds: List<ScoreFeed>, match: ScoreSnapshot?) {
            val card = entry.card
            noteStart(entry, cardFeeds, match)
            if (match == null) {
                noteKickoff(entry)
                needed += cardFeeds
                val sources = listOf(card.key) + entry.liveKeys
                if (sources.any { it in soleRecorded }) {
                    SportsLiveMatchedEvents.shared.forget(sources)
                    soleRecorded -= sources.toSet()
                }
                // Unmatched only once every feed it routes to has answered afresh without it (live.23 review H1): a feed
                // fetched before but stale (a re-track after minutes away) or paused (failing) says nothing about the game,
                // so the card keeps its last state, and no "no score" mark or ended estimate follows from it. Nor a card
                // asked on only some of its feeds over the budget (M4).
                if (card.key !in partial &&
                    cardFeeds.all { feed -> feeds[feed]?.let { it.fetched && !it.paused && it.isFresh(nowMs) } == true }
                ) {
                    markUnmatched(card.key)
                    if (!entry.tennis) sourceClock.noteUnmatched(entry.listings, nowMs)
                    noteNoGame(entry, cardFeeds, nowMs)
                } else if (card.key !in partial && cardFeeds.none { feed -> feeds[feed]?.let { it.failures > 0 || it.paused } == true }) {
                    awaiting += card.key
                }
                return
            }
            if (entry.liveKeys.isNotEmpty()) noEspnGames.forget(entry.liveKeys)
            unmatchedKeys -= card.key
            learnLogos(match)
            // #749 B4/B6: a sole-meeting match keeps every board it rests on polled (the other ESPN day too, so it does not
            // flap at Eastern midnight) and leaves no source clock, women's or remembered-league entry. #1228: it is recorded
            // on its game for the merge only (one ESPN game = one row), and forgotten once the card has no match.
            soleBoards[card.key]?.let { boards ->
                needed += cardFeeds
                boards.filter { it !in needed }.let { if (fits(it)) needed += it }
                matched[card.key] = match
                val sources = listOf(card.key) + entry.liveKeys
                SportsLiveMatchedEvents.shared.record(sources, match, nowMs)
                soleRecorded += sources
                return
            }
            (listOf(card.key) + entry.liveKeys).let { sources -> soleRecorded -= sources.toSet() }
            noteClock(entry, match, nowMs)
            // Matched: only the feeds holding the game (and any not fetched yet) keep polling, so a
            // late game does not also poll the next Eastern day all night.
            needed += cardFeeds.filter { feed ->
                val state = feeds[feed]
                state == null || !state.fetched || state.events.any { it.eventId == match.eventId }
            }
            matched[card.key] = match
            // Copies matched to one ESPN game merge on the next list build; a women's soccer game is never a men's
            // club's "my team" (live.23, TV report #10).
            val sources = listOf(card.key) + entry.liveKeys
            SportsLiveMatchedEvents.shared.record(sources, match, nowMs)
            unconfirmed.noteMatched(entry.capKeys)
            if (match.league.sport == "soccer" && ScoreMatcher.isWomenGame(match)) SportsLiveWomenGames.shared.record(sources, nowMs)
            if (match.league == EspnLeagueMap.SOCCER_ALL && match.leagueSlug != EspnLeagueMap.SOCCER_ALL.league &&
                SLUG.matches(match.leagueSlug) && card.key !in remembered
            ) {
                if (remembered.size >= MAX_REMEMBERED) remembered.clear()
                val own = EspnLeague("soccer", match.leagueSlug)
                remembered[card.key] = own
                // Its own feed starts now (budget allowing); soccer/all stays for this card until that feed has data.
                feedsOf(listOf(own), dates).let { if (fits(it)) needed += it }
            }
        }

        val union = trackedUnion()
        // Each card's own feeds (its leagues on its days; a matched card's only where its game is) are budgeted first, in
        // card order, before any card's extras (soccer/all, the college or women's league, ESPN's later days). live.23 RC7,
        // TV: those extras of the games ranked first took the slots of later live games' own feeds, so Bundesliga, La Liga
        // and Ligue 1 games in play were never polled while obscure leagues' fallbacks were.
        for (entry in union) {
            if (entry.piggyback) continue
            val own = feedsOf(remembered[entry.card.key]?.let(::listOf) ?: entry.leagues, datesFor(entry.card))
            val shown = raw[entry.card.key]
            // A card with no start whose game is in play keeps only the feeds that hold it (live.25 #226): after midnight
            // Eastern its game sits on yesterday's feed while today's, not asked yet, joins its days; on a full budget the
            // two no longer fitted and the score went though the game was still on. An in-play game is tonight's game, never
            // last night's final of a back-to-back pair (that one is POST): the R1 rule below still holds for any other.
            val playing = if (entry.card.startMs == null && shown?.state == ScoreState.IN) {
                own.filter { feed -> feeds[feed]?.events?.any { it.eventId == shown.eventId } == true }
            } else {
                emptyList()
            }
            val kept = when {
                shown == null -> own
                playing.isNotEmpty() -> playing
                else -> own.filter { feed ->
                    feeds[feed]?.let { !it.fetched || it.events.any { event -> event.eventId == shown.eventId } } ?: true
                }
            }
            if (fits(kept)) needed += kept
        }

        val piggybacks = ArrayList<TrackedCard>()
        for (entry in union) {
            if (entry.piggyback) {
                piggybacks += entry
                continue
            }
            val card = entry.card
            val dates = datesFor(card)
            val leagues = remembered[card.key]?.let(::listOf) ?: entry.leagues
            val cardFeeds = feedsOf(leagues, dates).toMutableList()
            // A card matched on its college or women's fallback stays held as its first match was (#639): both sides STRONG, and
            // the women's league only for its game near the card's start ([nearCardStart]), never a later meeting of the pair.
            val strict = entry.fallback != null && remembered[card.key] == entry.fallback
            // A remembered soccer league keeps soccer/all until its own feed has data; never a fallback the card is held to
            // (#740 review: the pair's men's game on soccer/all would land on the women's card).
            if (card.key in remembered && !strict && leagues.single().sport == "soccer" && cardFeeds.any { feeds[it]?.fetched != true }) {
                cardFeeds += feedsOf(listOf(EspnLeagueMap.SOCCER_ALL), dates)
            }
            // Over the budget: the feeds already budgeted for it (its own, above), else no score (never a stale one).
            if (!fits(cardFeeds)) {
                cardFeeds.retainAll { it in needed }
                // A card whose shown game sits in the feeds it kept is fully answered (live.24 RC review H1): an unrelated
                // day or fallback feed that did not fit never takes away a score it already has. A card with no start holds
                // its game only while it is in play or filed under ESPN's (Eastern) today (live.24 RC2 review R1): last night's
                // final of a back-to-back pair, on yesterday's feed alone, never stays on today's card.
                val shown = raw[card.key]
                val easternToday = Instant.ofEpochMilli(nowMs).atZone(EASTERN).toLocalDate()
                val holds = shown != null && cardFeeds.any { feed ->
                    feeds[feed]?.events?.any { it.eventId == shown.eventId } == true &&
                        (card.startMs != null || shown.state == ScoreState.IN || feed.date == easternToday)
                }
                if (!holds && feedsOf(leagues, dates).any { it !in cardFeeds }) {
                    partial += card.key
                    // A card with no start is matched across a league's days only with every day in (live.23 review M4:
                    // yesterday's feed alone would put last night's final of the pair on today's card): no score this round.
                    // #751: but today's final that is the pair's sole meeting today on every board loaded (never yesterday's),
                    // so the card never reads Probably live for hours while Results shows that final.
                    if (card.startMs == null) {
                        soleFinalToday(card, leagues)?.let { final -> settle(entry, dates, cardFeeds + holding(final), final) }
                            ?: noteKickoff(entry)
                        continue
                    }
                }
            }
            if (cardFeeds.isEmpty()) {
                // Debug builds name the skipped league so a TV run shows a full feed budget (live.23 RC6 missing scores).
                if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
                    android.util.Log.d("LiveScores", "no feed slot: ${leagues.joinToString { it.path }} live=${entry.live}")
                }
                continue
            }
            var match = when {
                entry.tennis -> matchOn(card, cardFeeds, tennis = true)
                // A generic American football or basketball card (live.24): the pro feed's games as any card's, the college
                // feed's with both sides STRONG, as the college fallback always was.
                entry.strictLeague != null -> matchOn(card, cardFeeds.filter { it.league != entry.strictLeague }, matcher)
                    ?: matchOn(card, cardFeeds.filter { it.league == entry.strictLeague }, strictMatcher)
                        ?.takeIf { !EspnLeagueMap.isWomenFallback(entry.strictLeague) || nearCardStart(card, it) }
                strict -> matchOn(card, cardFeeds, strictMatcher)?.takeIf { entry.fallback?.let(EspnLeagueMap::isWomenFallback) != true || nearCardStart(card, it) }
                else -> matchOn(card, cardFeeds, matcher)
            }
            // A soccer competition feed without the game: try soccer/all (shared, at its own cadence). Never for a card held
            // to both sides STRONG (#629, #639: it would match the women's feed again, or the men's game, loosely).
            if (match == null && entry.strictLeague == null && !strict && leagues.all { it.sport == "soccer" && it != EspnLeagueMap.SOCCER_ALL } &&
                cardFeeds.all { feed -> feeds[feed]?.let { it.fetched && !it.paused } == true }
            ) {
                val fallback = feedsOf(listOf(EspnLeagueMap.SOCCER_ALL), dates)
                if (fits(cardFeeds + fallback)) {
                    cardFeeds += fallback
                    match = matchOn(card, cardFeeds)
                }
            }
            // #749: a card routed by a sport it does not state, its game 45 min to 3 h from its start: only the pair's one meeting
            // that day on every board loaded. Never for a tennis card or one held to both sides STRONG.
            if (match == null && !entry.tennis && entry.strictLeague == null && !strict) match = soleMeetingNear(card, cardFeeds)
            // #751: a card with no start the matcher leaves alone (an inferred sport, #719 B3): today's final that is the pair's
            // sole meeting today, as over the budget above, so the budget never decides between Final and no answer.
            if (match == null && !entry.tennis && card.startMs == null) {
                match = soleFinalToday(card, leagues)?.also { final -> cardFeeds += holding(final).filter { it !in cardFeeds } }
            }
            // A bare "Basketball" / "Football" card its pro feed has answered without: the college feed
            // (#66), after every card's own feeds have their budget, while such a card is tracked.
            val fallback = entry.fallback
            if (match == null && fallback != null && card.key !in remembered &&
                cardFeeds.all { feed -> feeds[feed]?.let { it.fetched && !it.paused && it.isFresh(nowMs) } == true }
            ) {
                // Never the women's game of a pair its men's league plays today (live.23).
                if (EspnLeagueMap.isWomenFallback(fallback) && matcher.meets(card, cardFeeds.flatMap { feeds[it]?.events.orEmpty() })) {
                    settle(entry, dates, cardFeeds, null)
                    continue
                }
                needed += cardFeeds
                deferred += Deferral(entry, dates, cardFeeds, fallback)
                continue
            }
            settle(entry, dates, cardFeeds, match)
        }
        for (wait in deferred) {
            val key = wait.entry.card.key
            // Its college feed answered twice without it: dropped until the tracked cards change.
            if ((collegeMisses[key]?.second ?: 0) >= COLLEGE_MAX_MISSES) {
                settle(wait.entry, wait.dates, wait.cardFeeds, null)
                continue
            }
            val college = feedsOf(listOf(wait.fallback), wait.dates)
            // No budget left: no score for it this time, and not confirmed unmatched either.
            if (!fits(college)) continue
            // Both sides STRONG, on the college feed alone. The women's league only for its game within 3 h of the card's
            // own start (live.23 review B1): never another meeting of the pair, nor for an undated card.
            val match = matchOn(wait.entry.card, college, strictMatcher)
                ?.takeIf { !EspnLeagueMap.isWomenFallback(wait.fallback) || nearCardStart(wait.entry.card, it) }
            if (match != null) {
                // Matched there: the card is polled on its college feed alone from now on.
                if (remembered.size >= MAX_REMEMBERED) remembered.clear()
                remembered[key] = wait.fallback
                collegeMisses -= key
            } else {
                val answered = college.mapNotNull { feed -> feeds[feed]?.takeIf { it.fetched && it.isFresh(nowMs) }?.lastSuccessAt }
                if (answered.size == college.size) {
                    val fetch = answered.max()
                    val prior = collegeMisses[key]
                    if (prior?.first != fetch) {
                        if (collegeMisses.size >= MAX_REMEMBERED) collegeMisses.clear()
                        collegeMisses[key] = fetch to (prior?.second ?: 0) + 1
                    }
                }
            }
            settle(wait.entry, wait.dates, wait.cardFeeds + college, match)
        }
        // Cards that name no sport (#206): the polled feeds' games, both sides STRONG; no feed is asked for them.
        val polled = needed.toList()
        // #659 (verifier): a live-listed no-sport card asks for ESPN's soccer/all on its own days itself (after every card's
        // own feeds, within the budget), so whether it reads ESPN's later start never hangs on other cards' boards: no
        // LIVE <-> Starts flip when they leave the tracked set (Home vs the section, a sibling game ending). Read only by
        // [slippedMatch]; the near match above keeps to the boards polled for others (#206).
        for (entry in piggybacks) slipFeeds(entry)?.let { own -> if (fits(own)) needed += own }
        // #659 (review): with the board's last good answer while a retry is due or failing, up to [SLIP_STALE_MS] ([slipBoard]).
        val fresh by lazy { needed.toList().mapNotNull { feed -> feeds[feed]?.let { slipBoard(feed, it, nowMs) } } }
        for (entry in piggybacks) {
            val near = piggybackMatch(entry, polled)
            // #1228: a no-sport card's near match (sole meeting included) is recorded on its game, so its copies merge (one ESPN
            // game = one row); forgotten on the first pass it has none. Never a slipped start hint.
            val sources = listOf(entry.card.key) + entry.liveKeys
            if (near != null) {
                SportsLiveMatchedEvents.shared.record(sources, near, nowMs)
                soleRecorded += sources
            } else if (sources.any { it in soleRecorded }) {
                SportsLiveMatchedEvents.shared.forget(sources)
                soleRecorded -= sources.toSet()
            }
            val match = near ?: slippedMatch(entry, fresh) ?: continue
            // #659: a slipped listing's game is served as ESPN has it, found again each refresh; its start is never kept.
            // #749 B4/B6: a sole-meeting match keeps its boards polled and leaves no start or source clock behind.
            val sole = soleBoards[entry.card.key]
            if (sole != null) {
                sole.filter { it !in needed }.let { if (fits(it)) needed += it }
            } else {
                if (near != null) noteStart(entry, emptyList(), match)
                noteClock(entry, match, nowMs)
            }
            unmatchedKeys -= entry.card.key
            learnLogos(match)
            matched[entry.card.key] = match
        }
        // live.29 spine: the other demanded leagues' days, after every card's feeds.
        spinePlan?.rest?.forEach { feed -> if (fits(listOf(feed))) needed += feed }
        // A card no screen tracks any more keeps its last score, drawn at once if it is tracked again (live.23).
        val trackedKeys = tracked.value.values.flatten().mapTo(HashSet()) { it.card.key }
        for (key in raw.keys) {
            if (key in matched || key in trackedKeys) continue
            val last = lastDelayed[key] ?: continue
            if (kept.size >= MAX_REMEMBERED) kept.clear()
            kept[key] = KeptCard(last, nowMs)
        }
        raw = matched
        piggybackKeys = piggybacks.mapNotNullTo(HashSet()) { entry -> entry.card.key.takeIf { it in matched } }
        keptShown = if (kept.isEmpty()) emptyMap() else keptLocked(matched, nowMs)
        val playingKeys = playing.flatMapTo(HashSet()) { it.cardKeys }
        // #1031 D: a kept score drawn counts as matched (the matcher accepted it), so a card playing from it is held too.
        lastMatched.value = lastMatched.value.filterKeys { it in playingKeys } + keptShown.mapValues { (_, keptCard) -> keptCard.snapshot } + matched
        matchedStates.value = matched.values.associate { it.eventId to it.state }
        unmatchedOutput.value = unmatchedKeys.toSet()
        awaitingOutput.value = awaiting
        if (logos.revision.value != learnedBefore) saveLogos()
        prefetchLogos(matched.values)

        // Feeds no card needs: stop polling, but keep their state (last fetch, failures, Retry-After)
        // for a while, so switching between Home and the section does not refetch at once.
        (feeds.keys - needed).forEach { feed ->
            pollers.remove(feed)?.cancel()
            feeds.getValue(feed).let { if (it.retiredAt == null) it.retiredAt = nowMs }
        }
        feeds.values.removeAll { state -> state.retiredAt?.let { nowMs - it > RETAIN_RETIRED_MS } == true }
        for (feed in needed) {
            val state = feeds[feed]
            val revived = state?.retiredAt != null
            if (state == null) feeds[feed] = FeedState().also { fresh -> seedEarlyFailureLocked(feed, fresh) } else state.retiredAt = null
            if (pollers[feed]?.isActive == true) continue
            if (state == null || revived || restartStopped) pollers[feed] = pollerScope.launch { poll(feed, pollerScope) }
        }
        publishLocked()
    }

    /**
     * live.29 spine (#491, D4): [leagues]' plan at [nowMs]. In play: a fresh board in ESPN's window with a game IN, or a
     * matched game IN. Yesterday is wanted for a league in play there, and once per ESPN day for a league with a game in
     * play or an untimed live card ([SpineWindow.yesterdayWanted]).
     */
    private fun spinePlanLocked(leagues: List<SpineLeague>, nowMs: Long): SpinePlan {
        val window = EspnDay.window(nowMs)
        val yesterday = window.first()
        val inPlay = HashSet<EspnLeague>()
        val inPlayYesterday = HashSet<EspnLeague>()
        for ((feed, state) in feeds) {
            if (feed.date !in window || !state.fetched || state.paused || !state.isFresh(nowMs)) continue
            if (state.events.none { it.state == ScoreState.IN }) continue
            inPlay += feed.league
            if (feed.date == yesterday) inPlayYesterday += feed.league
        }
        raw.values.forEach { if (it.state == ScoreState.IN) inPlay += it.league }
        spineYesterdayAsked.values.removeAll { it != yesterday }
        for (entry in leagues) {
            val state = feeds[ScoreFeed(entry.league, yesterday)] ?: continue
            if (state.fetched && state.lastSuccessAt != null) spineYesterdayAsked[entry.league] = yesterday
        }
        val untimedLive = trackedUnion().filter { it.live && it.card.startMs == null }.flatMapTo(HashSet()) { it.leagues }
        val candidates = leagues.mapTo(HashSet()) { it.league }.filterTo(HashSet()) { it in inPlay || it in untimedLive }
        val wanted = SpineWindow.yesterdayWanted(candidates, inPlayYesterday, spineYesterdayAsked, nowMs)
        return SpineBudget.plan(leagues, ::inMySports, inPlay, wanted, nowMs, MAX_FEEDS)
    }

    /**
     * The leagues whose team lists are kept ([directoryLeagueOrder]): the inference lists, then those of the cards on
     * screen, then My sports, then followed teams'.
     */
    private fun directoryLeagues(
        cards: Map<String, List<TrackedCard>>,
        picked: MySports,
        followed: List<EspnLeague>
    ): List<EspnLeague> {
        // A bare "Basketball" card's women's college list too (item 4): two schools are told men's or women's by both lists.
        val onScreen = cards.values.flatten().flatMap { card ->
            card.leagues + listOfNotNull(
                card.fallback?.takeUnless(EspnLeagueMap::isWomenFallback),
                EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN.takeIf { card.fallback == EspnLeagueMap.COLLEGE_BASKETBALL }
            )
        }
        // The named My sports leagues' lists (#159, soccer competitions included) tell games with no league apart.
        return directoryLeagueOrder(onScreen + picked.feeds() + picked.teamListLeagues() + followed)
    }

    /**
     * The [kept] scores to draw (live.23): a tracked card's, while no feed it routes to has answered since it was kept,
     * and the matcher still pairs the card with that game (a wrong score is worse than none). A card matched, one of
     * whose feeds has answered (or failed) since, or one kept longer than [KeptScores.MAX_AGE_MS] ago loses its kept
     * score for good. Cards that name no sport and tennis get none.
     */
    private fun keptLocked(matched: Map<String, ScoreSnapshot>, nowMs: Long): Map<String, KeptCard> {
        kept.values.removeAll { nowMs - it.at > KeptScores.MAX_AGE_MS || it.servedAt?.let { at -> nowMs - at > ScoreCadence.LIVE_MS } == true }
        val shown = HashMap<String, KeptCard>()
        for (entry in trackedUnion()) {
            val key = entry.card.key
            val keptCard = kept[key] ?: continue
            val leagues = remembered[key]?.let(::listOf) ?: entry.leagues
            if (entry.piggyback || entry.tennis || key in matched ||
                feedsOf(leagues, datesFor(entry.card)).any { feed -> feeds[feed]?.lastAttemptAt?.let { it > keptCard.at } == true }
            ) {
                kept -= key
                continue
            }
            if (matcher.match(entry.card, listOf(keptCard.snapshot), nowMs) != null) shown[key] = keptCard
        }
        return shown
    }

    /** Both ESPN teams of a matched game: their logos, abbreviations and names, by ESPN identity. */
    private fun learnLogos(match: ScoreSnapshot) {
        logos.learn(match.league, match.home)
        logos.learn(match.league, match.away)
    }

    /** Matched games' logos and the known logos of tracked cards, each URL handed over once. */
    private fun prefetchLogos(matched: Collection<ScoreSnapshot>) {
        val urls = LinkedHashSet<String>()
        matched.forEach { event -> listOfNotNull(event.home.logo, event.away.logo).forEach { urls += TeamLogoUrls.scaled(it) } }
        for (entry in trackedUnion()) {
            val leagues = remembered[entry.card.key]?.let(::listOf) ?: (entry.leagues + listOfNotNull(entry.fallback))
            for (league in leagues) {
                for (side in listOf(entry.card.teams.home, entry.card.teams.away)) {
                    logos.resolve(league, side)?.let { urls += TeamLogoUrls.scaled(it.logo) }
                    logos.directory.resolve(league, side)?.let { urls += TeamLogoUrls.scaled(it.logo) }
                }
            }
        }
        // #1176: on a small or full heap a few logos per poll (the rest stay unmarked and follow on later polls).
        val fresh = urls.filter { it !in prefetched }.let { if (optionalWorkOneAtATime()) it.take(PACED_LOGO_BATCH) else it }
        if (fresh.isEmpty()) return
        if (prefetched.size + fresh.size > MAX_REMEMBERED) prefetched.clear()
        prefetched += fresh
        prefetch(fresh)
    }

    /**
     * Writes [logos] to its file a moment after the last change, off the poll path; a change made while
     * a write runs is written after it.
     */
    private fun saveLogos() {
        val file = logoFile ?: return
        logosDirty = true
        if (logoWrite?.isActive == true) return
        logoWrite = scope.launch(io) {
            while (logosDirty) {
                delay(LOGO_WRITE_DELAY_MS)
                logosDirty = false
                file.write(logos.encode())
            }
        }
    }

    /** #683: [entry]'s sources' listed starts against [match]'s, for their clocks ([SportsLiveSourceClock]); a tennis tour's order of play is no clock. */
    private fun noteClock(entry: TrackedCard, match: ScoreSnapshot, nowMs: Long) {
        if (!entry.tennis) sourceClock.note(entry.listings, match, nowMs)
    }

    /**
     * live.27 (TV reports #29-#36: team channels, replays and passes listed live as "A vs B"): a live card confirmed
     * unmatched on [cardFeeds] (every one answered afresh) is no game ESPN has when [hasNoEspnGame] says so; its sources go
     * to [noEspnGames], else leave it. Never a tennis card (matched by surname), never one its addon does not list live.
     */
    private fun noteNoGame(entry: TrackedCard, cardFeeds: List<ScoreFeed>, nowMs: Long) {
        if (entry.liveKeys.isEmpty() || entry.tennis) return
        if (hasNoEspnGame(entry.card, cardFeeds, nowMs)) {
            noEspnGames.record(entry.liveKeys, entry.card.teams, nowMs)
        } else {
            noEspnGames.forget(entry.liveKeys)
        }
    }

    /**
     * True when ESPN has no game today for [card] (live.27). Fails open (false) unless all of:
     * - one of its leagues (never soccer/all, which has no team list) has ESPN's (US Eastern) today among [cardFeeds], and
     *   the loaded team list of that league names each of its two sides as one team, two different teams;
     * - ESPN gives no later start for it ([espnStarts]: a game listed live too early is Upcoming's, not this);
     * - neither team plays on any fresh scoreboard at hand of the card's leagues, its own days (yesterday's too, for an
     *   undated card: a late game across Eastern midnight) and any other day polled (ESPN's tomorrow, for a later
     *   start): not by ESPN id, nor by any name the matcher reads ([ScoreMatcher.touches], even WEAK).
     * The caller has checked that every one of [cardFeeds] answered afresh (no stale, failed or paused feed). An untagged
     * soccer card ([NoEspnGame.isUntaggedSoccer], live.28) is read against every soccer scoreboard polled (no extra
     * request), and fails open while any of ESPN's today among them has not answered afresh.
     */
    private fun hasNoEspnGame(card: ScoreCard, cardFeeds: List<ScoreFeed>, nowMs: Long): Boolean {
        if (espnStarts.startOf(card.key, nowMs) != null) return false
        val easternToday = Instant.ofEpochMilli(nowMs).atZone(EASTERN).toLocalDate()
        val leagues = cardFeeds.map { it.league }.distinct()
        val untagged = NoEspnGame.isUntaggedSoccer(leagues)
        val boards = feeds.entries.filter { (feed, _) -> feed.league in leagues || untagged && feed.league.sport == "soccer" }
        fun FeedState.answered() = fetched && !paused && isFresh(nowMs)
        if (untagged && boards.any { (feed, state) -> state.retiredAt == null && feed.date == easternToday && !state.answered() }) return false
        val events = boards
            .filter { (_, state) -> state.answered() }
            .flatMap { it.value.events }
            .distinctBy { it.eventId }
        // The rule itself is NoEspnGame's, shared with the nightly accuracy run.
        return NoEspnGame.hasNone(card, leagues, { league -> cardFeeds.any { it.league == league && it.date == easternToday } }, logos.directory, events, matcher)
    }

    private fun markUnmatched(key: String) {
        if (unmatchedKeys.size >= MAX_REMEMBERED) unmatchedKeys.clear()
        unmatchedKeys += key
    }

    /** True when [league]'s games can be in My sports: its sport is in, and (beyond soccer) the league too. */
    private fun inMySports(league: EspnLeague): Boolean {
        val sport = MySport.ofEspn(league.sport) ?: return false
        if (sport !in sports.effectiveSports) return false
        if (sport == MySport.SOCCER) return true
        return MyLeague.ofFeed(league)?.let { it in sports.leaguesOf(sport) } ?: false
    }

    /**
     * A [TrackedCard.piggyback] card's game among the [polled] feeds (#206, release review): only for a card with a
     * start time, only on the feeds of its sport (the one a source names, else the sport whose loaded team list holds
     * both its sides), and only a game starting within [PIGGYBACK_NEAR_MS] of the card. A wrong sport's score is
     * worse than none, so a card no sport can be told for gets nothing. #719: a card whose sport no source states
     * ([ScoreCard.sportStated]) is matched only within [ScoreMatcher.TIE_BREAK_MS] (the matcher's own rule); a later game
     * is [slippedMatch]'s start hint.
     */
    private fun piggybackMatch(entry: TrackedCard, polled: List<ScoreFeed>): ScoreSnapshot? {
        val card = entry.card
        val start = card.startMs?.takeIf { card.hasTimeOfDay } ?: return null
        val sports = entry.piggybackSports
            ?: logos.directory.leaguesHolding(card.teams.home, card.teams.away).mapTo(HashSet()) { it.sport }
        if (sports.isEmpty()) return null
        val feeds = polled.filter { it.league.sport in sports }
        if (feeds.isEmpty()) return null
        // live.29 step 3 (#493): the pair meeting in two sports near the card's start (a multi-sport club) gets no score.
        if (sports.size > 1 && matcher.meetsInSeveralSports(card, feeds.flatMap { feed -> this.feeds[feed]?.events.orEmpty() })) return null
        return matchOn(card, feeds, strictMatcher)?.takeIf { match ->
            match.startMs != null && kotlin.math.abs(match.startMs - start) <= PIGGYBACK_NEAR_MS
        } ?: soleMeetingNear(card, feeds)
    }

    /**
     * #769: no source states [card]'s sport and its two names also play another one than soccer ([TeamDirectory.alsoPlays]):
     * a soccer game away from its own time may not be its game, whatever boards are loaded (none shows the other sport).
     */
    private fun alsoPlaysAnotherSport(card: ScoreCard): Boolean =
        !card.sportStated && logos.directory.alsoPlays(card.teams.home, card.teams.away, "soccer")

    /**
     * #749: a card whose sport is not stated, with no game within ±45 min: the pair's game within ±3 h on [cardFeeds] when it
     * is the pair's only meeting that ESPN day on every board loaded now, of every sport ([ScoreMatcher.soleMeetingNear];
     * a board counts once fetched, fresh and not paused). Null for a card that states its sport.
     */
    private fun soleMeetingNear(card: ScoreCard, cardFeeds: List<ScoreFeed>): ScoreSnapshot? {
        if (card.sportStated || cardFeeds.any { it.league.sport == "soccer" } && alsoPlaysAnotherSport(card)) return null
        val nowMs = now()
        val boards = feeds.filterValues { it.fetched && !it.paused && it.isFresh(nowMs) }
        val among = cardFeeds.flatMap { feed -> boards[feed]?.events.orEmpty() }
        if (among.isEmpty()) return null
        // #749 B1: no list holding the pair (none loaded yet, failed, evicted) gives none inside the matcher (±45 min).
        val held = logos.directory.leaguesHolding(card.teams.home, card.teams.away)
        val match = strictMatcher.soleMeetingNear(card, among, boards.values.flatMap { it.events }, held) { league, day -> ScoreFeed(league, day) in boards }
            ?: return null
        soleBoards[card.key] = strictMatcher.soleBoards(card, match, held)
        return match
    }

    /**
     * #751: a card with no start that its feeds did not answer (over the budget, or an inferred sport the matcher leaves
     * alone): its game when ESPN has it FINAL on (Eastern) today and it is the pair's sole meeting that day on every board
     * loaded now ([ScoreMatcher.soleFinalToday]; a board counts once fetched, fresh and not paused, whichever card it is
     * polled for). Its own [leagues]' today boards (and soccer/all's, for a soccer card), as Results reads today's finals.
     */
    private fun soleFinalToday(card: ScoreCard, leagues: List<EspnLeague>): ScoreSnapshot? {
        if (card.startMs != null || leagues.any { it.sport == "soccer" } && alsoPlaysAnotherSport(card)) return null
        val nowMs = now()
        val today = today()
        val boards = feeds.filterValues { it.fetched && !it.paused && it.isFresh(nowMs) }
        val own = if (leagues.isNotEmpty() && leagues.all { it.sport == "soccer" }) leagues + EspnLeagueMap.SOCCER_ALL else leagues
        val among = feedsOf(own.distinct(), listOf(today)).flatMap { feed -> boards[feed]?.events.orEmpty() }
        if (among.isEmpty()) return null
        val held = logos.directory.leaguesHolding(card.teams.home, card.teams.away)
        return strictMatcher.soleFinalToday(card, among, boards.values.flatMap { it.events }, held, today) { league, day -> ScoreFeed(league, day) in boards }
    }

    /**
     * #867: [soleFinalToday]'s boards on ESPN's yesterday and today ([ScoreMatcher.soleKickoff]): the kickoff of a card with no
     * start's sole meeting in play or over, for its cap clock only. Only boards already polled are read.
     */
    private fun soleKickoff(card: ScoreCard, leagues: List<EspnLeague>): Long? {
        if (card.startMs != null || leagues.any { it.sport == "soccer" } && alsoPlaysAnotherSport(card)) return null
        val nowMs = now()
        val today = today()
        val boards = feeds.filterValues { it.fetched && !it.paused && it.isFresh(nowMs) }
        val own = if (leagues.isNotEmpty() && leagues.all { it.sport == "soccer" }) leagues + EspnLeagueMap.SOCCER_ALL else leagues
        val among = feedsOf(own.distinct(), listOf(today.minusDays(1), today)).flatMap { feed -> boards[feed]?.events.orEmpty() }
        if (among.isEmpty()) return null
        val held = logos.directory.leaguesHolding(card.teams.home, card.teams.away)
        return strictMatcher.soleKickoff(card, among, boards.values.flatMap { it.events }, held, today) { league, day -> ScoreFeed(league, day) in boards }
    }

    /**
     * #659 (owner decision 2026-11-30, the simpler design): a live-listed no-sport card ([TrackedCard.slips]) whose clock is
     * hours early ("Simba vs Orlando Pirates" LIVE at 08:00Z, ESPN's kick-off 13:00Z) is served the pair's game ESPN has
     * later for its start only: Starting soon at ESPN's start while ESPN has it scheduled. #719 (owner decision 2026-12-02):
     * never LIVE or a score from it: once ESPN has it in play or final the card is shown as listed (no guard can see a
     * second sport ESPN does not cover: the truly live basketball derby must never read the football score). Found again
     * on every refresh and never kept ([espnStarts] untouched), so the card stays listed as it is (Live now, tracked) and
     * its alerts and keys are its listing's. Only when the game can be told to be the card's; otherwise none (classic LIVE,
     * ESPN-first Probably live):
     * - the loaded team lists do not hold the pair in two sports (a multi-sport club), nor is it one by [alsoPlaysAnotherSport];
     * - among every board at hand ([boards]: the card's own soccer/all days, [slipFeeds], and the feeds polled for other
     *   cards, answered afresh), of every sport and day, the pair meets once, both sides STRONG, more than
     *   [ScoreMatcher.TIE_BREAK_MS] (#719; was 3 h) and at most 14 h after the listed start
     *   ([ScoreMatcher.slippedMeeting]); nearer, [piggybackMatch] decides;
     * - its competition is surely not a women's or youth one ([ScoreMatcher.uncertainCompetition]);
     * - the game is on the card's own boards, every one of them answered afresh ([slipFeeds]: it asks for them itself), so
     *   the answer never depends on which other cards are tracked; another sport's or day's board can only veto it.
     */
    private fun slippedMatch(entry: TrackedCard, boards: List<SlipBoard>): ScoreSnapshot? {
        val card = entry.card
        val ownFeeds = slipFeeds(entry) ?: return null
        if (boards.isEmpty()) return null
        if (logos.directory.leaguesHolding(card.teams.home, card.teams.away).distinctBy { it.sport }.size > 1 || alsoPlaysAnotherSport(card)) return null
        val meeting = matcher.slippedMeeting(card, boards.flatMap { it.events }, ScoreMatcher.TIE_BREAK_MS) ?: return null
        // Only from the card's own boards ([slipFeeds], every one answered), whatever other cards poll: the answer never
        // hangs on them (other boards at hand can only veto, as a second meeting).
        val held = boards.associateBy { it.feed }
        if (ownFeeds.any { it !in held }) return null
        val board = ownFeeds.firstNotNullOfOrNull { feed -> held[feed]?.takeIf { b -> b.events.any { it.eventId == meeting.eventId } } } ?: return null
        val own = board.events.first { it.eventId == meeting.eventId }
        if (ScoreMatcher.uncertainCompetition(own)) return null
        // #719: a start hint only: a game in play or over is never served from a slip (nor, so, a held-over board's score).
        if (own.state != ScoreState.PRE) return null
        return own
    }

    /** #659: a board [slippedMatch] reads: its [events], fresh or its last good answer held over ([slipBoard]). */
    private class SlipBoard(val feed: ScoreFeed, val events: List<ScoreSnapshot>)

    /**
     * #659 (review): [feed]'s board for [slippedMatch]: fresh as for any card, or, while a retry is due or failing (not
     * paused), its last good answer for [SLIP_STALE_MS] after it landed, so one slow or failed fetch never flips a row from
     * Starting soon back to LIVE. Past that, or paused, none: the card is shown as listed until the board answers again.
     */
    private fun slipBoard(feed: ScoreFeed, state: FeedState, nowMs: Long): SlipBoard? {
        if (!state.fetched || state.paused) return null
        if (state.isFresh(nowMs)) return SlipBoard(feed, state.events)
        val success = state.lastSuccessAt ?: return null
        return SlipBoard(feed, state.events).takeIf { nowMs - success <= SLIP_STALE_MS }
    }

    /**
     * #659: the boards a live-listed no-sport card ([TrackedCard.slips]) with a timed start asks for itself: ESPN's soccer/all
     * on each ESPN (Eastern) day from the matcher's window before its start to 14 h after it. Null for any other card.
     */
    private fun slipFeeds(entry: TrackedCard): List<ScoreFeed>? {
        val card = entry.card
        if (!entry.slips || entry.liveKeys.isEmpty() || !card.hasTimeOfDay) return null
        val start = card.startMs ?: return null
        val first = Instant.ofEpochMilli(start - WINDOW_MS).atZone(EASTERN).toLocalDate()
        val last = Instant.ofEpochMilli(start + SLIP_AHEAD_MS).atZone(EASTERN).toLocalDate()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map { ScoreFeed(EspnLeagueMap.SOCCER_ALL, it) }.toList()
    }

    /** True when [match] starts within [WOMEN_FALLBACK_NEAR_MS] of [card]'s timed start (none: false). */
    private fun nearCardStart(card: ScoreCard, match: ScoreSnapshot): Boolean {
        val start = card.startMs?.takeIf { card.hasTimeOfDay } ?: return false
        val at = match.startMs ?: return false
        return kotlin.math.abs(at - start) <= WOMEN_FALLBACK_NEAR_MS
    }

    /**
     * True when the loaded [college] list holds both of [teams] as two schools and the [pro] list (if any) does not hold
     * both: a "Basketball" card of two schools (live.24), or a bare "Football" card of two schools (live.25, [pro] null:
     * soccer has no team list here). False while the lists are not loaded.
     */
    private fun schoolsOnly(college: EspnLeague, pro: EspnLeague?, teams: com.nuvio.tv.core.sportslive.TeamPair): Boolean {
        val directory = logos.directory
        val home = directory.resolve(college, teams.home) ?: return false
        val away = directory.resolve(college, teams.away) ?: return false
        if (home.id == away.id) return false
        if (pro == null) return true
        return directory.resolve(pro, teams.home) == null || directory.resolve(pro, teams.away) == null
    }

    private fun matchOn(card: ScoreCard, cardFeeds: List<ScoreFeed>, using: ScoreMatcher = matcher, tennis: Boolean = false): ScoreSnapshot? {
        val nowMs = now()
        // A card with no start is matched across ESPN's days: a league counts only once all its days are
        // in, so yesterday's final never stands alone while today's feed is loading, failing or paused.
        val usable = if (card.startMs != null) cardFeeds else cardFeeds.groupBy { it.league }.values
            .filter { days -> days.all { feed -> feeds[feed]?.let { it.isFresh(nowMs) && !it.paused } == true } }
            .flatten()
        val events = usable.flatMap { feed -> feeds[feed]?.takeIf { it.isFresh(nowMs) }?.events.orEmpty() }
            .distinctBy { it.eventId }
        return when {
            events.isEmpty() -> null
            tennis -> TennisMatcher.match(card, events)
            else -> using.match(card, events, now())
        }
    }

    /**
     * True when the feed's events may be shown: fetched no longer ago than twice its polling interval
     * (plus jitter). A feed that stopped polling (all final, a past day) keeps its events. After a pause
     * (the player, Home) a live feed is stale until it is fetched again, so no old score shows meanwhile.
     */
    private fun FeedState.isFresh(nowMs: Long): Boolean {
        val success = lastSuccessAt ?: return false
        // Only a warm copy so far: shown while younger than its limit.
        if (!fetched && nowMs - success > ScoreProvider.RECENT_MS) return false
        // Tier 1 H1: after a failure the interval is the backoff (up to Retry-After); a live score is cut sooner.
        return ScoreCadence.fresh(nowMs - success, intervalMs, failures, live = events.any { it.state == ScoreState.IN })
    }

    /** Millis until [feed]'s last live answer is too old to show after a failure ([ScoreCadence.LIVE_STALE_MS]); null: none. */
    private fun liveStaleInLocked(feed: ScoreFeed): Long? {
        val state = feeds[feed] ?: return null
        val success = state.lastSuccessAt ?: return null
        return ScoreCadence.liveStaleInMs(now() - success, state.failures, live = state.events.any { it.state == ScoreState.IN })
    }

    private fun publishLocked(off: Boolean = false) {
        if (off) {
            scoreDelay.apply(emptyMap(), 0L, now())
            nextRelease.value = null
            output.value = emptyMap()
            watchedOutput.value = emptyMap()
            holdOutput.value = null
            clearSpineLocked()
            return
        }
        // Nothing before the profile's spoiler settings are known (live.23): a protected score must never flash.
        if (!protectionLoaded) {
            output.value = emptyMap()
            watchedOutput.value = emptyMap()
            clearSpineLocked()
            return
        }
        // Read against the clock now, so a protection's 7 days run out without a settings change.
        val delay = ScoreWatch.delayMs(settingDelayMs, realTime, playing, nudgeSeconds)
        holdOutput.value = delay.takeIf { playing.isNotEmpty() && it > 0L }
        // A game first seen shows its score at once, except the games being watched (their picture runs behind).
        // #1031 C: the games being watched as every surface reads them, so a card of the game playing under another key is masked too.
        val watched = watchedLocked()
        val delayed = scoreDelay.apply(raw, delay, now(), holdFirstSeen = watched)
        val keepable = keepable(delayed, watched)
        // Scores, none keepable now (all protected or watched): an earlier write still waiting never goes to disk (L4).
        if (delayed.isNotEmpty() && keepable.isEmpty()) keptPending = null
        saveKept(keepable)
        lastDelayed = delayed
        val keptNow = keptServedLocked(watched)
        val shown = if (keptNow.isEmpty()) delayed else keptNow + delayed
        // The games being watched: no score and no clock from us; the broadcast shows its own (Q18).
        val served = if (watched.isEmpty()) shown else shown.mapValues { (_, event) -> if (event.eventId in watched) ScoreWatch.masked(event) else event }
        val stamping = protectionState.value.copy(nowMs = now())
        output.value = stamping.stampAll(served)
        watchedOutput.value = if (watched.isEmpty()) emptyMap() else stamping.stampAll(shown.filterValues { it.eventId in watched })
        // live.29: the one attach and the served statuses, from what was just served (never ahead of it).
        attachmentsOutput.value = SportsLiveSpineView.attachments(output.value, piggybackKeys)
        spineOutput.value = SportsLiveSpineView.project(output.value, scoreDelay.heldEvents)
        // A kept score leaves one poll after it was first served, even with no answer to replace it.
        val keptUntil = keptShown.values.mapNotNull { it.servedAt }.minOrNull()?.takeIf { keptNow.isNotEmpty() }?.let { it + ScoreCadence.LIVE_MS + 1 }
        nextRelease.value = listOfNotNull(scoreDelay.nextChangeAt, keptUntil).minOrNull()
    }

    /** live.29: no attachments or statuses (nothing served). */
    private fun clearSpineLocked() {
        attachmentsOutput.value = emptyMap()
        spineOutput.value = emptyMap()
    }

    /**
     * The kept scores to serve now (live.23), flagged [ScoreSnapshot.kept]: each for one poll at most from when it was
     * first served, and none of a game being watched (its picture runs behind; it keeps the delay's first-seen hold).
     * A live game's kept score is drawn without its clock, scorers and situation (live.23 review A4): it may be minutes
     * old, so only the score shows until the first fresh answer.
     */
    private fun keptServedLocked(watched: Set<String>): Map<String, ScoreSnapshot> {
        if (keptShown.isEmpty()) return emptyMap()
        val at = now()
        val served = HashMap<String, ScoreSnapshot>()
        for ((key, keptCard) in keptShown) {
            if (keptCard.snapshot.eventId in watched) continue
            val since = keptCard.servedAt ?: at.also { keptCard.servedAt = it }
            if (at - since > ScoreCadence.LIVE_MS) {
                kept -= key
                continue
            }
            served[key] = keptCard.snapshot.let { s ->
                if (s.state == ScoreState.IN) s.copy(kept = true, clockText = null, scorers = emptyList(), situation = null) else s.copy(kept = true)
            }
        }
        return served
    }

    /**
     * The [delayed] scores fit to keep on disk: never the games being watched (their picture runs behind) nor a
     * protected game (live.23 review): a hidden score is never written where it could be read back.
     */
    private fun keepable(delayed: Map<String, ScoreSnapshot>, watched: Set<String>): Map<String, ScoreSnapshot> {
        if (delayed.isEmpty()) return delayed
        val protection = protectionState.value.copy(nowMs = now())
        return delayed.filterValues { it.eventId !in watched && !protection.protects(it) }
    }

    /** Writes [shown] (the delayed scores, unmasked) to [keptFile] a moment after the last change, off the poll path. */
    private fun saveKept(shown: Map<String, ScoreSnapshot>) {
        val file = keptFile ?: return
        if (shown.isEmpty()) return
        keptPending = KeptWrite(shown, now(), keptProfile)
        if (keptWrite?.isActive == true) return
        keptWrite = scope.launch(io) {
            while (true) {
                delay(KEPT_WRITE_DELAY_MS)
                val pending = lock.withLock { keptPending.also { keptPending = null } } ?: break
                file.write(KeptScores.encode(pending.games, pending.at, pending.profile))
            }
        }
    }

    /**
     * ESPN's (US Eastern) day now: which scoreboards are past ([ScoreCadence]). live.29 step 3 (#520): not the device's own
     * day, so a TV ahead of US time keeps polling ESPN's yesterday while a late game there is still live.
     */
    private fun today(): LocalDate = EspnDay.of(now())

    /**
     * The scoreboard dates for [card]. ESPN files games under their US Eastern date, so a timed card
     * asks for the Eastern dates within ±3 h of its start (the neighbouring one near Eastern midnight).
     * A bare date asks for that date; no start: Eastern today and yesterday (the device's day plays no
     * part, see [ScoreMatcher]).
     * ESPN rejects `dates=A-B` ranges (HTTP 400, checked 2026-11-17), so each date is its own request.
     */
    internal fun datesFor(card: ScoreCard): List<LocalDate> {
        val start = card.startMs
        if (start == null) {
            val easternToday = Instant.ofEpochMilli(now()).atZone(EASTERN).toLocalDate()
            return listOf(easternToday, easternToday.minusDays(1))
        }
        if (!card.hasTimeOfDay) return listOf(Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).toLocalDate())
        return listOf(
            Instant.ofEpochMilli(start - WINDOW_MS).atZone(EASTERN).toLocalDate(),
            Instant.ofEpochMilli(start + WINDOW_MS).atZone(EASTERN).toLocalDate()
        ).distinct()
    }

    /** ESPN's (US Eastern) today and tomorrow at [nowMs]: where a game listed live too early is found (live.20). */
    private fun laterDates(nowMs: Long): List<LocalDate> {
        val today = Instant.ofEpochMilli(nowMs).atZone(EASTERN).toLocalDate()
        return listOf(today, today.plusDays(1))
    }

    private fun feedsOf(leagues: List<EspnLeague>, dates: List<LocalDate>): List<ScoreFeed> =
        leagues.flatMap { league -> dates.map { ScoreFeed(league, it) } }

    companion object {
        /** #1209: as long as the truth hub's live hold (SportsLiveTruthConfig liveHoldMs): a return within it finds fresh scores. */
        const val RETURN_GRACE_MS = 3 * 60_000L

        /**
         * #659: no source of [item] names a sport, not even one with no ESPN feed ("Handball", "Futsal"): its sport words
         * are none or generic ("Other Sports" with or without a symbol), and neither its title, genres, description nor
         * catalog names another sport ([SportsLiveSportKind.namesOtherSport]).
         */
        internal fun namesNoSport(item: SportsLiveItem): Boolean = (listOf(item) + item.alternates).all { source ->
            SportsLiveTeams.knownSport(source).let { it == null || SportsLiveTeams.isGenericSport(SportsLiveDisplayText.label(it) ?: it) } &&
                (listOf(source.sport, source.meta.name, source.meta.description, source.catalogName) + source.meta.genres)
                    .none { SportsLiveSportKind.namesOtherSport(it) }
        }

        /**
         * Whether [track] would follow [item] for a score at all (live.25 #226): a game a feed covers by its league, a
         * tennis match, or two sides with no sport anywhere (#206). False for a race, a fight card or any sport with no
         * score feed, which therefore never gets a score: it reads just "Live", never "Live · No score yet". Mirrors
         * [track]'s choices without its directory work.
         */
        fun hasScoreFeed(item: SportsLiveItem, directory: TeamDirectory = TeamDirectory.shared): Boolean {
            if (ScoreCard.from(item) == null) return false
            val sources = listOf(item) + item.alternates
            if (CoveredLeagues.of(item, directory, compute = false).isNotEmpty() || sources.any { EspnLeagueMap.tennisLeaguesFor(it).isNotEmpty() }) return true
            return !item.isChannel && item.teams != null && sources.none { SportsLiveSportKind.tagOf(it) != null }
        }

        /** [track] screen ids. */
        const val SCREEN_HOME = "home"
        const val SCREEN_SECTION = "sports_live"
        /** The player's live games panel, tracked only while it is open. */
        const val SCREEN_PLAYER_PANEL = "player_panel"
        /** Followed teams' live games, tracked for alerts (#42) while the app is in the foreground. */
        const val SCREEN_ALERTS = "alerts"
        /** The game a player plays, tracked while that player is started, for its full-time toast (#60). */
        const val SCREEN_PLAYER_NOW = "player_now"
        /** live.29: the truth hub's demanded rows ([demandSpine]). */
        const val SCREEN_SPINE = "spine"

        /** #1178: how long the first poll of an app session waits for Home to settle ([settleMs]). */
        internal const val SETTLE_MS = 35_000L

        private const val WINDOW_MS = 3 * 60 * 60 * 1000L
        /** The women's-league fallback's game is at most this far from the card's start (live.23 review B1). */
        private const val WOMEN_FALLBACK_NEAR_MS = 3 * 60 * 60 * 1000L
        private const val MAX_REMEMBERED = 2_000
        /**
         * Feeds polled at once, at most; followed teams' games claim theirs first (and poll faster while live). 32, not 16
         * (live.23 TV, Saturday 2026-11-21: 82 live games across ~20 leagues; at 16, Serie A, Bundesliga, La Liga, Ligue 2
         * and college football got no slot). Feeds without a live game poll every 5 min, so the extra load is mostly live.
         */
        internal const val MAX_FEEDS = 32
        private const val RETAIN_RETIRED_MS = 10 * 60_000L
        /** #646: how long a game's first final (and last not-final) time is kept once the lists are full: past any hold. */
        private const val FINALS_KEEP_MS = 36 * 60 * 60_000L
        /** #650: how soon a page asks again whether a game being watched still is ([withheldResults]). */
        internal const val WATCHED_RECHECK_MS = 15_000L
        private const val LOGO_WRITE_DELAY_MS = 2_000L
        /** The kept scores are written at most this often (live.23). */
        internal const val KEPT_WRITE_DELAY_MS = 10_000L
        /** Feeds fetched ahead when scores are first collected (live.23). */
        internal const val PREWARM_FEEDS = 6
        /** #1176: logos handed to the image loader per poll while optional work is paced. */
        internal const val PACED_LOGO_BATCH = 4
        private const val COLLEGE_MAX_MISSES = 2
        /** The logo directory waits this long after polling starts, so the first scoreboards go first. */
        internal const val DIRECTORY_START_DELAY_MS = 2_000L
        /** "Retry now" at most this often, and never on a feed asked for within this long. */
        internal const val RETRY_MIN_INTERVAL_MS = 30_000L

        /** [prefetchUpcoming]: each feed at most once in this time (#143). */
        internal const val UPCOMING_PREFETCH_EVERY_MS = 15 * 60_000L
        /** Scores Off: how often a live card's ESPN start is read again ([checkSchedules]). */
        internal const val SCHEDULE_CHECK_MS = 15 * 60_000L

        /** How far from a feed-less card's start its game may start ([piggybackMatch]): the matcher's own window. */
        internal const val PIGGYBACK_NEAR_MS = 3 * 60 * 60_000L
        /** #659: how far after a no-sport card's listed start its slipped game may be ([ScoreMatcher.slippedMeeting]'s window). */
        private const val SLIP_AHEAD_MS = 14 * 60 * 60_000L
        /** #659 (review): how long a no-sport card's board's last good answer stands while its fetches fail ([slipBoard]). */
        internal const val SLIP_STALE_MS = 30 * 60_000L
        private val SLUG = Regex("""[a-z0-9._-]+""")

        /**
         * [scheduleOnly], but a postponed or cancelled game keeps its approved word as its clock text, so a Scores Off
         * profile can be told ([SportsLiveOffStatus.approvedOffWord]); anything else the feed says about it is dropped.
         */
        internal fun statusOnly(event: ScoreSnapshot): ScoreSnapshot =
            scheduleOnly(event).let { if (event.state == ScoreState.OFF) it.copy(clockText = SportsLiveOffStatus.approvedOffWord(event.clockText)) else it }

        /** [event] with no score: no points, clock, scorers, situation or record (Scores Off reads starts only). */
        internal fun scheduleOnly(event: ScoreSnapshot): ScoreSnapshot = event.copy(
            clockText = null, isFinal = false, scorers = emptyList(), situation = null,
            home = event.home.copy(score = null, linescores = emptyList(), record = null, form = null),
            away = event.away.copy(score = null, linescores = emptyList(), record = null, form = null)
        )
        private val EASTERN: ZoneId = EspnDay.ZONE

        /**
         * The team lists asked for, in order: the leagues an unrouted two-team card may be inferred into (#132 P4) first,
         * small lists kept a week, so a pass bounded to [TeamDirectorySync.MAX_PER_PASS] never leaves inference without
         * one (live.20); then [others] in their order. Only leagues the directory covers, each once.
         */
        internal fun directoryLeagueOrder(others: List<EspnLeague>): List<EspnLeague> =
            (SportsLiveSportInference.leagues + others).filter(TeamDirectory::covers).distinct()

        /**
         * [source], kept alive by a settings read error (L8, live.23 review): an error before the first value gives the
         * profile defaults (protective: "Hide my teams' results until I reveal" on), so scores still show; a later error keeps the last value.
         */
        internal fun protectionOrDefaults(source: Flow<SpoilerProtection>): Flow<SpoilerProtection> {
            var last: SpoilerProtection? = null
            return source.onEach { last = it }.catch { error ->
                if (error is CancellationException) throw error
                emit(last ?: SpoilerProtection(myTeamsResults = SportsLivePreferencesDataStore.MY_TEAMS_RESULTS_HIDDEN_DEFAULT))
            }
        }

        /** A followed team's stored "sport/league", as a league; null when it has none. */
        internal fun leagueOfPath(path: String?): EspnLeague? =
            path?.split('/')?.takeIf { it.size == 2 && it.all(String::isNotBlank) }?.let { EspnLeague(it[0], it[1]) }
    }
}

/** What a screen calls to have its cards scored: [track] the cards it shows, [untrack] when it leaves. */
interface LiveScoreTracking {
    fun track(screenId: String, cards: List<SportsLiveItem>)
    fun untrack(screenId: String)
}
