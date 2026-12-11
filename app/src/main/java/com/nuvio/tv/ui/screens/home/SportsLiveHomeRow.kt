package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.sportslive.SportsLiveDisplayText
import com.nuvio.tv.core.sportslive.classicProbablyLive
import com.nuvio.tv.core.sportslive.displayName
import com.nuvio.tv.core.sportslive.scores.GameArt
import com.nuvio.tv.core.sportslive.scores.ScoreChip
import com.nuvio.tv.core.sportslive.scores.ScoreChipStrings
import com.nuvio.tv.core.sportslive.SportsLiveEndedGames
import com.nuvio.tv.core.sportslive.scores.ScoreChips
import com.nuvio.tv.core.sportslive.scores.ScoreSnapshot
import com.nuvio.tv.core.sportslive.scores.ScoreState
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerContext
import com.nuvio.tv.core.sportslive.scores.SpoilerPolicy
import com.nuvio.tv.core.sportslive.scores.SpoilerSurface
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.core.sportslive.SportsLivePillTime
import com.nuvio.tv.core.sportslive.SportsLiveSportKind
import com.nuvio.tv.ui.screens.sportslive.awaitingStartText
import com.nuvio.tv.ui.screens.sportslive.liveNowItemTag
import java.time.ZoneId
import java.util.Locale

/** The synthetic Home row that shows live Sports & Live items, marked by sentinel ids. */
object SportsLiveHomeRow {
    const val ADDON_ID = "nuvio.sportslive"
    const val BASE_URL = "nuvio://sports-live"
    const val CATALOG_ID = "live_now"

    /** Home's words for the hero (V2 phase 10): "Live now", "★ Your team", "2 streams". */
    data class Words(
        val liveNow: String,
        val yourTeam: String,
        val streams: (Int) -> String,
        /** A sport's word ("Soccer"), for the tag when no league is known (Live Now's rule). */
        val sportWord: (SportsLiveSportKind) -> String = { it.name.lowercase().replaceFirstChar(Char::uppercase) }
    )

    /**
     * [scoreLabels] (item streamKey → [SportsLiveHomeMeta.statusLine]) replace a card's label line (its release
     * info), so a live game shows its clock and score under its title and in the hero.
     *
     * With [words] (V2 phase 10) a game's card carries no addon image at all (Home draws the section's game card in
     * its place, [rememberLiveNowCardArt]: two sides, or the neutral card for any other game, live.19 F3 / #182, so no
     * addon art that may carry a score or only a channel's logo), and the hero reads "NBA · Live now" (the genres
     * line) and "★ Your team · 2 streams" (the description) instead of the addon's type, date and blurb. Titles are
     * cleaned of pipes and stray spaces ([SportsLiveHomeMeta.cleanTitle]).
     */
    fun build(
        items: List<SportsLiveItem>,
        title: String,
        scoreLabels: Map<String, String> = emptyMap(),
        words: Words? = null,
        /** Each card's tag read with its score ([tags]); without one the hero's eyebrow is read from the card alone. */
        tags: Map<String, String> = emptyMap(),
        /** "Starts 7:00 PM" for a game the score feed says has not started ([starts]): the hero's eyebrow, never "Live now". */
        starts: Map<String, String> = emptyMap()
    ): CatalogRow = CatalogRow(
        addonId = ADDON_ID,
        addonName = "Sports & Live",
        addonBaseUrl = BASE_URL,
        catalogId = CATALOG_ID,
        catalogName = title,
        type = ContentType.UNKNOWN,
        rawType = "sport",
        items = items.map { item ->
            // Clean addon text (#100): the card and hero show the display name and no taglines; Details
            // loads the addon's own meta.
            val clean = item.meta.copy(
                name = SportsLiveHomeMeta.cleanTitle(item.displayName),
                description = SportsLiveDisplayText.description(item.meta.description)
            )
            val labelled = scoreLabels[item.streamKey]?.let { clean.copy(releaseInfo = it) } ?: clean
            val drawn = words != null && SportsLiveHomeMeta.drawsCard(item)
            val meta = if (words == null) {
                labelled
            } else {
                labelled.copy(
                    // The hero's status line is the score label only: never the addon's date ("Nov 19, 20:30").
                    releaseInfo = scoreLabels[item.streamKey],
                    genres = listOf(SportsLiveHomeMeta.eyebrow(
                        // Live Now's own tag for the row (RC TV finding): its league ("EPL"), else the sport word; never a
                        // catalog's or addon's name, never a catch-all ("Other").
                        (tags[item.streamKey] ?: liveNowItemTag(item, null, words.sportWord)).ifEmpty { null },
                        // live.25 #226: a pre-game stream reads its start, as its card does; never "Live now".
                        starts[item.streamKey] ?: words.liveNow
                    )),
                    description = SportsLiveHomeMeta.extraLine(item.followed, item.sourceCount, words.yourTeam, words.streams),
                    // A game is drawn (logos, clock, score): never the addon's art with LIVE or a score baked in.
                    poster = if (drawn) null else labelled.poster,
                    background = if (drawn) null else labelled.background,
                    landscapePoster = if (drawn) null else labelled.landscapePoster,
                    logo = if (drawn) null else labelled.logo
                )
            }
            // The card's own art as its landscape poster: a channel's art carries its logo, so the focused
            // card draws no title over it.
            val art = meta.backdropUrl
            if (meta.landscapePoster.isNullOrBlank() && !art.isNullOrBlank()) meta.copy(landscapePoster = art) else meta
        },
        isLoading = false,
        hasMore = false,
        supportsSkip = false
    )

    /** Home shows scores ([SpoilerPolicy]): under Show only, as Home has no reveal. */
    fun showsScores(mode: ScoresMode?): Boolean =
        SpoilerPolicy.visibility(mode, revealed = false, SpoilerContext(SpoilerSurface.HOME_HERO)).showsScore

    /**
     * The Live now cards' score labels, by item streamKey (two addons may share an item id): the status line
     * ("● 4:12 · Q3 · IND 80–88 PHI"), with [liveFormat] ("● %1$s") marking a live one. Only under Show: Home
     * has no focus reveal, so Hide until focused (and Off, or no strict match) shows nothing there.
     */
    fun scoreLabels(
        items: List<SportsLiveItem>,
        scores: Map<String, ScoreSnapshot>,
        mode: ScoresMode?,
        strings: ScoreChipStrings,
        liveFormat: String
    ): Map<String, String> = if (!showsScores(mode)) emptyMap() else items.mapNotNull { item ->
        val snapshot = scores[item.streamKey]
        val chip = ScoreChips.of(item, snapshot, mode, revealed = false) ?: return@mapNotNull null
        // l24 polish P1: the hero reads "… · Live now" over this line, so a final never gives one (the card leaves the row).
        if (chip is ScoreChip.Final) return@mapNotNull null
        // "● 4:12 · Q3 · IND 80–88 PHI" (V2 phase 10): the hero's status line, the abbreviations from the matched game.
        item.streamKey to SportsLiveHomeMeta.statusLine(
            chip, GameArt.of(item, snapshot), strings, liveFormat,
            halves = com.nuvio.tv.ui.screens.sportslive.panelPlaysHalves(snapshot?.league)
        )
    }.toMap()

    /**
     * The Live now cards' tags by item streamKey (live.24): the game identity's, read with each game's [scores] as the
     * card itself reads it ([rememberLiveNowCardArt]), so the hero's eyebrow says what the focused card says ("NCAAM",
     * not "BASKETBALL").
     */
    fun tags(items: List<SportsLiveItem>, scores: Map<String, ScoreSnapshot>, sportWord: (SportsLiveSportKind) -> String): Map<String, String> =
        items.associate { item -> item.streamKey to liveNowItemTag(item, scores[item.streamKey], sportWord) }

    /**
     * The hero's eyebrow for the Live now cards whose matched game has not started (live.25 #226), by item streamKey:
     * [startsFormat] ("Starts %1$s") round the start as the card's footer words it ([rememberLiveNowCardArt]): the time
     * today, [tomorrowFormat] ("Tomorrow %1$s"), else a weekday or date. A game with no strict match, or one under way,
     * has none: its hero keeps "Live now".
     */
    fun starts(
        items: List<SportsLiveItem>,
        scores: Map<String, ScoreSnapshot>,
        startsFormat: String,
        tomorrowFormat: String,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        /** #375, #513: games waiting for ESPN's first answer: "Started 7:00 PM" ([startedFormat]), else [checkingWord]. */
        awaiting: Set<String> = emptySet(),
        checkingWord: String? = null,
        startedFormat: String = "Started %1\$s",
        /** #375: games Live Now shows Probably ended: [probablyEndedWord]. */
        probablyEnded: Set<String> = emptySet(),
        probablyEndedWord: String? = null,
        /** L5: a game ESPN has postponed or cancelled reads ESPN's word ("Canceled"), else this ("Postponed"), never Live now. */
        postponedWord: String? = null,
        /** #515: ESPN's word in ours ([ScoreChipStrings.offWord]); null: as ESPN gives it. */
        chipStrings: ScoreChipStrings? = null,
        /** live.29 step 7a (ESPN-first list only): games ESPN has not confirmed: [probablyLiveWord], never "Live now". */
        probablyLive: Set<String> = emptySet(),
        probablyLiveWord: String? = null,
        /**
         * Review M1 (ESPN-first list only): the card's truth words by card key ([homeTruthWords]) for a game not started,
         * postponed or over: the hero says what its card says. Null under the classic list.
         */
        truthWords: ((String) -> String?)? = null
    ): Map<String, String> = items.mapNotNull { item ->
        truthWords?.invoke(item.streamKey)?.let { return@mapNotNull item.streamKey to it }
        val snapshot = scores[item.streamKey]
        // G12: suspended or delayed too (ESPN's OFF state), as its card's footer says: the hero never reads "Live now" then.
        if (postponedWord != null && !item.isChannel && ScoreChips.matchedEvent(item, snapshot)?.state == ScoreState.OFF) {
            val raw = ScoreChips.matchedEvent(item, snapshot)?.clockText
            val text = chipStrings?.offWord(raw, postponedWord) ?: raw?.takeIf { it.isNotBlank() } ?: postponedWord
            return@mapNotNull item.streamKey to text
        }
        if (probablyEndedWord != null && item.streamKey in probablyEnded) return@mapNotNull item.streamKey to probablyEndedWord
        // MD3 (#1337): under the classic list (no truth words) the hero reads the card's own label ([classicProbablyLive]; a game still waiting for ESPN reads its start, as its card),
        // so a listed-live game ESPN does not confirm never reads "Live now" over a card that says Probably live.
        if (probablyLiveWord != null && (item.streamKey in probablyLive || (truthWords == null && item.streamKey !in awaiting && classicProbablyLive(item, snapshot, nowMs)))) return@mapNotNull item.streamKey to probablyLiveWord
        val pre = ScoreChips.matchedEvent(item, snapshot)?.state == ScoreState.PRE
        val waiting = !pre && item.streamKey in awaiting
        if (!pre && !waiting) return@mapNotNull null
        val art = GameArt.of(item, snapshot)
        val time = art?.let { shown ->
            when (val pill = GameArt.kickoff(shown, nowMs, zone, locale)) {
                is SportsLivePillTime.Today -> pill.time
                is SportsLivePillTime.Tomorrow -> String.format(tomorrowFormat, pill.time)
                is SportsLivePillTime.Other -> pill.text
                null -> null
            }
        }
        when {
            pre -> time?.let { item.streamKey to String.format(startsFormat, it) }
            // #513: the same words as Live Now's waiting row ([awaitingStartText]).
            // G3b: a bare date is no start time: "Checking score…", as the card under it.
            else -> (time?.takeIf { art?.hasTimeOfDay == true }?.let { awaitingStartText(it, art?.startMs, true, nowMs, startedFormat, startsFormat, it) } ?: checkingWord)
                ?.let { item.streamKey to it }
        }
    }.toMap()

    fun isLiveNowRow(addonBaseUrl: String): Boolean = addonBaseUrl == BASE_URL

    /**
     * Whether [stableKey] ([com.nuvio.tv.domain.model.catalogRowStableKey]: "<addon>_<url hash>_<type>_<catalog>") is the Live now
     * row's, whatever the type part reads (a grid card passes its own item type; #580).
     */
    fun isLiveNowRowKey(stableKey: String): Boolean = stableKey.startsWith("${ADDON_ID}_") && stableKey.endsWith("_$CATALOG_ID")

    /** The Live now row always ends with See all, which opens the section, whatever its size. */
    fun alwaysShowsSeeAll(row: CatalogRow): Boolean = isLiveNowRow(row.addonBaseUrl)
}
