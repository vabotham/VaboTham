package com.vabotham.shared.ui.theme

import com.vabotham.shared.platform.DesktopOs
import kotlin.test.Test
import kotlin.test.assertEquals

class ReducedMotionDesktopTest {
    @Test
    fun gsettingsEnableAnimationsMapsToReducedMotion() {
        assertEquals(false, reducedMotionFromGsettingsEnabled(true))
        assertEquals(true, reducedMotionFromGsettingsEnabled(false))
        assertEquals(false, reducedMotionFromGsettingsEnabled(null))
        assertEquals(true, parseGsettingsBoolean("true"))
        assertEquals(false, parseGsettingsBoolean("false"))
        assertEquals(null, parseGsettingsBoolean("unavailable"))
    }

    @Test
    fun windowsClientAreaAnimationMapsToReducedMotionInverse() {
        assertEquals(false, reducedMotionFromWindowsEnabled(true))
        assertEquals(true, reducedMotionFromWindowsEnabled(false))
        assertEquals(false, reducedMotionFromWindowsEnabled(null))
        assertEquals(
            true,
            desktopReducedMotion(
                os = DesktopOs.Windows,
                overrideValue = null,
                windowsEnabled = { false },
                gsettingsEnabled = { true },
            ),
        )
        assertEquals(
            false,
            desktopReducedMotion(
                os = DesktopOs.Windows,
                overrideValue = null,
                windowsEnabled = { true },
                gsettingsEnabled = { false },
            ),
        )
        assertEquals(
            true,
            desktopReducedMotion(
                os = DesktopOs.Linux,
                overrideValue = null,
                windowsEnabled = { true },
                gsettingsEnabled = { false },
            ),
        )
        assertEquals(
            true,
            desktopReducedMotion(
                os = DesktopOs.Windows,
                overrideValue = true,
                windowsEnabled = { true },
                gsettingsEnabled = { true },
            ),
        )
    }
}
