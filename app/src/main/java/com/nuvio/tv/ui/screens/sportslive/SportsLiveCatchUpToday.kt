package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.core.sportslive.scores.SportsResults
import com.nuvio.tv.domain.model.SportsLiveItem

/** #263 MD1: what a Catch Up entry is: a game with a replay to play, or a final with none yet. */
internal enum class CatchUpTodayKind { REPLAY, FINAL_NO_REPLAY }

/** Catch Up's shelves, in the order they are listed: Your teams, Today, Yesterday, then replays no ESPN game matched (#90). */
internal enum class CatchUpShelfKind { YOUR_TEAMS, TODAY, YESTERDAY, OTHER_REPLAYS }

/**
 * One game on Catch Up (#263). Deliberately no score, note, clock or duration field and no addon artwork (#1249, #343):
 * no Scores setting can draw a result from it. [title] is ESPN's matchup, else the replay's own title with any result
 * masked ([hiddenReplayText]) under every setting; [logoArt] ESPN's logos without records, null for an unmatched replay.
 * [replays]: what OK plays, the first item, its alternates, then other sources' copies; empty for [CatchUpTodayKind.FINAL_NO_REPLAY].
 */
internal data class CatchUpTodayEntry(
    val key: String,
    val kind: CatchUpTodayKind,
    val title: String,
    val league: String?,
    val startMs: Long?,
    val logoArt: GameArt?,
    val followed: Boolean,
    val saved: Boolean,
    val replays: List<SportsLiveItem>
)

internal data class CatchUpTodayShelf(val kind: CatchUpShelfKind, val entries: List<CatchUpTodayEntry>)

/** Catch Up's shelves; an empty one is left out. */
internal data class CatchUpToday(val shelves: List<CatchUpTodayShelf>) {
    val entries: List<CatchUpTodayEntry> get() = shelves.flatMap { it.entries }
}

/** A shelf lists at most this many games. */
internal const val CATCH_UP_SHELF_MAX = 30

/**
 * Catch Up (#263, MD1) from [finals] (ESPN's finals by days ago: [SportsResults.TODAY], [SportsResults.YESTERDAY]), the
 * Replays bucket [replays] and their strict ESPN games [matches] (by stream key). [mode] null (the Scores setting not read
 * yet): null, nothing drawn. Scores Off: no finals and no ESPN game used, every replay listed on its own, masked. A final
 * with its replays is one entry. Team folders are left out, and replays no game matched only when they start on ESPN's
 * Today or Yesterday ([nowMs]). Each shelf: saved for later first, then followed teams, then the newest, at most
 * [CATCH_UP_SHELF_MAX]. [matchup] names an ESPN game ("Away at Home").
 */
internal fun catchUpTodayOf(
    finals: Map<Int, List<ScoreSnapshot>>,
    replays: List<SportsLiveItem>,
    matches: Map<String, ScoreSnapshot>,
    mode: ScoresMode?,
    protection: SpoilerProtection,
    nowMs: Long,
    matchup: (ScoreSnapshot) -> String
): CatchUpToday? {
    mode ?: return null
    val scoresOff = mode == ScoresMode.OFF
    val days = if (scoresOff) emptyMap() else finals
    val strict = if (scoresOff) emptyMap() else matches
    val playable = replays.filter { it.apiType != "series" }
    val savedKeys = protection.savedReplayKeys(playable, strict)
    // Every source's copies of a game, the first card first (its alternates after it), by the game's event id.
    val byEvent = LinkedHashMap<String, MutableList<SportsLiveItem>>()
    val unmatched = ArrayList<SportsLiveItem>()
    for (item in playable) {
        val event = strict[item.streamKey]
        if (event == null) unmatched += item else byEvent.getOrPut(event.eventId) { ArrayList() } += listOf(item) + item.alternates
    }

    fun followed(event: ScoreSnapshot) = protection.followed.any { SportsResults.follows(it, event) }
    fun eventEntry(event: ScoreSnapshot, copies: List<SportsLiveItem>) = CatchUpTodayEntry(
        key = "e|${event.eventId}",
        kind = if (copies.isEmpty()) CatchUpTodayKind.FINAL_NO_REPLAY else CatchUpTodayKind.REPLAY,
        title = matchup(event),
        league = event.leagueName?.takeIf { it.isNotBlank() },
        startMs = event.startMs,
        logoArt = GameArt.ofEvent(event, records = false),
        followed = followed(event),
        saved = protection.isSaved(event.eventId) || copies.any { it.streamKey in savedKeys },
        replays = copies.distinctBy { it.streamKey }
    )

    val byShelf = LinkedHashMap<CatchUpShelfKind, MutableList<CatchUpTodayEntry>>()
    fun add(shelf: CatchUpShelfKind, entry: CatchUpTodayEntry) {
        byShelf.getOrPut(if (entry.followed) CatchUpShelfKind.YOUR_TEAMS else shelf) { ArrayList() } += entry
    }
    val listedEvents = HashSet<String>()
    for ((daysAgo, shelf) in listOf(SportsResults.TODAY to CatchUpShelfKind.TODAY, SportsResults.YESTERDAY to CatchUpShelfKind.YESTERDAY)) {
        for (event in days[daysAgo].orEmpty()) {
            // An individual sport's event has no sides to name (CatchUp.select leaves it out too).
            if (event.individual != null || !listedEvents.add(event.eventId)) continue
            add(shelf, eventEntry(event, byEvent[event.eventId].orEmpty()))
        }
    }
    // A replay matched to a game that is not among the finals (still in play when fetched) is listed by its game too.
    for ((eventId, copies) in byEvent) {
        if (eventId in listedEvents) continue
        val event = strict.values.first { it.eventId == eventId }
        add(CatchUpShelfKind.OTHER_REPLAYS, eventEntry(event, copies))
    }
    val window = EspnDay.of(nowMs).let { setOf(it, it.minusDays(1)) }
    for (item in unmatched) {
        val start = item.startMs ?: continue
        if (EspnDay.of(start) !in window) continue
        val copies = (listOf(item) + item.alternates).distinctBy { it.streamKey }
        add(
            CatchUpShelfKind.OTHER_REPLAYS,
            CatchUpTodayEntry(
                key = "r|${item.streamKey}",
                kind = CatchUpTodayKind.REPLAY,
                title = hiddenReplayText(singleLineTitle(item)).orEmpty(),
                league = null,
                startMs = start,
                logoArt = null,
                followed = item.followed || SportsLiveTeams.isFollowed(item, protection.followed),
                saved = copies.any { it.streamKey in savedKeys },
                replays = copies
            )
        )
    }
    val order = compareByDescending<CatchUpTodayEntry> { it.saved }.thenByDescending { it.followed }.thenByDescending { it.startMs ?: Long.MIN_VALUE }
    return CatchUpToday(
        CatchUpShelfKind.entries.mapNotNull { kind ->
            byShelf[kind]?.sortedWith(order)?.take(CATCH_UP_SHELF_MAX)?.let { CatchUpTodayShelf(kind, it) }
        }
    )
}
