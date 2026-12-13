package de.bauphoto.graph

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class OkHttpGraphApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: OkHttpGraphApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = OkHttpGraphApi(
            baseUrl = server.url("/v1.0").toString().trimEnd('/'),
            tokens = TokenProvider { "t" },
            http = OkHttpClient(),
        )
    }

    @After fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun listChildFolders_onlyFolders_followsNextLink() = runTest {
        val next = server.url("/v1.0/page2").toString()
        server.enqueue(json("""{"value":[{"id":"a","name":"A","folder":{}},{"id":"x","name":"x.jpg","file":{}}],"@odata.nextLink":"$next"}"""))
        server.enqueue(json("""{"value":[{"id":"b","name":"B","folder":{"childCount":1}}]}"""))
        val r = api.listChildFolders("d", "root1")
        assertEquals(listOf(DriveItemRef("d", "a", "A"), DriveItemRef("d", "b", "B")), r)
        assertTrue(server.takeRequest().path!!.startsWith("/v1.0/drives/d/items/root1/children"))
        assertEquals("/v1.0/page2", server.takeRequest().path)
    }

    @Test fun listRootCandidates_resolvesRemoteItem() = runTest {
        server.enqueue(json("""{"value":[
            {"id":"own","name":"Eigen","folder":{},"parentReference":{"driveId":"me"}},
            {"id":"sc","name":"Geteilt","remoteItem":{"id":"rid","folder":{},"parentReference":{"driveId":"other"}}},
            {"id":"f","name":"file.txt","file":{}}
        ]}"""))
        server.enqueue(json("""{"value":[
            {"id":"sw","name":"Geteilt","remoteItem":{"id":"rid","folder":{},"parentReference":{"driveId":"other"}}},
            {"id":"sw2","name":"Zweiter","remoteItem":{"id":"r2","folder":{},"parentReference":{"driveId":"o2"}}}
        ]}"""))
        val r = api.listRootCandidates()
        assertEquals(
            listOf(
                RootFolderOption("me", "own", "Eigen", shared = false),
                RootFolderOption("other", "rid", "Geteilt", shared = true),
                RootFolderOption("o2", "r2", "Zweiter", shared = true),
            ),
            r,
        )
    }

    @Test fun listRootCandidates_sharedWithMeFails_stillReturnsOwn() = runTest {
        server.enqueue(json("""{"value":[{"id":"own","name":"Eigen","folder":{},"parentReference":{"driveId":"me"}}]}"""))
        server.enqueue(json("""{"error":{}}""", 500))
        assertEquals(1, api.listRootCandidates().size)
    }

    @Test fun listChildFolders_parsesLastModified() = runTest {
        server.enqueue(json("""{"value":[{"id":"a","name":"A","folder":{},"lastModifiedDateTime":"2026-12-01T10:00:00Z"}]}"""))
        assertEquals(java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), api.listChildFolders("d", "r").single().lastModified)
    }

    @Test fun renameItem_patchesName() = runTest {
        server.enqueue(json("""{"id":"f","name":"Neuer Name","parentReference":{"driveId":"d"}}"""))
        assertEquals(DriveItemRef("d", "f", "Neuer Name"), api.renameItem("d", "f", "Neuer Name"))
        val req = server.takeRequest()
        assertEquals("PATCH", req.method)
        assertEquals("/v1.0/drives/d/items/f", req.path)
        assertTrue(req.body.readUtf8().contains("\"name\":\"Neuer Name\""))
    }

    @Test fun renameItem_conflict_isPermanentError() = runTest {
        server.enqueue(MockResponse().setResponseCode(409))
        val e = runCatching { api.renameItem("d", "f", "X") }.exceptionOrNull()
        assertTrue(e.toString(), e is GraphPermanentError)
    }

    @Test fun writeChildText_putsWithReplace() = runTest {
        server.enqueue(json("""{"id":"j","name":"_baustelle.json","parentReference":{"driveId":"d"}}""", 200))
        api.writeChildText("d", "f", "_baustelle.json", """{"a":1}""")
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertTrue(req.path, req.path!!.startsWith("/v1.0/drives/d/items/f:/_baustelle.json:/content"))
        assertTrue(req.path, req.path!!.contains("conflictBehavior=replace"))
        assertEquals("""{"a":1}""", req.body.readUtf8())
    }

    @Test fun listFiles_onlyMediaFiles_detectsVideo_followsNextLink() = runTest {
        val next = server.url("/v1.0/page2").toString()
        server.enqueue(json("""{"value":[
            {"id":"sub","name":"Unterordner","folder":{}},
            {"id":"j","name":"_baustelle.json","size":200,"file":{"mimeType":"application/json"}},
            {"id":"p","name":"a.jpg","size":1000,"webUrl":"https://onedrive/p","file":{"mimeType":"image/jpeg"}}
        ],"@odata.nextLink":"$next"}"""))
        server.enqueue(json("""{"value":[{"id":"v","name":"b.mp4","size":5000,"webUrl":"https://onedrive/v","file":{"mimeType":"video/mp4"}}]}"""))
        assertEquals(
            listOf(
                RemoteFile("p", "a.jpg", 1000, mimeType = "image/jpeg"),
                RemoteFile("v", "b.mp4", 5000, mimeType = "video/mp4"),
            ),
            api.listFiles("d", "f").also { assertEquals(listOf(false, true), it.map { f -> f.isVideo }) },
        )
        assertTrue(server.takeRequest().path!!.contains("select=id,name,size,file"))
    }

    @Test fun download_followsRedirectWithoutAuth_writesFile() = runTest {
        val cdn = MockWebServer().apply { start() }
        try {
            cdn.enqueue(MockResponse().setBody("video-bytes"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", cdn.url("/dl?sig=x")))
            val target = File.createTempFile("dl-", ".mp4").apply { deleteOnExit() }
            api.download("d", "i", target)
            assertEquals("video-bytes", target.readText())
            assertEquals("/v1.0/drives/d/items/i/content", server.takeRequest().path)
            assertNull(cdn.takeRequest().getHeader("Authorization"))
        } finally {
            cdn.shutdown()
        }
    }

    @Test fun download_error_leavesNoFile() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        val target = File.createTempFile("dl-", ".jpg")
        target.delete()
        runCatching { api.download("d", "i", target) }
        assertTrue(!target.exists())
    }

    @Test fun thumbnail_returnsBytes_and404Null() = runTest {
        server.enqueue(MockResponse().setBody(okio.Buffer().write(byteArrayOf(1, 2, 3))))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(listOf<Byte>(1, 2, 3), api.thumbnail("d", "i")!!.toList())
        assertEquals("/v1.0/drives/d/items/i/thumbnails/0/medium/content", server.takeRequest().path)
        assertNull(api.thumbnail("d", "i"))
    }

    @Test fun readChildText_tooLarge_returnsNull() = runTest {
        server.enqueue(MockResponse().setBody("x".repeat(64 * 1024 + 1)))
        assertNull(api.readChildText("d", "f", "_baustelle.json"))
    }

    @Test fun readChildText_atLimit_returnsBody() = runTest {
        server.enqueue(MockResponse().setBody("x".repeat(64 * 1024)))
        assertEquals(64 * 1024, api.readChildText("d", "f", "_baustelle.json")!!.length)
    }

    @Test fun readChildText_returnsBody_and404Null() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"x"}"""))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals("""{"id":"x"}""", api.readChildText("d", "f", "_baustelle.json"))
        assertEquals("/v1.0/drives/d/items/f:/_baustelle.json:/content", server.takeRequest().path)
        assertNull(api.readChildText("d", "f", "_baustelle.json"))
    }

    @Test fun createFolder_sendsConflictRename() = runTest {
        server.enqueue(json("""{"id":"new","name":"Weg 3 1","parentReference":{"driveId":"d"}}""", 201))
        val r = api.createFolder("d", "p", "Weg 3")
        assertEquals(DriveItemRef("d", "new", "Weg 3 1"), r)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1.0/drives/d/items/p/children", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("\"@microsoft.graph.conflictBehavior\":\"rename\""))
        assertTrue(body, body.contains("\"folder\":{}"))
        assertTrue(body, body.contains("\"name\":\"Weg 3\""))
    }

    @Test(expected = GraphNotFound::class) fun createFolder_404_throwsNotFound() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        api.createFolder("d", "p", "x")
    }

    @Test fun forbidden_isPermanentError() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        val e = runCatching { api.createFolder("d", "p", "x") }.exceptionOrNull()
        assertTrue(e.toString(), e is GraphPermanentError)
    }

    @Test fun unauthorized_isPermanentError() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val e = runCatching { api.listChildFolders("d", "p") }.exceptionOrNull()
        assertTrue(e.toString(), e is GraphPermanentError)
    }

    @Test fun uploadSmall_putsContent_withAuth() = runTest {
        val f = File.createTempFile("img", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        server.enqueue(json("""{"id":"i1","name":"name.jpg","parentReference":{"driveId":"d"}}""", 201))
        val r = api.uploadSmall("d", "p", "name.jpg", f, "image/jpeg")
        assertEquals("i1", r.id)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertTrue(req.path, req.path!!.startsWith("/v1.0/drives/d/items/p:/name.jpg:/content"))
        assertTrue(req.path, req.path!!.contains("conflictBehavior=rename"))
        assertEquals("Bearer t", req.getHeader("Authorization"))
        assertEquals(3L, req.bodySize)
    }

    @Test fun uploadSmall_encodesSpacesAndUmlauts() = runTest {
        val f = File.createTempFile("json", ".json").apply { writeText("{}") }
        server.enqueue(json("""{"id":"i","name":"a b","parentReference":{"driveId":"d"}}""", 201))
        api.uploadSmall("d", "p", "Straße 1.json", f, "application/json")
        assertTrue(server.takeRequest().path!!.contains("/p:/Stra%C3%9Fe%201.json:/content"))
    }

    @Test fun createUploadSession_returnsUrl() = runTest {
        server.enqueue(json("""{"uploadUrl":"https://up.example/s1","expirationDateTime":"x"}"""))
        assertEquals("https://up.example/s1", api.createUploadSession("d", "p", "v.mp4"))
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1.0/drives/d/items/p:/v.mp4:/createUploadSession", req.path)
    }

    @Test fun uploadChunk_noAuthHeader_contentRange() = runTest {
        val f = File.createTempFile("vid", ".mp4").apply { writeBytes(ByteArray(5_000_000)) }
        server.enqueue(json("""{"nextExpectedRanges":["3276800-"]}""", 202))
        val r = api.uploadChunk(server.url("/session/abc").toString(), f, 0L..3_276_799L, 5_000_000L)
        assertEquals(ChunkResult.Continue(3_276_800L), r)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("bytes 0-3276799/5000000", req.getHeader("Content-Range"))
        assertNull(req.getHeader("Authorization"))
        assertEquals(3_276_800L, req.bodySize)
    }

    @Test fun uploadChunk_201_done() = runTest {
        val f = File.createTempFile("vid", ".mp4").apply { writeBytes(ByteArray(10)) }
        server.enqueue(json("""{"id":"vid","name":"v.mp4","parentReference":{"driveId":"d"}}""", 201))
        val r = api.uploadChunk(server.url("/session/abc").toString(), f, 0L..9L, 10L)
        assertEquals(ChunkResult.Done(DriveItemRef("d", "vid", "v.mp4")), r)
    }

    @Test(expected = UploadSessionGone::class) fun uploadChunk_404_sessionGone() = runTest {
        val f = File.createTempFile("vid", ".mp4").apply { writeBytes(ByteArray(10)) }
        server.enqueue(MockResponse().setResponseCode(404))
        api.uploadChunk(server.url("/session/abc").toString(), f, 0L..9L, 10L)
    }

    @Test fun sessionNextOffset_parsesRange_and404Null() = runTest {
        server.enqueue(json("""{"nextExpectedRanges":["3276800-"]}"""))
        server.enqueue(MockResponse().setResponseCode(404))
        val url = server.url("/session/abc").toString()
        assertEquals(3_276_800L, api.sessionNextOffset(url))
        assertNull(server.takeRequest().getHeader("Authorization"))
        assertNull(api.sessionNextOffset(url))
    }
}
