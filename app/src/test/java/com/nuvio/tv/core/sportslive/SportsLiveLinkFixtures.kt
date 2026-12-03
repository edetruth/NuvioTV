package com.nuvio.tv.core.sportslive

/**
 * One table of anonymised playlists and what the shared rule says about each (#586), run through all three callers: the start
 * probe (single read, over real HTTP), the kickoff check ([SportsLiveLiveCheck]) and the ended check ([SportsLiveLinkChecker]).
 */
internal object SportsLiveLinkFixtures {
    /** The server's clock in every fixture: playlists are dated against it, never against the device. */
    const val SERVER_NOW = 1_800_000_000_000L

    private fun instant(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()

    fun media(endedAt: Long? = null, ended: Boolean = false, segments: Int = 1) = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-TARGETDURATION:6")
        appendLine("#EXT-X-MEDIA-SEQUENCE:100")
        if (endedAt != null) appendLine("#EXT-X-PROGRAM-DATE-TIME:" + instant(endedAt - segments * 6_000L))
        repeat(segments) { i ->
            appendLine("#EXTINF:6.0,")
            appendLine("seg${100 + i}.ts")
        }
        if (ended) appendLine("#EXT-X-ENDLIST")
    }

    const val MASTER = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3000000\nhigh/index.m3u8\n"

    /**
     * A row: the answer (code, body) and the verdict for a live game read once (the start race), a live game read settled
     * (kickoff, ended check; an undated body is served unchanged twice) and a replay read once.
     */
    data class Row(
        val name: String,
        val code: Int,
        val body: String?,
        val single: LinkVerdict,
        val settled: LinkVerdict,
        val replay: LinkVerdict
    )

    private fun all(name: String, code: Int, body: String?, v: LinkVerdict) = Row(name, code, body, v, v, v)

    val rows: List<Row> = listOf(
        all("404", 404, null, LinkVerdict.DEAD),
        all("410", 410, null, LinkVerdict.DEAD),
        all("401", 401, null, LinkVerdict.UNKNOWN),
        all("403", 403, "forbidden", LinkVerdict.UNKNOWN),
        all("429", 429, null, LinkVerdict.UNKNOWN),
        all("500", 500, null, LinkVerdict.UNKNOWN),
        all("503", 503, null, LinkVerdict.UNKNOWN),
        all("empty body", 200, "", LinkVerdict.DEAD),
        all("blank body", 200, "  \n", LinkVerdict.DEAD),
        all("no segments", 200, "#EXTM3U\n#EXT-X-TARGETDURATION:6\n", LinkVerdict.DEAD),
        all("html, not a playlist", 200, "<html>blocked</html>", LinkVerdict.UNKNOWN),
        all("fresh dated", 200, media(endedAt = SERVER_NOW - 10_000L), LinkVerdict.LIVE),
        // The finished playlist: a dead live link, a working replay.
        Row("ENDLIST with segments", 200, media(ended = true, segments = 3), LinkVerdict.DEAD, LinkVerdict.DEAD, LinkVerdict.LIVE),
        Row("ENDLIST with dated segments", 200, media(endedAt = SERVER_NOW - 3_600_000L, ended = true), LinkVerdict.DEAD, LinkVerdict.DEAD, LinkVerdict.LIVE),
        // Stale: one read says nothing (never quarantines), settled says dead, a replay plays.
        Row("stale dated", 200, media(endedAt = SERVER_NOW - 10 * 60_000L), LinkVerdict.UNKNOWN, LinkVerdict.DEAD, LinkVerdict.LIVE),
        // Undated: the race takes it as today; settled needs it to move, and a body served unchanged has not.
        Row("undated, static", 200, media(), LinkVerdict.LIVE, LinkVerdict.DEAD, LinkVerdict.LIVE)
    )
}
