package com.vabotham.server.routes

import com.vabotham.core.VaboThamJson
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.server.auth.ClerkAccountDeleter
import com.vabotham.server.auth.ClerkAuth
import com.vabotham.server.auth.ClerkDeleteResult
import com.vabotham.server.auth.ClerkUserStatus
import com.vabotham.server.auth.JwksFetcher
import com.vabotham.server.auth.JwtVerifier
import com.vabotham.server.auth.TEST_AUDIENCE
import com.vabotham.server.auth.TEST_AZP
import com.vabotham.server.auth.TEST_ISSUER
import com.vabotham.server.auth.TEST_KID_1
import com.vabotham.server.auth.TestJwt
import com.vabotham.server.auth.TestKeys
import com.vabotham.server.auth.buildTestAuth
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.db.AccountDeletionService
import com.vabotham.server.db.Database
import com.vabotham.server.db.Migrations
import com.vabotham.server.db.SoftDeletePurgeService
import com.vabotham.server.module
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import java.sql.DriverManager
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountDeleteIntegrationTest {
    companion object {
        private lateinit var pg: EmbeddedPostgres
        private lateinit var dataSource: HikariDataSource
        private lateinit var config: ServerConfig
        private const val NOW = 1_798_200_000L

        @JvmStatic
        @BeforeAll
        fun setup() {
            pg = EmbeddedPostgres.builder().start()
            val dbName = "acct_del_${System.nanoTime()}".takeLast(45)
            DriverManager.getConnection("jdbc:postgresql://localhost:${pg.port}/postgres", "postgres", "").use { c ->
                c.createStatement().use { st -> st.execute("""CREATE DATABASE "$dbName"""") }
            }
            config = ServerConfig.fromEnv(
                mapOf(
                    "DATABASE_URL" to "postgresql://postgres@localhost:${pg.port}/$dbName",
                    "CLERK_ISSUER" to TEST_ISSUER,
                    "CLERK_JWKS_URL" to "$TEST_ISSUER/.well-known/jwks.json",
                    "CLERK_AUDIENCE" to TEST_AUDIENCE,
                    "CLERK_AZP" to TEST_AZP,
                ),
            )
            dataSource = Database.createDataSource(config)
            Migrations.migrate(dataSource)
        }

        @JvmStatic
        @AfterAll
        fun teardown() {
            if (::dataSource.isInitialized) dataSource.close()
            if (::pg.isInitialized) pg.close()
        }
    }

    private fun auth(): ClerkAuth = buildTestAuth(
        config = config,
        fetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
        epochClock = { NOW },
        nanoClock = { 0L },
    )

    private fun token(user: String): String = TestJwt.signJwt(
        TestKeys.key1,
        TEST_KID_1,
        TestJwt.claimsJson(sub = user, email = "$user@example.test", exp = NOW + 300, nbf = NOW - 5),
    )

    private fun countRows(table: String, userId: String): Int =
        dataSource.connection.use { c ->
            c.prepareStatement("SELECT COUNT(*) FROM $table WHERE user_id = ?").use { ps ->
                ps.setString(1, userId)
                ps.executeQuery().use { rs ->
                    rs.next()
                    rs.getInt(1)
                }
            }
        }

    private fun cleanupPendingUser(userId: String) {
        val tables = listOf(
            "export_requests", "focus_sessions", "reminders", "card_tags", "checklist_items",
            "cards", "tags", "lanes", "boards", "pending_account_deletions",
        )
        dataSource.connection.use { c ->
            for (table in tables) {
                c.prepareStatement("DELETE FROM $table WHERE user_id = ?").use { ps ->
                    ps.setString(1, userId)
                    ps.executeUpdate()
                }
            }
        }
    }

    private fun seedExportRequest(userId: String, requestedAtIso: String = UtcTime.nowUtcIso()) {
        dataSource.connection.use { c ->
            c.prepareStatement("INSERT INTO export_requests (id, user_id, requested_at) VALUES (?::uuid, ?, ?::timestamptz)").use { ps ->
                ps.setString(1, UuidV7.generate())
                ps.setString(2, userId)
                ps.setString(3, requestedAtIso)
                ps.executeUpdate()
            }
        }
    }

    private suspend fun seedUser(client: io.ktor.client.HttpClient, tok: String, name: String): String {
        val boardRes = client.request("/boards") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("name", name); put("template", "blank") }.toString())
        }
        val boardId = VaboThamJson.parseToJsonElement(boardRes.bodyAsText()).jsonObject["board"]!!.jsonObject["id"]!!.jsonPrimitive.content
        val laneRes = client.request("/boards/$boardId/lanes") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("name", "Todo") }.toString())
        }
        val laneId = VaboThamJson.parseToJsonElement(laneRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content
        val tagRes = client.request("/boards/$boardId/tags") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("name", "urgent"); put("color", "#EF4444") }.toString())
        }
        val tagId = VaboThamJson.parseToJsonElement(tagRes.bodyAsText()).jsonObject["id"]!!.jsonPrimitive.content
        val cardRes = client.request("/lanes/$laneId/cards") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("title", "Task") }.toString())
        }
        val cardId = VaboThamJson.parseToJsonElement(cardRes.bodyAsText()).jsonObject["card"]!!.jsonObject["id"]!!.jsonPrimitive.content
        client.request("/cards/$cardId") {
            method = HttpMethod.Patch
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("tag_ids", JsonArray(listOf(JsonPrimitive(tagId)))) }.toString())
        }
        client.request("/cards/$cardId/checklists") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("text", "Step") }.toString())
        }
        val triggerIso = UtcTime.formatUtcIsoEpoch(NOW + 3_600L)
        client.request("/cards/$cardId/reminders") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(buildJsonObject { put("trigger_at", triggerIso); put("kind", "custom") }.toString())
        }
        val focusRes = client.request("/cards/$cardId/focus-sessions") {
            method = HttpMethod.Post
            header(HttpHeaders.Authorization, "Bearer $tok")
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            setBody(
                buildJsonObject {
                    put("id", UuidV7.generate())
                    put("started_at", UtcTime.formatUtcIsoEpoch(NOW - 600L))
                    put("ended_at", UtcTime.formatUtcIsoEpoch(NOW))
                    put("planned_seconds", 600)
                    put("focused_seconds", 600)
                    put("status", "completed")
                }.toString(),
            )
        }
        assertEquals(HttpStatusCode.Created, focusRes.status, focusRes.bodyAsText())
        return boardId
    }

    @Test
    fun deleteMeHardDeletesOnlyCallingUserAcrossAllUserTablesAndCallsClerkDeleter() {
        val u1 = "del_user_1_${System.nanoTime()}"
        val u2 = "del_user_2_${System.nanoTime()}"
        val t1 = token(u1)
        val t2 = token(u2)
        val deletedClerkIds = mutableListOf<String>()
        val auth = auth()
        val deleter = ClerkAccountDeleter { id ->
            deletedClerkIds += id
            ClerkDeleteResult.Deleted
        }
        val tables = listOf("boards", "lanes", "cards", "checklist_items", "tags", "card_tags", "reminders", "focus_sessions", "export_requests")

        runBlocking {
            testApplication {
                application { module(config, dataSource, auth, clerkDeleter = deleter) }

                // Unauthenticated DELETE /me rejected.
                val unauth = client.request("/me") { method = HttpMethod.Delete }
                assertEquals(HttpStatusCode.Unauthorized, unauth.status)

                seedUser(client, t1, "User1 Board")
                seedUser(client, t2, "User2 Board")
                seedExportRequest(u1)
                seedExportRequest(u2)
                tables.forEach { t ->
                    assertEquals(1, countRows(t, u1), "expected 1 row in $t for u1")
                    assertEquals(1, countRows(t, u2), "expected 1 row in $t for u2")
                }

                // Hard-delete u1 (even if caller tries to sneak ?user_id=<u2>, only JWT sub u1 is deleted).
                val delRes = client.request("/me?user_id=$u2") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $t1")
                }
                assertEquals(HttpStatusCode.OK, delRes.status, delRes.bodyAsText())
                val obj = VaboThamJson.parseToJsonElement(delRes.bodyAsText()).jsonObject
                assertTrue(obj["deleted"]!!.jsonPrimitive.boolean)
                assertTrue(obj["clerk_deleted"]!!.jsonPrimitive.boolean)
                assertEquals(1, obj["deleted_counts"]!!.jsonObject["boards"]!!.jsonPrimitive.int)
                assertEquals(1, obj["deleted_counts"]!!.jsonObject["export_requests"]!!.jsonPrimitive.int)
                assertEquals(listOf(u1), deletedClerkIds)

                // Every table for u1 is empty; u2 is completely untouched.
                tables.forEach { t ->
                    assertEquals(0, countRows(t, u1), "expected 0 rows in $t for u1 after delete")
                    assertEquals(1, countRows(t, u2), "expected 1 row in $t for u2 untouched")
                }

                // Cached Clerk JWT for deleted u1 is immediately rejected across authenticated routes.
                for ((method, path) in listOf(
                    HttpMethod.Get to "/me",
                    HttpMethod.Get to "/boards",
                    HttpMethod.Delete to "/me",
                )) {
                    val postDelete = client.request(path) {
                        this.method = method
                        header(HttpHeaders.Authorization, "Bearer $t1")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, postDelete.status, "$method $path should reject deleted user")
                }

                // u2 remains fully authenticated.
                val u2Boards = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $t2")
                }
                assertEquals(HttpStatusCode.OK, u2Boards.status)
            }
        }
    }

    @Test
    fun deleteMeReturns503WhenClerkSecretNotConfiguredAndPreservesData() {
        val u = "del_unconf_${System.nanoTime()}"
        val tok = token(u)
        val auth = auth()
        runBlocking {
            testApplication {
                application { module(config, dataSource, auth, clerkDeleter = null) }
                seedUser(client, tok, "KeepBoard")
                val res = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.ServiceUnavailable, res.status, res.bodyAsText())
                val env = VaboThamJson.decodeFromString<com.vabotham.core.ApiErrorEnvelope>(res.bodyAsText())
                assertEquals("clerk_delete_unavailable", env.error.code)
                assertEquals(1, countRows("boards", u))
                assertEquals(0, countRows("pending_account_deletions", u))
            }
        }
    }

    @Test
    fun serverConfigToStringRedactsClerkSecret() {
        val cfg = config.copy(clerkSecretKey = "sk_live_super_secret_value")
        assertFalse(cfg.toString().contains("sk_live_super_secret_value"))
        assertTrue(cfg.toString().contains("hasClerkSecret=true"))
    }

    @Test
    fun deleteMeReturns502AndPreservesPostgresAndLoginWhenClerkDeleteFailsThenAllowsRetry() {
        val u = "del_clerk_fail_${System.nanoTime()}"
        val tok = token(u)
        val auth = auth()
        var shouldFail = true
        val toggleDeleter = object : ClerkAccountDeleter {
            override fun deleteUser(userId: String): ClerkDeleteResult =
                if (shouldFail) ClerkDeleteResult.Failed("http_500") else ClerkDeleteResult.Deleted

            override fun checkUserStatus(userId: String): ClerkUserStatus =
                if (shouldFail) ClerkUserStatus.Exists else ClerkUserStatus.Missing
        }

        runBlocking {
            testApplication {
                application { module(config, dataSource, auth, clerkDeleter = toggleDeleter) }
                seedUser(client, tok, "PreservedBoard")
                val res = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.BadGateway, res.status, res.bodyAsText())
                val obj: JsonObject = VaboThamJson.parseToJsonElement(res.bodyAsText()).jsonObject
                val env = VaboThamJson.decodeFromString<com.vabotham.core.ApiErrorEnvelope>(res.bodyAsText())
                assertEquals("account_delete_failed", env.error.code)
                assertFalse(obj["data_deleted"]!!.jsonPrimitive.boolean)
                assertFalse(obj["clerk_deleted"]!!.jsonPrimitive.boolean)
                assertEquals(1, countRows("boards", u))
                assertEquals(1, countRows("cards", u))
                assertEquals(0, countRows("pending_account_deletions", u))

                // Account still works normally and can retry once Clerk recovers.
                val boardsRes = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, boardsRes.status)

                shouldFail = false
                val retryRes = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.OK, retryRes.status, retryRes.bodyAsText())
                assertEquals(0, countRows("boards", u))
                assertEquals(0, countRows("cards", u))
            }
        }
    }

    @Test
    fun outboxDrainsPendingDbWipeReconcilesStaleIntentsAndPrunesExpiredTombstones() {
        val uPendingDb = "del_pending_db_${System.nanoTime()}"
        val uStaleMissing = "del_stale_miss_${System.nanoTime()}"
        val uStaleExists = "del_stale_live_${System.nanoTime()}"
        val tPendingDb = token(uPendingDb)
        val tStaleMissing = token(uStaleMissing)
        val tStaleExists = token(uStaleExists)
        val auth = auth()

        runBlocking {
            testApplication {
                application {
                    module(
                        config,
                        dataSource,
                        auth,
                        clerkDeleter = ClerkAccountDeleter { ClerkDeleteResult.Deleted },
                        runDeletionOutboxWorker = false,
                    )
                }
                seedUser(client, tPendingDb, "PendingWipeBoard")
                seedUser(client, tStaleMissing, "CrashedMissingClerkBoard")
                seedUser(client, tStaleExists, "CrashedLiveClerkBoard")

                val sweepTime = Instant.now()
                val staleRequestedAt = UtcTime.formatUtcIsoEpoch(sweepTime.minusSeconds(600L).epochSecond)

                dataSource.connection.use { c ->
                    c.prepareStatement(
                        """
                        INSERT INTO pending_account_deletions (user_id, requested_at, clerk_deleted, clerk_deleted_at, db_deleted)
                        VALUES (?, ?::timestamptz, TRUE, ?::timestamptz, FALSE)
                        """.trimIndent(),
                    ).use { ps ->
                        ps.setString(1, uPendingDb)
                        ps.setString(2, staleRequestedAt)
                        ps.setString(3, staleRequestedAt)
                        ps.executeUpdate()
                    }
                    c.prepareStatement(
                        """
                        INSERT INTO pending_account_deletions (user_id, requested_at, active_count, clerk_deleted, db_deleted)
                        VALUES (?, ?::timestamptz, 1, FALSE, FALSE)
                        """.trimIndent(),
                    ).use { ps ->
                        ps.setString(1, uStaleMissing)
                        ps.setString(2, staleRequestedAt)
                        ps.executeUpdate()

                        ps.setString(1, uStaleExists)
                        ps.setString(2, staleRequestedAt)
                        ps.executeUpdate()
                    }
                }

                // Cached JWT is already blocked for clerk_deleted = TRUE even before DB wipe finishes.
                val blockedRes = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tPendingDb")
                }
                assertEquals(HttpStatusCode.Unauthorized, blockedRes.status)

                val lookupDeleter = object : ClerkAccountDeleter {
                    override fun deleteUser(userId: String) = ClerkDeleteResult.Deleted
                    override fun checkUserStatus(userId: String): ClerkUserStatus = when (userId) {
                        uStaleMissing -> ClerkUserStatus.Missing
                        uStaleExists -> ClerkUserStatus.Exists
                        else -> ClerkUserStatus.Failed("unexpected")
                    }
                }

                val service = AccountDeletionService(
                    dataSource = dataSource,
                    clerkDeleter = lookupDeleter,
                    nowProvider = { sweepTime },
                )
                val sweep = service.sweepPendingDeletions()
                assertTrue(sweep.lockAcquired)
                assertEquals(1, sweep.dbWiped)
                assertEquals(1, sweep.staleReconciledDeleted)
                assertEquals(1, sweep.staleReconciledAborted)
                assertEquals(0, sweep.tombstonesPruned)

                assertEquals(0, countRows("boards", uPendingDb))
                assertEquals(0, countRows("boards", uStaleMissing))
                assertEquals(1, countRows("boards", uStaleExists))
                assertEquals(1, countRows("pending_account_deletions", uPendingDb))
                assertEquals(1, countRows("pending_account_deletions", uStaleMissing))
                assertEquals(0, countRows("pending_account_deletions", uStaleExists))

                // Stale-live user can still use the workspace cleanly.
                val liveBoards = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tStaleExists")
                }
                assertEquals(HttpStatusCode.OK, liveBoards.status)

                // After 24h+leeway cached-JWT revocation window, SoftDeletePurgeService with DB_POOL_SIZE=1 prunes tombstones.
                val afterWindow = sweepTime.plusSeconds(AccountDeletionService.DEFAULT_TOMBSTONE_RETENTION_SECONDS + 100L)
                Database.createDataSource(config.copy(dbPoolSize = 1)).use { singlePool ->
                    val purgeService = SoftDeletePurgeService(
                        dataSource = singlePool,
                        nowProvider = { afterWindow },
                        accountDeletionService = AccountDeletionService(
                            dataSource = singlePool,
                            clerkDeleter = lookupDeleter,
                            nowProvider = { afterWindow },
                        ),
                    )
                    val purgeSummary = purgeService.purgeExpired(30)
                    assertTrue(purgeSummary.lockAcquired)
                }
                assertEquals(0, countRows("pending_account_deletions", uPendingDb))
                assertEquals(0, countRows("pending_account_deletions", uStaleMissing))
            }
        }
    }

    @Test
    fun deleteMeReturns202AcceptedAndBlocksJwtWhenDbWipeFailsAfterClerkSuccess() {
        val u = "del_db_fail_${System.nanoTime()}"
        val tok = token(u)
        val auth = auth()

        runBlocking {
            testApplication {
                application {
                    module(
                        config,
                        dataSource,
                        auth,
                        clerkDeleter = ClerkAccountDeleter { ClerkDeleteResult.Deleted },
                        runDeletionOutboxWorker = false,
                        accountDeleteBeforeDbWipe = { error("simulated_db_outage") },
                    )
                }
                seedUser(client, tok, "QueuedWipeBoard")

                val res = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.Accepted, res.status, res.bodyAsText())
                val obj = VaboThamJson.parseToJsonElement(res.bodyAsText()).jsonObject
                assertTrue(obj["deleted"]!!.jsonPrimitive.boolean)
                assertTrue(obj["clerk_deleted"]!!.jsonPrimitive.boolean)
                assertTrue(obj["db_wipe_pending"]!!.jsonPrimitive.boolean)

                // Cached JWT is immediately rejected even while DB wipe is pending in the outbox.
                val postRes = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.Unauthorized, postRes.status)
                assertEquals(1, countRows("boards", u))

                val sweep = AccountDeletionService(dataSource).sweepPendingDeletions()
                assertEquals(1, sweep.dbWiped)
                assertEquals(0, countRows("boards", u))
                assertEquals(0, countRows("cards", u))
            }
        }
    }

    @Test
    fun deleteMePersistsClerkDeletedAndClosesStreamsEvenIfCallerCancelsDuringClerkCall() {
        val u = "del_disconnect_${System.nanoTime()}"
        val clerkStarted = CompletableDeferred<Unit>()
        val finishClerk = CompletableDeferred<Unit>()
        val closedUsers = mutableListOf<String>()
        val service = AccountDeletionService(
            dataSource = dataSource,
            clerkDeleter = ClerkAccountDeleter {
                clerkStarted.complete(Unit)
                runBlocking { finishClerk.await() }
                ClerkDeleteResult.Deleted
            },
            streamCloser = object : com.vabotham.server.events.UserStreamCloser {
                override suspend fun closeUser(userId: String) {
                    closedUsers += userId
                }
            },
        )

        runBlocking {
            val job = launch {
                service.deleteAccount(u)
            }
            clerkStarted.await()
            job.cancel()
            finishClerk.complete(Unit)
            job.join()

            assertTrue(job.isCancelled)
            assertTrue(service.isUserDeletionBlocked(u))
            assertEquals(listOf(u), closedUsers)

            val sweep = service.sweepPendingDeletions()
            assertEquals(1, sweep.dbWiped)
        }
    }

    @Test
    fun ambiguousClerkDeleteFailureProbesStatusAndRecoversOrRetainsIntent() {
        val uDeletedOnTimeout = "del_ambig_gone_${System.nanoTime()}"
        val uStillAmbiguous = "del_ambig_err_${System.nanoTime()}"
        val tGone = token(uDeletedOnTimeout)
        val tErr = token(uStillAmbiguous)
        val auth = auth()

        val probeDeleter = object : ClerkAccountDeleter {
            override fun deleteUser(userId: String) = ClerkDeleteResult.Failed("SocketTimeoutException")
            override fun checkUserStatus(userId: String): ClerkUserStatus = when (userId) {
                uDeletedOnTimeout -> ClerkUserStatus.Missing
                else -> ClerkUserStatus.Failed("http_503")
            }
        }

        runBlocking {
            testApplication {
                application {
                    module(config, dataSource, auth, clerkDeleter = probeDeleter, runDeletionOutboxWorker = false)
                }
                seedUser(client, tGone, "GoneOnTimeoutBoard")
                seedUser(client, tErr, "AmbiguousBoard")

                // Case 1: DELETE timed out after Clerk actually removed the user -> probe sees Missing -> wipes cleanly.
                val goneRes = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tGone")
                }
                assertEquals(HttpStatusCode.OK, goneRes.status, goneRes.bodyAsText())
                assertEquals(0, countRows("boards", uDeletedOnTimeout))
                assertEquals(HttpStatusCode.Unauthorized, client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tGone")
                }.status)

                // Case 2: Both DELETE and GET probe failed -> keep pending intent row for stale sweep reconciliation.
                val errRes = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tErr")
                }
                assertEquals(HttpStatusCode.BadGateway, errRes.status, errRes.bodyAsText())
                assertEquals(1, countRows("boards", uStillAmbiguous))
                assertEquals(1, countRows("pending_account_deletions", uStillAmbiguous))

                // Once stale grace passes and Clerk later reports Missing, sweep completes DB wipe.
                val futureSweep = Instant.now().plusSeconds(AccountDeletionService.DEFAULT_STALE_INTENT_GRACE_SECONDS + 30L)
                val recoveredSweep = AccountDeletionService(
                    dataSource = dataSource,
                    clerkDeleter = object : ClerkAccountDeleter {
                        override fun deleteUser(userId: String) = ClerkDeleteResult.Deleted
                        override fun checkUserStatus(userId: String) = ClerkUserStatus.Missing
                    },
                    nowProvider = { futureSweep },
                ).sweepPendingDeletions()
                assertEquals(1, recoveredSweep.staleReconciledDeleted)
                assertEquals(0, countRows("boards", uStillAmbiguous))
            }
        }
    }

    @Test
    fun failedMarkClerkDeletedStillBlocksJwtAndHealsPostgresOnNextRequest() {
        val u = "del_mark_fail_${System.nanoTime()}"
        val tok = token(u)
        val auth = auth()
        var markAttempts = 0

        runBlocking {
            testApplication {
                application {
                    module(
                        config,
                        dataSource,
                        auth,
                        clerkDeleter = ClerkAccountDeleter { ClerkDeleteResult.Deleted },
                        runDeletionOutboxWorker = false,
                        accountDeleteBeforeMarkClerk = {
                            markAttempts++
                            error("simulated_mark_outage")
                        },
                    )
                }
                seedUser(client, tok, "MarkFailBoard")

                val res = client.request("/me") {
                    method = HttpMethod.Delete
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.Accepted, res.status, res.bodyAsText())
                assertEquals(3, markAttempts)

                // Even though markClerkDeleted failed all 3 attempts during DB blip, cached JWT is still blocked
                // immediately on recovery and heals clerk_deleted=TRUE in Postgres.
                val postRes = client.request("/boards") {
                    method = HttpMethod.Get
                    header(HttpHeaders.Authorization, "Bearer $tok")
                }
                assertEquals(HttpStatusCode.Unauthorized, postRes.status)

                val markedInDb = dataSource.connection.use { c ->
                    c.prepareStatement("SELECT clerk_deleted FROM pending_account_deletions WHERE user_id = ?").use { ps ->
                        ps.setString(1, u)
                        ps.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
                    }
                }
                assertTrue(markedInDb)

                val sweep = AccountDeletionService(dataSource).sweepPendingDeletions()
                assertEquals(1, sweep.dbWiped)
                assertEquals(0, countRows("boards", u))
            }
        }
    }

    @Test
    fun concurrentDeleteMeAndStaleSweepDoNotEraseFreshIntent() {
        val u = "del_cas_race_${System.nanoTime()}"
        val tok = token(u)
        val auth = auth()
        val staleLookupStarted = CompletableDeferred<Unit>()
        val finishStaleLookup = CompletableDeferred<Unit>()
        val clerkDeleteStarted = CompletableDeferred<Unit>()
        val finishClerkDelete = CompletableDeferred<Unit>()

        runBlocking {
            testApplication {
                application {
                    module(
                        config,
                        dataSource,
                        auth,
                        clerkDeleter = ClerkAccountDeleter {
                            clerkDeleteStarted.complete(Unit)
                            runBlocking { finishClerkDelete.await() }
                            ClerkDeleteResult.Deleted
                        },
                        runDeletionOutboxWorker = false,
                    )
                }
                seedUser(client, tok, "RaceBoard")
                dataSource.connection.use { c ->
                    c.prepareStatement(
                        """
                        INSERT INTO pending_account_deletions (user_id, requested_at, intent_version, active_count, clerk_deleted, db_deleted)
                        VALUES (?, NOW() - INTERVAL '10 minutes', 1, 1, FALSE, FALSE)
                        """.trimIndent(),
                    ).use { ps ->
                        ps.setString(1, u)
                        ps.executeUpdate()
                    }
                }

                val sweepService = AccountDeletionService(
                    dataSource = dataSource,
                    clerkDeleter = object : ClerkAccountDeleter {
                        override fun deleteUser(userId: String) = ClerkDeleteResult.Deleted
                        override fun checkUserStatus(userId: String): ClerkUserStatus {
                            staleLookupStarted.complete(Unit)
                            runBlocking { finishStaleLookup.await() }
                            return ClerkUserStatus.Exists
                        }
                    },
                )

                val sweepJob = launch { sweepService.sweepPendingDeletions() }
                staleLookupStarted.await()

                // While stale sweep pauses with Exists for intent_version=1, a fresh DELETE /me bumps intent_version=2.
                val deleteJob = launch {
                    val res = client.request("/me") {
                        method = HttpMethod.Delete
                        header(HttpHeaders.Authorization, "Bearer $tok")
                    }
                    assertEquals(HttpStatusCode.OK, res.status, res.bodyAsText())
                }
                clerkDeleteStarted.await()
                finishStaleLookup.complete(Unit)
                sweepJob.join()

                // Stale sweep MUST NOT have deleted intent_version=2 before the active DELETE /me finished!
                assertEquals(1, countRows("pending_account_deletions", u))

                finishClerkDelete.complete(Unit)
                deleteJob.join()
                assertEquals(0, countRows("boards", u))
            }
        }
    }


    @Test
    fun staleMissingClosesStreamsEvenWhenWipeFails() = runBlocking {
        val u = "del_stale_close_${System.nanoTime()}"
        val closed = CopyOnWriteArrayList<String>()
        val staleAt = UtcTime.formatUtcIsoEpoch(Instant.now().minusSeconds(600).epochSecond)
        dataSource.connection.use { c ->
            c.prepareStatement(
                "INSERT INTO boards (id, user_id, name, template) VALUES (?::uuid, ?, 'Stale', 'blank')",
            ).use { ps ->
                ps.setString(1, UuidV7.generate())
                ps.setString(2, u)
                ps.executeUpdate()
            }
            c.prepareStatement(
                "INSERT INTO pending_account_deletions (user_id, requested_at, active_count, clerk_deleted, db_deleted) " +
                    "VALUES (?, ?::timestamptz, 1, FALSE, FALSE)",
            ).use { ps ->
                ps.setString(1, u)
                ps.setString(2, staleAt)
                ps.executeUpdate()
            }
        }
        val suffix = System.nanoTime().toString().takeLast(12)
        val fn = "test_fail_wipe_$suffix"
        val trg = "test_fail_wipe_trg_$suffix"
        dataSource.connection.use { c ->
            c.createStatement().use { st ->
                st.execute(
                    "CREATE OR REPLACE FUNCTION $fn() RETURNS trigger AS \$\$ " +
                        "BEGIN IF OLD.user_id = '$u' THEN RAISE EXCEPTION 'wipe failed'; END IF; RETURN OLD; END; " +
                        "\$\$ LANGUAGE plpgsql",
                )
                st.execute("CREATE TRIGGER $trg BEFORE DELETE ON boards FOR EACH ROW EXECUTE FUNCTION $fn()")
            }
        }
        val service = AccountDeletionService(
            dataSource = dataSource,
            clerkDeleter = object : ClerkAccountDeleter {
                override fun deleteUser(userId: String) = ClerkDeleteResult.Deleted
                override fun checkUserStatus(userId: String) = ClerkUserStatus.Missing
            },
            streamCloser = object : com.vabotham.server.events.UserStreamCloser {
                override suspend fun closeUser(userId: String) {
                    closed += userId
                }
            },
            nowProvider = { Instant.now() },
        )
        try {
            val sweep = service.sweepPendingDeletions()
            assertTrue(sweep.lockAcquired)
            assertEquals(1, sweep.staleFailed)
            assertTrue(closed.contains(u), "streams must close once Clerk deletion is confirmed even if DB wipe fails")
            dataSource.connection.use { c ->
                c.prepareStatement("SELECT clerk_deleted FROM pending_account_deletions WHERE user_id = ?").use { ps ->
                    ps.setString(1, u)
                    ps.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertTrue(rs.getBoolean(1))
                    }
                }
            }
        } finally {
            dataSource.connection.use { c ->
                c.createStatement().use { st ->
                    st.execute("DROP TRIGGER IF EXISTS $trg ON boards")
                    st.execute("DROP FUNCTION IF EXISTS $fn()")
                }
                c.prepareStatement("DELETE FROM pending_account_deletions WHERE user_id = ?").use { ps ->
                    ps.setString(1, u)
                    ps.executeUpdate()
                }
                c.prepareStatement("DELETE FROM boards WHERE user_id = ?").use { ps ->
                    ps.setString(1, u)
                    ps.executeUpdate()
                }
            }
        }
    }

    @Test
    fun maxLifetimeDesktopTokenRemainsBlockedAcrossSweepUntilExpiredAndPoolSafeDuringCloseUser() {
        val u = "del_max_ttl_${System.nanoTime()}"
        val startEpoch = Instant.now().epochSecond
        assertEquals(
            JwtVerifier.MAX_TOKEN_TTL_SECS + 2 * JwtVerifier.CLOCK_LEEWAY_SECS,
            AccountDeletionService.DEFAULT_TOMBSTONE_RETENTION_SECONDS,
        )
        val maxExpToken = TestJwt.signJwt(
            TestKeys.key1,
            TEST_KID_1,
            TestJwt.claimsJson(
                sub = u,
                email = "$u@example.test",
                exp = startEpoch + JwtVerifier.MAX_TOKEN_TTL_SECS + JwtVerifier.CLOCK_LEEWAY_SECS,
                nbf = startEpoch - 5,
            ),
        )
        var currentEpoch = startEpoch
        val dynamicAuth = buildTestAuth(
            config = config,
            fetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
            epochClock = { currentEpoch },
            nanoClock = { 0L },
        )

        runBlocking {
            testApplication {
                application {
                    module(
                        config,
                        dataSource,
                        dynamicAuth,
                        clerkDeleter = ClerkAccountDeleter { ClerkDeleteResult.Deleted },
                        runDeletionOutboxWorker = false,
                    )
                }
                seedUser(client, maxExpToken, "LongTokenBoard")
                assertEquals(
                    HttpStatusCode.OK,
                    client.request("/me") {
                        method = HttpMethod.Delete
                        header(HttpHeaders.Authorization, "Bearer $maxExpToken")
                    }.status,
                )

                // Even late in the token lifetime, tombstone stays and blocks the max-TTL Desktop OAuth token.
                val beforeExpiry = Instant.ofEpochSecond(startEpoch + JwtVerifier.MAX_TOKEN_TTL_SECS - 100L)
                currentEpoch = beforeExpiry.epochSecond
                Database.createDataSource(config.copy(dbPoolSize = 1)).use { singlePool ->
                    var acquiredInsideClose = false
                    val singlePoolService = AccountDeletionService(
                        dataSource = singlePool,
                        nowProvider = { beforeExpiry },
                        streamCloser = object : com.vabotham.server.events.UserStreamCloser {
                            override suspend fun closeUser(userId: String) {
                                // Proves closeUser never runs while holding the DB pool's sole connection.
                                singlePool.connection.use { c ->
                                    c.createStatement().use { st -> st.executeQuery("SELECT 1").close() }
                                }
                                acquiredInsideClose = true
                            }
                        },
                    )
                    // Seed another pending wipe to exercise Phase 1b closeUser on singlePool.
                    singlePool.connection.use { c ->
                        c.prepareStatement(
                            "INSERT INTO pending_account_deletions (user_id, clerk_deleted, db_deleted) VALUES (?, TRUE, FALSE)",
                        ).use { ps ->
                            ps.setString(1, "del_pool_close_${System.nanoTime()}")
                            ps.executeUpdate()
                        }
                    }
                    singlePoolService.sweepPendingDeletions()
                    assertTrue(acquiredInsideClose)
                }
                assertEquals(1, countRows("pending_account_deletions", u))
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.request("/boards") {
                        method = HttpMethod.Get
                        header(HttpHeaders.Authorization, "Bearer $maxExpToken")
                    }.status,
                )

                // Once retention > MAX_TOKEN_TTL_SECS + 2 * CLOCK_LEEWAY_SECS passes, tombstone prunes AND JWT itself is expired.
                val afterRetention = Instant.ofEpochSecond(startEpoch + AccountDeletionService.DEFAULT_TOMBSTONE_RETENTION_SECONDS + 30L)
                currentEpoch = afterRetention.epochSecond
                AccountDeletionService(dataSource, nowProvider = { afterRetention }).sweepPendingDeletions()
                assertEquals(0, countRows("pending_account_deletions", u))
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.request("/boards") {
                        method = HttpMethod.Get
                        header(HttpHeaders.Authorization, "Bearer $maxExpToken")
                    }.status,
                )
            }
        }
    }

    @Test
    fun sweepSkipsCleanlyWhenOutboxAdvisoryLockHeldByAnotherRunner() = runBlocking {
        val u = "del_outbox_lock_${System.nanoTime()}"
        dataSource.connection.use { c ->
            c.prepareStatement(
                "INSERT INTO pending_account_deletions (user_id, clerk_deleted, db_deleted) VALUES (?, TRUE, FALSE)",
            ).use { ps ->
                ps.setString(1, u)
                ps.executeUpdate()
            }
        }
        dataSource.connection.use { lockConn ->
            lockConn.createStatement().use { st ->
                st.execute("SELECT pg_advisory_lock(${AccountDeletionService.OUTBOX_ADVISORY_LOCK_ID})")
            }
            try {
                val contended = AccountDeletionService(dataSource).sweepPendingDeletions()
                assertFalse(contended.lockAcquired)
                assertEquals(0, contended.dbWiped)
                val stillPending = dataSource.connection.use { c ->
                    c.prepareStatement(
                        "SELECT db_deleted FROM pending_account_deletions WHERE user_id = ?",
                    ).use { ps ->
                        ps.setString(1, u)
                        ps.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
                    }
                }
                assertFalse(stillPending, "Contended sweep must not touch pending rows")
            } finally {
                lockConn.createStatement().use { st ->
                    st.execute("SELECT pg_advisory_unlock(${AccountDeletionService.OUTBOX_ADVISORY_LOCK_ID})")
                }
            }
        }
        val released = AccountDeletionService(dataSource).sweepPendingDeletions()
        assertTrue(released.lockAcquired)
        val dbDeleted = dataSource.connection.use { c ->
            c.prepareStatement("SELECT db_deleted FROM pending_account_deletions WHERE user_id = ?").use { ps ->
                ps.setString(1, u)
                ps.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
            }
        }
        assertTrue(dbDeleted)
        cleanupPendingUser(u)
    }
}
