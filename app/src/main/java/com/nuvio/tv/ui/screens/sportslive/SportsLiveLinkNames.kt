package com.nuvio.tv.ui.screens.sportslive

/**
 * #683 item 4 (findings register 5.2): a hidden replay's link text (a stream's name, title and description, its file name)
 * keeps ONLY the parts of a fixed allow-list, in their own order and spelling; everything else (team names, dates,
 * numbers, any word) is dropped. A score or result word in a new shape can never get through, unlike the per-format
 * score masks it replaces for link text (seven patches, #382 to #471).
 *
 * Allowed: a TV channel or network's name ([SPORTS_LIVE_BROADCASTERS], data; owner 2026-12-02), quality, language, audio / video codec, source and container, file size, neutral parts (Full Match, 1st / 2nd
 * Half, Part 1 / 2, pre-match, a link's index such as "Server 2") and "Highlights" (kept so a viewer can avoid them). Never
 * kept: Extra Time, OT, Pens, Set 4 / 5, Game 7, post-match, trophy / ceremony, winner and score words, score-like digits
 * ([REPLAY_SPOILER_WORDS] lists the words; a title, which must keep its team names, drops them through [hiddenReplayText]).
 *
 * Nothing left gives "" (never null for a text), so no caller's `?: raw` fallback can show the raw name.
 */
internal fun sportsLiveReplayLinkName(text: String?): String? {
    text ?: return null
    val seen = HashSet<String>()
    return ALLOWED_LINK_PART.findAll(text).map { it.value }.filter { seen.add(it.lowercase()) }.joinToString(" ")
}

/** Not a letter or digit before / after: whole words only ("HD" never from "HDTVs", "EN" never from "ENGLAND"). */
private const val START = """(?<![\p{L}\p{N}])"""
private const val END = """(?![\p{L}\p{N}])"""

/** A separator inside a part, as names and file names write it: "WEB-DL", "WEB.DL", "H.264", "H 264" (a file's dots read as spaces). */
private const val SEP = """[ ._-]?"""

/**
 * An audio codec; with a channel layout only attached to it ("AAC 2.0", "DD+5.1", "DDP5", "DD2"), never a bare "2.1" that
 * could be a score.
 */
private const val AUDIO_CODEC = """(?:e?ac${SEP}3|aac|ddp|dd\+|dd|dts${SEP}hd(?:${SEP}ma)?|dts${SEP}x|dts|truehd|atmos|opus|flac|mp3|lpcm|pcm)"""

private val LINK_PARTS = listOf(
    // Quality.
    """(?:4320|2160|1440|1080|720|576|540|480|360)[pi]""",
    """[48]k${SEP}uhd""", """[48]k""", """uhd""", """fhd""", """qhd""", """full${SEP}hd""", """hd""", """sd""",
    """hdr10\+""", """hdr10""", """hdr""", """dolby${SEP}vision""", """dovi""", """dv""", """hlg""", """sdr""",
    """(?:24|25|30|50|60|120)${SEP}fps""", """(?:low|high|best|medium|auto)${SEP}quality""", """auto""", """lq""", """hq""",
    """\d{3,4}x\d{3,4}""", """\d{1,3}(?:[.,]\d{1,2})?${SEP}[km]bps""",
    // Video codec, bit depth, source, container.
    """[hx]${SEP}26[45]""", """avc""", """hevc""", """av1""", """vp9""", """vc${SEP}1""", """10${SEP}bit""", """hi10p?""",
    """web${SEP}dl""", """web${SEP}rip""", """web""", """hdtv""", """blu${SEP}ray""", """remux""",
    """mkv""", """mp4""", """m3u8""", """hls""", """dash""", """(?-i:TS)""",
    // Audio.
    """$AUDIO_CODEC(?:${SEP}[257](?:[ .][01])?)?""", """stereo""", """mono""", """surround""",
    // File size.
    """\d{1,4}(?:[.,]\d{1,2})?${SEP}(?:gb|mb|gib|mib)""",
    // Language: names, upper-case codes, flags, multi / dual audio, commentary ("subtitles" alone says nothing: "No subtitles").
    """(?:multi|dual)${SEP}(?:audio|lang(?:uage)?s?|subs?)""", """multi""", """commentary""",
    """english|spanish|espa[nñ]ol|castellano|french|fran[cç]ais|german|deutsch|italian|italiano|portuguese|portugu[eê]s|""" +
        """arabic|dutch|polish|polski|russian|turkish|t[uü]rk[cç]e|hindi|greek|swedish|norwegian|danish|finnish|czech|""" +
        """hungarian|romanian|croatian|serbian|hebrew|japanese|chinese|mandarin|cantonese|korean|thai|vietnamese|""" +
        """indonesian|malay|tamil|telugu|bengali|urdu|catalan|ukrainian|bulgarian|slovak|slovenian|latino""",
    """(?-i:EN|ENG|ES|ESP|SPA|FR|FRA|FRE|DE|GER|DEU|IT|ITA|PT-BR|PT|POR|NL|PL|RU|TR|AR|ARA|HI|LAT|MULTI)""",
    """[\x{1F1E6}-\x{1F1FF}]{2}""",
    // Neutral parts of a game, and how much of it a link holds.
    """full${SEP}(?:match|game|race|fight|event|replay|show|broadcast)""",
    """(?:1st|2nd|first|second)${SEP}half""", """(?:part|pt)${SEP}[12](?!\d)""",
    """pre${SEP}(?:match|game|race|fight|show)""", """pregame""",
    """(?:server|link|mirror|source|option|backup|stream)${SEP}#?\d{1,2}(?!\d)""",
    """extended${SEP}highlights""", """highlights""", """condensed(?:${SEP}game)?""", """replay"""
)

/** Every allowed part as one pattern; at one place the first part that matches wins, so longer forms come first above. */
private val ALLOWED_LINK_PART = Regex(
    "(?:${SPORTS_LIVE_BROADCASTER.pattern})|" + LINK_PARTS.joinToString("|", prefix = "$START(?:", postfix = ")$END"),
    RegexOption.IGNORE_CASE
)

/**
 * Words that tell how a game ended or what came after it (#683 item 4): never in a hidden replay's link name (the allow-list
 * has none of them) nor its title ([hiddenReplayText] masks them). Extra time, overtime, penalties, a shoot-out, a fourth or
 * fifth set, a seventh game, post-match, a trophy lift or ceremony, celebrations, a parade, winners.
 */
internal val REPLAY_SPOILER_WORDS = Regex(
    """$START(?:a\.?e\.?t\.?|after\s+extra\s+time|extra[\s-]?time|over[\s-]?time|(?-i:\d?OT)|on\s+pens|pens\.?(?=\s*[)\]])|""" +
        """penalties|penalty\s+shoot[\s-]?outs?|shoot[\s-]?outs?|tie[\s-]?break(?:er)?s?|set\s*[45]|""" +
        """(?:4th|5th|fourth|fifth|deciding)\s+set|game\s*(?:7|seven)|(?:7th|seventh)\s+game|post[\s-]?(?:match|game|race|fight)|""" +
        """trophy\s+(?:lift|presentation|ceremony|celebrations?)|lifts?\s+the\s+trophy|ceremony|celebrations?|parade|winners?|""" +
        """crowned)$END""",
    RegexOption.IGNORE_CASE
)
