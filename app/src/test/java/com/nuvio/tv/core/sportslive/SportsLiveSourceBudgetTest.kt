package com.nuvio.tv.core.sportslive

import org.junit.Assert.assertEquals
import org.junit.Test

/** #657: an addon that keeps timing out gets a shorter wait for a while, so it stops holding Live now's full list. */
class SportsLiveSourceBudgetTest {
    private var now = 1_700_000_000_000L
    private val budget = SportsLiveSourceBudget { now }
    private val slow = "https://slow.example.invalid"
    private val fast = "https://fast.example.invalid"

    @Test
    fun `an addon starts with the full wait and keeps it after one timeout`() {
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
        budget.noteLoad(slow, timedOut = true)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `two loads in a row with a timeout give the short wait, for that addon only`() {
        budget.noteLoad(slow, timedOut = true)
        now += 60_000L
        budget.noteLoad(slow, timedOut = true)
        assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs(slow))
        // The same addon under another spelling of its url, and any other addon: unchanged.
        assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs("$slow/"))
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(fast))
    }

    @Test
    fun `the short wait ends after its time and the addon gets one full try`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        now += SportsLiveSourceBudget.SHORT_FOR_MS - 1
        assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs(slow))
        now += 1
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
        // Nothing runs meanwhile: the clock alone decides, and asking again changes nothing.
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `a timeout under the short wait does not push the end of the short wait out`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        now += SportsLiveSourceBudget.SHORT_FOR_MS - 1_000L
        budget.noteLoad(slow, timedOut = true)
        now += 1_000L
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `#687 reloads every 3 min that time out at 6 s still end with one full try after 10 min`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        repeat(3) {
            now += 3 * 60_000L
            assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs(slow))
            budget.noteLoad(slow, timedOut = true)
        }
        now += 3 * 60_000L // 12 min after the short wait began
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
        budget.noteLoad(slow, timedOut = false) // answered in 8 s within the full wait
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `a full try after the short wait that times out starts the short wait again`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        // A real full try ends at least FULL_MS after the short wait: the old timeouts are out of the window.
        now += SportsLiveSourceBudget.SHORT_FOR_MS + SportsLiveSourceBudget.FULL_MS
        budget.noteLoad(slow, timedOut = true)
        assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs(slow))
    }

    @Test
    fun `a load that began under the short wait and ends after it does not skip the full try`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        now += SportsLiveSourceBudget.SHORT_FOR_MS - 4_000L
        val given = budget.budgetMs(slow)
        assertEquals(SportsLiveSourceBudget.SHORT_MS, given)
        now += 6_000L // finishes 2 s after the short wait ended
        budget.noteLoad(slow, timedOut = true, waitedMs = given)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `an addon that answers in time gets its full wait back at once`() {
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = true)
        budget.noteLoad(slow, timedOut = false)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
        // And its count starts again: one more timeout is not yet "keeps timing out".
        budget.noteLoad(slow, timedOut = true)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `timeouts far apart are not in a row`() {
        budget.noteLoad(slow, timedOut = true)
        now += SportsLiveSourceBudget.SHORT_FOR_MS + 1
        budget.noteLoad(slow, timedOut = true)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
    }

    @Test
    fun `a blank url has the full wait and is never noted`() {
        budget.noteLoad("", timedOut = true)
        budget.noteLoad("", timedOut = true)
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(""))
    }

    @Test
    fun `the short wait still lets the addons that answer normally answer`() {
        // TV measurements (#655): every other addon answered within 5.6 s; the short wait must not cut them off.
        assertEquals(true, SportsLiveSourceBudget.SHORT_MS >= 6_000L)
        assertEquals(15_000L, SportsLiveSourceBudget.FULL_MS)
    }

    @Test
    fun `1172 a refresh with items to carry waits 8 s, a short wait stays shorter, and an 8 s timeout is a strike`() {
        assertEquals(SportsLiveSourceBudget.REFRESH_MS, budget.budgetMs(slow, refresh = true))
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(slow))
        budget.noteLoad(slow, timedOut = true, waitedMs = SportsLiveSourceBudget.REFRESH_MS)
        budget.noteLoad(slow, timedOut = true, waitedMs = SportsLiveSourceBudget.REFRESH_MS)
        assertEquals(SportsLiveSourceBudget.SHORT_MS, budget.budgetMs(slow, refresh = true))
        assertEquals(SportsLiveSourceBudget.FULL_MS, budget.budgetMs(fast))
    }
}
