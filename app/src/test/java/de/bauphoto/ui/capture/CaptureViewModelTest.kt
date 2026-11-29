package de.bauphoto.ui.capture

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.bauphoto.data.AppDatabase
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.data.RootFolder
import de.bauphoto.data.testSite
import de.bauphoto.domain.GeoPoint
import de.bauphoto.location.Fix
import de.bauphoto.sync.SiteRepository
import de.bauphoto.testutil.FakeGraphApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class CaptureViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: AppDatabase
    private lateinit var repo: SiteRepository
    private var address: String? = null
    private var freshFix: Fix? = null
    private var enqueued = 0
    private lateinit var vm: CaptureViewModel

    private val here = GeoPoint(48.0, 11.0)
    private val metersPerDegLat = 111_195.0
    private fun north(m: Double) = GeoPoint(here.lat + m / metersPerDegLat, here.lon)

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = SiteRepository(FakeGraphApi(), db.siteDao(), { RootFolder("d", "root", "B") }, tmp.root)
        vm = CaptureViewModel(
            repo = repo, media = db.mediaDao(),
            address = { address }, locate = { freshFix },
            userName = { "Florian" }, enqueueUpload = { enqueued++ },
            clock = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneId.of("Europe/Berlin")),
        )
    }

    @After fun tearDown() { db.close(); Dispatchers.resetMain() }

    private fun photo() = File(tmp.root, "p${System.nanoTime()}.jpg").apply { writeText("x") }
    private suspend fun onlyMedia() = db.mediaDao().uploadable().single()

    @Test fun singleMatch_assignsAndQueues() = runTest {
        db.siteDao().upsert(testSite("s", lat = here.lat, lon = here.lon))
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        assertEquals(CaptureUi.Assigned("Site s", lowAccuracy = false), vm.ui.value)
        val m = onlyMedia()
        assertEquals("s", m.siteId)
        assertEquals(MediaStatus.QUEUED, m.status)
        assertEquals("2026-11-28_13-00_florian.jpg", m.remoteName)
        assertEquals(1, enqueued)
    }

    @Test fun noMatch_suggestsAddress() = runTest {
        address = "Hauptstr 12, München"
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        val ui = vm.ui.value as CaptureUi.NewSite
        assertEquals("Hauptstr 12, München", ui.suggestedName)
        assertEquals(150, ui.radiusM)
        assertEquals(0, enqueued)
    }

    @Test fun noMatch_offline_suggestsFallbackName() = runTest {
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        assertEquals("Baustelle 2026-11-28 48.00000,11.00000", (vm.ui.value as CaptureUi.NewSite).suggestedName)
    }

    @Test fun noMatch_listsNearbySitesForOverlapHint() = runTest {
        db.siteDao().upsert(testSite("far", lat = north(250.0).lat, lon = here.lon, radiusM = 150))
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        val ui = vm.ui.value as CaptureUi.NewSite
        assertEquals(listOf("far"), ui.nearby.map { it.first.siteId })
        assertTrue(ui.nearby.single().second in 245.0..255.0)
    }

    @Test fun multipleMatches_asksUser_thenQueues() = runTest {
        db.siteDao().upsert(testSite("a", lat = north(80.0).lat, lon = here.lon))
        db.siteDao().upsert(testSite("b", lat = north(-30.0).lat, lon = here.lon))
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        val ui = vm.ui.value as CaptureUi.ChooseSite
        assertEquals(listOf("b", "a"), ui.options.map { it.first.siteId })
        vm.onSiteChosen(ui.mediaId, "a").join()
        assertEquals("a", onlyMedia().siteId)
        assertEquals(CaptureUi.Assigned("Site a", lowAccuracy = false), vm.ui.value)
        assertEquals(1, enqueued)
    }

    @Test fun noGpsFix_offersAllSites() = runTest {
        db.siteDao().upsert(testSite("a", lat = 50.0))
        db.siteDao().upsert(testSite("b", lat = 52.0))
        vm.onCaptured(photo(), MediaType.PHOTO, null).join()
        val ui = vm.ui.value as CaptureUi.ChooseSite
        assertEquals(setOf("a", "b"), ui.options.map { it.first.siteId }.toSet())
        assertTrue(ui.options.all { it.second == null })
        assertTrue(ui.noGps)
    }

    @Test fun noGpsFix_newSite_usesFreshFix() = runTest {
        address = "Weg 3, Ulm"
        vm.onCaptured(photo(), MediaType.PHOTO, null).join()
        val id = (vm.ui.value as CaptureUi.ChooseSite).mediaId
        freshFix = Fix(here, 8f)
        vm.onNewSiteRequested(id).join()
        assertEquals("Weg 3, Ulm", (vm.ui.value as CaptureUi.NewSite).suggestedName)
        vm.onNewSiteConfirmed(id, "Weg 3, Ulm", 150).join()
        val site = db.siteDao().all().single()
        assertEquals(here.lat, site.lat, 1e-9)
        assertEquals(site.id, onlyMedia().siteId)
    }

    @Test fun noGpsFix_newSite_noFreshFix_showsError() = runTest {
        vm.onCaptured(photo(), MediaType.PHOTO, null).join()
        val id = (vm.ui.value as CaptureUi.ChooseSite).mediaId
        vm.onNewSiteRequested(id).join()
        val ui = vm.ui.value as CaptureUi.ChooseSite
        assertEquals("Kein GPS-Standort – neue Baustelle nicht möglich. Bitte später erneut versuchen.", ui.error)
        assertTrue(db.siteDao().all().isEmpty())
    }

    @Test fun secondCaptureNearPendingSite_autoAssigned() = runTest {
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        val first = vm.ui.value as CaptureUi.NewSite
        vm.onNewSiteConfirmed(first.mediaId, "Hauptstr 12", 150).join()
        assertEquals(CaptureUi.Assigned("Hauptstr 12", lowAccuracy = false), vm.ui.value)

        vm.onCaptured(photo(), MediaType.VIDEO, Fix(north(40.0), 5f)).join()
        assertEquals(CaptureUi.Assigned("Hauptstr 12", lowAccuracy = false), vm.ui.value)
        assertEquals(1, db.siteDao().all().size)
        assertEquals(1, db.mediaDao().uploadable().map { it.siteId }.toSet().size)
    }

    @Test fun lowAccuracy_flagged() = runTest {
        db.siteDao().upsert(testSite("s", lat = here.lat, lon = here.lon))
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 80f)).join()
        assertEquals(CaptureUi.Assigned("Site s", lowAccuracy = true), vm.ui.value)
    }

    @Test fun startLocating_thenCaptured_assignsInViewModelScope() = runTest {
        db.siteDao().upsert(testSite("s", lat = here.lat, lon = here.lon))
        freshFix = Fix(here, 5f)
        vm.onCaptured(photo(), MediaType.PHOTO, vm.startLocating()).join()
        assertEquals(CaptureUi.Assigned("Site s", lowAccuracy = false), vm.ui.value)
    }

    @Test fun reassignLater_doesNotUseCurrentPosition() = runTest {
        val clock = MutableClock(Instant.parse("2026-11-28T12:00:00Z"))
        val vm2 = CaptureViewModel(
            repo = repo, media = db.mediaDao(), address = { null }, locate = { freshFix },
            userName = { "Florian" }, enqueueUpload = {}, clock = clock,
        )
        vm2.onCaptured(photo(), MediaType.PHOTO, null).join()
        val id = (vm2.ui.value as CaptureUi.ChooseSite).mediaId
        clock.instant = clock.instant.plusSeconds(10 * 60) // back at the office later
        freshFix = Fix(GeoPoint(52.0, 13.0), 5f)
        vm2.onNewSiteRequested(id).join()
        assertEquals(NO_GPS_NEW_SITE, (vm2.ui.value as CaptureUi.ChooseSite).error)
        assertNull(db.mediaDao().byId(id)!!.lat)
    }

    class MutableClock(var instant: Instant, private val zone: ZoneId = ZoneId.of("Europe/Berlin")) : Clock() {
        override fun getZone() = zone
        override fun withZone(z: ZoneId) = MutableClock(instant, z)
        override fun instant() = instant
    }

    private fun noteVm() = CaptureViewModel(
        repo = repo, media = db.mediaDao(), address = { address }, locate = { freshFix },
        userName = { "Florian" }, enqueueUpload = { enqueued++ },
        clock = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneId.of("Europe/Berlin")),
        askNote = { true },
    )

    @Test fun askNote_on_asksBeforeAssigning_thenAppendsSanitizedNote() = runTest {
        db.siteDao().upsert(testSite("s", lat = here.lat, lon = here.lon))
        val vm2 = noteVm()
        vm2.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        val ui = vm2.ui.value as CaptureUi.AskNote
        assertEquals("2026-11-28_13-00_florian.jpg", ui.baseName)
        assertEquals(0, enqueued)
        vm2.onNoteEntered(ui.mediaId, "Decke/OG").join()
        assertEquals("2026-11-28_13-00_florian_Decke-OG.jpg", onlyMedia().remoteName)
        assertEquals(CaptureUi.Assigned("Site s", lowAccuracy = false), vm2.ui.value)
    }

    @Test fun askNote_emptyText_keepsName() = runTest {
        db.siteDao().upsert(testSite("s", lat = here.lat, lon = here.lon))
        val vm2 = noteVm()
        vm2.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        vm2.onNoteEntered((vm2.ui.value as CaptureUi.AskNote).mediaId, "").join()
        assertEquals("2026-11-28_13-00_florian.jpg", onlyMedia().remoteName)
    }

    @Test fun askNote_off_noPrompt() = runTest {
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        assertTrue(vm.ui.value !is CaptureUi.AskNote)
    }

    @Test fun dismiss_leavesWaiting() = runTest {
        vm.onCaptured(photo(), MediaType.PHOTO, Fix(here, 5f)).join()
        vm.onDismiss()
        assertEquals(CaptureUi.Idle, vm.ui.value)
        assertTrue(db.mediaDao().uploadable().isEmpty()) // WAITING_FOR_SITE is not uploadable
        assertNull(db.siteDao().all().firstOrNull())
    }
}
