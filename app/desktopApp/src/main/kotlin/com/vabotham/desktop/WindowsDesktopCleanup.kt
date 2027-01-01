package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.DesktopPaths
import com.vabotham.shared.platform.SecretStore
import com.vabotham.shared.platform.WindowsCredentialStore
import java.io.File

/**
 * User-data cleanup mode for Windows uninstall/upgrade. Removes Credential Manager entries,
 * %APPDATA% and %LOCALAPPDATA%\VaboThamData user data, legacy data entries left in the
 * %LOCALAPPDATA%\VaboTham install directory by older versions, and the per-user vabotham://
 * protocol registration. When run from the cleanup entry point, the empty
 * %LOCALAPPDATA%\VaboThamData single-instance lock file is retained to avoid an unlink race
 * with a concurrent primary launch.
 */
internal object WindowsDesktopCleanup {
    const val ARG = "--cleanup-user-data"
    private val SECRET_KEYS = listOf("access_token", "refresh_token", "user_email")
    // Older builds stored data directly in the install directory; never delete installed app files.
    private val LEGACY_DATA_ENTRIES = listOf(
        "cache",
        "logs",
        "diagnostics",
        "pkce-pending.properties",
        "single-instance.state",
        "single-instance.lock",
    )

    internal fun cleanup(
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home", ""),
        secretStore: SecretStore = WindowsCredentialStore,
        commandRunner: ((List<String>) -> WindowsDesktopIntegration.CommandResult)? = null,
        preserveLockFile: Boolean = false,
    ): Boolean {
        val paths = DesktopPaths(DesktopOs.Windows, env, userHome)
        var allClean = true
        for (key in SECRET_KEYS) {
            if (!clearSecretWithRetry(secretStore, key)) allClean = false
        }
        if (!deleteRecursively(paths.configDir)) allClean = false
        val cacheClean = if (preserveLockFile) {
            deleteContentsExcept(paths.cacheRootDir, paths.singleInstanceLockFile)
        } else {
            deleteRecursively(paths.cacheRootDir)
        }
        if (!cacheClean) allClean = false
        val legacyDataDir = paths.legacyWindowsDataDir
        if (legacyDataDir != null && legacyDataDir.absoluteFile != paths.cacheRootDir.absoluteFile) {
            for (entry in LEGACY_DATA_ENTRIES) {
                if (!deleteRecursively(File(legacyDataDir, entry))) allClean = false
            }
        }
        val removedRegistry = WindowsDesktopIntegration.removeUriHandlerRegistration(commandRunner)
        if (!removedRegistry) allClean = false
        return allClean
    }

    private fun clearSecretWithRetry(secretStore: SecretStore, key: String): Boolean {
        repeat(2) {
            if (secretStore.clear(key)) return true
        }
        return false
    }

    private fun deleteContentsExcept(dir: File, keep: File): Boolean {
        if (!dir.exists()) return true
        val children = dir.listFiles() ?: return false
        var ok = true
        for (child in children) {
            if (child.absoluteFile != keep.absoluteFile && !deleteRecursively(child)) ok = false
        }
        return ok
    }

    private fun deleteRecursively(file: File): Boolean {
        if (!file.exists()) return true
        return try {
            file.deleteRecursively() || !file.exists()
        } catch (_: Exception) {
            false
        }
    }
}
