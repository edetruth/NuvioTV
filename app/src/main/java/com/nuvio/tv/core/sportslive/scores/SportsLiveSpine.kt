package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.domain.model.SportsLiveItem
import java.time.LocalDate

/**
 * live.29 ESPN schedule spine (plan §1.3, step 2b): which league x ESPN day feeds the truth hub asks the repository to
 * poll, beyond the feeds of the cards it tracks. Pure; [LiveScoresRepository.demandSpine] applies it. Nothing here runs
 * under the classic Live Now (no demand).
 */

/** The surfaces that demand rows (plan §1.3). Every surface demands every card it renders; no background rotation (G15). */
/** DUAL: the second-game picker while open; DUAL_PANES: dual screen's ▲ ▼ lineup while it is on (#581 review M1). */
enum class DemandScope { LIVE_NOW, HOME, PANEL, DUAL, DUAL_PANES, ALERTS }

/**
 * The rows each [DemandScope] renders; the hub hands their union to [LiveScoresRepository.demandSpine]. Demand changes
 * freshness, never the verdict of an answered feed. Not thread-safe: one owner (the hub).
 */
class SpineDemand {
    private val byScope = LinkedHashMap<DemandScope, List<SportsLiveItem>>()

    /**
     * [scope] now renders [rows] (empty: none); true when that changed anything the spine polls by (review S7): a row,
     * its follow, live mark, start, sport or merged sources.
     */
    fun set(scope: DemandScope, rows: List<SportsLiveItem>): Boolean {
        val before = byScope[scope].orEmpty()
        if (rows.isEmpty()) byScope -= scope else byScope[scope] = rows
        return before.map(::signature) != rows.map(::signature)
    }

    /**
     * Every scope's rows, one per stream key, in scope order; of two copies of a row the followed one, then the live one
     * (a scope may hold an older copy).
     */
    fun rows(): List<SportsLiveItem> {
        val best = LinkedHashMap<String, SportsLiveItem>()
        for (row in byScope.values.flatten()) {
            val kept = best[row.streamKey]
            if (kept == null || rank(row) > rank(kept)) best[row.streamKey] = row
        }
        return best.values.toList()
    }

    private fun rank(row: SportsLiveItem): Int = (if (row.followed) 2 else 0) + (if (row.isLive) 1 else 0)

    private fun signature(row: SportsLiveItem): List<Any?> = listOf(
        row.streamKey, row.followed, row.isLive, row.isChannel, row.startMs, row.sport, row.alternates.map { it.streamKey }
    )
}

/** A demanded league and whether a followed team's row demands it (D4: followed leagues always get a slot). */
data class SpineLeague(val league: EspnLeague, val followed: Boolean)

/** The spine's feeds in claim order: [always] before any card's feeds (followed and in-play leagues), [rest] after them. */
data class SpinePlan(val always: List<ScoreFeed>, val rest: List<ScoreFeed>)

object SpineBudget {

    /**
     * The leagues [rows] route to (every source's, as [EspnLeagueMap.leaguesFor] says), each once, followed when any
     * followed row names it. Never a channel's, nor an individual sport's (races, fights, golf: not confirmed in live.29, F10).
     */
    fun leaguesOf(rows: List<SportsLiveItem>): List<SpineLeague> {
        val followed = LinkedHashMap<EspnLeague, Boolean>()
        for (row in rows) {
            if (row.isChannel) continue
            val leagues = LinkedHashSet<EspnLeague>()
            for (source in listOf(row) + row.alternates) {
                val routed = EspnLeagueMap.leaguesFor(source)
                leagues += routed
                // An "American Football" card: college football is one of its own feeds, as track() polls it (review S11).
                if (routed == listOf(EspnLeagueMap.NFL) && EspnLeagueMap.collegeFallbackFor(source) == EspnLeagueMap.COLLEGE_FOOTBALL) {
                    leagues += EspnLeagueMap.COLLEGE_FOOTBALL
                }
            }
            // A row one source names a soccer league for never also demands soccer/all from a generic copy (review S11).
            if (leagues.any { it.sport == "soccer" && it != EspnLeagueMap.SOCCER_ALL }) leagues -= EspnLeagueMap.SOCCER_ALL
            for (league in leagues) {
                if (EspnIndividualResults.covers(league)) continue
                followed[league] = (followed[league] ?: false) || row.followed
            }
        }
        return followed.map { (league, isFollowed) -> SpineLeague(league, isFollowed) }
    }

    /**
     * D4 (#494), at [nowMs], at most [maxFeeds] feeds in all:
     * 1. always: followed leagues, then leagues in play ([inPlay]): their ESPN today, and yesterday when [yesterday] holds them;
     * 2. then the other demanded leagues' today, My sports ([mySports]) first;
     * 3. then their yesterday where wanted;
     * 4. then everyone's ESPN tomorrow (followed and in play first): upcoming rows inside the window.
     */
    fun plan(
        leagues: List<SpineLeague>,
        mySports: (EspnLeague) -> Boolean,
        inPlay: Set<EspnLeague>,
        yesterday: Set<EspnLeague>,
        nowMs: Long,
        maxFeeds: Int
    ): SpinePlan {
        if (leagues.isEmpty() || maxFeeds <= 0) return SpinePlan(emptyList(), emptyList())
        val (before, today, tomorrow) = EspnDay.window(nowMs)
        val top = leagues.filter { it.followed } + leagues.filter { !it.followed && it.league in inPlay }
        val topLeagues = top.mapTo(HashSet()) { it.league }
        val others = leagues.filter { it.league !in topLeagues }.sortedByDescending { mySports(it.league) }
        val always = LinkedHashSet<ScoreFeed>()
        for (entry in top) {
            if (entry.league in yesterday) always += ScoreFeed(entry.league, before)
            always += ScoreFeed(entry.league, today)
        }
        val rest = LinkedHashSet<ScoreFeed>()
        others.forEach { rest += ScoreFeed(it.league, today) }
        others.filter { it.league in yesterday }.forEach { rest += ScoreFeed(it.league, before) }
        (top + others).forEach { rest += ScoreFeed(it.league, tomorrow) }
        val first = always.take(maxFeeds)
        return SpinePlan(first, rest.filter { it !in always }.take(maxFeeds - first.size))
    }
}

object SpineWindow {
    /**
     * #491: the leagues whose ESPN yesterday the spine asks for at [nowMs]: those with an event in play on yesterday's
     * board ([inPlayYesterday]: a West-coast game past Eastern midnight), and each [candidates] league (an in-play or
     * untimed live row) once per ESPN day ([asked]: the yesterday each league's was last answered for), so cold open and
     * the Eastern rollover fetch it once, never every poll.
     */
    fun yesterdayWanted(
        candidates: Set<EspnLeague>,
        inPlayYesterday: Set<EspnLeague>,
        asked: Map<EspnLeague, LocalDate>,
        nowMs: Long
    ): Set<EspnLeague> {
        val yesterday = EspnDay.of(nowMs).minusDays(1)
        return inPlayYesterday + candidates.filter { asked[it] != yesterday }
    }
}
