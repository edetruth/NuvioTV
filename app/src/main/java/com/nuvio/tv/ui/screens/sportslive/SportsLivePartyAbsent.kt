package com.nuvio.tv.ui.screens.sportslive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyStream
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * #725 (absent, not masked): a watch party's item comes from the server (the host's, any device or profile), so no list
 * owner judged it. When it is a replay the gate hides for this profile, every Party surface shows only "The party is
 * watching something else": no title, season or episode, blurb or art, no join, no "Watch with the party", no hand-off to
 * the Stream screen and no automatic next episode. The viewer reveals it in Sports & Live > Replays and then joins as
 * usual. The party itself (members, seats, code, sync) stays. The host's shared link is withheld at the repository.
 */

/** Whether the party's [media] is a replay the gate hides for the active profile (by its title or its episode). */
fun sportsLivePartyAbsent(media: PartyMedia?): Boolean =
    media != null && (sportsLiveExcluded(media.metaId) || sportsLiveExcluded(media.videoId))

/** [sportsLivePartyAbsent] for a composable: judged again on every gate change and in the same read as a profile switch. */
@Composable
fun sportsLivePartyAbsentNow(media: PartyMedia?): Boolean {
    SportsLiveReplayGate.changes.collectAsState().value
    return sportsLivePartyAbsent(media)
}

/** The host's shared [stream] as the repository publishes it: none while its item (by [PartyStream.mediaKey]) is hidden. */
fun sportsLivePartyStream(stream: PartyStream?): PartyStream? =
    stream?.takeUnless { sportsLiveExcluded(partyKeyMetaId(it.mediaKey)) }

/** Whether the Stream screen of [videoId] / [contentId] is a hidden replay's (by its title or its episode): no shared link there. */
fun sportsLivePartyScreenAbsent(videoId: String?, contentId: String?): Boolean =
    sportsLiveExcluded(contentId) || sportsLiveExcluded(videoId)

// The title id inside a party media key ("type|metaId|season|episode").
private fun partyKeyMetaId(key: String): String? {
    val parts = key.split('|')
    return if (parts.size < 4) null else parts.subList(1, parts.size - 2).joinToString("|")
}

/**
 * The host's shared link on the Stream screen of [videoId] / [contentId] ("Shared by"): a spoiler-safe replay's link name
 * and description go through the same rule as every other link on that screen ([sportsLiveStreamScreenOrder]).
 */
fun sportsLivePartySharedStream(videoId: String?, contentId: String?, stream: Stream): Stream {
    val id = listOf(videoId, contentId).firstOrNull(SportsLiveExtraSources::isSpoilerSafe) ?: return stream
    return SportsLiveExtraSources.spoilerSafeStream(id, stream)
}

/** The one line a Party surface shows for a hidden replay. */
@Composable
fun SportsLivePartyAbsentLine(modifier: Modifier = Modifier, centered: Boolean = false) {
    Text(
        text = stringResource(R.string.sports_live_party_watching_other),
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        color = NuvioTheme.colors.TextPrimary,
        textAlign = if (centered) TextAlign.Center else TextAlign.Start,
    )
}
