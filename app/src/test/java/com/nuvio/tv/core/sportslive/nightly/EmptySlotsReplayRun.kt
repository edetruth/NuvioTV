package com.nuvio.tv.core.sportslive.nightly

import com.nuvio.tv.core.sportslive.SportsLiveEmptySlots
import com.nuvio.tv.core.sportslive.SportsLiveItemBucketer
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * #704: what the empty-slot rule hides on feed-lab series (lab-to-series.py). Skipped unless [ENV_SERIES] and [ENV_OUT] are
 * set. Per step: raw rows of channel-kind catalogs, rows kept by describeCatalog, rows hidden, and of the hidden ones how many
 * name a game or are live (must be 0). Hidden row keys (hashed) once. No listing text is written.
 */
class EmptySlotsReplayRun {
    @Test
    fun run() {
        val series = System.getenv(ENV_SERIES)?.takeIf { it.isNotBlank() }
        val out = System.getenv(ENV_OUT)?.takeIf { it.isNotBlank() }
        assumeTrue("empty slots replay: $ENV_SERIES and $ENV_OUT unset", series != null && out != null)
        val stride = System.getenv(ENV_STRIDE)?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        val hiddenKeys = LinkedHashSet<String>()
        File(out!!).bufferedWriter(Charsets.UTF_8).use { writer ->
            for (path in series!!.split(',').map(String::trim).filter(String::isNotEmpty)) {
                val parsed = NightlySeriesFormat.parse(File(path).readText(Charsets.UTF_8))
                parsed.steps.forEachIndexed { index, step ->
                    if (index % stride != 0) return@forEachIndexed
                    val kept = NightlySeriesFormat.items(step).map { it.meta.id }.toSet()
                    var raw = 0; var hidden = 0; var withTeams = 0; var live = 0
                    for (catalog in step.catalogs) {
                        val metas = step.metas.filter { it.catalog == catalog.id }
                        raw += metas.size
                        for (meta in metas) {
                            if (meta.key in kept) continue
                            val wording = SportsLiveEmptySlots.isEmptySlotName(meta.title)
                            if (!wording) continue
                            hidden++
                            hiddenKeys += meta.key
                            val item = SportsLiveItemBucketer.describe(
                                com.nuvio.tv.domain.model.MetaPreview(
                                    id = meta.key, type = com.nuvio.tv.domain.model.ContentType.UNKNOWN, rawType = "sport", name = meta.title,
                                    poster = null, posterShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, background = null, logo = null,
                                    description = meta.description, releaseInfo = meta.releaseInfo, imdbRating = null, genres = meta.genres
                                ),
                                com.nuvio.tv.domain.model.ClaimedCatalog(
                                    com.nuvio.tv.domain.model.Addon(
                                        id = catalog.addon, name = catalog.addon, version = "0", description = null, logo = null,
                                        baseUrl = "https://example.invalid", catalogs = emptyList(), types = emptyList(), resources = emptyList()
                                    ),
                                    com.nuvio.tv.domain.model.CatalogDescriptor(
                                        type = com.nuvio.tv.domain.model.ContentType.UNKNOWN, rawType = catalog.type, id = catalog.id, name = catalog.name
                                    ),
                                    "${catalog.addon}|${catalog.type}|${catalog.id}", catalog.kind
                                ),
                                step.atMs
                            )
                            if (item.teams != null) withTeams++
                            if (item.isLive) live++
                        }
                    }
                    writer.write("S\t${File(path).nameWithoutExtension}\t${step.atMs}\traw=$raw\tkept=${kept.size}\thidden=$hidden\thiddenWithTeams=$withTeams\thiddenLive=$live\n")
                }
            }
            for (key in hiddenKeys) writer.write("H\t$key\n")
        }
    }

    private companion object {
        const val ENV_SERIES = "NUVIO_REPLAY_SERIES"
        const val ENV_OUT = "NUVIO_REPLAY_OUT"
        const val ENV_STRIDE = "NUVIO_REPLAY_STRIDE"
    }
}
