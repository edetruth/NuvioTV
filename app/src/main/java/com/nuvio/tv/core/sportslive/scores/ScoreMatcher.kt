package com.nuvio.tv.core.sportslive.scores

import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.sportslive.Memo
import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.core.sportslive.SportsLiveSquad
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.core.sportslive.TeamPair
import com.nuvio.tv.core.sportslive.truth.SportsLiveTruthConfig
import com.nuvio.tv.domain.model.SportsLiveItem
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** What the matcher needs from a card: a stable [key], its two sides and its start. */
data class ScoreCard(
    val key: String,
    val teams: TeamPair,
    val startMs: Long?,
    /** False when [startMs] is a bare date (midnight UTC), which is matched by day, not ±3 h. */
    val hasTimeOfDay: Boolean,
    /**
     * #683 item 2, #720: the squad the card's own texts name (its own sport and genres, any merged copy's:
     * "Frauen-Bundesliga" → "w", "Mundial Sub-17" → "u17"; [SportsLiveSquad.ofItem]), standing in for a side that
     * carries no marker of its own. Never its catalog's. Null: they say none.
     */
    val qualifier: String? = null,
    /**
     * #720: the squad the card's catalog names ([SportsLiveSquad.ofCatalog]: "WSL", never "EPL & WSL") and the squad words
     * its titles carry where no side keeps them ([SportsLiveSquad.ofTitles]: "WSL - Arsenal vs Chelsea", "UEFA Youth League -
     * Barcelona vs Benfica"; #748: never a side's own "U21"). It only vetoes: a side whose own squad lacks it takes no game but one on a
     * feed of that squad (a women's feed), and it never stands in for the side's squad. Null: none.
     */
    val listingVeto: String? = null,
    /**
     * #719: the card's own texts name its sport: some copy's own sport ([SportsLiveTeams.knownSport]; never its catalog's
     * name, never one the lists inferred, [SportsLiveItem.sportInferred]) or its title or genres name a competition.
     * False: the sport is unknown or only inferred, and the card takes a game only within [ScoreMatcher.TIE_BREAK_MS] of
     * its start (never the ±14 h time-off match); a later game is a start hint only ([ScoreMatcher.laterMeeting]).
     */
    val sportStated: Boolean = true,
    /**
     * #719 (review B3): no copy states the sport and the lists inferred one ([SportsLiveItem.sportInferred]): such a card
     * can't be held to ±45 min when it has no time of day of its own, so an undated or date-only one takes no game.
     */
    val sportInferred: Boolean = false,
    /**
     * #1174: the ESPN sports ([EspnLeague.sport]) the card's own texts state ([statedSports]); null when they state none.
     * The matcher never gives the card a game of another sport ([ScoreMatcher] veto). Read from the item on every
     * [from], never kept apart.
     */
    val sports: Set<String>? = null
) {
    companion object {
        /**
         * The card for [item], or null when it is not a game. A channel is a game only when
         * [SportsLiveTeams.parseBracketed] finds one in its name; its other teams are never used.
         */
        fun from(item: SportsLiveItem): ScoreCard? {
            val teams = if (item.isChannel) {
                SportsLiveTeams.parseBracketed(item.meta.name)
            } else {
                item.teams ?: SportsLiveTeams.parse(item.meta.name)
            } ?: return null
            return ScoreCard(
                item.streamKey, teams, item.startMs, item.startHasTimeOfDay,
                qualifier = SportsLiveSquad.ofItem(item, EspnLeagueMap::namesCompetition),
                listingVeto = SportsLiveSquad.union(SportsLiveSquad.ofCatalog(item), SportsLiveSquad.ofTitles(item)),
                sportStated = statesSport(item),
                sportInferred = !statesSport(item) && (listOf(item) + item.alternates).any { it.sportInferred },
                sports = statedSports(item)
            )
        }

        /**
         * #1174 (after NuvioPlusIPTV's "names another sport" veto): the ESPN sports [item]'s own texts state, over it and
         * its merged copies (union; a mixed card keeps every sport one copy states). Read: a copy's sport word and genres
         * (not a copy whose sport the lists inferred, as [statesOwnSport]), its title, description and catalog name, each
         * only when it names ONE sport ([SportsLiveSportKind.single]: "Live Sports (Soccer, Tennis)" states none). A bare
         * "Football" is soccer or American football ([SportsLiveSportKind.saysBareFootball], #206). A sport with no kind
         * here ([SportsLiveSportKind.namesOtherSport] in a sport word, genre or catalog name; [NO_FEED_SPORT] anywhere, unless the text lists several sports of a kind, #1201)
         * states that sport, so no team-sport game fits. #1091/#1167: a copy's inferred sport counts too when every
         * stated one may be overruled ([SportsLiveSportInference.MOVABLE_FROM]: soccer). Null: none stated.
         */
        fun statedSports(item: SportsLiveItem): Set<String>? {
            val copies = listOf(item) + item.alternates
            val kinds = LinkedHashSet<SportsLiveSportKind>()
            val others = LinkedHashSet<String>()
            var bareFootball = false
            for (copy in copies) {
                val own = if (copy.sportInferred) emptyList() else listOfNotNull(copy.sport) + copy.meta.genres
                // A title or description may name a club ("Athletics"), so only the no-feed words count there.
                val texts = (own + copy.catalogName).map { it to true } + listOfNotNull(copy.meta.name, copy.meta.description).map { it to false }
                for ((text, wide) in texts) {
                    val folded = text.lowercase()
                    // A no-feed league word stands alone ("Gaelic Football" is no soccer); a plain other-sport word only when
                    // the text names no sport of a kind too ("Football & Handball", "Handball Bundesliga" state nothing).
                    if (NO_FEED_SPORT.containsMatchIn(folded)) {
                        // #1201: a list of several sports ("Live Sports (Soccer, AFL, Tennis)") states none; beside one sport of a
                        // kind ("Gaelic Football", "Esports Football", "NFL, Esports") it still states the no-feed one.
                        val rest = folded.replace(NO_FEED_SPORT, " ")
                        if (SportsLiveSportKind.of(rest) == null || SportsLiveSportKind.single(rest) != null) others += OTHER_SPORT
                        continue
                    }
                    if (wide && SportsLiveSportKind.namesOtherSport(text)) {
                        if (SportsLiveSportKind.of(text) == null) others += if ("volley" in folded) "volleyball" else OTHER_SPORT
                        continue
                    }
                    kinds += SportsLiveSportKind.single(text) ?: continue
                    if (SportsLiveSportKind.saysBareFootball(text)) bareFootball = true
                }
            }
            if (kinds.isEmpty() && others.isEmpty()) return null
            if (others.isEmpty() && kinds.all { it in SportsLiveSportInference.MOVABLE_FROM }) {
                copies.filter { it.sportInferred }.mapNotNullTo(kinds) { SportsLiveSportKind.single(it.sport) }
            }
            if (bareFootball) kinds += SportsLiveSportKind.FOOTBALL
            return others + kinds.map(::espnSport)
        }

        /** The ESPN sport id a [SportsLiveSportKind] is filed under; a sport with no ESPN team feed keeps its own name. */
        private fun espnSport(kind: SportsLiveSportKind): String = when (kind) {
            SportsLiveSportKind.MOTORSPORT -> "racing"
            else -> kind.name.lowercase()
        }

        private const val OTHER_SPORT = "other"

        /**
         * Sports with no [SportsLiveSportKind] and no ESPN team feed, from NuvioPlusIPTV's sport word table (SportsMatcher
         * SPORT_NAMES, GPL-3.0, credit: homelessbrian/NuvioPlusIPTV): Aussie rules ("Lions vs Eagles" is Brisbane vs West
         * Coast), Gaelic games, handball competitions, esports, horse racing.
         */
        private val NO_FEED_SPORT = Regex(
            """aussie rules|australian football|\baflw?\b|gaelic|hurling|camogie|\bgaa\b|\behf\b|starligue|esports|horse racing"""
        )

        /** See [sportStated]: any copy [statesOwnSport]. */
        fun statesSport(item: SportsLiveItem): Boolean = (listOf(item) + item.alternates).any(::statesOwnSport)

        /**
         * True when [copy]'s own fields name its sport: its sport word names one ([namesSport]: not a decorated generic
         * word such as "Other Sports" with a symbol, not "PPV", not its catalog's name; review B2) or its title or genres
         * name a competition. A sport the lists inferred ([SportsLiveItem.sportInferred]) is not its own, nor are the
         * genres such a copy may have been given; the lists mark a copy inferred only when this is false for it (review
         * B1), so a stated sport is never lost to inference.
         */
        fun statesOwnSport(copy: SportsLiveItem): Boolean {
            val sport = if (copy.sportInferred) null else SportsLiveTeams.knownSport(copy)?.takeIf(::namesSport)
            val genres = if (copy.sportInferred) emptyList() else copy.meta.genres
            return sport != null || EspnLeagueMap.leaguesFor(sport = null, hints = listOf(copy.meta.name) + genres).isNotEmpty()
        }

        /** True when [word] names a sport: a sport kind, a sport no feed covers ("Handball"), or one that routes to a feed. */
        private fun namesSport(word: String): Boolean {
            val label = SportsLiveDisplayText.label(word) ?: word
            if (SportsLiveTeams.isGenericSport(label)) return false
            return SportsLiveSportKind.of(word) != null || SportsLiveSportKind.namesOtherSport(word) ||
                EspnLeagueMap.leaguesFor(sport = word, hints = emptyList()).isNotEmpty()
        }
    }
}


/**
 * Finds the score-feed event for a card. Precision over recall (a wrong score is worse than none):
 * - **Both** sides must match distinct competitors, in either order. A side matches STRONG (3) by
 *   equality with the competitor's abbreviation, displayName, shortDisplayName, name or location+name
 *   (normalised, diacritics stripped, folded through [SportsLiveTeams.canonicalise]; the abbreviation
 *   is only lowercased), or WEAK (2) by equality with its location alone or by the
 *   [SportsLiveTeams.matches] suffix rule ("Raiders" ↔ "Las Vegas Raiders"; on a college feed only by the team's nickname,
 *   #1298: "Southeastern Louisiana" is not "Louisiana"). The total must be at least
 *   5, so one side must match STRONG. A card side's "Sport: League:" heading is no part of its name, and a full name
 *   with one stray inner word ("Minnesota Lynx Timberwolves") still matches STRONG (nightly 2026-11-23).
 * - A women's, youth or reserve qualifier ([SportsLiveSquad]: "(W)", "Frauen", "U21", "Sub-17", "II", "Jong"...) must be
 *   identical: the card's (its side's own, else its listing's competition) against the competitor's names or, when they
 *   carry none, the event's league slug (`eng.w.1`, `fifa.friendly_u21`) or competition name ("Frauen-Bundesliga").
 *   #720, #707: a squad only the card's catalog or title names, or a squad word its side carries where it is no marker
 *   ("WSL Coventry", "WSL - Arsenal vs Chelsea"), only vetoes: that side takes no game of another squad, and the word
 *   never selects one (a women's feed, whose every game is women's, still fits it).
 * - Time: within ±3 h of a timed card's start (#719: ±45 min, [TIE_BREAK_MS], and no ±14 h match for a card whose sport
 *   is not stated, [ScoreCard.sportStated]); with no game there at all, the pair's one meeting within ±14 h when
 *   both sides match STRONG and the pair meets no other time within ±38 h (#181, a timezone slip). A card with a
 *   bare date is matched on that day first, ranked by distance from mid-day, and on the day before only when that
 *   day has no match, in the device time zone.
 * - A card with no start (chiefly a channel's "[A vs B]") is matched on ESPN's days, US Eastern: today
 *   and yesterday, whatever the device's zone. One meeting of the pair is the match; when there are
 *   more (a series, a home-and-home, a back-to-back), only the one live game, or else the one
 *   scheduled for today, or else today's lone final, is, so yesterday's final never lands on
 *   tonight's card. See [undated].
 * - Best score wins; two different events tied for the best score give no match (ambiguous), unless exactly one of
 *   them is named by the card's own full names (live.29 step 3: "Indiana" is the Hoosiers' own name) or, for a timed
 *   card, one of two leagues' games starts by the card's start (#163). [SportsLiveTruthConfig.marginMin] widens "tied"
 *   to "within that many points" (1, the default: only an exact tie).
 * - The thresholds (window, points, totals, tie-break) come from [config]; its defaults are the constants below.
 * A dated card's match is cached per card per day, so a later poll finds the event by id. A miss
 * returns null and is not cached, so the next refresh retries.
 */
class ScoreMatcher(
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /**
     * The least total for a match: [MIN_TOTAL] (one side STRONG) for cards; [BOTH_STRONG] for stricter uses. These two
     * named levels read [config] (live.29 step 3); any other total is used as given.
     */
    minScore: Int = MIN_TOTAL,
    /** False: a bare-date or undated card is matched on its own day only, never the day before. */
    private val previousDayFallback: Boolean = true,
    /** live.29 step 3: the matcher's thresholds; every default is today's constant, the feed lab tunes them. */
    private val config: SportsLiveTruthConfig = SportsLiveTruthConfig.DEFAULT
) {

    private val minTotal: Int = when (minScore) {
        MIN_TOTAL -> config.matcherMinScore
        BOTH_STRONG -> config.matcherBothStrong
        else -> minScore
    }
    private val bothStrong: Int = config.matcherBothStrong
    private val windowMs: Long = config.matcherWindowMs
    private val tieBreakMs: Long = config.matcherTieBreakMs
    private val marginMin: Int = config.marginMin.coerceAtLeast(1)

    /** A side's points for its match level ([STRONG], [WEAK], none), as [config] weighs them. */
    private fun points(level: Int): Int = when (level) {
        STRONG -> config.matcherStrong
        WEAK -> config.matcherWeak
        else -> 0
    }

    // [teams], [startMs]: the card's sides and start when it was matched (#682: a listing id an add-on reuses for another game,
    // both teams other at another start, is another card). [squad], [veto], [stated], [sports]: the card's squad, veto, stated sport
    // and the sports its texts state when it was matched (#720, #719, #1201).
    private data class Cached(
        val day: LocalDate, val eventId: String, val teams: TeamPair, val startMs: Long?, val squad: String?, val veto: String?,
        val stated: Boolean, val sports: Set<String>?
    ) {
        fun sameListing(card: ScoreCard): Boolean =
            startMs == card.startMs || teams.home == card.teams.home || teams.away == card.teams.away

        // #720, #719, #1201: only while the card's squad, veto and stated sports are the ones it was matched with (a copy merged in or a sport inferred later may change them).
        fun sameSquad(card: ScoreCard): Boolean =
            squad == card.qualifier && veto == card.listingVeto && stated == card.sportStated && sports == card.sports
    }

    private val cache = ConcurrentHashMap<String, Cached>()

    /** [card]'s game among [events] (see the class), never one of a sport its texts rule out ([allows], #1174). */
    fun match(card: ScoreCard, events: List<ScoreSnapshot>, nowMs: Long): ScoreSnapshot? =
        pick(card, events, nowMs)?.takeIf { allows(card, it) }

    /**
     * #1174: [event] is of a sport [card]'s own texts allow ([ScoreCard.sports]; none stated: any). Applied to the pick of
     * every path that gives a score, a state or a start, never before it: a refused game is no game, and the veto never
     * makes another one win (two sports' games tied still give none). Reads that only refuse or keep a card listed
     * ([meets], [meetsInSeveralSports], [touches], [soleOn]'s second meeting) read every sport.
     */
    private fun allows(card: ScoreCard, event: ScoreSnapshot): Boolean =
        !statedSportVetoOn || card.sports?.contains(event.league.sport) != false

    private fun pick(card: ScoreCard, events: List<ScoreSnapshot>, nowMs: Long): ScoreSnapshot? {
        val zoneId = zone()
        val start = card.startMs
        val timed = start != null && card.hasTimeOfDay
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        // #719 review B3: a card whose sport is only inferred and that has no time of day can't be held to ±45 min.
        if (card.sportInferred && !timed) return null
        // No start: never cached, so a later poll that brings today's meeting replaces yesterday's.
        if (start == null) return undated(home, away, events, Instant.ofEpochMilli(nowMs).atZone(EASTERN).toLocalDate())
        val day = when {
            timed -> Instant.ofEpochMilli(start).atZone(zoneId).toLocalDate()
            // A bare date is midnight UTC of that date.
            else -> Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).toLocalDate()
        }
        // #682: an add-on may reuse a listing's id for another game the same day (feed lab 2026-11-30: both teams other, at
        // another start), and that game must never keep the first one's score. A listing renamed at kick-off keeps its start
        // ("Crewe Alexandra vs Grimsby Town" to "Crewe vs Grimsby") or one side's name ("Tampines Rovers" to "Tampines" while
        // its "LIVE" clock moves): either keeps the match.
        cache[card.key]?.takeIf { it.day == day && it.sameListing(card) && it.sameSquad(card) }?.let { cached ->
            events.firstOrNull { it.eventId == cached.eventId }?.let { return it.takeUnless { refused(home, away, it, events) || twinNear(card, it, events) } }
        }
        // The day before is tried only when the day has no candidate at all, not when it is ambiguous.
        val pick = if (timed) {
            // #719: a card whose sport is unknown or only inferred: ESPN's game near its start only, never hours away.
            val window = if (card.sportStated) windowMs else tieBreakMs
            best(home, away, events, (start - window)..(start + window), reference = start, byStart = true)
                ?: if (card.sportStated) offsetPick(home, away, events, start) else null
        } else {
            bestOnDay(home, away, events, day, zoneId)
                ?: if (previousDayFallback) bestOnDay(home, away, events, day.minusDays(1), zoneId) else null
        }
        val best = pick?.event?.takeUnless { refused(home, away, it, events) || twinNear(card, it, events) }
        if (best == null) {
            if (BuildConfig.IS_DEBUG_BUILD) Log.d(TAG, "no match: ${card.teams.home} / ${card.teams.away}")
            return null
        }
        // #1201: a pick the veto refuses is no match, so it is not cached either (a game of the stated sport may answer later).
        if (!allows(card, best)) return best
        if (cache.size >= MAX_CACHED) cache.clear()
        cache[card.key] = Cached(day, best.eventId, card.teams, card.startMs, card.qualifier, card.listingVeto, card.sportStated, card.sports)
        return best
    }

    /**
     * A card with no start, on ESPN's (US Eastern) [today] and, with [previousDayFallback], yesterday:
     * the pair's only meeting there; with more than one, the one live, else the one scheduled for
     * [today], else the one final of [today] (an NBA back-to-back: tonight's game over, last night's
     * final never lands on the card, I6); anything else (two live, two scheduled, finals of
     * yesterday only, two today) gives none.
     */
    private fun undated(home: Side, away: Side, events: List<ScoreSnapshot>, today: LocalDate): ScoreSnapshot? {
        val first = if (previousDayFallback) today.minusDays(1) else today
        val from = first.atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val until = today.plusDays(1).atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val candidates = events
            .filter { event -> event.startMs != null && event.startMs in from until until && score(home, away, event) != null }
            .distinctBy { it.eventId }
        if (candidates.size <= 1) return candidates.firstOrNull()?.takeUnless { refused(home, away, it, events) }
        val live = candidates.filter { it.state == ScoreState.IN }
        val pick = if (live.isNotEmpty()) {
            live.singleOrNull()
        } else {
            val onToday = candidates.filter { Instant.ofEpochMilli(it.startMs!!).atZone(EASTERN).toLocalDate() == today }
            onToday.singleOrNull { it.state == ScoreState.PRE }
                ?: onToday.singleOrNull()?.takeIf { it.state == ScoreState.POST }
        }
        if (pick == null && BuildConfig.IS_DEBUG_BUILD) Log.d(TAG, "ambiguous: ${candidates.size} meetings for ${home.base} / ${away.base}")
        return pick?.takeUnless { refused(home, away, it, events) }
    }

    /**
     * A timed card whose addon clock is hours off ESPN's (#181: a timezone slip, ~6 h), tried only when ±3 h has no
     * candidate at all (never when it is ambiguous): the pair's one meeting within [OFFSET_WINDOW_MS] of the card's
     * start, both sides matched STRONG ([BOTH_STRONG]), and no other meeting of the pair within [UNIQUE_WINDOW_MS]
     * (a back-to-back or a series is never paired across days). A women's-feed game never takes a card that names no
     * women's side (the namesake rule; a youth or women's slug already fails the qualifier check). Teams over time.
     */
    private fun offsetPick(home: Side, away: Side, events: List<ScoreSnapshot>, start: Long): Pick? {
        val meetings = events
            .filter { event -> event.startMs != null && abs(event.startMs - start) <= UNIQUE_WINDOW_MS && score(home, away, event) != null }
            .distinctBy { it.eventId }
        val only = meetings.singleOrNull() ?: return null
        if (abs(only.startMs!! - start) > OFFSET_WINDOW_MS) return null
        if (isWomenFeed(only) && !saysWomen(home) && !saysWomen(away)) return null
        if ((score(home, away, only) ?: 0) < bothStrong) return null
        if (BuildConfig.IS_DEBUG_BUILD) Log.d(TAG, "time-off match: ${home.base} / ${away.base}")
        return Pick(only)
    }

    /**
     * True when [card]'s two sides meet in any of [events], whatever its time (live.23: a men's league feed that has the
     * pairing today keeps the card off its women's counterpart).
     */
    fun meets(card: ScoreCard, events: List<ScoreSnapshot>): Boolean {
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        return events.any { score(home, away, it) != null }
    }

    /**
     * live.29 step 3 (#493): true when [card]'s two sides meet in games of two or more sports within the matcher's window
     * of its timed start (Real Madrid's football and basketball the same evening). A card that names no sport then takes
     * neither game: a wrong sport's score is worse than none. False for a card with no time of day.
     */
    fun meetsInSeveralSports(card: ScoreCard, events: List<ScoreSnapshot>): Boolean {
        val start = card.startMs?.takeIf { card.hasTimeOfDay } ?: return false
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        return events.asSequence()
            .filter { event -> event.startMs != null && abs(event.startMs - start) <= windowMs && score(home, away, event) != null }
            .map { it.league.sport }
            .distinct()
            .take(2)
            .count() >= 2
    }

    /**
     * True when either of [card]'s sides names a team of any of [events], even WEAK and whatever its women's or youth
     * qualifier (live.27): a card neither of whose teams plays on a scoreboard is no game of that scoreboard. Read only to
     * keep a card live (a name that may be one of these teams counts), never to match one.
     */
    fun touches(card: ScoreCard, events: List<ScoreSnapshot>): Boolean {
        val sides = listOf(side(card.teams.home), side(card.teams.away))
        return events.any { event ->
            val college = isCollegeFeed(event)
            listOf(competitor(event.home, null, college), competitor(event.away, null, college)).any { team -> sides.any(team::names) }
        }
    }

    /**
     * The pair's meeting ESPN has not started yet and has scheduled more than [LATER_LEAD_MS] after [nowMs] (live.20: an
     * addon listed tomorrow's game live). Read for its start only, never as the card's score: it must be the pair's only
     * meeting among [events] (a series or a home-and-home gives none), within [LATER_MAX_MS], both sides STRONG, and a
     * women's-feed game never takes a card that names no women's side. Null otherwise.
     */
    fun laterMeeting(card: ScoreCard, events: List<ScoreSnapshot>, nowMs: Long): ScoreSnapshot? {
        val only = onlyMeeting(card, events)?.takeIf { allows(card, it) } ?: return null
        val start = only.startMs!!
        if (only.state != ScoreState.PRE || !only.timeValid || start <= nowMs + LATER_LEAD_MS || start > nowMs + LATER_MAX_MS) return null
        return only
    }

    /**
     * #659: the pair's only meeting among [events] (as [laterMeeting], whatever its state) that ESPN starts more than
     * [aheadMs] and at most [OFFSET_WINDOW_MS] after [card]'s timed start: a listing whose clock is hours early. [events]
     * are every board at hand, of every sport, so the same two names meeting there twice (another sport, another day) give
     * none; a women's or youth side never stands for a senior one (the qualifier rule).
     */
    fun slippedMeeting(card: ScoreCard, events: List<ScoreSnapshot>, aheadMs: Long): ScoreSnapshot? {
        val start = card.startMs?.takeIf { card.hasTimeOfDay } ?: return null
        val only = onlyMeeting(card, events)?.takeIf { allows(card, it) } ?: return null
        return only.takeIf { it.timeValid && it.startMs!! - start > aheadMs && it.startMs - start <= OFFSET_WINDOW_MS }
    }

    /**
     * #749 (owner 2026-12-02): a card whose sport is not stated ([ScoreCard.sportStated]; such a card takes a game within
     * [TIE_BREAK_MS] only, #719) may take the pair's game within [windowMs] of its timed start when that is the pair's ONLY
     * meeting that ESPN day in any sport: a listing source whose clock is a fixed 1-3 h off ESPN's. [among]: the boards the
     * card may take a game from; the game must be its one meeting there, both sides STRONG, never a women's-feed game for a
     * plain card. [slate]: every board loaded, of every sport and league; on each ESPN day of the window the pair may meet
     * there only in that game, its names read loosely (any squad, a WEAK name too: a men's and a women's game, or a second
     * sport, are two meetings). Fails closed: every board that could hold a second meeting must have answered for each of
     * those days ([loaded]): the whole soccer slate (soccer/all) for a soccer game or a soccer league in [held], else the
     * game's own league, its women's college counterpart, and each league of [held] (whose loaded team lists hold the pair).
     * #749 B1: [held] must hold the pair in the game's own sport family ([slateOf]: any soccer list for a soccer game): no
     * list (none loaded yet, one failed or was evicted) or only another sport's can't vouch that no other sport has the pair,
     * so none. Never cached: the slate may change on the next poll. Null otherwise. A sport ESPN does not carry at all
     * (EuroLeague, handball) stays unseen: no board can show its meeting.
     */
    fun soleMeetingNear(
        card: ScoreCard,
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot>,
        held: Collection<EspnLeague>,
        loaded: (EspnLeague, LocalDate) -> Boolean
    ): ScoreSnapshot? {
        if (card.sportStated || !card.hasTimeOfDay) return null
        val start = card.startMs ?: return null
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        val only = among
            .filter { event -> event.startMs != null && abs(event.startMs - start) <= windowMs && score(home, away, event) != null }
            .distinctBy { it.eventId }
            .singleOrNull()?.takeIf { allows(card, it) } ?: return null
        return soleOn(card, home, away, only, EspnDay.of(start - windowMs), EspnDay.of(start + windowMs), slate, held, loaded)
    }

    /**
     * #751: a card with NO start (an add-on listing whose time the app cannot read), whatever its sport's standing (#719 B3
     * gives an inferred-sport one no game otherwise): the pair's FINAL on ESPN's (US Eastern) [today], when it is the pair's
     * only game that day among [among] (the card's own boards) and its sole meeting that day on every board loaded, read as
     * [soleMeetingNear] reads it ([soleOn]: both sides STRONG, never a women's-feed game for a plain card, fails closed while a
     * board that could hold a second meeting has not answered for [today]). A final of today is never last night's final of
     * a back-to-back pair, and no other day's board is read. Never cached. Null otherwise, and for a card with a start.
     */
    fun soleFinalToday(
        card: ScoreCard,
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot>,
        held: Collection<EspnLeague>,
        today: LocalDate,
        loaded: (EspnLeague, LocalDate) -> Boolean
    ): ScoreSnapshot? {
        if (card.startMs != null) return null
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        val from = today.atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val until = today.plusDays(1).atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val only = among
            .filter { event -> event.startMs != null && event.startMs >= from && event.startMs < until && score(home, away, event) != null }
            .distinctBy { it.eventId }
            .singleOrNull()?.takeIf { allows(card, it) } ?: return null
        if (only.state != ScoreState.POST || !only.isFinal) return null
        return soleOn(card, home, away, only, today, today, slate, held, loaded)
    }

    /**
     * #867: the kickoff of [card]'s pair's sole meeting in play or over (a FINAL, never a postponed one) on ESPN's (US Eastern)
     * yesterday or [today], for a card with NO start: the pair's only game on those two days among [among] (the card's own
     * boards) and its sole meeting on every board loaded for both days ([soleOn], as [soleFinalToday] reads it; fails closed
     * while a board has not answered for either day). Read for the card's cap clock only, never a score or a state. Null otherwise.
     */
    fun soleKickoff(
        card: ScoreCard,
        among: List<ScoreSnapshot>,
        slate: List<ScoreSnapshot>,
        held: Collection<EspnLeague>,
        today: LocalDate,
        loaded: (EspnLeague, LocalDate) -> Boolean
    ): Long? {
        if (card.startMs != null) return null
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        val yesterday = today.minusDays(1)
        val from = yesterday.atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val until = today.plusDays(1).atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val only = among
            .filter { event -> event.startMs != null && event.startMs >= from && event.startMs < until && score(home, away, event) != null }
            .distinctBy { it.eventId }
            .singleOrNull()?.takeIf { allows(card, it) } ?: return null
        if (only.state != ScoreState.IN && !(only.state == ScoreState.POST && only.isFinal)) return null
        // B4: a TBD time (ESPN's midnight placeholder) is no kickoff.
        if (!only.timeValid) return null
        return soleOn(card, home, away, only, yesterday, today, slate, held, loaded)?.startMs
    }

    /**
     * [only], [card]'s one game on its own boards, when the pair meets nowhere else on ESPN's days [first]..[last] ([soleMeetingNear],
     * [soleFinalToday]): both sides STRONG on it, not a women's-feed game for a plain card, every board that could hold a second
     * meeting loaded for each of those days, and no second meeting there (names read loosely, any squad). Null otherwise.
     */
    private fun soleOn(
        card: ScoreCard,
        home: Side,
        away: Side,
        only: ScoreSnapshot,
        first: LocalDate,
        last: LocalDate,
        slate: List<ScoreSnapshot>,
        held: Collection<EspnLeague>,
        loaded: (EspnLeague, LocalDate) -> Boolean
    ): ScoreSnapshot? {
        if ((score(home, away, only) ?: 0) < bothStrong) return null
        if (isWomenFeed(only) && !saysWomen(home) && !saysWomen(away)) return null
        val family = slateOf(only.league)
        // #749 B1: a card whose sport is not stated needs a loaded list holding the pair in the game's own sport family.
        if (!card.sportStated && held.none { league -> slateOf(league).any { it in family } }) return null
        if (boardsOn(first, last, only, held).any { !loaded(it.league, it.date) }) return null
        val from = first.atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val until = last.plusDays(1).atStartOfDay(EASTERN).toInstant().toEpochMilli()
        val bareHome = side(card.teams.home)
        val bareAway = side(card.teams.away)
        val second = slate.any { event ->
            event.eventId != only.eventId && event.startMs != null && event.startMs >= from && event.startMs < until &&
                namesPair(bareHome, bareAway, event)
        }
        return only.takeUnless { second }
    }

    /**
     * #749: the boards [game] as [card]'s sole meeting near its start rests on ([soleMeetingNear]): on each ESPN (Eastern) day
     * of the card's window, the whole slate ([slateOf]) of [game]'s league and of each league of [held]. B4: the repository
     * keeps them polled while it serves such a match. Empty for a card with no time of day.
     */
    fun soleBoards(card: ScoreCard, game: ScoreSnapshot, held: Collection<EspnLeague>): List<ScoreFeed> {
        val start = card.startMs?.takeIf { card.hasTimeOfDay } ?: return emptyList()
        return boardsOn(EspnDay.of(start - windowMs), EspnDay.of(start + windowMs), game, held)
    }

    /** [soleOn]'s boards: the slate of [game]'s league and of each of [held], on each ESPN day [first]..[last]. */
    private fun boardsOn(first: LocalDate, last: LocalDate, game: ScoreSnapshot, held: Collection<EspnLeague>): List<ScoreFeed> {
        val leagues = (held + game.league).flatMap(::slateOf).distinct()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }
            .flatMap { day -> leagues.map { ScoreFeed(it, day) } }.toList()
    }

    /**
     * True when [home] and [away] each name a different team of [event], in either order, whatever their squad ([touches]);
     * #749 B3: also by every name [score] reads (a two-word variant, a soccer club's one-word name with its city).
     */
    private fun namesPair(home: Side, away: Side, event: ScoreSnapshot): Boolean {
        val college = isCollegeFeed(event)
        val soccer = event.league.sport == SOCCER
        val first = competitor(event.home, null, college)
        val second = competitor(event.away, null, college)
        return (first.namesLoosely(home, soccer) && second.namesLoosely(away, soccer)) ||
            (second.namesLoosely(home, soccer) && first.namesLoosely(away, soccer))
    }

    /** The pair's only meeting among [events], both sides STRONG; a women's-feed game only for a card naming a women's side. */
    private fun onlyMeeting(card: ScoreCard, events: List<ScoreSnapshot>): ScoreSnapshot? {
        val home = side(card.teams.home, card)
        val away = side(card.teams.away, card)
        val only = events.filter { it.startMs != null && score(home, away, it) != null }.distinctBy { it.eventId }.singleOrNull() ?: return null
        if (isWomenFeed(only) && !saysWomen(home) && !saysWomen(away)) return null
        if ((score(home, away, only) ?: 0) < bothStrong) return null
        return only
    }

    /**
     * True when [side] names a women's side: its own or its card's squad ([Side.qualifier]), or a women's squad it may only
     * be ([Side.veto]: a "WNBA" catalog, an "NWSL:" heading; #720 keeps those off [Side.qualifier], not off a women's feed).
     */
    private fun saysWomen(side: Side): Boolean = SportsLiveSquad.isWomen(side.qualifier) || SportsLiveSquad.isWomen(side.veto)

    private fun bestOnDay(home: Side, away: Side, events: List<ScoreSnapshot>, day: LocalDate, zoneId: ZoneId): Pick? {
        val from = day.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val midDay = day.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
        return best(home, away, events, from until until, reference = midDay)
    }

    /** A window's outcome: [event] is null when two different events tie for the best score. */
    private class Pick(val event: ScoreSnapshot?)

    /**
     * The best-scoring event in [window]; null when none matches. When two different events share the
     * best score (a doubleheader, two meetings on one day, a same-city pair; with [marginMin] above 1, come within it)
     * the pick has no event: no score beats a wrong one. Two ways out, in order: exactly one of them is named by the
     * card's own full names ([exactWinner], live.29 step 3); with [byStart] (a timed card), the tie is between games of
     * different leagues (a men's and a women's college game of the same two schools that day, #163) and one game
     * starts within [SportsLiveTruthConfig.matcherTieBreakMs] of the card's start.
     */
    private fun best(
        home: Side,
        away: Side,
        events: List<ScoreSnapshot>,
        window: LongRange,
        reference: Long,
        byStart: Boolean = false
    ): Pick? {
        val ranked = events.asSequence()
            .filter { event -> event.startMs != null && event.startMs in window }
            .mapNotNull { event -> score(home, away, event)?.let { event to it } }
            .sortedWith(compareByDescending<Pair<ScoreSnapshot, Int>> { it.second }
                .thenBy { abs(it.first.startMs!! - reference) })
            .toList()
        val top = ranked.firstOrNull() ?: return null
        // The other events within the margin of the best (the default margin 1: an exact tie only).
        val close = ranked.filter { it.first.eventId != top.first.eventId && top.second - it.second < marginMin }
        if (close.isEmpty()) return Pick(top.first)
        // Review #527 F2: a lower-scoring event inside the margin makes the pick ambiguous; the tie-breaks below only ever
        // choose between events tied on the best score, never promote a runner-up over the leader.
        if (close.any { it.second < top.second }) {
            if (BuildConfig.IS_DEBUG_BUILD) Log.d(TAG, "within margin: ${home.base} / ${away.base}")
            return Pick(null)
        }
        val contenders = (listOf(top) + close).map { it.first }
        exactWinner(home, away, contenders)?.let { return Pick(it) }
        if (byStart) startTieBreak(contenders, reference)?.let { return Pick(it) }
        if (BuildConfig.IS_DEBUG_BUILD) Log.d(TAG, "ambiguous: ${ranked.size} candidates for ${home.base} / ${away.base}")
        return Pick(null)
    }

    /**
     * live.29 step 3: the one of [tied] whose teams the card names by their own full names most often (displayName,
     * shortDisplayName or name, as written: never an abbreviation, alias or city); null when none is named so, or two
     * are named equally (a doubleheader of the same two teams stays ambiguous).
     */
    private fun exactWinner(home: Side, away: Side, tied: List<ScoreSnapshot>): ScoreSnapshot? {
        val counted = tied.distinctBy { it.eventId }.map { it to exactSides(home, away, it) }
        val most = counted.maxOfOrNull { it.second } ?: return null
        if (most == 0) return null
        return counted.singleOrNull { it.second == most }?.first
    }

    // How many of the card's sides name [event]'s teams by their own full names, in the better orientation.
    private fun exactSides(home: Side, away: Side, event: ScoreSnapshot): Int {
        val qualifier = eventQualifier(event)
        val college = isCollegeFeed(event)
        val eventHome = competitor(event.home, qualifier, college)
        val eventAway = competitor(event.away, qualifier, college)
        fun named(team: Competitor, side: Side) = if (side.exact in team.exactKeys) 1 else 0
        return maxOf(named(eventHome, home) + named(eventAway, away), named(eventAway, home) + named(eventHome, away))
    }

    // The one tied game near the card's start, when the tied games are of different leagues; else null.
    private fun startTieBreak(tied: List<ScoreSnapshot>, reference: Long): ScoreSnapshot? {
        val games = tied.distinctBy { it.eventId }
        val near = games.singleOrNull { abs(it.startMs!! - reference) <= tieBreakMs } ?: return null
        return near.takeIf { games.all { it === near || it.league != near.league } }
    }

    /**
     * A card side: its base name (qualifier removed) for the suffix rule, equality keys and qualifier, and
     * [collegeKeys] ([collegeAlternates]: "Georgetown University" as "georgetown"), compared with a
     * team's own names only, never its city (N9).
     */
    private class Side(
        val base: String,
        val keys: Set<String>,
        val qualifier: String?,
        val collegeKeys: Set<String> = emptySet(),
        /** [innerWordDropped]: the name with one inner word fewer ("Minnesota Lynx Timberwolves" as "minnesota timberwolves"). */
        val looseKeys: Set<String> = emptySet(),
        /** The name as written, normalised only (no alias, heading removed): [exactWinner]'s key. */
        val exact: String = "",
        /**
         * live.29 step 3: the codes this side may be ([writtenCode] and its [ALTERNATE_CODES]), only when written in
         * capitals; compared with a team's abbreviation alone.
         */
        val codes: Set<String> = emptySet(),
        /** live.29 step 3: [cityTail] of the name, for a soccer team's one-word name ("Sabah Baku" is Sabah). */
        val cityTail: String? = null,
        /**
         * #707, #720: a squad this side must have to match at all ([SportsLiveSquad.covers]): the squad words its name
         * carries where they are no marker ([SportsLiveSquad.unread]: "WSL Coventry") and its card's catalog's and
         * titles' ([ScoreCard.listingVeto]). Null: none.
         */
        val veto: String? = null,
        /** #1227: [leadWord] of the name, for a soccer club's two-word ESPN name it leads ("Kairat" is "Kairat Almaty"). */
        val firstWord: String? = null,
        /** #1267: the [collegeKeys] only a school's short leading word gives ([SCHOOL_SHORT_FORMS]: "se louisiana"). */
        val shortFormKeys: Set<String> = emptySet()
    ) {
        fun with(qualifier: String?, veto: String?): Side =
            Side(base, keys, qualifier, collegeKeys, looseKeys, exact, codes, cityTail, veto, firstWord, shortFormKeys)

        fun withoutFirstWord(): Side =
            if (firstWord == null) this else Side(base, keys, qualifier, collegeKeys, looseKeys, exact, codes, cityTail, veto, null, shortFormKeys)

        /** [collegeKeys], without [shortFormKeys] on the replay's before side ([collegeShortFormsOn]). */
        val schoolKeys: Set<String> get() = if (collegeShortFormsOn) collegeKeys else collegeKeys - shortFormKeys
    }

    private fun side(name: String): Side = sideOf(name)

    private fun side(name: String, card: ScoreCard): Side = sideOf(name, card)

    /**
     * Best total over both orientations, or null unless both sides match and the total is at least 5.
     * A `soccer/all` event whose league is unknown (no league link, no sibling naming it, no women's or
     * youth note in its competition or team names) could be a women's or youth game: both sides must
     * match STRONG (#66).
     */
    private fun score(home: Side, away: Side, event: ScoreSnapshot): Int? {
        val slugQualifier = eventQualifier(event)
        val women = isWomenFeed(event)
        val eventHome = competitor(event.home, slugQualifier, isCollegeFeed(event))
        val eventAway = competitor(event.away, slugQualifier, isCollegeFeed(event))
        val least = if (unknownLeague(event, eventHome, eventAway)) bothStrong else minTotal
        val soccer = event.league.sport == SOCCER
        return listOfNotNull(
            pairScore(points(eventHome.level(home, women, soccer)), points(eventAway.level(away, women, soccer)), least),
            pairScore(points(eventAway.level(home, women, soccer)), points(eventHome.level(away, women, soccer)), least)
        ).maxOrNull()
    }

    private fun pairScore(first: Int, second: Int, least: Int = minTotal): Int? =
        if (first > 0 && second > 0 && first + second >= least) first + second else null

    private fun unknownLeague(event: ScoreSnapshot, home: Competitor, away: Competitor): Boolean =
        event.league == EspnLeagueMap.SOCCER_ALL && event.leagueSlug == EspnLeagueMap.SOCCER_ALL.league &&
            home.qualifier == null && away.qualifier == null

    private fun unknownLeague(event: ScoreSnapshot): Boolean {
        val qualifier = leagueQualifier(event.leagueSlug, event.leagueName)
        return unknownLeague(event, competitor(event.home, qualifier), competitor(event.away, qualifier))
    }

    /** A pick that [doubleHeader] or [sharedFirstWord] refuses: no score beats a wrong one. */
    /**
     * #1296: [card] states no sport ([ScoreCard.sportStated]: a sport-less college card is on every college board) and another
     * board's game among [events] names its pair near its start ([tieBreakMs]; names read loosely, any squad: [namesPair]):
     * the card can't tell which of the two it is, so neither. Read on every pick, the cached one too, so a board that answers
     * later drops the match.
     */
    private fun twinNear(card: ScoreCard, pick: ScoreSnapshot, events: List<ScoreSnapshot>): Boolean {
        if (card.sportStated || !card.hasTimeOfDay) return false
        val start = card.startMs ?: return false
        val bareHome = side(card.teams.home)
        val bareAway = side(card.teams.away)
        return events.any { event ->
            event.eventId != pick.eventId && event.league != pick.league && event.startMs != null &&
                abs(event.startMs - start) <= tieBreakMs && namesPair(bareHome, bareAway, event)
        }
    }

    private fun refused(home: Side, away: Side, pick: ScoreSnapshot, events: List<ScoreSnapshot>): Boolean =
        doubleHeader(home, away, pick, events) || sharedFirstWord(home, away, pick, events)

    /**
     * #1227: true when [pick] matches only by a side's first word ([Side.firstWord]: "Borussia" for "Borussia Dortmund") and
     * another team of [events] on [pick]'s board (its league) and ESPN (US Eastern) day leads with that word ("Borussia
     * Monchengladbach"): the word names either club, so neither gets a score. Read on every pick, the cached one too, so a board
     * that gains the second club drops the match.
     */
    private fun sharedFirstWord(home: Side, away: Side, pick: ScoreSnapshot, events: List<ScoreSnapshot>): Boolean {
        if (home.firstWord == null && away.firstWord == null) return false
        if (score(home.withoutFirstWord(), away.withoutFirstWord(), pick) != null) return false
        val day = pick.startMs?.let(EspnDay::of) ?: return true
        val words = listOfNotNull(home.firstWord, away.firstWord)
        return words.any { word ->
            events.asSequence()
                .filter { it.league == pick.league && it.startMs?.let(EspnDay::of) == day }
                .flatMap { sequenceOf(it.home, it.away) }
                .filter { team -> competitor(team, null).leadsWith(word) }
                .distinctBy { team -> team.id ?: team.displayName }
                .count() >= 2
        }
    }

    /**
     * True when [pick] and another event of the pair share ESPN's (US Eastern) day and either has an
     * unknown league (#66): a men's and a women's game of the same two clubs that day (a double-header)
     * cannot be told apart, so neither gets a score.
     */
    private fun doubleHeader(home: Side, away: Side, pick: ScoreSnapshot, events: List<ScoreSnapshot>): Boolean {
        val day = pick.startMs?.let { Instant.ofEpochMilli(it).atZone(EASTERN).toLocalDate() } ?: return false
        val pickUnknown = unknownLeague(pick)
        return events.any { other ->
            other.eventId != pick.eventId &&
                other.startMs?.let { Instant.ofEpochMilli(it).atZone(EASTERN).toLocalDate() } == day &&
                (pickUnknown || unknownLeague(other)) &&
                score(home, away, other) != null
        }
    }

    /** A competitor's names, qualifiers removed: STRONG keys, the WEAK location key, suffix-rule names. */
    /**
     * [college]: the team is on a college feed, where its location is the school's own name ("Central Michigan",
     * ESPN's short name "C Michigan"; item 4), one team per school, so it matches STRONG; a pro city ("Los
     * Angeles") names several teams and stays WEAK.
     */
    private class Competitor(team: ScoreTeam, slugQualifier: String?, private val college: Boolean = false) {
        private val names: List<Pair<String, String?>> =
            (listOfNotNull(team.displayName, team.shortDisplayName, team.name) + team.alternateNames).map { splitQualifier(fold(it)) }

        val qualifier: String? = names.firstNotNullOfOrNull { it.second } ?: slugQualifier

        private val fullNames: List<String> = (names.map { it.first } + listOfNotNull(
            if (team.location != null && team.name != null) splitQualifier(fold("${team.location} ${team.name}")).first else null
        )).filter { it.isNotEmpty() }.distinct()

        /** The team's own names as ESPN writes them, normalised only ([exactWinner]). */
        val exactKeys: Set<String> = names.mapTo(HashSet()) { SportsLiveTeams.normalise(it.first) } - ""

        // An abbreviation is only lowercased, not canonicalised: ESPN's "IND" is Indiana, not India. live.29 step 3: it is
        // matched only by a side written in capitals ([Side.codes]), never by a word ("Day" is not Dayton's DAY).
        private val code: String? = team.abbreviation?.let { SportsLiveTeams.normalise(fold(it)) }?.takeIf { it.isNotEmpty() }

        private val strongKeys: Set<String> = buildSet {
            for (name in fullNames) {
                add(SportsLiveTeams.normalise(name))
                add(SportsLiveTeams.canonicalise(name))
                // J4 follow-up: the city written the other way ("LA Clippers" is the addons' "Los Angeles Clippers"), the
                // nickname kept: a variant that folds to one word ("la" from "Los Angeles FC") would be a bare city or code.
                for (variant in TeamDirectory.cityVariants(name).drop(1)) {
                    SportsLiveTeams.normalise(variant).takeIf { ' ' in it }?.let(::add)
                }
            }
            // live.29 step 3: the same folds as a card side's ([foldedVariants]: "Bodo/Glimt" as written "Bodoe/Glimt",
            // "Viking FK" as "Viking"), so both sides meet in one form.
            for (key in toList()) addAll(foldedVariants(key))
            remove("")
        }

        // A soccer club's one-word names ("sabah", "nasaf"): what a card's [Side.cityTail] may name.
        private val oneWordKeys: Set<String> = strongKeys.filterTo(HashSet()) { ' ' !in it }

        // #1227: the club's word that leads its two-word name, the city after it ("kairat" of "kairat almaty"; [cityTail]): what a
        // card's [Side.firstWord] may name.
        private val leadKeys: Set<String> = strongKeys.mapNotNullTo(HashSet()) { cityTail(it) }

        /**
         * #1227: true when one of the team's names leads with [word] ([firstClubWord]: "borussia dortmund", and behind a club tag,
         * filler or number "sk austria klagenfurt", "club austria salzburg"), read in [leadKeys]' own key space ([strongKeys]).
         */
        fun leadsWith(word: String): Boolean = strongKeys.any { firstClubWord(it) == word }

        // A city alone ("Dallas", "Los Angeles") names more than one team.
        private val locationKeys: Set<String> = team.location?.let { splitQualifier(fold(it)).first }
            ?.let { setOf(SportsLiveTeams.normalise(it), SportsLiveTeams.canonicalise(it)) - "" }.orEmpty()

        /** True when [side] names this team at all (any of [score]'s ways), its qualifier aside ([touches]). */
        fun names(side: Side): Boolean = namesSchool(side) || bySuffix(side)

        /** [names] without the suffix rule: the side is the team's code, one of its names, its location or a college form of them. */
        private fun namesSchool(side: Side): Boolean =
            (code != null && code in side.codes) ||
                side.keys.any { it in strongKeys || it in locationKeys } || side.schoolKeys.any { it in strongKeys } ||
                byCollegeLocation(side)

        /** #749 B3: [names], or a name only [score] or [level] reads: a two-word variant, a soccer club's name with its city. */
        fun namesLoosely(side: Side, soccer: Boolean): Boolean =
            names(side) || side.looseKeys.any { it in strongKeys } || (soccer && (byCityTail(side) || byFirstWord(side)))

        /** [womenFeed]: the event is on a women's feed, where a card's women's marker is what the feed already says. */
        fun score(side: Side, womenFeed: Boolean = false): Int = when {
            !sameQualifier(side, womenFeed) -> 0
            code != null && code in side.codes -> STRONG
            side.keys.any { it in strongKeys } -> STRONG
            side.schoolKeys.any { it in strongKeys } -> STRONG
            byCollegeLocation(side) -> STRONG
            // Only a full name of two words or more (a variant has at least two), never an abbreviation or a city.
            side.looseKeys.any { it in strongKeys } -> STRONG
            side.keys.any { it in locationKeys } -> if (college) STRONG else WEAK
            bySuffix(side) -> WEAK
            else -> 0
        }

        /**
         * [score], and on a [soccer] event (live.29 step 3) WEAK when the side is this club's one-word name with its
         * city after it ("Sabah Baku" for ESPN's "Sabah", "Nasaf Qarshi" for "FC Nasaf"; [cityTail]), or (#1227, the
         * mirror) the side is the one word that leads this club's two-word name ("Kairat" for ESPN's "Kairat Almaty";
         * [Side.firstWord]). WEAK only: the other side must still match STRONG.
         */
        fun level(side: Side, womenFeed: Boolean, soccer: Boolean): Int {
            val level = score(side, womenFeed)
            if (level > 0 || !soccer) return level
            return if ((byCityTail(side) || byFirstWord(side)) && sameQualifier(side, womenFeed)) WEAK else 0
        }

        /**
         * #1267: on a college feed, where the location is the school's own name, a college form of the side may be it, as the side
         * itself may ("CS Fullerton" is ESPN's location "Cal State Fullerton", whose short name is "Fullerton").
         */
        private fun byCollegeLocation(side: Side): Boolean = college && collegeShortFormsOn && side.schoolKeys.any { it in locationKeys }

        // #1298: the team's nickname as ESPN gives it ("ragin cajuns"), the one tail the suffix rule may share on a college feed.
        private val nicknameKey: String? = team.name?.let { SportsLiveTeams.normalise(splitQualifier(fold(it)).first) }?.takeIf { it.isNotEmpty() }

        /**
         * The [SportsLiveTeams.matches] suffix rule ("Raiders" is "Las Vegas Raiders"). #1298: on a [college] feed only when the
         * shorter name is the team's nickname ([nicknameKey]): a school's name is never a tail, so "Southeastern Louisiana" is
         * not ESPN's "Louisiana", "Texas Southern" not "Southern", "Michigan" not "C Michigan". No nickname: no suffix match.
         * #1305: and the words before the nickname, if any, name this school ([namesSchool]): schools share nicknames, so
         * "Texas Southern Tigers" is not Grambling's Tigers, while "UL Ragin Cajuns" (its code) and "Fullerton Titans" (its short
         * name) are still its own.
         */
        private fun bySuffix(side: Side): Boolean = fullNames.any { name ->
            SportsLiveTeams.matches(side.base, name) &&
                (!college || !collegeSuffixNicknameOn || (shorterIsNickname(side.base, name) && leadNamesSchool(side.base)))
        }

        /** #1305: [base] without its trailing [nicknameKey] names this school, or is the nickname alone (nothing before it). */
        private fun leadNamesSchool(base: String): Boolean {
            if (!collegeSuffixLeadOn) return true
            val nickname = nicknameKey ?: return false
            val team = withoutHeading(base)
            val full = SportsLiveTeams.normalise(team)
            if (full == nickname || !full.endsWith(" $nickname")) return true
            val lead = full.dropLast(nickname.length + 1)
            // The lead as written (its capitals kept for a code like "UL"): the shortest run of leading words that normalises to it.
            val words = team.split(' ').filter { it.isNotEmpty() }
            val written = (1..words.size).map { words.take(it).joinToString(" ") }.firstOrNull { SportsLiveTeams.normalise(it) == lead } ?: lead
            return namesSchool(sideOf(written))
        }

        private fun shorterIsNickname(a: String, b: String): Boolean {
            val x = SportsLiveTeams.normalise(a)
            val y = SportsLiveTeams.normalise(b)
            return nicknameKey != null && (if (x.length <= y.length) x else y) == nicknameKey
        }

        private fun byCityTail(side: Side): Boolean = side.cityTail?.let { it in oneWordKeys } == true

        private fun byFirstWord(side: Side): Boolean = firstWordOn && side.firstWord?.let { it in leadKeys } == true

        // On a women's feed every team is women's: a "W" on either name adds nothing (live.23: "Chelsea Women" in the WSL).
        // Otherwise identical squads only (#683 item 2): "u17 w" is neither "w" nor "u17". #707, #720: and the side's
        // squad (with the women's feed's) has every part of its veto: "WSL Coventry" is never Coventry City's men.
        private fun sameQualifier(side: Side, womenFeed: Boolean): Boolean {
            val same = if (womenFeed) SportsLiveSquad.withoutWomen(side.qualifier) == SportsLiveSquad.withoutWomen(qualifier) else side.qualifier == qualifier
            if (!same || side.veto == null) return same
            val squad = if (womenFeed) SportsLiveSquad.union(side.qualifier, SportsLiveSquad.WOMEN) else side.qualifier
            return SportsLiveSquad.covers(squad, side.veto)
        }
    }

    companion object {
        /** Both sides matched by strong (name or abbreviation) equality. */
        const val BOTH_STRONG = 6

        private const val TAG = "ScoreMatcher"
        internal const val WINDOW_MS = 3 * 60 * 60 * 1000L
        /** How far a timed card's start may be off its one strongly matched game (#181). */
        private const val OFFSET_WINDOW_MS = 14 * 60 * 60 * 1000L
        /** No other meeting of the pair may be this close to the card's start for [OFFSET_WINDOW_MS] to apply. */
        private const val UNIQUE_WINDOW_MS = OFFSET_WINDOW_MS + 24 * 60 * 60 * 1000L
        /** Off only in the feed-lab replay's before side (StatedSportVetoReplayRun), so one build shows before and after (#1174). */
        @androidx.annotation.VisibleForTesting
        @Volatile
        internal var statedSportVetoOn = true

        /** Off only in the feed-lab replay's before side (FirstWordReplayRun), so one build shows before and after (#1227). */
        @androidx.annotation.VisibleForTesting
        @Volatile
        internal var firstWordOn = true

        /** Off only in the feed-lab replay's before side (CollegeShortFormReplayRun), so one build shows before and after (#1267). */
        @androidx.annotation.VisibleForTesting
        @Volatile
        internal var collegeShortFormsOn = true

        /** Off only in the feed-lab replay's before side (CollegeSuffixReplayRun): the old suffix rule on college feeds (#1298). */
        @androidx.annotation.VisibleForTesting
        @Volatile
        internal var collegeSuffixNicknameOn = true

        /** Off only in the feed-lab replay's before side (CollegeSuffixLeadReplayRun): the nickname tail without its school check (#1305). */
        @androidx.annotation.VisibleForTesting
        @Volatile
        internal var collegeSuffixLeadOn = true

        /** How close to a timed card's start a game must be to win a tie with another league's game (#163). */
        internal const val TIE_BREAK_MS = 45 * 60 * 1000L
        /** A game ESPN schedules further ahead than this is not live, whatever its addon says (live.20). */
        const val LATER_LEAD_MS = 30 * 60 * 1000L
        /** [laterMeeting] looks this far ahead at most. */
        private const val LATER_MAX_MS = 48 * 60 * 60 * 1000L
        internal const val STRONG = 3
        internal const val WEAK = 2
        internal const val MIN_TOTAL = 5
        private const val MAX_CACHED = 2_000
        private const val SOCCER = "soccer"

        /** ESPN files games under their US Eastern date. */
        private val EASTERN: ZoneId = EspnDay.ZONE

        private val MARKS = Regex("""\p{Mn}+""")

        // League slugs of women's competitions, an explicit list checked against ESPN: "eng.w.1",
        // "can.w.nsl", "usa.w.usl.1", "usa.nwsl", "uefa.wchampions", "fifa.wwc", "uefa.weuro",
        // "uefa.wnations", "fifa.wworld.u17", "fifa.wworldq.uefa", "esp.copa_de_la_reina",
        // "conmebol.america.femenina", "fifa.shebelieves". Not
        // "fifa.world" or "fifa.worldq.*" (men's), nor "wal.1" (Wales).
        private val WOMEN_SLUG = Regex("""(^|\.)w(\.|$)|wchampions|\.wwc|nwsl|\.weuro|\.wnations|\.wworld|copa_de_la_reina|women|femenin|feminin|shebelieves""")
        // Youth: "fifa.friendly_u21", "uefa.euro_u21_qual", "fifa.world.u17".
        private val YOUTH_SLUG = Regex("""(?<![a-z])u(\d{1,2})(?!\d)""")

        // A card is scored against every event of its feeds on every poll, and each card side and each
        // team folds the same names every time (#152): the folded forms are kept.
        private val sides = Memo(4_096) { name: String -> sideOfUncached(name) }
        private val competitors = Memo(4_096) { (team, qualifier, college): Triple<ScoreTeam, String?, Boolean> -> Competitor(team, qualifier, college) }

        private fun competitor(team: ScoreTeam, qualifier: String?, college: Boolean = false): Competitor =
            competitors(Triple(team, qualifier, college))

        /**
         * #749: the boards that hold [league]'s whole slate of a day: soccer/all for any soccer league; else the league and,
         * for men's college basketball, the women's (the same schools meet the same day). A women's league of another sport
         * (WNBA) never has the men's pair's names.
         */
        private fun slateOf(league: EspnLeague): List<EspnLeague> = when {
            league.sport == SOCCER -> listOf(EspnLeagueMap.SOCCER_ALL)
            // #749 B1-1: the same two schools meet in football and basketball, men's and women's: every college board.
            league in COLLEGE_SLATE -> COLLEGE_SLATE
            else -> listOf(league)
        }

        /** A college feed (item 4): a team's location is its school. */
        // #1306: every college board (volleyball too), read from ESPN's slug, never a list that misses the next one.
        private fun isCollegeFeed(event: ScoreSnapshot): Boolean = event.league.isCollege

        // #1296 r2: college hockey's boards too: the same schools may meet there the same day.
        private val COLLEGE_SLATE = listOf(EspnLeagueMap.COLLEGE_FOOTBALL, EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN) +
            EspnLeagueMap.COLLEGE_HOCKEY_FEEDS

        // #930: a side with a feed tag after it ("REAL MADRID DK") is read as the side without it; cut before the memo, so a
        // switch the replay or a test flips never serves a stale side.
        private fun sideOf(name: String): Side = sides(feedTagTeam(name) ?: name)

        /**
         * #683 item 2: [name]'s side with its [card]'s own squad ([ScoreCard.qualifier]) when the name carries no marker of its
         * own ("Bayern Munich" with a "Frauen-Bundesliga" genre is Bayern's women); a side's own youth or reserve marker stays,
         * and a women's card adds its women's part ("Brazil U17" on a women's card is the women's under-17s). #720: the
         * card's catalog squad ([ScoreCard.listingVeto]) only joins the side's veto. #740: the match and [firstIsHome] both read it.
         */
        private fun sideOf(name: String, card: ScoreCard): Side {
            val side = sideOf(name)
            val listing = card.qualifier
            val qualifier = when {
                listing == null -> side.qualifier
                side.qualifier == null -> listing
                SportsLiveSquad.isWomen(listing) -> SportsLiveSquad.union(side.qualifier, SportsLiveSquad.WOMEN)
                else -> side.qualifier
            }
            val veto = SportsLiveSquad.union(side.veto, card.listingVeto)
            return if (qualifier == side.qualifier && veto == side.veto) side else side.with(qualifier, veto)
        }

        private fun sideOfUncached(name: String): Side {
            val (base, own) = splitQualifier(fold(name))
            // #682 review B3: a squad named in a heading before ": " ("UEFA Youth League: Real Madrid") is the side's squad,
            // so the team after it never takes the senior game (and still takes its own: a women's or youth board).
            val headingCut = base.lastIndexOf(": ")
            val qualifier = SportsLiveSquad.union(own, if (headingCut > 0) SportsLiveSquad.ofCompetition(base.substring(0, headingCut)) else null)
            val team = withoutHeading(base)
            // #682: a competition written before the team ("Bundesliga Hertha BSC") is one more key of this one side.
            val club = leagueHeadingTeam(name)
            val plain = setOfNotNull(
                SportsLiveTeams.normalise(base), SportsLiveTeams.canonicalise(base),
                SportsLiveTeams.normalise(team), SportsLiveTeams.canonicalise(team),
                club?.let(SportsLiveTeams::normalise), club?.let(SportsLiveTeams::canonicalise)
            ) - ""
            // live.29 step 3: also as the team's names are folded ([foldedVariants]), on both sides.
            val keys = plain + plain.flatMap(::foldedVariants)
            val code = writtenCode(team)
            val school = SportsLiveTeams.normalise(base)
            val collegeKeys = collegeAlternates(school) - keys
            return Side(
                base, keys, qualifier, collegeKeys,
                innerWordDropped(SportsLiveTeams.normalise(team)) - keys,
                exact = SportsLiveTeams.normalise(team),
                codes = if (code == null) emptySet() else setOfNotNull(code, codeWithoutTag(code)) + ALTERNATE_CODES[code].orEmpty(),
                cityTail = cityTail(SportsLiveTeams.normalise(team)),
                veto = SportsLiveSquad.unread(name),
                firstWord = leadWord(SportsLiveTeams.normalise(team)),
                shortFormKeys = collegeKeys - collegeAlternates(school, shortForms = false)
            )
        }

        /**
         * live.29 step 3: the other forms a [key] (normalised) is compared in, on a card side and on a team alike: German
         * and Nordic letter pairs written plain ([transliterated]: "bodoe glimt" as "bodo glimt", "koeln" as "koln") and
         * without a club tag ([clubTrimmed]: "viking fk" as "viking", "al nahda club" as "al nahda"). Empty when none differs.
         */
        internal fun foldedVariants(key: String): List<String> {
            val out = ArrayList<String>(3)
            transliterated(key).takeIf { it != key }?.let(out::add)
            clubTrimmed(key)?.let { trimmed ->
                out += trimmed
                transliterated(trimmed).takeIf { it != trimmed }?.let(out::add)
            }
            return out
        }

        /** [key] with "oe", "ae", "ue" as "o", "a", "u" (ö, ä, ü written out; ESPN's names drop the marks). */
        internal fun transliterated(key: String): String =
            if ('e' !in key) key else key.replace("oe", "o").replace("ae", "a").replace("ue", "u")

        // Club tags around a name that ESPN and addons add or drop ("FK", "Club", "IF"); SportsLiveTeams already drops FC/SC/AC.
        private val CLUB_TAGS = setOf("fk", "club", "sk", "if", "bk", "fc", "sc", "cf", "ac", "sv")

        // Words that never name a club alone: a trim or a city tail leaving only these names no team.
        internal val CLUB_FILLER = setOf(
            "the", "and", "real", "sporting", "inter", "atletico", "athletic", "racing", "united", "city", "club", "union",
            "dynamo", "dinamo", "lokomotiv", "spartak", "olympique", "red", "new", "north", "south", "east", "west", "saint",
            "santa", "san", "deportivo", "royal", "young", "standard", "sport", "sports", "academica", "nacional", "national",
            // Review #527 F3: school words ("SC State" is a college, never a bare "State").
            "state", "st", "tech", "college", "university", "univ"
        )

        // Second words that are part of a club's name or tell its squads apart, never a city added after it: every squad
        // marker ([SportsLiveSquad.SIDE_WORDS], #683 item 2) and the club words that may name a squad or a club alike.
        private val NOT_A_CITY = SportsLiveSquad.SIDE_WORDS + setOf(
            "academy", "juniors", "state", "city", "united", "town", "county", "rovers", "wanderers", "athletic", "albion",
            "hotspur", "forest", "villa", "palace", "rangers", "celtic", "fc", "sc", "club", "fk", "if", "sk", "bk",
            // Review #527 F1: squads written after the club ("Sevilla Atletico") that are also clubs' own names.
            "atletico", "deportivo", "amateur", "amateurs", "dev", "academia"
        )

        /** [key] without club tags at either end ([CLUB_TAGS]); null when it has none, or nothing but filler would remain. */
        internal fun clubTrimmed(key: String): String? {
            val words = key.split(' ').filter { it.isNotEmpty() }
            var from = 0
            var to = words.size
            while (to - from > 1 && words[to - 1] in CLUB_TAGS) to--
            while (to - from > 1 && words[from] in CLUB_TAGS) from++
            if (from == 0 && to == words.size) return null
            val kept = words.subList(from, to)
            if (kept.none { it.length >= 3 && it !in CLUB_FILLER }) return null
            return kept.joinToString(" ")
        }

        /**
         * A two-word [normalised] side's first word when the second reads as the club's city added after its one-word
         * name ("sabah baku" → "sabah", "nasaf qarshi" → "nasaf"): the first word has four letters or more and is no filler
         * ("Real", "Inter", "Saint"), the second is no squad or club-name word ("II", "Reserves", "City", "State"). Null
         * otherwise. Read only on soccer events, and only WEAK.
         */
        internal fun cityTail(normalised: String): String? {
            val words = normalised.split(' ').filter { it.isNotEmpty() }
            if (words.size != 2) return null
            val club = words[0]
            val city = words[1]
            if (!clubWord(club)) return null
            if (city.length < 3 || city in NOT_A_CITY || city.any(Char::isDigit)) return null
            return club
        }

        /**
         * #1227: a [normalised] side that is one club word as [cityTail] reads one ("kairat": four letters or more, no digit,
         * no filler such as "real" or "inter"): itself; null otherwise. It names a club only through [cityTail] of the club's
         * own two-word name, so "manchester" never names "Manchester United" or "Manchester City" (no city after it). Read
         * only on soccer events, only WEAK, and never when another team on the board that day leads with it ([sharedFirstWord]).
         */
        internal fun leadWord(normalised: String): String? = normalised.takeIf { ' ' !in it && clubWord(it) }

        /**
         * #1227 review B1, B1': a [normalised] name's first word that could be a card's [leadWord] ([clubWord]), whatever comes
         * before it: "sk austria klagenfurt", "tsv austria x", "f91 dudelange" -> "austria", "austria", "dudelange". No prefix
         * list: a word failing [clubWord] can never be the card's word. Read only by the shared-first-word guard, where skipping
         * more only refuses more.
         */
        internal fun firstClubWord(normalised: String): String? = normalised.split(' ').firstOrNull(::clubWord)

        private fun clubWord(word: String): Boolean = word.length >= 4 && word !in CLUB_FILLER && word.none(Char::isDigit)

        /**
         * live.29 step 3: [text] as a team code, lowercased, only when written in capitals ("PHI", "LAL", "SL"): 2 to 6
         * letters or digits, at least one a letter, every letter a capital. Null for a word written in lower or mixed case
         * ("Day", "Sun", "Ind"), so ordinary words never match an abbreviation.
         */
        internal fun writtenCode(text: String): String? {
            val code = text.trim()
            if (code.length !in 2..6 || !code.all(Char::isLetterOrDigit) || code.none(Char::isLetter)) return null
            if (code.any { it.isLetter() && !it.isUpperCase() }) return null
            return code.lowercase()
        }

        // #765: club tags an addon may write at the end of a club's code ("PPCFC", "MTAFC"). Review on #765: never a tag that
        // ends a city written in capitals ("MINSK" is no "MIN").
        private val CODE_TAGS = setOf("fc", "sc", "cf")

        /**
         * #765: [code] (a [writtenCode]) without a club tag at its end ("PPCFC" is ESPN's "PPC", "MTAFC" Maccabi Tel-Aviv's
         * "MTA", "LCSFC" Lion City Sailors' "LCS"), only when three letters or more are left; null otherwise. Matched against
         * ESPN's own abbreviation only, never a name's initials (review on #765: two words and FC read as another club's
         * code: Detroit City FC's "DCFC" is Derby County's).
         */
        internal fun codeWithoutTag(code: String): String? {
            if (code.length < 5) return null
            val tag = code.takeLast(2)
            return code.dropLast(2).takeIf { tag in CODE_TAGS && it.count(Char::isLetter) >= 3 }
        }

        /**
         * Codes addons write for a team that ESPN abbreviates otherwise (live.29 step 3; our own list of common
         * broadcast and stats-site codes): the addon's code to ESPN's.
         */
        internal val ALTERNATE_CODES: Map<String, Set<String>> = mapOf(
            // MLB
            "cws" to setOf("chw"), "az" to setOf("ari"), "sfg" to setOf("sf"), "sdp" to setOf("sd"), "tbr" to setOf("tb"),
            "kcr" to setOf("kc"), "wsn" to setOf("wsh"),
            // NBA
            "gsw" to setOf("gs"), "nop" to setOf("no"), "nyk" to setOf("ny"), "sas" to setOf("sa"), "uta" to setOf("utah"),
            "pho" to setOf("phx"), "brk" to setOf("bkn"),
            // NHL
            "tbl" to setOf("tb"), "njd" to setOf("nj"), "sjs" to setOf("sj"), "lak" to setOf("la"), "vgk" to setOf("vgs"),
            // NFL
            "jac" to setOf("jax"), "was" to setOf("wsh")
        )

        /**
         * [base] without a heading written before the team, "Sport: League:" (nightly 2026-11-23: "Košarka: NBA: Minnesota
         * Timberwolves" is "Minnesota Timberwolves"): the part after the last ": ". [base] itself when it has none, or when
         * nothing with a letter follows it. The heading only adds keys: the whole name still matches as it did.
         */
        internal fun withoutHeading(base: String): String {
            val cut = base.lastIndexOf(": ")
            if (cut < 0) return base
            val team = base.substring(cut + 2).trim()
            return if (team.any(Char::isLetter)) team else base
        }

        /**
         * #682: the team written after a known league heading on a card side ("BUNDESLIIGA BAYERN MUNCHEN": "BAYERN
         * MUNCHEN"), with every guard of [withoutLeague] (a squad in the side or its ": " heading, a women's or youth
         * league, a number after the league, filler); null when none. The one reading of a heading: the matcher's side
         * keys, and behind [SportsLiveTitleCleanup] (live.36 T1) the team lists' league lookup and the copy merge.
         */
        fun leagueHeadingTeam(name: String): String? {
            val (base, own) = splitQualifier(fold(name))
            val headingCut = base.lastIndexOf(": ")
            val qualifier = SportsLiveSquad.union(own, if (headingCut > 0) SportsLiveSquad.ofCompetition(base.substring(0, headingCut)) else null)
            return withoutLeague(withoutHeading(base), base, qualifier)
        }

        /**
         * #930: [name] without a feed tag an add-on writes after the second side ("REAL MADRID DK", "OSASUNA NORDICS"):
         * [FEED_TAGS] only, as the side's last word written in capitals, with a team-like rest ([SportsLiveTeams.isTeamLike]).
         * Null otherwise, and behind [SportsLiveTitleCleanup]. Like any key it still has to name a team: the matcher's keys,
         * the team lists and the copy merge read it only where it does (owner 2026-12-09 on #682: cut only when what is
         * left resolves to a team). The one reading of a feed tag, next to [leagueHeadingTeam].
         */
        fun feedTagTeam(name: String): String? {
            if (!SportsLiveTitleCleanup.on || !SportsLiveTitleCleanup.feedTags) return null
            val text = name.trim()
            val cut = text.lastIndexOf(' ')
            if (cut <= 0 || text.substring(cut + 1) !in FEED_TAGS) return null
            return text.substring(0, cut).trim().takeIf { it.isNotEmpty() && SportsLiveTeams.isTeamLike(it) }
        }

        /**
         * #930: data rows, feed tags seen in the feed lab after a game's second side, never on a first side and never part of a
         * club's name there (series 11-25..12-08: "NORDICS" 32 titles / 14 clubs, "DK" 11 / 4, all soccer). Club words that
         * end names ("SE", "HC", "IK", "BSC"), squad words ("UNGDOM", "II") and league tags ("SHL") are never rows here.
         */
        internal val FEED_TAGS = setOf("DK", "NORDICS")

        /**
         * #682: [team] without a competition written before it ("Bundesliga Hertha BSC" is "Hertha BSC", "VALIOLIIGA
         * COVENTRY" is "COVENTRY") when that competition is one of ESPN's leagues ([EspnLeagueIndex.leadingName]). Only
         * that: nothing is cut off the end and no other word is read as noise. Null when the league is a women's or youth
         * one, the side carries a squad marker ([qualifier], [SportsLiveSquad.ofCompetition] of the whole [base], or a
         * [SportsLiveSquad.SIDE_WORDS] word left after the league), or what is left is no club name of its own (only
         * filler such as "City" or "Inter", or words under three letters). Like any key it still has to equal a team's name.
         */
        internal fun withoutLeague(team: String, base: String = team, qualifier: String? = null): String? {
            if (qualifier != null || SportsLiveSquad.ofCompetition(base) != null) return null
            val (league, club) = EspnLeagueIndex.leadingName(team) ?: return null
            if (EspnLeagueIndex.isWomen(league) || slugQualifier(league.league) != null) return null
            // #682 review B2: a number right after the league may be part of its name ("English Premier League 2", "(2)", "2|":
            // the under-21 league), so a rest starting with a digit, or a bracket and a digit, gives no key. A numbered club
            // ("1. FC Koln") then keeps its heading: no key, as before (unsure, so no match).
            if (club.first().isDigit() || (club.first() == '(' || club.first() == '[') && club.getOrNull(1)?.isDigit() == true) return null
            val words = SportsLiveTeams.normalise(club).split(' ').filter { it.isNotEmpty() }
            if (words.any { it in SportsLiveSquad.SIDE_WORDS }) return null
            if (words.none { word -> word.length >= 3 && word.any(Char::isLetter) && word !in CLUB_FILLER }) return null
            return club
        }

        /**
         * live.37 L1 (#787, #1073): [side] as a team and the competition written after it ("Sassuolo Coppa Italia": "Sassuolo",
         * "Coppa Italia") when that competition is one of ESPN's leagues ([EspnLeagueIndex.trailingName]), the mirror of
         * [withoutLeague]: nothing but a trailing league name comes off. Null for a women's or youth league, a side that names a
         * squad ([SportsLiveSquad.ofCompetition], [SportsLiveSquad.SIDE_WORDS]), or no team left before it. The team is found by the
         * lists like any name: a team none lists gets no crest. Behind [SportsLiveTitleCleanup].
         */
        fun withoutTrailingLeague(side: String): Triple<EspnLeague, String, String>? {
            if (!SportsLiveTitleCleanup.on) return null
            val found = EspnLeagueIndex.trailingName(side) ?: return null
            if (isSquadLeague(found.first) || SportsLiveSquad.ofCompetition(side) != null) return null
            if (SportsLiveTeams.normalise(found.second).split(' ').any { it in SportsLiveSquad.SIDE_WORDS }) return null
            return found
        }

        /**
         * A [normalised] name of three words or more with one inner word fewer (nightly 2026-11-23: an addon's "Minnesota
         * Lynx Timberwolves" is "minnesota timberwolves"). The first and last words always stay, so a reserve, youth or
         * women's side told apart by its first or last word ("Jong Ajax", "Real Madrid Castilla", "Bayern Munich II")
         * never loses it, and every variant keeps two words or more (never a bare city or nickname).
         */
        internal fun innerWordDropped(normalised: String): Set<String> {
            val words = normalised.split(' ').filter { it.isNotEmpty() }
            if (words.size < 3) return emptySet()
            return (1 until words.lastIndex).mapTo(HashSet()) { skip ->
                words.filterIndexed { index, _ -> index != skip }.joinToString(" ")
            }
        }

        // A bare name that is another school than "‹name› University": Miami University is Miami (OH),
        // not Miami (FL); Washington University (St. Louis) is not Washington.
        private val UNIVERSITY_KEEPS = setOf("miami", "washington")
        private val LEADING_SHORT_FORMS = mapOf("st" to "saint", "saint" to "st", "mt" to "mount", "mount" to "mt")
        private val SCHOOL_WORDS = setOf("university", "college", "univ")

        /**
         * #1267: a school's leading word as ESPN writes it, a closed set: a compass word ("SE Louisiana" is Southeastern
         * Louisiana, "SE Missouri St" Southeast Missouri State) and Cal State ("CS Fullerton", "CSU San Marcos" are ESPN's
         * "Cal State Fullerton", "Cal State San Marcos"). The word is rewritten, never dropped.
         */
        private val SCHOOL_SHORT_FORMS = mapOf(
            "southeastern" to "se", "southeast" to "se", "southwestern" to "sw", "southwest" to "sw",
            "northeastern" to "ne", "northeast" to "ne", "northwestern" to "nw", "northwest" to "nw",
            "cs" to "cal state", "csu" to "cal state"
        )

        /**
         * The other names a college card side may go by on ESPN (N9), from its [normalised] name: without a
         * trailing "University" / "College" ("georgetown university" → "georgetown") or a leading
         * "University of" ("university of michigan" → "michigan"), and with a trailing "State" written
         * "St" or the reverse ("michigan state" ↔ "michigan st", ESPN's short form), and a leading "St" / "Mt" written
         * "Saint" / "Mount" or the reverse ("st marys" ↔ "saint marys", #215). "State" is never
         * dropped ("Ohio State" is not Ohio), a one-word name is left alone ("College"), and
         * [UNIVERSITY_KEEPS] are not shortened. They count only against a team's own names, never its city (#1267: on a college
         * feed also its location, the school's name). [shortForms]: also each with its leading word in ESPN's short form
         * ([SCHOOL_SHORT_FORMS]: "southeastern louisiana" → "se louisiana", "cs fullerton" → "cal state fullerton").
         */
        internal fun collegeAlternates(normalised: String, shortForms: Boolean = true): Set<String> {
            val words = normalised.split(' ').filter { it.isNotEmpty() }
            if (words.size < 2) return emptySet()
            val stripped = when {
                words.size >= 3 && words[0] in SCHOOL_WORDS && words[1] == "of" -> words.drop(2)
                words.last() in SCHOOL_WORDS -> words.dropLast(1).takeUnless { it.joinToString(" ") in UNIVERSITY_KEEPS }
                else -> null
            } ?: words
            return buildSet {
                if (stripped != words) add(stripped.joinToString(" "))
                if (stripped.size >= 2 && stripped.last() == "state") add((stripped.dropLast(1) + "st").joinToString(" "))
                if (stripped.size >= 2 && stripped.last() == "st") add((stripped.dropLast(1) + "state").joinToString(" "))
                // A leading "St" is Saint, "Mt" is Mount (#215: the addon's "St Mary's" is ESPN's "Saint Mary's").
                LEADING_SHORT_FORMS[stripped[0]]?.let { other -> if (stripped.size >= 2) add((listOf(other) + stripped.drop(1)).joinToString(" ")) }
                val lead = stripped[0]
                val short = SCHOOL_SHORT_FORMS[lead]?.takeIf { shortForms && stripped.size >= 2 }
                if (short != null) {
                    for (form in toList() + stripped.joinToString(" ")) {
                        if (form.startsWith("$lead ")) add(short + form.substring(lead.length))
                    }
                }
            }
        }

        /**
         * live.29 step 3: true when [side] names any of [teams] in any of the matcher's ways, even WEAK and whatever its
         * women's or youth qualifier (as [touches]); [college]: a college list, where a school's location is its name.
         * Read only to veto a league neither side of a card belongs to ([TeamDirectory.foreignTo]), never to match.
         */
        fun namesAnyTeam(side: String, teams: Collection<ScoreTeam>, college: Boolean): Boolean {
            val written = sideOf(side)
            return teams.any { team -> competitor(team, null, college).names(written) }
        }

        /**
         * True when [name] is [team] by STRONG equality (abbreviation, displayName, shortDisplayName, name,
         * location+name; never the city alone or the suffix rule) with the same (W)/U21 qualifier, the
         * event's [leagueSlug] (else its competition [leagueName]) standing in when the team's names carry
         * none. "Arsenal" is not "Arsenal Women", "Lakers" alone is not "Los Angeles Lakers".
         */
        fun isStrongSide(name: String, team: ScoreTeam, leagueSlug: String, leagueName: String? = null): Boolean =
            competitor(team, leagueQualifier(leagueSlug, leagueName)).score(sideOf(name)) == STRONG

        /**
         * Which way a matched card's sides sit on [event]: true when [first] is its home team and [second]
         * its away team, false the other way round, null when neither way reaches the match total or both
         * fit equally well. A card shows a score only when this is known, so a score is never put on the
         * wrong team. #740: with its [card], the sides read the card's squad and veto as its match did ([sideOf]), so a
         * card matched by its squad alone (a genre-only women's card) is oriented, and one its veto keeps off a game is not.
         */
        fun firstIsHome(first: String, second: String, event: ScoreSnapshot, card: ScoreCard? = null): Boolean? {
            // A live tennis copy (#160): its home side is ESPN's first listed player, matched by surname.
            (event.individual as? TennisMatch)?.let { match ->
                return if (match.live) TennisNames.firstIsFirstListed(first, second, match) else null
            }
            val qualifier = eventQualifier(event)
            val women = isWomenFeed(event)
            val home = competitor(event.home, qualifier, isCollegeFeed(event))
            val away = competitor(event.away, qualifier, isCollegeFeed(event))
            val firstSide = if (card == null) sideOf(first) else sideOf(first, card)
            val secondSide = if (card == null) sideOf(second) else sideOf(second, card)
            fun total(a: Int, b: Int) = if (a > 0 && b > 0) a + b else 0
            val soccer = event.league.sport == SOCCER
                val asHome = total(home.level(firstSide, women, soccer), away.level(secondSide, women, soccer))
            val asAway = total(away.level(firstSide, women, soccer), home.level(secondSide, women, soccer))
            return when {
                maxOf(asHome, asAway) < MIN_TOTAL || asHome == asAway -> null
                else -> asHome > asAway
            }
        }

        private fun fold(text: String): String =
            Normalizer.normalize(text.replace('’', '\''), Normalizer.Form.NFD).replace(MARKS, "").trim()

        /** "Namibia (W)" → ("Namibia", "w"); "England U21" → ("England", "u21"); "Arsenal" → ("Arsenal", null) ([SportsLiveSquad]). */
        private fun splitQualifier(name: String): Pair<String, String?> {
            val split = SportsLiveSquad.split(name)
            return split.base to split.qualifier
        }

        /**
         * A game on a women's feed (NCAAW, WNBA, NWSL; #163): its teams carry no women's marker, and a card's
         * "(W)" or none both fit it. On a mixed feed (soccer/all) the slug's qualifier still tells them apart.
         */
        private fun isWomenFeed(event: ScoreSnapshot): Boolean =
            event.league in EspnLeagueMap.WOMEN_FEEDS || EspnLeagueIndex.isWomen(event.league)

        /**
         * True when [event] is a women's game (live.23): on a women's feed (NCAAW, WNBA, NWSL, a women's competition of the
         * league index such as the WSL), or a mixed-feed game whose league slug or competition says women's.
         */
        fun isWomenGame(event: ScoreSnapshot): Boolean =
            isWomenFeed(event) || SportsLiveSquad.isWomen(leagueQualifier(event.leagueSlug, event.leagueName))

        private fun eventQualifier(event: ScoreSnapshot): String? =
            if (isWomenFeed(event)) null else leagueQualifier(event.leagueSlug, event.leagueName)

        /**
         * The women's / youth qualifier of an event's league: from its slug, else its competition name in any language
         * ([SportsLiveSquad.ofCompetition]: "Frauen-Bundesliga", "Serie A Femminile", "UEFA Youth League", #671, #668 F1).
         */
        internal fun leagueQualifier(slug: String, name: String?): String? =
            slugQualifier(slug) ?: name?.let(SportsLiveSquad::ofCompetition)

        /**
         * #659: true when [event]'s competition may be a women's or youth one: its qualifier says so ([leagueQualifier]), or
         * its name has such a word in a language that check does not read ("Vrouwen", "Frauen", "Femminile", "Liga F",
         * "NWSL", "Primavera"), or a mixed board (soccer/all) names no competition. Then a card with plain names can't be
         * told to be its game: a listing is never moved by it.
         */
        fun uncertainCompetition(event: ScoreSnapshot): Boolean {
            if (leagueQualifier(event.leagueSlug, event.leagueName) != null) return true
            return event.leagueName == null && event.league.league == "all"
        }

        /** A women's or youth / reserve league (live.36 T1: its heading never stands for a senior game). */
        internal fun isSquadLeague(league: EspnLeague): Boolean = EspnLeagueIndex.isWomen(league) || slugQualifier(league.league) != null

        private fun slugQualifier(slug: String): String? = when {
            WOMEN_SLUG.containsMatchIn(slug) -> "w"
            // UEFA Youth League ("uefa.youth", "uefa.youth_league") is an under-19 competition.
            "youth" in slug -> YOUTH_SLUG.find(slug)?.let { "u${it.groupValues[1]}" } ?: "u19"
            else -> YOUTH_SLUG.find(slug)?.let { "u${it.groupValues[1]}" }
        }
    }
}
