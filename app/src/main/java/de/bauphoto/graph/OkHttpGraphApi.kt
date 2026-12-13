package de.bauphoto.graph

import de.bauphoto.data.SITE_INFO_FILE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant

private val JSON_TYPE = "application/json".toMediaType()
private const val CONFLICT = "@microsoft.graph.conflictBehavior"
private const val MAX_TEXT_BYTES = 64L * 1024
private const val MAX_THUMB_BYTES = 2L * 1024 * 1024

class OkHttpGraphApi(
    baseUrl: String = "https://graph.microsoft.com/v1.0",
    private val tokens: TokenProvider,
    private val http: OkHttpClient,
) : GraphApi {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }

    // ---- URL helpers ----
    private fun items(driveId: String) = base.newBuilder().addPathSegment("drives").addPathSegment(driveId).addPathSegment("items")

    /** `/drives/{d}/items/{parent}:/{name}:/{action}` */
    private fun childPath(driveId: String, parentId: String, name: String, action: String) =
        items(driveId).addPathSegment("$parentId:").addPathSegment("$name:").addPathSegment(action)

    // ---- HTTP helpers ----
    private suspend fun authed(b: Request.Builder): Request = b.header("Authorization", "Bearer ${tokens.accessToken()}").build()

    private suspend fun <T> call(req: Request, block: (Response) -> T): T = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use(block)
    }

    private fun Response.bodyJson(): JsonObject = json.parseToJsonElement(body!!.string()).jsonObject

    private fun Response.requireOk(): Response {
        if (code == 404) throw GraphNotFound()
        if (code == 401) throw GraphPermanentError("Bitte in den Einstellungen neu anmelden")
        if (code == 403) throw GraphPermanentError("Keine Schreibrechte für den Baustellen-Ordner")
        if (code == 400) throw GraphPermanentError("OneDrive hat die Anfrage abgelehnt (z.B. ungültiger Name)")
        if (code == 409) throw GraphPermanentError("Ein Ordner mit diesem Namen existiert bereits")
        if (!isSuccessful) throw IOException("Graph HTTP $code")
        return this
    }

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.toRef(fallbackDriveId: String) = DriveItemRef(
        driveId = obj("parentReference")?.str("driveId") ?: fallbackDriveId,
        id = str("id")!!,
        name = str("name") ?: "",
        lastModified = str("lastModifiedDateTime")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
    )

    /** GETs a collection, following `@odata.nextLink`. */
    private suspend fun getAll(first: HttpUrl): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        var url: HttpUrl? = first
        while (url != null) {
            val page = call(authed(Request.Builder().url(url))) { it.requireOk().bodyJson() }
            page["value"]?.jsonArray?.forEach { out += it.jsonObject }
            url = page.str("@odata.nextLink")?.toHttpUrl()
        }
        return out
    }

    // ---- GraphApi ----
    override suspend fun listRootCandidates(): List<RootFolderOption> {
        val own = getAll(base.newBuilder().addPathSegments("me/drive/root/children").build())
        val shared = runCatching { getAll(base.newBuilder().addPathSegments("me/drive/sharedWithMe").build()) }
            .getOrDefault(emptyList())
        val out = LinkedHashMap<Pair<String, String>, RootFolderOption>()
        for (item in own + shared) {
            val remote = item.obj("remoteItem")
            val opt = when {
                remote != null && remote.obj("folder") != null -> RootFolderOption(
                    driveId = remote.obj("parentReference")?.str("driveId") ?: continue,
                    itemId = remote.str("id") ?: continue,
                    name = item.str("name") ?: remote.str("name") ?: "",
                    shared = true,
                )
                remote == null && item.obj("folder") != null -> RootFolderOption(
                    driveId = item.obj("parentReference")?.str("driveId") ?: continue,
                    itemId = item.str("id") ?: continue,
                    name = item.str("name") ?: "",
                    shared = false,
                )
                else -> continue
            }
            out.putIfAbsent(opt.driveId to opt.itemId, opt)
        }
        return out.values.toList()
    }

    override suspend fun listChildFolders(driveId: String, itemId: String): List<DriveItemRef> =
        getAll(items(driveId).addPathSegment(itemId).addPathSegment("children").addQueryParameter("\$top", "200").build())
            .filter { it.obj("folder") != null }
            .map { it.toRef(driveId) }

    override suspend fun readChildText(driveId: String, folderId: String, name: String): String? {
        val req = authed(Request.Builder().url(childPath(driveId, folderId, name, "content").build()))
        return call(req) { r ->
            if (r.code == 404) {
                null
            } else {
                // Shared-folder content is untrusted: refuse oversized files instead of loading them into memory.
                val src = r.requireOk().body!!.source()
                if (src.request(MAX_TEXT_BYTES + 1)) null else src.readUtf8()
            }
        }
    }

    override suspend fun createFolder(driveId: String, parentId: String, name: String): DriveItemRef {
        val body = buildJsonObject {
            put("name", name)
            putJsonObject("folder") {}
            put(CONFLICT, "rename")
        }.toString().toRequestBody(JSON_TYPE)
        val url = items(driveId).addPathSegment(parentId).addPathSegment("children").build()
        return call(authed(Request.Builder().url(url).post(body))) { it.requireOk().bodyJson().toRef(driveId) }
    }

    override suspend fun uploadSmall(driveId: String, parentId: String, name: String, file: File, contentType: String): DriveItemRef {
        val url = childPath(driveId, parentId, name, "content").addQueryParameter(CONFLICT, "rename").build()
        val body = file.readBytes().toRequestBody(contentType.toMediaType())
        return call(authed(Request.Builder().url(url).put(body))) { it.requireOk().bodyJson().toRef(driveId) }
    }

    override suspend fun createUploadSession(driveId: String, parentId: String, name: String): String {
        val url = childPath(driveId, parentId, name, "createUploadSession").build()
        val body = buildJsonObject { putJsonObject("item") { put(CONFLICT, "rename") } }.toString().toRequestBody(JSON_TYPE)
        return call(authed(Request.Builder().url(url).post(body))) { it.requireOk().bodyJson().str("uploadUrl")!! }
    }

    override suspend fun uploadChunk(uploadUrl: String, file: File, range: LongRange, total: Long): ChunkResult {
        val bytes = withContext(Dispatchers.IO) {
            RandomAccessFile(file, "r").use { raf ->
                ByteArray((range.last - range.first + 1).toInt()).also { raf.seek(range.first); raf.readFully(it) }
            }
        }
        // No Authorization header: the uploadUrl is pre-authenticated (Graph requirement).
        val req = Request.Builder().url(uploadUrl)
            .header("Content-Range", "bytes ${range.first}-${range.last}/$total")
            .put(bytes.toRequestBody(null))
            .build()
        return call(req) { r ->
            when (r.code) {
                404, 410 -> throw UploadSessionGone()
                202 -> ChunkResult.Continue(parseNextOffset(r.bodyJson()) ?: (range.last + 1))
                200, 201 -> ChunkResult.Done(r.bodyJson().toRef(""))
                else -> throw IOException("Upload HTTP ${r.code}")
            }
        }
    }

    override suspend fun sessionNextOffset(uploadUrl: String): Long? =
        call(Request.Builder().url(uploadUrl).build()) { r ->
            when {
                r.code == 404 || r.code == 410 -> null
                !r.isSuccessful -> throw IOException("Session HTTP ${r.code}")
                else -> parseNextOffset(r.bodyJson())
            }
        }

    override suspend fun writeChildText(driveId: String, folderId: String, name: String, text: String): DriveItemRef {
        val url = childPath(driveId, folderId, name, "content").addQueryParameter(CONFLICT, "replace").build()
        return call(authed(Request.Builder().url(url).put(text.toRequestBody(JSON_TYPE)))) { it.requireOk().bodyJson().toRef(driveId) }
    }

    override suspend fun renameItem(driveId: String, itemId: String, newName: String): DriveItemRef {
        val body = buildJsonObject { put("name", newName) }.toString().toRequestBody(JSON_TYPE)
        val url = items(driveId).addPathSegment(itemId).build()
        return call(authed(Request.Builder().url(url).patch(body))) { it.requireOk().bodyJson().toRef(driveId) }
    }

    override suspend fun listFiles(driveId: String, folderId: String): List<RemoteFile> =
        getAll(
            items(driveId).addPathSegment(folderId).addPathSegment("children")
                .addQueryParameter("\$top", "200").addEncodedQueryParameter("\$select", "id,name,size,file").build(),
        )
            .mapNotNull { o ->
                val file = o.obj("file") ?: return@mapNotNull null
                val name = o.str("name") ?: return@mapNotNull null
                if (name == SITE_INFO_FILE) return@mapNotNull null
                RemoteFile(
                    id = o.str("id") ?: return@mapNotNull null,
                    name = name,
                    size = o["size"]?.jsonPrimitive?.longOrNull ?: 0,
                    mimeType = file.str("mimeType"),
                )
            }

    override suspend fun thumbnail(driveId: String, itemId: String): ByteArray? {
        val url = items(driveId).addPathSegment(itemId).addPathSegments("thumbnails/0/medium/content").build()
        return call(authed(Request.Builder().url(url))) { r ->
            if (r.code == 404) {
                null
            } else {
                val src = r.requireOk().body!!.source()
                if (src.request(MAX_THUMB_BYTES + 1)) null else src.readByteArray()
            }
        }
    }

    override suspend fun download(driveId: String, itemId: String, target: File) {
        // OkHttp follows the redirect to the pre-signed download URL and drops the token for that host.
        val url = items(driveId).addPathSegment(itemId).addPathSegment("content").build()
        try {
            call(authed(Request.Builder().url(url))) { r ->
                val src = r.requireOk().body!!.source()
                target.sink().buffer().use { it.writeAll(src) }
            }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    private fun parseNextOffset(o: JsonObject): Long? =
        o["nextExpectedRanges"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
            ?.substringBefore('-')?.toLongOrNull()
}
