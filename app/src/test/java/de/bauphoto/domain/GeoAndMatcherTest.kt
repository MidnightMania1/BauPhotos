package de.bauphoto.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoAndMatcherTest {
    private val base = GeoPoint(48.13743, 11.57549)
    private val metersPerDegLat = 111_195.0
    private fun north(m: Double) = GeoPoint(base.lat + m / metersPerDegLat, base.lon)
    private fun site(id: String, center: GeoPoint, r: Int = 150) = SiteCandidate(id, id, center, r)

    @Test fun distance_knownPoints() {
        val d = distanceMeters(GeoPoint(48.13743, 11.57549), GeoPoint(48.13906, 11.56590))
        assertEquals(730.0, d, 15.0)
    }

    @Test fun match_none() {
        assertEquals(MatchResult.NoMatch, SiteMatcher.match(base, listOf(site("a", north(500.0)))))
    }

    @Test fun match_single() {
        val r = SiteMatcher.match(base, listOf(site("a", north(100.0))))
        assertTrue(r is MatchResult.Single)
        r as MatchResult.Single
        assertEquals("a", r.site.siteId)
        assertTrue(r.distanceM in 95.0..105.0)
    }

    @Test fun match_boundaryInclusive() {
        val s = site("a", north(150.0))
        val exact = distanceMeters(base, s.center)
        val r = SiteMatcher.match(base, listOf(s.copy(radiusM = kotlin.math.ceil(exact).toInt())))
        assertTrue(r is MatchResult.Single)
    }

    @Test fun match_multiple_sortedByDistance() {
        val r = SiteMatcher.match(base, listOf(site("far", north(120.0)), site("near", north(40.0))))
        assertTrue(r is MatchResult.Multiple)
        r as MatchResult.Multiple
        assertEquals(listOf("near", "far"), r.options.map { it.first.siteId })
    }

    @Test fun match_respectsPerSiteRadius() {
        val r = SiteMatcher.match(base, listOf(site("small", north(200.0), 150), site("big", north(-200.0), 300)))
        assertTrue(r is MatchResult.Single)
        assertEquals("big", (r as MatchResult.Single).site.siteId)
    }

    @Test fun match_emptyList_noMatch() {
        assertEquals(MatchResult.NoMatch, SiteMatcher.match(base, emptyList()))
    }
}
