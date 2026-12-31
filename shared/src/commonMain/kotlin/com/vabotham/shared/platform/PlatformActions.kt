package com.vabotham.shared.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow

/** Result of a platform save-file request. Cancellation is silent to the customer. */
enum class SaveFileResult { Saved, Cancelled, Failed }

data class FileSaveEvent(
    val id: Long,
    val result: SaveFileResult,
)

/** Platform services injected into shared Compose UI. */
data class PlatformActions(
    val openLink: (String) -> Unit = {},
    val pickFile: (String, (fileName: String, bytes: ByteArray) -> Unit) -> Unit = { _, _ -> },
    val saveFile: ((suggestedName: String, mimeType: String, content: String) -> Unit)? = null,
    val fileSaveEvents: StateFlow<FileSaveEvent>? = null,
    val notify: (title: String, body: String) -> Boolean = { _, _ -> false },
    val notifyWithResult: ((title: String, body: String, onResult: (Boolean) -> Unit) -> Unit)? = null,
    val notificationsPermissionGranted: () -> Boolean = { true },
    val requestNotificationsPermission: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    /** Monotonic completion counter for platform notification requests that may outlive a composition. */
    val notificationRequestCompletions: StateFlow<Long>? = null,
)

val LocalPlatformActions = staticCompositionLocalOf { PlatformActions() }
