package com.vabotham.shared.diagnostics

import com.vabotham.core.VaboThamJson
import com.vabotham.core.TelemetryErrorEvent
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.shared.platform.accountOwnerRef
import com.vabotham.shared.state.StateLock
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Serializable
data class DiagnosticLogEntry(
    val occurredAtUtc: String,
    val severity: String,
    val tag: String,
    val errorCode: String = "",
    val message: String = "",
)

const val DIAGNOSTICS_CONSENT_VERSION = 1

@Serializable
data class DiagnosticsPersisted(
    val enabled: Boolean = false,
    val ownerHash: String? = null,
    val logs: List<DiagnosticLogEntry> = emptyList(),
    val pending: List<TelemetryErrorEvent> = emptyList(),
    val consentVersion: Int = 0,
)

/** Resets pre-opt-in installs to disabled once; later explicit opt-ins are preserved. */
internal fun migrateDiagnosticsConsent(old: DiagnosticsPersisted): DiagnosticsPersisted =
    if (old.consentVersion >= DIAGNOSTICS_CONSENT_VERSION) {
        old
    } else {
        old.copy(enabled = false, consentVersion = DIAGNOSTICS_CONSENT_VERSION, pending = emptyList())
    }

/** Crash-report consent is account-scoped: switching owner resets opt-in to off. */
internal fun bindDiagnosticsOwner(old: DiagnosticsPersisted, ownerHash: String): DiagnosticsPersisted =
    if (old.ownerHash == ownerHash) {
        old
    } else {
        DiagnosticsPersisted(
            enabled = false,
            ownerHash = ownerHash,
            consentVersion = old.consentVersion,
        )
    }

internal expect fun diagnosticsReadPersisted(): String?
internal expect fun diagnosticsWritePersisted(raw: String)
internal expect fun diagnosticsPlatform(): String
internal expect fun diagnosticsOsVersion(): String
internal expect fun diagnosticsAppendPlatformLog(line: String)
internal expect fun diagnosticsLogFilePath(): String
internal expect fun diagnosticsWipePlatformLog()
internal expect fun diagnosticsInstallUncaughtHook(onCrash: (Throwable) -> Unit)

/**
 * Privacy-first client diagnostics: bounded scrubbed ring buffer, persisted fatal crash records
 * flushed once signed in & online, consent toggle, and local rolling log/copy support.
 * Never record card titles, descriptions, checklist/tag text, emails, JWTs, or request bodies.
 */
object ClientDiagnostics {
    private val lock = StateLock()
    private var loaded = false
    private var appVersion = "0.1.0"
    private var persisted = DiagnosticsPersisted()
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private var hookInstalled = false

    val coroutineExceptionHandler: CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            recordThrowable("coroutine", throwable, severity = "error")
        }

    fun init(version: String? = null) = lock.withLock {
        if (!version.isNullOrBlank()) appVersion = version
        ensureLoadedLocked()
        _enabled.value = persisted.enabled
    }

    fun isEnabled(): Boolean = _enabled.value

    fun setEnabled(value: Boolean) = lock.withLock {
        ensureLoadedLocked()
        persisted = if (value) {
            persisted.copy(enabled = true)
        } else {
            persisted.copy(enabled = false, pending = emptyList())
        }
        _enabled.value = value
        saveLocked()
    }

    /** Binds diagnostics state to the signed-in account, clearing data owned by a different/pre-auth session. */
    fun bindUser(userId: String) = lock.withLock {
        ensureLoadedLocked()
        val ref = accountOwnerRef(userId)
        if (persisted.ownerHash == ref) return@withLock
        persisted = bindDiagnosticsOwner(persisted, ref)
        _enabled.value = persisted.enabled
        saveLocked()
        try {
            diagnosticsWipePlatformLog()
        } catch (_: Throwable) {
        }
    }

    /** Clears account-scoped pending uploads/logs and the local rolling log on sign-out/account switch. */
    fun clearAccountData() = lock.withLock {
        ensureLoadedLocked()
        persisted = DiagnosticsPersisted(enabled = false, ownerHash = null, consentVersion = persisted.consentVersion)
        _enabled.value = false
        saveLocked()
        try {
            diagnosticsWipePlatformLog()
        } catch (_: Throwable) {
        }
    }

    fun installUncaughtHandlers() = lock.withLock {
        if (hookInstalled) return@withLock
        hookInstalled = true
        diagnosticsInstallUncaughtHook { throwable ->
            recordCrash(throwable)
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        var needsSave = false
        persisted = try {
            val raw = diagnosticsReadPersisted()
            if (raw.isNullOrBlank()) {
                needsSave = true
                DiagnosticsPersisted(consentVersion = DIAGNOSTICS_CONSENT_VERSION)
            } else {
                val decoded = VaboThamJson.decodeFromString<DiagnosticsPersisted>(raw)
                val migrated = migrateDiagnosticsConsent(decoded)
                if (migrated != decoded) needsSave = true
                migrated
            }
        } catch (_: Throwable) {
            needsSave = true
            DiagnosticsPersisted(consentVersion = DIAGNOSTICS_CONSENT_VERSION)
        }
        _enabled.value = persisted.enabled
        if (needsSave) saveLocked()
    }

    private fun saveLocked() {
        try {
            diagnosticsWritePersisted(VaboThamJson.encodeToString(persisted))
        } catch (_: Throwable) {
        }
    }

    fun record(
        severity: String,
        tag: String,
        errorCode: String = "",
        message: String = "",
        stackTop: String = "",
        requestId: String = "",
    ) = lock.withLock {
        ensureLoadedLocked()
        recordLocked(severity, tag, errorCode, message, stackTop, requestId)
    }

    fun recordThrowable(tag: String, throwable: Throwable, severity: String = "error") {
        val code = throwable::class.simpleName?.take(64) ?: "Throwable"
        val message = throwable.message ?: code
        val stack = try {
            throwable.stackTraceToString()
        } catch (_: Throwable) {
            message
        }
        record(
            severity = severity,
            tag = tag,
            errorCode = code,
            message = message,
            stackTop = stack,
        )
    }

    private fun recordCrash(throwable: Throwable) = lock.withLock {
        ensureLoadedLocked()
        val code = throwable::class.simpleName?.take(64) ?: "Fatal"
        val message = throwable.message ?: code
        val stack = try { throwable.stackTraceToString() } catch (_: Throwable) { message }
        recordLocked("fatal", "uncaught", code, message, stack, "")
    }

    private fun recordLocked(
        severityRaw: String,
        tagRaw: String,
        codeRaw: String,
        messageRaw: String,
        stackRaw: String,
        requestIdRaw: String,
    ) {
        val severity = when (severityRaw.lowercase()) {
            "warn", "warning" -> "warn"
            "fatal" -> "fatal"
            else -> "error"
        }
        val tag = sanitizeToken(tagRaw, 64).ifEmpty { "general" }
        val errorCode = sanitizeToken(codeRaw, 64)
        val cleanMessage = scrubText(messageRaw, 500)
        val cleanStack = scrubText(stackRaw, 1500)
        val requestId = sanitizeToken(requestIdRaw, 64)
        val occurred = UtcTime.nowUtcIso()
        val platform = diagnosticsPlatform()
        val os = sanitizePlain(diagnosticsOsVersion(), 64)
        val entry = DiagnosticLogEntry(
            occurredAtUtc = occurred,
            severity = severity,
            tag = tag,
            errorCode = errorCode,
            message = cleanMessage,
        )
        val logs = (persisted.logs + entry).takeLast(200)
        var pending = persisted.pending
        if (persisted.enabled) {
            val event = TelemetryErrorEvent(
                platform = platform,
                appVersion = sanitizeToken(appVersion, 32).ifEmpty { "unknown" },
                osVersion = os,
                severity = severity,
                errorCode = errorCode,
                tag = tag,
                message = cleanMessage,
                stackTop = cleanStack,
                requestId = requestId,
                fingerprint = fingerprint(platform, tag, errorCode, cleanStack.ifEmpty { cleanMessage }),
                occurredAtUtc = occurred,
            )
            pending = (pending + event).takeLast(100)
        }
        persisted = persisted.copy(logs = logs, pending = pending)
        saveLocked()
        try {
            diagnosticsAppendPlatformLog(
                "$occurred [$severity] $tag${if (errorCode.isNotEmpty()) " ($errorCode)" else ""}: $cleanMessage",
            )
        } catch (_: Throwable) {
        }
    }

    fun pendingForUpload(max: Int = 10): List<TelemetryErrorEvent> = lock.withLock {
        ensureLoadedLocked()
        if (!persisted.enabled) emptyList() else persisted.pending.take(max.coerceIn(1, 10))
    }

    fun pendingCount(): Int = lock.withLock {
        ensureLoadedLocked()
        persisted.pending.size
    }

    fun acknowledge(events: List<TelemetryErrorEvent>) = lock.withLock {
        ensureLoadedLocked()
        if (events.isEmpty()) return@withLock
        val remaining = persisted.pending.toMutableList()
        for (event in events) remaining.remove(event)
        persisted = persisted.copy(pending = remaining)
        saveLocked()
    }

    fun logFilePath(): String = diagnosticsLogFilePath()

    fun exportDiagnosticsText(): String = lock.withLock {
        ensureLoadedLocked()
        val tail = persisted.logs.takeLast(50).joinToString("\n") {
            "${it.occurredAtUtc} [${it.severity}] ${it.tag}${if (it.errorCode.isNotEmpty()) " (${it.errorCode})" else ""}: ${it.message}"
        }
        buildString {
            appendLine("VaboTham diagnostics")
            appendLine("platform: ${diagnosticsPlatform()}")
            appendLine("app_version: ${sanitizeToken(appVersion, 32)}")
            appendLine("os: ${sanitizePlain(diagnosticsOsVersion(), 64)}")
            appendLine("telemetry_enabled: ${persisted.enabled}")
            appendLine("pending_events: ${persisted.pending.size}")
            appendLine("local_log: ${diagnosticsLogFilePath()}")
            appendLine("--- recent scrubbed events ---")
            append(tail)
        }
    }

    fun scrubbedSummary(): String = lock.withLock {
        ensureLoadedLocked()
        val tail = persisted.logs.takeLast(20).joinToString("\n") {
            "${it.occurredAtUtc} [${it.severity}] ${it.tag}${if (it.errorCode.isNotEmpty()) " (${it.errorCode})" else ""}: ${it.message}"
        }
        buildString {
            appendLine("platform=${diagnosticsPlatform()} app_version=${sanitizeToken(appVersion, 32)}")
            appendLine("os=${sanitizePlain(diagnosticsOsVersion(), 64)}")
            append(tail)
        }.let { Validation.utf8Truncate(it, 4000) }
    }

    private fun sanitizeToken(raw: String, maxBytes: Int): String {
        val filtered = raw.trim().filter { it.isLetterOrDigit() || it in "._:-" }.take(maxBytes)
        return Validation.utf8Truncate(filtered, maxBytes)
    }

    private fun sanitizePlain(raw: String, maxBytes: Int): String =
        Validation.utf8Truncate(raw.replace(Regex("[\\r\\n\\t]"), " ").trim(), maxBytes)

    private fun scrubText(raw: String, maxBytes: Int): String {
        if (raw.isBlank()) return ""
        var out = raw
        out = Regex("""\beyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]*""").replace(out, "[jwt]")
        out = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""").replace(out, "Bearer [redacted]")
        out = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""").replace(out, "[email]")
        out = Regex("""\b(?:sk|pk)_(?:live|test)_[A-Za-z0-9_-]+""").replace(out, "[key]")
        out = Regex("""https?://[^\s"'<>]+""").replace(out, "[url]")
        out = Regex("""[\u0000-\u0008\u000B\u000C\u000E-\u001F]""").replace(out, " ")
        return Validation.utf8Truncate(out.trim(), maxBytes)
    }

    private fun fingerprint(platform: String, tag: String, code: String, detail: String): String {
        val input = "$platform|$tag|$code|${detail.lineSequence().take(3).joinToString("|")}"
        var hash = 1469598103934665603uL
        for (b in input.encodeToByteArray()) {
            hash = hash xor b.toUByte().toULong()
            hash *= 1099511628211uL
        }
        return hash.toString(16).padStart(16, '0')
    }
}
