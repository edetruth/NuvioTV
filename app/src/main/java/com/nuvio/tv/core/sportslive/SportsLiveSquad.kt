package com.nuvio.tv.core.sportslive

import com.nuvio.tv.domain.model.SportsLiveItem
import java.text.Normalizer

/**
 * #683 item 2: the one place that reads which squad a name stands for: a women's side ([WOMEN]), a youth side by age
 * ("u17"; [YOUTH] when no age is written), a reserve side ([RESERVES]; "res3" for a third team), or the senior side (no
 * qualifier). Every matcher, merger and router asks here instead of keeping its own word list (five copies had drifted:
 * #165, #527 F1, #668 F1, #671). A qualifier is one or more of those parts, sorted and joined by a space ("u17 w").
 * Two names are one squad only when their qualifiers are identical ([ScoreMatcher], [SportsLiveTeams.mergeMatch]).
 *
 * - [split]: a side's own marker, written after its name ("Arsenal Women", "Bayern München Frauen", "Roma Femminile",
 *   "Ajax Vrouwen", "Benfica Feminino", "Brisbane Heat W", "(W)"; "U21", "U-21", "Under 21", "Sub-17", "(U21)", "U21s",
 *   "Youth" = under-19 as ESPN's UEFA Youth League, "Primavera", "Juvenil"; "II", "B", "Reserves", "Castilla", "Atlètic")
 *   or "Jong" before it ("Jong Ajax"). A lone "W" or "B" counts only as a last word after a name, never inside one.
 * - [ofCompetition]: a competition or listing text's squad ("Frauen-Bundesliga", "Serie A Femminile", "Liga F", "NWSL",
 *   "Vrouwen Eredivisie", "UEFA Youth League", "Men's U-21 Friendly"); a text that says men's and women's both is no
 *   women's one.
 *
 * Plain string work, kept per text (#152): no regex.
 */
object SportsLiveSquad {
    const val WOMEN = "w"
    const val RESERVES = "res"
    const val YOUTH = "youth"

    /** A side's name without its squad marker ([base], as written, trimmed) and the marker's qualifier (null: senior). */
    data class Split(val base: String, val qualifier: String?)

    /** [name] split into its name and its squad qualifier; see the object note. */
    fun split(name: String): Split = splits(name)

    /** The squad a competition or listing [text] names ("Frauen-Bundesliga" → "w", "UEFA Youth League" → "u19"); null when none. */
    fun ofCompetition(text: String): String? = competitions(text)

    /**
     * #720: the squad [item]'s own texts name for its game, which may stand in for a side with no marker of its own: each
     * copy's own sport ([SportsLiveTeams.knownSport], never its catalog's name) and genres ([ofTexts]), joined over the
     * copies. The catalog is never read here ([ofCatalog]).
     */
    fun ofItem(item: SportsLiveItem, namesCompetition: (String) -> Boolean): String? {
        var qualifier: String? = null
        for (copy in listOf(item) + item.alternates) {
            // #719: a sport or genre the lists inferred is not the copy's own (SportsLiveItem.sportInferred).
            if (copy.sportInferred) continue
            val squad = ofTexts(listOfNotNull(SportsLiveTeams.knownSport(copy)) + copy.meta.genres, namesCompetition) ?: continue
            qualifier = union(qualifier, squad)
        }
        return qualifier
    }

    /**
     * #720: the squad a listing's [texts] (a copy's sport and genres) name together ([ofCompetition]: texts that say men's
     * and women's say neither). Each text is read in its parts ([pieces]: "EPL & WSL" is "EPL" and "WSL"). When a part names
     * a competition of no squad ([namesCompetition]: "EPL", "World Cup") and another part is a squad's own competition
     * ("WSL", "NBA / WNBA", "Women's College Basketball", "UEFA Youth League"), they are sibling leagues given to every
     * card of a catalog: none is named, the card may be either game. A bare squad word beside a competition qualifies it
     * ("World Cup" + "U-17", "Bundesliga" + "Women", "Serie A" + "Femminile": that competition's squad).
     */
    fun ofTexts(texts: List<String>, namesCompetition: (String) -> Boolean): String? {
        val own = texts.filter { it.isNotBlank() }
        val squad = ofCompetition(own.joinToString(" | ")) ?: return null
        val parts = own.flatMap(::pieces)
        val plainCompetition = parts.any { ofCompetition(it) == null && namesCompetition(it) }
        if (plainCompetition && parts.any { ofCompetition(it) != null && (namesCompetition(it) || !isModifier(it)) }) return null
        return squad
    }

    /**
     * #720: the squad [item]'s catalog names, read only to veto ([covers]), never to select one: a catalog is a
     * listing-wide text, and "EPL & WSL" holds men's and women's games. A catalog names a squad only when every part of
     * it does ([ofCatalogName]); any copy's catalog counts.
     */
    fun ofCatalog(item: SportsLiveItem): String? {
        var veto: String? = null
        for (copy in listOf(item) + item.alternates) veto = union(veto, catalogs(copy.catalogName))
        return veto
    }

    /**
     * The squad a [catalog] name names when every part of it does ("WSL", "NWSL / Liga F", "Women's Basketball"); null for
     * a catalog of several squads' competitions ("EPL & WSL", "NBA / WNBA", "Football, WSL", "EPL - WSL").
     */
    fun ofCatalogName(catalog: String): String? = catalogs(catalog)

    /**
     * #720, #707: every squad word written in [title] where no side keeps it (its competition heading or tail: "WSL - Arsenal
     * vs Chelsea", "Barcelona vs Benfica - UEFA Youth League"), read as [unread] reads a side: never "Juniors", a lone "W" or
     * "B". #748: a word one side carries ("Fleetwood Town vs Leeds United U21") is that side's own marker, never the other
     * side's. Read only to veto ([covers]): the title's game is of that squad, so neither side stands for a team of another.
     * Null when none.
     */
    fun ofTitle(title: String): String? = titles(title)

    /** [ofTitle] of every copy of [item] that is a game's listing (a channel's name is no game's title), joined. */
    fun ofTitles(item: SportsLiveItem): String? {
        var veto: String? = null
        for (copy in listOf(item) + item.alternates) if (!copy.isChannel) veto = union(veto, titles(copy.meta.name))
        return veto
    }

    /**
     * [text] folded ([fold]) and cut where a listing joins competitions ("EPL & WSL", "NBA / WNBA", "Football, WSL", "MLS
     * and NWSL", "EPL - WSL", "Premier League · WSL"), its parts with a letter or digit; a hyphen inside a word stays
     * ("Frauen-Bundesliga", "Sub-17").
     */
    fun pieces(text: String): List<String> =
        PIECE_JOINS.fold(listOf(fold(text))) { parts, join -> parts.flatMap { it.split(join) } }
            .flatMap { it.split(*CATALOG_JOINS) }
            .filter { piece -> piece.any(Char::isLetterOrDigit) }

    /**
     * #707: the squad words [name] carries where [split] does not read them: before the team or in a "League:" heading
     * ("WSL Coventry", "U-21 Championship Coventry", "NWSL: Portland Thorns"), as a qualifier; null when none. Read only to
     * veto ([covers]): such a side never stands for a team of another squad, at any match level. Not "Juniors" ("Boca
     * Juniors" is a senior club) and not a lone "W" or "B".
     */
    fun unread(name: String): String? = unreads(name)

    /**
     * True when [qualifier] includes every part of [veto] (no [veto]: always). An age covers a bare youth part ("u19" is a
     * youth squad: "Primavera Roma U19").
     */
    fun covers(qualifier: String?, veto: String?): Boolean {
        if (veto == null) return true
        val have = qualifier?.let(::parts).orEmpty()
        return parts(veto).all { it in have || (it == YOUTH && have.any(::isAge)) }
    }

    /**
     * #707: true unless one of two names of a side carries a squad word where it is no marker ([unread]: "WSL Coventry")
     * that the other's squad (its marker and such words) lacks: "WSL Coventry" and "Coventry" are never one side.
     */
    fun sameSquadWords(a: String, b: String): Boolean = covers(squadWords(b), unread(a)) && covers(squadWords(a), unread(b))

    private fun squadWords(name: String): String? = union(split(name).qualifier, unread(name))

    private fun isAge(part: String): Boolean = part.length > 1 && part[0] == 'u' && part.substring(1).all(Char::isDigit)

    /** True when [qualifier] includes the women's part. */
    fun isWomen(qualifier: String?): Boolean = qualifier != null && WOMEN in parts(qualifier)

    /** [qualifier] without its women's part (on a women's feed every team is women's); null when nothing else is left. */
    fun withoutWomen(qualifier: String?): String? =
        qualifier?.let { q -> parts(q).filter { it != WOMEN }.takeIf { it.isNotEmpty() }?.joinToString(" ") }

    /** [a] and [b] together (a side's own marker and its listing's competition), as one qualifier. */
    fun union(a: String?, b: String?): String? = when {
        a == null -> b
        b == null -> a
        else -> join(parts(a) + parts(b))
    }

    /**
     * The words a side's squad marker may be (folded, lowercase), for rules that must never read one as anything else
     * ([com.nuvio.tv.core.sportslive.scores.ScoreMatcher.cityTail]: "Roma Primavera" is no club "Roma" from a city
     * "Primavera").
     */
    val SIDE_WORDS: Set<String> by lazy {
        WOMEN_SIDE_WORDS + RESERVE_WORDS.keys + YOUTH_WORDS + setOf("youth", "jong", "u19", "u21", "u23", "sub", "under")
    }

    // A women's side, written after its name (folded, apostrophes dropped): English, German, Spanish/Catalan, Portuguese,
    // French, Italian, Dutch, Nordic, Polish, Czech, Turkish. Not "Lady" (US college teams' own names: "Lady Vols").
    private val WOMEN_SIDE_WORDS = setOf(
        "w", "women", "womens", "ladies", "frauen", "damen", "dames", "damer", "femenino", "femenina", "femenil", "femeni",
        "feminino", "feminina", "feminin", "feminine", "feminines", "femminile", "vrouwen", "kvinner", "kvinnor", "kvinder",
        "naiset", "kobiety", "zeny", "kadin", "fem"
    )

    // A reserve side, written after its name. Not "A" (cricket's A sides are their own rule), not "Juniors" ("Boca Juniors"
    // and "Argentinos Juniors" are senior clubs), not "Academy" or "Atletico" (senior clubs' own names), not "Reserve"
    // ("Case Western Reserve" is a college).
    private val RESERVE_WORDS = mapOf(
        "ii" to RESERVES, "b" to RESERVES, "reserves" to RESERVES, "res" to RESERVES,
        "castilla" to RESERVES, "atletic" to RESERVES, "promesas" to RESERVES, "mestalla" to RESERVES,
        "amateure" to RESERVES, "futuro" to RESERVES, "iii" to "res3"
    )

    // Senior clubs whose own name ends in a marker (feed-lab 2026-11-30: "Willem II vs Excelsior"), folded.
    private val SENIOR_NAMES = setOf("willem ii")

    // A youth side with no age written.
    private val YOUTH_WORDS = setOf("primavera", "juvenil", "juveniles", "giovanili", "espoirs")

    // A women's competition (whole words of a folded text, apostrophes dropped): the side words but the lone "w", the
    // women's leagues known by their short names, and the bucketer's and router's former lists (#174, live.18, #659).
    private val WOMEN_COMPETITION_WORDS = (WOMEN_SIDE_WORDS - "w") + setOf(
        "woman", "female", "damallsvenskan", "kvinnoallsvenskan", "nwsl", "wsl", "awsl", "uwcl", "ncaaw", "wbb", "wcbb",
        "wnba", "wbbl"
    )
    // Two-word women's competitions: "Liga F", "W-League", "WE League".
    private val WOMEN_COMPETITION_PAIRS = setOf("liga f", "w league", "we league")
    private val MEN_WORDS = setOf("men", "mens", "ncaam", "mbb")
    // A youth competition with no age written ("World Junior Championship"); "Youth" alone is under-19 (UEFA Youth League).
    private val YOUTH_COMPETITION_WORDS = YOUTH_WORDS + setOf("junior", "juniors")
    private val AGE_PREFIXES = setOf("u", "under", "sub")
    // #720: the words a bare squad tag is made of ("Women", "Women's Football", "U-17", "Youth", "Femminile"), which qualify
    // a competition named beside them rather than name one of their own ([ofTexts]): squad words and sport words.
    private val MODIFIER_WORDS = (WOMEN_SIDE_WORDS - "w") + YOUTH_COMPETITION_WORDS + MEN_WORDS + AGE_PREFIXES + setOf(
        "woman", "female", "youth", "soccer", "football", "futbol", "futebol", "fussball", "calcio", "basketball", "hockey",
        "ice", "volleyball", "handball", "rugby", "sport", "sports"
    )

    private val splits = Memo(8_192) { name: String -> splitUncached(name) }
    private val competitions = Memo(4_096) { text: String -> competitionUncached(text) }
    private val catalogs = Memo(1_024) { text: String -> catalogUncached(text) }
    private val unreads = Memo(8_192) { name: String -> competitionUncached(splits(name).base, side = true) }
    private val titles = Memo(8_192) { title: String -> titleUncached(title) }
    private val SPACES = Regex("\\s+")

    // #748: a title's squad words, less those its two sides carry themselves ("Leeds United U21" is that side's marker only).
    // #749 B2: a heading or tail outside both sides keeps its words even when a side repeats them ("WSL - Arsenal vs
    // Chelsea Women"): the text left once both sides are cut out is read on its own.
    private fun titleUncached(title: String): String? {
        val all = competitionUncached(title, side = true) ?: return null
        val (first, second) = SportsLiveTeams.writtenOrder(title) ?: return all
        val own = union(competitionUncached(first, side = true), competitionUncached(second, side = true)) ?: return all
        // Only when both sides are found as written; else the sides' words could be read as the heading's (fail to #748).
        // #749 B2-1: looked up in the text the sides were read from (noise removed, spaces collapsed), and a ": " heading
        // a side kept ("WSL: Arsenal") stays outside it.
        val text = SportsLiveTitleNoise.clean(title).replace(SPACES, " ")
        val sides = listOf(first, second).map { it.replace(SPACES, " ").substringAfterLast(": ") }
        val outside = if (sides.all { text.contains(it, ignoreCase = true) }) {
            competitionUncached(sides.fold(text) { rest, side -> rest.replaceFirst(side, " ", ignoreCase = true) }, side = true)
        } else null
        return union(outside, join(parts(all) - parts(own).toSet()))
    }

    // Where a listing joins two competitions ("EPL & WSL", "NBA / WNBA", "Football, WSL", "MLS and NWSL", "EPL - WSL",
    // "Premier League · WSL", "NBA • WNBA"): single characters, and words or dashes with a space either side.
    private val CATALOG_JOINS = charArrayOf('&', '/', '|', ',', '+', ';', '•', '·', '–', '—')
    private val PIECE_JOINS = listOf(" and ", " - ")

    // A part with only squad and sport words ([MODIFIER_WORDS]) and ages ("u", "17").
    private fun isModifier(piece: String): Boolean {
        val words = ArrayList<String>()
        val word = StringBuilder()
        for (c in "$piece ") {
            if (c.isLetterOrDigit()) {
                word.append(c)
            } else if (word.isNotEmpty()) {
                words += word.toString()
                word.setLength(0)
            }
        }
        return words.withIndex().all { (index, w) ->
            w in MODIFIER_WORDS || age(w) != null || (digits(w) != null && words.getOrNull(index - 1) in AGE_PREFIXES)
        }
    }

    private fun catalogUncached(catalog: String): String? {
        val pieces = pieces(catalog)
        if (pieces.isEmpty()) return null
        var common: Set<String>? = null
        for (piece in pieces) {
            val squad = ofCompetition(piece) ?: return null
            common = common?.intersect(parts(squad).toSet()) ?: parts(squad).toSet()
        }
        // The whole name too: "Men's & Women's" names neither.
        if (ofCompetition(catalog) == null) return null
        return common?.let(::join)
    }

    private fun parts(qualifier: String): List<String> = qualifier.split(' ').filter { it.isNotEmpty() }

    private fun join(parts: Collection<String>): String? = parts.toSortedSet().takeIf { it.isNotEmpty() }?.joinToString(" ")

    /** [text] lowercase, accents and marks dropped, apostrophes removed ("Women's" → "womens", "Atlètic" → "atletic"). */
    private fun fold(text: String): String {
        val lower = text.lowercase().replace("'", "").replace("’", "")
        if (lower.all { it.code < 128 }) return lower
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return buildString(decomposed.length) {
            for (c in decomposed) if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) append(c)
        }
    }

    // A written token ("U-21", "(W)", "[U21]", "Women's") as its plain word ("u-21", "w", "u21", "womens").
    private fun core(token: String): String = fold(token).trim('(', ')', '[', ']', '.', ',')

    /** "u21", "u-21", "sub-17", "under-21", "u21s" → 21; null otherwise. */
    private fun age(word: String): String? {
        for (prefix in AGE_PREFIXES) {
            if (!word.startsWith(prefix)) continue
            val rest = word.substring(prefix.length).removePrefix("-")
            digits(rest)?.let { return it }
        }
        return null
    }

    // "17", "21s" → the age; null otherwise. Two digits: a youth age is 10 to 23, and "U2 United" is no under-2s side.
    private fun digits(word: String): String? {
        val number = word.removeSuffix("s")
        return number.takeIf { it.length == 2 && it.all(Char::isDigit) }
    }

    private fun splitUncached(name: String): Split {
        val tokens = name.trim().split(' ', '\t').filter { it.isNotEmpty() }.toMutableList()
        val found = ArrayList<String>(2)
        if (tokens.joinToString(" ") { core(it) } in SENIOR_NAMES) return Split(name.trim(), null)
        while (tokens.size > 1) {
            val last = core(tokens.last())
            val before = core(tokens[tokens.size - 2])
            // "Under 21", "Sub 17", "U 21": the age and its word, both after a name.
            if (tokens.size > 2 && before in AGE_PREFIXES && digits(last) != null) {
                found += "u${digits(last)}"
                tokens.removeAt(tokens.lastIndex)
                tokens.removeAt(tokens.lastIndex)
                continue
            }
            val part = when {
                last in WOMEN_SIDE_WORDS -> WOMEN
                age(last) != null -> "u${age(last)}"
                last == "youth" -> "u19"
                last in YOUTH_WORDS -> YOUTH
                else -> RESERVE_WORDS[last]
            } ?: break
            found += part
            tokens.removeAt(tokens.lastIndex)
        }
        // "Jong Ajax": the Dutch reserve side, named before the club.
        if (tokens.size > 1 && core(tokens.first()) == "jong") {
            found += RESERVES
            tokens.removeAt(0)
        }
        if (found.isEmpty()) return Split(name.trim(), null)
        return Split(tokens.joinToString(" "), join(found))
    }

    /** [side]: a team's name ([unread]), where "Juniors" is a senior club's word and "Reserves" a squad's. */
    private fun competitionUncached(text: String, side: Boolean = false): String? {
        val words = ArrayList<String>()
        val word = StringBuilder()
        for (c in fold(text) + " ") {
            if (c.isLetterOrDigit()) {
                word.append(c)
            } else if (word.isNotEmpty()) {
                words += word.toString()
                word.setLength(0)
            }
        }
        val found = HashSet<String>()
        var women = false
        var men = false
        for ((index, w) in words.withIndex()) {
            val next = words.getOrNull(index + 1)
            when {
                w in WOMEN_COMPETITION_WORDS || w.startsWith("kvinn") -> women = true
                next != null && "$w $next" in WOMEN_COMPETITION_PAIRS -> women = true
                w in MEN_WORDS -> men = true
            }
            age(w)?.let { found += "u$it" }
            if (w in AGE_PREFIXES && next != null) digits(next)?.let { found += "u$it" }
            if (w == "youth") found += "u19"
            if (w in (if (side) YOUTH_WORDS else YOUTH_COMPETITION_WORDS)) found += YOUTH
            if (side && w == "reserves") found += RESERVES
        }
        if (women && !men) found += WOMEN
        // An age says more than a bare youth word ("U19 Juniors" is under-19).
        if (found.any { it.startsWith("u") }) found.remove(YOUTH)
        return join(found)
    }
}
