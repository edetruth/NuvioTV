package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.core.sportslive.GameStatus
import com.nuvio.tv.core.sportslive.scores.ChipScore
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.GameArtTeam
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind

/**
 * #115 S1: the first row frame (the board landing) was also the first time the row, stage and text code ran in the
 * process, all of it interpreted on a fresh install. While the loading rows show, this composes one Scoreboard row and
 * one stage from a fixed sample game, so that class loading, first execution and font loading happen before the board
 * lands. It is never seen, focused or read out: alpha 0, no size in the layout, every focus target `canFocus = false`,
 * semantics cleared. It lives inside the loading rows ([SportsLiveSkeletonRows]), so it goes with them when a board
 * shows. Once per process ([SportsLiveRowWarmUpGate]), one frame after the loading rows first drew, so the loading rows
 * themselves are not held back. The sample has no logos and no links: nothing is fetched.
 */
@Composable
internal fun SportsLiveRowWarmUp() {
    PreloadSportsLiveRowFonts(MaterialTheme.typography.bodyMedium.fontFamily)
    val wanted = remember { SportsLiveRowWarmUpGate.wanted() }
    if (!wanted) return
    var afterFirstFrame by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        afterFirstFrame = true
    }
    if (!afterFirstFrame) return
    SideEffect { SportsLiveRowWarmUpGate.done() }
    Column(modifier = Modifier.sportsLiveWarmUpLayer()) {
        SportsLiveScoreboardRow(
            row = WARM_UP_ROW,
            selected = false,
            onClick = {},
            onLongClick = null,
            onFocus = {},
            modifier = NoFocus
        )
        SportsLiveStage(
            row = WARM_UP_ROW,
            details = null,
            situation = "",
            preview = null,
            previewShowing = false,
            miniInStage = false,
            noStream = false,
            onWatch = {},
            onMore = {},
            watchModifier = NoFocus,
            moreModifier = NoFocus
        )
    }
}

/** The warm-up runs once per process: the first loading rows that compose it; later loading rows skip it. */
internal object SportsLiveRowWarmUpGate {
    private var ran = false

    /** True while no warm-up has composed in this process (main thread only). */
    fun wanted(): Boolean = !ran

    /** A warm-up composed: none again in this process. */
    fun done() {
        ran = true
    }

    /** Tests only. */
    internal fun reset() {
        ran = false
    }
}

private val NoFocus = Modifier.focusProperties { canFocus = false }

/**
 * Measured and drawn at the loading row's width (any height), but 0 x 0 to its parent, so nothing around it moves;
 * invisible, never focused (the focus targets inside also get [NoFocus]) and never read out.
 */
private fun Modifier.sportsLiveWarmUpLayer(): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(Constraints(maxWidth = constraints.maxWidth))
        layout(0, 0) { placeable.place(0, 0) }
    }
    .alpha(0f)
    .clearAndSetSemantics { }
    .then(NoFocus)

/** A live two-sided game with a score and a clock: the most common row on the first frame. No logos, no links. */
internal val WARM_UP_ROW: ScoreboardRow by lazy {
    val item = SportsLiveItem(
        meta = MetaPreview(
            id = "sports-live-warm-up",
            type = ContentType.UNKNOWN,
            rawType = "tv",
            name = "Home Team vs Away Team",
            poster = null,
            posterShape = PosterShape.LANDSCAPE,
            background = null,
            logo = null,
            description = null,
            releaseInfo = null,
            imdbRating = null,
            genres = emptyList()
        ),
        addonId = "",
        addonName = "",
        addonBaseUrl = "",
        catalogKey = "",
        catalogName = "",
        kind = SportsLiveKind.EVENTS,
        isLive = true,
        isChannel = false,
        startMs = null,
        sport = null
    )
    ScoreboardRow(
        item = item,
        group = ScoreboardGroup.LIVE,
        chip = ScoreChip.Live(clock = "2nd 12:00", score = ChipScore(1, 0)),
        art = GameArt(
            first = GameArtTeam(name = "Home Team", short = "HOM", logo = null),
            second = GameArtTeam(name = "Away Team", short = "AWY", logo = null),
            league = null,
            startMs = null,
            hasTimeOfDay = false
        ),
        firstFollowed = false,
        secondFollowed = false,
        probablyEnded = false,
        status = GameStatus.Checking(null),
        progress = 0.5f
    )
}
