package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate
import com.nuvio.tv.ui.screens.sportslive.sportsLiveArtStamp
import com.nuvio.tv.ui.screens.sportslive.sportsLiveArtStillShown

object HeroBackdropState {
    // Fork #686: each URL is kept with the gate stamp it was shown under (one holder, so URL and stamp never mix)
    // and is read back only while no gate change came since (a replay learned, a rule read, a profile switch).
    private class Stamped(val url: String?, val stamp: SportsLiveReplayGate.Stamp?)

    @Volatile
    private var current = Stamped(null, null)

    @Volatile
    private var lastDisplayed = Stamped(null, null)

    val currentHeroBackdropUrl: String?
        get() = current.let { sportsLiveArtStillShown(it.url, it.stamp) }

    /** Last backdrop URL that was actually displayed — survives navigation for seamless back transitions. */
    var lastDisplayedUrl: String?
        get() = lastDisplayed.let { sportsLiveArtStillShown(it.url, it.stamp) }
        set(value) {
            lastDisplayed = Stamped(value, sportsLiveArtStamp())
        }

    /** [stamp]: the gate stamp [url] was accepted under (a caller that shows it later passes the stamp it chose it at). */
    fun update(url: String?, stamp: SportsLiveReplayGate.Stamp = sportsLiveArtStamp()) {
        current = Stamped(url, stamp)
        if (!url.isNullOrBlank()) {
            lastDisplayed = Stamped(url, stamp)
        }
    }

    fun consumeAndClear(): String? {
        val url = currentHeroBackdropUrl
        current = Stamped(null, null)
        return url
    }
}
