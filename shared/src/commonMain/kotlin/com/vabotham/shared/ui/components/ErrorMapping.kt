package com.vabotham.shared.ui.components

/** Stable client-facing classification of server `error.code` values and transport failures. */
enum class ClientErrorKey {
    Validation,
    BadRequest,
    Unauthorized,
    Forbidden,
    NotFound,
    Conflict,
    QuotaExceeded,
    RateLimited,
    PayloadTooLarge,
    UnsupportedMediaType,
    Internal,
    ClerkDeleteUnavailable,
    AccountDeleteIncomplete,
    AccountDeleteFailed,
    Network,
    BadResponse,
    HttpStatus,
    Generic,
}

data class ClientErrorSpec(
    val key: ClientErrorKey,
    val httpStatus: Int? = null,
)

/** Maps machine-readable error codes from Ktor envelopes and client transport to a typed key. */
fun mapClientErrorCode(rawCode: String?): ClientErrorSpec {
    val code = rawCode.orEmpty().trim().lowercase()
    if (code.startsWith("http_")) {
        val status = code.removePrefix("http_").toIntOrNull()
            ?: return ClientErrorSpec(ClientErrorKey.Generic)
        return when (status) {
            0 -> ClientErrorSpec(ClientErrorKey.Network)
            400 -> ClientErrorSpec(ClientErrorKey.BadRequest)
            401 -> ClientErrorSpec(ClientErrorKey.Unauthorized)
            403 -> ClientErrorSpec(ClientErrorKey.Forbidden)
            404 -> ClientErrorSpec(ClientErrorKey.NotFound)
            409 -> ClientErrorSpec(ClientErrorKey.Conflict)
            413 -> ClientErrorSpec(ClientErrorKey.PayloadTooLarge)
            415 -> ClientErrorSpec(ClientErrorKey.UnsupportedMediaType)
            429 -> ClientErrorSpec(ClientErrorKey.RateLimited)
            in 500..599 -> ClientErrorSpec(ClientErrorKey.Internal)
            else -> ClientErrorSpec(ClientErrorKey.HttpStatus, status)
        }
    }
    return when (code) {
        "validation_error", "invalid_timestamp", "invalid_rank_order" ->
            ClientErrorSpec(ClientErrorKey.Validation)
        "bad_request" -> ClientErrorSpec(ClientErrorKey.BadRequest)
        "unauthorized" -> ClientErrorSpec(ClientErrorKey.Unauthorized)
        "not_found" -> ClientErrorSpec(ClientErrorKey.NotFound)
        "conflict" -> ClientErrorSpec(ClientErrorKey.Conflict)
        "quota_exceeded" -> ClientErrorSpec(ClientErrorKey.QuotaExceeded)
        "rate_limited" -> ClientErrorSpec(ClientErrorKey.RateLimited)
        "payload_too_large" -> ClientErrorSpec(ClientErrorKey.PayloadTooLarge)
        "unsupported_media_type" -> ClientErrorSpec(ClientErrorKey.UnsupportedMediaType)
        "internal_error", "upstream_error" -> ClientErrorSpec(ClientErrorKey.Internal)
        "clerk_delete_unavailable" -> ClientErrorSpec(ClientErrorKey.ClerkDeleteUnavailable)
        "account_delete_incomplete" -> ClientErrorSpec(ClientErrorKey.AccountDeleteIncomplete)
        "account_delete_failed" -> ClientErrorSpec(ClientErrorKey.AccountDeleteFailed)
        "network" -> ClientErrorSpec(ClientErrorKey.Network)
        "bad_response" -> ClientErrorSpec(ClientErrorKey.BadResponse)
        else -> ClientErrorSpec(ClientErrorKey.Generic)
    }
}
