package com.vabotham.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.platform.appConsentPromptSeen
import com.vabotham.shared.platform.applyNotificationsEnabled
import com.vabotham.shared.platform.markAppConsentPromptSeen
import com.vabotham.shared.platform.notificationsEffectivelyEnabled
import com.vabotham.shared.platform.setAppNotificationsEnabled
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** One-time per-account first workspace prompt for notifications and explicit crash-report consent. */
@Composable
fun FirstRunConsentHost(
    accountKey: String,
    onFlushDiagnostics: () -> Unit,
    onNotificationsEnabledChanged: (Boolean) -> Unit,
) {
    val platformActions = LocalPlatformActions.current
    if (accountKey.isBlank()) return
    // 0 = loading persisted prompt state, 1 = hidden, 2 = visible.
    var promptState by rememberSaveable(accountKey) { mutableIntStateOf(0) }
    LaunchedEffect(accountKey) {
        if (promptState == 0) {
            val seen = withContext(Dispatchers.Default) { appConsentPromptSeen() }
            promptState = if (seen) 1 else 2
        }
    }
    if (promptState != 2) return
    val c = KntTheme.colors
    var notificationsOn by rememberSaveable(accountKey) { mutableStateOf(true) }
    var crashReportsOn by rememberSaveable(accountKey) { mutableStateOf(ClientDiagnostics.isEnabled()) }
    var busy by remember { mutableStateOf(false) }
    var awaitingResult by rememberSaveable(accountKey) { mutableStateOf(false) }
    var awaitingFromCompletion by rememberSaveable(accountKey) { mutableStateOf(-1L) }

    fun finish(crashEnabled: Boolean, notificationsApplied: Boolean) {
        if (promptState != 2) return
        busy = false
        awaitingResult = false
        markAppConsentPromptSeen()
        ClientDiagnostics.setEnabled(crashEnabled)
        if (crashEnabled) onFlushDiagnostics()
        onNotificationsEnabledChanged(notificationsApplied)
        promptState = 1
    }

    fun decline() {
        if (busy || awaitingResult) return
        setAppNotificationsEnabled(false)
        ClientDiagnostics.setEnabled(false)
        markAppConsentPromptSeen()
        onNotificationsEnabledChanged(false)
        promptState = 1
    }

    fun confirm() {
        if (busy || awaitingResult) return
        val crash = crashReportsOn
        busy = true
        awaitingResult = true
        awaitingFromCompletion = platformActions.notificationRequestCompletions?.value ?: -1L
        applyNotificationsEnabled(notificationsOn, platformActions) { applied ->
            finish(crash, applied)
        }
    }

    val completions = platformActions.notificationRequestCompletions
    if (completions != null) {
        val completion by completions.collectAsState()
        LaunchedEffect(completion, awaitingResult) {
            if (awaitingResult && completion > awaitingFromCompletion) {
                val applied = withContext(Dispatchers.Default) {
                    notificationsEffectivelyEnabled(platformActions)
                }
                finish(crashReportsOn, applied)
            }
        }
    }

    val controlsEnabled = !busy && !awaitingResult
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        containerColor = c.surface,
        titleContentColor = c.textPrimary,
        textContentColor = c.textPrimary,
        title = {
            Text(
                stringResource(Res.string.privacy_prompt_title),
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
        },
        text = {
            val consentScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .kntVerticalScrollbar(consentScrollState)
                    .verticalScroll(consentScrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(Res.string.privacy_prompt_body),
                    color = c.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                ConsentToggleRow(
                    title = stringResource(Res.string.settings_enable_notifications),
                    body = stringResource(Res.string.settings_notifications_body),
                    checked = notificationsOn,
                    enabled = controlsEnabled,
                    onCheckedChange = { notificationsOn = it },
                )
                ConsentToggleRow(
                    title = stringResource(Res.string.settings_share_metrics),
                    body = stringResource(Res.string.diagnostics_opt_in_note),
                    checked = crashReportsOn,
                    enabled = controlsEnabled,
                    onCheckedChange = { crashReportsOn = it },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = controlsEnabled, onClick = ::confirm) {
                Text(stringResource(Res.string.privacy_prompt_continue), color = c.accentText, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                enabled = controlsEnabled,
                onClick = ::decline,
            ) {
                Text(stringResource(Res.string.privacy_prompt_not_now), color = c.textSecondary)
            }
        },
    )
}

@Composable
private fun ConsentToggleRow(
    title: String,
    body: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = KntTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(body, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = c.accent),
        )
    }
}
