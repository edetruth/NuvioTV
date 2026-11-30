package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #115 S1: the first row frame's first-use costs moved out of it. The status words are built once per resources and
 * configuration (not per row) and still follow a language change; the warm-up row is never seen, focused or read out,
 * runs once per process and lives only inside the loading rows.
 */
class SportsLiveRowFirstFrameTest {

    @After
    fun tearDown() = SportsLiveRowWarmUpGate.reset()

    /** A configuration stand-in: compared by value, as android.content.res.Configuration is. */
    private data class Config(val locale: String, val fontScale: Float = 1f)

    @Test
    fun `the same resources and configuration build the words once for every row`() {
        val memo = SportsLiveStringsMemo<List<String>>()
        val resources = Any()
        var builds = 0
        val first = memo.get(resources, Config("en")) { builds++; listOf("LIVE") }
        val rows = (1..8).map { memo.get(resources, Config("en")) { builds++; listOf("LIVE") } }
        assertEquals(1, builds)
        rows.forEach { assertSame(first, it) }
    }

    @Test
    fun `a language change builds the words again in the new language`() {
        val memo = SportsLiveStringsMemo<String>()
        val resources = Any()
        assertEquals("LIVE", memo.get(resources, Config("en")) { "LIVE" })
        assertEquals("EN VIVO", memo.get(resources, Config("es")) { "EN VIVO" })
        assertEquals("EN VIVO", memo.get(resources, Config("es")) { "stale" })
        // And back: never the words of the language before.
        assertEquals("LIVE", memo.get(resources, Config("en")) { "LIVE" })
    }

    @Test
    fun `any other configuration change builds the words again`() {
        val memo = SportsLiveStringsMemo<String>()
        val resources = Any()
        memo.get(resources, Config("en")) { "a" }
        assertEquals("b", memo.get(resources, Config("en", fontScale = 1.3f)) { "b" })
    }

    @Test
    fun `new resources with an equal configuration build the words again (activity recreated, profile switch)`() {
        val memo = SportsLiveStringsMemo<String>()
        memo.get(Any(), Config("en")) { "old activity" }
        assertEquals("new activity", memo.get(Any(), Config("en")) { "new activity" })
    }

    @Test
    fun `each status word reads its own string resource`() {
        val chip = scoreChipStringsOf { "#$it" }
        val strings = gameStatusStringsOf(chip) { "#$it" }
        fun id(res: Int) = "#$res"
        assertEquals(id(R.string.sports_live_status_live_clock), strings.liveClock)
        assertEquals(id(R.string.sports_live_live_pill), strings.live)
        assertEquals(id(R.string.sports_live_status_clock_period), strings.clockPeriod)
        assertEquals(id(R.string.sports_live_status_time_countdown), strings.timeCountdown)
        assertEquals(id(R.string.sports_live_status_in_hm), strings.inHoursMinutes)
        assertEquals(id(R.string.sports_live_status_in_h), strings.inHours)
        assertEquals(id(R.string.sports_live_status_in_m), strings.inMinutes)
        assertEquals(id(R.string.sports_live_chip_final_note), strings.final)
        assertEquals(id(R.string.sports_live_results_note_ft), strings.fullTime)
        assertEquals(id(R.string.sports_live_probably_ended), strings.probablyEnded)
        assertEquals(id(R.string.sports_live_chip_postponed), strings.postponed)
        assertSame(chip, strings.chip)
        assertEquals(id(R.string.sports_live_listed_live), strings.listedLive)
        assertEquals(id(R.string.sports_live_checking_score), strings.checkingScore)
        assertEquals(id(R.string.sports_live_stage_started), strings.startedAt)
        assertEquals(id(R.string.sports_live_waiting_starts), strings.startsAt)
        assertEquals(id(R.string.sports_live_no_start_time), strings.noStartTime)
        assertEquals(id(R.string.sports_live_probably_live), strings.probablyLive)
    }

    @Test
    fun `each chip word reads its own string resource`() {
        val chip = scoreChipStringsOf { "#$it" }
        fun id(res: Int) = "#$res"
        assertEquals(id(R.string.sports_live_chip_score), chip.score)
        assertEquals(id(R.string.sports_live_chip_live), chip.live)
        assertEquals(id(R.string.sports_live_chip_final), chip.final)
        assertEquals(id(R.string.sports_live_chip_final_note), chip.finalNote)
        assertEquals(id(R.string.sports_live_chip_postponed), chip.postponed)
        assertEquals(id(R.string.sports_live_results_score_hidden), chip.hidden)
        assertEquals(id(R.string.sports_live_chip_cancelled), chip.cancelled)
        assertEquals(id(R.string.sports_live_chip_suspended), chip.suspended)
        assertEquals(id(R.string.sports_live_chip_delayed), chip.delayed)
        assertEquals(id(R.string.sports_live_chip_abandoned), chip.abandoned)
    }

    @Test
    fun `the warm-up runs once per process`() {
        assertTrue(SportsLiveRowWarmUpGate.wanted())
        assertTrue("asked again before one composed", SportsLiveRowWarmUpGate.wanted())
        SportsLiveRowWarmUpGate.done()
        assertFalse(SportsLiveRowWarmUpGate.wanted())
    }

    @Test
    fun `the warm-up game has no logos and no links, so nothing is fetched`() {
        val row = WARM_UP_ROW
        assertFalse(row.art!!.hasLogos)
        assertNull(row.art!!.first.logo)
        assertNull(row.art!!.second.logo)
        assertNull(row.item.meta.poster)
        assertNull(row.item.meta.logo)
        assertNull(row.item.meta.background)
        assertEquals("", row.item.addonBaseUrl)
        assertEquals(ScoreboardGroup.LIVE, row.group)
    }

    @Test
    fun `the warm-up is invisible, never focused, never read out and takes no room`() {
        val source = sourceOf("SportsLiveRowWarmUp.kt")
        val layer = source.substringAfter("private fun Modifier.sportsLiveWarmUpLayer()").substringBefore("\n/**")
        assertTrue(layer.contains(".alpha(0f)"))
        assertTrue(layer.contains(".clearAndSetSemantics { }"))
        assertTrue(layer.contains("layout(0, 0)"))
        assertTrue(layer.contains(".then(NoFocus)"))
        assertTrue(source.contains("private val NoFocus = Modifier.focusProperties { canFocus = false }"))
        // Every focus target inside gets NoFocus too: the row itself and the stage's two buttons.
        val body = source.substringAfter("internal fun SportsLiveRowWarmUp()").substringBefore("\n}\n")
        assertTrue(body.contains("modifier = NoFocus"))
        assertTrue(body.contains("watchModifier = NoFocus"))
        assertTrue(body.contains("moreModifier = NoFocus"))
        // No click, long press or focus callback does anything.
        assertTrue(body.contains("onLongClick = null"))
        assertFalse(Regex("""on\w+ = \{\s*[^}\s]""").containsMatchIn(body))
    }

    @Test
    fun `the warm-up lives only inside the loading rows, so it never shows with a board`() {
        val callers = sportsLiveSources().filter { (name, text) ->
            name != "SportsLiveRowWarmUp.kt" && text.contains("SportsLiveRowWarmUp()")
        }.map { it.first }
        assertEquals(listOf("SportsLiveStateCard.kt"), callers)
        val skeleton = sourceOf("SportsLiveStateCard.kt").substringAfter("internal fun SportsLiveSkeletonRows(").substringBefore("\n}\n")
        assertTrue(skeleton.contains("if (index == 0) SportsLiveRowWarmUp()"))
    }

    private fun sportsLiveDir(): File {
        val dir = File("src/main/java/com/nuvio/tv/ui/screens/sportslive")
        assertTrue("run from the app module", dir.isDirectory)
        return dir
    }

    private fun sourceOf(name: String): String = File(sportsLiveDir(), name).readText().replace("\r\n", "\n")

    private fun sportsLiveSources(): List<Pair<String, String>> =
        File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it.name to it.readText().replace("\r\n", "\n") }
            .toList()
}
