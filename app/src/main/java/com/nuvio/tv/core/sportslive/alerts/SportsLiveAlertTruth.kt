package com.nuvio.tv.core.sportslive.alerts

import com.nuvio.tv.core.sportslive.scores.DemandScope
import com.nuvio.tv.core.sportslive.truth.LiveNowLogic
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthHub
import com.nuvio.tv.core.sportslive.truth.TruthGame
import com.nuvio.tv.core.sportslive.truth.TruthSnapshot
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.domain.model.SportsLiveItem
import javax.inject.Inject
import javax.inject.Provider

/**
 * live.29 step 8 (#533): the alerts' window on the truth pass. Under the classic list [at] is null and the alerts work as
 * before; under "Live Now: ESPN-first" they read each game's status from the snapshot and demand their games as the
 * [DemandScope.ALERTS] scope.
 */
interface SportsLiveAlertTruth {
    /**
     * The active profile's ESPN-first snapshot read at [nowMs]; null under the classic list. While the list is not known
     * yet (cold start) a WARMING snapshot: the alerts wait rather than act classic (review #533 L1).
     */
    fun at(nowMs: Long): TruthSnapshot?

    /** The games the alerts look at now (the ALERTS scope); empty when they stop. */
    fun demand(rows: List<SportsLiveItem>)

    companion object {
        /**
         * [snapshot] as the alerts of [profileId] may read it: another profile's (the first moment of a switch) counts as
         * nothing judged yet, so no game of the profile before is asked about.
         */
        fun forProfile(snapshot: TruthSnapshot?, profileId: Int?, nowMs: Long): TruthSnapshot? = when {
            snapshot == null -> null
            snapshot.profileId == profileId -> snapshot
            else -> TruthSnapshot.warming(nowMs, profileId)
        }

        /**
         * What [SportsLiveAlertTruth.at] hands out, by the list [logic] as read (null: not yet) and its [snapshot]: null
         * only for the classic list; WARMING (nothing judged) while the list or its first snapshot is not known.
         */
        fun read(logic: LiveNowLogic?, snapshot: TruthSnapshot?, nowMs: Long): TruthSnapshot? = when (logic) {
            LiveNowLogic.CLASSIC -> null
            LiveNowLogic.ESPN_FIRST -> snapshot ?: TruthSnapshot.warming(nowMs, null)
            null -> TruthSnapshot.warming(nowMs, null)
        }
    }
}

/**
 * The app's [SportsLiveAlertTruth]: the truth hub, reached through a [Provider] (the hub itself reads the alerts' "what
 * plays", so neither is built inside the other's constructor).
 */
class SportsLiveAlertHubTruth @Inject constructor(private val hub: Provider<SportsLiveTruthHub>) : SportsLiveAlertTruth {
    private val seam by lazy { SportsLiveTruthHub.Seam(hub.get(), DemandScope.ALERTS) }

    override fun at(nowMs: Long): TruthSnapshot? {
        val truth = hub.get()
        return SportsLiveAlertTruth.read(truth.liveNowLogicNow.value, truth.liveNowTruthAt(nowMs), nowMs)
    }

    override fun demand(rows: List<SportsLiveItem>) = seam(rows)
}

/** How the kickoff card's first line reads (#533), decided when it shows ([SportsLiveAlertTruthRules.header]). */
enum class KickoffHeader {
    /** "● LIVE  Just started": started at most [SportsLiveAlertEngine.KICKOFF_WINDOW_MS] ago (or classic, undated). */
    JUST_STARTED,

    /** "● LIVE" alone: a confirmed game that started longer ago (a card that waited, a re-ask, a deferred offer). */
    LIVE,

    /** "Stream ready", no red: a Probably live game, asked only once a stream was verified. */
    STREAM_READY,

    /** "Probably live", no red, and a line that its links can't be checked (#533 M3): no HLS link to verify. */
    LINKS_UNCHECKED
}

/** The truth pass's statuses as the alerts read them (live.29 step 8, #533); pure. */
object SportsLiveAlertTruthRules {
    /** A Pre seen this recently before the game is first seen live dates its kickoff to that moment (a slipped start). */
    const val PRE_FRESH_MS = 5 * 60_000L

    /** Nothing left to ask about: a final, a postponement or cancellation, or a game thought over. */
    fun over(status: TruthStatus?): Boolean =
        status == TruthStatus.Confirmed.Final ||
            (status is TruthStatus.Confirmed.Off && !status.mayResume) ||
            status is TruthStatus.Probably.Ended

    /** ESPN has the game before its start: scheduled, or a delay before play began. */
    fun preGame(status: TruthStatus?): Boolean =
        status == TruthStatus.Confirmed.Pre || (status is TruthStatus.Confirmed.Off && status.mayResume && !status.wasIn)

    /** Live to ask about now: confirmed in play, or probably live by its listing. */
    fun liveNow(status: TruthStatus?): Boolean = status == TruthStatus.Confirmed.Live || status is TruthStatus.Probably.Live

    /**
     * When [game] started, for its kickoff card; null when not known (no card then). Confirmed live: the moment it was
     * first seen live ([liveSeenAtMs]) when a Pre was seen at most [PRE_FRESH_MS] before ([preSeenAtMs]: ESPN's start
     * slipped, and the alerts watched it change), else ESPN's start. Probably live: its listed timed start.
     */
    fun startedAt(game: TruthGame, preSeenAtMs: Long?, liveSeenAtMs: Long?): Long? = when (game.status) {
        TruthStatus.Confirmed.Live ->
            if (preSeenAtMs != null && liveSeenAtMs != null && liveSeenAtMs - preSeenAtMs <= PRE_FRESH_MS) {
                liveSeenAtMs
            } else {
                game.event?.startMs ?: game.startMs?.takeIf { game.startKnown }
            }
        is TruthStatus.Probably.Live -> game.startMs?.takeIf { game.startKnown }
        else -> null
    }

    /** A game that started at [startedAtMs] is still kicking off at [nowMs] (#498: never a late "Just started"). */
    fun kickingOff(startedAtMs: Long?, nowMs: Long): Boolean =
        startedAtMs != null && nowMs - startedAtMs <= SportsLiveAlertEngine.KICKOFF_WINDOW_MS

    /**
     * The truth attaches [game] to ESPN game [eventId] with a confirmed status: only then may its score, close finish or
     * full time be announced (a Probably or Checking row's score never is).
     */
    fun confirms(game: TruthGame?, eventId: String): Boolean =
        game != null && game.status is TruthStatus.Confirmed && game.event?.eventId == eventId

    /** The first line of [alert]'s kickoff card at [nowMs]. */
    fun header(alert: SportsLiveAlert.Kickoff, nowMs: Long): KickoffHeader = when {
        alert.probable && alert.linksUnchecked -> KickoffHeader.LINKS_UNCHECKED
        alert.probable -> KickoffHeader.STREAM_READY
        alert.startedAtMs != null && !kickingOff(alert.startedAtMs, nowMs) -> KickoffHeader.LIVE
        else -> KickoffHeader.JUST_STARTED
    }
}
