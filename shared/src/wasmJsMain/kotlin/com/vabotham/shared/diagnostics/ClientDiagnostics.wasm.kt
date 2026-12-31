@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.shared.diagnostics

private const val STATE_KEY = "vabotham_diagnostics_state"
private const val LOG_KEY = "vabotham_diagnostics_platform_log"

private var fallbackState: String? = null
private var fallbackLog: String = ""

private fun jsStorageGet(key: String): String? = js("window.localStorage.getItem(key)")

private fun jsStorageSet(key: String, value: String): Unit = js("window.localStorage.setItem(key, value)")

private fun jsStorageRemove(key: String): Unit = js("window.localStorage.removeItem(key)")

private fun jsBrowserSummary(): String = js(
    """(function () {
        var ua = navigator.userAgent || 'Browser';
        var m = ua.match(/(Edg)\/(\d+(?:\.\d+)?)/) || ua.match(/(Firefox)\/(\d+(?:\.\d+)?)/) || ua.match(/(Chrome)\/(\d+(?:\.\d+)?)/) || ua.match(/(Version)\/(\d+(?:\.\d+)?).*Safari\//);
        var name = m ? (m[1] === 'Version' ? 'Safari' : m[1]) : '';
        var os = /Mac OS X/.test(ua) ? 'macOS' : /Windows/.test(ua) ? 'Windows' : /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS' : /Linux/.test(ua) ? 'Linux' : 'Web';
        return m ? (name + ' ' + m[2] + ' (' + os + ')') : os;
    })()"""
)

internal actual fun diagnosticsReadPersisted(): String? {
    return try {
        jsStorageGet(STATE_KEY) ?: fallbackState
    } catch (_: Throwable) {
        fallbackState
    }
}

internal actual fun diagnosticsWritePersisted(raw: String) {
    fallbackState = raw
    try {
        jsStorageSet(STATE_KEY, raw)
    } catch (_: Throwable) {
        // Memory fallback remains available for private/blocked storage contexts.
    }
}

internal actual fun diagnosticsPlatform(): String = "web"

internal actual fun diagnosticsOsVersion(): String = try {
    jsBrowserSummary()
} catch (_: Throwable) {
    "Browser"
}

internal actual fun diagnosticsAppendPlatformLog(line: String) {
    try {
        val prev = jsStorageGet(LOG_KEY).orEmpty()
        val next = (prev + line + "\n").takeLast(64 * 1024)
        jsStorageSet(LOG_KEY, next)
        fallbackLog = next
    } catch (_: Throwable) {
        fallbackLog = (fallbackLog + line + "\n").takeLast(64 * 1024)
    }
}

internal actual fun diagnosticsLogFilePath(): String = "browser-storage:$LOG_KEY"

internal actual fun diagnosticsWipePlatformLog() {
    fallbackLog = ""
    try {
        jsStorageRemove(LOG_KEY)
    } catch (_: Throwable) {
    }
}

private fun jsInstallCrashHook(onCrash: (String) -> Unit): Unit =
    js("window.VaboWeb.installCrashHook(onCrash)")

internal actual fun diagnosticsInstallUncaughtHook(onCrash: (Throwable) -> Unit) {
    try {
        jsInstallCrashHook { message ->
            try {
                onCrash(IllegalStateException(message.take(1500)))
            } catch (_: Throwable) {
            }
        }
    } catch (_: Throwable) {
        // The web bridge is normally loaded before the Wasm module; keep diagnostics safe if absent.
    }
}
