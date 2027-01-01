package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxDesktopIntegrationTest {
    @Test
    fun resolvesAppImageAndPortableBinaryAndSkipsJavaDevProcess() {
        if (DesktopOs.detect() != DesktopOs.Linux) return
        val dir = Files.createTempDirectory("vabotham-launcher-test").toFile()
        try {
            val appImage = File(dir, "VaboTham.AppImage").apply {
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }
            val portableBin = File(dir, "VaboTham").apply {
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }
            val javaBin = File(dir, "java").apply {
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }

            assertEquals(
                appImage.absolutePath,
                LinuxDesktopIntegration.resolveLauncherPath(appImage.absolutePath, javaBin.absolutePath),
            )
            assertEquals(
                portableBin.absolutePath,
                LinuxDesktopIntegration.resolveLauncherPath(null, portableBin.absolutePath),
            )
            assertNull(LinuxDesktopIntegration.resolveLauncherPath(null, javaBin.absolutePath))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun registersDesktopEntryAndIconForPortableInstallAndUpdatesMimeHandler() {
        if (DesktopOs.detect() != DesktopOs.Linux) return
        val dir = Files.createTempDirectory("vabotham-xdg-test").toFile()
        try {
            val portableDir = File(dir, "portable/VaboTham/bin").apply { mkdirs() }
            val portableBin = File(portableDir, "VaboTham").apply {
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }
            val xdgData = File(dir, "xdg-data")
            val commands = mutableListOf<List<String>>()

            val ran = LinuxDesktopIntegration.ensureUriHandlerRegistered(
                env = mapOf("XDG_DATA_HOME" to xdgData.absolutePath),
                currentCommand = portableBin.absolutePath,
                systemApplicationDirs = listOf(File(dir, "empty-sys-apps")),
                commandRunner = { cmd ->
                    commands += cmd
                },
            )

            assertTrue(ran)
            val desktopFile = File(xdgData, "applications/vabotham.desktop")
            assertTrue(desktopFile.isFile)
            val desktopText = desktopFile.readText()
            assertTrue(desktopText.contains("Exec=\"${portableBin.absolutePath}\" %u"))
            assertTrue(desktopText.contains("MimeType=x-scheme-handler/vabotham;"))
            assertTrue(desktopText.contains("StartupWMClass=com-vabotham-desktop-MainKt"))
            assertTrue(File(xdgData, "icons/hicolor/scalable/apps/vabotham.svg").isFile)
            assertTrue(commands.contains(listOf("xdg-mime", "default", "vabotham.desktop", "x-scheme-handler/vabotham")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun skipsRegistrationWhenSystemPackageOwnsHandlerForInstalledAndPortableRuns() {
        if (DesktopOs.detect() != DesktopOs.Linux) return
        val dir = Files.createTempDirectory("vabotham-sys-test").toFile()
        try {
            val sysApps = File(dir, "usr/share/applications").apply { mkdirs() }
            File(sysApps, "vabotham.desktop").writeText(
                "[Desktop Entry]\nExec=vabotham %u\nMimeType=x-scheme-handler/vabotham;\n",
            )
            val portableBin = File(dir, "portable/VaboTham/bin/VaboTham").apply {
                parentFile.mkdirs()
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }
            val appImage = File(dir, "VaboTham.AppImage").apply {
                writeText("#!/bin/sh\n")
                setExecutable(true)
            }
            val xdgData = File(dir, "xdg-data")
            val commands = mutableListOf<List<String>>()

            val portableRan = LinuxDesktopIntegration.ensureUriHandlerRegistered(
                env = mapOf("XDG_DATA_HOME" to xdgData.absolutePath),
                currentCommand = portableBin.absolutePath,
                systemApplicationDirs = listOf(sysApps),
                commandRunner = { commands += it },
            )
            val appImageRan = LinuxDesktopIntegration.ensureUriHandlerRegistered(
                env = mapOf(
                    "XDG_DATA_HOME" to xdgData.absolutePath,
                    "APPIMAGE" to appImage.absolutePath,
                ),
                currentCommand = portableBin.absolutePath,
                systemApplicationDirs = listOf(sysApps),
                commandRunner = { commands += it },
            )

            assertFalse(portableRan)
            assertFalse(appImageRan)
            assertTrue(commands.isEmpty())
            assertFalse(File(xdgData, "applications/vabotham.desktop").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun desktopEntryEscapesSpecialCharactersAndRejectsNewlines() {
        val content = LinuxDesktopIntegration.desktopEntryContent("/tmp/app100%\"\$`\\bin/VaboTham")
        assertTrue(content.contains("Exec=\"/tmp/app100%%\\\"\\\$\\`\\\\bin/VaboTham\" %u"))

        val rejected = try {
            LinuxDesktopIntegration.desktopEntryContent("/tmp/VaboTham\nExec=evil")
            false
        } catch (_: IllegalArgumentException) {
            true
        }
        assertTrue(rejected)
        assertNull(LinuxDesktopIntegration.resolveLauncherPath("/tmp/VaboTham\nExec=evil", null))
    }
}
