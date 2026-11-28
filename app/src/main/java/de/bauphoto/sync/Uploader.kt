package de.bauphoto.sync

import de.bauphoto.data.MediaDao
import de.bauphoto.data.MediaItem
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.data.Site
import de.bauphoto.data.SiteDao
import de.bauphoto.domain.SMALL_UPLOAD_LIMIT
import de.bauphoto.domain.uploadChunks
import de.bauphoto.graph.ChunkResult
import de.bauphoto.graph.GraphApi
import de.bauphoto.graph.GraphNotFound
import de.bauphoto.graph.UploadSessionGone
import kotlinx.coroutines.CancellationException
import java.io.File

class Uploader(
    private val graph: GraphApi,
    private val media: MediaDao,
    private val sites: SiteDao,
    private val repo: SiteRepository,
) {
    private class Retry : Exception()

    /**
     * Pushes offline-created sites, then uploads every queued item.
     * Returns true when nothing is left that needs a retry (skipped videos don't count).
     */
    suspend fun runOnce(allowVideos: Boolean): Boolean {
        var allDone = true
        try { repo.pushPending() } catch (e: CancellationException) { throw e } catch (_: Exception) { allDone = false }

        for (item in media.uploadable()) {
            if (item.type == MediaType.VIDEO && !allowVideos) continue
            val site = item.siteId?.let { sites.byId(it) }
            if (site == null) { fail(item, "Baustelle nicht mehr vorhanden"); continue }
            if (site.pendingCreate || site.folderItemId == null || site.driveId == null) { allDone = false; continue }
            val file = File(item.localPath)
            if (!file.exists()) { fail(item, "Datei fehlt auf dem Gerät"); continue }

            var current = item.copy(status = MediaStatus.UPLOADING, error = null).also { media.update(it) }
            try {
                if (file.length() < SMALL_UPLOAD_LIMIT) {
                    graph.uploadSmall(site.driveId, site.folderItemId, item.remoteName, file, contentType(item.type))
                } else {
                    current = uploadLarge(current, site, file)
                }
                media.update(current.copy(status = MediaStatus.DONE, uploadUrl = null, uploadedBytes = file.length()))
                file.delete()
            } catch (e: CancellationException) {
                media.update(media.byId(item.id)!!.copy(status = MediaStatus.QUEUED)); throw e
            } catch (_: GraphNotFound) {
                fail(media.byId(item.id)!!, "Baustellen-Ordner nicht gefunden")
            } catch (_: Exception) {
                // Network, auth or server error: keep the progress, try again later.
                media.update(media.byId(item.id)!!.copy(status = MediaStatus.QUEUED))
                allDone = false
            }
        }
        return allDone
    }

    private suspend fun uploadLarge(item: MediaItem, site: Site, file: File): MediaItem {
        val total = file.length()
        var current = item
        var offset = current.uploadUrl?.let { graph.sessionNextOffset(it) }
        if (current.uploadUrl == null || offset == null) {
            val url = graph.createUploadSession(site.driveId!!, site.folderItemId!!, item.remoteName)
            offset = 0
            current = current.copy(uploadUrl = url, uploadedBytes = 0).also { media.update(it) }
        }
        for (range in uploadChunks(total, offset)) {
            val r = try {
                graph.uploadChunk(current.uploadUrl!!, file, range, total)
            } catch (e: UploadSessionGone) {
                media.update(current.copy(uploadUrl = null, uploadedBytes = 0))
                throw e
            }
            when (r) {
                is ChunkResult.Continue -> current = current.copy(uploadedBytes = r.nextOffset).also { media.update(it) }
                is ChunkResult.Done -> return current
            }
        }
        return current
    }

    private suspend fun fail(item: MediaItem, reason: String) =
        media.update(item.copy(status = MediaStatus.FAILED, error = reason))

    private fun contentType(t: MediaType) = if (t == MediaType.PHOTO) "image/jpeg" else "video/mp4"
}
