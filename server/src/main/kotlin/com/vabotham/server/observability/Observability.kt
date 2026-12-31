package com.vabotham.server.observability

import com.vabotham.core.UuidV7
import com.vabotham.server.logging.LogRedactor
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.ApplicationCall
import io.ktor.util.AttributeKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.sql.DataSource

val RequestIdAttributeKey = AttributeKey<String>("vabotham_request_id")

val ApplicationCall.requestId: String
    get() = attributes.getOrNull(RequestIdAttributeKey).orEmpty()

private val REQUEST_ID_REGEX = Regex("^[A-Za-z0-9._-]{8,64}$")
private val STATIC_SEGMENTS = setOf(
    "boards", "lanes", "cards", "checklists", "tags", "reminders", "events", "health", "me",
    "import", "trello", "restore", "move", "reorder", "snooze", "fire", "dismiss", "changes",
    "archived", "focus-cards", "focus-sessions", "focus-stats", "telemetry", "errors", "feedback", "metrics",
)

fun normalizeRequestId(headerValue: String?): String {
    val candidate = headerValue?.trim().orEmpty()
    return if (REQUEST_ID_REGEX.matches(candidate)) candidate else UuidV7.generate()
}

/** Route template without raw UUIDs/query parameters (safe for structured logs/alerts). */
fun routeTemplate(path: String): String {
    if (path.isBlank() || path == "/") return "/"
    val parts = path.split('/').filter { it.isNotEmpty() }
    val out = ArrayList<String>(parts.size)
    for (part in parts) {
        out.add(if (part in STATIC_SEGMENTS) part else "{id}")
    }
    return "/" + out.joinToString("/")
}

fun hashedUserRef(userId: String?): String? {
    if (userId.isNullOrBlank()) return null
    val digest = MessageDigest.getInstance("SHA-256").digest(userId.toByteArray(StandardCharsets.UTF_8))
    return digest.take(8).joinToString("") { "%02x".format(it) }
}

fun sanitizeHeaderValue(raw: String?, maxLen: Int = 40): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return "unknown"
    val safe = trimmed.filter { it.isLetterOrDigit() || it in "._-+" }.take(maxLen)
    return safe.ifEmpty { "unknown" }
}

fun buildHttpSummaryJson(
    method: String,
    route: String,
    status: Int,
    durationMs: Long,
    requestId: String,
    userRef: String?,
    platform: String?,
    appVersion: String?,
    instanceId: String = "",
): JsonObject = buildJsonObject {
    put("kind", "http_summary")
    put("method", method)
    put("route", route)
    put("status", status)
    put("duration_ms", durationMs)
    put("request_id", requestId)
    put("user_ref", userRef ?: "")
    put("client_platform", platform ?: "unknown")
    put("app_version", appVersion ?: "unknown")
    if (instanceId.isNotBlank()) put("instance_id", sanitizeHeaderValue(instanceId, 48))
}

/** Thread-safe server metrics counters + 5 minute sliding latency percentile window. */
class ServerMetrics(
    private val clockNanos: () -> Long = System::nanoTime,
    private val maxLatencySamples: Int = 2000,
    private val windowNanos: Long = 5L * 60L * 1_000_000_000L,
) {
    private val requests = AtomicLong()
    private val status4xx = AtomicLong()
    private val status5xx = AtomicLong()
    private val status429 = AtomicLong()
    private val authFailures = AtomicLong()
    private data class Sample(val atNanos: Long, val durationMicros: Long)
    private val samples = ArrayDeque<Sample>()
    private val samplesLock = Any()

    fun record(status: Int, durationNanos: Long) {
        requests.incrementAndGet()
        if (status in 400..499) status4xx.incrementAndGet()
        if (status == 429) status429.incrementAndGet()
        if (status == 401) authFailures.incrementAndGet()
        if (status >= 500) status5xx.incrementAndGet()
        val now = clockNanos()
        val micros = (durationNanos / 1_000L).coerceAtLeast(0L)
        synchronized(samplesLock) {
            samples.addLast(Sample(now, micros))
            while (samples.size > maxLatencySamples) samples.removeFirst()
            while (samples.isNotEmpty() && now - samples.first().atNanos > windowNanos) samples.removeFirst()
        }
    }

    private fun percentiles(): Triple<Long, Long, Long> {
        val values = synchronized(samplesLock) {
            val now = clockNanos()
            val iterator = samples.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().atNanos > windowNanos) iterator.remove() else break
            }
            samples.map { it.durationMicros }.sorted()
        }
        if (values.isEmpty()) return Triple(0L, 0L, 0L)
        fun pct(p: Double): Long {
            val idx = ((values.size - 1) * p).toInt().coerceIn(0, values.lastIndex)
            return values[idx] / 1000L
        }
        return Triple(pct(0.50), pct(0.95), pct(0.99))
    }

    fun snapshotJson(
        dataSource: DataSource? = null,
        activeSseStreams: Int = 0,
        instanceId: String = "",
    ): JsonObject {
        val (p50, p95, p99) = percentiles()
        val runtime = Runtime.getRuntime()
        val heapUsed = runtime.totalMemory() - runtime.freeMemory()
        val heapMax = runtime.maxMemory()
        var poolActive = 0
        var poolIdle = 0
        var poolWaiting = 0
        var poolTotal = 0
        if (dataSource is HikariDataSource) {
            try {
                val bean = dataSource.hikariPoolMXBean
                if (bean != null) {
                    poolActive = bean.activeConnections
                    poolIdle = bean.idleConnections
                    poolWaiting = bean.threadsAwaitingConnection
                    poolTotal = bean.totalConnections
                }
            } catch (_: Throwable) {
            }
        }
        return buildJsonObject {
            put("requests", requests.get())
            put("status_4xx", status4xx.get())
            put("status_5xx", status5xx.get())
            put("status_429", status429.get())
            put("auth_failures", authFailures.get())
            put("active_sse_streams", activeSseStreams)
            put("db_pool_active", poolActive)
            put("db_pool_idle", poolIdle)
            put("db_pool_waiting", poolWaiting)
            put("db_pool_total", poolTotal)
            put("jvm_heap_used_bytes", heapUsed)
            put("jvm_heap_max_bytes", heapMax)
            put("latency_p50_ms", p50)
            put("latency_p95_ms", p95)
            put("latency_p99_ms", p99)
            if (instanceId.isNotBlank()) put("instance_id", sanitizeHeaderValue(instanceId, 48))
        }
    }
}

/** Optional distributed fingerprint dedupe store across backend replicas. */
fun interface AlertDedupeStore {
    fun tryAcquire(fingerprint: String, ttlMillis: Long): Boolean
}

/**
 * Deduplicated alert webhook dispatcher (max 1 alert per fingerprint per 10 minutes).
 * Supports generic JSON, ntfy.sh text notifications, Slack/Discord webhooks, and
 * Telegram sendMessage URLs carrying a chat_id query parameter.
 */
class AlertDispatcher(
    private val webhookUrl: String,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val sender: suspend (url: String, body: String, headers: Map<String, String>) -> Boolean = ::postWebhook,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val maxAlertsPerMinute: Int = 30,
    private val maxInFlight: Int = 6,
    private val instanceId: String = "",
    private val dedupeStore: AlertDedupeStore? = null,
) {
    private val lastSent = ConcurrentHashMap<String, Long>()
    private val minuteWindow = ArrayDeque<Long>()
    private val inFlight = AtomicInteger(0)

    private fun reserve(safeFingerprint: String, now: Long, blocking: Boolean): Boolean {
        val previous = lastSent[safeFingerprint]
        if (previous != null && now - previous < DEDUPE_WINDOW_MS) return false
        while (minuteWindow.isNotEmpty() && now - minuteWindow.first() >= RATE_WINDOW_MS) {
            minuteWindow.removeFirst()
        }
        if (minuteWindow.size >= maxAlertsPerMinute) return false
        if (!blocking) {
            if (inFlight.get() >= maxInFlight) return false
            inFlight.incrementAndGet()
        }
        lastSent[safeFingerprint] = now
        minuteWindow.addLast(now)
        if (lastSent.size > 1000) {
            val cutoff = now - DEDUPE_WINDOW_MS * 6
            lastSent.entries.removeIf { it.value < cutoff }
        }
        return true
    }

    fun alert(
        fingerprint: String,
        message: String,
        severity: String = "error",
        requestId: String = "",
        userRef: String? = null,
        platform: String? = null,
        appVersion: String? = null,
    ) {
        if (webhookUrl.isBlank()) return
        val safeFingerprint = LogRedactor.redact(fingerprint).take(160)
        val now = clockMillis()
        val shouldSend = synchronized(lastSent) {
            reserve(safeFingerprint, now, blocking = false)
        }
        if (!shouldSend) return
        val body = try {
            formatPayload(webhookUrl, fingerprint, message, severity, requestId, userRef, platform, appVersion, instanceId)
        } catch (_: Throwable) {
            inFlight.decrementAndGet()
            return
        }
        val headers = formatHeaders(webhookUrl, severity)
        scope.launch {
            try {
                if (dedupeStore != null && !dedupeStore.tryAcquire(safeFingerprint, DEDUPE_WINDOW_MS)) {
                    return@launch
                }
                when (sender(webhookUrl, body, headers)) {
                    true, false -> Unit
                }
            } catch (_: Throwable) {
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    /** Blocking best-effort delivery for fatal startup failures (bounded timeout). */
    fun alertBlocking(
        fingerprint: String,
        message: String,
        severity: String = "fatal",
        requestId: String = "",
        userRef: String? = null,
        platform: String? = null,
        appVersion: String? = null,
    ) {
        if (webhookUrl.isBlank()) return
        val safeFingerprint = LogRedactor.redact(fingerprint).take(160)
        val now = clockMillis()
        val shouldSend = synchronized(lastSent) {
            reserve(safeFingerprint, now, blocking = true)
        }
        if (!shouldSend) return
        if (dedupeStore != null) {
            val acquired = try {
                dedupeStore.tryAcquire(safeFingerprint, DEDUPE_WINDOW_MS)
            } catch (_: Throwable) {
                true
            }
            if (!acquired) return
        }
        val body = formatPayload(webhookUrl, fingerprint, message, severity, requestId, userRef, platform, appVersion, instanceId)
        val headers = formatHeaders(webhookUrl, severity)
        runBlocking {
            withTimeoutOrNull(4_000L) {
                try {
                    sender(webhookUrl, body, headers)
                } catch (_: Throwable) {
                }
            }
        }
    }

    companion object {
        const val DEDUPE_WINDOW_MS = 10L * 60L * 1000L
        const val RATE_WINDOW_MS = 60L * 1000L
        private val sharedHttpClient: HttpClient by lazy {
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build()
        }

        fun formatHeaders(url: String, severity: String): Map<String, String> {
            val headers = LinkedHashMap<String, String>()
            headers["Content-Type"] = "application/json; charset=utf-8"
            if (provider(url) == "ntfy") {
                headers["Content-Type"] = "text/plain; charset=utf-8"
                headers["Title"] = "VaboTham alert ($severity)"
                headers["Priority"] = if (severity == "fatal" || severity == "error") "high" else "default"
                headers["Tags"] = "warning"
            }
            return headers
        }

        private fun provider(url: String): String {
            val uri = try { URI(url) } catch (_: Exception) { return "generic" }
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path?.lowercase().orEmpty()
            return when {
                host == "ntfy.sh" || host.endsWith(".ntfy.sh") || path.contains("/ntfy") -> "ntfy"
                host.contains("discord.com") || host.contains("discordapp.com") -> "discord"
                host == "hooks.slack.com" -> "slack"
                host == "api.telegram.org" && !uri.rawQuery.isNullOrBlank() -> "telegram"
                else -> "generic"
            }
        }

        fun formatPayload(
            url: String,
            fingerprint: String,
            message: String,
            severity: String,
            requestId: String,
            userRef: String?,
            platform: String?,
            appVersion: String?,
            instanceId: String = "",
        ): String {
            val cleanMessage = LogRedactor.redact(message).take(1000)
            val cleanFp = LogRedactor.redact(fingerprint).take(160)
            val cleanReqId = sanitizeHeaderValue(requestId, 64)
            val cleanPlatform = platform?.let { sanitizeHeaderValue(it, 24) } ?: "unknown"
            val cleanVersion = appVersion?.let { sanitizeHeaderValue(it, 24) } ?: "unknown"
            val cleanInstance = instanceId.trim().takeIf { it.isNotEmpty() }?.let { sanitizeHeaderValue(it, 48) }
            val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now())
            val instancePrefix = if (cleanInstance != null) " [$cleanInstance]" else ""
            val text = "[$severity]$instancePrefix $cleanFp: $cleanMessage" +
                (if (requestId.isNotBlank()) " (request_id=$cleanReqId)" else "")
            return when (provider(url)) {
                "ntfy" -> text
                "discord", "slack" -> buildJsonObject { put("text", text) }.toString()
                "telegram" -> {
                    val chatId = queryParam(url, "chat_id").orEmpty()
                    buildJsonObject {
                        put("chat_id", chatId)
                        put("text", text.take(3900))
                    }.toString()
                }
                else -> buildJsonObject {
                    put("source", "vabotham-server")
                    put("alert", "error")
                    if (cleanInstance != null) put("instance_id", cleanInstance)
                    put("fingerprint", cleanFp)
                    put("severity", severity)
                    put("message", cleanMessage)
                    put("request_id", cleanReqId)
                    put("user_ref", userRef ?: "")
                    put("client_platform", cleanPlatform)
                    put("app_version", cleanVersion)
                    put("timestamp", timestamp)
                }.toString()
            }
        }

        private fun queryParam(url: String, name: String): String? {
            return try {
                val query = URI(url).rawQuery ?: return null
                query.split('&').firstNotNullOfOrNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null else {
                        val key = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8)
                        if (key == name) java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8) else null
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

        private suspend fun postWebhook(url: String, body: String, headers: Map<String, String>): Boolean {
            return try {
                val builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                headers.forEach { (k, v) -> builder.header(k, v) }
                val response = sharedHttpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.discarding())
                    .get(6, java.util.concurrent.TimeUnit.SECONDS)
                response.statusCode() in 200..299
            } catch (_: Throwable) {
                false
            }
        }
    }
}
