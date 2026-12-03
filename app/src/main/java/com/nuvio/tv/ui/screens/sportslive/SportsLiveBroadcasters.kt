package com.nuvio.tv.ui.screens.sportslive

/**
 * A TV channel or network a hidden replay's link may keep by name (#683 item 4, owner 2026-12-02): its [name] (words as
 * written; any space, dot, dash or underscore between them, or none, matches; case is ignored) and the channel numbers or
 * codes that belong to it ([channels]: "ESPN" 2 and U). [needsChannel]: the name alone is no channel (France is a team,
 * France 2 a channel). A number not in [channels] is never kept; one in it only while no other number is left in the text
 * ([sportsLiveReplayLinkName], review B1 B2).
 */
internal data class SportsLiveBroadcaster(val name: String, val channels: List<String> = emptyList(), val needsChannel: Boolean = false) {
    private val namePattern = name.split(' ').joinToString(LINK_SEP) { Regex.escape(it) }
    private val channelPattern = channels.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    /** The pattern inside the allow-list: the name, then one of its own channels. */
    val pattern: String = when {
        channels.isEmpty() -> namePattern
        needsChannel -> "$namePattern$LINK_SEP(?:$channelPattern)"
        else -> "$namePattern(?:$LINK_SEP(?:$channelPattern))?"
    }

    /** [pattern] alone, its channel captured. */
    val exact: Regex = Regex(
        if (channels.isEmpty()) namePattern else "$namePattern(?:$LINK_SEP($channelPattern))${if (needsChannel) "" else "?"}",
        RegexOption.IGNORE_CASE
    )
}

/** A separator inside a name, as names and file names write it. */
internal const val LINK_SEP = """[ ._-]?"""

private fun b(name: String, vararg channels: String) = SportsLiveBroadcaster(name, channels.toList())
private fun numbered(name: String, vararg channels: String) = SportsLiveBroadcaster(name, channels.toList(), needsChannel = true)
private fun upTo(n: Int) = (1..n).map(Int::toString).toTypedArray()

/**
 * DATA, not rules: public TV channels and networks only, never an add-on, a stream provider or a host
 * (SportsLiveReplayLinkNamesTest guards it). A channel number goes in only when that channel really exists.
 */
internal val SPORTS_LIVE_BROADCASTERS: List<SportsLiveBroadcaster> = listOf(
    // US
    b("ESPN", "2", "U"), b("ESPNews"), b("ESPN Deportes"), b("ESPN+"), b("ABC"), b("CBS"), b("CBS Sports"),
    b("CBS Sports Network"), b("NBC"), b("NBC Sports"), b("NBCSN"), b("Peacock"), b("Fox"), b("Fox Sports", "1", "2"),
    numbered("FS", "1", "2"), b("Fox Deportes"), b("Fox Soccer Plus"), b("TNT"), b("TBS"), b("truTV"), b("NBA TV"),
    b("NFL Network"), b("NFL RedZone"), b("NHL Network"), b("MLB Network"), b("MSG"), b("NESN"), b("YES Network"), b("SNY"),
    b("Marquee"), b("Bally Sports"), b("FanDuel Sports"), b("Spectrum SportsNet"), b("Big Ten Network"), b("BTN"),
    b("SEC Network"), b("ACC Network"), b("Pac-12 Network"), b("Golf Channel"), b("Tennis Channel"), b("Univision"),
    b("TUDN"), b("Telemundo"), b("Paramount+"), b("Prime Video"), b("Apple TV"), b("Willow"), b("NFL Game Pass"),
    b("NBA League Pass"),
    // Canada
    b("TSN", *upTo(5)), b("Sportsnet", "One", "360"), b("RDS", "2"), b("TVA Sports", "2"),
    // UK and Ireland
    b("Sky Sports"), b("Sky Sports Main Event"), b("Sky Sports Premier League"), b("Sky Sports Football"),
    b("Sky Sports Cricket"), b("Sky Sports Golf"), b("Sky Sports F1"), b("Sky Sports Action"), b("Sky Sports Arena"),
    b("Sky Sports Mix"), b("Sky Sports News"), b("Sky Sports Racing"), b("Sky Sports Tennis"), b("Sky Sports Plus"),
    b("TNT Sports", *upTo(4)), b("BT Sport", *upTo(4)), b("Premier Sports", "1", "2"), b("Premier Sports Ireland"),
    b("BBC One"), b("BBC Two"), b("BBC iPlayer"), b("ITV", *upTo(4)), numbered("Channel", "4", "5"), b("Viaplay"),
    b("LaLigaTV"),
    // Europe
    b("beIN Sports", *upTo(10)), b("beIN Sports Max", *upTo(10)), b("Canal+"), b("Canal Plus"), b("Canal+ Sport"),
    b("RMC Sport", "1", "2"), b("L'Equipe"), b("Eurosport", "1", "2"), b("DAZN", "1", "2"), b("Sky Sport", *upTo(10)),
    b("Sky Sport Bundesliga"), b("Sky Sport Uno"), b("Sky Sport Calcio"), b("Sky Sport Top Event"), b("Sky Top Event"),
    b("Rai Sport"), b("Rai", "1", "2", "3"), b("Movistar"), b("Movistar Plus"), b("Movistar LaLiga"), b("Sport TV", *upTo(5)),
    b("SportTV", *upTo(5)), b("Eleven Sports", *upTo(6)), b("Arena Sport", *upTo(6)), b("Polsat Sport"), b("Ziggo Sport"),
    b("ESPN NL"), b("Nova Sport", *upTo(5)), b("Cosmote Sport", *upTo(9)), b("Digi Sport", *upTo(4)), b("Sport Klub", *upTo(6)),
    b("Setanta Sports"), b("Match TV"), b("ServusTV"), b("ORF"), b("ZDF"), b("ARD"), b("Sportdigital"), b("TF1"),
    numbered("France", "2", "3"), numbered("TV", "2"), b("SVT"), b("NRK"), b("Ziggo"),
    // Rest of the world
    b("SuperSport"), b("Optus Sport"), b("Kayo"), b("Fox Footy"), b("Fox Cricket"), b("Stan Sport"), b("Star Sports", "1", "2", "3"),
    b("Sony Sports"), b("Sony Ten", "1", "2", "3"), b("Ten Sports"), b("PTV Sports"), b("Sky Sport NZ"), b("TyC Sports"),
    b("TNT Sports Argentina"), b("ESPN Brasil"), b("SporTV", "2", "3"), b("Premiere"), b("Claro Sports"),
    b("Fox Sports Mexico"), b("Win Sports"), b("GolTV"), b("Cazé TV"), b("Caze TV"), b("CazeTV"), numbered("Canal", "5"),
    b("FanCode"), b("SonyLiv"), b("Sony LIV"), b("StarzPlay"), b("SSC"), b("Abu Dhabi Sports"), b("Shahid"), b("Alkass"),
    b("Arryadia"), b("OnTime Sports"), b("Astro Supersport"), b("beIN Sports Connect")
)

/** Every channel's name, longest first so "Sky Sports Main Event" wins over "Sky Sports". */
internal val SPORTS_LIVE_BROADCASTER: Regex = Regex(
    SPORTS_LIVE_BROADCASTERS.sortedByDescending { it.name.length }
        .joinToString("|", prefix = "(?<![\\p{L}\\p{N}])(?:", postfix = ")(?![\\p{L}\\p{N}])") { it.pattern },
    RegexOption.IGNORE_CASE
)

/**
 * [value], one channel kept from a link name, without its number: the channel's name when that is a channel alone, else
 * null; [value] itself when it carries no number. Which channel it is: the longest name that reads it whole.
 */
internal fun sportsLiveChannelWithoutNumber(value: String): String? {
    val (channel, match) = BROADCASTERS_BY_LENGTH.firstNotNullOfOrNull { c -> c.exact.matchEntire(value)?.let { c to it } } ?: return value
    val number = match.groups.takeIf { it.size > 1 }?.get(1)?.takeIf { it.value.any(Char::isDigit) }
    if (number == null && !channel.needsChannel) return value
    if (channel.needsChannel) return null
    return value.substring(0, number!!.range.first).trimEnd(' ', '.', '_', '-')
}

/** Whether [value], one channel kept from a link name, carries a number (its own channel's). */
internal fun sportsLiveChannelHasNumber(value: String): Boolean = sportsLiveChannelWithoutNumber(value) != value

private val BROADCASTERS_BY_LENGTH = SPORTS_LIVE_BROADCASTERS.sortedByDescending { it.name.length }
