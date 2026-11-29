package de.bauphoto.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class NamingAndChunksTest {
    @Test fun fileName_withoutSeconds() {
        assertEquals("2026-11-28_14-03_florian.jpg",
            mediaFileName(LocalDateTime.of(2026, 11, 28, 14, 3, 22), "florian", "jpg"))
    }

    @Test fun fileName_withNote() {
        assertEquals("2026-11-28_14-03_florian_Bewehrung Decke OG.jpg",
            mediaFileName(LocalDateTime.of(2026, 11, 28, 14, 3), "florian", "jpg", "Bewehrung Decke OG"))
    }

    @Test fun fileName_blankNote_isIgnored() {
        assertEquals("2026-11-28_14-03_florian.mp4",
            mediaFileName(LocalDateTime.of(2026, 11, 28, 14, 3), "florian", "mp4", "  :?  "))
    }

    @Test fun fileNote_removesForbiddenChars() {
        assertEquals("Decke-OG Bewehrung", sanitizeFileNote("""Decke/OG: Bewehrung?*"<>|\"""))
    }

    @Test fun fileNote_newlinesAndSpacesCollapsed() {
        assertEquals("Achse A Wand", sanitizeFileNote("  Achse A\n\tWand  "))
    }

    @Test fun fileNote_trailingDotsRemoved() {
        assertEquals("Fertig", sanitizeFileNote("Fertig..."))
    }

    @Test fun fileNote_limitedTo60Chars() {
        assertEquals(60, sanitizeFileNote("x".repeat(100)).length)
    }

    @Test fun userTag_sanitizes() {
        assertEquals("max-muller", userTag("Max Müller"))
        assertEquals("strasse", userTag("Straße"))
        assertEquals("user", userTag("  "))
    }

    @Test fun folderName_slashAndForbidden() {
        assertEquals("Hauptstr. 12-1, München", sanitizeFolderName("Hauptstr. 12/1, München?"))
        assertEquals("abc", sanitizeFolderName("""a"*:<b>\|c"""))
    }

    @Test fun folderName_trailingDotsSpaces() {
        assertEquals("Weg 3", sanitizeFolderName(" Weg 3 .. "))
    }

    @Test fun folderName_emptyAfterSanitize_fallsBack() {
        assertEquals("Baustelle", sanitizeFolderName(" ?? "))
    }

    @Test fun fallbackName() {
        assertEquals("Baustelle 2026-11-28 48.13743,11.57549",
            fallbackSiteName(LocalDate.of(2026, 11, 28), GeoPoint(48.137431, 11.575492)))
    }

    @Test fun chunkSize_isMultipleOf320KiB() {
        assertEquals(0L, CHUNK_SIZE % (320 * 1024))
        assertEquals(3_276_800L, CHUNK_SIZE)
        assertEquals(4L * 1024 * 1024, SMALL_UPLOAD_LIMIT)
    }

    @Test fun chunks_exactAndRemainder() {
        val c = CHUNK_SIZE
        assertEquals(listOf(0L until c, c until 2 * c, 2 * c..2 * c + 4), uploadChunks(2 * c + 5))
    }

    @Test fun chunks_fromOffset() {
        val c = CHUNK_SIZE
        assertEquals(listOf(c until 2 * c), uploadChunks(2 * c, fromOffset = c))
    }

    @Test fun chunks_emptyFile() {
        assertEquals(emptyList<LongRange>(), uploadChunks(0))
    }
}
