package com.vabotham.shared.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class ClientDiagnosticsDesktopTest {
    @Test
    fun diagnosticsPlatformReportsWindowsDesktop() {
        val previous = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Windows 11")
            assertEquals("windows_desktop", diagnosticsPlatform())
            System.setProperty("os.name", "Linux")
            assertEquals("linux_desktop", diagnosticsPlatform())
        } finally {
            if (previous == null) System.clearProperty("os.name") else System.setProperty("os.name", previous)
        }
    }
}
