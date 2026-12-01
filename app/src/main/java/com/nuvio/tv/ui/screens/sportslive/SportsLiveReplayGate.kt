package com.nuvio.tv.ui.screens.sportslive

import androidx.annotation.VisibleForTesting
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sportslive.scores.ScoresMode
import com.nuvio.tv.core.sportslive.scores.SpoilerProtection
import com.nuvio.tv.data.local.SportsLivePreferencesDataStore
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.SportsLiveItem
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/**
 * The replay gate (#117, #459, #362): one question asked where a title is opened, wherever from (Search, the Library,
 * Continue Watching, a restored back stack): "is this a sports replay whose result the active profile hides?". Only
 * replays the app has listed in Sports & Live ([remember]) are known; any other title is never touched (owner,
 * 2026-12-01). [SportsLiveExtraSources.isSpoilerSafe] asks it, so the Detail page, Stream screen, player, next episode,
 * Sources and the Library button mask as from the section, and nothing is recorded as watch progress.
 *
 * The answer is the section's own rule for a replay with no ESPN game ([sportsLiveHidesReplayLinks]) under the active
 * profile's Scores setting and protection ([Rule]), read at call time. It fails closed for a known replay: masked while
 * that setting is not read yet or belongs to another profile (a switch), and, restored from disk without its card, by
 * the team folder rule. The section's own "result shows" decision for a replay (a game revealed on Results,
 * [markShown]) holds while that profile's setting and protection are unchanged.
 */
object SportsLiveReplayGate {
    /** A seen replay is known this long after it was last listed (a Library or Continue Watching open days later). */
    const val KEEP_MS = 14 * 24 * 60 * 60_000L

    /** At most this many replays are known; the ones listed longest ago go first. */
    const val MAX_KNOWN = 3_000

    // A known replay listed again is saved again (its keep time renewed) once its last save is this old.
    private const val RESAVE_MS = 24 * 60 * 60_000L

    // At most this many "result shows" marks; each is the section's decision for one replay it opened.
    private const val MAX_SHOWN = 50

    /** The active profile's rule: whose ([profileId]) Scores setting [mode] and [protection]. */
    data class Rule(val profileId: Int, val mode: ScoresMode, val protection: SpoilerProtection)

    // [item]: the card as the section listed it (this process); null when read back from disk.
    private class Known(val folder: Boolean, val seenAtMs: Long, val item: SportsLiveItem?)

    private val lock = Any()
    private val known = LinkedHashMap<String, Known>()
    // A known team folder's videos (its Detail page's episodes), to their folder; this process only.
    private val videos = HashMap<String, String>()
    private val shown = LinkedHashMap<String, Rule>()

    @Volatile
    private var rule: Rule? = null

    @Volatile
    internal var activeProfile: () -> Int? = { null }

    @Volatile
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    @Volatile
    private var store: SportsLiveMaskStore? = null

    /** App start: the replays known by the last process, still in their keep time, read back; every change saved to [store]. */
    fun install(store: SportsLiveMaskStore) {
        this.store = store
        val now = nowMs()
        val lines = store.read()?.split('\n') ?: return
        if (lines.firstOrNull() != VERSION) return
        synchronized(lock) {
            for (line in lines.drop(1)) {
                val fields = line.split(SEP)
                if (fields.size != 3 || fields[0].isBlank()) continue
                val seenAt = fields[1].toLongOrNull() ?: continue
                if (now - seenAt !in 0L until KEEP_MS || fields[0] in known) continue
                known[fields[0]] = Known(folder = fields[2] == FOLDER, seenAtMs = seenAt, item = null)
            }
        }
    }

    /** The active profile's rule, as it changes ([SportsLiveReplayGateFeed]); null: not read yet. */
    fun onRule(rule: Rule?) {
        this.rule = rule
    }

    /**
     * [replays], the Replays tab as the section lists it (newest first): known from now on, with their alternates.
     * Saved only when one is new or its keep time needs renewing.
     */
    fun remember(replays: List<SportsLiveItem>) {
        if (replays.isEmpty()) return
        val now = nowMs()
        var changed = false
        synchronized(lock) {
            // The oldest first, so the newest are the last to go over the cap.
            for (card in replays.asReversed()) {
                for (item in listOf(card) + card.alternates) {
                    val id = item.id.takeIf(::storable) ?: continue
                    val before = known.remove(id)
                    if (before == null || now - before.seenAtMs >= RESAVE_MS) changed = true
                    val seenAt = if (before == null || now - before.seenAtMs >= RESAVE_MS) now else before.seenAtMs
                    // Followed teams are read from the profile at call time, never from the card.
                    known[id] = Known(item.apiType == SERIES, seenAt, item.copy(followed = false, alternates = emptyList()))
                }
            }
            while (known.size > MAX_KNOWN) {
                val oldest = known.keys.first()
                known.remove(oldest)
                videos.values.removeAll { it == oldest }
                changed = true
            }
        }
        if (changed) save()
    }

    /** [videoIds], the videos of [id] (a known team folder, or one of its videos): masked with their folder. */
    fun rememberVideos(id: String, videoIds: Collection<String>) {
        synchronized(lock) {
            val folder = id.takeIf { it in known } ?: videos[id] ?: return
            videoIds.filter { it.isNotBlank() && it != folder }.forEach { videos[it] = folder }
        }
    }

    /**
     * The section opened known replay [id] with its result [shownNow] (a game revealed on Results) or hidden: the first
     * holds while the active profile's rule is the one read now; anything else is the gate's own answer again.
     */
    fun markShown(id: String, shownNow: Boolean) {
        val current = currentRule()
        synchronized(lock) {
            shown.remove(id)
            if (!shownNow || current == null || id !in known) return
            shown[id] = current
            while (shown.size > MAX_SHOWN) shown.remove(shown.keys.first())
        }
    }

    /** Whether [id] (a known replay, or a video of a known team folder) is masked for the active profile. */
    fun hides(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        val now = nowMs()
        val (entry, shownUnder) = synchronized(lock) {
            val key = id.takeIf { it in known } ?: videos[id] ?: return false
            val entry = known[key] ?: return false
            entry to shown[key]
        }
        if (now - entry.seenAtMs >= KEEP_MS) return false
        val current = currentRule() ?: return true
        // The very rule read when the section decided: any later read (a setting, a protection change) decides again.
        if (shownUnder === current) return false
        val protection = current.protection
        val item = entry.item
        if (item == null || entry.folder) return sportsLiveReplayFolderHides(current.mode, protection)
        return sportsLiveHidesReplayLinks(item, replay = true, mode = current.mode, match = null, revealed = emptySet(), protection = protection)
    }

    // The rule, when it is the active profile's.
    private fun currentRule(): Rule? = rule?.takeIf { it.profileId == activeProfile() }

    private fun save() {
        val store = store ?: return
        val text = synchronized(lock) {
            buildString {
                append(VERSION)
                known.forEach { (id, entry) ->
                    append('\n').append(id).append(SEP).append(entry.seenAtMs).append(SEP).append(if (entry.folder) FOLDER else GAME)
                }
            }
        }
        store.write(text)
    }

    private fun storable(id: String): Boolean = id.isNotBlank() && '\n' !in id && SEP !in id

    private const val VERSION = "v1"
    private const val SEP = '\u001F'
    private const val FOLDER = "f"
    private const val GAME = "g"
    private const val SERIES = "series"

    @VisibleForTesting
    internal fun reset() {
        synchronized(lock) {
            known.clear()
            videos.clear()
            shown.clear()
        }
        rule = null
        store = null
        activeProfile = { null }
        nowMs = { System.currentTimeMillis() }
    }
}

/**
 * The active profile's Scores setting and protection for [SportsLiveReplayGate], tagged with that profile; started at app
 * start. A profile switch restarts the read, so until the new profile's setting arrives the old rule no longer matches
 * the active profile and known replays stay masked.
 */
@Singleton
class SportsLiveReplayGateFeed @Inject constructor(
    private val prefs: SportsLivePreferencesDataStore,
    private val profileManager: ProfileManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        SportsLiveReplayGate.activeProfile = {
            if (profileManager.activeProfileReady.value) profileManager.activeProfileId.value else null
        }
        scope.launch {
            profileManager.activeProfileId.flatMapLatest { pid ->
                combine(prefs.scoreSettings, prefs.spoilerProtection) { settings, protection ->
                    SportsLiveReplayGate.Rule(pid, settings.mode, protection)
                }
            }.collect { SportsLiveReplayGate.onRule(it) }
        }
    }
}

/**
 * #638: the id a player masks by: its content, or the video it plays when only that one is a hidden replay's (a team
 * folder's episode under another content id); [contentId] when neither is.
 */
fun sportsLiveSpoilerMaskId(contentId: String?, videoId: String?): String? =
    listOf(contentId, videoId).firstOrNull(SportsLiveExtraSources::isSpoilerSafe) ?: contentId

/**
 * [item], a card in Search, the Library or a Home row, as it shows: a hidden replay's ([SportsLiveExtraSources.isSpoilerSafe])
 * with its title score-masked and no artwork, blurb or release info, any of which may carry the result; any other as is.
 */
fun sportsLiveCardPreview(item: MetaPreview): MetaPreview {
    if (!SportsLiveExtraSources.isSpoilerSafe(item.id)) return item
    return item.copy(
        name = hiddenReplayText(item.name) ?: item.name,
        poster = null,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        landscapePoster = null,
        rawPosterUrl = null,
        trailers = emptyList(),
        trailerYtIds = emptyList()
    )
}

/**
 * The titles Search suggests (its strip and the keyboard's bar) for [items], its add-ons' results: a hidden replay's
 * score-masked as its card shows it ([sportsLiveCardPreview]); any other as the add-on gives it.
 */
fun sportsLiveSuggestionNames(items: List<MetaPreview>): List<String> = items.map { sportsLiveCardPreview(it).name }

/** [items], the Home hero's slides (title, logo, blurb, backdrop), each as its card shows it ([sportsLiveCardPreview]). */
fun sportsLiveHeroItems(items: List<MetaPreview>): List<MetaPreview> = items.map(::sportsLiveCardPreview)

/** [item], a Continue Watching card, as it shows: a hidden replay's (or its episode's) masked as [sportsLiveCardPreview]. */
fun sportsLiveContinueWatchingItem(item: ContinueWatchingItem): ContinueWatchingItem = when (item) {
    is ContinueWatchingItem.InProgress -> {
        val progress = item.progress
        if (!hidden(progress.contentId, progress.videoId)) item else item.copy(
            progress = progress.copy(
                name = hiddenReplayText(progress.name) ?: progress.name,
                poster = null,
                backdrop = null,
                logo = null,
                episodeTitle = hiddenReplayText(progress.episodeTitle)
            ),
            episodeDescription = null,
            episodeThumbnail = null,
            releaseInfo = null,
            originalPoster = null,
            customLandscapePoster = null
        )
    }
    is ContinueWatchingItem.NextUp -> {
        val info = item.info
        if (!hidden(info.contentId, info.videoId)) item else item.copy(
            info = info.copy(
                name = hiddenReplayText(info.name) ?: info.name,
                poster = null,
                backdrop = null,
                logo = null,
                episodeTitle = hiddenReplayText(info.episodeTitle),
                episodeDescription = null,
                thumbnail = null,
                releaseInfo = null
            ),
            originalPoster = null,
            customLandscapePoster = null
        )
    }
}

private fun hidden(contentId: String?, videoId: String?): Boolean =
    SportsLiveExtraSources.isSpoilerSafe(contentId) || SportsLiveExtraSources.isSpoilerSafe(videoId)
