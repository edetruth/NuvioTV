package com.nuvio.tv.data.repository

import com.nuvio.tv.core.sportslive.LinkContext
import com.nuvio.tv.core.sportslive.LinkVerdict
import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures
import com.nuvio.tv.core.sportslive.SportsLiveHostLimiter
import com.nuvio.tv.core.sportslive.SportsLiveNetworkEvidence
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.MASTER
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.SERVER_NOW
import com.nuvio.tv.core.sportslive.SportsLiveLinkFixtures.media
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** #586: the start probe (one read, real HTTP) on the shared fixture table, and its transport rules. */
class SportsLiveLinkProberVerdictTest {

    private val server = MockWebServer().apply { start() }

    @After
    fun close() {
        runCatching { server.shutdown() }
        SportsLiveNetworkEvidence.resetForTest()
    }

    @Test
    fun `a host that does not exist is dead only while the network is up, the same as the other callers (755)`() = runBlocking {
        val gone = "http://no-such-host.invalid/live/index.m3u8"
        SportsLiveNetworkEvidence.resetForTest(validated = { false })
        val offline = SportsLiveLinkProber().also { it.hostLimiter = SportsLiveHostLimiter() }.probe(gone, emptyMap())
        // Only judged where this machine's resolver answers NXDOMAIN rather than timing out or hijacking.
        assumeTrue(offline != ProbeVerdict.OK)
        assertEquals(ProbeVerdict.UNKNOWN, offline)
        SportsLiveNetworkEvidence.resetForTest(validated = { true })
        SportsLiveNetworkEvidence.recordResolved("site.api.espn.com")
        assertEquals(ProbeVerdict.DEAD, SportsLiveLinkProber().also { it.hostLimiter = SportsLiveHostLimiter() }.probe(gone, emptyMap()))
    }

    private fun httpDate(ms: Long): String =
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }.format(Date(ms))

    private fun reply(code: Int, body: String?, date: Long = SERVER_NOW, vararg extra: Pair<String, String>) =
        MockResponse().setResponseCode(code).apply {
            setHeader("Date", httpDate(date))
            extra.forEach { (k, v) -> setHeader(k, v) }
            if (body != null) setBody(body)
        }

    private fun probe(context: LinkContext = LinkContext.LIVE_GAME): ProbeVerdict = runBlocking {
        SportsLiveLinkProber().also { it.hostLimiter = SportsLiveHostLimiter() }.probe(server.url("/live/index.m3u8").toString(), emptyMap(), context)
    }

    private fun LinkVerdict.asProbe() = when (this) {
        LinkVerdict.LIVE -> ProbeVerdict.OK
        LinkVerdict.DEAD -> ProbeVerdict.DEAD
        LinkVerdict.UNKNOWN -> ProbeVerdict.UNKNOWN
    }

    @Test
    fun `every row of the shared table gives its start-race verdict, live game and replay`() {
        for (row in SportsLiveLinkFixtures.rows) {
            server.enqueue(reply(row.code, row.body))
            assertEquals("${row.name} live game", row.single.asProbe(), probe())
            server.enqueue(reply(row.code, row.body))
            assertEquals("${row.name} replay", row.replay.asProbe(), probe(LinkContext.REPLAY))
        }
    }

    @Test
    fun `a master's variant answers decide, the server clock is the variant's`() {
        fun variant(response: MockResponse): ProbeVerdict {
            server.enqueue(reply(200, MASTER))
            server.enqueue(response)
            return probe()
        }
        assertEquals(ProbeVerdict.OK, variant(reply(200, media(endedAt = SERVER_NOW - 10_000L))))
        assertEquals(ProbeVerdict.UNKNOWN, variant(reply(403, null)))
        assertEquals(ProbeVerdict.UNKNOWN, variant(reply(429, null)))
        assertEquals(ProbeVerdict.DEAD, variant(reply(404, null)))
        assertEquals(ProbeVerdict.DEAD, variant(reply(200, media(ended = true))))
        server.enqueue(reply(200, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n"))
        assertEquals("no variant", ProbeVerdict.DEAD, probe())
    }

    @Test
    fun `a CDN's Age is added to its Date`() {
        // Date says the playlist is fresh, Age says the copy is 20 minutes old.
        server.enqueue(reply(200, media(endedAt = SERVER_NOW - 10_000L), SERVER_NOW, "Age" to "1200"))
        assertEquals(ProbeVerdict.UNKNOWN, probe())
        server.enqueue(reply(200, media(endedAt = SERVER_NOW - 10_000L), SERVER_NOW, "Age" to "5"))
        assertEquals(ProbeVerdict.OK, probe())
    }

    @Test
    fun `a refused connection says nothing, it is not dead (586)`() {
        val url = server.url("/live/index.m3u8").toString()
        server.shutdown()
        assertEquals(ProbeVerdict.UNKNOWN, runBlocking { SportsLiveLinkProber().also { it.hostLimiter = SportsLiveHostLimiter() }.probe(url, emptyMap()) })
    }

    @Test
    fun `a DNS failure is told apart from no answer, also through a cause chain`() {
        assertTrue(SportsLiveManifestFetcher.isDnsFailure(UnknownHostException("x")))
        assertTrue(SportsLiveManifestFetcher.isDnsFailure(java.io.IOException("wrapped", UnknownHostException("x"))))
        assertTrue(!SportsLiveManifestFetcher.isDnsFailure(java.net.ConnectException("refused")))
        assertTrue(!SportsLiveManifestFetcher.isDnsFailure(java.net.SocketTimeoutException("slow")))
    }

    @Test
    fun `the fetcher gives a host that does not exist as a DNS failure and keeps the server clock (586)`() = runBlocking {
        server.enqueue(reply(200, media(), SERVER_NOW))
        val ok = SportsLiveManifestFetcher().fetch(server.url("/live/index.m3u8").toString(), emptyMap())
        assertNotNull(ok)
        assertEquals(SERVER_NOW, ok!!.dateMs)
        server.enqueue(reply(200, media(), SERVER_NOW, "Age" to "30"))
        assertEquals(SERVER_NOW + 30_000L, SportsLiveManifestFetcher().fetch(server.url("/x.m3u8").toString(), emptyMap())!!.dateMs)

        val gone = SportsLiveManifestFetcher().fetch("http://no-such-host.invalid/live/index.m3u8", emptyMap())
        // Only judged where this machine's resolver answers NXDOMAIN rather than timing out or hijacking.
        assumeTrue(gone != null)
        assertTrue(gone!!.dnsFailed)
        assertEquals(0, gone.code)
    }
}
