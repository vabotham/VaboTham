package com.vabotham.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.app.NotificationCompat
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.core.Limits
import com.vabotham.shared.platform.AndroidConsentPrefs
import com.vabotham.shared.platform.PlatformActions
import java.io.ByteArrayOutputStream

@Composable
fun rememberAndroidPlatformActions(
    exportSaveViewModel: AndroidExportSaveViewModel = viewModel(),
): PlatformActions {
    val context = LocalContext.current
    val pendingPick = remember { mutableStateOf<((String, ByteArray) -> Unit)?>(null) }
    val exportSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        exportSaveViewModel.complete(context.contentResolver, uri)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = pendingPick.value
        pendingPick.value = null
        if (uri == null || callback == null) return@rememberLauncherForActivityResult
        try {
            val resolver = context.contentResolver
            val name = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment ?: "trello.json"
            val bytes = resolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var remaining = Limits.MAX_TRELLO_IMPORT_BYTES + 1
                while (remaining > 0) {
                    val n = input.read(buf, 0, minOf(buf.size, remaining))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    remaining -= n
                }
                out.toByteArray()
            }
            if (bytes != null && bytes.isNotEmpty()) callback(name, bytes)
        } catch (_: Throwable) {
        }
    }
    var pendingNotificationResult by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    var pendingNotificationToken by rememberSaveable { mutableStateOf(-1L) }
    val notificationSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val callback = pendingNotificationResult
        pendingNotificationResult = null
        val token = pendingNotificationToken
        pendingNotificationToken = -1L
        if (token <= 0L || AndroidNotificationRequests.pendingToken(context) != token) {
            return@rememberLauncherForActivityResult
        }
        val granted = ReminderScheduler.areSystemNotificationsEnabled(context)
        AndroidNotificationRequests.complete(context, token, granted, callback)
    }

    fun openNotificationSettingsForResult(onResult: ((Boolean) -> Unit)?) {
        pendingNotificationResult = onResult
        val token = AndroidNotificationRequests.beginSettingsRequest(context)
        pendingNotificationToken = token
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            notificationSettingsLauncher.launch(intent)
        } catch (_: Throwable) {
            pendingNotificationResult = null
            pendingNotificationToken = -1L
            AndroidNotificationRequests.complete(context, token, false, onResult)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val callback = pendingNotificationResult
        pendingNotificationResult = null
        val token = pendingNotificationToken
        pendingNotificationToken = -1L
        if (token <= 0L || AndroidNotificationRequests.pendingToken(context) != token) {
            return@rememberLauncherForActivityResult
        }
        if (ReminderScheduler.areSystemNotificationsEnabled(context)) {
            AndroidNotificationRequests.complete(context, token, true, callback)
        } else {
            val activity = context.findActivity()
            val canAskAgain = activity?.shouldShowRequestPermissionRationale(
                Manifest.permission.POST_NOTIFICATIONS,
            ) == true
            // A silent denial (already permanently denied) or granted-but-system-disabled
            // cannot recover via another permission dialog; route straight to app settings.
            // A normal first denial returns false in-app so the sheet can finish and retry later.
            val shouldOpenSettings = granted || !canAskAgain
            if (shouldOpenSettings) {
                openNotificationSettingsForResult(callback)
            } else {
                AndroidNotificationRequests.complete(context, token, false, callback)
            }
        }
    }

    fun requestNotificationsOrOpenSettings(onResult: (Boolean) -> Unit) {
        if (ReminderScheduler.areSystemNotificationsEnabled(context)) {
            AndroidNotificationRequests.completeImmediate(context, true, onResult)
            return
        }
        val permissionGranted = ReminderScheduler.isNotificationPermissionGranted(context)
        if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val asked = AndroidConsentPrefs.notificationPermissionRequested(context)
            val activity = context.findActivity()
            val canAskAgain = !asked ||
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
            if (canAskAgain) {
                AndroidConsentPrefs.markNotificationPermissionRequested(context)
                pendingNotificationResult = onResult
                val token = AndroidNotificationRequests.beginPermissionRequest(context)
                pendingNotificationToken = token
                try {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Throwable) {
                    pendingNotificationResult = null
                    pendingNotificationToken = -1L
                    AndroidNotificationRequests.complete(context, token, false, onResult)
                }
                return
            }
        }
        openNotificationSettingsForResult(onResult)
    }

    return remember(context, picker, exportSaver, exportSaveViewModel) {
        PlatformActions(
            openLink = { rawUrl ->
                if (rawUrl.startsWith("http://", ignoreCase = true) ||
                    rawUrl.startsWith("https://", ignoreCase = true)
                ) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (_: Throwable) {
                    }
                }
            },
            pickFile = { mime, onPicked ->
                pendingPick.value = onPicked
                val types = listOf(mime, "text/json", "text/plain", "application/octet-stream")
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toTypedArray()
                picker.launch(types)
            },
            saveFile = { suggestedName, _, content ->
                exportSaveViewModel.prepare(content)
                try {
                    exportSaver.launch(suggestedName)
                } catch (_: Throwable) {
                    exportSaveViewModel.startFailed()
                }
            },
            fileSaveEvents = exportSaveViewModel.events,
            notify = notify@{ title, body ->
                try {
                    if (!ReminderScheduler.areNotificationsEnabled(context)) return@notify false
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (!nm.areNotificationsEnabled()) return@notify false
                    ReminderScheduler.ensureChannels(context)
                    val notif = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                        .setSmallIcon(R.drawable.ic_stat_vabotham)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true)
                        .build()
                    nm.notify(30_000 + ((title + body).hashCode() and 0x3FFFFFFF), notif)
                    true
                } catch (_: Throwable) {
                    false
                }
            },
            notificationsPermissionGranted = {
                ReminderScheduler.areSystemNotificationsEnabled(context)
            },
            requestNotificationsPermission = { onResult ->
                requestNotificationsOrOpenSettings(onResult)
            },
            notificationRequestCompletions = AndroidNotificationRequests.completions,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
