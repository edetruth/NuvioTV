package com.nuvio.tv.ui.screens.sportslive

/**
 * #683 item 4, owner 2026-12-02: TV channels and networks a hidden replay's link may keep by name
 * ([sportsLiveReplayLinkName]). A channel's name never carries a score, and without it a picker's links read alike.
 *
 * DATA, not rules: one public broadcaster or network per line, words as they are written (any space, dot, dash or
 * underscore between them, or none, matches; case is ignored). A channel number may follow ("ESPN 2", "beIN SPORTS 3"),
 * never one that starts a score ("ESPN 2-1" keeps "ESPN"). Only TV channels and networks belong here, never an add-on,
 * a stream provider or a host (SportsLiveReplayLinkNamesTest guards it).
 */
internal val SPORTS_LIVE_BROADCASTERS: List<String> = listOf(
    // US
    "ESPN", "ESPN2", "ESPNU", "ESPNews", "ESPN Deportes", "ESPN+", "ABC", "CBS", "CBS Sports", "CBS Sports Network",
    "NBC", "NBC Sports", "NBCSN", "Peacock", "Fox", "Fox Sports", "FS1", "FS2", "Fox Deportes", "Fox Soccer Plus",
    "TNT", "TBS", "truTV", "NBA TV", "NFL Network", "NFL RedZone", "NHL Network", "MLB Network", "MSG", "NESN",
    "YES Network", "SNY", "Marquee", "Bally Sports", "FanDuel Sports", "Spectrum SportsNet", "Big Ten Network", "BTN",
    "SEC Network", "ACC Network", "Pac-12 Network", "Golf Channel", "Tennis Channel", "Univision", "TUDN", "Telemundo",
    "Paramount+", "Prime Video", "Apple TV", "Willow", "NFL Game Pass", "NBA League Pass",
    // Canada
    "TSN", "Sportsnet", "RDS", "TVA Sports",
    // UK and Ireland
    "Sky Sports", "Sky Sports Main Event", "Sky Sports Premier League", "Sky Sports Football", "Sky Sports Cricket",
    "Sky Sports Golf", "Sky Sports F1", "Sky Sports Action", "Sky Sports Arena", "Sky Sports Mix", "Sky Sports News",
    "Sky Sports Racing", "Sky Sports Tennis", "Sky Sports Plus", "TNT Sports", "BT Sport", "Premier Sports",
    "Premier Sports Ireland", "BBC One", "BBC Two", "BBC iPlayer", "ITV", "ITV1", "ITV4", "Channel 4", "Channel 5",
    "Viaplay", "LaLigaTV",
    // Europe
    "beIN Sports", "beIN Sports Max", "Canal+", "Canal Plus", "Canal+ Sport", "RMC Sport", "L'Equipe", "Eurosport",
    "DAZN", "Sky Sport", "Sky Sport Bundesliga", "Sky Sport Uno", "Sky Sport Calcio", "Sky Sport Top Event", "Sky Top Event", "Rai Sport", "Rai 1", "Rai 2",
    "Movistar", "Movistar Plus", "Movistar LaLiga", "Sport TV", "SportTV", "Eleven Sports", "Arena Sport", "Polsat Sport",
    "Ziggo Sport", "ESPN NL", "Nova Sport", "Cosmote Sport", "Digi Sport", "Sport Klub", "Setanta Sports", "Match TV",
    "ServusTV", "ORF", "ZDF", "ARD", "Sportdigital", "TF1", "France 2", "France 3", "TV2", "SVT", "NRK", "Ziggo",
    // Rest of the world
    "SuperSport", "Optus Sport", "Kayo", "Fox Footy", "Fox Cricket", "Stan Sport", "Star Sports", "Sony Sports",
    "Sony Ten", "Ten Sports", "PTV Sports", "A Sports", "Sky Sport NZ", "TyC Sports", "TNT Sports Argentina",
    "ESPN Brasil", "SporTV", "Premiere", "Claro Sports", "Fox Sports Mexico", "Win Sports", "GolTV", "Cazé TV", "Caze TV", "CazeTV", "Canal 5", "FanCode", "SonyLiv", "Sony LIV", "StarzPlay",
    "SSC", "Abu Dhabi Sports", "Shahid", "Alkass", "Arryadia", "OnTime Sports", "Astro Supersport", "beIN Sports Connect"
)

/** One channel name of [SPORTS_LIVE_BROADCASTERS], longest first so "Sky Sports Main Event" wins over "Sky Sports". */
internal val SPORTS_LIVE_BROADCASTER: Regex = Regex(
    SPORTS_LIVE_BROADCASTERS.sortedByDescending { it.length }.joinToString("|", prefix = "(?<![\\p{L}\\p{N}])(?:", postfix = ")") { name ->
        name.split(' ').joinToString("[ ._-]?") { Regex.escape(it) }
    } + """(?:[ ._-]?\d{1,2}(?!\d|\s*[-–—:]\s*\d))?(?![\p{L}\p{N}])""",
    RegexOption.IGNORE_CASE
)
