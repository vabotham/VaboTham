package com.vabotham.server.auth

import java.net.InetAddress
import java.net.Inet6Address
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.ceil

data class RateLimitDecision(
    val allowed: Boolean,
    val retryAfterSecs: Long = 0L,
)

/** Common contract for single-node in-memory and multi-node Valkey rate limiters. */
interface RateLimiter {
    fun extractClientIp(xForwardedFor: String?, peerIp: String): String
    suspend fun isUnauthBlocked(ip: String): Boolean
    suspend fun recordUnauthFailure(ip: String): RateLimitDecision
    suspend fun allowWrite(userId: String): RateLimitDecision
    suspend fun allowRead(userId: String): RateLimitDecision
    suspend fun allowSse(userId: String): RateLimitDecision
    fun evictIdle()
}

/**
 * trustProxyHops == 0 ignores XFF and uses peerIp.
 * trustProxyHops >= 1 selects the hops-th valid IP literal from the RIGHT.
 */
fun extractProxyClientIp(trustProxyHops: Int, xForwardedFor: String?, peerIp: String): String {
    val hops = trustProxyHops.coerceIn(0, 10)
    if (hops <= 0 || xForwardedFor.isNullOrEmpty()) return peerIp
    val parsed = xForwardedFor.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (parsed.size < hops) return peerIp
    val candidate = parsed[parsed.size - hops]
    return if (ApiRateLimiter.isValidIpLiteral(candidate)) candidate else peerIp
}

/**
 * Bounded, thread-safe in-process token bucket map.
 */
class TokenBucketMap(
    private val capacity: Double,
    private val refillPerSec: Double,
    private val maxEntries: Int = 50_000,
    private val idleTtlNanos: Long = 120_000_000_000L,
) {
    private data class Entry(var tokens: Double, var lastRefillNanos: Long)

    private val lock = ReentrantLock()
    private val buckets = HashMap<String, Entry>()

    fun isBlocked(key: String, nowNanos: Long = System.nanoTime()): Boolean = lock.withLock {
        val entry = buckets[key] ?: return@withLock false
        refilled(entry, nowNanos) < 1.0
    }

    fun allow(key: String, nowNanos: Long = System.nanoTime()): RateLimitDecision = lock.withLock {
        val existing = buckets[key]
        if (existing == null) {
            if (buckets.size >= maxEntries) {
                evictIdleLocked(nowNanos)
                if (buckets.size >= maxEntries) return@withLock RateLimitDecision(false, 1L)
            }
            buckets[key] = Entry(capacity - 1.0, nowNanos)
            return@withLock RateLimitDecision(true, 0L)
        }
        val tokens = refilled(existing, nowNanos)
        existing.lastRefillNanos = nowNanos
        if (tokens >= 1.0) {
            existing.tokens = tokens - 1.0
            return@withLock RateLimitDecision(true, 0L)
        }
        existing.tokens = tokens
        val deficit = 1.0 - tokens
        val waitSecs = if (refillPerSec > 0.0) {
            maxOf(1L, ceil(deficit / refillPerSec).toLong())
        } else {
            1L
        }
        RateLimitDecision(false, waitSecs)
    }

    fun evictIdle(nowNanos: Long = System.nanoTime()) {
        lock.withLock { evictIdleLocked(nowNanos) }
    }

    fun size(): Int = lock.withLock { buckets.size }

    private fun refilled(entry: Entry, nowNanos: Long): Double {
        if (nowNanos <= entry.lastRefillNanos) return entry.tokens
        val elapsedSec = (nowNanos - entry.lastRefillNanos) / 1_000_000_000.0
        return minOf(capacity, entry.tokens + elapsedSec * refillPerSec)
    }

    private fun evictIdleLocked(nowNanos: Long) {
        val iterator = buckets.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (nowNanos - entry.lastRefillNanos >= idleTtlNanos) iterator.remove()
        }
    }
}

class ApiRateLimiter(
    trustProxyHops: Int = 0,
    private val nanoClock: () -> Long = System::nanoTime,
) : RateLimiter {
    private val hops = trustProxyHops.coerceIn(0, 10)
    private val writes = TokenBucketMap(30.0, 10.0)
    private val reads = TokenBucketMap(60.0, 20.0)
    private val sse = TokenBucketMap(5.0, 0.1)
    private val unauth = TokenBucketMap(20.0, 5.0)

    override suspend fun isUnauthBlocked(ip: String): Boolean = unauth.isBlocked(ip, nanoClock())

    override suspend fun recordUnauthFailure(ip: String): RateLimitDecision = unauth.allow(ip, nanoClock())

    override suspend fun allowWrite(userId: String): RateLimitDecision = writes.allow(userId, nanoClock())

    override suspend fun allowRead(userId: String): RateLimitDecision = reads.allow(userId, nanoClock())

    override suspend fun allowSse(userId: String): RateLimitDecision = sse.allow(userId, nanoClock())

    override fun evictIdle() {
        val now = nanoClock()
        writes.evictIdle(now)
        reads.evictIdle(now)
        sse.evictIdle(now)
        unauth.evictIdle(now)
    }

    override fun extractClientIp(xForwardedFor: String?, peerIp: String): String =
        extractProxyClientIp(hops, xForwardedFor, peerIp)

    companion object {
        fun isValidIpLiteral(ip: String?): Boolean {
            if (ip.isNullOrEmpty() || ip.length > 45) return false
            if (!ip.contains(':')) {
                val parts = ip.split('.', ignoreCase = false)
                if (parts.size != 4) return false
                for (part in parts) {
                    if (part.isEmpty() || part.length > 3) return false
                    for (ch in part) if (ch !in '0'..'9') return false
                    if (part.toInt() > 255) return false
                }
                return true
            }
            for (ch in ip) {
                if (!(ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' || ch == ':' || ch == '.')) return false
            }
            return try {
                InetAddress.getByName(ip) is Inet6Address
            } catch (_: Exception) {
                false
            }
        }
    }
}
