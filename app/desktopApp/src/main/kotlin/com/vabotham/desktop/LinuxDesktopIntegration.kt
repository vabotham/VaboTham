package com.vabotham.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Ensures portable Linux runs (AppImage or extracted `.tar.gz`) register a valid
 * `vabotham://auth/callback` handler under XDG user directories without overwriting
 * system `.deb`/`.rpm`/Arch installations.
 */
internal object LinuxDesktopIntegration {
    private const val DESKTOP_FILE_NAME = "vabotham.desktop"
    private const val ICON_FILE_NAME = "vabotham.svg"
    private const val SCHEME_MIME = "x-scheme-handler/vabotham"

    private val defaultSystemApplicationDirs: List<File> = listOf(
        File("/usr/share/applications"),
        File("/usr/local/share/applications"),
    )

    fun ensureUriHandlerRegisteredAsync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            try {
                ensureUriHandlerRegistered()
            } catch (_: Exception) {
            }
        }
    }

    internal fun ensureUriHandlerRegistered(
        env: Map<String, String> = System.getenv(),
        currentCommand: String? = ProcessHandle.current().info().command().orElse(null),
        systemApplicationDirs: List<File> = defaultSystemApplicationDirs,
        commandRunner: (List<String>) -> Unit = ::runCommandBestEffort,
    ): Boolean {
        val launcherPath = resolveLauncherPath(
            appImageEnv = env["APPIMAGE"],
            currentCommand = currentCommand,
        ) ?: return false

        if (isSystemHandlerInstalled(systemApplicationDirs)) {
            return false
        }

        val xdgDataHome = env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }
            ?: (env["HOME"]?.takeIf { it.isNotBlank() }?.let { "$it/.local/share" } ?: return false)
        val applicationsDir = File(xdgDataHome, "applications").apply { mkdirs() }
        val iconsDir = File(xdgDataHome, "icons/hicolor/scalable/apps").apply { mkdirs() }

        val iconFile = File(iconsDir, ICON_FILE_NAME)
        if (!iconFile.isFile) {
            javaClass.classLoader?.getResourceAsStream(ICON_FILE_NAME)?.use { input ->
                iconFile.outputStream().use { output -> input.copyTo(output) }
            }
        }

        val desktopFile = File(applicationsDir, DESKTOP_FILE_NAME)
        val expectedContent = desktopEntryContent(launcherPath)
        val existingContent = if (desktopFile.isFile) desktopFile.readText() else null
        if (existingContent != expectedContent) {
            desktopFile.writeText(expectedContent)
        }

        commandRunner(listOf("xdg-mime", "default", DESKTOP_FILE_NAME, SCHEME_MIME))
        commandRunner(listOf("update-desktop-database", applicationsDir.absolutePath))
        return true
    }

    internal fun resolveLauncherPath(
        appImageEnv: String?,
        currentCommand: String?,
        fileChecker: (File) -> Boolean = { it.isFile && it.canExecute() },
    ): String? {
        val appImage = appImageEnv?.trim()?.takeIf { it.isNotEmpty() && !it.contains('\n') && !it.contains('\r') }
        if (appImage != null) {
            val file = File(appImage)
            if (fileChecker(file)) return file.absolutePath
        }
        val cmd = currentCommand?.trim()?.takeIf { it.isNotEmpty() && !it.contains('\n') && !it.contains('\r') } ?: return null
        val cmdFile = File(cmd)
        val name = cmdFile.name
        if (name.equals("VaboTham", ignoreCase = true) && fileChecker(cmdFile)) {
            return cmdFile.absolutePath
        }
        return null
    }

    internal fun isSystemHandlerInstalled(systemApplicationDirs: List<File>): Boolean =
        systemApplicationDirs.any { dir ->
            val desktopFile = File(dir, DESKTOP_FILE_NAME)
            if (!desktopFile.isFile) return@any false
            val text = try {
                desktopFile.readText()
            } catch (_: Exception) {
                ""
            }
            text.lineSequence().any { line ->
                val trimmed = line.trim()
                trimmed.startsWith("MimeType=") && trimmed.contains(SCHEME_MIME)
            }
        }

    internal fun desktopEntryContent(execPath: String): String {
        val cleanPath = execPath.trim()
        require(cleanPath.isNotEmpty() && !cleanPath.contains('\n') && !cleanPath.contains('\r')) {
            "Invalid desktop entry Exec path"
        }
        val quoted = "\"" + cleanPath
            .replace("%", "%%")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("$", "\\$")
            .replace("`", "\\`") + "\""
        return """
            |[Desktop Entry]
            |Type=Application
            |Name=VaboTham
            |Comment=Simple boards, repeating reminders, and focus timer
            |Exec=$quoted %u
            |Icon=vabotham
            |Terminal=false
            |Categories=Office;ProjectManagement;
            |MimeType=$SCHEME_MIME;
            |StartupWMClass=com-vabotham-desktop-MainKt
            |""".trimMargin()
    }

    private fun runCommandBestEffort(args: List<String>) {
        try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            process.outputStream.close()
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
        } catch (_: Exception) {
        }
    }
}
