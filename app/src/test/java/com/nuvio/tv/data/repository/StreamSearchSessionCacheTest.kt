package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.AddonPriorityRequest
import com.nuvio.tv.core.network.AddonRequestPriority
import com.nuvio.tv.core.network.AddonSourceStates
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.AddonStreams
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSearchSessionCacheTest {

    @Test
    fun `full search leaves an in-flight plugin continuation running`() = runTest {
        val cache = StreamSearchSessionCache()
        val pluginCancelled = AtomicBoolean(false)
        val pluginStarted = CompletableDeferred<Unit>()
        val releasePlugin = CompletableDeferred<Unit>()
        val key = StreamSearchRequestKey(
            profileId = 1,
            type = "series",
            videoId = "tt1",
            season = 1,
            episode = 5,
            sourceConfiguration = "config",
            searchMode = "continuePluginOnly"
        )

        val pluginJob = launch {
            cache.observe(key, forceRefresh = false) {
                flow {
                    emit(NetworkResult.Loading)
                    pluginStarted.complete(Unit)
                    try {
                        releasePlugin.await()
                        emit(NetworkResult.Success(emptyList()))
                    } catch (error: CancellationException) {
                        pluginCancelled.set(true)
                        throw error
                    }
                }
            }.collect { }
        }
        pluginStarted.await()

        cache.observe(key.copy(searchMode = ""), forceRefresh = false) {
            flow { emit(NetworkResult.Success(emptyList())) }
        }.first { it is NetworkResult.Success }

        withContext(Dispatchers.IO) { delay(200) }
        assertFalse(pluginCancelled.get())
        releasePlugin.complete(Unit)
        pluginJob.cancel()
    }

    @Test
    fun `a different plugin priority starts its own search`() = runTest {
        val cache = StreamSearchSessionCache()
        val producers = AtomicInteger(0)
        val key = mediaKey(searchMode = "preferredPluginOnly", priorityBingeGroup = "local-plugin-a")

        cache.observe(key, forceRefresh = false, producer = { countedResult(producers, "A") })
            .first { it is NetworkResult.Success }
        cache.observe(
            key.copy(priorityBingeGroup = "local-plugin-b"),
            forceRefresh = false,
            producer = { countedResult(producers, "B") }
        ).first { it is NetworkResult.Success }

        assertEquals(2, producers.get())
    }

    @Test
    fun `peek finds a plugin continuation stored under another search mode`() = runTest {
        val cache = StreamSearchSessionCache()
        val key = mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-a")

        cache.observe(key, forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("Example", null, emptyList())))) }
        }.first { it is NetworkResult.Success }

        val peeked = cache.peek(mediaKey(searchMode = "", priorityBingeGroup = ""))
        assertEquals("Example", peeked?.single()?.addonName)
        assertNull(
            cache.peek(
                mediaKey(searchMode = "", priorityBingeGroup = "")
                    .copy(sourceConfiguration = "updated-config")
            )
        )
    }

    @Test
    fun `peek keeps the requested plugin when another priority is cached`() = runTest {
        val cache = StreamSearchSessionCache()
        cache.observe(mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-a"), forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList())))) }
        }.first { it is NetworkResult.Success }
        cache.observe(mediaKey(searchMode = "continuePluginOnly", priorityBingeGroup = "local-plugin-b"), forceRefresh = false) {
            flow { emit(NetworkResult.Success(listOf(AddonStreams("B", null, emptyList())))) }
        }.first { it is NetworkResult.Success }

        assertNull(cache.peek(mediaKey(searchMode = "", priorityBingeGroup = "")))
        assertEquals(
            "A",
            cache.peek(mediaKey(searchMode = "", priorityBingeGroup = "local-plugin-a"))?.single()?.addonName
        )
    }

    @Test
    fun `a running search is never evicted, finished ones go first`() = runTest {
        // #754 B6: a game with 5 listings is 5 searches; an evicted running search read as "finished, no links".
        val states = AddonSourceStates()
        var now = 0L
        val cache = StreamSearchSessionCache(nowMs = { now }, maxEntries = 2, sourceStates = states)
        val release = CompletableDeferred<Unit>()
        val runningCancelled = AtomicBoolean(false)
        val running = launch {
            cache.observe(listingKey("running"), forceRefresh = false) {
                flow {
                    emit(NetworkResult.Loading)
                    try {
                        release.await()
                        emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList()))))
                    } catch (error: CancellationException) {
                        runningCancelled.set(true)
                        throw error
                    }
                }
            }.collect { }
        }
        withContext(Dispatchers.IO) { delay(100) }
        repeat(3) { i ->
            now += 1
            cache.observe(listingKey("done$i"), forceRefresh = false) {
                flow { emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList())))) }
            }.first { it is NetworkResult.Success }
        }
        withContext(Dispatchers.IO) { delay(200) }
        assertFalse(runningCancelled.get())
        release.complete(Unit)
        running.join()
    }

    @Test
    fun `a search cancelled while running leaves its unanswered add-ons unknown, never empty`() = runTest {
        val states = AddonSourceStates()
        var now = 0L
        val cache = StreamSearchSessionCache(nowMs = { now }, sourceStates = states)
        val key = listingKey("game")
        val started = CompletableDeferred<Unit>()
        val first = launch {
            cache.observe(key, forceRefresh = false) {
                flow {
                    states.set("tv", "game", "B", AddonSourceStates.State.LOADING)
                    emit(NetworkResult.Loading)
                    started.complete(Unit)
                    CompletableDeferred<Unit>().await()
                }
            }.collect { }
        }
        started.await()
        // A forced refresh more than 10 s later cancels it (A2 replaces this with "fresh since T").
        now += 11_000L
        cache.observe(key, forceRefresh = true) { flow { emit(NetworkResult.Success(emptyList())) } }.first()
        first.join()
        assertEquals(AddonSourceStates.State.CANCELLED, states.of("tv", "game")["B"])
        assertTrue(states.hasUnknown("tv", "game"))
    }

    @Test
    fun `a forced refresh of a sports listing joins a search that started under 10 s ago`() = runTest {
        // #754 S3: the focus re-probe (forced, 700 ms) used to cancel the row prefetch's search (600 ms).
        com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.markSports("joined")
        var now = 0L
        val cache = StreamSearchSessionCache(nowMs = { now })
        val producers = AtomicInteger(0)
        val release = CompletableDeferred<Unit>()
        val key = listingKey("joined")
        val first = launch {
            cache.observe(key, forceRefresh = false) {
                flow {
                    producers.incrementAndGet()
                    emit(NetworkResult.Loading)
                    release.await()
                    emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList()))))
                }
            }.collect { }
        }
        withContext(Dispatchers.IO) { delay(100) }
        now += 100L
        val forced = launch {
            cache.observe(key, forceRefresh = true) { flow { producers.incrementAndGet(); emit(NetworkResult.Success(emptyList())) } }
                .collect { }
        }
        withContext(Dispatchers.IO) { delay(100) }
        release.complete(Unit)
        first.join()
        forced.join()
        assertEquals(1, producers.get())
    }

    @Test
    fun `a movie's search with an unknown add-on keeps the normal 15 minutes`() = runTest {
        // #754 S1: the 1-minute rule is for sports ids only; movies and series keep upstream's cache.
        val states = AddonSourceStates()
        var now = 0L
        val cache = StreamSearchSessionCache(nowMs = { now }, sourceStates = states)
        val producers = AtomicInteger(0)
        val key = listingKey("movie-1").copy(type = "movie")
        suspend fun search() = cache.observe(key, forceRefresh = false) {
            flow {
                producers.incrementAndGet()
                states.set("movie", "movie-1", "A", AddonSourceStates.State.OK)
                states.set("movie", "movie-1", "B", AddonSourceStates.State.FAILED)
                emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList()))))
            }
        }.first { it is NetworkResult.Success }
        search()
        withContext(Dispatchers.IO) { delay(100) }
        now += 5 * 60_000L
        search()
        assertEquals(1, producers.get())
    }

    @Test
    fun `a search that ended with an unknown add-on is kept only briefly`() = runTest {
        com.nuvio.tv.core.sportslive.SportsLiveAddonFetch.shared.markSports("game")
        val states = AddonSourceStates()
        var now = 0L
        val cache = StreamSearchSessionCache(nowMs = { now }, sourceStates = states)
        val producers = AtomicInteger(0)
        val key = listingKey("game")
        suspend fun search() = cache.observe(key, forceRefresh = false) {
            flow {
                producers.incrementAndGet()
                states.set("tv", "game", "A", AddonSourceStates.State.OK)
                states.set("tv", "game", "B", AddonSourceStates.State.RATE_LIMITED)
                emit(NetworkResult.Success(listOf(AddonStreams("A", null, emptyList()))))
            }
        }.first { it is NetworkResult.Success }
        search()
        withContext(Dispatchers.IO) { delay(100) }
        now += 30_000L
        search()
        assertEquals(1, producers.get())
        // Past a minute (not 15) the next caller asks again, so the refused add-on gets its chance.
        now += 60_000L
        search()
        assertEquals(2, producers.get())
    }

    @Test
    fun `a search goes at the highest priority of its current callers and drops when they leave`() = runTest {
        val cache = StreamSearchSessionCache()
        val seen = CompletableDeferred<com.nuvio.tv.core.network.AddonPriorityHandle>()
        val release = CompletableDeferred<Unit>()
        val key = listingKey("game")
        val prefetch = launch {
            cache.observe(key, forceRefresh = false, priority = AddonPriorityRequest(AddonRequestPriority.NEAR)) { handle ->
                flow {
                    seen.complete(handle)
                    emit(NetworkResult.Loading)
                    release.await()
                    emit(NetworkResult.Success(emptyList()))
                }
            }.collect { }
        }
        val handle = seen.await()
        assertEquals(AddonRequestPriority.NEAR, handle.current)
        val ok = launch { cache.observe(key, forceRefresh = false) { flow { } }.collect { } }
        withContext(Dispatchers.IO) { delay(100) }
        assertEquals(AddonRequestPriority.PLAY, handle.current)
        ok.cancel()
        prefetch.cancel()
        withContext(Dispatchers.IO) { delay(100) }
        assertFalse(handle.hasCallers)
        assertEquals(AddonRequestPriority.BACKGROUND, handle.current)
        release.complete(Unit)
    }

    private fun listingKey(videoId: String) = StreamSearchRequestKey(
        profileId = 1,
        type = "tv",
        videoId = videoId,
        season = null,
        episode = null,
        sourceConfiguration = "config"
    )

    private fun mediaKey(searchMode: String, priorityBingeGroup: String) = StreamSearchRequestKey(
        profileId = 1,
        type = "series",
        videoId = "tt1",
        season = 1,
        episode = 6,
        sourceConfiguration = "config",
        searchMode = searchMode,
        priorityBingeGroup = priorityBingeGroup
    )

    private fun countedResult(producers: AtomicInteger, name: String) = flow {
        producers.incrementAndGet()
        emit(NetworkResult.Success(listOf(AddonStreams(name, null, emptyList()))))
    }
}
