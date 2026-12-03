package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import com.nuvio.tv.core.sportslive.SportsLiveTeams
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnDay
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreCard
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoreTeam
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ClaimedCatalog
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.domain.model.SportsLiveKind
import java.time.ZoneId

/**
 * live.29 step 9 (#534): the captured inputs a nightly series replays, one [Step] per feed-lab pass (15 min) or per poll
 * (30 s, a finer replay): the addons' raw listings (catalogs and their metas), ESPN's boards (events), each league's feed
 * condition and the spine's state. Nothing derived is captured: at each step the replay runs the app's own describe
 * ([SportsLiveItemBucketer.describeCatalog]: live marks, emoji, catalog fallback, time parse, stated dates), bucketer and
 * [ScoreMatcher], so the classic projection ([NightlyClassic]) and the truth pass ([NightlySeries]) both read real code.
 * `row` lines are a fallback for rows already described (no describe on either side): the outputs count and flag them.
 *
 * This file and [NightlyClassic] use only APIs that live.28 already had: the parity script
 * (tools/nightly/parity-classic.sh, private side) compiles them on the live.28 tag to replay the same series through
 * live.28's classic code. Keep live.29 types out of them.
 *
 * Text, one item per line; blank lines and `#` comments skipped; a malformed line fails with its line number and never
 * echoes its content:
 * ```
 * series zone=America/New_York
 * step <atMs> [spine=UP|WARMING|DEGRADED|DOWN] [feeds=ANSWERED|WAITING|FAILING|PAUSED]
 * feed <sport/league> <ANSWERED|WAITING|FAILING|PAUSED>
 * catalog <id> [addon=<id>] [kind=EVENTS|CHANNELS|REPLAY] [type=<api type>] name=<rest of line>
 * meta <key> catalog=<id> [info=<releaseInfo>] [released=<ISO time>] [genres=<a,b>] [desc=<text>] title=<rest of line>
 * event <id> <sport/league> <PRE|IN|POST|OFF> <startMs|-> [final=0|1] [resume=0|1] home=<name> away=<name>
 * row <key> [live=0|1] [clock=0|1] [start=<ms>|-] [timed=0|1] [sport=<word>] [kind=EVENTS|CHANNELS|REPLAY] [addon=<id>] title=<rest of line>
 * ```
 * A value's spaces are written `%20` (a comma in a genre `%2C`). Keys (meta and row) are unique within a step (a
 * converter writes a hash, never an addon's id). A `catalog` line comes before its metas; catalog ids are unique within a
 * step (a repeated id fails the parse; a converter makes ids from addon and catalog, hashed).
 */
internal object NightlySeriesFormat {

    class Series(val zone: ZoneId, val steps: List<Step>)

    class Step(
        val atMs: Long,
        /** A `SpineState` name. */
        val spine: String,
        /** The `SpineFeedCondition` name of every league [feeds] does not name. */
        val feedDefault: String,
        /** League path → `SpineFeedCondition` name. */
        val feeds: Map<String, String>,
        val events: List<Event>,
        val rows: List<Row>,
        val catalogs: List<Catalog> = emptyList(),
        val metas: List<RawMeta> = emptyList()
    )

    class Catalog(val id: String, val addon: String, val kind: SportsLiveKind, val type: String, val name: String)

    /** One raw meta as its addon lists it (the fields describe reads). */
    class RawMeta(
        val key: String,
        val catalog: String,
        val title: String,
        val releaseInfo: String?,
        val released: String?,
        val genres: List<String>,
        val description: String?
    )

    class Event(
        val id: String,
        val league: EspnLeague,
        val state: ScoreState,
        val startMs: Long?,
        val isFinal: Boolean,
        val mayResume: Boolean,
        val home: String,
        val away: String
    )

    class Row(
        val key: String,
        val addon: String,
        val title: String,
        val sport: String?,
        val kind: SportsLiveKind,
        val live: Boolean,
        val byClock: Boolean,
        val startMs: Long?,
        val timed: Boolean
    )

    /** `SpineState` and `SpineFeedCondition` names (live.29 types, kept as text here; a test pins them to the enums). */
    val SPINE_STATES = setOf("UP", "WARMING", "DEGRADED", "DOWN")
    val FEED_CONDITIONS = setOf("WAITING", "ANSWERED", "FAILING", "PAUSED")

    private val STATES = setOf("PRE", "IN", "POST", "OFF")
    private val SPACE = Regex("\\s+")
    private val ESCAPE = Regex("%([0-9A-Fa-f]{2})")

    fun parse(text: String): Series {
        var zone: ZoneId? = null
        val steps = ArrayList<Step>()
        var current: Step? = null
        var feeds = LinkedHashMap<String, String>()
        var events = ArrayList<Event>()
        var rows = ArrayList<Row>()
        var catalogs = LinkedHashMap<String, Catalog>()
        var metas = ArrayList<RawMeta>()
        val keys = HashSet<String>()
        fun close() {
            val step = current ?: return
            steps += Step(step.atMs, step.spine, step.feedDefault, feeds, events, rows, catalogs.values.toList(), metas)
        }
        text.lines().forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            fun bad(): Nothing = throw IllegalArgumentException("series line ${index + 1} is malformed")
            val parts = line.split(SPACE)
            when (parts[0]) {
                "series" -> {
                    if (zone != null || current != null) bad()
                    val f = fields(parts.drop(1)) { bad() }
                    zone = try {
                        ZoneId.of(f["zone"] ?: bad())
                    } catch (e: Exception) {
                        bad()
                    }
                }
                "step" -> {
                    if (zone == null || parts.size < 2) bad()
                    val at = parts[1].toLongOrNull() ?: bad()
                    if (current != null && at <= current!!.atMs) bad()
                    val f = fields(parts.drop(2)) { bad() }
                    val spine = f["spine"] ?: "UP"
                    val feedDefault = f["feeds"] ?: "ANSWERED"
                    if (spine !in SPINE_STATES || feedDefault !in FEED_CONDITIONS || f.keys.any { it != "spine" && it != "feeds" }) bad()
                    close()
                    current = Step(at, spine, feedDefault, emptyMap(), emptyList(), emptyList())
                    feeds = LinkedHashMap()
                    events = ArrayList()
                    rows = ArrayList()
                    catalogs = LinkedHashMap()
                    metas = ArrayList()
                    keys.clear()
                }
                "feed" -> {
                    if (current == null || parts.size != 3 || parts[2] !in FEED_CONDITIONS) bad()
                    league(parts[1]) ?: bad()
                    feeds[parts[1]] = parts[2]
                }
                "event" -> {
                    if (current == null || parts.size < 5 || parts[3] !in STATES) bad()
                    val league = league(parts[2]) ?: bad()
                    val start = if (parts[4] == "-") null else (parts[4].toLongOrNull() ?: bad())
                    val f = fields(parts.drop(5)) { bad() }
                    if (f.keys.any { it !in EVENT_FIELDS }) bad()
                    events += Event(
                        id = parts[1],
                        league = league,
                        state = ScoreState.valueOf(parts[3]),
                        startMs = start,
                        isFinal = flag(f["final"]) { bad() },
                        mayResume = flag(f["resume"]) { bad() },
                        home = decode(f["home"] ?: bad()),
                        away = decode(f["away"] ?: bad())
                    )
                }
                "row" -> {
                    if (current == null || parts.size < 3) bad()
                    val at = line.indexOf(" title=")
                    if (at < 0) bad()
                    val title = line.substring(at + " title=".length).trim()
                    val head = line.substring(0, at).split(SPACE)
                    if (head.size < 2) bad()
                    val key = head[1]
                    if (title.isEmpty() || key.startsWith("title=") || !keys.add(key)) bad()
                    val f = fields(head.drop(2)) { bad() }
                    if (f.keys.any { it !in ROW_FIELDS }) bad()
                    val start = f["start"]?.let { if (it == "-") null else (it.toLongOrNull() ?: bad()) }
                    val kind = f["kind"]?.let { name -> SportsLiveKind.values().firstOrNull { it.name == name } ?: bad() }
                        ?: SportsLiveKind.EVENTS
                    rows += Row(
                        key = key,
                        addon = f["addon"] ?: "s",
                        title = title,
                        sport = f["sport"]?.takeIf { it != "-" }?.let(::decode),
                        kind = kind,
                        live = flag(f["live"]) { bad() },
                        byClock = flag(f["clock"]) { bad() },
                        startMs = start,
                        timed = f["timed"]?.let { flag(it) { bad() } } ?: (start != null)
                    )
                }
                "catalog" -> {
                    if (current == null || parts.size < 3) bad()
                    val (head, name) = titled(line, " name=") { bad() }
                    val id = head[1]
                    if (id in catalogs) bad()
                    val f = fields(head.drop(2)) { bad() }
                    if (f.keys.any { it !in CATALOG_FIELDS }) bad()
                    val kind = f["kind"]?.let { k -> SportsLiveKind.values().firstOrNull { it.name == k } ?: bad() }
                        ?: SportsLiveKind.EVENTS
                    catalogs[id] = Catalog(id, f["addon"] ?: "s", kind, f["type"] ?: "sport", name)
                }
                "meta" -> {
                    if (current == null || parts.size < 3) bad()
                    val (head, title) = titled(line, " title=") { bad() }
                    val key = head[1]
                    if (!keys.add(key)) bad()
                    val f = fields(head.drop(2)) { bad() }
                    if (f.keys.any { it !in META_FIELDS }) bad()
                    val catalog = f["catalog"]?.takeIf { it in catalogs } ?: bad()
                    metas += RawMeta(
                        key = key,
                        catalog = catalog,
                        title = title,
                        releaseInfo = f["info"]?.let(::decode),
                        released = f["released"]?.let(::decode),
                        genres = f["genres"]?.split(',')?.map(::decode).orEmpty(),
                        description = f["desc"]?.let(::decode)
                    )
                }
                else -> bad()
            }
        }
        close()
        return Series(zone ?: ZoneId.of("UTC"), steps)
    }

    private val EVENT_FIELDS = setOf("final", "resume", "home", "away")
    private val ROW_FIELDS = setOf("live", "clock", "start", "timed", "sport", "kind", "addon")
    private val CATALOG_FIELDS = setOf("addon", "kind", "type")
    private val META_FIELDS = setOf("catalog", "info", "released", "genres", "desc")

    /** [line] split at [marker]: the tokens before it (the head word and an id at least) and the rest, not empty. */
    private fun titled(line: String, marker: String, bad: () -> Nothing): Pair<List<String>, String> {
        val at = line.indexOf(marker)
        if (at < 0) bad()
        val rest = line.substring(at + marker.length).trim()
        val head = line.substring(0, at).split(SPACE)
        if (head.size < 2 || rest.isEmpty()) bad()
        return head to rest
    }

    /**
     * The step's items as the app holds them after a load: each raw catalog through the app's own describe (of the code
     * version that runs this), then the pre-described `row` lines. Item ids are the series keys.
     */
    fun items(step: Step): List<SportsLiveItem> {
        val described = step.catalogs.flatMap { catalog ->
            val metas = step.metas.filter { it.catalog == catalog.id }.map(::metaOf)
            if (metas.isEmpty()) return@flatMap emptyList<SportsLiveItem>()
            val descriptor = CatalogDescriptor(type = ContentType.UNKNOWN, rawType = catalog.type, id = catalog.id, name = catalog.name)
            val addon = Addon(
                id = catalog.addon, name = catalog.addon, version = "0", description = null, logo = null,
                baseUrl = "https://example.invalid", catalogs = listOf(descriptor), types = emptyList(), resources = emptyList()
            )
            val claimed = ClaimedCatalog(addon, descriptor, "${catalog.addon}|${catalog.type}|${catalog.id}", catalog.kind)
            SportsLiveItemBucketer.describeCatalog(metas, claimed, step.atMs)
        }
        return described + step.rows.map(::item)
    }

    private fun metaOf(raw: RawMeta) = MetaPreview(
        id = raw.key, type = ContentType.UNKNOWN, rawType = "sport", name = raw.title, poster = null,
        posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = raw.description,
        releaseInfo = raw.releaseInfo, imdbRating = null, genres = raw.genres, released = raw.released
    )

    private fun fields(tokens: List<String>, bad: () -> Nothing): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (token in tokens) {
            val eq = token.indexOf('=')
            if (eq <= 0 || eq == token.length - 1) bad()
            if (out.put(token.substring(0, eq), token.substring(eq + 1)) != null) bad()
        }
        return out
    }

    private fun flag(value: String?, bad: () -> Nothing): Boolean = when (value) {
        null, "0" -> false
        "1" -> true
        else -> bad()
    }

    private fun league(path: String): EspnLeague? {
        val sport = path.substringBefore('/', "")
        val league = path.substringAfter('/', "")
        if (sport.isEmpty() || league.isEmpty() || '/' in league) return null
        return EspnLeague(sport, league)
    }

    private fun decode(text: String): String = ESCAPE.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }

    /** [row] as the app holds it after its catalog was described (the converter keeps what describe set). */
    fun item(row: Row): SportsLiveItem {
        val channel = row.kind == SportsLiveKind.CHANNELS
        return SportsLiveItem(
            meta = MetaPreview(
                id = row.key, type = ContentType.UNKNOWN, rawType = "sport", name = row.title, poster = null,
                posterShape = PosterShape.LANDSCAPE, background = null, logo = null, description = null,
                releaseInfo = null, imdbRating = null, genres = listOfNotNull(row.sport)
            ),
            addonId = row.addon, addonName = row.addon, addonBaseUrl = "https://example.invalid", catalogKey = "series",
            catalogName = "Live", kind = row.kind, isLive = row.live, isChannel = channel, startMs = row.startMs,
            sport = row.sport, startHasTimeOfDay = row.startMs != null && row.timed,
            teams = if (channel) SportsLiveTeams.parseBracketed(row.title) else SportsLiveTeams.parse(row.title),
            liveByClock = row.byClock
        )
    }

    fun snapshot(event: Event): ScoreSnapshot = ScoreSnapshot(
        eventId = event.id,
        league = event.league,
        startMs = event.startMs,
        state = event.state,
        clockText = null,
        isFinal = event.isFinal,
        home = team(event.home),
        away = team(event.away),
        mayResume = event.mayResume
    )

    private fun team(name: String) = ScoreTeam(
        id = null, abbreviation = null, displayName = name, shortDisplayName = name, name = name, location = null,
        logo = null, score = null, linescores = emptyList()
    )

    /**
     * The event [card] (a merged row) is matched to at [step]: the app's [ScoreMatcher] on the step's events of the
     * leagues its sources route to ([EspnLeagueMap.leaguesFor]); null when none (or it is no game). #751: a card with no
     * start the matcher leaves alone takes today's sole final ([ScoreMatcher.soleFinalToday], as the app); one no stated
     * sport routes (the app routes it by its teams, which the series does not hold) reads every board of the step, every
     * answered board counts as loaded and no team list holds the pair: never fewer finals than the app takes.
     */
    fun attach(step: Step, card: SportsLiveItem, matcher: ScoreMatcher): Event? {
        val scoreCard = ScoreCard.from(card) ?: return null
        val paths = (listOf(card) + card.alternates).flatMap { EspnLeagueMap.leaguesFor(it) }.mapTo(HashSet()) { it.path }
        val candidates = step.events.filter { it.league.path in paths }
        val hit = candidates.takeIf { it.isNotEmpty() }?.let { matcher.match(scoreCard, it.map(::snapshot), step.atMs) }
            ?: soleFinalToday(step, scoreCard, candidates.ifEmpty { step.events })
            ?: return null
        return step.events.firstOrNull { it.id == hit.eventId }
    }

    private fun soleFinalToday(step: Step, card: ScoreCard, among: List<Event>): ScoreSnapshot? {
        if (card.startMs != null || among.isEmpty()) return null
        val today = EspnDay.of(step.atMs)
        val answered = { league: EspnLeague -> (step.feeds[league.path] ?: step.feedDefault) == "ANSWERED" }
        return STRICT.soleFinalToday(card, among.map(::snapshot), step.events.map(::snapshot), emptyList(), today) { league, _ -> answered(league) }
    }

    private val STRICT = ScoreMatcher({ ZoneId.of("UTC") }, minScore = ScoreMatcher.BOTH_STRONG)
}
