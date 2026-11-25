package com.nuvio.tv.core.sportslive.scores

import java.time.OffsetDateTime

/** A stat as ESPN labels it: "PTS" + "19.5". */
data class PlayerStat(val label: String, val value: String)

/** The Player card's header: who, for whom, and the bio line ESPN gives (height, weight, experience). */
data class PlayerBio(
    val name: String,
    val team: String?,
    val teamLogo: String?,
    val position: String?,
    /** "21", without the "#". */
    val jersey: String?,
    val headshot: String?,
    val details: List<String>,
    /** ESPN's id and abbreviation of the player's team: a team followed from ESPN is matched by id (#550 review F1). */
    val teamId: String? = null,
    val teamAbbreviation: String? = null
)

/** One of the last games: "@ BKN", "W", "135–123" (winner first, as ESPN), and the player's key stats. */
data class PlayerGame(
    val eventId: String,
    val startMs: Long?,
    /** "@" or "vs". */
    val atVs: String?,
    val opponent: String,
    val result: String?,
    val score: String?,
    val line: List<PlayerStat>,
    /** ESPN's team id and logo of the opponent: the row's logo, and its short name from the team directory. */
    val opponentId: String? = null,
    val opponentLogo: String? = null,
    /** "Lions" (the Team page's wording, #134), when the team directory knows the opponent; else [opponent]. */
    val opponentName: String? = null,
    /** ESPN's full name of the opponent ("Brooklyn Nets"): a team followed by name is matched by it (#550 review F2). */
    val opponentFullName: String? = null
)

/** Everything a Player card (#63) shows. [lastGames] is newest first, at most [PlayerCards.LAST_GAMES]. */
data class PlayerCard(
    val bio: PlayerBio,
    /** ESPN's name for the season stats ("2026-27 regular season stats"), or null. */
    val seasonTitle: String?,
    val season: List<PlayerStat>,
    val lastGames: List<PlayerGame>
)

/** What opens a Player card: the athlete on a feed, and what the opener already knows (shown under Scores Off). */
data class PlayerCardTarget(val league: EspnLeague, val athleteId: String, val name: String, val team: String?)

/**
 * Reads ESPN's athlete and game log responses into a [PlayerCard], and decides where a card can open.
 * NBA, WNBA, NFL, NHL, MLB, soccer (not college soccer), and college basketball and football (live.20 BUG11: ESPN
 * serves their athletes and game logs in the same shape).
 */
object PlayerCards {
    const val LAST_GAMES = 5
    const val MAX_SEASON_STATS = 6
    private const val LINE_STATS = 3

    /** Whether a Player card opens for players of [league]; [competitionSlug] tells a college soccer game apart. */
    fun supports(league: EspnLeague, competitionSlug: String? = null): Boolean = when (league.sport) {
        "basketball" -> league in CARD_BASKETBALL
        "football" -> league == EspnLeagueMap.NFL || league == EspnLeagueMap.COLLEGE_FOOTBALL
        "hockey" -> league == EspnLeagueMap.NHL
        "baseball" -> league == EspnLeagueMap.MLB
        "soccer" -> !league.league.contains(COLLEGE) && competitionSlug?.contains(COLLEGE) != true
        else -> false
    }

    private const val COLLEGE = "ncaa"

    private val CARD_BASKETBALL = setOf(
        EspnLeagueMap.NBA, EspnLeagueMap.WNBA, EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN
    )

    /** The card a top performer opens, or null: no ESPN athlete id, or not a pro league. */
    fun targetFor(performer: Performer, league: EspnLeague, competitionSlug: String?, teamName: String?): PlayerCardTarget? =
        gameTarget(performer.athleteId, performer.player, league, competitionSlug, teamName ?: performer.team)

    /** The card a Box score row opens (#180), or null: no ESPN athlete id, or not a pro league. */
    fun targetFor(row: BoxScoreRow, league: EspnLeague, competitionSlug: String?, teamName: String?): PlayerCardTarget? =
        gameTarget(row.athleteId, row.player, league, competitionSlug, teamName)

    private fun gameTarget(athleteId: String?, name: String, league: EspnLeague, competitionSlug: String?, team: String?): PlayerCardTarget? {
        val id = athleteId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!supports(league, competitionSlug)) return null
        return PlayerCardTarget(league, id, name, team)
    }

    /** The card a Team page leader opens, or null: no ESPN athlete id, or not a pro league. */
    fun targetFor(leader: TeamLeader, team: TeamRef): PlayerCardTarget? {
        val id = leader.athleteId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!supports(team.league, team.event.leagueSlug)) return null
        return PlayerCardTarget(team.league, id, leader.player, team.name.takeIf { it.isNotBlank() })
    }

    /**
     * [card] with each last game's opponent by its short name ("@ Lions", as the Team page, #134), from [teams]
     * (the league's team directory) by ESPN id; a game whose opponent is not listed keeps its abbreviation.
     */
    fun namedOpponents(card: PlayerCard, teams: List<DirectoryTeam>): PlayerCard {
        if (teams.isEmpty() || card.lastGames.none { it.opponentId != null }) return card
        val byId = teams.associateBy { it.id }
        return card.copy(lastGames = card.lastGames.map { game ->
            val team = game.opponentId?.let(byId::get) ?: return@map game
            game.copy(opponentName = team.shortName ?: team.nickname ?: game.opponent)
        })
    }

    /**
     * True when [game] is spoiler-protected (tier 1 H6, #151, as on the Team page): saved for Watch later by its ESPN
     * event id, or a followed team's finished game under "Hide my teams' ..." (sides by the player's [team] name and the
     * opponent's ESPN id or names). Its result and line then stay hidden whatever the Scores setting or Reveal.
     */
    fun protects(
        protection: SpoilerProtection,
        league: EspnLeague,
        team: String?,
        game: PlayerGame,
        teamId: String? = null,
        teamAbbreviation: String? = null
    ): Boolean = protection.protects(snapshotOf(league, team, game, teamId, teamAbbreviation))

    /**
     * [game] as a finished ESPN game seen from the player's [team] ("@" puts the player's side away): what [protects]
     * checks and what Reveal result ends the protection of (#550). Each side carries its ESPN id when known (a team
     * followed from ESPN matches by id) and its full name (a team followed by name matches it strongly, "Brooklyn
     * Nets", never only "Nets").
     */
    fun snapshotOf(
        league: EspnLeague,
        team: String?,
        game: PlayerGame,
        teamId: String? = null,
        teamAbbreviation: String? = null
    ): ScoreSnapshot {
        fun side(id: String?, abbreviation: String?, full: String?, short: String?) =
            ScoreTeam(id, abbreviation, full, short, short, null, null, null, emptyList())
        val own = side(teamId, teamAbbreviation, team, team)
        val opponent = side(
            game.opponentId, game.opponent,
            game.opponentFullName ?: game.opponentName ?: game.opponent, game.opponentName ?: game.opponent
        )
        val away = game.atVs == "@"
        return ScoreSnapshot(
            eventId = game.eventId, league = league, startMs = game.startMs, state = ScoreState.POST, clockText = null,
            isFinal = true, home = if (away) opponent else own, away = if (away) own else opponent
        )
    }

    /** The card, or null when the athlete response names no player. [gameLog] null: no last games. */
    fun parse(athlete: EspnAthleteResponseDto, gameLog: EspnGameLogDto?, sport: String): PlayerCard? {
        val dto = athlete.athlete ?: return null
        val name = dto.displayName.clean() ?: dto.shortName.clean() ?: return null
        val bio = PlayerBio(
            name = name,
            team = dto.team?.displayName.clean() ?: dto.team?.abbreviation.clean(),
            teamLogo = dto.team?.logos.orEmpty().firstNotNullOfOrNull { it.href.clean() },
            position = dto.position?.displayName.clean() ?: dto.position?.abbreviation.clean(),
            jersey = dto.jersey.clean()?.removePrefix("#"),
            headshot = dto.headshot?.href.clean(),
            details = listOfNotNull(dto.displayHeight.clean(), dto.displayWeight.clean(), dto.displayExperience.clean()),
            teamId = dto.team?.id.clean(),
            teamAbbreviation = dto.team?.abbreviation.clean()
        )
        val season = dto.statsSummary?.statistics.orEmpty().mapNotNull { stat ->
            val label = stat.abbreviation.clean() ?: return@mapNotNull null
            val value = stat.displayValue.clean() ?: return@mapNotNull null
            PlayerStat(label, value)
        }.take(MAX_SEASON_STATS)
        return PlayerCard(
            bio = bio,
            seasonTitle = dto.statsSummary?.displayName.clean(),
            season = season,
            lastGames = gameLog?.let { lastGames(it, sport) }.orEmpty()
        )
    }

    /** The newest [LAST_GAMES] games of the log (every season type, by date), each with its key stat line. */
    internal fun lastGames(log: EspnGameLogDto, sport: String): List<PlayerGame> {
        val labels = log.labels.orEmpty()
        val names = log.names.orEmpty()
        val columns = lineColumns(names, sport)
        val rows = HashMap<String, List<String>>()
        log.seasonTypes.orEmpty().forEach { type ->
            type.categories.orEmpty().forEach { category ->
                category.events.orEmpty().forEach { row ->
                    val id = row.eventId ?: return@forEach
                    row.stats?.let { rows.putIfAbsent(id, it) }
                }
            }
        }
        return log.events.orEmpty().values.mapNotNull { event ->
            val id = event.id.clean() ?: return@mapNotNull null
            val opponent = event.opponent?.abbreviation.clean() ?: event.opponent?.displayName.clean() ?: return@mapNotNull null
            val stats = rows[id].orEmpty()
            PlayerGame(
                eventId = id,
                startMs = event.gameDate?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
                atVs = event.atVs.clean(),
                opponent = opponent,
                result = event.gameResult.clean(),
                score = event.score.clean()?.let { ownScoreFirst(event.gameResult.clean(), it) },
                opponentId = event.opponent?.id.clean(),
                opponentFullName = event.opponent?.displayName.clean(),
                opponentLogo = event.opponent?.logo.clean(),
                line = columns.mapNotNull { index ->
                    val label = labels.getOrNull(index).clean() ?: return@mapNotNull null
                    val value = stats.getOrNull(index).clean() ?: return@mapNotNull null
                    PlayerStat(label, value)
                }
            )
        }
            .sortedByDescending { it.startMs ?: Long.MIN_VALUE }
            .take(LAST_GAMES)
    }

    // A game's key stats per kind of player, by ESPN column name. The kind is the group whose first column
    // comes first in the log: a quarterback's log opens with passing, a receiver's with receptions, a
    // goalie's or pitcher's with their own columns.
    private val LINES: Map<String, List<List<String>>> = mapOf(
        "basketball" to listOf(listOf("points", "totalRebounds", "assists")),
        "football" to listOf(
            listOf("passingYards", "passingTouchdowns", "interceptions"),
            listOf("rushingYards", "rushingTouchdowns", "rushingAttempts"),
            listOf("receptions", "receivingYards", "receivingTouchdowns"),
            listOf("totalTackles", "sacks", "interceptions")
        ),
        "hockey" to listOf(
            listOf("goals", "assists", "plusMinus"),
            listOf("saves", "goalsAgainst", "savePct")
        ),
        "baseball" to listOf(
            listOf("hits", "homeRuns", "RBIs"),
            listOf("innings", "strikeouts", "earnedRuns")
        ),
        "soccer" to listOf(
            listOf("totalGoals", "goalAssists", "totalShots"),
            listOf("saves", "goalsConceded")
        )
    )

    /** The column indexes of a game's key stat line: the player's group, else the first columns. */
    internal fun lineColumns(names: List<String>, sport: String): List<Int> {
        val groups = LINES[sport].orEmpty()
            .map { group -> group.map(names::indexOf).filter { it >= 0 } }
            .filter { it.isNotEmpty() }
        val group = groups.minByOrNull { it.min() }
        return group ?: names.indices.take(LINE_STATS).toList()
    }

    private val SCORE = Regex("""^(\d+)\s*-\s*(\d+)(.*)$""")

    /**
     * [score] with the player's team first, as the Team page shows it ("L 93–105", QA pass 3): ESPN's game log
     * gives the winner's score first ("105-93" for a loss), so a loss is turned round. A draw, an unknown
     * result or a score that is not two numbers is kept as given. Anything after the numbers ("F/13") stays.
     */
    internal fun ownScoreFirst(result: String?, score: String): String {
        val match = SCORE.find(score.trim()) ?: return score.replace('-', '–')
        val (a, b, rest) = match.destructured
        val high = maxOf(a.toInt(), b.toInt())
        val low = minOf(a.toInt(), b.toInt())
        val (first, second) = when (result?.uppercase()) {
            "W" -> high to low
            "L" -> low to high
            else -> a.toInt() to b.toInt()
        }
        return "$first–$second$rest"
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}
