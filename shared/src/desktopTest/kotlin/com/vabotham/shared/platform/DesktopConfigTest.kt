package com.vabotham.shared.platform

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopConfigTest {
    @Test
    fun derivesAccountPortalUrlFromClerkIssuer() {
        assertEquals(
            "https://sample-clerk-app.accounts.dev",
            deriveAccountPortalUrl("https://sample-clerk-app.clerk.accounts.dev"),
        )
        assertEquals(
            "https://accounts.example.com",
            deriveAccountPortalUrl("https://clerk.example.com"),
        )
        assertEquals(
            "https://accounts.vabotham.com",
            deriveAccountPortalUrl("https://clerk.vabotham.com"),
        )
        assertEquals(
            "https://custom.example.test",
            deriveAccountPortalUrl("https://custom.example.test"),
        )
    }

    @Test
    fun accountPortalUrlCanBeOverriddenByEnv() {
        val dir = Files.createTempDirectory("vabotham-config-test").toFile()
        try {
            val cfg = DesktopConfig.load(
                mapOf(
                    "XDG_CONFIG_HOME" to dir.absolutePath,
                    "VABOTHAM_SERVER_URL" to "https://api.vabotham.com/",
                    "CLERK_ISSUER" to "https://clerk.vabotham.com/",
                    "CLERK_CLIENT_ID" to "client-123",
                    "CLERK_ACCOUNT_PORTAL_URL" to "https://accounts.custom.test/",
                ),
                os = DesktopOs.Linux,
            )
            assertEquals("https://api.vabotham.com", cfg.serverUrl)
            assertEquals("https://clerk.vabotham.com", cfg.clerkIssuer)
            assertEquals("client-123", cfg.clerkClientId)
            assertEquals("https://accounts.custom.test", cfg.accountPortalUrl)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadFailsLoudlyWhenRequiredRailwayOrClerkConfigIsMissing() {
        val dir = Files.createTempDirectory("vabotham-config-missing-test").toFile()
        try {
            val err = assertFailsWith<IllegalStateException> {
                DesktopConfig.load(mapOf("XDG_CONFIG_HOME" to dir.absolutePath), os = DesktopOs.Linux)
            }
            val msg = err.message.orEmpty()
            assertTrue(msg.contains("VABOTHAM_SERVER_URL"), msg)
            assertTrue(msg.contains("CLERK_ISSUER"), msg)
            assertTrue(msg.contains("CLERK_CLIENT_ID"), msg)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadUsesBuildDefaultsAndLetsEnvAndConfigFileOverride() {
        val dir = Files.createTempDirectory("vabotham-config-defaults-test").toFile()
        try {
            val defaults = DesktopBuildDefaults(
                serverUrl = "https://api.vabotham.com/",
                clerkIssuer = "https://clerk.vabotham.com/",
                clerkClientId = "build-client",
                accountPortalUrl = "https://accounts.vabotham.com/",
            )

            // 1. Build defaults work with zero env or config.env (zero-setup install).
            val fromDefaults = DesktopConfig.load(
                env = mapOf("XDG_CONFIG_HOME" to dir.absolutePath),
                buildDefaults = defaults,
                os = DesktopOs.Linux,
            )
            assertEquals("https://api.vabotham.com", fromDefaults.serverUrl)
            assertEquals("https://clerk.vabotham.com", fromDefaults.clerkIssuer)
            assertEquals("build-client", fromDefaults.clerkClientId)
            assertEquals("https://accounts.vabotham.com", fromDefaults.accountPortalUrl)

            // 2. config.env overrides build defaults, and env vars override config.env.
            val cfgDir = dir.resolve("vabotham").apply { mkdirs() }
            cfgDir.resolve("config.env").writeText(
                "VABOTHAM_SERVER_URL=https://file.example.test\nCLERK_CLIENT_ID=file-client\n",
            )
            val overridden = DesktopConfig.load(
                env = mapOf(
                    "XDG_CONFIG_HOME" to dir.absolutePath,
                    "VABOTHAM_SERVER_URL" to "https://env.example.test",
                ),
                buildDefaults = defaults,
                os = DesktopOs.Linux,
            )
            assertEquals("https://env.example.test", overridden.serverUrl)
            assertEquals("file-client", overridden.clerkClientId)
            assertEquals("https://clerk.vabotham.com", overridden.clerkIssuer)
        } finally {
            dir.deleteRecursively()
        }
    }
}
