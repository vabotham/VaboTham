package com.vabotham.server.http

import com.vabotham.core.VaboThamJson
import com.vabotham.server.auth.ClerkAuth
import com.vabotham.server.auth.HttpJwksFetcher
import com.vabotham.server.auth.MockJwksServer
import com.vabotham.server.auth.TEST_ISSUER
import com.vabotham.server.auth.TEST_KID_1
import com.vabotham.server.auth.TestJwt
import com.vabotham.server.auth.TestKeys
import com.vabotham.server.auth.buildTestAuth
import com.vabotham.server.auth.testConfig
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.module
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.Application
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EdgeProtectionTest {
    private val now = 1_760_000_000L

    private fun token(
        sub: String = "user_abc123",
        keyPair: java.security.KeyPair = TestKeys.key1,
        kid: String = TEST_KID_1,
    ): String = TestJwt.signJwt(
        keyPair,
        kid,
        TestJwt.claimsJson(sub = sub, exp = now + 300, nbf = now - 5),
    )

    private fun buildAuth(
        server: MockJwksServer,
        config: ServerConfig,
        nanoClock: () -> Long = { 0L },
    ): ClerkAuth = buildTestAuth(
        config = config,
        fetcher = HttpJwksFetcher(timeout = Duration.ofSeconds(2)),
        epochClock = { now },
        nanoClock = nanoClock,
    )

    private fun Application.installTestRoutes() {
        // Application.module already installs routing; adding routes extends it.
        routing {
            post("/echo") {
                val text = call.receiveText()
                call.respondText(text, ContentType.Text.Plain)
            }
            post("/json-echo") {
                val obj = call.receiveJsonObject()
                call.respondText(obj.toString(), ContentType.Application.Json)
            }
            get("/events") {
                call.respondText("ok", ContentType.Text.Plain)
            }
            get("/test-conflict") {
                throw ApiException.conflict("a record with the same unique value already exists")
            }
            get("/test-validation") {
                throw ApiException.validation("name cannot be empty")
            }
            get("/test-not-found") {
                throw ApiException.notFound()
            }
            get("/test-crash") {
                throw IllegalStateException("SELECT * FROM secret_table /tmp/internal/path")
            }
        }
    }

    private fun assertSecurityHeaders(headers: io.ktor.http.Headers) {
        assertEquals("nosniff", headers["X-Content-Type-Options"])
        assertEquals("DENY", headers["X-Frame-Options"])
        assertEquals("no-referrer", headers["Referrer-Policy"])
    }

    @Test
    fun corsPreflightHeadersAndDisallowedOrigin() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url, trustProxyHops = 1).copy(
                allowedOrigins = listOf("http://localhost:1420"),
            )
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }

                    val preflight = client.request("/boards") {
                        method = HttpMethod.Options
                        header(HttpHeaders.Origin, "http://localhost:1420")
                        header("Access-Control-Request-Method", "POST")
                    }
                    assertEquals(HttpStatusCode.NoContent, preflight.status)
                    assertEquals("http://localhost:1420", preflight.headers[HttpHeaders.AccessControlAllowOrigin])
                    assertEquals("Origin", preflight.headers[HttpHeaders.Vary])
                    assertEquals(
                        "GET,POST,PATCH,DELETE,OPTIONS",
                        preflight.headers[HttpHeaders.AccessControlAllowMethods],
                    )
                    assertEquals(
                        "Authorization,Content-Type,Idempotency-Key,X-Request-Id,X-Client-Platform,X-App-Version,Accept-Language,Last-Event-ID",
                        preflight.headers[HttpHeaders.AccessControlAllowHeaders],
                    )
                    assertNull(preflight.headers["Access-Control-Allow-Credentials"])
                    assertSecurityHeaders(preflight.headers)

                    val disallowed = client.request("/boards") {
                        method = HttpMethod.Options
                        header(HttpHeaders.Origin, "https://evil.example")
                    }
                    assertEquals(HttpStatusCode.NoContent, disallowed.status)
                    assertNull(disallowed.headers[HttpHeaders.AccessControlAllowOrigin])
                    assertNull(disallowed.headers[HttpHeaders.AccessControlAllowMethods])
                    assertNull(disallowed.headers[HttpHeaders.AccessControlAllowHeaders])
                    assertNull(disallowed.headers[HttpHeaders.Vary])
                    assertSecurityHeaders(disallowed.headers)

                    // Normal request with allowed/disallowed origins.
                    val allowedGet = client.get("/health") {
                        header(HttpHeaders.Origin, "http://localhost:1420")
                    }
                    assertEquals(HttpStatusCode.OK, allowedGet.status)
                    assertEquals(
                        "http://localhost:1420",
                        allowedGet.headers[HttpHeaders.AccessControlAllowOrigin],
                    )
                    assertEquals("Origin", allowedGet.headers[HttpHeaders.Vary])
                    assertEquals("X-Request-Id, Content-Disposition", allowedGet.headers[HttpHeaders.AccessControlExposeHeaders])
                    assertSecurityHeaders(allowedGet.headers)
                    assertEquals("no-store", allowedGet.headers[HttpHeaders.CacheControl])

                    val disallowedGet = client.get("/health") {
                        header(HttpHeaders.Origin, "https://evil.example")
                    }
                    assertEquals(HttpStatusCode.OK, disallowedGet.status)
                    assertNull(disallowedGet.headers[HttpHeaders.AccessControlAllowOrigin])
                    assertNull(disallowedGet.headers[HttpHeaders.Vary])
                    assertSecurityHeaders(disallowedGet.headers)

                    // Auth 401 also includes edge security headers and allowed CORS header.
                    val unauth = client.get("/me") {
                        header(HttpHeaders.Origin, "http://localhost:1420")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, unauth.status)
                    assertEquals(
                        "http://localhost:1420",
                        unauth.headers[HttpHeaders.AccessControlAllowOrigin],
                    )
                    assertSecurityHeaders(unauth.headers)
                    assertEquals("no-store", unauth.headers[HttpHeaders.CacheControl])
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun cacheControlIsNoStoreExceptEvents() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application {
                        module(config, auth = auth)
                        routing {
                            get("/events") { call.respondText("ok", ContentType.Text.Plain) }
                        }
                    }
                    val events = client.get("/events") {
                        header(HttpHeaders.Authorization, "Bearer ${token(sub = "events-user")}")
                    }
                    assertEquals(HttpStatusCode.OK, events.status)
                    assertNull(events.headers[HttpHeaders.CacheControl])
                    assertSecurityHeaders(events.headers)

                    val nonCanonicalEvents = client.get("http://localhost//events") {
                        header(HttpHeaders.Authorization, "Bearer ${token(sub = "events-user")}")
                    }
                    assertEquals(HttpStatusCode.OK, nonCanonicalEvents.status)
                    assertNull(nonCanonicalEvents.headers[HttpHeaders.CacheControl])

                    val normal = client.get("/health")
                    assertEquals("no-store", normal.headers[HttpHeaders.CacheControl])
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun json404EnvelopesAndNoInternals() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application {
                        module(config, auth = auth)
                        installTestRoutes()
                    }
                    val valid = token()

                    val unknown = client.get("/does-not-exist") {
                        header(HttpHeaders.Authorization, "Bearer $valid")
                    }
                    assertEquals(HttpStatusCode.NotFound, unknown.status)
                    assertEquals(
                        """{"error":{"code":"not_found","message":"route not found"}}""",
                        unknown.bodyAsText(),
                    )
                    assertEquals(ContentType.Application.Json, unknown.contentType()?.withoutParameters())
                    assertSecurityHeaders(unknown.headers)

                    // Method mismatch on public /health -> JSON 404 route not found.
                    val wrongMethod = client.request("/health") { method = HttpMethod.Post }
                    assertEquals(HttpStatusCode.NotFound, wrongMethod.status)
                    assertEquals(
                        """{"error":{"code":"not_found","message":"route not found"}}""",
                        wrongMethod.bodyAsText(),
                    )

                    val conflict = client.get("/test-conflict") {
                        header(HttpHeaders.Authorization, "Bearer $valid")
                    }
                    assertEquals(HttpStatusCode.Conflict, conflict.status)
                    assertEquals(
                        """{"error":{"code":"conflict","message":"a record with the same unique value already exists"}}""",
                        conflict.bodyAsText(),
                    )

                    val validation = client.get("/test-validation") {
                        header(HttpHeaders.Authorization, "Bearer $valid")
                    }
                    assertEquals(HttpStatusCode.BadRequest, validation.status)
                    assertEquals(
                        """{"error":{"code":"validation_error","message":"name cannot be empty"}}""",
                        validation.bodyAsText(),
                    )

                    val resourceNotFound = client.get("/test-not-found") {
                        header(HttpHeaders.Authorization, "Bearer $valid")
                    }
                    assertEquals(HttpStatusCode.NotFound, resourceNotFound.status)
                    assertEquals(
                        """{"error":{"code":"not_found","message":"resource not found"}}""",
                        resourceNotFound.bodyAsText(),
                    )

                    val crash = client.get("/test-crash") {
                        header(HttpHeaders.Authorization, "Bearer $valid")
                    }
                    assertEquals(HttpStatusCode.InternalServerError, crash.status)
                    val crashBody = crash.bodyAsText()
                    assertEquals(
                        """{"error":{"code":"internal_error","message":"an internal error occurred"}}""",
                        crashBody,
                    )
                    assertFalse(crashBody.contains("secret_table"))
                    assertFalse(crashBody.contains("/tmp/internal/path"))
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun strictJsonContentTypeAndMalformedJson() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application {
                        module(config, auth = auth)
                        installTestRoutes()
                    }
                    val valid = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Application.Json)
                        setBody("""{"hello":"world"}""")
                    }
                    assertEquals(HttpStatusCode.OK, valid.status)
                    assertEquals("""{"hello":"world"}""", valid.bodyAsText())

                    val wrongType = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Text.Plain)
                        setBody("""{"hello":"world"}""")
                    }
                    assertEquals(HttpStatusCode.UnsupportedMediaType, wrongType.status)
                    assertEquals(
                        """{"error":{"code":"unsupported_media_type","message":"Content-Type must be application/json"}}""",
                        wrongType.bodyAsText(),
                    )

                    val noType = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        setBody("""{"hello":"world"}""")
                    }
                    assertEquals(HttpStatusCode.UnsupportedMediaType, noType.status)

                    val malformed = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Application.Json)
                        setBody("""{"hello":""")
                    }
                    assertEquals(HttpStatusCode.BadRequest, malformed.status)
                    assertEquals(
                        """{"error":{"code":"bad_request","message":"invalid JSON body"}}""",
                        malformed.bodyAsText(),
                    )

                    val arrayBody = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Application.Json)
                        setBody("""[1,2,3]""")
                    }
                    assertEquals(HttpStatusCode.BadRequest, arrayBody.status)
                    assertEquals(
                        """{"error":{"code":"bad_request","message":"invalid JSON body"}}""",
                        arrayBody.bodyAsText(),
                    )

                    val emptyBody = client.post("/json-echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Application.Json)
                        setBody("")
                    }
                    assertEquals(HttpStatusCode.BadRequest, emptyBody.status)
                    assertEquals(
                        """{"error":{"code":"bad_request","message":"invalid JSON body"}}""",
                        emptyBody.bodyAsText(),
                    )
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun bodyCapsGlobalAndImportIncludingChunkedReceive() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url).copy(maxBodyBytes = 1024L)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application {
                        module(config, auth = auth)
                        installTestRoutes()
                    }

                    val okBody = "a".repeat(1024)
                    val allowed = client.post("/echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        setBody(okBody)
                    }
                    assertEquals(HttpStatusCode.OK, allowed.status)
                    assertEquals(okBody, allowed.bodyAsText())

                    val tooBig = client.post("/echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        setBody("a".repeat(1025))
                    }
                    assertEquals(HttpStatusCode.PayloadTooLarge, tooBig.status)
                    assertEquals(
                        """{"error":{"code":"payload_too_large","message":"request body exceeds maximum allowed size"}}""",
                        tooBig.bodyAsText(),
                    )

                    // Import cap is 2 MiB and enforced before auth/route (no /import/trello route needed).
                    val importTooBig = client.post("/import/trello") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        contentType(ContentType.Application.Json)
                        setBody(ByteArray(2 * 1024 * 1024 + 1) { 'x'.code.toByte() })
                    }
                    assertEquals(HttpStatusCode.PayloadTooLarge, importTooBig.status)
                    assertEquals(
                        """{"error":{"code":"payload_too_large","message":"Trello JSON export exceeds 2 MiB limit"}}""",
                        importTooBig.bodyAsText(),
                    )

                    // Contract parity: auth runs before import content-type/empty checks.
                    val importUnauthWrongType = client.post("/import/trello") {
                        contentType(ContentType.Text.Plain)
                        setBody("{}")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, importUnauthWrongType.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"missing bearer token"}}""",
                        importUnauthWrongType.bodyAsText(),
                    )

                    // Chunked/unknown Content-Length body over cap is rejected during receive via RequestBodyLimit.
                    val chunked = client.post("/echo") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                        setBody(object : OutgoingContent.ReadChannelContent() {
                            override val contentType = ContentType.Application.OctetStream
                            override fun readFrom(): ByteReadChannel =
                                ByteReadChannel(ByteArray(2048) { 'b'.code.toByte() })
                        })
                    }
                    assertEquals(HttpStatusCode.PayloadTooLarge, chunked.status)
                    assertEquals(
                        """{"error":{"code":"payload_too_large","message":"request body exceeds maximum allowed size"}}""",
                        chunked.bodyAsText(),
                    )
                }
            }
        } finally {
            server.close()
        }
    }


    @Test
    fun normalizedPathsEnforceBodyCapsSseRateLimitAndPublicHealth() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url).copy(maxBodyBytes = 64L * 1024L)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application {
                        module(config, auth = auth)
                        installTestRoutes()
                    }

                    val telemetryBody = ByteArray(ServerConfig.TELEMETRY_MAX_BODY_BYTES.toInt() + 1) { ' '.code.toByte() }
                    for (path in listOf("/telemetry/errors", "//telemetry/errors", "/%74elemetry/errors")) {
                        val response = client.post("http://localhost$path") {
                            header(HttpHeaders.Authorization, "Bearer ${token(sub = "telemetry-cap")}")
                            contentType(ContentType.Application.Json)
                            setBody(telemetryBody)
                        }
                        assertEquals(HttpStatusCode.PayloadTooLarge, response.status, "expected telemetry cap on $path")
                    }

                    val importBody = ByteArray(65 * 1024) { 'x'.code.toByte() }
                    for (path in listOf("/import/trello", "//import/trello", "/%69mport/trello")) {
                        val response = client.post("http://localhost$path") {
                            header(HttpHeaders.Authorization, "Bearer ${token(sub = "import-cap")}")
                            contentType(ContentType.Application.Json)
                            setBody(importBody)
                        }
                        assertEquals(HttpStatusCode.NotFound, response.status, "expected import cap pass-through on $path")
                    }

                    val viewer = token(sub = "sse-noncanonical")
                    repeat(5) { index ->
                        val path = if (index % 2 == 0) "//events" else "/%65vents"
                        val response = client.get("http://localhost$path") {
                            header(HttpHeaders.Authorization, "Bearer $viewer")
                        }
                        assertEquals(HttpStatusCode.OK, response.status, "sse $index on $path")
                    }
                    val limited = client.get("http://localhost//events") {
                        header(HttpHeaders.Authorization, "Bearer $viewer")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                    assertEquals("10", limited.headers[HttpHeaders.RetryAfter])

                    val health = client.get("http://localhost//health")
                    assertEquals(HttpStatusCode.OK, health.status)
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun authTokenBucketsOverHttpReturnRetryAfterAndIsolateUsers() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url, trustProxyHops = 1)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }
                    val writer = token(sub = "writer")
                    repeat(30) {
                        val response = client.post("/does-not-exist") {
                            header(HttpHeaders.Authorization, "Bearer $writer")
                        }
                        assertEquals(HttpStatusCode.NotFound, response.status, "write $it")
                    }
                    val writeLimited = client.post("/does-not-exist") {
                        header(HttpHeaders.Authorization, "Bearer $writer")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, writeLimited.status)
                    assertEquals("1", writeLimited.headers[HttpHeaders.RetryAfter])
                    assertEquals(
                        """{"error":{"code":"rate_limited","message":"too many requests, please retry shortly"}}""",
                        writeLimited.bodyAsText(),
                    )

                    // Different user isolated.
                    val other = client.post("/does-not-exist") {
                        header(HttpHeaders.Authorization, "Bearer ${token(sub = "other-writer")}")
                    }
                    assertEquals(HttpStatusCode.NotFound, other.status)

                    // SSE bucket uses path /events, burst 5, Retry-After 10.
                    val viewer = token(sub = "viewer")
                    repeat(5) {
                        val response = client.get("/events") {
                            header(HttpHeaders.Authorization, "Bearer $viewer")
                        }
                        assertEquals(HttpStatusCode.NotFound, response.status, "sse $it")
                    }
                    val sseLimited = client.get("/events") {
                        header(HttpHeaders.Authorization, "Bearer $viewer")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, sseLimited.status)
                    assertEquals("10", sseLimited.headers[HttpHeaders.RetryAfter])
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun trustedProxySpoofCannotBypassFailedAuthLimit() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val config = testConfig(server.url, trustProxyHops = 1)
            val auth = buildAuth(server, config)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }
                    repeat(20) {
                        val response = client.get("/me") {
                            header("X-Forwarded-For", "203.0.113.5")
                        }
                        assertEquals(HttpStatusCode.Unauthorized, response.status)
                    }
                    // Spoofed left-most IP does not bypass right-most blocked hop.
                    val spoofedLeft = client.get("/me") {
                        header("X-Forwarded-For", "1.2.3.4, 203.0.113.5")
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, spoofedLeft.status)
                    assertEquals("1", spoofedLeft.headers[HttpHeaders.RetryAfter])

                    // Spoofed blocked left-most IP with clean right-most hop is allowed.
                    val spoofedBlocked = client.get("/me") {
                        header("X-Forwarded-For", "203.0.113.5, 203.0.113.9")
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.OK, spoofedBlocked.status)
                }
            }
        } finally {
            server.close()
        }
    }
}
