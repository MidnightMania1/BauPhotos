package de.bauphoto.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteJsonTest {
    private val sample = SiteJson(
        id = "8f1c", name = "Hauptstr 12, München", lat = 48.1, lon = 11.5, radiusM = 200,
        address = "Hauptstr 12, München", createdBy = "florian", createdAt = "2026-11-28T14:03:22Z",
    )

    @Test fun siteJson_roundTrip() {
        val text = SiteJsonCodec.encode(sample)
        assertEquals(sample, SiteJsonCodec.decode(text))
        assertEquals(
            setOf("id", "name", "lat", "lon", "radiusM", "address", "createdBy", "createdAt"),
            Json.parseToJsonElement(text).jsonObject.keys,
        )
    }

    @Test fun siteJson_missingRadius_defaults150() {
        val s = SiteJsonCodec.decode("""{"id":"a","name":"n","lat":1.0,"lon":2.0,"createdBy":"x","createdAt":"t"}""")
        assertEquals(150, s.radiusM)
    }

    @Test fun siteJson_ignoresUnknownKeys() {
        val s = SiteJsonCodec.decode("""{"id":"a","name":"n","lat":1.0,"lon":2.0,"createdBy":"x","createdAt":"t","extra":42}""")
        assertEquals("a", s.id)
    }

    @Test fun siteJson_toSite_andBack() {
        val site = sample.toSite(driveId = "d1", folderItemId = "f1")
        assertEquals("d1", site.driveId)
        assertEquals("f1", site.folderItemId)
        assertEquals(false, site.pendingCreate)
        assertEquals(sample, site.toJson())
        assertEquals(200, site.toCandidate().radiusM)
    }
}
