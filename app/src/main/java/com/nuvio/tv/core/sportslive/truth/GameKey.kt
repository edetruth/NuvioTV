package com.nuvio.tv.core.sportslive.truth

import com.nuvio.tv.core.sportslive.alerts.SportsLiveAlertEngine
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.domain.model.SportsLiveItem

/**
 * One game across sources (live.29, #433): for dedupe and cross-source marks only. A row's UI identity stays its
 * session-stable primary [SportsLiveItem.streamKey] (focus, settled rows, the frozen panel order); a GameKey can move
 * `stream:` → `teams:` → `espn:` as a game gets attached, so it never keys anything on screen.
 *
 * In order: `espn:{sport/league}:{eventId}` once attached to an ESPN event; else `teams:{sorted canonical sides}|{UTC
 * day}` (the alert engine's game key, [SportsLiveAlertEngine.gameKey], prefixed); else `event:{name}|{UTC day}` for a
 * named event with a start and no two sides; else `stream:{streamKey}`. Old marks stay readable through [legacyKeys].
 */
data class GameKey(val value: String) {
    override fun toString(): String = value

    companion object {
        private const val DAY_MS = 24 * 60 * 60_000L
        private val SPACES = Regex("""\s+""")

        /** [item]'s key; [event] is the ESPN game it is attached to (the score chip's game), null when none. */
        fun of(item: SportsLiveItem, event: ScoreSnapshot? = null): GameKey {
            if (event != null) return espn(event)
            if (item.isChannel) return stream(item)
            if (item.teams != null) return GameKey("teams:" + SportsLiveAlertEngine.gameKey(item))
            val start = item.startMs
            val name = item.meta.name.trim().lowercase().replace(SPACES, " ")
            if (start != null && name.isNotEmpty()) return GameKey("event:$name|${start / DAY_MS}")
            return stream(item)
        }

        /**
         * The key of ESPN [event]: soccer/all's games under their own competition (as [com.nuvio.tv.core.sportslive.SportsLiveMatchedEvents]
         * keeps them), so a game attached through soccer/all and through its league is one key.
         */
        fun espn(event: ScoreSnapshot): GameKey = espn(event.eventId, event.league, event.leagueSlug)

        /** The key of ESPN game [eventId] on [league], [leagueSlug] its own competition (soccer/all's games); see [espn]. */
        fun espn(eventId: String, league: EspnLeague, leagueSlug: String?): GameKey {
            val own = if (league == EspnLeagueMap.SOCCER_ALL && leagueSlug != null && leagueSlug != league.league) {
                EspnLeague("soccer", leagueSlug)
            } else {
                league
            }
            return GameKey("espn:${own.path}:$eventId")
        }

        private fun stream(item: SportsLiveItem) = GameKey("stream:${item.streamKey}")

        /**
         * What marks made before live.29 were stored under, for [item]: every source's stream key (a merged card's
         * alternates too) and the alert engine's unprefixed game key. A lookup tries [of] first, then these.
         */
        fun legacyKeys(item: SportsLiveItem): Set<String> =
            (listOf(item) + item.alternates).mapTo(LinkedHashSet()) { it.streamKey }.apply { add(SportsLiveAlertEngine.gameKey(item)) }
    }
}
