package com.vabotham.shared.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.AgendaCard
import com.vabotham.core.AgendaReminder
import com.vabotham.core.AgendaResponse
import com.vabotham.core.LocalDateParts
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.UtcTime
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntMotion
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.contrastRatio
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntRadii
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class AgendaDisplayRow(
    val key: String,
    val card: AgendaCard? = null,
    val reminder: AgendaReminder? = null,
    val timeIso: String,
    val localDateKey: String,
    val overdue: Boolean,
)

private fun agendaDateKey(parts: LocalDateParts): String =
    "${parts.year}-${parts.month.toString().padStart(2, '0')}-${parts.day.toString().padStart(2, '0')}"

private fun agendaDateKey(parts: com.vabotham.core.LocalDateTimeParts): String =
    "${parts.year}-${parts.month.toString().padStart(2, '0')}-${parts.day.toString().padStart(2, '0')}"

private fun agendaIsoDateKey(isoDate: String): String = isoDate

private fun distinctCardCount(rows: List<AgendaDisplayRow>): Int =
    rows.mapNotNull { it.card?.card?.id ?: it.reminder?.reminder?.cardId }.distinct().size

private fun buildAgendaDisplayRows(agenda: AgendaResponse?, nowSecs: Long): List<AgendaDisplayRow> {
    if (agenda == null) return emptyList()
    val out = ArrayList<AgendaDisplayRow>()
    agenda.cards.forEach { item ->
        val due = item.card.dueAt ?: return@forEach
        val parts = UtcTime.utcIsoToLocalParts(due) ?: return@forEach
        val epoch = UtcTime.parseUtcEpochSecs(due) ?: nowSecs
        out += AgendaDisplayRow(
            key = "card:${item.card.id}",
            card = item,
            timeIso = due,
            localDateKey = agendaDateKey(parts),
            overdue = epoch < nowSecs,
        )
    }
    agenda.reminders.forEach { item ->
        val effective = item.reminder.snoozedUntil ?: item.reminder.triggerAt
        val parts = UtcTime.utcIsoToLocalParts(effective) ?: return@forEach
        val epoch = UtcTime.parseUtcEpochSecs(effective) ?: nowSecs
        out += AgendaDisplayRow(
            key = "reminder:${item.reminder.id}",
            reminder = item,
            timeIso = effective,
            localDateKey = agendaDateKey(parts),
            overdue = epoch < nowSecs,
        )
    }
    return out
}

/**
 * Total Agenda badge count matching the exact sum of the section headers shown in [AgendaView]
 * (per-bucket distinct tasks across Overdue + Today + Upcoming within 14 days).
 */
fun agendaDisplayCount(
    agenda: AgendaResponse?,
    today: LocalDateParts = UtcTime.nowLocalDateParts(),
    nowSecs: Long = UtcTime.nowEpochSeconds(),
): Int {
    if (agenda == null) return 0
    val todayKey = agendaDateKey(today)
    val maxUpcomingKey = agendaDateKey(UtcTime.addDaysToLocalDate(today, 14))
    val rows = buildAgendaDisplayRows(agenda, nowSecs)
    val overdueCount = distinctCardCount(rows.filter { it.overdue })
    val todayCount = distinctCardCount(rows.filter { !it.overdue && it.localDateKey == todayKey })
    val upcomingCount = distinctCardCount(rows.filter { !it.overdue && it.localDateKey > todayKey && it.localDateKey <= maxUpcomingKey })
    return overdueCount + todayCount + upcomingCount
}

/** Returns true when at least one Agenda item is overdue relative to [nowSecs]. */
fun agendaHasOverdue(
    agenda: AgendaResponse?,
    nowSecs: Long = UtcTime.nowEpochSeconds(),
): Boolean = buildAgendaDisplayRows(agenda, nowSecs).any { it.overdue }

@Composable
fun AgendaView(
    agenda: AgendaResponse?,
    loading: Boolean,
    error: String?,
    boardAccent: Color,
    readOnly: Boolean,
    onRetry: () -> Unit,
    onOpenCard: (boardId: String, cardId: String) -> Unit,
    onRescheduleToday: (AgendaCard) -> Unit,
    onMoveToDone: (AgendaCard, (Boolean) -> Unit) -> Unit,
    onSnoozeReminder: (String) -> Unit,
    onDismissReminder: (String) -> Unit,
    onBackToBoard: (() -> Unit)? = null,
    openingCard: Boolean = false,
) {
    val c = KntTheme.colors
    val nowSecs = UtcTime.nowEpochSeconds()
    val today = UtcTime.nowLocalDateParts()
    val todayKey = agendaDateKey(today)
    val tomorrowKey = agendaDateKey(UtcTime.addDaysToLocalDate(today, 1))
    val maxUpcomingKey = agendaDateKey(UtcTime.addDaysToLocalDate(today, 14))
    val expandedCutoffKey = agendaDateKey(UtcTime.addDaysToLocalDate(today, 7))
    var showLaterDays by remember { mutableStateOf(false) }

    val rows = remember(agenda, nowSecs) {
        buildAgendaDisplayRows(agenda, nowSecs)
    }
    val overdueRows = rows.filter { it.overdue }.sortedBy { it.timeIso }
    val todayRows = rows.filter { !it.overdue && it.localDateKey == todayKey }.sortedBy { it.timeIso }
    val upcomingRows = rows.filter {
        !it.overdue && it.localDateKey > todayKey && it.localDateKey <= maxUpcomingKey
    }.sortedBy { it.timeIso }
    val upcomingGroups = upcomingRows.groupBy { it.localDateKey }.entries.sortedBy { it.key }.associate { it.key to it.value }
    val upcomingGroupKeys = upcomingGroups.keys.toList()
    val visibleUpcomingKeys = if (showLaterDays) upcomingGroupKeys else upcomingGroupKeys.filter { it <= expandedCutoffKey }
    val hiddenLaterDays = upcomingGroupKeys.any { it > expandedCutoffKey }
    val isEmpty = agenda != null && overdueRows.isEmpty() && todayRows.isEmpty() && upcomingRows.isEmpty()

    val agendaScrollState = rememberScrollState()
    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .kntVerticalScrollbar(agendaScrollState)
                .verticalScroll(agendaScrollState)
                .padding(24.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
        val isWide = maxWidth >= 560.dp
        Column(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.agenda_title),
                        color = c.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (onBackToBoard != null) {
                    TextButton(onClick = onBackToBoard) {
                        Text(stringResource(Res.string.ui_back_to_board), color = boardAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (loading && agenda == null) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = boardAccent)
                }
            } else if (error != null && agenda == null) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rLg),
                    color = c.dangerSoft,
                    border = BorderStroke(1.dp, c.danger.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(error, color = c.dangerText, fontSize = 13.sp)
                        OutlinedButton(
                            onClick = onRetry,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(KntRadii.rMd),
                        ) {
                            Icon(painterResource(KntIcons.Refresh), contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(Res.string.ui_retry), color = c.textPrimary, fontSize = 12.sp)
                        }
                    }
                }
            } else if (isEmpty && error == null) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rXl),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(painterResource(KntIcons.CalendarToday), contentDescription = null, tint = boardAccent, modifier = Modifier.size(28.dp))
                        Text(stringResource(Res.string.agenda_empty), color = c.textSecondary, fontSize = 14.sp)
                    }
                }
            } else if (agenda != null) {
                if (error != null) {
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rLg),
                        color = c.warningSoft,
                        border = BorderStroke(1.dp, c.warning.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(error, color = c.warningText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = onRetry) {
                                Text(stringResource(Res.string.ui_retry), color = c.warningText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (agenda.hasMore) {
                    Text(stringResource(Res.string.agenda_truncated), color = c.textMuted, fontSize = 11.sp)
                }
                if (overdueRows.isNotEmpty()) {
                    AgendaSectionHeader(stringResource(Res.string.agenda_overdue), distinctCardCount(overdueRows), c.dangerText)
                    overdueRows.forEach { row ->
                        AgendaRow(
                            row = row,
                            boardAccent = boardAccent,
                            readOnly = readOnly,
                            overdue = true,
                            isWide = isWide,
                            onOpenCard = onOpenCard,
                            onRescheduleToday = onRescheduleToday,
                            onMoveToDone = onMoveToDone,
                            onSnoozeReminder = onSnoozeReminder,
                            onDismissReminder = onDismissReminder,
                        )
                    }
                }
                if (todayRows.isNotEmpty()) {
                    AgendaSectionHeader(stringResource(Res.string.ui_today), distinctCardCount(todayRows), c.textPrimary)
                    todayRows.forEach { row ->
                        AgendaRow(
                            row = row,
                            boardAccent = boardAccent,
                            readOnly = readOnly,
                            overdue = false,
                            isWide = isWide,
                            onOpenCard = onOpenCard,
                            onRescheduleToday = onRescheduleToday,
                            onMoveToDone = onMoveToDone,
                            onSnoozeReminder = onSnoozeReminder,
                            onDismissReminder = onDismissReminder,
                        )
                    }
                }
                if (upcomingRows.isNotEmpty()) {
                    AgendaSectionHeader(stringResource(Res.string.agenda_upcoming), distinctCardCount(upcomingRows), c.textPrimary)
                    visibleUpcomingKeys.forEach { dateKey ->
                        val label = when (dateKey) {
                            tomorrowKey -> stringResource(Res.string.agenda_tomorrow)
                            else -> formatDayWithWeekday(agendaIsoDateKey(dateKey))
                        }
                        Text(
                            label,
                            color = c.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        upcomingGroups[dateKey].orEmpty().forEach { row ->
                            AgendaRow(
                                row = row,
                                boardAccent = boardAccent,
                                readOnly = readOnly,
                                overdue = false,
                                isWide = isWide,
                                onOpenCard = onOpenCard,
                                onRescheduleToday = onRescheduleToday,
                                onMoveToDone = onMoveToDone,
                                onSnoozeReminder = onSnoozeReminder,
                                onDismissReminder = onDismissReminder,
                            )
                        }
                    }
                    if (hiddenLaterDays) {
                        TextButton(onClick = { showLaterDays = !showLaterDays }) {
                            Text(
                                if (showLaterDays) stringResource(Res.string.agenda_show_less) else stringResource(Res.string.agenda_show_later),
                                color = boardAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        }
        if (openingCard) {
            LinearProgressIndicator(
                color = boardAccent,
                trackColor = boardAccent.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun AgendaSectionHeader(title: String, count: Int, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text("$count", color = KntTheme.colors.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AgendaRow(
    row: AgendaDisplayRow,
    boardAccent: Color,
    readOnly: Boolean,
    overdue: Boolean,
    isWide: Boolean,
    onOpenCard: (String, String) -> Unit,
    onRescheduleToday: (AgendaCard) -> Unit,
    onMoveToDone: (AgendaCard, (Boolean) -> Unit) -> Unit,
    onSnoozeReminder: (String) -> Unit,
    onDismissReminder: (String) -> Unit,
) {
    val c = KntTheme.colors
    val card = row.card
    val reminder = row.reminder
    val timeParts = UtcTime.utcIsoToLocalParts(row.timeIso)
    val timeText = when {
        timeParts == null -> row.timeIso
        overdue -> formatLocalDateTimeAmPm(row.timeIso)
        else -> formatLocalTime12(timeParts.hour, timeParts.minute)
    }
    if (card != null) {
        val bAccent = parseHexColor(card.boardThemeAccent, boardAccent)
        val reducedMotion = KntTheme.reducedMotion
        val rowScope = rememberCoroutineScope()
        var completing by remember(card.card.id) { mutableStateOf(false) }
        val exitScale = remember(card.card.id) { Animatable(1f) }
        val exitAlpha = remember(card.card.id) { Animatable(1f) }
        LaunchedEffect(completing, card.laneIsDone) {
            if (!completing) return@LaunchedEffect
            if (card.laneIsDone) {
                completing = false
                exitScale.snapTo(1f)
                exitAlpha.snapTo(1f)
                return@LaunchedEffect
            }
            if (!reducedMotion) {
                val spec = KntMotion.tweenSpec<Float>(KntMotion.quickMs)
                coroutineScope {
                    launch { exitScale.animateTo(0.97f, spec) }
                    launch { exitAlpha.animateTo(0.45f, spec) }
                }
            }
        }
        val openLabel = stringResource(Res.string.agenda_open_card)
        Surface(
            shape = RoundedCornerShape(KntRadii.rLg),
            color = if (overdue) c.dangerSoft.copy(alpha = 0.45f) else c.surface,
            border = BorderStroke(1.dp, if (overdue) c.danger.copy(alpha = 0.45f) else c.border),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = exitScale.value
                    scaleY = exitScale.value
                    alpha = exitAlpha.value
                }
                .clickable(enabled = !completing, onClickLabel = openLabel) {
                    onOpenCard(card.card.boardId, card.card.id)
                },
        ) {
            val cardDetails: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    modifier = mod,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanePrefixIcon(
                            card.boardPrefixMode,
                            card.boardIconKind,
                            card.boardIconValue,
                            bAccent,
                            iconSize = 16.dp,
                        )
                        Text(
                            card.card.title,
                            color = c.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!isWide) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(painterResource(KntIcons.Schedule), contentDescription = null, tint = if (overdue) c.dangerText else c.textMuted, modifier = Modifier.size(14.dp))
                            Text(timeText, color = if (overdue) c.dangerText else c.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            card.boardName,
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = c.surfaceAlt,
                            border = BorderStroke(1.dp, c.border),
                        ) {
                            Text(
                                card.laneName,
                                color = c.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        if (card.reminders.any { it.deletedAt == null && it.dismissedAt == null }) {
                            Icon(painterResource(KntIcons.NotificationsActive), contentDescription = null, tint = boardAccent, modifier = Modifier.size(13.dp))
                        }
                        card.tags.take(2).forEach { tag ->
                            val tagColor = parseHexColor(tag.color, boardAccent)
                            Surface(shape = RoundedCornerShape(KntRadii.rPill), color = tagColor.copy(alpha = 0.16f)) {
                                Text(
                                    tag.name,
                                    color = c.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (overdue) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                enabled = !readOnly && !completing,
                                onClick = { onRescheduleToday(card) },
                                border = BorderStroke(1.dp, c.border),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(Res.string.agenda_reschedule_today), color = c.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            if (card.doneLaneId != null && !card.laneIsDone) {
                                OutlinedButton(
                                    enabled = !readOnly && !completing,
                                    onClick = {
                                        if (completing) return@OutlinedButton
                                        completing = true
                                        onMoveToDone(card) {
                                            rowScope.launch {
                                                completing = false
                                                exitScale.snapTo(1f)
                                                exitAlpha.snapTo(1f)
                                            }
                                        }
                                    },
                                    border = BorderStroke(1.dp, c.border),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(stringResource(Res.string.agenda_move_to_done), color = c.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.width(136.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(painterResource(KntIcons.Schedule), contentDescription = null, tint = if (overdue) c.dangerText else c.textMuted, modifier = Modifier.size(14.dp))
                        Text(timeText, color = if (overdue) c.dangerText else c.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    VerticalDivider(color = c.borderSubtle, modifier = Modifier.fillMaxHeight())
                    cardDetails(Modifier.weight(1f))
                }
            } else {
                cardDetails(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }
    } else if (reminder != null) {
        val bAccent = parseHexColor(reminder.boardThemeAccent, boardAccent)
        val rem = reminder.reminder
        val openLabel = stringResource(Res.string.agenda_open_card)
        Surface(
            shape = RoundedCornerShape(KntRadii.rLg),
            color = if (overdue) c.dangerSoft.copy(alpha = 0.45f) else c.surface,
            border = BorderStroke(1.dp, if (overdue) c.danger.copy(alpha = 0.45f) else c.border),
            modifier = Modifier.fillMaxWidth().clickable(onClickLabel = openLabel) {
                onOpenCard(rem.boardId.orEmpty(), rem.cardId)
            },
        ) {
            val reminderDetails: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    modifier = mod,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LanePrefixIcon(
                            reminder.boardPrefixMode,
                            reminder.boardIconKind,
                            reminder.boardIconValue,
                            bAccent,
                            iconSize = 16.dp,
                        )
                        Text(
                            rem.cardTitle?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.agenda_untitled_card),
                            color = c.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!isWide) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(painterResource(KntIcons.NotificationsActive), contentDescription = null, tint = if (overdue) c.dangerText else boardAccent, modifier = Modifier.size(14.dp))
                            Text(timeText, color = if (overdue) c.dangerText else c.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            reminder.boardName,
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (reminder.laneName.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rPill),
                                color = c.surfaceAlt,
                                border = BorderStroke(1.dp, c.border),
                            ) {
                                Text(
                                    reminder.laneName,
                                    color = c.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = bAccent.copy(alpha = 0.14f),
                        ) {
                            Text(
                                repeatRuleLabel(rem.repeatRule),
                                color = c.textPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (UtcTime.isReminderDue(rem)) {
                            OutlinedButton(
                                enabled = !readOnly,
                                onClick = { onSnoozeReminder(rem.id) },
                                border = BorderStroke(1.dp, c.border),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(Res.string.ui_10_min), color = c.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        val buttonContent = if (contrastRatio(Color.White, bAccent) >= contrastRatio(Color.Black, bAccent)) Color.White else Color.Black
                        Button(
                            enabled = !readOnly,
                            onClick = { onDismissReminder(rem.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = bAccent, contentColor = buttonContent),
                            shape = RoundedCornerShape(KntRadii.rMd),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(reminderDismissLabel(rem.repeatRule), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.width(136.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(painterResource(KntIcons.NotificationsActive), contentDescription = null, tint = if (overdue) c.dangerText else boardAccent, modifier = Modifier.size(14.dp))
                        Text(timeText, color = if (overdue) c.dangerText else c.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    VerticalDivider(color = c.borderSubtle, modifier = Modifier.fillMaxHeight())
                    reminderDetails(Modifier.weight(1f))
                }
            } else {
                reminderDetails(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }
    }
}
