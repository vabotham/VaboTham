package com.vabotham.shared.platform

import androidx.compose.runtime.Composable

/** Runs [onResume] when the hosting platform resumes foreground interaction. */
@Composable
expect fun PlatformResumeEffect(onResume: () -> Unit)
