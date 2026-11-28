package de.bauphoto.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

fun testSite(id: String, pending: Boolean = false, lat: Double = 48.0, lon: Double = 11.0, radiusM: Int = 150) = Site(
    id = id, name = "Site $id", lat = lat, lon = lon, radiusM = radiusM, address = null, createdBy = "t",
    createdAt = 0L, driveId = if (pending) null else "d", folderItemId = if (pending) null else "f-$id",
    pendingCreate = pending,
)

fun testMedia(siteId: String?, status: MediaStatus, type: MediaType = MediaType.PHOTO, path: String = "/x.jpg") = MediaItem(
    localPath = path, type = type, capturedAt = 0L, lat = null, lon = null, accuracyM = null,
    siteId = siteId, remoteName = "x.jpg", status = status,
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DaoTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    @Test fun dao_deleteSyncedNotIn_keepsPending() = runTest {
        val dao = db.siteDao()
        dao.upsert(testSite("keep"))
        dao.upsert(testSite("gone"))
        dao.upsert(testSite("local", pending = true))
        dao.deleteSyncedNotIn(listOf("keep"))
        assertEquals(setOf("keep", "local"), dao.all().map { it.id }.toSet())
    }

    @Test fun dao_uploadable_excludesWaitingAndDone() = runTest {
        val dao = db.mediaDao()
        dao.insert(testMedia("s", MediaStatus.QUEUED))
        dao.insert(testMedia("s", MediaStatus.UPLOADING))
        dao.insert(testMedia("s", MediaStatus.FAILED))
        dao.insert(testMedia(null, MediaStatus.WAITING_FOR_SITE))
        dao.insert(testMedia("s", MediaStatus.DONE))
        assertEquals(
            setOf(MediaStatus.QUEUED, MediaStatus.UPLOADING, MediaStatus.FAILED),
            dao.uploadable().map { it.status }.toSet(),
        )
    }

    @Test fun dao_pending_onlyPendingSites() = runTest {
        val dao = db.siteDao()
        dao.upsert(testSite("a"))
        dao.upsert(testSite("b", pending = true))
        assertEquals(listOf("b"), dao.pending().map { it.id })
    }
}
