package com.nuvio.tv.core.sportslive.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #1064: the guard scans read the same text on a CRLF (Windows) checkout and an LF one. */
class SingleSourceScanTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `a CRLF file scans like an LF one`() {
        val crlf = tmp.newFile("a.kt").apply { writeBytes("val mode = x,\r\nval y = 1\r\n".toByteArray()) }
        val text = SingleSourceScan.text(crlf)
        assertEquals("val mode = x,\nval y = 1\n", text)
        // The guards' own pattern: a trailing-comma trim over a line capture sees no CR.
        val line = Regex("""\bmode = ([^\n]*)""").find(text)!!.groupValues[1]
        assertEquals("x", line.trimEnd(',', ' '))
    }

    @Test
    fun `a violation still shows in a CRLF file`() {
        val file = tmp.newFile("b.kt").apply { writeBytes("val a = 1\r\nSportsLiveEndCard(mode = raw,\r\n)\r\n".toByteArray()) }
        assertTrue(Regex("""mode = raw""").containsMatchIn(SingleSourceScan.text(file)))
    }
}
