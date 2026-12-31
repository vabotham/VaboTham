package com.vabotham.server.auth

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JwtVerifierTest {
    private val now = 1_760_000_000L
    private val key1 = TestKeys.key1
    private val key2 = TestKeys.key2

    private fun verifierWithSnapshot(
        audience: String = "",
        azp: String = "",
        snapshotJson: String = TestJwt.jwksJson(key1, TEST_KID_1),
    ): JwtVerifier {
        val verifier = JwtVerifier(TEST_ISSUER, audience, azp)
        verifier.updateJwks(JwksSnapshot(JwksParser.parse(snapshotJson), now))
        return verifier
    }

    private fun assertInvalid(verifier: JwtVerifier, token: String, message: String, at: Long = now) {
        val result = verifier.verifyBearer(token, at)
        assertIs<JwtResult.Invalid>(result)
        assertEquals(message, result.message)
    }

    private fun assertValid(verifier: JwtVerifier, token: String, at: Long = now): VerifiedClaims {
        val result = verifier.verifyBearer(token, at)
        assertIs<JwtResult.Valid>(result, "expected valid token, got $result")
        return result.claims
    }

    @Test
    fun base64UrlRoundTripAndStrictDecode() {
        val input = "VaboTham-RS256-JWT-Test!".toByteArray(StandardCharsets.UTF_8)
        val encoded = Base64Url.encode(input)
        assertFalse(encoded.contains('='))
        assertEquals("VaboTham-RS256-JWT-Test!", Base64Url.decode(encoded)?.toString(StandardCharsets.UTF_8))
        assertNull(Base64Url.decode("bad\$char"))
        assertNull(Base64Url.decode("a"))
        assertNull(Base64Url.decode("ab%"))
    }

    @Test
    fun jwksParserFiltersUnsupportedKeysAndReadsRsaKeys() {
        val pub = key1.public as java.security.interfaces.RSAPublicKey
        val n = TestJwt.b64url(pub.modulus.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it })
        val e = TestJwt.b64url(byteArrayOf(1, 0, 1))
        val mixed = """
            {"keys":[
              {"kty":"EC","kid":"ec","crv":"P-256"},
              {"kty":"RSA","use":"enc","alg":"RS256","kid":"enc","n":"$n","e":"$e"},
              {"kty":"RSA","use":"sig","alg":"RS512","kid":"rs512","n":"$n","e":"$e"},
              {"kty":"RSA","use":"sig","alg":"RS256","kid":"missing-n","e":"$e"},
              {"kty":"RSA","use":"sig","alg":"RS256","kid":"good","n":"$n","e":"$e"}
            ]}
        """.trimIndent()
        val keys = JwksParser.parse(mixed)
        assertEquals(setOf("good"), keys.keys)

        val badArray = try {
            JwksParser.parse("""{"nokeys":[]}""")
            error("expected failure")
        } catch (e: JwksParseException) {
            e.message
        }
        assertEquals("JWKS missing keys array", badArray)

        val noUsable = try {
            JwksParser.parse("""{"keys":[{"kty":"EC"}]}""")
            error("expected failure")
        } catch (e: JwksParseException) {
            e.message
        }
        assertEquals("JWKS contained no usable RSA keys", noUsable)

        val badJson = try {
            JwksParser.parse("not-json")
            error("expected failure")
        } catch (e: JwksParseException) {
            e.message
        }
        assertEquals("JWKS JSON parse failed", badJson)

        val badEncoding = try {
            JwksParser.parse("""{"keys":[{"kty":"RSA","kid":"bad","n":"@@@","e":"AQAB"}]}""")
            error("expected failure")
        } catch (e: JwksParseException) {
            e.message
        }
        assertEquals("invalid JWK modulus/exponent encoding", badEncoding)
    }

    @Test
    fun acceptsValidRs256TokenAndOptionalClaims() {
        val verifier = verifierWithSnapshot(audience = "aud-1", azp = "azp-1")
        val claims = TestJwt.claimsJson(aud = "aud-1", azp = "azp-1")
        val token = TestJwt.signJwt(key1, TEST_KID_1, claims)
        val verified = assertValid(verifier, token)
        assertEquals("user_abc123", verified.userId)
        assertEquals("test@example.com", verified.email)

        val noEmail = TestJwt.claimsJson(email = null, aud = "aud-1", azp = "azp-1")
        assertNull(assertValid(verifier, TestJwt.signJwt(key1, TEST_KID_1, noEmail)).email)

        // aud array containing expected value also matches.
        val audArray = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300},"aud":["other","aud-1"],"azp":"azp-1"}"""
        assertEquals("u1", assertValid(verifier, TestJwt.signJwt(key1, TEST_KID_1, audArray)).userId)

        // Empty/blank configured audience/azp skip those checks.
        for (open in listOf(verifierWithSnapshot(), verifierWithSnapshot(audience = "  ", azp = "\t"))) {
            assertEquals(
                "user_abc123",
                assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(aud = "any", azp = "any"))).userId,
            )
        }
    }

    @Test
    fun uninitializedSnapshotAndMalformedTokenMessages() {
        val verifier = JwtVerifier(TEST_ISSUER)
        assertInvalid(verifier, TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson()), "JWKS cache not initialized")

        val initialized = verifierWithSnapshot()
        assertInvalid(initialized, "x".repeat(8193), "token exceeds maximum allowed length")
        assertInvalid(initialized, "opaque_not_a_jwt", "opaque tokens rejected; JWT required")
        assertInvalid(initialized, "a.b", "invalid JWT structure")
        assertInvalid(initialized, "a.b.c.d", "invalid JWT structure")
        assertInvalid(initialized, "..", "empty JWT segment")
        assertInvalid(initialized, "@@@.@@@.@@@", "invalid JWT base64url encoding")

        val notJson = TestJwt.b64url("not-json".toByteArray())
        assertInvalid(initialized, "$notJson.$notJson.$notJson", "invalid JWT JSON")
        val arrayJson = TestJwt.b64url("[]".toByteArray())
        assertInvalid(initialized, "$arrayJson.$notJson.$notJson", "invalid JWT JSON")

        val noneHeader = """{"alg":"none","kid":"$TEST_KID_1"}"""
        val hsHeader = """{"alg":"HS256","kid":"$TEST_KID_1"}"""
        val payload = TestJwt.claimsJson()
        assertInvalid(initialized, TestJwt.signRaw(key1, noneHeader, payload), "unsupported JWT algorithm or missing kid")
        assertInvalid(initialized, TestJwt.signRaw(key1, hsHeader, payload), "unsupported JWT algorithm or missing kid")
        assertInvalid(
            initialized,
            TestJwt.signRaw(key1, """{"kid":"$TEST_KID_1"}""", payload),
            "unsupported JWT algorithm or missing kid",
        )
        assertInvalid(
            initialized,
            TestJwt.signRaw(key1, """{"alg":"RS256"}""", payload),
            "unsupported JWT algorithm or missing kid",
        )
    }

    @Test
    fun rejectsBadSignaturesTamperingUnknownKidAndWrongKey() {
        val verifier = verifierWithSnapshot()
        val payload = TestJwt.claimsJson()
        assertInvalid(
            verifier,
            TestJwt.signJwt(key1, "kid-missing", payload),
            "unknown signing key id",
        )
        assertInvalid(
            verifier,
            TestJwt.signJwt(key2, TEST_KID_1, payload),
            "JWT signature verification failed",
        )
        val valid = TestJwt.signJwt(key1, TEST_KID_1, payload)
        val tamperedPayload = TestJwt.claimsJson(sub = "admin")
        val parts = valid.split('.')
        val tampered = parts[0] + "." + TestJwt.b64url(tamperedPayload.toByteArray()) + "." + parts[2]
        assertInvalid(verifier, tampered, "JWT signature verification failed")

        val sigBytes = Base64.getUrlDecoder().decode(parts[2])
        sigBytes[sigBytes.size / 2] = (sigBytes[sigBytes.size / 2].toInt() xor 0xFF).toByte()
        val flippedSig = Base64.getUrlEncoder().withoutPadding().encodeToString(sigBytes)
        assertInvalid(verifier, "${parts[0]}.${parts[1]}.$flippedSig", "JWT signature verification failed")
    }

    @Test
    fun validatesIssuerAudienceAzpExpNbfAndSubClaims() {
        val verifier = verifierWithSnapshot(audience = "aud-1", azp = "azp-1")

        assertInvalid(
            verifier,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(issuer = "https://wrong")),
            "invalid token issuer",
            now,
        )
        assertInvalid(
            verifier,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(aud = "other", azp = "azp-1")),
            "invalid token audience",
        )
        val audArrayWrong = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300},"aud":["a","b"],"azp":"azp-1"}"""
        assertInvalid(verifier, TestJwt.signJwt(key1, TEST_KID_1, audArrayWrong), "invalid token audience")
        assertInvalid(
            verifier,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(aud = "aud-1", azp = "other")),
            "invalid authorized party",
        )
        val missingAzp = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300},"aud":"aud-1"}"""
        assertInvalid(verifier, TestJwt.signJwt(key1, TEST_KID_1, missingAzp), "invalid authorized party")

        // exp: missing, non-integral, expired beyond 10s leeway, and exact leeway boundary.
        val open = verifierWithSnapshot()
        val missingExp = """{"iss":"$TEST_ISSUER","sub":"u1"}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, missingExp), "token expired")
        val stringExp = """{"iss":"$TEST_ISSUER","sub":"u1","exp":"${now + 300}"}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, stringExp), "token expired")
        val floatExp = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300}.5}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, floatExp), "token expired")
        assertInvalid(
            open,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(exp = now - 30)),
            "token expired",
        )
        val atLeeway = TestJwt.claimsJson(exp = now - 10, nbf = null)
        assertEquals("user_abc123", assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, atLeeway)).userId)
        val justExpired = TestJwt.claimsJson(exp = now - 11, nbf = null)
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, justExpired), "token expired")
        val maxTtlAllowed = TestJwt.claimsJson(exp = now + JwtVerifier.MAX_TOKEN_TTL_SECS + JwtVerifier.CLOCK_LEEWAY_SECS)
        assertEquals("user_abc123", assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, maxTtlAllowed)).userId)
        val tooLongLived = TestJwt.claimsJson(exp = now + JwtVerifier.MAX_TOKEN_TTL_SECS + JwtVerifier.CLOCK_LEEWAY_SECS + 1)
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, tooLongLived), "token lifetime exceeds maximum")

        // nbf: non-integral, future beyond leeway, at leeway boundary.
        val badNbf = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300},"nbf":"${now - 5}"}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, badNbf), "invalid nbf claim")
        val nullNbf = """{"iss":"$TEST_ISSUER","sub":"u1","exp":${now + 300},"nbf":null}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, nullNbf), "invalid nbf claim")
        assertInvalid(
            open,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(nbf = now + 30)),
            "token not yet valid",
        )
        val nbfAtLeeway = TestJwt.claimsJson(nbf = now + 10)
        assertEquals("user_abc123", assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, nbfAtLeeway)).userId)

        // sub: missing/non-string/whitespace/trim.
        val missingSub = """{"iss":"$TEST_ISSUER","exp":${now + 300}}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, missingSub), "missing sub claim")
        val numericSub = """{"iss":"$TEST_ISSUER","sub":123,"exp":${now + 300}}"""
        assertInvalid(open, TestJwt.signJwt(key1, TEST_KID_1, numericSub), "missing sub claim")
        assertInvalid(
            open,
            TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson(sub = "   ")),
            "empty sub claim",
        )
        val spaced = TestJwt.claimsJson(sub = "  user_abc123 \t")
        assertEquals("user_abc123", assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, spaced)).userId)

        val nonStringEmail = """{"iss":"$TEST_ISSUER","sub":"u1","email":123,"exp":${now + 300}}"""
        assertNull(assertValid(open, TestJwt.signJwt(key1, TEST_KID_1, nonStringEmail)).email)
    }

    @Test
    fun ttlAndHasKidHelpers() {
        val verifier = JwtVerifier(TEST_ISSUER)
        assertTrue(verifier.needsRefresh(now))
        assertFalse(verifier.hasKid(TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson())))
        verifier.updateJwks(JwksSnapshot(JwksParser.parse(TestJwt.jwksJson(key1, TEST_KID_1)), now))
        assertFalse(verifier.needsRefresh(now))
        assertFalse(verifier.needsRefresh(now + 599))
        assertTrue(verifier.needsRefresh(now + 600))
        assertTrue(verifier.hasKid(TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson())))
        assertFalse(verifier.hasKid(TestJwt.signJwt(key1, TEST_KID_2, TestJwt.claimsJson())))
        assertFalse(verifier.hasKid("opaque"))
        assertFalse(verifier.hasKid("@@@.x.y"))
    }

    @Test
    fun concurrentSnapshotRotationIsSafe() {
        val verifier = JwtVerifier(TEST_ISSUER)
        val snapshot1 = JwksSnapshot(JwksParser.parse(TestJwt.jwksJson(key1, TEST_KID_1)), now)
        val snapshot2 = JwksSnapshot(JwksParser.parse(TestJwt.jwksJson(key2, TEST_KID_2)), now)
        verifier.updateJwks(snapshot1)
        val token1 = TestJwt.signJwt(key1, TEST_KID_1, TestJwt.claimsJson())
        val token2 = TestJwt.signJwt(key2, TEST_KID_2, TestJwt.claimsJson())
        val latch = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(4)
        val futures = (0 until 4).map {
            pool.submit {
                latch.await(5, TimeUnit.SECONDS)
                repeat(200) {
                    verifier.verifyBearer(token1, now)
                    verifier.verifyBearer(token2, now)
                }
            }
        }
        repeat(20) { i -> verifier.updateJwks(if (i % 2 == 0) snapshot2 else snapshot1) }
        verifier.updateJwks(snapshot1)
        latch.countDown()
        futures.forEach { it.get(5, TimeUnit.SECONDS) }
        pool.shutdownNow()
        assertValid(verifier, token1)
        assertInvalid(verifier, token2, "unknown signing key id")
    }
}
