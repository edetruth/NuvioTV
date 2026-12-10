package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.domain.model.SportsLiveItem

/** A linescore column's heading: a regulation period's number, an overtime, or soccer's extra time. */
sealed interface PeriodLabel {
    /** "1", "2", … (quarters, halves, periods, innings). */
    data class Number(val n: Int) : PeriodLabel

    /** The [n]th overtime: "OT", then "2OT", "3OT". */
    data class Overtime(val n: Int) : PeriodLabel

    /** Soccer's [n]th extra-time period: "ET1", "ET2". */
    data class ExtraTime(val n: Int) : PeriodLabel

    /** A hockey shootout: "SO". */
    object Shootout : PeriodLabel
}

/** One side of the details pane's score, in the card's team order. */
data class ScoreDetailsSide(
    /** ESPN's abbreviation ("ARS"), else its short name, else the card's own name. */
    val short: String,
    val score: Int?,
    /** Points per period, padded with null where the side has not played it yet (bottom of an inning). */
    val linescores: List<Int?>,
    /** Soccer goal scorers credited to this side, in order. */
    val scorers: List<ScoreScorer>
)

/** What the details pane shows of a matched game's score; no block at all is null. */
sealed interface ScoreDetails {
    /** Hide until focused, before the card's reveal: "Score hidden", the same whatever the game's state. */
    data object Hidden : ScoreDetails

    /** Postponed, cancelled, suspended or delayed: the status only, never a score. */
    data class Status(val text: String?) : ScoreDetails

    /**
     * The scoreline ([first] and [second] in the card's order), ESPN's clock or final note ([status];
     * null on a final means "Final"), the linescore headings ([periods], empty when there is no row)
     * and [soccer] (scorers are shown only for soccer).
     */
    data class Shown(
        val first: ScoreDetailsSide,
        val second: ScoreDetailsSide,
        val status: String?,
        val live: Boolean,
        val periods: List<PeriodLabel>,
        val soccer: Boolean,
        /**
         * A tennis match's games per set from [first]'s side ("6–4 2–1", [TennisSets.line]), the row's set columns as
         * one line; null for any other sport. Its sides' [ScoreDetailsSide.score] are sets won, "0–0" all first set.
         */
        val tennisSets: String? = null,
        /** A tennis match's score in the one wording of every surface ([ChipScore.text]): sets won, and the set in play's games. */
        val tennisScore: ChipScore? = null
    ) : ScoreDetails
}

/** The details block's words, from string resources (tests pass the English ones). */
data class ScoreDetailsStrings(
    /** "%1$s %2$d–%3$d %4$s": first short name, first score, second score, second short name. */
    val scoreline: String,
    /** "%1$s – %2$s" (no score yet). */
    val sides: String,
    val overtime: String,
    /** "%1$dOT" */
    val overtimeN: String,
    /** "ET%1$d" */
    val extraTime: String,
    /** "SO" */
    val shootout: String,
    /** "–": a period a side has not played yet. */
    val emptyPeriod: String,
    /** "%1$s %2$s": scorer name, minutes. */
    val scorer: String,
    /** "%1$s (pen)" */
    val penalty: String,
    /** "%1$s (OG)" */
    val ownGoal: String,
    /** ", " between a scorer's minutes and between scorers. */
    val separator: String,
    /** #1215: a tennis match's score words, the chip's ([ScoreChipStrings.tennisSets], [ScoreChipStrings.tennisScore]). */
    val tennisSets: String = "Sets %1\$d–%2\$d",
    val tennisScore: String = "Sets %1\$d–%2\$d · Games %3\$d–%4\$d"
)

/**
 * The score block of the Sports & Live details pane: a scoreline with short team names and the clock or
 * state, a linescore row and, for soccer, the goal scorers. All of it comes from the scoreboard snapshot
 * the card already has (no extra request), and only when [ScoreChips] would show a chip for it: the same
 * strict match and one-way-round side order, so a score is never put against the wrong team. The
 * spoiler setting applies the same way as the chip.
 */
object ScoreDetailsBuilder {

    fun of(item: SportsLiveItem, snapshot: ScoreSnapshot?, mode: ScoresMode?, revealed: Boolean): ScoreDetails? {
        val chip = ScoreChips.of(item, snapshot, mode, revealed) ?: return null
        val event = snapshot ?: return null
        return when (chip) {
            is ScoreChip.Hidden -> ScoreDetails.Hidden
            is ScoreChip.Status -> ScoreDetails.Status(chip.text)
            is ScoreChip.Live -> shown(item, event, chip.clock, live = true)
            is ScoreChip.Final -> shown(item, event, chip.note, live = false)
        }
    }

    private fun shown(item: SportsLiveItem, event: ScoreSnapshot, status: String?, live: Boolean): ScoreDetails? {
        val (first, second) = ScoreChips.orderedSides(item) ?: return null
        val firstIsHome = ScoreChips.firstIsHome(item, event) ?: return null
        val art = GameArt.of(item, event)
        val firstTeam = if (firstIsHome) event.home else event.away
        val secondTeam = if (firstIsHome) event.away else event.home
        val firstSide = if (firstIsHome) ScoreSide.HOME else ScoreSide.AWAY
        val secondSide = if (firstIsHome) ScoreSide.AWAY else ScoreSide.HOME
        val soccer = event.league.sport == SOCCER
        val periods = maxOf(firstTeam.linescores.size, secondTeam.linescores.size)
        // A row needs both sides' periods; one side alone would read as the other's zeros.
        val hasRow = firstTeam.linescores.isNotEmpty() && secondTeam.linescores.isNotEmpty()
        fun side(team: ScoreTeam, short: String, side: ScoreSide) = ScoreDetailsSide(
            short = short,
            score = team.score,
            linescores = if (hasRow) List(periods) { team.linescores.getOrNull(it) } else emptyList(),
            scorers = if (soccer) event.scorers.filter { it.side == side } else emptyList()
        )
        return ScoreDetails.Shown(
            first = side(firstTeam, art?.first?.short ?: first, firstSide),
            second = side(secondTeam, art?.second?.short ?: second, secondSide),
            status = status,
            live = live,
            periods = if (hasRow) periodLabels(event.league, periods, shootout = isShootout(event)) else emptyList(),
            soccer = soccer,
            // The same sets the row's columns show (N3): never a sets-won "0–0" while games are being played.
            tennisSets = (event.individual as? TennisMatch)?.let { TennisSets.line(it, firstIsHome) }?.takeIf { it.isNotBlank() },
            tennisScore = (event.individual as? TennisMatch)?.takeIf { it.players.size == 2 }?.let { match ->
                val a = firstTeam.score ?: return@let null
                val b = secondTeam.score ?: return@let null
                TennisSets.score(match, firstIsHome, a, b)
            }
        )
    }

    /**
     * The headings of [count] linescore columns for [league]'s sport. [shootout]: the game went to a
     * shootout (hockey), so its last column past regulation is "SO".
     */
    fun periodLabels(league: EspnLeague, count: Int, shootout: Boolean = false): List<PeriodLabel> {
        val regulation = regulationPeriods(league)
        return List(count) { index ->
            val n = index + 1
            when {
                shootout && league.sport == HOCKEY && regulation != null && n > regulation && n == count -> PeriodLabel.Shootout
                regulation == null || n <= regulation -> PeriodLabel.Number(n)
                league.sport == SOCCER -> PeriodLabel.ExtraTime(n - regulation)
                else -> PeriodLabel.Overtime(n - regulation)
            }
        }
    }

    /** Regulation periods, or null when every column is a plain number (baseball innings, unknown sports). */
    private fun regulationPeriods(league: EspnLeague): Int? = when (league.sport) {
        // Men's college basketball plays two halves; the women's game and the pros play quarters.
        "basketball" -> if (league.league == "mens-college-basketball") 2 else 4
        "football" -> 4
        HOCKEY -> 3
        SOCCER -> 2
        else -> null
    }

    fun periodText(label: PeriodLabel, strings: ScoreDetailsStrings): String = when (label) {
        is PeriodLabel.Number -> label.n.toString()
        is PeriodLabel.Overtime -> if (label.n == 1) strings.overtime else String.format(strings.overtimeN, label.n)
        is PeriodLabel.ExtraTime -> String.format(strings.extraTime, label.n)
        PeriodLabel.Shootout -> strings.shootout
    }

    // ESPN's shortDetail names a shootout ("Final/SO", "SO").
    private fun isShootout(event: ScoreSnapshot): Boolean =
        event.league.sport == HOCKEY && event.clockText?.let { SHOOTOUT.containsMatchIn(it) } == true

    private val SHOOTOUT = Regex("""\bSO\b""")

    /**
     * "ARS 2–1 CHE", or "ARS – CHE" while a live game has no score yet; a tennis match the one way every surface words
     * it: "Alcaraz – Cobolli · Sets 0–0 · Games 2–1" (#1215).
     */
    fun scorelineText(details: ScoreDetails.Shown, strings: ScoreDetailsStrings): String {
        details.tennisScore?.let { score ->
            val sides = String.format(strings.sides, details.first.short, details.second.short)
            return "$sides · ${score.text(strings.scoreline, strings.tennisSets, strings.tennisScore)}"
        }
        val a = details.first.score
        val b = details.second.score
        return if (a != null && b != null) {
            String.format(strings.scoreline, details.first.short, a, b, details.second.short)
        } else {
            String.format(strings.sides, details.first.short, details.second.short)
        }
    }

    /**
     * A side's scorers, one per name in first-goal order with every minute: "Saka 23', 67' (pen)".
     * Null when the side has none.
     */
    fun scorersText(side: ScoreDetailsSide, strings: ScoreDetailsStrings): String? {
        if (side.scorers.isEmpty()) return null
        val byName = LinkedHashMap<String, MutableList<String>>()
        for (goal in side.scorers) {
            var minute = goal.clock.orEmpty()
            if (goal.penalty) minute = String.format(strings.penalty, minute).trim()
            if (goal.ownGoal) minute = String.format(strings.ownGoal, minute).trim()
            byName.getOrPut(goal.name) { mutableListOf() }.add(minute)
        }
        return byName.entries.joinToString(strings.separator) { (name, minutes) ->
            val shownMinutes = minutes.filter { it.isNotEmpty() }
            if (shownMinutes.isEmpty()) name else String.format(strings.scorer, name, shownMinutes.joinToString(strings.separator))
        }
    }

    private const val SOCCER = "soccer"
    private const val HOCKEY = "hockey"
}
