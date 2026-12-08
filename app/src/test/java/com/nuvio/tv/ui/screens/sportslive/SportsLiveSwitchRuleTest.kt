package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.SportsLiveSwitchMode
import com.nuvio.tv.core.sportslive.alerts.SwitchCheck
import com.nuvio.tv.core.sportslive.alerts.SwitchStep
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** live.35 B4 (#892 #894): the one rule that turns "something plays" into stay or go, for Watch, picks and zaps. */
class SportsLiveSwitchRuleTest {

    private val stream = Stream(
        name = "n", title = null, description = null, url = "https://cdn.example.invalid/a.m3u8",
        ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "x", addonLogo = null
    )

    @Test
    fun `a proven link goes without any check`() = runTest {
        val step = sportsLiveStepBeforeSwitch(proven = true) { error("must not check") }
        assertEquals(SwitchStep.SWITCH, step)
    }

    @Test
    fun `an unproven link goes only when its check says ready`() = runTest {
        val steps = SwitchCheck.entries.associateWith { check -> sportsLiveStepBeforeSwitch(proven = false) { check } }
        assertEquals(
            mapOf(
                SwitchCheck.READY to SwitchStep.SWITCH,
                SwitchCheck.DEAD to SwitchStep.STAY_DEAD,
                SwitchCheck.BUSY to SwitchStep.STAY_BUSY,
                SwitchCheck.UNVERIFIABLE to SwitchStep.STAY_UNVERIFIABLE
            ),
            steps
        )
    }

    @Test
    fun `a check that breaks proves nothing and stays, a cancellation passes`() = runTest {
        assertEquals(SwitchStep.STAY_BUSY, sportsLiveStepBeforeSwitch(proven = false) { error("broke") })
        var cancelled = false
        try {
            sportsLiveStepBeforeSwitch(proven = false) { throw CancellationException("stop") }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    private suspend fun zap(
        mode: SportsLiveSwitchMode,
        background: SportsLiveStartFirst = SportsLiveStartFirst.Go(stream),
        check: SwitchCheck = SwitchCheck.READY,
        forced: Boolean = false,
        checked: MutableList<Int> = mutableListOf()
    ) = sportsLiveZapStartFirst(mode, { forced }, stream, { background }) { checked += 1; check }

    @Test
    fun `a zap with nothing to protect or forced by a second press goes at once`() = runTest {
        val checked = mutableListOf<Int>()
        assertEquals(SportsLiveStartFirst.Go(stream), zap(SportsLiveSwitchMode.NONE, checked = checked))
        assertEquals(SportsLiveStartFirst.Go(stream), zap(SportsLiveSwitchMode.CHECK, forced = true, checked = checked))
        assertTrue(checked.isEmpty())
    }

    @Test
    fun `a zap in the check mode goes only on a ready check (894)`() = runTest {
        val outcomes = SwitchCheck.entries.associateWith { zap(SportsLiveSwitchMode.CHECK, check = it) }
        assertEquals(
            mapOf(
                SwitchCheck.READY to SportsLiveStartFirst.Go(stream),
                SwitchCheck.DEAD to SportsLiveStartFirst.Failed,
                SwitchCheck.BUSY to SportsLiveStartFirst.Failed,
                SwitchCheck.UNVERIFIABLE to SportsLiveStartFirst.Unverifiable
            ),
            outcomes
        )
    }

    @Test
    fun `a zap whose background start found no decoder is checked, never navigated blind (894)`() = runTest {
        val checked = mutableListOf<Int>()
        assertEquals(
            SportsLiveStartFirst.Unverifiable,
            zap(SportsLiveSwitchMode.BACKGROUND, SportsLiveStartFirst.NoDecoder, SwitchCheck.UNVERIFIABLE, checked = checked)
        )
        assertEquals(listOf(1), checked)
    }

    @Test
    fun `a zap that drew in the background is not checked again`() = runTest {
        val checked = mutableListOf<Int>()
        assertEquals(SportsLiveStartFirst.Failed, zap(SportsLiveSwitchMode.BACKGROUND, SportsLiveStartFirst.Failed, checked = checked))
        assertTrue(checked.isEmpty())
    }
}
