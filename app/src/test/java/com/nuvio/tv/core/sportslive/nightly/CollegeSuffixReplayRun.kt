package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.scores.ScoreMatcher

/**
 * #1298 replay gate: [CrossSportReplayRun]'s per-card before/after with the college suffix rule read by nickname only
 * ([ScoreMatcher.collegeSuffixNicknameOn]) off vs on, one matcher per side. A `C` line is a card whose attached ESPN event differs:
 * `-` before and an event after is a new match, an event before and another after is moved, an event before and `-` after is lost.
 */
class CollegeSuffixReplayRun : CrossSportReplayRun() {
    override val separateMatchers: Boolean = true

    override fun toggle(on: Boolean) {
        ScoreMatcher.collegeSuffixNicknameOn = on
    }
}
