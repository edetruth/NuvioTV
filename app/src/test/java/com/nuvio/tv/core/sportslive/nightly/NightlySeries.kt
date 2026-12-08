package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveUnidentified
import com.nuvio.tv.core.sportslive.scores.AttachKind
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.SpineAttachment
import com.nuvio.tv.core.sportslive.scores.SpineBudget
import com.nuvio.tv.core.sportslive.scores.SpineFeedCondition
import com.nuvio.tv.core.sportslive.scores.SpineHold
import com.nuvio.tv.core.sportslive.scores.SpineStatus
import com.nuvio.tv.core.sportslive.truth.SpineState
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruth
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.core.sportslive.truth.TruthInputs
import com.nuvio.tv.core.sportslive.truth.TruthMemory
import com.nuvio.tv.core.sportslive.truth.TruthStatus
import com.nuvio.tv.core.sportslive.truth.WhyCode
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveTab
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.EnumMap
import java.util.TreeMap

/**
 * live.29 step 9 (#534): the nightly side of the truth pass. Replays a series ([NightlySeriesFormat]) through the MERGED
 * code, step by step as the hub chains it: the bucketer's Live now and Upcoming cards, [ScoreMatcher] on the step's ESPN
 * boards (served status, attach, no-match), [SpineHold.apply] (the #490 hold, once, upstream as in the hub), then
 * [SportsLiveTruth.compute] over one threaded [TruthMemory], read through `at(step)`. The report: what the TV would have
 * shown (the #505 gate lines, the #376 20:00 headline and no-two-teams line), ESPN-first against the classic projection
 * ([NightlyClassic], both on this branch), flaps, graduation, hindsight, the [WhyCode] histogram and a hold sweep.
 *
 * Not replayed (hub inputs a series has no source for): the player's return ([com.nuvio.tv.core.sportslive.truth.SpineReturn]),
 * the score delay and watch hold, remembered finals, link verdicts and stateful no-game verdicts. Labels are sampled at
 * the steps only: the series' resolution bounds what the hold and flicker lines can see (the report says so).
 * The classic parity run (live.28 against the branch) is its own script: tools/nightly/parity-classic.sh.
 */
internal object NightlySeries {

    /** One row's truth at one step: its game's [status] and [why], or [other] (Other streams); [eventId]: its matched event. */
    data class Label(val status: TruthStatus?, val why: WhyCode?, val other: Boolean = false, val eventId: String? = null)

    /** What a row is, from its card at first sight: [league] its first ESPN league path (or [NO_LEAGUE]). */
    class RowInfo(val league: String, val twoSided: Boolean)

    /** A model's labels per step (by row key; rows it does not judge are absent) and what each row is. */
    class Run(
        val labels: List<Map<String, Label>>,
        val info: Map<String, RowInfo>,
        /** #505 A5: rows with no two teams that got an ESPN game attached at some step. */
        val teamlessAttached: Set<String> = emptySet(),
        /** #505 A6: rows attached to a game of another sport than the one the row states. */
        val crossSportAttached: Set<String> = emptySet(),
        /** #988: rows stating a sport other than their attached game's, a copy of the card routed to that game's feed (a misfiled tag, not a wrong attach). */
        val misfiledTagAttached: Set<String> = emptySet(),
        /** Rows attached to an ESPN game at some step (the A5/A6 denominator). */
        val attachedRows: Int = 0
    )

    fun interface Model {
        fun run(series: NightlySeriesFormat.Series): Run
    }

    /** The merged truth pass, as the hub chains it (see the object note). */
    class TruthModel(private val config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT) : Model {
        override fun run(series: NightlySeriesFormat.Series): Run {
            val matcher = ScoreMatcher({ series.zone })
            val info = LinkedHashMap<String, RowInfo>()
            val teamless = HashSet<String>()
            val crossSport = HashSet<String>()
            val misfiled = HashSet<String>()
            val attachedIds = HashSet<String>()
            var memory = TruthMemory()
            var shown: Map<String, SpineStatus> = emptyMap()
            val labels = series.steps.map { step ->
                val now = step.atMs
                val cards = cardsOf(step)
                val feeds = feedsOf(step, cards)
                val served = HashMap<String, SpineStatus>()
                val attachments = HashMap<String, SpineAttachment>()
                val unmatched = HashSet<String>()
                val eventOf = HashMap<String, String>()
                for (card in cards) {
                    if (card.isChannel) continue
                    val key = card.streamKey
                    val leagues = SpineBudget.leaguesOf(listOf(card)).map { it.league }
                    info.getOrPut(card.meta.id) { RowInfo(leagues.firstOrNull()?.path ?: NO_LEAGUE, card.teams != null) }
                    val event = NightlySeriesFormat.attach(step, card, matcher)
                    if (event != null) {
                        attachedIds += card.meta.id
                        if (card.teams == null) teamless += card.meta.id
                        when (sportCheck(card, event, matcher, step.events, now)) {
                            SportCheck.CROSS_SPORT -> crossSport += card.meta.id
                            SportCheck.MISFILED_TAG -> misfiled += card.meta.id
                            SportCheck.OK -> Unit
                        }
                        served[key] = SpineStatus(
                            eventId = event.id, state = event.state, held = false, startMs = event.startMs,
                            mayResume = event.mayResume, kept = false, isFinal = event.isFinal
                        )
                        attachments[key] = SpineAttachment(event.id, event.league, AttachKind.FEED)
                        eventOf[key] = event.id
                    } else if (ScoreCard.from(card) != null && leagues.isNotEmpty() &&
                        leagues.all { feeds[it] == SpineFeedCondition.ANSWERED }
                    ) {
                        // Every feed it routes to answered afresh without it (the repository's no-match set).
                        unmatched += key
                    }
                }
                val hold = SpineHold.apply(served, shown, memory, now, config.liveHoldMs)
                shown = hold.statuses
                val inputs = TruthInputs(
                    profileId = PROFILE, rows = cards, served = hold.statuses, attachments = attachments, feeds = feeds,
                    unmatched = unmatched, spineState = SpineState.valueOf(step.spine),
                    // #605/#620: the hub's input, the same filter: a live-listed, untimed row the lists place in no sport.
                    untagged = cards.filter { it.isLive && SportsLiveEndedGames.timedStart(it) == null && SportsLiveUnidentified.isUntagged(it) }
                        .mapTo(HashSet()) { it.streamKey }
                )
                val result = SportsLiveTruth.compute(inputs, hold.memory, config, now)
                memory = result.memory
                val snapshot = result.snapshot.at(now, config)
                val out = LinkedHashMap<String, Label>()
                for (card in cards) {
                    val key = card.streamKey
                    val game = snapshot.games[key]
                    if (game != null) {
                        out[card.meta.id] = Label(game.status, game.why, eventId = eventOf[key])
                    } else if (key in snapshot.otherStreams) {
                        out[card.meta.id] = Label(null, null, other = true, eventId = eventOf[key])
                    }
                }
                out
            }
            return Run(labels, info, teamless, crossSport, misfiled, attachedIds.size)
        }
    }

    /** How a card's stated sport stands against the game it attached to ([sportCheck]). */
    enum class SportCheck { OK, MISFILED_TAG, CROSS_SPORT }

    /**
     * #505 A6, judged as the app routes the attach (#988): the card's own sport word (a card stating no sport is not judged)
     * against [event]'s sport. A disagreement is [SportCheck.MISFILED_TAG] only when a copy of the card is routed to the game's
     * feed (an addon filed the game under two sports) AND no copy that states a disagreeing sport has a game of its own on the
     * step's boards (a game of that sport the matcher accepts for the copy: same teams, start in its window). A disagreeing
     * copy with such a game is another game pooled into the card (#999: basketball and football "Texas vs TCU"): the attach
     * shows one game's score over the other's streams, so it stays [SportCheck.CROSS_SPORT], as does a card no copy of which
     * routes to the game's feed (another sport's game, #493). Youth, women's and senior squads of one sport are not told apart.
     */
    internal fun sportCheck(
        card: SportsLiveItem,
        event: NightlySeriesFormat.Event,
        matcher: ScoreMatcher,
        events: List<NightlySeriesFormat.Event>,
        nowMs: Long
    ): SportCheck {
        val stated = SportsLiveTeams.knownSport(card) ?: return SportCheck.OK
        val sports = EspnLeagueMap.leaguesFor(sport = stated, hints = emptyList()).mapTo(HashSet()) { it.sport }
        if (sports.isEmpty() || event.league.sport in sports) return SportCheck.OK
        val copies = listOf(card) + card.alternates
        if (copies.flatMap { EspnLeagueMap.leaguesFor(it) }.none { it.path == event.league.path }) return SportCheck.CROSS_SPORT
        val pooledOtherGame = copies.any { copy ->
            val own = SportsLiveTeams.knownSport(copy) ?: return@any false
            val ownSports = EspnLeagueMap.leaguesFor(sport = own, hints = emptyList()).mapTo(HashSet()) { it.sport }
            if (ownSports.isEmpty() || event.league.sport in ownSports) return@any false
            val sc = ScoreCard.from(copy) ?: return@any false
            val ownGames = events.filter { it.league.sport in ownSports }.map(NightlySeriesFormat::snapshot)
            ownGames.isNotEmpty() && matcher.match(sc, ownGames, nowMs) != null
        }
        return if (pooledOtherGame) SportCheck.CROSS_SPORT else SportCheck.MISFILED_TAG
    }

    /**
     * The step's merged cards the hub would judge (plan section 5's bounded input): Live now's, and Upcoming's with a start
     * before the end of ESPN's tomorrow (primaries; alternates ride along).
     */
    private fun cardsOf(step: NightlySeriesFormat.Step): List<SportsLiveItem> {
        val items = NightlySeriesFormat.items(step)
        val order = items.map { it.addonId }.distinct()
        val windowEnd = EspnDay.startMs(EspnDay.of(step.atMs).plusDays(2))
        return SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.LIVE_NOW, step.atMs, order) +
            SportsLiveItemBucketer.bucketTab(items, SportsLiveTab.UPCOMING, step.atMs, order)
                .filter { it.startMs != null && it.startMs < windowEnd }
    }

    private fun feedsOf(step: NightlySeriesFormat.Step, cards: List<SportsLiveItem>): Map<EspnLeague, SpineFeedCondition> =
        SpineBudget.leaguesOf(cards).associate { entry ->
            entry.league to SpineFeedCondition.valueOf(step.feeds[entry.league.path] ?: step.feedDefault)
        }

    /** Coarse buckets of a label, for the comparison and the metrics. */
    enum class Coarse { LIVE, CHECKING, PROBABLY_LIVE, NOT_STARTED, PRE, FINAL, ENDED, OFF, OTHER }

    fun coarse(label: Label): Coarse = when (label.status) {
        null -> Coarse.OTHER
        is TruthStatus.Confirmed.Live -> Coarse.LIVE
        is TruthStatus.Confirmed.Pre -> Coarse.PRE
        is TruthStatus.Confirmed.Final -> Coarse.FINAL
        is TruthStatus.Confirmed.Off -> Coarse.OFF
        is TruthStatus.Checking -> Coarse.CHECKING
        is TruthStatus.Probably.Live -> Coarse.PROBABLY_LIVE
        is TruthStatus.Probably.NotStarted -> Coarse.NOT_STARTED
        is TruthStatus.Probably.Ended -> Coarse.ENDED
    }

    /** Why a row went grey before it came back red: the hold ran out, ESPN was down, or anything else. */
    enum class Flap { HOLD_EXPIRED, SPINE_DOWN, OTHER }

    /**
     * Each comeback to confirmed live after a confirmed stretch, by the why of the last label before it: the hold sweep
     * reads [Flap.HOLD_EXPIRED] only (review L6).
     */
    fun flaps(sequence: List<Label>): List<Flap> {
        val out = ArrayList<Flap>()
        var seenLive = false
        var previous: Label? = null
        for (label in sequence) {
            val live = coarse(label) == Coarse.LIVE
            val before = previous
            if (live && before != null && coarse(before) != Coarse.LIVE && seenLive) {
                out += when (before.why) {
                    WhyCode.HOLD_EXPIRED -> Flap.HOLD_EXPIRED
                    WhyCode.SPINE_DOWN -> Flap.SPINE_DOWN
                    else -> Flap.OTHER
                }
            }
            if (live) seenLive = true
            previous = label
        }
        return out
    }

    /**
     * #499 graduation (probably live, then confirmed in place): from the row's first probably live to its first confirmed
     * live, only for a row never confirmed before; a comeback after a hold expiry is a flap, not a graduation. Null: none.
     */
    fun graduationMs(sequence: List<Pair<Long, Coarse>>): Long? {
        val firstLive = sequence.indexOfFirst { it.second == Coarse.LIVE }
        if (firstLive <= 0) return null
        val firstProbably = sequence.subList(0, firstLive).indexOfFirst { it.second == Coarse.PROBABLY_LIVE }
        if (firstProbably < 0) return null
        return sequence[firstLive].first - sequence[firstProbably].first
    }

    /** One probably-live step judged by ESPN (#505: "Probably live rows really upcoming or over"). */
    enum class Hindsight { UPCOMING, OVER, POSTPONED, RIGHT }

    /**
     * Judges a probably-live step at [stepMs] by the row's ESPN game: as the step's own boards list it ([now]: scheduled
     * with its start ahead is upcoming, final is over), else by its next listing ([later]: a start after the step means
     * it was upcoming; when a later final ended is not known, so that is never "over"). Postponed or cancelled (OFF that
     * will not resume), at the step or later, was never on: wrong too, counted apart. Null: no ESPN answer, not
     * judgeable (an uncovered or teamless row, a game never matched).
     */
    fun judge(stepMs: Long, now: NightlySeriesFormat.Event?, later: NightlySeriesFormat.Event?): Hindsight? {
        if (now != null) {
            return when {
                now.state == ScoreState.PRE && now.startMs != null && now.startMs > stepMs -> Hindsight.UPCOMING
                now.state == ScoreState.POST -> Hindsight.OVER
                now.state == ScoreState.OFF && !now.mayResume -> Hindsight.POSTPONED
                else -> Hindsight.RIGHT
            }
        }
        later ?: return null
        return when {
            later.state == ScoreState.OFF && !later.mayResume -> Hindsight.POSTPONED
            later.startMs != null && later.startMs > stepMs -> Hindsight.UPCOMING
            else -> Hindsight.RIGHT
        }
    }

    /** #376: each local day's headline step, the latest at or before 20:00 and not before 19:00 (indexes into [times]). */
    fun headlineSteps(times: List<Long>, zone: ZoneId): List<Int> {
        val byDay = LinkedHashMap<LocalDate, Int>()
        times.forEachIndexed { i, at ->
            val local = Instant.ofEpochMilli(at).atZone(zone)
            val time = local.toLocalTime()
            if (time >= HEADLINE_FROM && time <= HEADLINE_AT) byDay[local.toLocalDate()] = i
        }
        return byDay.values.toList()
    }

    /** The hold values a series [stepMs] apart can tell apart (at least one step) and those it cannot. */
    fun sweepSplit(stepMs: Long?, values: List<Long>): Pair<List<Long>, List<Long>> =
        if (stepMs == null) values to emptyList() else values.partition { it >= stepMs }

    const val NO_LEAGUE = "none"
    private const val PROFILE = 1
    private const val MIN_MS = 60_000L
    private const val NAMES_SHOWN = 20
    private val HEADLINE_AT: LocalTime = LocalTime.of(20, 0)
    private val HEADLINE_FROM: LocalTime = LocalTime.of(19, 0)
    private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val SHOWN_LIVE = setOf(Coarse.LIVE, Coarse.CHECKING, Coarse.PROBABLY_LIVE)

    /** The sweep: the hold around its default (the lab's Q3 answer picks the shipped value); only those a step can show. */
    val DEFAULT_SWEEP_MS = listOf(1L, 3L, 5L, 10L, 20L, 30L).map { it * MIN_MS }

    private fun duration(ms: Long): String = if (ms % MIN_MS == 0L) "${ms / MIN_MS} min" else "${ms / 1_000} s"

    private fun <K> MutableMap<K, Int>.bump(key: K) {
        this[key] = (this[key] ?: 0) + 1
    }

    /** Per row key, its labels in step order with their step index. */
    private fun sequences(run: Run): TreeMap<String, MutableList<Pair<Int, Label>>> {
        val out = TreeMap<String, MutableList<Pair<Int, Label>>>()
        run.labels.forEachIndexed { i, labels ->
            for ((key, label) in labels) out.getOrPut(key) { ArrayList() }.add(i to label)
        }
        return out
    }

    /**
     * #505 "red to grey while ESPN up": confirmed live, then Checking, Probably anything or Other streams. A game ending
     * (final), a postponement or ESPN's own schedule is an answer, not a demotion.
     */
    fun isDemotion(from: Coarse, to: Coarse): Boolean = from == Coarse.LIVE && to in GREY

    private val GREY = setOf(Coarse.CHECKING, Coarse.PROBABLY_LIVE, Coarse.NOT_STARTED, Coarse.ENDED, Coarse.OTHER)

    /** [isDemotion]s at a step where ESPN was not down (#505: 0 per hour per game), between a row's labelled steps. */
    private fun demotions(sequence: List<Pair<Int, Label>>, steps: List<NightlySeriesFormat.Step>): Int =
        sequence.zipWithNext().count { (a, b) ->
            isDemotion(coarse(a.second), coarse(b.second)) && steps[b.first].spine != "DOWN"
        }

    private fun names(keys: Collection<String>): String =
        if (keys.isEmpty()) "" else ": " + keys.take(NAMES_SHOWN).joinToString(", ") + if (keys.size > NAMES_SHOWN) ", ..." else ""

    /** The report: stable text for a fixed series (the golden file pins it). */
    fun report(
        series: NightlySeriesFormat.Series,
        config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT,
        sweepHoldMs: List<Long> = DEFAULT_SWEEP_MS
    ): String {
        val steps = series.steps
        val run = TruthModel(config).run(series)
        val seqs = sequences(run)
        val classicMatcher = ScoreMatcher({ series.zone })
        val classic = steps.map { NightlyClassic.labels(it, classicMatcher) }
        val out = StringBuilder()
        out.append("Nightly series replay, merged truth pass (SpineHold, SportsLiveTruth.compute): ${steps.size} steps, ")
        out.append("${seqs.size} rows, ${run.labels.sumOf { it.size }} row-steps\n")

        // M3: what this series can see.
        val gaps = steps.zipWithNext { a, b -> b.atMs - a.atMs }
        val minGap = gaps.minOrNull()
        if (minGap == null) {
            out.append("resolution: one step, nothing over time is measured\n")
        } else {
            val maxGap = gaps.maxOrNull() ?: minGap
            val apart = if (minGap == maxGap) duration(minGap) else "${duration(minGap)} to ${duration(maxGap)}"
            out.append("resolution: steps $apart apart; a hold, a flicker or a Checking moment shorter than a step is ")
            out.append("invisible here (flicker: the hub's log or a poll-rate series)\n")
        }

        // #376: the fixed 20:00 step is the headline.
        val heads = headlineSteps(steps.map { it.atMs }, series.zone)
        if (heads.isEmpty()) out.append("headline (#376): no step between 19:00 and 20:00 local\n")
        for (i in heads) {
            val local = Instant.ofEpochMilli(steps[i].atMs).atZone(series.zone)
            val c = run.labels[i].values.map(::coarse)
            val noTwo = run.labels[i].entries.count { (key, label) ->
                run.info[key]?.twoSided == false && !label.other && coarse(label) in SHOWN_LIVE
            }
            out.append("headline ${local.toLocalDate()} 20:00 ${series.zone.id} (step ${HH_MM.format(local)}): ")
            out.append("confirmed live ${c.count { it == Coarse.LIVE }}, probably live ${c.count { it == Coarse.PROBABLY_LIVE }}, ")
            out.append("checking ${c.count { it == Coarse.CHECKING }}, not started ${c.count { it == Coarse.NOT_STARTED }}, ")
            out.append("classic live ${classic[i].values.count { it == NightlyClassic.LIVE }}, no two teams $noTwo\n")
        }

        // #505 measure 1: red LIVE with a feed verdict (definition in the report line itself).
        val boards = steps.map { step -> step.events.associateBy { it.id } }
        val verdictAt = HashMap<String, Long>()
        var redTotal = 0
        var redNow = 0
        var redHeld = 0
        var redNone = 0
        val noVerdictState = TreeMap<String, Int>()
        val headRed = HashMap<Int, IntArray>()
        steps.indices.forEach { i ->
            val counts = IntArray(3)
            for ((key, label) in run.labels[i]) {
                if (coarse(label) != Coarse.LIVE) continue
                val id = label.eventId
                val strict = id != null && boards[i][id]?.state == ScoreState.IN
                val last = verdictAt[key]
                when {
                    strict -> counts[0]++
                    last != null && steps[i].atMs - last <= config.liveHoldMs -> counts[1]++
                    else -> {
                        counts[2]++
                        noVerdictState.bump(if (id == null) "no game matched" else boards[i][id]?.state?.name ?: "game left the board")
                    }
                }
                if (strict) verdictAt[key] = steps[i].atMs
            }
            redNow += counts[0]; redHeld += counts[1]; redNone += counts[2]
            redTotal += counts.sum()
            headRed[i] = counts
        }
        out.append("red LIVE with a feed verdict (#505): red = shown as confirmed live; verdict = ESPN's board of the same step lists ")
        out.append("its game in play, or did within the hold (${duration(config.liveHoldMs)}). ")
        out.append("row-steps red $redTotal: ESPN in play now $redNow, kept by the hold $redHeld, no verdict $redNone; ")
        out.append("with a verdict ${if (redTotal == 0) 100 else (redNow + redHeld) * 100 / redTotal}%")
        if (redNone > 0) out.append(" (no verdict, ESPN's state at that step: ${noVerdictState.entries.joinToString(", ") { "${it.key} ${it.value}" }})")
        out.append("\n")
        for (i in heads) {
            val c = headRed.getValue(i)
            out.append("headline red LIVE (${HH_MM.format(Instant.ofEpochMilli(steps[i].atMs).atZone(series.zone))}): red ${c.sum()}, ")
            out.append("ESPN in play ${c[0]}, held ${c[1]}, no verdict ${c[2]}\n")
        }

        // H2 (2): ESPN-first against the classic projection, both from this branch's code.
        var classicLive = 0
        var notJudged = 0
        var liveNotClassic = 0
        val under = EnumMap<Coarse, Int>(Coarse::class.java)
        steps.indices.forEach { i ->
            for ((key, label) in classic[i]) {
                val truth = run.labels[i][key]
                if (label == NightlyClassic.LIVE) {
                    classicLive++
                    if (truth == null) notJudged++ else under.bump(coarse(truth))
                }
                if (truth != null && coarse(truth) == Coarse.LIVE && label != NightlyClassic.LIVE) liveNotClassic++
            }
        }
        fun u(vararg c: Coarse) = c.sumOf { under[it] ?: 0 }
        out.append("ESPN-first vs classic (both on this branch): classic live $classicLive -> confirmed live ${u(Coarse.LIVE)}, ")
        out.append("checking ${u(Coarse.CHECKING)}, probably live ${u(Coarse.PROBABLY_LIVE)}, ")
        out.append("not started ${u(Coarse.NOT_STARTED, Coarse.PRE)}, ended or final ${u(Coarse.FINAL, Coarse.ENDED, Coarse.OFF)}, ")
        out.append("other streams ${u(Coarse.OTHER)}, not judged $notJudged | confirmed live but not classic live $liveNotClassic\n")
        // H2 (1): the classic regression guard runs live.28's own code, so it is a script of its own.
        out.append("classic parity (live.28 vs branch): not in this report, tools/nightly/parity-classic.sh writes parity-classic.txt\n")

        // #505: Probably share by league (probably live of shown live, confirmed or probably).
        val share = TreeMap<String, IntArray>()
        for ((key, seq) in seqs) {
            val league = run.info[key]?.league ?: NO_LEAGUE
            for ((_, label) in seq) {
                val c = coarse(label)
                if (c != Coarse.LIVE && c != Coarse.PROBABLY_LIVE) continue
                val counts = share.getOrPut(league) { IntArray(2) }
                counts[1]++
                if (c == Coarse.PROBABLY_LIVE) counts[0]++
            }
        }
        val leagues = share.entries.sortedWith(compareBy({ it.key == NO_LEAGUE }, { it.key }))
        out.append("probably live share by league: ")
        out.append(if (leagues.isEmpty()) "nothing shown live" else leagues.joinToString(", ") { "${it.key} ${it.value[0]}/${it.value[1]}" })
        out.append('\n')

        // #376 / #505: rows without two teams, apart.
        val noTwoRows = HashSet<String>()
        var noTwoSteps = 0
        var noTwoOther = 0
        for ((key, seq) in seqs) {
            if (run.info[key]?.twoSided != false) continue
            for ((_, label) in seq) {
                if (label.other) {
                    noTwoOther++
                } else if (coarse(label) in SHOWN_LIVE) {
                    noTwoSteps++
                    noTwoRows += key
                }
            }
        }
        out.append("no two teams (#376): ${noTwoRows.size} rows ($noTwoSteps row-steps) shown live in game lists, ")
        out.append("$noTwoOther row-steps in Other streams\n")

        val noMatch = seqs.filterValues { seq -> seq.any { it.second.why == WhyCode.COVERED_NO_MATCH } }
        val noMatchSteps = seqs.values.sumOf { seq -> seq.count { it.second.why == WhyCode.COVERED_NO_MATCH } }
        out.append("covered no-match: ${noMatch.size} rows ($noMatchSteps row-steps)${names(noMatch.keys)}\n")
        val dropped = seqs.filterValues { seq -> seq.any { it.second.other } }
        out.append("closed-world drops (Other streams): ${dropped.size} rows${names(dropped.keys)}\n")
        out.append("attaches (#505 A5, A6): teamless ${run.teamlessAttached.size} rows${names(run.teamlessAttached)}, ")
        out.append("cross-sport ${run.crossSportAttached.size} rows${names(run.crossSportAttached)}, of ${run.attachedRows} rows attached; ")
        out.append("misfiled sport tag (#988, right game, an addon's wrong sport word; not a failure) ${run.misfiledTagAttached.size} rows${names(run.misfiledTagAttached)}; ")
        out.append("the replay attaches two-team cards on their own routed feeds only, so a teamless attach by event name is not replayed\n")

        var flapRows = 0
        var demoted = 0
        val causes = EnumMap<Flap, Int>(Flap::class.java)
        for (seq in seqs.values) {
            val comebacks = flaps(seq.map { it.second })
            if (comebacks.isNotEmpty()) flapRows++
            comebacks.forEach { causes.bump(it) }
            demoted += demotions(seq, steps)
        }
        out.append("flaps: $flapRows rows, ${causes.values.sum()} re-ups (after hold expiry ${causes[Flap.HOLD_EXPIRED] ?: 0}, ")
        out.append("after ESPN down ${causes[Flap.SPINE_DOWN] ?: 0}, other ${causes[Flap.OTHER] ?: 0}); ")
        out.append("red to grey while ESPN up: $demoted (at this resolution)\n")

        val grads = seqs.values.mapNotNull { seq -> graduationMs(seq.map { steps[it.first].atMs to coarse(it.second) }) }
        val avg = if (grads.isEmpty()) 0L else grads.sum() / grads.size / MIN_MS
        val max = (grads.maxOrNull() ?: 0L) / MIN_MS
        out.append("graduation: ${grads.size} rows went from probably live to confirmed live (never confirmed before), ")
        out.append("avg $avg min, max $max min\n")

        // #505: probably-live rows really upcoming or over, judged at the step they were shown (review N2).
        val eventsByStep = steps.map { step -> step.events.associateBy { it.id } }
        var shownProbably = 0
        var upcoming = 0
        var over = 0
        var postponed = 0
        var right = 0
        var unjudged = 0
        for (seq in seqs.values) {
            val probable = seq.filter { coarse(it.second) == Coarse.PROBABLY_LIVE }
            if (probable.isEmpty()) continue
            shownProbably++
            val eventId = seq.lastOrNull { it.second.eventId != null }?.second?.eventId
            val verdicts = probable.map { (i, _) ->
                eventId?.let { id ->
                    judge(steps[i].atMs, eventsByStep[i][id], (i + 1 until steps.size).firstNotNullOfOrNull { eventsByStep[it][id] })
                }
            }
            when {
                Hindsight.UPCOMING in verdicts -> upcoming++
                Hindsight.OVER in verdicts -> over++
                Hindsight.POSTPONED in verdicts -> postponed++
                verdicts.all { it == null } -> unjudged++
                else -> right++
            }
        }
        val wrong = upcoming + over + postponed
        val judged = wrong + right
        out.append("hindsight (probably live really upcoming or over): $shownProbably rows shown probably live, judged $judged ")
        out.append("(an ESPN game known): upcoming $upcoming, over $over, postponed $postponed, right $right; ")
        out.append("wrong $wrong of $judged (${if (judged == 0) 0 else wrong * 100 / judged}%); not judgeable $unjudged\n")

        val why = EnumMap<WhyCode, Int>(WhyCode::class.java)
        for (labels in run.labels) for (label in labels.values) label.why?.let { why.bump(it) }
        out.append("why codes:\n")
        for (code in WhyCode.values()) why[code]?.let { out.append("  ${code.name} $it\n") }

        val (measured, skipped) = sweepSplit(minGap, sweepHoldMs)
        out.append("config sweep (liveHoldMs, default ${duration(config.liveHoldMs)}")
        if (skipped.isNotEmpty()) out.append("; under the step, not measurable: ${skipped.joinToString(", ") { duration(it) }}")
        out.append("):\n")
        for (hold in measured) {
            val swept = TruthModel(config.copy(liveHoldMs = hold)).run(series)
            val sweptSeqs = sequences(swept)
            val confirmed = swept.labels.sumOf { labels -> labels.values.count { coarse(it) == Coarse.LIVE } }
            val comebacks = sweptSeqs.values.flatMap { seq -> flaps(seq.map { it.second }) }
            val down = sweptSeqs.values.sumOf { seq -> demotions(seq, steps) }
            out.append("  ${duration(hold)}: confirmed live $confirmed, re-ups ${comebacks.size} ")
            out.append("(after hold expiry ${comebacks.count { it == Flap.HOLD_EXPIRED }}), red to grey while ESPN up $down\n")
        }
        return out.toString()
    }
}
