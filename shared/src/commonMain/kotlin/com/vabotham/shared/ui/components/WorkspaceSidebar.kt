package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.Board
import com.vabotham.core.FocusTimerMachine
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntIcons
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Shared single full-width workspace navigation sidebar used by Desktop (fixed 248dp)
 * and Mobile/narrow Web (collapsible modal drawer). Neutral chrome only (FEAT-BOARD-05);
 * board theme accents appear strictly on each board row's prefix icon and active row.
 */
@Composable
fun WorkspaceSidebarContent(
    boards: List<Board>,
    activeBoardId: String?,
    agendaSelected: Boolean,
    agendaBadgeCount: Int,
    agendaHasOverdue: Boolean,
    focusSelected: Boolean,
    insightsSelected: Boolean,
    settingsSelected: Boolean,
    focusTimerActive: Boolean,
    focusRemainingSeconds: Int,
    isOffline: Boolean,
    lastSyncedAtMs: Long,
    showTooltips: Boolean,
    onCreateBoard: () -> Unit,
    onOpenAgenda: () -> Unit,
    onSelectBoard: (Board) -> Unit,
    onEditBoard: (Board) -> Unit,
    onOpenFocus: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(c.surface)
            .padding(vertical = 12.dp),
    ) {
        // Brand header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KntBrandMark(size = 28.dp)
            Text(
                text = stringResource(Res.string.app_name),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                letterSpacing = (-0.2).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(12.dp))

        // Primary Create Board action (neutral accent)
        Surface(
            shape = RoundedCornerShape(KntRadii.rMd),
            color = c.accentSoft,
            border = BorderStroke(1.dp, c.accent.copy(alpha = if (c.dark) 0.38f else 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(KntRadii.rMd))
                .clickable(onClick = onCreateBoard),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 12.dp),
            ) {
                val createTint = ensureAccentContrast(c.accent, c.accentSoft, 4.5f)
                Icon(
                    painter = painterResource(KntIcons.Add),
                    contentDescription = null,
                    tint = createTint,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(Res.string.ui_new_board),
                    color = createTint,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Pinned Agenda entry
        SidebarNavRow(
            icon = KntIcons.CalendarToday,
            label = stringResource(Res.string.agenda_title),
            selected = agendaSelected,
            onClick = onOpenAgenda,
            trailing = {
                if (agendaBadgeCount > 0) {
                    val badgeBg = if (agendaHasOverdue) c.danger else c.accent
                    BadgeDot(
                        text = if (agendaBadgeCount > 9) "9+" else "$agendaBadgeCount",
                        bg = badgeBg,
                    )
                    Spacer(Modifier.width(8.dp))
                }
            },
            modifier = Modifier.padding(horizontal = 10.dp),
        )

        Spacer(Modifier.height(4.dp))

        // Variable-height scrollable board list
        val boardsScrollState = rememberLazyListState()
        LazyColumn(
            state = boardsScrollState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .kntVerticalScrollbar(boardsScrollState),
            contentPadding = PaddingValues(vertical = 2.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(boards, key = { it.id }) { board ->
                val active = !agendaSelected && !focusSelected && !insightsSelected && !settingsSelected &&
                    board.id == activeBoardId
                val bAccent = parseHexColor(board.themeAccent, c.accent)
                val activeFill = blendOver(bAccent.copy(alpha = if (c.dark) 0.18f else 0.11f), c.surface)
                val activeBarColor = ensureAccentContrast(bAccent, activeFill, 3f)
                val activeTextColor = if (c.dark) Color.White else ensureAccentContrast(bAccent, activeFill, 4.5f)
                val tooltipText = if (board.description.isNotBlank()) {
                    "${board.name}\n${board.description}"
                } else {
                    board.name
                }
                val rowContent: @Composable () -> Unit = {
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = if (active) activeFill else Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(KntRadii.rMd))
                            .clickable { onSelectBoard(board) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.height(42.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight(0.62f)
                                    .clip(RoundedCornerShape(KntRadii.rPill))
                                    .background(if (active) activeBarColor else Color.Transparent),
                            )
                            Spacer(Modifier.width(9.dp))
                            LanePrefixIcon(
                                board.prefixMode,
                                board.iconKind,
                                board.iconValue,
                                bAccent,
                                iconSize = 16.dp,
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = board.name,
                                color = if (active) activeTextColor else c.textSecondary,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { onEditBoard(board) },
                                modifier = Modifier.size(42.dp),
                            ) {
                                Icon(
                                    painter = painterResource(KntIcons.Edit),
                                    contentDescription = stringResource(Res.string.action_edit_named, board.name),
                                    tint = c.textMuted,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
                if (showTooltips) {
                    DesktopRailTooltip(tooltipText) { rowContent() }
                } else {
                    rowContent()
                }
            }
        }

        HorizontalDivider(
            color = c.borderSubtle,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        // Bottom-pinned primary sections
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SidebarNavRow(
                icon = KntIcons.PlayArrow,
                label = stringResource(Res.string.rail_focus),
                selected = focusSelected,
                onClick = onOpenFocus,
                trailing = {
                    if (focusTimerActive) {
                        val timerBg = if (focusSelected) c.accentSoft else c.surface
                        Text(
                            text = FocusTimerMachine.formatMmSs(focusRemainingSeconds),
                            color = ensureAccentContrast(c.accent, timerBg, 4.5f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                },
            )
            SidebarNavRow(
                icon = KntIcons.BarChart,
                label = stringResource(Res.string.focus_nav_insights),
                selected = insightsSelected,
                onClick = onOpenInsights,
            )
            SidebarNavRow(
                icon = KntIcons.Settings,
                label = stringResource(Res.string.rail_settings),
                selected = settingsSelected,
                onClick = onOpenSettings,
            )
        }

        HorizontalDivider(
            color = c.borderSubtle,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        // Sync status footer (never displays user email or "Cloud")
        val syncIcon: DrawableResource = when {
            isOffline -> KntIcons.WifiOff
            lastSyncedAtMs <= 0L -> KntIcons.Sync
            else -> KntIcons.CloudDone
        }
        val syncTint = ensureAccentContrast(
            when {
                isOffline -> c.warning
                lastSyncedAtMs <= 0L -> c.textSecondary
                else -> c.success
            },
            c.surface,
            3f,
        )
        val syncLabel = when {
            isOffline -> stringResource(Res.string.ui_offline_read_only)
            lastSyncedAtMs <= 0L -> stringResource(Res.string.ui_syncing)
            else -> formatSyncStatus(lastSyncedAtMs)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                painter = painterResource(syncIcon),
                contentDescription = null,
                tint = syncTint,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = syncLabel,
                color = c.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SidebarNavRow(
    icon: DrawableResource,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    val c = KntTheme.colors
    val rowBg = if (selected) c.accentSoft else c.surface
    val activeAccent = ensureAccentContrast(c.accent, rowBg, 3f)
    Surface(
        shape = RoundedCornerShape(KntRadii.rMd),
        color = if (selected) c.accentSoft else Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KntRadii.rMd))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(42.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(0.62f)
                    .clip(RoundedCornerShape(KntRadii.rPill))
                    .background(if (selected) activeAccent else Color.Transparent),
            )
            Spacer(Modifier.width(9.dp))
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = if (selected) activeAccent else c.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = label,
                color = if (selected) c.textPrimary else c.textSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            trailing()
        }
    }
}
