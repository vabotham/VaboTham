package com.vabotham.shared.ui.theme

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
}
