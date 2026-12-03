package com.nuvio.tv.core.network

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Watches every add-on response (#754) and tells the [pacer]: a 429 or 503 with its Retry-After (which
 * `safeApiCall` would drop), an answer from the HTTP cache (its token is refunded), every request counted by kind
 * (stream, meta, catalog, subtitles, manifest). It never delays, retries or changes a request or a response.
 */
class AddonTrafficInterceptor(private val pacer: AddonHostPacer = AddonHostPacer.shared) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        try {
            val url = request.url.toString()
            pacer.onResponse(
                url = url,
                code = response.code,
                retryAfter = response.header("Retry-After"),
                fromCache = response.networkResponse == null && response.cacheResponse != null,
                kind = kindOf(request.url.pathSegments)
            )
        } catch (_: Exception) {
        }
        return response
    }

    companion object {
        private val KINDS = setOf("stream", "meta", "catalog", "subtitles", "manifest.json")

        /** The add-on resource a request asks for, from its path (`/stream/tv/id.json` -> stream). */
        internal fun kindOf(segments: List<String>): String =
            segments.lastOrNull { it in KINDS }?.removeSuffix(".json")
                ?: segments.firstOrNull { it in KINDS }?.removeSuffix(".json")
                ?: "other"
    }
}
