package com.nuvio.tv.core.network

import okhttp3.Dispatcher

/**
 * The HTTP dispatcher of the add-on client (#786). OkHttp's default allows 5 running calls per host, shared with
 * everything else on the client: five slow neighbour prefetches, probes or catalog loads to one add-on host made a
 * zap's own request (sent at once by [AddonHostPacer], PLAY) wait in the client's queue, 7.9 s on the real box. The
 * pacer is the limiter (rate, bursts, priority), so the client queue must never hold a request back: the cap per host
 * is above anything the pacer lets be in flight at once. Own instance: first-party traffic does not take its slots.
 */
object AddonHttpDispatcher {
    const val MAX_REQUESTS = 64
    const val MAX_REQUESTS_PER_HOST = 16

    fun create(): Dispatcher = Dispatcher().apply {
        maxRequests = MAX_REQUESTS
        maxRequestsPerHost = MAX_REQUESTS_PER_HOST
    }
}
