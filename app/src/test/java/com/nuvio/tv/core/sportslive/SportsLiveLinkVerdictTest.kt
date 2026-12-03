package com.nuvio.tv.core.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.MASTER
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.SERVER_NOW
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.media
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #586: the one rule, by verdict, and the kickoff and ended callers on the same table. The start probe's rows are in SportsLiveLinkProberVerdictTest. */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveLinkVerdictTest {

    /** The network is up (a validated connection and another host answered) unless a test says otherwise (#755). */
    @Before
    fun online() {
        SportsLiveNetworkEvidence.resetForTest(validated = { true })
        SportsLiveNetworkEvidence.recordResolved("site.api.espn.com")
    }

    @After
    fun reset() = SportsLiveNetworkEvidence.resetForTest()

    /** The device clock is hours off: only the server's Date decides freshness. */
    private val deviceNow = SERVER_NOW + 5 * 3_600_000L
    private val url = "https://h.invalid/live/index.m3u8"

    private fun fetchOf(code: Int, body: String?, dnsFailed: Boolean = false): suspend (String, Map<String, String>) -> ManifestResponse? =
        { _, _ -> ManifestResponse(code, body, dateMs = SERVER_NOW, dnsFailed = dnsFailed) }

    private suspend fun verdict(
        fetch: suspend (String, Map<String, String>) -> ManifestResponse?,
        context: LinkContext = LinkContext.LIVE_GAME,
        mode: ReadMode = ReadMode.SETTLED
    ) = SportsLiveLinkVerdict.check(fetch, url, emptyMap(), context, mode, { deviceNow }, {})

    @Test
    fun `every row gives its verdict for a single read, a settled read and a replay`() = runTest {
        for (row in SportsLiveLinkFixtures.rows) {
            val fetch = fetchOf(row.code, row.body)
            assertEquals("${row.name} single", row.single, verdict(fetch, mode = ReadMode.SINGLE))
            assertEquals("${row.name} settled", row.settled, verdict(fetch))
            assertEquals("${row.name} replay", row.replay, verdict(fetch, LinkContext.REPLAY, ReadMode.SINGLE))
        }
    }

    @Test
    fun `the kickoff check reads the same table`() = runTest {
        for (row in SportsLiveLinkFixtures.rows) {
            val check = SportsLiveLiveCheck(fetchOf(row.code, row.body), nowMs = { deviceNow }, wait = {})
            val expected = when (row.settled) {
                LinkVerdict.LIVE -> LiveVerdict.LIVE
                LinkVerdict.DEAD -> LiveVerdict.NOT_LIVE
                LinkVerdict.UNKNOWN -> LiveVerdict.UNKNOWN
            }
            assertEquals(row.name, expected, check.check(stream()))
        }
    }

    @Test
    fun `the ended check reads the same table`() = runTest {
        for (row in SportsLiveLinkFixtures.rows) {
            val verdicts = SportsLiveLinkVerdicts()
            val trust = SportsLiveSourceTrust()
            val checker = SportsLiveLinkChecker(fetchOf(row.code, row.body), SportsLiveSourceCooldown(), trust, verdicts, { deviceNow }, {})
            checker.offer(listOf(request()), this)
            runCurrent()
            assertEquals(row.name + " dead", row.settled == LinkVerdict.DEAD, "k" in verdicts.deadKeys)
            val share = when (row.settled) {
                LinkVerdict.DEAD -> 1.0
                LinkVerdict.LIVE -> 0.0
                LinkVerdict.UNKNOWN -> null
            }
            assertEquals(row.name + " trust", share, trust.deadShare("Addon A"))
        }
    }

    @Test
    fun `a DNS failure is dead for every caller, not no answer`() = runTest {
        val dns = fetchOf(0, null, dnsFailed = true)
        assertEquals(LinkVerdict.DEAD, verdict(dns))
        assertEquals(LiveVerdict.NOT_LIVE, SportsLiveLiveCheck(dns, nowMs = { deviceNow }, wait = {}).check(stream()))
        val verdicts = SportsLiveLinkVerdicts()
        SportsLiveLinkChecker(dns, SportsLiveSourceCooldown(), SportsLiveSourceTrust(), verdicts, { deviceNow }, {}).offer(listOf(request()), this)
        runCurrent()
        assertEquals(setOf("k"), verdicts.deadKeys)
        // No answer at all (a timeout) says nothing.
        assertEquals(LinkVerdict.UNKNOWN, verdict({ _, _ -> null }))
    }

    @Test
    fun `offline or DNS down, a DNS failure is no verdict for every caller (755)`() = runTest {
        val dns = fetchOf(0, null, dnsFailed = true)
        suspend fun kotlinx.coroutines.test.TestScope.assertUnknownEverywhere(why: String) {
            assertEquals(why, LinkVerdict.UNKNOWN, verdict(dns))
            assertEquals(why, LiveVerdict.UNKNOWN, SportsLiveLiveCheck(dns, nowMs = { deviceNow }, wait = {}).check(stream()))
            val verdicts = SportsLiveLinkVerdicts()
            SportsLiveLinkChecker(dns, SportsLiveSourceCooldown(), SportsLiveSourceTrust(), verdicts, { deviceNow }, {}).offer(listOf(request()), this)
            runCurrent()
            assertTrue(why, verdicts.deadKeys.isEmpty())
        }
        // No validated connection.
        SportsLiveNetworkEvidence.resetForTest(validated = { false })
        SportsLiveNetworkEvidence.recordResolved("site.api.espn.com")
        assertUnknownEverywhere("not validated")
        // Validated, but no other host answered lately (DNS down): the failing host is not evidence of itself.
        SportsLiveNetworkEvidence.resetForTest(validated = { true })
        assertUnknownEverywhere("no other host resolved")
        SportsLiveNetworkEvidence.recordResolved("bad.example")
        assertEquals(LinkVerdict.UNKNOWN, verdict({ _, _ -> ManifestResponse(0, null, dnsFailed = true, host = "bad.example") }))
        // Evidence goes stale.
        var now = 0L
        SportsLiveNetworkEvidence.resetForTest(validated = { true }, nowMs = { now })
        SportsLiveNetworkEvidence.recordResolved("site.api.espn.com")
        now = SportsLiveNetworkEvidence.RECENT_MS + 1
        assertUnknownEverywhere("stale evidence")
    }

    @Test
    fun `online with one bad host, a DNS failure is dead (755)`() = runTest {
        SportsLiveNetworkEvidence.recordResolved("good.example")
        assertEquals(LinkVerdict.DEAD, verdict({ _, _ -> ManifestResponse(0, null, dnsFailed = true, host = "bad.example") }))
    }

    @Test
    fun `the server's Date header decides freshness, not the device clock (586)`() = runTest {
        val body = media(endedAt = SERVER_NOW - 10_000L)
        // Device 5 h ahead: judged by the device, this playlist would be stale.
        assertEquals(LinkVerdict.LIVE, verdict({ _, _ -> ManifestResponse(200, body, dateMs = SERVER_NOW) }))
        assertEquals(LinkVerdict.DEAD, verdict({ _, _ -> ManifestResponse(200, body, dateMs = null) }))
        // And a stale playlist stays stale by the server's clock.
        val stale = media(endedAt = SERVER_NOW - 30 * 60_000L)
        assertEquals(LinkVerdict.DEAD, verdict({ _, _ -> ManifestResponse(200, stale, dateMs = SERVER_NOW) }))
    }

    @Test
    fun `a master leads to its first variant, and the variant's answer decides`() = runTest {
        fun fetch(variant: ManifestResponse?): suspend (String, Map<String, String>) -> ManifestResponse? = { u, _ ->
            if (u.endsWith("/live/index.m3u8")) ManifestResponse(200, MASTER, dateMs = SERVER_NOW) else if (u.endsWith("low/index.m3u8")) variant else null
        }
        val fresh = media(endedAt = SERVER_NOW - 10_000L)
        assertEquals(LinkVerdict.LIVE, verdict(fetch(ManifestResponse(200, fresh, dateMs = SERVER_NOW))))
        assertEquals(LinkVerdict.UNKNOWN, verdict(fetch(ManifestResponse(403, null))))
        assertEquals(LinkVerdict.UNKNOWN, verdict(fetch(null)))
        assertEquals(LinkVerdict.DEAD, verdict(fetch(ManifestResponse(404, null))))
        assertEquals(LinkVerdict.DEAD, verdict(fetch(ManifestResponse(0, null, dnsFailed = true))))
        assertEquals(LinkVerdict.DEAD, verdict(fetch(ManifestResponse(200, media(ended = true), dateMs = SERVER_NOW))))
        assertEquals(LinkVerdict.LIVE, verdict(fetch(ManifestResponse(200, media(ended = true), dateMs = SERVER_NOW)), LinkContext.REPLAY))
        // A master with no variant, or one listing masters, has nothing to play.
        assertEquals(LinkVerdict.DEAD, verdict(fetchOf(200, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n")))
        assertEquals(LinkVerdict.UNKNOWN, verdict(fetch(ManifestResponse(200, MASTER))))
    }

    @Test
    fun `the settled second read honours 404, a DNS failure, an empty body and an end (586)`() = runTest {
        val first = media(segments = 2)
        suspend fun second(answer: ManifestResponse?): LinkVerdict {
            var reads = 0
            return verdict({ _, _ -> if (reads++ == 0) ManifestResponse(200, first) else answer })
        }
        assertEquals(LinkVerdict.DEAD, second(ManifestResponse(404, null)))
        assertEquals(LinkVerdict.DEAD, second(ManifestResponse(410, null)))
        assertEquals(LinkVerdict.DEAD, second(ManifestResponse(0, null, dnsFailed = true)))
        assertEquals(LinkVerdict.DEAD, second(ManifestResponse(200, "")))
        assertEquals(LinkVerdict.DEAD, second(ManifestResponse(200, media(ended = true))))
        assertEquals(LinkVerdict.UNKNOWN, second(ManifestResponse(503, null)))
        assertEquals(LinkVerdict.UNKNOWN, second(null))
        // It moved on (a later media sequence): live.
        assertEquals(LinkVerdict.LIVE, second(ManifestResponse(200, first.replace("SEQUENCE:100", "SEQUENCE:101"))))
    }

    @Test
    fun `a malformed program date later in a playlist does not undate it`() {
        val body = media(endedAt = SERVER_NOW - 10_000L) + "#EXT-X-PROGRAM-DATE-TIME:not-a-date\n"
        assertTrue(SportsLiveHlsPlaylist.media(body).lastEndMs != null)
    }

    private fun stream() = Stream(
        name = "s", title = null, description = null, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = null, addonName = "A", addonLogo = null
    )

    private fun request() = LinkCheckRequest(
        key = "k", url = url, headers = emptyMap(), sourceBaseUrls = listOf("https://addon.invalid"),
        source = "Addon A", resolvedAtMs = 0L
    )
}
