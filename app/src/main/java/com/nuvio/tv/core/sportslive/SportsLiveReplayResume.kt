package com.nuvio.tv.core.sportslive

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Where a followed team's replay was left (coordinator 2026-11-20): by ESPN event id, never an addon url or id. */
data class ReplayPosition(val positionMs: Long, val durationMs: Long, val atMs: Long)

/**
 * Replay resume for Your teams and Home's Catch up (coordinator 2026-11-20). Sports stays out of upstream Continue
 * Watching (BUG15), so a replay's place is kept here instead, per profile ([SportsLiveReplayPositions]). A card's OK
 * [register]s its replays (the addon content ids the player will report) with their ESPN event and the place to start
 * from; the full player then starts there ([startFor]) and reports its progress ([onProgress]). Live streams are never
 * registered and have no duration, so they store nothing.
 */
object SportsLiveReplayResume {
    /** A place this early is not worth offering: the replay starts over. */
    const val MIN_RESUME_MS = 60_000L

    /** Played this far, the replay is done: nothing to resume. */
    const val DONE_SHARE = 0.95

    /** How long a place is kept (a replay leaves Your teams within 7 days of being saved for later). */
    const val KEEP_MS = 14L * 24 * 60 * 60 * 1000

    /** At most this many places per profile, the newest. */
    const val MAX_ENTRIES = 50

    /** A report this far before the start asked for is the player before its seek: ignored. */
    private const val SEEK_SLACK_MS = 10_000L
    private const val MAX_IDS = 200

    private val eventOf = LinkedHashMap<String, String>()
    private val startOf = HashMap<String, Long>()
    private val profileOf = HashMap<String, Int>()

    /**
     * Saves a replay's place for the profile that started it (null: the active one): set by [SportsLiveReplayPositions].
     */
    @Volatile
    var sink: ((profileId: Int?, eventId: String, positionMs: Long, durationMs: Long) -> Unit)? = null

    /**
     * The full player's progress on any Sports & Live replay (content id, length): #686 W2, a replay played past half
     * counts as watched ([com.nuvio.tv.core.sportslive.scores.SpoilerProtectionStore.onProgress]).
     */
    @Volatile
    var progress: ((contentId: String, durationMs: Long) -> Unit)? = null

    /**
     * OK on a replay card: its [contentIds] belong to [eventId] (an ESPN event id, or a replay's own key "replay:" + hash,
     * #686 W3), and start at [startMs] (null: from the beginning); its place is saved for [profileId] (the profile that
     * started it, even after a switch; null: the active one).
     */
    @Synchronized
    fun register(contentIds: Collection<String>, eventId: String, startMs: Long?, profileId: Int? = null) {
        contentIds.forEach { id ->
            eventOf.remove(id)
            eventOf[id] = eventId
            if (startMs != null && startMs > 0L) startOf[id] = startMs else startOf.remove(id)
            if (profileId != null) profileOf[id] = profileId else profileOf.remove(id)
        }
        while (eventOf.size > MAX_IDS) {
            val oldest = eventOf.keys.first()
            eventOf.remove(oldest)
            startOf.remove(oldest)
            profileOf.remove(oldest)
        }
    }

    /** Where the player starts [contentId] (until it has reported a place past it); null: as it would anyway. */
    @Synchronized
    fun startFor(contentId: String?): Long? = contentId?.let(startOf::get)

    @Synchronized
    fun eventFor(contentId: String?): String? = contentId?.let(eventOf::get)

    /** The full player's progress on [contentId]: a registered replay's place is saved. */
    fun onProgress(contentId: String?, positionMs: Long, durationMs: Long) {
        if (contentId == null || durationMs <= 0L || positionMs <= 0L) return
        progress?.invoke(contentId, durationMs)
        val (event, profile) = synchronized(this) {
            val event = eventOf[contentId] ?: return
            val start = startOf[contentId]
            if (start != null) {
                if (positionMs + SEEK_SLACK_MS < start) return
                startOf.remove(contentId)
            }
            event to profileOf[contentId]
        }
        sink?.invoke(profile, event, positionMs, durationMs)
    }

    /** Where a card offers to resume [position]; null: start over (too early, or done). */
    fun resumeAt(position: ReplayPosition?): Long? = position?.takeIf {
        it.positionMs >= MIN_RESUME_MS && (it.durationMs <= 0L || it.positionMs < it.durationMs * DONE_SHARE)
    }?.positionMs

    /** "1:12:30", or "12:30" under an hour. */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** [positions] with [eventId] at [position] (null: forgotten), older than [KEEP_MS] dropped, the newest [MAX_ENTRIES]. */
    fun updated(positions: Map<String, ReplayPosition>, eventId: String, position: ReplayPosition?, nowMs: Long): Map<String, ReplayPosition> {
        val next = if (position == null) positions - eventId else positions + (eventId to position)
        return next.filterValues { nowMs - it.atMs < KEEP_MS }
            .entries.sortedByDescending { it.value.atMs }
            .take(MAX_ENTRIES)
            .associate { it.key to it.value }
    }

    /** Stored as "position:duration:at" strings (plain types survive minification). */
    fun encode(positions: Map<String, ReplayPosition>): Map<String, String> =
        positions.mapValues { (_, p) -> "${p.positionMs}:${p.durationMs}:${p.atMs}" }

    fun decode(stored: Map<String, String>): Map<String, ReplayPosition> = stored.mapNotNull { (event, value) ->
        val parts = value.split(':').mapNotNull { it.toLongOrNull() }
        if (parts.size != 3) null else event to ReplayPosition(parts[0], parts[1], parts[2])
    }.toMap()

    @VisibleForTesting
    @Synchronized
    internal fun reset() {
        eventOf.clear()
        startOf.clear()
        profileOf.clear()
        sink = null
        progress = null
    }
}

/** The active profile's replay places ([SportsLiveReplayResume]); it saves what the player reports. */
@Singleton
class SportsLiveReplayPositions internal constructor(
    private val prefs: SportsLivePreferencesDataStore,
    /** Where places are saved (tests pass their own, so the writes run on the test scheduler). */
    private val scope: CoroutineScope
) {
    @Inject constructor(prefs: SportsLivePreferencesDataStore) : this(prefs, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    val positions: Flow<Map<String, ReplayPosition>> = prefs.replayPositions

    init {
        SportsLiveReplayResume.sink = { profile, event, position, duration ->
            scope.launch { save(profile, event, ReplayPosition(position, duration, System.currentTimeMillis())) }
        }
        // Played to its end: nothing left to resume.
        scope.launch {
            SportsLivePlayedTime.shared.finished.collect { contentId ->
                SportsLiveReplayResume.eventFor(contentId)?.let { forget(it) }
            }
        }
    }

    private suspend fun save(profileId: Int?, eventId: String, position: ReplayPosition?) {
        val nowMs = System.currentTimeMillis()
        val profile = profileId ?: prefs.activeProfileId.value
        prefs.updateReplayPositions(profile) { SportsLiveReplayResume.updated(it, eventId, position, nowMs) }
    }

    /**
     * OK on a replay (#686 W3: the Replays tab, Results, Catch up): its [contentIds] start at [startMs] and save their
     * place under [eventId] for the profile playing them now.
     */
    fun register(contentIds: Collection<String>, eventId: String, startMs: Long?) {
        SportsLiveReplayResume.register(contentIds, eventId, startMs, prefs.activeProfileId.value)
    }

    /** Start over: the place is forgotten. */
    fun forget(eventId: String) {
        val profile = prefs.activeProfileId.value
        scope.launch { save(profile, eventId, null) }
    }
}

/**
 * #686: the one way a replay starts from Sports & Live, wherever it is started (the Replays tab, Results, Live Now's
 * strip, Home's Catch up, the Game page, the Full-Time alert; OK, Choose stream or Start over), just before it plays:
 * [replays] (one game's copies, [matched] their strict ESPN game) start at [resumeAt] and save their place under [key]
 * (with [startOver]: from the beginning, the place forgotten), and the one played past half or to its end counts as
 * watched for the profile that started it ([SpoilerProtectionStore.onReplayStarted]).
 */
@Singleton
class SportsLiveReplayStarts @Inject constructor(
    private val positions: SportsLiveReplayPositions,
    private val spoilers: SpoilerProtectionStore
) {
    fun start(
        replays: List<SportsLiveItem>,
        matched: ScoreSnapshot?,
        key: String,
        resumeAt: Long?,
        startOver: Boolean = false,
        oldKeys: Collection<String> = emptyList()
    ) {
        if (startOver) positions.forget(key)
        // #743 (read old, write new): a place kept under the replay's own key before its ESPN game was known moves to [key].
        oldKeys.filter { it != key }.forEach(positions::forget)
        positions.register(replays.map { it.id }, key, if (startOver) null else resumeAt)
        // #743: [key] is the game's ESPN id whenever one is known (a strict match or the gate's), so watched ends that game.
        spoilers.onReplayStarted(replays, matched, eventId = key.takeUnless { it.startsWith(SpoilerProtection.REPLAY_PREFIX) })
    }

    /** Every place worth offering for the active profile, by key (what the cards say). */
    suspend fun offered(): Map<String, Long> =
        positions.positions.first().mapNotNull { (key, position) -> SportsLiveReplayResume.resumeAt(position)?.let { key to it } }.toMap()
}
