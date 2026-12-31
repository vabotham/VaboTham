package com.vabotham.shared.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.components.formatSyncStatus
import com.vabotham.shared.ui.components.formatSyncTimeShort
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntRadii

/**
 * Persistent primary navigation rail (Rail #1) pinned to the left edge of Linux desktop.
 * Width and active/item structure follow FEAT-BOARD-01; Panel #2 content is owned by the caller.
 */
@Composable
fun DesktopNavigationRail(
    panelExpanded: Boolean,
    onTogglePanel: () -> Unit,
    railSection: DesktopRailSection,
    showSettingsPage: Boolean,
    onSelectBoards: () -> Unit,
    onSelectFocus: () -> Unit,
    onOpenSettings: () -> Unit,
    focusTimerActive: Boolean,
    isOffline: Boolean,
    lastSyncedAtMs: Long,
    boardAccent: Color,
) {
    val c = KntTheme.colors
    val menuTooltip = if (panelExpanded) {
        stringResource(Res.string.ui_hide_sidebar)
    } else {
        stringResource(Res.string.ui_show_sidebar)
    }
    val focusTooltip = stringResource(Res.string.ui_focus_session)
    val settingsTooltip = stringResource(Res.string.settings_title)
    val syncLabel = when {
        isOffline -> stringResource(Res.string.rail_offline)
        lastSyncedAtMs <= 0L -> stringResource(Res.string.rail_syncing)
        else -> formatSyncTimeShort(lastSyncedAtMs)
    }
    val syncTooltip = when {
        isOffline -> stringResource(Res.string.ui_offline_read_only)
        lastSyncedAtMs <= 0L -> stringResource(Res.string.ui_syncing)
        else -> formatSyncStatus(lastSyncedAtMs)
    }
    val syncIcon: DrawableResource = when {
        isOffline -> KntIcons.WifiOff
        lastSyncedAtMs <= 0L -> KntIcons.Sync
        else -> KntIcons.CloudDone
    }
    val syncTint = when {
        isOffline -> c.warning
        lastSyncedAtMs <= 0L -> c.textSecondary
        else -> c.success
    }

    Column(
        modifier = Modifier
            .width(72.dp)
            .fillMaxHeight()
            .background(c.surface)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DesktopRailTooltip(menuTooltip) {
            IconButton(onClick = onTogglePanel, modifier = Modifier.size(44.dp)) {
                Icon(
                    painterResource(if (panelExpanded) KntIcons.LeftPanelClose else KntIcons.LeftPanelOpen),
                    contentDescription = menuTooltip,
                    tint = c.textSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        DesktopRailItem(
            icon = KntIcons.ViewKanban,
            label = stringResource(Res.string.nav_boards),
            tooltip = stringResource(Res.string.nav_boards),
            selected = !showSettingsPage && railSection == DesktopRailSection.Boards,
            onClick = onSelectBoards,
            accentColor = boardAccent,
        )
        Spacer(Modifier.height(6.dp))
        DesktopRailItem(
            icon = KntIcons.PlayCircle,
            label = stringResource(Res.string.rail_focus),
            tooltip = focusTooltip,
            selected = !showSettingsPage && railSection == DesktopRailSection.Focus,
            onClick = onSelectFocus,
            showIndicator = focusTimerActive,
            indicatorColor = if (c.dark) c.accentText else c.accent,
            accentColor = boardAccent,
        )

        Spacer(Modifier.weight(1f))

        DesktopRailItem(
            icon = syncIcon,
            label = syncLabel,
            tooltip = syncTooltip,
            selected = false,
            onClick = null,
            iconTintOverride = syncTint,
            accentColor = boardAccent,
        )
        Spacer(Modifier.height(6.dp))
        DesktopRailItem(
            icon = KntIcons.Settings,
            label = stringResource(Res.string.rail_settings),
            tooltip = settingsTooltip,
            selected = showSettingsPage,
            onClick = onOpenSettings,
            accentColor = boardAccent,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopRailTooltip(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip {
                Text(text = text, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        },
        state = rememberTooltipState(),
    ) {
        content()
    }
}

@Composable
private fun DesktopRailItem(
    icon: DrawableResource,
    label: String,
    tooltip: String,
    selected: Boolean,
    onClick: (() -> Unit)?,
    showIndicator: Boolean = false,
    indicatorColor: Color = Color.Unspecified,
    iconTintOverride: Color? = null,
    accentColor: Color,
) {
    val c = KntTheme.colors
    val shape = RoundedCornerShape(KntRadii.rLg)
    val itemModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 5.dp, vertical = 2.dp)
    val selectedFill = blendOver(accentColor.copy(alpha = if (c.dark) 0.18f else 0.11f), c.surface)
    val selectedBorder = accentColor.copy(alpha = if (c.dark) 0.55f else 0.42f)
    val selectedIconTint = ensureAccentContrast(accentColor, selectedFill, 3f)
    val resolvedIconTint = when {
        iconTintOverride != null -> ensureAccentContrast(iconTintOverride, c.surface, 3f)
        selected -> selectedIconTint
        else -> c.textSecondary
    }
    val resolvedIndicatorColor = ensureAccentContrast(
        indicatorColor.takeIf { it != Color.Unspecified } ?: c.accent,
        if (selected) selectedFill else c.surface,
        3f,
    )
    DesktopRailTooltip(tooltip) {
        Surface(
            shape = shape,
            color = if (selected) selectedFill else Color.Transparent,
            border = if (selected) BorderStroke(1.dp, selectedBorder) else null,
            modifier = itemModifier.then(
                if (onClick != null) {
                    Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick)
                } else {
                    Modifier.clearAndSetSemantics { contentDescription = tooltip }
                },
            ),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        tint = resolvedIconTint,
                        modifier = Modifier.size(22.dp),
                    )
                    if (showIndicator) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(resolvedIndicatorColor),
                        )
                    }
                }
                Text(
                    text = label,
                    color = if (selected) c.textPrimary else c.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
