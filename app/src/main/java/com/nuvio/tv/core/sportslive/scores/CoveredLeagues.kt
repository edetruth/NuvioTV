package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * live.29 step 4 (#536): the one answer to "which ESPN leagues cover this card", for the truth pass and every reader (the
 * estimate gate, the score wait, [LiveScoresRepository.hasScoreFeed], [SpineBudget.leaguesOf], classic `track`).
 *
 * A league is [EspnLeagueMap]'s routing for a source, minus the leagues the loaded lists veto ([TeamDirectory.foreignTo]:
 * neither side names any team of it). A league whose list is not loaded is never vetoed (fail open). A card routed only to
 * vetoed leagues is plainly uncovered (Probably live by start time; no feed polled for it, no wait, never stuck LIVE).
 * The college and women's fallbacks count: a misfiled women's game routed to the men's league is kept through its women's
 * counterpart, and a "Basketball" card of two schools through college basketball.
 *
 * Cost: [TeamDirectory.foreignTo] is memoised per (league, side, that league's list and learned generations), so a card
 * seen again, or another card with the same sides, is two hash lookups per league.
 */
object CoveredLeagues {

    /** Every league [item] and its alternates are covered by, each once, in routing order. */
    fun of(item: SportsLiveItem, directory: TeamDirectory = TeamDirectory.shared): List<EspnLeague> =
        (listOf(item) + item.alternates).flatMap { ofSource(it, directory) }.distinct()

    /** [source]'s covered leagues (one source of a merged card). */
    fun ofSource(source: SportsLiveItem, directory: TeamDirectory = TeamDirectory.shared): List<EspnLeague> {
        val routed = EspnLeagueMap.leaguesFor(source)
        if (routed.isEmpty()) return emptyList()
        val teams = source.teams ?: return routed + ownCollege(source, routed)
        fun foreign(league: EspnLeague) = directory.foreignTo(listOf(league), teams)
        val kept = routed.filterNot(::foreign).toMutableList()
        // An "American Football" card: college football is one of its own feeds, as track() polls it (review S11).
        ownCollege(source, routed).filterNot(::foreign).forEach { if (it !in kept) kept += it }
        if (kept.isNotEmpty()) return kept
        // Every routed league is vetoed: the college or women's counterpart may still hold the game.
        return listOfNotNull(fallbackFor(source, directory))
    }

    /** The college feed of a bare sport word (#66), else a men's soccer league's women's counterpart: null when vetoed. */
    fun fallbackFor(source: SportsLiveItem, directory: TeamDirectory = TeamDirectory.shared): EspnLeague? {
        val fallback = EspnLeagueMap.collegeFallbackFor(source) ?: EspnLeagueMap.womenFallbackFor(source) ?: return null
        val teams = source.teams ?: return fallback
        return fallback.takeUnless { directory.foreignTo(listOf(it), teams) }
    }

    /** The college feed that is one of a card's own feeds when it routes only to the NFL ("American Football"). */
    private fun ownCollege(source: SportsLiveItem, routed: List<EspnLeague>): List<EspnLeague> =
        if (routed == listOf(EspnLeagueMap.NFL) && EspnLeagueMap.collegeFallbackFor(source) == EspnLeagueMap.COLLEGE_FOOTBALL) {
            listOf(EspnLeagueMap.COLLEGE_FOOTBALL)
        } else emptyList()
}
