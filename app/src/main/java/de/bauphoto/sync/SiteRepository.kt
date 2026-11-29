package de.bauphoto.sync

import de.bauphoto.data.RootFolder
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.Clock
import java.util.UUID

class SiteRepository(
    private val graph: GraphApi,
    private val dao: SiteDao,
    private val rootFolder: suspend () -> RootFolder?,
    private val tmpDir: File,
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
            // The folder name wins: people may rename folders in OneDrive.
            imported += json.toSite(folder.driveId, folder.id).copy(name = folder.name)
        }
        imported.forEach { dao.upsert(it) }
        dao.deleteSyncedNotIn(imported.map { it.id })
        imported.size
    }

    suspend fun createLocalSite(name: String, center: GeoPoint, radiusM: Int, address: String?, createdBy: String): Site {
        val site = Site(
            id = UUID.randomUUID().toString(), name = name, lat = center.lat, lon = center.lon, radiusM = radiusM,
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
            val tmp = File.createTempFile("site", ".json", tmpDir)
            try {
                tmp.writeText(SiteJsonCodec.encode(site.toJson()))
                graph.uploadSmall(site.driveId!!, site.folderItemId!!, SITE_INFO_FILE, tmp, "application/json")
            } finally {
                tmp.delete()
            }
            dao.upsert(site.copy(pendingCreate = false))
        }
    }
}
