package com.nuvio.tv.core.network

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #786: a zap's add-on request never queues in the HTTP client behind neighbour prefetches already in flight. */
class AddonHttpDispatcherTest {
    @Test
    fun `a zap target is answered while five neighbour prefetches to the same host are still in flight`() {
        assertTrue("the zap target waited behind the neighbours", zapAnsweredWithinMs(AddonHttpDispatcher.create(), 3_000))
    }

    @Test
    fun `control - OkHttp's default dispatcher queues the zap target behind five in-flight calls`() {
        assertFalse(zapAnsweredWithinMs(Dispatcher(), 1_500))
    }

    /** Five calls to one host hang on the server, then one more is sent: true when it is answered within [ms]. */
    private fun zapAnsweredWithinMs(dispatcher: Dispatcher, ms: Long): Boolean {
        val release = CountDownLatch(1)
        val hung = CountDownLatch(NEIGHBOURS)
        val server = MockWebServer()
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path?.startsWith("/neighbour") == true) {
                    hung.countDown()
                    release.await(30, TimeUnit.SECONDS)
                }
                return MockResponse().setBody("ok")
            }
        }
        server.start()
        val client = OkHttpClient.Builder().dispatcher(dispatcher).build()
        try {
            repeat(NEIGHBOURS) { n -> client.newCall(Request.Builder().url(server.url("/neighbour/$n")).build()).enqueue(ignore) }
            assertTrue("the neighbours reached the server", hung.await(10, TimeUnit.SECONDS))
            val answered = CountDownLatch(1)
            client.newCall(Request.Builder().url(server.url("/zap")).build()).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    answered.countDown()
                }
            })
            return answered.await(ms, TimeUnit.MILLISECONDS)
        } finally {
            release.countDown()
            client.dispatcher.executorService.shutdown()
            server.shutdown()
        }
    }

    private val ignore = object : Callback {
        override fun onFailure(call: Call, e: IOException) = Unit
        override fun onResponse(call: Call, response: Response) = response.close()
    }

    private companion object {
        const val NEIGHBOURS = 5
    }
}
