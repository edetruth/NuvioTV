package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.scores.ScoreMatcher

/**
 * #1305 replay gate: [CrossSportReplayRun]'s per-card before/after with the college nickname tail's school check
 * ([ScoreMatcher.collegeSuffixLeadOn]) off vs on, one matcher per side. `C` lines as in [CollegeSuffixReplayRun].
 */
class CollegeSuffixLeadReplayRun : CrossSportReplayRun() {
    override val separateMatchers: Boolean = true

    override fun toggle(on: Boolean) {
        ScoreMatcher.collegeSuffixLeadOn = on
    }
}
