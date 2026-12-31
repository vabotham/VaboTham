package com.vabotham.server.auth

import com.vabotham.server.config.ServerConfig
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ClerkAuthTest {
    private val now = 1_760_000_000L

    private fun buildAuth(
        fetcher: JwksFetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
        trustProxyHops: Int = 1,
        epochNow: () -> Long = { now },
        nanos: () -> Long = { 0L },
    ): ClerkAuth = buildTestAuth(
        config = testConfig("http://127.0.0.1:1/jwks.json", trustProxyHops = trustProxyHops),
        fetcher = fetcher,
        epochClock = epochNow,
        nanoClock = nanos,
    )

    private fun tokenFor(keyPair: java.security.KeyPair = TestKeys.key1, kid: String = TEST_KID_1, sub: String = "user_abc123"): String =
        TestJwt.signJwt(keyPair, kid, TestJwt.claimsJson(sub = sub, exp = now + 300, nbf = now - 5))

    private suspend fun assertRejected(
        outcome: AuthOutcome,
        status: Int,
        code: String,
        message: String,
        retryAfter: Long? = null,
    ) {
        val rejected = assertIs<AuthOutcome.Rejected>(outcome)
        assertEquals(status, rejected.status)
        assertEquals(code, rejected.code)
        assertEquals(message, rejected.message)
        assertEquals(retryAfter, rejected.retryAfterSecs)
    }

    @Test
    fun fromConfigAllowsOptionalAudienceAndAzpWhenUnset() = runBlocking {
        val base = ServerConfig(
            databaseUrl = "postgresql://postgres@localhost:5432/vabotham",
            clerkIssuer = TEST_ISSUER,
            clerkJwksUrl = "http://127.0.0.1:1/jwks.json",
        )
        val auth = ClerkAuth.fromConfig(
            config = base,
            fetcher = JwksFetcher { TestJwt.jwksJson(TestKeys.key1, TEST_KID_1) },
            clock = { now },
        )
        // Desktop OAuth PKCE access tokens emit client_id without aud/azp claims.
        val desktopLikeJwt = TestJwt.signJwt(
            TestKeys.key1,
            TEST_KID_1,
            TestJwt.claimsJson(sub = "user_desktop", exp = now + 300, nbf = now - 5, aud = null, azp = null),
        )
        val ok = auth.authenticate("GET", "/me", "Bearer $desktopLikeJwt", null, "127.0.0.1")
        assertEquals("user_desktop", assertIs<AuthOutcome.Authenticated>(ok).claims.userId)
    }

    @Test
    fun validBearerVariantsAndMissingHeader() = runBlocking {
        val auth = buildAuth()
        val token = tokenFor()
        val ok = auth.authenticate("GET", "/me", "Bearer $token", null, "127.0.0.1")
        val claims = assertIs<AuthOutcome.Authenticated>(ok).claims
        assertEquals("user_abc123", claims.userId)
        assertEquals("test@example.com", claims.email)

        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "bEaReR   $token   ", null, "127.0.0.1"),
        )
        assertRejected(
            auth.authenticate("GET", "/me", null, null, "127.0.0.1"),
            401, "unauthorized", "missing bearer token",
        )
        assertRejected(
            auth.authenticate("GET", "/me", "Bearer", null, "127.0.0.1"),
            401, "unauthorized", "missing bearer token",
        )
        assertRejected(
            auth.authenticate("GET", "/me", "Token $token", null, "127.0.0.1"),
            401, "unauthorized", "missing bearer token",
        )
    }

    @Test
    fun malformedAndInvalidTokenMessages() = runBlocking {
        val token = tokenFor()
        val cases = listOf(
            "Bearer    " to "empty bearer token",
            "Bearer " + "x".repeat(8193) to "token exceeds maximum allowed length",
            "Bearer opaque_session_token_xyz" to "invalid bearer token",
            "Bearer $token.bad" to "invalid bearer token",
            "Bearer @@@.@@@.@@@" to "invalid bearer token",
            "Bearer " + TestJwt.signJwt(TestKeys.key2, TEST_KID_1, TestJwt.claimsJson(exp = now + 300)) to
                "invalid bearer token",
            "Bearer " + TestJwt.signJwt(TestKeys.key1, "kid-missing", TestJwt.claimsJson(exp = now + 300)) to
                "invalid bearer token",
            "Bearer " + TestJwt.signJwt(TestKeys.key1, TEST_KID_1, TestJwt.claimsJson(exp = now - 30)) to
                "invalid bearer token",
        )
        for ((header, expectedMessage) in cases) {
            // Fresh auth per case keeps the unauth bucket isolated.
            val auth = buildAuth()
            assertRejected(
                auth.authenticate("GET", "/me", header, null, "127.0.0.1"),
                401, "unauthorized", expectedMessage,
            )
        }
    }

    @Test
    fun unauthenticatedFailureBucketLimitsPerTrustedIpAndIsolatesUsersOrIps() = runBlocking {
        val auth = buildAuth(trustProxyHops = 1)
        val validToken = tokenFor()
        repeat(20) {
            val outcome = auth.authenticate(
                "GET", "/me", null, "203.0.113.5", "10.0.0.1",
            )
            assertRejected(outcome, 401, "unauthorized", "missing bearer token")
        }
        // Blocked IP gets 429 even with a valid token and before token parsing.
        assertRejected(
            auth.authenticate("GET", "/me", "Bearer $validToken", "203.0.113.5", "10.0.0.1"),
            429, "rate_limited", "too many requests, please retry shortly", 1L,
        )
        // Another IP is unaffected.
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "Bearer $validToken", "203.0.113.6", "10.0.0.1"),
        )
        // Right-most XFF hop is used: spoofed left-most blocked IP does not matter.
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "Bearer $validToken", "203.0.113.5, 203.0.113.7", "10.0.0.1"),
        )
        assertRejected(
            auth.authenticate("GET", "/me", "Bearer $validToken", "203.0.113.7, 203.0.113.5", "10.0.0.1"),
            429, "rate_limited", "too many requests, please retry shortly", 1L,
        )
    }

    @Test
    fun authTokenBucketsWritesReadsAndSsePerUser() = runBlocking {
        val auth = buildAuth()
        val writer = tokenFor(sub = "writer")
        val reader = tokenFor(sub = "reader")
        val viewer = tokenFor(sub = "viewer")

        repeat(30) { i ->
            assertIs<AuthOutcome.Authenticated>(
                auth.authenticate("POST", "/boards", "Bearer $writer", null, "127.0.0.1"),
                "write $i",
            )
        }
        assertRejected(
            auth.authenticate("POST", "/boards", "Bearer $writer", null, "127.0.0.1"),
            429, "rate_limited", "too many requests, please retry shortly", 1L,
        )
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("POST", "/boards", "Bearer ${tokenFor(sub = "other-writer")}", null, "127.0.0.1"),
        )

        repeat(60) { i ->
            assertIs<AuthOutcome.Authenticated>(
                auth.authenticate("GET", "/boards", "Bearer $reader", null, "127.0.0.1"),
                "read $i",
            )
        }
        assertRejected(
            auth.authenticate("GET", "/boards", "Bearer $reader", null, "127.0.0.1"),
            429, "rate_limited", "too many requests, please retry shortly", 1L,
        )

        repeat(5) { i ->
            assertIs<AuthOutcome.Authenticated>(
                auth.authenticate("GET", "/events", "Bearer $viewer", null, "127.0.0.1"),
                "sse $i",
            )
        }
        assertRejected(
            auth.authenticate("GET", "/events", "Bearer $viewer", null, "127.0.0.1"),
            429, "rate_limited", "too many requests, please retry shortly", 10L,
        )
    }

    @Test
    fun unknownKidRefreshRotationAndCooldown() = runBlocking {
        var nowSec = now
        var fetches = 0
        var body = TestJwt.jwksJson(TestKeys.key1, TEST_KID_1)
        val auth = buildAuth(
            fetcher = { fetches++; body },
            epochNow = { nowSec },
        )
        val token1 = tokenFor(TestKeys.key1, TEST_KID_1)
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "Bearer $token1", null, "127.0.0.1"),
        )
        assertEquals(1, fetches)

        // Rotate Clerk signing key; unknown kid triggers a single refresh and succeeds.
        body = TestJwt.jwksJson(TestKeys.key2, TEST_KID_2)
        val token2 = tokenFor(TestKeys.key2, TEST_KID_2)
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "Bearer $token2", null, "127.0.0.1"),
        )
        assertEquals(2, fetches)

        // Within 15s cooldown, an unknown kid does not trigger another fetch.
        val token1Again = tokenFor(TestKeys.key1, TEST_KID_1)
        assertRejected(
            auth.authenticate("GET", "/me", "Bearer $token1Again", null, "127.0.0.1"),
            401, "unauthorized", "invalid bearer token",
        )
        assertEquals(2, fetches)

        // After 15s cooldown, restore key1 and refresh on unknown kid again.
        nowSec += 15
        body = TestJwt.jwksJson(TestKeys.key1, TEST_KID_1)
        assertIs<AuthOutcome.Authenticated>(
            auth.authenticate("GET", "/me", "Bearer $token1Again", null, "127.0.0.1"),
        )
        assertEquals(3, fetches)
        assertTrue(nowSec > now)
    }
}
