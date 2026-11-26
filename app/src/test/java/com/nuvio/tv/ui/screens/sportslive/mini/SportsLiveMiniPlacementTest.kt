package com.nuvio.tv.ui.screens.sportslive.mini

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** V2 (#132): on Live Now the mini player takes the stage's media slot; elsewhere it keeps its corner. */
class SportsLiveMiniPlacementTest {

    @After
    fun tearDown() {
        // Leaves the shared spot as other tests expect it.
        val token = Any()
        SportsLiveMiniPlacement.claim(token, SportsLiveMiniSpot.CORNER)
        SportsLiveMiniPlacement.release(token)
        val section = Any()
        SportsLiveMiniPlacement.enterSection(section)
        SportsLiveMiniPlacement.leaveSection(section)
    }

    private val liveNowSlot = SportsLiveMiniSlot(x = 1104, y = 150, width = 720, height = 405)
    private val resultsSlot = SportsLiveMiniSlot(x = 1104, y = 170, width = 720, height = 405)

    @Test
    fun `inside Sports Live a tab switch keeps the mini player docked, never the corner`() {
        // Live Now's stage has left, Upcoming's is not laid out yet, 100 ms into the switch.
        val dock = SportsLiveMiniDocking.decide(inside = true, slot = null, lastSlot = liveNowSlot, lostAtMs = 1_000, nowMs = 1_100)
        assertEquals(SportsLiveMiniDock.Docked(liveNowSlot, held = true), dock)
        // The next stage laid out: docked over it.
        assertEquals(
            SportsLiveMiniDock.Docked(resultsSlot),
            SportsLiveMiniDocking.decide(inside = true, slot = resultsSlot, lastSlot = liveNowSlot, lostAtMs = null, nowMs = 1_200)
        )
    }

    @Test
    fun `a tab whose list is still being built keeps the mini player docked past the hold`() {
        // TV 2026-11-21: Results to Replays with a slow board, 900 ms into the switch: docked, not the corner.
        val hold = SportsLiveMiniDocking.HOLD_MS
        assertEquals(
            SportsLiveMiniDock.Docked(resultsSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, resultsSlot, lostAtMs = 1_000, nowMs = 1_000 + hold + 400, awaiting = true)
        )
        // Not waiting for a list (a tab with nothing to stage): the corner after the usual hold.
        assertEquals(SportsLiveMiniDock.Corner, SportsLiveMiniDocking.decide(true, null, resultsSlot, 1_000, 1_000 + hold + 400))
    }

    @Test
    fun `while the tab still loads the mini player stays docked however long it takes`() {
        // #557, TV 2026-11-25: Results loaded for about 10 s during playback; at 5 s the mini player jumped to the
        // corner and the Now playing card showed over the tabs, while the loading rows were still on screen.
        assertEquals(
            SportsLiveMiniDock.Docked(resultsSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, resultsSlot, lostAtMs = 1_000, nowMs = 1_000 + 30_000, awaiting = true)
        )
        // No timer runs meanwhile: only the end of the wait changes the dock.
        assertEquals(0L, SportsLiveMiniDocking.holdLeftMs(1_000, 1_100, awaiting = true))
        // Outside Sports Live the wait means nothing.
        assertEquals(SportsLiveMiniDock.Corner, SportsLiveMiniDocking.decide(false, null, resultsSlot, 1_000, 1_100, awaiting = true))
    }

    @Test
    fun `when the wait ends the new stage gets the usual hold to lay out`() {
        // #557: the wait can outlast the hold by seconds; the stage drawn at its end reports its slot a frame later, so
        // the hold starts again there instead of sending the mini player to the corner for that frame.
        val section = Any()
        val stage = Any()
        SportsLiveMiniPlacement.enterSection(section, nowMs = 0)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 0)
        SportsLiveMiniPlacement.release(stage, nowMs = 100)
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 200)
        assertEquals(100L, SportsLiveMiniPlacement.slotLostAtMs)
        SportsLiveMiniPlacement.setAwaitingStage(false, nowMs = 10_000)
        assertEquals(10_000L, SportsLiveMiniPlacement.slotLostAtMs)
        assertEquals(
            SportsLiveMiniDock.Docked(liveNowSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, SportsLiveMiniPlacement.lastSlot, SportsLiveMiniPlacement.slotLostAtMs, 10_100)
        )
        // A tab with no stage at all: the corner after that hold, as before.
        assertEquals(
            SportsLiveMiniDock.Corner,
            SportsLiveMiniDocking.decide(true, null, SportsLiveMiniPlacement.lastSlot, SportsLiveMiniPlacement.slotLostAtMs, 10_000 + SportsLiveMiniDocking.HOLD_MS)
        )
        // Not waiting before: a second "not waiting" leaves the hold alone.
        SportsLiveMiniPlacement.setAwaitingStage(false, nowMs = 20_000)
        assertEquals(10_000L, SportsLiveMiniPlacement.slotLostAtMs)
        // A stage laid out when the wait ends: nothing to hold.
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 21_000)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, resultsSlot, nowMs = 21_500)
        SportsLiveMiniPlacement.setAwaitingStage(false, nowMs = 22_000)
        assertNull(SportsLiveMiniPlacement.slotLostAtMs)
    }

    @Test
    fun `the first Back of a session waits hidden until the stage is laid out, for a few seconds at most`() {
        // Review F1: no stage was ever laid out with the mini player playing (no last slot); Back from the full player
        // entered the section while Live now still built its board, and the mini player showed in the corner.
        val section = Any()
        val stage = Any()
        SportsLiveMiniPlacement.enterSection(section, nowMs = 1_000)
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 1_000)
        fun dockAt(nowMs: Long) = SportsLiveMiniDocking.decide(true, SportsLiveMiniPlacement.slot.value, null,
            SportsLiveMiniPlacement.slotLostAtMs, nowMs, SportsLiveMiniPlacement.awaitingStage.value)
        assertEquals(SportsLiveMiniDock.Waiting, dockAt(1_050))
        assertEquals(SportsLiveMiniDock.Waiting, dockAt(1_000 + SportsLiveMiniDocking.WAIT_HIDDEN_MAX_MS - 1))
        // Fix-check LOW: its sound plays on while hidden, so a load that hangs shows it (corner, with Stop) after the limit.
        assertEquals(SportsLiveMiniDock.Corner, dockAt(1_000 + SportsLiveMiniDocking.WAIT_HIDDEN_MAX_MS))
        assertEquals(SportsLiveMiniDock.Corner, dockAt(9_000))
        // The timer for that: what is left of the hidden wait; none with a slot known (docked, visible).
        assertEquals(SportsLiveMiniDocking.WAIT_HIDDEN_MAX_MS - 100, SportsLiveMiniDocking.holdLeftMs(1_000, 1_100, awaiting = true, slotKnown = false))
        assertEquals(0L, SportsLiveMiniDocking.holdLeftMs(1_000, 9_000, awaiting = true, slotKnown = false))
        assertEquals(0L, SportsLiveMiniDocking.holdLeftMs(1_000, 1_100, awaiting = true, slotKnown = true))
        // The stage laid out: docked over it.
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 9_100)
        SportsLiveMiniPlacement.setAwaitingStage(false, nowMs = 9_100)
        assertEquals(SportsLiveMiniDock.Docked(liveNowSlot), dockAt(9_200))
        // Without a wait (a board already there), it also waits hidden for the hold, then the corner if no stage came.
        assertEquals(SportsLiveMiniDock.Waiting, SportsLiveMiniDocking.decide(true, null, null, 1_000, 1_000 + SportsLiveMiniDocking.HOLD_MS - 1))
        assertEquals(SportsLiveMiniDock.Corner, SportsLiveMiniDocking.decide(true, null, null, 1_000, 1_000 + SportsLiveMiniDocking.HOLD_MS))
    }

    @Test
    fun `a mini player already in the corner of a tab with no stage stays there while the next tab loads`() {
        // Review F2: with no time limit on the wait, a hold that ended long ago was brought back, pulling the mini
        // player out of the corner (and the Now playing card off the tabs) while Results loaded.
        val section = Any()
        val stage = Any()
        SportsLiveMiniPlacement.enterSection(section, nowMs = 0)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 0)
        SportsLiveMiniPlacement.release(stage, nowMs = 100)
        fun dockAt(nowMs: Long) = SportsLiveMiniDocking.decide(true, SportsLiveMiniPlacement.slot.value, SportsLiveMiniPlacement.lastSlot,
            SportsLiveMiniPlacement.slotLostAtMs, nowMs, SportsLiveMiniPlacement.awaitingStage.value)
        assertEquals(SportsLiveMiniDock.Corner, dockAt(10_100))
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 10_100)
        assertEquals(false, SportsLiveMiniPlacement.awaitingStage.value)
        assertEquals(SportsLiveMiniDock.Corner, dockAt(10_200))
        // Its end does not start a new hold either.
        SportsLiveMiniPlacement.setAwaitingStage(false, nowMs = 20_000)
        assertEquals(SportsLiveMiniDock.Corner, dockAt(20_100))
    }

    @Test
    fun `a wait that starts while the stage is still held keeps it, also when asked before the stage leaves`() {
        val section = Any()
        val stage = Any()
        SportsLiveMiniPlacement.enterSection(section, nowMs = 0)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 0)
        // Asked while the stage is still laid out, then the stage leaves.
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 1_000)
        SportsLiveMiniPlacement.release(stage, nowMs = 1_000)
        assertTrue(SportsLiveMiniPlacement.awaitingStage.value)
        // Asked again the same value: nothing changes.
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 50_000)
        assertTrue(SportsLiveMiniPlacement.awaitingStage.value)
        assertEquals(
            SportsLiveMiniDock.Docked(liveNowSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, SportsLiveMiniPlacement.lastSlot, SportsLiveMiniPlacement.slotLostAtMs, 50_000, true)
        )
    }

    @Test
    fun `leaving Sports Live forgets the wait, so the next visit starts fresh`() {
        val section = Any()
        SportsLiveMiniPlacement.enterSection(section, nowMs = 0)
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 0)
        SportsLiveMiniPlacement.leaveSection(section)
        val again = Any()
        SportsLiveMiniPlacement.enterSection(again, nowMs = 100_000)
        SportsLiveMiniPlacement.setAwaitingStage(true, nowMs = 100_000)
        assertTrue(SportsLiveMiniPlacement.awaitingStage.value)
    }

    @Test
    fun `leaving Sports Live ends the wait for a list`() {
        val section = Any()
        SportsLiveMiniPlacement.enterSection(section)
        SportsLiveMiniPlacement.setAwaitingStage(true)
        assertTrue(SportsLiveMiniPlacement.awaitingStage.value)
        SportsLiveMiniPlacement.leaveSection(section)
        assertEquals(false, SportsLiveMiniPlacement.awaitingStage.value)
    }

    @Test
    fun `outside Sports Live the mini player is in the corner at once`() {
        assertEquals(
            SportsLiveMiniDock.Corner,
            SportsLiveMiniDocking.decide(inside = false, slot = null, lastSlot = liveNowSlot, lostAtMs = 1_000, nowMs = 1_001)
        )
        assertEquals(
            SportsLiveMiniDock.Corner,
            SportsLiveMiniDocking.decide(inside = false, slot = liveNowSlot, lastSlot = liveNowSlot, lostAtMs = null, nowMs = 1_001)
        )
    }

    @Test
    fun `a Sports Live screen with no stage falls back to the corner only after the hold`() {
        val hold = SportsLiveMiniDocking.HOLD_MS
        assertTrue(SportsLiveMiniDocking.decide(true, null, liveNowSlot, 1_000, 1_000 + hold - 1) is SportsLiveMiniDock.Docked)
        assertEquals(SportsLiveMiniDock.Corner, SportsLiveMiniDocking.decide(true, null, liveNowSlot, 1_000, 1_000 + hold))
        // Never laid out at all, nothing to hold.
        assertEquals(SportsLiveMiniDock.Corner, SportsLiveMiniDocking.decide(true, null, null, null, 1_000))
        assertEquals(hold - 100, SportsLiveMiniDocking.holdLeftMs(1_000, 1_100))
        assertEquals(0L, SportsLiveMiniDocking.holdLeftMs(1_000, 1_000 + hold + 5))
        assertEquals(0L, SportsLiveMiniDocking.holdLeftMs(null, 1_000))
    }

    @Test
    fun `the placement holds the last slot through a missing one`() {
        val section = Any()
        val liveNow = Any()
        val upcoming = Any()
        SportsLiveMiniPlacement.enterSection(section)
        SportsLiveMiniPlacement.claim(liveNow, SportsLiveMiniSpot.STAGE, nowMs = 0)
        SportsLiveMiniPlacement.moveTo(liveNow, liveNowSlot)
        // The tab switch: the old stage leaves before the new one is laid out.
        SportsLiveMiniPlacement.release(liveNow, nowMs = 2_000)
        assertNull(SportsLiveMiniPlacement.slot.value)
        assertEquals(liveNowSlot, SportsLiveMiniPlacement.lastSlot)
        assertEquals(2_000L, SportsLiveMiniPlacement.slotLostAtMs)
        assertEquals(
            SportsLiveMiniDock.Docked(liveNowSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, SportsLiveMiniPlacement.lastSlot, SportsLiveMiniPlacement.slotLostAtMs, 2_300)
        )
        // The new stage claims, then is laid out a frame later: the hold ends with it.
        SportsLiveMiniPlacement.claim(upcoming, SportsLiveMiniSpot.STAGE, nowMs = 2_310)
        assertEquals(2_000L, SportsLiveMiniPlacement.slotLostAtMs)
        SportsLiveMiniPlacement.moveTo(upcoming, resultsSlot)
        assertNull(SportsLiveMiniPlacement.slotLostAtMs)
        assertEquals(resultsSlot, SportsLiveMiniPlacement.lastSlot)
    }

    @Test
    fun `a new stage claiming before the old one leaves starts the hold too`() {
        val a = Any()
        val b = Any()
        SportsLiveMiniPlacement.claim(a, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 0)
        SportsLiveMiniPlacement.claim(b, SportsLiveMiniSpot.STAGE, nowMs = 500)
        SportsLiveMiniPlacement.release(a, nowMs = 510)
        assertEquals(500L, SportsLiveMiniPlacement.slotLostAtMs)
        assertEquals(liveNowSlot, SportsLiveMiniPlacement.lastSlot)
    }

    @Test
    fun `back in Sports Live the mini player holds the last stage slot until one is laid out`() {
        val first = Any()
        val stage = Any()
        SportsLiveMiniPlacement.enterSection(first)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, liveNowSlot, nowMs = 0)
        SportsLiveMiniPlacement.release(stage, nowMs = 10)
        SportsLiveMiniPlacement.leaveSection(first)
        assertTrue(!SportsLiveMiniPlacement.inside.value)

        val again = Any()
        SportsLiveMiniPlacement.enterSection(again, nowMs = 60_000)
        assertTrue(SportsLiveMiniPlacement.inside.value)
        assertEquals(60_000L, SportsLiveMiniPlacement.slotLostAtMs)
        assertEquals(
            SportsLiveMiniDock.Docked(liveNowSlot, held = true),
            SportsLiveMiniDocking.decide(true, null, SportsLiveMiniPlacement.lastSlot, SportsLiveMiniPlacement.slotLostAtMs, 60_050)
        )
    }

    @Test
    fun `a screen claims its spot and only its own release gives it back`() {
        val stage = Any()
        val other = Any()
        val slot = SportsLiveMiniSlot(x = 1104, y = 150, width = 720, height = 405)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, slot)
        assertEquals(SportsLiveMiniSpot.STAGE, SportsLiveMiniPlacement.spot.value)
        assertEquals(slot, SportsLiveMiniPlacement.slot.value)
        SportsLiveMiniPlacement.release(other)
        assertEquals(SportsLiveMiniSpot.STAGE, SportsLiveMiniPlacement.spot.value)
        SportsLiveMiniPlacement.release(stage)
        assertEquals(SportsLiveMiniSpot.CORNER, SportsLiveMiniPlacement.spot.value)
        assertNull(SportsLiveMiniPlacement.slot.value)
    }

    @Test
    fun `only the owner moves the stage slot`() {
        val stage = Any()
        val first = SportsLiveMiniSlot(1104, 150, 720, 405)
        val moved = SportsLiveMiniSlot(1104, 160, 720, 405)
        SportsLiveMiniPlacement.claim(stage, SportsLiveMiniSpot.STAGE, first)
        SportsLiveMiniPlacement.moveTo(Any(), moved)
        assertEquals(first, SportsLiveMiniPlacement.slot.value)
        SportsLiveMiniPlacement.moveTo(stage, moved)
        assertEquals(moved, SportsLiveMiniPlacement.slot.value)
    }

    @Test
    fun `at 1080p the details pane ends above the corner mini player`() {
        // 960 x 540 dp, the screen's 24 dp bottom padding: the pane's bottom must sit a gap above the video.
        val window = 960f
        val miniTop = 540f - SportsLiveMiniGeometry.EDGE_BOTTOM_DP - SportsLiveMiniGeometry.heightDp(window)
        val paneBottom = 540f - 24f - SportsLiveMiniGeometry.cornerReserveBottomDp(window, screenBottomPaddingDp = 24f)
        assertTrue("pane ends at $paneBottom, mini starts at $miniTop", paneBottom + SportsLiveMiniGeometry.GAP_DP <= miniTop + 0.01f)
        assertEquals(0f, SportsLiveMiniGeometry.cornerReserveBottomDp(10f, screenBottomPaddingDp = 500f), 0f)
        assertEquals(0.24f, SportsLiveMiniGeometry.CORNER_WIDTH_FRACTION, 0f)
    }
}
