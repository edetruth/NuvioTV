package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.StreamOrigin
import com.nuvio.tv.core.sportslive.ManifestResponse
import com.nuvio.tv.core.sportslive.SportsLiveHostLimiter
import com.nuvio.tv.core.sportslive.SportsLiveNetworkEvidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Reads the start of a game's HLS manifest for the ended-game link check (#60 phase 2). Its own bare
 * client: no cache, and none of the app client's logging or breadcrumb interceptors, so a stream url
 * is never logged. Redirects are followed here, not by OkHttp ([nextHop]): never from https down to
 * http, and off the link's origin the stream's login headers stay behind ([StreamOrigin.headersFor], #463). Any failure is null (no verdict),
 * never a throw.
 */
@Singleton
class SportsLiveManifestFetcher @Inject constructor() {

    /** #109: stream hosts are asked one request at a time and left alone after a 429. */
    internal var hostLimiter: SportsLiveHostLimiter = SportsLiveHostLimiter.shared

    private class Step(val next: HttpUrl? = null, val done: ManifestResponse? = null)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_S * 2, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** [url]'s answer, the body read up to [maxBytes]; null when it could not be read or a redirect may not be followed. */
    suspend fun fetch(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long = MAX_BYTES
    ): ManifestResponse? = withContext(Dispatchers.IO) {
        try {
            val link = url.toHttpUrlOrNull() ?: return@withContext null
            var target = link
            var sent = headers
            repeat(MAX_REDIRECTS + 1) {
                val request = Request.Builder().url(target).apply {
                    sent.forEach { (name, value) -> runCatching { header(name, value) } }
                }.get().build()
                // #109: one request at a time per stream host; a host that answered 429 is not asked until its cool-down
                // ends (no verdict meanwhile, never dead).
                val step = hostLimiter.withHost(target.toString()) {
                    // Cancelled with its coroutine (#109 review): a check given up frees the host's turn at once.
                    client.newCall(request).await().use { response ->
                        SportsLiveNetworkEvidence.recordResolved(target.host)
                        hostLimiter.noteResponse(target.toString(), response.code, response.header("Retry-After"))
                        if (response.isRedirect) {
                            Step(next = nextHop(target, response.header("Location")))
                        } else {
                            Step(
                                done = ManifestResponse(
                                    response.code,
                                    if (response.isSuccessful) bodyStart(response, maxBytes) else null,
                                    finalUrl = target.toString(),
                                    dateMs = serverNowMs(response)
                                )
                            )
                        }
                    }
                } ?: return@withContext null
                step.done?.let { return@withContext it }
                val hop = step.next ?: return@withContext null
                sent = StreamOrigin.headersFor(link, hop, headers)
                target = hop
            }
            // Too many redirects: no verdict.
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // #586: a host that does not exist is a dead link for every caller, not "no answer".
            if (isDnsFailure(e)) ManifestResponse(0, null, dnsFailed = true, host = url.toHttpUrlOrNull()?.host) else null
        }
    }

    /** [this] call's response, sent asynchronously so that cancelling the coroutine cancels the call; its failure is thrown. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

    private fun bodyStart(response: okhttp3.Response, maxBytes: Long): String? =
        response.body?.source()?.let { source ->
            source.request(maxBytes)
            val size = minOf(source.buffer.size, maxBytes)
            source.buffer.readUtf8(size)
        }

    internal companion object {
        const val TIMEOUT_S = 8L
        const val MAX_BYTES = 64L * 1024
        const val MAX_REDIRECTS = 3

        /** True when [e] (or its cause) says the host does not exist (#586). */
        fun isDnsFailure(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any { it is UnknownHostException }

        /**
         * The server's own clock as [response] saw it: its `Date` header plus its `Age` (a cache may hold an old Date), so
         * freshness needs no device clock (#586); null when it sent no usable Date.
         */
        fun serverNowMs(response: okhttp3.Response): Long? {
            val date = response.headers.getDate("Date")?.time ?: return null
            val ageS = response.header("Age")?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            return date + ageS * 1_000L
        }

        /**
         * The redirect from [from] to [location]: null (not followed, no verdict) when there is no usable
         * location or it goes from https down to http.
         */
        fun nextHop(from: HttpUrl, location: String?): HttpUrl? {
            val to = location?.let { from.resolve(it) } ?: return null
            if (from.isHttps && !to.isHttps) return null
            return to
        }
    }
}
