package com.nuvio.tv.ui.screens.home

object HeroBackdropState {
    @Volatile
    var currentHeroBackdropUrl: String? = null
        private set

    /** Last backdrop URL that was actually displayed — survives navigation for seamless back transitions. */
    @Volatile
    var lastDisplayedUrl: String? = null
        get() = com.nuvio.tv.ui.screens.sportslive.sportsLiveArtStillShown(field, lastDisplayedStamp) // Fork #686: none from before a gate change (a profile switch)
        set(value) {
            field = value
            lastDisplayedStamp = com.nuvio.tv.ui.screens.sportslive.sportsLiveArtStamp() // Fork #686
        }

    @Volatile
    private var lastDisplayedStamp: com.nuvio.tv.ui.screens.sportslive.SportsLiveReplayGate.Stamp? = null // Fork #686

    fun update(url: String?) {
        currentHeroBackdropUrl = url
        if (!url.isNullOrBlank()) {
            lastDisplayedUrl = url
        }
    }

    fun consumeAndClear(): String? {
        val url = currentHeroBackdropUrl
        currentHeroBackdropUrl = null
        return url
    }
}
