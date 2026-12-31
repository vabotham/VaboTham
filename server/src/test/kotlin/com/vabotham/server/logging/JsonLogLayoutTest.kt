package com.vabotham.server.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.LoggingEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonLogLayoutTest {
    @Test
    fun redactsTokensDatabaseUrlsAndSecretsFromAllFields() {
        val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyXzEifQ.c2lnbmF0dXJl"
        val dbSecret = "ultraSecretPass123"
        val context = LoggerContext()
        val event = LoggingEvent().apply {
            setLoggerContext(context)
            loggerName = "com.vabotham.server.Test"
            level = Level.ERROR
            threadName = "main"
            message = "auth header Authorization: Bearer abc.def.ghi jwt=$jwt " +
                "url=postgresql://owner:$dbSecret@db.internal:5432/app?sslmode=require " +
                "jdbc=jdbc:postgresql://db.internal:5432/app?user=owner&password=$dbSecret&sslmode=require " +
                "password=$dbSecret clerk=sk_live_abcdef123456"
            mdcPropertyMap = mapOf(
                "authorization" to "Bearer mdc-secret-token",
                "token" to jwt,
            )
            timeStamp = 1_770_000_000_000L
            setThrowableProxy(
                ch.qos.logback.classic.spi.ThrowableProxy(
                    IllegalStateException(
                        "failed to connect to postgresql://owner:$dbSecret@db.internal/app " +
                            "using password=$dbSecret token=$jwt",
                    ),
                ),
            )
        }
        val line = JsonLogLayout().doLayout(event)
        assertFalse(line.contains(dbSecret), "log leaked DB password: $line")
        assertFalse(line.contains("mdc-secret-token"), "log leaked bearer token: $line")
        assertFalse(line.contains("abc.def.ghi"), "log leaked bearer token: $line")
        assertFalse(line.contains(jwt), "log leaked JWT: $line")
        assertFalse(line.contains("sk_live_abcdef123456"), "log leaked Clerk secret: $line")
        val json = Json.parseToJsonElement(line.removeSuffix("\n")).jsonObject
        val message = json["message"]!!.jsonPrimitive.content
        assertTrue(message.contains("[REDACTED]"), message)
        val exceptionMessage = json["exception"]!!.jsonObject["message"]!!.jsonPrimitive.content
        assertFalse(exceptionMessage.contains(dbSecret), exceptionMessage)
        val mdc = json["mdc"]!!.jsonObject
        assertFalse(mdc["authorization"]!!.jsonPrimitive.content.contains("mdc-secret-token"))
        assertFalse(mdc["token"]!!.jsonPrimitive.content.contains(jwt))
    }

    @Test
    fun preservesNonSecretText() {
        assertEquals(
            "request failed for user 42 (token expired)",
            LogRedactor.redact("request failed for user 42 (token expired)"),
        )
        assertEquals(
            "password=\"[REDACTED]\" token='[REDACTED]'",
            LogRedactor.redact("password=\"secret with spaces\" token='single quoted'"),
        )
    }

    @Test
    fun redactsEscapedJsonCompoundKeysAndUnquotedSpaces() {
        assertEquals(
            """{\"password\":\"[REDACTED]\",\"user\":\"bob\"}""",
            LogRedactor.redact("""{\"password\":\"secret with spaces\",\"user\":\"bob\"}"""),
        )
        assertEquals(
            """token="[REDACTED]"""",
            LogRedactor.redact("""token="abc\"def""""),
        )
        assertEquals(
            "password: [REDACTED] user=42",
            LogRedactor.redact("password: my secret phrase user=42"),
        )
        assertEquals(
            "secret_key=[REDACTED]",
            LogRedactor.redact("secret_key=topsecret"),
        )
        assertEquals(
            "AWS_SECRET_ACCESS_KEY=[REDACTED]",
            LogRedactor.redact("AWS_SECRET_ACCESS_KEY=wJalrXUtnFEMI"),
        )
        assertEquals(
            "clerk=[REDACTED]",
            LogRedactor.redact("clerk=sk_live_abc-def_ghi"),
        )
        assertEquals(
            "rediss://:[REDACTED]@valkey.internal:6379",
            LogRedactor.redact("rediss://:super-secret@valkey.internal:6379"),
        )
        assertEquals(
            "rediss://:[REDACTED]@valkey:6379",
            LogRedactor.redact("rediss://:super-secret@valkey:6379"),
        )
    }

    @Test
    fun redactsLongTokenWithoutPathologicalBacktracking() {
        val longToken = "a".repeat(50_000)
        val started = System.nanoTime()
        val out = LogRedactor.redact("payload=$longToken")
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        assertEquals("payload=$longToken", out)
        assertTrue(elapsedMillis < 2_000, "redaction took ${elapsedMillis}ms")
    }

    @Test
    fun emitsSingleLineStructuredJsonWithException() {
        val context = LoggerContext()
        val event = LoggingEvent().apply {
            setLoggerContext(context)
            loggerName = "com.vabotham.server.Test"
            level = Level.ERROR
            threadName = "main"
            message = "line one \"quoted\"\nline two"
            timeStamp = 1_770_000_000_000L
            setThrowableProxy(
                ch.qos.logback.classic.spi.ThrowableProxy(
                    IllegalStateException("boom", IllegalArgumentException("root")),
                ),
            )
        }
        val line = JsonLogLayout().doLayout(event)
        assertTrue(event.throwableProxy != null, "throwableProxy was not set")
        assertTrue(line.endsWith("\n"))
        val withoutNewline = line.removeSuffix("\n")
        assertFalse(withoutNewline.contains('\n'))
        val json = Json.parseToJsonElement(withoutNewline).jsonObject
        assertTrue(json.containsKey("exception"), "missing exception in $withoutNewline")
        assertEquals("ERROR", json["level"]?.jsonPrimitive?.content)
        assertEquals("com.vabotham.server.Test", json["logger"]?.jsonPrimitive?.content)
        assertEquals("line one \"quoted\"\nline two", json["message"]?.jsonPrimitive?.content)
        assertEquals("2026-02-02T02:40:00Z", json["timestamp"]?.jsonPrimitive?.content)
        val exception = json["exception"]!!.jsonObject
        assertEquals("java.lang.IllegalStateException", exception["class"]?.jsonPrimitive?.content)
        assertEquals("boom", exception["message"]?.jsonPrimitive?.content)
        assertTrue(exception["stacktrace"]!!.jsonArray.isNotEmpty())
        val causes = exception["causes"]!!.jsonArray
        assertEquals(1, causes.size)
        assertEquals(
            "java.lang.IllegalArgumentException",
            causes[0].jsonObject["class"]?.jsonPrimitive?.content,
        )
    }
}
