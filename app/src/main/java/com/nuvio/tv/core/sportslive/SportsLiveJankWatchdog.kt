package com.nuvio.tv.core.sportslive

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.LogRedact

/**
 * Debug builds only (#207): times every message the main thread runs, through the main Looper's message logging, and
 * logs each one over [THRESHOLD_MS] under [TAG] with its handler and callback (`adb logcat -s NuvioJank`). A coroutine
 * resumed on Main names its continuation (class, method, file and line); a Compose frame shows as Choreographer's
 * frame callback. Never a link: anything shaped like one is dropped from the line ([SportsLiveJankMeter]).
 */
object SportsLiveJankWatchdog {
    const val TAG = "NuvioJank"
    const val THRESHOLD_MS = 100L

    /**
     * #615/#619: a message still running after [SAMPLE_AFTER_MS] has the main thread's stack read every [SAMPLE_EVERY_MS]
     * from a thread of its own; a slow one logs where those reads found it ([SportsLiveJankStacks]) on the line after its
     * "main thread busy". The TV logs showed one 300-1000 ms frame on every Back to Live now, and the frame alone does not
     * say what it ran.
     */
    const val SAMPLE_AFTER_MS = 150L
    const val SAMPLE_EVERY_MS = 100L

    fun install() {
        if (!BuildConfig.IS_DEBUG_BUILD) return
        val meter = SportsLiveJankMeter(THRESHOLD_MS) { SystemClock.uptimeMillis() }
        val main = Looper.getMainLooper().thread
        val samples = SportsLiveJankSamples()
        val sampler = Handler(HandlerThread("NuvioJankSampler").apply { start() }.looper)
        val read = object : Runnable {
            override fun run() {
                val generation = samples.running() ?: return
                if (samples.add(generation, main.stackTrace)) sampler.postDelayed(this, SAMPLE_EVERY_MS)
            }
        }
        Looper.getMainLooper().setMessageLogging { line ->
            var stacks = emptyList<Array<StackTraceElement>>()
            if (line.startsWith(SportsLiveJankMeter.DISPATCHING)) {
                samples.start()
                sampler.removeCallbacks(read)
                sampler.postDelayed(read, SAMPLE_AFTER_MS)
            } else if (line.startsWith(SportsLiveJankMeter.FINISHED)) {
                sampler.removeCallbacks(read)
                stacks = samples.finish()
            }
            meter.onLine(line)?.let { slow ->
                Log.w(TAG, LogRedact.text(slow))
                if (stacks.isNotEmpty()) Log.w(TAG, LogRedact.text(SportsLiveJankStacks.summary(stacks)))
            }
        }
    }
}

/**
 * The main thread's stacks read while one message runs (#615): [start] opens a message, [add] keeps a read only while
 * that same message still runs, [finish] closes it and hands its reads over. Thread-safe (main thread and sampler).
 */
internal class SportsLiveJankSamples {
    private val lock = Any()
    private var generation = 0
    private var open = false
    private val stacks = ArrayList<Array<StackTraceElement>>()

    fun start() = synchronized(lock) {
        generation++
        open = true
        stacks.clear()
    }

    /** The running message's generation, null between messages. */
    fun running(): Int? = synchronized(lock) { generation.takeIf { open } }

    /** False once [generation] is no longer the running message (the read is dropped). */
    fun add(generation: Int, stack: Array<StackTraceElement>): Boolean = synchronized(lock) {
        if (!open || generation != this.generation) return false
        if (stacks.size < MAX_READS) stacks += stack
        true
    }

    fun finish(): List<Array<StackTraceElement>> = synchronized(lock) {
        open = false
        if (stacks.isEmpty()) emptyList() else stacks.toList().also { stacks.clear() }
    }

    private companion object {
        /** 3 s of reads at most: a longer message keeps running, its first reads already tell. */
        const val MAX_READS = 30
    }
}

/**
 * One line of where the main thread was found (#615): per read, the app's two innermost frames and the innermost frame
 * of all, the most frequent first (`3/5 SportsLiveScreenKt.SportsLiveContent:812 < ... @ LayoutNode.remeasure:1340`).
 * Class and method names with line numbers only, never a value.
 */
internal object SportsLiveJankStacks {
    private const val APP = "com.nuvio."
    private const val MAX_PLACES = 3
    private const val MAX_CHARS = 900

    fun summary(stacks: List<Array<StackTraceElement>>): String {
        val places = stacks.groupingBy(::placeOf).eachCount().entries.sortedByDescending { it.value }.take(MAX_PLACES)
        return "main thread samples=${stacks.size}: " +
            places.joinToString(" | ") { (place, count) -> "${count}/${stacks.size} $place" }.take(MAX_CHARS)
    }

    private fun placeOf(stack: Array<StackTraceElement>): String {
        val app = stack.filter { it.className.startsWith(APP) }.take(2).joinToString(" < ", transform = ::short)
        val leaf = stack.firstOrNull()?.let(::short) ?: "?"
        return if (app.isEmpty()) "(no app frame) @ $leaf" else "$app @ $leaf"
    }

    private fun short(frame: StackTraceElement): String =
        "${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
}

/**
 * Reads the Looper's ">>>>> Dispatching to ‹handler› ‹callback›: ‹what›" and "<<<<< Finished to ‹handler› ‹callback›"
 * lines: a message that took longer than [thresholdMs] by [clock] gives one line to log, else null.
 */
internal class SportsLiveJankMeter(private val thresholdMs: Long, private val clock: () -> Long) {
    private var startedAt = -1L
    private var target = ""

    fun onLine(line: String): String? {
        if (line.startsWith(DISPATCHING)) {
            startedAt = clock()
            target = line.substring(DISPATCHING.length)
            return null
        }
        if (!line.startsWith(FINISHED)) return null
        val began = startedAt
        startedAt = -1L
        if (began < 0) return null
        val tookMs = clock() - began
        if (tookMs <= thresholdMs) return null
        return "main thread busy $tookMs ms: ${describe(target)}"
    }

    companion object {
        internal const val DISPATCHING = ">>>>> Dispatching to "
        internal const val FINISHED = "<<<<< Finished to "
        private const val MAX_CHARS = 400
        private val LINK = Regex("""[A-Za-z][A-Za-z0-9+.-]*://\S*""")

        /** The handler and callback as the Looper wrote them, any link dropped, at most [MAX_CHARS] long. */
        internal fun describe(target: String): String = LINK.replace(target, "<link>").take(MAX_CHARS)
    }
}
