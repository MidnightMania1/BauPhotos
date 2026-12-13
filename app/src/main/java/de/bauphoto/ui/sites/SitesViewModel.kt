package de.bauphoto.ui.sites

import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bauphoto.data.DEFAULT_RADIUS_M
import de.bauphoto.data.MediaDao
import de.bauphoto.data.MediaItem
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.data.Site
import de.bauphoto.data.SiteDao
import de.bauphoto.domain.GeoPoint
import de.bauphoto.domain.fallbackSiteName
import de.bauphoto.domain.mediaFileName
import de.bauphoto.domain.nearbySites
import de.bauphoto.domain.userTag
import de.bauphoto.graph.GraphNotFound
import de.bauphoto.graph.GraphPermanentError
import de.bauphoto.graph.RemoteFile
import de.bauphoto.location.AddressSource
import de.bauphoto.location.Fix
import de.bauphoto.location.Place
import de.bauphoto.sync.SiteRepository
import de.bauphoto.ui.capture.CaptureUi
import de.bauphoto.data.MAX_SITE_RADIUS_M
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

const val LOCATION_OFF = "Standort ist ausgeschaltet – bitte in den Schnelleinstellungen einschalten"
const val NO_GPS = "Kein Standort gefunden – bitte draußen erneut versuchen oder WLAN-Ortung einschalten"
const val ADDRESS_NOT_FOUND = "Adresse nicht gefunden – bitte genauer eingeben (Straße Nr, Ort) oder Internet prüfen"
const val OPEN_FAILED = "Öffnen braucht Internet"

/** A downloaded file shown in [MediaViewer]. */
data class Opened(val file: File, val mimeType: String)

private const val THUMB_CACHE_BYTES = 8 * 1024 * 1024

sealed interface FilesState {
    data object Loading : FilesState
    data class Loaded(val files: List<RemoteFile>) : FilesState
    data class Error(val message: String) : FilesState
}

class SitesViewModel(
    private val repo: SiteRepository,
    private val siteDao: SiteDao,
    private val media: MediaDao,
    private val mediaDir: File,
    /** Holds only the file opened last (cleared before each download). */
    private val viewDir: File,
    private val locate: suspend () -> Fix?,
    private val address: AddressSource,
    private val userName: suspend () -> String,
    private val enqueueUpload: suspend () -> Unit,
    private val enqueueSync: () -> Unit,
    sortFlow: Flow<SiteSort>,
    private val saveSort: suspend (SiteSort) -> Unit,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val locationEnabled: () -> Boolean = { true },
    private val findAddress: suspend (String) -> Place? = { null },
) : ViewModel() {
    val query = MutableStateFlow("")
    val sort: StateFlow<SiteSort> = sortFlow.stateIn(viewModelScope, SharingStarted.Eagerly, SiteSort.NAME_ASC)
    val sites: StateFlow<List<Site>> = combine(siteDao.observeAll(), query, sort) { all, q, s -> listSites(all, q, s) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** One-line feedback for a snackbar; cleared by the screen after showing it. */
    val message = MutableStateFlow<String?>(null)

    fun site(id: String): Flow<Site?> = siteDao.observeAll().map { all -> all.firstOrNull { it.id == id } }

    /** Dialog state for "Neue Baustelle" (the capture dialog is reused, mediaId is unused = 0). */
    val newSite = MutableStateFlow<CaptureUi.NewSite?>(null)
    private var newSitePoint: GeoPoint? = null
    private var newSiteAddress: String? = null

    val files = MutableStateFlow<FilesState>(FilesState.Loading)

    fun setSort(s: SiteSort) = viewModelScope.launch { saveSort(s) }
    fun refresh() = enqueueSync()

    /** True while waiting for a location fix (a GPS cold start can take ~30 s); the screen shows it. */
    val locating = MutableStateFlow(false)

    private suspend fun locateShowingProgress(): GeoPoint? {
        // Switched-off location answers "no fix" instantly – say so instead of a vague "not found".
        if (!locationEnabled()) { message.value = LOCATION_OFF; return null }
        locating.value = true
        try { return locate()?.point } finally { locating.value = false }
    }

    /** True while a typed address is being looked up. */
    val searching = MutableStateFlow(false)

    fun newSiteHere(): Job = viewModelScope.launch {
        if (locating.value || searching.value) return@launch // already looking – ignore repeated taps
        val point = locateShowingProgress() ?: run { if (message.value == null) message.value = NO_GPS; return@launch }
        proposeNewSite(point, address.lookup(point))
    }

    fun newSiteAtAddress(query: String): Job = viewModelScope.launch {
        if (locating.value || searching.value || query.isBlank()) return@launch
        searching.value = true
        val place = try { findAddress(query.trim()) } finally { searching.value = false }
        if (place == null) { message.value = ADDRESS_NOT_FOUND; return@launch }
        proposeNewSite(place.point, place.label ?: query.trim())
    }

    private suspend fun proposeNewSite(point: GeoPoint, foundAddress: String?) {
        newSitePoint = point
        newSiteAddress = foundAddress
        newSite.value = CaptureUi.NewSite(
            mediaId = 0,
            suggestedName = foundAddress ?: fallbackSiteName(LocalDate.now(clock), point),
            radiusM = DEFAULT_RADIUS_M,
            nearby = nearbySites(point, repo.candidates(), MAX_SITE_RADIUS_M),
        )
    }

    fun confirmNewSite(name: String, radiusM: Int): Job = viewModelScope.launch {
        val point = newSitePoint ?: return@launch
        if (name.isBlank()) return@launch
        repo.createLocalSite(name, point, radiusM, newSiteAddress, userName())
        cancelNewSite()
        enqueueUpload() // the upload worker creates the folder and its _baustelle.json
        message.value = "Baustelle angelegt"
    }

    fun cancelNewSite() { newSite.value = null; newSitePoint = null; newSiteAddress = null }

    fun editSite(siteId: String, name: String, radiusM: Int, useCurrentLocation: Boolean): Job = viewModelScope.launch {
        val center = if (useCurrentLocation) locateShowingProgress() ?: run { if (message.value == null) message.value = NO_GPS; return@launch } else null
        message.value = try {
            repo.updateSite(siteId, name, radiusM, center)
            "Gespeichert"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorText(e)
        }
    }

    fun loadFiles(siteId: String): Job = viewModelScope.launch {
        files.value = FilesState.Loading
        files.value = try {
            FilesState.Loaded(repo.files(siteId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FilesState.Error(if (e is GraphPermanentError || e is GraphNotFound) errorText(e) else "Vorschau braucht Internet")
        }
    }

    /** Keeps previews while scrolling (per opened site); an empty array marks "OneDrive has none". Failures aren't cached. */
    private val thumbs = object : LruCache<String, ByteArray>(THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ByteArray) = maxOf(1, value.size)
    }

    suspend fun thumbnail(site: Site, file: RemoteFile): ByteArray? {
        thumbs.get(file.id)?.let { return it.takeIf { b -> b.isNotEmpty() } }
        val bytes = try { repo.thumbnail(site, file) } catch (e: CancellationException) { throw e } catch (e: Exception) { return null }
        thumbs.put(file.id, bytes ?: ByteArray(0))
        return bytes
    }

    /** File id currently downloading for viewing (spinner on its tile). */
    val opening = MutableStateFlow<String?>(null)
    /** Set when a download finished; the viewer shows it until closed (set back to null). */
    val toOpen = MutableStateFlow<Opened?>(null)

    fun openFile(site: Site, file: RemoteFile): Job = viewModelScope.launch {
        if (opening.value != null) return@launch // one download at a time
        opening.value = file.id
        try {
            // OneDrive names never contain path separators, but don't trust them for a local path.
            val name = file.name.takeIf { it.isNotBlank() && '/' !in it && '\\' !in it && it != ".." } ?: "datei"
            val target = withContext(Dispatchers.IO) { viewDir.deleteRecursively(); viewDir.mkdirs(); File(viewDir, name) }
            repo.download(site, file, target)
            toOpen.value = Opened(target, file.mimeType ?: "*/*")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message.value = when (e) {
                is GraphNotFound -> "Datei ist nicht mehr in OneDrive"
                is GraphPermanentError -> errorText(e)
                else -> OPEN_FAILED
            }
        } finally {
            opening.value = null
        }
    }

    /** Copies picked gallery files into the app and queues them for this site (uploads also work offline later). */
    fun importMedia(siteId: String, picked: List<Pair<String, () -> InputStream>>): Job =
        // NonCancellable: leaving the page mid-copy must not drop picks or leave half-copied files.
        viewModelScope.launch(NonCancellable) {
        val tag = userTag(userName())
        var count = 0
        for ((mime, open) in picked) {
            val type = if (mime.startsWith("video/")) MediaType.VIDEO else MediaType.PHOTO
            val ext = extensionFor(mime, type)
            val target = File(mediaDir, "${System.nanoTime()}.$ext")
            val ok = withContext(Dispatchers.IO) {
                runCatching { open().use { input -> target.outputStream().use { input.copyTo(it) } } }.isSuccess
            }
            if (!ok) { target.delete(); continue }
            media.insert(
                MediaItem(
                    localPath = target.path, type = type, capturedAt = clock.millis(),
                    lat = null, lon = null, accuracyM = null, siteId = siteId,
                    remoteName = mediaFileName(LocalDateTime.now(clock), tag, ext), // same minute → OneDrive adds " 1"
                    status = MediaStatus.QUEUED,
                ),
            )
            count++
        }
        if (count > 0) enqueueUpload()
        message.value = when (count) {
            picked.size -> "$count Datei(en) werden hochgeladen"
            else -> "$count von ${picked.size} Datei(en) übernommen"
        }
    }

    private fun extensionFor(mime: String, type: MediaType): String =
        when (val sub = mime.substringAfter('/', "").lowercase()) {
            "jpeg", "" -> if (type == MediaType.VIDEO) "mp4" else "jpg"
            "quicktime" -> "mov"
            "3gpp" -> "3gp"
            else -> sub.filter { it.isLetterOrDigit() }.take(5).ifEmpty { "bin" }
        }

    private fun errorText(e: Exception): String = when (e) {
        is GraphNotFound -> "Ordner ist nicht mehr in OneDrive – bitte Baustellen aktualisieren"
        is GraphPermanentError, is IllegalArgumentException -> e.message ?: "Fehler"
        else -> "Keine Internetverbindung – bitte später erneut versuchen"
    }
}
