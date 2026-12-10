package com.nuvio.tv.ui.screens.sportslive

/**
 * Lazy list keys that can never repeat (#1177). A LazyColumn/LazyRow crashes on two items with one key, and
 * the ids behind our rows come from addons and feeds (the same game twice in one list, two leaders under one
 * category). The first holder of a key keeps it unchanged, so focus memory and saved scroll keys still find it;
 * a later repeat gets "#2", "#3", ... in list order.
 */
internal fun <T> List<T>.uniqueLazyKeys(key: (T) -> String): List<String> {
    val bases = map(key)
    val taken = bases.toHashSet()
    val seen = HashSet<String>(size)
    return bases.map { base ->
        if (seen.add(base)) {
            base
        } else {
            var n = 2
            while ("$base#$n" in taken) n++
            "$base#$n".also { taken.add(it); seen.add(it) }
        }
    }
}

/** Row kinds for `contentType`, so Compose reuses a composition only between rows of the same shape. */
internal object SportsLiveLazyType {
    const val HEADER = "header"
    const val ROW = "row"
    const val NOTE = "note"
    const val CARD = "card"
}
