package de.bauphoto.ui.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.bauphoto.data.DEFAULT_RADIUS_M
import de.bauphoto.data.MAX_SITE_RADIUS_M
import de.bauphoto.data.MediaDao
import de.bauphoto.data.MediaItem
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.domain.GeoPoint
import de.bauphoto.domain.MatchResult
import de.bauphoto.domain.SiteCandidate
import de.bauphoto.domain.SiteMatcher
import de.bauphoto.domain.addNote
import de.bauphoto.domain.distanceMeters
import de.bauphoto.domain.fallbackSiteName
import de.bauphoto.domain.mediaFileName
import de.bauphoto.domain.userTag
import de.bauphoto.location.AddressSource
import de.bauphoto.location.Fix
import de.bauphoto.sync.SiteRepository
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime

const val LOW_ACCURACY_M = 50f
const val MAX_RADIUS_M = MAX_SITE_RADIUS_M
const val FRESH_FIX_WINDOW_MS = 5 * 60 * 1000L
const val NO_GPS_NEW_SITE = "Kein GPS-Standort – neue Baustelle nicht möglich. Bitte später erneut versuchen."

sealed interface CaptureUi {
    data object Idle : CaptureUi
    /** Optional text for the file name, asked right after the capture (if enabled in settings). */
    data class AskNote(val mediaId: Long, val baseName: String) : CaptureUi
    data class Assigned(val siteName: String, val lowAccuracy: Boolean) : CaptureUi
    /** Distance is null when the capture has no GPS fix. */
    data class ChooseSite(
        val mediaId: Long,
        val options: List<Pair<SiteCandidate, Double?>>,
        val noGps: Boolean = false,
        val error: String? = null,
    ) : CaptureUi
    /** [nearby] = sites close enough that a new site could overlap them (for the hint). */
    data class NewSite(
        val mediaId: Long,
        val suggestedName: String,
        val radiusM: Int = DEFAULT_RADIUS_M,
        val nearby: List<Pair<SiteCandidate, Double>> = emptyList(),
    ) : CaptureUi
}

class CaptureViewModel(
    private val repo: SiteRepository,
    private val media: MediaDao,
    private val address: AddressSource,
    private val locate: suspend () -> Fix?,
    private val userName: suspend () -> String,
    private val enqueueUpload: suspend () -> Unit,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val askNote: suspend () -> Boolean = { false },
) : ViewModel() {
    private val _ui = MutableStateFlow<CaptureUi>(CaptureUi.Idle)
    val ui: StateFlow<CaptureUi> = _ui

    fun onCaptured(file: File, type: MediaType, fix: Fix?): Job = viewModelScope.launch {
        val ext = if (type == MediaType.PHOTO) "jpg" else "mp4"
        val item = MediaItem(
            localPath = file.path, type = type, capturedAt = clock.millis(),
            lat = fix?.point?.lat, lon = fix?.point?.lon, accuracyM = fix?.accuracyM, siteId = null,
            remoteName = mediaFileName(LocalDateTime.now(clock), userTag(userName()), ext),
            status = MediaStatus.WAITING_FOR_SITE,
        )
        val saved = item.copy(id = media.insert(item)) // saved first: a dismissed prompt never loses the capture
        if (askNote()) _ui.value = CaptureUi.AskNote(saved.id, saved.remoteName) else decide(saved)
    }

    /** Appends the (sanitized) note to the file name, then assigns the site. Blank text keeps the name. */
    fun onNoteEntered(mediaId: Long, note: String): Job = viewModelScope.launch {
        val item = media.byId(mediaId) ?: return@launch
        val named = item.copy(remoteName = addNote(item.remoteName, note))
        media.update(named)
        decide(named)
    }

    fun startLocating(): Deferred<Fix?> = viewModelScope.async { locate() }

    fun onCaptured(file: File, type: MediaType, fix: Deferred<Fix?>): Job = viewModelScope.launch { onCaptured(file, type, fix.await()).join() }

    /** Re-runs the assignment for an item that is waiting or failed (queue screen). */
    fun onReassign(mediaId: Long): Job = viewModelScope.launch {
        media.byId(mediaId)?.let { decide(it) }
    }

    fun onSiteChosen(mediaId: Long, siteId: String): Job = viewModelScope.launch {
        val item = media.byId(mediaId) ?: return@launch
        val site = repo.candidates().firstOrNull { it.siteId == siteId } ?: return@launch
        assign(item, site.siteId, site.name)
    }

    fun onNewSiteRequested(mediaId: Long): Job = viewModelScope.launch {
        val item = media.byId(mediaId) ?: return@launch
        val point = pointFor(item) ?: run { showNoGpsChoice(item, NO_GPS_NEW_SITE); return@launch }
        _ui.value = newSiteUi(item.id, point)
    }

    fun onNewSiteConfirmed(mediaId: Long, name: String, radiusM: Int): Job = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val item = media.byId(mediaId) ?: return@launch
        val point = pointFor(item) ?: run { showNoGpsChoice(item, NO_GPS_NEW_SITE); return@launch }
        val site = repo.createLocalSite(
            name = name.trim(), center = point, radiusM = radiusM.coerceIn(1, MAX_RADIUS_M),
            address = address.lookup(point), createdBy = userName(),
        )
        assign(media.byId(mediaId)!!, site.id, site.name)
    }

    /** Leaves the item WAITING_FOR_SITE; it can be assigned later from the queue. */
    fun onDismiss() { _ui.value = CaptureUi.Idle }

    // ---- internals ----

    private suspend fun decide(item: MediaItem) {
        val point = item.point()
        if (point == null) { showNoGpsChoice(item, null); return }
        when (val r = SiteMatcher.match(point, repo.candidates())) {
            is MatchResult.Single -> assign(item, r.site.siteId, r.site.name)
            is MatchResult.Multiple -> _ui.value = CaptureUi.ChooseSite(item.id, r.options.map { it.first to it.second })
            MatchResult.NoMatch -> _ui.value = newSiteUi(item.id, point)
        }
    }

    private suspend fun showNoGpsChoice(item: MediaItem, error: String?) {
        _ui.value = CaptureUi.ChooseSite(
            mediaId = item.id,
            options = repo.candidates().sortedBy { it.name.lowercase() }.map { it to null },
            noGps = true,
            error = error,
        )
    }

    private suspend fun newSiteUi(mediaId: Long, point: GeoPoint): CaptureUi.NewSite {
        val nearby = repo.candidates()
            .map { it to distanceMeters(point, it.center) }
            .filter { (s, d) -> d <= MAX_RADIUS_M + s.radiusM }
            .sortedBy { it.second }
        val name = address.lookup(point) ?: fallbackSiteName(LocalDate.now(clock), point)
        return CaptureUi.NewSite(mediaId, name, DEFAULT_RADIUS_M, nearby)
    }

    /**
     * Location of the capture, or a fresh fix (stored on the item) when the capture had none -
     * but only shortly after capturing; later the phone is likely somewhere else (e.g. the office).
     */
    private suspend fun pointFor(item: MediaItem): GeoPoint? {
        item.point()?.let { return it }
        if (clock.millis() - item.capturedAt > FRESH_FIX_WINDOW_MS) return null
        val fix = locate() ?: return null
        media.update(item.copy(lat = fix.point.lat, lon = fix.point.lon, accuracyM = fix.accuracyM))
        return fix.point
    }

    private suspend fun assign(item: MediaItem, siteId: String, siteName: String) {
        media.update(item.copy(siteId = siteId, status = MediaStatus.QUEUED, error = null))
        _ui.value = CaptureUi.Assigned(siteName, lowAccuracy = (item.accuracyM ?: 0f) > LOW_ACCURACY_M)
        enqueueUpload()
    }

    private fun MediaItem.point(): GeoPoint? = if (lat != null && lon != null) GeoPoint(lat, lon) else null
}
