package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.nightly.NightlySeries.Coarse
import com.nuvio.tv.core.sportslive.nightly.NightlySeries.Flap
import com.nuvio.tv.core.sportslive.nightly.NightlySeries.Hindsight
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * live.29 step 9 (#534): the series replay drives the merged truth pass (SpineHold, then SportsLiveTruth.compute) and the
 * classic projection, and reports a fixed series the same way every night.
 */
class NightlySeriesTest {
    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("sportslive/nightly-series/$name")!!.bufferedReader().use { it.readText() }
            .replace("\r\n", "\n")

    private val zone = ZoneId.of("America/New_York")

    /** Saturday 2026-11-22 19:30 New York, and 19:00 (the rows' start). */
    private val t0 = 1_795_393_800_000L
    private val start = 1_795_392_000_000L
    private val min = 60_000L

    private val nba = "row A live=1 start=$start sport=NBA title=Pacers @ 76ers"
    private val nhl = "row B live=1 start=$start sport=NHL title=Bruins @ Rangers"

    private fun labelsOf(text: String, key: String): List<NightlySeries.Label?> =
        NightlySeries.TruthModel().run(NightlySeriesFormat.parse(text)).labels.map { it[key] }

    // ---- The golden series ----

    @Test
    fun `the golden series gives the golden report`() {
        val series = NightlySeriesFormat.parse(resource("golden-series.tsv"))
        assertEquals(resource("golden-report.txt"), NightlySeries.report(series))
    }

    @Test
    fun `the golden series gives the golden classic rows`() {
        val series = NightlySeriesFormat.parse(resource("golden-series.tsv"))
        assertEquals(resource("golden-classic-rows.tsv"), NightlyClassic.rows(series))
    }

    @Test
    fun `the report is the same on a second run`() {
        val series = NightlySeriesFormat.parse(resource("golden-series.tsv"))
        assertEquals(NightlySeries.report(series), NightlySeries.report(series))
    }

    // ---- H1: the merged truth pass, not a stand-in ----

    @Test
    fun `an untimed live row with no sport at all is an Other stream, as the hub feeds it (620)`() {
        val text = "series zone=America/New_York\nstep $t0\nrow U live=1 start=- title=Mystery Broadcast\n"
        val label = labelsOf(text, "U").single()!!
        assertTrue(label.other)
        assertNull(label.status)
    }

    @Test
    fun `a served IN while ESPN is down is probably live by start time, never red`() {
        val text = "series zone=America/New_York\nstep $t0 spine=DOWN feeds=FAILING\n" +
            "event e1 basketball/nba IN $start home=76ers away=Pacers\n$nba\n"
        val label = labelsOf(text, "A").single()!!
        assertEquals(TruthStatus.Probably.Live(), label.status)
        assertEquals(WhyCode.SPINE_DOWN, label.why)
        assertEquals("e1", label.eventId)
    }

    @Test
    fun `a row listed live with its start two hours ahead is probably not started, classic shows it live`() {
        val ahead = t0 + 120 * min
        val text = "series zone=America/New_York\nstep $t0\nrow E live=1 start=$ahead sport=NBA title=Heat @ Magic\n"
        val label = labelsOf(text, "E").single()!!
        assertEquals(TruthStatus.Probably.NotStarted(ahead), label.status)
        assertEquals(WhyCode.COVERED_NO_MATCH, label.why)
        val series = NightlySeriesFormat.parse(text)
        assertEquals(NightlyClassic.LIVE, NightlyClassic.labels(series.steps.single(), ScoreMatcher({ zone }))["E"])
    }

    @Test
    fun `raw metas go through the app's describe, so a title stating another day is not live on this branch`() {
        // A catalog named Live with no signal of its own: the name makes its rows live, except one whose title states
        // another day (live.29 step 3). A pre-described row with live=1 would hide that rule from the parity run.
        val text = "series zone=America/New_York\nstep $t0\ncatalog c1 name=Live Sports\n" +
            "meta A catalog=c1 genres=NBA title=Pacers @ 76ers\n" +
            "meta F catalog=c1 genres=NBA title=Heat @ Magic (2026-01-31 19:00:00)\n"
        val series = NightlySeriesFormat.parse(text)
        val labels = NightlyClassic.labels(series.steps.single(), ScoreMatcher({ zone }))
        assertEquals(NightlyClassic.LIVE, labels["A"])
        assertTrue(labels["F"] != NightlyClassic.LIVE)
        assertFalse(NightlyClassic.rows(series).contains("pre-described"))
    }

    @Test
    fun `pre-described rows are counted in the classic rows notes`() {
        val text = "series zone=America/New_York\nstep $t0\n$nba\n"
        assertTrue(NightlyClassic.rows(NightlySeriesFormat.parse(text)).contains("# note: 1 of 1 row-steps pre-described"))
    }

    @Test
    fun `a poll-rate series keeps a silent game red for the hold, applied once upstream, then probably live`() {
        val silent = "feed hockey/nhl FAILING\n$nhl\n"
        val text = "series zone=America/New_York\n" +
            "step $t0\nevent e2 hockey/nhl IN $start home=Rangers away=Bruins\n$nhl\n" +
            "step ${t0 + 30_000L} spine=DEGRADED\n$silent" +
            "step ${t0 + 60_000L} spine=DEGRADED\n$silent" +
            "step ${t0 + 4 * min} spine=DEGRADED\n$silent"
        val labels = labelsOf(text, "B").map { it!! }
        assertEquals(
            listOf(TruthStatus.Confirmed.Live, TruthStatus.Confirmed.Live, TruthStatus.Confirmed.Live, TruthStatus.Probably.Live()),
            labels.map { it.status }
        )
        assertEquals(WhyCode.HOLD_EXPIRED, labels[3].why)
    }

    @Test
    fun `the format's spine and feed names are the live29 enums'`() {
        assertEquals(SpineState.values().map { it.name }.toSet(), NightlySeriesFormat.SPINE_STATES)
        assertEquals(SpineFeedCondition.values().map { it.name }.toSet(), NightlySeriesFormat.FEED_CONDITIONS)
    }

    // ---- M2: graduation ----

    @Test
    fun `graduation counts a row never confirmed before, not a comeback after a hold expiry`() {
        assertEquals(15 * min, NightlySeries.graduationMs(listOf(0L to Coarse.PROBABLY_LIVE, 15 * min to Coarse.LIVE)))
        assertEquals(
            30 * min,
            NightlySeries.graduationMs(listOf(0L to Coarse.CHECKING, 15 * min to Coarse.PROBABLY_LIVE, 45 * min to Coarse.LIVE))
        )
        assertNull(NightlySeries.graduationMs(listOf(0L to Coarse.LIVE, 15 * min to Coarse.PROBABLY_LIVE, 30 * min to Coarse.LIVE)))
        assertNull(NightlySeries.graduationMs(listOf(0L to Coarse.PROBABLY_LIVE, 15 * min to Coarse.FINAL)))
        assertNull(NightlySeries.graduationMs(listOf(0L to Coarse.NOT_STARTED, 15 * min to Coarse.LIVE)))
        assertNull(NightlySeries.graduationMs(emptyList()))
    }

    // ---- M1: hindsight ----

    @Test
    fun `hindsight judges each probably-live step by ESPN's answer, not by a later end`() {
        fun event(state: ScoreState, startMs: Long?, resume: Boolean = false) =
            NightlySeriesFormat.Event("e1", EspnLeagueMap.NBA, state, startMs, isFinal = state == ScoreState.POST, mayResume = resume, home = "a", away = "b")
        // As the step's own boards list it.
        assertEquals(Hindsight.UPCOMING, NightlySeries.judge(t0, event(ScoreState.PRE, t0 + 30 * min), null))
        assertEquals(Hindsight.RIGHT, NightlySeries.judge(t0, event(ScoreState.PRE, t0 - min), null))
        assertEquals(Hindsight.OVER, NightlySeries.judge(t0, event(ScoreState.POST, t0 - 3 * 60 * min), null))
        assertEquals(Hindsight.RIGHT, NightlySeries.judge(t0, event(ScoreState.IN, t0 - 30 * min), null))
        // By its next listing: a start after the step was upcoming; a game that ends later was not over when shown.
        assertEquals(Hindsight.UPCOMING, NightlySeries.judge(t0, null, event(ScoreState.IN, t0 + 15 * min)))
        assertEquals(Hindsight.RIGHT, NightlySeries.judge(t0, null, event(ScoreState.POST, t0 - 30 * min)))
        // Postponed or cancelled was never on (wrong); a delay that may resume is not judged wrong.
        assertEquals(Hindsight.POSTPONED, NightlySeries.judge(t0, event(ScoreState.OFF, t0 - 30 * min), null))
        assertEquals(Hindsight.POSTPONED, NightlySeries.judge(t0, null, event(ScoreState.OFF, t0 - 30 * min)))
        assertEquals(Hindsight.RIGHT, NightlySeries.judge(t0, event(ScoreState.OFF, t0 - 30 * min, resume = true), null))
        assertNull(NightlySeries.judge(t0, null, null))
    }

    // ---- N3 and L6: demotions and flaps ----

    @Test
    fun `a game ending is no red to grey demotion, a fall to probably live is`() {
        assertFalse(NightlySeries.isDemotion(Coarse.LIVE, Coarse.FINAL))
        assertFalse(NightlySeries.isDemotion(Coarse.LIVE, Coarse.OFF))
        assertFalse(NightlySeries.isDemotion(Coarse.LIVE, Coarse.PRE))
        assertFalse(NightlySeries.isDemotion(Coarse.PROBABLY_LIVE, Coarse.CHECKING))
        assertTrue(NightlySeries.isDemotion(Coarse.LIVE, Coarse.PROBABLY_LIVE))
        assertTrue(NightlySeries.isDemotion(Coarse.LIVE, Coarse.CHECKING))
        assertTrue(NightlySeries.isDemotion(Coarse.LIVE, Coarse.OTHER))
    }

    @Test
    fun `a final under ESPN up is not counted in the report's red to grey line`() {
        val text = "series zone=America/New_York\n" +
            "step $t0\nevent e1 basketball/nba IN $start home=76ers away=Pacers\n$nba\n" +
            "step ${t0 + 15 * min}\nevent e1 basketball/nba POST $start final=1 home=76ers away=Pacers\n$nba\n"
        val report = NightlySeries.report(NightlySeriesFormat.parse(text))
        assertTrue(report.contains("red to grey while ESPN up: 0 (at this resolution)"))
    }

    // ---- M3: resolution ----

    @Test
    fun `the sweep keeps only the holds a step can show`() {
        val (measured, skipped) = NightlySeries.sweepSplit(15 * min, NightlySeries.DEFAULT_SWEEP_MS)
        assertEquals(listOf(20 * min, 30 * min), measured)
        assertEquals(listOf(min, 3 * min, 5 * min, 10 * min), skipped)
        assertEquals(NightlySeries.DEFAULT_SWEEP_MS, NightlySeries.sweepSplit(30_000L, NightlySeries.DEFAULT_SWEEP_MS).first)
        assertEquals(NightlySeries.DEFAULT_SWEEP_MS, NightlySeries.sweepSplit(null, NightlySeries.DEFAULT_SWEEP_MS).first)
    }

    @Test
    fun `a poll-rate series reports its resolution and sweeps every hold`() {
        val text = "series zone=America/New_York\nstep $t0\n$nba\nstep ${t0 + 30_000L}\n$nba\n"
        val report = NightlySeries.report(NightlySeriesFormat.parse(text))
        assertTrue(report.contains("resolution: steps 30 s apart;"))
        assertTrue(report.contains("config sweep (liveHoldMs, default 3 min):\n  1 min:"))
    }

    // ---- M4: the 20:00 headline ----

    @Test
    fun `the headline is each day's latest step at or before 20 00 local`() {
        val at1945 = t0 + 15 * min
        val at2015 = t0 + 45 * min
        assertEquals(listOf(1), NightlySeries.headlineSteps(listOf(t0, at1945, at2015), zone))
        assertEquals(listOf(1), NightlySeries.headlineSteps(listOf(t0, t0 + 30 * min, at2015), zone))
        assertEquals(emptyList<Int>(), NightlySeries.headlineSteps(listOf(at2015, t0 + 24 * 60 * min - 2 * 60 * min), zone))
        // Two evenings: one headline each.
        assertEquals(listOf(0, 1), NightlySeries.headlineSteps(listOf(t0, t0 + 24 * 60 * min), zone))
    }

    @Test
    fun `flaps count comebacks after the first confirmed stretch, by the grey step's why`() {
        val live = NightlySeries.Label(TruthStatus.Confirmed.Live, WhyCode.ATTACHED)
        fun grey(why: WhyCode) = NightlySeries.Label(TruthStatus.Probably.Live(), why)
        assertEquals(emptyList<Flap>(), NightlySeries.flaps(listOf(grey(WhyCode.COVERED_NO_MATCH), live, live)))
        assertEquals(
            listOf(Flap.HOLD_EXPIRED, Flap.SPINE_DOWN, Flap.OTHER),
            NightlySeries.flaps(
                listOf(live, grey(WhyCode.HOLD_EXPIRED), live, grey(WhyCode.SPINE_DOWN), live, grey(WhyCode.UNCOVERED), live)
            )
        )
        assertEquals(emptyList<Flap>(), NightlySeries.flaps(emptyList()))
    }

    // ---- The format ----

    @Test
    fun `parse reads steps, feeds, events and rows and skips comments`() {
        val series = NightlySeriesFormat.parse(
            "# note\nseries zone=America/New_York\nstep 0 spine=DOWN feeds=FAILING\nfeed basketball/nba ANSWERED\n" +
                "event e1 basketball/nba POST 5 final=1 home=Los%20Angeles away=Utah\n\n" +
                "row A live=1 clock=1 start=5 timed=0 sport=NBA kind=CHANNELS addon=x title=US| NET 1 [Lakers vs Jazz]\n" +
                "step 900000\nrow A title=Lakers vs Jazz\n"
        )
        assertEquals(zone, series.zone)
        assertEquals(listOf(0L, 900_000L), series.steps.map { it.atMs })
        val first = series.steps[0]
        assertEquals("DOWN", first.spine)
        assertEquals("FAILING", first.feedDefault)
        assertEquals(mapOf("basketball/nba" to "ANSWERED"), first.feeds)
        val event = first.events.single()
        assertEquals("Los Angeles", event.home)
        assertEquals(ScoreState.POST, event.state)
        assertTrue(event.isFinal)
        assertFalse(event.mayResume)
        val row = first.rows.single()
        assertEquals("US| NET 1 [Lakers vs Jazz]", row.title)
        assertEquals(SportsLiveKind.CHANNELS, row.kind)
        assertTrue(row.live && row.byClock && !row.timed)
        assertEquals("x", row.addon)
        val second = series.steps[1]
        assertEquals("UP", second.spine)
        assertEquals("ANSWERED", second.feedDefault)
        val plain = second.rows.single()
        assertFalse(plain.live)
        assertNull(plain.startMs)
        assertEquals("s", plain.addon)
        assertEquals(SportsLiveKind.EVENTS, plain.kind)
    }

    @Test
    fun `parse reads raw catalogs and metas`() {
        val step = NightlySeriesFormat.parse(
            "series zone=UTC\nstep 0\ncatalog c1 addon=x kind=CHANNELS type=tv name=Live Sports\n" +
                "meta K catalog=c1 info=Today%2019:00 released=2026-11-23T00:00:00Z genres=NBA,Big%2CWest desc=Live%20on%20air title=A vs B\n"
        ).steps.single()
        val catalog = step.catalogs.single()
        assertEquals("Live Sports", catalog.name)
        assertEquals("x", catalog.addon)
        assertEquals("tv", catalog.type)
        assertEquals(SportsLiveKind.CHANNELS, catalog.kind)
        val meta = step.metas.single()
        assertEquals("A vs B", meta.title)
        assertEquals("Today 19:00", meta.releaseInfo)
        assertEquals("2026-11-23T00:00:00Z", meta.released)
        assertEquals(listOf("NBA", "Big,West"), meta.genres)
        assertEquals("Live on air", meta.description)
        assertEquals(listOf("K"), NightlySeriesFormat.items(step).map { it.meta.id })
    }

    @Test
    fun `parse names the bad line and echoes nothing from it`() {
        fun failsAt(text: String, line: Int) {
            try {
                NightlySeriesFormat.parse(text)
                fail("expected a failure")
            } catch (e: IllegalArgumentException) {
                assertEquals("series line $line is malformed", e.message)
            }
        }
        val head = "series zone=UTC\nstep 0\n"
        failsAt("${head}event e1 basketball/nba SECRETWORD - home=a away=b\n", 3)
        failsAt("step 0\n", 1)
        failsAt("${head}row A live=1\n", 3)
        failsAt("${head}row A title=One\nrow A title=Two\n", 4)
        failsAt("${head}row A live=yes title=One\n", 3)
        failsAt("${head}step 0\n", 3)
        failsAt("series zone=Nowhere/Never\n", 1)
        failsAt("${head}feed basketball FAILING\n", 3)
        failsAt("${head}meta K catalog=c9 title=One\n", 3)
        failsAt("${head}catalog c1 name=One\ncatalog c1 name=Two\n", 4)
        failsAt("${head}catalog c1 name=One\nmeta A catalog=c1 title=X\nrow A title=Y\n", 5)
    }

    // ---- #988: A6 judges the attach as the app routes it ----

    private val kick = t0 + 120 * min

    @Test
    fun `a game an addon filed under two sports is a misfiled tag, not a cross-sport attach (988)`() {
        val text = """
            series zone=America/New_York
            step $t0 spine=UP feeds=ANSWERED
            event E1 football/nfl PRE $kick home=Seattle%20Seahawks away=Dallas%20Cowboys
            row A addon=x live=0 start=$kick timed=1 title=Seattle Seahawks vs Dallas Cowboys
            row B addon=y live=0 start=$kick timed=1 sport=Soccer title=Seattle Seahawks vs Dallas Cowboys
            row C addon=z live=0 start=$kick timed=1 sport=NFL title=Seattle Seahawks vs Dallas Cowboys
        """.trimIndent()
        val run = NightlySeries.TruthModel().run(NightlySeriesFormat.parse(text))
        assertEquals(1, run.attachedRows)
        assertEquals(emptySet<String>(), run.crossSportAttached)
        assertEquals(setOf("A"), run.misfiledTagAttached)
    }

    @Test
    fun `a game of another sport that no copy routes to is a cross-sport attach, which the stated-sport veto now refuses (988, 1174)`() {
        val text = """
            series zone=America/New_York
            step $t0 spine=UP feeds=ANSWERED
            event E2 soccer/esp.1 POST ${t0 - 120 * min} final=1 home=Barcelona away=Real%20Madrid
            row D addon=x live=1 start=- sport=Basketball title=Real Madrid vs Barcelona
        """.trimIndent()
        val series = NightlySeriesFormat.parse(text)
        // #988 A6 still judges such an attach as cross-sport...
        val step = series.steps.single()
        val row = NightlySeriesFormat.items(step).single { it.meta.id == "D" }
        val check = NightlySeries.sportCheck(row, step.events.single(), ScoreMatcher({ series.zone }), step.events, step.atMs)
        assertEquals(NightlySeries.SportCheck.CROSS_SPORT, check)
        // ...but #1174 (owner 2026-12-10): a card stating Basketball never takes the soccer game, so nothing attaches.
        val run = NightlySeries.TruthModel().run(series)
        assertEquals(0, run.attachedRows)
        assertEquals(emptySet<String>(), run.crossSportAttached)
        assertEquals(emptySet<String>(), run.misfiledTagAttached)
    }

    @Test
    fun `a card pooling another game of the same teams and attached to one of them stays a cross-sport failure (999)`() {
        val text = """
            series zone=America/New_York
            step $t0 spine=UP feeds=ANSWERED
            event E1 football/nfl PRE $kick home=Seattle%20Seahawks away=Dallas%20Cowboys
            event E3 basketball/nba PRE ${kick + 150 * min} home=Seattle%20Seahawks away=Dallas%20Cowboys
            row A addon=x live=0 start=$kick timed=1 title=Seattle Seahawks vs Dallas Cowboys
            row B addon=y live=0 start=${kick + 10 * min} timed=1 sport=Basketball title=Seattle Seahawks vs Dallas Cowboys
            row C addon=z live=0 start=$kick timed=1 sport=NFL title=Seattle Seahawks vs Dallas Cowboys
        """.trimIndent()
        val series = NightlySeriesFormat.parse(text)
        val step = series.steps.single()
        val pooled = NightlySeriesFormat.items(step).let {
            com.nuvio.tv.core.sportslive.SportsLiveItemBucketer.bucketTab(it, com.nuvio.tv.domain.model.SportsLiveTab.UPCOMING, step.atMs, it.map { i -> i.addonId }.distinct())
        }
        assertEquals("setup must pool both games into one card", 1, pooled.size)
        val run = NightlySeries.TruthModel().run(series)
        assertEquals(setOf("A"), run.crossSportAttached)
        assertEquals(emptySet<String>(), run.misfiledTagAttached)
    }
}
