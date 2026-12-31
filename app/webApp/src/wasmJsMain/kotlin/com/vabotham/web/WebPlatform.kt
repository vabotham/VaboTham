@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

import com.vabotham.core.Limits
import com.vabotham.core.Reminder
import com.vabotham.shared.i18n.AppNotificationCopy
import com.vabotham.shared.platform.FileSaveEvent
import com.vabotham.shared.platform.PlatformActions
import com.vabotham.shared.platform.SaveFileResult
import com.vabotham.shared.platform.appNotificationsEnabled
import com.vabotham.shared.state.PlatformHooks
import kotlinx.coroutines.flow.MutableStateFlow

/** Browser notifications for reminders/focus while the tab is open; off unless permitted. */
class WebPlatformHooks : PlatformHooks {
    private var copy: AppNotificationCopy? = null

    fun updateCopy(value: AppNotificationCopy) {
        copy = value
    }

    override fun onReminderDue(reminder: Reminder) {
        if (!appNotificationsEnabled()) return
        val c = copy ?: return
        val title = reminder.cardTitle?.takeIf { it.isNotBlank() } ?: c.taskReminder
        try {
            jsNotify(title, c.reminderDueNow, false, "reminder:${reminder.id}")
        } catch (_: Throwable) {
        }
    }

    override fun onCardDue(cardTitle: String, cardId: String, boardId: String?) {
        if (!appNotificationsEnabled()) return
        val c = copy ?: return
        val title = cardTitle.ifBlank { c.appName }
        try {
            jsNotify(title, c.cardDueNow, false, "card:$cardId")
        } catch (_: Throwable) {
        }
    }

    override fun onFocusComplete(cardTitle: String) {
        if (!appNotificationsEnabled()) return
        val c = copy ?: return
        val title = cardTitle.ifBlank { c.focusSession }
        try {
            jsNotify(title, c.focusSessionComplete, false, "focus:${cardTitle.hashCode()}")
        } catch (_: Throwable) {
        }
    }
}

fun createWebPlatformActions(): PlatformActions {
    val saveEvents = MutableStateFlow(FileSaveEvent(0L, SaveFileResult.Cancelled))
    var saveId = 0L
    return PlatformActions(
    openLink = { rawUrl ->
        if (rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)) {
            try {
                jsOpenExternal(rawUrl)
            } catch (_: Throwable) {
            }
        }
    },
    pickFile = { _mime, onPicked ->
        try {
            jsPickFile(Limits.MAX_TRELLO_IMPORT_BYTES + 1) { name, base64 ->
                val bytes = decodeBase64(base64) ?: return@jsPickFile
                if (bytes.isNotEmpty()) onPicked(name.ifBlank { "trello.json" }, bytes)
            }
        } catch (_: Throwable) {
        }
    },
    saveFile = { suggestedName, mimeType, content ->
        val result = try {
            if (jsDownloadTextFile(suggestedName, mimeType, content)) SaveFileResult.Saved else SaveFileResult.Failed
        } catch (_: Throwable) {
            SaveFileResult.Failed
        }
        saveId += 1
        saveEvents.value = FileSaveEvent(saveId, result)
    },
    fileSaveEvents = saveEvents,
    notify = { title, body ->
        if (!appNotificationsEnabled()) {
            false
        } else try {
            jsNotify(title, body, false, "test:${title.hashCode()}")
        } catch (_: Throwable) {
            false
        }
    },
    notifyWithResult = { title, body, onResult ->
        if (!appNotificationsEnabled()) {
            onResult(false)
        } else try {
            jsNotifyWithResult(title, body, false, "test:${title.hashCode()}", onResult)
        } catch (_: Throwable) {
            onResult(false)
        }
    },
    notificationsPermissionGranted = {
        try {
            jsNotificationPermissionGranted()
        } catch (_: Throwable) {
            false
        }
    },
    requestNotificationsPermission = { onResult ->
        try {
            jsRequestNotificationPermission(onResult)
        } catch (_: Throwable) {
            onResult(false)
        }
    },
    )
}

private fun decodeBase64(raw: String): ByteArray? {
    val maxLen = (raw.length * 3) / 4 + 1
    val out = ByteArray(maxLen)
    var outIdx = 0
    var buffer = 0
    var bits = 0
    for (ch in raw) {
        val value = when (ch) {
            in 'A'..'Z' -> ch - 'A'
            in 'a'..'z' -> ch - 'a' + 26
            in '0'..'9' -> ch - '0' + 52
            '+' -> 62
            '/' -> 63
            '=', '\n', '\r', ' ', '\t' -> continue
            else -> return null
        }
        buffer = (buffer shl 6) or value
        bits += 6
        if (bits >= 8) {
            bits -= 8
            out[outIdx++] = ((buffer shr bits) and 0xFF).toByte()
        }
    }
    return if (outIdx == out.size) out else out.copyOf(outIdx)
}
