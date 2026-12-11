package com.nuvio.tv.core.sportslive

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.sportslive.identify.SportsLiveTeamIdentity
import com.nuvio.tv.core.sportslive.identify.TeamIdentityRules
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.TeamDirectory
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind

/**
 * The league of a two-team card that names none (#132 P4): "Devils / Canadiens" with no sport tag gets no
 * logos, tag or score, as no feed is routed for it. When each side resolves to exactly one team across every
 * league of [LEAGUES] the [TeamDirectory] holds (#82), and both land in the same single league, the card is
 * that league's: it gets that league's name as its sport, so the usual routing, logos and strict-match
 * scores follow. Precision first: a name two leagues know ("Rangers"), a league not loaded yet, a card that
 * names an excluded or college competition, or an already routed card is left alone. A "College" card that
 * names no sport (#145) may only land in a college league both its teams are in. Two names that also play another sport
 * ("Real Madrid vs Barcelona", "Chicago vs Minnesota", #769) tell none: the card keeps no sport until a board has its game.
 */
object SportsLiveSportInference {

    /** The leagues a card may be inferred into, with the sport text that routes back to exactly that league. */
    val LEAGUES: List<Pair<EspnLeague, String>> = listOf(
        EspnLeagueMap.NBA to "NBA",
        EspnLeagueMap.NFL to "NFL",
        EspnLeagueMap.NHL to "NHL",
        EspnLeagueMap.MLB to "MLB",
        EspnLeague("soccer", "usa.1") to "MLS",
        EspnLeague("soccer", "eng.1") to "Premier League",
        EspnLeague("soccer", "esp.1") to "La Liga",
        EspnLeague("soccer", "ita.1") to "Serie A",
        EspnLeague("soccer", "ger.1") to "Bundesliga",
        EspnLeague("soccer", "fra.1") to "Ligue 1",
        EspnLeague("soccer", "bra.1") to "Brazil Serie A",
        // Women's leagues (#163): their lists are kept too (team search, #149), and a card both of whose teams
        // only they know is theirs.
        EspnLeagueMap.WNBA to "WNBA",
        EspnLeagueMap.NWSL to "NWSL",
        // The G League (#169, live.18): a bare "Basketball" card of two G League teams gets its feed and score.
        EspnLeagueMap.G_LEAGUE to "NBA G League"
    )

    /**
     * Leagues a game no source gives a sport is placed in by its two teams alone ([heldLeague], never [leagueOf]'s
     * candidates), with the tag that routes back to exactly that league (live.23: "Burnley vs Blackburn Rovers" and
     * "Feyenoord vs Excelsior" under an addon's catch-all "Other" stayed untagged, as no list held them). Soccer leagues
     * whose clubs addons rarely list under another sport's name; Portugal, Turkey and Greece are left out, as their big
     * clubs' basketball, volleyball and handball games are listed under the same names.
     */
    private val HELD_ONLY: List<Pair<EspnLeague, String>> = listOf(
        EspnLeague("soccer", "eng.2") to "EFL Championship",
        EspnLeague("soccer", "eng.3") to "EFL League One",
        EspnLeague("soccer", "eng.4") to "EFL League Two",
        EspnLeague("soccer", "sco.1") to "Scottish Premiership",
        EspnLeague("soccer", "ned.1") to "Eredivisie",
        EspnLeague("soccer", "ger.2") to "2. Bundesliga",
        EspnLeague("soccer", "esp.2") to "LaLiga 2",
        EspnLeague("soccer", "mex.1") to "Liga MX"
    )

    /** The directory lists inference and placement need (asked for weekly with the rest, #82). */
    val leagues: List<EspnLeague> get() = (LEAGUES + HELD_ONLY).map { it.first }

    /** College feeds a bare sport word may also be on ([EspnLeagueMap.collegeFallbackFor]), with their tags. */
    private val COLLEGE: List<Pair<EspnLeague, String>> = listOf(
        EspnLeagueMap.COLLEGE_BASKETBALL to "NCAAM",
        EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN to "NCAAW",
        EspnLeagueMap.COLLEGE_FOOTBALL to "NCAAF"
    )

    /**
     * The single league [item] can be inferred into from [directory]; null when it is not exactly one. A card
     * with no league at all may land in any of [LEAGUES] (its text naming no other sport); a card with only a
     * bare sport word ("Basketball", "Football") stays in that sport: its routed league and the college one
     * ("Arizona v Connecticut" → NCAAM, as neither side is an NBA team). A card naming its competition keeps it.
     */
    fun leagueOf(item: SportsLiveItem, directory: TeamDirectory): EspnLeague? {
        // A game listed live, upcoming or as a replay (#132): never a channel or a channels catalog's item.
        if (item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        // Two schools on a bare "Basketball" card: their college league, never a guess at the men's (item 4).
        collegeLeaguesOf(item, directory)?.let { return it.singleOrNull() }
        // #1296: college hockey's boards have no list here: a "College" card is narrowed by the lists alone, as before.
        val routed = EspnLeagueMap.leaguesFor(item).filter { it !in EspnLeagueMap.COLLEGE_HOCKEY_FEEDS }
        val college = EspnLeagueMap.collegeFallbackFor(item)
        // A "College" card naming no sport (#145): routed to both college feeds.
        val collegeOnly = routed.size > 1 && routed.all { league -> COLLEGE.any { it.first == league } }
        val candidates = when {
            routed.isEmpty() -> {
                if (!EspnLeagueMap.inferable(item)) return null
                // A card whose text names another sport is never moved into this one.
                val named = SportsLiveSportKind.tagOf(item)
                LEAGUES.map { it.first }.filter { named == null || kindOf(it) == named }
            }
            // A bare sport word: that sport's league, the college one, or (a bare "Football") any soccer league.
            college != null || routed.all { it == EspnLeagueMap.SOCCER_ALL } -> {
                val soccer = if (EspnLeagueMap.SOCCER_ALL in routed) LEAGUES.map { it.first }.filter { it.sport == "soccer" } else emptyList()
                (routed.filter { it != EspnLeagueMap.SOCCER_ALL } + soccer + listOfNotNull(college)).filter(TeamDirectory::covers).distinct()
            }
            // One league already routed (a college card whose sport is only "Basketball"): its own tag when
            // both sides are that league's teams, never the generic sport word.
            routed.size == 1 && routed[0] in (LEAGUES + COLLEGE).map { it.first } -> routed
            // A "College" card naming no sport: the college league both its teams are in; a sport its text
            // names (a "Football" catalog) narrows it.
            collegeOnly -> {
                val named = SportsLiveSportKind.tagOf(item)
                routed.filter { named == null || kindOf(it) == named }.filter(TeamDirectory::covers)
            }
            else -> return null
        }
        if (candidates.isEmpty()) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        // Every candidate list must be there: a league not loaded yet could be the one that makes a name ambiguous.
        if (candidates.any { directory.fetchedAt(it) == null }) return null
        // A bare sport word may also be another of [LEAGUES] of that sport, when its list is loaded (the G League,
        // the WNBA): "Coachella Valley Lakers vs Stockton Kings" is no NBA game.
        val bare = !collegeOnly && (college != null || routed.all { it == EspnLeagueMap.SOCCER_ALL })
        val extra = if (!bare) emptyList() else LEAGUES.map { it.first }.filter { league ->
            league.sport != "soccer" && league !in candidates && routed.any { it.sport == league.sport } && directory.fetchedAt(league) != null
        }
        val firstLeagues = (candidates + extra).filter { directory.resolve(it, first) != null }
        val secondLeagues = (candidates + extra).filter { directory.resolve(it, second) != null }
        // Colleges field teams in both sports ("Nevada"): a College card takes the one league that has both
        // sides. Otherwise each side must name exactly one league, so a pro name two leagues share stays.
        val league = if (collegeOnly) {
            firstLeagues.filter { it in secondLeagues }.singleOrNull() ?: return null
        } else {
            firstLeagues.singleOrNull()?.takeIf { secondLeagues.singleOrNull() == it } ?: return null
        }
        if (directory.resolve(league, first)?.id == directory.resolve(league, second)?.id) return null
        if (routed.isEmpty() && alsoPlaysElsewhere(item, first, second, league.sport, directory)) return null
        // Nothing to say beyond what the card already routes to (a bare "Basketball" card of two NBA teams stays).
        return league.takeIf { it in LEAGUES.map { (l, _) -> l } || it in COLLEGE.map { (l, _) -> l } }
    }

    /** #769: no source states [item]'s sport, and [sport] is soccer, which its two names may not mean ([TeamDirectory.alsoPlays]). */
    private fun alsoPlaysElsewhere(item: SportsLiveItem, first: String, second: String, sport: String, directory: TeamDirectory): Boolean =
        sport == "soccer" && directory.alsoPlays(first, second, sport) && SportsLiveTeamIdentity.sportUnknown(item)

    private fun kindOf(league: EspnLeague): SportsLiveSportKind = when (league.sport) {
        "basketball" -> SportsLiveSportKind.BASKETBALL
        "football" -> SportsLiveSportKind.FOOTBALL
        "hockey" -> SportsLiveSportKind.HOCKEY
        "baseball" -> SportsLiveSportKind.BASEBALL
        else -> SportsLiveSportKind.SOCCER
    }

    /**
     * The college basketball leagues a bare "Basketball" card of two schools is on (item 4), told by the names alone,
     * before and whatever its score match: both sides resolve to two teams of a loaded college list, and neither side
     * to a team of the pro lists ([PRO_BASKETBALL], all loaded; a pro name keeps the strict rules). [NCAAM][EspnLeagueMap.COLLEGE_BASKETBALL]
     * or [NCAAW][EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN] when only that list holds both and the other is loaded;
     * both when both hold them or the other is not loaded yet: the scoreboard with the pairing at that time decides
     * ([ScoreMatcher][com.nuvio.tv.core.sportslive.scores.ScoreMatcher]'s start tie-break; at one time, no score).
     * Null when it is no such card.
     */
    fun collegeLeaguesOf(item: SportsLiveItem, directory: TeamDirectory): List<EspnLeague>? {
        if (item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        if (EspnLeagueMap.leaguesFor(item) != listOf(EspnLeagueMap.NBA)) return null
        if (EspnLeagueMap.collegeFallbackFor(item) != EspnLeagueMap.COLLEGE_BASKETBALL) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        if (PRO_BASKETBALL.any { directory.fetchedAt(it) == null }) return null
        if (PRO_BASKETBALL.any { directory.resolve(it, first) != null || directory.resolve(it, second) != null }) return null
        val holding = COLLEGE_BASKETBALL_LISTS.filter { league ->
            if (directory.fetchedAt(league) == null) return@filter false
            val a = directory.resolve(league, first) ?: return@filter false
            val b = directory.resolve(league, second) ?: return@filter false
            a.id != b.id
        }
        if (holding.isEmpty()) return null
        val allLoaded = COLLEGE_BASKETBALL_LISTS.all { directory.fetchedAt(it) != null }
        return if (holding.size == 1 && allLoaded) holding else COLLEGE_BASKETBALL_LISTS
    }

    private val PRO_BASKETBALL = listOf(EspnLeagueMap.NBA, EspnLeagueMap.G_LEAGUE, EspnLeagueMap.WNBA)
    private val COLLEGE_BASKETBALL_LISTS = listOf(EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)

    /** [item] as its inferred league's card (its sport set to that league's name), else [item] unchanged. */
    fun infer(item: SportsLiveItem, directory: TeamDirectory): SportsLiveItem {
        // Two schools on a bare "Basketball" card whose gender is not known: the neutral college tag, both college feeds.
        // #719: a sport the copy's own fields did not state is marked inferred, for the matcher ([ScoreCard.sportStated]);
        // review B1: a stated one ("Soccer" made "Premier League") is never marked, so it keeps its own windows.
        val inferred = item.sportInferred || !ScoreCard.statesOwnSport(item)
        collegeLeaguesOf(item, directory)?.takeIf { it.size > 1 }?.let {
            return item.copy(sport = EspnLeagueMap.COLLEGE_BASKETBALL_EITHER, sportInferred = inferred)
        }
        crossSport(item, directory)?.let { return item.copy(sport = it, sportInferred = true) }
        val league = leagueOf(item, directory) ?: heldLeague(item, directory)
            ?: return (collegeAny(item, directory) ?: heldSport(item, directory))?.let { item.copy(sport = it, sportInferred = inferred) } ?: item
        // The league's tag ("NHL", "NCAAM"), never the generic sport word.
        val sport = (LEAGUES + COLLEGE + HELD_ONLY).first { it.first == league }.second
        return item.copy(sport = sport, sportInferred = inferred)
    }

    /**
     * #1091 (owner 2026-12-09): the sport of a game its source files under another one ("Bills vs Patriots" in a soccer
     * catalog), told by its two teams: every loaded list holding both sides is a pro list of one sport ([PRO], all loaded)
     * other than the stated one, which is soccer ([MOVABLE_FROM], #1167). That league's tag (one list) or the sport's
     * word (several); null keeps the stated sport. One side known, the sides in two sports, a college or
     * soccer pair (names many sports share: college hockey, European clubs, #769), a sport with no list here (rugby's
     * "Panthers vs Broncos"), a card that may not be inferred at all ([EspnLeagueMap.inferable]: women's, minor, rugby,
     * college), a card whose texts name a third sport (an "NRL" catalog), or any list that could claim the pair not
     * loaded yet (fail closed): null.
     */
    internal fun crossSport(item: SportsLiveItem, directory: TeamDirectory): String? {
        if (!crossSportOn || item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        val stated = SportsLiveMySportsScope.textKindOf(item)?.takeIf { it in MOVABLE_FROM } ?: return null
        if (!EspnLeagueMap.inferable(item)) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        if (SportsLiveNations.isNationalPair(first, second)) return null
        // Cheapest reads first (#221: a card's inference holds while the lists it read are unchanged): its own routed
        // lists (a side one knows keeps the card there; one missing keeps it too), then the pro lists alone, then every
        // list that could claim the pair, only for a pair a pro list holds.
        val routed = (EspnLeagueMap.leaguesFor(item) + listOfNotNull(EspnLeagueMap.collegeFallbackFor(item))).filter(TeamDirectory::covers)
        if (routed.any { directory.fetchedAt(it) == null }) return null
        if (routed.any { directory.resolve(it, first) != null || directory.resolve(it, second) != null }) return null
        if (PRO.any { directory.fetchedAt(it) == null }) return null
        if (PRO.none { directory.resolve(it, first) != null && directory.resolve(it, second) != null }) return null
        if (CLAIMING.any { directory.fetchedAt(it) == null }) return null
        val held = directory.leaguesHolding(first, second).takeIf { it.isNotEmpty() && it.all(PRO::contains) } ?: return null
        val sport = held.map { it.sport }.distinct().singleOrNull() ?: return null
        val target = kindOf(held[0])
        if (target == stated) return null
        // A text naming a sport that is neither the stated one nor the pair's ("NRL", "Rugby League" genres) keeps the card.
        val named = (listOf(item.meta.name) + item.meta.genres + item.meta.description + item.catalogName).mapNotNull(SportsLiveSportKind::of)
        if (named.any { it != stated && it != target }) return null
        return held.singleOrNull()?.let { league -> LEAGUES.first { it.first == league }.second } ?: TeamIdentityRules.sportWord(sport)
    }

    /** Off only in the feed-lab replay's before side (CrossSportReplayRun), so one build shows before and after. */
    @VisibleForTesting
    internal var crossSportOn = true

    /** The pro lists whose two teams may tell a game's sport over its source's ([crossSport]). */
    private val PRO = listOf(EspnLeagueMap.NFL, EspnLeagueMap.NBA, EspnLeagueMap.WNBA, EspnLeagueMap.G_LEAGUE, EspnLeagueMap.NHL, EspnLeagueMap.MLB)

    /** Every list the inference reads that could also hold a pair ([leagues], the college ones): all loaded or no move. */
    private val CLAIMING get() = (leagues + COLLEGE.map { it.first }).filter(TeamDirectory::covers)

    /**
     * #1167: the stated sports two pro nicknames may overrule: soccer only, the add-on's generic "Football" catch-all (11 of
     * the 13 moves the #1091 replays saw), whose clubs are named by place. Hockey, basketball, baseball and American football have
     * leagues abroad no list here covers whose clubs carry the same nicknames (UK hockey's "Steelers vs Giants", Korean
     * baseball's "Bears vs Lions", UK basketball's "Lions vs Eagles"), so a pair of them proves nothing there: no move.
     */
    internal val MOVABLE_FROM = setOf(SportsLiveSportKind.SOCCER)

    /**
     * The one loaded league whose list holds both teams of a game no source gives a sport (TV report #5: "Bayern vs
     * Köln", untagged): the league My sports already places it in ([SportsLiveMySportsScope.directoryLeaguesOf]), so
     * its row shows that league's tag and routes to its feed, one classification for both. Only a league with a tag
     * here ([LEAGUES], [COLLEGE], [HELD_ONLY]); a card that says women's only into a women's league. The score still needs both
     * teams on that feed at the card's time ([com.nuvio.tv.core.sportslive.scores.ScoreMatcher]).
     */
    internal fun heldLeague(item: SportsLiveItem, directory: TeamDirectory): EspnLeague? {
        if (item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        if (!SportsLiveTeamIdentity.sportUnknown(item)) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        // Two nations play several sports (#204): a national team list never decides.
        if (SportsLiveNations.isNationalPair(first, second)) return null
        val league = directory.leaguesHolding(first, second).singleOrNull() ?: return null
        if (EspnLeagueMap.saysWomen(item) && league !in EspnLeagueMap.WOMEN_FEEDS) return null
        if (alsoPlaysElsewhere(item, first, second, league.sport, directory)) return null
        return league.takeIf { held -> (LEAGUES + COLLEGE + HELD_ONLY).any { it.first == held } }
    }

    /**
     * #1296: [EspnLeagueMap.COLLEGE_ANY] for a game no source gives a sport whose two teams several loaded lists hold, every
     * one a college list ("Stonehill vs Dartmouth" under "Other Sports": the men's and women's basketball lists, its game
     * men's college hockey): a college card naming no sport, on every college board ([EspnLeagueMap.leaguesFor]), whose
     * score needs the pair's one meeting near its start across them ([ScoreCard.sportStated] false: +-45 min, two boards = none).
     * Null for one list ([heldLeague]), a pair a pro list also holds, a national pair, or while a list that could claim the
     * pair is not loaded (fail closed).
     */
    internal fun collegeAny(item: SportsLiveItem, directory: TeamDirectory): String? {
        if (item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        if (!SportsLiveTeamIdentity.sportUnknown(item)) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        if (SportsLiveNations.isNationalPair(first, second)) return null
        if (CLAIMING.any { directory.fetchedAt(it) == null }) return null
        val held = directory.leaguesHolding(first, second).takeIf { it.size > 1 } ?: return null
        return EspnLeagueMap.COLLEGE_ANY.takeIf { held.all { league -> COLLEGE.any { it.first == league } } }
    }

    /**
     * The sport word ("Soccer") of a game no source gives a sport whose two teams several loaded leagues all hold, all
     * of one sport (live.20: "Bayern vs Köln" in the Bundesliga and the Champions League lists): My sports places it
     * in those leagues, so its row says their sport rather than nothing. No league is claimed: its feed stays the
     * sport's own. Null for one league ([heldLeague]), none, or leagues of different sports ("Rangers vs Kings").
     */
    internal fun heldSport(item: SportsLiveItem, directory: TeamDirectory): String? {
        if (item.isChannel || item.kind == SportsLiveKind.CHANNELS || item.teams == null) return null
        if (!SportsLiveTeamIdentity.sportUnknown(item)) return null
        val (first, second) = SportsLiveTeams.writtenOrder(item.meta.name) ?: return null
        if (SportsLiveNations.isNationalPair(first, second)) return null
        val held = directory.leaguesHolding(first, second).takeIf { it.size > 1 } ?: return null
        val sport = held.map { it.sport }.distinct().singleOrNull() ?: return null
        if (alsoPlaysElsewhere(item, first, second, sport, directory)) return null
        return TeamIdentityRules.sportWord(sport)
    }
}
