package de.bauphoto.sync

import de.bauphoto.data.RootFolder
import de.bauphoto.data.MAX_SITE_RADIUS_M
import de.bauphoto.data.SITE_INFO_FILE
import de.bauphoto.data.Site
import de.bauphoto.data.SiteDao
import de.bauphoto.data.SiteJsonCodec
import de.bauphoto.data.isValid
import de.bauphoto.data.toCandidate
import de.bauphoto.data.toJson
import de.bauphoto.data.toSite
import de.bauphoto.domain.GeoPoint
import de.bauphoto.domain.SiteCandidate
import de.bauphoto.domain.sanitizeFolderName
import de.bauphoto.graph.GraphApi
import de.bauphoto.graph.RemoteFile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Clock
import java.util.UUID

class SiteRepository(
    private val graph: GraphApi,
    private val dao: SiteDao,
    private val rootFolder: suspend () -> RootFolder?,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Serializes sync and uploads so a sync can't delete a site that an upload is pushing right now. */
    val lock = Mutex()

    /**
     * Reads every child folder of the root and imports those with a valid `_baustelle.json`.
     * Network errors propagate (and leave the local cache untouched). Returns the number of sites imported.
     */
    suspend fun sync(): Int = lock.withLock {
        val root = rootFolder() ?: return@withLock 0
        val imported = mutableListOf<Site>()
        for (folder in graph.listChildFolders(root.driveId, root.itemId)) {
            val text = graph.readChildText(folder.driveId, folder.id, SITE_INFO_FILE) ?: continue
            val json = runCatching { SiteJsonCodec.decode(text) }.getOrNull()?.takeIf { it.isValid() } ?: continue
            // The folder name wins: people may rename folders in OneDrive. "Last used" = newer of folder change and local upload.
            val localUsed = dao.byId(json.id)?.lastUsedAt ?: 0
            imported += json.toSite(folder.driveId, folder.id)
                .copy(name = folder.name, lastUsedAt = maxOf(localUsed, folder.lastModified ?: 0))
        }
        imported.forEach { dao.upsert(it) }
        dao.deleteSyncedNotIn(imported.map { it.id })
        imported.size
    }

    suspend fun createLocalSite(name: String, center: GeoPoint, radiusM: Int, address: String?, createdBy: String): Site {
        require(name.isNotBlank()) { "Name darf nicht leer sein" }
        val site = Site(
            id = UUID.randomUUID().toString(), name = name.trim(), lat = center.lat, lon = center.lon,
            radiusM = radiusM.coerceIn(1, MAX_SITE_RADIUS_M),
            address = address, createdBy = createdBy, createdAt = clock.millis(),
            driveId = null, folderItemId = null, pendingCreate = true,
        )
        dao.upsert(site)
        return site
    }

    /** All known sites, including ones created offline and not yet uploaded. */
    suspend fun candidates(): List<SiteCandidate> = dao.all().map { it.toCandidate() }

    /** Creates folders + `_baustelle.json` for sites created offline. Safe to retry. */
    suspend fun pushPending() {
        val pending = dao.pending()
        if (pending.isEmpty()) return
        val root = rootFolder() ?: throw IllegalStateException("Kein Hauptordner gewählt")
        for (p in pending) {
            var site = p
            if (site.folderItemId == null) {
                val folder = graph.createFolder(root.driveId, root.itemId, sanitizeFolderName(site.name))
                // Remember the folder right away so a failed JSON upload does not create a second folder.
                site = site.copy(name = folder.name, driveId = folder.driveId, folderItemId = folder.id)
                dao.upsert(site)
            }
            graph.writeChildText(site.driveId!!, site.folderItemId!!, SITE_INFO_FILE, SiteJsonCodec.encode(site.toJson()))
            dao.upsert(site.copy(pendingCreate = false))
        }
    }

    /**
     * Changes name, radius and optionally the location. Synced sites are changed in OneDrive right away (needs internet;
     * errors are thrown to the caller); sites not uploaded yet only change locally and are pushed later.
     */
    suspend fun updateSite(siteId: String, name: String, radiusM: Int, newCenter: GeoPoint?) = lock.withLock {
        require(radiusM in 1..MAX_SITE_RADIUS_M) { "Radius muss zwischen 1 und $MAX_SITE_RADIUS_M m liegen" }
        require(name.isNotBlank()) { "Name darf nicht leer sein" }
        val old = dao.byId(siteId) ?: throw IllegalStateException("Baustelle nicht gefunden")
        var site = old.copy(
            name = name.trim(), radiusM = radiusM,
            lat = newCenter?.lat ?: old.lat, lon = newCenter?.lon ?: old.lon,
        )
        val driveId = old.driveId
        val folderId = old.folderItemId
        if (!old.pendingCreate && driveId != null && folderId != null) {
            val wanted = sanitizeFolderName(site.name)
            if (wanted != old.name) site = site.copy(name = graph.renameItem(driveId, folderId, wanted).name)
            graph.writeChildText(driveId, folderId, SITE_INFO_FILE, SiteJsonCodec.encode(site.toJson()))
        }
        dao.upsert(site)
    }

    /** Photos/videos in the site's OneDrive folder; empty while the site is not uploaded yet. */
    suspend fun files(siteId: String): List<RemoteFile> {
        val site = dao.byId(siteId) ?: return emptyList()
        if (site.driveId == null || site.folderItemId == null) return emptyList()
        return graph.listFiles(site.driveId, site.folderItemId)
    }

    suspend fun thumbnail(site: Site, file: RemoteFile): ByteArray? =
        site.driveId?.let { graph.thumbnail(it, file.id) }

    suspend fun download(site: Site, file: RemoteFile, target: File) =
        graph.download(site.driveId ?: throw IllegalStateException("Baustelle noch nicht in OneDrive"), file.id, target)
}
