package com.vabotham.server.http

import io.ktor.http.HttpStatusCode

/** Expected API error with an exact JSON envelope (never leak internals in responses). */
class ApiException(
    val status: HttpStatusCode,
    val code: String,
    override val message: String,
    val retryAfterSeconds: Long? = null,
) : RuntimeException(message) {
    companion object {
        fun badRequest(message: String) = ApiException(HttpStatusCode.BadRequest, "bad_request", message)
        fun validation(message: String) = ApiException(HttpStatusCode.BadRequest, "validation_error", message)
        fun invalidTimestamp(message: String) = ApiException(HttpStatusCode.BadRequest, "invalid_timestamp", message)
        fun invalidRankOrder(message: String) = ApiException(HttpStatusCode.BadRequest, "invalid_rank_order", message)
        fun notFound(message: String = "resource not found") =
            ApiException(HttpStatusCode.NotFound, "not_found", message)
        fun conflict(message: String) = ApiException(HttpStatusCode.Conflict, "conflict", message)
        fun quotaExceeded(message: String) = ApiException(HttpStatusCode.Conflict, "quota_exceeded", message)
        fun payloadTooLarge(message: String) =
            ApiException(HttpStatusCode.PayloadTooLarge, "payload_too_large", message)

        fun unsupportedMediaType(message: String) =
            ApiException(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", message)

        fun rateLimited(retryAfterSeconds: Long) = ApiException(
            HttpStatusCode.TooManyRequests,
            "rate_limited",
            "too many requests, please retry shortly",
            maxOf(1L, retryAfterSeconds),
        )

        fun internalError() = ApiException(HttpStatusCode.InternalServerError, "internal_error", "an internal error occurred")
    }
}
