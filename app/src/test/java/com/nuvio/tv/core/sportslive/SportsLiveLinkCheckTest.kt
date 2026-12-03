package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #60 phase 2: the ended-game link check and its limits. */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveLinkCheckTest {

    private var now = 0L
    private val fetched = mutableListOf<String>()
    private var answer: (String) -> ManifestResponse? = { ManifestResponse(404, null) }
    private val cooldown = SportsLiveSourceCooldown(nowMs = { now })
    private val trust = SportsLiveSourceTrust()
    private val checker = SportsLiveLinkChecker(
        fetch = { url, _ -> fetched += url; answer(url) },
        cooldown = cooldown,
        trust = trust,
        nowMs = { now }
    )

    private fun request(key: String, base: String = "https://addon.invalid", source: String = "Addon A", resolvedAtMs: Long = 0L) =
        LinkCheckRequest(
            key = key, url = "https://cdn.invalid/$key.m3u8", headers = emptyMap(), sourceBaseUrls = listOf(base),
            source = source, resolvedAtMs = resolvedAtMs
        )

    @Test
    fun `only an already-resolved plain HLS link is checked, with its request headers`() {
        val item = game("g")
        assertNull("nothing resolved: never resolve just to test", SportsLiveManifestVerdict.requestFor(item, null, 0L))
        assertNull(SportsLiveManifestVerdict.requestFor(item, stream("https://cdn.invalid/file.mp4"), 0L))
        assertNull(SportsLiveManifestVerdict.requestFor(item, stream("magnet:?xt=urn:btih:abc"), 0L))
        val headers = mapOf("Referer" to "https://site.invalid/")
        val request = SportsLiveManifestVerdict.requestFor(item, stream("https://cdn.invalid/live/index.m3u8?token=1", headers), 42L)!!
        assertEquals(42L, request.resolvedAtMs)
        assertEquals(item.streamKey, request.key)
        assertEquals(headers, request.headers)
        assertEquals(listOf(item.addonBaseUrl), request.sourceBaseUrls)
    }

    // Rate limits

    @Test
    fun `each resolved link is checked once, at most four a minute`() = runTest {
        val started = checker.offer((1..6).map { request("k$it") }, this)
        runCurrent()
        assertEquals(listOf("k1", "k2", "k3", "k4"), started)
        assertEquals(4, fetched.size)
        // The same minute: nothing more, and a card checked once is never checked again.
        assertEquals(emptyList<String>(), checker.offer(listOf(request("k1"), request("k5")), this))
        now += 60_000L
        assertEquals(listOf("k5", "k6"), checker.offer((1..6).map { request("k$it") }, this))
        runCurrent()
        assertEquals(6, fetched.size)
    }

    @Test
    fun `a card whose source cools down waits, and is checked once the cool-down ends`() = runTest {
        cooldown.note("https://addon.invalid", "Addon A", minutes = 2)
        assertEquals(emptyList<String>(), checker.offer(listOf(request("k1")), this))
        runCurrent()
        assertTrue(fetched.isEmpty())
        // Other sources are not held back.
        assertEquals(listOf("k2"), checker.offer(listOf(request("k2", base = "https://other.invalid")), this))
        now += 2 * 60_000L + 1
        assertEquals(listOf("k1"), checker.offer(listOf(request("k1")), this))
    }

    // Verdicts

    @Test
    fun `only a dead link is reported, and each source's verdicts are kept`() = runTest {
        answer = { url ->
            when {
                "dead" in url -> ManifestResponse(404, null)
                "alive" in url -> ManifestResponse(200, live())
                else -> null
            }
        }
        now = 1_000L
        checker.offer(listOf(request("dead"), request("alive", source = "Addon B"), request("silent", source = "Addon B")), this)
        runCurrent()
        assertEquals(mapOf("dead" to SportsLiveLinkVerdicts.Dead(atMs = 1_000L, resolvedAtMs = 0L)), checker.dead.value)
        assertEquals(1.0, trust.deadShare("Addon A")!!, 0.0)
        // An unclear answer counts for nothing.
        assertEquals(0.0, trust.deadShare("Addon B")!!, 0.0)
        assertNull(trust.deadShare("Addon C"))
    }

    @Test
    fun `a dead verdict goes when fresh links come back, or when a later check finds the link alive`() = runTest {
        var reply: ManifestResponse? = ManifestResponse(404, null)
        val verdicts = SportsLiveLinkVerdicts()
        val checker = SportsLiveLinkChecker(fetch = { _, _ -> reply }, cooldown = cooldown, trust = trust, verdicts = verdicts, nowMs = { now })
        checker.offer(listOf(request("k", resolvedAtMs = 100L)), this)
        runCurrent()
        assertEquals(setOf("k"), verdicts.deadKeys)
        // The same resolve again: no new check, and the verdict stands.
        assertFalse(checker.clearIfSuperseded(request("k", resolvedAtMs = 100L)))
        assertEquals(emptyList<String>(), checker.offer(listOf(request("k", resolvedAtMs = 100L)), this))
        assertEquals(setOf("k"), verdicts.deadKeys)

        // A later resolve: fresh links, the verdict goes, and the new link is checked in its turn.
        assertTrue(checker.clearIfSuperseded(request("k", resolvedAtMs = 200L)))
        assertTrue(verdicts.deadKeys.isEmpty())
        checker.offer(listOf(request("k", resolvedAtMs = 200L)), this)
        runCurrent()
        // Dead again on that link.
        assertEquals(SportsLiveLinkVerdicts.Dead(now, 200L), verdicts.dead.value["k"])

        // A later check that finds the link alive clears it.
        reply = ManifestResponse(200, live())
        checker.offer(listOf(request("k", resolvedAtMs = 300L)), this)
        runCurrent()
        assertTrue(verdicts.deadKeys.isEmpty())
    }

    @Test
    fun `a fetch that throws is no verdict`() = runTest {
        val throwing = SportsLiveLinkChecker(fetch = { _, _ -> error("boom") }, cooldown = cooldown, trust = trust, nowMs = { now })
        throwing.offer(listOf(request("k")), this)
        runCurrent()
        assertTrue(throwing.dead.value.isEmpty())
    }

    /** A running playlist: dated, its newest segment ending now. */
    private fun live(): String =
        "#EXTM3U\n#EXT-X-PROGRAM-DATE-TIME:${java.time.Instant.ofEpochMilli(now - 6_000L)}\n#EXTINF:6,\na.ts\n"

    @Test
    fun `a 403 or 429 or server error is no verdict, a DNS failure is dead while online (586, 755)`() = runTest {
        val verdicts = SportsLiveLinkVerdicts()
        for (code in listOf(401, 403, 429, 500, 503)) {
            val c = SportsLiveLinkChecker(fetch = { _, _ -> ManifestResponse(code, null) }, cooldown = cooldown, trust = trust, verdicts = verdicts, nowMs = { now })
            c.offer(listOf(request("k$code")), this)
        }
        runCurrent()
        assertTrue("no key is dead", verdicts.deadKeys.isEmpty())
        SportsLiveNetworkEvidence.resetForTest(validated = { true })
        SportsLiveNetworkEvidence.recordResolved("site.api.espn.com")
        val dns = SportsLiveLinkChecker(fetch = { _, _ -> ManifestResponse(0, null, dnsFailed = true) }, cooldown = cooldown, trust = trust, verdicts = verdicts, nowMs = { now })
        dns.offer(listOf(request("gone")), this)
        runCurrent()
        assertEquals(setOf("gone"), verdicts.deadKeys)
        SportsLiveNetworkEvidence.resetForTest()
    }

    @Test
    fun `a master alone or a static undated playlist is not alive (110, 586)`() = runTest {
        val verdicts = SportsLiveLinkVerdicts()
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8\n"
        val static = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:5\n#EXTINF:6,\na.ts\n"
        val c = SportsLiveLinkChecker(
            fetch = { url, _ -> ManifestResponse(200, if ("master" in url) master else static) },
            cooldown = cooldown, trust = trust, verdicts = verdicts, nowMs = { now }, wait = {}
        )
        // The master's variant is the same static playlist: two reads, it never moves on.
        c.offer(listOf(request("master"), request("static")), this)
        runCurrent()
        assertEquals(setOf("master", "static"), verdicts.deadKeys)
    }

    @Test
    fun `a check whose link was superseded while it waited writes nothing, and a cancelled check is checked again (586)`() = runTest {
        val verdicts = SportsLiveLinkVerdicts()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val static = "#EXTM3U\n#EXTINF:6,\na.ts\n"
        val c = SportsLiveLinkChecker(
            fetch = { _, _ -> ManifestResponse(200, static) },
            cooldown = cooldown, trust = trust, verdicts = verdicts, nowMs = { now }, wait = { gate.await() }
        )
        c.offer(listOf(request("k", resolvedAtMs = 100L)), this)
        runCurrent()
        // A newer resolve is taken while the older check waits for its second read.
        now += 60_000L
        c.offer(listOf(request("k", resolvedAtMs = 200L)), this)
        gate.complete(Unit)
        runCurrent()
        // Both found it static: dead on the newer link, and the older check's late write did not replace it.
        assertEquals(200L, verdicts.dead.value["k"]!!.resolvedAtMs)

        // A cancelled check frees its slot: the same resolve is offered again.
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
        val never = kotlinx.coroutines.CompletableDeferred<Unit>()
        val c2 = SportsLiveLinkChecker(fetch = { _, _ -> ManifestResponse(200, static) }, cooldown = cooldown, trust = trust, nowMs = { now }, wait = { never.await() })
        assertEquals(listOf("z"), c2.offer(listOf(request("z", resolvedAtMs = 5L)), scope))
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        // Not "already checked": the same resolve is taken again.
        assertEquals(listOf("z"), c2.offer(listOf(request("z", resolvedAtMs = 5L)), kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())))
    }

    private fun game(id: String) = SportsLiveItem(
        meta = MetaPreview(
            id = id, type = ContentType.UNKNOWN, rawType = "tv", name = id, poster = null,
            posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList()
        ),
        addonId = "addon", addonName = "Addon A", addonBaseUrl = "https://addon.invalid", catalogKey = "k", catalogName = "Live",
        kind = SportsLiveKind.EVENTS, isLive = true, isChannel = false, startMs = null, sport = "Soccer"
    )

    private fun stream(url: String, headers: Map<String, String>? = null) = Stream(
        name = "s", title = null, description = null, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null,
        behaviorHints = headers?.let {
            StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = ProxyHeaders(it, null))
        },
        addonName = "Addon A", addonLogo = null
    )
}
