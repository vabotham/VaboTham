package com.vabotham.server.observability

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ObservabilityTest {
    @Test
    fun routeTemplatesHideIdsAndQueries() {
        assertEquals("/health", routeTemplate("/health"))
        assertEquals("/boards/{id}", routeTemplate("/boards/018f9f8a-7b3c-7abc-8def-0123456789ab"))
        assertEquals("/boards/{id}/focus-sessions", routeTemplate("/boards/018f9f8a-7b3c-7abc-8def-0123456789ab/focus-sessions"))
        assertEquals("/lanes/{id}/cards", routeTemplate("/lanes/not-a-uuid/cards"))
        assertEquals("/boards/{id}/changes", routeTemplate("/boards/018f9f8a-7b3c-7abc-8def-0123456789ab/changes"))
        assertEquals("/", routeTemplate("/"))
    }

    @Test
    fun requestIdValidationAndParsing() {
        assertEquals("req-abc-123", normalizeRequestId("req-abc-123"))
        assertNotEquals("bad id!", normalizeRequestId("bad id!"))
        assertEquals(36, normalizeRequestId(null).length)
        assertEquals(36, normalizeRequestId("short").length)
    }

    @Test
    fun metricsCountersAndLatencyPercentiles() {
        var now = 0L
        val metrics = ServerMetrics(clockNanos = { now }, windowNanos = 1_000_000_000L)
        repeat(100) { i ->
            metrics.record(if (i == 0) 500 else 200, (i + 1) * 1_000_000L)
            now += 1_000_000L
        }
        val snap = metrics.snapshotJson()
        assertEquals(100, snap["requests"].toString().toInt())
        assertEquals(1, snap["status_5xx"].toString().toInt())
        assertTrue(snap["latency_p50_ms"].toString().toInt() > 0)
        assertTrue(snap["latency_p99_ms"].toString().toInt() >= snap["latency_p95_ms"].toString().toInt())
        metrics.record(401, 1_000_000L)
        metrics.record(429, 1_000_000L)
        val snap2 = metrics.snapshotJson()
        assertEquals(1, snap2["auth_failures"].toString().toInt())
        assertEquals(1, snap2["status_429"].toString().toInt())
        // Sliding window expires old samples.
        now += 5_000_000_000L
        metrics.record(200, 2_000_000L)
        val snap3 = metrics.snapshotJson()
        assertEquals(2, snap3["latency_p50_ms"].toString().toInt())
    }

    @Test
    fun summaryJsonContainsOnlySanitizedFields() {
        val json = buildHttpSummaryJson(
            method = "GET",
            route = "/boards/{id}",
            status = 500,
            durationMs = 42,
            requestId = "req-12345678",
            userRef = hashedUserRef("user_secret_email@example.com"),
            platform = sanitizeHeaderValue("linux_desktop"),
            appVersion = sanitizeHeaderValue("0.1.0"),
        )
        assertEquals("http_summary", json["kind"].toString().trim('"'))
        assertEquals("/boards/{id}", json["route"].toString().trim('"'))
        assertFalse(json.toString().contains("user_secret_email"))
        assertFalse(json.containsKey("authorization"))
    }

    @Test
    fun alertPayloadFormatsAndRedaction() {
        val generic = AlertDispatcher.formatPayload(
            "https://hooks.example.com/alert",
            "fingerprint",
            "Bearer secret-token failed for user@example.com at https://x.test?token=abc",
            "error",
            "req-12345678",
            "abc123",
            "android",
            "0.1.1",
        )
        assertTrue(generic.contains("\"source\":\"vabotham-server\""))
        assertFalse(generic.contains("secret-token"))
        assertFalse(generic.contains("user@example.com"))
        assertTrue(generic.contains("[REDACTED]"))
        assertTrue(generic.contains("\"message\":"))

        val ntfy = AlertDispatcher.formatPayload(
            "https://ntfy.sh/vabotham-alerts", "fp", "boom", "fatal", "req-1", null, null, null,
        )
        assertTrue(ntfy.startsWith("[fatal] fp: boom"))
        assertEquals("text/plain; charset=utf-8", AlertDispatcher.formatHeaders("https://ntfy.sh/vabotham-alerts", "fatal")["Content-Type"])
        assertEquals("high", AlertDispatcher.formatHeaders("https://ntfy.sh/vabotham-alerts", "fatal")["Priority"])

        val slack = AlertDispatcher.formatPayload("https://hooks.slack.com/services/x", "fp", "boom", "error", "", null, null, null)
        assertTrue(slack.contains("\"text\":"))
        val discord = AlertDispatcher.formatPayload("https://discord.com/api/webhooks/1/x", "fp", "boom", "error", "", null, null, null)
        assertTrue(discord.contains("\"text\":"))
        val telegram = AlertDispatcher.formatPayload("https://api.telegram.org/bot123/sendMessage?chat_id=999", "fp", "boom", "error", "", null, null, null)
        assertTrue(telegram.contains("\"chat_id\":\"999\""))
        assertTrue(telegram.contains("\"text\":"))
    }

    @Test
    fun alertDispatcherDeduplicatesPerFingerprint() {
        val sent = mutableListOf<Triple<String, String, Map<String, String>>>()
        var now = 1_000_000L
        val dispatcher = AlertDispatcher(
            webhookUrl = "https://hooks.example.com/alert",
            clockMillis = { now },
            sender = { url, body, headers ->
                sent.add(Triple(url, body, headers))
                true
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        dispatcher.alert("fp1", "first", "error")
        dispatcher.alert("fp1", "second", "error")
        assertEquals(1, sent.size)
        dispatcher.alert("fp2", "other", "error")
        assertEquals(2, sent.size)
        now += AlertDispatcher.DEDUPE_WINDOW_MS + 1
        dispatcher.alert("fp1", "third", "error")
        assertEquals(3, sent.size)
        assertTrue(sent.last().second.contains("third"))
        // Blank URL is a no-op.
        val disabled = AlertDispatcher(webhookUrl = "", sender = { _, _, _ -> error("must not send") })
        disabled.alert("fp", "ignored")
    }

    @Test
    fun alertDispatcherEnforcesGlobalBudgetAndInFlightCap() = runBlocking {
        var now = 1_000_000L
        val sent = mutableListOf<String>()
        val limited = AlertDispatcher(
            webhookUrl = "https://hooks.example.com/alert",
            clockMillis = { now },
            sender = { _, body, _ ->
                sent.add(body)
                true
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            maxAlertsPerMinute = 2,
            maxInFlight = 4,
        )
        limited.alert("fp1", "one")
        limited.alert("fp2", "two")
        limited.alert("fp3", "three")
        assertEquals(2, sent.size)
        now += AlertDispatcher.RATE_WINDOW_MS + 1
        limited.alert("fp4", "four")
        assertEquals(3, sent.size)

        val gate = CompletableDeferred<Unit>()
        var started = 0
        val inFlightLimited = AlertDispatcher(
            webhookUrl = "https://hooks.example.com/alert",
            clockMillis = { now },
            sender = { _, _, _ ->
                started++
                gate.await()
                true
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            maxAlertsPerMinute = 10,
            maxInFlight = 1,
        )
        inFlightLimited.alert("fpa", "first")
        inFlightLimited.alert("fpb", "second")
        assertEquals(1, started)
        gate.complete(Unit)
        delay(20)
        inFlightLimited.alert("fpc", "third")
        assertEquals(2, started)
    }

    @Test
    fun instanceIdPropagatesIntoLogsMetricsAndAlertsWhenPresent() {
        val metrics = ServerMetrics()
        val snap = metrics.snapshotJson(instanceId = "ec2-t4g-1")
        assertEquals("ec2-t4g-1", snap["instance_id"].toString().trim('"'))
        assertFalse(metrics.snapshotJson().containsKey("instance_id"))

        val summary = buildHttpSummaryJson(
            method = "GET",
            route = "/boards",
            status = 200,
            durationMs = 5,
            requestId = "req-12345678",
            userRef = null,
            platform = "web",
            appVersion = "0.1.17",
            instanceId = "ec2-t4g-1",
        )
        assertEquals("ec2-t4g-1", summary["instance_id"].toString().trim('"'))

        val generic = AlertDispatcher.formatPayload(
            "https://hooks.example.com/alert", "fp", "boom", "error", "req-1", null, null, null, "ec2-t4g-1",
        )
        assertTrue(generic.contains("\"instance_id\":\"ec2-t4g-1\""))
        val ntfy = AlertDispatcher.formatPayload(
            "https://ntfy.sh/vabotham-alerts", "fp", "boom", "fatal", "req-1", null, null, null, "ec2-t4g-1",
        )
        assertTrue(ntfy.startsWith("[fatal] [ec2-t4g-1] fp: boom"))
    }
}
