package de.bauphoto.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.RootFolder
import de.bauphoto.data.SiteJsonCodec
import de.bauphoto.data.testSite
import de.bauphoto.domain.GeoPoint
import de.bauphoto.testutil.FakeGraphApi
import kotlinx.coroutines.test.runTest
import org.junit.After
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
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SiteRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var graph: FakeGraphApi
    private lateinit var repo: SiteRepository

    private fun json(id: String, name: String = "N$id", lat: Double = 48.0) =
        """{"id":"$id","name":"$name","lat":$lat,"lon":11.0,"radiusM":150,"createdBy":"x","createdAt":"2026-11-28T10:00:00Z"}"""

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        graph = FakeGraphApi()
        repo = SiteRepository(
            graph = graph, dao = db.siteDao(), rootFolder = { RootFolder("d", "root", "Baustellen") },
            tmpDir = tmp.root, clock = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC),
        )
    }

    @After fun tearDown() = db.close()

    @Test fun sync_importsFoldersWithJson() = runTest {
        graph.addSiteFolder("fa", "Hauptstr 12", json("a"))
        graph.addSiteFolder("fb", "Weg 3", json("b"))
        assertEquals(2, repo.sync())
        val a = db.siteDao().byId("a")!!
        assertEquals("fa", a.folderItemId)
        assertEquals("d", a.driveId)
        assertEquals("Hauptstr 12", a.name) // folder name wins (folder may be renamed in OneDrive)
        assertFalse(a.pendingCreate)
    }

    @Test fun sync_skipsFolderWithoutJson_andMalformedJson() = runTest {
        graph.addSiteFolder("fa", "Gut", json("a"))
        graph.addSiteFolder("fx", "Manuell angelegt", null)
        graph.addSiteFolder("fy", "Kaputt", "{nicht json")
        assertEquals(1, repo.sync())
        assertEquals(listOf("a"), db.siteDao().all().map { it.id })
    }

    // _baustelle.json is written by any team member with write access: out-of-range values must not be trusted.
    @Test fun sync_skipsSiteJsonWithOutOfRangeValues() = runTest {
        fun j(id: String, lat: Double, lon: Double, r: Int) =
            """{"id":"$id","name":"n","lat":$lat,"lon":$lon,"radiusM":$r,"createdBy":"x","createdAt":"t"}"""
        graph.addSiteFolder("ok", "Gut", j("ok", 48.0, 11.0, 1000))
        graph.addSiteFolder("r0", "Radius 0", j("r0", 48.0, 11.0, 0))
        graph.addSiteFolder("rBig", "Radius riesig", j("rBig", 48.0, 11.0, 10_000_000))
        graph.addSiteFolder("lat", "Breite falsch", j("lat", 91.0, 11.0, 150))
        graph.addSiteFolder("lon", "Länge falsch", j("lon", 48.0, -181.0, 150))
        assertEquals(1, repo.sync())
        assertEquals(listOf("ok"), db.siteDao().all().map { it.id })
    }

    @Test fun sync_removesDeletedRemoteSites_keepsPending() = runTest {
        db.siteDao().upsert(testSite("old"))
        db.siteDao().upsert(testSite("local", pending = true))
        graph.addSiteFolder("fa", "A", json("a"))
        repo.sync()
        assertEquals(setOf("a", "local"), db.siteDao().all().map { it.id }.toSet())
    }

    @Test fun sync_networkError_keepsLocalSites() = runTest {
        db.siteDao().upsert(testSite("old"))
        graph.folders.remove("root") // listChildFolders now fails
        runCatching { repo.sync() }
        assertEquals(listOf("old"), db.siteDao().all().map { it.id })
    }

    @Test fun createLocalSite_isPendingAndMatchable() = runTest {
        val s = repo.createLocalSite("Hauptstr 12/1", GeoPoint(48.1, 11.5), 200, "Hauptstr 12/1", "florian")
        assertTrue(s.pendingCreate)
        assertEquals(Instant.parse("2026-11-28T12:00:00Z").toEpochMilli(), s.createdAt)
        assertEquals(listOf(s.id), repo.candidates().map { it.siteId })
        assertEquals(200, repo.candidates().single().radiusM)
    }

    @Test fun pushPending_createsSanitizedFolder_writesJson_clearsFlag() = runTest {
        val s = repo.createLocalSite("Hauptstr 12/1, München?", GeoPoint(48.1, 11.5), 150, null, "florian")
        repo.pushPending()
        val saved = db.siteDao().byId(s.id)!!
        assertFalse(saved.pendingCreate)
        assertNotNull(saved.folderItemId)
        assertEquals("Hauptstr 12-1, München", graph.folders[saved.folderItemId]!!.name)
        val written = SiteJsonCodec.decode(graph.files[saved.folderItemId!! to "_baustelle.json"]!!.decodeToString())
        assertEquals(s.id, written.id)
        assertEquals(48.1, written.lat, 0.0)
    }

    @Test fun pushPending_folderRenamedByConflict_storesReturnedId() = runTest {
        graph.addSiteFolder("fx", "Weg 3", null)
        val s = repo.createLocalSite("Weg 3", GeoPoint(48.1, 11.5), 150, null, "florian")
        repo.pushPending()
        val saved = db.siteDao().byId(s.id)!!
        assertEquals("Weg 3 1", saved.name)
        assertEquals("Weg 3 1", graph.folders[saved.folderItemId]!!.name)
    }

    @Test fun pushPending_jsonUploadFails_retryDoesNotCreateSecondFolder() = runTest {
        val s = repo.createLocalSite("Weg 3", GeoPoint(48.1, 11.5), 150, null, "florian")
        graph.failUploadSmallCall = 1
        runCatching { repo.pushPending() }.also { assertTrue(it.exceptionOrNull() is IOException) }
        assertTrue(db.siteDao().byId(s.id)!!.pendingCreate)
        repo.pushPending()
        assertEquals(1, graph.createFolderCalls)
        assertFalse(db.siteDao().byId(s.id)!!.pendingCreate)
    }
}
