package de.bauphoto.testutil

import de.bauphoto.graph.ChunkResult
import de.bauphoto.graph.DriveItemRef
import de.bauphoto.graph.GraphApi
import de.bauphoto.graph.GraphNotFound
import de.bauphoto.graph.GraphPermanentError
import de.bauphoto.graph.RemoteFile
import de.bauphoto.graph.RootFolderOption
import de.bauphoto.graph.UploadSessionGone
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

/** In-memory OneDrive with a single drive "d" and root folder "root". */
class FakeGraphApi : GraphApi {
    data class Folder(val id: String, val name: String, val parentId: String, val lastModified: Long? = null)
    class Session(val parentId: String, val name: String, var received: Long = 0, val data: MutableList<Byte> = mutableListOf())

    val driveId = "d"
    val folders = linkedMapOf("root" to Folder("root", "Baustellen", ""))
    val files = linkedMapOf<Pair<String, String>, ByteArray>()   // (folderId, name) -> bytes
    val sessions = linkedMapOf<String, Session>()
    val chunkRanges = mutableListOf<LongRange>()
    var createFolderCalls = 0
    private var nextId = 1

    /** Throw IOException on the n-th call (1-based) of uploadChunk / uploadSmall. */
    var failChunkCall: Int? = null
    var failUploadSmallCall: Int? = null
    var failCreateFolder = false
    /** Thrown by uploadSmall / createFolder when set (e.g. a permanent error). */
    var uploadSmallError: Exception? = null
    var createFolderError: Exception? = null
    /** Virtual delay in list/create/upload calls so concurrent runs interleave in tests. */
    var callDelayMs = 0L
    var listDelayMs = 0L
    private var chunkCalls = 0
    private var smallCalls = 0

    fun addSiteFolder(id: String, name: String, json: String?) {
        folders[id] = Folder(id, name, "root")
        if (json != null) files[id to "_baustelle.json"] = json.toByteArray()
    }

    fun childNames(folderId: String) = folders.values.filter { it.parentId == folderId }.map { it.name }

    private fun uniqueName(parentId: String, name: String): String {
        val taken = childNames(parentId).toSet() + files.keys.filter { it.first == parentId }.map { it.second }
        if (name !in taken) return name
        var i = 1
        while ("$name $i" in taken) i++
        return "$name $i"
    }

    override suspend fun listRootCandidates() = listOf(RootFolderOption(driveId, "root", "Baustellen", false))

    override suspend fun listChildFolders(driveId: String, itemId: String): List<DriveItemRef> {
        if (itemId !in folders) throw GraphNotFound()
        val snapshot = folders.values.filter { it.parentId == itemId }.map { DriveItemRef(driveId, it.id, it.name, it.lastModified) }
        delay(listDelayMs) // snapshot first, then a slow response: lets uploads happen "during" the listing
        return snapshot
    }

    override suspend fun readChildText(driveId: String, folderId: String, name: String): String? =
        files[folderId to name]?.decodeToString()

    override suspend fun createFolder(driveId: String, parentId: String, name: String): DriveItemRef {
        createFolderCalls++
        delay(callDelayMs)
        createFolderError?.let { throw it }
        if (failCreateFolder) throw IOException("offline")
        if (parentId !in folders) throw GraphNotFound()
        val id = "f${nextId++}"
        val actual = uniqueName(parentId, name)
        folders[id] = Folder(id, actual, parentId)
        return DriveItemRef(driveId, id, actual)
    }

    override suspend fun uploadSmall(driveId: String, parentId: String, name: String, file: File, contentType: String): DriveItemRef {
        smallCalls++
        delay(callDelayMs)
        uploadSmallError?.let { throw it }
        if (failUploadSmallCall == smallCalls) throw IOException("offline")
        if (parentId !in folders) throw GraphNotFound()
        val actual = uniqueName(parentId, name)
        files[parentId to actual] = file.readBytes()
        return DriveItemRef(driveId, "i${nextId++}", actual)
    }

    override suspend fun createUploadSession(driveId: String, parentId: String, name: String): String {
        if (parentId !in folders) throw GraphNotFound()
        val url = "https://upload/${nextId++}"
        sessions[url] = Session(parentId, name)
        return url
    }

    override suspend fun uploadChunk(uploadUrl: String, file: File, range: LongRange, total: Long): ChunkResult {
        chunkCalls++
        if (failChunkCall == chunkCalls) throw IOException("offline")
        val s = sessions[uploadUrl] ?: throw UploadSessionGone()
        check(range.first == s.received) { "expected offset ${s.received}, got ${range.first}" }
        chunkRanges += range
        val bytes = file.readBytes().copyOfRange(range.first.toInt(), range.last.toInt() + 1)
        s.data += bytes.toList()
        s.received = range.last + 1
        if (s.received < total) return ChunkResult.Continue(s.received)
        val actual = uniqueName(s.parentId, s.name)
        files[s.parentId to actual] = s.data.toByteArray()
        sessions.remove(uploadUrl)
        return ChunkResult.Done(DriveItemRef(driveId, "i${nextId++}", actual))
    }

    override suspend fun sessionNextOffset(uploadUrl: String): Long? = sessions[uploadUrl]?.received

    var renameCalls = 0
    var writeTextError: Exception? = null

    override suspend fun writeChildText(driveId: String, folderId: String, name: String, text: String): DriveItemRef {
        writeTextError?.let { throw it }
        if (folderId !in folders) throw GraphNotFound()
        files[folderId to name] = text.toByteArray() // replace, never " 1"
        return DriveItemRef(driveId, "t${nextId++}", name)
    }

    override suspend fun renameItem(driveId: String, itemId: String, newName: String): DriveItemRef {
        renameCalls++
        val f = folders[itemId] ?: throw GraphNotFound()
        if (childNames(f.parentId).any { it == newName }) throw GraphPermanentError("Ein Ordner mit diesem Namen existiert bereits")
        folders[itemId] = f.copy(name = newName)
        return DriveItemRef(driveId, itemId, newName)
    }

    override suspend fun listFiles(driveId: String, folderId: String): List<RemoteFile> {
        if (folderId !in folders) throw GraphNotFound()
        return files.entries.filter { it.key.first == folderId && it.key.second != "_baustelle.json" }.map { (k, v) ->
            RemoteFile("$folderId/${k.second}", k.second, v.size.toLong(), if (k.second.endsWith(".mp4")) "video/mp4" else "image/jpeg")
        }
    }

    var thumbnailCalls = 0
    var failDownload = false
    override suspend fun thumbnail(driveId: String, itemId: String): ByteArray? {
        thumbnailCalls++
        return if (itemId.endsWith(".jpg")) byteArrayOf(1, 2, 3) else null
    }

    /** Item ids from [listFiles] are "folderId/name". */
    override suspend fun download(driveId: String, itemId: String, target: File) {
        if (failDownload) throw IOException("offline")
        val bytes = files[itemId.substringBefore('/') to itemId.substringAfter('/')] ?: throw GraphNotFound()
        target.writeBytes(bytes)
    }
}
