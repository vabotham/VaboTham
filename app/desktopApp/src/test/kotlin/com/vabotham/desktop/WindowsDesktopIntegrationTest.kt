package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.UriRegistrationResult
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsDesktopIntegrationTest {
    private fun fakeRunner(
        existingCommand: String? = null,
        failOn: (List<String>) -> Boolean = { false },
        commands: MutableList<List<String>> = mutableListOf(),
    ): (List<String>) -> WindowsDesktopIntegration.CommandResult {
        var stored = existingCommand
        return { args ->
            commands += args
            if (failOn(args)) {
                WindowsDesktopIntegration.CommandResult(1, "")
            } else if (args.take(2) == listOf("reg.exe", "query")) {
                if (stored == null) {
                    WindowsDesktopIntegration.CommandResult(1, "")
                } else {
                    WindowsDesktopIntegration.CommandResult(0, "    (Default)    REG_SZ    $stored\n")
                }
            } else {
                if (args.firstOrNull() == "reg.exe" && args.getOrNull(1) == "import" && args.size >= 3) {
                    val content = java.io.File(args[2]).readText(Charsets.UTF_16LE)
                    val rawLine = content.lineSequence().firstOrNull { it.startsWith("@=\"") }
                    if (rawLine == null) {
                        WindowsDesktopIntegration.CommandResult(1, "missing import value")
                    } else {
                        val raw = rawLine.removePrefix("@=\"").dropLast(1)
                        val value = buildString {
                            var i = 0
                            while (i < raw.length) {
                                if (raw[i] == '\\' && i + 1 < raw.length) {
                                    append(raw[i + 1])
                                    i += 2
                                } else {
                                    append(raw[i])
                                    i++
                                }
                            }
                        }
                        stored = value
                        WindowsDesktopIntegration.CommandResult(0, "")
                    }
                } else {
                    WindowsDesktopIntegration.CommandResult(0, "")
                }
            }
        }
    }

    @Test
    fun skipsDevRunAndNonPackagedExecutables() {
        val dir = Files.createTempDirectory("vabotham-win-uri").toFile()
        try {
            val javaExe = File(dir, "java.exe").apply { writeText("x") }
            val packaged = File(dir, "VaboTham.exe").apply { writeText("x") }
            assertEquals(
                UriRegistrationResult.SkippedDevRun,
                WindowsDesktopIntegration.ensureUriHandlerRegistered(
                    currentCommand = javaExe.absolutePath,
                    commandRunner = fakeRunner(),
                ),
            )
            assertEquals(
                UriRegistrationResult.SkippedDevRun,
                WindowsDesktopIntegration.ensureUriHandlerRegistered(
                    currentCommand = File(dir, "missing/VaboTham.exe").absolutePath,
                    commandRunner = fakeRunner(),
                ),
            )
            assertEquals(packaged.absolutePath, WindowsDesktopIntegration.resolveLauncherPath(packaged.absolutePath))
            assertNull(WindowsDesktopIntegration.resolveLauncherPath(javaExe.absolutePath))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun registersQuotedCommandAndIsIdempotent() {
        val dir = Files.createTempDirectory("vabotham-win-uri-2").toFile()
        try {
            val packaged = File(dir, "VaboTham.exe").apply { writeText("x") }
            val commands = mutableListOf<List<String>>()
            val runner = fakeRunner(commands = commands)
            assertEquals(
                UriRegistrationResult.Registered,
                WindowsDesktopIntegration.ensureUriHandlerRegistered(
                    currentCommand = packaged.absolutePath,
                    commandRunner = runner,
                ),
            )
            val expected = "\"${packaged.absolutePath}\" \"%1\""
            assertEquals(expected, WindowsDesktopIntegration.registryCommand(packaged.absolutePath))
            assertTrue(commands.any { it.contains("URL:vabotham Protocol") })
            assertTrue(commands.any { it.contains("URL Protocol") })
            assertTrue(commands.any { it.take(2) == listOf("reg.exe", "import") })

            val secondCommands = mutableListOf<List<String>>()
            assertEquals(
                UriRegistrationResult.AlreadyRegistered,
                WindowsDesktopIntegration.ensureUriHandlerRegistered(
                    currentCommand = packaged.absolutePath,
                    commandRunner = fakeRunner(existingCommand = expected, commands = secondCommands),
                ),
            )
            assertEquals(1, secondCommands.size)
            assertTrue(secondCommands.single().take(2) == listOf("reg.exe", "query"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun reportsFailureWhenRegWriteFails() {
        val dir = Files.createTempDirectory("vabotham-win-uri-3").toFile()
        try {
            val packaged = File(dir, "VaboTham.exe").apply { writeText("x") }
            val result = WindowsDesktopIntegration.ensureUriHandlerRegistered(
                currentCommand = packaged.absolutePath,
                commandRunner = fakeRunner(failOn = { it.getOrNull(1) == "add" }),
            )
            assertEquals(UriRegistrationResult.Failed, result)
            assertNull(WindowsDesktopIntegration.registryCommand("C:\\bad\"path\\VaboTham.exe"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun realHkcuRegistrationReadbackOnWindows() {
        if (DesktopOs.detect() != DesktopOs.Windows) return
        if (System.getenv("VABOTHAM_WINDOWS_REAL_REGISTRY_TEST") != "1") return
        val dir = Files.createTempDirectory("vabotham-win-uri-real").toFile()
        val commands = mutableListOf<String>()
        val realRunner: (List<String>) -> WindowsDesktopIntegration.CommandResult = { args ->
            val process = ProcessBuilder(args).redirectErrorStream(true).start()
            process.outputStream.close()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exit = process.waitFor()
            commands += "exit=$exit args=$args output=${output.trim()}"
            WindowsDesktopIntegration.CommandResult(exit, output)
        }
        try {
            val packaged = File(dir, "VaboTham.exe").apply { writeText("x") }
            val result = WindowsDesktopIntegration.ensureUriHandlerRegistered(
                currentCommand = packaged.absolutePath,
                commandRunner = realRunner,
            )
            assertTrue(
                result == UriRegistrationResult.Registered || result == UriRegistrationResult.AlreadyRegistered,
                "unexpected result: $result commands=$commands",
            )
            val query = WindowsDesktopIntegration.ensureUriHandlerRegistered(
                currentCommand = packaged.absolutePath,
                commandRunner = realRunner,
            )
            assertEquals(UriRegistrationResult.AlreadyRegistered, query, "commands=$commands")
        } finally {
            val process = ProcessBuilder("reg.exe", "delete", "HKCU\\Software\\Classes\\vabotham", "/f")
                .redirectErrorStream(true)
                .start()
            process.waitFor()
            dir.deleteRecursively()
        }
    }
}
