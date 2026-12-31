package com.vabotham.server.auth

import com.vabotham.server.module
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthHttpTest {
    private val now = 1_760_000_000L

    private fun token(
        keyPair: java.security.KeyPair = TestKeys.key1,
        kid: String = TEST_KID_1,
        sub: String = "user_abc123",
        email: String? = "test@example.com",
    ): String = TestJwt.signJwt(
        keyPair,
        kid,
        TestJwt.claimsJson(sub = sub, email = email, exp = now + 300, nbf = now - 5),
    )

    private fun buildAuth(
        server: MockJwksServer,
        trustProxyHops: Int = 1,
        metricsToken: String = "",
        nanos: () -> Long = { 0L },
    ): Pair<com.vabotham.server.config.ServerConfig, ClerkAuth> {
        val config = testConfig(server.url, trustProxyHops = trustProxyHops, metricsToken = metricsToken)
        val auth = buildTestAuth(
            config = config,
            fetcher = HttpJwksFetcher(timeout = java.time.Duration.ofSeconds(2)),
            epochClock = { now },
            nanoClock = nanos,
        )
        return config to auth
    }

    @Test
    fun healthIsPublicAndProtectedRouteUsesJsonEnvelope() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val (config, auth) = buildAuth(server)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }

                    val health = client.get("/health")
                    assertEquals(HttpStatusCode.OK, health.status)
                    assertEquals("""{"status":"ok"}""", health.bodyAsText())

                    val unauth = client.get("/me")
                    assertEquals(HttpStatusCode.Unauthorized, unauth.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"missing bearer token"}}""",
                        unauth.bodyAsText(),
                    )
                    assertEquals(ContentType.Application.Json, unauth.contentType()?.withoutParameters())
                    assertNull(unauth.headers[HttpHeaders.RetryAfter])

                    val unknownPath = client.get("/boards")
                    assertEquals(HttpStatusCode.Unauthorized, unknownPath.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"missing bearer token"}}""",
                        unknownPath.bodyAsText(),
                    )

                    val opaque = client.get("/me") {
                        header(HttpHeaders.Authorization, "Bearer opaque_not_a_jwt")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, opaque.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"invalid bearer token"}}""",
                        opaque.bodyAsText(),
                    )
                    assertEquals(1, server.requestCount.get())
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun validTokenReturnsMeWithEmailAndNullEmailVariants() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val (config, auth) = buildAuth(server)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }

                    val withEmail = client.get("/me") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.OK, withEmail.status)
                    assertEquals(
                        """{"user_id":"user_abc123","email":"test@example.com"}""",
                        withEmail.bodyAsText(),
                    )
                    assertEquals(ContentType.Application.Json, withEmail.contentType()?.withoutParameters())

                    val noEmail = client.get("/me") {
                        header(HttpHeaders.Authorization, "bearer ${token(email = null)}")
                    }
                    assertEquals(HttpStatusCode.OK, noEmail.status)
                    assertEquals(
                        """{"user_id":"user_abc123","email":null}""",
                        noEmail.bodyAsText(),
                    )

                    val wrongKey = client.get("/me") {
                        header(
                            HttpHeaders.Authorization,
                            "Bearer ${token(keyPair = TestKeys.key2, kid = TEST_KID_1)}",
                        )
                    }
                    assertEquals(HttpStatusCode.Unauthorized, wrongKey.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"invalid bearer token"}}""",
                        wrongKey.bodyAsText(),
                    )
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun keyRotationRefreshesJwksOnceAndUnknownKidCooldownApplies() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val (config, auth) = buildAuth(server)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }

                    val first = client.get("/me") {
                        header(HttpHeaders.Authorization, "Bearer ${token(sub = "user_1")}")
                    }
                    assertEquals(HttpStatusCode.OK, first.status)
                    assertEquals(1, server.requestCount.get())

                    server.setJwks(TestKeys.key2 to TEST_KID_2)
                    val second = client.get("/me") {
                        header(
                            HttpHeaders.Authorization,
                            "Bearer ${token(keyPair = TestKeys.key2, kid = TEST_KID_2, sub = "user_2")}",
                        )
                    }
                    assertEquals(HttpStatusCode.OK, second.status)
                    assertEquals(
                        """{"user_id":"user_2","email":"test@example.com"}""",
                        second.bodyAsText(),
                    )
                    assertEquals(2, server.requestCount.get())

                    // Unknown kid within 15s cooldown returns 401 without another JWKS fetch.
                    val oldKid = client.get("/me") {
                        header(
                            HttpHeaders.Authorization,
                            "Bearer ${token(sub = "user_3")}",
                        )
                    }
                    assertEquals(HttpStatusCode.Unauthorized, oldKid.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"invalid bearer token"}}""",
                        oldKid.bodyAsText(),
                    )
                    assertEquals(2, server.requestCount.get())
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun failedAuthRateLimitReturns429WithRetryAfterAndHealthStillExempt() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val (config, auth) = buildAuth(server, trustProxyHops = 1)
            runBlocking {
                testApplication {
                    application { module(config, auth = auth) }

                    repeat(20) {
                        val response = client.get("/me") {
                            header("X-Forwarded-For", "198.51.100.9")
                        }
                        assertEquals(HttpStatusCode.Unauthorized, response.status)
                    }
                    val limited = client.get("/me") {
                        header("X-Forwarded-For", "198.51.100.9")
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                    assertEquals("1", limited.headers[HttpHeaders.RetryAfter])
                    assertEquals(
                        """{"error":{"code":"rate_limited","message":"too many requests, please retry shortly"}}""",
                        limited.bodyAsText(),
                    )

                    // Another IP is unaffected.
                    val otherIp = client.get("/me") {
                        header("X-Forwarded-For", "198.51.100.10")
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.OK, otherIp.status)

                    // Health remains exempt even for a blocked IP.
                    val health = client.get("/health") {
                        header("X-Forwarded-For", "198.51.100.9")
                    }
                    assertEquals(HttpStatusCode.OK, health.status)
                    assertTrue(health.bodyAsText().contains("\"ok\""))
                }
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun metricsIsDisabledWhenUnsetAndRequiresDedicatedTokenWhenSet() {
        val server = MockJwksServer(TestJwt.jwksJson(TestKeys.key1, TEST_KID_1))
        try {
            val (unsetConfig, unsetAuth) = buildAuth(server, metricsToken = "")
            runBlocking {
                testApplication {
                    application { module(unsetConfig, auth = unsetAuth) }

                    val unauth = client.get("/metrics")
                    assertEquals(HttpStatusCode.NotFound, unauth.status)
                    assertEquals(
                        """{"error":{"code":"not_found","message":"route not found"}}""",
                        unauth.bodyAsText(),
                    )

                    val clerkJwt = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.NotFound, clerkJwt.status)
                    assertEquals(
                        """{"error":{"code":"not_found","message":"route not found"}}""",
                        clerkJwt.bodyAsText(),
                    )

                    val nonCanonicalPaths = listOf(
                        "//metrics",
                        "///metrics",
                        "/%6d%65%74%72%69%63%73",
                        "/m%65trics",
                        "//%6d%65%74%72%69%63%73",
                        "/metrics/",
                        "/metrics?foo=1",
                    )
                    for (variant in nonCanonicalPaths) {
                        val variantClerk = client.get("http://localhost$variant") {
                            header(HttpHeaders.Authorization, "Bearer ${token()}")
                        }
                        assertEquals(HttpStatusCode.NotFound, variantClerk.status, "expected 404 for Clerk JWT on $variant")
                        val variantUnauth = client.get("http://localhost$variant")
                        assertEquals(HttpStatusCode.NotFound, variantUnauth.status, "expected 404 for unauth on $variant")
                    }
                    assertEquals(HttpStatusCode.NoContent, client.options("/metrics").status)
                }
            }

            val secret = "ops-metrics-token-0123456789"
            val (setConfig, setAuth) = buildAuth(server, trustProxyHops = 1, metricsToken = secret)
            runBlocking {
                testApplication {
                    application { module(setConfig, auth = setAuth) }

                    val ok = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.OK, ok.status)
                    assertTrue(ok.bodyAsText().contains("\"requests\""))
                    assertTrue(ok.bodyAsText().contains("\"active_sse_streams\""))

                    val okQuery = client.get("/metrics?foo=1") {
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.OK, okQuery.status)

                    val lowercaseBearer = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "bearer $secret")
                    }
                    assertEquals(HttpStatusCode.OK, lowercaseBearer.status)

                    val postWithToken = client.post("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.NotFound, postWithToken.status)

                    val headWithToken = client.head("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.NotFound, headWithToken.status)
                    assertEquals(HttpStatusCode.NoContent, client.options("/metrics").status)

                    val nonCanonicalPaths = listOf(
                        "//metrics",
                        "///metrics",
                        "/%6d%65%74%72%69%63%73",
                        "/m%65trics",
                        "//%6d%65%74%72%69%63%73",
                        "/metrics/",
                        "/metrics?foo=1",
                    )
                    for (variant in nonCanonicalPaths) {
                        assertTrue(isMetricsPath(variant), "expected isMetricsPath($variant) to be true")
                        val variantClerk = client.get("http://localhost$variant") {
                            header("X-Forwarded-For", "198.51.100.55")
                            header(HttpHeaders.Authorization, "Bearer ${token()}")
                        }
                        assertEquals(HttpStatusCode.Unauthorized, variantClerk.status, "expected 401 for Clerk JWT on $variant")
                        val variantUnauth = client.get("http://localhost$variant") {
                            header("X-Forwarded-For", "198.51.100.55")
                        }
                        assertEquals(HttpStatusCode.Unauthorized, variantUnauth.status, "expected 401 for unauth on $variant")
                    }
                    assertTrue(!isMetricsPath("/metrics/extra"))
                    assertTrue(!isMetricsPath("/me"))
                    assertTrue(!isMetricsPath("/"))
                    assertTrue(!isMetricsPath("/%ZZ"))
                    assertTrue(!isMetricsPath("/%6"))

                    // Malformed percent-encoded paths must not throw 500 internal_error.
                    val malformedUnauth = client.get("http://localhost/%ZZ") {
                        header("X-Forwarded-For", "198.51.100.56")
                    }
                    assertTrue(malformedUnauth.status != HttpStatusCode.InternalServerError, "unexpected 500 for /%ZZ")
                    val malformedTrunc = client.get("http://localhost/%6") {
                        header("X-Forwarded-For", "198.51.100.56")
                    }
                    assertTrue(malformedTrunc.status != HttpStatusCode.InternalServerError, "unexpected 500 for /%6")

                    val clerkRejected = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer ${token()}")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, clerkRejected.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"invalid bearer token"}}""",
                        clerkRejected.bodyAsText(),
                    )

                    val wrongToken = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer wrong-token")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, wrongToken.status)

                    val missingToken = client.get("/metrics")
                    assertEquals(HttpStatusCode.Unauthorized, missingToken.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"missing bearer token"}}""",
                        missingToken.bodyAsText(),
                    )

                    val emptyToken = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer   ")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, emptyToken.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"empty bearer token"}}""",
                        emptyToken.bodyAsText(),
                    )

                    val oversizedToken = client.get("/metrics") {
                        header(HttpHeaders.Authorization, "Bearer ${"x".repeat(JwtVerifier.MAX_TOKEN_BYTES + 1)}")
                    }
                    assertEquals(HttpStatusCode.Unauthorized, oversizedToken.status)
                    assertEquals(
                        """{"error":{"code":"unauthorized","message":"token exceeds maximum allowed length"}}""",
                        oversizedToken.bodyAsText(),
                    )

                    // Brute-force failures on /metrics are rate-limited per IP.
                    repeat(20) {
                        val r = client.get("/metrics") {
                            header("X-Forwarded-For", "198.51.100.77")
                            header(HttpHeaders.Authorization, "Bearer bad")
                        }
                        assertEquals(HttpStatusCode.Unauthorized, r.status)
                    }
                    val limited = client.get("/metrics") {
                        header("X-Forwarded-For", "198.51.100.77")
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.TooManyRequests, limited.status)
                    assertEquals("1", limited.headers[HttpHeaders.RetryAfter])

                    // Another IP with the valid token still succeeds.
                    val otherIp = client.get("/metrics") {
                        header("X-Forwarded-For", "198.51.100.78")
                        header(HttpHeaders.Authorization, "Bearer $secret")
                    }
                    assertEquals(HttpStatusCode.OK, otherIp.status)
                }
            }
        } finally {
            server.close()
        }
    }
}
