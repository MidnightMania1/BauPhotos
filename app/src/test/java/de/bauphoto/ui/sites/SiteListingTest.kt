package de.bauphoto.ui.sites

import de.bauphoto.data.testSite
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteListingTest {
    private val a = testSite("1").copy(name = "alpha", createdAt = 3, lastUsedAt = 10)
    private val b = testSite("2").copy(name = "Beta", createdAt = 1, lastUsedAt = 30)
    private val c = testSite("3").copy(name = "gamma", createdAt = 2, lastUsedAt = 0) // never used → counts as createdAt
    private val all = listOf(c, a, b)

    private fun ids(sort: SiteSort, query: String = "") = listSites(all, query, sort).map { it.id }

    @Test fun nameAsc_ignoresCase() = assertEquals(listOf("1", "2", "3"), ids(SiteSort.NAME_ASC))
    @Test fun nameDesc() = assertEquals(listOf("3", "2", "1"), ids(SiteSort.NAME_DESC))
    @Test fun createdNewest() = assertEquals(listOf("1", "3", "2"), ids(SiteSort.CREATED_NEWEST))
    @Test fun createdOldest() = assertEquals(listOf("2", "3", "1"), ids(SiteSort.CREATED_OLDEST))
    @Test fun usedNewest() = assertEquals(listOf("2", "1", "3"), ids(SiteSort.USED_NEWEST))
    @Test fun usedOldest() = assertEquals(listOf("3", "1", "2"), ids(SiteSort.USED_OLDEST))

    @Test fun search_filtersAndRanksBeforeSort() {
        val sites = listOf(
            testSite("x").copy(name = "Hauptstr 5", createdAt = 9),
            testSite("y").copy(name = "Hauptstr 12", createdAt = 1),
            testSite("z").copy(name = "Bahnhof", createdAt = 5),
        )
        assertEquals(listOf("y", "x"), listSites(sites, "haupt 12", SiteSort.CREATED_NEWEST).map { it.id })
    }
}
