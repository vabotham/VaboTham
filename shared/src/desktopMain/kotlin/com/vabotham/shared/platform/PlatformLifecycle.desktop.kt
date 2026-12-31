package com.vabotham.shared.platform

import androidx.compose.runtime.Composable

@Suppress("UNUSED_PARAMETER")
@Composable
actual fun PlatformResumeEffect(onResume: () -> Unit) {
    // Desktop refresh paths are driven by the existing window/tray hooks.
}
