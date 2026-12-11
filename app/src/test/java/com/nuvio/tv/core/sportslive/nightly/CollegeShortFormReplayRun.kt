package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.scores.ScoreMatcher

/**
 * #1267 replay gate: [CrossSportReplayRun]'s per-card before/after with the school short forms and the college location reading
 * ([ScoreMatcher.collegeShortFormsOn]) off vs on, one matcher per side. A `C` line is a card whose attached ESPN event differs:
 * `-` before and an event after is a new match (check right vs wrong), an event before and another after is moved, an event
 * before and `-` after is lost.
 */
class CollegeShortFormReplayRun : CrossSportReplayRun() {
    override val separateMatchers: Boolean = true

    override fun toggle(on: Boolean) {
        ScoreMatcher.collegeShortFormsOn = on
    }
}
