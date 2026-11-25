package com.nuvio.tv.core.sportslive.truth

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveDebugTiming
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveNoEspnGames
import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.scores.EspnFeedFamily
import com.nuvio.tv.core.sportslive.scores.EspnFeedHealth
import com.nuvio.tv.core.sportslive.scores.LiveScoresRepository
import com.nuvio.tv.core.sportslive.scores.ScoreSettings
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineDemand
import com.nuvio.tv.core.sportslive.scores.SpineHold
import com.nuvio.tv.core.sportslive.scores.SpineStatus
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * live.29 step 5 (plan §1.3, #532): the one holder of the truth pass, per profile. Every surface demands the rows it
 * renders ([demand], by [DemandScope]); the hub hands their union to the score repository's spine
 * ([LiveScoresRepository.demandSpine]), chains [SpineHold.apply] -> [SpineReturn.apply] -> [SportsLiveTruth.compute] over
 * one shared [TruthMemory], and publishes the [TruthSnapshot] that surfaces read through [current] (`snapshot.at(now)`).
 *
 * - **Idle under the classic list** ([LiveNowLogic.CLASSIC], the default until step 11): no demand reaches the repository,
 *   no pass runs, no link check is made; classic polling is unchanged.
 * - **Per profile** (F3): a profile switch cancels the running pass, drops the old profile's memory and demand, publishes
 *   an empty WARMING snapshot of the new profile and rebuilds; [truth] and [current] never hand out another profile's
 *   snapshot. The untimed rows' first sightings are kept per profile across restarts ([TruthUntimedStore]).
 * - **Recompute** on a demand change, a served status, an attach, a no-match, the Scores setting, a link verdict, a
 *   no-game verdict, a player starting or stopping, a feed's health, and a wake at the earlier of the pass's, the hold's
 *   and the return's next change (or ESPN being called down). Conflated; on [SportsLiveCompute], never the main thread.
 * - **Link checks** (plan §1.6): while Live Now or Home demands rows, a game past its usual length that ESPN does not
 *   decide has its freshly resolved link looked at, whichever screen is open.
 * - Debug builds log each pass under [SportsLiveDebugTiming.TAG] (`sportsOpen stage=truth`): the onn budget (§5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class SportsLiveTruthHub internal constructor(
    private val scores: LiveScoresRepository,
    private val health: EspnFeedHealth,
    logic: Flow<LiveNowLogic>,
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
    private val untimedStore: TruthUntimedStore = TruthUntimedStore.NONE,
    /** Debug timing lines (onn measurement). */
    private val timing: (() -> String) -> Unit = {}
) {
    @Inject
    constructor(
        scores: LiveScoresRepository,
        health: EspnFeedHealth,
        prefs: SportsLivePreferencesDataStore,
        profiles: ProfileManager,
        links: SportsLiveTruthLinks,
        untimed: SportsLiveTruthUntimedFiles,
        @ApplicationContext context: Context
    ) : this(
        scores = scores,
        health = health,
        logic = prefs.liveNowLogic,
        profile = profiles.activeProfileId,
        hubScope = CoroutineScope(SupervisorJob() + SportsLiveCompute.dispatcher),
        now = System::currentTimeMillis,
        configSource = bundledConfig(context),
        endedGames = SportsLiveEndedGames.shared,
        noEspnGames = SportsLiveNoEspnGames.shared,
        links = links,
        watching = WatchingNow.shared,
        untimedStore = untimed,
        timing = SportsLiveDebugTiming::log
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
    private var spineDemand = SpineDemand()
    private val demandVersion = MutableStateFlow(0L)

    /**
     * [scope] now renders [rows] (empty: none) for [profileId] (the active profile by default). A call for a profile that
     * is not the active one (a screen still building for the profile switched from) is ignored. Cheap: under the classic
     * list it is only kept.
     */
    fun demand(scope: DemandScope, rows: List<SportsLiveItem>, profileId: Int? = profile.value) {
        synchronized(demandLock) {
            if (profileId != demandPid) {
                if (profileId != profile.value) return
                resetDemandLocked(profileId)
            }
            if (byScope[scope].orEmpty() == rows) return
            if (rows.isEmpty()) byScope -= scope else byScope[scope] = rows
            spineDemand.set(scope, rows)
        }
        demandVersion.update { it + 1 }
    }

    private fun resetDemandLocked(pid: Int?) {
        demandPid = pid
        byScope.clear()
        spineDemand = SpineDemand()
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
    private val tick = MutableStateFlow(0L)

    init {
        hubScope.launch {
            config = configSource()
            combine(profile, logic.distinctUntilChanged(), ::Pair).distinctUntilChanged().collectLatest { (pid, mode) ->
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
        lastUntimed = null
        wasOff = false
        wakeAt.value = null
        snapshotState.value = TruthSnapshot.warming(now(), pid)
    }

    private class Side(
        val settings: ScoreSettings,
        val dead: Map<String, Long>,
        val endedKeys: Set<String>,
        val playing: Collection<WatchingNow.Session>
    )

    private class Latest(
        val served: Map<String, SpineStatus>,
        val attachments: Map<String, SpineAttachment>,
        val unmatched: Set<String>,
        val side: Side
    )

    private suspend fun runFor(pid: Int?) {
        memory = TruthMemory.restored(untimedStore.read(pid))
        lastUntimed = memory.firstSeenUntimed
        coroutineScope {
            launch {
                wakeAt.collectLatest { at ->
                    if (at == null) return@collectLatest
                    delay((at - now()).coerceAtLeast(0L))
                    tick.update { it + 1 }
                }
            }
            val served = combine(scores.spineStatus, scores.attachments, scores.unmatched, ::Triple)
            val side = combine(scores.settings, links.dead, links.endedKeys, noEspnGames.revision, watching.state) { settings, dead, ended, _, playing ->
                Side(settings, dead, ended, playing.values)
            }
            combine(demandVersion, served, side, health.feeds, tick) { _, (statuses, attachments, unmatched), sideNow, _, _ ->
                Latest(statuses, attachments, unmatched, sideNow)
            }.conflate().collect { latest ->
                try {
                    recompute(pid, latest)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A pass that fails keeps the last snapshot; the next trigger tries again (never a crash).
                    timing { "sportsOpen stage=truth error=${e.javaClass.simpleName}" }
                }
            }
        }
    }

    private suspend fun recompute(pid: Int?, latest: Latest) {
        val nowMs = now()
        val startedAt = System.nanoTime()
        val cfg = config
        val (rows, scopes, version) = synchronized(demandLock) {
            if (demandPid == pid) Triple(spineDemand.rows(), byScope.keys.toSet(), demandVersion.value)
            else Triple(emptyList(), emptySet(), demandVersion.value)
        }
        if (version != pushedVersion) {
            pushedVersion = version
            scores.demandSpine(rows)
            spineDemanded = true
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
        val hold = if (scoresOff) {
            SpineHold.Result(latest.served, memory, null)
        } else {
            SpineHold.apply(latest.served, holdShown, memory, nowMs, cfg.liveHoldMs)
        }
        holdShown = hold.statuses
        val byKey = rows.associateBy { it.streamKey }
        val back = if (scoresOff) {
            SpineReturn.Result(hold.statuses, emptySet(), SpineReturn.State(), null)
        } else {
            val playingKeys = side.playing.flatMapTo(HashSet()) { it.cardKeys }
            SpineReturn.apply(hold.statuses, lastStatuses, byKey, playingKeys, side.playing.isNotEmpty(), returnState, nowMs, cfg)
        }
        returnState = back.state
        lastStatuses = back.statuses
        val spineState = health.spineState(nowMs, cfg.spineDownAfterMs)
        val inputs = TruthInputs(
            profileId = pid,
            rows = rows,
            served = back.statuses,
            attachments = latest.attachments,
            feeds = scores.spineFeeds(),
            unmatched = latest.unmatched,
            spineState = spineState,
            scoresOff = scoresOff,
            delayMs = side.settings.effectiveDelayMs,
            rememberedFinals = if (scoresOff) emptyMap() else rows.mapNotNull { row ->
                endedGames.rememberedFinal(row, nowMs)?.let { row.streamKey to it.atMs }
            }.toMap(),
            deadLinks = side.dead,
            noLinks = rows.filter { it.hasEnded(side.endedKeys) }.mapTo(HashSet()) { it.streamKey },
            recentLinks = rows.filter(links::hasRecentLinks).mapTo(HashSet()) { it.streamKey },
            notGames = rows.flatMap { listOf(it) + it.alternates }.filter { !it.isChannel && noEspnGames.holds(it, nowMs) }
                .mapTo(HashSet()) { it.streamKey },
            resuming = back.resuming
        )
        val result = SportsLiveTruth.compute(inputs, hold.memory, cfg, nowMs)
        currentCoroutineContext().ensureActive()
        memory = result.memory
        if (profile.value == pid) snapshotState.value = result.snapshot
        // The untimed rows' first sightings, kept for the next start (F11).
        if (result.memory.firstSeenUntimed != lastUntimed) {
            lastUntimed = result.memory.firstSeenUntimed
            untimedStore.write(pid, TruthMemory.encodeUntimed(result.memory.firstSeenUntimed))
        }
        if (DemandScope.LIVE_NOW in scopes || DemandScope.HOME in scopes) {
            val toCheck = rows.filter { row ->
                val game = result.snapshot.games[row.streamKey] ?: return@filter false
                game.event == null && game.status !is TruthStatus.Confirmed && endedGames.linkCheckEnd(row, null, nowMs) != null
            }
            if (toCheck.isNotEmpty()) links.check(toCheck, hubScope)
        }
        // ESPN called down once every board has failed long enough: a wake then, even with no other trigger.
        val boards = health.relevant(nowMs).filter { it.key.family != EspnFeedFamily.SUMMARY }
        val downAt = if (spineState != SpineState.DOWN && boards.isNotEmpty() && boards.all { it.failing }) {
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
                "other=${result.snapshot.otherStreams.size} spine=$spineState wakeInS=${next?.let { (it - nowMs) / 1_000 }}"
        }
    }

    companion object {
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
