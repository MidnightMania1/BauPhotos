package de.bauphoto.ui.queue

import de.bauphoto.data.MediaStatus
import de.bauphoto.data.testMedia
import org.junit.Assert.assertEquals
import org.junit.Test

class StatusTextTest {
    @Test fun waiting() = assertEquals(
        "Wartet auf Baustelle – antippen zum Zuordnen", statusText(testMedia(null, MediaStatus.WAITING_FOR_SITE), 100),
    )
    @Test fun queued() = assertEquals("In Warteschlange", statusText(testMedia("s", MediaStatus.QUEUED), 100))
    @Test fun queuedWithLastError() = assertEquals(
        "In Warteschlange – letzter Versuch: timeout", statusText(testMedia("s", MediaStatus.QUEUED).copy(error = "timeout"), 100),
    )
    @Test fun queuedWithProgress() = assertEquals(
        "In Warteschlange (45 %)", statusText(testMedia("s", MediaStatus.QUEUED).copy(uploadedBytes = 45), 100),
    )
    @Test fun uploadingPercent() = assertEquals(
        "Wird hochgeladen 45 %", statusText(testMedia("s", MediaStatus.UPLOADING).copy(uploadedBytes = 45), 100),
    )
    @Test fun uploadingUnknownSize() = assertEquals("Wird hochgeladen", statusText(testMedia("s", MediaStatus.UPLOADING), 0))
    @Test fun failed() = assertEquals(
        "Fehler: Baustellen-Ordner nicht gefunden – antippen zum Zuordnen",
        statusText(testMedia("s", MediaStatus.FAILED).copy(error = "Baustellen-Ordner nicht gefunden"), 100),
    )
}
