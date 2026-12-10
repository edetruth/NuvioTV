package com.nuvio.tv.core.sportslive

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * #1175: where work nobody is waiting on runs (link checks of rows the viewer is not on), and the pause for it while a
 * player is up. Idea and shape from Nuvio One's BackgroundWork.quiet and awaitOnDemandIdle (GPL-3.0), adapted to our
 * dispatchers: a small bounded pool of low-priority threads, and a gate that holds optional work while [playbackActive].
 *
 * Only OPTIONAL work goes through here. Never route kick-off alerts, the watched game's poll, the truth pass or the
 * HoldClock through it (#1186): they keep their own, full-priority paths and are never queued behind this pool.
 *
 * [playbackActive] is read when optional work starts: a gate that only ever delays, so a missed signal costs nothing
 * worse than a late link check.
 */
class SportsLiveQuietWork {
    private val playback = MutableStateFlow(false)

    /** True while the full player or a dual screen is up: optional work waits. */
    val playbackActive: StateFlow<Boolean> = playback.asStateFlow()

    fun setPlaybackActive(active: Boolean) {
        playback.value = active
    }

    /** Returns at once when no player is up, else when playback has ended (or its owner cancels this). */
    suspend fun awaitPlaybackIdle() {
        if (playback.value) playback.first { !it }
    }

    companion object {
        /** The app's one gate, fed from what the alerts know is on screen. */
        val shared = SportsLiveQuietWork()

        private const val THREADS = 2

        private val factory = object : ThreadFactory {
            private val count = AtomicInteger()

            override fun newThread(task: Runnable): Thread = Thread({
                // The background group: this work is only ever deferred by design, and mostly waits on the network.
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                task.run()
            }, "SportsLiveQuiet-${count.incrementAndGet()}").apply { isDaemon = true }
        }

        /** Two low-priority threads: optional work can never take more than that from the screen the viewer is on. */
        val dispatcher: CoroutineDispatcher by lazy { Executors.newFixedThreadPool(THREADS, factory).asCoroutineDispatcher() }
    }
}
