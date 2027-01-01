package com.vabotham.desktop

import com.vabotham.shared.platform.UriRegistrationResult
import com.vabotham.shared.platform.WindowsRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Registers the per-user `vabotham://` protocol handler under HKCU via reg.exe.
 * Never requires administrator rights and never registers a development `java.exe` launcher.
 */
internal object WindowsDesktopIntegration {
    private const val ROOT_KEY = "HKCU\\Software\\Classes\\vabotham"
    private const val COMMAND_KEY = "$ROOT_KEY\\shell\\open\\command"
    private const val IMPORT_COMMAND_KEY = "HKEY_CURRENT_USER\\Software\\Classes\\vabotham\\shell\\open\\command"

    data class CommandResult(val exitCode: Int, val output: String)

    fun ensureUriHandlerRegisteredAsync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            try {
                when (ensureUriHandlerRegistered()) {
                    UriRegistrationResult.SkippedDevRun -> System.err.println(
                        "VaboTham dev run: vabotham:// URI handler was not registered; " +
                            "register the launcher manually before testing browser sign-in.",
                    )
                    UriRegistrationResult.Failed -> System.err.println(
                        "VaboTham could not register the vabotham:// URI handler; browser sign-in will be blocked until it is registered.",
                    )
                    UriRegistrationResult.Registered, UriRegistrationResult.AlreadyRegistered -> Unit
                }
            } catch (_: Exception) {
            }
        }
    }

    internal fun ensureUriHandlerRegistered(
        env: Map<String, String> = System.getenv(),
        currentCommand: String? = ProcessHandle.current().info().command().orElse(null),
        fileChecker: (File) -> Boolean = { it.isFile },
        commandRunner: (List<String>) -> CommandResult = ::runCommand,
    ): UriRegistrationResult {
        return try {
            val launcherPath = resolveLauncherPath(currentCommand, fileChecker) ?: return UriRegistrationResult.SkippedDevRun
            val command = registryCommand(launcherPath) ?: return UriRegistrationResult.Failed

            val existing = commandRunner(listOf("reg.exe", "query", COMMAND_KEY, "/ve"))
            if (existing.exitCode == 0 && parseRegString(existing.output)?.trim() == command) {
                return UriRegistrationResult.AlreadyRegistered
            }

            val rootDefault = commandRunner(listOf("reg.exe", "add", ROOT_KEY, "/ve", "/d", "URL:vabotham Protocol", "/f"))
            if (rootDefault.exitCode != 0) return UriRegistrationResult.Failed
            val urlProtocol = commandRunner(listOf("reg.exe", "add", ROOT_KEY, "/v", "URL Protocol", "/f"))
            if (urlProtocol.exitCode != 0) return UriRegistrationResult.Failed
            // Use a locale-independent registry import for the quoted command value: Java's
            // Windows command-line quoting treats arguments starting/ending with quotes as
            // pre-quoted, and reg.exe error text is localized.
            if (!importRegistryCommand(command, commandRunner)) {
                return UriRegistrationResult.Failed
            }
            UriRegistrationResult.Registered
        } catch (_: Exception) {
            UriRegistrationResult.Failed
        }
    }

    internal fun resolveLauncherPath(
        currentCommand: String?,
        fileChecker: (File) -> Boolean = { it.isFile },
    ): String? {
        val cmd = currentCommand?.trim()
            ?.takeIf { it.isNotEmpty() && !it.contains('\n') && !it.contains('\r') }
            ?: return null
        val file = File(cmd)
        if (!file.name.equals("VaboTham.exe", ignoreCase = true)) return null
        if (!fileChecker(file)) return null
        return file.absolutePath
    }

    internal fun registryCommand(launcherPath: String): String? {
        val clean = launcherPath.trim()
        if (clean.isEmpty() || clean.any { it == '"' || it == '\n' || it == '\r' || it.code < 0x20 }) return null
        return "\"$clean\" \"%1\""
    }

    internal fun parseRegString(output: String): String? {
        output.lineSequence().forEach { line ->
            val idx = line.indexOf("REG_SZ", ignoreCase = true)
            if (idx >= 0) return line.substring(idx + "REG_SZ".length).trim()
        }
        return null
    }

    internal fun removeUriHandlerRegistration(
        commandRunner: ((List<String>) -> CommandResult)? = null,
    ): Boolean {
        if (commandRunner == null) {
            return WindowsRegistry.deleteCurrentUserKeyTree("Software\\Classes\\vabotham")
        }
        val query = commandRunner(listOf("reg.exe", "query", ROOT_KEY))
        if (query.exitCode != 0) return query.exitCode == 1
        return commandRunner(listOf("reg.exe", "delete", ROOT_KEY, "/f")).exitCode == 0
    }

    private fun importRegistryCommand(
        command: String,
        commandRunner: (List<String>) -> CommandResult,
    ): Boolean {
        var temp: File? = null
        return try {
            temp = Files.createTempFile("vabotham-uri-", ".reg").toFile()
            val escaped = command.replace("\\", "\\\\").replace("\"", "\\\"")
            val content = "\uFEFFWindows Registry Editor Version 5.00\r\n\r\n[$IMPORT_COMMAND_KEY]\r\n@=\"$escaped\"\r\n"
            temp.writeText(content, Charsets.UTF_16LE)
            commandRunner(listOf("reg.exe", "import", temp.absolutePath)).exitCode == 0
        } catch (_: Exception) {
            false
        } finally {
            try { temp?.delete() } catch (_: Exception) {}
        }
    }

    private fun runCommand(args: List<String>): CommandResult {
        return try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            process.outputStream.close()
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
                CommandResult(-1, "")
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }
                CommandResult(process.exitValue(), output)
            }
        } catch (_: Exception) {
            CommandResult(-1, "")
        }
    }
}
