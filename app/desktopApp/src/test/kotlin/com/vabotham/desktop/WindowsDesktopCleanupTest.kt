package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.DesktopPaths
import com.vabotham.shared.platform.SecretReadResult
import com.vabotham.shared.platform.SecretStore
import com.vabotham.shared.platform.SingleInstance
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsDesktopCleanupTest {
    private fun fakeStore(failClear: Boolean = false): Pair<SecretStore, MutableList<String>> {
        val cleared = mutableListOf<String>()
        val store = object : SecretStore {
            override fun isAvailable(): Boolean = true
            override fun store(key: String, value: String): Boolean = true
            override fun read(key: String): SecretReadResult = SecretReadResult.Missing
            override fun clear(key: String): Boolean {
                cleared += key
                return !failClear
            }
        }
        return store to cleared
    }

    @Test
    fun removesCredentialsUserDataAndProtocolRegistration() {
        val root = Files.createTempDirectory("vabotham-win-cleanup").toFile()
        val env = mapOf(
            "APPDATA" to File(root, "Roaming").apply { mkdirs() }.absolutePath,
            "LOCALAPPDATA" to File(root, "Local").apply { mkdirs() }.absolutePath,
        )
        val paths = DesktopPaths(DesktopOs.Windows, env)
        paths.configDir.mkdirs()
        File(paths.configDir, "prefs.properties").writeText("theme_mode=dark")
        paths.cacheRootDir.mkdirs()
        File(paths.cacheRootDir, "logs").apply { mkdirs() }
        File(paths.cacheRootDir, "logs/app.log").writeText("log")
        val (store, cleared) = fakeStore()
        val commands = mutableListOf<List<String>>()
        val runner: (List<String>) -> WindowsDesktopIntegration.CommandResult = { args ->
            commands += args
            WindowsDesktopIntegration.CommandResult(0, "")
        }
        try {
            assertTrue(WindowsDesktopCleanup.cleanup(env=env, userHome=root.absolutePath, secretStore=store, commandRunner=runner))
            assertTrue(cleared.containsAll(listOf("access_token", "refresh_token", "user_email")))
            assertFalse(paths.configDir.exists())
            assertFalse(paths.cacheRootDir.exists())
            assertTrue(commands.any { it.take(2) == listOf("reg.exe", "query") })
            assertTrue(commands.any { it.take(2) == listOf("reg.exe", "delete") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cleanupPreservesInstalledProgramFilesAndRemovesLegacyDataEntries() {
        val root = Files.createTempDirectory("vabotham-win-cleanup-install").toFile()
        val localAppData = File(root, "Local").apply { mkdirs() }
        val env = mapOf(
            "APPDATA" to File(root, "Roaming").apply { mkdirs() }.absolutePath,
            "LOCALAPPDATA" to localAppData.absolutePath,
        )
        val paths = DesktopPaths(DesktopOs.Windows, env)
        val installDir = paths.legacyWindowsDataDir!!
        installDir.mkdirs()
        val launcher = File(installDir, "VaboTham.exe").apply { writeText("launcher") }
        File(installDir, "app").apply { mkdirs() }
        File(installDir, "app/app.jar").writeText("jar")
        File(installDir, "runtime/bin").apply { mkdirs() }
        File(installDir, "runtime/bin/java.exe").writeText("runtime")
        // Legacy data entries that older builds stored beside the installed program files.
        File(installDir, "cache").apply { mkdirs() }
        File(installDir, "cache/snapshot.json").writeText("{}")
        File(installDir, "logs").apply { mkdirs() }
        File(installDir, "logs/app.log").writeText("old log")
        File(installDir, "diagnostics").apply { mkdirs() }
        File(installDir, "diagnostics/state.json").writeText("{}")
        File(installDir, "pkce-pending.properties").writeText("state=old")
        File(installDir, "single-instance.state").writeText("port=1")
        File(installDir, "single-instance.lock").writeText("")
        paths.cacheRootDir.mkdirs()
        File(paths.cacheRootDir, "diagnostics").apply { mkdirs() }
        File(paths.cacheRootDir, "diagnostics/state.json").writeText("{}")
        val (store, _) = fakeStore()
        val runner: (List<String>) -> WindowsDesktopIntegration.CommandResult = {
            WindowsDesktopIntegration.CommandResult(0, "")
        }
        try {
            assertTrue(
                WindowsDesktopCleanup.cleanup(
                    env = env,
                    userHome = root.absolutePath,
                    secretStore = store,
                    commandRunner = runner,
                    preserveLockFile = true,
                ),
            )
            assertFalse(File(paths.cacheRootDir, "diagnostics").exists())
            for (legacy in listOf(
                "cache",
                "logs",
                "diagnostics",
                "pkce-pending.properties",
                "single-instance.state",
                "single-instance.lock",
            )) {
                assertFalse(File(installDir, legacy).exists(), "legacy data entry $legacy should be removed")
            }
            assertTrue(launcher.isFile, "cleanup must never delete installed program files")
            assertTrue(File(installDir, "app/app.jar").isFile, "cleanup must never delete installed app resources")
            assertTrue(
                File(installDir, "runtime/bin/java.exe").isFile,
                "cleanup must never delete installed runtime files",
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun returnsFalseWhenCredentialOrRegistryCleanupFails() {
        val root = Files.createTempDirectory("vabotham-win-cleanup-fail").toFile()
        val env = mapOf(
            "APPDATA" to File(root, "Roaming").apply { mkdirs() }.absolutePath,
            "LOCALAPPDATA" to File(root, "Local").apply { mkdirs() }.absolutePath,
        )
        val (failingStore, _) = fakeStore(failClear = true)
        val successRunner: (List<String>) -> WindowsDesktopIntegration.CommandResult = {
            WindowsDesktopIntegration.CommandResult(0, "")
        }
        val failingDeleteRunner: (List<String>) -> WindowsDesktopIntegration.CommandResult = { args ->
            WindowsDesktopIntegration.CommandResult(if (args.getOrNull(1) == "delete") 1 else 0, "")
        }
        try {
            assertFalse(
                WindowsDesktopCleanup.cleanup(env=env, userHome=root.absolutePath, secretStore=failingStore, commandRunner=successRunner),
            )
            val (goodStore, _) = fakeStore()
            assertFalse(
                WindowsDesktopCleanup.cleanup(env=env, userHome=root.absolutePath, secretStore=goodStore, commandRunner=failingDeleteRunner),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cleanupFailsWhenPreservedCacheDirectoryCannotBeListed() {
        val root = Files.createTempDirectory("vabotham-win-cleanup-unlistable").toFile()
        val env = mapOf(
            "APPDATA" to File(root, "Roaming").apply { mkdirs() }.absolutePath,
            "LOCALAPPDATA" to File(root, "Local").apply { mkdirs() }.absolutePath,
        )
        val paths = DesktopPaths(DesktopOs.Windows, env)
        val (store, _) = fakeStore()
        val runner: (List<String>) -> WindowsDesktopIntegration.CommandResult = {
            WindowsDesktopIntegration.CommandResult(0, "")
        }
        try {
            paths.cacheRootDir.writeText("not a directory")
            assertFalse(
                WindowsDesktopCleanup.cleanup(
                    env = env,
                    userHome = root.absolutePath,
                    secretStore = store,
                    commandRunner = runner,
                    preserveLockFile = true,
                ),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cleanupUnderPrimaryLockLeavesLockFileForNextPrimary() {
        val root = Files.createTempDirectory("vabotham-win-cleanup-lock").toFile()
        val env = mapOf(
            "APPDATA" to File(root, "Roaming").apply { mkdirs() }.absolutePath,
            "LOCALAPPDATA" to File(root, "Local").apply { mkdirs() }.absolutePath,
        )
        val paths = DesktopPaths(DesktopOs.Windows, env)
        val (store, _) = fakeStore()
        val runner: (List<String>) -> WindowsDesktopIntegration.CommandResult = {
            WindowsDesktopIntegration.CommandResult(0, "")
        }
        try {
            val result = SingleInstance(env = env, os = DesktopOs.Windows).withPrimaryLock {
                paths.cacheRootDir.mkdirs()
                File(paths.cacheRootDir, "logs").apply { mkdirs() }
                File(paths.cacheRootDir, "logs/app.log").writeText("log")
                WindowsDesktopCleanup.cleanup(
                    env = env,
                    userHome = root.absolutePath,
                    secretStore = store,
                    commandRunner = runner,
                    preserveLockFile = true,
                )
            }
            assertEquals(true, result)
            assertTrue(paths.singleInstanceLockFile.isFile, "lock file should remain for the next primary")
            assertEquals(
                setOf("single-instance.lock"),
                paths.cacheRootDir.listFiles()?.map { it.name }?.toSet(),
                "cleanup should remove all cache data while retaining only the lock file",
            )
            assertFalse(paths.configDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}