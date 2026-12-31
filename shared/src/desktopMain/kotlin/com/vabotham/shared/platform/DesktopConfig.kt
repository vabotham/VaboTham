package com.vabotham.shared.platform

import java.io.File

data class DesktopBuildDefaults(
    val serverUrl: String = "",
    val clerkIssuer: String = "",
    val clerkClientId: String = "",
    val redirectUri: String = "vabotham://auth/callback",
    val accountPortalUrl: String = "",
)

data class DesktopConfig(
    val serverUrl: String,
    val clerkIssuer: String,
    val clerkClientId: String,
    val redirectUri: String = "vabotham://auth/callback",
    val accountPortalUrl: String = deriveAccountPortalUrl(clerkIssuer),
) {
    companion object {
        fun load(
            env: Map<String, String> = System.getenv(),
            buildDefaults: DesktopBuildDefaults? = null,
        ): DesktopConfig {
            val fileValues = LinkedHashMap<String, String>()
            val xdgConfig = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() }
                ?: (env["HOME"]?.let { "$it/.config" } ?: "")
            val configFile = if (xdgConfig.isNotBlank()) File(xdgConfig, "vabotham/config.env") else null
            if (configFile != null && configFile.isFile) {
                configFile.readLines().forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
                    val eq = trimmed.indexOf('=')
                    if (eq > 0) {
                        val key = trimmed.substring(0, eq).trim()
                        val value = trimmed.substring(eq + 1).trim().trim('"', '\'')
                        if (key.isNotEmpty()) fileValues[key] = value
                    }
                }
            }
            fun optionalValue(key: String, fallback: String? = null): String? =
                env[key]?.takeIf { it.isNotBlank() }
                    ?: fileValues[key]?.takeIf { it.isNotBlank() }
                    ?: fallback?.takeIf { it.isNotBlank() }

            // DEV-C1: never silently fall back to hardcoded Railway/Clerk values.
            val serverUrl = optionalValue("VABOTHAM_SERVER_URL", buildDefaults?.serverUrl)
            val issuer = optionalValue("CLERK_ISSUER", buildDefaults?.clerkIssuer)
            val clientId = optionalValue("CLERK_CLIENT_ID", buildDefaults?.clerkClientId)
            val missing = buildList {
                if (serverUrl == null) add("VABOTHAM_SERVER_URL")
                if (issuer == null) add("CLERK_ISSUER")
                if (clientId == null) add("CLERK_CLIENT_ID")
            }
            if (missing.isNotEmpty()) {
                val hint = configFile?.absolutePath ?: "\$XDG_CONFIG_HOME/vabotham/config.env"
                throw IllegalStateException(
                    "Missing required configuration: ${missing.joinToString(", ")} (set env vars or $hint).",
                )
            }
            val normalizedIssuer = requireNotNull(issuer).trimEnd('/')
            return DesktopConfig(
                serverUrl = requireNotNull(serverUrl).trimEnd('/'),
                clerkIssuer = normalizedIssuer,
                clerkClientId = requireNotNull(clientId),
                redirectUri = optionalValue("CLERK_REDIRECT_URI", buildDefaults?.redirectUri) ?: "vabotham://auth/callback",
                accountPortalUrl = (
                    optionalValue("CLERK_ACCOUNT_PORTAL_URL", buildDefaults?.accountPortalUrl)
                        ?: deriveAccountPortalUrl(normalizedIssuer)
                    ).trimEnd('/'),
            )
        }
    }
}

/**
 * Clerk hosted Account Portal base URL used for desktop Edit Profile / Security links.
 * Dev instances use <slug>.clerk.accounts.dev -> <slug>.accounts.dev; production
 * custom domains map clerk.<domain> -> accounts.<domain>. Override with
 * CLERK_ACCOUNT_PORTAL_URL when using a custom Account Portal domain.
 */
fun deriveAccountPortalUrl(clerkIssuer: String): String {
    val trimmed = clerkIssuer.trim().trimEnd('/')
    val host = try {
        java.net.URI(trimmed).host
    } catch (_: Exception) {
        null
    } ?: return trimmed
    val scheme = try {
        java.net.URI(trimmed).scheme ?: "https"
    } catch (_: Exception) {
        "https"
    }
    return when {
        host.endsWith(".clerk.accounts.dev") ->
            "$scheme://${host.removeSuffix(".clerk.accounts.dev")}.accounts.dev"
        host.startsWith("clerk.") ->
            "$scheme://accounts.${host.removePrefix("clerk.")}"
        else -> trimmed
    }
}
