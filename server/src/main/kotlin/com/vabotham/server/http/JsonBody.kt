package com.vabotham.server.http

import com.vabotham.core.VaboThamJson
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receiveText
import kotlinx.serialization.json.JsonObject

/**
 * Strict JSON body reader for route handlers:
 * - Required JSON Content-Type must start with application/json (case-insensitive) -> 415 otherwise.
 * - Empty/malformed/non-object JSON -> 400 bad_request (messages customizable per route).
 * - Body cap is enforced earlier by EdgeProtection/RequestBodyLimit (PayloadTooLargeException -> 413).
 */
suspend fun ApplicationCall.receiveJsonObject(
    emptyMessage: String = "invalid JSON body",
    invalidJsonMessage: String = "invalid JSON body",
): JsonObject {
    val contentType = request.headers[HttpHeaders.ContentType]
    if (contentType == null || !contentType.lowercase().startsWith("application/json")) {
        throw ApiException.unsupportedMediaType("Content-Type must be application/json")
    }
    val text = receiveText()
    if (text.isEmpty()) throw ApiException.badRequest(emptyMessage)
    val element = try {
        VaboThamJson.parseToJsonElement(text)
    } catch (_: Exception) {
        throw ApiException.badRequest(invalidJsonMessage)
    }
    return element as? JsonObject ?: throw ApiException.badRequest(invalidJsonMessage)
}

/**
 * Optional JSON object body (e.g. DELETE /lanes/{id}).
 * Returns null only when the body is absent/empty.
 * A non-empty body without a JSON Content-Type -> 415 unsupported_media_type.
 * Malformed JSON or a non-object JSON payload with a JSON content type -> 400 bad_request.
 */
suspend fun ApplicationCall.receiveOptionalJsonObject(
    invalidJsonMessage: String = "invalid JSON body",
): JsonObject? {
    val contentType = request.headers[HttpHeaders.ContentType]
    val contentLength = request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
    if (contentLength == 0L) return null
    val hasJsonContentType = contentType != null && contentType.lowercase().startsWith("application/json")
    if (!hasJsonContentType) {
        if (contentLength != null && contentLength > 0L) {
            throw ApiException.unsupportedMediaType("Content-Type must be application/json")
        }
        val text = try {
            receiveText()
        } catch (_: BadRequestException) {
            throw ApiException.unsupportedMediaType("Content-Type must be application/json")
        }
        if (text.isBlank()) return null
        throw ApiException.unsupportedMediaType("Content-Type must be application/json")
    }
    val text = receiveText()
    if (text.isBlank()) return null
    val element = try {
        VaboThamJson.parseToJsonElement(text)
    } catch (_: Exception) {
        throw ApiException.badRequest(invalidJsonMessage)
    }
    return element as? JsonObject ?: throw ApiException.badRequest(invalidJsonMessage)
}
