package de.bauphoto.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.MediaItem
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.data.RootFolder
import de.bauphoto.data.testSite
import de.bauphoto.domain.CHUNK_SIZE
import de.bauphoto.domain.GeoPoint
import de.bauphoto.testutil.FakeGraphApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UploaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var graph: FakeGraphApi
    private lateinit var repo: SiteRepository
    private lateinit var uploader: Uploader

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        graph = FakeGraphApi()
        repo = SiteRepository(graph, db.siteDao(), { RootFolder("d", "root", "Baustellen") }, tmp.root)
        uploader = Uploader(graph, db.mediaDao(), db.siteDao(), repo)
        graph.addSiteFolder("fs", "Site s", null)
    }

    @After fun tearDown() = db.close()

    private suspend fun site() = testSite("s").copy(folderItemId = "fs").also { db.siteDao().upsert(it) }

    private fun file(size: Long, name: String = "m.bin"): File =
        File(tmp.root, name).apply { writeBytes(Random(1).nextBytes(size.toInt())) }

    private suspend fun media(f: File, type: MediaType = MediaType.PHOTO, siteId: String = "s", uploadUrl: String? = null): Long =
        db.mediaDao().insert(
            MediaItem(
                localPath = f.path, type = type, capturedAt = 1L, lat = null, lon = null, accuracyM = null,
                siteId = siteId, remoteName = "2026-11-28_14-03-22_florian." + (if (type == MediaType.PHOTO) "jpg" else "mp4"),
                status = MediaStatus.QUEUED, uploadUrl = uploadUrl,
            ),
        )

    private suspend fun status(id: Long) = db.mediaDao().byId(id)!!.status

    @Test fun smallFile_simpleUpload_markedDone_fileDeleted() = runTest {
        site()
        val f = file(1000)
        val bytes = f.readBytes()
        val id = media(f)
        assertTrue(uploader.runOnce(allowVideos = true))
        assertEquals(MediaStatus.DONE, status(id))
        assertFalse(f.exists())
        assertArrayEquals(bytes, graph.files["fs" to "2026-11-28_14-03-22_florian.jpg"])
    }

    @Test fun largeFile_uploadsAllChunks_inOrder() = runTest {
        site()
        val f = file(2 * CHUNK_SIZE + 5)
        val bytes = f.readBytes()
        val id = media(f, MediaType.VIDEO)
        assertTrue(uploader.runOnce(allowVideos = true))
        assertEquals(MediaStatus.DONE, status(id))
        assertEquals(listOf(0L, CHUNK_SIZE, 2 * CHUNK_SIZE), graph.chunkRanges.map { it.first })
        assertArrayEquals(bytes, graph.files["fs" to "2026-11-28_14-03-22_florian.mp4"])
    }

    @Test fun resume_usesSessionOffset() = runTest {
        site()
        val f = file(2 * CHUNK_SIZE)
        val url = graph.createUploadSession("d", "fs", "2026-11-28_14-03-22_florian.mp4")
        graph.sessions[url]!!.apply { received = CHUNK_SIZE; data += f.readBytes().copyOfRange(0, CHUNK_SIZE.toInt()).toList() }
        val id = media(f, MediaType.VIDEO, uploadUrl = url)
        assertTrue(uploader.runOnce(allowVideos = true))
        assertEquals(listOf(CHUNK_SIZE), graph.chunkRanges.map { it.first })
        assertEquals(MediaStatus.DONE, status(id))
    }

    @Test fun expiredSession_restartsFromZero() = runTest {
        site()
        val f = file(2 * CHUNK_SIZE + 10) // above SMALL_UPLOAD_LIMIT → session upload
        val id = media(f, MediaType.VIDEO, uploadUrl = "https://upload/expired")
        assertTrue(uploader.runOnce(allowVideos = true))
        assertEquals(0L, graph.chunkRanges.first().first)
        assertEquals(MediaStatus.DONE, status(id))
    }

    @Test fun networkErrorMidway_keepsProgress_returnsFalse() = runTest {
        site()
        val f = file(2 * CHUNK_SIZE + 5)
        val bytes = f.readBytes()
        val id = media(f, MediaType.VIDEO)
        graph.failChunkCall = 2
        assertFalse(uploader.runOnce(allowVideos = true))
        val m = db.mediaDao().byId(id)!!
        assertEquals(MediaStatus.QUEUED, m.status)
        assertNotNull(m.uploadUrl)
        assertEquals(CHUNK_SIZE, m.uploadedBytes)
        assertTrue(f.exists())

        assertTrue(uploader.runOnce(allowVideos = true))
        assertEquals(MediaStatus.DONE, status(id))
        assertArrayEquals(bytes, graph.files["fs" to "2026-11-28_14-03-22_florian.mp4"])
    }

    @Test fun pendingSitePushedBeforeMedia() = runTest {
        val s = repo.createLocalSite("Neu", GeoPoint(48.0, 11.0), 150, null, "florian")
        val id = media(file(10), siteId = s.id)
        assertTrue(uploader.runOnce(allowVideos = true))
        val saved = db.siteDao().byId(s.id)!!
        assertFalse(saved.pendingCreate)
        assertEquals(MediaStatus.DONE, status(id))
        assertNotNull(graph.files[saved.folderItemId!! to "2026-11-28_14-03-22_florian.jpg"])
    }

    @Test fun pendingSiteOffline_mediaStaysQueued() = runTest {
        val s = repo.createLocalSite("Neu", GeoPoint(48.0, 11.0), 150, null, "florian")
        val id = media(file(10), siteId = s.id)
        graph.failCreateFolder = true
        assertFalse(uploader.runOnce(allowVideos = true))
        assertEquals(MediaStatus.QUEUED, status(id))
    }

    @Test fun videosSkipped_whenNotAllowed() = runTest {
        site()
        val photo = media(file(10, "p.jpg"))
        val video = media(file(10, "v.mp4"), MediaType.VIDEO)
        assertTrue(uploader.runOnce(allowVideos = false))
        assertEquals(MediaStatus.DONE, status(photo))
        assertEquals(MediaStatus.QUEUED, status(video))
    }

    @Test fun missingFolder_marksFailed() = runTest {
        site()
        graph.folders.remove("fs")
        val id = media(file(10))
        uploader.runOnce(allowVideos = true)
        val m = db.mediaDao().byId(id)!!
        assertEquals(MediaStatus.FAILED, m.status)
        assertEquals("Baustellen-Ordner nicht gefunden", m.error)
    }

    @Test fun missingLocalFile_marksFailed() = runTest {
        site()
        val f = file(10).also { it.delete() }
        val id = media(f)
        uploader.runOnce(allowVideos = true)
        assertEquals(MediaStatus.FAILED, status(id))
    }
}
