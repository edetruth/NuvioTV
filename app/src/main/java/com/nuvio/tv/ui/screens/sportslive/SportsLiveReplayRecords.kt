package com.nuvio.tv.ui.screens.sportslive

import android.util.AtomicFile
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.TeamPair
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ProtectedGame
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.io.File
import kotlin.math.abs

/**
 * #686 stage A (gate data v2): what the replay gate keeps of one card the Replays tab listed, so its answer is the same
 * after a restart as before it: what a followed team is checked against (the card's lean form, [LeanReplay]), when it
 * started and when Sports & Live first listed it (the D1 window), its strict ESPN game, and a team folder's videos.
 */
data class LeanReplay(
    val name: String,
    val home: String?,
    val away: String?,
    val sport: String?,
    val genres: List<String>,
    val catalogName: String,
    val apiType: String
) {
    /**
     * The card again, with every field [SportsLiveTeams.follows] and [SportsLiveTeams.knownSport] read (its sides, sport,
     * genres, catalog name and title); nothing else of it is kept.
     */
    fun toItem(): SportsLiveItem = SportsLiveItem(
        meta = MetaPreview(
            id = "", type = ContentType.UNKNOWN, rawType = apiType, name = name, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = genres
        ),
        addonId = "", addonName = "", addonBaseUrl = "", catalogKey = "", catalogName = catalogName,
        kind = SportsLiveKind.REPLAY, isLive = false, isChannel = false, startMs = null, sport = sport,
        teams = if (home != null && away != null) TeamPair(home, away) else null
    )

    companion object {
        /** Each text is kept to this many characters (a name longer than this is no real card's). */
        const val MAX_TEXT = 200
        private const val MAX_GENRES = 8

        fun of(item: SportsLiveItem): LeanReplay = LeanReplay(
            name = item.meta.name.take(MAX_TEXT),
            home = item.teams?.home?.take(MAX_TEXT),
            away = item.teams?.away?.take(MAX_TEXT),
            sport = item.sport?.take(MAX_TEXT),
            genres = item.meta.genres.take(MAX_GENRES).map { it.take(MAX_TEXT) },
            catalogName = item.catalogName.take(MAX_TEXT),
            apiType = item.apiType.take(MAX_TEXT)
        )
    }
}

/**
 * One replay the gate knows: [id] (the add-on's content id; lists are filtered by it), a team [folder] or a game,
 * [firstSeenMs] (when Sports & Live first listed it; never changes), [lastSeenMs] (renewed at most daily while listed:
 * the keep time), the [startMs] its add-on listed and the [effectiveStartMs] the section sorted it by, its strict ESPN
 * game [espnEventId], its [lean] card (null: read back from a v1 file), [replayKey] (a short hash of its stream key: what
 * per-profile records name it by, never an add-on id) and, for a folder, its [videos].
 */
data class KnownReplay(
    val id: String,
    val folder: Boolean,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val startMs: Long? = null,
    val effectiveStartMs: Long? = null,
    val espnEventId: String? = null,
    val lean: LeanReplay? = null,
    val replayKey: String = "",
    val videos: Set<String> = emptySet()
) {
    /** The card [lean] stands for, built once (a list asks about every card). */
    val leanItem: SportsLiveItem? by lazy { lean?.toItem() }

    companion object {
        /** [item] as first listed at [nowMs] (its alternates are known as their own records). */
        fun of(item: SportsLiveItem, nowMs: Long): KnownReplay = KnownReplay(
            id = item.id,
            folder = item.apiType == SERIES,
            firstSeenMs = nowMs,
            lastSeenMs = nowMs,
            startMs = item.listedStartMs ?: item.startMs,
            effectiveStartMs = item.startMs,
            lean = LeanReplay.of(item),
            replayKey = replayKeyOf(item.streamKey)
        )

        private const val SERIES = "series"
    }
}

/**
 * The short key a replay's per-profile record (Reveal, watched, resume) is stored under ([SpoilerProtection.REPLAY_PREFIX]
 * + this): a hash of its stream key, so no add-on id or address goes into synced settings.
 */
fun replayKeyOf(streamKey: String): String = SpoilerProtection.replayKeyOf(streamKey)

/** The replay gate's rules (#686, owner D1 option A). */
object ReplayRule {
    /** A followed team's replay under Show stays out of the rest of the app this long from its window's start (D1). */
    const val WINDOW_MS = SpoilerProtection.MY_TEAMS_PROTECT_MS

    /** A replay first listed over this long after its start is an archive game: no window, never hidden for my teams. */
    const val ARCHIVE_MS = 7 * 24 * 60 * 60_000L

    /** A reveal of the same two sides ends a replay with no exact key only when both starts are this close. */
    const val SAME_GAME_MS = 6 * 60 * 60_000L

    /**
     * When [r]'s 48 h start (D1: the later of its start and when it was first listed). An add-on start after the first
     * listing is a typo (a replay cannot be posted before its game), so the start is clamped to it; a replay first
     * listed over [ARCHIVE_MS] after its start is an old game and its window is its start (long over).
     */
    fun windowStart(r: KnownReplay): Long {
        val start = minOf(r.effectiveStartMs ?: r.startMs ?: r.firstSeenMs, r.firstSeenMs)
        return if (r.firstSeenMs - start > ARCHIVE_MS) start else r.firstSeenMs
    }

    /**
     * Whether known replay [r] stays out of (or masked in) the app for a profile with [rule] (null: not read, another
     * profile's, or a failed read) at [asOfMs]: the one decision the gate and the section both use.
     */
    fun hidden(r: KnownReplay, rule: SportsLiveReplayGate.Rule?, asOfMs: Long, keepMs: Long = SportsLiveReplayGate.KEEP_MS): Boolean {
        // 0. Listed too long ago: no longer known.
        if (asOfMs - r.lastSeenMs >= keepMs) return false
        // 1. Fail closed.
        rule ?: return true
        // 1b. A profile with Sports & Live off has no Replays tab to watch it from: nothing is hidden (owner, #686).
        if (!rule.sectionOn) return false
        val protection = rule.protection
        val saved = protection.games.filter { it.endedAtMs == null && asOfMs - it.savedAtMs < SpoilerProtection.PROTECT_MS }
        // 2. Saved for later beats any reveal of the same two teams (but not this card's own, for a save it cannot end).
        if (!r.folder && savedForLater(r, saved, protection.games)) return true
        // 3. Never show: the whole keep.
        if (rule.mode == ScoresMode.OFF) return true
        // 4. A team folder holds future games too: never ended by a reveal; scoped by sport (owner D1, safe direction).
        if (r.folder) {
            if (rule.mode != ScoresMode.SHOW) return true
            val folder = r.leanItem
            val myTeams = protection.myTeams || protection.myTeamsResults
            val followedInSport = folder?.let { item -> protection.followed.any { folderMayHold(it, item) } }
                ?: protection.followed.isNotEmpty()
            // A saved game's sport is not stored: any saved game counts for every folder (safe direction).
            return (myTeams && followedInSport) || saved.isNotEmpty()
        }
        // 5. Revealed or watched (an ended entry for this game).
        if (ended(r, protection.games)) return false
        // 6. Hide until I reveal: until rule 5.
        if (rule.mode == ScoresMode.HIDE_UNTIL_FOCUSED) return true
        // 7. Show: a followed team's game, under my teams' protection, inside its 48 h.
        val item = r.leanItem
        val followed = if (item == null) protection.followed.isNotEmpty() else protection.followed.any { SportsLiveTeams.follows(it, item) }
        return followed && (protection.myTeams || protection.myTeamsResults) && asOfMs < windowStart(r) + WINDOW_MS
    }

    /**
     * Whether team folder [folder] may hold [team]'s games: false only when both sports are known and clearly differ
     * (review BLOCK-2: "Basketball" and "NBA", a college or an ESPN league follow, an individual sport, all fail closed).
     * Sports are compared by ESPN sport family ("basketball", "hockey"...), soccer and American football as one
     * ("Football" names either).
     */
    fun folderMayHold(team: FollowedTeam, folder: SportsLiveItem): Boolean {
        val folderFamilies = EspnLeagueMap.leaguesFor(folder).mapTo(HashSet()) { family(it.sport) }
        if (folderFamilies.isEmpty()) return true
        val league = team.league?.split('/')?.takeIf { team.espnId != null && it.size == 2 && it[0].isNotBlank() }?.get(0)
        val teamFamilies = if (league != null) setOf(family(league))
        else team.sport?.let { sport -> EspnLeagueMap.leaguesFor(sport = sport, hints = emptyList()).mapTo(HashSet()) { family(it.sport) } }.orEmpty()
        if (teamFamilies.isEmpty()) return true
        return teamFamilies.any { it in folderFamilies }
    }

    private fun family(sport: String): String = if (sport == "soccer" || sport == "football") "football" else sport

    /** The next moments after [afterMs] where [r]'s answer may change on its own (window end, keep end). */
    fun boundaries(r: KnownReplay, keepMs: Long = SportsLiveReplayGate.KEEP_MS): List<Long> =
        listOf(r.lastSeenMs + keepMs, windowStart(r) + WINDOW_MS)

    /**
     * [r] is a game saved for later: exactly its ESPN game, else the same two sides near its start
     * ([SpoilerProtection.sameGame]). #686 fix 2: a save matched only by sides that [r]'s own reveal or watch cannot end
     * ([SpoilerProtection.endedReplay] ends a save within [SAME_GAME_MS] with both starts known: not the same teams' game
     * a day later, nor an undated pair) yields to [r]'s own exact record (its key, or its ESPN game, ended), so Reveal on
     * its card is never a dead button; the save itself stays (saved for later still hides that other game).
     */
    fun savedForLater(r: KnownReplay, protection: SpoilerProtection, asOfMs: Long): Boolean {
        if (r.folder) return false
        val saved = protection.games.filter { it.endedAtMs == null && asOfMs - it.savedAtMs < SpoilerProtection.PROTECT_MS }
        return savedForLater(r, saved, protection.games)
    }

    private fun savedForLater(r: KnownReplay, saved: List<ProtectedGame>, games: List<ProtectedGame>): Boolean {
        if (saved.isEmpty()) return false
        val event = r.espnEventId
        if (event != null && saved.any { it.eventId == event }) return true
        val item = r.leanItem ?: return true
        val dated = item.copy(startMs = r.effectiveStartMs ?: r.startMs)
        val own = SpoilerProtection.REPLAY_PREFIX + r.replayKey
        val ownEnded = games.any { it.endedAtMs != null && (it.eventId == own || it.eventId == event) }
        return saved.any { SpoilerProtection.sameGame(it, dated) && !(ownEnded && !SpoilerProtection.sameGameExactly(it, dated)) }
    }

    /**
     * An ended entry for [r]: exactly its ESPN game or its own key; else, only with no exact ESPN game or for another
     * copy's key, the same two sides with both starts known and within [SAME_GAME_MS], ended no earlier than 6 h before
     * its window (a reveal cannot predate the game): a back-to-back game of the same teams, or an undated pair, stays.
     */
    internal fun ended(r: KnownReplay, games: List<ProtectedGame>): Boolean {
        val own = SpoilerProtection.REPLAY_PREFIX + r.replayKey
        val ended = games.filter { it.endedAtMs != null }
        if (ended.isEmpty()) return false
        if (ended.any { it.eventId == own || (r.espnEventId != null && it.eventId == r.espnEventId) }) return true
        val item = r.leanItem ?: return false
        val teams = item.teams ?: return false
        val start = r.effectiveStartMs ?: r.startMs ?: return false
        // Review F2: a game revealed or watched live before its replay was posted late still counts (anchored on its start).
        val earliest = minOf(start, windowStart(r)) - SAME_GAME_MS
        return ended.any { entry ->
            (r.espnEventId == null || entry.eventId.startsWith(SpoilerProtection.REPLAY_PREFIX)) &&
                entry.startMs != null && abs(entry.startMs - start) <= SAME_GAME_MS &&
                (entry.endedAtMs ?: 0L) >= earliest &&
                sameSides(entry, teams)
        }
    }

    private fun sameSides(entry: ProtectedGame, teams: TeamPair): Boolean {
        val home = entry.home ?: return false
        val away = entry.away ?: return false
        return (SportsLiveTeams.matches(home, teams.home) && SportsLiveTeams.matches(away, teams.away)) ||
            (SportsLiveTeams.matches(home, teams.away) && SportsLiveTeams.matches(away, teams.home))
    }
}

/**
 * The gate's file form (v2): a header line, then one line per [KnownReplay], fields split by a unit separator, lists by
 * a record separator. Ids or texts holding either (or a newline) are never stored as they are.
 */
internal object KnownReplayCodec {
    const val VERSION = "v2"
    private const val SEP = '\u001F'
    private const val LIST = '\u001E'
    private const val FIELDS = 17

    fun storable(id: String): Boolean = id.isNotBlank() && '\n' !in id && SEP !in id && LIST !in id

    private fun clean(text: String?): String = text.orEmpty().filterNot { it == '\n' || it == '\r' || it == SEP || it == LIST }

    fun encode(records: Collection<KnownReplay>): String = buildString {
        append(VERSION)
        for (r in records) {
            if (!storable(r.id)) continue
            val lean = r.lean
            append('\n')
            listOf(
                r.id, if (r.folder) "f" else "g", r.firstSeenMs.toString(), r.lastSeenMs.toString(),
                r.startMs?.toString().orEmpty(), r.effectiveStartMs?.toString().orEmpty(), clean(r.espnEventId), clean(r.replayKey),
                if (lean == null) "" else "1", clean(lean?.name), clean(lean?.home), clean(lean?.away), clean(lean?.sport),
                lean?.genres.orEmpty().joinToString(LIST.toString(), transform = ::clean), clean(lean?.catalogName), clean(lean?.apiType),
                r.videos.filter(::storable).joinToString(LIST.toString())
            ).joinTo(this, SEP.toString())
        }
    }

    /** [text] read back; null when it is not a whole v2 file (no header, or a line cut short: a write cut off). */
    fun decode(text: String?): List<KnownReplay>? {
        val lines = text?.split('\n') ?: return null
        if (lines.first() != VERSION) return null
        val out = ArrayList<KnownReplay>(lines.size)
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val f = line.split(SEP)
            if (f.size != FIELDS) return null
            val first = f[2].toLongOrNull() ?: return null
            val last = f[3].toLongOrNull() ?: return null
            if (f[0].isBlank()) continue
            val lean = if (f[8] != "1") null else LeanReplay(
                name = f[9], home = f[10].ifEmpty { null }, away = f[11].ifEmpty { null }, sport = f[12].ifEmpty { null },
                genres = if (f[13].isEmpty()) emptyList() else f[13].split(LIST), catalogName = f[14], apiType = f[15]
            )
            out += KnownReplay(
                id = f[0], folder = f[1] == "f", firstSeenMs = first, lastSeenMs = last,
                startMs = f[4].toLongOrNull(), effectiveStartMs = f[5].toLongOrNull(), espnEventId = f[6].ifEmpty { null },
                replayKey = f[7], lean = lean, videos = if (f[16].isEmpty()) emptySet() else f[16].split(LIST).toSet()
            )
        }
        return out
    }

    /**
     * #117's v1 form ("v1", then `id SEP seenAt SEP f|g`): every id known again, failing closed (no card, so hidden under
     * every rule but a Show one with nothing followed or saved) until the section lists it again.
     */
    fun decodeV1(text: String?): List<KnownReplay> {
        val lines = text?.split('\n') ?: return emptyList()
        if (lines.first() != "v1") return emptyList()
        return lines.drop(1).mapNotNull { line ->
            val f = line.split(SEP)
            if (f.size != 3 || f[0].isBlank()) return@mapNotNull null
            val seen = f[1].toLongOrNull() ?: return@mapNotNull null
            KnownReplay(id = f[0], folder = f[2] == "f", firstSeenMs = seen, lastSeenMs = seen)
        }
    }
}

/** [SportsLiveMaskStore] in its own [file], replaced whole on each write ([AtomicFile]): a cut-off write never half-saves. */
class SportsLiveReplayFile(private val file: File) : SportsLiveMaskStore {
    override fun read(): String? = try {
        if (!file.exists()) null else AtomicFile(file).readFully().toString(Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    override fun write(text: String) {
        val atomic = AtomicFile(file)
        file.parentFile?.mkdirs()
        val out = try {
            atomic.startWrite()
        } catch (_: Exception) {
            return
        }
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (_: Exception) {
            atomic.failWrite(out)
        }
    }

}
