package com.nuvio.tv.core.sportslive

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.sportslive.scores.EspnLeague
import com.nuvio.tv.core.sportslive.scores.EspnLeagueIndex
import com.nuvio.tv.core.sportslive.scores.EspnLeagueMap
import com.nuvio.tv.core.sportslive.scores.ScoreMatcher
import com.nuvio.tv.domain.model.FollowedTeam
import com.nuvio.tv.domain.model.SportsLiveItem
import java.text.Normalizer

/** Display names of the two sides of a game, rankings removed. */
data class TeamPair(val home: String, val away: String)

/** Parses and matches team names in event titles; shared by My Teams and one-card-per-game. */
object SportsLiveTeams {
    // Every load folds the same few thousand names many times over (#152). First, so it is set before any other initialiser runs.
    private val normalised = Memo(8_192) { team: String -> normaliseUncached(team) }

    // In order of preference. " at " / " @ " put the home side second. " x " (Portuguese and Spanish, #165)
    // counts only between proper words ([isWordSeparatorAt]). live.29 step 3: French, German and Spanish/Portuguese
    // "contre", "gegen", "contra".
    private val SEPARATORS = listOf(" vs ", " vs. ", " v ", " at ", " @ ", X_SEPARATOR, " contre ", " gegen ", " contra ", " - ")
    private val AWAY_FIRST = setOf(" at ", " @ ")
    private val LEADING_RANK = Regex("^\\d+\\s+")
    private val WHITESPACE = Regex("\\s+")
    // "AC" after the name too (TV report #5: ESPN's "Le Havre AC" is the addons' "Le Havre"), as "AC Milan" before it.
    private val CLUB_SUFFIXES = setOf("fc", "sc", "cf", "afc", "ac")
    // Leading club tags ("AC Milan", "AS Roma", "VfB Stuttgart", "1. FC Köln"): addons and ESPN differ
    // on them. "SC" and "CA" are left alone ("SC State" is a college).
    // Basketball clubs' "KK", "BC", "BK" (live.18: "KK Crvena zvezda" is "Crvena Zvezda Beograd"'s club).
    // German "SG" (live.23: addons' "SG Dynamo Dresden" is ESPN's "Dynamo Dresden").
    private val CLUB_PREFIXES = setOf("fc", "afc", "cf", "ac", "as", "ss", "ssc", "rc", "cd", "sv", "sg", "vfb", "vfl", "tsg", "kk", "bc", "bk")
    // "Celtics [HD]", "76ers (2026-11-10 19:00:05)": a trailing bracketed group is not part of the name.
    private val TRAILING_GROUP = Regex("""\s*[\[(][^\[\]()]*[\])]\s*$""")

    // "(W)", "(Women)", "(U21)", "[U21]", "U21", "U-21", "Under 21", "U21s", "Sub-17", "Sub 17" (#165): they tell
    // teams apart, so they stay part of the name. An unbracketed youth form is written "u21" in a normalised name.
    private val QUALIFIER = Regex(
        """\s*(\((w|women|u\d+)\)|\[u\d+]|\b(u|under|sub)[- ]?(\d{1,2})s?)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val BRACKET_GROUP = Regex("""\[([^\[\]]*)]""")

    /**
     * A game named inside a channel's `[...]` group ("US| PEACOCK PPV 004 [Celtics vs. 76ers (...)]");
     * the rest of a channel name is never parsed, so "Sky Sports - HD" stays null.
     */
    fun parseBracketed(channelName: String): TeamPair? =
        BRACKET_GROUP.findAll(channelName).firstNotNullOfOrNull { parse(it.groupValues[1]) }

    fun parse(name: String): TeamPair? = parseWritten(name)?.let { (first, second, awayFirst) ->
        if (awayFirst) TeamPair(home = second, away = first) else TeamPair(first, second)
    }

    /**
     * The game's two sides in the order [name] writes them, as [parse] reads it ("Castilla at Real Madrid":
     * Castilla, then Real Madrid); for a channel, the bracketed game's. Null when it names no game.
     */
    fun writtenOrder(name: String, bracketed: Boolean = false, withCompetition: Boolean = false): Pair<String, String>? {
        val written = if (bracketed) {
            BRACKET_GROUP.findAll(name).firstNotNullOfOrNull { parseWritten(it.groupValues[1], withCompetition) }
        } else {
            parseWritten(name, withCompetition)
        }
        return written?.let { it.first to it.second }
    }

    /**
     * First side, second side, and whether the separator puts the away side first (" at ", " @ "). A
     * tournament written before the game ("Premier League - Arsenal vs Chelsea") or after it ("Arsenal vs
     * Chelsea - Matchday 5") is not part of a side; " - " alone splits only two team-like sides, so "ATP 250 -
     * Stockholm Open" names no game ([isTeamLike]). A side is its team's name alone ([SportsLiveDisplayText.teamSide]:
     * "Espanyol Spain La Liga Football download free" is "Espanyol", #210); [withCompetition] keeps the competition
     * written after it, for the caller to read.
     */
    private fun parseWritten(title: String, withCompetition: Boolean = false): Triple<String, String, Boolean>? {
        // live.29 step 3: what an addon wraps around the game (a live marker in another language, a kick-off clock, a
        // catch-up or date/time tail, text read in the wrong encoding) is no part of a side.
        val name = SportsLiveTitleNoise.clean(title)
        for (separator in SEPARATORS) {
            val index = name.indexOf(separator, ignoreCase = true)
            if (index < 0) continue
            if (separator == X_SEPARATOR && !isWordSeparatorAt(name, index)) continue
            val dash = separator == DASH
            var firstText = name.substring(0, index)
            var secondText = name.substring(index + separator.length)
            // live.36 T1 (#984): "Quarterfinal vs A vs. B", "<league> vs A vs. B": a heading written as the first side of a
            // whole game is no side; the game after it is read.
            if (SportsLiveTitleCleanup.on && !dash) gameAfterHeading(firstText, secondText, withCompetition)?.let { return it }
            if (!dash) {
                // A tournament before the first side, or a stage after the second, is dropped.
                firstText = firstText.substringAfterLast(DASH)
                secondText = secondText.substringBefore(DASH)
            }
            // "LIVE: Qatar U17" (#165): the addon's live marker is no part of the first side.
            firstText = withoutLivePrefix(firstText)
            val firstWritten = display(firstText)
            val secondWritten = display(secondText)
            if (firstWritten.isEmpty() || secondWritten.isEmpty()) continue
            val first = SportsLiveDisplayText.teamSide(firstWritten)
            val second = SportsLiveDisplayText.teamSide(secondWritten)
            if (dash && (!isTeamLike(first) || !isTeamLike(second))) continue
            // "ATP 250 vs Stockholm Open" (F4): a tournament written as a game, no side a team, names no game.
            if (!isTeamLike(first) && !isTeamLike(second)) continue
            return if (withCompetition) {
                Triple(firstWritten, secondWritten, separator in AWAY_FIRST)
            } else {
                Triple(first, second, separator in AWAY_FIRST)
            }
        }
        return null
    }

    /**
     * live.36 T1 ([SportsLiveTitleCleanup]): the game written after [heading] ("Fútbol UEFA Champions League vs
     * Galatasaray vs. Aston Villa": Galatasaray, Aston Villa) when [rest] reads as a whole game itself and [heading] is
     * no team: no team-like word ([isTeamLike]: "Quarterfinal", "... League", "2026 Davis Cup Tennis"), an ESPN league
     * name, or a sport word at its end ("College Basketball"). Null otherwise, so several games in one row ("DAL vs SEA
     * VGK vs. LA") and doubles rows keep today's reading. A heading that names a squad (women's, youth, reserves) gives
     * none either: its game would read as the senior one (unsure, so no game, as before).
     */
    private fun gameAfterHeading(heading: String, rest: String, withCompetition: Boolean): Triple<String, String, Boolean>? {
        if (VERSUS.find(rest) == null) return null
        val text = withoutLivePrefix(heading).trim()
        if (text.isEmpty() || SportsLiveSquad.ofCompetition(text) != null) return null
        // Review 682t1 B1: a women's or youth league by its name ("Liga F", "Premier League 2": the under-21 league), or
        // any small number in the heading, may be a squad the words do not say: no game, as before.
        if (text.split(' ').any { it.isNotEmpty() && it.length <= 2 && it.all(Char::isDigit) }) return null
        val league = EspnLeagueIndex.find(text) ?: EspnLeagueIndex.leadingName(text)?.first
        if (league != null && ScoreMatcher.isSquadLeague(league)) return null
        val lastWord = text.substringAfterLast(' ')
        val isHeading = !isTeamLike(text) || EspnLeagueIndex.leadingName(text) != null || SportsLiveSportKind.isPlainSportWord(lastWord)
        if (!isHeading) return null
        return parseWritten(rest, withCompetition)
    }

    /**
     * The two parts of a title written as a game whose sides are both no team ("ATP 250 vs Stockholm Open", F4:
     * a tournament and its event), for display; null when [title] has no "vs" / "v" or either part reads as a team.
     */
    fun nonGamePair(title: String): Pair<String, String>? {
        val parts = VERSUS.split(title, limit = 2).map { it.trim() }
        if (parts.size != 2 || parts.any { it.isEmpty() }) return null
        return (parts[0] to parts[1]).takeIf { (first, second) -> !isTeamLike(first) && !isTeamLike(second) }
    }

    private val VERSUS = Regex("""\s+v(?:s\.?|\.)?\s+""", RegexOption.IGNORE_CASE)

    private const val DASH = " - "
    private const val X_SEPARATOR = " x "

    /**
     * Whether the " x " at [index] of [name] separates two sides (#165): the words either side of it are proper
     * words (two or more characters, or one capital letter), so a stray lone "x" never splits a title. A name
     * like "Xavier" is never touched: it has no spaces round its x.
     */
    private fun isWordSeparatorAt(name: String, index: Int): Boolean {
        val before = name.substring(0, index).trimEnd().substringAfterLast(' ')
        val after = name.substring(index + X_SEPARATOR.length).trimStart().substringBefore(' ')
        return isProperWord(before) && isProperWord(after)
    }

    private fun isProperWord(word: String): Boolean =
        word.any(Char::isLetterOrDigit) && (word.length >= 2 || word[0].isUpperCase())

    /** [side] without a leading "LIVE:" / "LIVE |" marker (#165); plain string checks, no regex (#152). */
    private fun withoutLivePrefix(side: String): String {
        val text = side.trimStart()
        val start = text.indexOfFirst(Char::isLetter)
        // At most an emoji or a bullet before it ("🔴 LIVE:").
        if (start < 0 || start > 4 || !text.regionMatches(start, "live", 0, 4, ignoreCase = true)) return side
        val rest = text.substring(start + 4).trimStart()
        if (rest.isEmpty() || (rest[0] != ':' && rest[0] != '|')) return side
        return rest.substring(1).trim().ifEmpty { side }
    }

    /**
     * Whether [side] reads as a team or player rather than a tournament, round or session: it has a letter,
     * no event word ("Open", "Cup", "Grand Prix", "Round", "Qualifying"...) and no long number ("250", "2026").
     */
    fun isTeamLike(side: String): Boolean {
        val text = side.trim()
        if (text.none { it.isLetter() }) return false
        val lower = text.lowercase()
        if (EVENT_WORDS.containsMatchIn(lower)) return false
        return lower.split(WHITESPACE).none { token -> token.length >= 3 && token.all(Char::isDigit) }
    }

    private val EVENT_WORDS = Regex(
        """\b(atp|wta|itf|challenger|open|masters|grand prix|gp|championships?|tournament|tour|trophy|cup|series|""" +
            """round|qualifying|qualifiers?|finals?|semi-?finals?|quarter-?finals?|stage|group|matchday|week|day|""" +
            """race|practice|session|sprint|highlights|replay|league|ufc|wwe|pga|lpga|f1|formula|nascar|motogp|""" +
            """olympics?|world|games)\b"""
    )

    /**
     * A team name for comparison: lowercase; small raised letters made plain ("ᴸᴵⱽᴱ" marks dropped);
     * "&" read as "and" and other punctuation as a space ("St. Louis" = "St Louis"); leading rank and
     * club tags/suffixes removed; a (W)/U21 qualifier kept at the end.
     */
    fun normalise(team: String): String = normalised(team)

    @VisibleForTesting
    internal fun normaliseUncached(team: String): String {
        val cleaned = plainLetters(SportsLiveSmallLetters.plain(clean(team)).lowercase())
        // A qualifier is set aside so "Arsenal FC (W)" still loses its club suffix: "arsenal (w)".
        val qualifier = QUALIFIER.find(cleaned)
        val base = if (qualifier == null) cleaned else cleaned.substring(0, qualifier.range.first)
        // A possessive joins its word ("St. John's" is "st johns", as addons write it), before punctuation splits; so does
        // an apostrophe inside a word (live.29 step 3: "Hawai'i" is "hawaii", "O'Connell" is "oconnell").
        val words = base.replace("&", " and ").replace(INNER_APOSTROPHE, "").replace(POSSESSIVE, "s").replace(PUNCTUATION, " ").trim()
        val tokens = words.replace(LEADING_RANK, "").split(WHITESPACE).filter { it.isNotEmpty() }.map { EXONYMS[it] ?: it }.toMutableList()
        while (tokens.size > 1 && tokens.first() in CLUB_PREFIXES) tokens.removeAt(0)
        while (tokens.size > 1 && tokens.last() in CLUB_SUFFIXES) tokens.removeAt(tokens.lastIndex)
        return (tokens.joinToString(" ") + " " + qualifier?.let(::qualifierText).orEmpty()).trim()
    }

    // A club's city in its own language and in English (F4: "FC Bayern München" is "Bayern Munich", "1. FC Köln" is
    // "FC Cologne"): the English word, as ESPN writes them. Only cities whose clubs addons name both ways.
    private val EXONYMS = mapOf(
        "münchen" to "munich", "munchen" to "munich", "muenchen" to "munich",
        "köln" to "cologne", "koln" to "cologne", "koeln" to "cologne",
        "praha" to "prague",
        "københavn" to "copenhagen", "kobenhavn" to "copenhagen", "koebenhavn" to "copenhagen",
        // live.29 step 3: more cities clubs are named after both ways (our own list).
        "moskva" to "moscow", "warszawa" to "warsaw", "wien" to "vienna", "beograd" to "belgrade",
        "bucuresti" to "bucharest", "goteborg" to "gothenburg", "goeteborg" to "gothenburg",
        "nurnberg" to "nuremberg", "nuernberg" to "nuremberg", "kiev" to "kyiv",
        // Review #527 F12: as written with their marks (normalise keeps accents).
        "göteborg" to "gothenburg", "nürnberg" to "nuremberg", "bucurești" to "bucharest", "bucureşti" to "bucharest"
    ) + countryExonyms(
        // #1228: a national side in its own or the listing's language (DE/FR/ES/IT/PT/NL/Nordic/Finnish), with and without
        // marks (merge keys fold accents, normalise keeps them). Never a word that is also English or starts a club's name:
        // "island" (Iceland; Rhode Island), "polonia" (Polonia Warszawa), "hellas" (Hellas Verona), "españa" (Real España), "germania", "franca", "suede", "brasil", "italia".
        "denmark" to "danmark dänemark danemark daenemark dinamarca danimarca denemarken tanska",
        "romania" to "rumänien rumanien roumanie rumania romênia romenia roemenië roemenie",
        "germany" to "deutschland allemagne alemania duitsland tyskland saksa",
        "france" to "frankreich francia frankrijk frankrike ranska frança",
        "spain" to "spanien espagne spagna espanha spanje espanja",
        "sweden" to "schweden suède suecia svezia zweden sverige ruotsi suécia",
        "norway" to "norwegen norvège norvege noruega norvegia noorwegen norge norja",
        "finland" to "finnland finlande finlandia suomi",
        "netherlands" to "niederlande holanda olanda nederland alankomaat",
        "switzerland" to "schweiz suisse suiza svizzera zwitserland sveits",
        "austria" to "österreich osterreich oesterreich autriche",
        "croatia" to "kroatien croatie croacia croazia hrvatska",
        "hungary" to "ungarn hongrie hungría hungria ungheria unkari",
        "iceland" to "islandia islande",
        "slovenia" to "slowenien slovénie slovenie eslovenia slovenija",
        "portugal" to "portogallo",
        "poland" to "polen pologne polska",
        "montenegro" to "monténégro",
        "serbia" to "serbien serbie srbija",
        "czechia" to "tschechien tchéquie tchequie chequia česko cesko",
        "greece" to "griechenland grèce grece grecia",
        "belgium" to "belgien belgique bélgica belgica belgio belgië",
        "faroe" to "färöer faroer faeroerne",
        "england" to "inglaterra inghilterra angleterre engeland englanti",
        "scotland" to "schottland écosse ecosse escocia scozia"
    )

    // #1228: [EXONYMS]' country entries, each English name with its other forms (space-separated, lowercase).
    private fun countryExonyms(vararg countries: Pair<String, String>): Map<String, String> =
        countries.flatMap { (english, forms) -> forms.split(' ').map { it to english } }.toMap()

    // Letters no accent folding takes apart (TV report #5: addons' "Bodø/Glimt" is ESPN's "Bodo/Glimt"), as plain ones.
    private val PLAIN_LETTERS = mapOf('ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ß' to "ss", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i")

    /** [text] (lowercase) with [PLAIN_LETTERS] written plain; unchanged, and not copied, when it has none. */
    private fun plainLetters(text: String): String {
        if (text.none { it in PLAIN_LETTERS }) return text
        return buildString(text.length + 2) { for (c in text) append(PLAIN_LETTERS[c] ?: c) }
    }

    private val POSSESSIVE = Regex("""['\u2019]s(?![\p{L}\p{N}])""")
    private val INNER_APOSTROPHE = Regex("""(?<=\p{L})['\u2019`](?=\p{L})""")
    private val PUNCTUATION = Regex("""[^\p{L}\p{N}\s]+""")

    // "(w)" and "[u21]" as written; an unbracketed youth form as "u21".
    private fun qualifierText(match: MatchResult): String {
        val age = match.groups[4]?.value
        return if (age != null) "u$age" else match.value.trim()
    }

    fun matches(a: String, b: String): Boolean {
        val x = normalise(a)
        val y = normalise(b)
        if (x.isEmpty() || y.isEmpty() || x in CLUB_SUFFIXES || y in CLUB_SUFFIXES) return false
        if (x == y) return true
        // Alias layer: fold "PAK" and "Pakistan" only when BOTH resolve to the same canonical team;
        // two different known teams never match by suffix ("Inter Milan" is not "Milan").
        val canonicalX = canonicalOrNull(x)
        val canonicalY = canonicalOrNull(y)
        if (canonicalX != null && canonicalY != null) return canonicalX == canonicalY
        return x.endsWith(" $y") || y.endsWith(" $x")
    }

    /** How closely two addons' names for one side agree when copies of a game are merged ([mergeMatch]). */
    enum class MergeMatch { NONE, PREFIX, FULL }

    /**
     * Whether [a] and [b] name one side for merging copies of a game (#153): [FULL][MergeMatch.FULL] when they
     * [match][matches] or are equal once a women's marker is folded ("Brisbane Heat W" = "Brisbane Heat Women");
     * [PREFIX][MergeMatch.PREFIX] when one's words begin the other's and the shorter has a significant word
     * ("Adelaide" / "Adelaide 36ers", "Brisbane W" / "Brisbane Heat Women"), or every word of the shorter is in
     * the other and two of them are significant ("Virtus Bologna" / "Virtus Pallacanestro Bologna", #174). Never
     * across a (W)/U21 qualifier, nor between two different known teams. "Manchester United" and "Manchester
     * City" are [NONE][MergeMatch.NONE]. Not for My Teams: a followed "Adelaide 36ers" must not star every "Adelaide".
     */
    fun mergeMatch(a: String, b: String): MergeMatch {
        val plain = mergeMatchAsWritten(a, b)
        if (plain != MergeMatch.NONE || !SportsLiveTitleCleanup.on) return plain
        // live.36 T1 (#682 report 53): a side written after a known league heading ("BUNDESLIIGA BAYERN MUNCHEN") is also
        // read as its team, as the score matcher reads it (same guards: no squad, no women's or youth league).
        // #930: a feed tag after the side ("REAL MADRID DK") is read the same way.
        val x = ScoreMatcher.leagueHeadingTeam(a) ?: ScoreMatcher.feedTagTeam(a)
        val y = ScoreMatcher.leagueHeadingTeam(b) ?: ScoreMatcher.feedTagTeam(b)
        if (x == null && y == null) return plain
        return mergeMatchAsWritten(x ?: a, y ?: b)
    }

    private fun mergeMatchAsWritten(a: String, b: String): MergeMatch {
        val x = mergeForms(a)
        val y = mergeForms(b)
        if (x.words.isEmpty() || y.words.isEmpty() || x.qualifier != y.qualifier) return MergeMatch.NONE
        // #707: a squad word one name carries where it is no marker ("WSL Coventry", "U-21 Championship Coventry").
        if (!SportsLiveSquad.sameSquadWords(a, b)) return MergeMatch.NONE
        if (x.words == y.words || matches(a, b)) return MergeMatch.FULL
        if (x.canonical != null && y.canonical != null) return MergeMatch.NONE
        if (!partOf(x.words, y.words)) return MergeMatch.NONE
        // One name a known alias of a team (live.20): the other must also fit that team's own name, so "Wisconsin"
        // (the Badgers) never takes "Wisconsin-Green Bay" (ESPN's "Green Bay") by its first word.
        val aliased = x.canonicalWords ?: y.canonicalWords
        if (aliased != null && !partOf(if (x.canonicalWords == null) x.words else y.words, aliased)) return MergeMatch.NONE
        return MergeMatch.PREFIX
    }

    // [mergeMatch]'s near match of two names' words: one begins the other, sits inside it, or lacks only club words.
    private fun partOf(a: List<String>, b: List<String>): Boolean {
        val (shorter, longer) = if (a.size <= b.size) a to b else b to a
        if (shorter.isEmpty()) return false
        val prefix = shorter == longer.subList(0, shorter.size) && shorter.any(::isSignificantWord)
        // One word set inside the other (#174). Two significant words, so filler alone ("Racing Club") never stands
        // for a club; two clubs of one city differ by a word ("City" / "United"), so neither is inside the other.
        val subset = shorter.count(::isSignificantWord) >= 2 && longer.containsAll(shorter)
        // "Sporting Delhi" / "Sporting Club Delhi" (F4): the longer adds only a club word, and the shorter has a word of its own.
        val clubWord = shorter.any(::isSignificantWord) && longer.containsAll(shorter) &&
            (longer - shorter.toSet()).let { extra -> extra.isNotEmpty() && extra.all { it in CLUB_WORDS } }
        return prefix || subset || clubWord
    }

    // Words a club's full name adds to its short one ("Sporting Club Delhi"): never a word that tells two clubs apart.
    private val CLUB_WORDS = setOf("club", "the", "de", "of", "and", "football")

    /**
     * [teams] read as a women's game (#174): a side with no (W)/U21 qualifier gets the women's marker ("Arsenal"
     * as "Arsenal W"). For a copy of a game on a women's competition, compared with one that names no gender.
     */
    fun asWomen(teams: TeamPair): TeamPair = TeamPair(asWomenSide(teams.home), asWomenSide(teams.away))

    private fun asWomenSide(side: String): String = if (mergeForms(side).qualifier == null) "$side W" else side

    /** A side's words for [mergeMatch], its (W)/U21 qualifier ("w", "u21") apart and its known canonical team. */
    private class MergeForm(val words: List<String>, val qualifier: String?, val canonical: String?) {
        /** The known team's own name in words ("green bay" for "Wisconsin-Green Bay"), its qualifier apart; null when none. */
        val canonicalWords: List<String>? = canonical?.split(' ')?.filter { it.isNotEmpty() }
            ?.let { words -> if (qualifier != null && words.size > 1) words.dropLast(1) else words }
    }

    private val mergeForms = Memo(8_192) { team: String -> mergeFormUncached(team) }

    private fun mergeFormUncached(team: String): MergeForm {
        // "Panamá" and "Panama" are one side when copies are merged (#165).
        val normalised = normalise(foldAccents(team))
        // #683 item 2: the squad marker as every reader sees it ("Frauen", "II", "Jong", "Sub-17"...), set aside.
        val split = SportsLiveSquad.split(normalised)
        val qualifier = split.qualifier
        val words = split.base.split(' ').filter { it.isNotEmpty() }.toMutableList()
        // A club suffix before the marker ("Arsenal FC W", #174) goes as it does before "(W)".
        while (words.size > 1 && words.last() in CLUB_SUFFIXES) words.removeAt(words.lastIndex)
        // A last "St" is State, as ESPN shortens schools ("Oklahoma St" is "Oklahoma State Cowboys", user TV report);
        // a first or inner one is Saint ("St Johns", "Mount St Marys") and stays.
        if (words.size > 1 && words.last() == "st") words[words.lastIndex] = "state"
        return MergeForm(words, qualifier, canonicalOrNull(normalised))
    }

    // A word that names a team on its own: three or more characters with a letter, not a place or club filler.
    private val FILLER_WORDS = setOf(
        "the", "and", "club", "team", "city", "united", "real", "sporting", "athletic", "new", "san", "santa",
        "los", "las", "saint", "north", "south", "east", "west", "inter", "atletico", "deportivo", "racing"
    )

    private fun isSignificantWord(word: String): Boolean =
        word.length >= 3 && word.any(Char::isLetter) && word !in FILLER_WORDS

    /**
     * [text] without accents ("Panamá" → "Panama"), for merge keys (#165). No regex: each Regex call costs
     * native memory on Android (#152). Plain ASCII is returned as it is.
     */
    fun foldAccents(text: String): String {
        if (text.all { it.code < 128 }) return text
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return buildString(decomposed.length) {
            for (c in decomposed) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) append(c)
        }
    }

    /**
     * The canonical form of a team name for bucketing and matching: its normalised name, with a known
     * abbreviation/alias replaced by the canonical team ([SportsLiveTeamAliases]). An unknown name is
     * returned unchanged. A (W)/U21 qualifier is kept, so "PAK (W)" never resolves to "Pakistan".
     */
    fun canonicalise(team: String): String {
        val normalised = normalise(team)
        return canonicalOrNull(normalised) ?: normalised
    }

    // [normalised] is already lowercase with club suffix removed; a trailing qualifier is set aside so
    // only the base name is looked up, then reattached to the canonical team.
    private fun canonicalOrNull(normalised: String): String? {
        val qualifier = QUALIFIER.find(normalised)
        val base = (if (qualifier == null) normalised else normalised.substring(0, qualifier.range.first)).trim()
        val canonical = SportsLiveTeamAliases.canonical(base) ?: return null
        return if (qualifier == null) canonical else "$canonical ${qualifierText(qualifier)}"
    }

    /**
     * True when [team] plays in [item]: its name matches either side, and the sports agree or either is
     * unknown ([knownSport]). A channel's sport is only its catalog's name ("EasyPlay Live TV"), so it is not compared.
     */
    fun follows(team: FollowedTeam, item: SportsLiveItem): Boolean {
        val pair = item.teams ?: return false
        return followsSide(team, pair.home, item) || followsSide(team, pair.away, item)
    }

    /**
     * True when [team] is the side [side] of [item], under the same sport rule as [follows]: the
     * stored sport and the item's [knownSport] are compared only when both are known (same word,
     * ignoring case). A team followed from ESPN ([FollowedTeam.espnId] and [FollowedTeam.league]) is
     * matched by league instead: the card must route to that same ESPN feed ([EspnLeagueMap]; pro and
     * college feeds stay apart, any soccer feed for a soccer team), so an NFL "Panthers" never stars
     * a college "Pittsburgh Panthers" and an NBA "Kings" never an NBL "Sydney Kings".
     */
    fun followsSide(team: FollowedTeam, side: String, item: SportsLiveItem): Boolean {
        val itemSport = if (item.isChannel) null else knownSport(item)
        val espnLeague = espnLeagueOf(team)
        val sportsAgree = if (espnLeague != null) {
            item.isChannel || cardMatchesLeague(item, itemSport, espnLeague)
        } else {
            val teamSport = team.sport?.takeUnless(::isGenericSport)
            teamSport == null || itemSport == null || teamSport.equals(itemSport, ignoreCase = true)
        }
        return sportsAgree && matches(team.name, side) && !(isCollegeTeam(team, espnLeague) && isNicknameOf(team.name, side))
    }

    /**
     * A college team ([FollowedTeam.league], else its sport word, routes only to college feeds): its nickname is shared
     * by schools and pro teams alike ("Rockets": Toledo and Houston, #212), so it never names the team on its own.
     */
    private fun isCollegeTeam(team: FollowedTeam, espnLeague: EspnLeague?): Boolean {
        if (espnLeague != null) return espnLeague in COLLEGE_FEEDS
        val feeds = team.sport?.let { EspnLeagueMap.leaguesFor(sport = it, hints = emptyList()) }.orEmpty()
        return feeds.isNotEmpty() && feeds.all { it in COLLEGE_FEEDS }
    }

    /** True when [side] is only the end of [teamName] ("Rockets" of "Toledo Rockets"), not the whole team. */
    private fun isNicknameOf(teamName: String, side: String): Boolean {
        val team = canonicalise(teamName)
        val written = canonicalise(side)
        return team != written && team.endsWith(" $written")
    }

    private val COLLEGE_FEEDS = setOf(EspnLeagueMap.COLLEGE_FOOTBALL, EspnLeagueMap.COLLEGE_BASKETBALL, EspnLeagueMap.COLLEGE_BASKETBALL_WOMEN)

    /** The ESPN feed a team followed from ESPN came from ("basketball/nba"); null for a name-only follow. */
    private fun espnLeagueOf(team: FollowedTeam): EspnLeague? {
        if (team.espnId == null) return null
        val parts = team.league?.split('/')?.takeIf { it.size == 2 && it.all(String::isNotBlank) } ?: return null
        return EspnLeague(parts[0], parts[1])
    }

    // The card's feeds must include the team's (soccer: any soccer feed, as soccer/all lists every
    // competition). A card that routes nowhere and has no known sport is not compared, as before.
    private fun cardMatchesLeague(item: SportsLiveItem, itemSport: String?, league: EspnLeague): Boolean {
        val feeds = EspnLeagueMap.leaguesFor(item)
        if (feeds.isEmpty()) return itemSport == null
        return if (league.sport == SOCCER) feeds.any { it.sport == SOCCER } else league in feeds
    }

    private const val SOCCER = "soccer"

    /** [followsSide] for a merged card: true when [team] is [side] in the card or any of its alternates ([alternatesMayFollow]). */
    fun followsSideOfAnySource(team: FollowedTeam, side: String, item: SportsLiveItem): Boolean {
        val card = withoutCatchAll(item)
        return followsSide(team, side, card) || (alternatesMayFollow(team, card) && card.alternates.any { followsSide(team, side, withoutCatchAll(it)) })
    }

    /** [item] with no sport when its sport is a decorated catch-all ("Other Sports" behind a symbol, #769): an unknown one. */
    private fun withoutCatchAll(item: SportsLiveItem): SportsLiveItem {
        val sport = item.sport ?: return item
        if (sport.all { it.isLetterOrDigit() || it.isWhitespace() }) return item
        return if (SportsLiveDisplayText.label(sport)?.let(::isGenericSport) == true) item.copy(sport = null) else item
    }

    /**
     * True when [team] is a women's team (live.23): its name carries a women's marker ("Liverpool Women", "Arsenal W"),
     * its stored ESPN feed is a women's one (WSL, NWSL, WNBA...), or its sport word routes only to women's feeds ("NWSL").
     */
    fun followsWomen(team: FollowedTeam): Boolean {
        if (SportsLiveSquad.isWomen(mergeForms(team.name).qualifier)) return true
        val stored = team.league?.split('/')?.takeIf { it.size == 2 }?.let { EspnLeague(it[0], it[1]) }
        if (stored != null && isWomenLeague(stored)) return true
        val feeds = team.sport?.let { EspnLeagueMap.leaguesFor(sport = it, hints = emptyList()) }.orEmpty()
        return feeds.isNotEmpty() && feeds.all(::isWomenLeague)
    }

    private fun isWomenLeague(league: EspnLeague): Boolean = league in EspnLeagueMap.WOMEN_FEEDS || EspnLeagueIndex.isWomen(league)

    /** [follows] for a merged card: [item] or any of its alternates ([alternatesMayFollow]). */
    fun followsAnySource(team: FollowedTeam, item: SportsLiveItem, asListed: Boolean = false): Boolean {
        fun read(copy: SportsLiveItem) = if (asListed) copy else withoutCatchAll(copy)
        val card = read(item)
        return follows(team, card) || (alternatesMayFollow(team, card) && card.alternates.any { follows(team, read(it)) })
    }

    /**
     * Whether a merged card's alternates may make [team] follow it: always for a name-only follow (the copies' sport
     * words may differ, "NBA" and "Basketball"), and for a team followed from ESPN unless the card's own feeds (with its
     * college fallback) are known and leave the team's league out (#212: an "NFL" Panthers game is no NHL Panthers game
     * because a copy of no sport names "Panthers").
     */
    private fun alternatesMayFollow(team: FollowedTeam, item: SportsLiveItem): Boolean {
        val league = espnLeagueOf(team) ?: return true
        if (item.isChannel) return true
        val feeds = EspnLeagueMap.leaguesFor(item) + listOfNotNull(EspnLeagueMap.collegeFallbackFor(item))
        if (feeds.isEmpty()) return true
        return if (league.sport == SOCCER) feeds.any { it.sport == SOCCER } else league in feeds
    }

    /**
     * The item's sport when it is one: taken from its genres, not its catalog's name ("⚡SportzX Live
     * Events (tv)"), and not a generic genre ("Sports", "Live TV"). Null when unknown.
     */
    fun knownSport(item: SportsLiveItem): String? {
        val sport = item.sport?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // With no genres the sport is the catalog's name (a merged card may carry an alternate's sport).
        val fromCatalog = item.meta.genres.none { it.isNotBlank() } && sport.equals(item.catalogName.trim(), ignoreCase = true)
        return sport.takeUnless { fromCatalog || isGenericSport(it) }
    }

    /**
     * Tags an addon puts on items that are no sport at all (#145): a catch-all ("Other", "Misc", "General"),
     * TV ("Entertainment") or a channel list ("Networks"). Never a sport for matching, filters or the row tag.
     */
    private val NON_SPORT_TAGS = setOf("other", "others", "misc", "general", "entertainment", "network", "networks")

    private val GENERIC_SPORTS = setOf(
        "sports", "live tv", "live", "tv", "events", "live now", "live events", "live sport", "live sports", "now", "other sports"
    ) + NON_SPORT_TAGS

    /** True for a genre that names no sport ("Sports", "Live", "LIVE NOW", "Live Events", #134), or a non-sport tag. */
    fun isGenericSport(sport: String): Boolean = sport.trim().lowercase() in GENERIC_SPORTS

    /**
     * What a detail line names [item]'s sport by: its sport, else its catalog's name, never a non-sport tag
     * ("OTHER", #145); null when neither says anything.
     */
    fun sportLabelOf(item: SportsLiveItem): String? =
        listOfNotNull(item.sport, item.catalogName).firstOrNull { it.isNotBlank() && !isNonSportTag(it) }

    /** True for an addon tag that names no sport ("OTHER", "Entertainment", "NETWORKS"); see [NON_SPORT_TAGS]. */
    fun isNonSportTag(tag: String): Boolean = tag.trim().lowercase() in NON_SPORT_TAGS

    // "TBD", "TBA", "To be announced": a side not named yet; also at the end of a side ("NCAA TBD").
    private val PLACEHOLDERS = setOf("tbd", "tba", "tbc", "to be determined", "to be announced", "to be confirmed")

    /** True when [side] is a placeholder for a team not known yet ("TBD", "College TBD", "To be announced"). */
    fun isPlaceholder(side: String): Boolean {
        val name = normalise(side)
        return PLACEHOLDERS.any { name == it || name.endsWith(" $it") }
    }

    /**
     * True when neither side of [teams] is named yet ("TBD vs TBD", #145): such a listing is no game to
     * show on Live now or Upcoming, and never a merge key (every TBD-vs-TBD pair would look alike).
     * One named side ("TBD vs Lakers") is a game.
     */
    fun isPlaceholderGame(teams: TeamPair?): Boolean =
        teams != null && isPlaceholder(teams.home) && isPlaceholder(teams.away)

    fun isFollowed(item: SportsLiveItem, followed: List<FollowedTeam>): Boolean = followed.any { follows(it, item) }

    private fun display(side: String): String = clean(side).replace(LEADING_RANK, "").trim()

    /**
     * Drops what an addon wraps around a team name: anything up to an unclosed `[`
     * ("US| PEACOCK PPV 004 [Celtics"), then trailing `[...]` / `(...)` groups and a stray `]` or `)`.
     */
    private fun clean(side: String): String {
        // "⏱ FC Bayern München" (F4): an emoji before or in a side is no part of its name.
        var text = SportsLiveDisplayText.withoutSymbols(side).replace(WHITESPACE, " ").trim()
        val open = text.lastIndexOf('[')
        if (open >= 0 && text.indexOf(']', open) < 0) text = text.substring(open + 1).trim()
        while (true) {
            val next = when {
                QUALIFIER.containsMatchIn(text) -> break
                TRAILING_GROUP.containsMatchIn(text) -> text.replace(TRAILING_GROUP, "")
                text.endsWith("]") && '[' !in text -> text.dropLast(1)
                text.endsWith(")") && '(' !in text -> text.dropLast(1)
                else -> break
            }.trim()
            if (next.isEmpty()) break
            text = next
        }
        return text
    }
}
