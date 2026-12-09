package com.nuvio.tv.core.sportslive.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1025: an add-on link or host never reaches logcat as it is. A Log call in our code (core/sportslive,
 * ui/screens/sportslive, data/repository) that interpolates a url, uri or host variable must pass it through
 * LogRedact.url / LogRedact.text (core/LogRedact.kt, the one helper). Scans each Log call to its closing bracket.
 */
class LogUrlGuardTest {
    private val roots = listOf("core/sportslive", "ui/screens/sportslive", "data/repository")
    private val logCall = Regex("""\b(?:android\.util\.)?Log\.[dwievt]\(""")
    private val linkVar = Regex("""\$\{?[\w.]*(?:[uU]rl|[uU]ri|[hH]ost)\b""")

    /** The Log calls of [code] (comments gone) that print a link or host variable without LogRedact. */
    internal fun offenders(code: String): List<String> = logCall.findAll(code).mapNotNull { m ->
        var depth = 1
        var i = m.range.last + 1
        while (i < code.length && depth > 0) {
            when (code[i]) { '(' -> depth++; ')' -> depth-- }
            i++
        }
        val call = code.substring(m.range.first, i)
        call.takeIf { linkVar.containsMatchIn(it.replace(Regex("""LogRedact\.\w+\([^)]*\)"""), "")) }
    }.toList()

    @Test
    fun `a Log line with a bare url variable is caught`() {
        assertEquals(1, offenders("""Log.d(TAG, "Fetching url=${'$'}streamUrl")""").size)
        assertEquals(1, offenders("""Log.w(TAG, "x ${'$'}{addon.baseUrl}")""").size)
        assertEquals(1, offenders("Log.w(\n TAG,\n \"x host=\${uri.host}\"\n)").size)
    }

    @Test
    fun `a Log line that redacts the url or has none is clean`() {
        assertTrue(offenders("""Log.d(TAG, "Fetching url=${'$'}{LogRedact.url(streamUrl)}")""").isEmpty())
        assertTrue(offenders("""Log.d(TAG, "count=${'$'}{streams.size}")""").isEmpty())
    }

    @Test
    fun `no Log call in the sports live and repository code prints a bare url or host`() {
        val problems = SingleSourceScan.code(roots).flatMap { (path, lines) ->
            offenders(lines.joinToString("\n")).map { "$path: ${it.lineSequence().first().take(100)}" }
        }
        assertEquals("print links through LogRedact.url / LogRedact.text (#1025):\n" + problems.joinToString("\n"), 0, problems.size)
    }
}
