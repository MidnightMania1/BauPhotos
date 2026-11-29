package de.bauphoto.data

import de.bauphoto.domain.GeoPoint
import de.bauphoto.domain.SiteCandidate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

const val SITE_INFO_FILE = "_baustelle.json"
const val DEFAULT_RADIUS_M = 150
const val MAX_SITE_RADIUS_M = 1000

/** Content of `_baustelle.json` inside each site folder. */
@Serializable
data class SiteJson(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int = DEFAULT_RADIUS_M,
    val address: String? = null,
    val createdBy: String,
    val createdAt: String,
)

/** `_baustelle.json` can be edited by anyone with write access to the shared folder: only trust sane values. */
fun SiteJson.isValid(): Boolean =
    lat in -90.0..90.0 && lon in -180.0..180.0 && radiusM in 1..MAX_SITE_RADIUS_M

object SiteJsonCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    fun encode(s: SiteJson): String = json.encodeToString(SiteJson.serializer(), s)
    fun decode(text: String): SiteJson = json.decodeFromString(SiteJson.serializer(), text)
}

fun SiteJson.toSite(driveId: String, folderItemId: String): Site = Site(
    id = id, name = name, lat = lat, lon = lon, radiusM = radiusM, address = address,
    createdBy = createdBy,
    createdAt = runCatching { Instant.parse(createdAt).toEpochMilli() }.getOrDefault(0L),
    driveId = driveId, folderItemId = folderItemId, pendingCreate = false,
)

fun Site.toJson(): SiteJson = SiteJson(
    id = id, name = name, lat = lat, lon = lon, radiusM = radiusM, address = address,
    createdBy = createdBy, createdAt = Instant.ofEpochMilli(createdAt).toString(),
)

fun Site.toCandidate(): SiteCandidate = SiteCandidate(id, name, GeoPoint(lat, lon), radiusM)
