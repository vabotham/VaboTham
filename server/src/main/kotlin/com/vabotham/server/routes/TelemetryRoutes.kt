package com.vabotham.server.routes

import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.server.auth.RateLimitDecision
import com.vabotham.server.auth.TokenBucketMap
import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.logging.LogRedactor
import com.vabotham.server.observability.AlertDispatcher
import com.vabotham.server.observability.hashedUserRef
import com.vabotham.server.observability.requestId
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory

private data class CleanTelemetryEvent(
    val platform: String,
    val appVersion: String,
    val osVersion: String,
    val severity: String,
    val errorCode: String,
    val tag: String,
    val message: String,
    val stackTop: String,
    val requestId: String,
    val fingerprint: String,
    val occurredAtUtc: String,
)

private fun requireText(body: JsonObject, field: String, maxBytes: Int): String {
    val value = body.stringField(field) ?: throw ApiException.validation("$field must be a string")
    if (Validation.utf8ByteLength(value) > maxBytes) {
        throw ApiException.validation("$field exceeds $maxBytes bytes")
    }
    for (ch in value) {
        if (ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') {
            throw ApiException.validation("$field contains control characters")
        }
    }
    return value
}

private fun optionalText(body: JsonObject, field: String, maxBytes: Int): String {
    if (!body.containsKey(field) || body[field] is kotlinx.serialization.json.JsonNull) return ""
    return requireText(body, field, maxBytes)
}

private fun parseTelemetryEvent(obj: JsonObject): CleanTelemetryEvent {
    val platform = requireText(obj, "platform", 24)
    if (platform != "android" && platform != "linux_desktop" && platform != "windows_desktop" && platform != "web") {
        throw ApiException.validation("platform must be android, linux_desktop, windows_desktop, or web")
    }
    val appVersion = requireText(obj, "app_version", 32).trim()
    if (appVersion.isEmpty()) throw ApiException.validation("app_version cannot be empty")
    val severity = requireText(obj, "severity", 16).trim().lowercase()
    if (severity != "warn" && severity != "error" && severity != "fatal") {
        throw ApiException.validation("severity must be warn, error, or fatal")
    }
    val occurredRaw = requireText(obj, "occurred_at_utc", 32)
    val occurredEpoch = try {
        UtcTime.parseUtcIsoEpochSecs(occurredRaw)
    } catch (_: Exception) {
        throw ApiException.validation("occurred_at_utc must be strict UTC ISO-8601")
    }
    val message = LogRedactor.redact(optionalText(obj, "message", 500))
    val stackTop = LogRedactor.redact(optionalText(obj, "stack_top", 1500))
    return CleanTelemetryEvent(
        platform = platform,
        appVersion = appVersion,
        osVersion = LogRedactor.redact(optionalText(obj, "os_version", 64)),
        severity = severity,
        errorCode = LogRedactor.redact(optionalText(obj, "error_code", 64)),
        tag = LogRedactor.redact(optionalText(obj, "tag", 64)),
        message = message,
        stackTop = stackTop,
        requestId = LogRedactor.redact(optionalText(obj, "request_id", 64)),
        fingerprint = LogRedactor.redact(optionalText(obj, "fingerprint", 128)),
        occurredAtUtc = UtcTime.formatUtcIsoEpoch(occurredEpoch),
    )
}

fun Route.telemetryRoutes(alerts: AlertDispatcher) {
    val log = LoggerFactory.getLogger("com.vabotham.server.Telemetry")
    val telemetryLimiter = TokenBucketMap(capacity = 5.0, refillPerSec = 0.1)
    val feedbackLimiter = TokenBucketMap(capacity = 5.0, refillPerSec = 0.1)

    post("/telemetry/errors") {
        val uid = call.userId
        val decision: RateLimitDecision = telemetryLimiter.allow(uid)
        if (!decision.allowed) throw ApiException.rateLimited(decision.retryAfterSecs)
        val body = call.receiveJsonObject(
            emptyMessage = "events required",
            invalidJsonMessage = "invalid JSON body",
        )
        val eventsEl = body["events"] as? JsonArray
            ?: throw ApiException.validation("events must be an array")
        if (eventsEl.size !in 1..10) throw ApiException.validation("events must contain 1 to 10 items")
        val events = eventsEl.map { element ->
            val obj = element as? JsonObject
                ?: throw ApiException.validation("each event must be an object")
            parseTelemetryEvent(obj)
        }
        val userRef = hashedUserRef(uid)
        var fatalAlerts = 0
        for (ev in events) {
            val payload = buildJsonObject {
                put("source", "client_telemetry")
                put("server_request_id", call.requestId)
                put("user_ref", userRef ?: "")
                put("platform", ev.platform)
                put("app_version", ev.appVersion)
                put("os_version", ev.osVersion)
                put("severity", ev.severity)
                put("error_code", ev.errorCode)
                put("tag", ev.tag)
                put("message", ev.message)
                put("stack_top", ev.stackTop)
                put("request_id", ev.requestId)
                put("fingerprint", ev.fingerprint)
                put("occurred_at_utc", ev.occurredAtUtc)
            }
            log.info("client_telemetry {}", payload.toString())
            if (ev.severity == "fatal" && fatalAlerts == 0) {
                fatalAlerts++
                val fp = listOf(
                    ev.errorCode.ifBlank { "unknown" },
                    ev.tag.ifBlank { "general" },
                ).joinToString(":")
                alerts.alert(
                    fingerprint = "client_fatal:${ev.platform}:$fp",
                    message = ev.message.ifBlank { "Client fatal error (${ev.errorCode})" },
                    severity = "fatal",
                    requestId = ev.requestId.ifBlank { call.requestId },
                    userRef = userRef,
                    platform = ev.platform,
                    appVersion = ev.appVersion,
                )
            }
        }
        call.respondJson(buildJsonObject { put("accepted", events.size) }, HttpStatusCode.Accepted)
    }

    post("/feedback") {
        val uid = call.userId
        val decision: RateLimitDecision = feedbackLimiter.allow(uid)
        if (!decision.allowed) throw ApiException.rateLimited(decision.retryAfterSecs)
        val body = call.receiveJsonObject(
            emptyMessage = "feedback message required",
            invalidJsonMessage = "invalid JSON body",
        )
        var category = "other"
        if (body.hasNonNull("category")) {
            if (!body.isTextual("category")) throw ApiException.validation("category must be a string")
            category = body.stringField("category")!!.trim().lowercase()
            if (category !in setOf("bug", "idea", "other")) {
                throw ApiException.validation("category must be bug, idea, or other")
            }
        }
        if (!body.isTextual("message")) throw ApiException.badRequest("feedback message required")
        val messageRaw = body.stringField("message")!!
        val trimmed = messageRaw.trim()
        if (trimmed.isEmpty()) throw ApiException.validation("feedback message cannot be empty")
        if (Validation.utf8ByteLength(trimmed) > 2000) {
            throw ApiException.validation("feedback message exceeds 2000 bytes")
        }
        var includeDiagnostics = false
        if (body.hasNonNull("include_diagnostics")) {
            includeDiagnostics = body.booleanField("include_diagnostics")
                ?: throw ApiException.validation("include_diagnostics must be a boolean")
        }
        val diagnostics = if (includeDiagnostics) {
            val raw = optionalText(body, "diagnostics", 4000)
            LogRedactor.redact(raw)
        } else {
            ""
        }
        val payload = buildJsonObject {
            put("source", "client_feedback")
            put("server_request_id", call.requestId)
            put("user_ref", hashedUserRef(uid) ?: "")
            put("category", category)
            put("message", LogRedactor.redact(trimmed))
            put("include_diagnostics", includeDiagnostics)
            if (diagnostics.isNotEmpty()) put("diagnostics", diagnostics)
        }
        log.info("client_feedback {}", payload.toString())
        call.respondJson(buildJsonObject { put("ok", true) }, HttpStatusCode.Accepted)
    }
}
