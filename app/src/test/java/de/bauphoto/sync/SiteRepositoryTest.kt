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
            clock = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC),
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
        graph.writeTextError = IOException("offline")
        runCatching { repo.pushPending() }.also { assertTrue(it.exceptionOrNull() is IOException) }
        assertTrue(db.siteDao().byId(s.id)!!.pendingCreate)
        graph.writeTextError = null
        repo.pushPending()
        assertEquals(1, graph.createFolderCalls)
        assertFalse(db.siteDao().byId(s.id)!!.pendingCreate)
    }

    @Test fun pushPending_repeated_keepsSingleSiteFile() = runTest {
        val s = repo.createLocalSite("Weg 3", GeoPoint(48.1, 11.5), 150, null, "florian")
        repo.pushPending()
        val pushed = db.siteDao().byId(s.id)!!
        db.siteDao().upsert(pushed.copy(pendingCreate = true)) // e.g. app killed after the JSON upload
        repo.pushPending()
        assertEquals(listOf("_baustelle.json"), graph.files.keys.filter { it.first == pushed.folderItemId }.map { it.second })
    }

    @Test fun sync_takesFolderLastModified_keepsNewerLocal() = runTest {
        graph.addSiteFolder("fa", "A", json("a"))
        graph.addSiteFolder("fb", "B", json("b"))
        graph.folders["fa"] = graph.folders["fa"]!!.copy(lastModified = 5_000)
        graph.folders["fb"] = graph.folders["fb"]!!.copy(lastModified = 5_000)
        db.siteDao().upsert(testSite("a").copy(lastUsedAt = 9_000))
        repo.sync()
        assertEquals(9_000L, db.siteDao().byId("a")!!.lastUsedAt)
        assertEquals(5_000L, db.siteDao().byId("b")!!.lastUsedAt)
    }

    private suspend fun syncedSite(): String {
        graph.addSiteFolder("fa", "Hauptstr 12", json("a"))
        repo.sync()
        return "a"
    }

    @Test fun updateSite_synced_renamesFolder_rewritesJson_updatesLocal() = runTest {
        val id = syncedSite()
        repo.updateSite(id, "Hauptstr 12/1", 300, GeoPoint(49.0, 12.0))
        assertEquals("Hauptstr 12-1", graph.folders["fa"]!!.name)
        val written = SiteJsonCodec.decode(graph.files["fa" to "_baustelle.json"]!!.decodeToString())
        assertEquals(300, written.radiusM)
        assertEquals(49.0, written.lat, 0.0)
        assertEquals("Hauptstr 12-1", written.name)
        val local = db.siteDao().byId(id)!!
        assertEquals("Hauptstr 12-1", local.name)
        assertEquals(300, local.radiusM)
        assertEquals(12.0, local.lon, 0.0)
    }

    @Test fun updateSite_sameName_noRename_keepsLocation() = runTest {
        val id = syncedSite()
        repo.updateSite(id, "Hauptstr 12", 200, null)
        assertEquals(0, graph.renameCalls)
        assertEquals(48.0, db.siteDao().byId(id)!!.lat, 0.0)
        assertEquals(200, db.siteDao().byId(id)!!.radiusM)
    }

    @Test fun updateSite_pending_localOnly() = runTest {
        val s = repo.createLocalSite("Neu", GeoPoint(48.1, 11.5), 150, null, "florian")
        val foldersBefore = graph.folders.size
        repo.updateSite(s.id, "Neu 2", 250, null)
        assertEquals(foldersBefore, graph.folders.size)
        assertEquals(0, graph.renameCalls)
        assertEquals("Neu 2", db.siteDao().byId(s.id)!!.name)
        assertTrue(db.siteDao().byId(s.id)!!.pendingCreate)
    }

    @Test fun updateSite_invalidRadius_rejected() = runTest {
        val id = syncedSite()
        assertTrue(runCatching { repo.updateSite(id, "X", 0, null) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { repo.updateSite(id, "X", 1001, null) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, graph.renameCalls)
    }

    @Test fun files_synced_listsMedia_pendingEmpty() = runTest {
        val id = syncedSite()
        graph.files["fa" to "a.jpg"] = byteArrayOf(1)
        assertEquals(listOf("a.jpg"), repo.files(id).map { it.name })
        val p = repo.createLocalSite("Neu", GeoPoint(48.1, 11.5), 150, null, "florian")
        assertTrue(repo.files(p.id).isEmpty())
    }
}
