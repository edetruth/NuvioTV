package com.nuvio.tv.ui.screens.sportslive

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import com.nuvio.tv.domain.repository.SportsLiveLoad
import com.nuvio.tv.domain.repository.SportsLiveRepository
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The replay gate (#117, #686): one question asked about a title wherever it shows or opens outside Sports & Live
 * (Search, the Library, Continue Watching, Home, a restored back stack): "is this a sports replay whose result the active
 * profile hides?". Only replays the app has listed in Sports & Live ([remember]) are known; any other title is never
 * touched (owner, 2026-12-01). [SportsLiveExtraSources.isSpoilerSafe] asks it, so the Detail page, Stream screen, player,
 * next episode, Sources and the Library button mask as from the section, and nothing is recorded as watch progress.
 *
 * The answer is [ReplayRule.hidden] (owner D1; the section uses the same one) for what the gate keeps of each replay
 * ([KnownReplay], gate data v2: the same after a restart) under the active profile's [Rule]. It fails closed: a known
 * replay is hidden while that profile's rule is not read (start, a switch, a failed read). Answers change only at a gate
 * change ([changes]: a replay learned, a rule read, a profile switch) or when the app comes to the front ([onForeground]),
 * so every surface judges with the same clock ([stamp]).
 */
object SportsLiveReplayGate {
    /**
     * A seen replay is known this long after it was last listed (a Library or Continue Watching open weeks later). At
     * least the Calendar's look-back (62 days, #776) so a team folder's episode titles stay hidden wherever it lists them.
     */
    const val KEEP_MS = 70 * 24 * 60 * 60_000L

    /** At most this many replays are known; the ones listed longest ago go first (never one listed now). */
    const val MAX_KNOWN = 3_000

    /** #743 B4: at most this many ESPN matches wait for their replay to be listed. */
    const val MAX_PENDING_ESPN = 200

    /** A question asked before the file is read waits for it this long at most (then answers from what is read). */
    const val INSTALL_WAIT_MS = 2_000L

    // A known replay listed again has its keep time renewed (and saved) once its last listing is this old.
    private const val RESAVE_MS = 24 * 60 * 60_000L

    /**
     * A profile's ([profileId]) rule: its Scores setting [mode], its [protection] (followed teams, my-teams switches,
     * saved and ended games) and whether its Sports & Live is on ([sectionOn]).
     */
    data class Rule(val profileId: Int, val mode: ScoresMode, val protection: SpoilerProtection, val sectionOn: Boolean = true)

    /** What every answer depends on: caches outside key on it, so a read after a switch misses them (rc3 B9). */
    data class Stamp(val changes: Long, val activeProfile: Int?, val ruleEpoch: Long)

    private val lock = Any()
    private val known = LinkedHashMap<String, KnownReplay>()
    // #743 B4: ESPN matches Catch up made for replays not listed yet (replay id to event id), applied when listed; the
    // newest [MAX_PENDING_ESPN] only.
    private val pendingEspn = LinkedHashMap<String, String>()
    // A known team folder's video id to its folder id.
    private val videoFolders = HashMap<String, String>()
    private val memo = HashMap<String, Boolean>()
    private var memoKey: Pair<Stamp, Long>? = null

    // Every profile's rule (null value: not read, or its read failed); null: the profile list itself is not read.
    @Volatile
    private var rules: Map<Int, Rule?>? = null

    @Volatile
    private var ruleEpoch = 0L

    @Volatile
    internal var activeProfile: () -> Int? = { null }

    @Volatile
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    // The decision clock: moved only by a change ([bump]) and by [onForeground].
    @Volatile
    private var asOfMs = 0L

    @Volatile
    private var store: SportsLiveMaskStore? = null

    // #117's v1 store: emptied after the first good v2 write.
    @Volatile
    private var legacy: SportsLiveMaskStore? = null

    @Volatile
    private var saveOn: (() -> Unit) -> Unit = { it() }

    @Volatile
    private var loaded = CountDownLatch(0)

    // Review BLOCK-3: every wait for the file shares one deadline (never 2 s per question).
    @Volatile
    private var loadDeadlineNs = 0L

    // Replaced (not reset) by [reset]: collectors left by an earlier test's dead scope never see a later test's change.
    @Volatile
    private var changeCount = MutableStateFlow(0L)

    /**
     * Counts every change that may turn an answer: replays read back or newly known, a team folder's videos, a rule
     * read, a profile switch, a window or keep end found at [onForeground]. Lists outside the section filter again on each.
     */
    val changes: StateFlow<Long> get() = changeCount.asStateFlow()

    /** The decision clock moves to now and every answer may change. */
    internal fun bump() {
        asOfMs = nowMs()
        changeCount.update { it + 1 }
    }

    /** What every answer depends on now ([Stamp]); a profile switch changes it at once, before any rule is read. */
    fun stamp(): Stamp = Stamp(changeCount.value, activeProfile(), ruleEpoch)

    /**
     * App start: the replays known by the last process are read back on [readOn] (never the main thread; a question
     * asked meanwhile waits up to [INSTALL_WAIT_MS]), from [store] (v2), else from #117's [legacy] v1 store (fail closed,
     * no card); every change is saved to [store] through [saveOn] (the app's waits 2 s, so a burst costs one write).
     */
    fun install(
        store: SportsLiveMaskStore,
        legacy: SportsLiveMaskStore? = null,
        readOn: (Runnable) -> Unit = { it.run() },
        saveOn: (() -> Unit) -> Unit = { it() }
    ) {
        this.store = store
        this.legacy = legacy
        this.saveOn = saveOn
        val latch = CountDownLatch(1)
        loadDeadlineNs = System.nanoTime() + INSTALL_WAIT_MS * 1_000_000L
        loaded = latch
        readOn(Runnable {
            val startedAt = System.nanoTime()
            try {
                read(store, legacy)
            } catch (_: Exception) {
                // Unreadable: start empty and learn again from the first load (as a first install).
            } finally {
                installMs = (System.nanoTime() - startedAt) / 1_000_000
                // Review F5: the clock moves before any waiter is let go.
                bump()
                latch.countDown()
                val count = synchronized(lock) { known.size }
                com.nuvio.tv.core.sportslive.SportsLiveDebugTiming.log { "replayGate install ms=$installMs known=$count" }
            }
        })
    }

    /** How long the last [install] read took (TV check 7 reads it from the debug log). */
    @Volatile
    var installMs: Long = -1L
        private set

    private fun read(store: SportsLiveMaskStore, legacy: SportsLiveMaskStore?) {
        val records = KnownReplayCodec.decode(store.read()) ?: KnownReplayCodec.decodeV1(legacy?.read())
        synchronized(lock) {
            for (r in records) {
                // Kept whatever the clock says (#688: a wrong clock at boot loses nothing); expired ones go at the next save.
                val mine = known[r.id]
                known[r.id] = mine?.copy(
                    firstSeenMs = minOf(mine.firstSeenMs, r.firstSeenMs),
                    espnEventId = mine.espnEventId ?: r.espnEventId,
                    videos = r.videos + mine.videos
                ) ?: r
            }
            rebuildVideoIndex()
        }
    }

    private fun awaitLoaded() {
        val latch = loaded
        if (latch.count == 0L) return
        val left = loadDeadlineNs - System.nanoTime()
        if (left <= 0L) return
        try {
            latch.await(left, TimeUnit.NANOSECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /** Every profile's rule as read ([SportsLiveReplayGateFeed]); null: the profile list is not read yet. */
    fun onRules(rules: Map<Int, Rule?>?) {
        this.rules = rules
        ruleEpoch++
        bump()
    }

    /** One profile's rule only (tests); null: nothing read. */
    @VisibleForTesting
    internal fun onRule(rule: Rule?) = onRules(rule?.let { mapOf(it.profileId to it) })

    /**
     * The app came to the front at [now]: the decision clock moves, and the lists filter again only when a replay's
     * window or keep (or a saved game's protection) ended since the last move.
     */
    fun onForeground(now: Long = nowMs()) {
        val before = asOfMs
        if (now == before) return
        if (now < before) {
            // Review BLOCK-6: the clock was set back (a boot clock ahead, then corrected): every answer is judged again.
            bump()
            return
        }
        val crossed = synchronized(lock) {
            known.values.any { r -> ReplayRule.boundaries(r).any { it in (before + 1)..now } }
        } || rules?.values.orEmpty().any { rule ->
            rule?.protection?.games.orEmpty().any { it.endedAtMs == null && it.savedAtMs + SpoilerProtection.PROTECT_MS in (before + 1)..now }
        }
        asOfMs = now
        if (crossed) changeCount.update { it + 1 }
    }

    /**
     * [replays], the Replays tab as the section lists it (newest first): known from now on, with their alternates. A
     * replay's first listing never moves; saved only on a real change (a new replay, its card or start, a daily renewal).
     */
    fun remember(replays: List<SportsLiveItem>) {
        if (replays.isEmpty()) return
        awaitLoaded()
        val now = nowMs()
        var changed = false
        synchronized(lock) {
            val listed = HashSet<String>()
            // The oldest first, so the newest are the last to go over the cap.
            for (card in replays.asReversed()) {
                for (item in listOf(card) + card.alternates) {
                    val id = item.id.takeIf(KnownReplayCodec::storable) ?: continue
                    listed += id
                    val before = known.remove(id)
                    val fresh = KnownReplay.of(item, now)
                    val next = if (before == null) fresh else before.copy(
                        folder = fresh.folder,
                        // #688: a first listing stamped by a clock ahead (a wrong boot clock) restarts now, so it can end.
                        firstSeenMs = if (before.firstSeenMs > now) now else before.firstSeenMs,
                        lastSeenMs = if (now - before.lastSeenMs >= RESAVE_MS || before.lastSeenMs > now) now else before.lastSeenMs,
                        startMs = fresh.startMs,
                        effectiveStartMs = fresh.effectiveStartMs,
                        lean = fresh.lean,
                        replayKey = fresh.replayKey
                    )
                    // #743 B4: a match Catch up made before this replay was listed.
                    val matched = pendingEspn.remove(id)?.let { event -> next.copy(espnEventId = event) } ?: next
                    if (matched != before) changed = true
                    known[id] = matched
                }
            }
            if (known.size > MAX_KNOWN) {
                changed = true
                val over = known.size - MAX_KNOWN
                known.values.filter { it.id !in listed }.sortedBy { it.lastSeenMs }.take(over).forEach { known.remove(it.id) }
                // The listing alone is over the cap: its oldest go.
                while (known.size > MAX_KNOWN) known.remove(known.keys.first())
                rebuildVideoIndex()
            }
        }
        if (changed) {
            save()
            bump()
        }
    }

    /**
     * Strict ESPN matches made in the section or Catch up ([ids]: replay id to ESPN event id): a Results or Game page
     * reveal of that game then ends the replay's hide exactly.
     */
    fun attachEspnMatches(ids: Map<String, String>) {
        if (ids.isEmpty()) return
        awaitLoaded()
        var changed = false
        synchronized(lock) {
            ids.forEach { (id, event) ->
                if (event.isBlank()) return@forEach
                val r = known[id]
                if (r == null) {
                    // #743 B4: not listed yet: kept until [remember] adds it (the oldest go over the cap).
                    if (!KnownReplayCodec.storable(id)) return@forEach
                    pendingEspn.remove(id)
                    pendingEspn[id] = event
                    while (pendingEspn.size > MAX_PENDING_ESPN) pendingEspn.remove(pendingEspn.keys.first())
                    return@forEach
                }
                if (r.espnEventId != event) {
                    known[id] = r.copy(espnEventId = event)
                    changed = true
                }
            }
        }
        if (changed) {
            save()
            bump()
        }
    }

    /** [videoIds], the videos of [id] (a known team folder, or one of its videos): hidden with their folder. */
    fun rememberVideos(id: String, videoIds: Collection<String>) {
        awaitLoaded()
        synchronized(lock) {
            val folderId = id.takeIf { it in known } ?: videoFolders[id] ?: return
            val folder = known[folderId] ?: return
            val added = videoIds.filter { KnownReplayCodec.storable(it) && it != folderId && it !in folder.videos }
            if (added.isEmpty()) return
            val videos = (folder.videos + added).toList().takeLast(SportsLiveMasks.MAX_VIDEOS).toSet()
            known[folderId] = folder.copy(videos = videos)
            rebuildVideoIndex()
        }
        save()
        bump()
    }

    /** Whether [id] (a known replay, or a video of a known team folder) is hidden for the active profile. */
    fun hides(id: String?): Boolean = answer(id) == true

    /**
     * The gate's answer for [id]: true hidden, false shown, null when the gate does not know it (never listed, or past
     * its keep): then it is not the gate's to decide.
     */
    fun answer(id: String?): Boolean? {
        if (id.isNullOrBlank()) return null
        awaitLoaded()
        val stamp = stamp()
        val asOf = asOfMs
        synchronized(lock) {
            val r = known[id] ?: videoFolders[id]?.let { known[it] } ?: return null
            if (asOf - r.lastSeenMs >= KEEP_MS) return null
            val key = stamp to asOf
            if (memoKey != key) {
                memo.clear()
                memoKey = key
            }
            return memo.getOrPut(r.id) { ReplayRule.hidden(r, currentRule(stamp.activeProfile), asOf) }
        }
    }

    /**
     * #686: whether known replay [id]'s result is revealed or watched for the active profile (an ended entry for it,
     * [ReplayRule.ended], wherever it was written: Reveal on its card, Results, the Game page, the Player card, the
     * Full-Time alert, watched past half, watched live, another TV). Never for a team folder (it holds future games too).
     */
    fun revealed(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        awaitLoaded()
        val profile = activeProfile()
        synchronized(lock) {
            val r = known[id] ?: videoFolders[id]?.let { known[it] } ?: return false
            if (r.folder) return false
            val rule = currentRule(profile) ?: return false
            return ReplayRule.ended(r, rule.protection.games)
        }
    }

    /**
     * D6 (the Android TV launcher rows, shared by every profile): whether [id] is hidden for any profile. A profile whose
     * rule is not read counts as hiding it, and so does every known replay while the profile list is not read.
     */
    fun hidesForAnyProfile(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        awaitLoaded()
        val asOf = asOfMs
        val r = synchronized(lock) { known[id] ?: videoFolders[id]?.let { known[it] } } ?: return false
        if (asOf - r.lastSeenMs >= KEEP_MS) return false
        val rules = rules ?: return true
        if (rules.isEmpty()) return true
        return rules.values.any { ReplayRule.hidden(r, it, asOf) }
    }

    /** The record the gate keeps for [id] (the section's own decision; tests). */
    fun recordOf(id: String): KnownReplay? {
        awaitLoaded()
        return synchronized(lock) { known[id] }
    }

    /** The decision clock (the section judges a replay with the same one). */
    fun asOf(): Long = asOfMs

    /** The active profile's Sports & Live is on with sports add-ons (its claimed catalogs; set by the feed). */
    @Volatile
    var sectionAvailable: Boolean = false

    /**
     * #686 D4: whether Search's no-results line shows: the active profile has Sports & Live with sports add-ons and its
     * rule can hide a replay (a hiding Scores mode, a followed team with a my-teams switch on, or a saved game); a rule not
     * read yet hides every known replay, so it counts. Never depends on whether something was hidden.
     */
    fun activeRuleCanHide(): Boolean {
        if (!sectionAvailable) return false
        val rule = currentRule(activeProfile()) ?: return true
        if (!rule.sectionOn) return false
        val p = rule.protection
        return rule.mode != ScoresMode.SHOW || (p.followed.isNotEmpty() && (p.myTeams || p.myTeamsResults)) ||
            p.games.any { it.endedAtMs == null }
    }

    // The rule of the active profile [pid]; null when no profile is known yet or its rule is not read.
    private fun currentRule(pid: Int?): Rule? = pid?.let { rules?.get(it) }

    private fun rebuildVideoIndex() {
        videoFolders.clear()
        known.values.forEach { r -> r.videos.forEach { videoFolders[it] = r.id } }
    }

    private fun save() {
        if (store == null) return
        saveOn {
            val target = store ?: return@saveOn
            val now = nowMs()
            val text = synchronized(lock) {
                // Past their keep: dropped from the file (a wrong clock in the past keeps them: #688).
                KnownReplayCodec.encode(known.values.filter { now - it.lastSeenMs < KEEP_MS })
            }
            target.write(text)
            val old = legacy
            if (old != null && target.read() == text) {
                old.write("")
                legacy = null
            }
        }
    }

    @VisibleForTesting
    internal fun reset() {
        synchronized(lock) {
            known.clear()
            pendingEspn.clear()
            videoFolders.clear()
            memo.clear()
            memoKey = null
        }
        rules = null
        ruleEpoch = 0L
        store = null
        legacy = null
        saveOn = { it() }
        loaded = CountDownLatch(0)
        loadDeadlineNs = 0L
        asOfMs = 0L
        changeCount = MutableStateFlow(0L)
        activeProfile = { null }
        nowMs = { System.currentTimeMillis() }
        sectionAvailable = false
    }
}

/**
 * The Replays tab's cards of [load] for the catalogs [claimedKeys] at [nowMs] (newest first), [addonOrder] the user's:
 * what Catch up matches and the gate learns in the background ([sportsLiveReplayLearner]), as the section lists it.
 */
fun sportsLiveReplaysOf(load: SportsLiveLoad, claimedKeys: Set<String>, addonOrder: List<String>, nowMs: Long): List<SportsLiveItem> =
    SportsLiveItemBucketer.bucketTab(load.items.filter { it.catalogKey in claimedKeys }, SportsLiveTab.REPLAYS, nowMs, addonOrder)

/**
 * rc3 B6: every load published ([latest]), the early (partial) one too, as the Replays tab would list it, whether or not
 * the section is ever opened: Home's background load teaches the gate its replays before Search or Home show them.
 */
internal fun sportsLiveReplayLearner(
    latest: Flow<SportsLiveLoad?>,
    claimed: Flow<List<ClaimedCatalog>>,
    nowMs: () -> Long
): Flow<List<SportsLiveItem>> =
    combine(latest, claimed) { load, catalogs -> load?.takeIf { it.servesInstallsOf(catalogs) }?.let { it to catalogs } }
        .filterNotNull()
        .distinctUntilChanged { a, b ->
            a.first.loadedAtMs == b.first.loadedAtMs && a.first.partial == b.first.partial &&
                a.second.map { it.key } == b.second.map { it.key }
        }
        .map { (load, catalogs) ->
            sportsLiveReplaysOf(load, catalogs.mapTo(HashSet()) { it.key }, catalogs.map { it.addon.id }.distinct(), nowMs())
        }

/**
 * Every profile's rule for the gate (D6): for each profile in [profiles] (null: the list is not read yet, so no rule)
 * its [ruleOf] read; a read that fails is that profile's null (fail closed), read again after [retryMs] (#688: a failed
 * settings read once ended the process).
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun sportsLiveGateRules(
    profiles: Flow<List<Int>?>,
    ruleOf: (Int) -> Flow<SportsLiveReplayGate.Rule>,
    retryMs: Long = 30_000L
): Flow<Map<Int, SportsLiveReplayGate.Rule?>?> =
    profiles.distinctUntilChanged().flatMapLatest { ids ->
        when {
            ids == null -> flowOf<Map<Int, SportsLiveReplayGate.Rule?>?>(null)
            ids.isEmpty() -> flowOf<Map<Int, SportsLiveReplayGate.Rule?>?>(emptyMap())
            else -> combine(ids.map { pid -> retrying(pid, ruleOf, retryMs) }) { read -> ids.zip(read.toList()).toMap() }
        }
    }.distinctUntilChanged()

/**
 * Runs [block] again after [retryMs] when it fails (review BLOCK-7, #688: a failed DataStore read in an app-scoped
 * collector must never end the process).
 */
internal suspend fun keepCollecting(retryMs: Long = 30_000L, block: suspend () -> Unit) {
    while (true) {
        try {
            block()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            delay(retryMs)
        }
    }
}

private fun retrying(pid: Int, ruleOf: (Int) -> Flow<SportsLiveReplayGate.Rule>, retryMs: Long): Flow<SportsLiveReplayGate.Rule?> = flow {
    // Review F8: unread until its first read, so one slow profile never holds back the others (and fails closed).
    emit(null)
    while (true) {
        try {
            emitAll(ruleOf(pid))
            return@flow
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emit(null)
            delay(retryMs)
        }
    }
}

/**
 * Starts the gate at app start ([start]): its file read off the main thread, every profile's rule (D6, fail closed), the
 * active profile once it is known (D3: never the default before the store is read), the background learner, and the
 * app-to-front clock.
 */
@Singleton
class SportsLiveReplayGateFeed @Inject constructor(
    private val prefs: SportsLivePreferencesDataStore,
    private val profileManager: ProfileManager,
    private val sportsLive: dagger.Lazy<SportsLiveRepository>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start(app: Application) {
        val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "sports-live-replays").apply { isDaemon = true } }
        SportsLiveReplayGate.install(
            store = SportsLiveReplayFile(File(app.filesDir, "sports_live/known_replays.v2")),
            legacy = SportsLiveMaskPrefs(app, SportsLiveMaskPrefs.REPLAYS_FILE),
            readOn = { worker.execute(it) },
            saveOn = Debounced(worker, SAVE_DELAY_MS)
        )
        SportsLiveReplayGate.activeProfile = { profileManager.activeProfileIdOrNull.value }
        // A switch (or the active profile becoming known at start) turns every answer at once, before any rule is read.
        scope.launch { keepCollecting { profileManager.activeProfileIdOrNull.collect { SportsLiveReplayGate.bump() } } }
        scope.launch {
            keepCollecting {
                sportsLiveGateRules(profileManager.profilesOrNull.map { list -> list?.map { it.id } }, ::ruleOf)
                    .collect { SportsLiveReplayGate.onRules(it) }
            }
        }
        scope.launch {
            keepCollecting {
                val repo = sportsLive.get()
                sportsLiveReplayLearner(repo.latest, repo.claimedCatalogs, System::currentTimeMillis)
                    .collect { SportsLiveReplayGate.remember(it) }
            }
        }
        scope.launch { keepCollecting { sportsLive.get().sectionAvailable.collect { SportsLiveReplayGate.sectionAvailable = it } } } // #686 D4
        app.registerActivityLifecycleCallbacks(ForegroundClock())
    }

    private fun ruleOf(pid: Int): Flow<SportsLiveReplayGate.Rule> =
        combine(prefs.scoreSettingsOf(pid), prefs.spoilerProtectionOf(pid), prefs.showSectionOf(pid)) { settings, protection, on ->
            // Review F3: the read time is not part of the rule (the gate judges on its own clock), so an unrelated write
            // to the profile's settings is no change.
            SportsLiveReplayGate.Rule(pid, settings.mode, protection.copy(nowMs = 0L), sectionOn = on)
        }.distinctUntilChanged()

    /** Runs a save [delayMs] after the first ask of a burst, once. */
    internal class Debounced(private val worker: ScheduledExecutorService, private val delayMs: Long) : (() -> Unit) -> Unit {
        private var scheduled = false

        // Review BLOCK-4: cleared as the save starts (not when it ends), so a save asked while one is writing runs after it.
        override fun invoke(block: () -> Unit) {
            synchronized(this) {
                if (scheduled) return
                scheduled = true
            }
            worker.schedule(Runnable {
                synchronized(this) { scheduled = false }
                block()
            }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    /** The app comes to the front (its first activity starts): the gate's clock moves ([SportsLiveReplayGate.onForeground]). */
    private class ForegroundClock : Application.ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            if (started++ == 0) SportsLiveReplayGate.onForeground()
        }

        override fun onActivityStopped(activity: Activity) {
            if (started > 0) started--
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val SAVE_DELAY_MS = 2_000L
    }
}

/**
 * #638: the id a player masks by: its content, or the video it plays when only that one is a hidden replay's (a team
 * folder's episode under another content id); [contentId] when neither is. [inPlayer]: as the open player masks
 * ([SportsLiveExtraSources.isMaskedInPlayer], #686).
 */
fun sportsLiveSpoilerMaskId(contentId: String?, videoId: String?, inPlayer: Boolean = false): String? =
    listOf(contentId, videoId).firstOrNull { if (inPlayer) SportsLiveExtraSources.isMaskedInPlayer(it) else SportsLiveExtraSources.isSpoilerSafe(it) } ?: contentId

/**
 * [item], a card in Search, the Library or a Home row, as it shows: a hidden replay's ([SportsLiveExtraSources.isSpoilerSafe])
 * with its title score-masked and no artwork, blurb or release info, any of which may carry the result; any other as is.
 */
fun sportsLiveCardPreview(item: MetaPreview): MetaPreview {
    if (!SportsLiveExtraSources.isSpoilerSafe(item.id)) return item
    return item.copy(
        name = hiddenReplayText(item.name) ?: item.name,
        poster = null,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        landscapePoster = null,
        rawPosterUrl = null,
        trailers = emptyList(),
        trailerYtIds = emptyList()
    )
}

/**
 * The titles Search suggests (its strip and the keyboard's bar) for [items], its add-ons' results: a hidden replay's
 * score-masked as its card shows it ([sportsLiveCardPreview]); any other as the add-on gives it.
 */
fun sportsLiveSuggestionNames(items: List<MetaPreview>): List<String> = items.map { sportsLiveCardPreview(it).name }

/** [items], the Home hero's slides (title, logo, blurb, backdrop), each as its card shows it ([sportsLiveCardPreview]). */
fun sportsLiveHeroItems(items: List<MetaPreview>): List<MetaPreview> = items.map(::sportsLiveCardPreview)

/** [item], a Continue Watching card, as it shows: a hidden replay's (or its episode's) masked as [sportsLiveCardPreview]. */
fun sportsLiveContinueWatchingItem(item: ContinueWatchingItem): ContinueWatchingItem = when (item) {
    is ContinueWatchingItem.InProgress -> {
        val progress = item.progress
        if (!hidden(progress.contentId, progress.videoId)) item else item.copy(
            progress = progress.copy(
                name = hiddenReplayText(progress.name) ?: progress.name,
                poster = null,
                backdrop = null,
                logo = null,
                episodeTitle = hiddenReplayText(progress.episodeTitle)
            ),
            episodeDescription = null,
            episodeThumbnail = null,
            releaseInfo = null,
            originalPoster = null,
            customLandscapePoster = null
        )
    }
    is ContinueWatchingItem.NextUp -> {
        val info = item.info
        if (!hidden(info.contentId, info.videoId)) item else item.copy(
            info = info.copy(
                name = hiddenReplayText(info.name) ?: info.name,
                poster = null,
                backdrop = null,
                logo = null,
                episodeTitle = hiddenReplayText(info.episodeTitle),
                episodeDescription = null,
                thumbnail = null,
                releaseInfo = null
            ),
            originalPoster = null,
            customLandscapePoster = null
        )
    }
}

private fun hidden(contentId: String?, videoId: String?): Boolean =
    SportsLiveExtraSources.isSpoilerSafe(contentId) || SportsLiveExtraSources.isSpoilerSafe(videoId)
