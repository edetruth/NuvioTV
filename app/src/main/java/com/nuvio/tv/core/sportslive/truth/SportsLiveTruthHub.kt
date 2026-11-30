package com.nuvio.tv.core.sportslive.truth

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveGameWatch
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlerts
import com.nuvio.tv.core.sportslive.identify.TeamIdentityBook
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.scores.EspnFeedFamily
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineDemand
import com.nuvio.tv.core.sportslive.scores.SpineHold
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.core.sportslive.scores.WatchingNow
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.data.local.SportsLiveTruthUntimedFiles
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.sportslive.SportsLiveCompute
import com.nuvio.tv.ui.screens.sportslive.SportsLiveTruthLinks
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * live.29 step 5 (plan §1.3, #532): the one holder of the truth pass, per profile. Every surface demands the rows it
 * renders ([demand], by [DemandScope]) and says when it is hidden ([setVisible]); the hub hands the visible scopes' rows
 * to the score repository's spine ([LiveScoresRepository.demandSpine]), judges every scope's rows, chains
 * [SpineHold.apply] -> [SpineReturn.apply] -> [SportsLiveTruth.compute] over one shared [TruthMemory], and publishes the
 * [TruthSnapshot] that surfaces read through [current] (`snapshot.at(now)`).
 *
 * - **Idle under the classic list** ([LiveNowLogic.CLASSIC], the default until step 11): no demand reaches the repository,
 *   no pass runs, no link check is made; classic polling is unchanged. The list is read per profile (review F6).
 * - **Per profile** (F3): a profile switch cancels the running pass, drops the old profile's memory and demand, publishes
 *   an empty WARMING snapshot of the new profile and rebuilds; [truth] and [current] never hand out another profile's
 *   snapshot, and nothing the repository still holds for another profile is read ([LiveScoresRepository.spineProfile]).
 *   The untimed rows' first sightings are kept per profile across restarts ([TruthUntimedStore]).
 * - **A hidden screen** (the player over Live now) keeps its rows judged (back from the player needs them) but no longer
 *   polled or link-checked (review F8).
 * - **Scores Off**: only what C-start may tell is read (a start, a postponement), and no ESPN outage state (review F5, F7).
 * - **Recompute** on a demand or visibility change, a served status, an attach, a no-match, the Scores setting, a link
 *   verdict, a no-game verdict, a player starting or stopping, a board's answer or failure, and a wake at the earlier of
 *   the pass's, the hold's and the return's next change (or ESPN being called down). Conflated; on [SportsLiveCompute],
 *   never the main thread. A pass that changes nothing but its time is not published (review F10).
 * - **Link checks** (plan §1.6): while Live Now or Home is shown, a game past its usual length that ESPN does not decide
 *   and never saw in play has its freshly resolved link looked at, whichever screen is open.
 * - Debug builds log each pass under [SportsLiveDebugTiming.TAG] (`sportsOpen stage=truth`): the onn budget (§5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class SportsLiveTruthHub internal constructor(
    private val scores: LiveScoresRepository,
    private val health: EspnFeedHealth,
    /** The "Live Now: classic list" choice of a profile. */
    private val logicFor: (Int?) -> Flow<LiveNowLogic>,
    /** The active profile. */
    private val profile: StateFlow<Int?>,
    private val hubScope: CoroutineScope,
    private val now: () -> Long,
    /** The config ([SportsLiveTruthConfig.parse] of the bundled file), read once off the main thread. */
    private val configSource: () -> SportsLiveTruthConfig = { SportsLiveTruthConfig.DEFAULT },
    /** Remembered finals (device-wide; gated per profile by the pass). */
    private val endedGames: SportsLiveEndedGames = SportsLiveEndedGames(),
    /** Stateful "ESPN has no game" verdicts (live.27): Other streams. */
    private val noEspnGames: SportsLiveNoEspnGames = SportsLiveNoEspnGames(),
    private val links: TruthLinks = TruthLinks.NONE,
    /** What plays now: a player's session pauses the boards (§1.5). */
    private val watching: WatchingNow = WatchingNow(),
    /** The full player or dual screen is on, whatever it plays (a film too, review F9). */
    private val playerOpen: Flow<Boolean> = flowOf(false),
    private val untimedStore: TruthUntimedStore = TruthUntimedStore.NONE,
    /** Debug timing lines (onn measurement). */
    private val timing: (() -> String) -> Unit = {},
    /** #605 (review F5): whether the lists place a row in no sport, even by its teams ([TruthInputs.untagged]). */
    private val untagged: (SportsLiveItem) -> Boolean = SportsLiveUnidentified::isUntagged,
    /**
     * #605 (review F5): the lists' team placement changing (the team directory loaded, a #168 identity found): a pass, so a
     * row read as no sport before it gets its sport at once.
     */
    private val placementChanges: Flow<Long> =
        combine(TeamDirectory.shared.revision, TeamIdentityBook.shared.revision) { directory, identities -> directory * 31 + identities },
    /** live.29 step 7b (G4a): the players' game-end rule reads the ESPN-first truth from here; null (tests): none. */
    gameWatch: SportsLiveGameWatch? = null
) {
    @Inject
    constructor(
        scores: LiveScoresRepository,
        health: EspnFeedHealth,
        prefs: SportsLivePreferencesDataStore,
        profiles: ProfileManager,
        links: SportsLiveTruthLinks,
        untimed: SportsLiveTruthUntimedFiles,
        alerts: SportsLiveAlerts,
        @ApplicationContext context: Context
    ) : this(
        scores = scores,
        health = health,
        logicFor = prefs::liveNowLogicOf,
        profile = profiles.activeProfileId,
        hubScope = CoroutineScope(SupervisorJob() + SportsLiveCompute.dispatcher),
        now = System::currentTimeMillis,
        configSource = bundledConfig(context),
        endedGames = SportsLiveEndedGames.shared,
        noEspnGames = SportsLiveNoEspnGames.shared,
        links = links,
        watching = WatchingNow.shared,
        playerOpen = playerOpenOf(alerts),
        untimedStore = untimed,
        timing = SportsLiveDebugTiming::log,
        gameWatch = SportsLiveGameWatch.shared
    )

    @Volatile
    private var config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT

    private val snapshotState = MutableStateFlow(TruthSnapshot.warming(now(), profile.value))

    /** The last published snapshot, as built (it may lag a profile switch by a moment: read [truth] or [current]). */
    val snapshot: StateFlow<TruthSnapshot> = snapshotState.asStateFlow()

    /** The active profile's snapshot, as built: a WARMING one while the hub has not rebuilt for a profile just switched to. */
    val truth: Flow<TruthSnapshot> = combine(snapshotState, profile) { built, pid ->
        if (built.profileId == pid) built else TruthSnapshot.warming(now(), pid)
    }.distinctUntilChanged()

    /**
     * live.29 step 6 (#528): what Live now draws: the active profile's snapshot ([truth]) while that profile runs the
     * ESPN-first list, null under the classic list. Declared after [truth], which it reads.
     */
    val liveNowTruth: Flow<TruthSnapshot?> = profile
        // Keyed on the profile with its own choice (review #528 L4): a switch emits nothing until the new profile's list
        // is known, never the old choice's lanes for the new profile.
        .flatMapLatest { pid -> logicFor(pid).map { pid to it } }
        .distinctUntilChanged()
        .flatMapLatest { (pid, mode) -> if (mode == LiveNowLogic.ESPN_FIRST) truth.filter { it.profileId == pid } else flowOf<TruthSnapshot?>(null) }

    /** [snapshot] read at [nowMs] with the hub's config ([TruthSnapshot.at]). */
    fun at(snapshot: TruthSnapshot, nowMs: Long): TruthSnapshot = snapshot.at(nowMs, config)

    /**
     * live.29 step 7 (#524): [liveNowTruth]'s latest value, for readers that are no flow (the players' game end, the
     * ready keeper): null under the classic list. Collected from its first read on, in the hub's scope.
     */
    val liveNowTruthNow: StateFlow<TruthSnapshot?> by lazy { liveNowTruth.stateIn(hubScope, SharingStarted.Eagerly, null) }

    /**
     * live.29 #533 (review L1): the active profile's list choice as read, null until it is: a reader that must not act
     * classic before it knows (the alerts) waits while it is null.
     */
    val liveNowLogicNow: StateFlow<LiveNowLogic?> by lazy {
        profile.flatMapLatest { pid -> logicFor(pid) }.distinctUntilChanged().stateIn<LiveNowLogic?>(hubScope, SharingStarted.Eagerly, null)
    }

    /** [liveNowTruthNow] read now ([at]); null under the classic list. */
    fun liveNowTruthAt(nowMs: Long = now()): TruthSnapshot? = liveNowTruthNow.value?.let { at(it, nowMs) }

    init {
        // live.29 G4a: the players' game end reads the ESPN-first truth, collected from the start so the first failure
        // already knows the list (tests pass no watch: nothing collected).
        gameWatch?.let { watch ->
            liveNowTruthNow
            watch.truthNow = { liveNowTruthAt() }
        }
    }

    /** The active profile's snapshot read at [nowMs] ([TruthSnapshot.at]); WARMING for a profile not rebuilt yet. */
    fun current(nowMs: Long = now()): TruthSnapshot {
        val pid = profile.value
        val built = snapshotState.value
        return if (built.profileId != pid) TruthSnapshot.warming(nowMs, pid) else built.at(nowMs, config)
    }

    // The demand, per scope, of one profile. Guarded by [demandLock]: surfaces call [demand] from any thread.
    private val demandLock = Any()
    private var demandPid: Int? = profile.value
    private val byScope = HashMap<DemandScope, List<SportsLiveItem>>()
    private val hidden = HashSet<DemandScope>()
    /** Every scope's rows: judged. */
    private var allDemand = SpineDemand()
    /** The shown scopes' rows: polled and link-checked. */
    private var shownDemand = SpineDemand()
    private val demandVersion = MutableStateFlow(0L)

    /**
     * [scope] now renders [rows] (empty: none) for [profileId] (the active profile by default). A call for a profile that
     * is not the active one (a screen still building for, or leaving, the profile switched from) is ignored. Cheap: under
     * the classic list it is only kept.
     */
    fun demand(scope: DemandScope, rows: List<SportsLiveItem>, profileId: Int? = profile.value) {
        synchronized(demandLock) {
            if (!ownLocked(profileId)) return
            if (byScope[scope].orEmpty() == rows) return
            if (rows.isEmpty()) byScope -= scope else byScope[scope] = rows
            allDemand.set(scope, rows)
            shownDemand.set(scope, if (scope in hidden) emptyList() else rows)
        }
        demandVersion.update { it + 1 }
    }

    /**
     * [scope]'s screen is shown or hidden (the player over it, another screen, the background): a hidden scope's rows
     * stay judged but are no longer polled nor link-checked (review F8). Scopes start shown.
     */
    fun setVisible(scope: DemandScope, visible: Boolean, profileId: Int? = profile.value) {
        synchronized(demandLock) {
            if (!ownLocked(profileId)) return
            val changed = if (visible) hidden.remove(scope) else hidden.add(scope)
            if (!changed) return
            shownDemand.set(scope, if (visible) byScope[scope].orEmpty() else emptyList())
        }
        demandVersion.update { it + 1 }
    }

    /** True when [profileId]'s demand may be kept now (starting afresh for a profile just switched to). */
    private fun ownLocked(profileId: Int?): Boolean {
        if (profileId == demandPid) return true
        if (profileId != profile.value) return false
        resetDemandLocked(profileId)
        return true
    }

    private fun resetDemandLocked(pid: Int?) {
        demandPid = pid
        byScope.clear()
        hidden.clear()
        allDemand = SpineDemand()
        shownDemand = SpineDemand()
    }

    // The pass's state: touched only by the one collector below (collectLatest joins the previous run before the next).
    private var memory = TruthMemory()
    private var holdShown: Map<String, SpineStatus> = emptyMap()
    private var lastStatuses: Map<String, SpineStatus> = emptyMap()
    private var returnState = SpineReturn.State()
    private var pushedVersion = -1L
    private var spineDemanded = false
    private var lastUntimed: Map<String, Long>? = null
    private var wasOff = false
    private val wakeAt = MutableStateFlow<Long?>(null)

    // #628 stage A2: a section's cold open holds the first pass (1-3 s of CPU on the onn, beside its first board) until
    // [releaseFirstPass] or this time. The boards are asked at once; only the judging waits, and only while no demanded
    // row has a status yet: nothing shown ever reads older than before, the rows just stay Checking a little longer.
    @Volatile
    private var passesHeldUntil = 0L

    /** #628 A2: the first pass waits until [untilMs] at the latest (a section open, before its first Live now board). */
    fun holdFirstPass(untilMs: Long) {
        passesHeldUntil = untilMs
    }

    /** #628 A2: the section's first Live now board is built: a held pass runs now. */
    fun releaseFirstPass() {
        if (passesHeldUntil == 0L) return
        passesHeldUntil = 0L
        tick.update { it + 1 }
    }
    private val tick = MutableStateFlow(0L)

    /** The ESPN-first list runs (a pass may run, links are checked here). */
    @Volatile
    private var running = false

    init {
        hubScope.launch {
            config = configSource()
            // The list of the profile it belongs to: never a new profile paired with the last one's choice (review F6).
            profile.flatMapLatest { pid -> logicFor(pid).distinctUntilChanged().map { pid to it } }
                .distinctUntilChanged()
                .collectLatest { (pid, mode) ->
                    reset(pid)
                    if (mode != LiveNowLogic.ESPN_FIRST) {
                        if (spineDemanded) scores.demandSpine(emptyList())
                        spineDemanded = false
                        return@collectLatest
                    }
                    runFor(pid)
                }
        }
    }

    private fun reset(pid: Int?) {
        synchronized(demandLock) { if (demandPid != pid) resetDemandLocked(pid) }
        memory = TruthMemory()
        holdShown = emptyMap()
        lastStatuses = emptyMap()
        returnState = SpineReturn.State()
        pushedVersion = -1L
        checkingSince = emptyMap()
        lastUntimed = null
        wasOff = false
        wakeAt.value = null
        snapshotState.value = TruthSnapshot.warming(now(), pid)
    }

    /** #596 / #505 gate: when each row now Checking started it (row key -> ms), for the debug timing line. */
    private var checkingSince: Map<String, Long> = emptyMap()

    /**
     * #505's "Checking p95 <= 4 s": for each row that leaves Checking in this pass, how long it waited and what it became
     * ("2300:answered"), for the pass's debug timing line (no key or title: no addon detail). A row that left the list is
     * forgotten silently.
     */
    private fun checkingEnds(snapshot: TruthSnapshot, nowMs: Long): List<String> {
        val ends = ArrayList<String>()
        val next = HashMap<String, Long>()
        for ((key, game) in snapshot.games) {
            val since = checkingSince[key]
            if (game.status is TruthStatus.Checking) {
                next[key] = since ?: nowMs
            } else if (since != null) {
                val became = when (val status = game.status) {
                    is TruthStatus.Confirmed -> "answered"
                    is TruthStatus.Probably.Live -> if (game.why == WhyCode.SPINE_DOWN) "unavailable" else "probably"
                    else -> status.javaClass.simpleName
                }
                ends += "${nowMs - since}:$became"
            }
        }
        checkingSince = next
        return ends
    }

    private class Served(
        val statuses: Map<String, SpineStatus>,
        val attachments: Map<String, SpineAttachment>,
        val unmatched: Set<String>,
        val profileId: Int?
    )

    private class Side(
        val settings: ScoreSettings,
        val dead: Map<String, Long>,
        val endedKeys: Set<String>,
        val playing: Playing
    )

    /** What plays: the card keys the players play, and whether any player (a film too) is on. */
    private data class Playing(val keys: Set<String>, val any: Boolean)

    private class Latest(val served: Served, val side: Side, val polling: Boolean)

    private suspend fun runFor(pid: Int?) {
        memory = TruthMemory.restored(untimedStore.read(pid))
        lastUntimed = memory.firstSeenUntimed
        running = true
        try {
            runPasses(pid)
        } finally {
            running = false
        }
    }

    private suspend fun runPasses(pid: Int?) {
        coroutineScope {
            val runScope = this
            launch {
                wakeAt.collectLatest { at ->
                    if (at == null) return@collectLatest
                    delay((at - now()).coerceAtLeast(0L))
                    // Cleared first: a pass that arms the very same time again (the wall clock stepped back) still wakes (F13).
                    wakeAt.compareAndSet(at, null)
                    tick.update { it + 1 }
                }
            }
            // A trigger only: the pass reads the values itself, tag first (fix-check r3).
            // #596: the cards whose own boards are being asked (an answer can still come) are a trigger too.
            val served = combine(scores.spineStatus, scores.attachments, scores.unmatched, scores.spineProfile, scores.awaiting) { statuses, attachments, unmatched, owner, _ ->
                Served(statuses, attachments, unmatched, owner)
            }
            // Only what the pass reads: a player's distance behind live is no trigger (review F10).
            val playing = combine(
                watching.state.map { sessions -> Playing(sessions.values.flatMapTo(HashSet()) { it.cardKeys }, sessions.isNotEmpty()) },
                playerOpen
            ) { sessions, open -> sessions.copy(any = sessions.any || open) }.distinctUntilChanged()
            val side = combine(scores.settings, links.dead, links.endedKeys, noEspnGames.revision, playing) { settings, dead, ended, _, plays ->
                Side(settings, dead, ended, plays)
            }
            // A board's answer or failure once the repository recorded it (review F11), and the scoreboards' health changing
            // between failing and answering (ESPN called down), never every answer (F10).
            val boards = health.feeds.map { feeds ->
                feeds.filterKeys { it.family != EspnFeedFamily.SUMMARY }.mapValues { (_, feed) -> feed.failing to (feed.lastSuccessAt != null) }
            }.distinctUntilChanged()
            val feedsChanged = combine(scores.spineFeedsVersion, scores.polling, boards, placementChanges) { _, polling, _, _ -> polling }
            combine(demandVersion, served, side, feedsChanged, tick) { _, servedNow, sideNow, polling, _ ->
                Latest(servedNow, sideNow, polling)
            }.conflate().collect { latest ->
                try {
                    recompute(pid, latest, runScope)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A pass that fails keeps the last snapshot; the next trigger tries again (never a crash).
                    timing { "sportsOpen stage=truth error=${e.javaClass.simpleName}" }
                }
            }
        }
    }

    private suspend fun recompute(pid: Int?, latest: Latest, runScope: CoroutineScope) {
        val nowMs = now()
        val startedAt = System.nanoTime()
        val cfg = config
        val demand = synchronized(demandLock) {
            if (demandPid == pid) {
                Demand(allDemand.rows(), shownDemand.rows(), byScope.keys - hidden, demandVersion.value)
            } else {
                Demand(emptyList(), emptyList(), emptySet(), demandVersion.value)
            }
        }
        val rows = demand.rows
        if (demand.version != pushedVersion) {
            pushedVersion = demand.version
            scores.demandSpine(demand.shownRows)
            spineDemanded = true
        }
        // #628 A2: held for a section's first board (the boards above are asked all the same); never a row already judged.
        val heldUntil = passesHeldUntil
        if (heldUntil != 0L) {
            val judged = snapshotState.value.games
            // Review B1: bounded, so a wall clock stepped back (or forward) never keeps the hold: past FIRST_PASS_HOLD_MAX_MS
            // ahead, or due, it is over.
            if (heldUntil - nowMs in 1..FIRST_PASS_HOLD_MAX_MS && rows.none { it.streamKey in judged }) {
                wakeAt.value = heldUntil
                timing { "sportsOpen stage=truthHeld rows=${rows.size} untilInMs=${heldUntil - nowMs}" }
                return
            }
            passesHeldUntil = 0L
        }
        val side = latest.side
        val scoresOff = side.settings.mode == ScoresMode.OFF
        if (scoresOff != wasOff) {
            // SpineHold and the return start afresh when Scores turns Off or back: an empty map there is no silence.
            wasOff = scoresOff
            holdShown = emptyMap()
            lastStatuses = emptyMap()
            returnState = SpineReturn.State()
            memory = memory.copy(lastInAt = emptyMap())
        }
        // Nothing the repository still holds for another profile (review F5). Read here, tag first: the repository clears
        // its outputs before it tags them with a new profile, so a tag naming this profile means outputs of this profile
        // (fix-check r3: the combined values of two flows may pair an old status with a new tag).
        val own = scores.spineProfile.value == pid
        val statusesNow = scores.spineStatus.value
        val attachmentsNow = scores.attachments.value
        val unmatchedNow = scores.unmatched.value
        // Under Off only what C-start may tell: a start, a postponement or cancellation; never a final, a held final, a
        // scheduled game nor a delay, even for the moment before the repository cleared Show's statuses (review F5).
        val served = when {
            !own -> emptyMap()
            scoresOff -> statusesNow.filterValues { (it.state == ScoreState.IN && !it.held) || (it.state == ScoreState.OFF && !it.mayResume) }
            else -> statusesNow
        }
        val attachments = if (own) attachmentsNow else emptyMap()
        val unmatched = if (own) unmatchedNow else emptySet()
        val hold = if (scoresOff) {
            SpineHold.Result(served, memory, null)
        } else {
            SpineHold.apply(served, holdShown, memory, nowMs, cfg.liveHoldMs)
        }
        holdShown = hold.statuses
        val byKey = rows.associateBy { it.streamKey }
        val back = if (scoresOff) {
            SpineReturn.Result(hold.statuses, emptySet(), SpineReturn.State(), null)
        } else {
            // Nobody asks a board: no screen collects the scores, or only a hidden screen lists the row (review F1).
            val shownKeys = demand.shownRows.mapTo(HashSet()) { it.streamKey }
            val unpolled = if (!latest.polling) byKey.keys else byKey.keys - shownKeys
            SpineReturn.apply(
                hold.statuses, served, lastStatuses, byKey, unpolled, side.playing.keys, side.playing.any, returnState, nowMs, cfg
            )
        }
        returnState = back.state
        lastStatuses = back.statuses
        // No ESPN outage under Off: its schedule reads never count toward the feeds' health (review F7).
        val spineState = if (scoresOff) SpineState.UP else health.spineState(nowMs, cfg.spineDownAfterMs)
        // A link verdict ends a game only once it is untimed or past its usual length, and never one ESPN saw in play:
        // only ESPN or the cap ends that (review F4).
        val seenInPlay = HashSet<String>()
        for (row in rows) {
            val key = row.streamKey
            val status = back.statuses[key]
            val inPlay = status != null && (status.state == ScoreState.IN || status.held)
            if (inPlay || key in back.resuming || memory.attachedTo[key]?.let { it in memory.wasIn } == true) seenInPlay += key
        }
        val linkEndable = rows.filter { row ->
            row.streamKey !in seenInPlay &&
                (SportsLiveEndedGames.timedStart(row) == null || endedGames.linkCheckEnd(row, null, nowMs) != null)
        }.mapTo(HashSet()) { it.streamKey }
        // #596: rows the repository has not answered for yet (just demanded, their own board loading): waiting, never
        // judged by their league alone.
        val unanswered = if (scoresOff) emptySet() else rows.mapNotNullTo(HashSet()) { row ->
            row.streamKey.takeIf { it !in back.statuses && it !in attachments && it !in unmatched }
        }
        val inputs = TruthInputs(
            profileId = pid,
            rows = rows,
            served = back.statuses,
            attachments = attachments,
            feeds = scores.spineFeeds(),
            unmatched = unmatched,
            spineState = spineState,
            scoresOff = scoresOff,
            delayMs = side.settings.effectiveDelayMs,
            rememberedFinals = if (scoresOff) emptyMap() else rows.mapNotNull { row ->
                endedGames.rememberedFinal(row, nowMs)?.let { row.streamKey to it.atMs }
            }.toMap(),
            deadLinks = side.dead.filterKeys { it in linkEndable },
            noLinks = rows.filter { it.streamKey in linkEndable && it.hasEnded(side.endedKeys) }.mapTo(HashSet()) { it.streamKey },
            recentLinks = rows.filter(links::hasRecentLinks).mapTo(HashSet()) { it.streamKey },
            notGames = rows.flatMap { listOf(it) + it.alternates }.filter { !it.isChannel && noEspnGames.holds(it, nowMs) }
                .mapTo(HashSet()) { it.streamKey },
            resuming = back.resuming,
            // #596: rows the repository has not answered for yet (just demanded): waiting, never judged by their league alone.
            unanswered = unanswered,
            // #596 fix-check F1: of those, the ones whose own boards are being asked now, by a screen on show: an answer can
            // still come. Nobody polls (the player over every screen) or a hidden screen's row: none.
            inFlight = if (!own || !latest.polling) emptySet() else {
                val awaiting = scores.awaiting.value
                val shownKeys = demand.shownRows.mapTo(HashSet()) { it.streamKey }
                unanswered.filterTo(HashSet()) { it in awaiting && it in shownKeys }
            },
            // #605: only a live-listed row with no start of its own can be an Other stream for having no sport.
            untagged = rows.filter { it.isLive && SportsLiveEndedGames.timedStart(it) == null && untagged(it) }.mapTo(HashSet()) { it.streamKey }
        )
        // A key that starts its wait now waits for its whole Checking time (no older wait of it counts).
        val startsWaiting = back.state.resuming.filterValues { it == nowMs }.keys
        val passMemory = if (startsWaiting.isEmpty()) hold.memory else hold.memory.copy(trackedSince = hold.memory.trackedSince - startsWaiting)
        val result = SportsLiveTruth.compute(inputs, passMemory, cfg, nowMs)
        currentCoroutineContext().ensureActive()
        memory = result.memory
        val leftChecking = checkingEnds(result.snapshot, nowMs)
        if (profile.value == pid) publish(result.snapshot, nowMs, cfg)
        // The untimed rows' first sightings, kept for the next start (F11).
        if (result.memory.firstSeenUntimed != lastUntimed) {
            lastUntimed = result.memory.firstSeenUntimed
            untimedStore.write(pid, TruthMemory.encodeUntimed(result.memory.firstSeenUntimed))
        }
        // A dead verdict goes once fresh links come back, whichever screen is shown (review F4).
        val deadRows = rows.filter { it.streamKey in side.dead }
        if (deadRows.isNotEmpty()) links.clearSuperseded(deadRows)
        if (DemandScope.LIVE_NOW in demand.shownScopes || DemandScope.HOME in demand.shownScopes) {
            val shownKeys = demand.shownRows.mapTo(HashSet()) { it.streamKey }
            val toCheck = rows.filter { row ->
                val game = result.snapshot.games[row.streamKey] ?: return@filter false
                row.streamKey in shownKeys && row.streamKey in linkEndable && game.event == null &&
                    game.status !is TruthStatus.Confirmed && game.status !is TruthStatus.Probably.Ended &&
                    endedGames.linkCheckEnd(row, null, nowMs) != null
            }
            // In the run's scope: a profile switch or the classic list cancels the checks in flight (review F14).
            if (toCheck.isNotEmpty()) links.check(toCheck, runScope)
        }
        // ESPN called down once every board has failed long enough: a wake then, even with no other trigger.
        val boards = health.relevant(nowMs).filter { it.key.family != EspnFeedFamily.SUMMARY }
        val downAt = if (!scoresOff && spineState != SpineState.DOWN && boards.isNotEmpty() && boards.all { it.failing }) {
            boards.maxOf { it.failingSince ?: nowMs } + cfg.spineDownAfterMs
        } else {
            null
        }
        val next = TruthMemory.nextWake(nowMs, listOf(result.snapshot.nextChangeAtMs, hold.nextChangeAtMs, back.nextChangeAtMs, downAt))
        wakeAt.value = next
        timing {
            val games = result.snapshot.games.values
            "sportsOpen stage=truth ms=${(System.nanoTime() - startedAt) / 1_000_000} rows=${rows.size} served=${back.statuses.size} " +
                "games=${games.size} live=${games.count { it.status == TruthStatus.Confirmed.Live }} " +
                "checking=${games.count { it.status is TruthStatus.Checking }} probably=${games.count { it.status is TruthStatus.Probably }} " +
                "unanswered=${inputs.unanswered.size} other=${result.snapshot.otherStreams.size} spine=$spineState wakeInS=${next?.let { (it - nowMs) / 1_000 }}" +
                (if (leftChecking.isEmpty()) "" else " checkingEnds=${leftChecking.joinToString(",")}")
        }
    }

    private class Demand(val rows: List<SportsLiveItem>, val shownRows: List<SportsLiveItem>, val shownScopes: Set<DemandScope>, val version: Long)

    /**
     * Publishes [built] unless it only differs from the last by its time and that one is still recent (review F10): a
     * pass that changes nothing reaches no surface. Re-published well before [TruthSnapshot.at] would age it.
     */
    private fun publish(built: TruthSnapshot, nowMs: Long, cfg: SportsLiveTruthConfig) {
        val last = snapshotState.value
        if (built.copy(builtAtMs = last.builtAtMs) == last && nowMs - last.builtAtMs < cfg.liveHoldMs / 2) return
        snapshotState.value = built
    }

    /**
     * Live now's (or another screen's) seam to the hub for one [scope] (#532 review F6): it remembers the profile its rows
     * were handed for, so emptying them when the screen goes (another profile active by then) never wipes the new
     * profile's demand.
     */
    class Seam(private val hub: SportsLiveTruthHub, private val scope: DemandScope) : (List<SportsLiveItem>) -> Unit {
        @Volatile
        private var profileId: Int? = hub.profile.value

        override fun invoke(rows: List<SportsLiveItem>) {
            if (rows.isNotEmpty()) profileId = hub.profile.value
            hub.demand(scope, rows, profileId)
        }

        /** The active profile now: a build reads it as it takes its inputs and hands it back with its rows (#579). */
        fun profile(): Int? = hub.profile.value

        /**
         * [rows] as [forProfile]'s demand (#579): a build that took its inputs before a profile switch and finishes after
         * it never becomes the new profile's demand (the hub keeps only the active profile's). Empty rows as [invoke].
         */
        fun invoke(rows: List<SportsLiveItem>, forProfile: Int?) {
            if (rows.isEmpty()) return invoke(rows)
            if (forProfile == hub.profile.value) profileId = forProfile
            hub.demand(scope, rows, forProfile)
        }

        /** The hub runs the ESPN-first list now: it checks the links, not the screen (#532 review F14). */
        val hubChecksLinks: Boolean get() = hub.running

        /** #628 A2: the section's open holds the hub's first pass ([SportsLiveTruthHub.holdFirstPass]). */
        fun holdFirstPass(untilMs: Long) = hub.holdFirstPass(untilMs)

        /** #628 A2: Live now's first board is built ([SportsLiveTruthHub.releaseFirstPass]). */
        fun releaseFirstPass() = hub.releaseFirstPass()

        /** The screen is shown or hidden ([setVisible]). */
        fun visible(shown: Boolean) {
            hub.setVisible(scope, shown, profileId)
        }
    }

    companion object {
        /** #628 A2 (review B1): the longest a first pass is ever held, whatever the wall clock does meanwhile. */
        const val FIRST_PASS_HOLD_MAX_MS = 5_000L

        /** The optional bundled config (plan §2.5): a missing or bad file is the defaults. */
        const val CONFIG_ASSET = "sportslive/truth-config.json"
    }
}

/**
 * The bundled config ([SportsLiveTruthHub.CONFIG_ASSET]) as a deferred read. Top level, so the @Inject constructor's
 * delegation call captures only [context], never the hub under construction.
 */
private fun bundledConfig(context: Context): () -> SportsLiveTruthConfig = {
    val text = runCatching { context.assets.open(SportsLiveTruthHub.CONFIG_ASSET).bufferedReader().use { reader -> reader.readText() } }.getOrNull()
    SportsLiveTruthConfig.parse(text)
}

/** The full player or dual screen is on (whatever plays). Top level, as [bundledConfig]. */
private fun playerOpenOf(alerts: SportsLiveAlerts): Flow<Boolean> = alerts.watchingNow.map { it.inPlayer || it.dual }
