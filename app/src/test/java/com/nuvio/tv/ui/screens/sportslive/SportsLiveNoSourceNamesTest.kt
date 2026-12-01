package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #676 (principle 9): no source name on the starting cards, the cool-down toasts or the "Playing from" toast. */
class SportsLiveNoSourceNamesTest {

    private fun sportsLiveStrings(): Map<String, String> {
        val xml = listOf("app/src/main/res/values/strings_sports_live.xml", "src/main/res/values/strings_sports_live.xml")
            .map(::File).first { it.exists() }.readText()
        return Regex("""<string name="([^"]+)"[^>]*>([^<]*)</string>""").findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }
    }

    @Test
    fun `the starting card line holds the link and the time and no source`() {
        assertEquals("Link 2 of 3 · 0:07", sportsLiveStartingLine("Link 2 of 3", "0:07", " · "))
        assertEquals("Link 2", sportsLiveStartingLine("Link 2", null, " · "))
    }

    @Test
    fun `the starting card takes no source name`() {
        val params = Class.forName("com.nuvio.tv.ui.screens.sportslive.SportsLiveStartingCardKt").declaredMethods
            .filter { it.name == "SportsLiveStartingCard" }.flatMap { it.parameters.toList() }
        assertTrue(params.isNotEmpty())
        assertFalse(params.any { it.name.contains("source", ignoreCase = true) })
    }

    @Test
    fun `one source and several sources get a cool-down title without a name`() {
        assertEquals(R.string.sports_live_source_busy, sportsLiveCooldownTitleRes(1))
        assertEquals(R.string.sports_live_sources_busy, sportsLiveCooldownTitleRes(2))
        assertNotEquals(sportsLiveCooldownTitleRes(1), sportsLiveCooldownTitleRes(2))
    }

    @Test
    fun `the cool-down toast strings have no place for a source name`() {
        val strings = sportsLiveStrings()
        listOf("sports_live_source_busy", "sports_live_sources_busy", "sports_live_sources_busy_line").forEach { key ->
            val text = strings.getValue(key)
            assertFalse("$key must not take a name: $text", Regex("""%\d*\$?s""").containsMatchIn(text))
        }
    }

    @Test
    fun `the starting card strings and the playing from toast name no source`() {
        val strings = sportsLiveStrings()
        assertFalse(strings.containsKey("sports_live_playing_from"))
        listOf("sports_live_starting_link_short", "sports_live_starting_link_short_of", "sports_live_starting_game").forEach { key ->
            assertFalse(key, strings.getValue(key).contains("source", ignoreCase = true))
        }
    }
    @Test
    fun `the source-failing toast string have no place for a source name`() {
        val strings = sportsLiveStrings()
        assertFalse(Regex("""%\d*\$?s""").containsMatchIn(strings.getValue("sports_live_source_still_failing")))
        // The sources sheet (#680) is a list the viewer opens to inspect sources: it keeps names.
        assertTrue(strings.getValue("sports_live_source_silent_since").startsWith("%1"))
    }

    @Test
    fun `the Live cards and the toast never print an add-on name`() {
        fun src(n: String) = listOf("app/src/main/java/com/nuvio/tv/ui/screens/sportslive/$n", "src/main/java/com/nuvio/tv/ui/screens/sportslive/$n")
            .map(::File).first { it.exists() }.readText()
        assertFalse(src("SportsLiveCards.kt").contains("item.addonName"))
        assertFalse(src("SportsLiveSectionHeader.kt").contains("sports_live_source_still_failing, "))
    }
}
