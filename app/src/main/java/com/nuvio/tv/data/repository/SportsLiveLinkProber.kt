package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.StreamOrigin
import com.nuvio.tv.core.sportslive.LinkContext
import com.nuvio.tv.core.sportslive.LinkVerdict
import com.nuvio.tv.core.sportslive.ManifestResponse
import com.nuvio.tv.core.sportslive.ProbeVerdict
import com.nuvio.tv.core.sportslive.ReadMode
import com.nuvio.tv.core.sportslive.SportsLiveLinkVerdict
import com.nuvio.tv.core.sportslive.SportsLiveNetworkEvidence
import com.nuvio.tv.core.sportslive.SportsLiveHostLimiter
import com.nuvio.tv.core.sportslive.SportsLiveLinkCause
import com.nuvio.tv.core.sportslive.SportsLiveLinkMarks
import com.nuvio.tv.core.sportslive.SportsLiveManifestDrm
import com.nuvio.tv.core.sportslive.SportsLiveMediaPlaylist
import com.nuvio.tv.core.sportslive.SportsLiveStreamHeaders
import com.nuvio.tv.core.sportslive.SportsLiveStreamLicences
import com.nuvio.tv.core.sportslive.SportsLiveStreamThresholds
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Probes a link before a start (#147): an HLS link's playlist, and for a master its first variant, must be a
 * live media playlist ([SportsLiveLinkVerdict], #110, #586); any other link must answer. A playlist that needs a
 * DRM licence its addon does not give (#166) is dead here: it is noted as protected, never raced or marked ready. Its own bare
 * client, like [SportsLiveManifestFetcher]'s: no cache, no logging interceptor, so a url is never logged.
 * Redirects follow the same rules ([SportsLiveManifestFetcher.nextHop]). Calls are cancelled with their
 * coroutine, so a race's losers stop at once.
 */
@Singleton
class SportsLiveLinkProber @Inject constructor() {
    companion object {
        private const val MAX_BYTES = 64L * 1024
        private const val MAX_REDIRECTS = 3

        /** True when [text], [url]'s playlist, needs a DRM licence that [url]'s addon does not provide (#166). */
        internal fun isUnlicensedDrm(url: String, text: String?): Boolean =
            text != null && SportsLiveManifestDrm.isProtected(text) && !SportsLiveStreamLicences.decryptable(url)
    }

    /** [isUnlicensedDrm]: the link is remembered as protected for every game, as the player's sniffer does. */
    private fun protectedHere(url: String, text: String?): Boolean =
        isUnlicensedDrm(url, text).also { if (it) SportsLiveLinkMarks.shared.noteCause(url, SportsLiveLinkCause.DRM) }

    private val client: OkHttpClient by lazy {
        val timeout = SportsLiveStreamThresholds.RACE_PROBE_TIMEOUT_MS
        OkHttpClient.Builder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .callTimeout(timeout, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private class Answer(val code: Int, val url: HttpUrl, val body: String?, val failed: ProbeVerdict? = null, val dateMs: Long? = null, val dnsFailed: Boolean = false)

    /**
     * [url] (credentials already moved into [headers], as the player plays it) probed now, one read (and for a master one
     * more, its first variant): the shared rule in its single-read form ([SportsLiveLinkVerdict], #586). 403/429/5xx, a
     * timeout and a refused connection say nothing (UNKNOWN); only 404/410, a DNS failure and a dead playlist are DEAD.
     * [context] REPLAY: a finished (ENDLIST) playlist plays.
     */
    suspend fun probe(url: String, headers: Map<String, String>, context: LinkContext = LinkContext.LIVE_GAME): ProbeVerdict {
        val hls = SportsLiveMediaPlaylist.isHls(url)
        val first = get(url.toHttpUrlOrNull() ?: return ProbeVerdict.UNKNOWN, headers, readBody = hls) ?: return ProbeVerdict.UNKNOWN
        first.failed?.let { return it }
        SportsLiveLinkVerdict.answer(ManifestResponse(first.code, null, dnsFailed = first.dnsFailed, host = first.url.host))?.let { return it.toProbe() }
        if (!hls) return ProbeVerdict.OK
        val body = first.body ?: return ProbeVerdict.DEAD
        if (protectedHere(url, body)) return ProbeVerdict.DEAD
        if (!SportsLiveMediaPlaylist.isMaster(body)) return judge(body, first, context)
        val variant = SportsLiveMediaPlaylist.firstVariant(body)?.let(first.url::resolve) ?: return ProbeVerdict.DEAD
        // #279: the headers only go on to the addon link's own host, not to wherever a redirect led.
        val media = get(variant, SportsLiveStreamHeaders.forFollowUp(url, variant.toString(), headers), readBody = true)
            ?: return ProbeVerdict.UNKNOWN
        media.failed?.let { return it }
        SportsLiveLinkVerdict.answer(ManifestResponse(media.code, null, dnsFailed = media.dnsFailed, host = media.url.host))?.let { return it.toProbe() }
        if (protectedHere(url, media.body)) return ProbeVerdict.DEAD
        // A master listing masters says nothing.
        if (media.body?.let { SportsLiveMediaPlaylist.isMaster(it) } == true) return ProbeVerdict.UNKNOWN
        return judge(media.body, media, context)
    }

    /** The playlist [body] read in [answer], judged by the shared rule against the server's clock when it gave one. */
    private fun judge(body: String?, answer: Answer, context: LinkContext): ProbeVerdict =
        (SportsLiveLinkVerdict.media(body, context, ReadMode.SINGLE, answer.dateMs ?: System.currentTimeMillis()) ?: LinkVerdict.UNKNOWN)
            .toProbe()

    private fun LinkVerdict.toProbe(): ProbeVerdict = when (this) {
        LinkVerdict.LIVE -> ProbeVerdict.OK
        LinkVerdict.DEAD -> ProbeVerdict.DEAD
        LinkVerdict.UNKNOWN -> ProbeVerdict.UNKNOWN
    }

    /** [target] fetched with its redirects followed; null when a redirect may not be followed. */
    private suspend fun get(target: HttpUrl, headers: Map<String, String>, readBody: Boolean): Answer? {
        var url = target
        var sent = headers
        repeat(MAX_REDIRECTS + 1) {
            val request = Request.Builder().url(url).apply {
                sent.forEach { (name, value) -> runCatching { header(name, value) } }
            }.get().build()
            val (answer, location) = call(request, readBody)
            if (answer.failed != null || location == null) return answer
            val hop = SportsLiveManifestFetcher.nextHop(url, location) ?: return null
            sent = StreamOrigin.headersFor(target, hop, headers)
            url = hop
        }
        return null
    }

    /** #109: stream hosts are asked one request at a time and left alone after a 429. */
    internal var hostLimiter: SportsLiveHostLimiter = SportsLiveHostLimiter.shared

    /**
     * One request: its answer, and the redirect's location when it is one. A host cooling down after a 429 is not
     * asked: no verdict (UNKNOWN), never dead.
     */
    private suspend fun call(request: Request, readBody: Boolean): Pair<Answer, String?> =
        hostLimiter.withHost(request.url.toString()) { send(request, readBody) }
            ?: (Answer(0, request.url, null, ProbeVerdict.UNKNOWN) to null)

    private suspend fun send(request: Request, readBody: Boolean): Pair<Answer, String?> =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    // A host that does not exist will not play, but only while the network is up (#586, #755: the shared
                    // verdict decides); a timeout or a refused connection says nothing.
                    val dns = SportsLiveManifestFetcher.isDnsFailure(e)
                    if (cont.isActive) cont.resume(Answer(0, request.url, null, if (dns) null else ProbeVerdict.UNKNOWN, dnsFailed = dns) to null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            SportsLiveNetworkEvidence.recordResolved(request.url.host)
                            hostLimiter.noteResponse(request.url.toString(), it.code, it.header("Retry-After"))
                            val location = if (it.isRedirect) it.header("Location") else null
                            val body = if (readBody && it.isSuccessful && location == null) bodyStart(it) else null
                            Answer(it.code, request.url, body, dateMs = SportsLiveManifestFetcher.serverNowMs(it)) to location
                        }
                    } catch (_: Exception) {
                        Answer(0, request.url, null, ProbeVerdict.UNKNOWN) to null
                    }
                    if (cont.isActive) cont.resume(result)
                }
            })
        }

    private fun bodyStart(response: Response): String? =
        response.body?.source()?.let { source ->
            source.request(MAX_BYTES)
            source.buffer.readUtf8(minOf(source.buffer.size, MAX_BYTES))
        }
}
