package com.vabotham.shared.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.ExportSchema
import com.vabotham.core.KntException
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.licenses.OssComponent
import com.vabotham.shared.licenses.OssLicenses
import com.vabotham.shared.platform.FileSaveEvent
import com.vabotham.shared.platform.LegalUrls
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.platform.applyNotificationsEnabled
import com.vabotham.shared.platform.PlatformResumeEffect
import com.vabotham.shared.platform.SaveFileResult
import com.vabotham.shared.platform.notificationsEffectivelyEnabled
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import com.vabotham.shared.state.ThemeMode
import com.vabotham.shared.state.ToastMessage
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.ui.components.PlatformBackHandler
import com.vabotham.shared.ui.components.ScrollableDropdownContent
import com.vabotham.shared.ui.components.kntVerticalScrollbar
import com.vabotham.shared.ui.components.localizedUiMessage
import com.vabotham.shared.ui.theme.KntTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntRadii

/**
 * Dedicated full-screen Settings page (pinned from desktop sidebar / Android drawer).
 * All appearance, language, privacy, account, feedback, and about actions live here.
 */
@Suppress("DEPRECATION")
@Composable
fun SettingsScreen(
    appVersion: String,
    userEmail: String,
    selectedLanguageTag: String?,
    onSelectLanguage: (String?) -> Unit,
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
    diagnosticsEnabled: Boolean,
    onToggleDiagnostics: (Boolean) -> Unit,
    accountPortalUrl: String,
    showLicenses: Boolean,
    onShowLicensesChange: (Boolean) -> Unit,
    showLogPath: Boolean = true,
    includeDesktopOnlyLicenses: Boolean = true,
    onSendFeedback: () -> Unit,
    onSignOut: () -> Unit,
    onExportData: (suspend () -> String)? = null,
    onDeleteAccount: (suspend () -> UiMessage?)? = null,
    onBack: () -> Unit,
    showBackButton: Boolean = true,
    keepInTrayEnabled: Boolean? = null,
    trayAvailable: Boolean = true,
    onToggleKeepInTray: ((Boolean) -> Unit)? = null,
    onNotificationsEnabledChanged: (Boolean) -> Unit = {},
    isOffline: Boolean = false,
    toast: ToastMessage? = null,
    onDismissToast: () -> Unit = {},
    onUndoToast: () -> Unit = {},
    onRedoToast: () -> Unit = {},
) {
    val c = KntTheme.colors
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val platformActions = LocalPlatformActions.current
    val appDisplayName = stringResource(Res.string.app_name)
    val testNotificationText = stringResource(Res.string.ui_test_notification)
    val diagnosticsCopiedText = stringResource(Res.string.toast_diagnostics_copied)
    val notificationSentText = stringResource(Res.string.toast_notification_sent)
    val notificationUnavailableText = stringResource(Res.string.toast_notification_unavailable)
    val deleteTitleMinFontSize = with(LocalDensity.current) {
        (11f / fontScale.coerceAtLeast(1f)).coerceAtLeast(5f).sp
    }
    var localNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var localNoticeId by remember { mutableIntStateOf(0) }
    fun showNotice(text: String, isError: Boolean) {
        localNotice = text to isError
        localNoticeId++
    }
    val exportPreparingText = stringResource(Res.string.settings_export_preparing)
    val exportSavedText = stringResource(Res.string.settings_export_saved)
    val exportFailedText = stringResource(Res.string.settings_export_failed)
    val exportTooLargeText = stringResource(Res.string.settings_export_too_large)
    val exportRateLimitedText = stringResource(Res.string.settings_export_rate_limited)
    val exportOfflineText = stringResource(Res.string.settings_export_offline)
    val fileSaveEvent by (platformActions.fileSaveEvents?.collectAsState() ?: remember { mutableStateOf<FileSaveEvent?>(null) })
    var exportBusy by remember { mutableStateOf(false) }
    var awaitingExportSave by rememberSaveable { mutableStateOf(false) }
    var exportSaveAfterEventId by rememberSaveable { mutableLongStateOf(0L) }
    fun exportErrorText(err: Throwable): String = when ((err as? KntException)?.code) {
        "export_too_large" -> exportTooLargeText
        "export_rate_limited", "rate_limited" -> exportRateLimitedText
        "network" -> exportOfflineText
        else -> exportFailedText
    }
    fun startExport() {
        if (onExportData == null || exportBusy || awaitingExportSave) return
        if (isOffline) {
            showNotice(exportOfflineText, true)
            return
        }
        val saver = platformActions.saveFile
        val events = platformActions.fileSaveEvents
        if (saver == null || events == null) {
            showNotice(exportFailedText, true)
            return
        }
        exportBusy = true
        scope.launch {
            try {
                val payload = onExportData()
                val baselineId = events.value.id
                exportSaveAfterEventId = baselineId
                awaitingExportSave = true
                exportBusy = false
                try {
                    saver(ExportSchema.fileName(), ExportSchema.MIME_TYPE, payload)
                } catch (_: Throwable) {
                    if (events.value.id == baselineId) {
                        awaitingExportSave = false
                        showNotice(exportFailedText, true)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                exportBusy = false
                showNotice(exportErrorText(err), true)
            }
        }
    }
    LaunchedEffect(fileSaveEvent?.id, awaitingExportSave) {
        val event = fileSaveEvent ?: return@LaunchedEffect
        if (!awaitingExportSave || event.id <= exportSaveAfterEventId) return@LaunchedEffect
        awaitingExportSave = false
        exportSaveAfterEventId = event.id
        when (event.result) {
            SaveFileResult.Saved -> showNotice(exportSavedText, false)
            SaveFileResult.Cancelled -> Unit
            SaveFileResult.Failed -> showNotice(exportFailedText, true)
        }
    }
    var notificationsEnabled by remember { mutableStateOf(false) }
    var notificationsBusy by remember { mutableStateOf(true) }
    var notificationsRequestId by remember { mutableIntStateOf(0) }
    var reportedNotificationsEnabled by remember { mutableStateOf<Boolean?>(null) }
    var notificationsAwaitingResult by rememberSaveable { mutableStateOf(false) }
    var notificationsAwaitingFrom by rememberSaveable { mutableStateOf(-1L) }
    var notificationsAwaitingEnable by rememberSaveable { mutableStateOf(false) }

    fun publishObservedNotifications(current: Boolean, forceNotify: Boolean) {
        val previous = reportedNotificationsEnabled
        notificationsEnabled = current
        reportedNotificationsEnabled = current
        if (forceNotify || (previous != null && previous != current)) {
            onNotificationsEnabledChanged(current)
        }
    }

    suspend fun refreshNotificationsFromPlatform() {
        val requestId = notificationsRequestId
        val current = withContext(Dispatchers.Default) {
            notificationsEffectivelyEnabled(platformActions)
        }
        if (requestId != notificationsRequestId) return
        publishObservedNotifications(current, forceNotify = false)
    }

    LaunchedEffect(platformActions) {
        try {
            val current = withContext(Dispatchers.Default) {
                notificationsEffectivelyEnabled(platformActions)
            }
            publishObservedNotifications(current, forceNotify = false)
        } finally {
            notificationsBusy = false
        }
    }
    PlatformResumeEffect {
        scope.launch {
            if (!notificationsAwaitingResult) {
                refreshNotificationsFromPlatform()
            }
        }
    }
    val notificationCompletions = platformActions.notificationRequestCompletions
    if (notificationCompletions != null) {
        val completion by notificationCompletions.collectAsState()
        LaunchedEffect(completion, notificationsAwaitingResult) {
            if (notificationsAwaitingResult && completion > notificationsAwaitingFrom) {
                val current = withContext(Dispatchers.Default) {
                    notificationsEffectivelyEnabled(platformActions)
                }
                notificationsBusy = false
                notificationsAwaitingResult = false
                val enableRequested = notificationsAwaitingEnable
                notificationsAwaitingEnable = false
                publishObservedNotifications(current, forceNotify = true)
                if (enableRequested && !current) {
                    showNotice(notificationUnavailableText, true)
                }
            }
        }
    }
    var selectedComponent by remember { mutableStateOf<OssComponent?>(null) }
    var showDeleteAccountDialog by rememberSaveable { mutableStateOf(false) }
    var deleteConfirmText by rememberSaveable { mutableStateOf("") }
    var deleteAccountError by remember { mutableStateOf<UiMessage?>(null) }
    var deletingAccount by remember { mutableStateOf(false) }
    LaunchedEffect(localNoticeId) {
        if (localNotice != null) {
            delay(2_500L)
            localNotice = null
        }
    }

    PlatformBackHandler(enabled = true) {
        when {
            showDeleteAccountDialog -> if (!deletingAccount) showDeleteAccountDialog = false
            selectedComponent != null -> selectedComponent = null
            showLicenses -> onShowLicensesChange(false)
            else -> onBack()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        if (showLicenses) {
            LicensesPage(
                includeDesktopOnlyLicenses = includeDesktopOnlyLicenses,
                onBack = { onShowLicensesChange(false) },
                onSelect = { selectedComponent = it },
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                SettingsHeader(
                    title = stringResource(Res.string.settings_title),
                    showBackButton = showBackButton,
                    onBack = onBack,
                )
                val settingsListState = rememberLazyListState()
                LazyColumn(
                    state = settingsListState,
                    modifier = Modifier.weight(1f).fillMaxWidth().kntVerticalScrollbar(settingsListState),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    item(key = "language") {
                        SettingsItem {
                            LanguageSection(
                                selectedLanguageTag = selectedLanguageTag,
                                onSelectLanguage = onSelectLanguage,
                            )
                        }
                    }
                    item(key = "appearance") {
                        SettingsItem {
                            AppearanceSection(
                                themeMode = themeMode,
                                onSelectThemeMode = onSelectThemeMode,
                            )
                        }
                    }
                    item(key = "notifications") {
                        SettingsItem {
                            NotificationsSection(
                                enabled = notificationsEnabled,
                                busy = notificationsBusy || notificationsAwaitingResult,
                                onToggle = { enabled ->
                                    if (!notificationsBusy && !notificationsAwaitingResult) {
                                        notificationsBusy = true
                                        val requestId = ++notificationsRequestId
                                        notificationsAwaitingEnable = enabled
                                        if (enabled) {
                                            notificationsAwaitingResult = true
                                            notificationsAwaitingFrom =
                                                platformActions.notificationRequestCompletions?.value ?: -1L
                                        }
                                        applyNotificationsEnabled(enabled, platformActions) { applied ->
                                            if (requestId != notificationsRequestId) return@applyNotificationsEnabled
                                            notificationsBusy = false
                                            notificationsAwaitingResult = false
                                            notificationsAwaitingEnable = false
                                            notificationsEnabled = applied
                                            reportedNotificationsEnabled = applied
                                            if (enabled && !applied) {
                                                showNotice(notificationUnavailableText, true)
                                            }
                                            onNotificationsEnabledChanged(applied)
                                        }
                                    }
                                },
                                onSendTestNotification = {
                                    val asyncNotify = platformActions.notifyWithResult
                                    if (asyncNotify != null) {
                                        localNotice = null
                                        asyncNotify(appDisplayName, testNotificationText) { sent ->
                                            if (sent) showNotice(notificationSentText, false)
                                            else showNotice(notificationUnavailableText, true)
                                        }
                                    } else {
                                        val sent = platformActions.notify(appDisplayName, testNotificationText)
                                        if (sent) showNotice(notificationSentText, false)
                                        else showNotice(notificationUnavailableText, true)
                                    }
                                },
                            )
                        }
                    }
                    if (keepInTrayEnabled != null && onToggleKeepInTray != null) {
                        item(key = "desktop") {
                            SettingsItem {
                                DesktopTraySection(
                                    enabled = keepInTrayEnabled,
                                    trayAvailable = trayAvailable,
                                    onToggle = onToggleKeepInTray,
                                )
                            }
                        }
                    }
                    if (onExportData != null) {
                        item(key = "data") {
                            SettingsItem {
                                DataSection(
                                    isOffline = isOffline,
                                    busy = exportBusy || awaitingExportSave,
                                    enabled = platformActions.saveFile != null && platformActions.fileSaveEvents != null,
                                    busyLabel = exportPreparingText,
                                    onExport = ::startExport,
                                )
                            }
                        }
                    }
                    item(key = "account") {
                        SettingsItem {
                            AccountSection(
                                userEmail = userEmail,
                                accountPortalUrl = accountPortalUrl,
                                isOffline = isOffline,
                                onOpenSecurity = {
                                    platformActions.openLink("${accountPortalUrl.trimEnd('/')}/user/security")
                                },
                                onOpenProfile = {
                                    platformActions.openLink("${accountPortalUrl.trimEnd('/')}/user")
                                },
                                onSignOut = onSignOut,
                                onDeleteAccountClick = if (onDeleteAccount != null) {
                                    {
                                        deleteConfirmText = ""
                                        deleteAccountError = null
                                        showDeleteAccountDialog = true
                                    }
                                } else null,
                            )
                        }
                    }
                    item(key = "analytics") {
                        SettingsItem {
                            AnalyticsSection(
                                diagnosticsEnabled = diagnosticsEnabled,
                                showLogPath = showLogPath,
                                onToggleDiagnostics = onToggleDiagnostics,
                                onCopyDiagnostics = {
                                    clipboard.setText(AnnotatedString(ClientDiagnostics.exportDiagnosticsText()))
                                    showNotice(diagnosticsCopiedText, false)
                                },
                            )
                        }
                    }
                    item(key = "feedback") {
                        SettingsItem {
                            FeedbackSection(onSendFeedback = onSendFeedback, isOffline = isOffline)
                        }
                    }
                    item(key = "about") {
                        SettingsItem {
                            AboutSection(
                                appVersion = appVersion,
                                onOpenLicenses = { onShowLicensesChange(true) },
                                onOpenSourceCode = { platformActions.openLink(LegalUrls.SOURCE_CODE) },
                                onOpenPrivacy = { platformActions.openLink(LegalUrls.PRIVACY) },
                                onOpenTerms = { platformActions.openLink(LegalUrls.TERMS) },
                                onOpenDeleteAccountPage = { platformActions.openLink(LegalUrls.DELETE_ACCOUNT) },
                            )
                        }
                    }
                }
            }
        }

    val controllerToastText = if (toast != null) localizedUiMessage(toast.message) else null
    val noticeText = localNotice?.first ?: controllerToastText
    val noticeIsError = localNotice?.second ?: toast?.isError ?: false
    if (noticeText != null) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rPill),
            color = if (noticeIsError) c.danger else if (c.dark) Color(0xFF1E2230) else Color(0xFF111827),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = noticeText,
                    color = Color(0xFFF9FAFB),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (localNotice == null && toast != null) {
                    if (toast.canUndo) {
                        Text(
                            text = stringResource(Res.string.ui_undo),
                            color = Color(0xFFA5B4FC),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable {
                                onDismissToast()
                                onUndoToast()
                            },
                        )
                    }
                    if (toast.canRedo) {
                        Text(
                            text = stringResource(Res.string.ui_redo),
                            color = Color(0xFFA5B4FC),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable {
                                onDismissToast()
                                onRedoToast()
                            },
                        )
                    }
                }
                IconButton(
                    onClick = { if (localNotice != null) localNotice = null else onDismissToast() },
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        painterResource(KntIcons.Close),
                        contentDescription = stringResource(Res.string.ui_dismiss),
                        tint = Color(0xFFD1D5DB),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
    }

    selectedComponent?.let { component ->
        LicenseDialog(component = component, onDismiss = { selectedComponent = null })
    }

    if (showDeleteAccountDialog && onDeleteAccount != null) {
        val deleteConfirmWord = stringResource(Res.string.account_delete_confirm_word)
        val deleteConfirmed = deleteConfirmText.trim().equals(deleteConfirmWord, ignoreCase = true)
        AlertDialog(
            onDismissRequest = {
                if (!deletingAccount) showDeleteAccountDialog = false
            },
            containerColor = c.surface,
            titleContentColor = c.dangerText,
            textContentColor = c.textPrimary,
            title = {
                Text(
                    text = stringResource(Res.string.account_delete_title),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = deleteTitleMinFontSize,
                        maxFontSize = 17.sp,
                        stepSize = 0.5.sp,
                    ),
                    modifier = Modifier.widthIn(max = 320.dp),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(Res.string.account_delete_warning),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = c.textSecondary,
                    )
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = {
                            deleteConfirmText = it
                            deleteAccountError = null
                        },
                        enabled = !deletingAccount,
                        singleLine = true,
                        label = { Text(stringResource(Res.string.account_delete_confirm_label)) },
                        placeholder = { Text(deleteConfirmWord) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(KntRadii.field),
                    )
                    deleteAccountError?.let { msg ->
                        Text(localizedUiMessage(msg), color = c.dangerText, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deleteConfirmed && !deletingAccount && !isOffline,
                    colors = ButtonDefaults.textButtonColors(contentColor = c.dangerText),
                    onClick = {
                        deletingAccount = true
                        deleteAccountError = null
                        scope.launch {
                            try {
                                val err = withContext(NonCancellable) { onDeleteAccount() }
                                if (err == null) {
                                    showDeleteAccountDialog = false
                                    onSignOut()
                                } else {
                                    deleteAccountError = err
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                deleteAccountError = UiMessage.Error("unknown")
                            } finally {
                                deletingAccount = false
                            }
                        }
                    },
                ) {
                    if (deletingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = c.dangerText,
                        )
                    } else {
                        Text(stringResource(Res.string.account_delete_confirm_cta), fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deletingAccount,
                    onClick = { showDeleteAccountDialog = false },
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsHeader(title: String, onBack: () -> Unit, showBackButton: Boolean = true) {
    val c = KntTheme.colors
    Surface(color = c.surface) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = if (showBackButton) 8.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showBackButton) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(KntIcons.ArrowBack),
                            contentDescription = stringResource(Res.string.settings_back),
                            tint = c.textPrimary,
                        )
                    }
                }
                Text(
                    text = title,
                    color = c.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = c.borderSubtle)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val c = KntTheme.colors
    Text(
        text = text,
        color = c.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val c = KntTheme.colors
    Surface(
        shape = RoundedCornerShape(KntRadii.rLg),
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = KntTheme.colors.borderSubtle,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
}

@Composable
private fun SettingsItem(content: @Composable () -> Unit) {
    Box(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        content()
    }
}

@Composable
private fun LanguageSection(
    selectedLanguageTag: String?,
    onSelectLanguage: (String?) -> Unit,
) {
    val c = KntTheme.colors
    val supportedSelection = selectedLanguageTag?.takeIf { SupportedLocales.contains(it) }
    val currentLocale = SupportedLocales.all.firstOrNull {
        it.tag.equals(supportedSelection, ignoreCase = true)
    }
    val currentLabel = currentLocale?.nativeName ?: stringResource(Res.string.system_default)
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.language_title))
        SettingsCard {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.DropdownList) { expanded = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painterResource(KntIcons.Language),
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = currentLabel,
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painterResource(KntIcons.ExpandMore),
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = c.surface,
                    modifier = Modifier.widthIn(min = 260.dp, max = 420.dp),
                ) {
                    ScrollableDropdownContent(modifier = Modifier.fillMaxWidth()) {
                        DropdownMenuItem(
                            modifier = Modifier.semantics { selected = supportedSelection == null },
                            text = {
                                Text(
                                    text = stringResource(Res.string.system_default),
                                    color = if (supportedSelection == null) c.textPrimary else c.textSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = if (supportedSelection == null) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            trailingIcon = if (supportedSelection == null) {
                                {
                                    Icon(
                                        painterResource(KntIcons.Check),
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                expanded = false
                                onSelectLanguage(null)
                            },
                        )
                        HorizontalDivider(color = c.borderSubtle)
                        SupportedLocales.all.forEach { locale ->
                            val isSelected = supportedSelection.equals(locale.tag, ignoreCase = true)
                            DropdownMenuItem(
                                modifier = Modifier.semantics { selected = isSelected },
                                text = {
                                    Text(
                                        text = locale.nativeName,
                                        color = if (isSelected) c.accentText else c.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            painterResource(KntIcons.Check),
                                            contentDescription = null,
                                            tint = c.accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    expanded = false
                                    onSelectLanguage(locale.tag)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
) {
    val c = KntTheme.colors
    val options = listOf(
        Triple(ThemeMode.System, stringResource(Res.string.system_default), KntIcons.Adjust),
        Triple(ThemeMode.Light, stringResource(Res.string.theme_light), KntIcons.LightMode),
        Triple(ThemeMode.Dark, stringResource(Res.string.theme_dark), KntIcons.DarkMode),
    )
    val current = options.firstOrNull { it.first == themeMode } ?: options.first()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.ui_appearance))
        SettingsCard {
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.DropdownList) { expanded = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painterResource(current.third),
                        contentDescription = null,
                        tint = c.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = current.second,
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painterResource(KntIcons.ExpandMore),
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = c.surface,
                    modifier = Modifier.widthIn(min = 220.dp, max = 360.dp),
                ) {
                    ScrollableDropdownContent {
                        options.forEach { (mode, label, icon) ->
                            val isSelected = themeMode == mode
                            DropdownMenuItem(
                                modifier = Modifier.semantics { selected = isSelected },
                                text = {
                                    Text(
                                        text = label,
                                        color = if (isSelected) c.accentText else c.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        painterResource(icon),
                                        contentDescription = null,
                                        tint = if (isSelected) c.accentText else c.textSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            painterResource(KntIcons.Check),
                                            contentDescription = null,
                                            tint = c.accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    expanded = false
                                    onSelectThemeMode(mode)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationsSection(
    enabled: Boolean,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onSendTestNotification: () -> Unit,
) {
    val c = KntTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.ui_notifications))
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = enabled,
                        enabled = !busy,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(Res.string.settings_enable_notifications),
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(Res.string.settings_notifications_body),
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                Switch(
                    checked = enabled,
                    enabled = !busy,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = c.accent,
                    ),
                )
            }
            SettingsDivider()
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = enabled && !busy,
                    onClick = onSendTestNotification,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(KntRadii.rMd),
                ) {
                    Icon(
                        painterResource(KntIcons.Notifications),
                        contentDescription = null,
                        tint = if (enabled) c.accent else c.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(Res.string.ui_send_test_notification),
                        color = if (enabled) c.textPrimary else c.textMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyticsSection(
    diagnosticsEnabled: Boolean,
    showLogPath: Boolean,
    onToggleDiagnostics: (Boolean) -> Unit,
    onCopyDiagnostics: () -> Unit,
) {
    val c = KntTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_privacy_diagnostics))
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = diagnosticsEnabled,
                        role = Role.Switch,
                        onValueChange = onToggleDiagnostics,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(Res.string.settings_share_metrics),
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(Res.string.diagnostics_opt_in_note),
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                Switch(
                    checked = diagnosticsEnabled,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = c.accent,
                    ),
                )
            }
            SettingsDivider()
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopyDiagnostics,
                    border = BorderStroke(1.dp, c.border),
                    shape = RoundedCornerShape(KntRadii.rMd),
                ) {
                    Icon(
                        painterResource(KntIcons.ContentCopy),
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.ui_copy_diagnostics), color = c.textPrimary, fontSize = 12.sp)
                }
                Text(
                    text = if (showLogPath) {
                        stringResource(Res.string.settings_local_log, ClientDiagnostics.logFilePath())
                    } else {
                        stringResource(Res.string.settings_log_private)
                    },
                    color = c.textMuted,
                    fontSize = 10.sp,
                )
            }
        }
    }
}

@Composable
private fun DesktopTraySection(
    enabled: Boolean,
    trayAvailable: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val c = KntTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_desktop))
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = enabled && trayAvailable,
                        enabled = trayAvailable,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(Res.string.settings_keep_in_tray),
                        color = if (trayAvailable) c.textPrimary else c.textMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = stringResource(
                            if (trayAvailable) Res.string.settings_keep_in_tray_body
                            else Res.string.settings_tray_unavailable,
                        ),
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                Switch(
                    checked = enabled && trayAvailable,
                    enabled = trayAvailable,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = c.accent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun AccountSection(
    userEmail: String,
    accountPortalUrl: String,
    isOffline: Boolean,
    onOpenSecurity: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccountClick: (() -> Unit)? = null,
) {
    val c = KntTheme.colors
    val hasPortal = accountPortalUrl.isNotBlank()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.ui_account))
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier.size(34.dp).background(c.accentSoft, RoundedCornerShape(KntRadii.rPill)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(KntIcons.Person),
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = userEmail.ifBlank { stringResource(Res.string.ui_signed_in) },
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (userEmail.isNotBlank()) {
                        Text(
                            text = stringResource(Res.string.ui_signed_in_via_clerk),
                            color = c.textMuted,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            if (hasPortal) {
                SettingsDivider()
                SettingsActionRow(
                    icon = KntIcons.Security,
                    label = stringResource(Res.string.ui_security),
                    onClick = onOpenSecurity,
                )
                SettingsDivider()
                SettingsActionRow(
                    icon = KntIcons.Edit,
                    label = stringResource(Res.string.ui_edit_profile),
                    onClick = onOpenProfile,
                )
            }
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.Logout,
                label = stringResource(Res.string.ui_sign_out),
                tint = c.dangerText,
                onClick = onSignOut,
            )
            if (onDeleteAccountClick != null) {
                SettingsDivider()
                SettingsActionRow(
                    icon = KntIcons.DeleteForever,
                    label = stringResource(Res.string.account_delete_action),
                    tint = if (isOffline) c.textMuted else c.dangerText,
                    enabled = !isOffline,
                    onClick = onDeleteAccountClick,
                )
            }
        }
    }
}

@Composable
private fun DataSection(
    isOffline: Boolean,
    busy: Boolean,
    enabled: Boolean,
    busyLabel: String,
    onExport: () -> Unit,
) {
    val c = KntTheme.colors
    val clickable = enabled && !busy && !isOffline
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_data))
        SettingsCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = clickable, role = Role.Button, onClick = onExport)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = c.accent,
                    )
                } else {
                    Icon(
                        painterResource(KntIcons.Download),
                        contentDescription = null,
                        tint = if (clickable) c.textSecondary else c.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = if (busy) busyLabel else stringResource(Res.string.settings_export_data),
                        color = if (clickable || busy) c.textPrimary else c.textMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (isOffline) stringResource(Res.string.settings_export_offline) else stringResource(Res.string.settings_export_data_body),
                        color = c.textMuted,
                        fontSize = 11.sp,
                    )
                }
                if (!busy) {
                    Icon(
                        painterResource(KntIcons.ArrowForward),
                        contentDescription = null,
                        tint = c.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackSection(onSendFeedback: () -> Unit, isOffline: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_feedback))
        SettingsCard {
            SettingsActionRow(
                icon = KntIcons.Send,
                label = stringResource(Res.string.ui_send_feedback),
                supporting = if (isOffline) stringResource(Res.string.toast_feedback_offline) else null,
                onClick = onSendFeedback,
            )
        }
    }
}

@Composable
private fun AboutSection(
    appVersion: String,
    onOpenLicenses: () -> Unit,
    onOpenSourceCode: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenTerms: () -> Unit,
    onOpenDeleteAccountPage: () -> Unit,
) {
    val c = KntTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_about))
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painterResource(KntIcons.Adjust),
                    contentDescription = null,
                    tint = c.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(Res.string.settings_version, appVersion),
                    color = c.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.MenuBook,
                label = stringResource(Res.string.settings_oss_licenses),
                onClick = onOpenLicenses,
            )
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.Code,
                label = stringResource(Res.string.settings_source_code),
                supporting = stringResource(Res.string.settings_source_code_license),
                onClick = onOpenSourceCode,
            )
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.Security,
                label = stringResource(Res.string.settings_privacy_policy),
                onClick = onOpenPrivacy,
            )
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.Description,
                label = stringResource(Res.string.settings_terms_of_service),
                onClick = onOpenTerms,
            )
            SettingsDivider()
            SettingsActionRow(
                icon = KntIcons.DeleteForever,
                label = stringResource(Res.string.settings_delete_account_page),
                onClick = onOpenDeleteAccountPage,
            )
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    tint: Color? = null,
    supporting: String? = null,
    enabled: Boolean = true,
) {
    val c = KntTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = tint ?: c.textSecondary,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                color = tint ?: c.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    color = c.textMuted,
                    fontSize = 11.sp,
                )
            }
        }
        Icon(
            painterResource(KntIcons.ArrowForward),
            contentDescription = null,
            tint = c.textMuted,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun LicensesPage(
    includeDesktopOnlyLicenses: Boolean,
    onBack: () -> Unit,
    onSelect: (OssComponent) -> Unit,
) {
    val c = KntTheme.colors
    val components = remember(includeDesktopOnlyLicenses) {
        OssLicenses.components.filter { if (includeDesktopOnlyLicenses) !it.androidOnly else !it.desktopOnly }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsHeader(
            title = stringResource(Res.string.settings_oss_licenses),
            onBack = onBack,
        )
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .fillMaxSize(),
            ) {
                if (components.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(Res.string.settings_licenses_empty),
                            color = c.textSecondary,
                            fontSize = 13.sp,
                        )
                    }
                } else {
                    val licensesListState = rememberLazyListState()
                    LazyColumn(
                        state = licensesListState,
                        modifier = Modifier.weight(1f).fillMaxWidth().kntVerticalScrollbar(licensesListState),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = components,
                            key = { "${it.artifact}:${it.version}" },
                        ) { component ->
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier.fillMaxWidth().clickable { onSelect(component) },
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = component.name,
                                        color = c.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${component.artifact}:${component.version}",
                                        color = c.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = component.licenseIds.joinToString(", ") { OssLicenses.licenseName(it) },
                                        color = c.textMuted,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseDialog(component: OssComponent, onDismiss: () -> Unit) {
    val c = KntTheme.colors
    val platformActions = LocalPlatformActions.current
    val projectUrl = component.projectUrl?.trim()?.takeIf { it.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = component.name,
                    color = c.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${component.artifact}:${component.version}",
                    color = c.textMuted,
                    fontSize = 11.sp,
                )
            }
        },
        text = {
            val licenseScrollState = rememberScrollState()
            Column(
                modifier = Modifier.heightIn(max = 420.dp).kntVerticalScrollbar(licenseScrollState).verticalScroll(licenseScrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (projectUrl != null) {
                    Text(
                        text = projectUrl,
                        color = c.accentText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { platformActions.openLink(projectUrl) },
                    )
                }
                component.licenseIds.forEach { id ->
                    val license = OssLicenses.license(id) ?: return@forEach
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = license.name,
                            color = c.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = license.text,
                            color = c.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ui_close), color = c.accent)
            }
        },
    )
}
