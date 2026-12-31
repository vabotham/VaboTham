package com.vabotham.shared.ui.components

import androidx.compose.runtime.Composable

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    // Browser back navigation is handled by the web shell; shared screens keep in-app back controls.
}
