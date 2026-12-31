package com.vabotham.shared.diagnostics

import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.DesktopPaths
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.time.Instant

private fun setPosixOwnerOnly(path: java.nio.file.Path, dir: Boolean) {
    try {
        Files.setPosixFilePermissions(
            path,
            if (dir) {
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                )
            } else {
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
            },
        )
    } catch (_: Exception) {
    }
}

private fun writeOwnerOnly(file: java.io.File, text: String) {
    var tmp: java.nio.file.Path? = null
    try {
        val parent = file.parentFile ?: return
        parent.mkdirs()
        if (DesktopOs.detect() == DesktopOs.Linux) setPosixOwnerOnly(parent.toPath(), dir = true)
        tmp = Files.createTempFile(parent.toPath(), "${file.name}.", ".tmp")
        Files.write(tmp, text.toByteArray(Charsets.UTF_8))
        if (DesktopOs.detect() == DesktopOs.Linux) setPosixOwnerOnly(tmp, dir = false)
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
        val f = DesktopPaths().diagnosticsStateFile
        if (f.isFile) f.readText(Charsets.UTF_8) else null
    } catch (_: Exception) {
        null
    }
}

internal actual fun diagnosticsWritePersisted(raw: String) {
    writeOwnerOnly(DesktopPaths().diagnosticsStateFile, raw)
}

internal actual fun diagnosticsPlatform(): String =
    if (DesktopOs.detect() == DesktopOs.Windows) "windows_desktop" else "linux_desktop"

internal actual fun diagnosticsOsVersion(): String =
    "${System.getProperty("os.name", "Linux")} ${System.getProperty("os.version", "")}".trim()

internal actual fun diagnosticsAppendPlatformLog(line: String) {
    try {
        val paths = DesktopPaths()
        val file = paths.logFile
        val parent = file.parentFile
        if (parent != null) {
            parent.mkdirs()
            if (paths.os == DesktopOs.Linux) setPosixOwnerOnly(parent.toPath(), dir = true)
        }
        if (file.isFile && file.length() > 512L * 1024L) {
            val tail = file.readText(Charsets.UTF_8).takeLast(200_000)
            val tmp = java.io.File(file.parentFile, "app.log.tmp")
            tmp.writeText(tail, Charsets.UTF_8)
            if (paths.os == DesktopOs.Linux) setPosixOwnerOnly(tmp.toPath(), dir = false)
            file.delete()
            if (!tmp.renameTo(file)) tmp.delete()
        }
        file.appendText("${Instant.now()} $line\n", Charsets.UTF_8)
        if (paths.os == DesktopOs.Linux) setPosixOwnerOnly(file.toPath(), dir = false)
    } catch (_: Exception) {
    }
}

internal actual fun diagnosticsLogFilePath(): String = DesktopPaths().logFile.absolutePath

internal actual fun diagnosticsWipePlatformLog() {
    try {
        val file = DesktopPaths().logFile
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
