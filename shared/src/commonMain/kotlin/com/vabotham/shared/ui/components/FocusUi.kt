package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.vabotham.core.Board
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusDayStat
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusSessionSegment
import com.vabotham.core.FocusState
import com.vabotham.core.FocusStats
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.LocalDateParts
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.shared.data.FocusTimerCacheRecord
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.resources.*
import com.vabotham.shared.state.FocusUiSnapshot
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.toUiMessage
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.contrastRatio
import com.vabotham.shared.ui.theme.ensureAccentContrast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes

enum class FocusView { Session, Insights }

private enum class InsightsTab { Overview, History }

private enum class FocusTaskFilter { DueToday, InProgress, Recent, All }

data class FocusCardOption(
    val id: String,
    val boardId: String = "",
    val title: String,
    val boardName: String,
    val boardThemeAccent: String?,
    val boardPrefixMode: String,
    val boardIconKind: String?,
    val boardIconValue: String?,
    val laneName: String,
    val laneIsDone: Boolean,
    val dueAt: String?,
    val checklistDone: Int,
    val checklistTotal: Int,
    val pastFocusedSeconds: Int,
    val lastFocusedAt: String?,
)

fun buildFocusCardOptionsFromItems(items: List<FocusCardItem>): List<FocusCardOption> =
    items.map { item ->
        FocusCardOption(
            id = item.id,
            boardId = item.boardId,
            title = item.title,
            boardName = item.boardName,
            boardThemeAccent = item.boardThemeAccent,
            boardPrefixMode = item.boardPrefixMode,
            boardIconKind = item.boardIconKind,
            boardIconValue = item.boardIconValue,
            laneName = item.laneName,
            laneIsDone = item.laneIsDone,
            dueAt = item.dueAt,
            checklistDone = item.checklistDone,
            checklistTotal = item.checklistTotal,
            pastFocusedSeconds = item.pastFocusedSeconds,
            lastFocusedAt = item.lastFocusedAt,
        )
    }

@Composable
private fun FocusBoardFilterBar(
    boards: List<Board>,
    selectedBoardId: String?,
    accent: Color,
    onSelectBoard: (String?) -> Unit,
) {
    if (boards.isEmpty()) return
    val c = KntTheme.colors
    val filterScrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .kntHorizontalScrollbar(filterScrollState)
            .horizontalScroll(filterScrollState)
            .padding(bottom = if (filterScrollState.maxValue in 1 until Int.MAX_VALUE) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val allSelected = selectedBoardId.isNullOrBlank()
        Surface(
            shape = RoundedCornerShape(KntRadii.rPill),
            color = if (allSelected) c.accentSoft else c.surfaceAlt,
            border = BorderStroke(1.dp, if (allSelected) accent else c.border),
            modifier = Modifier.clickable { onSelectBoard(null) },
        ) {
            Text(
                stringResource(Res.string.focus_all_boards),
                color = if (allSelected) c.textPrimary else c.textSecondary,
                fontSize = 12.sp,
                fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        boards.forEach { board ->
            val selected = selectedBoardId == board.id
            val bAccent = parseHexColor(board.themeAccent, c.accent)
            Surface(
                shape = RoundedCornerShape(KntRadii.rPill),
                color = if (selected) c.accentSoft else c.surfaceAlt,
                border = BorderStroke(1.dp, if (selected) bAccent else c.border),
                modifier = Modifier.clickable { onSelectBoard(board.id) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LanePrefixIcon(board.prefixMode, board.iconKind, board.iconValue, bAccent, iconSize = 12.dp)
                    Text(
                        board.name,
                        color = if (selected) c.textPrimary else c.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun localDateKey(parts: LocalDateParts): String =
    "${parts.year}-${parts.month.toString().padStart(2, '0')}-${parts.day.toString().padStart(2, '0')}"

private fun localDateKeyFromIso(iso: String): String? {
    val parts = UtcTime.utcIsoToLocalParts(iso) ?: return null
    return "${parts.year}-${parts.month.toString().padStart(2, '0')}-${parts.day.toString().padStart(2, '0')}"
}

@Composable
private fun formatEndsAtLocal(remainingSeconds: Int, nowEpochSecs: Long = UtcTime.nowEpochSeconds()): String {
    val endEpoch = nowEpochSecs + remainingSeconds.coerceAtLeast(0).toLong()
    val endIso = UtcTime.formatUtcIsoEpoch(endEpoch)
    val parts = UtcTime.utcIsoToLocalParts(endIso) ?: return ""
    return formatLocalTime12(parts.hour, parts.minute)
}

@Composable
internal fun formatDuration(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    return when {
        h > 0 && m > 0 -> stringResource(Res.string.duration_hours_minutes_short, h, m)
        h > 0 -> stringResource(Res.string.duration_hours_short, h)
        else -> stringResource(Res.string.duration_minutes_short, m)
    }
}

private fun accessibleOn(bg: Color): Color =
    if (contrastRatio(Color.White, bg) >= contrastRatio(Color.Black, bg)) Color.White else Color.Black

@Composable
fun FocusRecoveredDialog(
    record: FocusTimerCacheRecord,
    boardAccent: Color,
    onResume: () -> Unit,
    onSaveElapsed: () -> Unit,
    onDiscard: () -> Unit,
) {
    val c = KntTheme.colors
    val focused = record.focusedSeconds.coerceAtLeast((record.plannedSeconds - record.remainingSeconds).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = {},
        containerColor = c.surface,
        title = { Text(stringResource(Res.string.ui_resume_focus_session), color = c.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(record.cardTitle.ifBlank { stringResource(Res.string.ui_focus_session) }, color = c.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    stringResource(Res.string.focus_recovered_saved, formatDuration(focused), formatDuration(record.plannedSeconds)),
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
                Text(stringResource(Res.string.focus_recovered_resume, FocusTimerMachine.formatMmSs(record.remainingSeconds)), color = c.textMuted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onResume,
                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = accessibleOn(boardAccent)),
                shape = RoundedCornerShape(KntRadii.rMd),
            ) { Text(stringResource(Res.string.ui_resume)) }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (focused >= 60) {
                    TextButton(onClick = onSaveElapsed) { Text(stringResource(Res.string.ui_save_elapsed), color = c.successText) }
                }
                TextButton(onClick = onDiscard) { Text(stringResource(Res.string.ui_discard), color = c.dangerText) }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusSessionView(
    focus: FocusUiSnapshot,
    boardAccent: Color,
    cards: List<FocusCardOption>,
    focusCardsLoading: Boolean = false,
    focusCardsError: UiMessage? = null,
    onRetryCards: (() -> Unit)? = null,
    focusCardsHasMore: Boolean = false,
    focusCardsLoadingMore: Boolean = false,
    onLoadMoreCards: (() -> Unit)? = null,
    boards: List<Board> = emptyList(),
    selectedBoardFilterId: String? = null,
    onSelectBoardFilter: ((String?) -> Unit)? = null,
    preselectedCardId: String? = null,
    preselectedMinutes: Int? = null,
    onStartFocus: (cardId: String, cardTitle: String, durationSeconds: Int) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onExtend5m: () -> Unit = {},
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
    onBackToBoard: () -> Unit,
) {
    val c = KntTheme.colors
    val maxMinutes = (Validation.MAX_FOCUS_SECONDS / 60).coerceAtLeast(1)
    var nowTickSecs by remember { mutableStateOf(UtcTime.nowEpochSeconds()) }
    LaunchedEffect(focus.state) {
        if (focus.state == FocusState.Idle) {
            while (true) {
                delay(30_000L)
                nowTickSecs = UtcTime.nowEpochSeconds()
            }
        }
    }

    val todayKey = localDateKey(UtcTime.nowLocalDateParts())
    var selectedCardId by rememberSaveable(preselectedCardId) {
        mutableStateOf(preselectedCardId?.takeIf { id -> cards.any { it.id == id } }.orEmpty())
    }
    var preselectApplied by rememberSaveable(preselectedCardId) {
        mutableStateOf(preselectedCardId != null && cards.any { it.id == preselectedCardId })
    }
    var durationMinutes by rememberSaveable(preselectedMinutes) {
        mutableIntStateOf((preselectedMinutes ?: 25).coerceIn(1, maxMinutes))
    }
    var customMinutesText by rememberSaveable(preselectedMinutes) {
        mutableStateOf(durationMinutes.toString())
    }
    val customError = customMinutesText.isNotEmpty() &&
        (customMinutesText.toIntOrNull() !in 1..maxMinutes)
    val customLabel = stringResource(Res.string.focus_custom_duration)
    val customErrorMsg = stringResource(Res.string.err_validation)
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(FocusTaskFilter.All) }
    var showTaskPicker by remember { mutableStateOf(false) }

    LaunchedEffect(cards, preselectedCardId) {
        if (!preselectApplied && preselectedCardId != null && cards.any { it.id == preselectedCardId }) {
            selectedCardId = preselectedCardId
            preselectApplied = true
        } else if (selectedCardId.isNotEmpty() && cards.none { it.id == selectedCardId }) {
            selectedCardId = ""
        }
    }

    val selectedOption = cards.firstOrNull { it.id == selectedCardId }
    val startSelectedSession = {
        val selected = selectedOption
        if (selected != null) {
            val finalMinutes = (customMinutesText.toIntOrNull() ?: durationMinutes).coerceIn(1, maxMinutes)
            durationMinutes = finalMinutes
            customMinutesText = finalMinutes.toString()
            onStartFocus(selected.id, selected.title, finalMinutes * 60)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 700.dp
        val outerPad = if (isWide) 24.dp else 16.dp
        val sessionScrollState = rememberScrollState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kntVerticalScrollbar(sessionScrollState)
                .verticalScroll(sessionScrollState)
                .padding(outerPad),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 580.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.focus_nav_session), color = c.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(Res.string.ui_one_task_at_a_time), color = c.textSecondary, fontSize = 13.sp)
                    }
                    TextButton(onClick = onBackToBoard) {
                        Text(
                            stringResource(Res.string.ui_back_to_board),
                            color = ensureAccentContrast(boardAccent, c.bg, 4.5f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                if (focus.state == FocusState.Idle) {
                    val filteredCards = remember(cards, searchQuery, activeFilter, todayKey) {
                        val q = searchQuery.trim().lowercase()
                        cards.filter { option ->
                            val matchesQuery = q.isEmpty() ||
                                option.title.lowercase().contains(q) ||
                                option.laneName.lowercase().contains(q) ||
                                option.boardName.lowercase().contains(q)
                            val matchesFilter = when (activeFilter) {
                                FocusTaskFilter.DueToday -> {
                                    val dueKey = option.dueAt?.let(::localDateKeyFromIso)
                                    dueKey != null && dueKey <= todayKey && !option.laneIsDone
                                }
                                FocusTaskFilter.InProgress -> !option.laneIsDone
                                FocusTaskFilter.Recent -> option.lastFocusedAt != null || option.pastFocusedSeconds > 0
                                FocusTaskFilter.All -> true
                            }
                            matchesQuery && matchesFilter
                        }.let { list ->
                            if (activeFilter == FocusTaskFilter.Recent) {
                                list.sortedByDescending { it.lastFocusedAt.orEmpty() }
                            } else {
                                list
                            }
                        }
                    }

                    val endsAtLabel = formatEndsAtLocal(durationMinutes * 60, nowTickSecs)

                    // Single clean timer card with inline task search dropdown above Start CTA
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rXl),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val track = c.surfaceAlt
                                Canvas(modifier = Modifier.size(if (isWide) 168.dp else 148.dp)) {
                                    val stroke = 11.dp.toPx()
                                    drawArc(
                                        color = track,
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    )
                                    drawArc(
                                        color = boardAccent.copy(alpha = 0.85f),
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        FocusTimerMachine.formatMmSs(durationMinutes * 60),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = if (isWide) 32.sp else 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.textPrimary,
                                    )
                                    if (endsAtLabel.isNotBlank()) {
                                        Text(
                                            stringResource(Res.string.focus_ends_at, endsAtLabel),
                                            color = c.textMuted,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(15, 25, 45, 60).forEach { mins ->
                                    val selected = durationMinutes == mins
                                    Surface(
                                        shape = RoundedCornerShape(KntRadii.rPill),
                                        color = if (selected) c.accentSoft else c.surfaceAlt,
                                        border = BorderStroke(1.dp, if (selected) boardAccent else c.border),
                                        modifier = Modifier.clickable {
                                            durationMinutes = mins
                                            customMinutesText = mins.toString()
                                        },
                                    ) {
                                        Text(
                                            stringResource(Res.string.duration_minutes_short, mins),
                                            color = if (selected) c.textPrimary else c.textSecondary,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                var customFocused by remember { mutableStateOf(false) }
                                val decEnabled = durationMinutes > 1
                                val incEnabled = durationMinutes < maxMinutes
                                val decLabel = stringResource(Res.string.focus_decrease_5m)
                                val incLabel = stringResource(Res.string.focus_increase_5m)
                                // Keep the visible pill compact (122dp x 36dp) while giving − / + full 44dp x 48dp hit targets.
                                Box(contentAlignment = Alignment.Center) {
                                    Surface(
                                        shape = RoundedCornerShape(KntRadii.rMd),
                                        color = c.surfaceAlt,
                                        border = BorderStroke(
                                            width = if (customFocused || customError) 1.5.dp else 1.dp,
                                            color = when {
                                                customError -> c.dangerText
                                                customFocused -> boardAccent
                                                else -> c.border
                                            },
                                        ),
                                        modifier = Modifier.height(36.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .width(34.dp)
                                                    .fillMaxHeight(),
                                            ) {
                                                Icon(
                                                    painterResource(KntIcons.Remove),
                                                    contentDescription = null,
                                                    tint = if (decEnabled) c.textPrimary else c.textMuted,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(1.dp)
                                                    .height(20.dp)
                                                    .background(c.border),
                                            )
                                            Spacer(Modifier.width(52.dp))
                                            Box(
                                                modifier = Modifier
                                                    .width(1.dp)
                                                    .height(20.dp)
                                                    .background(c.border),
                                            )
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .width(34.dp)
                                                    .fillMaxHeight(),
                                            ) {
                                                Icon(
                                                    painterResource(KntIcons.Add),
                                                    contentDescription = null,
                                                    tint = if (incEnabled) c.textPrimary else c.textMuted,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(44.dp)
                                                .fillMaxHeight()
                                                .clickable(enabled = decEnabled, role = Role.Button) {
                                                    durationMinutes = (durationMinutes - 5).coerceIn(1, maxMinutes)
                                                    customMinutesText = durationMinutes.toString()
                                                }
                                                .semantics {
                                                    contentDescription = decLabel
                                                    role = Role.Button
                                                },
                                        )
                                        BasicTextField(
                                            value = customMinutesText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(3)
                                                customMinutesText = digits
                                                val parsed = digits.toIntOrNull()
                                                if (parsed != null && parsed in 1..maxMinutes) {
                                                    durationMinutes = parsed
                                                }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                color = if (customError) c.dangerText else c.textPrimary,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontFamily = FontFamily.Monospace,
                                                textAlign = TextAlign.Center,
                                            ),
                                            cursorBrush = SolidColor(if (customError) c.dangerText else boardAccent),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            decorationBox = { innerTextField ->
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(horizontal = 4.dp),
                                                ) {
                                                    innerTextField()
                                                }
                                            },
                                            modifier = Modifier
                                                .width(52.dp)
                                                .fillMaxHeight()
                                                .onFocusChanged { customFocused = it.isFocused }
                                                .semantics {
                                                    contentDescription = customLabel
                                                    if (customError) error(customErrorMsg)
                                                },
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(44.dp)
                                                .fillMaxHeight()
                                                .clickable(enabled = incEnabled, role = Role.Button) {
                                                    durationMinutes = (durationMinutes + 5).coerceIn(1, maxMinutes)
                                                    customMinutesText = durationMinutes.toString()
                                                }
                                                .semantics {
                                                    contentDescription = incLabel
                                                    role = Role.Button
                                                },
                                        )
                                    }
                                }
                                Text(
                                    customLabel,
                                    color = if (customError) c.dangerText else c.textMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            // Searchable task dropdown (empty by default; pre-fills only via Repeat/Card Detail)
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = c.surfaceAlt,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !((focusCardsLoading || focusCardsError != null) && cards.isEmpty())) { showTaskPicker = true },
                            ) {
                                if (focusCardsLoading && cards.isEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(color = boardAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        Text(stringResource(Res.string.ui_loading), color = c.textSecondary, fontSize = 13.sp)
                                    }
                                } else if (focusCardsError != null && cards.isEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            localizedUiMessage(focusCardsError),
                                            color = c.dangerText,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (onRetryCards != null) {
                                            TextButton(onClick = onRetryCards) {
                                                Text(stringResource(Res.string.ui_retry), color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val selAccent = selectedOption?.let { parseHexColor(it.boardThemeAccent, boardAccent) } ?: boardAccent
                                        if (selectedOption != null) {
                                            LanePrefixIcon(
                                                selectedOption.boardPrefixMode,
                                                selectedOption.boardIconKind,
                                                selectedOption.boardIconValue,
                                                selAccent,
                                                iconSize = 15.dp,
                                            )
                                        } else {
                                            Icon(
                                                painterResource(KntIcons.Search),
                                                contentDescription = null,
                                                tint = c.textMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                selectedOption?.title ?: stringResource(Res.string.focus_choose_task),
                                                color = if (selectedOption != null) c.textPrimary else c.textSecondary,
                                                fontSize = 13.sp,
                                                fontWeight = if (selectedOption != null) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (selectedOption != null) {
                                                val metaParts = buildList {
                                                    if (selectedBoardFilterId.isNullOrBlank() && selectedOption.boardName.isNotBlank()) add(selectedOption.boardName)
                                                    if (selectedOption.laneName.isNotBlank()) add(selectedOption.laneName)
                                                    if (selectedOption.pastFocusedSeconds > 0) add(formatDuration(selectedOption.pastFocusedSeconds))
                                                }
                                                if (metaParts.isNotEmpty()) {
                                                    Text(
                                                        metaParts.joinToString(" · "),
                                                        color = c.textMuted,
                                                        fontSize = 11.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                        if (selectedOption != null) {
                                            Text(
                                                stringResource(Res.string.focus_change_task),
                                                color = ensureAccentContrast(boardAccent, c.surfaceAlt, 4.5f),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        Icon(
                                            painterResource(KntIcons.KeyboardArrowDown),
                                            contentDescription = null,
                                            tint = c.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = { startSelectedSession() },
                                enabled = selectedOption != null && !customError,
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = accessibleOn(boardAccent)),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                modifier = Modifier.fillMaxWidth().heightIn(min = KntSizes.button),
                            ) {
                                Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.focus_start_session, durationMinutes), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (showTaskPicker) {
                        val dismissPicker = {
                            showTaskPicker = false
                            searchQuery = ""
                        }
                        val loadMoreButton: @Composable () -> Unit = {
                            TextButton(
                                onClick = { onLoadMoreCards?.invoke() },
                                enabled = !focusCardsLoadingMore,
                            ) {
                                if (focusCardsLoadingMore) {
                                    CircularProgressIndicator(
                                        color = boardAccent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    stringResource(Res.string.ui_load_more),
                                    color = ensureAccentContrast(boardAccent, c.surface, 4.5f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        AlertDialog(
                            onDismissRequest = dismissPicker,
                            containerColor = c.surface,
                            title = {
                                Text(
                                    stringResource(Res.string.focus_choose_task),
                                    color = c.textPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                            text = {
                                Column(
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (boards.isNotEmpty() && onSelectBoardFilter != null) {
                                        FocusBoardFilterBar(
                                            boards = boards,
                                            selectedBoardId = selectedBoardFilterId,
                                            accent = boardAccent,
                                            onSelectBoard = onSelectBoardFilter,
                                        )
                                    }
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        leadingIcon = { Icon(painterResource(KntIcons.Search), contentDescription = null, tint = c.textMuted, modifier = Modifier.size(16.dp)) },
                                        placeholder = { Text(stringResource(Res.string.focus_search_tasks), fontSize = 12.sp) },
                                        shape = RoundedCornerShape(KntRadii.rMd),
                                        colors = kntTextFieldColors(boardAccent, isError = false),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        listOf(
                                            FocusTaskFilter.All to stringResource(Res.string.focus_filter_all),
                                            FocusTaskFilter.DueToday to stringResource(Res.string.focus_filter_due_today),
                                            FocusTaskFilter.InProgress to stringResource(Res.string.focus_filter_in_progress),
                                            FocusTaskFilter.Recent to stringResource(Res.string.focus_filter_recent),
                                        ).forEach { (filter, label) ->
                                            val selected = activeFilter == filter
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.rPill),
                                                color = if (selected) c.accentSoft else c.surfaceAlt,
                                                border = BorderStroke(1.dp, if (selected) boardAccent else c.border),
                                                modifier = Modifier.clickable { activeFilter = filter },
                                            ) {
                                                Text(
                                                    label,
                                                    color = if (selected) c.textPrimary else c.textSecondary,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (focusCardsLoading && cards.isEmpty()) {
                                        Box(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CircularProgressIndicator(
                                                color = boardAccent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    } else if (focusCardsError != null && cards.isEmpty()) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                localizedUiMessage(focusCardsError),
                                                color = c.dangerText,
                                                fontSize = 12.sp,
                                            )
                                            if (onRetryCards != null) {
                                                OutlinedButton(
                                                    onClick = onRetryCards,
                                                    shape = RoundedCornerShape(KntRadii.rMd),
                                                    border = BorderStroke(1.dp, c.border),
                                                ) {
                                                    Text(
                                                        stringResource(Res.string.ui_retry),
                                                        color = c.textPrimary,
                                                        fontSize = 12.sp,
                                                    )
                                                }
                                            }
                                        }
                                    } else if (filteredCards.isEmpty()) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                stringResource(Res.string.focus_no_cards_body),
                                                color = c.textSecondary,
                                                fontSize = 12.sp,
                                            )
                                            if (focusCardsHasMore && onLoadMoreCards != null) {
                                                loadMoreButton()
                                            }
                                        }
                                    } else {
                                        val pickerListState = rememberLazyListState()
                                        LazyColumn(
                                            state = pickerListState,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f, fill = false)
                                                .kntVerticalScrollbar(pickerListState),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                            contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp, end = 10.dp),
                                        ) {
                                            items(filteredCards, key = { it.id }) { option ->
                                                val selected = option.id == selectedCardId
                                                val optAccent = parseHexColor(option.boardThemeAccent, boardAccent)
                                                Surface(
                                                    shape = RoundedCornerShape(KntRadii.rMd),
                                                    color = if (selected) c.accentSoft else c.surfaceAlt,
                                                    border = BorderStroke(1.dp, if (selected) boardAccent else c.border),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            selectedCardId = option.id
                                                            dismissPicker()
                                                        },
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        LanePrefixIcon(
                                                            option.boardPrefixMode,
                                                            option.boardIconKind,
                                                            option.boardIconValue,
                                                            optAccent,
                                                            iconSize = 14.dp,
                                                        )
                                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Text(
                                                                option.title,
                                                                color = c.textPrimary,
                                                                fontSize = 13.sp,
                                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            FlowRow(
                                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                                            ) {
                                                                if (selectedBoardFilterId.isNullOrBlank() && option.boardName.isNotBlank()) {
                                                                    Text(
                                                                        option.boardName,
                                                                        color = ensureAccentContrast(optAccent, if (selected) c.accentSoft else c.surfaceAlt, 4.5f),
                                                                        fontSize = 10.sp,
                                                                        fontWeight = FontWeight.Medium,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                    )
                                                                }
                                                                if (option.laneName.isNotBlank()) {
                                                                    Text(
                                                                        option.laneName,
                                                                        color = c.textMuted,
                                                                        fontSize = 10.sp,
                                                                        maxLines = 1,
                                                                        overflow = TextOverflow.Ellipsis,
                                                                    )
                                                                }
                                                                if (option.dueAt != null) {
                                                                    val dueKey = localDateKeyFromIso(option.dueAt)
                                                                    val dueColor = if (dueKey != null && dueKey < todayKey && !option.laneIsDone) c.dangerText else c.textSecondary
                                                                    Text(
                                                                        formatLocalDateTimeAmPm(option.dueAt),
                                                                        color = dueColor,
                                                                        fontSize = 10.sp,
                                                                        maxLines = 1,
                                                                    )
                                                                }
                                                                if (option.checklistTotal > 0) {
                                                                    Text(
                                                                        "${option.checklistDone}/${option.checklistTotal}",
                                                                        color = if (option.checklistDone == option.checklistTotal) c.successText else c.textMuted,
                                                                        fontSize = 10.sp,
                                                                        fontFamily = FontFamily.Monospace,
                                                                    )
                                                                }
                                                                if (option.pastFocusedSeconds > 0) {
                                                                    Text(
                                                                        formatDuration(option.pastFocusedSeconds),
                                                                        color = c.accentText,
                                                                        fontSize = 10.sp,
                                                                        fontFamily = FontFamily.Monospace,
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (focusCardsHasMore && onLoadMoreCards != null) {
                                                item(key = "focus-cards-load-more") {
                                                    Box(
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        loadMoreButton()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = dismissPicker) {
                                    Text(stringResource(Res.string.ui_close), color = c.textPrimary)
                                }
                            },
                        )
                    }
            } else {
                // Active / Paused / Completed Zen Timer (zero history clutter)
                val planned = focus.plannedSeconds.coerceAtLeast(1)
                val progress = (focus.focusedSeconds.toFloat() / planned.toFloat()).coerceIn(0f, 1f)
                val canExtend = focus.state != FocusState.Completed && focus.plannedSeconds < Validation.MAX_FOCUS_SECONDS
                val activeEndsAt = if (focus.state == FocusState.Running) formatEndsAtLocal(focus.remainingSeconds, UtcTime.nowEpochSeconds()) else ""
                Surface(
                    shape = RoundedCornerShape(KntRadii.rXl),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 580.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val track = c.surfaceAlt
                            Canvas(modifier = Modifier.size(236.dp)) {
                                val stroke = 14.dp.toPx()
                                drawArc(
                                    color = track,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                                )
                                drawArc(
                                    color = if (focus.state == FocusState.Completed) c.success else boardAccent,
                                    startAngle = -90f,
                                    sweepAngle = 360f * progress,
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    FocusTimerMachine.formatMmSs(focus.remainingSeconds),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 44.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                )
                                Text(
                                    when {
                                        focus.state == FocusState.Completed -> stringResource(Res.string.ui_completed)
                                        activeEndsAt.isNotBlank() -> stringResource(Res.string.focus_ends_at, activeEndsAt)
                                        else -> stringResource(Res.string.focus_of_duration, formatDuration(focus.plannedSeconds))
                                    },
                                    color = if (focus.state == FocusState.Completed) c.successText else c.textMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = c.surfaceAlt,
                            border = BorderStroke(1.dp, c.border),
                        ) {
                            Text(
                                focus.cardTitle.ifBlank { stringResource(Res.string.ui_focus_session) },
                                color = c.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        if (focus.state != FocusState.Completed && focus.focusedSeconds < 60) {
                            Text(
                                stringResource(Res.string.focus_saves_at_1m),
                                color = c.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (focus.state == FocusState.Running) {
                                OutlinedButton(
                                    onClick = onPause,
                                    border = BorderStroke(1.dp, c.border),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    modifier = Modifier.height(44.dp),
                                ) {
                                    Icon(painterResource(KntIcons.Pause), contentDescription = null, tint = boardAccent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(Res.string.ui_pause), color = c.textPrimary)
                                }
                            } else if (focus.state == FocusState.Paused) {
                                Button(
                                    onClick = onResume,
                                    colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = accessibleOn(boardAccent)),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    modifier = Modifier.height(44.dp),
                                ) {
                                    Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(Res.string.ui_resume))
                                }
                            }
                            if (focus.state != FocusState.Completed) {
                                OutlinedButton(
                                    enabled = canExtend,
                                    onClick = onExtend5m,
                                    border = BorderStroke(1.dp, c.border),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    modifier = Modifier.height(44.dp),
                                ) {
                                    Text(stringResource(Res.string.focus_extend_5m), color = if (canExtend) c.textPrimary else c.textMuted, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onDiscard,
                                border = BorderStroke(1.dp, c.danger.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Icon(painterResource(KntIcons.Stop), contentDescription = null, tint = c.dangerText, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(Res.string.ui_discard), color = c.dangerText)
                            }
                            Button(
                                onClick = onFinish,
                                enabled = focus.state == FocusState.Completed || focus.focusedSeconds >= 60,
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = accessibleOn(boardAccent)),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                modifier = Modifier.weight(1.3f).height(44.dp),
                            ) {
                                Text(if (focus.state == FocusState.Completed) stringResource(Res.string.ui_close) else stringResource(Res.string.ui_finish_and_save))
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

// High-contrast, wide-hue categorical palettes (dark & light variants both >= 3.2:1 on chart surface/hover).
private val InsightSeriesPaletteDark = listOf(
    Color(0xFF818CF8), // Indigo (234°)
    Color(0xFFFBBF24), // Amber  (43°)
    Color(0xFF34D399), // Emerald (158°)
    Color(0xFFFB7185), // Rose   (350°)
    Color(0xFF38BDF8), // Sky    (198°)
    Color(0xFFC084FC), // Purple (275°)
    Color(0xFFA3E635), // Lime   (83°)
    Color(0xFFE879F9), // Fuchsia (292°)
    Color(0xFF2DD4BF), // Teal   (172°)
    Color(0xFFFB923C), // Orange (27°)
)

private val InsightSeriesPaletteLight = listOf(
    Color(0xFF4F46E5), // Indigo
    Color(0xFFB45309), // Amber
    Color(0xFF047857), // Emerald
    Color(0xFFBE123C), // Rose
    Color(0xFF0369A1), // Sky
    Color(0xFF7E22CE), // Purple
    Color(0xFF4D7C0F), // Lime
    Color(0xFFA21CAF), // Fuchsia
    Color(0xFF0F766E), // Teal
    Color(0xFFC2410C), // Orange
)

internal data class StackedSegmentRect(
    val segment: FocusSessionSegment,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

internal fun buildDayStackedRects(
    day: FocusDayStat,
    dayIndex: Int,
    slot: Float,
    barWidth: Float,
    canvasHeight: Float,
    topPad: Float,
    maxSeconds: Int,
    gapPx: Float,
): List<StackedSegmentRect> {
    if (day.totalSeconds <= 0 || maxSeconds <= 0) return emptyList()
    val sorted = day.segments
        .filter { it.focusedSeconds > 0 }
        .sortedByDescending { it.focusedSeconds }
    if (sorted.isEmpty()) return emptyList()

    val usableHeight = (canvasHeight - topPad).coerceAtLeast(1f)
    val totalBarHeight = ((day.totalSeconds.toFloat() / maxSeconds.toFloat()) * usableHeight)
        .coerceIn(0f, usableHeight)
    val left = dayIndex * slot + (slot - barWidth) / 2f
    val rawSum = sorted.sumOf { it.focusedSeconds.toLong() }.coerceAtLeast(1L).toFloat()

    // Keep readable separation without shrinking short segments out of sight.
    val segCount = sorted.size
    val effectiveGap = if (segCount <= 1) 0f else gapPx.coerceAtMost(totalBarHeight / (segCount * 3f))
    val availableForSegs = (totalBarHeight - effectiveGap * (segCount - 1)).coerceAtLeast(0f)

    val rects = ArrayList<StackedSegmentRect>(segCount)
    var yBottom = canvasHeight
    sorted.forEach { seg ->
        val frac = seg.focusedSeconds.toFloat() / rawSum
        val segH = (frac * availableForSegs).coerceAtLeast(0f)
        if (segH > 0f) {
            rects += StackedSegmentRect(
                segment = seg,
                left = left,
                top = yBottom - segH,
                width = barWidth,
                height = segH,
            )
            yBottom -= segH + effectiveGap
        }
    }
    return rects
}

internal fun pickXAxisIndices(dayCount: Int, maxLabels: Int): List<Int> {
    if (dayCount <= 0) return emptyList()
    if (dayCount <= maxLabels) return (0 until dayCount).toList()
    val target = maxLabels.coerceAtLeast(2)
    val step = ((dayCount - 1).toFloat() / (target - 1)).coerceAtLeast(1f)
    val result = mutableListOf<Int>()
    for (i in 0 until target - 1) {
        val idx = (i * step).roundToInt().coerceIn(0, dayCount - 1)
        if (result.isEmpty() || idx > result.last()) result += idx
    }
    val last = dayCount - 1
    if (result.isEmpty()) {
        result += last
    } else if (result.last() != last) {
        if (last - result.last() < step * 0.55f && result.size >= 2) {
            result[result.lastIndex] = last
        } else {
            result += last
        }
    }
    return result
}

@Composable
fun FocusInsightsView(
    stats: FocusStats?,
    loading: Boolean,
    rangeDays: Int,
    boardAccent: Color,
    boardName: String? = null,
    boards: List<Board> = emptyList(),
    selectedBoardFilterId: String? = null,
    onSelectBoardFilter: ((String?) -> Unit)? = null,
    onSelectRange: (Int) -> Unit,
    onJumpToCard: (boardId: String?, cardId: String) -> Unit,
    sessions: List<FocusSession> = emptyList(),
    sessionsLoading: Boolean = false,
    sessionsHasMore: Boolean = false,
    readOnly: Boolean = false,
    onLoadMoreSessions: () -> Unit = {},
    onRepeatSession: (cardId: String, plannedMinutes: Int) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit = {},
) {
    val c = KntTheme.colors
    var activeTab by rememberSaveable { mutableStateOf(InsightsTab.Overview) }
    val palette = if (c.dark) InsightSeriesPaletteDark else InsightSeriesPaletteLight
    val days = stats?.days.orEmpty()
    val sortedCards = remember(stats) { stats?.cards.orEmpty().sortedByDescending { it.focusedSeconds } }
    val topCards = sortedCards.take(10)
    val cardColors = remember(topCards, palette) {
        topCards.mapIndexed { index, card ->
            focusChartCardKey(card.cardId, card.boardId, card.cardTitle) to palette[index % palette.size]
        }.toMap()
    }
    val viewKey = Triple(stats?.from.orEmpty(), stats?.to.orEmpty(), selectedBoardFilterId.orEmpty())
    val otherColor = Color(0xFF64748B)
    val currentOnJumpToCard by rememberUpdatedState(onJumpToCard)
    val rangeOptions = listOf(7, 14, 30, 60)
    val rangeLabel = stringResource(Res.string.focus_last_days_range, rangeDays)
    val boardLabel = selectedBoardFilterId?.let { id ->
        boards.firstOrNull { it.id == id }?.name ?: boardName
    } ?: stringResource(Res.string.focus_all_boards)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 700.dp
        val outerPad = if (isWide) 24.dp else 14.dp
        val insightsScrollState = rememberScrollState()
        LaunchedEffect(activeTab) {
            insightsScrollState.scrollTo(0)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kntVerticalScrollbar(insightsScrollState)
                .verticalScroll(insightsScrollState)
                .padding(outerPad),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 980.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.focus_nav_insights), color = c.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    val subtitle = when (activeTab) {
                        InsightsTab.Overview ->
                            if (boardName != null) stringResource(Res.string.focus_insights_subtitle_board, boardName)
                            else stringResource(Res.string.focus_insights_subtitle)
                        InsightsTab.History ->
                            boardName?.let { stringResource(Res.string.focus_history_subtitle_board, it) }
                                ?: stringResource(Res.string.focus_history_subtitle)
                    }
                    Text(subtitle, color = c.textSecondary, fontSize = 13.sp)
                }
                // Joined segmented pill switching Overview | History under one shared scroll container
                Surface(
                    shape = RoundedCornerShape(KntRadii.rPill),
                    color = c.surfaceAlt,
                    border = BorderStroke(1.dp, c.border),
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        listOf(
                            InsightsTab.Overview to stringResource(Res.string.focus_insights_tab_overview),
                            InsightsTab.History to stringResource(Res.string.focus_nav_history),
                        ).forEach { (tab, label) ->
                            val selected = activeTab == tab
                            val activeText = ensureAccentContrast(boardAccent, c.surface, 4.5f)
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rPill),
                                color = if (selected) c.surface else Color.Transparent,
                                shadowElevation = if (selected) 1.dp else 0.dp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(KntRadii.rPill))
                                    .clickable { activeTab = tab },
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) activeText else c.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                if (activeTab == InsightsTab.History) {
                    FocusHistoryContent(
                        sessions = sessions,
                        sessionsLoading = sessionsLoading,
                        sessionsHasMore = sessionsHasMore,
                        boardAccent = boardAccent,
                        boards = boards,
                        selectedBoardFilterId = selectedBoardFilterId,
                        onSelectBoardFilter = onSelectBoardFilter,
                        readOnly = readOnly,
                        onLoadMoreSessions = onLoadMoreSessions,
                        onRepeatSession = onRepeatSession,
                        onDeleteSession = onDeleteSession,
                    )
                } else if (loading && stats == null) {
                    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = boardAccent)
                    }
                } else if (stats == null) {
                    Text(stringResource(Res.string.focus_insights_empty), color = c.textSecondary, fontSize = 13.sp)
                } else {
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rXl),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(if (isWide) 16.dp else 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (isWide) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FocusStatBox(formatDuration(stats.summary.todaySeconds), stringResource(Res.string.ui_today), boardAccent, Modifier.weight(1f))
                                        FocusStatBox(formatDuration(stats.summary.periodTotalSeconds), stringResource(Res.string.focus_last_days_range, rangeDays), boardAccent, Modifier.weight(1f))
                                        FocusStatBox(stats.summary.sessionCount.toString(), stringResource(Res.string.ui_sessions), boardAccent, Modifier.weight(1f))
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FocusFilterDropdown(rangeLabel, modifier = Modifier.widthIn(min = 124.dp, max = 160.dp)) { dismiss ->
                                            rangeOptions.forEach { option ->
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.focus_range_days, option), color = c.textPrimary) },
                                                    onClick = { dismiss(); onSelectRange(option) },
                                                )
                                            }
                                        }
                                        if (boards.isNotEmpty() && onSelectBoardFilter != null) {
                                            FocusFilterDropdown(boardLabel, modifier = Modifier.widthIn(min = 124.dp, max = 180.dp)) { dismiss ->
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.focus_all_boards), color = c.textPrimary) },
                                                    onClick = { dismiss(); onSelectBoardFilter(null) },
                                                )
                                                boards.forEach { board ->
                                                    DropdownMenuItem(
                                                        text = { Text(board.name, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                        onClick = { dismiss(); onSelectBoardFilter(board.id) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        FocusStatBox(formatDuration(stats.summary.todaySeconds), stringResource(Res.string.ui_today), boardAccent, Modifier.weight(1f))
                                        FocusStatBox(formatDuration(stats.summary.periodTotalSeconds), stringResource(Res.string.focus_last_days_range, rangeDays), boardAccent, Modifier.weight(1f))
                                        FocusStatBox(stats.summary.sessionCount.toString(), stringResource(Res.string.ui_sessions), boardAccent, Modifier.weight(1f))
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FocusFilterDropdown(rangeLabel, fillWidth = true, modifier = Modifier.weight(1f)) { dismiss ->
                                            rangeOptions.forEach { option ->
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.focus_range_days, option), color = c.textPrimary) },
                                                    onClick = { dismiss(); onSelectRange(option) },
                                                )
                                            }
                                        }
                                        if (boards.isNotEmpty() && onSelectBoardFilter != null) {
                                            FocusFilterDropdown(boardLabel, fillWidth = true, modifier = Modifier.weight(1f)) { dismiss ->
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.focus_all_boards), color = c.textPrimary) },
                                                    onClick = { dismiss(); onSelectBoardFilter(null) },
                                                )
                                                boards.forEach { board ->
                                                    DropdownMenuItem(
                                                        text = { Text(board.name, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                        onClick = { dismiss(); onSelectBoardFilter(board.id) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            StackedDailyChart(
                                days = days,
                                cardColors = cardColors,
                                otherColor = otherColor,
                                rangeDays = rangeDays,
                                viewKey = viewKey,
                                isWide = isWide,
                            )
                            HorizontalDivider(
                                color = c.borderSubtle,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                            TimeByTaskCard(
                                cards = topCards,
                                cardColors = cardColors,
                                otherColor = otherColor,
                                rangeDays = rangeDays,
                                onJumpToCard = { boardId, cardId -> currentOnJumpToCard(boardId, cardId) },
                            )
                        }
                        if (loading) {
                            LinearProgressIndicator(
                                color = boardAccent,
                                trackColor = boardAccent.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
                            )
                        }
                        }
                    }
                    YearActivityHeatmapCard(
                        heatmapDays = stats.heatmapDays,
                        activeDays = stats.activeDays,
                        currentStreakDays = stats.currentStreakDays,
                        maxStreakDays = stats.maxStreakDays,
                        isWide = isWide,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusHistoryContent(
    sessions: List<FocusSession>,
    sessionsLoading: Boolean,
    sessionsHasMore: Boolean,
    boardAccent: Color,
    boards: List<Board> = emptyList(),
    selectedBoardFilterId: String? = null,
    onSelectBoardFilter: ((String?) -> Unit)? = null,
    readOnly: Boolean = false,
    onLoadMoreSessions: () -> Unit,
    onRepeatSession: (cardId: String, plannedMinutes: Int) -> Unit,
    onDeleteSession: (String) -> Unit,
) {
    val c = KntTheme.colors
    var filterDays by remember { mutableIntStateOf(0) } // 0 = All
    val today = UtcTime.nowLocalDateParts()
    val todayKey = localDateKey(today)
    val yesterdayKey = localDateKey(UtcTime.addDaysToLocalDate(today, -1))
    val cutoffKey = if (filterDays > 0) localDateKey(UtcTime.addDaysToLocalDate(today, -(filterDays - 1))) else null

    val visibleSessions = remember(sessions, cutoffKey) {
        sessions.filter { s ->
            if (cutoffKey == null) true
            else (localDateKeyFromIso(s.startedAt) ?: "") >= cutoffKey
        }
    }
    val grouped = remember(visibleSessions) {
        visibleSessions.groupBy { localDateKeyFromIso(it.startedAt) ?: it.startedAt.take(10) }
            .entries.sortedByDescending { it.key }
            .associate { it.key to it.value }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (boards.isNotEmpty() && onSelectBoardFilter != null) {
            FocusBoardFilterBar(
                boards = boards,
                selectedBoardId = selectedBoardFilterId,
                accent = boardAccent,
                onSelectBoard = onSelectBoardFilter,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 14, 30, 0).forEach { days ->
                val selected = filterDays == days
                Surface(
                    shape = RoundedCornerShape(KntRadii.rPill),
                    color = if (selected) c.accentSoft else c.surfaceAlt,
                    border = BorderStroke(1.dp, if (selected) boardAccent else c.border),
                    modifier = Modifier.clickable { filterDays = days },
                ) {
                    Text(
                        if (days == 0) stringResource(Res.string.focus_range_all) else stringResource(Res.string.focus_range_days, days),
                        color = if (selected) c.textPrimary else c.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        if (sessionsLoading && sessions.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = boardAccent)
            }
        } else if (grouped.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(KntRadii.rXl),
                color = c.surface,
                border = BorderStroke(1.dp, c.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(painterResource(KntIcons.History), contentDescription = null, tint = boardAccent, modifier = Modifier.size(26.dp))
                    Text(stringResource(Res.string.focus_history_empty), color = c.textSecondary, fontSize = 13.sp)
                }
            }
        } else {
            grouped.forEach { (dateKey, daySessions) ->
                val dayTotal = daySessions.sumOf { it.focusedSeconds }
                val dayLabel = when (dateKey) {
                    todayKey -> stringResource(Res.string.ui_today)
                    yesterdayKey -> stringResource(Res.string.focus_yesterday)
                    else -> formatDayWithWeekday(dateKey)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(dayLabel, color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(formatDuration(dayTotal), color = c.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
                daySessions.forEach { session ->
                    val startParts = UtcTime.utcIsoToLocalParts(session.startedAt)
                    val endParts = UtcTime.utcIsoToLocalParts(session.endedAt)
                    val rangeText = if (startParts != null && endParts != null) {
                        "${formatLocalTime12(startParts.hour, startParts.minute)} → ${formatLocalTime12(endParts.hour, endParts.minute)}"
                    } else {
                        formatSessionDate(session.startedAt)
                    }
                    val statusColor = if (session.status == "completed") c.successText else c.textSecondary
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rLg),
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val sessAccent = parseHexColor(session.boardThemeAccent, boardAccent)
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Top row: board dot + full-width title + duration
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(sessAccent))
                                Text(
                                    session.cardTitle ?: stringResource(Res.string.ui_focus_session),
                                    color = c.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    formatDuration(session.focusedSeconds),
                                    color = c.textPrimary,
                                    fontSize = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            // Bottom row: metadata flow on left + Repeat/Delete actions on right
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FlowRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val sessBoard = session.boardName
                                    if (selectedBoardFilterId.isNullOrBlank() && !sessBoard.isNullOrBlank()) {
                                        Text(
                                            sessBoard,
                                            color = ensureAccentContrast(sessAccent, c.surface, 4.5f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(rangeText, color = c.textMuted, fontSize = 11.sp)
                                    Surface(shape = RoundedCornerShape(KntRadii.rPill), color = c.surfaceAlt) {
                                        Text(
                                            focusStatusLabel(session.status),
                                            color = statusColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (session.cardId.isNotBlank()) {
                                    IconButton(
                                        onClick = {
                                            val mins = (session.plannedSeconds / 60).coerceIn(1, Validation.MAX_FOCUS_SECONDS / 60)
                                            onRepeatSession(session.cardId, mins)
                                        },
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Icon(painterResource(KntIcons.Replay), contentDescription = stringResource(Res.string.focus_repeat), tint = ensureAccentContrast(boardAccent, c.surface, 4.5f), modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(
                                    enabled = !readOnly,
                                    onClick = { onDeleteSession(session.id) },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete_focus_session), tint = c.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (sessionsHasMore) {
            OutlinedButton(
                onClick = onLoadMoreSessions,
                enabled = !sessionsLoading && !readOnly,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(KntRadii.rMd),
            ) {
                Text(
                    if (sessionsLoading) stringResource(Res.string.ui_loading) else stringResource(Res.string.ui_load_more_sessions),
                    color = c.textPrimary,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
fun FeedbackDialog(
    boardAccent: Color,
    isOffline: Boolean,
    onDismiss: () -> Unit,
    onSend: suspend (category: String, message: String, includeDiagnostics: Boolean) -> UiMessage?,
) {
    val c = KntTheme.colors
    val scope = rememberCoroutineScope()
    val shortMessageError = stringResource(Res.string.ui_please_write_a_short_message)
    var category by rememberSaveable { mutableStateOf("bug") }
    var message by rememberSaveable { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable { mutableStateOf(true) }
    var localError by remember { mutableStateOf<String?>(null) }
    var sendError by remember { mutableStateOf<UiMessage?>(null) }
    var isSending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!isSending) onDismiss() },
        containerColor = c.surface,
        title = { Text(stringResource(Res.string.ui_send_feedback), color = c.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isOffline) {
                    Text(
                        stringResource(Res.string.toast_feedback_offline),
                        color = c.warningText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("bug" to stringResource(Res.string.ui_bug), "idea" to stringResource(Res.string.ui_idea), "other" to stringResource(Res.string.ui_other)).forEach { (value, label) ->
                        val selected = category == value
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = if (selected) c.accentSoft else c.surfaceAlt,
                            border = BorderStroke(1.dp, if (selected) boardAccent else c.border),
                            modifier = Modifier.clickable(enabled = !isSending) {
                                category = value
                                sendError = null
                            },
                        ) {
                            Text(
                                label,
                                color = if (selected) c.textPrimary else c.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it; localError = null; sendError = null },
                    enabled = !isSending,
                    label = { Text(stringResource(Res.string.ui_message)) },
                    placeholder = { Text(stringResource(Res.string.ui_what_happened_or_what_would_help)) },
                    minLines = 3,
                    maxLines = 6,
                    isError = localError != null || sendError != null,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KntRadii.rMd),
                    colors = kntTextFieldColors(boardAccent, isError = localError != null || sendError != null),
                )
                localError?.let { InlineErrorRow(it) }
                sendError?.let { InlineErrorRow(localizedUiMessage(it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = includeDiagnostics,
                        onCheckedChange = { includeDiagnostics = it },
                        enabled = !isSending,
                        colors = CheckboxDefaults.colors(checkedColor = boardAccent),
                    )
                    Text(stringResource(Res.string.ui_attach_scrubbed_diagnostics), color = c.textPrimary, fontSize = 12.sp)
                }
                Text(
                    stringResource(Res.string.feedback_privacy_note),
                    color = c.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = message.trim()
                    if (trimmed.isEmpty()) {
                        localError = shortMessageError
                        return@Button
                    }
                    isSending = true
                    sendError = null
                    scope.launch {
                        try {
                            val error = onSend(category, trimmed, includeDiagnostics)
                            if (error == null) {
                                onDismiss()
                            } else {
                                sendError = error
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            sendError = t.toUiMessage()
                        } finally {
                            isSending = false
                        }
                    }
                },
                enabled = !isOffline && !isSending,
                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = accessibleOn(boardAccent)),
                shape = RoundedCornerShape(KntRadii.rMd),
            ) { Text(stringResource(Res.string.ui_send)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSending) {
                Text(stringResource(Res.string.cancel), color = c.textSecondary)
            }
        },
    )
}
