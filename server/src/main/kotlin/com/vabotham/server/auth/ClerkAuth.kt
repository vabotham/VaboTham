package com.vabotham.server.auth

import com.vabotham.server.config.ServerConfig
import com.vabotham.server.http.isRequestPath
import com.vabotham.server.observability.AlertDispatcher
import org.slf4j.LoggerFactory
import java.security.MessageDigest

sealed interface AuthOutcome {
    data class Authenticated(val claims: VerifiedClaims) : AuthOutcome
    data class Rejected(
        val status: Int,
        val code: String,
        val message: String,
        val retryAfterSecs: Long? = null,
    ) : AuthOutcome
}

/**
 * Clerk bearer authentication + auth rate-limit filter logic.
 */
class ClerkAuth(
    val config: ServerConfig,
    val verifier: JwtVerifier,
    val refresher: JwksRefresher,
    val limiter: RateLimiter,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val log = LoggerFactory.getLogger(ClerkAuth::class.java)
    suspend fun refreshJwks(isUnknownKid: Boolean = false): Boolean = refresher.refresh(isUnknownKid)

    fun beginShutdown() = refresher.beginShutdown()

    fun evictIdle() = limiter.evictIdle()

    suspend fun authenticate(
        method: String,
        path: String,
        authorization: String?,
        xForwardedFor: String?,
        peerIp: String,
    ): AuthOutcome {
        val clientIp = limiter.extractClientIp(xForwardedFor, peerIp)
        if (limiter.isUnauthBlocked(clientIp)) {
            return rateLimited(1L)
        }

        if (authorization == null ||
            authorization.length < BEARER_PREFIX.length ||
            !authorization.regionMatches(0, BEARER_PREFIX, 0, BEARER_PREFIX.length, ignoreCase = true)
        ) {
            return unauthFailure(clientIp, "missing bearer token")
        }

        val token = authorization.substring(BEARER_PREFIX.length).trim(' ')
        if (token.isEmpty()) return unauthFailure(clientIp, "empty bearer token")
        if (token.toByteArray(Charsets.UTF_8).size > JwtVerifier.MAX_TOKEN_BYTES) {
            return unauthFailure(clientIp, "token exceeds maximum allowed length")
        }

        val now = clock()
        if (verifier.loadSnapshot() == null || verifier.needsRefresh(now)) {
            refresher.refresh(isUnknownKid = false)
        } else if (!verifier.hasKid(token)) {
            refresher.refresh(isUnknownKid = true)
        }

        return when (val result = verifier.verifyBearer(token, clock())) {
            is JwtResult.Invalid -> {
                log.info("JWT verification rejected: {}", result.message)
                unauthFailure(clientIp, "invalid bearer token")
            }
            is JwtResult.Valid -> {
                val userId = result.claims.userId
                val decision = when {
                    isRequestPath(path, "events") -> limiter.allowSse(userId)
                    method.equals("GET", ignoreCase = true) || method.equals("HEAD", ignoreCase = true) ->
                        limiter.allowRead(userId)
                    else -> limiter.allowWrite(userId)
                }
                if (!decision.allowed) {
                    rateLimited(decision.retryAfterSecs)
                } else {
                    AuthOutcome.Authenticated(result.claims)
                }
            }
        }
    }

    /**
     * Authenticates the dedicated operator monitoring token for `/metrics`.
     * Returns `null` when authorized, or a `401`/`429` rejection.
     */
    suspend fun authenticateMetrics(
        authorization: String?,
        xForwardedFor: String?,
        peerIp: String,
    ): AuthOutcome.Rejected? {
        val clientIp = limiter.extractClientIp(xForwardedFor, peerIp)
        if (limiter.isUnauthBlocked(clientIp)) {
            return rateLimited(1L)
        }
        if (authorization == null ||
            authorization.length < BEARER_PREFIX.length ||
            !authorization.regionMatches(0, BEARER_PREFIX, 0, BEARER_PREFIX.length, ignoreCase = true)
        ) {
            return unauthFailure(clientIp, "missing bearer token")
        }
        val token = authorization.substring(BEARER_PREFIX.length).trim(' ')
        if (token.isEmpty()) return unauthFailure(clientIp, "empty bearer token")
        if (token.toByteArray(Charsets.UTF_8).size > JwtVerifier.MAX_TOKEN_BYTES) {
            return unauthFailure(clientIp, "token exceeds maximum allowed length")
        }
        val expected = config.metricsToken
        if (expected.isEmpty() || !constantTimeEquals(expected, token)) {
            return unauthFailure(clientIp, "invalid bearer token")
        }
        return null
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val digestA = MessageDigest.getInstance("SHA-256").digest(a.toByteArray(Charsets.UTF_8))
        val digestB = MessageDigest.getInstance("SHA-256").digest(b.toByteArray(Charsets.UTF_8))
        return MessageDigest.isEqual(digestA, digestB)
    }

    private suspend fun unauthFailure(clientIp: String, message: String): AuthOutcome.Rejected {
        val decision = limiter.recordUnauthFailure(clientIp)
        if (!decision.allowed) return rateLimited(decision.retryAfterSecs)
        return AuthOutcome.Rejected(401, "unauthorized", message)
    }

    private fun rateLimited(retryAfterSecs: Long): AuthOutcome.Rejected =
        AuthOutcome.Rejected(
            status = 429,
            code = "rate_limited",
            message = "too many requests, please retry shortly",
            retryAfterSecs = maxOf(1L, retryAfterSecs),
        )

    companion object {
        private const val BEARER_PREFIX = "Bearer "

        fun fromConfig(
            config: ServerConfig,
            fetcher: JwksFetcher = HttpJwksFetcher(),
            clock: () -> Long = { System.currentTimeMillis() / 1000L },
            nanoClock: () -> Long = System::nanoTime,
            alerts: AlertDispatcher? = null,
            limiter: RateLimiter = ApiRateLimiter(config.trustProxyHops, nanoClock),
        ): ClerkAuth {
            val verifier = JwtVerifier(
                issuer = config.clerkIssuer,
                expectedAudience = config.clerkAudience,
                expectedAzp = config.clerkAzp,
            )
            val refresher = JwksRefresher(
                verifier = verifier,
                jwksUrl = config.clerkJwksUrl,
                fetcher = fetcher,
                clock = clock,
                onFailure = { msg -> alerts?.alert("jwks_refresh", msg, severity = "error") },
            )
            return ClerkAuth(config, verifier, refresher, limiter, clock)
        }
    }
}
