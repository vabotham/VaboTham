package com.vabotham.server.auth

import com.vabotham.server.http.respondApiError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLDecodeException
import io.ktor.http.decodeURLPart
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.util.AttributeKey

val UserIdAttributeKey = AttributeKey<String>("user_id")
val EmailAttributeKey = AttributeKey<String>("email")
val MetricsVerifiedAttributeKey = AttributeKey<Boolean>("metrics_verified")

/**
 * Matches `/metrics` using Ktor's segment normalization (collapsing repeated slashes
 * and URL-decoding each segment once) so non-canonical paths like `//metrics` or
 * `/%6d%65%74%72%69%63%73` cannot bypass the `METRICS_TOKEN` check.
 */
internal fun isMetricsPath(rawPath: String): Boolean {
    val clean = rawPath.substringBefore('?').substringBefore('#')
    val segments = clean.split('/').filter { it.isNotEmpty() }
    if (segments.size != 1) return false
    val decoded = try {
        segments[0].decodeURLPart()
    } catch (_: URLDecodeException) {
        segments[0]
    }
    return decoded == "metrics"
}

val ApplicationCall.userId: String
    get() = attributes[UserIdAttributeKey]

val ApplicationCall.email: String?
    get() = attributes.getOrNull(EmailAttributeKey)

/**
 * Application-level auth interceptor (Plugins phase, before routing).
 * `/health` is public; `/metrics` is disabled (404) unless `METRICS_TOKEN` is set;
 * OPTIONS bypasses auth for CORS preflight parity.
 */
fun Application.installClerkAuth(
    auth: ClerkAuth,
    isUserDeleted: suspend (String) -> Boolean = { false },
) {
    intercept(ApplicationCallPipeline.Plugins) {
        val currentCall = call
        val path = currentCall.request.path()
        if (path == "/health" || currentCall.request.httpMethod == HttpMethod.Options) {
            return@intercept
        }
        if (isMetricsPath(path)) {
            if (auth.config.metricsToken.isBlank()) {
                currentCall.respondApiError(HttpStatusCode.NotFound, "not_found", "route not found")
                finish()
                return@intercept
            }
            val rejected = auth.authenticateMetrics(
                authorization = currentCall.request.headers[HttpHeaders.Authorization],
                xForwardedFor = currentCall.request.headers["X-Forwarded-For"],
                peerIp = currentCall.request.local.remoteAddress,
            )
            if (rejected != null) {
                currentCall.respondApiError(
                    status = HttpStatusCode.fromValue(rejected.status),
                    code = rejected.code,
                    message = rejected.message,
                    retryAfterSeconds = rejected.retryAfterSecs,
                )
                finish()
                return@intercept
            }
            currentCall.attributes.put(MetricsVerifiedAttributeKey, true)
            return@intercept
        }
        val peerIp = currentCall.request.local.remoteAddress
        val outcome = auth.authenticate(
            method = currentCall.request.httpMethod.value,
            path = path,
            authorization = currentCall.request.headers[HttpHeaders.Authorization],
            xForwardedFor = currentCall.request.headers["X-Forwarded-For"],
            peerIp = peerIp,
        )
        when (outcome) {
            is AuthOutcome.Authenticated -> {
                if (isUserDeleted(outcome.claims.userId)) {
                    currentCall.respondApiError(
                        status = HttpStatusCode.Unauthorized,
                        code = "unauthorized",
                        message = "account deleted",
                    )
                    finish()
                    return@intercept
                }
                currentCall.attributes.put(UserIdAttributeKey, outcome.claims.userId)
                outcome.claims.email?.let { currentCall.attributes.put(EmailAttributeKey, it) }
            }
            is AuthOutcome.Rejected -> {
                currentCall.respondApiError(
                    status = HttpStatusCode.fromValue(outcome.status),
                    code = outcome.code,
                    message = outcome.message,
                    retryAfterSeconds = outcome.retryAfterSecs,
                )
                finish()
            }
        }
    }
}
