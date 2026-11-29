package com.iptvisor.app.data.remote

import com.iptvisor.app.data.local.PlaylistEntity
import com.iptvisor.app.data.local.StreamEntity
import com.iptvisor.app.data.model.ContentType
import com.iptvisor.app.data.model.PlaylistType
import com.iptvisor.app.data.model.StableKey
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class XtreamStreamingClientTest {

    private val playlist = PlaylistEntity(
        id = 5L,
        name = "Mock Xtream",
        type = PlaylistType.XTREAM,
        serverUrl = "http://example.invalid:8080",
        username = "testuser",
        password = "testpass",
        userAgent = "TestAgent/1.0",
    )

    @Test
    fun fetchCategoriesParsesCategoriesAndSendsExpectedQueryParamsAndUserAgent() = runTest {
        var capturedPath = ""
        var capturedUserAgent = ""
        var capturedAction = ""

        val engine = MockEngine { request ->
            capturedPath = request.url.encodedPath
            capturedUserAgent = request.headers[HttpHeaders.UserAgent].orEmpty()
            capturedAction = request.url.parameters["action"].orEmpty()
            respond(
                content = """
                    [
                      {"category_id": 10, "category_name": "News"},
                      {"category_id": "20", "category_name": ""},
                      {"category_id": "", "category_name": "Ignored"}
                    ]
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = XtreamStreamingClient(HttpClientFactory(engine))
        val categories = client.fetchCategories(playlist, ContentType.LIVE)

        assertEquals(2, categories.size)
        assertEquals("10", categories[0].categoryId)
        assertEquals("News", categories[0].name)
        assertEquals(ContentType.LIVE, categories[0].type)
        assertEquals(5L, categories[0].playlistId)

        assertEquals("20", categories[1].categoryId)
        assertEquals("20", categories[1].name)

        assertEquals("/player_api.php", capturedPath)
        assertEquals("TestAgent/1.0", capturedUserAgent)
        assertEquals("get_live_categories", capturedAction)
    }

    @Test
    fun streamStreamsHandlesNumericAndStringStreamIdNullFieldsAndBatching() = runTest {
        val engine = MockEngine {
            respond(
                content = """
                    [
                      {"stream_id": 101, "name": "Movie 1", "stream_icon": "http://example.invalid/1.png", "category_id": "5", "container_extension": "mkv"},
                      {"stream_id": "102", "name": null, "stream_icon": null, "category_id": null, "container_extension": null},
                      {"stream_id": 103, "name": "Movie 3", "stream_icon": "", "category_id": "6", "container_extension": "mp4"},
                      {"stream_id": 104, "name": "Movie 4", "category_id": "6", "container_extension": "mp4"},
                      {"stream_id": 105, "name": "Movie 5", "category_id": "6", "container_extension": "mp4"}
                    ]
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = XtreamStreamingClient(HttpClientFactory(engine))
        val batches = mutableListOf<List<StreamEntity>>()
        client.streamStreams(
            playlist = playlist,
            type = ContentType.VOD,
            categoryId = "5",
            batchSize = 2,
        ) { batch ->
            batches.add(batch)
        }

        assertEquals(listOf(2, 2, 1), batches.map { it.size })
        val all = batches.flatten()
        assertEquals("101", all[0].streamId)
        assertEquals(StableKey.forXtream(ContentType.VOD, "101"), all[0].stableKey)
        assertEquals("102", all[1].streamId)
        assertEquals("", all[1].name)
        assertEquals("5", all[1].categoryId)
    }
}
