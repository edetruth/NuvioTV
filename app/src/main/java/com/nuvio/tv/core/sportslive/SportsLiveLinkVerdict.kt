package com.nuvio.tv.core.sportslive

import kotlinx.coroutines.CancellationException

/** What the shared rule says about one link (#586). */
enum class LinkVerdict {
    /** A media playlist that is moving (or, for a replay, plays). */
    LIVE,

    /** It will not play: 404/410, a DNS failure while the network is up (#755), an empty or segment-less playlist, an ENDLIST (live game), or one gone stale. */
    DEAD,

    /** No verdict: 401/403/429/5xx, a timeout, a refused connection, a redirect not followed, a body that is no playlist. Never dead. */
    UNKNOWN
}

/** What the link is for: a replay's finished (ENDLIST) playlist plays, a live game's does not (#586). */
enum class LinkContext { LIVE_GAME, REPLAY }

/**
 * How many reads the verdict may take (#586). SINGLE is the 3 s start race: one read, an undated playlist with segments is
 * LIVE, a stale one says nothing (never dead). SETTLED is the kickoff and ended checks and anything worded on a row: an
 * undated playlist is read twice and is LIVE only when it moved on; a stale one is DEAD.
 */
enum class ReadMode { SINGLE, SETTLED }

/**
 * The one rule for "is this link live" (#586), used by the start probe, the kickoff check and the ended check:
 * - DEAD only for 404/410, a DNS failure while the network is up (#755), an empty or segment-less playlist, and (live game) ENDLIST or, settled, stale
 *   segments. Anything else that is not a clean answer is UNKNOWN, which never lowers a learned speed, quarantines or ends a game.
 * - A master playlist says nothing on its own: its first variant is read and judged.
 * - Freshness is judged against the server's clock ([ManifestResponse.dateMs]) when it gave one, else the device's.
 */
object SportsLiveLinkVerdict {
    /** Segments whose wall-clock end is within this of now are recent. */
    const val RECENT_MS = 2 * 60_000L

    private const val DEFAULT_TARGET_S = 6
    private const val MIN_WAIT_S = 2
    private const val MAX_WAIT_S = 10

    /**
     * The verdict of the HTTP answer alone: null when [response] is a 2xx whose body is still to be judged ([media]).
     * No answer at all, a timeout, an auth or rate-limit or server error: UNKNOWN.
     */
    fun answer(response: ManifestResponse?): LinkVerdict? {
        if (response == null) return LinkVerdict.UNKNOWN
        // #755: a DNS failure is DEAD only while the network is demonstrably up; offline or DNS down is no verdict.
        if (response.dnsFailed) {
            return if (SportsLiveNetworkEvidence.dnsFailureMeansDead(response.host)) LinkVerdict.DEAD else LinkVerdict.UNKNOWN
        }
        val code = response.code
        if (code == 404 || code == 410) return LinkVerdict.DEAD
        return if (code in 200..299) null else LinkVerdict.UNKNOWN
    }

    /**
     * A media playlist [body] (a 2xx answer, not a master) read at [nowMs]; null when it needs a second read
     * ([ReadMode.SETTLED] and undated). A master is the caller's to follow.
     */
    fun media(body: String?, context: LinkContext, mode: ReadMode, nowMs: Long): LinkVerdict? {
        if (body.isNullOrBlank()) return LinkVerdict.DEAD
        if (!SportsLiveHlsPlaylist.isPlaylist(body)) return LinkVerdict.UNKNOWN
        val media = SportsLiveHlsPlaylist.media(body)
        if (media.segments == 0) return LinkVerdict.DEAD
        // A replay's playlist is finished by nature; it plays, so it is neither ended nor stale.
        if (context == LinkContext.REPLAY) return LinkVerdict.LIVE
        if (media.ended) return LinkVerdict.DEAD
        val end = media.lastEndMs ?: return if (mode == ReadMode.SINGLE) LinkVerdict.LIVE else null
        return when {
            nowMs - end <= RECENT_MS -> LinkVerdict.LIVE
            mode == ReadMode.SETTLED -> LinkVerdict.DEAD
            else -> LinkVerdict.UNKNOWN
        }
    }

    /**
     * Reads [url] with [fetch] and judges it (the kickoff and ended checks; the start probe reads with its own client and uses
     * [answer] and [media]): a master leads to its first variant (relative to where it was finally read, the headers only
     * going on to the link's own host, #279), an undated playlist read for [ReadMode.SETTLED] is read again one target
     * duration later ([wait]) and judged by the same rules before it is compared. Urls are never logged.
     */
    suspend fun check(
        fetch: suspend (url: String, headers: Map<String, String>) -> ManifestResponse?,
        url: String,
        headers: Map<String, String>,
        context: LinkContext,
        mode: ReadMode,
        nowMs: () -> Long,
        wait: suspend (Long) -> Unit
    ): LinkVerdict {
        suspend fun read(u: String, h: Map<String, String>): ManifestResponse? = try {
            fetch(u, h)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val top = read(url, headers)
        answer(top)?.let { return it }
        var current = top!!
        var mediaUrl = url
        var mediaHeaders = headers
        val topBody = current.body
        if (topBody != null && SportsLiveHlsPlaylist.isPlaylist(topBody) && SportsLiveHlsPlaylist.isMaster(topBody)) {
            mediaUrl = SportsLiveHlsPlaylist.firstVariant(topBody, current.finalUrl ?: url) ?: return LinkVerdict.DEAD
            mediaHeaders = SportsLiveStreamHeaders.forFollowUp(url, mediaUrl, headers)
            val variant = read(mediaUrl, mediaHeaders)
            answer(variant)?.let { return it }
            current = variant!!
            // A master listing masters: nothing to play from here.
            val inner = current.body
            if (inner != null && SportsLiveHlsPlaylist.isPlaylist(inner) && SportsLiveHlsPlaylist.isMaster(inner)) return LinkVerdict.UNKNOWN
        }
        media(current.body, context, mode, current.dateMs ?: nowMs())?.let { return it }
        // SETTLED and undated: it must move on between two reads.
        val first = SportsLiveHlsPlaylist.media(current.body!!)
        wait(((first.targetDurationS ?: DEFAULT_TARGET_S).coerceIn(MIN_WAIT_S, MAX_WAIT_S)) * 1_000L)
        val again = read(mediaUrl, mediaHeaders)
        answer(again)?.let { return it }
        val body = again!!.body
        if (body.isNullOrBlank()) return LinkVerdict.DEAD
        if (!SportsLiveHlsPlaylist.isPlaylist(body)) return LinkVerdict.UNKNOWN
        val second = SportsLiveHlsPlaylist.media(body)
        if (second.ended || second.segments == 0) return LinkVerdict.DEAD
        return if (SportsLiveHlsPlaylist.advanced(first, second)) LinkVerdict.LIVE else LinkVerdict.DEAD
    }
}
