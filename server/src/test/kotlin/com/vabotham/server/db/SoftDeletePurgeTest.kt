package com.vabotham.server.db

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
import com.vabotham.server.events.NoOpEventPublisher
import com.vabotham.server.module
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import java.sql.DriverManager
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SoftDeletePurgeTest {
    companion object {
        private lateinit var pg: EmbeddedPostgres

        @JvmStatic
        @BeforeAll
        fun startPostgres() {
            pg = EmbeddedPostgres.builder().setServerConfig("unix_socket_directories", "/tmp").start()
        }

        @JvmStatic
        @AfterAll
        fun stopPostgres() {
            if (::pg.isInitialized) pg.close()
        }
    }

    private fun createFreshConfig(prefix: String): ServerConfig {
        val db = "${prefix}_${System.nanoTime()}".takeLast(50)
        DriverManager.getConnection("jdbc:postgresql://localhost:${pg.port}/postgres", "postgres", "").use { c ->
            c.createStatement().use { st -> st.execute("""CREATE DATABASE "$db"""") }
        }
        return ServerConfig.fromEnv(
            mapOf(
                "DATABASE_URL" to "postgresql://postgres:postgres@127.0.0.1:${pg.port}/$db?sslmode=disable",
                "CLERK_ISSUER" to TEST_ISSUER,
                "CLERK_JWKS_URL" to "https://issuer.test/.well-known/jwks.json",
                "CLERK_AUDIENCE" to TEST_AUDIENCE,
                "CLERK_AZP" to TEST_AZP,
                "CLERK_SECRET_KEY" to "sk_test_dummy",
            ),
        )
    }

    private fun auth(config: ServerConfig): ClerkAuth = buildTestAuth(
        config = config,
        fetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
        epochClock = { Instant.now().epochSecond },
        nanoClock = { 0L },
    )

    private fun token(user: String): String {
        val now = Instant.now().epochSecond
        return TestJwt.signJwt(
            TestKeys.key1,
            TEST_KID_1,
            TestJwt.claimsJson(sub = user, email = "$user@example.test", exp = now + 600, nbf = now - 5),
        )
    }

    @Test
    fun purgeDeletesExpiredRowsInBatchesPreservesActiveFocusHistoryAndRespectsAdvisoryLock() {
        val config = createFreshConfig("purge")
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val expiredIso = now.minus(40, ChronoUnit.DAYS).toString()
        val recentIso = now.minus(10, ChronoUnit.DAYS).toString()

        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)

            testApplication {
                application {
                    module(config, ds, auth(config), NoOpEventPublisher)
                }
                val tok = token("user_purge")

                // 1. Create an active board -> lane -> cardA (expired soft-delete later) + cardB (kept recent soft-delete)
                val bRes = client.post("/boards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Active Board","template":"blank"}""")
                }
                assertEquals(HttpStatusCode.Created, bRes.status)
                val activeBoardId = Json.parseToJsonElement(bRes.bodyAsText())
                    .jsonObject["board"]!!.jsonObject["id"]!!.jsonPrimitive.content

                val lRes = client.post("/boards/$activeBoardId/lanes") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Todo"}""")
                }
                assertEquals(HttpStatusCode.Created, lRes.status)
                val laneId = Json.parseToJsonElement(lRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content

                val c1Res = client.post("/lanes/$laneId/cards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Initial Focus Card"}""")
                }
                val card1Id = Json.parseToJsonElement(c1Res.bodyAsText())
                    .jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content

                val c2Res = client.post("/lanes/$laneId/cards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Recently Deleted Card"}""")
                }
                val card2Id = Json.parseToJsonElement(c2Res.bodyAsText())
                    .jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content

                val c3Res = client.post("/lanes/$laneId/cards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Second Purged Card"}""")
                }
                val card3Id = Json.parseToJsonElement(c3Res.bodyAsText())
                    .jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content

                val startIso = now.minus(2, ChronoUnit.HOURS).toString()
                val endIso = now.minus(1, ChronoUnit.HOURS).toString()
                val fsRes = client.post("/cards/$card1Id/focus-sessions") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"started_at":"$startIso","ended_at":"$endIso","planned_seconds":1800,"focused_seconds":1800,"status":"completed"}""")
                }
                assertEquals(HttpStatusCode.Created, fsRes.status)
                val fsId = Json.parseToJsonElement(fsRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content

                val fs3Res = client.post("/cards/$card3Id/focus-sessions") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"started_at":"$startIso","ended_at":"$endIso","planned_seconds":900,"focused_seconds":900,"status":"completed"}""")
                }
                assertEquals(HttpStatusCode.Created, fs3Res.status)

                // Rename card after focus session creation to verify BEFORE DELETE trigger snapshots latest title.
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.execute("UPDATE cards SET title = 'Renamed Focus Card' WHERE id = '$card1Id'::uuid")
                    }
                }

                // Soft-delete card1 (expired) and card2 (recent), plus a second dead board (expired) with its own card/focus.
                val delBoardRes = client.post("/boards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Expired Dead Board","template":"blank"}""")
                }
                val deadBoardId = Json.parseToJsonElement(delBoardRes.bodyAsText())
                    .jsonObject["board"]!!.jsonObject["id"]!!.jsonPrimitive.content
                val delLaneRes = client.post("/boards/$deadBoardId/lanes") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Dead Lane"}""")
                }
                val deadLaneId = Json.parseToJsonElement(delLaneRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content
                val delCardRes = client.post("/lanes/$deadLaneId/cards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Dead Board Card"}""")
                }
                val deadCardId = Json.parseToJsonElement(delCardRes.bodyAsText())
                    .jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content
                val delFsRes = client.post("/cards/$deadCardId/focus-sessions") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"started_at":"$startIso","ended_at":"$endIso","planned_seconds":600,"focused_seconds":600,"status":"completed"}""")
                }
                assertEquals(HttpStatusCode.Created, delFsRes.status)
                assertEquals(HttpStatusCode.NoContent, client.delete("/cards/$card1Id") { header(HttpHeaders.Authorization, "Bearer $tok") }.status)
                assertEquals(HttpStatusCode.NoContent, client.delete("/cards/$card2Id") { header(HttpHeaders.Authorization, "Bearer $tok") }.status)
                assertEquals(HttpStatusCode.NoContent, client.delete("/cards/$card3Id") { header(HttpHeaders.Authorization, "Bearer $tok") }.status)
                assertEquals(HttpStatusCode.NoContent, client.delete("/boards/$deadBoardId") { header(HttpHeaders.Authorization, "Bearer $tok") }.status)

                // Backdate expired rows and insert > batchSize expired export_requests + expired/recent reminders.
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.execute("UPDATE cards SET deleted_at = '$expiredIso'::timestamptz WHERE id IN ('$card1Id'::uuid, '$card3Id'::uuid)")
                        st.execute("UPDATE cards SET deleted_at = '$recentIso'::timestamptz WHERE id = '$card2Id'::uuid")
                        st.execute("UPDATE boards SET deleted_at = '$expiredIso'::timestamptz WHERE id = '$deadBoardId'::uuid")
                        for (i in 1..5) {
                            st.execute(
                                "INSERT INTO export_requests (id, user_id, requested_at) " +
                                    "VALUES ('018f9f8a-0000-7000-8000-00000000000$i'::uuid, 'user_purge', '$expiredIso'::timestamptz)",
                            )
                        }
                        st.execute(
                            "INSERT INTO export_requests (id, user_id, requested_at) " +
                                "VALUES ('018f9f8a-0000-7000-8000-000000000099'::uuid, 'user_purge', '$recentIso'::timestamptz)",
                        )
                    }
                }

                // Advisory lock held on a separate connection causes second purge runner to skip safely.
                ds.connection.use { holder ->
                    holder.prepareStatement("SELECT pg_try_advisory_lock(?)").use { ps ->
                        ps.setLong(1, SoftDeletePurgeService.ADVISORY_LOCK_ID)
                        ps.executeQuery().use { rs ->
                            assertTrue(rs.next() && rs.getBoolean(1))
                        }
                    }
                    try {
                        val skipped = SoftDeletePurgeService(ds, { now }, batchSize = 2).purgeExpired(30)
                        assertFalse(skipped.lockAcquired)
                        assertEquals(0, skipped.totalDeleted)
                    } finally {
                        holder.prepareStatement("SELECT pg_advisory_unlock(?)").use { ps ->
                            ps.setLong(1, SoftDeletePurgeService.ADVISORY_LOCK_ID)
                            ps.executeQuery().close()
                        }
                    }
                }

                // Now run purge with DB_POOL_SIZE=1 and small batchSize=2 to prove no self-deadlock on single connection.
                val summary = Database.createDataSource(config.copy(dbPoolSize = 1)).use { pool1Ds ->
                    assertEquals(1, pool1Ds.maximumPoolSize)
                    SoftDeletePurgeService(pool1Ds, { now }, batchSize = 2).purgeExpired(30)
                }
                assertTrue(summary.lockAcquired)
                assertEquals(5, summary.exportRequests)
                assertEquals(2, summary.cards)
                assertEquals(1, summary.boards)

                var purgeWatermark = 0L
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.executeQuery("SELECT purged_sync_rev FROM boards WHERE id = '$activeBoardId'::uuid").use { rs ->
                            assertTrue(rs.next())
                            purgeWatermark = rs.getLong(1)
                        }
                    }
                }
                assertTrue(purgeWatermark > 0L, "purge must advance the board resync watermark")

                // A client that has not seen revisions older than the purge watermark must resync.
                val staleChanges = client.get("/boards/$activeBoardId/changes?since=${purgeWatermark - 1}") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, staleChanges.status)
                val staleJson = Json.parseToJsonElement(staleChanges.bodyAsText()).jsonObject
                assertTrue(staleJson["resync_required"]!!.jsonPrimitive.boolean)
                val freshChanges = client.get("/boards/$activeBoardId/changes?since=$purgeWatermark") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, freshChanges.status)
                val freshJson = Json.parseToJsonElement(freshChanges.bodyAsText()).jsonObject
                assertFalse(freshJson["resync_required"]!!.jsonPrimitive.boolean)

                // Verify dead board & card1 are gone, card2 (<30d) & recent export_request survive,
                // and active-board focus session survives with card_id = NULL and preserved card_title_snapshot!
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.executeQuery("SELECT COUNT(*) FROM cards WHERE id = '$card1Id'::uuid").use { rs ->
                            assertTrue(rs.next()); assertEquals(0, rs.getInt(1))
                        }
                        st.executeQuery("SELECT COUNT(*) FROM cards WHERE id = '$card2Id'::uuid").use { rs ->
                            assertTrue(rs.next()); assertEquals(1, rs.getInt(1))
                        }
                        st.executeQuery("SELECT COUNT(*) FROM boards WHERE id = '$deadBoardId'::uuid").use { rs ->
                            assertTrue(rs.next()); assertEquals(0, rs.getInt(1))
                        }
                        st.executeQuery("SELECT COUNT(*) FROM export_requests").use { rs ->
                            assertTrue(rs.next()); assertEquals(1, rs.getInt(1))
                        }
                        st.executeQuery("SELECT card_id::text, card_title_snapshot FROM focus_sessions WHERE id = '$fsId'::uuid").use { rs ->
                            assertTrue(rs.next())
                            assertEquals(null, rs.getString(1))
                            assertEquals("Renamed Focus Card", rs.getString(2))
                        }
                    }
                }

                // Verify REST API endpoints (/focus-stats and /focus-sessions) remain backward compatible after purge!
                val fromQ = now.minus(1, ChronoUnit.DAYS).toString()
                val toQ = now.plus(1, ChronoUnit.HOURS).toString()
                val statsRes = client.get("/focus-stats?board_id=$activeBoardId&from=$fromQ&to=$toQ") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, statsRes.status)
                val statsObj = Json.parseToJsonElement(statsRes.bodyAsText()).jsonObject
                val cardsArr = statsObj["cards"]!!.jsonArray
                assertEquals(2, cardsArr.size)
                assertEquals("", cardsArr[0].jsonObject["card_id"]!!.jsonPrimitive.content)
                assertEquals("Renamed Focus Card", cardsArr[0].jsonObject["card_title"]!!.jsonPrimitive.content)
                assertTrue(cardsArr[0].jsonObject["archived"]!!.jsonPrimitive.boolean)
                assertEquals(1800, cardsArr[0].jsonObject["focused_seconds"]!!.jsonPrimitive.content.toInt())
                assertEquals("", cardsArr[1].jsonObject["card_id"]!!.jsonPrimitive.content)
                assertEquals("Second Purged Card", cardsArr[1].jsonObject["card_title"]!!.jsonPrimitive.content)
                assertTrue(cardsArr[1].jsonObject["archived"]!!.jsonPrimitive.boolean)
                assertEquals(900, cardsArr[1].jsonObject["focused_seconds"]!!.jsonPrimitive.content.toInt())
                val summaryObj = statsObj["summary"]!!.jsonObject
                assertEquals(JsonNull, summaryObj["top_card_id"])
                assertEquals("Renamed Focus Card", summaryObj["top_card_title"]!!.jsonPrimitive.content)

                val listRes = client.get("/focus-sessions?board_id=$activeBoardId") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, listRes.status)
                val items = Json.parseToJsonElement(listRes.bodyAsText()).jsonObject["items"]!!.jsonArray
                assertEquals(2, items.size)
                assertTrue(items.all { it.jsonObject["card_id"]!!.jsonPrimitive.content == "" })
                assertEquals(
                    setOf("Renamed Focus Card", "Second Purged Card"),
                    items.map { it.jsonObject["card_title"]!!.jsonPrimitive.content }.toSet(),
                )

                // Verify GET /me/export preserves task_title alongside nullable task_id after card purge.
                val exportRes = client.get("/me/export") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, exportRes.status)
                val exportedSessions = Json.parseToJsonElement(exportRes.bodyAsText())
                    .jsonObject["focus_sessions"]!!.jsonArray
                assertEquals(2, exportedSessions.size)
                assertTrue(exportedSessions.all { it.jsonObject["task_id"] == JsonNull })
                assertEquals(
                    setOf("Renamed Focus Card", "Second Purged Card"),
                    exportedSessions.map { it.jsonObject["task_title"]!!.jsonPrimitive.content }.toSet(),
                )

                // Verify the trigger predicate uses the idx_focus_sessions_card partial index once analyzed.
                ds.connection.use { conn ->
                    conn.autoCommit = false
                    try {
                        conn.createStatement().use { st ->
                            st.execute("ANALYZE focus_sessions")
                            st.execute("SET LOCAL enable_seqscan = off")
                            val plan = buildString {
                                st.executeQuery(
                                    "EXPLAIN UPDATE focus_sessions SET card_title_snapshot = 'X' " +
                                        "WHERE user_id = 'user_purge' AND card_id = '$card2Id'::uuid " +
                                        "AND deleted_at IS NULL AND card_title_snapshot IS DISTINCT FROM 'X'",
                                ).use { rs ->
                                    while (rs.next()) appendLine(rs.getString(1))
                                }
                            }
                            assertTrue(
                                plan.contains("Index Scan using idx_focus_sessions_card") ||
                                    plan.contains("Bitmap Index Scan on idx_focus_sessions_card"),
                                "Expected trigger query plan to use idx_focus_sessions_card, got:\n$plan",
                            )
                        }
                    } finally {
                        conn.rollback()
                    }
                }
            }
        }
    }

    @Test
    fun singleCardAndTagPurgeSetWatermarkToNewSyncRevAndForceResync() {
        val config = createFreshConfig("purge_watermark")
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val expiredIso = now.minus(40, ChronoUnit.DAYS).toString()
        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)
            testApplication {
                application {
                    module(config, ds, auth(config), NoOpEventPublisher)
                }
                val tok = token("user_purge_watermark")
                suspend fun createBoard(name: String): String {
                    val res = client.post("/boards") {
                        header(HttpHeaders.Authorization, "Bearer $tok")
                        contentType(ContentType.Application.Json)
                        setBody("""{"name":"$name","template":"blank"}""")
                    }
                    assertEquals(HttpStatusCode.Created, res.status)
                    return Json.parseToJsonElement(res.bodyAsText())
                        .jsonObject["board"]!!.jsonObject["id"]!!.jsonPrimitive.content
                }

                val cardBoard = createBoard("Watermark Cards")
                val laneRes = client.post("/boards/$cardBoard/lanes") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Lane"}""")
                }
                assertEquals(HttpStatusCode.Created, laneRes.status)
                val laneId = Json.parseToJsonElement(laneRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content
                val cardRes = client.post("/lanes/$laneId/cards") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Expired card"}""")
                }
                assertEquals(HttpStatusCode.Created, cardRes.status)
                val cardId = Json.parseToJsonElement(cardRes.bodyAsText())
                    .jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content
                assertEquals(
                    HttpStatusCode.NoContent,
                    client.delete("/cards/$cardId") { header(HttpHeaders.Authorization, "Bearer $tok") }.status,
                )

                val tagBoard = createBoard("Watermark Tags")
                val tagRes = client.post("/boards/$tagBoard/tags") {
                    header(HttpHeaders.Authorization, "Bearer $tok")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"Expired tag","color":"#6366F1"}""")
                }
                assertEquals(HttpStatusCode.Created, tagRes.status)
                val tagId = Json.parseToJsonElement(tagRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content
                assertEquals(
                    HttpStatusCode.NoContent,
                    client.delete("/tags/$tagId") { header(HttpHeaders.Authorization, "Bearer $tok") }.status,
                )

                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.execute("UPDATE cards SET deleted_at = '$expiredIso'::timestamptz WHERE id = '$cardId'::uuid")
                        st.execute("UPDATE tags SET deleted_at = '$expiredIso'::timestamptz WHERE id = '$tagId'::uuid")
                    }
                }

                var preCardSyncRev = 0L
                var preTagSyncRev = 0L
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.executeQuery("SELECT sync_rev FROM boards WHERE id = '$cardBoard'::uuid").use { rs ->
                            assertTrue(rs.next()); preCardSyncRev = rs.getLong(1)
                        }
                        st.executeQuery("SELECT sync_rev FROM boards WHERE id = '$tagBoard'::uuid").use { rs ->
                            assertTrue(rs.next()); preTagSyncRev = rs.getLong(1)
                        }
                    }
                }

                Database.createDataSource(config.copy(dbPoolSize = 1)).use { pool ->
                    val summary = SoftDeletePurgeService(pool, { now }, batchSize = 10).purgeExpired(30)
                    assertTrue(summary.lockAcquired)
                    assertEquals(1, summary.cards)
                    assertEquals(1, summary.tags)
                }

                suspend fun changesSince(boardId: String, since: Long): JsonObject {
                    val res = client.get("/boards/$boardId/changes?since=$since") {
                        header(HttpHeaders.Authorization, "Bearer $tok")
                    }
                    assertEquals(HttpStatusCode.OK, res.status)
                    return Json.parseToJsonElement(res.bodyAsText()).jsonObject
                }

                for ((boardId, preSync) in listOf(cardBoard to preCardSyncRev, tagBoard to preTagSyncRev)) {
                    val stale = changesSince(boardId, preSync)
                    assertTrue(stale["resync_required"]!!.jsonPrimitive.boolean, "expected resync after purge on $boardId")
                    assertEquals(preSync + 1, stale["sync_rev"]!!.jsonPrimitive.content.toLong())
                    assertFalse(stale["board"]!!.jsonObject.containsKey("purged_sync_rev"))
                    val fresh = changesSince(boardId, preSync + 1)
                    assertFalse(fresh["resync_required"]!!.jsonPrimitive.boolean)
                    val detail = client.get("/boards/$boardId") {
                        header(HttpHeaders.Authorization, "Bearer $tok")
                    }
                    assertEquals(HttpStatusCode.OK, detail.status)
                    val detailBoard = Json.parseToJsonElement(detail.bodyAsText()).jsonObject["board"]!!.jsonObject
                    assertFalse(detailBoard.containsKey("purged_sync_rev"))
                }
            }
        }
    }
}
