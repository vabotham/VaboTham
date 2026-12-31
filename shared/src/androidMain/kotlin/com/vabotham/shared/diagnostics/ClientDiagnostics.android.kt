package com.vabotham.shared.diagnostics

import android.os.Build
import com.vabotham.shared.data.AndroidWorkspaceCache
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private fun diagnosticsRoot(): File =
    File(AndroidWorkspaceCache.contextOrNull()?.filesDir ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp"), "vabotham_diagnostics")

private fun stateFile(): File = File(diagnosticsRoot(), "state.json")
private fun logFile(): File = File(diagnosticsRoot(), "logs/app.log")

internal actual fun diagnosticsReadPersisted(): String? {
    return try {
        val f = stateFile()
        if (f.isFile) f.readText(Charsets.UTF_8) else null
    } catch (_: Exception) {
        null
    }
}

internal actual fun diagnosticsWritePersisted(raw: String) {
    var tmp: java.nio.file.Path? = null
    try {
        val state = stateFile()
        val parent = state.parentFile ?: return
        parent.mkdirs()
        tmp = Files.createTempFile(parent.toPath(), "state.json.", ".tmp")
        Files.write(tmp, raw.toByteArray(Charsets.UTF_8))
        try {
            Files.move(tmp, state.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, state.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (_: Exception) {
        try { tmp?.let { Files.deleteIfExists(it) } } catch (_: Exception) {
        }
    }
}

internal actual fun diagnosticsPlatform(): String = "android"

internal actual fun diagnosticsOsVersion(): String = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"

internal actual fun diagnosticsAppendPlatformLog(line: String) {
    try {
        val file = logFile()
        file.parentFile?.mkdirs()
        if (file.isFile && file.length() > 256L * 1024L) {
            val tail = file.readText(Charsets.UTF_8).takeLast(100_000)
            val tmp = File(file.parentFile, "app.log.tmp")
            tmp.writeText(tail, Charsets.UTF_8)
            file.delete()
            if (!tmp.renameTo(file)) tmp.delete()
        }
        file.appendText("${System.currentTimeMillis()} $line\n", Charsets.UTF_8)
    } catch (_: Exception) {
    }
}

internal actual fun diagnosticsLogFilePath(): String = logFile().absolutePath

internal actual fun diagnosticsWipePlatformLog() {
    try {
        val file = logFile()
        if (file.exists()) file.delete()
    } catch (_: Exception) {
    }
}

internal actual fun diagnosticsInstallUncaughtHook(onCrash: (Throwable) -> Unit) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        try {
            onCrash(throwable)
        } catch (_: Throwable) {
        }
        if (previous != null) {
            previous.uncaughtException(thread, throwable)
        } else {
            android.util.Log.e("VaboTham", "Uncaught exception", throwable)
        }
    }
}
