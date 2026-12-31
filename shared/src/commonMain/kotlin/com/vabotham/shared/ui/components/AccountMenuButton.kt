package com.vabotham.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntIcons
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.onAccentColor
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Shared account avatar dropdown used by desktop, web and mobile top bars. */
@Composable
fun AccountMenuButton(
    userEmail: String,
    accountPortalUrl: String,
    boardAccent: Color,
    onOpenSettings: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val platformActions = LocalPlatformActions.current
    var expanded by remember { mutableStateOf(false) }
    val email = userEmail.trim()
    val portalBase = accountPortalUrl.trimEnd('/')
    val accountLabel = stringResource(Res.string.ui_account)

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(KntRadii.rPill))
                .clickable { expanded = true }
                .semantics { contentDescription = accountLabel }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape).background(boardAccent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = email.take(1).uppercase().ifEmpty { "K" },
                    color = onAccentColor(boardAccent),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = c.surface,
        ) {
            ScrollableDropdownContent {
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = email.ifBlank { stringResource(Res.string.ui_signed_in) },
                                color = c.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (email.isNotBlank()) {
                                Text(
                                    text = stringResource(Res.string.ui_signed_in),
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    },
                    onClick = {},
                )
                HorizontalDivider(color = c.borderSubtle)
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.settings_title), color = c.textPrimary) },
                    leadingIcon = { Icon(painterResource(KntIcons.Settings), contentDescription = null, tint = c.textSecondary) },
                    onClick = {
                        expanded = false
                        onOpenSettings()
                    },
                )
                if (portalBase.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.ui_security), color = c.textPrimary) },
                        leadingIcon = { Icon(painterResource(KntIcons.Security), contentDescription = null, tint = c.textSecondary) },
                        onClick = {
                            expanded = false
                            platformActions.openLink("$portalBase/user/security")
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.ui_edit_profile), color = c.textPrimary) },
                        leadingIcon = { Icon(painterResource(KntIcons.Person), contentDescription = null, tint = c.textSecondary) },
                        onClick = {
                            expanded = false
                            platformActions.openLink("$portalBase/user")
                        },
                    )
                }
                HorizontalDivider(color = c.borderSubtle)
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.ui_sign_out), color = c.dangerText) },
                    leadingIcon = {
                        Icon(
                            painterResource(KntIcons.Logout),
                            contentDescription = null,
                            tint = c.dangerText,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSignOut()
                    },
                )
            }
        }
    }
}
