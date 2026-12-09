package com.nuvio.tv.core.sportslive.guard

import com.nuvio.tv.core.sportslive.guard.SingleSourceScan.assertRatchet
import com.nuvio.tv.core.sportslive.guard.SingleSourceScan.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #1105 step B: one guard test per piece the two CLAUDE.md notes (core/sportslive, ui/screens/sportslive) name as the
 * single source of a rule. Each forbids a second copy or a bypass; known copies sit on an allow list with the issue that
 * removes them (the ratchet in [SingleSourceScan.assertRatchet]), so the test is green today and only shrinks. Names
 * start with the row's number in the #1105 step A list.
 */
class SportsLiveSingleSourceGuardTest {
    private val sportsUi = listOf("ui/screens/sportslive", "ui/screens/home/SportsLive")

    @Test
    fun `01 status - no own ended test outside SportsLiveTruthOver and SportsLiveEndedGames`() = assertRatchet(
        "01 ended test", Regex("""fun\s+(\w+\.)?(isOver|isEnded|hasEnded|probablyEnded|isFinished|looksOver|looksEnded)\("""),
        sportsUi + "core/sportslive", "use SportsLiveTruthOver.isOver / SportsLiveEndedGames.overKeys",
        exempt = listOf("core/sportslive/truth/SportsLiveTruthOver.kt", "core/sportslive/SportsLiveEndedGames.kt"),
    )

    @Test
    fun `02 scores mode - a screen does not derive revealed from the raw ScoresMode`() = assertRatchet(
        "02 revealed from mode", Regex("""\brevealed\s*=[^\n]*ScoresMode\."""), listOf("ui", "core/sportslive/alerts"),
        "ask SpoilerPolicy.visibility(mode, revealed, SpoilerContext(surface))",
        // #1115: the reveal flag is still read from the mode in the player's info card, the board and the zap view model.
        allow = mapOf(
            "ui/screens/sportslive/SportsLiveGameInfo.kt" to 1, "ui/screens/sportslive/SportsLiveScreen.kt" to 1,
            "ui/screens/sportslive/SportsLiveZapViewModel.kt" to 2,
        ),
    )

    @Test
    fun `03 spoiler policy - no per-screen branch on Hide until reveal`() = assertRatchet(
        "03 hide-until-reveal branch", Regex("""(==|!=)\s*ScoresMode\.HIDE_UNTIL_FOCUSED|ScoresMode\.HIDE_UNTIL_FOCUSED\s*->"""), listOf("ui"),
        "add a SpoilerSurface line to SpoilerPolicy instead of an if on the mode",
        exempt = listOf("ui/screens/settings/", "ui/screens/sportslive/SportsLiveSetupScreen.kt"),
        // #1115
        allow = mapOf(
            "ui/screens/home/SportsLiveHomeMeta.kt" to 1, "ui/screens/sportslive/SportsLiveReplayRecords.kt" to 1,
            "ui/screens/sportslive/SportsLiveResultsViewModel.kt" to 1,
        ),
    )

    @Test
    fun `04 replay gate - outside the section only the sportsLive exclusion helpers are used and callers still call them`() {
        // No second title test: nothing outside ui/screens/sportslive reads the gate's own verdicts.
        assertRatchet(
            "04 gate verdict outside the section", Regex("""SportsLiveReplayGate\.(hides|hidesForAnyProfile|rule)\b"""),
            listOf("ui", "core", "data"), "call sportsLiveExcluded / sportsLiveShown* from SportsLiveReplayExclude.kt",
            exempt = listOf("ui/screens/sportslive/"),
        )
        // The surfaces that must hide a replay still do (a removed call would show a spoiler).
        for (path in listOf(
            "ui/components/ContinueWatchingSection.kt", "ui/components/GridContinueWatchingSection.kt",
            "ui/screens/home/ModernHomeContent.kt", "core/recommendations/TvRecommendationManager.kt",
            "ui/screens/ambient/AmbientSlideshow.kt", "ui/screens/stream/StreamScreenViewModel.kt",
        )) assertTrue("$path no longer calls the replay gate", Regex("""sportsLive(Excluded|Shown)\w*|SportsLiveReplayGate""").containsMatchIn(source(path)))
    }

    @Test
    fun `05 reveal gate - Game Team and Player card pages load only through revealGatedLoad`() {
        assertRatchet(
            "05 mayLoad outside the gate", Regex("""\.mayLoad\b"""), listOf("ui"), "load through revealGatedLoad(...)",
            exempt = listOf("ui/screens/sportslive/SportsLiveRevealGate.kt"),
        )
        for (vm in listOf("SportsLiveGameViewModel", "SportsLiveTeamViewModel", "SportsLivePlayerCardViewModel"))
            assertTrue("$vm does not load through revealGatedLoad", source("ui/screens/sportslive/$vm.kt").contains("revealGatedLoad("))
    }

    @Test
    fun `06 link verdict - no raw manifest reading outside the link check files`() = assertRatchet(
        "06 manifest text", Regex("""#EXT|EXT-X-|mpegurl"""), listOf("ui/screens/sportslive", "core/sportslive", "data/repository"),
        "ask SportsLiveLinkVerdict / SportsLiveLinkChecker / SportsLiveLiveCheck",
        exempt = listOf(
            "core/sportslive/SportsLiveLinkCause.kt", "core/sportslive/SportsLiveLinkRace.kt", "core/sportslive/SportsLiveLiveCheck.kt",
            "core/sportslive/SportsLiveLinkVerdict.kt", "core/sportslive/SportsLiveLinkCheck.kt", "data/repository/SportsLiveLinkProber.kt",
            "data/repository/SportsLiveManifestFetcher.kt", "data/repository/SportsLiveKickoffProbe.kt",
        ),
    )

    @Test
    fun `07 pacing - sports code opens connections only in the listed feed and probe files, through the one pacer`() {
        // ESPN, lookup and EuroLeague feeds are not add-on hosts; the prober and manifest fetcher reach stream hosts through SportsLiveHostLimiter.
        assertRatchet(
            "07 raw connection", Regex("""\.newCall\(|HttpURLConnection|openConnection\("""),
            listOf("core/sportslive", "ui/screens/sportslive", "data/repository/SportsLive"),
            "reach add-on hosts through AddonHostPacer / the repositories, stream hosts through SportsLiveHostLimiter",
            allow = mapOf(
                "core/sportslive/identify/EspnCricketLive.kt" to 1, "core/sportslive/identify/EspnTeamSearch.kt" to 1,
                "core/sportslive/identify/SportsDbTeamSearch.kt" to 1, "core/sportslive/scores/EspnScoreProvider.kt" to 6,
                "core/sportslive/scores/EuroLeagueScoreSource.kt" to 1, "data/repository/SportsLiveLinkProber.kt" to 1,
                "data/repository/SportsLiveManifestFetcher.kt" to 1,
            ),
        )
        for (path in listOf("data/repository/SportsLiveLinkProber.kt", "data/repository/SportsLiveManifestFetcher.kt"))
            assertTrue("$path no longer paces through SportsLiveHostLimiter", source(path).contains("SportsLiveHostLimiter"))
        // One pacer: nobody builds a second AddonHostPacer.
        assertRatchet(
            "07 second pacer", Regex("""\bAddonHostPacer\("""), listOf("ui", "core", "data"), "use AddonHostPacer.shared",
            exempt = listOf("core/network/AddonHostPacer.kt"),
        )
    }

    @Test
    fun `08 time and day - no inline zone formatting or start-to-day maths in the sports screens`() {
        // #1109: start times are formatted inline in these screens instead of Agenda / PanelLine helpers.
        assertRatchet(
            "08 inline time format", Regex("""ZoneId\.systemDefault\(\)|DateTimeFormatter"""), sportsUi,
            "use SportsLiveAgendaView.agendaTimeText / gameDayText or SportsLivePanelLine.panelStartLabel",
            exempt = listOf("ui/screens/sportslive/SportsLiveAgendaView.kt", "ui/screens/sportslive/SportsLivePanelLine.kt"),
            allow = mapOf(
                "ui/screens/home/SportsLiveHomeMeta.kt" to 3, "ui/screens/home/SportsLiveHomeRow.kt" to 1,
                "ui/screens/sportslive/SportsLiveAgendaDayBar.kt" to 2, "ui/screens/sportslive/SportsLiveBoard.kt" to 1,
                "ui/screens/sportslive/SportsLiveCards.kt" to 2, "ui/screens/sportslive/SportsLiveGameArt.kt" to 1,
                "ui/screens/sportslive/SportsLiveGamePreview.kt" to 3, "ui/screens/sportslive/SportsLiveGameScreen.kt" to 3,
                "ui/screens/sportslive/SportsLivePlayerCardScreen.kt" to 5, "ui/screens/sportslive/SportsLiveReporter.kt" to 3,
                "ui/screens/sportslive/SportsLiveResults.kt" to 1, "ui/screens/sportslive/SportsLiveRoutes.kt" to 1,
                "ui/screens/sportslive/SportsLiveStreamPickerDialog.kt" to 1, "ui/screens/sportslive/SportsLiveTeamScreen.kt" to 4,
                "ui/screens/sportslive/SportsLiveViewModel.kt" to 1, "ui/screens/sportslive/SportsLiveYourTeams.kt" to 7,
            ),
        )
        assertRatchet(
            "08 start to local day", Regex("""(start|Start)[^\n]*toLocalDate\(\)"""), sportsUi,
            "use GameDay.of (the day a game is listed under)",
            allow = mapOf(
                "ui/screens/sportslive/SportsLiveAgenda.kt" to 1, "ui/screens/sportslive/SportsLiveAgendaView.kt" to 1,
                "ui/screens/sportslive/SportsLiveYourTeams.kt" to 5, // #1109
            ),
        )
    }

    @Test
    fun `09 ESPN day - the New York zone is named only in EspnDay`() = assertRatchet(
        "09 ESPN zone", Regex("""America/New_York"""), listOf("ui", "core", "data"), "use EspnDay.ZONE / EspnDay.of",
        exempt = listOf("core/sportslive/scores/EspnDay.kt"),
        // The "ET" stream-start abbreviation table: a zone for the time a title states, not the feed's day.
        allow = mapOf("core/sportslive/SportsLiveStreamStart.kt" to 1),
    )

    @Test
    fun `10 accent folding - Normalizer normalize copies only shrink`() = assertRatchet(
        "10 accent folding", Regex("""Normalizer\.normalize"""), sportsUi + "core/sportslive", "call one shared accent-folding helper (#1106)",
        // #1106: accent folding copied in 12 files.
        allow = listOf(
            "SportsLiveGameLength", "SportsLiveOtherStreams", "SportsLiveSportKind", "SportsLiveSquad", "SportsLiveTeams",
            "identify/TeamIdentityRules", "scores/EspnLeagueIndex", "scores/EspnLeagueMap", "scores/ScoreMatcher",
            "scores/TeamLogos", "scores/TeamSearch", "scores/TennisMatching",
        ).associate { "core/sportslive/$it.kt" to 1 },
    )

    @Test
    fun `11 brands - channel brand names are written only in the two broadcaster files`() = assertRatchet(
        "11 brand lists", Regex("""(?i)"(sky sports|bein sport)"""), listOf("ui", "core/sportslive"),
        "extend core SportsLiveBroadcasters / SportsLiveChannelBrands",
        // #1107: the brand list is kept twice (core and ui SportsLiveBroadcasters.kt), plus the channel-brand table.
        allow = mapOf(
            "core/sportslive/SportsLiveBroadcasters.kt" to 3, "core/sportslive/SportsLiveChannelBrands.kt" to 4,
            "ui/screens/sportslive/SportsLiveBroadcasters.kt" to 17,
        ),
    )

    @Test
    fun `12 followed team - no third followsSide definition`() = assertRatchet(
        "12 followsSide", Regex("""fun\s+\w*[fF]ollows\w*Side\w*\("""), listOf("ui", "core", "data"),
        "call TeamFollows.followsSide / SportsLiveTeams.followsSide (#1108)",
        // #1108: the rule exists on two inputs (TeamFollows on a score side, SportsLiveTeams on a title side).
        allow = mapOf("core/sportslive/SportsLiveTeams.kt" to 2, "core/sportslive/scores/TeamFollows.kt" to 2),
    )

    @Test
    fun `13 tokens and focus - no new literal colour or focus border in the sports screens`() {
        val screens = listOf("ui/screens/sportslive", "ui/screens/home/SportsLive")
        val theme = listOf("ui/screens/sportslive/theme/")
        // #1116: literal colours and hand-made focus borders that predate SportsLiveTokens / SportsLiveFocus.ring.
        assertRatchet(
            "13 literal colour", Regex("""Color\(0x"""), screens, "add the colour to SportsLiveTokens.Colors", exempt = theme,
            allow = mapOf(
                "ui/screens/sportslive/SportsLiveDarkLogos.kt" to 1, "ui/screens/sportslive/SportsLiveGameArt.kt" to 9,
                "ui/screens/sportslive/SportsLiveGuideTableView.kt" to 3, "ui/screens/sportslive/SportsLiveSetupScreen.kt" to 2,
            ),
        )
        assertRatchet(
            "13 focus border", Regex("""\.border\([^\n]*(?i:focus)"""), screens, "use SportsLiveFocus.ring", exempt = theme,
            allow = mapOf(
                "ui/screens/sportslive/SportsLiveChannelBrowse.kt" to 1, "ui/screens/sportslive/SportsLiveEndCard.kt" to 1,
                "ui/screens/sportslive/SportsLiveGuideTableView.kt" to 3, "ui/screens/sportslive/SportsLiveNewRowsLine.kt" to 1,
                "ui/screens/sportslive/SportsLivePageParts.kt" to 1, "ui/screens/sportslive/SportsLivePanelLine.kt" to 2,
                "ui/screens/sportslive/SportsLiveResults.kt" to 4, "ui/screens/sportslive/SportsLiveScoreboardView.kt" to 1,
                "ui/screens/sportslive/SportsLiveSetupScreen.kt" to 2, "ui/screens/sportslive/SportsLiveStartingCard.kt" to 1,
                "ui/screens/sportslive/SportsLiveTeamSearchScreen.kt" to 3, "ui/screens/sportslive/SportsLiveYourTeams.kt" to 2,
                "ui/screens/sportslive/matchday/MatchdayCards.kt" to 1, "ui/screens/sportslive/mini/SportsLiveMiniPlayerHost.kt" to 3,
            ),
        )
    }

    @Test
    fun `14 toast and alerts - only the toast host draws a toast and only the alert engine package creates alerts`() {
        assertRatchet(
            "14 toast card", Regex("""SportsLiveToastCard\("""), listOf("ui", "core"), "queue a SportsLiveToast; SportsLiveToastHost draws it",
            exempt = listOf("ui/screens/sportslive/SportsLiveToastHost.kt"),
        )
        assertRatchet(
            "14 alert created", Regex("""SportsLiveAlert\.[A-Z]\w*\("""), listOf("ui", "core", "data"), "emit it from core/sportslive/alerts",
            exempt = listOf("core/sportslive/alerts/"),
        )
    }

    @Test
    fun `15 test fakes - no new Fake class or copy of a shared fixture in the sports tests`() {
        val tests = File("src/test/java/com/nuvio/tv")
        assertTrue("run from the app module", tests.isDirectory)
        val roots = listOf("core/sportslive", "ui/screens/sportslive", "data/repository/SportsLive")
        val shared = setOf(
            "core/sportslive/SportsLiveLinkFixtures.kt", "core/sportslive/alerts/AlertFixtures.kt",
            "core/sportslive/identify/TeamLookupFixtures.kt", "ui/screens/sportslive/PanelTestSupport.kt",
        )
        val copy = Regex("""^\s*(?:private |internal )?(?:data )?(?:(?:class|object)\s+Fake\w+|fun\s+(?:espnSource|sportsDbSource|pacersFinal|runPanelTest|closeAll)\b)""")
        val counts = tests.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(tests).invariantSeparatorsPath to it }
            .filter { (path, _) -> path !in shared && roots.any { path.startsWith(it) } }
            .associate { (path, file) -> path to file.readLines().count { copy.containsMatchIn(it) } }.filterValues { it > 0 }
        // The fakes that predate this guard: a new test reuses SportsLiveLinkFixtures / AlertFixtures / TeamLookupFixtures / PanelTests or adds to them.
        val allow = mapOf(
            "core/sportslive/SportsLiveLiveCheckTest.kt" to 1, "core/sportslive/identify/NationalPairIdentityTest.kt" to 1,
            "core/sportslive/scores/CatchUpRepositoryTest.kt" to 1, "core/sportslive/scores/EuroLeagueScoresTest.kt" to 2,
            "core/sportslive/scores/GameSummaryRepositoryTest.kt" to 1, "core/sportslive/scores/LiveScoresRepositoryTest.kt" to 1,
            "core/sportslive/scores/PlayerCardRepositoryTest.kt" to 1, "core/sportslive/scores/ResultsRepositoryTest.kt" to 1,
            "core/sportslive/scores/TeamPageRepositoryTest.kt" to 1, "core/sportslive/truth/SportsLiveTruthHubTest.kt" to 2,
            "data/repository/SportsLiveRepositoryImplTest.kt" to 2, "data/repository/SportsLiveStreamProbeTest.kt" to 1,
            "ui/screens/sportslive/SportsLiveBackgroundStartTest.kt" to 1, "ui/screens/sportslive/SportsLiveFullScreenHoldTest.kt" to 1,
            "ui/screens/sportslive/SportsLiveNoticeResolverTest.kt" to 1, "ui/screens/sportslive/SportsLivePlayViewModelTest.kt" to 1,
            "ui/screens/sportslive/SportsLiveResultsTodayTest.kt" to 1, "ui/screens/sportslive/SportsLiveZapResolverTest.kt" to 1,
        )
        val problems = counts.toSortedMap().mapNotNull { (path, n) ->
            val allowed = allow[path] ?: 0
            if (n != allowed) "$path: $n fakes, allowed $allowed (reuse or extend a shared fixture; lower the line when one goes)" else null
        } + (allow.keys - counts.keys).map { "$it: no fake left (remove its allow line)" }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun `16 notes drift - every file and symbol the two CLAUDE md notes name still exists`() {
        val notes = listOf("core/sportslive", "ui/screens/sportslive")
        val problems = ArrayList<String>()
        var checked = 0
        for (dir in notes) {
            val note = File(SingleSourceScan.main, "$dir/CLAUDE.md")
            assertTrue("note missing: $dir", note.isFile)
            for (line in note.readLines().filter { it.startsWith("|") }) {
                val cells = line.split("|")
                // Backticked file names (`Name.kt` or `Name.kt:Symbol/..`) in the piece column.
                Regex("""`([\w/]+\.kt)(?::([^`]*))?`""").findAll(cells.getOrElse(2) { "" }).forEach { m ->
                    val path = m.groupValues[1]
                    val file = listOf(File(SingleSourceScan.main, "$dir/$path"), File(SingleSourceScan.main, path)).firstOrNull { it.isFile }
                    checked++
                    if (file == null) { problems += "$dir: file $path not found"; return@forEach }
                    val symbol = Regex("""[A-Za-z_]\w*""").find(m.groupValues[2])?.value
                    if (symbol != null && !file.readText().contains(symbol)) problems += "$dir: $symbol not in $path"
                }
                // A named guard test must exist (cells[5] = Guard test).
                Regex("""\b[A-Z]\w*Test\b""").findAll(cells.getOrElse(5) { "" }).forEach { g ->
                    checked++
                    val found = File("src/test/java").walkTopDown().any { it.name == "${g.value}.kt" }
                    if (!found) problems += "$dir: guard test ${g.value} not found"
                }
            }
        }
        assertTrue("the notes name about 100 files and tests, checked $checked", checked > 60)
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }
}
