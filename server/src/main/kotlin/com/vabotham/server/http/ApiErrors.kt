package com.vabotham.server.http

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** JSON responses use application/json; charset=utf-8. */
val JSON_CONTENT_TYPE: ContentType = ContentType.parse("application/json; charset=utf-8")

fun apiErrorEnvelopeJson(
    code: String,
    message: String,
    extra: Map<String, JsonElement> = emptyMap(),
): String = buildJsonObject {
    put(
        "error",
        buildJsonObject {
            put("code", code)
            put("message", message)
        },
    )
    extra.forEach { (key, value) -> put(key, value) }
}.toString()

suspend fun ApplicationCall.respondApiError(
    status: HttpStatusCode,
    code: String,
    message: String,
    retryAfterSeconds: Long? = null,
) {
    if (retryAfterSeconds != null) {
        response.headers.append(HttpHeaders.RetryAfter, maxOf(1L, retryAfterSeconds).toString())
    }
    respondText(
        text = apiErrorEnvelopeJson(code, message),
        contentType = JSON_CONTENT_TYPE,
        status = status,
    )
}
