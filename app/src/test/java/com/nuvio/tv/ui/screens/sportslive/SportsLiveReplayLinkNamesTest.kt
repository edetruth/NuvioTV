package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #683 item 4: a hidden replay's link text keeps only the allow-list's parts ([sportsLiveReplayLinkName]). A table of both
 * classes, the real-name corpus (feed lab, anonymised), what [spoilerSafeReplayStream] does to a link and a notice, and a
 * source guard that no link field of a hidden replay goes through the title mask instead.
 */
class SportsLiveReplayLinkNamesTest {

    @Test
    fun `allowed parts stay in their order and spelling`() {
        assertEquals("1080p English", sportsLiveReplayLinkName("Arsenal vs Chelsea 1080p English"))
        assertEquals("FHD", sportsLiveReplayLinkName("PLAYZ TV [FHD]"))
        assertEquals("APPLE TV FHD", sportsLiveReplayLinkName("APPLE TV [FHD]"))
        assertEquals("Server 2 HD", sportsLiveReplayLinkName("Server 2 HD (USA)"))
        assertEquals("Full Match 2nd Half 720p", sportsLiveReplayLinkName("Lakers v Celtics Full Match 2nd Half 720p"))
        assertEquals("Highlights", sportsLiveReplayLinkName("Arsenal v Chelsea Highlights"))
        assertEquals("Extended Highlights", sportsLiveReplayLinkName("Arsenal v Chelsea Extended Highlights"))
        assertEquals("Part 1 HEVC DD+5.1", sportsLiveReplayLinkName("Final Part 1 HEVC DD+5.1"))
        assertEquals("2160p HDR10+ DV WEB-DL 4.2 GB", sportsLiveReplayLinkName("Match 2160p HDR10+ DV WEB-DL 4.2 GB"))
        assertEquals("H 264 AAC 2 0 mkv", sportsLiveReplayLinkName("Team A 2-1 Team B H 264 AAC 2 0 mkv"))
        assertEquals("EN 🇬🇧 Commentary", sportsLiveReplayLinkName("EN 🇬🇧 Commentary"))
        assertEquals("1080p", sportsLiveReplayLinkName("1080p\nArsenal 1080p"))
        assertEquals("BLURAY DDP5 X264 18.22 GB 1280x720 2.6 Mbps", sportsLiveReplayLinkName("BLURAY DDP5 X264 [18.22 GB] 1280x720 ~2.6 Mbps"))
        assertEquals("480p Auto HLS", sportsLiveReplayLinkName("Channel 21 480p • Auto • HLS • Live"))
        // A TV channel's name stays, with its number (owner 2026-12-02).
        assertEquals("ESPN 2", sportsLiveReplayLinkName("ESPN 2 CL"))
        assertEquals("beIN SPORTS 3", sportsLiveReplayLinkName("beIN SPORTS 3 - AQ"))
        assertEquals("Sky Sports Main Event HD", sportsLiveReplayLinkName("Sky Sports Main Event HD | Arsenal v Chelsea"))
        assertEquals("TNT Sports 1 English", sportsLiveReplayLinkName("TNT Sports 1 English"))
        assertEquals("Canal+ FHD", sportsLiveReplayLinkName("Canal+ FHD"))
    }

    @Test
    fun `scores, result words and how a game ended never stay`() {
        val spoilers = listOf(
            "Arsenal 2-1 Chelsea", "Lakers 102 - 99 Celtics", "Team A 1 (4) - (2) 1 Team B", "Team A 2 vs 1 Team B",
            "Arsenal v Chelsea (4-2 pens)", "Arsenal v Chelsea [AET]", "Arsenal 1-1 Chelsea aet", "Leafs 3-2 Bruins OT",
            "Rangers 2OT", "after extra time", "on penalties", "Extra Time", "Set 5", "5th set", "Game 7", "Post-match",
            "Trophy Ceremony", "Trophy Lift", "Celebrations", "Winners", "Final Score 21-17", "FT 2-1", "(3-1 agg)",
            "W 3, L 2", "Arsenal win", "Chelsea beat Arsenal", "crowned champions", "6-4 3-6 7-6(5)", "Overtime", "Shootout"
        )
        spoilers.forEach { assertEquals(it, "", sportsLiveReplayLinkName(it)) }
        assertEquals("1080p", sportsLiveReplayLinkName("Arsenal 2-1 Chelsea (AET) 1080p"))
        // A score never hides inside an allowed part: no bare channel layout, no part or link index past its digit.
        assertEquals("", sportsLiveReplayLinkName("Team A 5.1 Team B"))
        assertEquals("", sportsLiveReplayLinkName("Part 12"))
        // A channel's number never starts a score.
        assertEquals("ESPN", sportsLiveReplayLinkName("ESPN 2-1"))
        assertEquals("Sky Sports", sportsLiveReplayLinkName("Sky Sports 3 : 0 Leeds"))
        assertEquals(null, sportsLiveReplayLinkName(null))
    }

    @Test
    fun `a number beside a channel, a link index or a part stays only when no other number is left (review B1 B2)`() {
        // B1: a channel whose name ends in a digit, or takes one, never takes a score's first number with it.
        assertEquals("", sportsLiveReplayLinkName("France 2-1 Belgium"))
        assertEquals("", sportsLiveReplayLinkName("Italy vs France 3-1"))
        assertEquals("mkv", sportsLiveReplayLinkName("France.2-1.Belgium.mkv"))
        assertEquals("", sportsLiveReplayLinkName("Italy 3 France 2"))
        assertEquals("ESPN", sportsLiveReplayLinkName("ESPN2-1"))
        assertEquals("ITV", sportsLiveReplayLinkName("ITV1 2-0"))
        // B2: any separator, or none, between the numbers.
        listOf(
            "Sky Sports 3 x 0 Leeds" to "Sky Sports", "TNT 99 110" to "TNT", "ESPN 2 1" to "ESPN", "ESPN 2 vs 1" to "ESPN",
            "Sky Sports 2 (1)" to "Sky Sports", "ESPN 2/1" to "ESPN", "ESPN 2.1" to "ESPN", "ESPN 2 \u2212 1" to "ESPN",
            "beIN SPORTS 3 \u00a0 1" to "beIN SPORTS", "beIN SPORTS 3 \uff1a 1" to "beIN SPORTS"
        ).forEach { (text, shown) -> assertEquals(text, shown, sportsLiveReplayLinkName(text)) }
        // A channel keeps only a number of its own: "ESPN 7" is no ESPN channel.
        assertEquals("ESPN", sportsLiveReplayLinkName("ESPN 7"))
        assertEquals("TNT Sports", sportsLiveReplayLinkName("TNT Sports 9"))
        // Follow-up a: a link index or a part with a score after it, or two of them, lose their numbers.
        assertEquals("", sportsLiveReplayLinkName("Stream 2-1"))
        assertEquals("", sportsLiveReplayLinkName("Part 2 - 1"))
        assertEquals("HD", sportsLiveReplayLinkName("Server 2 HD Link 1"))
        assertEquals("ESPN", sportsLiveReplayLinkName("ESPN 2 Server 1"))
        // Follow-up b: only a real resolution, never two numbers with an x between.
        assertEquals("", sportsLiveReplayLinkName("Lakers 102x100 Celtics"))
        assertEquals("1920x1080", sportsLiveReplayLinkName("1920x1080"))
        // An audio layout is attached or standard, never a loose number.
        assertEquals("AAC", sportsLiveReplayLinkName("Team A AAC 2 Team B 1"))
        assertEquals("AAC 2.0", sportsLiveReplayLinkName("AAC 2.0"))
        // Kept when it is the only number: the channel's own.
        assertEquals("ESPN 2 HD", sportsLiveReplayLinkName("ESPN 2 HD"))
        assertEquals("beIN SPORTS 3", sportsLiveReplayLinkName("beIN SPORTS 3 - AQ"))
        assertEquals("France 2 1080p", sportsLiveReplayLinkName("France 2 1080p"))
    }

    @Test
    fun `a hidden replay's link keeps only allowed parts and a notice keeps its message`() {
        val link = stream(name = "Source\n1080p", title = "Arsenal 2-1 Chelsea | 2026-11-30 | AET", description = "Arsenal won, 1.4 GB English")
        val shown = spoilerSafeReplayStream(link)
        assertEquals("1080p", shown.name)
        assertEquals("no allowed part: no title, never a blank one", null, shown.title)
        assertEquals("1.4 GB English", shown.description)

        // A rate-limit notice (no url) stays a notice: its words are a message, masked as a title.
        val notice = stream(name = "Source", title = "Rate limit reached, wait 7 min", url = null)
        val note = spoilerSafeReplayStream(notice)
        assertEquals("Rate limit reached, wait 7 min", note.title)
        assertTrue(SportsLiveZapResolver.isNoticeEntry(note))
        assertTrue("a link stays a link", !SportsLiveZapResolver.isNoticeEntry(shown))
    }

    @Test
    fun `corpus of real link names - nothing that tells the result survives, safe parts do`() {
        val lines = javaClass.classLoader!!.getResourceAsStream("sportslive/replay-link-names.tsv")!!
            .bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val rows = lines.map { it.substringBefore('\t') to it.substringAfter('\t') }
        val real = rows.count { it.first == "real" }
        val spoiler = rows.count { it.first == "spoiler" }
        assertTrue("both classes present ($real real, $spoiler spoiler)", real >= 500 && spoiler >= 200)

        val leaks = ArrayList<String>()
        val lost = ArrayList<String>()
        var changed = 0
        var unnamed = 0
        rows.forEach { (kind, text) ->
            val shown = sportsLiveReplayLinkName(text).orEmpty()
            if (shown != text) changed++
            if (kind == "real" && shown.isEmpty()) unnamed++
            if (SCORE.containsMatchIn(shown) || REPLAY_SPOILER_WORDS.containsMatchIn(shown) || RESULT.containsMatchIn(shown) ||
                SPORTS_LIVE_BROADCASTER.replace(shown, "").let { plain -> LONE_NUMBER.findAll(plain).any { !INDEX_WORD.containsMatchIn(plain.substring(0, it.range.first)) } }
            ) leaks += "$text -> $shown"
            SAFE.findAll(text).forEach { safe -> if (!shown.contains(safe.value, ignoreCase = true)) lost += "$text -> $shown (${safe.value})" }
        }
        println("#683 item 4 corpus: ${rows.size} names ($real real, $spoiler spoiler), $changed changed, $unnamed real left unnamed")
        assertEquals(emptyList<String>(), leaks)
        assertEquals(emptyList<String>(), lost)
    }

    @Test
    fun `no hidden replay's link field goes through the title mask`() {
        val found = ArrayList<String>()
        listOf(SPORTS_LIVE, PLAYER).map(::File).forEach { root ->
            assertTrue("run from the app module", root.isDirectory)
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                file.readLines().forEachIndexed { i, line ->
                    TITLE_MASK_CALL.findAll(line).forEach { call ->
                        if (LINK_FIELD.containsMatchIn(call.groupValues[1])) found += "${file.name} line ${i + 1}: ${call.value}"
                    }
                }
            }
        }
        assertEquals(emptyList<String>(), found)
        // The guard sees a link field handed to the title mask.
        assertTrue(LINK_FIELD.containsMatchIn(TITLE_MASK_CALL.find("x = hiddenReplayText(info.streamName)")!!.groupValues[1]))
        assertTrue(!LINK_FIELD.containsMatchIn(TITLE_MASK_CALL.find("x = hiddenReplayText(info.title)")!!.groupValues[1]))
    }

    @Test
    fun `a broadcaster entry is a TV channel, never an add-on, provider or host`() {
        // Words only add-ons, stream providers, debrid services and hosts use for themselves.
        val providerWords = Regex(
            """(?i)add-?on|provider|bridge|iptv|debrid|torrent|cloud|hub|drain|flix|proxy|cdn|server|mirror|stream|replay|""" +
                """download|premium|direct|links?|\.(?:com|net|org|io|to|tv|me|cc|xyz|uk)\b|https?|www"""
        )
        val bad = SPORTS_LIVE_BROADCASTERS.map { it.name }.filter { providerWords.containsMatchIn(it) || it.isBlank() || it != it.trim() }
        assertEquals(emptyList<String>(), bad)
        assertEquals("each channel listed once", SPORTS_LIVE_BROADCASTERS.size, SPORTS_LIVE_BROADCASTERS.map { it.name.lowercase() }.toSet().size)
        // Never part of a longer word: a provider's name built on a channel's stays out ("ESPNPlayHub", "XTNT").
        listOf("ESPNPlayHub", "XTNT", "SkySportsHub4u", "DAZNflix").forEach { assertEquals(it, "", sportsLiveReplayLinkName(it)) }
        // The add-on and provider names of the corpus are anonymised to "Source": never a channel.
        assertTrue(!SPORTS_LIVE_BROADCASTER.containsMatchIn("Source"))
    }

    private fun stream(name: String?, title: String?, description: String? = null, url: String? = "https://cdn.example.invalid/r.m3u8") = Stream(
        name = name, title = title, description = description, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = null),
        addonName = "Source", addonLogo = null
    )

    private companion object {
        const val SPORTS_LIVE = "src/main/java/com/nuvio/tv/ui/screens/sportslive"
        const val PLAYER = "src/main/java/com/nuvio/tv/ui/screens/player"

        /** A score in any of the shapes the earlier masks met: "2-1", "102 - 99", "3–2", "1:0". */
        val SCORE = Regex("""\d{1,3}\s*[-–—:]\s*\d{1,3}""")
        val RESULT = Regex("""\b(?:wins?|won|beats?|beat|lost|loses?|victory|champions?|agg)\b""", RegexOption.IGNORE_CASE)

        /** A number standing alone: not part of a word, a size ("1.4 GB") or a channel layout ("5.1"). */
        val LONE_NUMBER = Regex("""(?<![\w.+])\d{1,3}(?![\w.]|\s*(?:gb|mb|gib|mib)\b)""", RegexOption.IGNORE_CASE)

        /** ... which may only be a link's index or a part, or an audio layout, right after its word ("Server 2", "AAC 2"). */
        val INDEX_WORD = Regex("""(?i)(?:server|link|mirror|source|option|backup|stream|part|pt|aac|e?ac3|ddp?|dd\+|dts|opus|flac)\s?#?$""")

        /** Parts that must survive wherever a real name has them. */
        val SAFE = Regex(
            """(?<![\p{L}\p{N}])(?:2160p|1080p|720p|480p|4K|UHD|FHD|HEVC|English|Spanish|Highlights|Full Match|1st Half|2nd Half)(?![\p{L}\p{N}])""",
            RegexOption.IGNORE_CASE
        )

        /** The title mask called on one argument. */
        val TITLE_MASK_CALL = Regex("""hiddenReplayText\(([^()]*)\)""")

        /** A link's own text: its name, title or description on a stream, a link name or description, a file name. */
        val LINK_FIELD = Regex("""(?i)(?:stream\w*\.(?:name|title|description)|streamName|streamDescription|filename|\.description)\b""")
    }
}
