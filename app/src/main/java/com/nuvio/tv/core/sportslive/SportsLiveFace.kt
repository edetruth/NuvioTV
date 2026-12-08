package com.nuvio.tv.core.sportslive

/** Which look the Sports & Live section draws (Matchday #321). One decision point: SportsLiveRootDestination. */
enum class SportsLiveFace {
    CLASSIC, MATCHDAY;

    companion object {
        /** Kill switch: the preview is offered in Settings (M3, #262). It is chosen per profile and stays off until chosen: never the default. */
        const val MATCHDAY_PREVIEW = true

        /** null = the stored choice is not read yet (only possible when [available]). */
        fun of(previewOn: Boolean?, available: Boolean): SportsLiveFace? = when {
            !available -> CLASSIC
            previewOn == null -> null
            previewOn -> MATCHDAY
            else -> CLASSIC
        }

        /** What the root draws for [face]: Classic until the choice is known and says Matchday, so nobody sees a blank first frame (#994). */
        fun drawnFor(face: SportsLiveFace?): SportsLiveFace = face ?: CLASSIC
    }
}
