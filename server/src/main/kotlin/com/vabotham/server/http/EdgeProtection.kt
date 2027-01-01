package com.vabotham.server.http

import com.vabotham.server.auth.UserIdAttributeKey
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.observability.AlertDispatcher
import com.vabotham.server.observability.RequestIdAttributeKey
import com.vabotham.server.observability.ServerMetrics
import com.vabotham.server.observability.buildHttpSummaryJson
import com.vabotham.server.observability.hashedUserRef
import com.vabotham.server.observability.requestId
import com.vabotham.server.observability.normalizeRequestId
import com.vabotham.server.observability.routeTemplate
import com.vabotham.server.observability.sanitizeHeaderValue
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

fun payloadTooLargeMessage(path: String): String =
    if (isRequestPath(path, "import", "trello")) {
        "Trello JSON export exceeds 2 MiB limit"
    } else {
        "request body exceeds maximum allowed size"
    }

private fun requestBodyCap(path: String, config: ServerConfig): Long = when {
    isRequestPath(path, "import", "trello") -> ServerConfig.TRELLO_MAX_BODY_BYTES
    isRequestPath(path, "telemetry", "errors") || isRequestPath(path, "feedback") ->
        ServerConfig.TELEMETRY_MAX_BODY_BYTES
    else -> config.maxBodyBytes
}

private fun Throwable.hasCause(type: Class<out Throwable>): Boolean {
    var current: Throwable? = this
    val seen = HashSet<Throwable>()
    while (current != null && seen.add(current)) {
        if (type.isInstance(current)) return true
        current = current.cause
    }
    return false
}

/**
 * Edge protection:
 * security/CORS headers, OPTIONS 204 preflight, body caps, strict import JSON checks,
 * JSON 404/400/409/413/415/429/500 envelopes via StatusPages, and no internals in errors.
 */
fun Application.installEdgeProtection(
    config: ServerConfig,
    metrics: ServerMetrics = ServerMetrics(),
    alerts: AlertDispatcher = AlertDispatcher(config.alertWebhookUrl, instanceId = config.instanceId),
) {
    val log = LoggerFactory.getLogger("com.vabotham.server.Edge")
    val httpLog = LoggerFactory.getLogger("com.vabotham.server.Http")

    install(StatusPages) {
        unhandled { call ->
            call.respondApiError(HttpStatusCode.NotFound, "not_found", "route not found")
        }
        exception<ApiException> { call, cause ->
            call.respondApiError(cause.status, cause.code, cause.message, cause.retryAfterSeconds)
        }
        exception<PayloadTooLargeException> { call, cause ->
            call.respondApiError(
                HttpStatusCode.PayloadTooLarge,
                "payload_too_large",
                payloadTooLargeMessage(call.request.path()),
            )
        }
        exception<UnsupportedMediaTypeException> { call, _ ->
            call.respondApiError(
                HttpStatusCode.UnsupportedMediaType,
                "unsupported_media_type",
                "Content-Type must be application/json",
            )
        }
        exception<ContentTransformationException> { call, _ ->
            call.respondApiError(HttpStatusCode.BadRequest, "bad_request", "invalid JSON body")
        }
        exception<BadRequestException> { call, _ ->
            call.respondApiError(HttpStatusCode.BadRequest, "bad_request", "invalid request")
        }
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            if (cause.hasCause(PayloadTooLargeException::class.java)) {
                call.respondApiError(
                    HttpStatusCode.PayloadTooLarge,
                    "payload_too_large",
                    payloadTooLargeMessage(call.request.path()),
                )
                return@exception
            }
            log.error("Unhandled request error request_id={}", call.requestId, cause)
            call.respondApiError(
                HttpStatusCode.InternalServerError,
                "internal_error",
                "an internal error occurred",
            )
        }
    }

    install(RequestBodyLimit) {
        bodyLimit { call -> requestBodyCap(call.request.path(), config) }
    }

    intercept(ApplicationCallPipeline.Monitoring) {
        val currentCall = call
        val requestId = normalizeRequestId(currentCall.request.headers["X-Request-Id"])
        currentCall.attributes.put(RequestIdAttributeKey, requestId)
        currentCall.response.headers.append("X-Request-Id", requestId)
        val startedNanos = System.nanoTime()
        var cancelled = false
        try {
            proceed()
        } catch (ce: CancellationException) {
            cancelled = true
            throw ce
        } finally {
            val path = currentCall.request.path()
            if (!cancelled && !isRequestPath(path, "health")) {
                val method = currentCall.request.httpMethod.value
                val status = currentCall.response.status()?.value ?: 500
                val durationNanos = (System.nanoTime() - startedNanos).coerceAtLeast(0L)
                metrics.record(status, durationNanos)
                val platform = sanitizeHeaderValue(currentCall.request.headers["X-Client-Platform"], 24)
                val appVersion = sanitizeHeaderValue(currentCall.request.headers["X-App-Version"], 24)
                val userRef = hashedUserRef(currentCall.attributes.getOrNull(UserIdAttributeKey))
                val route = routeTemplate(path)
                httpLog.info(
                    "http_summary {}",
                    buildHttpSummaryJson(
                        method = method,
                        route = route,
                        status = status,
                        durationMs = durationNanos / 1_000_000L,
                        requestId = requestId,
                        userRef = userRef,
                        platform = platform,
                        appVersion = appVersion,
                        instanceId = config.instanceId,
                    ).toString(),
                )
                if (status >= 500) {
                    alerts.alert(
                        fingerprint = "server_$status:$route",
                        message = "HTTP $status on $method $route",
                        severity = "error",
                        requestId = requestId,
                        userRef = userRef,
                        platform = platform,
                        appVersion = appVersion,
                    )
                }
            }
        }
    }

    intercept(ApplicationCallPipeline.Plugins) {
        val currentCall = call
        val path = currentCall.request.path()
        val origin = currentCall.request.headers[HttpHeaders.Origin]
        val originAllowed = !origin.isNullOrEmpty() && config.allowedOrigins.contains(origin)

        // Security + CORS headers are applied before auth/routing so errors/OPTIONS include them too.
        currentCall.response.headers.append("X-Content-Type-Options", "nosniff")
        currentCall.response.headers.append("X-Frame-Options", "DENY")
        currentCall.response.headers.append("Referrer-Policy", "no-referrer")
        if (!isRequestPath(path, "events")) {
            currentCall.response.headers.append(HttpHeaders.CacheControl, "no-store")
        }
        if (originAllowed) {
            currentCall.response.headers.append(HttpHeaders.AccessControlAllowOrigin, origin)
            currentCall.response.headers.append(HttpHeaders.Vary, "Origin")
            currentCall.response.headers.append(HttpHeaders.AccessControlExposeHeaders, "X-Request-Id, Content-Disposition")
        }

        if (currentCall.request.httpMethod == HttpMethod.Options) {
            if (originAllowed) {
                currentCall.response.headers.append(
                    HttpHeaders.AccessControlAllowMethods,
                    "GET,POST,PATCH,DELETE,OPTIONS",
                )
                currentCall.response.headers.append(
                    HttpHeaders.AccessControlAllowHeaders,
                    "Authorization,Content-Type,Idempotency-Key,X-Request-Id,X-Client-Platform,X-App-Version,Accept-Language,Last-Event-ID",
                )
                currentCall.response.headers.append(HttpHeaders.AccessControlMaxAge, "600")
            }
            currentCall.respond(HttpStatusCode.NoContent)
            finish()
            return@intercept
        }

        val cap = requestBodyCap(path, config)
        val contentLength = currentCall.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (contentLength != null && contentLength > cap) {
            currentCall.respondApiError(
                HttpStatusCode.PayloadTooLarge,
                "payload_too_large",
                payloadTooLargeMessage(path),
            )
            finish()
            return@intercept
        }
    }
}
