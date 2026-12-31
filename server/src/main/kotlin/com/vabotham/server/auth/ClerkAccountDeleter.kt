package com.vabotham.server.auth

import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** Result of deleting an external auth account in Clerk Backend API. */
sealed interface ClerkDeleteResult {
    data object Deleted : ClerkDeleteResult
    data class Failed(val reason: String) : ClerkDeleteResult
}

/** Result of checking whether a Clerk user still exists during crash-recovery reconciliation. */
sealed interface ClerkUserStatus {
    data object Exists : ClerkUserStatus
    data object Missing : ClerkUserStatus
    data class Failed(val reason: String) : ClerkUserStatus
}

fun interface ClerkAccountDeleter {
    fun deleteUser(userId: String): ClerkDeleteResult

    fun checkUserStatus(userId: String): ClerkUserStatus = ClerkUserStatus.Failed("unsupported")
}

/**
 * Deletes and inspects Clerk users via the official Backend API (requires CLERK_SECRET_KEY).
 * Performs bounded retries with backoff (and Retry-After support on 429) for transient errors.
 */
class HttpClerkAccountDeleter(
    private val secretKey: String,
    private val apiBaseUrl: String = "https://api.clerk.com",
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build(),
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val baseBackoffMillis: Long = DEFAULT_BACKOFF_MILLIS,
    private val maxRetryAfterMillis: Long = DEFAULT_MAX_RETRY_AFTER_MILLIS,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) : ClerkAccountDeleter {

    init {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
        require(baseBackoffMillis >= 0L) { "baseBackoffMillis must be >= 0" }
        require(maxRetryAfterMillis >= 0L) { "maxRetryAfterMillis must be >= 0" }
    }

    override fun deleteUser(userId: String): ClerkDeleteResult {
        if (secretKey.isBlank()) return ClerkDeleteResult.Failed("not_configured")
        val uri = userUri(userId)
        var lastReason = "unknown"

        for (attempt in 1..maxAttempts) {
            val outcome = try {
                val req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer $secretKey")
                    .header("Accept", "application/json")
                    .DELETE()
                    .build()
                val resp = client.send(req, HttpResponse.BodyHandlers.discarding())
                when (val status = resp.statusCode()) {
                    in 200..299, 404 -> return ClerkDeleteResult.Deleted
                    429, in 500..599 -> {
                        val retryDelay = retryDelayMillis(attempt, resp.headers().firstValue("Retry-After").orElse(null))
                        RetryStep(retryable = true, reason = "http_$status", delayMillis = retryDelay)
                    }
                    else -> return ClerkDeleteResult.Failed("http_$status")
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return ClerkDeleteResult.Failed("interrupted")
            } catch (e: Exception) {
                RetryStep(
                    retryable = true,
                    reason = e.javaClass.simpleName,
                    delayMillis = retryDelayMillis(attempt, retryAfterHeader = null),
                )
            }
            lastReason = outcome.reason
            if (!outcome.retryable || attempt >= maxAttempts) {
                return ClerkDeleteResult.Failed(lastReason)
            }
            if (outcome.delayMillis > 0L) {
                try {
                    sleeper(outcome.delayMillis)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return ClerkDeleteResult.Failed("interrupted")
                }
            }
        }
        return ClerkDeleteResult.Failed(lastReason)
    }

    override fun checkUserStatus(userId: String): ClerkUserStatus {
        if (secretKey.isBlank()) return ClerkUserStatus.Failed("not_configured")
        val uri = userUri(userId)
        return try {
            val req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer $secretKey")
                .header("Accept", "application/json")
                .GET()
                .build()
            val resp = client.send(req, HttpResponse.BodyHandlers.discarding())
            when (val status = resp.statusCode()) {
                in 200..299 -> ClerkUserStatus.Exists
                404 -> ClerkUserStatus.Missing
                else -> ClerkUserStatus.Failed("http_$status")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            ClerkUserStatus.Failed("interrupted")
        } catch (e: Exception) {
            ClerkUserStatus.Failed(e.javaClass.simpleName)
        }
    }

    private fun userUri(userId: String): URI {
        val encoded = URLEncoder.encode(userId, StandardCharsets.UTF_8)
        return URI.create("${apiBaseUrl.trimEnd('/')}/v1/users/$encoded")
    }

    private fun retryDelayMillis(attempt: Int, retryAfterHeader: String?): Long {
        val parsedSeconds = retryAfterHeader?.trim()?.toLongOrNull()
        if (parsedSeconds != null && parsedSeconds > 0L) {
            return minOf(parsedSeconds * 1_000L, maxRetryAfterMillis)
        }
        if (baseBackoffMillis <= 0L) return 0L
        val factor = 1L shl minOf(attempt - 1, 6)
        return minOf(baseBackoffMillis * factor, maxRetryAfterMillis)
    }

    private data class RetryStep(
        val retryable: Boolean,
        val reason: String,
        val delayMillis: Long,
    )

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_BACKOFF_MILLIS = 250L
        const val DEFAULT_MAX_RETRY_AFTER_MILLIS = 2_000L
    }
}
