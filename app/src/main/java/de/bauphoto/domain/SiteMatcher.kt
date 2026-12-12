package de.bauphoto.domain

data class SiteCandidate(val siteId: String, val name: String, val center: GeoPoint, val radiusM: Int)

sealed interface MatchResult {
    data object NoMatch : MatchResult
    data class Single(val site: SiteCandidate, val distanceM: Double) : MatchResult
    /** Sorted ascending by distance. */
    data class Multiple(val options: List<Pair<SiteCandidate, Double>>) : MatchResult
}

object SiteMatcher {
    fun match(point: GeoPoint, sites: List<SiteCandidate>): MatchResult {
        val hits = sites
            .map { it to distanceMeters(point, it.center) }
            .filter { (site, d) -> d <= site.radiusM }
            .sortedBy { it.second }
        return when (hits.size) {
            0 -> MatchResult.NoMatch
            1 -> MatchResult.Single(hits[0].first, hits[0].second)
            else -> MatchResult.Multiple(hits)
        }
    }
}

/** Sites a new site at [point] with a radius of up to [maxRadiusM] could overlap, nearest first (for the overlap hint). */
fun nearbySites(point: GeoPoint, sites: List<SiteCandidate>, maxRadiusM: Int): List<Pair<SiteCandidate, Double>> =
    sites.map { it to distanceMeters(point, it.center) }
        .filter { (s, d) -> d <= maxRadiusM + s.radiusM }
        .sortedBy { it.second }
