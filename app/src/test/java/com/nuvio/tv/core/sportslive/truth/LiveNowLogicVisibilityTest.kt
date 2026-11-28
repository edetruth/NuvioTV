package com.nuvio.tv.core.sportslive.truth

import org.junit.Assert.assertEquals
import org.junit.Test

/** live.29 release prep (#530): the ESPN-first choice exists only where the preference is visible (debug/test builds). */
class LiveNowLogicVisibilityTest {
    @Test
    fun `release build reads every stored choice as classic`() {
        assertEquals(LiveNowLogic.CLASSIC, LiveNowLogic.effective(LiveNowLogic.ESPN_FIRST, preferenceVisible = false))
        assertEquals(LiveNowLogic.CLASSIC, LiveNowLogic.effective(LiveNowLogic.CLASSIC, preferenceVisible = false))
    }

    @Test
    fun `debug build keeps the stored choice`() {
        assertEquals(LiveNowLogic.ESPN_FIRST, LiveNowLogic.effective(LiveNowLogic.ESPN_FIRST, preferenceVisible = true))
        assertEquals(LiveNowLogic.CLASSIC, LiveNowLogic.effective(LiveNowLogic.CLASSIC, preferenceVisible = true))
    }

    @Test
    fun `the default stays classic and the preference follows the build type`() {
        assertEquals(LiveNowLogic.CLASSIC, LiveNowLogic.DEFAULT)
        assertEquals(com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD, LiveNowLogic.PREFERENCE_VISIBLE)
    }
}
