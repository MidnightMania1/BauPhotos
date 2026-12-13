package de.bauphoto.ui.sites

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.MediaType
import de.bauphoto.data.RootFolder
import de.bauphoto.data.testSite
import de.bauphoto.domain.GeoPoint
import de.bauphoto.graph.RemoteFile
import de.bauphoto.location.Fix
import de.bauphoto.location.Place
import de.bauphoto.sync.SiteRepository
import de.bauphoto.testutil.FakeGraphApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SitesViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var graph: FakeGraphApi
    private lateinit var vm: SitesViewModel
    private var fix: Fix? = null
    private var address: String? = null
    private var place: Place? = null
    private var lookups = 0
    private var enqueued = 0
    private val sort = MutableStateFlow(SiteSort.NAME_ASC)
    private lateinit var mediaDir: File
    private lateinit var viewDir: File

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        graph = FakeGraphApi()
        mediaDir = tmp.newFolder("media")
        viewDir = File(tmp.root, "view")
        vm = SitesViewModel(
            repo = SiteRepository(graph, db.siteDao(), { RootFolder("d", "root", "B") }),
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir, viewDir = viewDir,
            locate = { fix }, address = { lookups++; address }, userName = { "Florian" },
            findAddress = { q -> place?.takeIf { q == "Hauptstr 5, Bochum" } },
            enqueueUpload = { enqueued++ }, enqueueSync = {},
            sortFlow = sort, saveSort = { sort.value = it },
            clock = Clock.fixed(Instant.parse("2026-12-12T09:30:00Z"), ZoneId.of("Europe/Berlin")),
        )
    }

    @After fun tearDown() { db.close(); Dispatchers.resetMain() }

    @Test fun list_appliesSearchAndSort() = runTest {
        db.siteDao().upsert(testSite("a").copy(name = "Hauptstr 12"))
        db.siteDao().upsert(testSite("b").copy(name = "Bahnhof"))
        db.siteDao().upsert(testSite("c").copy(name = "Am Hauptplatz"))
        assertEquals(listOf("Am Hauptplatz", "Bahnhof", "Hauptstr 12"), vm.sites.first { it.size == 3 }.map { it.name })
        vm.query.value = "haupt"
        assertEquals(listOf("Hauptstr 12", "Am Hauptplatz"), vm.sites.first { it.size == 2 }.map { it.name })
        vm.setSort(SiteSort.NAME_DESC)
        assertEquals(SiteSort.NAME_DESC, sort.value)
    }

    @Test fun importMedia_queuesEachFileForThatSite() = runTest {
        db.siteDao().upsert(testSite("s"))
        vm.importMedia(
            "s",
            listOf(
                "image/jpeg" to { "jpg-bytes".byteInputStream() },
                "video/mp4" to { "mp4-bytes".byteInputStream() },
            ),
        ).join()
        val items = db.mediaDao().uploadable().sortedBy { it.type }
        assertEquals(listOf(MediaType.PHOTO, MediaType.VIDEO), items.map { it.type })
        assertTrue(items.all { it.siteId == "s" })
        assertEquals(listOf("2026-12-12_10-30_florian.jpg", "2026-12-12_10-30_florian.mp4"), items.map { it.remoteName })
        assertEquals("jpg-bytes", File(items[0].localPath).readText())
        assertTrue(File(items[1].localPath).parentFile == mediaDir)
        assertEquals(1, enqueued)
    }

    @Test fun newSiteHere_withoutGps_showsMessage() = runTest {
        vm.newSiteHere().join()
        assertNull(vm.newSite.value)
        assertEquals(NO_GPS, vm.message.value)
    }

    @Test fun noGpsMessage_explainsWhatToDo() {
        assertTrue(NO_GPS.contains("draußen") && NO_GPS.contains("WLAN"))
    }

    @Test fun newSiteHere_showsLocatingWhileWaitingForGps() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Fix?>()
        val vm2 = SitesViewModel(
            repo = SiteRepository(graph, db.siteDao(), { RootFolder("d", "root", "B") }),
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir, viewDir = viewDir,
            locate = { gate.await() }, address = { null }, userName = { "Florian" },
            enqueueUpload = {}, enqueueSync = {}, sortFlow = sort, saveSort = {},
        )
        val job = vm2.newSiteHere()
        assertTrue(vm2.locating.value)
        vm2.newSiteHere() // second tap while locating is ignored
        gate.complete(Fix(GeoPoint(48.1, 11.5), 5f))
        job.join()
        assertEquals(false, vm2.locating.value)
        assertTrue(vm2.newSite.value != null)
    }

    @Test fun newSiteHere_locationSwitchedOff_saysSoWithoutSearching() = runTest {
        var asked = false
        val vm2 = SitesViewModel(
            repo = SiteRepository(graph, db.siteDao(), { RootFolder("d", "root", "B") }),
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir, viewDir = viewDir,
            locate = { asked = true; null }, address = { null }, userName = { "Florian" },
            enqueueUpload = {}, enqueueSync = {}, sortFlow = sort, saveSort = {},
            locationEnabled = { false },
        )
        vm2.newSiteHere().join()
        assertEquals(LOCATION_OFF, vm2.message.value)
        assertEquals(false, asked)
    }

    @Test fun newSiteHere_withGps_confirm_createsPendingSiteAndUploads() = runTest {
        fix = Fix(GeoPoint(48.1, 11.5), 6f)
        address = "Weg 3, Ulm"
        vm.newSiteHere().join()
        assertEquals("Weg 3, Ulm", vm.newSite.value!!.suggestedName)
        vm.confirmNewSite("Weg 3, Ulm", 200).join()
        val site = db.siteDao().all().single()
        assertTrue(site.pendingCreate)
        assertEquals(200, site.radiusM)
        assertEquals(48.1, site.lat, 0.0)
        assertEquals("Florian", site.createdBy)
        assertNull(vm.newSite.value)
        assertEquals(1, enqueued)
    }

    @Test fun editSite_useCurrentLocation_withoutGps_keepsSiteAndShowsMessage() = runTest {
        db.siteDao().upsert(testSite("s", pending = true))
        vm.editSite("s", "Neu", 300, useCurrentLocation = true).join()
        assertEquals("Site s", db.siteDao().byId("s")!!.name)
        assertEquals(NO_GPS, vm.message.value)
    }

    @Test fun editSite_pending_savesAndConfirms() = runTest {
        db.siteDao().upsert(testSite("s", pending = true))
        fix = Fix(GeoPoint(49.0, 12.0), 5f)
        vm.editSite("s", "Neu", 300, useCurrentLocation = true).join()
        val s = db.siteDao().byId("s")!!
        assertEquals("Neu", s.name)
        assertEquals(49.0, s.lat, 0.0)
        assertEquals("Gespeichert", vm.message.value)
    }

    @Test fun openFile_downloadsIntoEmptiedViewDir() = runTest {
        val site = testSite("s")
        graph.files["f-s" to "a.jpg"] = "photo".toByteArray()
        viewDir.mkdirs(); File(viewDir, "old.mp4").writeText("old")
        vm.openFile(site, RemoteFile("f-s/a.jpg", "a.jpg", 5, "image/jpeg")).join()
        val opened = vm.toOpen.value!!
        assertEquals("photo", opened.file.readText())
        assertEquals("image/jpeg", opened.mimeType)
        assertEquals(listOf(opened.file), viewDir.listFiles()!!.toList())
        assertNull(vm.opening.value)
    }

    @Test fun openFile_offline_showsMessageAndLeavesNothing() = runTest {
        graph.failDownload = true
        vm.openFile(testSite("s"), RemoteFile("f-s/a.jpg", "a.jpg", 5, "image/jpeg")).join()
        assertNull(vm.toOpen.value)
        assertEquals(OPEN_FAILED, vm.message.value)
        assertTrue(viewDir.listFiles().orEmpty().isEmpty())
        assertNull(vm.opening.value)
    }

    @Test fun thumbnail_isCached_includingMissingOnes() = runTest {
        val site = testSite("s")
        val photo = RemoteFile("f-s/a.jpg", "a.jpg", 5, "image/jpeg")
        val video = RemoteFile("f-s/b.mp4", "b.mp4", 5, "video/mp4")
        repeat(2) { vm.thumbnail(site, photo); vm.thumbnail(site, video) }
        assertEquals(listOf<Byte>(1, 2, 3), vm.thumbnail(site, photo)!!.toList())
        assertEquals(2, graph.thumbnailCalls)
    }

    @Test fun newSiteAtAddress_found_proposesAndCreatesSiteThere() = runTest {
        place = Place(GeoPoint(51.48, 7.21), "Hauptstraße 5, Bochum")
        vm.newSiteAtAddress("  Hauptstr 5, Bochum ").join()
        assertEquals("Hauptstraße 5, Bochum", vm.newSite.value!!.suggestedName)
        assertEquals(false, vm.searching.value)
        vm.confirmNewSite("Hauptstraße 5, Bochum", 150).join()
        val site = db.siteDao().all().single()
        assertEquals(51.48, site.lat, 0.0)
        assertEquals("Hauptstraße 5, Bochum", site.address)
        assertEquals(0, lookups) // no reverse geocoding needed for a typed address
    }

    @Test fun newSiteAtAddress_notFound_showsMessage() = runTest {
        vm.newSiteAtAddress("Nirgendwo 1").join()
        assertNull(vm.newSite.value)
        assertEquals(ADDRESS_NOT_FOUND, vm.message.value)
    }

    @Test fun newSiteHere_looksUpAddressOnlyOnce() = runTest {
        fix = Fix(GeoPoint(48.1, 11.5), 6f)
        address = "Weg 3, Ulm"
        vm.newSiteHere().join()
        vm.confirmNewSite("Weg 3, Ulm", 200).join()
        assertEquals("Weg 3, Ulm", db.siteDao().all().single().address)
        assertEquals(1, lookups)
    }
}
