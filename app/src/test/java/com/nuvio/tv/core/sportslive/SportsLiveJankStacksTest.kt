package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #615/#619: a slow main-thread message logs where the stack reads found it, and reads of another message never count. */
class SportsLiveJankStacksTest {

    private fun frame(cls: String, method: String, line: Int) = StackTraceElement(cls, method, "${cls.substringAfterLast('.')}.kt", line)

    private val inContent = arrayOf(
        frame("androidx.compose.ui.node.LayoutNode", "remeasure", 1340),
        frame("com.nuvio.tv.ui.screens.sportslive.ScoreboardKt", "ScoreboardRow", 210),
        frame("com.nuvio.tv.ui.screens.sportslive.SportsLiveScreenKt", "SportsLiveContent", 812),
        frame("android.view.Choreographer", "doFrame", 1000)
    )
    private val inStage = arrayOf(
        frame("android.graphics.Bitmap", "copy", 700),
        frame("com.nuvio.tv.ui.screens.sportslive.SportsLiveStageKt", "Stage", 99),
        frame("android.view.Choreographer", "doFrame", 1000)
    )
    private val noApp = arrayOf(frame("android.os.MessageQueue", "nativePollOnce", -2))

    @Test
    fun `the most frequent place comes first with the app's two innermost frames and the innermost frame`() {
        val line = SportsLiveJankStacks.summary(listOf(inStage, inContent, inContent))
        assertEquals(
            "main thread samples=3: 2/3 ScoreboardKt.ScoreboardRow:210 < SportsLiveScreenKt.SportsLiveContent:812 @ LayoutNode.remeasure:1340" +
                " | 1/3 SportsLiveStageKt.Stage:99 @ Bitmap.copy:700",
            line
        )
    }

    @Test
    fun `a read with no app frame says so`() {
        assertEquals("main thread samples=1: 1/1 (no app frame) @ MessageQueue.nativePollOnce:-2", SportsLiveJankStacks.summary(listOf(noApp)))
    }

    @Test
    fun `reads count only while the same message runs`() {
        val samples = SportsLiveJankSamples()
        assertNull(samples.running())
        samples.start()
        val first = samples.running()!!
        assertTrue(samples.add(first, inContent))
        assertEquals(1, samples.finish().size)
        // Read late, after the message finished: dropped, and the sampler stops.
        assertFalse(samples.add(first, inStage))
        assertNull(samples.running())
        // The next message never gets the last one's reads.
        samples.start()
        assertFalse(samples.add(first, inStage))
        assertTrue(samples.finish().isEmpty())
    }
}
