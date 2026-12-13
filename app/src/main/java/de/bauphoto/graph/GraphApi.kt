package de.bauphoto.graph

import java.io.File

fun interface TokenProvider {
    suspend fun accessToken(): String
}

/** [lastModified] = OneDrive's lastModifiedDateTime in epoch millis, if the response had it. */
data class DriveItemRef(val driveId: String, val id: String, val name: String, val lastModified: Long? = null)

/** A photo/video in a site folder. */
data class RemoteFile(val id: String, val name: String, val size: Long, val mimeType: String?) {
    val isVideo: Boolean get() = mimeType?.startsWith("video/") == true
}

data class RootFolderOption(val driveId: String, val itemId: String, val name: String, val shared: Boolean)

sealed interface ChunkResult {
    data class Continue(val nextOffset: Long) : ChunkResult
    data class Done(val item: DriveItemRef) : ChunkResult
}

/** The target folder (or parent) does not exist (HTTP 404). */
class GraphNotFound : Exception("Ordner nicht gefunden")

/** Will not succeed by retrying (no permission, signed out, bad request); shown to the user. */
class GraphPermanentError(message: String) : Exception(message)

/** The upload session expired or was cancelled server-side; start a new one. */
class UploadSessionGone : Exception("Upload-Session abgelaufen")

interface GraphApi {
    /** Own root folders plus folders shared with the user (shortcuts and "shared with me"). */
    suspend fun listRootCandidates(): List<RootFolderOption>
    suspend fun listChildFolders(driveId: String, itemId: String): List<DriveItemRef>
    /** Text content of a child file, or null if it does not exist. */
    suspend fun readChildText(driveId: String, folderId: String, name: String): String?
    suspend fun createFolder(driveId: String, parentId: String, name: String): DriveItemRef
    suspend fun uploadSmall(driveId: String, parentId: String, name: String, file: File, contentType: String): DriveItemRef
    suspend fun createUploadSession(driveId: String, parentId: String, name: String): String
    suspend fun uploadChunk(uploadUrl: String, file: File, range: LongRange, total: Long): ChunkResult
    /** Next byte the server expects, or null if the session is gone. */
    suspend fun sessionNextOffset(uploadUrl: String): Long?
    /** Creates or overwrites a small text file (no " 1" copies). */
    suspend fun writeChildText(driveId: String, folderId: String, name: String, text: String): DriveItemRef
    suspend fun renameItem(driveId: String, itemId: String, newName: String): DriveItemRef
    /** Files in a folder (no subfolders, no `_baustelle.json`). */
    suspend fun listFiles(driveId: String, folderId: String): List<RemoteFile>
    /** Medium-size preview image, or null if OneDrive has none. */
    suspend fun thumbnail(driveId: String, itemId: String): ByteArray?
    /** Downloads a file's content to [target]; nothing is left behind on failure. */
    suspend fun download(driveId: String, itemId: String, target: File)
}
