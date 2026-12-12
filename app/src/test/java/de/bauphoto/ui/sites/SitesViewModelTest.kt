package de.bauphoto.ui.sites

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.MediaType
import de.bauphoto.data.RootFolder
import de.bauphoto.data.testSite
import de.bauphoto.domain.GeoPoint
import de.bauphoto.location.Fix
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
    private var enqueued = 0
    private val sort = MutableStateFlow(SiteSort.NAME_ASC)
    private lateinit var mediaDir: File

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        graph = FakeGraphApi()
        mediaDir = tmp.newFolder("media")
        vm = SitesViewModel(
            repo = SiteRepository(graph, db.siteDao(), { RootFolder("d", "root", "B") }),
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir,
            locate = { fix }, address = { address }, userName = { "Florian" },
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
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir,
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
            siteDao = db.siteDao(), media = db.mediaDao(), mediaDir = mediaDir,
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
}
