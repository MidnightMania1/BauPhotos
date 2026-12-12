package de.bauphoto.ui.sites

import de.bauphoto.data.Site
import de.bauphoto.domain.searchScore
import java.util.Locale

enum class SiteSort(val label: String) {
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    CREATED_NEWEST("Erstellt – neueste zuerst"),
    CREATED_OLDEST("Erstellt – älteste zuerst"),
    USED_NEWEST("Zuletzt benutzt – neueste zuerst"),
    USED_OLDEST("Zuletzt benutzt – älteste zuerst"),
}

/** A site that never got a photo counts as used when it was created. */
val Site.lastUsed: Long get() = maxOf(lastUsedAt, createdAt)

private fun comparator(sort: SiteSort): Comparator<Site> = when (sort) {
    SiteSort.NAME_ASC -> compareBy { it.name.lowercase(Locale.GERMAN) }
    SiteSort.NAME_DESC -> compareByDescending { it.name.lowercase(Locale.GERMAN) }
    SiteSort.CREATED_NEWEST -> compareByDescending { it.createdAt }
    SiteSort.CREATED_OLDEST -> compareBy { it.createdAt }
    SiteSort.USED_NEWEST -> compareByDescending { it.lastUsed }
    SiteSort.USED_OLDEST -> compareBy { it.lastUsed }
}

/** Without a query: all sites in the chosen order. With a query: only matches, best match first, ties in the chosen order. */
fun listSites(sites: List<Site>, query: String, sort: SiteSort): List<Site> {
    if (query.isBlank()) return sites.sortedWith(comparator(sort))
    return sites.map { it to searchScore(it.name, it.address, query) }
        .filter { it.second > 0 }
        .sortedWith(compareByDescending<Pair<Site, Int>> { it.second }.thenBy(comparator(sort)) { it.first })
        .map { it.first }
}
