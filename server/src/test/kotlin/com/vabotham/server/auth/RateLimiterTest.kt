package com.vabotham.server.auth

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RateLimiterTest {
    @Test
    fun tokenBucketBurstThrottleRefillAndIsolation() {
        val map = TokenBucketMap(capacity = 3.0, refillPerSec = 1.0, maxEntries = 10, idleTtlNanos = 60_000_000_000L)
        val t0 = 1_000_000_000L
        assertTrue(map.allow("u1", t0).allowed)
        assertTrue(map.allow("u1", t0).allowed)
        assertTrue(map.allow("u1", t0).allowed)
        val denied = map.allow("u1", t0)
        assertFalse(denied.allowed)
        assertEquals(1L, denied.retryAfterSecs)
        assertTrue(map.isBlocked("u1", t0))

        assertTrue(map.allow("u2", t0).allowed)
        assertFalse(map.isBlocked("u2", t0))

        val t1 = t0 + 1_000_000_000L
        assertFalse(map.isBlocked("u1", t1))
        assertTrue(map.allow("u1", t1).allowed)
        assertFalse(map.allow("u1", t1).allowed)
    }

    @Test
    fun boundedMapEvictsIdleAndFailsClosedWhenSaturated() {
        val map = TokenBucketMap(capacity = 2.0, refillPerSec = 1.0, maxEntries = 2, idleTtlNanos = 10_000_000_000L)
        val t0 = 0L
        assertTrue(map.allow("a", t0).allowed)
        assertTrue(map.allow("b", t0).allowed)
        assertFalse(map.allow("c", t0).allowed)
        assertTrue(map.allow("a", t0).allowed)
        val t1 = 11_000_000_000L
        assertTrue(map.allow("c", t1).allowed)
    }

    @Test
    fun apiRateLimiterTiersRefillAndUnauthLimit() = runBlocking {
        var now = 0L
        val limiter = ApiRateLimiter(trustProxyHops = 1, nanoClock = { now })

        repeat(30) { assertTrue(limiter.allowWrite("writer").allowed, "write $it") }
        val writeDenied = limiter.allowWrite("writer")
        assertFalse(writeDenied.allowed)
        assertEquals(1L, writeDenied.retryAfterSecs)
        assertTrue(limiter.allowWrite("other-writer").allowed)

        repeat(60) { assertTrue(limiter.allowRead("reader").allowed, "read $it") }
        val readDenied = limiter.allowRead("reader")
        assertFalse(readDenied.allowed)
        assertEquals(1L, readDenied.retryAfterSecs)

        repeat(5) { assertTrue(limiter.allowSse("viewer").allowed, "sse $it") }
        val sseDenied = limiter.allowSse("viewer")
        assertFalse(sseDenied.allowed)
        assertEquals(10L, sseDenied.retryAfterSecs)
        now += 10_000_000_000L
        assertTrue(limiter.allowSse("viewer").allowed)

        repeat(20) { assertTrue(limiter.recordUnauthFailure("203.0.113.5").allowed, "unauth $it") }
        assertTrue(limiter.isUnauthBlocked("203.0.113.5"))
        assertFalse(limiter.recordUnauthFailure("203.0.113.5").allowed)
        assertFalse(limiter.isUnauthBlocked("203.0.113.6"))
        now += 200_000_000L
        assertFalse(limiter.isUnauthBlocked("203.0.113.5"))
    }

    @Test
    fun trustedProxyExtractionUsesRightMostValidHop() {
        val hops1 = ApiRateLimiter(trustProxyHops = 1)
        assertEquals("5.6.7.8", hops1.extractClientIp("1.2.3.4, 5.6.7.8", "127.0.0.1"))
        assertEquals("127.0.0.1", hops1.extractClientIp("1.2.3.4, not-an-ip", "127.0.0.1"))
        assertEquals("1.2.3.4", hops1.extractClientIp("1.2.3.4", "127.0.0.1"))
        assertEquals("203.0.113.7", hops1.extractClientIp("203.0.113.7", "127.0.0.1"))

        val hops2 = ApiRateLimiter(trustProxyHops = 2)
        assertEquals("203.0.113.7", hops2.extractClientIp("1.2.3.4, 203.0.113.7, 198.51.100.2", "10.0.0.1"))
        // If Caddy does not trust upstream proxy, it emits a single XFF IP (<cf-edge-ip>), causing hops=2 to fall back to Caddy peerIp.
        assertEquals("172.18.0.2", hops2.extractClientIp("198.51.100.2", "172.18.0.2"))
        // With Caddy trusted_proxies configured, XFF carries "<client>, <cf-edge>" so hops=2 recovers the real client IP.
        assertEquals("203.0.113.7", hops2.extractClientIp("203.0.113.7, 198.51.100.2", "172.18.0.2"))
        assertEquals("10.0.0.1", hops2.extractClientIp("203.0.113.7", "10.0.0.1"))
        assertEquals("2001:db8::1", ApiRateLimiter(1).extractClientIp("2001:db8::1", "10.0.0.1"))

        val hops0 = ApiRateLimiter(trustProxyHops = 0)
        assertEquals("10.0.0.1", hops0.extractClientIp("1.2.3.4, 5.6.7.8", "10.0.0.1"))
        assertEquals("10.0.0.1", hops0.extractClientIp(null, "10.0.0.1"))
    }

    @Test
    fun ipLiteralValidationIsNumericOnly() {
        assertTrue(ApiRateLimiter.isValidIpLiteral("203.0.113.9"))
        assertTrue(ApiRateLimiter.isValidIpLiteral("0.0.0.0"))
        assertTrue(ApiRateLimiter.isValidIpLiteral("2001:db8::1"))
        assertFalse(ApiRateLimiter.isValidIpLiteral("256.1.1.1"))
        assertFalse(ApiRateLimiter.isValidIpLiteral("1.2.3"))
        assertFalse(ApiRateLimiter.isValidIpLiteral("example.com"))
        assertFalse(ApiRateLimiter.isValidIpLiteral(""))
        assertFalse(ApiRateLimiter.isValidIpLiteral(null))
    }
}
