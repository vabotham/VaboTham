package com.vabotham.shared.diagnostics

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.time.Instant

private fun desktopBaseDir(env: Map<String, String> = System.getenv()): File {
    val base = env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() }
        ?: (env["HOME"]?.let { "$it/.cache" } ?: System.getProperty("java.io.tmpdir"))
    return File(base, "vabotham")
}

private fun stateFile(): File = File(desktopBaseDir(), "diagnostics/state.json")
private fun logFile(): File = File(desktopBaseDir(), "logs/app.log")

private fun writeOwnerOnly(file: File, text: String) {
    var tmp: java.nio.file.Path? = null
    try {
        val parent = file.parentFile ?: return
        parent.mkdirs()
        try {
            Files.setPosixFilePermissions(
                parent.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
            )
        } catch (_: Exception) {
        }
        tmp = Files.createTempFile(parent.toPath(), "${file.name}.", ".tmp")
        Files.write(tmp, text.toByteArray(Charsets.UTF_8))
        try {
            Files.setPosixFilePermissions(
                tmp,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        } catch (_: Exception) {
        }
        try {
            Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (_: Exception) {
        try { tmp?.let { Files.deleteIfExists(it) } } catch (_: Exception) {
        }
    }
}

internal actual fun diagnosticsReadPersisted(): String? {
    return try {
        val f = stateFile()
        if (f.isFile) f.readText(Charsets.UTF_8) else null
    } catch (_: Exception) {
        null
    }
}

internal actual fun diagnosticsWritePersisted(raw: String) {
    writeOwnerOnly(stateFile(), raw)
}

internal actual fun diagnosticsPlatform(): String = "linux_desktop"

internal actual fun diagnosticsOsVersion(): String =
    "${System.getProperty("os.name", "Linux")} ${System.getProperty("os.version", "")}".trim()

internal actual fun diagnosticsAppendPlatformLog(line: String) {
    try {
        val file = logFile()
        val parent = file.parentFile
        if (parent != null) {
            parent.mkdirs()
            try {
                Files.setPosixFilePermissions(
                    parent.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                )
            } catch (_: Exception) {
            }
        }
        if (file.isFile && file.length() > 512L * 1024L) {
            val tail = file.readText(Charsets.UTF_8).takeLast(200_000)
            val tmp = File(file.parentFile, "app.log.tmp")
            tmp.writeText(tail, Charsets.UTF_8)
            try {
                Files.setPosixFilePermissions(
                    tmp.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
            } catch (_: Exception) {
            }
            file.delete()
            if (!tmp.renameTo(file)) tmp.delete()
        }
        file.appendText("${Instant.now()} $line\n", Charsets.UTF_8)
        try {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        } catch (_: Exception) {
        }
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
            System.err.println("Uncaught exception in ${thread.name}: ${throwable.javaClass.name}")
        }
    }
}
