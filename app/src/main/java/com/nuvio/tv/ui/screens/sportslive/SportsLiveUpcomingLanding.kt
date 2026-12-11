package com.nuvio.tv.ui.screens.sportslive

import com.nuvio.tv.core.sportslive.scores.GamesToWatch
import java.time.LocalDate

/*
 * Upcoming's first landing (#607, #608): Upcoming builds once, shows once, and never re-sorts during a visit.
 *
 * The view model ([SportsLiveViewModel]) keys every Upcoming board with its visit (a tab or chip chosen, a manual
 * refresh, a profile or setting change). A cold open (no recent board of a real build kept, Scores on) holds its first
 * board until it is ready ([upcomingReady]) or HOLD_MS after the open; once a board of a visit is shown, every later
 * board of that visit is laid out as it ([upcomingKeptOn]): rows update in place, order never changes.
 */

/** The longest a cold open of Upcoming waits for its Today to be answered (#608; NN/g: past 1 s a wait is felt). */
internal const val UPCOMING_HOLD_MS = 1_500L

/** How old a kept Upcoming board may be to show at once on a warm open (#608: the 10-minute refresh). */
internal const val UPCOMING_KEPT_MAX_AGE_MS = 10 * 60_000L

/**
 * Ready to show on a cold open (#608): its Today games all answered by the score feeds, each matched ([matched], card
 * keys of the scores it read) or confirmed absent ([unmatched]), or its first day's Games to watch already full.
 */
internal fun upcomingReady(board: SportsLiveBoard, matched: Set<String>, unmatched: Set<String>): Boolean {
    val agenda = board.agenda ?: return true
    val first = agenda.slots.firstOrNull()
    if (first != null && first.picks && first.count >= GamesToWatch.MAX) return true
    return agenda.games.all { game ->
        val key = game.row.item.streamKey
        game.pick || agenda.days[game.day].kind != AgendaDayKind.TODAY || key in matched || key in unmatched
    }
}

/**
 * Upcoming's [fresh] board laid out as [shown], the board first shown this visit (#608): see [SportsLiveAgenda.keptOn].
 * [shown] itself when nothing the list draws changed.
 */
internal fun upcomingKeptOn(fresh: SportsLiveBoard, shown: SportsLiveBoard): SportsLiveBoard {
    val freshAgenda = fresh.agenda ?: return fresh
    val shownAgenda = shown.agenda ?: return fresh
    val kept = freshAgenda.keptOn(shownAgenda)
    if (kept == shownAgenda) return shown
    return fresh.copy(items = kept.items, agenda = kept)
}

/**
 * This (fresh) Agenda laid out as [shown] (#608): each game shown that is still listed keeps its day, time slot and that
 * slot's time (fact-check (a): never an 8 PM card under a 7 PM header), with its fresh row; a game no longer listed is
 * dropped where it was, and an empty slot or day with it. A day's Games to watch stay as shown, less any game no longer
 * big or whose time-slot row is not in that day. A day not shown with games (a day sorted later, a pending day) is laid
 * out as built. A new game of a day already shown waits for the next visit.
 */
internal fun SportsLiveAgenda.keptOn(shown: SportsLiveAgenda): SportsLiveAgenda {
    fun keyOf(game: AgendaGame): String = game.row.item.streamKey
    val rowOf = HashMap<String, ScoreboardRow>(games.size * 2)
    games.forEach { rowOf.putIfAbsent(keyOf(it), it.row) }
    val shownGames = shown.games.groupBy { shown.days[it.day].date }
    val freshGames = games.groupBy { days[it.day].date }
    // The games shown in a time slot that are still listed stay where they were shown, whatever their day now.
    val placed = shown.games.asSequence().filter { !it.pick }.map(::keyOf).filter { it in rowOf }.toHashSet()

    // Every day of either, by date (Any time last); a day of both as the fresh one names it (Tomorrow became Today).
    val dayOf = LinkedHashMap<LocalDate?, AgendaDay>()
    shown.days.forEach { if (it.date in shownGames) dayOf[it.date] = it }
    days.forEach { dayOf[it.date] = it }
    val order = dayOf.values.sortedWith(compareBy<AgendaDay> { it.date == null }.thenBy { it.date })

    val outDays = ArrayList<AgendaDay>()
    val outSlots = ArrayList<AgendaSlot>()
    val outGames = ArrayList<AgendaGame>()
    fun slot(startMs: Long?, picks: Boolean, rows: List<ScoreboardRow>) {
        if (rows.isEmpty()) return
        outSlots += AgendaSlot(outDays.lastIndex, startMs, rows.size, picks)
        rows.forEach { outGames += AgendaGame(it, outDays.lastIndex, outSlots.lastIndex, pick = picks) }
    }
    order.forEach { day ->
        val wasShown = shownGames[day.date].orEmpty()
        val timed = wasShown.filter { !it.pick && keyOf(it) in placed }.groupBy { it.slot }
            .map { (index, inSlot) -> shown.slots[index].startMs to inSlot.map { rowOf.getValue(keyOf(it)) } }
        if (timed.isNotEmpty()) {
            outDays += day.copy(pending = false)
            val dayKeys = timed.flatMap { it.second }.mapTo(HashSet()) { it.item.streamKey }
            val picks = wasShown.filter { it.pick && keyOf(it) in dayKeys }.mapNotNull { pick -> rowOf[keyOf(pick)]?.takeIf { it.bigGame != null } }
            slot(null, true, picks)
            timed.forEach { (start, rows) -> slot(start, false, rows) }
            return@forEach
        }
        // Laid out as built, without the games kept in a day shown; an emptied day goes, a pending one stays.
        val built = freshGames[day.date].orEmpty().filter { keyOf(it) !in placed }
        if (built.isEmpty() && !day.pending) return@forEach
        outDays += day
        built.groupBy { it.slot }.forEach { (index, inSlot) -> slot(slots[index].startMs, slots[index].picks, inSlot.map { it.row }) }
    }
    return SportsLiveAgenda(outDays, outSlots, outGames)
}
