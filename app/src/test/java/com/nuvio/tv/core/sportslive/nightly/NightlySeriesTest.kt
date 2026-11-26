package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.nightly.NightlySeries.Coarse
import com.nuvio.tv.core.sportslive.nightly.NightlySeries.Later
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
    fun `hindsight counts later upcoming and over, and rows that left the listing by ESPN's later answer`() {
        val p = Coarse.PROBABLY_LIVE
        assertEquals(Later.OVER, NightlySeries.hindsight(listOf(p, Coarse.FINAL), false, null))
        assertEquals(Later.OVER, NightlySeries.hindsight(listOf(p, Coarse.ENDED), false, null))
        assertEquals(Later.UPCOMING, NightlySeries.hindsight(listOf(p, Coarse.PRE), false, null))
        assertEquals(Later.UPCOMING, NightlySeries.hindsight(listOf(p, Coarse.CHECKING, Coarse.NOT_STARTED), false, null))
        assertEquals(Later.CONFIRMED_LIVE, NightlySeries.hindsight(listOf(p, Coarse.LIVE, Coarse.FINAL), false, null))
        // The last probably-live step counts: an earlier answer is not "later".
        assertEquals(Later.STILL_LISTED, NightlySeries.hindsight(listOf(p, Coarse.FINAL, p), false, null))
        assertEquals(Later.LEFT_OVER, NightlySeries.hindsight(listOf(p), true, ScoreState.POST))
        assertEquals(Later.LEFT_UPCOMING, NightlySeries.hindsight(listOf(p), true, ScoreState.PRE))
        assertEquals(Later.LEFT_UNKNOWN, NightlySeries.hindsight(listOf(p), true, null))
        assertEquals(Later.LEFT_UNKNOWN, NightlySeries.hindsight(listOf(p), true, ScoreState.IN))
        assertNull(NightlySeries.hindsight(listOf(Coarse.LIVE, Coarse.FINAL), true, ScoreState.POST))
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
    fun `reUps counts only comebacks after the first confirmed stretch`() {
        fun seq(vararg live: Boolean) = live.map { if (it) Coarse.LIVE else Coarse.PROBABLY_LIVE }
        assertEquals(0, NightlySeries.reUps(seq(false, true, true, false)))
        assertEquals(1, NightlySeries.reUps(seq(true, false, true)))
        assertEquals(2, NightlySeries.reUps(seq(true, false, true, false, true)))
        assertEquals(0, NightlySeries.reUps(emptyList()))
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
    }
}
