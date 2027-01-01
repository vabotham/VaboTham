package com.vabotham.shared.platform

import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WindowsRegistryTest {
    private fun runCommand(args: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        process.outputStream.close()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            "timed out running ${args.joinToString(" ")}"
        }
        return process.exitValue() to output
    }

    @Test
    fun deletesTemporaryCurrentUserKeyTreeOnWindows() {
        if (DesktopOs.detect() != DesktopOs.Windows) return
        val unique = "VaboThamTest-${UUID.randomUUID()}"
        val subKey = "Software\\$unique"
        val fullKey = "HKCU\\$subKey"
        try {
            val add = runCommand(
                listOf(
                    "reg.exe",
                    "add",
                    "$fullKey\\Child",
                    "/v",
                    "Probe",
                    "/d",
                    "ok",
                    "/f",
                ),
            )
            assertEquals(0, add.first, "failed to create temporary HKCU test key: ${add.second}")

            assertTrue(WindowsRegistry.deleteCurrentUserKeyTree(subKey), "RegDeleteTreeW should delete the temporary key tree")

            val query = runCommand(listOf("reg.exe", "query", fullKey))
            assertTrue(query.first != 0, "temporary HKCU key should be removed: ${query.second}")
            assertTrue(WindowsRegistry.deleteCurrentUserKeyTree(subKey), "deleting an absent key should be idempotent")
        } finally {
            runCommand(listOf("reg.exe", "delete", fullKey, "/f"))
        }
    }
}
