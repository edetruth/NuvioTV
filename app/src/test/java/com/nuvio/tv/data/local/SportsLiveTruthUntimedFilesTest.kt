package com.nuvio.tv.data.local

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * live.29 step 5 (#532 review F12, F15): the untimed rows' first sightings per profile. A burst costs one write, each
 * profile has its own file, a read answers the newest text even before (or while) it is written, and a restart reads the
 * files back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SportsLiveTruthUntimedFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a burst is one write per profile, and a read sees the newest text before it is written`() = runTest {
        val dir = File(folder.root, "lists")
        val files = SportsLiveTruthUntimedFiles(dir, StandardTestDispatcher(testScheduler), writeDelayMs = 5_000L)
        files.write(1, "100,a|1")
        files.write(1, "200,a|2")
        files.write(2, "300,b|1")
        assertEquals("200,a|2", files.read(1))
        assertEquals("300,b|1", files.read(2))
        assertFalse(File(dir, "1.untimed").exists())
        advanceTimeBy(5_001L)
        runCurrent()
        assertEquals("200,a|2", File(dir, "1.untimed").readText())
        assertEquals("300,b|1", File(dir, "2.untimed").readText())
        assertFalse(File(dir, "1.untimed.tmp").exists())
        // A change after the write is written next, and read at once meanwhile.
        files.write(1, "400,a|3")
        assertEquals("400,a|3", files.read(1))
        advanceTimeBy(5_001L)
        runCurrent()
        assertEquals("400,a|3", File(dir, "1.untimed").readText())
        // A restart reads the files; a profile with none has none.
        val restarted = SportsLiveTruthUntimedFiles(dir, StandardTestDispatcher(testScheduler))
        assertEquals("400,a|3", restarted.read(1))
        assertNull(restarted.read(3))
        assertNull(restarted.read(null))
    }
}
