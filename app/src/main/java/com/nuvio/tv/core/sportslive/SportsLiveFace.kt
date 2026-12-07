package com.nuvio.tv.core.sportslive

/** Which look the Sports & Live section draws (Matchday #321). One decision point: SportsLiveRootDestination. */
enum class SportsLiveFace {
    CLASSIC, MATCHDAY;

    companion object {
        /** Kill switch: false until M3 draws a Matchday screen. */
        const val MATCHDAY_PREVIEW = false

        /** null = the stored choice is not read yet (only possible when [available]). */
        fun of(previewOn: Boolean?, available: Boolean): SportsLiveFace? = when {
            !available -> CLASSIC
            previewOn == null -> null
            previewOn -> MATCHDAY
            else -> CLASSIC
        }
    }
}
