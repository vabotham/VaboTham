package com.vabotham.shared

import com.vabotham.core.BoardTemplate
import com.vabotham.core.KntException
import com.vabotham.shared.data.RemoteApiClient
import com.vabotham.shared.data.SseMessage
import com.vabotham.shared.data.SseTransport
import com.vabotham.shared.data.TokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RemoteApiClientTest {
    private class FakeTokenProvider(private val tokens: ArrayDeque<String>) : TokenProvider {
        var forceRefreshCalls = 0
        var clearCalls = 0
        override suspend fun getToken(forceRefresh: Boolean, staleToken: String?): String? {
            if (forceRefresh) {
                forceRefreshCalls++
                return tokens.lastOrNull()
            }
            return tokens.firstOrNull()
        }
        override fun clearTokenCache() { clearCalls++ }
    }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8")

    @Test
    fun listsBoardsAndParsesEnvelope() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals("/boards?limit=200", request.url.encodedPath + "?" + request.url.encodedQuery)
            assertEquals("Bearer token-1", request.headers[HttpHeaders.Authorization])
            respond(
                content = """{"items":[{"id":"b1","user_id":"u1","name":"Alpha","template":"classic_kanban","theme_accent":null,"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null}],"next_cursor":null,"has_more":false}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token-1"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
        )
        val boards = client.listBoards()
        assertEquals(1, boards.size)
        assertEquals("Alpha", boards[0].name)
        assertEquals(BoardTemplate.ClassicKanban, boards[0].template)
    }

    @Test
    fun refreshesTokenOnceOn401AndRetries() = runBlocking {
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            if (calls == 1) {
                assertEquals("Bearer old", request.headers[HttpHeaders.Authorization])
                respond(
                    content = """{"error":{"code":"unauthorized","message":"invalid bearer token"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = jsonHeaders(),
                )
            } else {
                assertEquals("Bearer new", request.headers[HttpHeaders.Authorization])
                respond(
                    content = """{"items":[],"next_cursor":null,"has_more":false}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            }
        }
        val tokens = FakeTokenProvider(ArrayDeque(listOf("old", "new")))
        val client = RemoteApiClient("https://example.test", tokens, HttpClient(engine), HttpClient(engine))
        val boards = client.listBoards()
        assertTrue(boards.isEmpty())
        assertEquals(2, calls)
        assertTrue(tokens.forceRefreshCalls >= 1)
    }

    @Test
    fun mapsErrorEnvelopeAndSendsIdempotencyHeader() = runBlocking {
        var seenKey: String? = null
        val engine = MockEngine { request ->
            if (request.url.encodedPath == "/boards") {
                seenKey = request.headers["Idempotency-Key"]
                assertEquals(HttpMethod.Post, request.method)
                respond(
                    content = """{"board":{"id":"b1","user_id":"u1","name":"New","template":"blank","theme_accent":null,"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null},"lanes":[],"cards":[],"tags":[]}""",
                    status = HttpStatusCode.Created,
                    headers = jsonHeaders(),
                )
            } else {
                respond(
                    content = """{"error":{"code":"quota_exceeded","message":"maximum reached"}}""",
                    status = HttpStatusCode.Conflict,
                    headers = jsonHeaders(),
                )
            }
        }
        val client = RemoteApiClient(
            "https://example.test",
            FakeTokenProvider(ArrayDeque(listOf("token"))),
            HttpClient(engine),
            HttpClient(engine),
        )
        val detail = client.createBoard("New", BoardTemplate.Blank)
        assertEquals("New", detail.board.name)
        assertNotNull(seenKey)
        val err = assertFailsWith<KntException> { client.deleteBoard("b1") }
        assertEquals("quota_exceeded", err.code)
        assertEquals("maximum reached", err.message)
    }
    @Test
    fun sendsAcceptLanguageHeaderOnBoardCreate() = runBlocking {
        var seenLanguage: String? = null
        val engine = MockEngine { request ->
            seenLanguage = request.headers[HttpHeaders.AcceptLanguage]
            respond(
                content = """{"board":{"id":"b1","user_id":"u1","name":"Nuevo","template":"blank","theme_accent":null,"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null},"lanes":[],"cards":[],"tags":[]}""",
                status = HttpStatusCode.Created,
                headers = jsonHeaders(),
            )
        }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
            acceptLanguageProvider = { "es-MX,es;q=0.9,en;q=0.5" },
        )
        val detail = client.createBoard("Nuevo", BoardTemplate.Blank)
        assertEquals("Nuevo", detail.board.name)
        assertEquals("es-MX,es;q=0.9,en;q=0.5", seenLanguage)
    }


    @Test
    fun createCardUsesProvidedClientUuidAsIdempotencyKey() = runBlocking {
        val clientId = "0190c7a0-0000-7000-8000-000000000123"
        var seenKey: String? = null
        var seenBody = ""
        val engine = MockEngine { request ->
            seenKey = request.headers["Idempotency-Key"]
            seenBody = (request.body as? io.ktor.http.content.TextContent)?.text ?: request.body.toString()
            respond(
                content = """{"card":{"id":"$clientId","user_id":"u1","board_id":"b1","lane_id":"l1","title":"Hi","description_md":"","position":"a1","due_at":null,"is_archived":false,"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null},"tag_ids":[],"checklist_items":[]}""",
                status = HttpStatusCode.Created,
                headers = jsonHeaders(),
            )
        }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
        )
        val cv = client.createCard("l1", "Hi", insertTop = false, id = clientId)
        assertEquals(clientId, cv.card.id)
        assertEquals(clientId, seenKey)
        assertTrue(seenBody.contains(clientId), "createCard body should carry the optimistic client UUID: $seenBody")
    }

    @Test
    fun createAndUpdateBoardSendPrefixFields() = runBlocking {
        val seenBodies = mutableListOf<String>()
        val boardJson = """{"id":"b1","user_id":"u1","name":"Emoji","template":"blank","theme_accent":null,"prefix_mode":"icon","icon_kind":"emoji","icon_value":"🚀","created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null}"""
        val engine = MockEngine { request ->
            seenBodies += (request.body as? TextContent)?.text ?: request.body.toString()
            when (request.url.encodedPath) {
                "/boards" -> respond(
                    content = """{"board":$boardJson,"lanes":[],"cards":[],"tags":[]}""",
                    status = HttpStatusCode.Created,
                    headers = jsonHeaders(),
                )
                else -> respond(content = boardJson, status = HttpStatusCode.OK, headers = jsonHeaders())
            }
        }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
        )
        val detail = client.createBoard(
            name = "Emoji",
            template = BoardTemplate.Blank,
            prefixMode = "icon",
            iconKind = "emoji",
            iconValue = "🚀",
        )
        assertEquals("icon", detail.board.prefixMode)
        assertEquals("🚀", detail.board.iconValue)
        val updated = client.updateBoard(
            "b1",
            com.vabotham.core.BoardPatch(
                prefixMode = com.vabotham.core.PatchOpt.Set("icon"),
                iconKind = com.vabotham.core.PatchOpt.Set("emoji"),
                iconValue = com.vabotham.core.PatchOpt.Set("🚀"),
            ),
        )
        assertEquals("🚀", updated.iconValue)
        assertTrue(seenBodies[0].contains("\"prefix_mode\":\"icon\""), seenBodies[0])
        assertTrue(seenBodies[0].contains("\"icon_kind\":\"emoji\""), seenBodies[0])
        assertTrue(seenBodies[0].contains("\"icon_value\":\"🚀\""), seenBodies[0])
        assertTrue(seenBodies[1].contains("\"prefix_mode\":\"icon\""), seenBodies[1])
        assertTrue(seenBodies[1].contains("\"icon_kind\":\"emoji\""), seenBodies[1])
        assertTrue(seenBodies[1].contains("\"icon_value\":\"🚀\""), seenBodies[1])
        client.updateBoard(
            "b1",
            com.vabotham.core.BoardPatch(
                prefixMode = com.vabotham.core.PatchOpt.Set("color"),
                iconKind = com.vabotham.core.PatchOpt.Clear,
                iconValue = com.vabotham.core.PatchOpt.Clear,
            ),
        )
        assertTrue(seenBodies[2].contains("\"prefix_mode\":\"color\""), seenBodies[2])
        assertTrue(seenBodies[2].contains("\"icon_kind\":null"), seenBodies[2])
        assertTrue(seenBodies[2].contains("\"icon_value\":null"), seenBodies[2])
    }

    @Test
    fun sseTransportDeliversConnectedAndEventLines() = runBlocking {
        val transport = object : SseTransport {
            override suspend fun streamLines(
                url: String,
                token: String,
                clientPlatform: String,
                appVersion: String,
                acceptLanguage: String,
                onConnected: suspend () -> Unit,
                onLine: suspend (String) -> Unit,
            ): Int {
                assertEquals("https://example.test/events", url)
                assertEquals("token-1", token)
                assertEquals("web", clientPlatform)
                assertEquals("0.1.0", appVersion)
                assertEquals("es", acceptLanguage)
                onConnected()
                onLine("""data: {"board_id":"b1","entity":"card","entity_id":"c1","op":"upsert","rev":4,"updated_at":"2026-01-01T00:00:00Z"}""")
                return 200
            }
        }
        val engine = MockEngine { error("unexpected HTTP request") }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token-1"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
            clientPlatform = "web",
            appVersion = "0.1.0",
            acceptLanguageProvider = { "es" },
            sseTransport = transport,
        )
        val messages = client.observeEvents().take(2).toList()
        assertEquals(SseMessage.Connected, messages[0])
        val event = messages[1] as SseMessage.Event
        assertEquals("b1", event.boardId)
        assertEquals("card", event.entity)
        assertEquals("c1", event.entityId)
        assertEquals("upsert", event.op)
        assertEquals(4L, event.rev)
    }

    @Test
    fun exportDataReturnsRawJsonViaGetAndSurfacesExportRateLimit() = runBlocking {
        var calls = 0
        val payload = """{"format":"vabotham.export","schema_version":1,"account":{"email":"a@example.test"}}"""
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/me/export", request.url.encodedPath)
            assertEquals("Bearer token-1", request.headers[HttpHeaders.Authorization])
            calls++
            if (calls == 1) {
                respond(content = payload, status = HttpStatusCode.OK, headers = jsonHeaders())
            } else {
                respond(
                    content = """{"error":{"code":"export_rate_limited","message":"export limit reached"}}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = jsonHeaders(),
                )
            }
        }
        val client = RemoteApiClient(
            baseUrl = "https://example.test",
            tokenProvider = FakeTokenProvider(ArrayDeque(listOf("token-1"))),
            httpClient = HttpClient(engine),
            sseClient = HttpClient(engine),
        )
        assertEquals(payload, client.exportData())
        val err = assertFailsWith<KntException> { client.exportData() }
        assertEquals("export_rate_limited", err.code)
    }

}
