package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.DesktopPaths
import com.vabotham.shared.platform.SecretStore
import com.vabotham.shared.platform.WindowsCredentialStore
import java.io.File

/**
 * User-data cleanup mode for Windows uninstall/upgrade. Removes Credential Manager entries,
 * %APPDATA%/%LOCALAPPDATA% VaboTham data, and the per-user vabotham:// protocol registration.
 */
internal object WindowsDesktopCleanup {
    const val ARG = "--cleanup-user-data"
    private val SECRET_KEYS = listOf("access_token", "refresh_token", "user_email")

    internal fun cleanup(
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home", ""),
        secretStore: SecretStore = WindowsCredentialStore,
        commandRunner: ((List<String>) -> WindowsDesktopIntegration.CommandResult)? = null,
    ): Boolean {
        val paths = DesktopPaths(DesktopOs.Windows, env, userHome)
        var allClean = true
        for (key in SECRET_KEYS) {
            if (!clearSecretWithRetry(secretStore, key)) allClean = false
        }
        if (!deleteRecursively(paths.configDir)) allClean = false
        if (!deleteRecursively(paths.cacheRootDir)) allClean = false
        val removedRegistry = if (commandRunner != null) {
            WindowsDesktopIntegration.removeUriHandlerRegistration(commandRunner)
        } else {
            WindowsDesktopIntegration.removeUriHandlerRegistration()
        }
        if (!removedRegistry) allClean = false
        return allClean
    }

    private fun clearSecretWithRetry(secretStore: SecretStore, key: String): Boolean {
        repeat(2) {
            if (secretStore.clear(key)) return true
        }
        return false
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
