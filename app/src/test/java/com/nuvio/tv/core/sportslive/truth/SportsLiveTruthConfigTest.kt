package com.nuvio.tv.core.sportslive.truth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** live.29 plan §2.5: every threshold defaults to today's value; a bad bundled file gives the defaults. */
class SportsLiveTruthConfigTest {

    @Test
    fun `the defaults are today's values`() {
        val d = SportsLiveTruthConfig.DEFAULT
        assertEquals(3 * 60 * 60_000L, d.matcherWindowMs)
        assertEquals(3, d.matcherStrong)
        assertEquals(2, d.matcherWeak)
        assertEquals(5, d.matcherMinScore)
        assertEquals(6, d.matcherBothStrong)
        assertEquals(45 * 60_000L, d.matcherTieBreakMs)
        assertEquals(1, d.marginMin)
        assertEquals(3 * 60 * 60_000L, d.mergeWindowMs)
        assertEquals(0.6, d.mergeOverlapMin, 0.0)
        assertEquals(4 * 60 * 60_000L, d.untimedMaxMs)
        assertEquals(3 * 60 * 60_000L, d.startAheadTrustMs)
        assertEquals(15 * 60_000L, d.zoneSuspectStepMs)
        assertEquals(4_000L, d.checkingMaxMs)
        assertEquals(3 * 60_000L, d.liveHoldMs)
        assertEquals(10_000L, d.returnGraceMs)
        assertEquals(32, d.maxFeeds)
        assertNull(d.closedWorldLeagues)
        assertEquals(SportsLiveTruthConfig(), d)
    }

    @Test
    fun `a bundled file overrides only what it names, version 1 only`() {
        val c = SportsLiveTruthConfig.parse("""{"v":1,"liveHoldMs":120000,"maxFeeds":24,"series":["f1"],"unknown":{"x":[1,2]}}""")
        assertEquals(120_000L, c.liveHoldMs)
        assertEquals(24, c.maxFeeds)
        assertEquals(listOf("f1"), c.series)
        assertEquals(SportsLiveTruthConfig.DEFAULT.checkingMaxMs, c.checkingMaxMs)
        assertEquals(SportsLiveTruthConfig.DEFAULT, SportsLiveTruthConfig.parse("""{"v":1}"""))
    }

    @Test
    fun `a bad file, another version or a value out of range gives the defaults`() {
        val d = SportsLiveTruthConfig.DEFAULT
        assertEquals(d, SportsLiveTruthConfig.parse(null))
        assertEquals(d, SportsLiveTruthConfig.parse(""))
        assertEquals(d, SportsLiveTruthConfig.parse("not json"))
        assertEquals(d, SportsLiveTruthConfig.parse("""{"v":2,"liveHoldMs":1}"""))
        assertEquals(d, SportsLiveTruthConfig.parse("""{"liveHoldMs":1}"""))
        assertEquals(d, SportsLiveTruthConfig.parse("""{"v":1,"liveHoldMs":"three"}"""))
        assertEquals(d.liveHoldMs, SportsLiveTruthConfig.parse("""{"v":1,"liveHoldMs":-5}""").liveHoldMs)
        assertEquals(d.mergeOverlapMin, SportsLiveTruthConfig.parse("""{"v":1,"mergeOverlapMin":7.5}""").mergeOverlapMin, 0.0)
    }

    @Test
    fun `review S10 - a null field keeps its default and the rest of the file counts`() {
        val c = SportsLiveTruthConfig.parse(
            """{"v":1,"liveHoldMs":120000,"closedWorldLeagues":null,"series":["f1",null],"sportCapMs":{"soccer":9000000,"golf":null,"rugby":-1}}"""
        )
        assertEquals(120_000L, c.liveHoldMs)
        assertNull(c.closedWorldLeagues)
        assertEquals(listOf("f1"), c.series)
        assertEquals(mapOf("soccer" to 9_000_000L), c.sportCapMs)
        assertEquals(setOf("nba"), SportsLiveTruthConfig.parse("""{"v":1,"closedWorldLeagues":["nba"]}""").closedWorldLeagues)
        assertEquals(60_000L, SportsLiveTruthConfig.DEFAULT.spineDownAfterMs)
        assertEquals(60 * 60_000L, SportsLiveTruthConfig.DEFAULT.zoneSuspectMinMs)
    }

    @Test
    fun `a wake is always ahead of now by at least a second, and none when nothing is ahead`() {
        val now = 1_000_000L
        assertEquals(now + 1_000L, TruthMemory.nextWake(now, listOf(now + 10L)))
        assertEquals(now + 5_000L, TruthMemory.nextWake(now, listOf(null, now + 9_000L, now + 5_000L)))
        // A threshold already reached never re-arms the same wake (the #419 class): nothing more to do.
        assertNull(TruthMemory.nextWake(now, listOf(now, now - 1L, null)))
        assertNull(TruthMemory.nextWake(now, emptyList()))
    }
}
