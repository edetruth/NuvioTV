package com.nuvio.tv.core.sportslive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveQuietWorkTest {
    @Test
    fun `1175 optional work waits during playback and resumes after it`() = runTest(timeout = 10.seconds) {
        val quiet = SportsLiveQuietWork()
        val log = mutableListOf<String>()
        quiet.setPlaybackActive(true)
        val job = launch(StandardTestDispatcher(testScheduler)) { quiet.awaitPlaybackIdle(); log += "optional" }
        advanceUntilIdle()
        assertTrue(log.isEmpty())

        quiet.setPlaybackActive(false)
        advanceUntilIdle()
        assertEquals(listOf("optional"), log)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `1186 alert and score work is never queued behind paused optional work`() = runTest(timeout = 10.seconds) {
        val quiet = SportsLiveQuietWork()
        val log = mutableListOf<String>()
        quiet.setPlaybackActive(true)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val optional = launch(dispatcher) { quiet.awaitPlaybackIdle(); log += "optional" }
        // Required work does not ask the gate: it runs on its own while playback is up.
        launch(dispatcher) { log += "alert" }
        runCurrent()

        assertEquals(listOf("alert"), log)
        optional.cancel()
    }

    @Test
    fun `1175 the gate is open again after a player ends twice in a row`() = runTest(timeout = 10.seconds) {
        val quiet = SportsLiveQuietWork()
        repeat(2) {
            quiet.setPlaybackActive(true)
            quiet.setPlaybackActive(false)
            quiet.awaitPlaybackIdle()
        }
        assertEquals(false, quiet.playbackActive.value)
    }
}
