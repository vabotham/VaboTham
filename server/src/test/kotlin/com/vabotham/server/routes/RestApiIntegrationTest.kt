package com.vabotham.server.routes

import com.vabotham.core.Limits
import com.vabotham.core.VaboThamJson
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.Validation
import com.vabotham.server.auth.ClerkAuth
import com.vabotham.server.auth.JwksFetcher
import com.vabotham.server.auth.TEST_AUDIENCE
import com.vabotham.server.auth.TEST_AZP
import com.vabotham.server.auth.TEST_ISSUER
import com.vabotham.server.auth.TEST_KID_1
import com.vabotham.server.auth.TestJwt
import com.vabotham.server.auth.TestKeys
import com.vabotham.server.auth.buildTestAuth
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.db.Database
import com.vabotham.server.db.Migrations
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.events.InvalidationEvent
import com.vabotham.server.http.ApiException
import com.vabotham.server.module
import com.vabotham.server.service.CardService
import com.vabotham.server.service.BoardService
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteReadChannel
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient as JavaHttpClient
import java.net.http.HttpRequest as JavaHttpRequest
import java.net.http.HttpResponse as JavaHttpResponse
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RestApiIntegrationTest {
    companion object {
        private const val NOW = 1_760_000_000L
        private lateinit var pg: EmbeddedPostgres
        private lateinit var dataSource: HikariDataSource
        private lateinit var config: ServerConfig

        @JvmStatic
        @BeforeAll
        fun startPostgres() {
            pg = EmbeddedPostgres.builder().start()
            val dbName = "rest_${System.nanoTime()}".takeLast(50)
            DriverManager.getConnection("jdbc:postgresql://localhost:${pg.port}/postgres", "postgres", "").use { c ->
                c.createStatement().use { it.execute("""CREATE DATABASE "$dbName"""") }
            }
            config = ServerConfig.fromEnv(
                mapOf(
                    "DATABASE_URL" to "postgresql://postgres@localhost:${pg.port}/$dbName",
                    "CLERK_ISSUER" to TEST_ISSUER,
                    "CLERK_JWKS_URL" to "http://127.0.0.1:1/jwks.json",
                    "CLERK_AUDIENCE" to TEST_AUDIENCE,
                    "CLERK_AZP" to TEST_AZP,
                    "ALLOWED_ORIGINS" to "https://vabotham.com,http://localhost:1420,http://127.0.0.1:3001",
                    "TRUST_PROXY_HOPS" to "1",
                ),
            )
            dataSource = Database.createDataSource(config)
            Migrations.migrate(dataSource)
        }

        @JvmStatic
        @AfterAll
        fun stopPostgres() {
            if (::dataSource.isInitialized) dataSource.close()
            if (::pg.isInitialized) pg.close()
        }
    }

    private data class Resp(val status: HttpStatusCode, val body: String, val headers: io.ktor.http.Headers? = null) {
        val json: JsonElement get() = VaboThamJson.parseToJsonElement(body)
        val obj: JsonObject get() = json.jsonObject
        val arr: JsonArray get() = json.jsonArray
    }

    private class RecordingEvents : EventPublisher {
        val events = CopyOnWriteArrayList<Triple<String, String, String>>()
        override suspend fun publishEvent(userId: String, event: InvalidationEvent) {
            events.add(Triple(userId, event.boardId.orEmpty(), event.entity))
        }
    }

    private fun auth(appConfig: ServerConfig = config): ClerkAuth = buildTestAuth(
        config = appConfig,
        fetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
        epochClock = { NOW },
        nanoClock = { 0L },
    )

    private fun token(user: String): String = TestJwt.signJwt(
        TestKeys.key1,
        TEST_KID_1,
        TestJwt.claimsJson(sub = user, email = "$user@example.test", exp = NOW + 300, nbf = NOW - 5),
    )

    private fun jsonBody(vararg pairs: Pair<String, Any?>): String = buildJsonObject {
        for ((key, value) in pairs) {
            put(
                key,
                when (value) {
                    null -> JsonNull
                    is JsonElement -> value
                    is String -> JsonPrimitive(value)
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    else -> JsonPrimitive(value.toString())
                },
            )
        }
    }.toString()

    private suspend fun HttpClient.req(
        method: HttpMethod,
        path: String,
        token: String? = null,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Resp {
        val response = request(path) {
            this.method = method
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            headers.forEach { (key, value) -> header(key, value) }
            if (body != null) {
                if (headers.keys.none { it.equals(HttpHeaders.ContentType, ignoreCase = true) }) {
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                }
                setBody(body)
            }
        }
        return Resp(response.status, response.bodyAsText(), response.headers)
    }

    private fun withApp(
        events: EventPublisher = RecordingEvents(),
        appConfig: ServerConfig = config,
        exportAfterPreflight: (suspend () -> Unit)? = null,
        block: suspend ApplicationTestBuilder.() -> Unit,
    ) {
        val auth = auth(appConfig)
        runBlocking {
            testApplication {
                application {
                    module(
                        appConfig,
                        dataSource,
                        auth,
                        events,
                        exportAfterPreflight = exportAfterPreflight,
                    )
                }
                block()
            }
        }
    }

    private fun JsonObject.str(key: String): String = this[key]!!.jsonPrimitive.content
    private fun JsonObject.int(key: String): Int = this[key]!!.jsonPrimitive.content.toInt()
    private fun JsonObject.bool(key: String): Boolean = this[key]!!.jsonPrimitive.content.toBoolean()
    private fun JsonObject.obj(key: String): JsonObject = this[key]!!.jsonObject
    private fun JsonObject.arr(key: String): JsonArray = this[key]!!.jsonArray

    private fun assertError(resp: Resp, status: HttpStatusCode, code: String, message: String) {
        assertEquals(status, resp.status, "body=${resp.body}")
        val error = resp.obj.obj("error")
        assertEquals(code, error.str("code"))
        assertEquals(message, error.str("message"))
    }

    private fun uniqueUser(prefix: String = "rest"): String = "${prefix}_${UuidV7.generate()}"

    private suspend fun createBoard(
        client: HttpClient,
        token: String,
        body: String = jsonBody("name" to "Board", "template" to "classic_kanban"),
    ): Resp {
        val resp = client.req(HttpMethod.Post, "/boards", token, body)
        assertEquals(HttpStatusCode.Created, resp.status, "create board failed: ${resp.body}")
        return resp
    }

    @Test
    fun sqlInjectionAndXssPayloadsAreStoredAsData() {
        val user = uniqueUser("sqli")
        val tok = token(user)
        val payload = "x'); DROP TABLE boards; -- <script>alert(1)</script>"
        withApp {
            val created = createBoard(
                client, tok,
                jsonBody("name" to payload, "template" to "blank"),
            )
            val boardId = created.obj.obj("board").str("id")
            assertEquals(payload, created.obj.obj("board").str("name"))

            val second = createBoard(client, tok, jsonBody("name" to "Still Works", "template" to "blank"))
            assertEquals("Still Works", second.obj.obj("board").str("name"))

            val tagName = "'; DELETE FROM tags; --"
            val tagResp = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", tok,
                jsonBody("name" to tagName, "color" to "#112233"),
            )
            assertEquals(HttpStatusCode.Created, tagResp.status, tagResp.body)
            assertEquals(tagName, tagResp.obj.str("name"))

            val detail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detail.status, detail.body)
            assertEquals(payload, detail.obj.obj("board").str("name"))
            assertEquals(1, detail.obj.arr("tags").size)

            val page = client.req(HttpMethod.Get, "/boards", tok)
            assertEquals(HttpStatusCode.OK, page.status)
            assertEquals(2, page.obj.arr("items").size)
        }
    }

    @Test
    fun boardsLanesCardsChecklistsTagsAndArchiveLifecycle() {
        val user = uniqueUser()
        val tok = token(user)
        val events = RecordingEvents()
        withApp(events) {
            val created = createBoard(
                client, tok,
                jsonBody("name" to "Alpha", "template" to "classic_kanban", "theme_accent" to "#2563EB"),
            )
            val board = created.obj.obj("board")
            val boardId = board.str("id")
            assertEquals("Alpha", board.str("name"))
            assertEquals("classic_kanban", board.str("template"))
            assertEquals("#2563EB", board.str("theme_accent"))
            assertEquals(user, board.str("user_id"))
            val lanes = created.obj.arr("lanes")
            assertEquals(3, lanes.size)
            assertEquals("To Do", lanes[0].jsonObject.str("name"))
            assertEquals("In Progress", lanes[1].jsonObject.str("name"))
            assertEquals("Done", lanes[2].jsonObject.str("name"))
            assertTrue(lanes[2].jsonObject.bool("is_done"))
            assertEquals(listOf(Triple(user, boardId, "board")), events.events)

            val page = client.req(HttpMethod.Get, "/boards?limit=1", tok)
            assertEquals(HttpStatusCode.OK, page.status)
            assertEquals(1, page.obj.arr("items").size)
            assertFalse(page.obj.bool("has_more"))
            assertTrue(page.obj["next_cursor"] is JsonNull)

            val detail0 = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detail0.status)
            assertEquals(boardId, detail0.obj.obj("board").str("id"))
            assertEquals(3, detail0.obj.arr("lanes").size)
            assertEquals(0, detail0.obj.arr("cards").size)
            assertEquals(0, detail0.obj.arr("tags").size)

            val laneResp = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Review", "wip_limit" to 2, "accent_color" to "#DC2626"),
            )
            assertEquals(HttpStatusCode.Created, laneResp.status, laneResp.body)
            val laneId = laneResp.obj.str("id")
            assertEquals("Review", laneResp.obj.str("name"))
            assertEquals(2, laneResp.obj.int("wip_limit"))
            assertEquals("#DC2626", laneResp.obj.str("accent_color"))
            assertFalse(laneResp.obj.bool("is_collapsed"))
            assertFalse(laneResp.obj.bool("is_done"))
            assertTrue(laneResp.obj.str("position") > lanes[2].jsonObject.str("position"))
            assertTrue(events.events.any { it.second == boardId && it.third == "lane" })

            val patchedLane = client.req(
                HttpMethod.Patch, "/lanes/$laneId", tok,
                jsonBody("wip_limit" to null, "is_collapsed" to true, "is_done" to true),
            )
            assertEquals(HttpStatusCode.OK, patchedLane.status, patchedLane.body)
            assertTrue(patchedLane.obj["wip_limit"] is JsonNull)
            assertTrue(patchedLane.obj.bool("is_collapsed"))
            assertTrue(patchedLane.obj.bool("is_done"))

            val reordered = client.req(
                HttpMethod.Post, "/lanes/$laneId/reorder", tok,
                jsonBody("before_id" to lanes[0].jsonObject.str("id"), "after_id" to lanes[1].jsonObject.str("id")),
            )
            assertEquals(HttpStatusCode.OK, reordered.status, reordered.body)
            val newPos = reordered.obj.str("position")
            assertTrue(newPos > lanes[0].jsonObject.str("position") && newPos < lanes[1].jsonObject.str("position"))

            val deletedLane = client.req(HttpMethod.Delete, "/lanes/$laneId", tok)
            assertEquals(HttpStatusCode.NoContent, deletedLane.status, deletedLane.body)
            val restoredLane = client.req(HttpMethod.Post, "/lanes/$laneId/restore", tok)
            assertEquals(HttpStatusCode.OK, restoredLane.status, restoredLane.body)
            assertEquals(laneId, restoredLane.obj.str("id"))

            val lane1 = lanes[0].jsonObject.str("id")
            val lane2 = lanes[1].jsonObject.str("id")
            val card1 = client.req(HttpMethod.Post, "/lanes/$lane1/cards", tok, jsonBody("title" to "Card One"))
            assertEquals(HttpStatusCode.Created, card1.status, card1.body)
            val cardId = card1.obj.obj("card").str("id")
            assertEquals("Card One", card1.obj.obj("card").str("title"))
            assertEquals(0, card1.obj.arr("tag_ids").size)
            assertEquals(0, card1.obj.arr("checklist_items").size)

            val card2 = client.req(HttpMethod.Post, "/lanes/$lane1/cards", tok, jsonBody("title" to "Top Card", "edge" to "top"))
            assertEquals(HttpStatusCode.Created, card2.status, card2.body)
            assertTrue(card2.obj.obj("card").str("position") < card1.obj.obj("card").str("position"))

            val cardPatched = client.req(
                HttpMethod.Patch, "/cards/$cardId", tok,
                jsonBody("description_md" to "hello", "due_at" to "2026-12-25T15:30:00+05:30"),
            )
            assertEquals(HttpStatusCode.OK, cardPatched.status, cardPatched.body)
            assertEquals("hello", cardPatched.obj.obj("card").str("description_md"))
            assertEquals("2026-12-25T10:00:00Z", cardPatched.obj.obj("card").str("due_at"))
            val clearedDue = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("due_at" to null))
            assertEquals(HttpStatusCode.OK, clearedDue.status, clearedDue.body)
            assertTrue(clearedDue.obj.obj("card")["due_at"] is JsonNull)

            val cl1 = client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "First step"))
            assertEquals(HttpStatusCode.Created, cl1.status, cl1.body)
            val cl1Id = cl1.obj.str("id")
            val cl2 = client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "Second step"))
            assertEquals(HttpStatusCode.Created, cl2.status, cl2.body)
            val cl2Id = cl2.obj.str("id")
            val clDone = client.req(HttpMethod.Patch, "/checklists/$cl1Id", tok, jsonBody("is_done" to true))
            assertEquals(HttpStatusCode.OK, clDone.status, clDone.body)
            assertTrue(clDone.obj.bool("is_done"))
            val clReordered = client.req(HttpMethod.Post, "/checklists/$cl2Id/reorder", tok, jsonBody("after_id" to cl1Id))
            assertEquals(HttpStatusCode.OK, clReordered.status, clReordered.body)
            assertTrue(clReordered.obj.str("position") < cl1.obj.str("position"))

            val tag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "urgent", "color" to "#DC2626"))
            assertEquals(HttpStatusCode.Created, tag.status, tag.body)
            val tagId = tag.obj.str("id")
            val dupTag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "urgent", "color" to "#DC2626"))
            assertError(dupTag, HttpStatusCode.Conflict, "conflict", "a record with the same unique value already exists")

            val tagged = client.req(
                HttpMethod.Patch, "/cards/$cardId", tok,
                jsonBody("tag_ids" to JsonArray(listOf(JsonPrimitive(tagId)))),
            )
            assertEquals(HttpStatusCode.OK, tagged.status, tagged.body)
            assertEquals(listOf(tagId), tagged.obj.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(2, tagged.obj.arr("checklist_items").size)

            val detail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detail.status, detail.body)
            assertEquals(1, detail.obj.arr("tags").size)
            val detailCards = detail.obj.arr("cards").map { it.jsonObject }
            assertEquals(listOf("Top Card", "Card One"), detailCards.map { it.obj("card").str("title") })
            val detailCard = detailCards.single { it.obj("card").str("id") == cardId }
            assertEquals(listOf(tagId), detailCard.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(2, detailCard.arr("checklist_items").size)
            assertEquals(2, detailCards.size)

            val archived = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to true))
            assertEquals(HttpStatusCode.OK, archived.status, archived.body)
            assertTrue(archived.obj.obj("card").bool("is_archived"))
            val archivedList = client.req(HttpMethod.Get, "/boards/$boardId/archived", tok)
            assertEquals(HttpStatusCode.OK, archivedList.status, archivedList.body)
            val archivedItems = archivedList.obj.arr("items")
            assertEquals(1, archivedItems.size)
            val archivedCard = archivedItems[0].jsonObject
            assertEquals(cardId, archivedCard.obj("card").str("id"))
            assertEquals(0, archivedCard.arr("tag_ids").size)
            assertEquals(0, archivedCard.arr("checklist_items").size)
            val activeDetail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(1, activeDetail.obj.arr("cards").size)

            val unarchived = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to false))
            assertEquals(HttpStatusCode.OK, unarchived.status, unarchived.body)
            val moved = client.req(HttpMethod.Post, "/cards/$cardId/move", tok, jsonBody("target_lane_id" to lane2))
            assertEquals(HttpStatusCode.OK, moved.status, moved.body)
            assertEquals(lane2, moved.obj.str("lane_id"))

            val badMode = client.req(HttpMethod.Delete, "/lanes/$laneId", tok, jsonBody("mode" to "typo_mode"))
            assertError(badMode, HttpStatusCode.BadRequest, "bad_request", "invalid lane delete mode")
            val malformedLaneDelete = client.req(
                HttpMethod.Delete, "/lanes/$laneId", tok,
                "{\"mode\":\"move_cards_to\"",
                headers = mapOf(HttpHeaders.ContentType to "application/json"),
            )
            assertError(malformedLaneDelete, HttpStatusCode.BadRequest, "bad_request", "invalid JSON body")
            val nonObjectLaneDelete = client.req(
                HttpMethod.Delete, "/lanes/$laneId", tok,
                "[]",
                headers = mapOf(HttpHeaders.ContentType to "application/json"),
            )
            assertError(nonObjectLaneDelete, HttpStatusCode.BadRequest, "bad_request", "invalid JSON body")
            val missingModeLaneDelete = client.req(HttpMethod.Delete, "/lanes/$laneId", tok, jsonBody())
            assertError(missingModeLaneDelete, HttpStatusCode.BadRequest, "bad_request", "missing lane delete mode")
            val movedLane = client.req(
                HttpMethod.Delete, "/lanes/$laneId", tok,
                jsonBody("mode" to "move_cards_to", "target_lane_id" to lane1),
            )
            assertEquals(HttpStatusCode.NoContent, movedLane.status, movedLane.body)
            val restoredLane2 = client.req(HttpMethod.Post, "/lanes/$laneId/restore", tok)
            assertEquals(HttpStatusCode.OK, restoredLane2.status, restoredLane2.body)

            val deletedTag = client.req(HttpMethod.Delete, "/tags/$tagId", tok)
            assertEquals(HttpStatusCode.NoContent, deletedTag.status, deletedTag.body)
            val afterTagDelete = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            val cardAfterTagDelete = afterTagDelete.obj.arr("cards").map { it.jsonObject }
                .single { it.obj("card").str("id") == cardId }
            assertEquals(0, cardAfterTagDelete.arr("tag_ids").size)

            val otherUser = uniqueUser("other")
            val otherToken = token(otherUser)
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId", otherToken),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )

            val deletedBoard = client.req(HttpMethod.Delete, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.NoContent, deletedBoard.status, deletedBoard.body)
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId", tok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            val restoredBoard = client.req(HttpMethod.Post, "/boards/$boardId/restore", tok)
            assertEquals(HttpStatusCode.OK, restoredBoard.status, restoredBoard.body)
            assertEquals(boardId, restoredBoard.obj.str("id"))
        }
    }

    @Test
    fun templatesSampleCardsPaginationAndValidation() {
        val user = uniqueUser()
        val tok = token(user)
        withApp {
            val blank = createBoard(client, tok, jsonBody("name" to "Blank", "template" to "blank"))
            assertEquals(0, blank.obj.arr("lanes").size)

            val retro = createBoard(
                client, tok,
                jsonBody("name" to "Retro", "template" to "retro_start_stop_continue", "include_sample_cards" to true),
            )
            val retroLanes = retro.obj.arr("lanes").map { it.jsonObject.str("name") }
            assertEquals(listOf("Start", "Stop", "Continue"), retroLanes)
            assertEquals(3, retro.obj.arr("cards").size)

            val classicSamples = createBoard(
                client, tok,
                jsonBody("name" to "Samples", "template" to "classic_kanban", "include_sample_cards" to true),
            )
            assertEquals(4, classicSamples.obj.arr("cards").size)
            val classicLanes = classicSamples.obj.arr("lanes").map { it.jsonObject }
            assertTrue(classicLanes[2].bool("is_done"))
            assertFalse(classicLanes[0].bool("is_done"))

            // Default template when omitted is classic_kanban; unknown template falls back to classic.
            val defaultBoard = createBoard(client, tok, jsonBody("name" to "Default"))
            assertEquals("classic_kanban", defaultBoard.obj.obj("board").str("template"))
            val unknownTemplate = createBoard(client, tok, jsonBody("name" to "Unknown", "template" to "bogus"))
            assertEquals("classic_kanban", unknownTemplate.obj.obj("board").str("template"))

            // Pagination: 5 boards total, limit 2.
            val page1 = client.req(HttpMethod.Get, "/boards?limit=2", tok)
            assertEquals(2, page1.obj.arr("items").size)
            assertTrue(page1.obj.bool("has_more"))
            val cursor = page1.obj.str("next_cursor")
            val page2 = client.req(HttpMethod.Get, "/boards?limit=2&cursor=$cursor", tok)
            assertEquals(2, page2.obj.arr("items").size)
            assertTrue(page2.obj.bool("has_more"))
            val page3 = client.req(HttpMethod.Get, "/boards?limit=2&cursor=${page2.obj.str("next_cursor")}", tok)
            assertEquals(1, page3.obj.arr("items").size)
            assertFalse(page3.obj.bool("has_more"))
            assertTrue(page3.obj["next_cursor"] is JsonNull)
            assertError(
                client.req(HttpMethod.Get, "/boards?cursor=nope", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid pagination cursor",
            )

            // Validation messages / codes.
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("template" to "blank")),
                HttpStatusCode.BadRequest, "bad_request", "missing board name",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "   ")),
                HttpStatusCode.BadRequest, "validation_error", "board name cannot be empty",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "x".repeat(121))),
                HttpStatusCode.BadRequest, "validation_error", "board name exceeds maximum length",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "Bad", "theme_accent" to "blue")),
                HttpStatusCode.BadRequest, "validation_error", "color must be #RRGGBB",
            )
            assertError(
                client.req(HttpMethod.Get, "/boards/not-a-uuid", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid board id",
            )
            assertError(
                client.req(HttpMethod.Patch, "/boards/not-a-uuid", tok, jsonBody("name" to "x")),
                HttpStatusCode.BadRequest, "bad_request", "invalid board id",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "Wrong CT"), headers = mapOf(HttpHeaders.ContentType to "text/plain")),
                HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", "Content-Type must be application/json",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, """{"name":"""),
                HttpStatusCode.BadRequest, "bad_request", "missing board name",
            )

            val boardId = defaultBoard.obj.obj("board").str("id")
            val lanes = defaultBoard.obj.arr("lanes").map { it.jsonObject }
            val laneId = lanes[0].str("id")
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "L", "wip_limit" to 0)),
                HttpStatusCode.BadRequest, "validation_error", "WIP limit must be between 1 and 999",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "L", "wip_limit" to "x")),
                HttpStatusCode.BadRequest, "validation_error", "wip_limit must be an integer",
            )
            assertError(
                client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "  ")),
                HttpStatusCode.BadRequest, "validation_error", "card title cannot be empty",
            )
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Card"))
            val cardId = card.obj.obj("card").str("id")
            assertError(
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("due_at" to "2026-12-25 10:00:00")),
                HttpStatusCode.BadRequest, "invalid_timestamp", "timestamp must end with Z or ±HH:MM offset",
            )
            assertError(
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("title" to "  ")),
                HttpStatusCode.BadRequest, "validation_error", "card title cannot be empty",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to " ")),
                HttpStatusCode.BadRequest, "validation_error", "checklist item cannot be empty",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "x", "color" to "#12")),
                HttpStatusCode.BadRequest, "validation_error", "color must be #RRGGBB",
            )
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId/archived?cursor=nope", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid cursor",
            )
        }
    }

    @Test
    fun edgeBodiesNeighborErrorsLimitsAndUtf8Boundaries() {
        val user = uniqueUser("edge")
        val tok = token(user)
        withApp {
            // Route-specific empty/malformed/non-object messages on create routes.
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, ""),
                HttpStatusCode.BadRequest, "bad_request", "missing board name",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, "[1,2,3]"),
                HttpStatusCode.BadRequest, "bad_request", "missing board name",
            )

            // UTF-8 byte limits (not UTF-16 char length).
            val okUtf8 = client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "é".repeat(60)))
            assertEquals(HttpStatusCode.Created, okUtf8.status, okUtf8.body)
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "é".repeat(61))),
                HttpStatusCode.BadRequest, "validation_error", "board name exceeds maximum length",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("name" to "Color", "theme_accent" to "ééééééé"),
                ),
                HttpStatusCode.BadRequest, "validation_error", "color must be #RRGGBB",
            )

            // Junk limit values follow leading numeric prefix parsing/clamping.
            createBoard(client, tok, jsonBody("name" to "L1", "template" to "blank"))
            createBoard(client, tok, jsonBody("name" to "L2", "template" to "blank"))
            createBoard(client, tok, jsonBody("name" to "L3", "template" to "blank"))
            assertEquals(2, client.req(HttpMethod.Get, "/boards?limit=2abc", tok).obj.arr("items").size)
            assertEquals(1, client.req(HttpMethod.Get, "/boards?limit=0", tok).obj.arr("items").size)
            assertEquals(4, client.req(HttpMethod.Get, "/boards?limit=abc", tok).obj.arr("items").size)
            assertEquals(4, client.req(HttpMethod.Get, "/boards?limit=999", tok).obj.arr("items").size)

            val board = createBoard(client, tok, jsonBody("name" to "Edge Board", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane1 = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane 1")).obj.str("id")
            val lane2 = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane 2")).obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$lane1/cards", tok, jsonBody("title" to "Card"))
            val cardId = card.obj.obj("card").str("id")

            // Multibyte description limit.
            assertError(
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("description_md" to "é".repeat(10_001))),
                HttpStatusCode.BadRequest, "validation_error", "description exceeds maximum length",
            )

            // Neighbor/rank error parity.
            assertError(
                client.req(HttpMethod.Post, "/lanes/$lane1/reorder", tok, jsonBody("before_id" to "not-a-uuid")),
                HttpStatusCode.BadRequest, "invalid_rank_order", "invalid neighbor UUID",
            )
            assertError(
                client.req(HttpMethod.Post, "/lanes/$lane1/reorder", tok, jsonBody("before_id" to UuidV7.generate())),
                HttpStatusCode.NotFound, "invalid_rank_order", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Post, "/lanes/$lane1/reorder", tok, jsonBody("before_id" to lane2, "after_id" to lane1)),
                HttpStatusCode.BadRequest, "invalid_rank_order", "lower bound must be strictly less than upper bound",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/move", tok, jsonBody()),
                HttpStatusCode.BadRequest, "bad_request", "missing or invalid target_lane_id",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/move", tok, ""),
                HttpStatusCode.BadRequest, "bad_request", "missing or invalid target_lane_id",
            )

            // Snooze empty body route-specific missing-field message.
            assertError(
                client.req(HttpMethod.Post, "/reminders/not-a-uuid/snooze", tok, ""),
                HttpStatusCode.BadRequest, "bad_request", "missing snoozed_until",
            )

            // Optional lane-delete body: absent body behaves as default delete_cards;
            // non-empty non-JSON bodies return 415 and malformed JSON with application/json fails safely.
            val optLane1 = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Opt1")).obj.str("id")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/lanes/$optLane1", tok).status)
            val optLane2 = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Opt2")).obj.str("id")
            assertError(
                client.req(HttpMethod.Delete, "/lanes/$optLane2", tok, """{"mode":"""),
                HttpStatusCode.BadRequest, "bad_request", "invalid JSON body",
            )
            val optLane3 = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Opt3")).obj.str("id")
            assertError(
                client.req(
                    HttpMethod.Delete, "/lanes/$optLane3", tok,
                    jsonBody("mode" to "typo_mode"),
                    headers = mapOf(HttpHeaders.ContentType to "text/plain"),
                ),
                HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", "Content-Type must be application/json",
            )
            val afterOptional = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(4, afterOptional.obj.arr("lanes").size)
            assertTrue(afterOptional.obj.arr("lanes").any { it.jsonObject.str("id") == optLane2 })
            assertTrue(afterOptional.obj.arr("lanes").any { it.jsonObject.str("id") == optLane3 })
        }
    }

    @Test
    fun idempotencyClientIdsConflictAndTenantIsolation() {
        val user = uniqueUser("idem")
        val other = uniqueUser("other")
        val tok = token(user)
        val otherTok = token(other)
        withApp {
            val boardId = UuidV7.generate()
            val b1 = client.req(HttpMethod.Post, "/boards", tok, jsonBody("id" to boardId, "name" to "Idem", "template" to "classic_kanban"))
            assertEquals(HttpStatusCode.Created, b1.status, b1.body)
            val b2 = client.req(HttpMethod.Post, "/boards", tok, jsonBody("id" to boardId, "name" to "Idem", "template" to "classic_kanban"))
            assertEquals(HttpStatusCode.OK, b2.status, b2.body)
            assertEquals(boardId, b1.obj.obj("board").str("id"))
            assertEquals(boardId, b2.obj.obj("board").str("id"))
            assertEquals(3, b2.obj.arr("lanes").size)
            assertError(
                client.req(HttpMethod.Post, "/boards", otherTok, jsonBody("id" to boardId, "name" to "Steal")),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("id" to "not-a-uuid", "name" to "Bad")),
                HttpStatusCode.BadRequest, "bad_request", "invalid client id or Idempotency-Key",
            )

            val laneId = b1.obj.arr("lanes")[0].jsonObject.str("id")
            val cardId = UuidV7.generate()
            val c1 = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("id" to cardId, "title" to "Once"))
            assertEquals(HttpStatusCode.Created, c1.status, c1.body)
            val c2 = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("id" to cardId, "title" to "Once"))
            assertEquals(HttpStatusCode.OK, c2.status, c2.body)
            assertEquals(cardId, c1.obj.obj("card").str("id"))
            assertEquals(cardId, c2.obj.obj("card").str("id"))

            val reminderId = UuidV7.generate()
            val r1 = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("id" to reminderId, "trigger_at" to "2026-12-28T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.Created, r1.status, r1.body)
            val r2 = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("id" to reminderId, "trigger_at" to "2026-12-28T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.OK, r2.status, r2.body)
            assertEquals(reminderId, r1.obj.str("id"))

            // Header-based idempotency key.
            val headerId = UuidV7.generate()
            val h1 = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", tok,
                jsonBody("name" to "header-tag", "color" to "#111111"),
                headers = mapOf("Idempotency-Key" to headerId),
            )
            assertEquals(HttpStatusCode.Created, h1.status, h1.body)
            assertEquals(headerId, h1.obj.str("id"))

            val checklistId = UuidV7.generate()
            val cl = client.req(
                HttpMethod.Post, "/cards/$cardId/checklists", tok,
                jsonBody("id" to checklistId, "text" to "Step"),
            )
            assertEquals(HttpStatusCode.Created, cl.status, cl.body)

            // Other user's own board/lane/card for owner-conflict checks.
            val otherBoard = client.req(HttpMethod.Post, "/boards", otherTok, jsonBody("name" to "Other", "template" to "blank"))
            val otherBoardId = otherBoard.obj.obj("board").str("id")
            val otherLaneId = client.req(HttpMethod.Post, "/boards/$otherBoardId/lanes", otherTok, jsonBody("name" to "Other Lane")).obj.str("id")
            val otherCardId = client.req(HttpMethod.Post, "/lanes/$otherLaneId/cards", otherTok, jsonBody("title" to "Other Card")).obj.obj("card").str("id")

            // Owner conflicts for every create route.
            assertError(
                client.req(HttpMethod.Post, "/boards/$otherBoardId/lanes", otherTok, jsonBody("id" to laneId, "name" to "Steal")),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(HttpMethod.Post, "/lanes/$otherLaneId/cards", otherTok, jsonBody("id" to cardId, "title" to "Steal")),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$otherCardId/checklists", otherTok, jsonBody("id" to checklistId, "text" to "Steal")),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$otherBoardId/tags", otherTok,
                    jsonBody("id" to headerId, "name" to "steal-tag", "color" to "#222222"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$otherCardId/reminders", otherTok,
                    jsonBody("id" to reminderId, "trigger_at" to "2026-12-28T09:00:00Z"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", otherTok,
                    jsonBody("name" to "Header Steal"),
                    headers = mapOf("Idempotency-Key" to boardId),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            // Cross-tenant operations return 404 resource not found.
            assertError(client.req(HttpMethod.Patch, "/lanes/$laneId", otherTok, jsonBody("name" to "X")), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/lanes/$laneId/reorder", otherTok, jsonBody("before_id" to laneId)), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Delete, "/lanes/$laneId", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/lanes/$laneId/restore", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Patch, "/cards/$cardId", otherTok, jsonBody("title" to "X")), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/cards/$cardId/move", otherTok, jsonBody("target_lane_id" to laneId)), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Delete, "/cards/$cardId", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/cards/$cardId/restore", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Patch, "/checklists/$checklistId", otherTok, jsonBody("text" to "X")), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/checklists/$checklistId/reorder", otherTok, jsonBody()), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Delete, "/checklists/$checklistId", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Patch, "/tags/$headerId", otherTok, jsonBody("name" to "X")), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Delete, "/tags/$headerId", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Get, "/cards/$cardId/reminders", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/reminders/$reminderId/snooze", otherTok, jsonBody("snoozed_until" to "2026-12-28T10:00:00Z")), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Post, "/reminders/$reminderId/fire", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Delete, "/reminders/$reminderId", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")
            assertError(client.req(HttpMethod.Get, "/boards/$boardId/tags", otherTok), HttpStatusCode.NotFound, "not_found", "resource not found")

            // Contract parity: archived list for another user's board returns 200 with an empty page.
            val archivedOther = client.req(HttpMethod.Get, "/boards/$boardId/archived", otherTok)
            assertEquals(HttpStatusCode.OK, archivedOther.status, archivedOther.body)
            assertEquals(0, archivedOther.obj.arr("items").size)
            assertEquals(0, client.req(HttpMethod.Get, "/reminders", otherTok).arr.size)
        }
    }

    @Test
    fun tenantJoinPredicatesRejectCrossTenantParentChildRows() {
        val owner = uniqueUser("join_owner")
        val intruder = uniqueUser("join_intruder")
        val ownerTok = token(owner)
        val intruderTok = token(intruder)
        withApp {
            val created = createBoard(
                client, ownerTok,
                jsonBody("name" to "Join Board", "template" to "classic_kanban"),
            )
            val boardId = created.obj.obj("board").str("id")
            val laneId = created.obj.arr("lanes")[0].jsonObject.str("id")
            val cardResp = client.req(HttpMethod.Post, "/lanes/$laneId/cards", ownerTok, jsonBody("title" to "Join Card"))
            assertEquals(HttpStatusCode.Created, cardResp.status, cardResp.body)
            val cardId = cardResp.obj.obj("card").str("id")
            val checklistResp = client.req(HttpMethod.Post, "/cards/$cardId/checklists", ownerTok, jsonBody("text" to "Join checklist"))
            assertEquals(HttpStatusCode.Created, checklistResp.status, checklistResp.body)
            val checklistId = checklistResp.obj.str("id")
            val reminderResp = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", ownerTok,
                jsonBody("trigger_at" to "2026-12-28T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.Created, reminderResp.status, reminderResp.body)
            val reminderId = reminderResp.obj.str("id")
            val tagResp = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", ownerTok,
                jsonBody("name" to "join-tag", "color" to "#112233"),
            )
            assertEquals(HttpStatusCode.Created, tagResp.status, tagResp.body)
            val tagId = tagResp.obj.str("id")
            val tagged = client.req(
                HttpMethod.Patch, "/cards/$cardId", ownerTok,
                jsonBody("tag_ids" to JsonArray(listOf(JsonPrimitive(tagId)))),
            )
            assertEquals(HttpStatusCode.OK, tagged.status, tagged.body)

            // Simulate inconsistent legacy/corrupt rows where children claim another tenant while parents stay owned by owner.
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE checklist_items SET user_id = ? WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, intruder)
                    ps.setString(2, checklistId)
                    ps.executeUpdate()
                }
                conn.prepareStatement("UPDATE reminders SET user_id = ? WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, intruder)
                    ps.setString(2, reminderId)
                    ps.executeUpdate()
                }
                conn.prepareStatement("UPDATE tags SET user_id = ? WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, intruder)
                    ps.setString(2, tagId)
                    ps.executeUpdate()
                }
            }

            // Checklist/reminder joins must not traverse the owner's parent card for the mismatched tenant.
            assertError(
                client.req(HttpMethod.Patch, "/checklists/$checklistId", intruderTok, jsonBody("text" to "Hijack")),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Post, "/checklists/$checklistId/reorder", intruderTok, jsonBody()),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Delete, "/checklists/$checklistId", intruderTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/reminders/$reminderId/snooze", intruderTok,
                    jsonBody("snoozed_until" to "2026-12-28T10:00:00Z"),
                ),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/$reminderId/fire", intruderTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/$reminderId/dismiss", intruderTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Delete, "/reminders/$reminderId", intruderTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertEquals(0, client.req(HttpMethod.Get, "/reminders", intruderTok).arr.size)

            // Tag joins must omit the cross-tenant tag from card and board detail payloads.
            val cardView = client.req(HttpMethod.Get, "/cards/$cardId", ownerTok)
            assertEquals(HttpStatusCode.OK, cardView.status, cardView.body)
            assertTrue(cardView.obj.arr("tag_ids").isEmpty())
            val boardView = client.req(HttpMethod.Get, "/boards/$boardId", ownerTok)
            assertEquals(HttpStatusCode.OK, boardView.status, boardView.body)
            val detailCard = boardView.obj.arr("cards").map { it.jsonObject }
                .single { it.obj("card").str("id") == cardId }
            assertTrue(detailCard.arr("tag_ids").isEmpty())
            val changes = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=0", ownerTok)
            assertEquals(HttpStatusCode.OK, changes.status, changes.body)
            assertFalse(changes.body.contains(tagId), "delta changes leaked cross-tenant tag: ${changes.body}")

            // Normal cross-tenant attach attempts still return 404.
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/checklists", intruderTok, jsonBody("text" to "Nope")),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/reminders", intruderTok,
                    jsonBody("trigger_at" to "2026-12-28T09:00:00Z"),
                ),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
        }
    }

    @Test
    fun softDeletedIdsCannotBeReplayedByCreateRoutes() {
        val user = uniqueUser("deleted_id")
        val tok = token(user)
        withApp {
            val deletedBoardId = UuidV7.generate()
            val createdBoard = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("id" to deletedBoardId, "name" to "Deleted Board", "template" to "blank"),
            )
            assertEquals(HttpStatusCode.Created, createdBoard.status, createdBoard.body)
            val deletedLane = client.req(
                HttpMethod.Post, "/boards/$deletedBoardId/lanes", tok,
                jsonBody("id" to UuidV7.generate(), "name" to "Deleted Lane"),
            )
            assertEquals(HttpStatusCode.Created, deletedLane.status, deletedLane.body)
            val deletedLaneId = deletedLane.obj.str("id")
            val deletedCard = client.req(
                HttpMethod.Post, "/lanes/$deletedLaneId/cards", tok,
                jsonBody("id" to UuidV7.generate(), "title" to "Deleted Card"),
            )
            assertEquals(HttpStatusCode.Created, deletedCard.status, deletedCard.body)
            val deletedCardId = deletedCard.obj.obj("card").str("id")
            val deletedChecklist = client.req(
                HttpMethod.Post, "/cards/$deletedCardId/checklists", tok,
                jsonBody("id" to UuidV7.generate(), "text" to "Deleted Checklist"),
            )
            assertEquals(HttpStatusCode.Created, deletedChecklist.status, deletedChecklist.body)
            val deletedChecklistId = deletedChecklist.obj.str("id")
            val deletedTag = client.req(
                HttpMethod.Post, "/boards/$deletedBoardId/tags", tok,
                jsonBody("id" to UuidV7.generate(), "name" to "Deleted Tag", "color" to "#123456"),
            )
            assertEquals(HttpStatusCode.Created, deletedTag.status, deletedTag.body)
            val deletedTagId = deletedTag.obj.str("id")
            val deletedReminder = client.req(
                HttpMethod.Post, "/cards/$deletedCardId/reminders", tok,
                jsonBody("id" to UuidV7.generate(), "trigger_at" to "2030-01-01T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.Created, deletedReminder.status, deletedReminder.body)
            val deletedReminderId = deletedReminder.obj.str("id")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$deletedBoardId", tok).status)

            val activeBoard = createBoard(client, tok, jsonBody("name" to "Active Board", "template" to "blank"))
            val activeBoardId = activeBoard.obj.obj("board").str("id")
            val activeLaneId = client.req(
                HttpMethod.Post, "/boards/$activeBoardId/lanes", tok, jsonBody("name" to "Active Lane"),
            ).obj.str("id")
            val activeCardId = client.req(
                HttpMethod.Post, "/lanes/$activeLaneId/cards", tok, jsonBody("title" to "Active Card"),
            ).obj.obj("card").str("id")

            val conflict = "identifier already refers to a deleted resource"
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("id" to deletedBoardId, "name" to "Retry Board")),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$activeBoardId/lanes", tok,
                    jsonBody("id" to deletedLaneId, "name" to "Retry Lane"),
                ),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$activeBoardId/tags", tok,
                    jsonBody("id" to deletedTagId, "name" to "Retry Tag", "color" to "#112233"),
                ),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/lanes/$activeLaneId/cards", tok,
                    jsonBody("id" to deletedCardId, "title" to "Retry Card"),
                ),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$activeCardId/checklists", tok,
                    jsonBody("id" to deletedChecklistId, "text" to "Retry Checklist"),
                ),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$activeCardId/reminders", tok,
                    jsonBody("id" to deletedReminderId, "trigger_at" to "2030-01-02T09:00:00Z"),
                ),
                HttpStatusCode.Conflict, "conflict", conflict,
            )

            val focusSessionId = UuidV7.generate()
            val focusBody = jsonBody(
                "id" to focusSessionId,
                "started_at" to "2026-12-25T01:00:00Z",
                "ended_at" to "2026-12-25T01:25:00Z",
                "planned_seconds" to 1500,
                "focused_seconds" to 1500,
                "status" to "completed",
            )
            assertEquals(
                HttpStatusCode.Created,
                client.req(HttpMethod.Post, "/cards/$activeCardId/focus-sessions", tok, focusBody).status,
            )
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/focus-sessions/$focusSessionId", tok).status)
            assertError(
                client.req(HttpMethod.Post, "/cards/$activeCardId/focus-sessions", tok, focusBody),
                HttpStatusCode.Conflict, "conflict", conflict,
            )

            val duplicateCardId = UuidV7.generate()
            val duplicateBody = jsonBody("id" to duplicateCardId)
            assertEquals(
                HttpStatusCode.Created,
                client.req(HttpMethod.Post, "/cards/$activeCardId/duplicate", tok, duplicateBody).status,
            )
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$duplicateCardId", tok).status)
            assertError(
                client.req(HttpMethod.Post, "/cards/$activeCardId/duplicate", tok, duplicateBody),
                HttpStatusCode.Conflict, "conflict", conflict,
            )
        }
    }

    @Test
    fun remindersLifecycleRepeatAndTimestampNormalization() {
        val user = uniqueUser("rem")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Rem Board", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane"))
            val laneId = lane.obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Rem Card"))
            val cardId = card.obj.obj("card").str("id")

            val rem = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody(
                    "kind" to "bogus",
                    "trigger_at" to "2026-12-26T15:30:00+05:30",
                    "repeat_rule" to "bogus",
                    "tz_offset_minutes" to 2000,
                ),
            )
            assertEquals(HttpStatusCode.Created, rem.status, rem.body)
            assertEquals("custom", rem.obj.str("kind"))
            assertEquals("none", rem.obj.str("repeat_rule"))
            assertEquals(840, rem.obj.int("tz_offset_minutes"))
            assertEquals("2026-12-26T10:00:00Z", rem.obj.str("trigger_at"))
            assertEquals("Rem Card", rem.obj.str("card_title"))
            assertEquals(boardId, rem.obj.str("board_id"))
            val remId = rem.obj.str("id")

            val list = client.req(HttpMethod.Get, "/reminders", tok)
            assertEquals(HttpStatusCode.OK, list.status)
            assertEquals(1, list.arr.size)
            val cardList = client.req(HttpMethod.Get, "/cards/$cardId/reminders", tok)
            assertEquals(1, cardList.arr.size)

            val snoozed = client.req(
                HttpMethod.Post, "/reminders/$remId/snooze", tok,
                jsonBody("snoozed_until" to "2026-12-26T16:00:00+05:30"),
            )
            assertEquals(HttpStatusCode.OK, snoozed.status, snoozed.body)
            assertEquals("2026-12-26T10:30:00Z", snoozed.obj.str("snoozed_until"))
            assertTrue(snoozed.obj["fired_at"] is JsonNull)

            val fired = client.req(HttpMethod.Post, "/reminders/$remId/fire", tok)
            assertEquals(HttpStatusCode.OK, fired.status, fired.body)
            assertFalse(fired.obj["fired_at"] is JsonNull)

            val dismissed = client.req(HttpMethod.Post, "/reminders/$remId/dismiss", tok)
            assertEquals(HttpStatusCode.OK, dismissed.status, dismissed.body)
            assertFalse(dismissed.obj["dismissed_at"] is JsonNull)
            assertEquals(0, client.req(HttpMethod.Get, "/reminders", tok).arr.size)
            assertEquals(1, client.req(HttpMethod.Get, "/cards/$cardId/reminders", tok).arr.size)

            val deleted = client.req(HttpMethod.Delete, "/reminders/$remId", tok)
            assertEquals(HttpStatusCode.NoContent, deleted.status)
            assertEquals(0, client.req(HttpMethod.Get, "/cards/$cardId/reminders", tok).arr.size)

            // Repeating reminder: dismiss advances trigger_at and keeps it active (dismissed_at null).
            val repeating = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody(
                    "trigger_at" to "2026-12-26T02:00:00Z",
                    "repeat_rule" to "daily",
                    "tz_offset_minutes" to 420,
                ),
            )
            assertEquals(HttpStatusCode.Created, repeating.status, repeating.body)
            assertEquals("daily", repeating.obj.str("repeat_rule"))
            assertEquals(420, repeating.obj.int("tz_offset_minutes"))
            val repeatingId = repeating.obj.str("id")
            val advanced = client.req(HttpMethod.Post, "/reminders/$repeatingId/dismiss", tok)
            assertEquals(HttpStatusCode.OK, advanced.status, advanced.body)
            assertTrue(advanced.obj["dismissed_at"] is JsonNull)
            assertFalse(advanced.obj.str("trigger_at") == "2026-12-26T02:00:00Z")
            assertTrue(advanced.obj.str("trigger_at") > "2026-12-26T02:00:00Z")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/$repeatingId", tok).status)

            val yearly = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody(
                    "trigger_at" to "2028-02-29T09:00:00Z",
                    "repeat_rule" to "yearly",
                    "tz_offset_minutes" to 0,
                ),
            )
            assertEquals(HttpStatusCode.Created, yearly.status, yearly.body)
            assertEquals("yearly", yearly.obj.str("repeat_rule"))
            assertEquals(29, yearly.obj.int("repeat_anchor_day"))
            val yearlyId = yearly.obj.str("id")
            val yearlyAdvanced = client.req(HttpMethod.Post, "/reminders/$yearlyId/dismiss", tok)
            assertEquals(HttpStatusCode.OK, yearlyAdvanced.status, yearlyAdvanced.body)
            assertTrue(yearlyAdvanced.obj["dismissed_at"] is JsonNull)
            assertEquals("2029-02-28T09:00:00Z", yearlyAdvanced.obj.str("trigger_at"))
            dataSource.connection.use { c ->
                c.prepareStatement("UPDATE reminders SET trigger_at = '2031-02-28T09:00:00Z'::timestamptz WHERE id = ?::uuid").use { st ->
                    st.setString(1, yearlyId)
                    assertEquals(1, st.executeUpdate())
                }
            }
            val yearlyLeap = client.req(HttpMethod.Post, "/reminders/$yearlyId/dismiss", tok)
            assertEquals(HttpStatusCode.OK, yearlyLeap.status, yearlyLeap.body)
            assertEquals("2032-02-29T09:00:00Z", yearlyLeap.obj.str("trigger_at"))
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/$yearlyId", tok).status)

            // Legacy/direct SQL rows with subsecond trigger precision still advance on dismiss.
            val fractionalId = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("trigger_at" to "2090-01-01T09:00:00Z", "repeat_rule" to "daily", "tz_offset_minutes" to 0),
            ).obj.str("id")
            dataSource.connection.use { c ->
                c.prepareStatement("UPDATE reminders SET trigger_at = '2090-01-01T09:00:00.123456Z'::timestamptz WHERE id = ?::uuid").use { st ->
                    st.setString(1, fractionalId)
                    assertEquals(1, st.executeUpdate())
                }
            }
            val fractionalAdvanced = client.req(HttpMethod.Post, "/reminders/$fractionalId/dismiss", tok)
            assertEquals(HttpStatusCode.OK, fractionalAdvanced.status, fractionalAdvanced.body)
            assertTrue(fractionalAdvanced.obj["dismissed_at"] is JsonNull)
            assertEquals("2090-01-02T09:00:00Z", fractionalAdvanced.obj.str("trigger_at"))
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/$fractionalId", tok).status)

            val removedWeekdays = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("trigger_at" to "2035-01-01T09:00:00Z", "repeat_rule" to "weekdays"),
            )
            assertEquals(HttpStatusCode.Created, removedWeekdays.status, removedWeekdays.body)
            assertEquals("none", removedWeekdays.obj.str("repeat_rule"))
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/${removedWeekdays.obj.str("id")}", tok).status)

            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/reminders", tok, jsonBody("kind" to "custom")),
                HttpStatusCode.BadRequest, "bad_request", "missing trigger_at",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/reminders", tok, jsonBody("trigger_at" to "not-a-date")),
                HttpStatusCode.BadRequest, "invalid_timestamp", "timestamp must end with Z or ±HH:MM offset",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/not-a-uuid/snooze", tok, jsonBody("snoozed_until" to "2026-12-26T11:00:00Z")),
                HttpStatusCode.BadRequest, "bad_request", "invalid reminder id",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/$repeatingId/snooze", tok, jsonBody("snoozed_until" to "2026-12-26T11:00:00Z")),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/$repeatingId/snooze", tok, jsonBody("snoozed_until" to "x")),
                HttpStatusCode.BadRequest, "invalid_timestamp", "timestamp must end with Z or ±HH:MM offset",
            )
            assertError(
                client.req(HttpMethod.Post, "/reminders/$repeatingId/snooze", tok, jsonBody()),
                HttpStatusCode.BadRequest, "bad_request", "missing snoozed_until",
            )
        }
    }

    @Test
    fun transactionRollbackAndPostCommitEventsAndRestoreBoundary() {
        val user = uniqueUser("tx")
        val tok = token(user)
        val events = RecordingEvents()
        withApp(events) {
            val board = createBoard(client, tok, jsonBody("name" to "Tx Board", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane"))
            val laneId = lane.obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Tx Card"))
            val cardId = card.obj.obj("card").str("id")
            val tag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "Tx Tag", "color" to "#123456"))
            val tagId = tag.obj.str("id")
            val checklist = client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "Tx Check"))
            val checklistId = checklist.obj.str("id")
            val reminder = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("trigger_at" to "2026-12-28T09:00:00Z"),
            )
            val reminderId = reminder.obj.str("id")
            events.events.clear()

            // Card PATCH updates title before validating tag_ids; invalid tag must roll back the title and emit no event.
            assertError(
                client.req(
                    HttpMethod.Patch, "/cards/$cardId", tok,
                    jsonBody("title" to "Should Roll Back", "tag_ids" to JsonArray(listOf(JsonPrimitive("not-a-uuid")))),
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid tag UUID",
            )
            assertTrue(events.events.isEmpty())
            val detail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            val cardRow = detail.obj.arr("cards")[0].jsonObject.obj("card")
            assertEquals("Tx Card", cardRow.str("title"))

            val missingTag = UuidV7.generate()
            assertError(
                client.req(
                    HttpMethod.Patch, "/cards/$cardId", tok,
                    jsonBody("title" to "Should Roll Back", "tag_ids" to JsonArray(listOf(JsonPrimitive(missingTag)))),
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid tag for this board",
            )
            assertTrue(events.events.isEmpty())
            assertEquals(
                "Tx Card",
                client.req(HttpMethod.Get, "/boards/$boardId", tok).obj.arr("cards")[0].jsonObject.obj("card").str("title"),
            )

            // Additional failed mutations must roll back and emit no event.
            assertError(
                client.req(
                    HttpMethod.Delete, "/lanes/$laneId", tok,
                    jsonBody("mode" to "move_cards_to", "target_lane_id" to laneId),
                ),
                HttpStatusCode.BadRequest, "bad_request", "target lane must differ from deleted lane",
            )
            assertTrue(events.events.isEmpty())
            assertError(
                client.req(HttpMethod.Post, "/checklists/$checklistId/reorder", tok, jsonBody("before_id" to "not-a-uuid")),
                HttpStatusCode.BadRequest, "invalid_rank_order", "invalid neighbor UUID",
            )
            assertTrue(events.events.isEmpty())
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "Tx Tag", "color" to "#123456")),
                HttpStatusCode.Conflict, "conflict", "a record with the same unique value already exists",
            )
            assertTrue(events.events.isEmpty())
            assertEquals(1, client.req(HttpMethod.Get, "/boards/$boardId", tok).obj.arr("tags").size)

            // Successful mutation publishes exactly once after commit.
            val updated = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("title" to "Updated"))
            assertEquals(HttpStatusCode.OK, updated.status, updated.body)
            assertEquals(1, events.events.size)
            assertEquals(Triple(user, boardId, "card"), events.events[0])
            events.events.clear()

            // Restore boundary: children deleted before board.deleted_at stay deleted.
            val deletedCard = client.req(HttpMethod.Delete, "/cards/$cardId", tok)
            assertEquals(HttpStatusCode.NoContent, deletedCard.status)
            val deletedBoard = client.req(HttpMethod.Delete, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.NoContent, deletedBoard.status)
            dataSource.connection.use { conn ->
                val statements = listOf(
                    "UPDATE cards SET deleted_at = (SELECT deleted_at - INTERVAL '1 hour' FROM boards WHERE id = ?::uuid) WHERE board_id = ?::uuid AND deleted_at IS NOT NULL",
                    "UPDATE tags SET deleted_at = (SELECT deleted_at - INTERVAL '1 hour' FROM boards WHERE id = ?::uuid) WHERE board_id = ?::uuid AND deleted_at IS NOT NULL",
                    "UPDATE checklist_items SET deleted_at = (SELECT deleted_at - INTERVAL '1 hour' FROM boards WHERE id = ?::uuid) WHERE card_id = ?::uuid AND deleted_at IS NOT NULL",
                    "UPDATE reminders SET deleted_at = (SELECT deleted_at - INTERVAL '1 hour' FROM boards WHERE id = ?::uuid) WHERE card_id = ?::uuid AND deleted_at IS NOT NULL",
                )
                statements.forEachIndexed { index, sql ->
                    conn.prepareStatement(sql).use { ps ->
                        ps.setString(1, boardId)
                        ps.setString(2, if (index < 2) boardId else cardId)
                        ps.executeUpdate()
                    }
                }
            }
            val restored = client.req(HttpMethod.Post, "/boards/$boardId/restore", tok)
            assertEquals(HttpStatusCode.OK, restored.status, restored.body)
            val afterRestore = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, afterRestore.status)
            assertEquals(1, afterRestore.obj.arr("lanes").size)
            assertEquals(0, afterRestore.obj.arr("cards").size)
            assertEquals(0, afterRestore.obj.arr("tags").size)
            // Card restore works after its lane/board are active again, but older checklist/reminder stay deleted.
            val restoredCard = client.req(HttpMethod.Post, "/cards/$cardId/restore", tok)
            assertEquals(HttpStatusCode.OK, restoredCard.status, restoredCard.body)
            assertEquals(cardId, restoredCard.obj.str("id"))
            val detailAfterCardRestore = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            val restoredCardView = detailAfterCardRestore.obj.arr("cards")[0].jsonObject
            assertEquals(0, restoredCardView.arr("checklist_items").size)
            assertEquals(0, client.req(HttpMethod.Get, "/cards/$cardId/reminders", tok).arr.size)
            // Ensure previously created ids are still valid UUIDs.
            assertTrue(validUuid(tagId) && validUuid(checklistId) && validUuid(reminderId))
        }
    }

    @Test
    fun quotaLimitsReturn409AndIdempotentExistingIdsStillReturn200() {
        val user = uniqueUser("quota")
        val tok = token(user)
        withApp {
            // Seed 25 active boards -> next create returns quota_exceeded; existing client id retries 200.
            val existingBoardId = UuidV7.generate()
            val deletedBoardId = UuidV7.generate()
            val foreignBoardId = UuidV7.generate()
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO boards (id, user_id, name, template) VALUES (?::uuid, ?, 'Existing', 'blank')",
                ).use { ps ->
                    ps.setString(1, existingBoardId)
                    ps.setString(2, user)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO boards (id, user_id, name, template) " +
                        "SELECT gen_random_uuid(), ?, 'B' || i, 'blank' FROM generate_series(1, 24) i",
                ).use { ps ->
                    ps.setString(1, user)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO boards (id, user_id, name, template, deleted_at) VALUES (?::uuid, ?, 'Deleted', 'blank', NOW())",
                ).use { ps ->
                    ps.setString(1, deletedBoardId)
                    ps.setString(2, user)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO boards (id, user_id, name, template) VALUES (?::uuid, 'foreign_quota_owner', 'Foreign', 'blank')",
                ).use { ps ->
                    ps.setString(1, foreignBoardId)
                    ps.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "Over")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 25 active boards reached",
            )
            val retryBoard = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("id" to existingBoardId, "name" to "Retry", "template" to "blank"),
            )
            assertEquals(HttpStatusCode.OK, retryBoard.status, retryBoard.body)
            assertEquals(existingBoardId, retryBoard.obj.obj("board").str("id"))
            assertEquals(0, retryBoard.obj.arr("lanes").size)
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("id" to deletedBoardId, "name" to "Deleted Retry", "template" to "blank"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already refers to a deleted resource",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("id" to foreignBoardId, "name" to "Foreign Retry", "template" to "blank"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            // Fresh user for lane/card/checklist/tag quotas.
            val quotaUser = uniqueUser("quota2")
            val qTok = token(quotaUser)
            val board = createBoard(client, qTok, jsonBody("name" to "Quota Board", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", qTok, jsonBody("name" to "Lane"))
            val laneId = lane.obj.str("id")
            val deletedLaneId = UuidV7.generate()
            val foreignLaneId = UuidV7.generate()

            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO lanes (id, user_id, board_id, name, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'L' || i, 'L' || lpad(i::text, 3, '0') || '1' FROM generate_series(1, 29) i",
                ).use { ps ->
                    ps.setString(1, quotaUser)
                    ps.setString(2, boardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO lanes (id, user_id, board_id, name, position, deleted_at) VALUES (?::uuid, ?, ?::uuid, 'Deleted Lane', '~deleted', NOW())",
                ).use { ps ->
                    ps.setString(1, deletedLaneId)
                    ps.setString(2, quotaUser)
                    ps.setString(3, boardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO lanes (id, user_id, board_id, name, position) VALUES (?::uuid, 'foreign_quota_owner', ?::uuid, 'Foreign Lane', '~foreign')",
                ).use { ps ->
                    ps.setString(1, foreignLaneId)
                    ps.setString(2, boardId)
                    ps.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardId/lanes", qTok, jsonBody("name" to "Overflow")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 30 active lanes per board reached",
            )
            val retryLane = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", qTok,
                jsonBody("id" to laneId, "name" to "Retry"),
            )
            assertEquals(HttpStatusCode.OK, retryLane.status, retryLane.body)
            assertEquals(laneId, retryLane.obj.str("id"))
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$boardId/lanes", qTok,
                    jsonBody("id" to deletedLaneId, "name" to "Deleted Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already refers to a deleted resource",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$boardId/lanes", qTok,
                    jsonBody("id" to foreignLaneId, "name" to "Foreign Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            val deletedCardId = UuidV7.generate()
            val foreignCardId = UuidV7.generate()
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, 'C' || i, 'C' || lpad(i::text, 3, '0') || '1' " +
                        "FROM generate_series(1, 500) i",
                ).use { ps ->
                    ps.setString(1, quotaUser)
                    ps.setString(2, boardId)
                    ps.setString(3, laneId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, position, deleted_at) VALUES (?::uuid, ?, ?::uuid, ?::uuid, 'Deleted Card', '~deleted', NOW())",
                ).use { ps ->
                    ps.setString(1, deletedCardId)
                    ps.setString(2, quotaUser)
                    ps.setString(3, boardId)
                    ps.setString(4, laneId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, position) VALUES (?::uuid, 'foreign_quota_owner', ?::uuid, ?::uuid, 'Foreign Card', '~foreign')",
                ).use { ps ->
                    ps.setString(1, foreignCardId)
                    ps.setString(2, boardId)
                    ps.setString(3, laneId)
                    ps.executeUpdate()
                }
            }
            // Use one existing card for card-idempotent retry and checklist quota.
            val cardId = dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT id::text FROM cards WHERE lane_id = ?::uuid AND user_id = ? AND deleted_at IS NULL LIMIT 1").use { ps ->
                    ps.setString(1, laneId)
                    ps.setString(2, quotaUser)
                    ps.executeQuery().use { rs -> rs.next(); rs.getString(1) }
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/lanes/$laneId/cards", qTok, jsonBody("title" to "Overflow")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 500 active cards per board reached",
            )
            val retryCard = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", qTok,
                jsonBody("id" to cardId, "title" to "Retry"),
            )
            assertEquals(HttpStatusCode.OK, retryCard.status, retryCard.body)
            assertEquals(cardId, retryCard.obj.obj("card").str("id"))
            assertError(
                client.req(
                    HttpMethod.Post, "/lanes/$laneId/cards", qTok,
                    jsonBody("id" to deletedCardId, "title" to "Deleted Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already refers to a deleted resource",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/lanes/$laneId/cards", qTok,
                    jsonBody("id" to foreignCardId, "title" to "Foreign Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            val deletedChecklistId = UuidV7.generate()
            val foreignChecklistId = UuidV7.generate()
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO checklist_items (id, user_id, card_id, text, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'Item ' || i, 'I' || lpad(i::text, 3, '0') || '1' FROM generate_series(1, 100) i",
                ).use { ps ->
                    ps.setString(1, quotaUser)
                    ps.setString(2, cardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO checklist_items (id, user_id, card_id, text, position, deleted_at) VALUES (?::uuid, ?, ?::uuid, 'Deleted Item', '~deleted', NOW())",
                ).use { ps ->
                    ps.setString(1, deletedChecklistId)
                    ps.setString(2, quotaUser)
                    ps.setString(3, cardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO checklist_items (id, user_id, card_id, text, position) VALUES (?::uuid, 'foreign_quota_owner', ?::uuid, 'Foreign Item', '~foreign')",
                ).use { ps ->
                    ps.setString(1, foreignChecklistId)
                    ps.setString(2, cardId)
                    ps.executeUpdate()
                }
            }
            val existingChecklistId = dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT id::text FROM checklist_items WHERE card_id = ?::uuid AND user_id = ? AND deleted_at IS NULL LIMIT 1").use { ps ->
                    ps.setString(1, cardId)
                    ps.setString(2, quotaUser)
                    ps.executeQuery().use { rs -> rs.next(); rs.getString(1) }
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/checklists", qTok, jsonBody("text" to "Overflow")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 100 checklist items per card reached",
            )
            val retryChecklist = client.req(
                HttpMethod.Post, "/cards/$cardId/checklists", qTok,
                jsonBody("id" to existingChecklistId, "text" to "Retry"),
            )
            assertEquals(HttpStatusCode.OK, retryChecklist.status, retryChecklist.body)
            assertEquals(existingChecklistId, retryChecklist.obj.str("id"))
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/checklists", qTok,
                    jsonBody("id" to deletedChecklistId, "text" to "Deleted Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already refers to a deleted resource",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/checklists", qTok,
                    jsonBody("id" to foreignChecklistId, "text" to "Foreign Retry"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            val tagBoard = createBoard(client, qTok, jsonBody("name" to "Tag Board", "template" to "blank"))
            val tagBoardId = tagBoard.obj.obj("board").str("id")
            val deletedTagId = UuidV7.generate()
            val foreignTagId = UuidV7.generate()
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO tags (id, user_id, board_id, name, color) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'Tag ' || i, '#112233' FROM generate_series(1, 200) i",
                ).use { ps ->
                    ps.setString(1, quotaUser)
                    ps.setString(2, tagBoardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO tags (id, user_id, board_id, name, color, deleted_at) VALUES (?::uuid, ?, ?::uuid, 'Deleted Tag', '#445566', NOW())",
                ).use { ps ->
                    ps.setString(1, deletedTagId)
                    ps.setString(2, quotaUser)
                    ps.setString(3, tagBoardId)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO tags (id, user_id, board_id, name, color) VALUES (?::uuid, 'foreign_quota_owner', ?::uuid, 'Foreign Tag', '#778899')",
                ).use { ps ->
                    ps.setString(1, foreignTagId)
                    ps.setString(2, tagBoardId)
                    ps.executeUpdate()
                }
            }
            val existingTagId = dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT id::text FROM tags WHERE board_id = ?::uuid AND user_id = ? AND deleted_at IS NULL LIMIT 1").use { ps ->
                    ps.setString(1, tagBoardId)
                    ps.setString(2, quotaUser)
                    ps.executeQuery().use { rs -> rs.next(); rs.getString(1) }
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/boards/$tagBoardId/tags", qTok, jsonBody("name" to "Overflow", "color" to "#112233")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 200 active tags per board reached",
            )
            val retryTag = client.req(
                HttpMethod.Post, "/boards/$tagBoardId/tags", qTok,
                jsonBody("id" to existingTagId, "name" to "Retry", "color" to "#112233"),
            )
            assertEquals(HttpStatusCode.OK, retryTag.status, retryTag.body)
            assertEquals(existingTagId, retryTag.obj.str("id"))
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$tagBoardId/tags", qTok,
                    jsonBody("id" to deletedTagId, "name" to "Deleted Retry", "color" to "#112233"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already refers to a deleted resource",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards/$tagBoardId/tags", qTok,
                    jsonBody("id" to foreignTagId, "name" to "Foreign Retry", "color" to "#112233"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )
        }
    }

    @Test
    fun reminderAndFocusSessionQuotasAndRestoreEnforcement() {
        val remUser = uniqueUser("quota_rem")
        val remTok = token(remUser)
        val focusUser = uniqueUser("quota_focus")
        val focusTok = token(focusUser)
        withApp {
            // 1. Reminder per-card quota (50), per-user quota (1,000), idempotent replay, Trello import, and board restore.
            val board1 = createBoard(client, remTok, jsonBody("name" to "Rem Board 1", "template" to "blank"))
            val board1Id = board1.obj.obj("board").str("id")
            val lane1Id = client.req(HttpMethod.Post, "/boards/$board1Id/lanes", remTok, jsonBody("name" to "Todo")).obj.str("id")
            val card1Id = client.req(HttpMethod.Post, "/lanes/$lane1Id/cards", remTok, jsonBody("title" to "Card 1")).obj.obj("card").str("id")
            val card2Id = client.req(HttpMethod.Post, "/lanes/$lane1Id/cards", remTok, jsonBody("title" to "Card 2")).obj.obj("card").str("id")
            val bulkCardId = client.req(HttpMethod.Post, "/lanes/$lane1Id/cards", remTok, jsonBody("title" to "Bulk Card")).obj.obj("card").str("id")

            val existingCard1RemId = client.req(
                HttpMethod.Post, "/cards/$card1Id/reminders", remTok,
                jsonBody("trigger_at" to "2030-01-01T09:00:00Z"),
            ).obj.str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO reminders (id, user_id, card_id, kind, trigger_at) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'custom', '2030-01-02T09:00:00Z'::timestamptz " +
                        "FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, remUser)
                    ps.setString(2, card1Id)
                    ps.setInt(3, Limits.MAX_REMINDERS_PER_CARD - 1)
                    ps.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/cards/$card1Id/reminders", remTok, jsonBody("trigger_at" to "2030-01-03T09:00:00Z")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_REMINDERS_PER_CARD} reminders per card reached",
            )
            val replayCard1Rem = client.req(
                HttpMethod.Post, "/cards/$card1Id/reminders", remTok,
                jsonBody("id" to existingCard1RemId, "trigger_at" to "2030-01-01T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.OK, replayCard1Rem.status, replayCard1Rem.body)
            assertEquals(existingCard1RemId, replayCard1Rem.obj.str("id"))

            // Foreign-owned id must still return 409 conflict even when card1 is at quota.
            val otherUserBoardId = createBoard(client, focusTok, jsonBody("name" to "Other", "template" to "blank")).obj.obj("board").str("id")
            val otherUserLaneId = client.req(HttpMethod.Post, "/boards/$otherUserBoardId/lanes", focusTok, jsonBody("name" to "L")).obj.str("id")
            val otherUserCardId = client.req(HttpMethod.Post, "/lanes/$otherUserLaneId/cards", focusTok, jsonBody("title" to "C")).obj.obj("card").str("id")
            val foreignRemId = client.req(
                HttpMethod.Post, "/cards/$otherUserCardId/reminders", focusTok,
                jsonBody("trigger_at" to "2030-01-01T09:00:00Z"),
            ).obj.str("id")
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$card1Id/reminders", remTok,
                    jsonBody("id" to foreignRemId, "trigger_at" to "2030-01-01T09:00:00Z"),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            // Deleting one reminder frees a slot on card1.
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/$existingCard1RemId", remTok).status)
            assertEquals(
                HttpStatusCode.Created,
                client.req(HttpMethod.Post, "/cards/$card1Id/reminders", remTok, jsonBody("trigger_at" to "2030-01-03T09:00:00Z")).status,
            )

            // Reach per-user reminder quota (1,000) across cards while keeping card2 under per-card cap.
            val existingCard2RemId = client.req(
                HttpMethod.Post, "/cards/$card2Id/reminders", remTok,
                jsonBody("trigger_at" to "2030-01-04T09:00:00Z"),
            ).obj.str("id")
            val remainingForUser = Limits.MAX_REMINDERS_PER_USER - (Limits.MAX_REMINDERS_PER_CARD + 1)
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO reminders (id, user_id, card_id, kind, trigger_at) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'custom', '2030-01-05T09:00:00Z'::timestamptz " +
                        "FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, remUser)
                    ps.setString(2, bulkCardId)
                    ps.setInt(3, remainingForUser)
                    ps.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/cards/$card2Id/reminders", remTok, jsonBody("trigger_at" to "2030-01-06T09:00:00Z")),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_REMINDERS_PER_USER} reminders per user reached",
            )
            val replayCard2Rem = client.req(
                HttpMethod.Post, "/cards/$card2Id/reminders", remTok,
                jsonBody("id" to existingCard2RemId, "trigger_at" to "2030-01-04T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.OK, replayCard2Rem.status, replayCard2Rem.body)
            assertEquals(existingCard2RemId, replayCard2Rem.obj.str("id"))

            // Trello import with a due reminder respects per-user reminder quota without creating the board.
            val boardsBeforeImport = client.req(HttpMethod.Get, "/boards", remTok).obj.arr("items").size
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", remTok,
                    """{"name":"Rem Quota Trello","lists":[{"id":"l1","name":"Todo"}],"cards":[{"id":"c1","name":"Due","idList":"l1","due":"2030-02-01T10:00:00Z","dueReminder":10,"dueComplete":false}]}""",
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_REMINDERS_PER_USER} reminders per user reached",
            )
            assertEquals(boardsBeforeImport, client.req(HttpMethod.Get, "/boards", remTok).obj.arr("items").size)

            // Board restore enforces per-user reminder quota if active + restored reminders would exceed 1,000.
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/reminders/$existingCard2RemId", remTok).status)
            val restoreBoard = createBoard(client, remTok, jsonBody("name" to "Restore Rem Board", "template" to "blank"))
            val restoreBoardId = restoreBoard.obj.obj("board").str("id")
            val restoreLaneId = client.req(HttpMethod.Post, "/boards/$restoreBoardId/lanes", remTok, jsonBody("name" to "Todo")).obj.str("id")
            val restoreCardId = client.req(HttpMethod.Post, "/lanes/$restoreLaneId/cards", remTok, jsonBody("title" to "C")).obj.obj("card").str("id")
            assertEquals(
                HttpStatusCode.Created,
                client.req(HttpMethod.Post, "/cards/$restoreCardId/reminders", remTok, jsonBody("trigger_at" to "2030-01-07T09:00:00Z")).status,
            )
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$restoreBoardId", remTok).status)
            // Fill the freed slot while restoreBoard is deleted so total non-deleted reminders == 1,000 again.
            assertEquals(
                HttpStatusCode.Created,
                client.req(HttpMethod.Post, "/cards/$card2Id/reminders", remTok, jsonBody("trigger_at" to "2030-01-08T09:00:00Z")).status,
            )
            assertError(
                client.req(HttpMethod.Post, "/boards/$restoreBoardId/restore", remTok),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_REMINDERS_PER_USER} reminders per user reached",
            )

            // 2. Focus session per-card quota (500) and per-user quota (10,000).
            val focusBoardId = createBoard(client, focusTok, jsonBody("name" to "Focus Quota Board", "template" to "blank")).obj.obj("board").str("id")
            val focusLaneId = client.req(HttpMethod.Post, "/boards/$focusBoardId/lanes", focusTok, jsonBody("name" to "Work")).obj.str("id")
            val focusCard1Id = client.req(HttpMethod.Post, "/lanes/$focusLaneId/cards", focusTok, jsonBody("title" to "Focus 1")).obj.obj("card").str("id")
            val focusCard2Id = client.req(HttpMethod.Post, "/lanes/$focusLaneId/cards", focusTok, jsonBody("title" to "Focus 2")).obj.obj("card").str("id")
            val focusBulkCardId = client.req(HttpMethod.Post, "/lanes/$focusLaneId/cards", focusTok, jsonBody("title" to "Focus Bulk")).obj.obj("card").str("id")

            val existingSessionId = UuidV7.generate()
            val sessionPayload = jsonBody(
                "id" to existingSessionId,
                "started_at" to "2026-12-25T01:00:00Z",
                "ended_at" to "2026-12-25T01:25:00Z",
                "planned_seconds" to 1500,
                "focused_seconds" to 1500,
                "status" to "completed",
            )
            assertEquals(HttpStatusCode.Created, client.req(HttpMethod.Post, "/cards/$focusCard1Id/focus-sessions", focusTok, sessionPayload).status)
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO focus_sessions (id, user_id, board_id, card_id, started_at, ended_at, planned_seconds, focused_seconds, status) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, '2026-12-25T02:00:00Z'::timestamptz, '2026-12-25T02:25:00Z'::timestamptz, 1500, 1500, 'completed' " +
                        "FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, focusUser)
                    ps.setString(2, focusBoardId)
                    ps.setString(3, focusCard1Id)
                    ps.setInt(4, Limits.MAX_FOCUS_SESSIONS_PER_CARD - 1)
                    ps.executeUpdate()
                }
            }
            val newSessionBody = jsonBody(
                "started_at" to "2026-12-25T03:00:00Z",
                "ended_at" to "2026-12-25T03:25:00Z",
                "planned_seconds" to 1500,
                "focused_seconds" to 1500,
                "status" to "completed",
            )
            assertError(
                client.req(HttpMethod.Post, "/cards/$focusCard1Id/focus-sessions", focusTok, newSessionBody),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_FOCUS_SESSIONS_PER_CARD} focus sessions per card reached",
            )
            val replayFocus1 = client.req(HttpMethod.Post, "/cards/$focusCard1Id/focus-sessions", focusTok, sessionPayload)
            assertEquals(HttpStatusCode.OK, replayFocus1.status, replayFocus1.body)
            assertEquals(existingSessionId, replayFocus1.obj.str("id"))
            // Foreign-owned session id still returns 409 conflict when focusCard1 is at quota.
            val foreignSessionId = UuidV7.generate()
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post, "/cards/$card1Id/focus-sessions", remTok,
                    jsonBody(
                        "id" to foreignSessionId,
                        "started_at" to "2026-12-25T01:00:00Z",
                        "ended_at" to "2026-12-25T01:25:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 1500,
                        "status" to "completed",
                    ),
                ).status,
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$focusCard1Id/focus-sessions", focusTok,
                    jsonBody(
                        "id" to foreignSessionId,
                        "started_at" to "2026-12-25T01:00:00Z",
                        "ended_at" to "2026-12-25T01:25:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 1500,
                        "status" to "completed",
                    ),
                ),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            // Deleting one focus session frees the per-card slot.
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/focus-sessions/$existingSessionId", focusTok).status)
            assertEquals(HttpStatusCode.Created, client.req(HttpMethod.Post, "/cards/$focusCard1Id/focus-sessions", focusTok, newSessionBody).status)

            // Reach per-user focus session quota (10,000) across cards while keeping focusCard2 under per-card cap.
            val existingCard2SessionId = UuidV7.generate()
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post, "/cards/$focusCard2Id/focus-sessions", focusTok,
                    jsonBody(
                        "id" to existingCard2SessionId,
                        "started_at" to "2026-12-25T04:00:00Z",
                        "ended_at" to "2026-12-25T04:25:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 1500,
                        "status" to "completed",
                    ),
                ).status,
            )
            val remainingFocusForUser = Limits.MAX_FOCUS_SESSIONS_PER_USER - (Limits.MAX_FOCUS_SESSIONS_PER_CARD + 1)
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO focus_sessions (id, user_id, board_id, card_id, started_at, ended_at, planned_seconds, focused_seconds, status) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, '2026-12-25T05:00:00Z'::timestamptz, '2026-12-25T05:25:00Z'::timestamptz, 1500, 1500, 'completed' " +
                        "FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, focusUser)
                    ps.setString(2, focusBoardId)
                    ps.setString(3, focusBulkCardId)
                    ps.setInt(4, remainingFocusForUser)
                    ps.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Post, "/cards/$focusCard2Id/focus-sessions", focusTok, newSessionBody),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of ${Limits.MAX_FOCUS_SESSIONS_PER_USER} focus sessions per user reached",
            )
            val replayFocus2 = client.req(
                HttpMethod.Post, "/cards/$focusCard2Id/focus-sessions", focusTok,
                jsonBody(
                    "id" to existingCard2SessionId,
                    "started_at" to "2026-12-25T04:00:00Z",
                    "ended_at" to "2026-12-25T04:25:00Z",
                    "planned_seconds" to 1500,
                    "focused_seconds" to 1500,
                    "status" to "completed",
                ),
            )
            assertEquals(HttpStatusCode.OK, replayFocus2.status, replayFocus2.body)
            assertEquals(existingCard2SessionId, replayFocus2.obj.str("id"))
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/focus-sessions/$existingCard2SessionId", focusTok).status)
            assertEquals(HttpStatusCode.Created, client.req(HttpMethod.Post, "/cards/$focusCard2Id/focus-sessions", focusTok, newSessionBody).status)
        }
    }

    @Test
    fun trelloImportWrappedRawTruncationIdempotencyAndEvents() {
        val user = uniqueUser("trello")
        val otherUser = uniqueUser("trello_other")
        val tok = token(user)
        val otherTok = token(otherUser)
        val events = RecordingEvents()
        withApp(events) {
            fun jsonObject(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
                for ((key, value) in pairs) {
                    put(
                        key,
                        when (value) {
                            null -> JsonNull
                            is JsonElement -> value
                            is String -> JsonPrimitive(value)
                            is Number -> JsonPrimitive(value)
                            is Boolean -> JsonPrimitive(value)
                            else -> JsonPrimitive(value.toString())
                        },
                    )
                }
            }

            val labelBug = jsonObject("id" to "lab1", "name" to "Bug", "color" to "red_dark")
            val labelDup = jsonObject("id" to "lab2", "name" to "bug", "color" to "blue")
            val checklist = jsonObject(
                "id" to "cl1",
                "idCard" to "card1",
                "pos" to 1,
                "checkItems" to JsonArray(
                    listOf(
                        jsonObject("name" to "Step B", "state" to "complete", "pos" to 2),
                        jsonObject("name" to "Step A", "state" to "incomplete", "pos" to 1),
                        jsonObject("name" to "  ", "state" to "incomplete", "pos" to 3),
                    ),
                ),
            )
            val listTodo = jsonObject("id" to "list1", "name" to "Todo", "pos" to 1)
            val listDone = jsonObject("id" to "list3", "name" to "Done", "pos" to 3)
            val listClosed = jsonObject("id" to "list2", "name" to "Closed", "closed" to true, "pos" to 2)
            val cardImported = jsonObject(
                "id" to "card1",
                "name" to "Imported Card",
                "idList" to "list1",
                "desc" to "details",
                "pos" to 2,
                "due" to "2026-12-25T15:30:00+05:30",
                "dueReminder" to 10,
                "idLabels" to JsonArray(listOf(JsonPrimitive("lab1"), JsonPrimitive("lab2"), JsonPrimitive("unknown"))),
            )
            val cardArchived = jsonObject(
                "id" to "card2", "name" to "Archived Card", "idList" to "list1", "closed" to true, "pos" to 1,
            )
            val cardDone = jsonObject(
                "id" to "card3", "name" to "Done Card", "idList" to "list3", "pos" to 1,
                "due" to "2026-12-25T10:00:00Z", "dueReminder" to 10, "dueComplete" to false,
            )
            val cardComplete = jsonObject(
                "id" to "card4", "name" to "Complete Card", "idList" to "list1", "pos" to 3,
                "due" to "2026-12-25T10:00:00Z", "dueComplete" to true, "dueReminder" to 10,
            )
            val cardUnknownList = jsonObject("id" to "card5", "name" to "Unknown", "idList" to "missing", "pos" to 1)
            val trello = jsonObject(
                "name" to "Original Name",
                "labels" to JsonArray(listOf(labelBug, labelDup)),
                "lists" to JsonArray(listOf(listTodo, listDone, listClosed)),
                "cards" to JsonArray(listOf(cardImported, cardArchived, cardDone, cardComplete, cardUnknownList)),
                "checklists" to JsonArray(listOf(checklist)),
                "prefs" to jsonObject("background" to "blue"),
            )
            val boardId = UuidV7.generate()
            val wrapper = jsonBody(
                "id" to boardId,
                "trello_board" to trello,
                "name" to "Imported Board",
                "include_archived" to true,
            )
            val imported = client.req(HttpMethod.Post, "/import/trello", tok, wrapper)
            assertEquals(HttpStatusCode.Created, imported.status, imported.body)
            val board = imported.obj.obj("board")
            assertEquals(boardId, board.str("id"))
            assertEquals("Imported Board", board.str("name"))
            assertEquals("blank", board.str("template"))
            assertEquals("#3B82F6", board.str("theme_accent"))
            val lanes = imported.obj.arr("lanes").map { it.jsonObject }
            assertEquals(listOf("Todo", "Done"), lanes.map { it.str("name") })
            assertTrue(lanes[1].bool("is_done"))
            val tags = imported.obj.arr("tags").map { it.jsonObject }
            assertEquals(1, tags.size)
            assertEquals("Bug", tags[0].str("name"))
            assertEquals("#EF4444", tags[0].str("color"))
            val tagId = tags[0].str("id")
            val cards = imported.obj.arr("cards").map { it.jsonObject }
            assertEquals(3, cards.size)
            val importedCard = cards.single { it.obj("card").str("title") == "Imported Card" }
            val importedCardId = importedCard.obj("card").str("id")
            assertEquals("2026-12-25T10:00:00Z", importedCard.obj("card").str("due_at"))
            assertEquals(listOf(tagId), importedCard.arr("tag_ids").map { it.jsonPrimitive.content })
            val checklistItems = importedCard.arr("checklist_items").map { it.jsonObject }
            assertEquals(listOf("Step A", "Step B"), checklistItems.map { it.str("text") })
            assertEquals(listOf(false, true), checklistItems.map { it.bool("is_done") })
            assertEquals(0, cards.single { it.obj("card").str("title") == "Done Card" }.arr("checklist_items").size)
            assertEquals(0, cards.single { it.obj("card").str("title") == "Complete Card" }.arr("checklist_items").size)
            val summary = imported.obj.obj("import_summary")
            assertEquals(2, summary.int("lanes"))
            assertEquals(3, summary.int("cards"))
            assertEquals(1, summary.int("archived_cards"))
            assertEquals(1, summary.int("tags"))
            assertEquals(2, summary.int("checklist_items"))
            assertEquals(1, summary.int("reminders"))
            assertTrue(events.events.contains(Triple(user, boardId, "board")))
            assertTrue(events.events.contains(Triple(user, boardId, "reminder")))

            val detail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detail.status, detail.body)
            assertEquals(3, detail.obj.arr("cards").size)
            assertEquals(1, detail.obj.arr("tags").size)
            val archived = client.req(HttpMethod.Get, "/boards/$boardId/archived", tok)
            assertEquals(HttpStatusCode.OK, archived.status)
            assertEquals(1, archived.obj.arr("items").size)
            assertEquals("Archived Card", archived.obj.arr("items")[0].jsonObject.obj("card").str("title"))
            val reminders = client.req(HttpMethod.Get, "/cards/$importedCardId/reminders", tok)
            assertEquals(1, reminders.arr.size)
            assertEquals("2026-12-25T09:50:00Z", reminders.arr[0].jsonObject.str("trigger_at"))

            // Mutate the board after import so the retry must return its current data, not an import snapshot.
            val added = client.req(
                HttpMethod.Post, "/lanes/${lanes[0].str("id")}/cards", tok,
                jsonBody("title" to "Added Before Retry"),
            )
            assertEquals(HttpStatusCode.Created, added.status, added.body)
            val renamed = client.req(
                HttpMethod.Patch, "/boards/$boardId", tok,
                jsonBody("name" to "Imported Board Renamed"),
            )
            assertEquals(HttpStatusCode.OK, renamed.status, renamed.body)
            val detailBeforeRetry = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detailBeforeRetry.status, detailBeforeRetry.body)
            val eventCountBeforeRetry = events.events.size

            // Idempotent retry with same client board id returns 200 with existing board data, no event.
            val retried = client.req(HttpMethod.Post, "/import/trello", tok, wrapper)
            assertEquals(HttpStatusCode.OK, retried.status, retried.body)
            assertEquals(boardId, retried.obj.obj("board").str("id"))
            assertEquals("Imported Board Renamed", retried.obj.obj("board").str("name"))
            assertFalse(retried.obj.containsKey("import_summary"))
            val retriedLanes = retried.obj.arr("lanes").map { it.jsonObject }
            assertEquals(listOf("Todo", "Done"), retriedLanes.map { it.str("name") })
            assertTrue(retriedLanes[1].bool("is_done"))
            val retriedTags = retried.obj.arr("tags").map { it.jsonObject }
            assertEquals(listOf(tagId), retriedTags.map { it.str("id") })
            val retriedCards = retried.obj.arr("cards").map { it.jsonObject }
            assertEquals(4, retriedCards.size)
            assertTrue(retriedCards.any { it.obj("card").str("title") == "Added Before Retry" })
            val retriedImportedCard = retriedCards.single { it.obj("card").str("title") == "Imported Card" }
            assertEquals(listOf(tagId), retriedImportedCard.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(
                listOf("Step A", "Step B"),
                retriedImportedCard.arr("checklist_items").map { it.jsonObject.str("text") },
            )
            assertEquals(detailBeforeRetry.obj, retried.obj)
            assertEquals(eventCountBeforeRetry, events.events.size)
            assertError(
                client.req(HttpMethod.Post, "/import/trello", otherTok, wrapper),
                HttpStatusCode.Conflict, "conflict", "identifier already owned by another account",
            )

            // Raw root Trello export (no wrapper), background prefs and closed card default skip.
            val rawTrello = jsonObject(
                "id" to "5f1a2b3c4d5e6f7a8b9c0d1e",
                "name" to "Raw Board",
                "desc" to "Imported notes",
                "prefs" to jsonObject("background" to "purple"),
                "labels" to JsonArray(listOf(jsonObject("id" to "l1", "name" to "Label", "color" to "green_light"))),
                "lists" to JsonArray(listOf(jsonObject("id" to "raw-list", "name" to "Only", "pos" to 1))),
                "cards" to JsonArray(
                    listOf(
                        jsonObject("id" to "raw-c1", "name" to "Active", "idList" to "raw-list", "pos" to 1),
                        jsonObject("id" to "raw-c2", "name" to "Closed", "idList" to "raw-list", "closed" to true, "pos" to 2),
                    ),
                ),
            )
            val rawImported = client.req(HttpMethod.Post, "/import/trello", tok, rawTrello.toString())
            assertEquals(HttpStatusCode.Created, rawImported.status, rawImported.body)
            assertEquals("Raw Board", rawImported.obj.obj("board").str("name"))
            assertEquals("Imported notes", rawImported.obj.obj("board").str("description"))
            assertEquals("#A855F7", rawImported.obj.obj("board").str("theme_accent"))
            assertEquals(1, rawImported.obj.arr("lanes").size)
            assertEquals(1, rawImported.obj.arr("cards").size)
            assertEquals(0, rawImported.obj.obj("import_summary").int("archived_cards"))
            assertEquals("#22C55E", rawImported.obj.arr("tags")[0].jsonObject.str("color"))

            // Wrapper theme_accent, description, and background_preset overrides win over prefs.
            val overrideImported = client.req(
                HttpMethod.Post, "/import/trello", tok,
                jsonBody(
                    "trello_board" to rawTrello,
                    "name" to "Override",
                    "description" to "Custom override summary",
                    "theme_accent" to "#123456",
                    "background_preset" to "diagonal",
                ),
            )
            assertEquals(HttpStatusCode.Created, overrideImported.status, overrideImported.body)
            assertEquals("Override", overrideImported.obj.obj("board").str("name"))
            assertEquals("Custom override summary", overrideImported.obj.obj("board").str("description"))
            assertEquals("#123456", overrideImported.obj.obj("board").str("theme_accent"))
            assertEquals("diagonal", overrideImported.obj.obj("board").str("background_preset"))

            // UTF-8 byte-safe truncation across board/lane/card/checklist/description (4-byte and 3-byte chars).
            val utf8Trello = jsonObject(
                "name" to "😀".repeat(31),
                "lists" to JsonArray(listOf(jsonObject("id" to "u-l", "name" to "€".repeat(41), "pos" to 1))),
                "cards" to JsonArray(
                    listOf(
                        jsonObject(
                            "id" to "u-c", "name" to "😀".repeat(51), "idList" to "u-l", "pos" to 1,
                            "desc" to "😀".repeat(5_001),
                        ),
                    ),
                ),
                "checklists" to JsonArray(
                    listOf(
                        jsonObject(
                            "id" to "u-cl", "idCard" to "u-c", "pos" to 1,
                            "checkItems" to JsonArray(listOf(jsonObject("name" to "€".repeat(101), "pos" to 1))),
                        ),
                    ),
                ),
            )
            val utf8Imported = client.req(HttpMethod.Post, "/import/trello", tok, utf8Trello.toString())
            assertEquals(HttpStatusCode.Created, utf8Imported.status, utf8Imported.body)
            assertEquals("😀".repeat(30), utf8Imported.obj.obj("board").str("name"))
            assertEquals("€".repeat(40), utf8Imported.obj.arr("lanes")[0].jsonObject.str("name"))
            val utf8Card = utf8Imported.obj.arr("cards")[0].jsonObject
            assertEquals("😀".repeat(50), utf8Card.obj("card").str("title"))
            assertEquals("😀".repeat(5_000), utf8Card.obj("card").str("description_md"))
            assertEquals("€".repeat(100), utf8Card.arr("checklist_items")[0].jsonObject.str("text"))

            // Header Idempotency-Key path and retry response shape (no import_summary on retry).
            val headerBoardId = UuidV7.generate()
            val headerImport = client.req(
                HttpMethod.Post, "/import/trello", tok, rawTrello.toString(),
                headers = mapOf("Idempotency-Key" to headerBoardId),
            )
            assertEquals(HttpStatusCode.Created, headerImport.status, headerImport.body)
            assertEquals(headerBoardId, headerImport.obj.obj("board").str("id"))
            val headerDetail = client.req(HttpMethod.Get, "/boards/$headerBoardId", tok)
            assertEquals(HttpStatusCode.OK, headerDetail.status, headerDetail.body)
            val headerRetry = client.req(
                HttpMethod.Post, "/import/trello", tok, rawTrello.toString(),
                headers = mapOf("Idempotency-Key" to headerBoardId),
            )
            assertEquals(HttpStatusCode.OK, headerRetry.status, headerRetry.body)
            assertEquals(headerBoardId, headerRetry.obj.obj("board").str("id"))
            assertFalse(headerRetry.obj.containsKey("import_summary"))
            assertEquals(headerDetail.obj, headerRetry.obj)

            // Soft-deleted existing board keeps the legacy board-only retry shape.
            val deletedBoardId = UuidV7.generate()
            val deletedWrapper = jsonBody(
                "id" to deletedBoardId,
                "name" to "Deleted Import",
                "trello_board" to rawTrello,
            )
            val deletedImport = client.req(HttpMethod.Post, "/import/trello", tok, deletedWrapper)
            assertEquals(HttpStatusCode.Created, deletedImport.status, deletedImport.body)
            assertEquals(
                HttpStatusCode.NoContent,
                client.req(HttpMethod.Delete, "/boards/$deletedBoardId", tok).status,
            )
            val deletedRetry = client.req(HttpMethod.Post, "/import/trello", tok, deletedWrapper)
            assertEquals(HttpStatusCode.OK, deletedRetry.status, deletedRetry.body)
            assertEquals(deletedBoardId, deletedRetry.obj.obj("board").str("id"))
            assertFalse(deletedRetry.obj.containsKey("import_summary"))
            assertEquals(0, deletedRetry.obj.arr("lanes").size)
            assertEquals(0, deletedRetry.obj.arr("cards").size)
            assertEquals(0, deletedRetry.obj.arr("tags").size)
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    jsonBody("id" to "", "trello_board" to rawTrello),
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid client id or Idempotency-Key",
            )
        }
    }

    @Test
    fun getCardReturnsFullCardViewAndEnforcesTenantAndDeletedRules() {
        val user = uniqueUser("card_get")
        val otherUser = uniqueUser("card_get_other")
        val tok = token(user)
        val otherTok = token(otherUser)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Card Get", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane"))
            val laneId = lane.obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Full Card"))
            val cardId = card.obj.obj("card").str("id")
            val tag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "urgent", "color" to "#112233"))
            val tagId = tag.obj.str("id")
            val checklist = client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "Step 1"))
            val checklistId = checklist.obj.str("id")
            val patched = client.req(
                HttpMethod.Patch, "/cards/$cardId", tok,
                jsonBody(
                    "description_md" to "details",
                    "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId))),
                ),
            )
            assertEquals(HttpStatusCode.OK, patched.status, patched.body)
            val archived = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to true))
            assertEquals(HttpStatusCode.OK, archived.status, archived.body)

            val fetched = client.req(HttpMethod.Get, "/cards/$cardId", tok)
            assertEquals(HttpStatusCode.OK, fetched.status, fetched.body)
            assertEquals(cardId, fetched.obj.obj("card").str("id"))
            assertTrue(fetched.obj.obj("card").bool("is_archived"))
            assertEquals(listOf(tagId), fetched.obj.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(listOf("Step 1"), fetched.obj.arr("checklist_items").map { it.jsonObject.str("text") })
            assertEquals(checklistId, fetched.obj.arr("checklist_items")[0].jsonObject.str("id"))

            assertError(
                client.req(HttpMethod.Get, "/cards/$cardId", otherTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Get, "/cards/not-a-uuid", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid card id",
            )
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$cardId", tok).status)
            assertError(
                client.req(HttpMethod.Get, "/cards/$cardId", tok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
        }
    }

    @Test
    fun restoreEndpointsEnforceActiveQuotas() {
        withApp {
            // Board restore quota: 24 active + deleted A + newly created B = 25 active; restoring A overflows.
            val boardUser = uniqueUser("restore_board")
            val boardTok = token(boardUser)
            val boardA = createBoard(client, boardTok, jsonBody("name" to "A", "template" to "blank"))
            val boardAId = boardA.obj.obj("board").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO boards (id, user_id, name, template) " +
                        "SELECT gen_random_uuid(), ?, 'Seed ' || i, 'blank' FROM generate_series(1, 24) i",
                ).use { ps ->
                    ps.setString(1, boardUser)
                    ps.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$boardAId", boardTok).status)
            val boardB = createBoard(client, boardTok, jsonBody("name" to "B", "template" to "blank"))
            assertEquals(HttpStatusCode.Created, boardB.status, boardB.body)
            assertError(
                client.req(HttpMethod.Post, "/boards/$boardAId/restore", boardTok),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 25 active boards reached",
            )

            // Lane restore quota.
            val laneUser = uniqueUser("restore_lane")
            val laneTok = token(laneUser)
            val laneBoard = createBoard(client, laneTok, jsonBody("name" to "Lanes", "template" to "blank"))
            val laneBoardId = laneBoard.obj.obj("board").str("id")
            val laneA = client.req(HttpMethod.Post, "/boards/$laneBoardId/lanes", laneTok, jsonBody("name" to "Lane A"))
            val laneAId = laneA.obj.str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO lanes (id, user_id, board_id, name, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'Seed ' || i, 'L' || lpad(i::text, 3, '0') || '1' " +
                        "FROM generate_series(1, 29) i",
                ).use { ps ->
                    ps.setString(1, laneUser)
                    ps.setString(2, laneBoardId)
                    ps.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/lanes/$laneAId", laneTok).status)
            val laneB = client.req(HttpMethod.Post, "/boards/$laneBoardId/lanes", laneTok, jsonBody("name" to "Lane B"))
            assertEquals(HttpStatusCode.Created, laneB.status, laneB.body)
            assertError(
                client.req(HttpMethod.Post, "/lanes/$laneAId/restore", laneTok),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 30 active lanes per board reached",
            )

            // Card restore quota.
            val cardUser = uniqueUser("restore_card")
            val cardTok = token(cardUser)
            val cardBoard = createBoard(client, cardTok, jsonBody("name" to "Cards", "template" to "blank"))
            val cardBoardId = cardBoard.obj.obj("board").str("id")
            val cardLane = client.req(HttpMethod.Post, "/boards/$cardBoardId/lanes", cardTok, jsonBody("name" to "Lane"))
            val cardLaneId = cardLane.obj.str("id")
            val cardA = client.req(HttpMethod.Post, "/lanes/$cardLaneId/cards", cardTok, jsonBody("title" to "Card A"))
            val cardAId = cardA.obj.obj("card").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, 'Seed ' || i, 'C' || lpad(i::text, 3, '0') || '1' " +
                        "FROM generate_series(1, 499) i",
                ).use { ps ->
                    ps.setString(1, cardUser)
                    ps.setString(2, cardBoardId)
                    ps.setString(3, cardLaneId)
                    ps.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$cardAId", cardTok).status)
            val cardB = client.req(HttpMethod.Post, "/lanes/$cardLaneId/cards", cardTok, jsonBody("title" to "Card B"))
            assertEquals(HttpStatusCode.Created, cardB.status, cardB.body)
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardAId/restore", cardTok),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 500 active cards per board reached",
            )
        }
    }

    @Test
    fun boardRestoreDoesNotResurrectChildrenDeletedEarlierInSameSecond() {
        val user = uniqueUser("same_sec")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Boundary", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane"))
            val laneId = lane.obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Deleted Earlier"))
            val cardId = card.obj.obj("card").str("id")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$cardId", tok).status)
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$boardId", tok).status)
            // Force the child timestamp to the truncated second of the board deletion (the old
            // second-precision boundary) while the board keeps its high-precision timestamp.
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "UPDATE cards SET deleted_at = date_trunc('second', (SELECT deleted_at FROM boards WHERE id = ?::uuid)) " +
                        "WHERE id = ?::uuid",
                ).use { ps ->
                    ps.setString(1, boardId)
                    ps.setString(2, cardId)
                    ps.executeUpdate()
                }
            }
            val restored = client.req(HttpMethod.Post, "/boards/$boardId/restore", tok)
            assertEquals(HttpStatusCode.OK, restored.status, restored.body)
            val detail = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, detail.status, detail.body)
            assertEquals(1, detail.obj.arr("lanes").size)
            assertEquals(0, detail.obj.arr("cards").size)
            assertError(
                client.req(HttpMethod.Get, "/cards/$cardId", tok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
        }
    }

    @Test
    fun trelloValidationQuotasRollbackAndNoEvents() {
        val user = uniqueUser("trello_bad")
        val tok = token(user)
        val events = RecordingEvents()
        withApp(events) {
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok, "{}",
                    headers = mapOf(HttpHeaders.ContentType to "text/plain"),
                ),
                HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", "Content-Type must be application/json",
            )
            assertError(
                client.req(HttpMethod.Post, "/import/trello", tok, ""),
                HttpStatusCode.BadRequest, "bad_request", "empty request body",
            )
            assertError(
                client.req(HttpMethod.Post, "/import/trello", tok, "[]"),
                HttpStatusCode.BadRequest, "bad_request", "invalid JSON object body",
            )
            assertError(
                client.req(HttpMethod.Post, "/import/trello", tok, """{"trello_board": "x"}"""),
                HttpStatusCode.BadRequest, "validation_error", "trello_board must be a JSON object",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"trello_board": {"name":"x","lists":[],"cards":[]}, "name": 123}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "name must be a string",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"trello_board": {"name":"x","lists":[],"cards":[]}, "theme_accent": 123}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "theme_accent must be a string",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"trello_board": {"name":"x","lists":[],"cards":[]}, "include_archived": "yes"}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "include_archived must be a boolean",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"trello_board": {"name":"x","lists":[],"cards":[]}, "theme_accent": "#€€"}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "color must contain valid hex digits",
            )
            assertError(
                client.req(HttpMethod.Post, "/import/trello", tok, """{"name":"x"}"""),
                HttpStatusCode.BadRequest, "validation_error",
                "Invalid Trello board export: expected 'name' string, 'lists' array, and 'cards' array",
            )
            assertError(
                client.req(HttpMethod.Post, "/import/trello", tok, """{"name":"""),
                HttpStatusCode.BadRequest, "bad_request", "invalid JSON object body",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"x","lists":[],"cards":[],"labels":"bad"}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "Invalid Trello export: 'labels' must be an array",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"x","lists":[{"id":"l1","name":"L"}],"cards":[{"id":"c1","name":"C","idList":"l1","due":"bad"}]}""",
                ),
                HttpStatusCode.BadRequest, "validation_error", "Invalid Trello export: card 'due' timestamp is invalid",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"x","lists":[{"id":"l1","name":"L"}],"cards":[{"id":"c1","name":"C","idList":"l1","due":"2026-12-25T10:00:00Z","dueReminder":"x"}]}""",
                ),
                HttpStatusCode.BadRequest, "validation_error",
                "Invalid Trello export: card 'dueReminder' must be an integer or null",
            )

            // Quota: 31 open lists -> 409 quota_exceeded; 201 labels -> 409 quota_exceeded.
            val manyLists = (1..31).joinToString(",") { """{"id":"l$it","name":"L$it"}""" }
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"Many Lists","lists":[$manyLists],"cards":[]}""",
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "Trello export exceeds maximum of 30 active lanes",
            )
            val manyLabels = (1..201).joinToString(",") { """{"id":"l$it","name":"Label$it","color":"red"}""" }
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"Many Labels","labels":[$manyLabels],"lists":[],"cards":[]}""",
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "Trello export exceeds maximum of 200 labels",
            )
            assertTrue(events.events.isEmpty())
            dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT COUNT(*) FROM boards WHERE user_id = ?").use { ps ->
                    ps.setString(1, user)
                    ps.executeQuery().use { rs -> rs.next(); assertEquals(0, rs.getInt(1)) }
                }
            }

            // Single transaction rollback: force a DB error on reminder insert after board/lane/tags/card/checklist inserted.
            val trigger = "test_fail_trello_reminder_${UuidV7.generate().replace("-", "").take(12)}"
            dataSource.connection.use { conn ->
                conn.createStatement().use { st ->
                    st.execute(
                        "CREATE OR REPLACE FUNCTION test_fail_reminder_insert() RETURNS trigger AS \$\$ " +
                            "BEGIN RAISE EXCEPTION 'forced rollback'; END; " +
                            "\$\$ LANGUAGE plpgsql",
                    )
                    st.execute(
                        "CREATE TRIGGER $trigger BEFORE INSERT ON reminders FOR EACH ROW EXECUTE FUNCTION test_fail_reminder_insert()",
                    )
                }
            }
            try {
                val rollbackImport = client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"Rollback Board","labels":[{"id":"l1","name":"Tag","color":"red"}],"lists":[{"id":"l1","name":"Lane"}],"cards":[{"id":"c1","name":"ROLLBACK","idList":"l1","due":"2026-12-25T10:00:00Z","dueReminder":10}],"checklists":[{"id":"cl1","idCard":"c1","checkItems":[{"name":"Step"}]}]}""",
                )
                assertEquals(HttpStatusCode.InternalServerError, rollbackImport.status, rollbackImport.body)
                assertEquals(
                    """{"error":{"code":"internal_error","message":"an internal error occurred"}}""",
                    rollbackImport.body,
                )
                assertTrue(events.events.isEmpty())
                dataSource.connection.use { conn ->
                    val tables = listOf("boards", "lanes", "cards", "tags", "checklist_items", "reminders")
                    for (table in tables) {
                        conn.prepareStatement("SELECT COUNT(*) FROM $table WHERE user_id = ?").use { ps ->
                            ps.setString(1, user)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                assertEquals(0, rs.getInt(1), "rolled-back rows left in $table")
                            }
                        }
                    }
                }
            } finally {
                dataSource.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.execute("DROP TRIGGER IF EXISTS $trigger ON reminders")
                        st.execute("DROP FUNCTION IF EXISTS test_fail_reminder_insert()")
                    }
                }
            }
        }
    }

    @Test
    fun trelloReminderFloatsOrderingChecklistCapAndImportQuotas() {
        val user = uniqueUser("trello_edges")
        val tok = token(user)
        val events = RecordingEvents()
        withApp(events) {
            fun obj(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
                for ((key, value) in pairs) {
                    put(
                        key,
                        when (value) {
                            null -> JsonNull
                            is JsonElement -> value
                            is String -> JsonPrimitive(value)
                            is Number -> JsonPrimitive(value)
                            is Boolean -> JsonPrimitive(value)
                            else -> JsonPrimitive(value.toString())
                        },
                    )
                }
            }

            val due = "2026-12-25T10:00:00Z"
            val dueEpoch = UtcTime.parseIsoOffsetToUtcEpochSecs(due)
            val lists = JsonArray(
                listOf(
                    obj("id" to "l2", "name" to "Second", "pos" to 1),
                    obj("id" to "l1", "name" to "First", "pos" to 1),
                    obj("id" to "l3", "name" to "Done", "pos" to 3),
                ),
            )
            val cards = JsonArray(
                listOf(
                    obj("id" to "cB", "name" to "B", "idList" to "l2", "pos" to 2),
                    obj("id" to "cA", "name" to "A", "idList" to "l2", "pos" to 1),
                    obj("id" to "cC", "name" to "C", "idList" to "l2", "pos" to 3),
                    obj("id" to "cD", "name" to "D", "idList" to "l2", "pos" to 1),
                    obj("id" to "c10", "name" to "R10", "idList" to "l1", "pos" to 1, "due" to due, "dueReminder" to 10.0),
                    obj("id" to "c1e3", "name" to "R1e3", "idList" to "l1", "pos" to 2, "due" to due, "dueReminder" to 1e3),
                    obj("id" to "cneg", "name" to "RNeg", "idList" to "l1", "pos" to 3, "due" to due, "dueReminder" to -2.0),
                    obj("id" to "c0", "name" to "R0", "idList" to "l1", "pos" to 4, "due" to due, "dueReminder" to 0),
                    obj("id" to "cbig", "name" to "RBig", "idList" to "l1", "pos" to 5, "due" to due, "dueReminder" to 525601),
                    obj("id" to "cmax", "name" to "RMax", "idList" to "l1", "pos" to 6, "due" to due, "dueReminder" to 525600),
                    obj("id" to "cdone", "name" to "RDone", "idList" to "l3", "pos" to 1, "due" to due, "dueReminder" to 10),
                ),
            )
            val boardId = UuidV7.generate()
            val imported = client.req(
                HttpMethod.Post, "/import/trello", tok,
                jsonBody(
                    "id" to boardId,
                    "trello_board" to obj("name" to "Edges", "lists" to lists, "cards" to cards),
                ),
            )
            assertEquals(HttpStatusCode.Created, imported.status, imported.body)
            val lanes = imported.obj.arr("lanes").map { it.jsonObject }
            assertEquals(listOf("Second", "First", "Done"), lanes.map { it.str("name") })
            assertTrue(lanes[2].bool("is_done"))
            val cardsOut = imported.obj.arr("cards").map { it.jsonObject }
            val secondLaneId = lanes[0].str("id")
            assertEquals(
                listOf("A", "D", "B", "C"),
                cardsOut.filter { it.obj("card").str("lane_id") == secondLaneId }.map { it.obj("card").str("title") },
            )
            assertEquals(4, imported.obj.obj("import_summary").int("reminders"))
            val cardIdsByTitle = cardsOut.associate { it.obj("card").str("title") to it.obj("card").str("id") }
            suspend fun reminderTrigger(title: String): String? {
                val resp = client.req(HttpMethod.Get, "/cards/${cardIdsByTitle.getValue(title)}/reminders", tok)
                assertEquals(HttpStatusCode.OK, resp.status, resp.body)
                return resp.arr.firstOrNull()?.jsonObject?.str("trigger_at")
            }
            assertEquals(UtcTime.formatUtcIsoEpoch(dueEpoch - 10 * 60), reminderTrigger("R10"))
            assertEquals(UtcTime.formatUtcIsoEpoch(dueEpoch - 1000 * 60), reminderTrigger("R1e3"))
            assertNull(reminderTrigger("RNeg"))
            assertEquals(UtcTime.formatUtcIsoEpoch(dueEpoch), reminderTrigger("R0"))
            assertNull(reminderTrigger("RBig"))
            assertEquals(UtcTime.formatUtcIsoEpoch(dueEpoch - 525600L * 60), reminderTrigger("RMax"))
            assertNull(reminderTrigger("RDone"))

            // Fractional dueReminder rejected.
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    jsonBody(
                        "trello_board" to obj(
                            "name" to "Fraction",
                            "lists" to JsonArray(listOf(obj("id" to "l", "name" to "L"))),
                            "cards" to JsonArray(listOf(obj("id" to "c", "name" to "C", "idList" to "l", "due" to due, "dueReminder" to 10.5))),
                        ),
                    ),
                ),
                HttpStatusCode.BadRequest, "validation_error",
                "Invalid Trello export: card 'dueReminder' must be an integer or null",
            )

            // Checklist ordering (checklist pos then item pos) and 100-item cap.
            val cl1Items = JsonArray((1..60).map { obj("name" to "A$it", "pos" to it) })
            val cl2Items = JsonArray((1..60).map { obj("name" to "B$it", "pos" to it) })
            val capImported = client.req(
                HttpMethod.Post, "/import/trello", tok,
                jsonBody(
                    "trello_board" to obj(
                        "name" to "Checklist Cap",
                        "lists" to JsonArray(listOf(obj("id" to "l", "name" to "L"))),
                        "cards" to JsonArray(listOf(obj("id" to "c", "name" to "C", "idList" to "l"))),
                        "checklists" to JsonArray(
                            listOf(
                                obj("id" to "cl2", "idCard" to "c", "pos" to 2, "checkItems" to cl2Items),
                                obj("id" to "cl1", "idCard" to "c", "pos" to 1, "checkItems" to cl1Items),
                            ),
                        ),
                    ),
                ),
            )
            assertEquals(HttpStatusCode.Created, capImported.status, capImported.body)
            val clItems = capImported.obj.arr("cards")[0].jsonObject.arr("checklist_items").map { it.jsonObject }
            assertEquals(100, clItems.size)
            assertEquals("A1", clItems.first().str("text"))
            assertEquals("A60", clItems[59].str("text"))
            assertEquals("B1", clItems[60].str("text"))
            assertEquals("B40", clItems[99].str("text"))
            assertEquals(100, capImported.obj.obj("import_summary").int("checklist_items"))

            // Raw array > 2000 quota.
            val tooManyLists = (1..2001).joinToString(",") { """{"id":"l$it","name":"L$it"}""" }
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"TooMany","lists":[$tooManyLists],"cards":[]}""",
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "Trello export exceeds maximum supported item count",
            )
            // 501 active cards quota.
            val tooManyCards = (1..501).joinToString(",") { """{"id":"c$it","name":"C$it","idList":"l"}""" }
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    """{"name":"TooManyCards","lists":[{"id":"l","name":"L"}],"cards":[$tooManyCards]}""",
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "Trello export exceeds maximum of 500 active cards",
            )

            // 25-board quota: existing board id retry returns 200 before quota, new id gets 409.
            val currentBoards = dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT COUNT(*) FROM boards WHERE user_id = ? AND deleted_at IS NULL").use { ps ->
                    ps.setString(1, user)
                    ps.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
                }
            }
            if (currentBoards < 25) {
                dataSource.connection.use { conn ->
                    conn.prepareStatement(
                        "INSERT INTO boards (id, user_id, name, template) " +
                            "SELECT gen_random_uuid(), ?, 'Seed' || i, 'blank' FROM generate_series(1, ?) i",
                    ).use { ps ->
                        ps.setString(1, user)
                        ps.setInt(2, 25 - currentBoards)
                        ps.executeUpdate()
                    }
                }
            }
            val retryAtQuota = client.req(
                HttpMethod.Post, "/import/trello", tok,
                jsonBody("id" to boardId, "trello_board" to obj("name" to "Edges", "lists" to lists, "cards" to cards)),
            )
            assertEquals(HttpStatusCode.OK, retryAtQuota.status, retryAtQuota.body)
            assertError(
                client.req(
                    HttpMethod.Post, "/import/trello", tok,
                    jsonBody("id" to UuidV7.generate(), "trello_board" to obj("name" to "OverQuota", "lists" to JsonArray(emptyList()), "cards" to JsonArray(emptyList()))),
                ),
                HttpStatusCode.Conflict, "quota_exceeded", "maximum of 25 active boards reached",
            )
        }
    }

    private class SseHttpReader(baseUrl: String, token: String) : AutoCloseable {
        val events = CopyOnWriteArrayList<String>()
        val eventNames = CopyOnWriteArrayList<String>()
        val connected = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val headers = AtomicReference<JavaHttpResponse<InputStream>?>()
        private val streamRef = AtomicReference<InputStream?>()
        private val thread: Thread = Thread {
            try {
                val request = JavaHttpRequest.newBuilder(URI.create("$baseUrl/events"))
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "text/event-stream")
                    .GET()
                    .build()
                val response = JavaHttpClient.newHttpClient().send(request, JavaHttpResponse.BodyHandlers.ofInputStream())
                headers.set(response)
                if (response.statusCode() != 200) return@Thread
                val input = response.body()
                streamRef.set(input)
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                    var currentEvent = ""
                    var line = reader.readLine()
                    while (line != null) {
                        if (line == ": connected") connected.countDown()
                        else if (line.startsWith("event: ")) currentEvent = line.substring(7)
                        else if (line.startsWith("data: ")) {
                            events.add(line.substring(6))
                            eventNames.add(currentEvent)
                            currentEvent = ""
                        }
                        line = reader.readLine()
                    }
                }
            } catch (_: Exception) {
            } finally {
                finished.countDown()
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            try {
                streamRef.get()?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun javaPost(baseUrl: String, path: String, token: String, body: String): JavaHttpResponse<String> {
        val request = JavaHttpRequest.newBuilder(URI.create("$baseUrl$path"))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .POST(JavaHttpRequest.BodyPublishers.ofString(body))
            .build()
        return JavaHttpClient.newHttpClient().send(request, JavaHttpResponse.BodyHandlers.ofString())
    }

    private fun javaPatch(baseUrl: String, path: String, token: String, body: String): JavaHttpResponse<String> {
        val request = JavaHttpRequest.newBuilder(URI.create("$baseUrl$path"))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .method("PATCH", JavaHttpRequest.BodyPublishers.ofString(body))
            .build()
        return JavaHttpClient.newHttpClient().send(request, JavaHttpResponse.BodyHandlers.ofString())
    }

    private fun javaDelete(baseUrl: String, path: String, token: String): JavaHttpResponse<String> {
        val request = JavaHttpRequest.newBuilder(URI.create("$baseUrl$path"))
            .header("Authorization", "Bearer $token")
            .DELETE()
            .build()
        return JavaHttpClient.newHttpClient().send(request, JavaHttpResponse.BodyHandlers.ofString())
    }

    private fun <T> withNettyServer(block: (base: String) -> T): T {
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
            module(config, dataSource, auth(), runDeletionOutboxWorker = false)
        }
        server.start(wait = false)
        val port = runBlocking { server.engine.resolvedConnectors().first().port }
        return try {
            block("http://127.0.0.1:$port")
        } finally {
            server.stop(gracePeriodMillis = 0, timeoutMillis = 5_000)
        }
    }

    private fun waitForDbLockWaiters(expected: Int, timeoutMillis: Long = 5_000L) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val waiters = dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "SELECT COUNT(*) FROM pg_stat_activity " +
                        "WHERE datname = current_database() AND wait_event_type = 'Lock'",
                ).use { ps ->
                    ps.executeQuery().use { rs ->
                        rs.next()
                        rs.getInt(1)
                    }
                }
            }
            if (waiters >= expected) return
            Thread.sleep(25L)
        }
        error("timed out waiting for $expected DB lock waiters")
    }

    private fun assertConcurrentQuotaBurst(
        base: String,
        paths: List<String>,
        token: String,
        bodies: List<String>,
        lockSql: String,
        lockParam: String,
        expectedQuotaMessage: String,
        expectedActiveLimit: Int,
        countActive: () -> Int,
    ) {
        val lockConn = dataSource.connection
        try {
            lockConn.autoCommit = false
            lockConn.prepareStatement(lockSql).use { ps ->
                ps.setString(1, lockParam)
                ps.executeQuery().use { rs -> assertTrue(rs.next(), "lock target row not found") }
            }
            val pool = Executors.newFixedThreadPool(bodies.size)
            try {
                val futures = paths.zip(bodies).map { (path, body) ->
                    pool.submit(Callable { javaPost(base, path, token, body) })
                }
                try {
                    waitForDbLockWaiters(bodies.size)
                    lockConn.rollback()
                    lockConn.autoCommit = true
                    val responses = futures.map { it.get(10, TimeUnit.SECONDS) }
                    assertEquals(
                        listOf(201, 409),
                        responses.map { it.statusCode() }.sorted(),
                        responses.joinToString(" | ") { "${it.statusCode()} ${it.body()}" },
                    )
                    val conflict = responses.single { it.statusCode() == 409 }
                    val error = VaboThamJson.parseToJsonElement(conflict.body()).jsonObject.obj("error")
                    assertEquals("quota_exceeded", error.str("code"))
                    assertEquals(expectedQuotaMessage, error.str("message"))
                    assertEquals(expectedActiveLimit, countActive())
                } finally {
                    futures.forEach { it.cancel(true) }
                }
            } finally {
                pool.shutdownNow()
                pool.awaitTermination(5, TimeUnit.SECONDS)
            }
        } finally {
            try {
                lockConn.rollback()
            } catch (_: Exception) {
            }
            try {
                lockConn.autoCommit = true
            } catch (_: Exception) {
            }
            lockConn.close()
        }
    }

    @Test
    fun concurrentTagCreatesRespectBoardQuota() {
        val user = uniqueUser("tag_quota_race")
        val tok = token(user)
        withNettyServer { base ->
            val boardResp = javaPost(base, "/boards", tok, jsonBody("name" to "Tag Quota Race", "template" to "blank"))
            assertEquals(201, boardResp.statusCode(), boardResp.body())
            val boardId = VaboThamJson.parseToJsonElement(boardResp.body()).jsonObject.obj("board").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO tags (id, user_id, board_id, name, color) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'SeedTag ' || i, '#112233' FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, user)
                    ps.setString(2, boardId)
                    ps.setInt(3, Limits.MAX_TAGS_PER_BOARD - 1)
                    ps.executeUpdate()
                }
            }
            assertConcurrentQuotaBurst(
                base = base,
                paths = listOf("/boards/$boardId/tags", "/boards/$boardId/tags"),
                token = tok,
                bodies = listOf(
                    jsonBody("id" to UuidV7.generate(), "name" to "Burst Tag A", "color" to "#112233"),
                    jsonBody("id" to UuidV7.generate(), "name" to "Burst Tag B", "color" to "#112233"),
                ),
                lockSql = "SELECT 1 FROM boards WHERE id = ?::uuid FOR UPDATE",
                lockParam = boardId,
                expectedQuotaMessage = "maximum of 200 active tags per board reached",
                expectedActiveLimit = Limits.MAX_TAGS_PER_BOARD,
                countActive = {
                    dataSource.connection.use { conn ->
                        conn.prepareStatement(
                            "SELECT COUNT(*) FROM tags WHERE board_id = ?::uuid AND user_id = ? AND deleted_at IS NULL",
                        ).use { ps ->
                            ps.setString(1, boardId)
                            ps.setString(2, user)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                        }
                    }
                },
            )
        }
    }

    @Test
    fun concurrentChecklistCreatesRespectCardQuota() {
        val user = uniqueUser("checklist_quota_race")
        val tok = token(user)
        withNettyServer { base ->
            val boardResp = javaPost(base, "/boards", tok, jsonBody("name" to "Checklist Quota Race", "template" to "blank"))
            assertEquals(201, boardResp.statusCode(), boardResp.body())
            val boardId = VaboThamJson.parseToJsonElement(boardResp.body()).jsonObject.obj("board").str("id")
            val laneResp = javaPost(base, "/boards/$boardId/lanes", tok, jsonBody("name" to "Todo"))
            assertEquals(201, laneResp.statusCode(), laneResp.body())
            val laneId = VaboThamJson.parseToJsonElement(laneResp.body()).jsonObject.str("id")
            val cardResp = javaPost(base, "/lanes/$laneId/cards", tok, jsonBody("title" to "Card"))
            assertEquals(201, cardResp.statusCode(), cardResp.body())
            val cardId = VaboThamJson.parseToJsonElement(cardResp.body()).jsonObject.obj("card").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO checklist_items (id, user_id, card_id, text, position) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'SeedItem ' || i, 'I' || lpad(i::text, 3, '0') || '1' " +
                        "FROM generate_series(1, ?) i",
                ).use { ps ->
                    ps.setString(1, user)
                    ps.setString(2, cardId)
                    ps.setInt(3, Limits.MAX_CHECKLISTS_PER_CARD - 1)
                    ps.executeUpdate()
                }
            }
            assertConcurrentQuotaBurst(
                base = base,
                paths = listOf(
                    "/cards/$cardId/checklists",
                    "/cards/${cardId.uppercase()}/checklists",
                ),
                token = tok,
                bodies = listOf(
                    jsonBody("id" to UuidV7.generate(), "text" to "Burst Item A"),
                    jsonBody("id" to UuidV7.generate(), "text" to "Burst Item B"),
                ),
                lockSql = "SELECT 1 FROM cards WHERE id = ?::uuid FOR UPDATE",
                lockParam = cardId,
                expectedQuotaMessage = "maximum of 100 checklist items per card reached",
                expectedActiveLimit = Limits.MAX_CHECKLISTS_PER_CARD,
                countActive = {
                    dataSource.connection.use { conn ->
                        conn.prepareStatement(
                            "SELECT COUNT(*) FROM checklist_items WHERE card_id = ?::uuid AND user_id = ? AND deleted_at IS NULL",
                        ).use { ps ->
                            ps.setString(1, cardId)
                            ps.setString(2, user)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                        }
                    }
                },
            )
        }
    }

    @Test
    fun checklistCreateDoesNotOutliveConcurrentCardDelete() {
        val user = uniqueUser("checklist_delete_race")
        val tok = token(user)
        withNettyServer { base ->
            val boardResp = javaPost(base, "/boards", tok, jsonBody("name" to "Checklist Delete Race", "template" to "blank"))
            assertEquals(201, boardResp.statusCode(), boardResp.body())
            val boardId = VaboThamJson.parseToJsonElement(boardResp.body()).jsonObject.obj("board").str("id")
            val laneResp = javaPost(base, "/boards/$boardId/lanes", tok, jsonBody("name" to "Todo"))
            assertEquals(201, laneResp.statusCode(), laneResp.body())
            val laneId = VaboThamJson.parseToJsonElement(laneResp.body()).jsonObject.str("id")
            val cardResp = javaPost(base, "/lanes/$laneId/cards", tok, jsonBody("title" to "Card"))
            assertEquals(201, cardResp.statusCode(), cardResp.body())
            val cardId = VaboThamJson.parseToJsonElement(cardResp.body()).jsonObject.obj("card").str("id")

            val lockConn = dataSource.connection
            try {
                lockConn.autoCommit = false
                lockConn.prepareStatement("SELECT 1 FROM boards WHERE id = ?::uuid FOR UPDATE").use { ps ->
                    ps.setString(1, boardId)
                    ps.executeQuery().use { rs -> assertTrue(rs.next(), "lock target board not found") }
                }
                val pool = Executors.newFixedThreadPool(2)
                try {
                    val futures = ArrayList<Future<JavaHttpResponse<String>>>()
                    try {
                        futures += pool.submit(Callable { javaDelete(base, "/cards/$cardId", tok) })
                        waitForDbLockWaiters(1)
                        futures += pool.submit(Callable {
                            javaPost(
                                base,
                                "/cards/$cardId/checklists",
                                tok,
                                jsonBody("id" to UuidV7.generate(), "text" to "Race item"),
                            )
                        })
                        waitForDbLockWaiters(2)
                        lockConn.rollback()
                        lockConn.autoCommit = true
                        val deleteResp = futures[0].get(10, TimeUnit.SECONDS)
                        val checklistResp = futures[1].get(10, TimeUnit.SECONDS)
                        assertTrue(
                            checklistResp.statusCode() == 201 || checklistResp.statusCode() == 404,
                            "unexpected checklist status ${checklistResp.statusCode()}: ${checklistResp.body()}",
                        )
                        assertEquals(204, deleteResp.statusCode(), deleteResp.body())
                        val activeItems = dataSource.connection.use { conn ->
                            conn.prepareStatement(
                                "SELECT COUNT(*) FROM checklist_items WHERE card_id = ?::uuid AND user_id = ? AND deleted_at IS NULL",
                            ).use { ps ->
                                ps.setString(1, cardId)
                                ps.setString(2, user)
                                ps.executeQuery().use { rs ->
                                    rs.next()
                                    rs.getInt(1)
                                }
                            }
                        }
                        assertEquals(0, activeItems)
                    } finally {
                        futures.forEach { it.cancel(true) }
                    }
                } finally {
                    pool.shutdownNow()
                    pool.awaitTermination(5, TimeUnit.SECONDS)
                }
            } finally {
                try {
                    lockConn.rollback()
                } catch (_: Exception) {
                }
                try {
                    lockConn.autoCommit = true
                } catch (_: Exception) {
                }
                lockConn.close()
            }
        }
    }

    @Test
    fun concurrentDuplicateReplayUsesIdempotent200InsteadOfUniqueConflict() {
        val user = uniqueUser("dup_race")
        val tok = token(user)
        withNettyServer { base ->
            val boardResp = javaPost(base, "/boards", tok, jsonBody("name" to "Duplicate Race", "template" to "blank"))
            assertEquals(201, boardResp.statusCode(), boardResp.body())
            val boardId = VaboThamJson.parseToJsonElement(boardResp.body()).jsonObject.obj("board").str("id")
            val laneResp = javaPost(base, "/boards/$boardId/lanes", tok, jsonBody("name" to "Todo"))
            assertEquals(201, laneResp.statusCode(), laneResp.body())
            val laneId = VaboThamJson.parseToJsonElement(laneResp.body()).jsonObject.str("id")
            val cardResp = javaPost(base, "/lanes/$laneId/cards", tok, jsonBody("title" to "Source"))
            assertEquals(201, cardResp.statusCode(), cardResp.body())
            val sourceCardId = VaboThamJson.parseToJsonElement(cardResp.body()).jsonObject.obj("card").str("id")
            val newCardId = UuidV7.generate()

            val lockConn = dataSource.connection
            try {
                lockConn.autoCommit = false
                lockConn.prepareStatement("SELECT 1 FROM boards WHERE id = ?::uuid FOR UPDATE").use { ps ->
                    ps.setString(1, boardId)
                    ps.executeQuery().use { rs -> assertTrue(rs.next(), "lock target board not found") }
                }
                val pool = Executors.newFixedThreadPool(2)
                try {
                    val futures = List(2) {
                        pool.submit(Callable {
                            javaPost(base, "/cards/$sourceCardId/duplicate", tok, jsonBody("id" to newCardId))
                        })
                    }
                    try {
                        waitForDbLockWaiters(2)
                        lockConn.rollback()
                        lockConn.autoCommit = true
                        val responses = futures.map { it.get(10, TimeUnit.SECONDS) }
                        assertEquals(
                            listOf(200, 201),
                            responses.map { it.statusCode() }.sorted(),
                            responses.joinToString(" | ") { "${it.statusCode()} ${it.body()}" },
                        )
                        responses.forEach { response ->
                            val card = VaboThamJson.parseToJsonElement(response.body()).jsonObject.obj("card")
                            assertEquals(newCardId, card.str("id"))
                        }
                        val duplicateCount = dataSource.connection.use { conn ->
                            conn.prepareStatement("SELECT COUNT(*) FROM cards WHERE id = ?::uuid AND user_id = ?").use { ps ->
                                ps.setString(1, newCardId)
                                ps.setString(2, user)
                                ps.executeQuery().use { rs ->
                                    rs.next()
                                    rs.getInt(1)
                                }
                            }
                        }
                        assertEquals(1, duplicateCount)
                    } finally {
                        futures.forEach { it.cancel(true) }
                    }
                } finally {
                    pool.shutdownNow()
                    pool.awaitTermination(5, TimeUnit.SECONDS)
                }
            } finally {
                try {
                    lockConn.rollback()
                } catch (_: Exception) {
                }
                try {
                    lockConn.autoCommit = true
                } catch (_: Exception) {
                }
                lockConn.close()
            }
        }
    }

    @Test
    fun duplicateReplayRechecksExistingRowAfterBoardLock() {
        val user = uniqueUser("dup_postlock")
        val tok = token(user)
        withNettyServer { base ->
            val board1Resp = javaPost(base, "/boards", tok, jsonBody("name" to "Source Board", "template" to "blank"))
            assertEquals(201, board1Resp.statusCode(), board1Resp.body())
            val board1Id = VaboThamJson.parseToJsonElement(board1Resp.body()).jsonObject.obj("board").str("id")
            val lane1Resp = javaPost(base, "/boards/$board1Id/lanes", tok, jsonBody("name" to "Todo"))
            assertEquals(201, lane1Resp.statusCode(), lane1Resp.body())
            val lane1Id = VaboThamJson.parseToJsonElement(lane1Resp.body()).jsonObject.str("id")
            val sourceResp = javaPost(base, "/lanes/$lane1Id/cards", tok, jsonBody("title" to "Source"))
            assertEquals(201, sourceResp.statusCode(), sourceResp.body())
            val sourceCardId = VaboThamJson.parseToJsonElement(sourceResp.body()).jsonObject.obj("card").str("id")

            val board2Resp = javaPost(base, "/boards", tok, jsonBody("name" to "Conflict Board", "template" to "blank"))
            assertEquals(201, board2Resp.statusCode(), board2Resp.body())
            val board2Id = VaboThamJson.parseToJsonElement(board2Resp.body()).jsonObject.obj("board").str("id")
            val lane2Resp = javaPost(base, "/boards/$board2Id/lanes", tok, jsonBody("name" to "Todo"))
            assertEquals(201, lane2Resp.statusCode(), lane2Resp.body())
            val lane2Id = VaboThamJson.parseToJsonElement(lane2Resp.body()).jsonObject.str("id")

            val newCardId = UuidV7.generate()
            val lockConn = dataSource.connection
            try {
                lockConn.autoCommit = false
                lockConn.prepareStatement("SELECT 1 FROM boards WHERE id = ?::uuid FOR UPDATE").use { ps ->
                    ps.setString(1, board1Id)
                    ps.executeQuery().use { rs -> assertTrue(rs.next(), "lock target board not found") }
                }
                val pool = Executors.newSingleThreadExecutor()
                val future = pool.submit(Callable {
                    javaPost(base, "/cards/$sourceCardId/duplicate", tok, jsonBody("id" to newCardId))
                })
                try {
                    waitForDbLockWaiters(1)
                    dataSource.connection.use { conn ->
                        conn.prepareStatement(
                            "INSERT INTO cards (id, user_id, board_id, lane_id, title, position) " +
                                "VALUES (?::uuid, ?, ?::uuid, ?::uuid, 'Direct conflict', 'z')",
                        ).use { ps ->
                            ps.setString(1, newCardId)
                            ps.setString(2, user)
                            ps.setString(3, board2Id)
                            ps.setString(4, lane2Id)
                            ps.executeUpdate()
                        }
                    }
                    lockConn.rollback()
                    lockConn.autoCommit = true
                    val response = future.get(10, TimeUnit.SECONDS)
                    assertEquals(200, response.statusCode(), response.body())
                    val card = VaboThamJson.parseToJsonElement(response.body()).jsonObject.obj("card")
                    assertEquals(newCardId, card.str("id"))
                    assertEquals("Direct conflict", card.str("title"))
                    val count = dataSource.connection.use { conn ->
                        conn.prepareStatement("SELECT COUNT(*) FROM cards WHERE id = ?::uuid").use { ps ->
                            ps.setString(1, newCardId)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                        }
                    }
                    assertEquals(1, count)
                } finally {
                    future.cancel(true)
                    pool.shutdownNow()
                    pool.awaitTermination(5, TimeUnit.SECONDS)
                }
            } finally {
                try {
                    lockConn.rollback()
                } catch (_: Exception) {
                }
                try {
                    lockConn.autoCommit = true
                } catch (_: Exception) {
                }
                lockConn.close()
            }
        }
    }

    @Test
    fun inFlightWriteDoesNotSurviveAccountDeletionTombstone() {
        val user = uniqueUser("lifecycle_race")
        val tok = token(user)
        withNettyServer { base ->
            val lockConn = dataSource.connection
            try {
                lockConn.autoCommit = false
                lockConn.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtext(?::text), hashtext(?::text))",
                ).use { ps ->
                    ps.setString(1, "account_lifecycle")
                    ps.setString(2, user)
                    ps.executeQuery().use { it.next() }
                }
                val pool = Executors.newSingleThreadExecutor()
                val future = pool.submit(Callable {
                    javaPost(base, "/boards", tok, jsonBody("name" to "Orphan board", "template" to "blank"))
                })
                try {
                    waitForDbLockWaiters(1)
                    dataSource.connection.use { conn ->
                        conn.prepareStatement(
                            """
                            INSERT INTO pending_account_deletions (user_id, clerk_deleted, clerk_deleted_at)
                            VALUES (?, TRUE, NOW())
                            ON CONFLICT (user_id) DO UPDATE
                                SET clerk_deleted = TRUE, clerk_deleted_at = NOW()
                            """.trimIndent(),
                        ).use { ps ->
                            ps.setString(1, user)
                            ps.executeUpdate()
                        }
                    }
                    lockConn.rollback()
                    lockConn.autoCommit = true
                    val response = future.get(10, TimeUnit.SECONDS)
                    assertEquals(401, response.statusCode(), response.body())
                    val error = VaboThamJson.parseToJsonElement(response.body()).jsonObject.obj("error")
                    assertEquals("unauthorized", error.str("code"))
                    val boardCount = dataSource.connection.use { conn ->
                        conn.prepareStatement("SELECT COUNT(*) FROM boards WHERE user_id = ?").use { ps ->
                            ps.setString(1, user)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                rs.getInt(1)
                            }
                        }
                    }
                    assertEquals(0, boardCount)
                } finally {
                    future.cancel(true)
                    pool.shutdownNow()
                    pool.awaitTermination(5, TimeUnit.SECONDS)
                }
            } finally {
                try {
                    lockConn.rollback()
                } catch (_: Exception) {
                }
                try {
                    lockConn.autoCommit = true
                } catch (_: Exception) {
                }
                lockConn.close()
            }
        }
    }

    @Test
    fun sseHandshakePostCommitIsolationRollbackAndDisconnectCleanup() {
        val userA = uniqueUser("sse_a")
        val userB = uniqueUser("sse_b")
        val tokenA = token(userA)
        val tokenB = token(userB)
        val hub = com.vabotham.server.events.EventHub()
        val auth = auth()
        val port = ServerSocket(0).use { it.localPort }
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") {
            module(config, dataSource, auth, events = hub, eventHub = hub)
        }
        server.start(wait = false)
        val base = "http://127.0.0.1:$port"
        val readerA = SseHttpReader(base, tokenA)
        val readerB = SseHttpReader(base, tokenB)
        try {
            assertTrue(readerA.connected.await(5, TimeUnit.SECONDS), "A SSE did not connect")
            assertTrue(readerB.connected.await(5, TimeUnit.SECONDS), "B SSE did not connect")
            val headersA = readerA.headers.get()!!
            assertTrue(headersA.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"))
            assertEquals("no-cache", headersA.headers().firstValue("Cache-Control").orElse(""))
            assertEquals("no", headersA.headers().firstValue("X-Accel-Buffering").orElse(""))
            assertEquals("keep-alive", headersA.headers().firstValue("Connection").orElse(""))
            assertEquals("nosniff", headersA.headers().firstValue("X-Content-Type-Options").orElse(""))
            assertEquals("DENY", headersA.headers().firstValue("X-Frame-Options").orElse(""))
            assertEquals("no-referrer", headersA.headers().firstValue("Referrer-Policy").orElse(""))

            val boardAResp = javaPost(base, "/boards", tokenA, jsonBody("name" to "SSE A", "template" to "blank"))
            assertEquals(201, boardAResp.statusCode(), boardAResp.body())
            val boardAId = VaboThamJson.parseToJsonElement(boardAResp.body()).jsonObject
                .obj("board").str("id")
            val deadlineA = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < deadlineA && readerA.events.none { it.contains(boardAId) }) Thread.sleep(20)
            assertTrue(readerA.events.any { it.contains(boardAId) }, "A missed event: ${readerA.events}")
            assertTrue(readerA.eventNames.contains("invalidate"))
            assertTrue(readerB.events.none { it.contains(boardAId) }, "B leaked event: ${readerB.events}")

            val boardBResp = javaPost(base, "/boards", tokenB, jsonBody("name" to "SSE B", "template" to "blank"))
            assertEquals(201, boardBResp.statusCode(), boardBResp.body())
            val boardBId = VaboThamJson.parseToJsonElement(boardBResp.body()).jsonObject
                .obj("board").str("id")
            val deadlineB = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < deadlineB && readerB.events.none { it.contains(boardBId) }) Thread.sleep(20)
            assertTrue(readerB.events.any { it.contains(boardBId) }, "B missed event: ${readerB.events}")
            assertTrue(readerA.events.none { it.contains(boardBId) }, "A leaked event: ${readerA.events}")

            // Rollback: invalid tag_ids fails card PATCH transaction -> no SSE event emitted.
            val laneResp = javaPost(base, "/boards/$boardAId/lanes", tokenA, jsonBody("name" to "Lane"))
            assertEquals(201, laneResp.statusCode(), laneResp.body())
            val laneId = VaboThamJson.parseToJsonElement(laneResp.body()).jsonObject.str("id")
            val cardResp = javaPost(base, "/lanes/$laneId/cards", tokenA, jsonBody("title" to "Tx Card"))
            assertEquals(201, cardResp.statusCode(), cardResp.body())
            val cardId = VaboThamJson.parseToJsonElement(cardResp.body()).jsonObject.obj("card").str("id")
            Thread.sleep(100)
            readerA.events.clear()
            val badPatch = javaPatch(
                base, "/cards/$cardId", tokenA,
                jsonBody("title" to "Should Roll Back", "tag_ids" to JsonArray(listOf(JsonPrimitive("not-a-uuid")))),
            )
            assertEquals(400, badPatch.statusCode(), badPatch.body())
            Thread.sleep(300)
            assertTrue(readerA.events.isEmpty(), "Rolled back mutation emitted SSE: ${readerA.events}")

            // Disconnect cleanup: closing A stream removes it, B remains until closed.
            readerA.close()
            val deadlineCleanupA = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < deadlineCleanupA && hub.activeUsers() != 1) Thread.sleep(20)
            assertEquals(1, hub.activeUsers())
            readerB.close()
            val deadlineCleanupB = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < deadlineCleanupB && hub.activeUsers() != 0) Thread.sleep(20)
            assertEquals(0, hub.activeUsers())

            // Graceful hub closeAll terminates active stream.
            val readerC = SseHttpReader(base, tokenA)
            try {
                assertTrue(readerC.connected.await(5, TimeUnit.SECONDS))
                hub.closeAll()
                assertTrue(readerC.finished.await(5, TimeUnit.SECONDS), "SSE stream did not end on closeAll")
            } finally {
                readerC.close()
            }

            // Real /events route auth + SSE rate limit (burst 5 per user).
            val unauthEvents = JavaHttpClient.newHttpClient().send(
                JavaHttpRequest.newBuilder(URI.create("$base/events")).timeout(java.time.Duration.ofSeconds(2)).GET().build(),
                JavaHttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(401, unauthEvents.statusCode(), unauthEvents.body())
            assertEquals(
                """{"error":{"code":"unauthorized","message":"missing bearer token"}}""",
                unauthEvents.body(),
            )
            val limitedToken = token(uniqueUser("sse_limit"))
            val limitReaders = (1..5).map { SseHttpReader(base, limitedToken) }
            try {
                for (reader in limitReaders) {
                    assertTrue(reader.connected.await(5, TimeUnit.SECONDS))
                }
                val limited = JavaHttpClient.newHttpClient().send(
                    JavaHttpRequest.newBuilder(URI.create("$base/events"))
                        .header("Authorization", "Bearer $limitedToken")
                        .timeout(java.time.Duration.ofSeconds(2))
                        .GET()
                        .build(),
                    JavaHttpResponse.BodyHandlers.ofString(),
                )
                assertEquals(429, limited.statusCode(), limited.body())
                assertEquals("10", limited.headers().firstValue("Retry-After").orElse(""))
                assertEquals(
                    """{"error":{"code":"rate_limited","message":"too many requests, please retry shortly"}}""",
                    limited.body(),
                )
            } finally {
                limitReaders.forEach { it.close() }
            }
        } finally {
            readerA.close()
            readerB.close()
            hub.closeAll()
            server.stop(gracePeriodMillis = 0, timeoutMillis = 5_000)
        }
    }

    @Test
    fun deltaSyncRevisionsAndLanePrefixModes() {
        val user = uniqueUser("delta")
        val other = uniqueUser("delta_other")
        val tok = token(user)
        val otherTok = token(other)
        withApp {
            val board = createBoard(
                client, tok,
                jsonBody("name" to "Delta", "template" to "classic_kanban", "include_sample_cards" to true),
            )
            val boardId = board.obj.obj("board").str("id")
            val lanes = board.obj.arr("lanes").map { it.jsonObject }
            assertEquals("icon", lanes[0].str("prefix_mode"))
            assertEquals("builtin", lanes[0].str("icon_kind"))
            assertEquals("inbox", lanes[0].str("icon_value"))
            assertEquals("builtin", lanes[1].str("icon_kind"))
            assertEquals("play", lanes[1].str("icon_value"))
            assertEquals("check-circle", lanes[2].str("icon_value"))
            val sampleTitles = board.obj.arr("cards").map { it.jsonObject.obj("card").str("title") }
            assertEquals(4, sampleTitles.size)
            assertTrue(sampleTitles.any { it.startsWith("🚀") })
            assertEquals(1, sampleTitles.count { it.startsWith("🚀") })
            assertTrue(sampleTitles.none { it.startsWith("☑️") || it.startsWith("🎯") || it.startsWith("✅") })

            val rev0 = board.obj.obj("board").str("sync_rev").toLong()
            assertTrue(rev0 >= 1)
            val lane1 = lanes[0].str("id")
            val lane2 = lanes[1].str("id")

            val emojiLane = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Emoji Lane", "prefix_mode" to "icon", "icon_kind" to "emoji", "icon_value" to "🎯"),
            )
            assertEquals(HttpStatusCode.Created, emojiLane.status, emojiLane.body)
            val emojiLaneId = emojiLane.obj.str("id")
            assertEquals("icon", emojiLane.obj.str("prefix_mode"))
            assertEquals("🎯", emojiLane.obj.str("icon_value"))

            val zwjLane = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Family Lane", "prefix_mode" to "icon", "icon_kind" to "emoji", "icon_value" to "👨‍👩‍👧‍👦"),
            )
            assertEquals(HttpStatusCode.Created, zwjLane.status, zwjLane.body)
            assertEquals("👨‍👩‍👧‍👦", zwjLane.obj.str("icon_value"))

            val badMode = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Bad", "prefix_mode" to "image"),
            )
            assertError(badMode, HttpStatusCode.BadRequest, "validation_error", "prefix_mode must be none, color, or icon")
            val badBuiltin = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Bad", "prefix_mode" to "icon", "icon_kind" to "builtin", "icon_value" to "not-an-icon"),
            )
            assertError(badBuiltin, HttpStatusCode.BadRequest, "validation_error", "icon_value is not an allowed built-in icon")
            val badEmoji = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Bad", "prefix_mode" to "icon", "icon_kind" to "emoji", "icon_value" to "abc"),
            )
            assertError(badEmoji, HttpStatusCode.BadRequest, "validation_error", "emoji icon must be 1-2 characters")

            val patchedNone = client.req(
                HttpMethod.Patch, "/lanes/$emojiLaneId", tok,
                jsonBody("prefix_mode" to "none"),
            )
            assertEquals(HttpStatusCode.OK, patchedNone.status, patchedNone.body)
            assertEquals("none", patchedNone.obj.str("prefix_mode"))
            assertTrue(patchedNone.obj["icon_kind"] is JsonNull)
            assertTrue(patchedNone.obj["icon_value"] is JsonNull)
            val patchedColor = client.req(
                HttpMethod.Patch, "/lanes/$emojiLaneId", tok,
                jsonBody("prefix_mode" to "color"),
            )
            assertEquals("color", patchedColor.obj.str("prefix_mode"))

            val card = client.req(HttpMethod.Post, "/lanes/$lane1/cards", tok, jsonBody("title" to "Delta Card"))
            val cardId = card.obj.obj("card").str("id")
            val tag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "delta", "color" to "#112233"))
            val tagId = tag.obj.str("id")
            val checklist = client.req(HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "Step"))
            val checklistId = checklist.obj.str("id")
            val patchedCard = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("title" to "Delta Card v2", "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId)))))
            assertEquals(HttpStatusCode.OK, patchedCard.status, patchedCard.body)

            val changes = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=$rev0", tok)
            assertEquals(HttpStatusCode.OK, changes.status, changes.body)
            val newRev = changes.obj.str("sync_rev").toLong()
            assertTrue(newRev > rev0)
            assertFalse(changes.obj.bool("resync_required"))
            assertEquals(boardId, changes.obj.obj("board").str("id"))
            assertTrue(changes.obj.arr("lanes").any { it.jsonObject.str("id") == emojiLaneId })
            val deltaCard = changes.obj.arr("cards").map { it.jsonObject }.single { it.obj("card").str("id") == cardId }
            assertEquals("Delta Card v2", deltaCard.obj("card").str("title"))
            assertEquals(listOf(tagId), deltaCard.arr("tag_ids").map { it.jsonPrimitive.content })
            assertTrue(changes.obj.arr("checklist_items").any { it.jsonObject.str("id") == checklistId })
            assertTrue(changes.obj.arr("tags").any { it.jsonObject.str("id") == tagId })

            val emptyChanges = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=$newRev", tok)
            assertEquals(HttpStatusCode.OK, emptyChanges.status, emptyChanges.body)
            assertTrue(emptyChanges.obj.arr("lanes").isEmpty())
            assertTrue(emptyChanges.obj.arr("cards").isEmpty())
            assertTrue(emptyChanges.obj.arr("deleted_ids").isEmpty())
            val gap = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=999999", tok)
            assertTrue(gap.obj.bool("resync_required"))
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId/changes?since=-1", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid since revision",
            )
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId/changes?since=abc", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid since revision",
            )

            val tagDelete = client.req(HttpMethod.Delete, "/tags/$tagId", tok)
            assertEquals(HttpStatusCode.NoContent, tagDelete.status)
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$cardId", tok).status)
            val afterDelete = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=$newRev", tok)
            assertTrue(afterDelete.obj.arr("deleted_ids").map { it.jsonPrimitive.content }.containsAll(listOf(tagId, cardId)))

            val renameBoard = client.req(
                HttpMethod.Patch, "/boards/$boardId", tok,
                jsonBody("name" to "Delta Renamed", "description" to "Delta description", "background_preset" to "diagonal"),
            )
            assertEquals(HttpStatusCode.OK, renameBoard.status, renameBoard.body)
            val afterRename = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=${afterDelete.obj.str("sync_rev")}", tok)
            assertEquals("Delta Renamed", afterRename.obj.obj("board").str("name"))
            assertEquals("Delta description", afterRename.obj.obj("board").str("description"))
            assertEquals("diagonal", afterRename.obj.obj("board").str("background_preset"))

            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId/changes?since=0", otherTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            // Wrong tenant lane delete/card move can't touch this board.
            assertError(
                client.req(HttpMethod.Delete, "/lanes/$lane2", otherTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            // Soft-deleted boards are hidden from delta sync just like GET /boards/{id}.
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$boardId", tok).status)
            assertError(
                client.req(HttpMethod.Get, "/boards/$boardId/changes?since=0", tok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
        }
    }

    @Test
    fun batchedBoardChangesMultiTagReplacementAndTrelloImportPreserveContracts() {
        val user = uniqueUser("batch_perf")
        val other = uniqueUser("batch_other")
        val tok = token(user)
        val otherTok = token(other)
        withApp {
            // 1. Multi-card /changes preserves unchanged checklists on changed cards and delta checklists on unchanged cards.
            val boardRes = createBoard(client, tok, jsonBody("name" to "Batch Board", "template" to "blank"))
            val boardId = boardRes.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Todo")).obj.str("id")
            val cardA = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Card A")).obj.obj("card").str("id")
            val cardB = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Card B")).obj.obj("card").str("id")
            val t1 = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "Alpha", "color" to "#111111")).obj.str("id")
            val t2 = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "Beta", "color" to "#222222")).obj.str("id")
            val deletedTag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "Gone", "color" to "#333333")).obj.str("id")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/tags/$deletedTag", tok).status)
            val otherBoardId = createBoard(client, otherTok, jsonBody("name" to "Other", "template" to "blank")).obj.obj("board").str("id")
            val foreignTag = client.req(HttpMethod.Post, "/boards/$otherBoardId/tags", otherTok, jsonBody("name" to "Foreign", "color" to "#444444")).obj.str("id")

            // Multi-tag validation rejects partial invalid/deleted/foreign lists atomically.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardA", tok, jsonBody("tag_ids" to JsonArray(listOf(JsonPrimitive(t2), JsonPrimitive(t1))))).status,
            )
            assertError(
                client.req(
                    HttpMethod.Patch, "/cards/$cardA", tok,
                    jsonBody("tag_ids" to JsonArray(listOf(JsonPrimitive(t1), JsonPrimitive(deletedTag)))),
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid tag for this board",
            )
            assertError(
                client.req(
                    HttpMethod.Patch, "/cards/$cardA", tok,
                    jsonBody("tag_ids" to JsonArray(listOf(JsonPrimitive(t1), JsonPrimitive(foreignTag)))),
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid tag for this board",
            )
            val untouchedClId = client.req(HttpMethod.Post, "/cards/$cardA/checklists", tok, jsonBody("text" to "Old Step")).obj.str("id")
            val revBefore = client.req(HttpMethod.Get, "/boards/$boardId", tok).obj.obj("board").str("sync_rev").toLong()

            // Advance cardA only (title) and add a delta checklist to unchanged cardB.
            assertEquals(HttpStatusCode.OK, client.req(HttpMethod.Patch, "/cards/$cardA", tok, jsonBody("title" to "Card A v2")).status)
            val deltaClId = client.req(HttpMethod.Post, "/cards/$cardB/checklists", tok, jsonBody("text" to "Card B Delta Step")).obj.str("id")

            val changes = client.req(HttpMethod.Get, "/boards/$boardId/changes?since=$revBefore", tok)
            assertEquals(HttpStatusCode.OK, changes.status, changes.body)
            val changedCards = changes.obj.arr("cards").map { it.jsonObject }
            assertEquals(listOf(cardA), changedCards.map { it.obj("card").str("id") })
            val deltaCardA = changedCards.single()
            assertEquals(listOf(t1, t2).sorted(), deltaCardA.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(listOf(untouchedClId), deltaCardA.arr("checklist_items").map { it.jsonObject.str("id") })
            assertEquals(listOf(deltaClId), changes.obj.arr("checklist_items").map { it.jsonObject.str("id") })

            // 2. Multi-entity Trello import batches tags, lanes, cards, card_tags, checklists, and reminders cleanly.
            val trelloPayload = """
                {
                  "include_archived": true,
                  "trello_board": {
                    "name": "Batch Imported",
                    "labels": [
                      {"id": "lbl1", "name": "Urgent", "color": "red"},
                      {"id": "lbl2", "name": "Docs", "color": "blue"}
                    ],
                    "lists": [
                      {"id": "l1", "name": "Todo", "pos": 1},
                      {"id": "l2", "name": "Done", "pos": 2}
                    ],
                    "checklists": [
                      {
                        "id": "cl1",
                        "idCard": "c1",
                        "checkItems": [
                          {"id": "ci1", "name": "First", "state": "incomplete", "pos": 1},
                          {"id": "ci2", "name": "Second", "state": "complete", "pos": 2}
                        ]
                      }
                    ],
                    "cards": [
                      {"id": "c1", "name": "Active 1", "idList": "l1", "pos": 1, "idLabels": ["lbl1", "lbl2"], "due": "2030-05-01T12:00:00Z", "dueReminder": 15, "dueComplete": false},
                      {"id": "c2", "name": "Archived 1", "idList": "l1", "pos": 2, "closed": true, "idLabels": ["lbl1"]},
                      {"id": "c3", "name": "Done 1", "idList": "l2", "pos": 1}
                    ]
                  }
                }
            """.trimIndent()
            val imported = client.req(HttpMethod.Post, "/import/trello", tok, trelloPayload)
            assertEquals(HttpStatusCode.Created, imported.status, imported.body)
            val summary = imported.obj.obj("import_summary")
            assertEquals(2, summary.int("lanes"))
            assertEquals(2, summary.int("cards"))
            assertEquals(1, summary.int("archived_cards"))
            assertEquals(2, summary.int("tags"))
            assertEquals(2, summary.int("checklist_items"))
            assertEquals(1, summary.int("reminders"))
            assertEquals(listOf("Todo", "Done"), imported.obj.arr("lanes").map { it.jsonObject.str("name") })
            assertEquals(listOf("Urgent", "Docs"), imported.obj.arr("tags").map { it.jsonObject.str("name") })
            val importedCards = imported.obj.arr("cards").map { it.jsonObject }
            assertEquals(listOf("Active 1", "Done 1"), importedCards.map { it.obj("card").str("title") })
            assertEquals(2, importedCards[0].arr("tag_ids").size)
            assertEquals(listOf("First", "Second"), importedCards[0].arr("checklist_items").map { it.jsonObject.str("text") })
            val importedBoardId = imported.obj.obj("board").str("id")
            val detail = client.req(HttpMethod.Get, "/boards/$importedBoardId", tok)
            assertEquals(HttpStatusCode.OK, detail.status, detail.body)
            assertEquals(2, detail.obj.arr("cards").size)
            val reminders = client.req(HttpMethod.Get, "/cards/${importedCards[0].obj("card").str("id")}/reminders", tok)
            assertEquals(HttpStatusCode.OK, reminders.status, reminders.body)
            assertEquals(1, reminders.arr.size)
        }
    }

    @Test
    fun focusSessionsStatsHistoryAndQuotaIsolation() {
        val user = uniqueUser("focus")
        val other = uniqueUser("focus_other")
        val tok = token(user)
        val otherTok = token(other)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Focus Board", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Work"))
            val laneId = lane.obj.str("id")
            val card = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Deep Work"))
            val cardId = card.obj.obj("card").str("id")
            val sessionId = UuidV7.generate()
            val sessionBody = jsonBody(
                "id" to sessionId,
                "started_at" to "2026-12-25T01:00:00Z",
                "ended_at" to "2026-12-25T01:15:00Z",
                "planned_seconds" to 1500,
                "focused_seconds" to 900,
                "status" to "stopped",
            )
            val created = client.req(HttpMethod.Post, "/cards/$cardId/focus-sessions", tok, sessionBody)
            assertEquals(HttpStatusCode.Created, created.status, created.body)
            assertEquals(sessionId, created.obj.str("id"))
            assertEquals(boardId, created.obj.str("board_id"))
            assertEquals("Deep Work", created.obj.str("card_title"))
            assertEquals(900, created.obj.int("focused_seconds"))
            val retried = client.req(HttpMethod.Post, "/cards/$cardId/focus-sessions", tok, sessionBody)
            assertEquals(HttpStatusCode.OK, retried.status, retried.body)
            assertEquals(sessionId, retried.obj.str("id"))
            assertError(
                client.req(HttpMethod.Post, "/cards/$cardId/focus-sessions", otherTok, sessionBody),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )

            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/focus-sessions", tok,
                    jsonBody(
                        "started_at" to "2026-12-25T01:00:00Z",
                        "ended_at" to "2026-12-25T01:00:30Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 30,
                        "status" to "stopped",
                    ),
                ),
                HttpStatusCode.BadRequest, "validation_error", "focused_seconds must be between 60 and 86400",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/focus-sessions", tok,
                    jsonBody(
                        "started_at" to "2026-12-25T01:00:00Z",
                        "ended_at" to "2026-12-25T01:15:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 900,
                        "status" to "paused",
                    ),
                ),
                HttpStatusCode.BadRequest, "validation_error", "status must be completed or stopped",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/cards/$cardId/focus-sessions", tok,
                    jsonBody(
                        "started_at" to "2026-12-25T01:15:00Z",
                        "ended_at" to "2026-12-25T01:00:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 900,
                        "status" to "stopped",
                    ),
                ),
                HttpStatusCode.BadRequest, "validation_error", "ended_at must not be before started_at",
            )
            val session2 = UuidV7.generate()
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post, "/cards/$cardId/focus-sessions", tok,
                    jsonBody(
                        "id" to session2,
                        "started_at" to "2026-12-25T02:00:00Z",
                        "ended_at" to "2026-12-25T02:25:00Z",
                        "planned_seconds" to 1500,
                        "focused_seconds" to 1500,
                        "status" to "completed",
                    ),
                ).status,
            )

            val stats = client.req(
                HttpMethod.Get,
                "/focus-stats?board_id=$boardId&from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0",
                tok,
            )
            assertEquals(HttpStatusCode.OK, stats.status, stats.body)
            assertEquals("2026-12-25", stats.obj.arr("days")[0].jsonObject.str("date"))
            assertEquals(2400, stats.obj.arr("days")[0].jsonObject.int("total_seconds"))
            assertEquals(2400, stats.obj.obj("summary").int("period_total_seconds"))
            assertEquals(2, stats.obj.obj("summary").int("session_count"))
            assertEquals(cardId, stats.obj.obj("summary").str("top_card_id"))
            assertEquals("Deep Work", stats.obj.arr("cards")[0].jsonObject.str("card_title"))
            assertError(
                client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&from=2026-12-26T00:00:00Z&to=2026-12-25T00:00:00Z", tok),
                HttpStatusCode.BadRequest, "validation_error", "to must be after from",
            )
            assertError(
                client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=abc", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid tz_offset_minutes",
            )
            assertError(
                client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId", otherTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )

            // Cross-board /focus-stats and /focus-cards omit board_id and include all active boards for the caller only.
            val allStats = client.req(
                HttpMethod.Get,
                "/focus-stats?from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0",
                tok,
            )
            assertEquals(HttpStatusCode.OK, allStats.status, allStats.body)
            assertEquals(2400, allStats.obj.obj("summary").int("period_total_seconds"))
            assertEquals(0, allStats.obj.obj("summary").int("previous_period_seconds"))
            assertEquals(1, allStats.obj.arr("boards").size)
            assertEquals(2400, allStats.obj.arr("boards")[0].jsonObject.int("focused_seconds"))
            assertEquals(24, allStats.obj.arr("hourly_seconds").size)
            val rollingHeatmapDays = allStats.obj.arr("heatmap_days")
            assertTrue(rollingHeatmapDays.size in 1..366)
            assertTrue(rollingHeatmapDays.all { it.jsonObject.containsKey("session_count") })
            assertEquals(1, allStats.obj.arr("outcomes").size)

            // Explicit calendar-year heatmap is unfiltered and includes per-day session counts.
            val year2026 = client.req(
                HttpMethod.Get,
                "/focus-stats?from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0&heatmap_year=2026",
                tok,
            )
            assertEquals(HttpStatusCode.OK, year2026.status, year2026.body)
            assertEquals(2026, year2026.obj.int("heatmap_year"))
            val heat2026 = year2026.obj.arr("heatmap_days")
            val todayUtc = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
            val currentUtcYear = todayUtc.year
            val expected2026Days = if (2026 == currentUtcYear) todayUtc.dayOfYear else 365
            assertEquals(expected2026Days, heat2026.size)
            assertEquals(1, year2026.obj.int("active_days"))
            val expected2026CurrentStreak = if (
                todayUtc == java.time.LocalDate.of(2026, 12, 25) ||
                todayUtc == java.time.LocalDate.of(2026, 12, 26)
            ) 1 else 0
            assertEquals(expected2026CurrentStreak, year2026.obj.int("current_streak_days"))
            assertEquals(1, year2026.obj.int("max_streak_days"))
            assertEquals(2, year2026.obj.int("total_sessions"))
            assertTrue(year2026.obj.arr("available_years").none { it.jsonPrimitive.content.toInt() == currentUtcYear })
            val dec25Heat = year2026.obj.arr("heatmap_days")
                .map { it.jsonObject }
                .first { it.str("date") == "2026-12-25" }
            assertEquals(2400, dec25Heat.int("total_seconds"))
            assertEquals(2, dec25Heat.int("session_count"))
            val boardYear2026 = client.req(
                HttpMethod.Get,
                "/focus-stats?board_id=$boardId&from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0&heatmap_year=2026",
                tok,
            )
            assertEquals(HttpStatusCode.OK, boardYear2026.status, boardYear2026.body)
            assertEquals(year2026.obj.int("total_sessions"), boardYear2026.obj.int("total_sessions"))
            assertEquals(year2026.obj.int("active_days"), boardYear2026.obj.int("active_days"))
            assertError(
                client.req(
                    HttpMethod.Get,
                    "/focus-stats?from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0&heatmap_year=abc",
                    tok,
                ),
                HttpStatusCode.BadRequest, "bad_request", "invalid heatmap_year",
            )
            val otherAllStats = client.req(
                HttpMethod.Get,
                "/focus-stats?from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0",
                otherTok,
            )
            assertEquals(0, otherAllStats.obj.obj("summary").int("period_total_seconds"))
            assertEquals(0, otherAllStats.obj.arr("boards").size)
            assertEquals(0, otherAllStats.obj.obj("summary").int("completed_cards_count"))

            val focusCards = client.req(HttpMethod.Get, "/focus-cards", tok)
            assertEquals(HttpStatusCode.OK, focusCards.status, focusCards.body)
            assertTrue(focusCards.obj.arr("items").any { it.jsonObject.str("id") == cardId })
            assertFalse(focusCards.obj.bool("has_more"))
            val otherFocusCards = client.req(HttpMethod.Get, "/focus-cards", otherTok)
            assertTrue(otherFocusCards.obj.arr("items").none { it.jsonObject.str("id") == cardId })

            // Verify /focus-cards pagination (limit, cursor, has_more, next_cursor) and invalid cursor handling.
            val board2 = createBoard(client, tok, jsonBody("name" to "Second Board", "template" to "classic_kanban"))
            assertEquals(HttpStatusCode.Created, board2.status, board2.body)
            val board2Id = board2.obj.obj("board").str("id")
            val board2LaneId = board2.obj.arr("lanes")[0].jsonObject.str("id")
            val card2 = client.req(HttpMethod.Post, "/lanes/$board2LaneId/cards", tok, jsonBody("title" to "Second Focus Card"))
            assertEquals(HttpStatusCode.Created, card2.status, card2.body)
            val card2Id = card2.obj.obj("card").str("id")

            val fcPage1 = client.req(HttpMethod.Get, "/focus-cards?limit=1", tok)
            assertEquals(HttpStatusCode.OK, fcPage1.status, fcPage1.body)
            assertEquals(1, fcPage1.obj.arr("items").size)
            assertTrue(fcPage1.obj.bool("has_more"))
            val fcCursor = fcPage1.obj.str("next_cursor")
            assertEquals("1", fcCursor)
            val fcPage2 = client.req(HttpMethod.Get, "/focus-cards?limit=1&cursor=$fcCursor", tok)
            assertEquals(HttpStatusCode.OK, fcPage2.status, fcPage2.body)
            assertEquals(1, fcPage2.obj.arr("items").size)
            val seenIds = setOf(
                fcPage1.obj.arr("items")[0].jsonObject.str("id"),
                fcPage2.obj.arr("items")[0].jsonObject.str("id"),
            )
            assertEquals(setOf(cardId, card2Id), seenIds)
            assertError(
                client.req(HttpMethod.Get, "/focus-cards?cursor=notanint", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid cursor",
            )
            assertError(
                client.req(HttpMethod.Get, "/focus-cards?cursor=-1", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid cursor",
            )

            // Verify /focus-stats returns the card's current board_id/board_name if moved after recording a session.
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET board_id = ?::uuid, lane_id = ?::uuid WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, board2Id)
                    ps.setString(2, board2LaneId)
                    ps.setString(3, cardId)
                    ps.executeUpdate()
                }
            }
            val movedStats = client.req(
                HttpMethod.Get,
                "/focus-stats?from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0",
                tok,
            )
            assertEquals(HttpStatusCode.OK, movedStats.status, movedStats.body)
            val movedCard = movedStats.obj.arr("cards").first { it.jsonObject.str("card_id") == cardId }.jsonObject
            assertEquals(board2Id, movedCard.str("board_id"))
            assertEquals("Second Board", movedCard.str("board_name"))
            val movedSeg = movedStats.obj.arr("days")[0].jsonObject.arr("segments").first { it.jsonObject.str("card_id") == cardId }.jsonObject
            assertEquals(board2Id, movedSeg.str("board_id"))
            assertEquals("Second Board", movedSeg.str("board_name"))
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET board_id = ?::uuid, lane_id = ?::uuid WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, boardId)
                    ps.setString(2, laneId)
                    ps.setString(3, cardId)
                    ps.executeUpdate()
                }
            }

            val defaults = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, defaults.status, defaults.body)
            assertEquals(8, defaults.obj.arr("days").size, defaults.body)

            val page1 = client.req(HttpMethod.Get, "/focus-sessions?board_id=$boardId&limit=1", tok)
            assertEquals(HttpStatusCode.OK, page1.status, page1.body)
            assertEquals(1, page1.obj.arr("items").size)
            assertEquals(session2, page1.obj.arr("items")[0].jsonObject.str("id"))
            assertTrue(page1.obj.bool("has_more"))
            val cursor = page1.obj.str("next_cursor")
            val page2 = client.req(HttpMethod.Get, "/focus-sessions?board_id=$boardId&limit=1&cursor=$cursor", tok)
            assertEquals(1, page2.obj.arr("items").size)
            assertEquals(sessionId, page2.obj.arr("items")[0].jsonObject.str("id"))
            assertFalse(page2.obj.bool("has_more"))

            val allSessions = client.req(HttpMethod.Get, "/focus-sessions?limit=10", tok)
            assertEquals(HttpStatusCode.OK, allSessions.status, allSessions.body)
            assertEquals(2, allSessions.obj.arr("items").size)
            assertTrue(allSessions.obj.arr("items").all { it.jsonObject.str("board_name") == "Focus Board" })

            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/focus-sessions/$sessionId", tok).status)
            assertError(
                client.req(HttpMethod.Delete, "/focus-sessions/$sessionId", tok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            assertError(
                client.req(HttpMethod.Delete, "/focus-sessions/$session2", otherTok),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )
            val statsAfter = client.req(
                HttpMethod.Get,
                "/focus-stats?board_id=$boardId&from=2026-12-25T00:00:00Z&to=2026-12-26T00:00:00Z&tz_offset_minutes=0",
                tok,
            )
            assertEquals(1500, statsAfter.obj.obj("summary").int("period_total_seconds"))
            assertEquals(1, statsAfter.obj.obj("summary").int("session_count"))

            // Verify completed_at tracking across card create/move/duplicate, lane is_done toggles, and move_cards_to deletes.
            val doneLaneResp = client.req(
                HttpMethod.Post,
                "/boards/$boardId/lanes",
                tok,
                jsonBody("name" to "Finished", "is_done" to true),
            )
            assertEquals(HttpStatusCode.Created, doneLaneResp.status, doneLaneResp.body)
            val doneLaneId = doneLaneResp.obj.str("id")
            val createdDone = client.req(
                HttpMethod.Post,
                "/lanes/$doneLaneId/cards",
                tok,
                jsonBody("title" to "Born Done"),
            )
            assertEquals(HttpStatusCode.Created, createdDone.status, createdDone.body)
            val createdDoneId = createdDone.obj.obj("card").str("id")
            val dupDone = client.req(
                HttpMethod.Post,
                "/cards/$createdDoneId/duplicate",
                tok,
                jsonBody("target_lane_id" to doneLaneId),
            )
            assertEquals(HttpStatusCode.Created, dupDone.status, dupDone.body)
            val nowStats1 = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(2, nowStats1.obj.obj("summary").int("completed_cards_count"))

            // Moving out of Done clears completed_at.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Post, "/cards/$createdDoneId/move", tok, jsonBody("target_lane_id" to laneId)).status,
            )
            assertEquals(1, client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok).obj.obj("summary").int("completed_cards_count"))

            // Toggling lane is_done off clears remaining card; toggling back on stamps it again.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/lanes/$doneLaneId", tok, jsonBody("is_done" to false)).status,
            )
            assertEquals(0, client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok).obj.obj("summary").int("completed_cards_count"))
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/lanes/$doneLaneId", tok, jsonBody("is_done" to true)).status,
            )
            assertEquals(1, client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok).obj.obj("summary").int("completed_cards_count"))

            // Deleting Done lane with move_cards_to into a non-Done lane clears completed_at.
            assertEquals(
                HttpStatusCode.NoContent,
                client.req(
                    HttpMethod.Delete,
                    "/lanes/$doneLaneId",
                    tok,
                    jsonBody("mode" to "move_cards_to", "target_lane_id" to laneId),
                ).status,
            )
            assertEquals(0, client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok).obj.obj("summary").int("completed_cards_count"))

            // Soft-deleted cards keep their historical title in stats and session history.
            val historyCard = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Historical Focus Card"))
            assertEquals(HttpStatusCode.Created, historyCard.status, historyCard.body)
            val historyCardId = historyCard.obj.obj("card").str("id")
            val historySessionId = UuidV7.generate()
            val historySession = client.req(
                HttpMethod.Post, "/cards/$historyCardId/focus-sessions", tok,
                jsonBody(
                    "id" to historySessionId,
                    "started_at" to "2026-12-27T06:00:00Z",
                    "ended_at" to "2026-12-27T06:25:00Z",
                    "planned_seconds" to 1500,
                    "focused_seconds" to 1500,
                    "status" to "completed",
                ),
            )
            assertEquals(HttpStatusCode.Created, historySession.status, historySession.body)
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$historyCardId", tok).status)
            val deletedStats = client.req(
                HttpMethod.Get,
                "/focus-stats?board_id=$boardId&from=2026-12-27T00:00:00Z&to=2026-12-28T00:00:00Z&tz_offset_minutes=0",
                tok,
            )
            assertEquals(HttpStatusCode.OK, deletedStats.status, deletedStats.body)
            val deletedCardStat = deletedStats.obj.arr("cards").map { it.jsonObject }
                .single { it.str("card_id") == historyCardId }
            assertEquals("Historical Focus Card", deletedCardStat.str("card_title"))
            assertTrue(deletedCardStat.bool("archived"))
            val deletedSegment = deletedStats.obj.arr("days").flatMap { it.jsonObject.arr("segments") }
                .map { it.jsonObject }
                .single { it.str("card_id") == historyCardId }
            assertEquals("Historical Focus Card", deletedSegment.str("card_title"))
            val deletedHistory = client.req(HttpMethod.Get, "/focus-sessions?board_id=$boardId&limit=50", tok)
            assertEquals(HttpStatusCode.OK, deletedHistory.status, deletedHistory.body)
            val deletedHistoryRow = deletedHistory.obj.arr("items").map { it.jsonObject }
                .single { it.str("id") == historySessionId }
            assertEquals("Historical Focus Card", deletedHistoryRow.str("card_title"))
        }
    }

    @Test
    fun observabilityTelemetryFeedbackAndMetrics() {
        val user = uniqueUser("obs")
        val tok = token(user)
        withApp {
            // Request correlation header is generated/propagated.
            val healthResp = client.req(HttpMethod.Get, "/health")
            assertEquals(HttpStatusCode.OK, healthResp.status)
            assertFalse(healthResp.headers?.get("X-Request-Id").isNullOrBlank())
            val echoed = client.req(
                HttpMethod.Get, "/health",
                headers = mapOf("X-Request-Id" to "req-verified-123"),
            )
            assertEquals("req-verified-123", echoed.headers?.get("X-Request-Id"))
            val corsGet = client.req(
                HttpMethod.Get, "/health",
                headers = mapOf("Origin" to "http://localhost:1420"),
            )
            assertEquals("http://localhost:1420", corsGet.headers?.get("Access-Control-Allow-Origin"))
            assertTrue(corsGet.headers?.get("Access-Control-Expose-Headers").orEmpty().contains("X-Request-Id"))
            val preflight = client.req(
                HttpMethod.Options, "/boards",
                headers = mapOf("Origin" to "http://localhost:1420"),
            )
            assertEquals(HttpStatusCode.NoContent, preflight.status)
            val allowHeaders = preflight.headers?.get("Access-Control-Allow-Headers").orEmpty()
            assertTrue(allowHeaders.contains("X-Request-Id"))
            assertTrue(allowHeaders.contains("X-Client-Platform"))
            assertTrue(allowHeaders.contains("X-App-Version"))
            assertTrue(allowHeaders.contains("Accept-Language"))
            assertTrue(allowHeaders.contains("Last-Event-ID"))

            val telemetryBody = jsonBody(
                "events" to JsonArray(
                    listOf(
                        buildJsonObject {
                            put("platform", "android")
                            put("app_version", "0.1.1")
                            put("os_version", "Android 15")
                            put("severity", "error")
                            put("error_code", "IllegalStateException")
                            put("tag", "sync")
                            put("message", "Bearer secret-token user@example.com failed")
                            put("stack_top", "java.lang.IllegalStateException: boom")
                            put("request_id", "req-1")
                            put("fingerprint", "fp1")
                            put("occurred_at_utc", "2026-12-25T01:00:00Z")
                            put("unexpected", "strip-me")
                        },
                    ),
                ),
            )
            val telemetry = client.req(
                HttpMethod.Post, "/telemetry/errors", tok, telemetryBody,
                headers = mapOf("X-Client-Platform" to "android", "X-App-Version" to "0.1.1"),
            )
            assertEquals(HttpStatusCode.Accepted, telemetry.status, telemetry.body)
            assertEquals(1, telemetry.obj.int("accepted"))

            assertError(
                client.req(HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e1")), jsonBody("events" to JsonArray(emptyList()))),
                HttpStatusCode.BadRequest, "validation_error", "events must contain 1 to 10 items",
            )
            val tooMany = JsonArray((1..11).map {
                buildJsonObject {
                    put("platform", "android"); put("severity", "warn")
                    put("app_version", "0.1.1"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
                }
            })
            assertError(
                client.req(HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e2")), jsonBody("events" to tooMany)),
                HttpStatusCode.BadRequest, "validation_error", "events must contain 1 to 10 items",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e3")),
                    jsonBody("events" to JsonArray(listOf(buildJsonObject {
                        put("platform", "ios"); put("severity", "warn")
                        put("app_version", "0.1.1"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
                    }))),
                ),
                HttpStatusCode.BadRequest, "validation_error", "platform must be android, linux_desktop, windows_desktop, or web",
            )
            val webTelemetry = client.req(
                HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_web")),
                jsonBody("events" to JsonArray(listOf(buildJsonObject {
                    put("platform", "web"); put("severity", "warn")
                    put("app_version", "0.1.0"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
                }))),
            )
            assertEquals(HttpStatusCode.Accepted, webTelemetry.status, webTelemetry.body)
            val windowsTelemetry = client.req(
                HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_windows")),
                jsonBody("events" to JsonArray(listOf(buildJsonObject {
                    put("platform", "windows_desktop"); put("severity", "warn")
                    put("app_version", "0.1.18"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
                }))),
            )
            assertEquals(HttpStatusCode.Accepted, windowsTelemetry.status, windowsTelemetry.body)
            assertError(
                client.req(
                    HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e4")),
                    jsonBody("events" to JsonArray(listOf(buildJsonObject {
                        put("platform", "android"); put("severity", "info")
                        put("app_version", "0.1.1"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
                    }))),
                ),
                HttpStatusCode.BadRequest, "validation_error", "severity must be warn, error, or fatal",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e5")),
                    jsonBody("events" to JsonArray(listOf(buildJsonObject {
                        put("platform", "android"); put("severity", "warn")
                        put("app_version", "0.1.1"); put("occurred_at_utc", "2026-12-25 01:00:00")
                    }))),
                ),
                HttpStatusCode.BadRequest, "validation_error", "occurred_at_utc must be strict UTC ISO-8601",
            )
            val oversized = "{\"events\":[]}" + " ".repeat(17 * 1024)
            assertError(
                client.req(HttpMethod.Post, "/telemetry/errors", token(uniqueUser("obs_e6")), oversized),
                HttpStatusCode.PayloadTooLarge, "payload_too_large", "request body exceeds maximum allowed size",
            )

            // Feedback validation + acceptance.
            val feedback = client.req(
                HttpMethod.Post, "/feedback", tok,
                jsonBody("category" to "bug", "message" to "Something broke", "include_diagnostics" to true, "diagnostics" to "platform=android"),
            )
            assertEquals(HttpStatusCode.Accepted, feedback.status, feedback.body)
            assertTrue(feedback.obj.bool("ok"))
            assertError(
                client.req(HttpMethod.Post, "/feedback", tok, jsonBody("category" to "bug", "message" to "   ")),
                HttpStatusCode.BadRequest, "validation_error", "feedback message cannot be empty",
            )
            assertError(
                client.req(HttpMethod.Post, "/feedback", tok, jsonBody("category" to "rant", "message" to "x")),
                HttpStatusCode.BadRequest, "validation_error", "category must be bug, idea, or other",
            )
            assertError(
                client.req(HttpMethod.Post, "/feedback", tok, "x".repeat(17 * 1024)),
                HttpStatusCode.PayloadTooLarge, "payload_too_large", "request body exceeds maximum allowed size",
            )

            // Metrics endpoint is hidden (404) when METRICS_TOKEN is unset — even for valid Clerk JWTs.
            assertError(
                client.req(HttpMethod.Get, "/metrics", tok),
                HttpStatusCode.NotFound, "not_found", "route not found",
            )
            assertError(
                client.req(HttpMethod.Get, "/metrics"),
                HttpStatusCode.NotFound, "not_found", "route not found",
            )
        }
        // With METRICS_TOKEN set, only the operator token can read /metrics (Clerk JWTs rejected).
        val metricsToken = "test-metrics-token-012345"
        withApp(appConfig = config.copy(metricsToken = metricsToken)) {
            val metrics = client.req(HttpMethod.Get, "/metrics", metricsToken)
            assertEquals(HttpStatusCode.OK, metrics.status, metrics.body)
            assertTrue(metrics.obj.containsKey("requests"))
            assertTrue(metrics.obj.containsKey("latency_p95_ms"))
            assertTrue(metrics.obj.containsKey("db_pool_active"))
            assertTrue(metrics.obj.containsKey("active_sse_streams"))
            // Clerk user JWT and missing token are rejected and increment status_4xx.
            assertError(
                client.req(HttpMethod.Get, "/metrics", tok),
                HttpStatusCode.Unauthorized, "unauthorized", "invalid bearer token",
            )
            assertError(
                client.req(HttpMethod.Get, "/metrics"),
                HttpStatusCode.Unauthorized, "unauthorized", "missing bearer token",
            )
            val metrics2 = client.req(HttpMethod.Get, "/metrics", metricsToken)
            assertTrue(metrics2.obj.int("status_4xx") >= 2)
        }
        // Strict telemetry rate limit: burst 5 then 429.
        val rateUser = uniqueUser("obs_rate")
        val rateTok = token(rateUser)
        val events = jsonBody(
            "events" to JsonArray(listOf(buildJsonObject {
                put("platform", "android"); put("severity", "warn")
                put("app_version", "0.1.1"); put("occurred_at_utc", "2026-12-25T01:00:00Z")
            })),
        )
        withApp {
            repeat(5) {
                val r = client.req(HttpMethod.Post, "/telemetry/errors", rateTok, events)
                assertEquals(HttpStatusCode.Accepted, r.status, r.body)
            }
            assertError(
                client.req(HttpMethod.Post, "/telemetry/errors", rateTok, events),
                HttpStatusCode.TooManyRequests, "rate_limited", "too many requests, please retry shortly",
            )
            // Feedback bucket is separate.
            val fb = client.req(HttpMethod.Post, "/feedback", rateTok, jsonBody("category" to "idea", "message" to "Nice"))
            assertEquals(HttpStatusCode.Accepted, fb.status, fb.body)
        }
    }
    @Test
    fun localizedStarterTemplatesRespectAcceptLanguage() {
        val user = uniqueUser("i18n")
        val tok = token(user)
        withApp {
            fun lanesOf(resp: Resp) = resp.obj.arr("lanes").map { it.jsonObject.str("name") }
            fun cardTitles(resp: Resp) = resp.obj.arr("cards").map { it.jsonObject.obj("card").str("title") }

            val es = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Mi tablero", "template" to "classic_kanban", "include_sample_cards" to true),
                headers = mapOf(HttpHeaders.AcceptLanguage to "es-MX,es;q=0.9,en;q=0.5"),
            )
            assertEquals(HttpStatusCode.Created, es.status)
            assertEquals("Mi tablero", es.obj.obj("board").str("name"))
            assertEquals(listOf("Por hacer", "En curso", "Hecho"), lanesOf(es))
            assertTrue(cardTitles(es).first().contains("En curso"))
            assertTrue(es.obj.arr("cards").first().jsonObject.obj("card").str("description_md").contains("listas"))
            val esLanes = es.obj.arr("lanes").map { it.jsonObject }
            assertEquals(listOf("inbox", "play", "check-circle"), esLanes.map { it.str("icon_value") })

            val ja = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "My Board 日本", "template" to "classic_kanban", "include_sample_cards" to true),
                headers = mapOf(HttpHeaders.AcceptLanguage to "de;q=1.0, ja;q=0.8, en;q=0.5"),
            )
            assertEquals(HttpStatusCode.Created, ja.status)
            assertEquals("My Board 日本", ja.obj.obj("board").str("name"))
            assertEquals(listOf("未着手", "進行中", "完了"), lanesOf(ja))
            assertTrue(cardTitles(ja).first().contains("進行中"))

            val retroFr = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Rétro", "template" to "retro_start_stop_continue", "include_sample_cards" to true),
                headers = mapOf(HttpHeaders.AcceptLanguage to "fr-CA,fr;q=0.9"),
            )
            assertEquals(listOf("Démarrer", "Arrêter", "Continuer"), lanesOf(retroFr))
            assertEquals(3, retroFr.obj.arr("cards").size)
            assertTrue(cardTitles(retroFr).first().contains("Marche"))

            val weeklyEn = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Week", "template" to "weekly_planner", "include_sample_cards" to true),
                headers = mapOf(HttpHeaders.AcceptLanguage to "en"),
            )
            assertEquals(HttpStatusCode.Created, weeklyEn.status)
            assertEquals(listOf("This week", "Today", "Done"), lanesOf(weeklyEn))
            assertEquals(3, weeklyEn.obj.arr("cards").size)

            val pt = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Quadro PT", "template" to "classic_kanban"),
                headers = mapOf(HttpHeaders.AcceptLanguage to "pt-BR"),
            )
            assertEquals(listOf("A fazer", "Em andamento", "Concluído"), lanesOf(pt))

            val unsupported = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Fallback Board", "template" to "classic_kanban"),
                headers = mapOf(HttpHeaders.AcceptLanguage to "de-DE, pt-PT;q=0.9, fr;q=0"),
            )
            assertEquals(listOf("To Do", "In Progress", "Done"), lanesOf(unsupported))

            val blankZh = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "空白看板", "template" to "blank"),
                headers = mapOf(HttpHeaders.AcceptLanguage to "zh-Hans"),
            )
            assertEquals(emptyList(), lanesOf(blankZh))

            val customName = client.req(
                HttpMethod.Post, "/boards", tok,
                jsonBody("name" to "Do not translate", "template" to "blank"),
                headers = mapOf(HttpHeaders.AcceptLanguage to "hi"),
            )
            assertEquals("Do not translate", customName.obj.obj("board").str("name"))
        }
    }


    @Test
    fun boardPrefixSupportsColorAccentAndEmojiWithValidation() {
        val tok = token(uniqueUser("board_prefix"))
        withApp {
            val defaultBoard = createBoard(client, tok, jsonBody("name" to "Prefix Default", "template" to "blank"))
            val board = defaultBoard.obj.obj("board")
            val boardId = board.str("id")
            assertEquals("color", board.str("prefix_mode"))
            assertTrue(board["icon_kind"] is JsonNull)
            assertTrue(board["icon_value"] is JsonNull)

            val patchedEmoji = client.req(
                HttpMethod.Patch, "/boards/$boardId", tok,
                jsonBody("prefix_mode" to "icon", "icon_kind" to "emoji", "icon_value" to "🚀"),
            )
            assertEquals(HttpStatusCode.OK, patchedEmoji.status, patchedEmoji.body)
            assertEquals("icon", patchedEmoji.obj.str("prefix_mode"))
            assertEquals("emoji", patchedEmoji.obj.str("icon_kind"))
            assertEquals("🚀", patchedEmoji.obj.str("icon_value"))

            val fetched = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, fetched.status, fetched.body)
            assertEquals("🚀", fetched.obj.obj("board").str("icon_value"))
            val listed = client.req(HttpMethod.Get, "/boards", tok)
            val listedRow = listed.obj.arr("items").map { it.jsonObject }.first { it.str("id") == boardId }
            assertEquals("🚀", listedRow.str("icon_value"))

            val patchedColor = client.req(
                HttpMethod.Patch, "/boards/$boardId", tok,
                jsonBody("prefix_mode" to "color"),
            )
            assertEquals(HttpStatusCode.OK, patchedColor.status, patchedColor.body)
            assertEquals("color", patchedColor.obj.str("prefix_mode"))
            assertTrue(patchedColor.obj["icon_kind"] is JsonNull)
            assertTrue(patchedColor.obj["icon_value"] is JsonNull)

            val emojiCreated = createBoard(
                client, tok,
                jsonBody(
                    "name" to "Emoji Board",
                    "template" to "blank",
                    "prefix_mode" to "icon",
                    "icon_kind" to "emoji",
                    "icon_value" to "🎯",
                ),
            )
            assertEquals("icon", emojiCreated.obj.obj("board").str("prefix_mode"))
            assertEquals("🎯", emojiCreated.obj.obj("board").str("icon_value"))
            val emojiBoardId = emojiCreated.obj.obj("board").str("id")

            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("name" to "Bad", "prefix_mode" to "icon", "icon_value" to "🚀"),
                ),
                HttpStatusCode.BadRequest, "validation_error", "icon_kind must be emoji",
            )
            assertError(
                client.req(HttpMethod.Patch, "/boards/$emojiBoardId", tok, jsonBody("icon_kind" to null)),
                HttpStatusCode.BadRequest, "validation_error", "icon_kind must be emoji",
            )
            assertError(
                client.req(HttpMethod.Patch, "/boards/$emojiBoardId", tok, jsonBody("icon_value" to null)),
                HttpStatusCode.BadRequest, "validation_error", "icon_value cannot be empty",
            )
            assertError(
                client.req(HttpMethod.Patch, "/boards/$emojiBoardId", tok, jsonBody("prefix_mode" to null)),
                HttpStatusCode.BadRequest, "validation_error", "prefix_mode must be a string",
            )

            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "Bad", "prefix_mode" to "none")),
                HttpStatusCode.BadRequest, "validation_error", "prefix_mode must be color or icon",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("name" to "Bad", "prefix_mode" to "icon", "icon_kind" to "builtin", "icon_value" to "star"),
                ),
                HttpStatusCode.BadRequest, "validation_error", "icon_kind must be emoji",
            )
            assertError(
                client.req(
                    HttpMethod.Post, "/boards", tok,
                    jsonBody("name" to "Bad", "prefix_mode" to "icon", "icon_kind" to "emoji", "icon_value" to "abc"),
                ),
                HttpStatusCode.BadRequest, "validation_error", "emoji icon must be 1-2 characters",
            )

            val imported = client.req(
                HttpMethod.Post, "/import/trello", tok,
                """{"trello_board":{"name":"Imported Trello","lists":[],"cards":[]},"name":"Imported Emoji","prefix_mode":"icon","icon_kind":"emoji","icon_value":"📌"}""",
            )
            assertEquals(HttpStatusCode.Created, imported.status, imported.body)
            assertEquals("icon", imported.obj.obj("board").str("prefix_mode"))
            assertEquals("📌", imported.obj.obj("board").str("icon_value"))
        }
    }


    @Test
    fun agendaAggregatesOverdueTodayRemindersAndExcludesDoneOrArchived() {
        val user = uniqueUser("agenda")
        val other = uniqueUser("agenda_other")
        val tok = token(user)
        val otherTok = token(other)
        val now = UtcTime.nowEpochSeconds()
        val overdue = UtcTime.formatUtcIsoEpoch(now - 3_600L)
        val laterToday = UtcTime.formatUtcIsoEpoch(now + 3_600L)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Agenda Board", "template" to "blank", "theme_accent" to "#2563EB"))
            val boardId = board.obj.obj("board").str("id")
            val todoLane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Todo"))
            val doneLane = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Done", "is_done" to true),
            )
            val todoId = todoLane.obj.str("id")
            val doneId = doneLane.obj.str("id")
            val tag = client.req(HttpMethod.Post, "/boards/$boardId/tags", tok, jsonBody("name" to "urgent", "color" to "#EF4444"))
            val tagId = tag.obj.str("id")

            val overdueCard = client.req(
                HttpMethod.Post, "/lanes/$todoId/cards", tok,
                jsonBody("title" to "Overdue card"),
            ).obj.obj("card").str("id")
            client.req(
                HttpMethod.Patch, "/cards/$overdueCard", tok,
                jsonBody("due_at" to overdue, "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId)))),
            )
            val todayCard = client.req(
                HttpMethod.Post, "/lanes/$todoId/cards", tok,
                jsonBody("title" to "Today card"),
            ).obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$todayCard", tok, jsonBody("due_at" to laterToday))
            val doneReminderCard = client.req(
                HttpMethod.Post, "/lanes/$doneId/cards", tok,
                jsonBody("title" to "Done with reminder"),
            ).obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$doneReminderCard", tok, jsonBody("due_at" to overdue))
            val doneNoReminderCard = client.req(
                HttpMethod.Post, "/lanes/$doneId/cards", tok,
                jsonBody("title" to "Done without reminder"),
            ).obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$doneNoReminderCard", tok, jsonBody("due_at" to overdue))
            val archivedCard = client.req(
                HttpMethod.Post, "/lanes/$todoId/cards", tok,
                jsonBody("title" to "Archived card"),
            ).obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$archivedCard", tok, jsonBody("due_at" to overdue, "is_archived" to true))
            val reminder = client.req(
                HttpMethod.Post, "/cards/$todayCard/reminders", tok,
                jsonBody("trigger_at" to overdue, "kind" to "custom"),
            ).obj.str("id")
            client.req(
                HttpMethod.Post, "/reminders/$reminder/snooze", tok,
                jsonBody("snoozed_until" to laterToday),
            )
            client.req(
                HttpMethod.Post, "/cards/$doneReminderCard/reminders", tok,
                jsonBody("trigger_at" to overdue, "kind" to "custom"),
            )

            val agenda = client.req(HttpMethod.Get, "/agenda?tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, agenda.status, agenda.body)
            val cards = agenda.obj.arr("cards").map { it.jsonObject }
            val titles = cards.map { it.obj("card").str("title") }.toSet()
            assertTrue("Overdue card" in titles, agenda.body)
            assertTrue("Today card" in titles, agenda.body)
            assertTrue("Done with reminder" in titles, agenda.body)
            assertFalse("Done without reminder" in titles, agenda.body)
            assertFalse("Archived card" in titles, agenda.body)
            val overdueRow = cards.single { it.obj("card").str("title") == "Overdue card" }
            assertEquals("Agenda Board", overdueRow.str("board_name"))
            assertEquals("#2563EB", overdueRow.str("board_theme_accent"))
            assertEquals("Todo", overdueRow.str("lane_name"))
            assertEquals(doneId, overdueRow.str("done_lane_id"))
            assertEquals(listOf("urgent"), overdueRow.arr("tags").map { it.jsonObject.str("name") })
            val reminders = agenda.obj.arr("reminders").map { it.jsonObject }
            assertTrue(reminders.any { it.obj("reminder").str("id") == reminder })
            assertTrue(reminders.any { it.obj("reminder").str("card_id") == doneReminderCard })
            assertTrue(agenda.obj.int("overdue_count") >= 1)
            assertTrue(agenda.obj.int("today_count") >= 1)

            val otherAgenda = client.req(HttpMethod.Get, "/agenda?tz_offset_minutes=0", otherTok)
            assertEquals(HttpStatusCode.OK, otherAgenda.status, otherAgenda.body)
            assertTrue(otherAgenda.obj.arr("cards").isEmpty())
            assertTrue(otherAgenda.obj.arr("reminders").isEmpty())

            assertError(
                client.req(HttpMethod.Get, "/agenda?tz_offset_minutes=999", tok),
                HttpStatusCode.BadRequest, "bad_request", "invalid tz_offset_minutes",
            )
            assertError(
                client.req(HttpMethod.Get, "/agenda?from=2026-01-02T00:00:00Z&to=2026-01-01T00:00:00Z", tok),
                HttpStatusCode.BadRequest, "validation_error", "to must be after from",
            )
            assertError(
                client.req(HttpMethod.Get, "/agenda?from=not-a-date", tok),
                HttpStatusCode.BadRequest, "invalid_timestamp", "timestamp must end with Z or ±HH:MM offset",
            )
            assertError(
                client.req(HttpMethod.Get, "/agenda?from=2024-01-01T00:00:00Z&to=2026-12-31T00:00:00Z", tok),
                HttpStatusCode.BadRequest, "validation_error", "agenda range exceeds 800 days",
            )
            val oneSidedTo = client.req(HttpMethod.Get, "/agenda?to=2099-01-01T00:00:00Z", tok)
            assertEquals(HttpStatusCode.OK, oneSidedTo.status, oneSidedTo.body)
            assertEquals("2099-01-01T00:00:00Z", oneSidedTo.obj.str("to"))
            val oneSidedFrom = client.req(HttpMethod.Get, "/agenda?from=2000-01-01T00:00:00Z", tok)
            assertEquals(HttpStatusCode.OK, oneSidedFrom.status, oneSidedFrom.body)
            assertEquals("2000-01-01T00:00:00Z", oneSidedFrom.obj.str("from"))
            assertFalse(oneSidedFrom.obj.bool("has_more"))

            // Soft-deleted lane cards and boards are excluded.
            val deletedLane = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Deleted lane"))
            val deletedLaneId = deletedLane.obj.str("id")
            val deletedLaneCard = client.req(HttpMethod.Post, "/lanes/$deletedLaneId/cards", tok, jsonBody("title" to "Deleted lane card"))
                .obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$deletedLaneCard", tok, jsonBody("due_at" to overdue))
            client.req(HttpMethod.Delete, "/lanes/$deletedLaneId?mode=delete_cards", tok)
            val secondBoard = createBoard(client, tok, jsonBody("name" to "Deleted board", "template" to "blank"))
            val secondBoardId = secondBoard.obj.obj("board").str("id")
            val secondLane = client.req(HttpMethod.Post, "/boards/$secondBoardId/lanes", tok, jsonBody("name" to "Lane"))
            val secondCard = client.req(HttpMethod.Post, "/lanes/${secondLane.obj.str("id")}/cards", tok, jsonBody("title" to "Deleted board card"))
                .obj.obj("card").str("id")
            client.req(HttpMethod.Patch, "/cards/$secondCard", tok, jsonBody("due_at" to overdue))
            client.req(HttpMethod.Delete, "/boards/$secondBoardId", tok)
            val afterDeletes = client.req(HttpMethod.Get, "/agenda?tz_offset_minutes=0", tok)
            val afterTitles = afterDeletes.obj.arr("cards").map { it.jsonObject.obj("card").str("title") }.toSet()
            assertFalse("Deleted lane card" in afterTitles, afterDeletes.body)
            assertFalse("Deleted board card" in afterTitles, afterDeletes.body)
        }
    }

    @Test
    fun duplicateCardAndTemplateFlowsRespectChecklistsRemindersAndAgenda() {
        val user = uniqueUser("tpl")
        val other = uniqueUser("tpl_other")
        val tok = token(user)
        val otherTok = token(other)
        val overdue = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 3_600L)
        withApp {
            val b1 = createBoard(client, tok, jsonBody("name" to "Source", "template" to "blank"))
            val b1Id = b1.obj.obj("board").str("id")
            val l1Id = client.req(HttpMethod.Post, "/boards/$b1Id/lanes", tok, jsonBody("name" to "Todo")).obj.str("id")
            val tagId = client.req(HttpMethod.Post, "/boards/$b1Id/tags", tok, jsonBody("name" to "sprint", "color" to "#6366F1")).obj.str("id")

            val srcCardId = client.req(
                HttpMethod.Post, "/lanes/$l1Id/cards", tok,
                jsonBody("title" to "Release checklist"),
            ).obj.obj("card").str("id")
            client.req(
                HttpMethod.Patch, "/cards/$srcCardId", tok,
                jsonBody(
                    "description_md" to "Ship notes",
                    "due_at" to overdue,
                    "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId))),
                ),
            )
            val clId = client.req(
                HttpMethod.Post, "/cards/$srcCardId/checklists", tok,
                jsonBody("text" to "Tag release"),
            ).obj.str("id")
            client.req(HttpMethod.Patch, "/checklists/$clId", tok, jsonBody("is_done" to true))
            client.req(
                HttpMethod.Post, "/cards/$srcCardId/reminders", tok,
                jsonBody("trigger_at" to overdue, "kind" to "custom"),
            )

            // Duplicate with defaults: unchecked checklist, due cleared, no reminders, tags copied on same board.
            val dupId = UuidV7.generate()
            val dupRes = client.req(
                HttpMethod.Post, "/cards/$srcCardId/duplicate", tok,
                jsonBody("id" to dupId),
            )
            assertEquals(HttpStatusCode.Created, dupRes.status, dupRes.body)
            val dupCard = dupRes.obj.obj("card")
            assertEquals(dupId, dupCard.str("id"))
            assertEquals("Release checklist (copy)", dupCard.str("title"))
            assertEquals("Ship notes", dupCard.str("description_md"))
            assertFalse(dupCard.bool("is_template"))
            assertTrue(dupCard["due_at"] == null || dupCard["due_at"] is JsonNull)
            assertEquals(listOf(tagId), dupRes.obj.arr("tag_ids").map { it.jsonPrimitive.content })
            val dupChecklist = dupRes.obj.arr("checklist_items").map { it.jsonObject }
            assertEquals(1, dupChecklist.size)
            assertFalse(dupChecklist[0].bool("is_done"))
            val dupRems = kotlinx.serialization.json.Json.parseToJsonElement(
                client.req(HttpMethod.Get, "/cards/$dupId/reminders", tok).body,
            ).jsonArray
            assertTrue(dupRems.isEmpty(), "Reminders must never be copied")

            // Idempotent replay returns 200 OK with same card.
            val replay = client.req(HttpMethod.Post, "/cards/$srcCardId/duplicate", tok, jsonBody("id" to dupId))
            assertEquals(HttpStatusCode.OK, replay.status, replay.body)

            // Tenant isolation: another user cannot duplicate source card.
            assertError(
                client.req(HttpMethod.Post, "/cards/$srcCardId/duplicate", otherTok, jsonBody("title" to "Steal")),
                HttpStatusCode.NotFound, "not_found", "resource not found",
            )

            // Cross-board duplicate does NOT leak source board tags.
            val b2Id = createBoard(client, tok, jsonBody("name" to "Target", "template" to "blank")).obj.obj("board").str("id")
            val l2Id = client.req(HttpMethod.Post, "/boards/$b2Id/lanes", tok, jsonBody("name" to "Backlog")).obj.str("id")
            val cross = client.req(
                HttpMethod.Post, "/cards/$srcCardId/duplicate", tok,
                jsonBody("target_lane_id" to l2Id, "keep_checklist_state" to true, "include_description" to false),
            )
            assertEquals(HttpStatusCode.Created, cross.status, cross.body)
            assertTrue(cross.obj.arr("tag_ids").isEmpty())
            assertEquals("", cross.obj.obj("card").str("description_md"))
            assertTrue(cross.obj.arr("checklist_items").single().jsonObject.bool("is_done"))

            // Mark source card as template -> excluded from Agenda.
            val tplPatch = client.req(HttpMethod.Patch, "/cards/$srcCardId", tok, jsonBody("is_template" to true))
            assertEquals(HttpStatusCode.OK, tplPatch.status, tplPatch.body)
            assertTrue(tplPatch.obj.obj("card").bool("is_template"))
            val agendaAfter = client.req(HttpMethod.Get, "/agenda?tz_offset_minutes=0", tok)
            val agendaCardIds = agendaAfter.obj.arr("cards").map { it.jsonObject.obj("card").str("id") }
            assertFalse(srcCardId in agendaCardIds, agendaAfter.body)

            // Verify board description & pattern background create/patch/validation + GET /boards/{id} is_template.
            val bgBoard = createBoard(
                client, tok,
                jsonBody("name" to "Grid Board", "description" to "Sprint backlog", "template" to "blank", "background_preset" to "grid"),
            )
            val bgBoardId = bgBoard.obj.obj("board").str("id")
            assertEquals("grid", bgBoard.obj.obj("board").str("background_preset"))
            assertEquals("Sprint backlog", bgBoard.obj.obj("board").str("description"))
            val bgGet = client.req(HttpMethod.Get, "/boards/$bgBoardId", tok)
            assertEquals("grid", bgGet.obj.obj("board").str("background_preset"))
            assertEquals("Sprint backlog", bgGet.obj.obj("board").str("description"))
            val bgPatch = client.req(
                HttpMethod.Patch, "/boards/$bgBoardId", tok,
                jsonBody("background_preset" to "waves", "description" to "Updated backlog notes"),
            )
            assertEquals(HttpStatusCode.OK, bgPatch.status, bgPatch.body)
            assertEquals("waves", bgPatch.obj.str("background_preset"))
            assertEquals("Updated backlog notes", bgPatch.obj.str("description"))
            val crosshatchPatch = client.req(
                HttpMethod.Patch, "/boards/$bgBoardId", tok,
                jsonBody("background_preset" to "crosshatch"),
            )
            assertEquals(HttpStatusCode.OK, crosshatchPatch.status, crosshatchPatch.body)
            assertEquals("crosshatch", crosshatchPatch.obj.str("background_preset"))
            val bgReset = client.req(HttpMethod.Patch, "/boards/$bgBoardId", tok, """{"background_preset":null,"description":null}""")
            assertEquals(HttpStatusCode.OK, bgReset.status, bgReset.body)
            assertEquals("default", bgReset.obj.str("background_preset"))
            assertEquals("", bgReset.obj.str("description"))
            assertError(
                client.req(HttpMethod.Patch, "/boards/$bgBoardId", tok, jsonBody("background_preset" to "deep_forest")),
                HttpStatusCode.BadRequest, "validation_error", "invalid background_preset",
            )
            assertError(
                client.req(HttpMethod.Patch, "/boards/$bgBoardId", tok, jsonBody("description" to "a".repeat(501))),
                HttpStatusCode.BadRequest, "validation_error", "board description exceeds maximum length",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "BadBg", "template" to "blank", "background_preset" to "neon_gif")),
                HttpStatusCode.BadRequest, "validation_error", "invalid background_preset",
            )
            assertError(
                client.req(HttpMethod.Post, "/boards", tok, jsonBody("name" to "BadDesc", "template" to "blank", "description" to "a".repeat(501))),
                HttpStatusCode.BadRequest, "validation_error", "board description exceeds maximum length",
            )
            val detailWithTemplate = client.req(HttpMethod.Get, "/boards/$b1Id", tok)
            val templateCards = detailWithTemplate.obj.arr("cards").filter { it.jsonObject.obj("card").str("id") == srcCardId }
            assertEquals(1, templateCards.size)
            assertTrue(templateCards.single().jsonObject.obj("card").bool("is_template"))
        }
    }


    @Test
    fun exportIncludesStructuredDataAndIsTenantScoped() {
        val user = uniqueUser("export")
        val other = uniqueUser("export_other")
        val tok = token(user)
        val otherTok = token(other)
        val due = "2026-12-29T10:00:00Z"
        withApp {
            val board = createBoard(
                client, tok,
                jsonBody("name" to "Export Board", "description" to "Board export note", "template" to "blank", "background_preset" to "dot_grid"),
            )
            val boardId = board.obj.obj("board").str("id")
            val lane = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok,
                jsonBody("name" to "Work", "accent_color" to "#2563EB", "wip_limit" to 3, "is_done" to true),
            )
            assertEquals(HttpStatusCode.Created, lane.status, lane.body)
            val laneId = lane.obj.str("id")
            val tag = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", tok,
                jsonBody("name" to "urgent", "color" to "#DC2626"),
            )
            assertEquals(HttpStatusCode.Created, tag.status, tag.body)
            val tagId = tag.obj.str("id")
            val cardResp = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok,
                jsonBody("id" to UuidV7.generate(), "title" to "Ship \"export\""),
            )
            assertEquals(HttpStatusCode.Created, cardResp.status, cardResp.body)
            val cardId = cardResp.obj.obj("card").str("id")
            val patch = client.req(
                HttpMethod.Patch, "/cards/$cardId", tok,
                jsonBody(
                    "description_md" to "Line1\nLine2",
                    "due_at" to due,
                    "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId))),
                ),
            )
            assertEquals(HttpStatusCode.OK, patch.status, patch.body)
            val checklist = client.req(
                HttpMethod.Post, "/cards/$cardId/checklists", tok,
                jsonBody("text" to "Step 1"),
            )
            assertEquals(HttpStatusCode.Created, checklist.status, checklist.body)
            val reminder = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("trigger_at" to due, "kind" to "custom", "repeat_rule" to "daily", "tz_offset_minutes" to 420),
            )
            assertEquals(HttpStatusCode.Created, reminder.status, reminder.body)
            val focus = client.req(
                HttpMethod.Post, "/cards/$cardId/focus-sessions", tok,
                jsonBody(
                    "id" to UuidV7.generate(),
                    "started_at" to "2026-12-28T10:00:00Z",
                    "ended_at" to "2026-12-28T10:25:00Z",
                    "planned_seconds" to 1500,
                    "focused_seconds" to 1500,
                ),
            )
            assertEquals(HttpStatusCode.Created, focus.status, focus.body)

            val archivedId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Archived"),
            ).obj.obj("card").str("id")
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$archivedId", tok, jsonBody("is_archived" to true)).status,
            )
            val deletedId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Deleted"),
            ).obj.obj("card").str("id")
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$deletedId", tok).status)
            val templateId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Template"),
            ).obj.obj("card").str("id")
            val hiddenChecklistId = client.req(
                HttpMethod.Post, "/cards/$cardId/checklists", tok, jsonBody("text" to "Hidden step"),
            ).obj.str("id")
            val hiddenReminderId = client.req(
                HttpMethod.Post, "/cards/$cardId/reminders", tok,
                jsonBody("trigger_at" to "2026-12-30T10:00:00Z", "kind" to "custom"),
            ).obj.str("id")
            val hiddenLaneId = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Hidden lane"),
            ).obj.str("id")
            client.req(
                HttpMethod.Post, "/lanes/$hiddenLaneId/cards", tok, jsonBody("title" to "Hidden task"),
            )
            val hiddenTagId = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", tok,
                jsonBody("name" to "hidden", "color" to "#111111"),
            ).obj.str("id")
            val hiddenBoardId = createBoard(
                client, tok, jsonBody("name" to "Hidden Board", "template" to "blank"),
            ).obj.obj("board").str("id")
            dataSource.connection.use { c ->
                fun update(sql: String, vararg ids: String) {
                    c.prepareStatement(sql).use { st ->
                        ids.forEachIndexed { i, id -> st.setString(i + 1, id) }
                        assertEquals(1, st.executeUpdate())
                    }
                }
                update("UPDATE cards SET is_template = TRUE WHERE id = ?::uuid", templateId)
                update("UPDATE checklist_items SET deleted_at = NOW() WHERE id = ?::uuid", hiddenChecklistId)
                update("UPDATE reminders SET deleted_at = NOW() WHERE id = ?::uuid", hiddenReminderId)
                update("UPDATE lanes SET deleted_at = NOW() WHERE id = ?::uuid", hiddenLaneId)
                update("UPDATE tags SET deleted_at = NOW() WHERE id = ?::uuid", hiddenTagId)
                update("UPDATE boards SET deleted_at = NOW() WHERE id = ?::uuid", hiddenBoardId)
            }

            val resp = client.req(HttpMethod.Get, "/me/export", tok)
            assertEquals(HttpStatusCode.OK, resp.status, resp.body)
            assertTrue(resp.headers?.get(HttpHeaders.ContentType).orEmpty().startsWith("application/json"))
            assertTrue(
                resp.headers?.get(HttpHeaders.ContentDisposition).orEmpty().contains("attachment; filename=\"vabotham-export-"),
                resp.headers?.get(HttpHeaders.ContentDisposition).orEmpty(),
            )
            assertTrue(resp.headers?.get(HttpHeaders.CacheControl).orEmpty().contains("no-store"))
            val root = resp.obj
            assertEquals("vabotham.export", root.str("format"))
            assertEquals(1, root.int("schema_version"))
            assertTrue(root.str("exported_at").endsWith("Z"))
            assertEquals("$user@example.test", root.obj("account").str("email"))
            val exportedBoard = root.arr("boards").single().jsonObject
            assertEquals(boardId, exportedBoard.str("id"))
            assertEquals("Export Board", exportedBoard.str("name"))
            assertEquals("Board export note", exportedBoard.str("description"))
            assertEquals("dot_grid", exportedBoard.str("background_preset"))
            assertEquals("urgent", exportedBoard.arr("tags").single().jsonObject.str("name"))
            val exportedLane = exportedBoard.arr("lists").single().jsonObject
            assertEquals(laneId, exportedLane.str("id"))
            assertEquals(3, exportedLane.int("wip_limit"))
            assertTrue(exportedLane.bool("is_done"))
            val tasks = exportedLane.arr("tasks")
            assertEquals(3, tasks.size)
            val task = tasks.first { it.jsonObject.str("id") == cardId }.jsonObject
            assertEquals("Ship \"export\"", task.str("title"))
            assertEquals("Line1\nLine2", task.str("description_md"))
            assertEquals(due, task.str("due_at"))
            assertFalse(task["completed_at"] is JsonNull)
            assertEquals(listOf(tagId), task.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals("Step 1", task.arr("checklist_items").single().jsonObject.str("text"))
            val templateTask = tasks.first { it.jsonObject.str("id") == templateId }.jsonObject
            assertTrue(templateTask.bool("is_template"))
            assertFalse(tasks.any { it.jsonObject.str("title") == "Hidden task" })
            val exportedReminder = task.arr("reminders").single().jsonObject
            assertEquals("daily", exportedReminder.str("repeat_rule"))
            assertEquals(420, exportedReminder.int("tz_offset_minutes"))
            val archivedTask = tasks.first { it.jsonObject.str("id") == archivedId }.jsonObject
            assertTrue(archivedTask.bool("is_archived"))
            assertFalse(tasks.any { it.jsonObject.str("id") == deletedId })
            val exportedFocus = root.arr("focus_sessions").single().jsonObject
            assertEquals(cardId, exportedFocus.str("task_id"))
            assertEquals("Ship \"export\"", exportedFocus.str("task_title"))
            assertEquals(1500, exportedFocus.int("focused_seconds"))

            val otherResp = client.req(HttpMethod.Get, "/me/export", otherTok)
            assertEquals(HttpStatusCode.OK, otherResp.status, otherResp.body)
            assertTrue(otherResp.obj.arr("boards").isEmpty())
            assertEquals("$other@example.test", otherResp.obj.obj("account").str("email"))

            val unauth = client.req(HttpMethod.Get, "/me/export")
            assertEquals(HttpStatusCode.Unauthorized, unauth.status)
        }
    }

    @Test
    fun exportRateLimitUsesPersistedRollingWindow() {
        val user = uniqueUser("export_rate")
        val tok = token(user)
        withApp {
            repeat(3) { i ->
                val r = client.req(HttpMethod.Get, "/me/export", tok)
                assertEquals(HttpStatusCode.OK, r.status, "request $i: ${r.body}")
            }
            val blocked = client.req(HttpMethod.Get, "/me/export", tok)
            assertError(
                blocked,
                HttpStatusCode.TooManyRequests,
                "export_rate_limited",
                "export limit reached, please try again later",
            )
            val retry = blocked.headers?.get(HttpHeaders.RetryAfter)?.toLongOrNull() ?: 0L
            assertTrue(retry in 1..3600, "retry after was $retry")
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(3L, rs.getLong(1))
                    }
                }
                c.prepareStatement("UPDATE export_requests SET requested_at = NOW() - INTERVAL '61 minutes' WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeUpdate()
                }
            }
            val afterWindow = client.req(HttpMethod.Get, "/me/export", tok)
            assertEquals(HttpStatusCode.OK, afterWindow.status, afterWindow.body)
        }
    }

    @Test
    fun exportTooLargeIsRejectedBeforeRecordingRequest() {
        val user = uniqueUser("export_big")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Big Export", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Work")).obj.str("id")
            dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, is_archived, created_at, updated_at) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, 'Big', repeat('x', 40000), 'a', FALSE, NOW(), NOW() " +
                        "FROM generate_series(1, 700)",
                ).use { st ->
                    st.setString(1, user)
                    st.setString(2, boardId)
                    st.setString(3, laneId)
                    st.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Get, "/me/export", tok),
                HttpStatusCode.PayloadTooLarge,
                "export_too_large",
                "export exceeds the maximum size for in-app download",
            )
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(0L, rs.getLong(1))
                    }
                }
            }
        }
    }


    @Test
    fun exportControlCharactersCountTowardSizeCap() {
        val user = uniqueUser("export_ctrl")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Ctrl Export", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Work")).obj.str("id")
            dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, is_archived, created_at, updated_at) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, ?::uuid, 'Ctrl', repeat(chr(1), 10000), 'a', FALSE, NOW(), NOW() " +
                        "FROM generate_series(1, 600)",
                ).use { st ->
                    st.setString(1, user)
                    st.setString(2, boardId)
                    st.setString(3, laneId)
                    st.executeUpdate()
                }
            }
            assertError(
                client.req(HttpMethod.Get, "/me/export", tok),
                HttpStatusCode.PayloadTooLarge,
                "export_too_large",
                "export exceeds the maximum size for in-app download",
            )
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(0L, rs.getLong(1))
                    }
                }
            }
        }
    }

    @Test
    fun exportNormalTextUsesEscapedSizeNotDoubleCount() {
        val user = uniqueUser("export_text")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Text Export", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Work")).obj.str("id")
            dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, is_archived, created_at, updated_at) " +
                        "VALUES (gen_random_uuid(), ?, ?::uuid, ?::uuid, 'Large', repeat('x', 13500000), 'a', FALSE, NOW(), NOW())",
                ).use { st ->
                    st.setString(1, user)
                    st.setString(2, boardId)
                    st.setString(3, laneId)
                    st.executeUpdate()
                }
            }
            val resp = client.req(HttpMethod.Get, "/me/export", tok)
            assertEquals(HttpStatusCode.OK, resp.status)
            assertTrue(resp.body.length > 13_500_000)
        }
    }

    @Test
    fun exportPrunesStaleRateLimitRowsAcrossUsers() {
        val user = uniqueUser("export_prune")
        val tok = token(user)
        val other = uniqueUser("export_prune_other")
        withApp {
            dataSource.connection.use { c ->
                c.prepareStatement(
                    "INSERT INTO export_requests (id, user_id, requested_at) VALUES " +
                        "(gen_random_uuid(), ?, NOW() - INTERVAL '25 hours'), " +
                        "(gen_random_uuid(), ?, NOW() - INTERVAL '30 minutes')",
                ).use { st ->
                    st.setString(1, other)
                    st.setString(2, other)
                    st.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.OK, client.req(HttpMethod.Get, "/me/export", tok).status)
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, other)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(1L, rs.getLong(1))
                    }
                }
            }
        }
    }

    @Test
    fun exportStreamAbortReleasesRateLimitReservation() {
        val user = uniqueUser("export_abort")
        val tok = token(user)
        var hookCalled = false
        withApp(
            exportAfterPreflight = {
                hookCalled = true
                dataSource.connection.use { c ->
                    c.prepareStatement(
                        "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, is_archived, created_at, updated_at) " +
                            "SELECT gen_random_uuid(), ?, b.id, l.id, 'Huge', repeat('x', 30000000), 'a', FALSE, NOW(), NOW() " +
                            "FROM boards b JOIN lanes l ON l.board_id = b.id AND l.user_id = b.user_id " +
                            "WHERE b.user_id = ? AND b.deleted_at IS NULL AND l.deleted_at IS NULL LIMIT 1",
                    ).use { st ->
                        st.setString(1, user)
                        st.setString(2, user)
                        st.executeUpdate()
                    }
                }
            },
        ) {
            val board = createBoard(client, tok, jsonBody("name" to "Abort Export", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Work"))
            try {
                client.req(HttpMethod.Get, "/me/export", tok)
            } catch (_: Throwable) {
                // The oversized stream is aborted after headers; the quota reservation must be released.
            }
            assertTrue(hookCalled)
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(0L, rs.getLong(1))
                    }
                }
            }
        }
    }

    @Test
    fun laneDeleteRejectsNonJsonBodyWithoutDeletingCards() {
        val user = uniqueUser("lane_ct")
        val tok = token(user)
        withApp {
            val board = createBoard(
                client, tok,
                jsonBody("name" to "Lane CT", "template" to "classic_kanban"),
            )
            val lanes = board.obj.arr("lanes")
            val laneId = lanes[0].jsonObject.str("id")
            val targetLaneId = lanes[1].jsonObject.str("id")
            val created = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Keep Me"))
            assertEquals(HttpStatusCode.Created, created.status, created.body)
            val cardId = created.obj.obj("card").str("id")

            val moveBody = jsonBody("mode" to "move_cards_to", "target_lane_id" to targetLaneId)
            val wrongType = client.req(
                HttpMethod.Delete, "/lanes/$laneId", tok,
                moveBody,
                headers = mapOf(HttpHeaders.ContentType to "text/plain"),
            )
            assertError(
                wrongType,
                HttpStatusCode.UnsupportedMediaType,
                "unsupported_media_type",
                "Content-Type must be application/json",
            )
            val binaryType = client.req(
                HttpMethod.Delete, "/lanes/$laneId", tok,
                "not json",
                headers = mapOf(HttpHeaders.ContentType to "application/octet-stream"),
            )
            assertError(
                binaryType,
                HttpStatusCode.UnsupportedMediaType,
                "unsupported_media_type",
                "Content-Type must be application/json",
            )
            val missingTypeResponse = client.request("/lanes/$laneId") {
                method = HttpMethod.Delete
                header(HttpHeaders.Authorization, "Bearer $tok")
                setBody(object : OutgoingContent.ReadChannelContent() {
                    override val contentType: ContentType? = null
                    override fun readFrom() = ByteReadChannel(moveBody.toByteArray())
                })
            }
            assertError(
                Resp(missingTypeResponse.status, missingTypeResponse.bodyAsText(), missingTypeResponse.headers),
                HttpStatusCode.UnsupportedMediaType,
                "unsupported_media_type",
                "Content-Type must be application/json",
            )

            val survivingCard = client.req(HttpMethod.Get, "/cards/$cardId", tok)
            assertEquals(HttpStatusCode.OK, survivingCard.status, survivingCard.body)
            val boardAfter = client.req(HttpMethod.Get, "/boards/${board.obj.obj("board").str("id")}", tok)
            assertEquals(HttpStatusCode.OK, boardAfter.status, boardAfter.body)
            assertTrue(boardAfter.obj.arr("lanes").any { it.jsonObject.str("id") == laneId })
            val boardCard = boardAfter.obj.arr("cards").map { it.jsonObject }
                .single { it.obj("card").str("id") == cardId }
            assertEquals(laneId, boardCard.obj("card").str("lane_id"))
        }
    }
    @Test
    fun laneDeleteRejectsSameTargetLaneRegardlessOfUuidCase() {
        val user = uniqueUser("lane_case")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Lane Case", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Source")).obj.str("id")
            val targetLaneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Target")).obj.str("id")
            val cardId = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Keep Active"))
                .obj.obj("card").str("id")

            assertError(
                client.req(
                    HttpMethod.Delete,
                    "/lanes/${laneId.lowercase()}",
                    tok,
                    jsonBody("mode" to "move_cards_to", "target_lane_id" to laneId.uppercase()),
                ),
                HttpStatusCode.BadRequest,
                "bad_request",
                "target lane must differ from deleted lane",
            )

            val boardAfter = client.req(HttpMethod.Get, "/boards/$boardId", tok)
            assertEquals(HttpStatusCode.OK, boardAfter.status, boardAfter.body)
            assertTrue(boardAfter.obj.arr("lanes").any { it.jsonObject.str("id") == laneId })
            assertTrue(boardAfter.obj.arr("lanes").any { it.jsonObject.str("id") == targetLaneId })
            val cardAfter = boardAfter.obj.arr("cards").map { it.jsonObject }
                .single { it.obj("card").str("id") == cardId }
            assertEquals(laneId, cardAfter.obj("card").str("lane_id"))
        }
    }

    @Test
    fun reminderListUsesUserQuotaAndExcludesArchivedCards() {
        val user = uniqueUser("rem_quota_list")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Reminder List", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane")).obj.str("id")
            val activeCardId = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Active"))
                .obj.obj("card").str("id")
            val archivedCardId = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Archived"))
                .obj.obj("card").str("id")

            dataSource.connection.use { conn ->
                conn.prepareStatement(
                    "INSERT INTO reminders (id, user_id, card_id, kind, trigger_at) " +
                        "SELECT gen_random_uuid(), ?, ?::uuid, 'custom', '2030-01-02T09:00:00Z'::timestamptz " +
                        "FROM generate_series(1, 205) i",
                ).use { ps ->
                    ps.setString(1, user)
                    ps.setString(2, activeCardId)
                    ps.executeUpdate()
                }
            }
            val archivedReminderId = client.req(
                HttpMethod.Post,
                "/cards/$archivedCardId/reminders",
                tok,
                jsonBody("trigger_at" to "2030-01-01T09:00:00Z"),
            ).obj.str("id")
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$archivedCardId", tok, jsonBody("is_archived" to true)).status,
            )

            val active = client.req(HttpMethod.Get, "/reminders", tok)
            assertEquals(HttpStatusCode.OK, active.status, active.body)
            assertEquals(205, active.arr.size, "all active reminders up to user quota must be returned")
            assertFalse(active.arr.any { it.jsonObject.str("id") == archivedReminderId })
            val cardReminders = client.req(HttpMethod.Get, "/cards/$archivedCardId/reminders", tok)
            assertEquals(1, cardReminders.arr.size)
        }
    }

    @Test
    fun templateCardsRejectRemindersAndKeepInvariants() {
        val user = uniqueUser("tpl_inv")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Template Invariants", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane")).obj.str("id")
            val cardId = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Reusable"))
                .obj.obj("card").str("id")
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("due_at" to "2030-01-01T09:00:00Z")).status,
            )
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post,
                    "/cards/$cardId/reminders",
                    tok,
                    jsonBody("trigger_at" to "2030-01-01T08:30:00Z"),
                ).status,
            )

            val asTemplate = client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_template" to true))
            assertEquals(HttpStatusCode.OK, asTemplate.status, asTemplate.body)
            assertTrue(asTemplate.obj.obj("card").bool("is_template"))
            assertTrue(asTemplate.obj.obj("card")["due_at"] is JsonNull)
            assertEquals(0, client.req(HttpMethod.Get, "/reminders", tok).arr.size)
            dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT dismissed_at IS NOT NULL FROM reminders WHERE card_id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertTrue(rs.getBoolean(1), "template conversion must dismiss active reminders")
                    }
                }
            }

            val dueReset = client.req(
                HttpMethod.Patch,
                "/cards/$cardId",
                tok,
                jsonBody("due_at" to "2030-02-01T09:00:00Z"),
            )
            assertEquals(HttpStatusCode.OK, dueReset.status, dueReset.body)
            assertTrue(dueReset.obj.obj("card")["due_at"] is JsonNull)

            assertError(
                client.req(
                    HttpMethod.Post,
                    "/cards/$cardId/reminders",
                    tok,
                    jsonBody("trigger_at" to "2030-02-01T08:30:00Z"),
                ),
                HttpStatusCode.BadRequest,
                "validation_error",
                "reminders cannot be created for template cards",
            )

            val doneLaneId = client.req(
                HttpMethod.Post,
                "/boards/$boardId/lanes",
                tok,
                jsonBody("name" to "Done", "is_done" to true),
            ).obj.str("id")
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Post, "/cards/$cardId/move", tok, jsonBody("target_lane_id" to doneLaneId)).status,
            )
            dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT completed_at IS NULL FROM cards WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertTrue(rs.getBoolean(1), "moving a template into Done must not stamp completed_at")
                    }
                }
            }
        }
    }

    @Test
    fun completedAtMaintainedForSampleTrelloAndPatchPaths() {
        val user = uniqueUser("completed_paths")
        val tok = token(user)
        withApp {
            val sampleBoard = createBoard(
                client,
                tok,
                jsonBody(
                    "name" to "Sample Done",
                    "template" to "classic_kanban",
                    "include_sample_cards" to true,
                ),
            )
            val sampleBoardId = sampleBoard.obj.obj("board").str("id")
            val sampleStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$sampleBoardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, sampleStats.status, sampleStats.body)
            assertEquals(1, sampleStats.obj.obj("summary").int("completed_cards_count"))

            val imported = client.req(
                HttpMethod.Post,
                "/import/trello",
                tok,
                """{"trello_board":{"name":"Imported Done","lists":[{"id":"l1","name":"Done"}],"cards":[{"id":"c1","name":"Done task","idList":"l1"}]}}""",
            )
            assertEquals(HttpStatusCode.Created, imported.status, imported.body)
            val importedBoardId = imported.obj.obj("board").str("id")
            val importedStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$importedBoardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, importedStats.status, importedStats.body)
            assertEquals(1, importedStats.obj.obj("summary").int("completed_cards_count"))

            val board = createBoard(client, tok, jsonBody("name" to "Repair Done", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val doneLaneId = client.req(
                HttpMethod.Post,
                "/boards/$boardId/lanes",
                tok,
                jsonBody("name" to "Done", "is_done" to true),
            ).obj.str("id")
            val cardId = client.req(HttpMethod.Post, "/lanes/$doneLaneId/cards", tok, jsonBody("title" to "Repair"))
                .obj.obj("card").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET completed_at = NULL WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    assertEquals(1, ps.executeUpdate())
                }
            }
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("title" to "Repair Done")).status,
            )
            val repairedStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, repairedStats.status, repairedStats.body)
            assertEquals(1, repairedStats.obj.obj("summary").int("completed_cards_count"))

            // Template -> active transition in a Done lane restores completed_at.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_template" to true)).status,
            )
            dataSource.connection.use { conn ->
                conn.prepareStatement("SELECT completed_at IS NULL FROM cards WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertTrue(rs.getBoolean(1))
                    }
                }
            }
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_template" to false)).status,
            )
            val reactivatedStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, reactivatedStats.status, reactivatedStats.body)
            assertEquals(1, reactivatedStats.obj.obj("summary").int("completed_cards_count"))

            // Unarchiving a Done-lane card with missing completed_at repairs it too.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to true)).status,
            )
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET completed_at = NULL WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    assertEquals(1, ps.executeUpdate())
                }
            }
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to false)).status,
            )
            val unarchivedStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, unarchivedStats.status, unarchivedStats.body)
            assertEquals(1, unarchivedStats.obj.obj("summary").int("completed_cards_count"))

            // Card restore re-derives completed_at from the active Done lane.
            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$cardId", tok, jsonBody("is_archived" to false)).status,
            )
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET completed_at = NULL WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, cardId)
                    assertEquals(1, ps.executeUpdate())
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/cards/$cardId", tok).status)
            assertEquals(HttpStatusCode.OK, client.req(HttpMethod.Post, "/cards/$cardId/restore", tok).status)
            val restoredCardStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$boardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, restoredCardStats.status, restoredCardStats.body)
            assertEquals(1, restoredCardStats.obj.obj("summary").int("completed_cards_count"))

            // Board restore re-derives completed_at for restored Done-lane cards.
            val restoreBoard = createBoard(client, tok, jsonBody("name" to "Restore Done Board", "template" to "blank"))
            val restoreBoardId = restoreBoard.obj.obj("board").str("id")
            val restoreDoneLaneId = client.req(
                HttpMethod.Post,
                "/boards/$restoreBoardId/lanes",
                tok,
                jsonBody("name" to "Done", "is_done" to true),
            ).obj.str("id")
            val restoreCardId = client.req(HttpMethod.Post, "/lanes/$restoreDoneLaneId/cards", tok, jsonBody("title" to "Restore Me"))
                .obj.obj("card").str("id")
            dataSource.connection.use { conn ->
                conn.prepareStatement("UPDATE cards SET completed_at = NULL WHERE id = ?::uuid").use { ps ->
                    ps.setString(1, restoreCardId)
                    assertEquals(1, ps.executeUpdate())
                }
            }
            assertEquals(HttpStatusCode.NoContent, client.req(HttpMethod.Delete, "/boards/$restoreBoardId", tok).status)
            assertEquals(HttpStatusCode.OK, client.req(HttpMethod.Post, "/boards/$restoreBoardId/restore", tok).status)
            val restoredBoardStats = client.req(HttpMethod.Get, "/focus-stats?board_id=$restoreBoardId&tz_offset_minutes=0", tok)
            assertEquals(HttpStatusCode.OK, restoredBoardStats.status, restoredBoardStats.body)
            assertEquals(1, restoredBoardStats.obj.obj("summary").int("completed_cards_count"))
        }
    }

    @Test
    fun duplicateCardTitleRespectsUtf8ByteLimit() {
        val user = uniqueUser("dup_bytes")
        val tok = token(user)
        withApp {
            val board = createBoard(client, tok, jsonBody("name" to "Dup Bytes", "template" to "blank"))
            val boardId = board.obj.obj("board").str("id")
            val laneId = client.req(HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Lane")).obj.str("id")
            val sourceTitle = "é".repeat(100)
            assertEquals(Validation.MAX_CARD_TITLE_LEN, Validation.utf8ByteLength(sourceTitle))
            val sourceId = client.req(HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to sourceTitle))
                .obj.obj("card").str("id")
            val duplicate = client.req(HttpMethod.Post, "/cards/$sourceId/duplicate", tok, jsonBody())
            assertEquals(HttpStatusCode.Created, duplicate.status, duplicate.body)
            val duplicateTitle = duplicate.obj.obj("card").str("title")
            val expectedBase = Validation.utf8Truncate(sourceTitle, Validation.MAX_CARD_TITLE_LEN - " (copy)".toByteArray().size)
            assertEquals(expectedBase + " (copy)", duplicateTitle)
            assertTrue(Validation.utf8ByteLength(duplicateTitle) <= Validation.MAX_CARD_TITLE_LEN)
        }
    }

    @Test
    fun boardCreateReplayReturnsFullSampleCards() {
        val user = uniqueUser("board_replay")
        val tok = token(user)
        withApp {
            val boardId = UuidV7.generate()
            val body = jsonBody(
                "id" to boardId,
                "name" to "Replay Samples",
                "template" to "classic_kanban",
                "include_sample_cards" to true,
            )
            val created = client.req(HttpMethod.Post, "/boards", tok, body)
            assertEquals(HttpStatusCode.Created, created.status, created.body)
            val createdCards = created.obj.arr("cards").map { it.jsonObject }.map { it.obj("card").str("id") }.toSet()
            assertEquals(4, createdCards.size)

            val replay = client.req(HttpMethod.Post, "/boards", tok, body)
            assertEquals(HttpStatusCode.OK, replay.status, replay.body)
            val replayCards = replay.obj.arr("cards").map { it.jsonObject }.map { it.obj("card").str("id") }.toSet()
            assertEquals(createdCards, replayCards)
            assertEquals(boardId, replay.obj.obj("board").str("id"))
        }
    }

    @Test
    fun exportCancellationDuringPreflightReleasesRateLimitReservation() {
        val user = uniqueUser("export_cancel_tx")
        val tok = token(user)
        val suffix = System.nanoTime().toString().takeLast(12)
        val fn = "test_export_slow_insert_$suffix"
        val trg = "test_export_slow_insert_trg_$suffix"
        dataSource.connection.use { c ->
            c.createStatement().use { st ->
                st.execute(
                    "CREATE OR REPLACE FUNCTION $fn() RETURNS trigger AS \$\$ " +
                        "BEGIN IF NEW.user_id = '$user' THEN PERFORM pg_sleep(0.4); END IF; RETURN NEW; END; " +
                        "\$\$ LANGUAGE plpgsql",
                )
                st.execute("CREATE TRIGGER $trg BEFORE INSERT ON export_requests FOR EACH ROW EXECUTE FUNCTION $fn()")
            }
        }
        try {
            withNettyServer { base ->
                val port = URI.create(base).port
                val lockConn = dataSource.connection
                lockConn.autoCommit = true
                try {
                    lockConn.prepareStatement(
                        "SELECT pg_advisory_lock(hashtext('export_requests'), hashtext(?))",
                    ).use { ps ->
                        ps.setString(1, user)
                        ps.executeQuery().use { rs -> assertTrue(rs.next()) }
                    }
                    val socket = Socket("127.0.0.1", port)
                    try {
                        val request = "GET /me/export HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$port\r\n" +
                            "Authorization: Bearer $tok\r\n" +
                            "Connection: close\r\n\r\n"
                        socket.getOutputStream().apply {
                            write(request.toByteArray(Charsets.UTF_8))
                            flush()
                        }
                        waitForDbLockWaiters(1)
                        socket.close()
                        Thread.sleep(250)
                        lockConn.prepareStatement(
                            "SELECT pg_advisory_unlock(hashtext('export_requests'), hashtext(?))",
                        ).use { ps ->
                            ps.setString(1, user)
                            ps.executeQuery().use { rs -> assertTrue(rs.next()) }
                        }
                    } finally {
                        try {
                            socket.close()
                        } catch (_: Exception) {
                        }
                    }
                    // Wait past the test insert trigger delay so the preflight transaction has committed
                    // before polling; a leaked reservation cannot be hidden by an early zero count.
                    Thread.sleep(700)
                } finally {
                    lockConn.close()
                }
                val deadline = System.currentTimeMillis() + 3_000L
                var remaining = -1L
                while (System.currentTimeMillis() < deadline) {
                    remaining = dataSource.connection.use { conn ->
                        conn.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { ps ->
                            ps.setString(1, user)
                            ps.executeQuery().use { rs ->
                                rs.next()
                                rs.getLong(1)
                            }
                        }
                    }
                    if (remaining == 0L) break
                    Thread.sleep(50)
                }
                assertEquals(0L, remaining, "cancelled preflight export must release its quota reservation")
            }
        } finally {
            dataSource.connection.use { c ->
                c.createStatement().use { st ->
                    st.execute("DROP TRIGGER IF EXISTS $trg ON export_requests")
                    st.execute("DROP FUNCTION IF EXISTS $fn()")
                }
            }
        }
    }

    @Test
    fun exportPreflightFailureReleasesRateLimitReservation() {
        val user = uniqueUser("export_fail")
        val tok = token(user)
        withApp(exportAfterPreflight = { error("preflight_probe_failure") }) {
            val failed = client.req(HttpMethod.Get, "/me/export", tok)
            assertEquals(HttpStatusCode.InternalServerError, failed.status, failed.body)
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT COUNT(*) FROM export_requests WHERE user_id = ?").use { st ->
                    st.setString(1, user)
                    st.executeQuery().use { rs ->
                        rs.next()
                        assertEquals(0L, rs.getLong(1))
                    }
                }
            }
        }
    }

    @Test
    fun readSnapshotUsesRepeatableReadAcrossMultipleReads() {
        val user = uniqueUser("read_snapshot")
        val tok = token(user)
        withApp {
            val boardId = createBoard(
                client,
                tok,
                jsonBody("name" to "Before", "template" to "blank"),
            ).obj.obj("board").str("id")
            val db = Db(dataSource)
            val observed = db.readSnapshot { conn ->
                val before = conn.query(
                    "SELECT name FROM boards WHERE id = \$1::uuid AND user_id = \$2",
                    boardId,
                    user,
                ).first().str("name")
                dataSource.connection.use { other ->
                    other.execute(
                        "UPDATE boards SET name = \$1, updated_at = \$2::timestamptz " +
                            "WHERE id = \$3::uuid AND user_id = \$4",
                        "After",
                        UtcTime.nowUtcIso(),
                        boardId,
                        user,
                    )
                }
                val after = conn.query(
                    "SELECT name FROM boards WHERE id = \$1::uuid AND user_id = \$2",
                    boardId,
                    user,
                ).first().str("name")
                before to after
            }
            assertEquals("Before" to "Before", observed)
        }
    }

    @Test
    fun extractedServicesExposeCompactSearchAndTemplateQueries() {
        val user = uniqueUser("service_query")
        val tok = token(user)
        val otherUser = uniqueUser("service_query_other")
        val otherTok = token(otherUser)
        withApp {
            val created = createBoard(client, tok, jsonBody("name" to "Query Board", "template" to "blank"))
            val boardId = created.obj.obj("board").str("id")
            val longDescription = "d".repeat(200)
            assertEquals(
                HttpStatusCode.OK,
                client.req(
                    HttpMethod.Patch, "/boards/$boardId", tok,
                    jsonBody("description" to longDescription),
                ).status,
            )
            val laneId = client.req(
                HttpMethod.Post, "/boards/$boardId/lanes", tok, jsonBody("name" to "Query Lane"),
            ).obj.str("id")
            val tagId = client.req(
                HttpMethod.Post, "/boards/$boardId/tags", tok,
                jsonBody("name" to "Query Tag", "color" to "#123456"),
            ).obj.str("id")
            val alphaId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Alpha card"),
            ).obj.obj("card").str("id")
            val betaId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Beta card"),
            ).obj.obj("card").str("id")
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post, "/cards/$alphaId/checklists", tok,
                    jsonBody("text" to "Step one"),
                ).status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client.req(
                    HttpMethod.Patch, "/cards/$alphaId", tok,
                    jsonBody(
                        "description_md" to "Searchable details",
                        "tag_ids" to JsonArray(listOf(JsonPrimitive(tagId))),
                    ),
                ).status,
            )

            val otherBoardId = createBoard(
                client, otherTok, jsonBody("name" to "Other Board", "template" to "blank"),
            ).obj.obj("board").str("id")
            val otherLaneId = client.req(
                HttpMethod.Post, "/boards/$otherBoardId/lanes", otherTok, jsonBody("name" to "Other Lane"),
            ).obj.str("id")
            assertEquals(
                HttpStatusCode.Created,
                client.req(
                    HttpMethod.Post, "/lanes/$otherLaneId/cards", otherTok,
                    jsonBody("title" to "Other secret card"),
                ).status,
            )

            val db = Db(dataSource)
            val boardService = BoardService(db, RecordingEvents())
            val cardService = CardService(db, RecordingEvents())

            val summaries = boardService.listBoardsSummary(user, "10", null)
            assertEquals(1, summaries.arr("items").size)
            val summary = summaries.arr("items")[0].jsonObject
            assertEquals(boardId, summary.str("id"))
            assertEquals(1, summary.int("lane_count"))
            assertEquals(2, summary.int("active_card_count"))
            assertEquals(longDescription.take(160), summary.str("description_preview"))

            val compact = boardService.getBoardCompact(user, boardId)
            assertEquals(longDescription, compact.obj("board").str("description"))
            val compactCards = compact.arr("cards").map { it.jsonObject }
            assertEquals(2, compactCards.size)
            val compactAlpha = compactCards.first { it.str("id") == alphaId }
            assertFalse(compactAlpha.containsKey("description_md"))
            assertTrue(compactAlpha.bool("has_description"))
            assertEquals(0, compactAlpha.int("checklist_done"))
            assertEquals(1, compactAlpha.int("checklist_total"))
            assertEquals(listOf(tagId), compactAlpha.arr("tag_ids").map { it.jsonPrimitive.content })
            assertEquals(
                HttpStatusCode.NotFound,
                assertFailsWith<ApiException> {
                    boardService.getBoardCompact(user, otherBoardId)
                }.status,
            )

            val querySearch = cardService.searchCards(user, query = "Searchable", boardId = boardId, limitRaw = "10")
            assertEquals(1, querySearch.arr("items").size)
            assertEquals(alphaId, querySearch.arr("items")[0].jsonObject.str("id"))
            assertEquals(0, cardService.searchCards(user, query = "%", boardId = boardId, limitRaw = "10").arr("items").size)
            assertEquals(0, cardService.searchCards(user, query = "_", boardId = boardId, limitRaw = "10").arr("items").size)
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.searchCards(user, boardId = "not-a-uuid")
                }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.searchCards(user, laneId = "not-a-uuid")
                }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.searchCards(user, tagId = "not-a-uuid")
                }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.searchCards(user, cursor = "not-a-uuid")
                }.status,
            )
            val laneSearch = cardService.searchCards(user, laneId = laneId, limitRaw = "10")
            assertEquals(2, laneSearch.arr("items").size)
            val tagSearch = cardService.searchCards(user, tagId = tagId, limitRaw = "10")
            assertEquals(1, tagSearch.arr("items").size)
            assertEquals(alphaId, tagSearch.arr("items")[0].jsonObject.str("id"))
            assertEquals(0, cardService.searchCards(user, query = "Other", limitRaw = "10").arr("items").size)
            assertEquals(
                0,
                cardService.searchCards(otherUser, boardId = boardId, limitRaw = "10").arr("items").size,
            )

            val page1 = cardService.searchCards(user, boardId = boardId, limitRaw = "1")
            assertEquals(1, page1.arr("items").size)
            assertTrue(page1.bool("has_more"))
            val cursor = page1["next_cursor"]!!.jsonPrimitive.content
            val page2 = cardService.searchCards(user, boardId = boardId, limitRaw = "1", cursor = cursor)
            assertEquals(1, page2.arr("items").size)
            assertFalse(page2.bool("has_more"))

            assertEquals(
                HttpStatusCode.OK,
                client.req(HttpMethod.Patch, "/cards/$betaId", tok, jsonBody("is_archived" to true)).status,
            )
            assertEquals(
                1,
                cardService.searchCards(user, boardId = boardId, limitRaw = "10").arr("items").size,
            )
            assertEquals(
                2,
                cardService.searchCards(
                    user,
                    boardId = boardId,
                    includeArchived = true,
                    limitRaw = "10",
                ).arr("items").size,
            )

            val templateId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Template card"),
            ).obj.obj("card").str("id")
            val secondTemplateId = client.req(
                HttpMethod.Post, "/lanes/$laneId/cards", tok, jsonBody("title" to "Second template"),
            ).obj.obj("card").str("id")
            for (id in listOf(templateId, secondTemplateId)) {
                assertEquals(
                    HttpStatusCode.OK,
                    client.req(HttpMethod.Patch, "/cards/$id", tok, jsonBody("is_template" to true)).status,
                )
            }
            val templatesPage1 = cardService.listTemplates(user, boardId = boardId, limitRaw = "1")
            assertEquals(1, templatesPage1.arr("items").size)
            assertTrue(templatesPage1.bool("has_more"))
            val templateCursor = templatesPage1["next_cursor"]!!.jsonPrimitive.content
            val templatesPage2 = cardService.listTemplates(
                user,
                boardId = boardId,
                limitRaw = "1",
                cursor = templateCursor,
            )
            assertEquals(1, templatesPage2.arr("items").size)
            assertFalse(templatesPage2.bool("has_more"))
            val templateIds = listOf(
                templatesPage1.arr("items")[0].jsonObject.str("id"),
                templatesPage2.arr("items")[0].jsonObject.str("id"),
            )
            assertEquals(setOf(templateId, secondTemplateId), templateIds.toSet())
            assertEquals(0, cardService.listTemplates(otherUser, boardId = boardId, limitRaw = "10").arr("items").size)
            assertFalse(
                cardService.searchCards(user, boardId = boardId, limitRaw = "10")
                    .arr("items")
                    .any { it.jsonObject.str("id") in templateIds },
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.listTemplates(user, boardId = "not-a-uuid")
                }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    cardService.listTemplates(user, cursor = "not-a-uuid")
                }.status,
            )

            val secondBoardId = createBoard(
                client, tok, jsonBody("name" to "Second Query Board", "template" to "blank"),
            ).obj.obj("board").str("id")
            val secondBoardLaneId = client.req(
                HttpMethod.Post, "/boards/$secondBoardId/lanes", tok, jsonBody("name" to "Second Lane"),
            ).obj.str("id")
            val crossBoardTemplateId = client.req(
                HttpMethod.Post, "/lanes/$secondBoardLaneId/cards", tok,
                jsonBody("title" to "Cross-board template"),
            ).obj.obj("card").str("id")
            assertEquals(
                HttpStatusCode.OK,
                client.req(
                    HttpMethod.Patch, "/cards/$crossBoardTemplateId", tok,
                    jsonBody("is_template" to true),
                ).status,
            )
            val allTemplates = cardService.listTemplates(user, limitRaw = "10")
            assertEquals(3, allTemplates.arr("items").size)
            assertTrue(allTemplates.arr("items").any { it.jsonObject.str("id") == crossBoardTemplateId })
            assertEquals(0, cardService.listTemplates(otherUser, limitRaw = "10").arr("items").size)

            val summariesPage1 = boardService.listBoardsSummary(user, "1", null)
            assertEquals(1, summariesPage1.arr("items").size)
            assertTrue(summariesPage1.bool("has_more"))
            val summaryCursor = summariesPage1["next_cursor"]!!.jsonPrimitive.content
            val summariesPage2 = boardService.listBoardsSummary(user, "1", summaryCursor)
            assertEquals(1, summariesPage2.arr("items").size)
            assertFalse(summariesPage2.bool("has_more"))
            val summaryPageIds = listOf(
                summariesPage1.arr("items")[0].jsonObject.str("id"),
                summariesPage2.arr("items")[0].jsonObject.str("id"),
            )
            assertEquals(setOf(boardId, secondBoardId), summaryPageIds.toSet())
            assertEquals(
                HttpStatusCode.BadRequest,
                assertFailsWith<ApiException> {
                    boardService.listBoardsSummary(user, "10", "not-a-uuid")
                }.status,
            )
        }
    }

}
