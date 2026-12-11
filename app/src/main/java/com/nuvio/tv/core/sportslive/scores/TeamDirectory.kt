package com.nuvio.tv.core.sportslive.scores

import com.nuvio.tv.core.sportslive.Memo
import com.nuvio.tv.core.sportslive.SportsLiveSportInference
import com.nuvio.tv.core.sportslive.SportsLiveTitleCleanup
import com.nuvio.tv.core.sportslive.TeamPair
import com.nuvio.tv.domain.model.SportsLiveItem
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * One team of a league's ESPN team list (#82). [nickname] is ESPN's `name` ("Celtics", "Wildcats"; a
 * soccer club's full name); [logo] is ESPN's default `/i/` logo, which [TeamLogoUrls.scaled] sizes when drawn.
 */
data class DirectoryTeam(
    val id: String,
    val displayName: String,
    val shortName: String?,
    val abbreviation: String?,
    val location: String?,
    val nickname: String?,
    val logo: String
) {
    internal fun asScoreTeam() = ScoreTeam(
        id = id, abbreviation = abbreviation, displayName = displayName, shortDisplayName = shortName, name = nickname,
        location = location, logo = logo, score = null, linescores = emptyList()
    )
}

/**
 * Every team of the leagues the viewer watches or follows, by league (#82), from ESPN's team lists: a
 * card's logos are drawn before any scoreboard answers, or when its game never matches. Precision first:
 * a card side resolves only when exactly one team of that league answers to it (the names [ScoreMatcher]
 * reads, through the alias layer), and a card resolves only when exactly one of its leagues resolves both
 * sides and every one of its leagues is known. Soccer leagues stay apart here (no merged "soccer" book),
 * and `soccer/all` has no list. Least recently used leagues go past [maxLeagues], never one of [kept] (live.20: the
 * lists league inference reads, so a pass of many on-screen leagues cannot push them out) nor the one just stored.
 */
class TeamDirectory(
    private val maxLeagues: Int = MAX_LEAGUES,
    kept: Collection<EspnLeague> = SportsLiveSportInference.leagues
) {
    private val keptPaths: Set<String> = kept.mapTo(HashSet()) { it.path }

    private class Entry(val teams: List<DirectoryTeam>, val fetchedAt: Long, val keys: List<Set<String>>) {
        /**
         * #628: each name key's team indexes, ascending, built once per list: a side's lookup ([candidates]) reads its few
         * keys here instead of scanning every team's names. It runs while rows are drawn (codes, logos), on the main thread.
         */
        val byKey: Map<String, List<Int>> = HashMap<String, MutableList<Int>>().also { index ->
            keys.forEachIndexed { team, names -> names.forEach { index.getOrPut(it) { ArrayList(1) }.add(team) } }
        }

        /** Each team's city alone, for [otherSports] (#769). */
        val byCity: Map<String, List<Int>> by lazy {
            teams.indices.filter { !teams[it].location.isNullOrBlank() }.groupBy { TeamLogoBook.fold(teams[it].location!!).lowercase() }
        }

        /** The indexes of the teams any of [names] names, ascending (as a scan in team order finds them). */
        fun teamsNamed(names: Set<String>): List<Int> {
            if (names.size == 1) return byKey[names.first()].orEmpty()
            val found = java.util.TreeSet<Int>()
            for (name in names) byKey[name]?.let(found::addAll)
            return found.toList()
        }
    }

    private val leagues = LinkedHashMap<String, Entry>(16, 0.75f, true)

    /** Bumped whenever a league is added or replaced: [leaguesHolding]'s answers are kept per generation. */
    @Volatile
    private var generation = 0L

    private val revisionFlow = MutableStateFlow(0L)

    /** Moves whenever a league is added or replaced: lists merged by team ids are built again (live.18). */
    val revision: StateFlow<Long> = revisionFlow.asStateFlow()

    // live.25 (#221): the generation at which each league was last added, replaced or dropped, and the leagues one
    // [reading] block has read so far on this thread ([ALL_LEAGUES] for a read across every league).
    private val leagueGenerations = HashMap<String, Long>()
    private val reads = ThreadLocal<HashMap<String, Long>?>()

    // live.29 step 3: teams seen on scoreboards already fetched (no request of their own), by league path, oldest first:
    // what a list fetched days ago or a partial one (a Division I list lacks its non-Division I opponents) leaves out.
    // Read only to keep a league for a card ([foreignTo]), never to resolve or merge one.
    private val learned = HashMap<String, LinkedHashMap<String, ScoreTeam>>()

    // #536: bumped per league when learn() adds a team to it, so a memo of another league is kept.
    private val learnedGenerations = HashMap<String, Long>()

    // #769: the clubs of a competition of another sport (the EuroLeague), each name's words. They only take a claim away
    // ([alsoPlays]): kept out of [leagues], so nothing resolves, merges, routes or names a team by them.
    private var otherSportClubs: List<Set<String>> = emptyList()
    private var otherSportClubsAt: Long? = null

    private val coverageFlow = MutableStateFlow(0L)

    /** Moves whenever a league's list is added or replaced or a team is learned: what a league veto read may have changed. */
    val coverageRevision: StateFlow<Long> = coverageFlow.asStateFlow()

    /** Called after a league is added or replaced (the [TeamLogoBook] bumps its revision: cards redraw). */
    @Volatile
    internal var onChange: (() -> Unit)? = null

    /** Stores [teams] as [league]'s list, fetched at [fetchedAt]; returns the leagues dropped to stay bounded. */
    fun put(league: EspnLeague, teams: List<DirectoryTeam>, fetchedAt: Long): List<EspnLeague> {
        // A college team also answers to its location, the school's own name (item 4: "Central Michigan", whose ESPN
        // short name is "C Michigan"); a pro city names several teams and is never a key. A shared one resolves to none.
        val college = league in COLLEGE_LEAGUES
        val entry = Entry(teams, fetchedAt, teams.map { team ->
            val names = TeamLogoBook.namesOf(team.asScoreTeam())
            if (college) names + team.location?.takeIf { it.isNotBlank() }?.let { TeamLogoBook.sideKeys(it.replace(BRACKETS, " ")) }.orEmpty() else names
        })
        val dropped = ArrayList<EspnLeague>()
        synchronized(this) {
            generation++
            leagues[league.path] = entry
            leagueGenerations[league.path] = generation
            val iterator = leagues.keys.iterator()
            while (leagues.size > maxLeagues && iterator.hasNext()) {
                val path = iterator.next()
                if (path in keptPaths || path == league.path) continue
                iterator.remove()
                leagueGenerations[path] = generation
                leagueOf(path)?.let(dropped::add)
            }
        }
        revisionFlow.value = generation
        coverageFlow.update { it + 1 }
        onChange?.invoke()
        return dropped
    }

    /** #769: stores the EuroLeague's club [names], fetched at [fetchedAt], for [alsoPlays] alone; cards are inferred again. */
    fun putOtherSportClubs(names: List<String>, fetchedAt: Long) {
        val clubs = names.map { name -> TeamLogoBook.sideKeys(name).flatMapTo(HashSet()) { it.split(' ') } }
        synchronized(this) {
            generation++
            otherSportClubs = clubs
            otherSportClubsAt = fetchedAt
            leagueGenerations[OTHER_SPORT_CLUBS] = generation
        }
        revisionFlow.value = generation
        onChange?.invoke()
    }

    /** When [putOtherSportClubs] last stored a list; null when none. */
    @Synchronized
    fun otherSportClubsAt(): Long? = otherSportClubsAt

    /**
     * #769: true when the names [first] and [second] do not tell that their game is [sport]'s ("Real Madrid vs Barcelona",
     * "Chicago vs Minnesota"): both also name two different teams of another sport, by the NBA, NFL, NHL and MLB lists (a
     * bare city too) or the EuroLeague's clubs (every word of the name is in the club's). For soccer, any such sport; for
     * one of those sports, only when a loaded soccer list holds the pair. Names are read loosely, as a hit only ever
     * takes a claim away; a list not loaded changes nothing.
     */
    fun alsoPlays(first: String, second: String, sport: String): Boolean {
        val also = otherSports(first, second)
        if (sport == SOCCER) return also.isNotEmpty()
        return sport in also && leaguesHolding(first, second).any { it.sport == SOCCER }
    }

    private fun otherSports(first: String, second: String): Set<String> {
        val (entries, clubs) = synchronized(this) {
            PRO_LEAGUES.forEach { noteRead(it.path) }
            noteRead(OTHER_SPORT_CLUBS)
            PRO_LEAGUES.mapNotNull { league -> leagues[league.path]?.let { league to it } } to otherSportClubs
        }
        fun different(a: Collection<Int>, b: Collection<Int>) = a.isNotEmpty() && b.isNotEmpty() && (a + b).toSet().size > 1
        val sports = HashSet<String>()
        for ((league, entry) in entries) {
            fun named(side: String) = candidates(entry, league, side) + entry.byCity[TeamLogoBook.fold(side).lowercase()].orEmpty()
            if (different(named(first), named(second))) sports += league.sport
        }
        fun clubsNamed(side: String): List<Int> {
            val written = TeamLogoBook.sideKeys(side).map { it.split(' ') }
            return clubs.indices.filter { club -> written.any(clubs[club]::containsAll) }
        }
        if (different(clubsNamed(first), clubsNamed(second))) sports += EspnLeagueMap.EUROLEAGUE.sport
        return sports
    }

    /**
     * live.29 step 3: learns the teams of [events], a scoreboard of [league] just fetched (zero extra requests). Kept to
     * [MAX_LEARNED] per league; nothing else (resolving, logos, merging) reads them, so no list is rebuilt.
     */
    fun learn(league: EspnLeague, events: List<ScoreSnapshot>) {
        if (events.isEmpty() || !covers(league)) return
        synchronized(this) {
            val book = learned.getOrPut(league.path) { LinkedHashMap() }
            var added = false
            for (event in events) {
                for (team in listOf(event.home, event.away)) {
                    val id = team.id?.takeIf { it.isNotBlank() } ?: continue
                    if (id in book) continue
                    book[id] = team.copy(score = null, linescores = emptyList(), record = null)
                    added = true
                }
            }
            while (book.size > MAX_LEARNED) book.remove(book.keys.first())
            if (added) learnedGenerations[league.path] = (learnedGenerations[league.path] ?: 0L) + 1
            if (!added) return
        }
        coverageFlow.update { it + 1 }
    }

    /**
     * live.29 step 3 (Teamarr research: a league no side belongs to is vetoed): true when every one of [among] has its
     * team list here and neither of [teams]' sides names any team of any of them, list or scoreboard ([learn]), in any
     * of the matcher's ways ([ScoreMatcher.namesAnyTeam], even WEAK). A Czech hockey game a "Hockey" tag routes to the
     * NHL, a EuroLeague game "Basketball" routes to the NBA and college basketball. False while a list is missing or
     * when [among] is empty (fail open: an unknown league is never vetoed). Kept per leagues, sides and generations.
     */
    fun foreignTo(among: List<EspnLeague>, teams: TeamPair, compute: Boolean = true): Boolean {
        if (among.isEmpty()) return false
        return among.all { league -> foreignToLeague(league, teams.home, compute) && foreignToLeague(league, teams.away, compute) }
    }

    /**
     * #536: true when [league]'s list is here and [side] names no team of it, list or scoreboard ([learn]). Kept per league,
     * side and THAT league's list and learned generations: a list fetched or a team learned for one league re-reads only it.
     * With [compute] false (a reader on the main thread) a read not yet remembered is not foreign (fail open: the league
     * stays) and nothing is scanned; a pass off the main thread ([compute] true) remembers it.
     */
    private fun foreignToLeague(league: EspnLeague, side: String, compute: Boolean): Boolean {
        if (!covers(league)) return false
        val (listAt, learnedAt) = synchronized(this) {
            noteRead(league.path)
            generationOf(league.path) to (learnedGenerations[league.path] ?: 0L)
        }
        val key = ForeignKey(league, side, listAt, learnedAt)
        return if (compute) foreignMemo(key) else foreignMemo.peek(key) ?: false
    }

    private data class ForeignKey(val league: EspnLeague, val side: String, val generation: Long, val learned: Long)

    private val foreignMemo = Memo<ForeignKey, Boolean>(FOREIGN_MEMO) { key ->
        val known = synchronized(this) {
            val list = leagues[key.league.path]?.teams ?: return@synchronized null
            list.map { it.asScoreTeam() } + learned[key.league.path]?.values.orEmpty()
        }
        known != null && !ScoreMatcher.namesAnyTeam(key.side, known, key.league in COLLEGE_LEAGUES)
    }

    /** When [league]'s list was fetched; null when it is not known. */
    @Synchronized
    fun fetchedAt(league: EspnLeague): Long? {
        noteRead(league.path)
        return leagues[league.path]?.fetchedAt
    }

    @Synchronized
    fun teams(league: EspnLeague): List<DirectoryTeam> {
        noteRead(league.path)
        return leagues[league.path]?.teams.orEmpty()
    }

    /**
     * [block]'s result with the directory facts it read (live.25, #221): each league it looked at, or asked about while
     * it was not loaded, at its generation, or every league when it read across them all. [unchangedSince] tells later
     * whether any of them was added, replaced or dropped since: until then [block] would read the same.
     */
    fun <T> reading(block: () -> T): Pair<T, Map<String, Long>> {
        val outer = reads.get()
        val mine = HashMap<String, Long>()
        reads.set(mine)
        try {
            return block() to mine
        } finally {
            reads.set(outer)
            outer?.let { all -> for ((key, at) in mine) all.putIfAbsent(key, at) }
        }
    }

    /** True when no league [read] (from [reading]) was added, replaced or dropped since. */
    @Synchronized
    fun unchangedSince(read: Map<String, Long>): Boolean = read.all { (key, at) -> generationOf(key) == at }

    // Holding the lock, so a league's generation and the list read under it go together: a list replaced between them is
    // recorded at its older generation, which only makes the reader read again.
    private fun noteRead(key: String) {
        reads.get()?.putIfAbsent(key, generationOf(key))
    }

    private fun generationOf(key: String): Long = if (key == ALL_LEAGUES) generation else leagueGenerations[key] ?: 0L

    /** [generation] for a memo that reads across every league: a [reading] block depends on them all (no lock: hot path). */
    private fun generationRead(): Long {
        val at = generation
        reads.get()?.putIfAbsent(ALL_LEAGUES, at)
        return at
    }

    /** The one team of [league] whose names include [cardSide]; null when none, several, or the league is unknown. */
    fun resolve(league: EspnLeague, cardSide: String): DirectoryTeam? {
        val entry = synchronized(this) {
            noteRead(league.path)
            leagues[league.path]
        } ?: return null
        return candidates(entry, league, cardSide).singleOrNull()?.let(entry.teams::get) ?: resolveHeaded(entry, league, cardSide)
    }

    /** The indexes of [entry]'s teams (of [league]) whose names include [cardSide], as [resolve] reads them. */
    private fun candidates(entry: Entry, league: EspnLeague, cardSide: String): List<Int> {
        fun found(keys: Set<String>) = entry.teamsNamed(keys)
        // The names layer drops a trailing bracketed group ("Celtics [HD]"), which would read "Miami (OH)"
        // as "Miami": with the brackets opened first, a side naming a team that way finds that team only.
        val opened = cardSide.replace(BRACKETS, " ")
        if (opened != cardSide) {
            val full = found(TeamLogoBook.sideKeys(opened))
            if (full.isNotEmpty()) return full
        }
        // College lists also take "St" for "State" and the reverse, as the score matcher does (P4).
        val keys = TeamLogoBook.sideKeys(cardSide).let { own ->
            if (league in COLLEGE_LEAGUES) own + own.flatMap { ScoreMatcher.collegeAlternates(it) + stateInside(it) } else own
        }
        if (keys.isEmpty()) return emptyList()
        return found(keys)
    }

    /**
     * The ESPN ids of every team of [league] that [side] may name, its city also written short or in full ([cityVariants]):
     * one, several (an ambiguous name, which [teamId] reads as none) or none, also when the list is not loaded (live.28:
     * an untagged soccer card is checked against every loaded list, [NoEspnGame]). Kept per league, side and generation.
     */
    fun teamIdsNaming(league: EspnLeague, side: String): Set<String> = idsNamingMemo(Triple(league, side, generationRead()))

    private val idsNamingMemo = Memo<Triple<EspnLeague, String, Long>, Set<String>>(HOLDING_MEMO) { (league, side, _) ->
        val entry = synchronized(this) {
            noteRead(league.path)
            leagues[league.path]
        }
        if (entry == null) emptySet() else cityVariants(side).flatMapTo(HashSet()) { variant ->
            // #1130: a side written after a league heading names its team here too, as in [resolve].
            candidates(entry, league, variant).ifEmpty { headedCandidates(entry, league, variant) }.map { entry.teams[it].id }
        }
    }

    /** Every league whose list is loaded now (a read across them all, for [reading]). */
    fun loadedLeagues(): List<EspnLeague> {
        generationRead()
        return synchronized(this) { leagues.keys.toList() }.mapNotNull(::leagueOf)
    }

    /**
     * The loaded leagues whose list holds both [first] and [second] as two different teams (#167): a card that
     * names no sport is told by its teams. Kept per pair and directory generation (no regex work per call).
     */
    fun leaguesHolding(first: String, second: String): List<EspnLeague> = holding(Triple(first, second, generationRead()))

    /**
     * [side]'s abbreviation ("SUU", "STET") when it resolves in one of [item]'s listed leagues (#167): a panel
     * line names an unmatched game's side by it. Kept per side, card leagues and directory generation.
     */
    fun abbreviationOf(item: SportsLiveItem, side: String): String? = abbreviations(Triple(side, leaguesFor(item), generationRead()))

    private val abbreviations = Memo<Triple<String, List<EspnLeague>, Long>, String?>(HOLDING_MEMO) { (side, leagues, _) ->
        leagues.firstNotNullOfOrNull { league -> resolve(league, side)?.abbreviation?.trim()?.takeIf(String::isNotEmpty) }
    }

    /**
     * [side]'s abbreviation in any loaded league (BUG-C follow-up: a card whose own league is not known): only when
     * every league that resolves it agrees on one; null otherwise. Kept per side and directory generation.
     */
    fun abbreviationAnywhere(side: String): String? = abbreviationsAnywhere(side to generationRead())

    private val abbreviationsAnywhere = Memo<Pair<String, Long>, String?>(HOLDING_MEMO) { (side, _) ->
        val loaded = synchronized(this) { leagues.keys.toList() }.mapNotNull(::leagueOf)
        loaded.mapNotNull { league -> resolve(league, side) }
            .map { it.abbreviation?.trim().orEmpty() }
            .distinct()
            .singleOrNull()
            ?.takeIf(String::isNotEmpty)
    }

    /** True when [text] is a listed team's location ("Stetson", "Southern Utah") in a loaded league: a place, not a nickname. */
    fun isLocation(text: String): Boolean = text.trim().lowercase() in locations(generationRead())

    private val locations = Memo<Long, Set<String>>(2) { _ ->
        synchronized(this) { leagues.values.flatMap { it.teams } }
            .mapNotNullTo(HashSet()) { team -> team.location?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
    }

    private val holding = Memo<Triple<String, String, Long>, List<EspnLeague>>(HOLDING_MEMO) { (first, second, _) ->
        val loaded = synchronized(this) { leagues.keys.toList() }.mapNotNull(::leagueOf)
        loaded.filter { league ->
            val a = resolve(league, first) ?: return@filter false
            val b = resolve(league, second) ?: return@filter false
            a.id != b.id
        }
    }

    /**
     * Behind [SportsLiveTitleCleanup] (live.36 T1, #682 report 53; review 682t1 B3: in [resolve], so every reader of the
     * lists agrees) a side written after a known league
     * heading ("BUNDESLIIGA BAYERN MUNCHEN") by its team ([ScoreMatcher.leagueHeadingTeam], with its guards), only in a
     * league of the heading's own sport: a card with no sport then gets one from its teams, as a plain card does.
     */
    private fun resolveHeaded(entry: Entry, league: EspnLeague, side: String): DirectoryTeam? =
        headedCandidates(entry, league, side).singleOrNull()?.let(entry.teams::get)

    // The indexes of [entry]'s teams that [side]'s team after its league heading names, as [resolveHeaded] reads them
    // (#1130: [teamIdsNaming] reads the same); empty with the switch off. #930: a side with a feed tag after it ("REAL MADRID
    // DK") names the team without the tag ([ScoreMatcher.feedTagTeam]), in any league.
    private fun headedCandidates(entry: Entry, league: EspnLeague, side: String): List<Int> {
        if (!SportsLiveTitleCleanup.on) return emptyList()
        ScoreMatcher.feedTagTeam(side)?.let { return candidates(entry, league, it) }
        val heading = EspnLeagueIndex.leadingName(side)?.first ?: return emptyList()
        if (heading.sport != league.sport) return emptyList()
        val team = ScoreMatcher.leagueHeadingTeam(side) ?: return emptyList()
        return candidates(entry, league, team)
    }

    /**
     * True when [name] is a team of one of [leagues] (#159: a game My sports cannot place by its league is
     * placed by its teams). Kept per name, leagues and directory generation (no regex work per call).
     */
    fun holdsAny(name: String, leagues: List<EspnLeague>): Boolean = holdsAnyMemo(Triple(name, leagues, generationRead()))

    private val holdsAnyMemo = Memo<Triple<String, List<EspnLeague>, Long>, Boolean>(HOLDING_MEMO) { (name, among, _) ->
        among.any { resolve(it, name) != null }
    }

    /**
     * The ESPN id of the one team of [league] that [side] names, its city also tried written short or in full
     * ("Los Angeles Clippers" is ESPN's "LA Clippers", [cityVariants]); null when the list is not loaded, or no
     * team or more than one answers. Copies of one game naming their teams differently merge by these ids (live.18).
     * Kept per league, side and directory generation.
     */
    fun teamId(league: EspnLeague, side: String): String? = teamIdMemo(Triple(league, side, generationRead()))

    private val teamIdMemo = Memo<Triple<EspnLeague, String, Long>, String?>(HOLDING_MEMO) { (league, side, _) ->
        if (fetchedAt(league) == null) null else cityVariants(side).mapNotNull { resolve(league, it)?.id }.distinct().singleOrNull()
    }

    /**
     * Both sides' teams for [item] ([first], [second] in its title order): only when every league the card
     * can be on ([EspnLeagueMap], with its college fallback) has a list, and exactly one of them resolves
     * both sides. A card no listed league covers (`soccer/all`, individual sports) gets none.
     */
    fun forCard(item: SportsLiveItem, first: String, second: String): Pair<KnownTeam, KnownTeam>? {
        val leagues = leaguesFor(item)
        if (leagues.isEmpty()) return null
        if (leagues.any { fetchedAt(it) == null }) return null
        val found = leagues.mapNotNull { league ->
            val a = resolveAnyCity(league, first) ?: return@mapNotNull null
            val b = resolveAnyCity(league, second) ?: return@mapNotNull null
            if (a.id == b.id) return@mapNotNull null
            KnownTeam(a.logo, a.abbreviation) to KnownTeam(b.logo, b.abbreviation)
        }
        // A school's men's and women's teams share their logos (#163): a "College" card on both feeds still gets them.
        return found.distinct().singleOrNull()
    }

    /**
     * [resolve] for [cardSide] as written; only when that finds no team, its city written the other way ([cityVariants]:
     * "Los Angeles Clippers" is ESPN's "LA Clippers", J4 follow-up), when exactly one team answers to it.
     */
    private fun resolveAnyCity(league: EspnLeague, cardSide: String): DirectoryTeam? =
        resolve(league, cardSide) ?: cityVariants(cardSide).drop(1).mapNotNull { resolve(league, it) }.distinctBy { it.id }.singleOrNull()

    /**
     * A stand-in game for [item] from this directory (#62, #134): its two teams (first away, second home, in the
     * card's order) and its start, when every league the card can be on has a list and exactly one of them
     * names both sides. Team pages and Follow read real ESPN teams (ids, short names) from it; null otherwise.
     */
    fun standInEvent(item: SportsLiveItem): ScoreSnapshot? {
        val (first, second) = ScoreChips.orderedSides(item) ?: return null
        val leagues = leaguesFor(item)
        if (leagues.isEmpty() || leagues.any { fetchedAt(it) == null }) return null
        val found = leagues.mapNotNull { league ->
            val a = resolve(league, first) ?: return@mapNotNull null
            val b = resolve(league, second) ?: return@mapNotNull null
            if (a.id == b.id) null else Triple(league, a, b)
        }
        val (league, away, home) = found.singleOrNull() ?: return null
        return ScoreSnapshot(
            eventId = "",
            league = league,
            startMs = item.startMs,
            timeValid = item.startHasTimeOfDay,
            state = ScoreState.PRE,
            clockText = null,
            isFinal = false,
            home = home.asScoreTeam(),
            away = away.asScoreTeam()
        )
    }

    companion object {
        /** Leagues kept in memory and on disk. */
        const val MAX_LEAGUES = 48

        /** Teams learned from scoreboards per league ([learn]), at most. */
        const val MAX_LEARNED = 1_024

        // A [reading] block's key for a read across every league (no league path has a space).
        private const val ALL_LEAGUES = "* all"

        // A [reading] block's key for [otherSportClubs].
        private const val OTHER_SPORT_CLUBS = "* clubs"

        private const val HOLDING_MEMO = 2_048
        private const val FOREIGN_MEMO = 8_192

        /** A list is fetched again after a week. */
        const val REFRESH_MS = 7L * 24 * 60 * 60 * 1000

        private val SLUG = Regex("""[a-z0-9._-]+""")
        /** "michigan st spartans" ↔ "michigan state spartans": "St" after the first word is "State" (a first "St" is Saint). */
        internal fun stateInside(key: String): Set<String> {
            val words = key.split(' ')
            if (words.size < 3) return emptySet()
            return buildSet {
                for (i in 1 until words.lastIndex) {
                    when (words[i]) {
                        "st" -> add((words.take(i) + "state" + words.drop(i + 1)).joinToString(" "))
                        "state" -> add((words.take(i) + "st" + words.drop(i + 1)).joinToString(" "))
                    }
                }
            }
        }

        // Cities addons and ESPN write either way (ESPN: "LA Clippers" but "Los Angeles Lakers").
        private val CITIES: List<Pair<String, String>> = listOf(
            "la" to "los angeles", "ny" to "new york", "nj" to "new jersey", "sf" to "san francisco",
            "kc" to "kansas city", "tb" to "tampa bay", "okc" to "oklahoma city", "gs" to "golden state",
            "sa" to "san antonio", "nola" to "new orleans", "lv" to "las vegas", "sd" to "san diego",
            "sj" to "san jose", "philly" to "philadelphia"
        )

        /** [side] as written, then with a leading city swapped between its short and full forms ("LA Clippers" ↔ "Los Angeles Clippers"). */
        internal fun cityVariants(side: String): List<String> {
            val lower = side.trim().lowercase()
            return buildList {
                add(side)
                for ((short, full) in CITIES) {
                    if (lower.startsWith("$short ")) add(full + lower.substring(short.length))
                    if (lower.startsWith("$full ")) add(short + lower.substring(full.length))
                }
            }
        }

        private val COLLEGE_LEAGUES = setOf(EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN, EspnLeagueMap.COLLEGE_FOOTBALL)
        private val PRO_LEAGUES = listOf(EspnLeagueMap.NBA, EspnLeagueMap.NFL, EspnLeagueMap.NHL, EspnLeagueMap.MLB)
        private const val SOCCER = "soccer"
        private val BRACKETS = Regex("""[\[\]()]""")

        // Team sports ESPN lists teams for; individual sports (tennis, golf, MMA, racing) have none.
        private val TEAM_SPORTS = setOf("basketball", "football", "hockey", "baseball", "soccer")

        /**
         * True when [league] has a team list worth asking for: a team sport, never `soccer/all`, never college hockey's
         * boards (#1296 r2: no list here; a card also routed to them reads its schools from the lists that have them).
         */
        fun covers(league: EspnLeague): Boolean = coversMemo.getOrPut(league) {
            league.sport in TEAM_SPORTS && league != EspnLeagueMap.SOCCER_ALL && league !in EspnLeagueMap.COLLEGE_HOCKEY_FEEDS &&
                SLUG.matches(league.sport) && SLUG.matches(league.league)
        }

        // Pure per league: kept so a veto read never runs the two Regex matches again (#152).
        private val coversMemo = java.util.concurrent.ConcurrentHashMap<EspnLeague, Boolean>()

        /** The listed leagues a card can be on: its first routed source's leagues and college fallback. */
        fun leaguesFor(item: SportsLiveItem): List<EspnLeague> {
            val source = (listOf(item) + item.alternates).firstOrNull { EspnLeagueMap.leaguesFor(it).isNotEmpty() } ?: return emptyList()
            val all = EspnLeagueMap.leaguesFor(source) + listOfNotNull(EspnLeagueMap.collegeFallbackFor(source))
            // A card that can be on soccer/all could be any club anywhere: no single list answers for it.
            if (EspnLeagueMap.SOCCER_ALL in all) return emptyList()
            return all.distinct().filter(::covers)
        }

        private fun leagueOf(path: String): EspnLeague? =
            path.split('/').takeIf { it.size == 2 }?.let { EspnLeague(it[0], it[1]) }

        /** [body], ESPN's `{sport}/{league}/teams`, as directory teams; null when unreadable. Teams without an id, name or `/i/` logo are left out. */
        fun parse(body: String, moshi: Moshi): List<DirectoryTeam>? {
            val dto = runCatching { EspnJson.guarded(moshi).adapter(EspnTeamListDto::class.java).fromJson(body) }.getOrNull() ?: return null
            val teams = dto.sports.orEmpty().flatMap { it.leagues.orEmpty() }.flatMap { it.teams.orEmpty() }
                .mapNotNull { it.team }
                .filter { it.isActive != false }
                .mapNotNull { team ->
                    val id = team.id?.trim()?.takeIf { it.isNotEmpty() && clean(it) } ?: return@mapNotNull null
                    val name = team.displayName?.trim()?.takeIf { it.isNotEmpty() && clean(it) } ?: return@mapNotNull null
                    // An /i/ logo first; a team ESPN gives only a /guid/ logo (live.18: "Coachella Valley Lakers") keeps
                    // that one, so it is still in the list (team ids, inference) and still drawn, unscaled.
                    val logos = team.logos.orEmpty().filter { logo -> logo.href?.let(::scalable) == true }
                        .ifEmpty { team.logos.orEmpty().filter { logo -> logo.href?.let(::kept) == true } }
                    val logo = (logos.firstOrNull { "default" in it.rel.orEmpty() } ?: logos.firstOrNull())?.href?.trim()
                        ?: return@mapNotNull null
                    DirectoryTeam(
                        id = id,
                        displayName = name,
                        shortName = team.shortDisplayName.field(),
                        abbreviation = team.abbreviation.field(),
                        location = team.location.field(),
                        nickname = team.name.field(),
                        logo = logo
                    )
                }
                .distinctBy { it.id }
            return teams
        }

        /** The club names of [body], as [parse] reads it, with or without a logo (#769: ESPN's EuroLeague list has none); null when unreadable. */
        fun parseNames(body: String, moshi: Moshi): List<String>? {
            val dto = runCatching { EspnJson.guarded(moshi).adapter(EspnTeamListDto::class.java).fromJson(body) }.getOrNull() ?: return null
            return dto.sports.orEmpty().flatMap { it.leagues.orEmpty() }.flatMap { it.teams.orEmpty() }
                .mapNotNull { it.team }
                .filter { it.isActive != false }
                .mapNotNull { it.displayName.field() }
                .distinct()
        }

        // Only ESPN's /i/ PNGs: they go through its image combiner at the drawn size (a /guid/ logo cannot).
        private val SCALABLE = Regex("""^https?://a\.espncdn\.com/i/[A-Za-z0-9/._-]+\.png$""")

        private fun scalable(url: String) = SCALABLE.matches(url.trim())

        // A /guid/ PNG: drawn as it is, for a team with no /i/ logo.
        private val GUID = Regex("""^https?://a\.espncdn\.com/guid/[A-Za-z0-9/._-]+\.png$""")

        private fun kept(url: String) = scalable(url) || GUID.matches(url.trim())

        private fun clean(text: String) = text.none { it == '\t' || it == '\n' || it == '\r' }

        private fun String?.field(): String? = this?.trim()?.takeIf { it.isNotEmpty() && clean(it) }

        /** One line per team, tab-separated, after a header with the fetch time. */
        internal fun encode(teams: List<DirectoryTeam>, fetchedAt: Long): String = buildString {
            append(HEADER).append('\t').append(fetchedAt).append('\n')
            teams.forEach { t ->
                append(listOf(t.id, t.displayName, t.shortName, t.abbreviation, t.location, t.nickname, t.logo)
                    .joinToString("\t") { it.orEmpty() }).append('\n')
            }
        }

        /** [encode]d text back to (fetch time, teams); null when unreadable. */
        internal fun decode(text: String): Pair<Long, List<DirectoryTeam>>? {
            val lines = text.lines()
            val header = lines.firstOrNull()?.split('\t') ?: return null
            if (header.size != 2 || header[0] != HEADER) return null
            val fetchedAt = header[1].toLongOrNull() ?: return null
            val teams = lines.drop(1).mapNotNull { line ->
                val p = line.split('\t')
                if (p.size != 7 || p[0].isEmpty() || p[1].isEmpty() || !kept(p[6])) return@mapNotNull null
                DirectoryTeam(p[0], p[1], p[2].ifEmpty { null }, p[3].ifEmpty { null }, p[4].ifEmpty { null }, p[5].ifEmpty { null }, p[6])
            }
            return if (teams.isEmpty()) null else fetchedAt to teams
        }

        private const val HEADER = "teams-v1"

        /** The app's directory, read through [TeamLogoBook.shared]. */
        val shared = TeamDirectory()
    }
}

/** The directory's files in app storage, one per league. Failure-silent: an unreadable file is a miss. */
class TeamDirectoryStore(private val dir: File) {
    private fun fileOf(league: EspnLeague) = File(dir, "${league.sport}__${league.league}.tsv")

    /** Every stored league's (league, fetch time, teams). */
    fun readAll(): List<Triple<EspnLeague, Long, List<DirectoryTeam>>> = runCatching {
        dir.listFiles { file -> file.isFile && file.name.endsWith(".tsv") }.orEmpty().mapNotNull { file ->
            val parts = file.name.removeSuffix(".tsv").split("__")
            if (parts.size != 2) return@mapNotNull null
            val league = EspnLeague(parts[0], parts[1]).takeIf(TeamDirectory::covers) ?: return@mapNotNull null
            val (at, teams) = runCatching { TeamDirectory.decode(file.readText()) }.getOrNull() ?: return@mapNotNull null
            Triple(league, at, teams)
        }.sortedBy { it.second }
    }.getOrDefault(emptyList())

    fun write(league: EspnLeague, teams: List<DirectoryTeam>, fetchedAt: Long) {
        runCatching {
            dir.mkdirs()
            val file = fileOf(league)
            val temp = File(dir, file.name + ".tmp")
            temp.writeText(TeamDirectory.encode(teams, fetchedAt))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    // #769: not a league's file (no .tsv), so it is never read as one.
    private val clubsFile get() = File(dir, "other_sport_clubs.txt")

    /** The stored clubs of [TeamDirectory.putOtherSportClubs]: their fetch time and names, or null. */
    fun readOtherSportClubs(): Pair<Long, List<String>>? = runCatching {
        val lines = clubsFile.takeIf { it.isFile }?.readLines().orEmpty()
        val at = lines.firstOrNull()?.toLongOrNull()
        val names = lines.drop(1).filter { it.isNotBlank() }
        if (at == null || names.isEmpty()) null else at to names
    }.getOrNull()

    fun writeOtherSportClubs(names: List<String>, fetchedAt: Long) {
        runCatching {
            dir.mkdirs()
            clubsFile.writeText((listOf(fetchedAt.toString()) + names).joinToString("\n"))
        }
    }

    fun delete(league: EspnLeague) {
        runCatching { fileOf(league).delete() }
    }
}

/**
 * Keeps [directory] filled (#82): loads the stored lists once, then asks ESPN for each wanted league
 * whose list is missing or a week old, one league at a time. A failed league is not asked again for
 * [RETRY_MS]. The EuroLeague's club names ([fetchNames], #769) are kept the same way. The caller decides when it may run (never while Scores is Off).
 */
class TeamDirectorySync(
    val directory: TeamDirectory,
    private val fetch: suspend (EspnLeague) -> List<DirectoryTeam>?,
    private val store: TeamDirectoryStore?,
    private val now: () -> Long,
    private val fetchNames: suspend (EspnLeague) -> List<String>? = { null }
) {
    private val mutex = Mutex()
    private var loaded = false
    private val lastAttempt = HashMap<String, Long>()

    /** Reads the stored lists into [directory], once. */
    suspend fun load() = mutex.withLock { loadLocked() }

    private fun loadLocked() {
        if (loaded) return
        loaded = true
        store?.readAll()?.forEach { (league, at, teams) ->
            directory.put(league, teams, at).forEach { store.delete(it) }
        }
        store?.readOtherSportClubs()?.let { (at, names) -> directory.putOtherSportClubs(names, at) }
    }

    /** Fetches the lists of [wanted] (at most [MAX_PER_PASS] of the listed leagues) that are missing or stale. */
    suspend fun refresh(wanted: Collection<EspnLeague>) = mutex.withLock {
        loadLocked()
        for (league in wanted.filter(TeamDirectory::covers).distinct().take(MAX_PER_PASS)) {
            val at = now()
            if (!due(directory.fetchedAt(league), league.path, at)) continue
            // Recorded once it answered: a pass cancelled mid-request (Scores turned Off) asks again next time.
            val answer = fetch(league)
            if (lastAttempt.size >= MAX_ATTEMPTS_KEPT) lastAttempt.clear()
            lastAttempt[league.path] = at
            val teams = answer?.takeIf { it.isNotEmpty() } ?: continue
            val stamp = now()
            directory.put(league, teams, stamp).forEach { store?.delete(it) }
            store?.write(league, teams, stamp)
        }
        refreshOtherSportClubs()
    }

    private suspend fun refreshOtherSportClubs() {
        val at = now()
        if (!due(directory.otherSportClubsAt(), CLUBS_KEY, at)) return
        val answer = fetchNames(EspnLeagueMap.EUROLEAGUE)
        lastAttempt[CLUBS_KEY] = at
        val names = answer?.takeIf { it.isNotEmpty() } ?: return
        val stamp = now()
        directory.putOtherSportClubs(names, stamp)
        store?.writeOtherSportClubs(names, stamp)
    }

    /** True when a list [fetched] then is missing or a week old at [at], and [key] did not fail within [RETRY_MS]. */
    private fun due(fetched: Long?, key: String, at: Long): Boolean {
        if (fetched != null && at - fetched in 0 until TeamDirectory.REFRESH_MS) return false
        val tried = lastAttempt[key]
        return tried == null || at - tried !in 0 until RETRY_MS
    }

    companion object {
        /** A league whose list failed is asked again after this long. */
        const val RETRY_MS = 60 * 60_000L
        /** Leagues checked per pass, so a screen of many soccer leagues stays bounded. */
        const val MAX_PER_PASS = TeamDirectory.MAX_LEAGUES
        private const val MAX_ATTEMPTS_KEPT = 256
        private const val CLUBS_KEY = "* clubs"
    }
}

// Tolerant DTOs for ESPN's `{sport}/{league}/teams` (#82): only what the directory reads.

@JsonClass(generateAdapter = true)
data class EspnTeamListDto(val sports: List<EspnTeamListSportDto>? = null)

@JsonClass(generateAdapter = true)
data class EspnTeamListSportDto(val leagues: List<EspnTeamListLeagueDto>? = null)

@JsonClass(generateAdapter = true)
data class EspnTeamListLeagueDto(val teams: List<EspnTeamListEntryDto>? = null)

@JsonClass(generateAdapter = true)
data class EspnTeamListEntryDto(val team: EspnTeamListTeamDto? = null)

@JsonClass(generateAdapter = true)
data class EspnTeamListTeamDto(
    val id: String? = null,
    val abbreviation: String? = null,
    val displayName: String? = null,
    val shortDisplayName: String? = null,
    val name: String? = null,
    val location: String? = null,
    val isActive: Boolean? = null,
    val logos: List<EspnTeamListLogoDto>? = null
)

@JsonClass(generateAdapter = true)
data class EspnTeamListLogoDto(val href: String? = null, val rel: List<String>? = null)
