package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.SportsLivePlayedTime
import com.nuvio.tv.core.sportslive.SportsLiveReplayResume
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * A game saved with "Watch later (no spoilers)" (#151), or one whose protection ended: by ESPN [eventId],
 * with ESPN's side names and start (what a Replays card is matched by). [endedAtMs] is set once protection
 * ended (Reveal result, the replay finished, or watched live); the entry is kept a while so "Hide scores of
 * my teams' games" does not protect the game again and so the end syncs to the other TVs.
 */
data class ProtectedGame(
    val eventId: String,
    val home: String?,
    val away: String?,
    val startMs: Long?,
    val savedAtMs: Long,
    val endedAtMs: Long? = null
)

/**
 * Spoiler protection (#151): which games hide their score everywhere. A game is protected when it was saved
 * for later within [PROTECT_MS] and not ended, or, with [myTeams] on ("Hide scores of my teams' games until
 * I've watched"), when a followed team plays in it, it started within [MY_TEAMS_PROTECT_MS] and it was not watched or
 * revealed; or, with [myTeamsResults] on ("Hide my teams' results until I reveal", M2, live.23), the same for a
 * followed team's finished game only (its live score is left to [myTeams]). Protection wins over the Scores setting and over Hide until focused's focus reveal; only the Game
 * page's Reveal result lifts it. Every surface reads it through [ScoreSnapshot.spoilerProtected], stamped by
 * [stamp] where the scores are served.
 */
data class SpoilerProtection(
    val games: List<ProtectedGame> = emptyList(),
    val myTeams: Boolean = false,
    val followed: List<FollowedTeam> = emptyList(),
    val nowMs: Long = 0L,
    val myTeamsResults: Boolean = false
) {
    private val byId: Map<String, ProtectedGame> by lazy { games.associateBy { it.eventId } }

    /** True when [event]'s score must stay hidden. */
    fun protects(event: ScoreSnapshot): Boolean {
        val entry = byId[event.eventId]
        if (entry != null) return entry.endedAtMs == null && nowMs - entry.savedAtMs < PROTECT_MS
        if (followed.isEmpty() || event.state == ScoreState.PRE) return false
        val finished = event.state == ScoreState.POST || event.isFinal
        if (!myTeams && !(myTeamsResults && finished)) return false
        val start = event.startMs ?: return false
        if (nowMs - start >= MY_TEAMS_PROTECT_MS) return false
        return TeamFollows.followersOf(followed, event, event.home).isNotEmpty() ||
            TeamFollows.followersOf(followed, event, event.away).isNotEmpty()
    }

    /**
     * True while a followed team's game that started at [startMs] is inside the my-teams window
     * ([MY_TEAMS_PROTECT_MS], #550); an unknown start counts as inside, so nothing shows early. Results' own
     * "Hide my teams' results" branch reads it, so every surface stops hiding at the same time.
     */
    fun inMyTeamsWindow(startMs: Long?): Boolean = startMs == null || nowMs - startMs < MY_TEAMS_PROTECT_MS

    /** True when [eventId] was saved for later and is still protected (the More… entry reads "Reveal result"). */
    fun isSaved(eventId: String): Boolean = byId[eventId]?.let { it.endedAtMs == null && nowMs - it.savedAtMs < PROTECT_MS } == true

    /**
     * True when the viewer chose to see [eventId]'s result, or watched it: its protection ended (Reveal result, the
     * replay played to its end, watched live). Results shows a followed team's score only then (results redesign).
     */
    fun revealed(eventId: String): Boolean = byId[eventId]?.endedAtMs != null

    /** The games saved for later and still protected, the newest first: Replays' "Saved for later". */
    val saved: List<ProtectedGame> get() = games.filter { isSaved(it.eventId) }.sortedByDescending { it.savedAtMs }

    /** [scores] with each snapshot's [ScoreSnapshot.spoilerProtected] set from these rules ([stamp]). */
    fun <K> stampAll(scores: Map<K, ScoreSnapshot>): Map<K, ScoreSnapshot> =
        scores.mapValues { (_, event) -> stamp(event) }

    /** [event] with [ScoreSnapshot.spoilerProtected] set from these rules. */
    fun stamp(event: ScoreSnapshot): ScoreSnapshot {
        val hidden = protects(event)
        return if (event.spoilerProtected == hidden) event else event.copy(spoilerProtected = hidden)
    }

    /**
     * The Replays cards of saved games ([saved]), by card key: a card strictly matched to the game
     * ([matches], Replays' own ESPN matches), else one naming the same two sides, either way round, within
     * [REPLAY_WINDOW_MS] of its start.
     */
    fun savedReplayKeys(replays: List<SportsLiveItem>, matches: Map<String, ScoreSnapshot>): Set<String> {
        val saved = saved
        if (saved.isEmpty()) return emptySet()
        val ids = saved.mapTo(HashSet()) { it.eventId }
        return replays.filterTo(LinkedHashSet()) { item ->
            matches[item.streamKey]?.eventId?.let { it in ids } == true || saved.any { sameGame(it, item) }
        }.mapTo(LinkedHashSet()) { it.streamKey }
    }

    companion object {
        /** A Watch later game's protection ends on its own this long after it was saved. */
        const val PROTECT_MS = 7 * 24 * 60 * 60_000L

        /**
         * A followed team's game (my teams switches) stays protected this long after its start (#550, user 2026-11-25):
         * its replay is listed only [REPLAY_WINDOW_MS], so a longer hide guards a game no longer watchable here.
         */
        const val MY_TEAMS_PROTECT_MS = 48 * 60 * 60_000L

        /** Ended entries are kept this long (so they sync and are not protected again), then dropped. */
        const val KEEP_ENDED_MS = PROTECT_MS + 24 * 60 * 60_000L

        /**
         * #686: a replay's own record (Reveal result or watched, for a replay with no ESPN game) is an ended entry whose
         * event id is this prefix and the replay's hashed key; never an ESPN id (ESPN ids are digits).
         */
        const val REPLAY_PREFIX = "replay:"

        /** #686: a replay's own record is kept as long as the replay gate knows the replay (its keep, plus a day). */
        const val KEEP_REPLAY_MS = 15 * 24 * 60 * 60_000L

        /** #686: at most this many replay records per profile (they ride along the profile's synced settings). */
        const val MAX_REPLAY_RECORDS = 200

        /** A replay is listed up to a day and a half after its game started. */
        const val REPLAY_WINDOW_MS = 36 * 60 * 60_000L

        /**
         * #686: a reveal or watch of a replay ends a saved game it names only by its sides when both starts are known and
         * this close: the same two teams' game a day later (a series) stays saved (owner D1: saved for later wins).
         */
        const val SAME_GAME_MS = 6 * 60 * 60_000L

        /**
         * #686: the short key a replay's own record (Reveal result, watched, resume) is stored under, after
         * [REPLAY_PREFIX]: a hash of its stream key, so no add-on id or address goes into synced settings.
         */
        fun replayKeyOf(streamKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(streamKey.toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

        /** #686: [replay]'s own record ([REPLAY_PREFIX] + [replayKeyOf]) ended at [nowMs], with its sides and start. */
        fun replayRecord(replay: SportsLiveItem, nowMs: Long): ProtectedGame = ProtectedGame(
            eventId = REPLAY_PREFIX + replayKeyOf(replay.streamKey),
            home = replay.teams?.home,
            away = replay.teams?.away,
            startMs = replay.startMs,
            savedAtMs = nowMs,
            endedAtMs = nowMs
        )

        /**
         * #686 (owner D1): [games] once the viewer revealed [replay] (Reveal result on its card) or watched it (past half,
         * or to its end) at [nowMs]: the games saved for later that it is end (its strict ESPN game [matched], else the
         * same two sides with both starts within [SAME_GAME_MS]); and its result is known: [matched] ended, else
         * [replay]'s own record.
         *
         * #743: [eventId] is the replay's ESPN game when known without its snapshot (the gate's match from Catch up): that
         * game ends as [matched] would, under the replay's sides and start, so Catch up, Results and the Game page follow.
         */
        fun endedReplay(
            games: List<ProtectedGame>,
            replay: SportsLiveItem,
            matched: ScoreSnapshot?,
            nowMs: Long,
            eventId: String? = matched?.eventId
        ): List<ProtectedGame> {
            val savedIds = games.filter { game ->
                game.endedAtMs == null && nowMs - game.savedAtMs < PROTECT_MS &&
                    ((eventId != null && game.eventId == eventId) || sameGameExactly(game, replay))
            }.mapTo(HashSet()) { it.eventId }
            val next = endedIds(games, savedIds, nowMs)
            if (matched != null) return ended(next, matched, nowMs)
            if (eventId != null) {
                if (next.any { it.eventId == eventId && it.endedAtMs != null }) return next
                val entry = (next.firstOrNull { it.eventId == eventId } ?: replayRecord(replay, nowMs).copy(eventId = eventId)).copy(endedAtMs = nowMs)
                return pruned(next.filterNot { it.eventId == eventId } + entry, nowMs)
            }
            val record = replayRecord(replay, nowMs)
            if (next.any { it.eventId == record.eventId && it.endedAtMs != null }) return next
            return pruned(next.filterNot { it.eventId == record.eventId } + record, nowMs)
        }

        /** [game] is [item] by its two sides and a start within [SAME_GAME_MS] (both known). */
        fun sameGameExactly(game: ProtectedGame, item: SportsLiveItem): Boolean {
            val start = game.startMs ?: return false
            val itemStart = item.startMs ?: return false
            return abs(itemStart - start) <= SAME_GAME_MS && sameGame(game, item)
        }

        /** True when [item] (a replay card) is [game]: the same two sides, either way round, near its start. */
        fun sameGame(game: ProtectedGame, item: SportsLiveItem): Boolean {
            val home = game.home ?: return false
            val away = game.away ?: return false
            val teams = item.teams ?: return false
            val start = game.startMs
            val itemStart = item.startMs
            if (start != null && itemStart != null && abs(itemStart - start) > REPLAY_WINDOW_MS) return false
            return (SportsLiveTeams.matches(home, teams.home) && SportsLiveTeams.matches(away, teams.away)) ||
                (SportsLiveTeams.matches(home, teams.away) && SportsLiveTeams.matches(away, teams.home))
        }

        /** What is stored for [event] saved at [nowMs]. */
        fun of(event: ScoreSnapshot, nowMs: Long): ProtectedGame = ProtectedGame(
            eventId = event.eventId,
            home = sideName(event.home),
            away = sideName(event.away),
            startMs = event.startMs,
            savedAtMs = nowMs
        )

        /** [games] with [event] saved (again) at [nowMs]. */
        fun saved(games: List<ProtectedGame>, event: ScoreSnapshot, nowMs: Long): List<ProtectedGame> =
            pruned(games.filterNot { it.eventId == event.eventId } + of(event, nowMs), nowMs)

        /**
         * [games] with protection of [event] ended at [nowMs]: a saved entry is marked ended; a game protected
         * only by "my teams" gets an ended entry, so it is not protected again.
         */
        fun ended(games: List<ProtectedGame>, event: ScoreSnapshot, nowMs: Long): List<ProtectedGame> {
            val current = games.firstOrNull { it.eventId == event.eventId }
            if (current?.endedAtMs != null) return pruned(games, nowMs)
            val entry = (current ?: of(event, nowMs)).copy(endedAtMs = nowMs)
            return pruned(games.filterNot { it.eventId == event.eventId } + entry, nowMs)
        }

        /** [games] with the saved entries [eventIds] ended at [nowMs] (a finished replay knows only the id). */
        fun endedIds(games: List<ProtectedGame>, eventIds: Set<String>, nowMs: Long): List<ProtectedGame> =
            pruned(games.map { if (it.eventId in eventIds && it.endedAtMs == null) it.copy(endedAtMs = nowMs) else it }, nowMs)

        /**
         * [games] without entries saved or ended over [KEEP_ENDED_MS] ago ([KEEP_REPLAY_MS] for a replay's own record, so
         * a reveal holds as long as the replay is known), and no more than [MAX_REPLAY_RECORDS] replay records (the newest).
         */
        fun pruned(games: List<ProtectedGame>, nowMs: Long): List<ProtectedGame> {
            val kept = games.filter {
                val keep = if (it.eventId.startsWith(REPLAY_PREFIX)) KEEP_REPLAY_MS else KEEP_ENDED_MS
                nowMs - maxOf(it.savedAtMs, it.endedAtMs ?: 0L) < keep
            }
            val replays = kept.filter { it.eventId.startsWith(REPLAY_PREFIX) }
            if (replays.size <= MAX_REPLAY_RECORDS) return kept
            val dropped = replays.sortedByDescending { maxOf(it.savedAtMs, it.endedAtMs ?: 0L) }.drop(MAX_REPLAY_RECORDS).toSet()
            return kept.filterNot { it in dropped }
        }

        private fun sideName(team: ScoreTeam): String? =
            listOf(team.displayName, team.shortDisplayName, team.name).firstOrNull { !it.isNullOrBlank() }?.trim()
    }
}

/**
 * The active profile's spoiler protection (#151) and its changes: save a game for later, reveal it, and the
 * ends that happen on their own (a saved game's replay played to its end, a followed team's game watched
 * live). The list lives in the profile's Sports & Live settings, so it syncs with them (#141).
 */
@Singleton
class SpoilerProtectionStore internal constructor(
    private val prefs: SportsLivePreferencesDataStore,
    private val played: SportsLivePlayedTime,
    private val now: () -> Long,
    private val scope: CoroutineScope
) {
    @Inject
    constructor(prefs: SportsLivePreferencesDataStore) : this(
        prefs = prefs,
        played = SportsLivePlayedTime.shared,
        now = System::currentTimeMillis,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    ) {
        // The full player's progress on a replay (#686 W2): watched once played past half.
        SportsLiveReplayResume.progress = ::onProgress
    }

    /** A replay being played (#686): who started it ([profile]), the card and its strict ESPN game. */
    private class Watching(val profile: Int, val replay: SportsLiveItem, val matched: ScoreSnapshot?, val eventId: String?)

    /** Replays started: content id to what playing it counts for (this process only, the newest [MAX_WATCHING]). */
    private val watching = ConcurrentHashMap<String, Watching>()

    val protection: Flow<SpoilerProtection> = prefs.spoilerProtection

    init {
        scope.launch {
            played.finished.collect { contentId -> onWatched(contentId) }
        }
    }

    /** More… → Watch later (no spoilers). */
    suspend fun saveForLater(event: ScoreSnapshot) {
        prefs.updateProtectedGames { SpoilerProtection.saved(it, event, now()) }
    }

    /** Reveal result: [event]'s protection ends. */
    suspend fun reveal(event: ScoreSnapshot) {
        prefs.updateProtectedGames { SpoilerProtection.ended(it, event, now()) }
    }

    /**
     * Reveal result on a Replays card (#686 W1): [replay]'s result shows for the active profile ([SpoilerProtection.endedReplay]:
     * its strict ESPN game [matched] ended, else its own record; a game saved for later that it is ends too).
     */
    suspend fun revealReplay(replay: SportsLiveItem, matched: ScoreSnapshot?, eventId: String? = matched?.eventId) {
        val profile = prefs.activeProfileId.value
        prefs.updateProtectedGames(profile) { SpoilerProtection.endedReplay(it, replay, matched, now(), eventId) }
    }

    /**
     * [replays] (one game's copies, [matched] its strict ESPN game) start playing for the active profile: the one played
     * past half of its length (time actually played, never where the seek bar sits: #364) or to its end counts as watched
     * for that profile, even after a switch meanwhile (#686 W2, critique B9): [SpoilerProtection.endedReplay].
     */
    fun onReplayStarted(replays: List<SportsLiveItem>, matched: ScoreSnapshot? = null, eventId: String? = matched?.eventId) {
        val profile = prefs.activeProfileId.value
        replays.forEach { replay -> watching[replay.id] = Watching(profile, replay, matched, eventId) }
        while (watching.size > MAX_WATCHING) watching.keys.firstOrNull()?.let(watching::remove) ?: break
    }

    /** The full player's progress on [contentId], a video [durationMs] long (0: a live stream, never watched). */
    fun onProgress(contentId: String?, durationMs: Long) {
        if (contentId == null || !watching.containsKey(contentId)) return
        if (!ReplayLifetime.replayWatched(played.playedMs(contentId), durationMs)) return
        scope.launch { onWatched(contentId) }
    }

    private suspend fun onWatched(contentId: String) {
        val playing = watching.remove(contentId) ?: return
        prefs.updateProtectedGames(playing.profile) { SpoilerProtection.endedReplay(it, playing.replay, playing.matched, now(), playing.eventId) }
    }

    /**
     * Followed teams' games played live (#151 setting): not protected afterwards. [profileId]: the profile that watched
     * (the alerts pass's own, review BLOCK-5); null reads the active one now.
     */
    suspend fun onWatchedLive(events: List<ScoreSnapshot>, profileId: Int? = null) {
        if (events.isEmpty()) return
        // #256 H7: the profile that watched, read before the wait below; the write goes to it after a switch too.
        val profile = profileId ?: prefs.activeProfileId.value
        // #681 (2): that profile's protection, not the active one's after a switch while this waited.
        val current = prefs.spoilerProtectionOf(profile).first()
        val fresh = events.filter { event -> current.games.none { it.eventId == event.eventId && it.endedAtMs != null } }
        if (fresh.isEmpty()) return
        prefs.updateProtectedGames(profile) { games -> fresh.fold(games) { acc, event -> SpoilerProtection.ended(acc, event, now()) } }
    }

    private companion object {
        const val MAX_WATCHING = 200
    }
}
