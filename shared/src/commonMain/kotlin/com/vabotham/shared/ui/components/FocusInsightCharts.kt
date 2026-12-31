package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.FocusCardStat
import com.vabotham.core.FocusDayStat
import com.vabotham.core.FocusHeatmapDay
import com.vabotham.core.FocusSessionSegment
import com.vabotham.core.UtcTime
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntIcons
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FocusFilterDropdown(
    label: String,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    menuContent: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val c = KntTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rMd),
            color = c.surfaceAlt,
            border = BorderStroke(1.dp, c.border),
            modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = KntSizes.button)
                .clickable { expanded = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    color = c.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (fillWidth) Modifier.weight(1f) else Modifier,
                )
                Icon(
                    painterResource(KntIcons.KeyboardArrowDown),
                    contentDescription = null,
                    tint = c.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = c.surface,
        ) {
            ScrollableDropdownContent {
                menuContent { expanded = false }
            }
        }
    }
}

@Composable
internal fun FocusStatBox(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val tint = blendOver(accent.copy(alpha = if (c.dark) 0.16f else 0.08f), c.surface)
    Surface(
        shape = RoundedCornerShape(KntRadii.rMd),
        color = tint,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
        modifier = modifier.heightIn(min = 58.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = value,
                color = c.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                color = c.textSecondary,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val MAX_TASK_TITLE_CHARS = 60

internal fun truncateTaskTitle(title: String, maxChars: Int = MAX_TASK_TITLE_CHARS): String {
    if (title.length <= maxChars) return title
    return "${title.take((maxChars - 1).coerceAtLeast(1)).trimEnd()}…"
}

internal fun focusChartCardKey(cardId: String, boardId: String, cardTitle: String): String =
    cardId.ifEmpty { "purged:$boardId:$cardTitle" }

private fun FocusSessionSegment.chartCardKey(): String =
    focusChartCardKey(cardId, boardId, cardTitle)

@Composable
internal fun TimeByTaskCard(
    cards: List<FocusCardStat>,
    cardColors: Map<String, Color>,
    otherColor: Color,
    rangeDays: Int,
    onJumpToCard: (String?, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(Res.string.focus_time_by_card),
                color = c.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(Res.string.focus_time_by_task_top10_range, rangeDays),
                color = c.textMuted,
                fontSize = 11.sp,
            )
        }
        if (cards.isEmpty()) {
            Text(
                stringResource(Res.string.focus_time_by_task_empty),
                color = c.textSecondary,
                fontSize = 12.sp,
            )
        } else {
            val cappedCards = remember(cards) { cards.take(10) }
            val maxSeconds = cappedCards.maxOf { it.focusedSeconds }.coerceAtLeast(1)
            cappedCards.forEach { item ->
                val itemColor = cardColors[focusChartCardKey(item.cardId, item.boardId, item.cardTitle)] ?: otherColor
                val fraction = (item.focusedSeconds.toFloat() / maxSeconds.toFloat()).coerceIn(0.03f, 1f)
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.surfaceAlt,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !item.archived) {
                            onJumpToCard(item.boardId.ifBlank { null }, item.cardId)
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(itemColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = truncateTaskTitle(item.cardTitle),
                                    color = c.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val boardName = item.boardName
                                if (!boardName.isNullOrBlank()) {
                                    Text(
                                        text = boardName,
                                        color = c.textMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (item.archived) {
                                Text(
                                    stringResource(Res.string.status_archived),
                                    color = c.textMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatDuration(item.focusedSeconds),
                                    color = c.textPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (item.sessionCount > 0) {
                                    Text(
                                        text = pluralStringResource(
                                            Res.plurals.focus_task_sessions,
                                            item.sessionCount,
                                            item.sessionCount,
                                        ),
                                        color = c.textMuted,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(KntRadii.pill))
                                .background(c.borderSubtle),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(KntRadii.pill))
                                    .background(itemColor),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StackedDailyChart(
    days: List<FocusDayStat>,
    cardColors: Map<String, Color>,
    otherColor: Color,
    rangeDays: Int,
    viewKey: Any,
    isWide: Boolean,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return
    val c = KntTheme.colors
    val density = LocalDensity.current
    val maxSeconds = maxOf(60, days.maxOfOrNull { it.totalSeconds } ?: 0)
    val maxLabel = formatDuration(maxSeconds)
    val chartHeight = if (isWide) 220.dp else 188.dp
    val yAxisWidth = if (isWide) 46.dp else 44.dp
    val maxBarWidthDp = if (days.size <= 7) 40.dp else if (days.size <= 14) 28.dp else 16.dp
    val minBarWidthDp = if (isWide) 5.dp else 3.dp
    val barFillRatio = if (days.size <= 7) 0.56f else if (days.size <= 14) 0.66f else 0.72f
    val gapPx = with(density) { 1.75.dp.toPx() }
    val topPadPx = with(density) { 8.dp.toPx() }
    val cornerPx = with(density) { 3.dp.toPx() }
    val dayCount = days.size

    var selectedDayIdx by remember(viewKey) { mutableIntStateOf(-1) }
    var selectedCardId by remember(viewKey) { mutableStateOf<String?>(null) }
    var hoveredDayIdx by remember(viewKey) { mutableStateOf<Int?>(null) }
    var hoveredCardId by remember(viewKey) { mutableStateOf<String?>(null) }
    var hoverPos by remember(viewKey) { mutableStateOf<Offset?>(null) }

    val tipDayIdx = (if (hoveredCardId != null) hoveredDayIdx else null)
        ?: selectedDayIdx.takeIf { it in days.indices }
    val tipCardId = hoveredCardId ?: selectedCardId
    val tipDay = tipDayIdx?.let { days.getOrNull(it) }
    val tipSegment = if (tipDay != null && tipCardId != null) {
        tipDay.segments.firstOrNull { it.chartCardKey() == tipCardId }
    } else null
    val hasActiveTip = tipSegment != null && tipDayIdx != null

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useFloatingTooltip = maxWidth >= 460.dp
        val plotWidthDp = (maxWidth - yAxisWidth - 8.dp).coerceAtLeast(80.dp)
        val plotWidthPx = with(density) { plotWidthDp.toPx() }.coerceAtLeast(1f)
        val chartHeightPx = with(density) { chartHeight.toPx() }.coerceAtLeast(1f)
        val slotPx = plotWidthPx / dayCount.coerceAtLeast(1)
        val maxBarPx = with(density) { maxBarWidthDp.toPx() }
        val minBarPx = with(density) { minBarWidthDp.toPx() }
        val barWidthPx = (slotPx * barFillRatio)
            .coerceIn(minBarPx.coerceAtMost(slotPx), maxBarPx.coerceAtMost(slotPx))
        val allRects = remember(days, plotWidthPx, chartHeightPx, maxSeconds, barWidthPx, gapPx, topPadPx) {
            days.mapIndexed { idx, day ->
                buildDayStackedRects(day, idx, slotPx, barWidthPx, chartHeightPx, topPadPx, maxSeconds, gapPx)
            }
        }
        val currentAllRects by rememberUpdatedState(allRects)
        val currentXPadPx by rememberUpdatedState(
            with(density) { 2.dp.toPx() }.coerceAtMost((slotPx - barWidthPx).coerceAtLeast(0f) / 2f),
        )
        val tipA11yText = if (tipSegment != null) {
            val boardLabel = tipSegment.boardName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.ui_board)
            "${tipSegment.cardTitle} · $boardLabel · ${formatDuration(tipSegment.focusedSeconds)}"
        } else {
            stringResource(Res.string.focus_insights_empty)
        }

        fun findChartHit(pos: Offset): Pair<Int, FocusSessionSegment?> {
            val idx = ((pos.x / plotWidthPx) * dayCount).toInt().coerceIn(0, dayCount - 1)
            val xPad = currentXPadPx
            val hit = currentAllRects.getOrNull(idx)?.firstOrNull { r ->
                pos.x in (r.left - xPad)..(r.left + r.width + xPad) && pos.y in r.top..(r.top + r.height)
            }
            return idx to hit?.segment
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.focus_daily_breakdown_range, rangeDays),
                color = c.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (!useFloatingTooltip && tipSegment != null) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.surfaceAlt,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StackedChartTooltipContent(
                        segment = tipSegment,
                        color = cardColors[tipSegment.chartCardKey()] ?: otherColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.width(yAxisWidth).height(chartHeight).padding(end = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text(maxLabel, color = c.textMuted, fontSize = 10.sp, maxLines = 1, softWrap = false)
                        Text(formatDuration(maxSeconds / 2), color = c.textMuted, fontSize = 10.sp, maxLines = 1, softWrap = false)
                        Text(stringResource(Res.string.duration_minutes_short, 0), color = c.textMuted, fontSize = 10.sp, maxLines = 1, softWrap = false)
                    }
                    Spacer(Modifier.width(2.dp))
                    Canvas(
                        modifier = Modifier
                            .width(plotWidthDp)
                            .height(chartHeight)
                            .semantics {
                                contentDescription = tipA11yText
                                stateDescription = tipA11yText
                            }
                            .pointerInput(viewKey, plotWidthPx, dayCount, barWidthPx, slotPx) {
                                detectTapGestures { pos ->
                                    val (idx, seg) = findChartHit(pos)
                                    if (seg != null) {
                                        val segKey = seg.chartCardKey()
                                        if (selectedDayIdx == idx && selectedCardId == segKey) {
                                            selectedDayIdx = -1
                                            selectedCardId = null
                                        } else {
                                            selectedDayIdx = idx
                                            selectedCardId = segKey
                                            hoverPos = pos
                                        }
                                    } else {
                                        selectedDayIdx = -1
                                        selectedCardId = null
                                    }
                                }
                            }
                            .pointerInput(viewKey, plotWidthPx, dayCount, barWidthPx, slotPx) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        when (event.type) {
                                            PointerEventType.Exit -> {
                                                hoveredDayIdx = null
                                                hoveredCardId = null
                                                hoverPos = null
                                            }
                                            PointerEventType.Enter, PointerEventType.Move -> {
                                                val change = event.changes.firstOrNull { !it.isConsumed } ?: continue
                                                val (idx, seg) = findChartHit(change.position)
                                                if (seg != null) {
                                                    hoveredDayIdx = idx
                                                    hoveredCardId = seg.chartCardKey()
                                                    hoverPos = change.position
                                                } else {
                                                    hoveredDayIdx = null
                                                    hoveredCardId = null
                                                    hoverPos = null
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                            },
                    ) {
                        allRects.forEachIndexed { idx, rects ->
                            rects.forEach { rect ->
                                val rectKey = rect.segment.chartCardKey()
                                val baseColor = cardColors[rectKey] ?: otherColor
                                val active = hasActiveTip && idx == tipDayIdx && rectKey == tipCardId
                                val radius = if (rect.height < cornerPx * 2f) {
                                    CornerRadius(rect.height / 2f, rect.height / 2f)
                                } else {
                                    CornerRadius(cornerPx, cornerPx)
                                }
                                val barAlpha = if (active) 1f else 0.92f
                                drawRoundRect(
                                    color = baseColor.copy(alpha = barAlpha),
                                    topLeft = Offset(rect.left, rect.top),
                                    size = Size(rect.width, rect.height),
                                    cornerRadius = radius,
                                )
                                if (active) {
                                    drawRoundRect(
                                        color = c.textPrimary.copy(alpha = 0.85f),
                                        topLeft = Offset(rect.left, rect.top),
                                        size = Size(rect.width, rect.height),
                                        cornerRadius = radius,
                                        style = Stroke(width = 1.5.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }
                }
                if (useFloatingTooltip && tipSegment != null && tipDayIdx != null) {
                    val maxAllowedTooltipDp = (plotWidthDp * 0.52f).coerceIn(140.dp, 240.dp)
                    val tooltipWidthPx = with(density) { maxAllowedTooltipDp.toPx() }
                    val marginPx = with(density) { 8.dp.toPx() }
                    val yAxisFullPx = with(density) { (yAxisWidth + 2.dp).toPx() }
                    val barGapPx = with(density) { 12.dp.toPx() }
                    val estTooltipHeightPx = with(density) { 82.dp.toPx() }
                    val barCenterPx = tipDayIdx * slotPx + slotPx / 2f
                    val preferRight = barCenterPx < plotWidthPx * 0.52f
                    val rawLeftPx = if (preferRight) {
                        yAxisFullPx + barCenterPx + (barWidthPx / 2f) + barGapPx
                    } else {
                        yAxisFullPx + barCenterPx - (barWidthPx / 2f) - tooltipWidthPx - barGapPx
                    }
                    val maxLeftPx = (yAxisFullPx + plotWidthPx - tooltipWidthPx - marginPx).coerceAtLeast(marginPx)
                    val clampedLeftPx = rawLeftPx.coerceIn(marginPx, maxLeftPx).roundToInt()
                    val anchorY = hoverPos?.y ?: (chartHeightPx * 0.22f)
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = c.surfaceHover,
                        border = BorderStroke(1.dp, c.borderStrong),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .offset {
                                val rawTopPx = anchorY - with(density) { 34.dp.toPx() }
                                val clampedTopPx = rawTopPx.coerceIn(0f, (chartHeightPx - estTooltipHeightPx).coerceAtLeast(0f))
                                IntOffset(clampedLeftPx, clampedTopPx.roundToInt())
                            }
                            .widthIn(min = 132.dp, max = maxAllowedTooltipDp),
                    ) {
                        StackedChartTooltipContent(
                            segment = tipSegment,
                            color = cardColors[tipSegment.chartCardKey()] ?: otherColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            val xIndices = remember(dayCount, isWide, plotWidthDp) {
                val maxLabels = if (isWide) 10 else (plotWidthDp / 56.dp).toInt().coerceIn(3, 6)
                pickXAxisIndices(dayCount, maxLabels)
            }
            val xLabelSet = remember(xIndices) { xIndices.toSet() }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = yAxisWidth + 2.dp),
            ) {
                for (idx in 0 until dayCount) {
                    val slotAlign = when (idx) {
                        0 -> Alignment.CenterStart
                        dayCount - 1 -> Alignment.CenterEnd
                        else -> Alignment.Center
                    }
                    val wrapAlign = when (idx) {
                        0 -> Alignment.Start
                        dayCount - 1 -> Alignment.End
                        else -> Alignment.CenterHorizontally
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = slotAlign) {
                        if (idx in xLabelSet) {
                            Text(
                                formatShortMonthDay(days[idx].date),
                                color = if (hasActiveTip && idx == tipDayIdx) c.textPrimary else c.textMuted,
                                fontWeight = if (hasActiveTip && idx == tipDayIdx) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 9.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.wrapContentWidth(align = wrapAlign, unbounded = true),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StackedChartTooltipContent(
    segment: FocusSessionSegment,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Text(
                text = segment.cardTitle,
                color = c.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = segment.boardName?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.ui_board),
            color = c.textMuted,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatDuration(segment.focusedSeconds),
            color = c.textSecondary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

internal data class FocusHeatmapMonth(
    val year: Int,
    val month: Int,
    val days: List<FocusHeatmapDay>,
)

internal fun buildFocusHeatmapMonths(days: List<FocusHeatmapDay>): List<FocusHeatmapMonth> {
    val grouped = LinkedHashMap<Pair<Int, Int>, MutableList<FocusHeatmapDay>>()
    for (day in days) {
        val parts = UtcTime.parseIsoDateParts(day.date) ?: continue
        grouped.getOrPut(parts.year to parts.month) { ArrayList() }.add(day)
    }
    return grouped.map { (key, value) -> FocusHeatmapMonth(key.first, key.second, value) }
}

internal fun currentHeatmapMonthIndex(blocks: List<FocusHeatmapMonth>, year: Int, month: Int): Int {
    if (blocks.isEmpty()) return 0
    val exact = blocks.indexOfFirst { it.year == year && it.month == month }
    return if (exact >= 0) exact else 0
}

private fun heatmapIntensityAlpha(totalSeconds: Int, maxSeconds: Int): Float = when {
    totalSeconds <= 0 -> 0f
    totalSeconds.toLong() * 4L <= maxSeconds.toLong() -> 0.28f
    totalSeconds.toLong() * 2L <= maxSeconds.toLong() -> 0.48f
    totalSeconds.toLong() * 4L <= maxSeconds.toLong() * 3L -> 0.70f
    else -> 1f
}

internal fun buildCurrentYearHeatmapMonths(
    days: List<FocusHeatmapDay>,
    year: Int = UtcTime.nowLocalDateParts().year,
): List<FocusHeatmapMonth> {
    val byDate = HashMap<String, FocusHeatmapDay>(days.size)
    for (day in days) {
        byDate[day.date] = day
    }
    val out = ArrayList<FocusHeatmapMonth>(12)
    for (month in 1..12) {
        val monthDays = ArrayList<FocusHeatmapDay>(31)
        val dayCount = daysInMonth(year, month)
        for (d in 1..dayCount) {
            val key = "$year-${month.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
            monthDays.add(byDate[key] ?: FocusHeatmapDay(date = key, totalSeconds = 0, sessionCount = 0))
        }
        out.add(FocusHeatmapMonth(year, month, monthDays))
    }
    return out
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
    else -> 30
}

private fun computeHeatmapStats(
    days: List<FocusHeatmapDay>,
    todayKey: String,
): Triple<Int, Int, Int> {
    var active = 0
    var maxStreak = 0
    var run = 0
    val activeDates = HashSet<String>()
    for (day in days) {
        if (day.totalSeconds > 0 || day.sessionCount > 0) {
            active++
            activeDates.add(day.date)
            run++
            if (run > maxStreak) maxStreak = run
        } else {
            run = 0
        }
    }
    // Current trailing streak up to today (today may still be in progress).
    val todayIdx = days.indexOfFirst { it.date == todayKey }.let { if (it >= 0) it else days.lastIndex }
    var cursor = todayIdx
    if (cursor >= 0 && days[cursor].date !in activeDates) cursor--
    var currentStreak = 0
    while (cursor >= 0 && days[cursor].date in activeDates) {
        currentStreak++
        cursor--
    }
    return Triple(active, currentStreak, maxStreak)
}

@Composable
private fun heatmapDaySentence(day: FocusHeatmapDay): String {
    val parts = UtcTime.parseIsoDateParts(day.date)
    val dateText = if (parts != null) formatLocalDate(parts) else day.date
    return when {
        day.sessionCount > 0 -> pluralStringResource(
            Res.plurals.focus_heatmap_day_sessions,
            day.sessionCount,
            day.sessionCount,
            dateText,
        )
        day.totalSeconds > 0 -> "${formatDuration(day.totalSeconds)} · $dateText"
        else -> stringResource(Res.string.focus_heatmap_day_none, dateText)
    }
}

@Composable
internal fun YearActivityHeatmapCard(
    heatmapDays: List<FocusHeatmapDay>,
    activeDays: Int,
    currentStreakDays: Int,
    maxStreakDays: Int,
    isWide: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val todayParts = UtcTime.nowLocalDateParts()
    val todayKey = "${todayParts.year}-${todayParts.month.toString().padStart(2, '0')}-${todayParts.day.toString().padStart(2, '0')}"
    val blocks = remember(heatmapDays, todayParts.year) {
        buildCurrentYearHeatmapMonths(heatmapDays, todayParts.year)
    }
    val fullYearDays = remember(blocks) { blocks.flatMap { it.days } }
    val computed = remember(fullYearDays, todayKey) { computeHeatmapStats(fullYearDays, todayKey) }
    val displayActiveDays = if (activeDays > 0) activeDays else computed.first
    val displayCurrentStreak = if (activeDays > 0) currentStreakDays else computed.second
    val displayMaxStreak = if (activeDays > 0) maxStreakDays else computed.third
    val maxDaySeconds = remember(fullYearDays) { fullYearDays.maxOfOrNull { it.totalSeconds }?.coerceAtLeast(1) ?: 1 }
    val blockMeta = remember(blocks) {
        blocks.map { block ->
            // LeetCode calendar orientation: 7 rows (Sun=0..Sat=6) x week columns (left->right).
            val leading = block.days.firstOrNull()?.date?.let { UtcTime.weekdayIndex(it) }?.rem(7) ?: 0
            val weekCols = ((leading + block.days.size + 6) / 7).coerceAtLeast(1)
            Triple(block, leading, weekCols)
        }
    }
    val totalWeekCols = remember(blockMeta) { blockMeta.sumOf { it.third }.coerceAtLeast(1) }
    var selectedDate by remember(fullYearDays) { mutableStateOf<String?>(null) }
    var hoveredDate by remember(fullYearDays) { mutableStateOf<String?>(null) }
    var hoveredCellTop by remember(fullYearDays) { mutableStateOf<Offset?>(null) }
    var tipWidthPx by remember { mutableIntStateOf(0) }
    var tipHeightPx by remember { mutableIntStateOf(0) }
    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val activeDay = fullYearDays.firstOrNull { it.date == (hoveredDate ?: selectedDate) }
    val activeSentence = activeDay?.let { heatmapDaySentence(it) }
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            hoveredDate = null
            hoveredCellTop = null
        }
    }
    LaunchedEffect(blocks, todayParts.year, todayParts.month) {
        if (blocks.isNotEmpty()) {
            listState.scrollToItem(currentHeatmapMonthIndex(blocks, todayParts.year, todayParts.month))
        }
    }
    val density = LocalDensity.current

    Surface(
        shape = RoundedCornerShape(KntRadii.rXl),
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(if (isWide) 16.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    HeatmapActiveDaysHeader(activeDays = displayActiveDays, modifier = Modifier.weight(1f))
                    HeatmapStreakStats(
                        currentStreakDays = displayCurrentStreak,
                        maxStreakDays = displayMaxStreak,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeatmapActiveDaysHeader(activeDays = displayActiveDays)
                    HeatmapStreakStats(
                        currentStreakDays = displayCurrentStreak,
                        maxStreakDays = displayMaxStreak,
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val containerWidth = maxWidth
                val blockSpacing = 8.dp
                val wideCellGap = 2.dp
                val wideTotalGapDp = blockSpacing * (blockMeta.size - 1).coerceAtLeast(0) +
                    wideCellGap * (totalWeekCols - blockMeta.size).coerceAtLeast(0)
                val minFitWidth = 7.dp * totalWeekCols + wideTotalGapDp
                val fitAllTwelve = containerWidth >= minFitWidth && blockMeta.isNotEmpty()
                val cellGap = if (fitAllTwelve) wideCellGap else 3.dp
                val cellSize = if (fitAllTwelve) {
                    ((containerWidth - wideTotalGapDp) / totalWeekCols.toFloat()).coerceIn(7.dp, 13.dp)
                } else {
                    14.dp
                }
                val cellSizePx = with(density) { cellSize.toPx() }
                LaunchedEffect(containerWidth) {
                    hoveredDate = null
                    hoveredCellTop = null
                }
                val renderBlock: @Composable (Triple<FocusHeatmapMonth, Int, Int>) -> Unit = { (block, leading, weekCols) ->
                    val blockWidth = cellSize * weekCols + cellGap * (weekCols - 1).coerceAtLeast(0)
                    Column(
                        modifier = Modifier.width(blockWidth),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(cellGap)) {
                            for (col in 0 until weekCols) {
                                Column(verticalArrangement = Arrangement.spacedBy(cellGap)) {
                                    for (row in 0 until 7) {
                                        val dayIdx = col * 7 + row - leading
                                        val day = if (dayIdx in block.days.indices) block.days[dayIdx] else null
                                        if (day == null) {
                                            Spacer(Modifier.size(cellSize))
                                        } else {
                                            val cellLabel = heatmapDaySentence(day)
                                            val cellColor = if (day.totalSeconds <= 0) {
                                                c.surfaceAlt
                                            } else {
                                                val alpha = heatmapIntensityAlpha(day.totalSeconds, maxDaySeconds)
                                                blendOver(c.success.copy(alpha = alpha), c.surface)
                                            }
                                            val isActive = day.date == (hoveredDate ?: selectedDate)
                                            var cellCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                                            Box(
                                                modifier = Modifier
                                                    .size(cellSize)
                                                    .clip(RoundedCornerShape(2.5.dp))
                                                    .background(cellColor)
                                                    .then(
                                                        if (isActive) Modifier.border(1.5.dp, c.textPrimary, RoundedCornerShape(2.5.dp))
                                                        else Modifier,
                                                    )
                                                    .onGloballyPositioned { cellCoords = it }
                                                    .semantics { contentDescription = cellLabel }
                                                    .clickable {
                                                        selectedDate = if (selectedDate == day.date) null else day.date
                                                    }
                                                    .pointerInput(day.date, cellSizePx) {
                                                        awaitPointerEventScope {
                                                            while (true) {
                                                                val ev = awaitPointerEvent()
                                                                when (ev.type) {
                                                                    PointerEventType.Enter, PointerEventType.Move -> {
                                                                        hoveredDate = day.date
                                                                        val gc = gridCoords
                                                                        val cc = cellCoords
                                                                        if (gc != null && cc != null && gc.isAttached && cc.isAttached) {
                                                                            hoveredCellTop = gc.localPositionOf(cc, Offset(cellSizePx / 2f, 0f))
                                                                        }
                                                                    }
                                                                    PointerEventType.Exit -> {
                                                                        if (hoveredDate == day.date) {
                                                                            hoveredDate = null
                                                                            hoveredCellTop = null
                                                                        }
                                                                    }
                                                                    else -> Unit
                                                                }
                                                            }
                                                        }
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = monthShortName(block.month),
                            color = c.textMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { gridCoords = it },
                    ) {
                        if (fitAllTwelve) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                blockMeta.forEach { meta -> renderBlock(meta) }
                            }
                        } else {
                            LazyRow(
                                state = listState,
                                modifier = Modifier.fillMaxWidth().kntHorizontalScrollbar(listState),
                                horizontalArrangement = Arrangement.spacedBy(blockSpacing),
                                contentPadding = PaddingValues(
                                    start = 2.dp,
                                    end = 2.dp,
                                    bottom = if (listState.canScrollForward || listState.canScrollBackward) 12.dp else 0.dp,
                                ),
                            ) {
                                items(blockMeta, key = { "${it.first.year}-${it.first.month}" }) { meta ->
                                    renderBlock(meta)
                                }
                            }
                        }
                        val hoveredAnchor = hoveredCellTop
                        if (fitAllTwelve && hoveredDate != null && hoveredAnchor != null && activeSentence != null) {
                            val maxTipPx = with(density) { 240.dp.toPx() }
                            val measuredTipW = if (tipWidthPx > 0) tipWidthPx.toFloat() else with(density) { 160.dp.toPx() }
                            val measuredTipH = if (tipHeightPx > 0) tipHeightPx.toFloat() else with(density) { 28.dp.toPx() }
                            val gapPx = with(density) { 6.dp.toPx() }
                            val containerPx = with(density) { containerWidth.toPx() }
                            val anchor = hoveredAnchor
                            val tipX = (anchor.x - measuredTipW / 2f)
                                .coerceIn(0f, (containerPx - measuredTipW).coerceAtLeast(0f))
                                .roundToInt()
                            val placeBelow = anchor.y < measuredTipH + gapPx
                            val tipY = (if (placeBelow) anchor.y + cellSizePx + gapPx else anchor.y - measuredTipH - gapPx)
                                .roundToInt()
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rSm),
                                color = c.surfaceHover,
                                border = BorderStroke(1.dp, c.borderStrong),
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .offset { IntOffset(tipX, tipY) }
                                    .widthIn(max = 240.dp)
                                    .onSizeChanged {
                                        tipWidthPx = it.width
                                        tipHeightPx = it.height
                                    },
                            ) {
                                Text(
                                    text = activeSentence,
                                    color = c.textPrimary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    if ((!fitAllTwelve || hoveredDate == null) && selectedDate != null && activeSentence != null) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = c.surfaceAlt,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = activeSentence,
                                color = c.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.focus_heatmap_less), color = c.textMuted, fontSize = 10.sp)
                Spacer(Modifier.width(6.dp))
                listOf(0f, 0.28f, 0.48f, 0.70f, 1f).forEach { alpha ->
                    val color = if (alpha <= 0f) c.surfaceAlt else blendOver(c.success.copy(alpha = alpha), c.surface)
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 1.5.dp)
                            .size(9.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(color),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.focus_heatmap_more), color = c.textMuted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun HeatmapActiveDaysHeader(activeDays: Int, modifier: Modifier = Modifier) {
    val c = KntTheme.colors
    val label = pluralStringResource(Res.plurals.focus_heatmap_active_days_label, activeDays)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = activeDays.toString(),
            color = c.textPrimary,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = label,
            color = c.textSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapStreakStats(
    currentStreakDays: Int,
    maxStreakDays: Int,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(Res.string.focus_heatmap_current_streak, currentStreakDays),
            color = c.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            stringResource(Res.string.focus_heatmap_max_streak, maxStreakDays),
            color = c.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}
