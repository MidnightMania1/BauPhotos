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
import de.bauphoto.graph.GraphPermanentError
import de.bauphoto.graph.UploadSessionGone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

class Uploader(
    private val graph: GraphApi,
    private val media: MediaDao,
    private val sites: SiteDao,
    private val repo: SiteRepository,
) {
    /**
     * Pushes offline-created sites, then uploads every queued item.
     * Returns true when nothing is left that needs a retry (skipped items and permanent failures don't count).
     * Runs are serialized with site sync via [SiteRepository.lock] (photo and video workers may start together).
     */
    suspend fun runOnce(allowVideos: Boolean, videosOnly: Boolean = false): Boolean = repo.lock.withLock {
        var allDone = true
        var pushError: Exception? = null
        try { repo.pushPending() } catch (e: CancellationException) { throw e } catch (e: Exception) { pushError = e }

        for (item in media.uploadable()) {
            if (item.type == MediaType.VIDEO && !allowVideos) continue
            if (item.type == MediaType.PHOTO && videosOnly) continue
            val site = item.siteId?.let { sites.byId(it) }
            if (site == null) { fail(item, "Baustelle nicht mehr vorhanden"); continue }
            if (site.pendingCreate || site.folderItemId == null || site.driveId == null) {
                when (val e = pushError) {
                    is GraphPermanentError -> fail(item, reason(e))
                    null -> allDone = false
                    else -> { media.update(item.copy(error = reason(e))); allDone = false }
                }
                continue
            }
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
                sites.touch(site.id, item.capturedAt)
                file.delete()
            } catch (e: CancellationException) {
                media.update(media.byId(item.id)!!.copy(status = MediaStatus.QUEUED)); throw e
            } catch (_: GraphNotFound) {
                fail(media.byId(item.id)!!, "Baustellen-Ordner nicht gefunden")
            } catch (e: GraphPermanentError) {
                fail(media.byId(item.id)!!, reason(e))
            } catch (e: Exception) {
                // Network or server error: keep the progress, show why, try again later.
                media.update(media.byId(item.id)!!.copy(status = MediaStatus.QUEUED, error = reason(e)))
                allDone = false
            }
        }
        allDone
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
        // Never mark DONE (and delete the file) without the server's confirmation; start over next time.
        media.update(current.copy(uploadUrl = null, uploadedBytes = 0))
        throw IOException("Upload vom Server nicht bestätigt")
    }

    private fun reason(e: Exception) = e.message ?: e.javaClass.simpleName

    private suspend fun fail(item: MediaItem, reason: String) =
        media.update(item.copy(status = MediaStatus.FAILED, error = reason))

    private fun contentType(t: MediaType) = if (t == MediaType.PHOTO) "image/jpeg" else "video/mp4"
}
