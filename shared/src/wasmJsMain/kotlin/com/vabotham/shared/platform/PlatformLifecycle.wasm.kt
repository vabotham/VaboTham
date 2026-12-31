package com.vabotham.shared.platform

import androidx.compose.runtime.Composable

@Suppress("UNUSED_PARAMETER")
@Composable
actual fun PlatformResumeEffect(onResume: () -> Unit) {
    // Browser resume handling is owned by the Web app visibility hooks.
}
