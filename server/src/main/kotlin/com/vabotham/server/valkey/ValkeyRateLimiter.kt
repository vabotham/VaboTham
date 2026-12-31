package com.vabotham.server.valkey

import com.vabotham.server.auth.RateLimitDecision
import com.vabotham.server.auth.RateLimiter
import com.vabotham.server.auth.extractProxyClientIp
import com.vabotham.server.observability.AlertDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Shared Valkey-backed token-bucket rate limiter compatible with single-node and Cluster Mode.
 * Uses single-key Lua scripts (`KEYS[1]`) and HMAC-SHA256 hashed identifiers so raw client IPs
 * and user IDs are never persisted in Valkey keys. When `failOpen` is true, Valkey errors alert
 * loudly and permit requests instead of silently falling back to per-JVM in-memory buckets.
 */
class ValkeyRateLimiter(
    private val store: ValkeyStore,
    hmacSecret: String,
    trustProxyHops: Int = 0,
    private val failOpen: Boolean = true,
    private val alerts: AlertDispatcher? = null,
) : RateLimiter {
    private val log = LoggerFactory.getLogger(ValkeyRateLimiter::class.java)
    private val hops = trustProxyHops.coerceIn(0, 10)
    private val secretKey = hmacSecretKey(hmacSecret)

    override fun extractClientIp(xForwardedFor: String?, peerIp: String): String =
        extractProxyClientIp(hops, xForwardedFor, peerIp)

    override suspend fun isUnauthBlocked(ip: String): Boolean {
        val decision = evalBucket(
            bucket = "unauth",
            identifier = ip,
            capacity = UNAUTH_CAPACITY,
            refillPerSec = UNAUTH_REFILL_PER_SEC,
            consume = false,
        )
        return !decision.allowed
    }

    override suspend fun recordUnauthFailure(ip: String): RateLimitDecision =
        evalBucket("unauth", ip, UNAUTH_CAPACITY, UNAUTH_REFILL_PER_SEC, consume = true)

    override suspend fun allowWrite(userId: String): RateLimitDecision =
        evalBucket("w", userId, WRITE_CAPACITY, WRITE_REFILL_PER_SEC, consume = true)

    override suspend fun allowRead(userId: String): RateLimitDecision =
        evalBucket("r", userId, READ_CAPACITY, READ_REFILL_PER_SEC, consume = true)

    override suspend fun allowSse(userId: String): RateLimitDecision =
        evalBucket("sse", userId, SSE_CAPACITY, SSE_REFILL_PER_SEC, consume = true)

    override fun evictIdle() = Unit // Valkey PEXPIRE handles idle key expiration server-side.

    internal fun keyFor(bucket: String, identifier: String): String =
        "rl:$bucket:${hmacSha256UrlSafe(secretKey, identifier)}"

    private suspend fun evalBucket(
        bucket: String,
        identifier: String,
        capacity: String,
        refillPerSec: String,
        consume: Boolean,
    ): RateLimitDecision {
        val key = keyFor(bucket, identifier)
        return try {
            val result = withContext(Dispatchers.IO) {
                store.evalRateLimit(
                    script = LUA_TOKEN_BUCKET,
                    key = key,
                    capacity = capacity,
                    refillPerSec = refillPerSec,
                    consume = if (consume) "1" else "0",
                    idleTtlMs = IDLE_TTL_MS,
                )
            }
            val allowed = result[0] == 1L
            val retryAfter = result[1].coerceAtLeast(0L)
            RateLimitDecision(allowed = allowed, retryAfterSecs = if (allowed) 0L else maxOf(1L, retryAfter))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.warn("Valkey rate limiter failed bucket={} failOpen={} error={}: {}", bucket, failOpen, e.javaClass.simpleName, e.message)
            alerts?.alert(
                fingerprint = "valkey_rate_limiter",
                message = "Valkey rate limiter error on bucket=$bucket: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                severity = if (failOpen) "warn" else "error",
            )
            RateLimitDecision(allowed = failOpen, retryAfterSecs = if (failOpen) 0L else 1L)
        }
    }

    companion object {
        private const val WRITE_CAPACITY = "30.0"
        private const val WRITE_REFILL_PER_SEC = "10.0"
        private const val READ_CAPACITY = "60.0"
        private const val READ_REFILL_PER_SEC = "20.0"
        private const val SSE_CAPACITY = "5.0"
        private const val SSE_REFILL_PER_SEC = "0.1"
        private const val UNAUTH_CAPACITY = "20.0"
        private const val UNAUTH_REFILL_PER_SEC = "5.0"
        private const val IDLE_TTL_MS = "120000"

        val LUA_TOKEN_BUCKET: String = """
            local t = redis.call('TIME')
            local now_ms = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local cap = tonumber(ARGV[1])
            local rate = tonumber(ARGV[2])
            local consume = tonumber(ARGV[3])
            local ttl_ms = tonumber(ARGV[4])
            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil or ts == nil then
              if consume == 0 then
                return { 1, 0 }
              end
              tokens = cap
              ts = now_ms
            else
              local elapsed = math.max(0, now_ms - ts) / 1000.0
              tokens = math.min(cap, tokens + elapsed * rate)
              ts = now_ms
            end
            local allowed = 0
            local retry_after = 0
            if tokens >= 1.0 then
              if consume == 1 then
                tokens = tokens - 1.0
              end
              allowed = 1
            else
              retry_after = math.max(1, math.ceil((1.0 - tokens) / rate))
            end
            if consume == 1 then
              redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', tostring(ts))
              redis.call('PEXPIRE', KEYS[1], ttl_ms)
            end
            return { allowed, retry_after }
        """.trimIndent()
    }
}
