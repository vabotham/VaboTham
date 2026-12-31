package com.vabotham.server.logging

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.IThrowableProxy
import ch.qos.logback.core.LayoutBase
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.format.DateTimeFormatter

/** One JSON object per log line for Railway/container structured logging. */
class JsonLogLayout : LayoutBase<ILoggingEvent>() {
    override fun doLayout(event: ILoggingEvent): String {
        return try {
            val json = buildJsonObject {
                put("timestamp", DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(event.timeStamp)))
                put("level", event.level.toString())
                put("logger", event.loggerName)
                put("thread", event.threadName)
                put("message", LogRedactor.redact(event.formattedMessage))
                val mdc = try {
                    event.mdcPropertyMap
                } catch (_: Throwable) {
                    null
                }
                if (!mdc.isNullOrEmpty()) {
                    put(
                        "mdc",
                        JsonObject(
                            mdc.toSortedMap().mapValues {
                                JsonPrimitive(LogRedactor.redact(it.value))
                            },
                        ),
                    )
                }
                event.throwableProxy?.let { throwable ->
                    put("exception", exceptionJson(throwable))
                }
            }
            json.toString() + "\n"
        } catch (_: Throwable) {
            val fallback = buildJsonObject {
                put("timestamp", DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(event.timeStamp)))
                put("level", event.level?.toString() ?: "UNKNOWN")
                put("logger", event.loggerName ?: "")
                put("message", LogRedactor.redact(event.formattedMessage ?: ""))
            }
            fallback.toString() + "\n"
        }
    }

    private fun exceptionJson(proxy: IThrowableProxy): JsonObject = buildJsonObject {
        put("class", proxy.className)
        put("message", LogRedactor.redact(proxy.message ?: ""))
        put(
            "stacktrace",
            JsonArray(
                proxy.stackTraceElementProxyArray?.map {
                    JsonPrimitive(LogRedactor.redact(it.toString()))
                } ?: emptyList(),
            ),
        )
        val causes = mutableListOf<JsonObject>()
        var cause = proxy.cause
        while (cause != null && causes.size < 8) {
            causes.add(
                buildJsonObject {
                    put("class", cause.className)
                    put("message", LogRedactor.redact(cause.message ?: ""))
                    put(
                        "stacktrace",
                        JsonArray(
                            cause.stackTraceElementProxyArray?.map {
                                JsonPrimitive(LogRedactor.redact(it.toString()))
                            } ?: emptyList(),
                        ),
                    )
                },
            )
            cause = cause.cause
        }
        if (causes.isNotEmpty()) put("causes", JsonArray(causes))
    }
}
