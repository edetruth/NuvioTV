package com.nuvio.tv.core.sportslive.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File

/**
 * #1105 step B: the one scanner behind the single-source guard tests ([SportsLiveSingleSourceGuardTest]). A rule is a
 * regex over the code lines (comment lines and text after `//` do not count, like SportsLiveStatusRatchetTest) of the
 * files under [roots] (paths relative to `src/main/java/com/nuvio/tv`), minus [exempt] (the owner file or folder).
 * [allow] is the ratchet: the known copies per file, each tied to the issue that removes them. A new copy fails the
 * test; removing a copy fails it too until its allow line is lowered, so the list only shrinks.
 */
internal object SingleSourceScan {
    val main = File("src/main/java/com/nuvio/tv")

    /** A source file's text with LF line ends: a Windows CRLF checkout and a Linux one scan the same (#1064). */
    fun text(file: File): String = file.readText().replace("\r\n", "\n")

    fun source(relPath: String): String =
        text(File(main, relPath).also { assertTrue("run from the app module: $relPath", it.isFile) })

    /** Main files under [roots] (a root is a folder or a file-name prefix), minus [exempt] prefixes, as (relative path, code lines). */
    fun code(roots: List<String>, exempt: List<String> = emptyList()): List<Pair<String, List<String>>> {
        assertTrue("run from the app module", main.isDirectory)
        return main.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(main).invariantSeparatorsPath to it }
            .filter { (path, _) -> roots.any { path.startsWith(it) } && exempt.none { path.startsWith(it) } }
            .map { (path, file) -> path to codeLines(file) }.toList()
    }

    fun codeLines(file: File): List<String> = file.readLines().map { raw ->
        val line = raw.trim()
        if (line.startsWith("*") || line.startsWith("/*") || line.startsWith("//")) "" else line.substringBefore("//")
    }

    /** Fails when a file has more matches of [regex] than [allow] says, or fewer (lower its line). [why] names the one source to use. */
    fun assertRatchet(
        rule: String, regex: Regex, roots: List<String>, why: String,
        exempt: List<String> = emptyList(), allow: Map<String, Int> = emptyMap(),
    ) {
        val counts = code(roots, exempt).associate { (path, lines) -> path to lines.sumOf { regex.findAll(it).count() } }.filterValues { it > 0 }
        val problems = ArrayList<String>()
        for ((path, n) in counts.toSortedMap()) {
            val allowed = allow[path] ?: 0
            when {
                n > allowed -> problems += "$path: $n > allowed $allowed: $why"
                n < allowed -> problems += "$path: $n < allowed $allowed (lower its allow line)"
            }
        }
        for (path in allow.keys - counts.keys) problems += "$path: no copy left (remove its allow line)"
        assertEquals("$rule\n" + problems.joinToString("\n"), 0, problems.size)
    }
}
