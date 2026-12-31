package com.vabotham.shared.ui.components

import androidx.compose.runtime.Composable

/** Handles the OS back gesture/button on Android; no-op on desktop. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)
