package com.nuvio.tv.core.sportslive.scores

/** How the repository attached a tracked card to its ESPN game (live.29 F1: the one attach, the score chip's). */
enum class AttachKind {
    /** Matched on the card's own feeds (its league, soccer/all, the college or women's fallback, tennis). */
    FEED,
    /** A card naming no sport, matched both sides STRONG on feeds polled for others (#206). */
    PIGGYBACK
}

/**
 * The ESPN game a tracked card is attached to, by card key ([LiveScoresRepository.attachments]). [leagueSlug]: the
 * game's own competition when [league] is soccer/all (for its [com.nuvio.tv.core.sportslive.truth.GameKey]); null when not known.
 */
data class SpineAttachment(val eventId: String, val league: EspnLeague, val kind: AttachKind, val leagueSlug: String? = null)

/**
 * A card's game status as SERVED (live.29 F2, plan §1.2): after the score delay, the watched game's hold and mask, and
 * the spoiler stamp, so a status never runs ahead of the picture or the chip. No score, clock or scorers: a score-only
 * change is no new status.
 *
 * [held]: the delay serves a just-ended final of a game being watched withheld (POST, no result, G1); the truth pass
 * treats it as still in play until released. [kept]: drawn from the scores kept for a re-open (live.23), not a fresh
 * answer. [silent]: served no more, kept in play by the #490 hold ([SpineHold]). [startMs] only when ESPN gives a time of
 * day (a TBD game's bare date is no kickoff).
 */
data class SpineStatus(
    val eventId: String,
    val state: ScoreState,
    val held: Boolean,
    val startMs: Long?,
    val mayResume: Boolean,
    val kept: Boolean,
    val silent: Boolean = false,
    /** ESPN calls a POST final (a POST it does not is no final, as everywhere else: review S5). */
    val isFinal: Boolean = false,
    /** ESPN's words for an OFF game ("Postponed", "Rain Delay"); null for every other state, so a clock tick emits nothing. */
    val offText: String? = null
)

/** live.29 step 2a: the read-only views of the repository's feeds the truth pass reads. Pure. */
object SportsLiveSpineView {

    /** [served] (by card key) as statuses; [heldEvents]: the event ids the delay serves withheld ([ScoreDelay.heldEvents]). */
    fun project(served: Map<String, ScoreSnapshot>, heldEvents: Set<String>): Map<String, SpineStatus> {
        if (served.isEmpty()) return emptyMap()
        return served.mapValues { (_, event) ->
            SpineStatus(
                eventId = event.eventId,
                state = event.state,
                held = event.state == ScoreState.POST && event.eventId in heldEvents,
                startMs = event.startMs?.takeIf { event.timeValid },
                mayResume = event.mayResume,
                kept = event.kept,
                isFinal = event.state == ScoreState.POST && event.isFinal,
                offText = event.clockText?.takeIf { event.state == ScoreState.OFF && it.isNotBlank() }
            )
        }
    }

    /** The served games ([matched], by card key) as attachments; [piggybacked]: the keys matched as [AttachKind.PIGGYBACK]. */
    fun attachments(matched: Map<String, ScoreSnapshot>, piggybacked: Set<String>): Map<String, SpineAttachment> {
        if (matched.isEmpty()) return emptyMap()
        return matched.mapValues { (key, event) ->
            SpineAttachment(event.eventId, event.league, if (key in piggybacked) AttachKind.PIGGYBACK else AttachKind.FEED, event.leagueSlug)
        }
    }
}
