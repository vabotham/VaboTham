package com.vabotham.shared.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vabotham.shared.ui.theme.KntTheme
import kotlin.math.roundToInt

/**
 * Bounded scrollable container for `DropdownMenu` contents so overflowing option lists
 * enforce `DEV-UX3` visible scrollbars without clipping popups.
 */
@Composable
fun ScrollableDropdownContent(
    maxHeight: Dp = 320.dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val menuScroll = rememberScrollState()
    Column(
        modifier = modifier
            .heightIn(max = maxHeight)
            .kntVerticalScrollbar(menuScroll)
            .verticalScroll(menuScroll)
            .padding(end = if (menuScroll.maxValue in 1 until Int.MAX_VALUE) 10.dp else 0.dp),
        content = content,
    )
}

/**
 * Shared conditional vertical scrollbar (`DEV-UX3`). Must be placed BEFORE `.verticalScroll(state)`
 * in a modifier chain (or directly on a `LazyColumn`/`LazyVerticalGrid`) so `size` reflects the
 * clipped viewport rather than the full scrolled content height.
 */
@Composable
fun Modifier.kntVerticalScrollbar(
    state: ScrollState,
    thickness: Dp = 4.dp,
    edgeInset: Dp = 2.dp,
): Modifier = interactiveScrollbar(
    stateKey = state,
    horizontal = false,
    thickness = thickness,
    edgeInset = edgeInset,
    stateProvider = { viewportHeight -> scrollStateVisual(state, viewportHeight) },
    onScrollFraction = { fraction, _ -> scrollStateToFraction(state, fraction) },
)

/** Conditional vertical scrollbar for `LazyColumn` (`DEV-UX3`). */
@Composable
fun Modifier.kntVerticalScrollbar(
    state: LazyListState,
    thickness: Dp = 4.dp,
    edgeInset: Dp = 2.dp,
): Modifier = interactiveScrollbar(
    stateKey = state,
    horizontal = false,
    thickness = thickness,
    edgeInset = edgeInset,
    stateProvider = { viewportHeight -> lazyListVisual(state, viewportHeight) },
    onScrollFraction = { fraction, visual -> scrollLazyStateToFraction(state, fraction, visual) },
)

/** Conditional vertical scrollbar for `LazyVerticalGrid` (`DEV-UX3`). */
@Composable
fun Modifier.kntVerticalScrollbar(
    state: LazyGridState,
    thickness: Dp = 4.dp,
    edgeInset: Dp = 2.dp,
): Modifier = interactiveScrollbar(
    stateKey = state,
    horizontal = false,
    thickness = thickness,
    edgeInset = edgeInset,
    stateProvider = { viewportHeight -> lazyGridVisual(state, viewportHeight) },
    onScrollFraction = { fraction, visual -> scrollLazyStateToFraction(state, fraction, visual) },
)

/**
 * Shared conditional horizontal scrollbar (`DEV-UX3`). Place BEFORE `.horizontalScroll(state)`
 * in a modifier chain so `size` reflects the clipped viewport width.
 */
@Composable
fun Modifier.kntHorizontalScrollbar(
    state: ScrollState,
    thickness: Dp = 4.dp,
    edgeInset: Dp = 2.dp,
): Modifier = interactiveScrollbar(
    stateKey = state,
    horizontal = true,
    thickness = thickness,
    edgeInset = edgeInset,
    stateProvider = { viewportWidth -> scrollStateVisual(state, viewportWidth) },
    onScrollFraction = { fraction, _ -> scrollStateToFraction(state, fraction) },
)

/** Conditional horizontal scrollbar for `LazyRow` (`DEV-UX3`). */
@Composable
fun Modifier.kntHorizontalScrollbar(
    state: LazyListState,
    thickness: Dp = 4.dp,
    edgeInset: Dp = 2.dp,
): Modifier = interactiveScrollbar(
    stateKey = state,
    horizontal = true,
    thickness = thickness,
    edgeInset = edgeInset,
    stateProvider = { viewportWidth -> lazyListVisual(state, viewportWidth) },
    onScrollFraction = { fraction, visual -> scrollLazyStateToFraction(state, fraction, visual) },
)

internal data class ScrollbarVisualState(
    val visibleRatio: Float,
    val scrollFraction: Float,
    val maxScrollPx: Float,
    val currentScrolledPx: Float,
)

internal data class ScrollbarTrackGeometry(
    val trackStart: Float,
    val trackLength: Float,
    val thumbStart: Float,
    val thumbLength: Float,
)

internal fun computeScrollbarGeometry(
    viewportLength: Float,
    visibleRatio: Float,
    scrollFraction: Float,
    barThicknessPx: Float,
    edgeInsetPx: Float,
    minThumbPx: Float,
): ScrollbarTrackGeometry? {
    if (viewportLength <= barThicknessPx) return null
    val trackStart = edgeInsetPx
    val trackLength = (viewportLength - edgeInsetPx * 2f).coerceAtLeast(1f)
    val minThumb = minThumbPx.coerceAtMost(trackLength)
    val thumbLength = (visibleRatio * trackLength).coerceIn(minThumb, trackLength)
    val thumbStart = trackStart + (trackLength - thumbLength) * scrollFraction.coerceIn(0f, 1f)
    return ScrollbarTrackGeometry(
        trackStart = trackStart,
        trackLength = trackLength,
        thumbStart = thumbStart,
        thumbLength = thumbLength,
    )
}

internal fun computeScrollbarThumbGrabOffset(
    pointerAlongAxis: Float,
    geometry: ScrollbarTrackGeometry,
): Float = if (pointerAlongAxis in geometry.thumbStart..(geometry.thumbStart + geometry.thumbLength)) {
    pointerAlongAxis - geometry.thumbStart
} else {
    geometry.thumbLength / 2f
}

internal fun computeScrollbarThumbGrabFraction(
    pointerAlongAxis: Float,
    geometry: ScrollbarTrackGeometry,
): Float {
    if (geometry.thumbLength <= 0f) return 0.5f
    val grabOffset = computeScrollbarThumbGrabOffset(pointerAlongAxis, geometry)
    return (grabOffset / geometry.thumbLength).coerceIn(0f, 1f)
}

internal fun scrollbarFractionForPointer(
    pointerAlongAxis: Float,
    grabOffsetInThumb: Float,
    geometry: ScrollbarTrackGeometry,
): Float {
    val maxTravel = geometry.trackLength - geometry.thumbLength
    if (maxTravel <= 0f) return 0f
    val desiredThumbStart = (pointerAlongAxis - grabOffsetInThumb - geometry.trackStart)
        .coerceIn(0f, maxTravel)
    return (desiredThumbStart / maxTravel).coerceIn(0f, 1f)
}

internal fun scrollbarFractionForPointerWithGrabFraction(
    pointerAlongAxis: Float,
    grabFractionInThumb: Float,
    geometry: ScrollbarTrackGeometry,
): Float = scrollbarFractionForPointer(
    pointerAlongAxis = pointerAlongAxis,
    grabOffsetInThumb = grabFractionInThumb.coerceIn(0f, 1f) * geometry.thumbLength,
    geometry = geometry,
)

internal fun isPointInScrollbarStrip(
    crossCoord: Float,
    crossViewportSize: Float,
    hitStripPx: Float,
): Boolean = crossViewportSize > 0f &&
    crossCoord >= (crossViewportSize - hitStripPx).coerceAtLeast(0f) &&
    crossCoord <= crossViewportSize

private fun scrollStateVisual(state: ScrollState, viewportLength: Float): ScrollbarVisualState? {
    val maxScroll = state.maxValue
    if (maxScroll <= 0 || maxScroll == Int.MAX_VALUE) return null
    val totalLength = viewportLength + maxScroll.toFloat()
    val scrolled = state.value.toFloat()
    return ScrollbarVisualState(
        visibleRatio = (viewportLength / totalLength).coerceIn(0f, 1f),
        scrollFraction = (scrolled / maxScroll.toFloat()).coerceIn(0f, 1f),
        maxScrollPx = maxScroll.toFloat(),
        currentScrolledPx = scrolled,
    )
}

private fun scrollStateToFraction(state: ScrollState, fraction: Float) {
    val maxScroll = state.maxValue
    if (maxScroll <= 0 || maxScroll == Int.MAX_VALUE) return
    val targetPx = (fraction.coerceIn(0f, 1f) * maxScroll).roundToInt().coerceIn(0, maxScroll)
    val delta = (targetPx - state.value).toFloat()
    if (delta != 0f) state.dispatchRawDelta(delta)
}

internal fun estimateLazyScrollbarVisual(
    itemCount: Int,
    visibleAvgSize: Float,
    mainAxisItemSpacing: Int,
    beforeContentPadding: Int,
    afterContentPadding: Int,
    firstVisibleIndex: Int,
    firstVisibleScrollOffset: Int,
    viewportLength: Float,
    canScrollForward: Boolean,
    canScrollBackward: Boolean,
): ScrollbarVisualState? {
    if (itemCount <= 0 || visibleAvgSize <= 0f || viewportLength <= 0f || (!canScrollForward && !canScrollBackward)) {
        return null
    }
    val spacing = mainAxisItemSpacing.coerceAtLeast(0).toFloat()
    val beforePad = beforeContentPadding.coerceAtLeast(0).toFloat()
    val afterPad = afterContentPadding.coerceAtLeast(0).toFloat()
    val stepSize = visibleAvgSize + spacing
    val estContentSize = beforePad + afterPad + visibleAvgSize * itemCount + spacing * (itemCount - 1).coerceAtLeast(0)
    val estTotal = estContentSize.coerceAtLeast(viewportLength)
    val clampedIndex = firstVisibleIndex.coerceAtLeast(0)
    val rawScrolledPx = if (!canScrollBackward) {
        0f
    } else {
        val leadingPad = if (clampedIndex > 0) beforePad else 0f
        (leadingPad + clampedIndex * stepSize + firstVisibleScrollOffset).coerceAtLeast(0f)
    }
    val maxScrollPx = maxOf(estTotal - viewportLength, rawScrolledPx, 1f)
    val scrolledPx = if (!canScrollForward) maxScrollPx else rawScrolledPx.coerceIn(0f, maxScrollPx)
    return ScrollbarVisualState(
        visibleRatio = (viewportLength / estTotal).coerceIn(0f, 1f),
        scrollFraction = (scrolledPx / maxScrollPx).coerceIn(0f, 1f),
        maxScrollPx = maxScrollPx,
        currentScrolledPx = scrolledPx,
    )
}

internal fun scrollLazyStateToFraction(
    state: ScrollableState,
    fraction: Float,
    visual: ScrollbarVisualState,
) {
    val clampedFraction = fraction.coerceIn(0f, 1f)
    val targetPx = (clampedFraction * visual.maxScrollPx).coerceIn(0f, visual.maxScrollPx)
    var delta = targetPx - visual.currentScrolledPx
    if (clampedFraction >= 1f && state.canScrollForward) {
        delta = delta.coerceAtLeast(1f)
    } else if (clampedFraction <= 0f && state.canScrollBackward) {
        delta = delta.coerceAtMost(-1f)
    }
    if (delta != 0f) state.dispatchRawDelta(delta)
}

private fun lazyListVisual(state: LazyListState, viewportLength: Float): ScrollbarVisualState? {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return null
    val avgItemSize = visible.sumOf { it.size }.toFloat() / visible.size
    return estimateLazyScrollbarVisual(
        itemCount = info.totalItemsCount,
        visibleAvgSize = avgItemSize,
        mainAxisItemSpacing = info.mainAxisItemSpacing,
        beforeContentPadding = info.beforeContentPadding,
        afterContentPadding = info.afterContentPadding,
        firstVisibleIndex = state.firstVisibleItemIndex,
        firstVisibleScrollOffset = state.firstVisibleItemScrollOffset,
        viewportLength = viewportLength,
        canScrollForward = state.canScrollForward,
        canScrollBackward = state.canScrollBackward,
    )
}

private fun lazyGridVisual(state: LazyGridState, viewportLength: Float): ScrollbarVisualState? {
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    val total = info.totalItemsCount
    if (total <= 0 || visible.isEmpty()) return null
    val distinctRows = visible.groupBy { it.row }
    val avgRowHeight = distinctRows.values
        .map { rowItems -> rowItems.maxOf { it.size.height } }
        .average()
        .toFloat()
    val columns = info.maxSpan.coerceAtLeast(visible.maxOf { it.column + 1 }).coerceAtLeast(1)
    val totalRows = ((total + columns - 1) / columns).coerceAtLeast(1)
    val firstRow = visible.first().row.takeIf { it >= 0 } ?: (state.firstVisibleItemIndex / columns)
    return estimateLazyScrollbarVisual(
        itemCount = totalRows,
        visibleAvgSize = avgRowHeight,
        mainAxisItemSpacing = info.mainAxisItemSpacing,
        beforeContentPadding = info.beforeContentPadding,
        afterContentPadding = info.afterContentPadding,
        firstVisibleIndex = firstRow,
        firstVisibleScrollOffset = state.firstVisibleItemScrollOffset,
        viewportLength = viewportLength,
        canScrollForward = state.canScrollForward,
        canScrollBackward = state.canScrollBackward,
    )
}

@Composable
private fun Modifier.interactiveScrollbar(
    stateKey: Any,
    horizontal: Boolean,
    thickness: Dp,
    edgeInset: Dp,
    stateProvider: (viewportLength: Float) -> ScrollbarVisualState?,
    onScrollFraction: (fraction: Float, current: ScrollbarVisualState) -> Unit,
): Modifier {
    val c = KntTheme.colors
    var isHovered by remember(stateKey) { mutableStateOf(false) }
    var isDragging by remember(stateKey) { mutableStateOf(false) }
    val currentProvider by rememberUpdatedState(stateProvider)
    val currentOnScroll by rememberUpdatedState(onScrollFraction)

    val trackColor = c.borderSubtle.copy(alpha = if (isHovered || isDragging) 0.9f else 0.7f)
    val thumbColor = c.textMuted.copy(alpha = if (isDragging) 0.92f else if (isHovered) 0.82f else 0.65f)

    return this
        .pointerInput(stateKey, horizontal, thickness, edgeInset) {
            val thicknessPx = thickness.toPx()
            val edgeInsetPx = edgeInset.toPx()
            val minThumbPx = 24.dp.toPx()
            val hitStripPx = maxOf(thicknessPx + edgeInsetPx * 2f, 10.dp.toPx())
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Exit) {
                        isHovered = false
                        continue
                    }
                    val primary = event.changes.firstOrNull() ?: continue
                    if (primary.type != PointerType.Mouse) continue
                    val viewportPx = if (horizontal) size.width.toFloat() else size.height.toFloat()
                    val crossSizePx = if (horizontal) size.height.toFloat() else size.width.toFloat()
                    val visual = currentProvider(viewportPx)
                    if (visual == null) {
                        isHovered = false
                        continue
                    }
                    val crossPos = if (horizontal) primary.position.y else primary.position.x
                    val inStrip = isPointInScrollbarStrip(crossPos, crossSizePx, hitStripPx)
                    isHovered = inStrip
                    if (primary.isConsumed || event.type != PointerEventType.Press || !event.buttons.isPrimaryPressed || !inStrip) {
                        continue
                    }
                    val geometry = computeScrollbarGeometry(
                        viewportLength = viewportPx,
                        visibleRatio = visual.visibleRatio,
                        scrollFraction = visual.scrollFraction,
                        barThicknessPx = thicknessPx,
                        edgeInsetPx = edgeInsetPx,
                        minThumbPx = minThumbPx,
                    ) ?: continue
                    val downId = primary.id
                    val downAlong = if (horizontal) primary.position.x else primary.position.y
                    val grabFraction = computeScrollbarThumbGrabFraction(downAlong, geometry)
                    val jumpedTrack = downAlong !in geometry.thumbStart..(geometry.thumbStart + geometry.thumbLength)
                    if (jumpedTrack) {
                        currentOnScroll(
                            scrollbarFractionForPointerWithGrabFraction(downAlong, grabFraction, geometry),
                            visual,
                        )
                    }
                    primary.consume()
                    isDragging = true
                    var releasedInsideStrip = false
                    try {
                        while (true) {
                            val dragEvent = awaitPointerEvent(PointerEventPass.Initial)
                            val dragChange = dragEvent.changes.firstOrNull { it.id == downId }
                                ?: dragEvent.changes.firstOrNull()
                                ?: break
                            if (!dragChange.pressed || !dragEvent.buttons.isPrimaryPressed) {
                                val releaseCrossSize = if (horizontal) size.height.toFloat() else size.width.toFloat()
                                val releaseCrossPos = if (horizontal) dragChange.position.y else dragChange.position.x
                                releasedInsideStrip = isPointInScrollbarStrip(
                                    releaseCrossPos,
                                    releaseCrossSize,
                                    hitStripPx,
                                )
                                dragChange.consume()
                                break
                            }
                            val latestViewport = if (horizontal) size.width.toFloat() else size.height.toFloat()
                            val latestVisual = currentProvider(latestViewport)
                            if (latestVisual != null) {
                                val latestGeometry = computeScrollbarGeometry(
                                    viewportLength = latestViewport,
                                    visibleRatio = latestVisual.visibleRatio,
                                    scrollFraction = latestVisual.scrollFraction,
                                    barThicknessPx = thicknessPx,
                                    edgeInsetPx = edgeInsetPx,
                                    minThumbPx = minThumbPx,
                                ) ?: geometry
                                val posAlong = if (horizontal) dragChange.position.x else dragChange.position.y
                                val targetFraction = scrollbarFractionForPointerWithGrabFraction(
                                    posAlong,
                                    grabFraction,
                                    latestGeometry,
                                )
                                currentOnScroll(targetFraction, latestVisual)
                            }
                            dragChange.consume()
                        }
                    } finally {
                        isDragging = false
                        isHovered = releasedInsideStrip
                    }
                }
            }
        }
        .drawWithContent {
            drawContent()
            val viewportPx = if (horizontal) size.width else size.height
            val crossSizePx = if (horizontal) size.height else size.width
            val barThicknessPx = thickness.toPx()
            if (viewportPx <= barThicknessPx) return@drawWithContent
            val visual = currentProvider(viewportPx) ?: return@drawWithContent
            val insetPx = edgeInset.toPx()
            val geometry = computeScrollbarGeometry(
                viewportLength = viewportPx,
                visibleRatio = visual.visibleRatio,
                scrollFraction = visual.scrollFraction,
                barThicknessPx = barThicknessPx,
                edgeInsetPx = insetPx,
                minThumbPx = 24.dp.toPx(),
            ) ?: return@drawWithContent
            val radius = CornerRadius(barThicknessPx / 2f, barThicknessPx / 2f)
            val crossPos = (crossSizePx - barThicknessPx - insetPx / 2f).coerceAtLeast(0f)
            if (horizontal) {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(geometry.trackStart, crossPos),
                    size = Size(geometry.trackLength, barThicknessPx),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = thumbColor,
                    topLeft = Offset(geometry.thumbStart, crossPos),
                    size = Size(geometry.thumbLength, barThicknessPx),
                    cornerRadius = radius,
                )
            } else {
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(crossPos, geometry.trackStart),
                    size = Size(barThicknessPx, geometry.trackLength),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = thumbColor,
                    topLeft = Offset(crossPos, geometry.thumbStart),
                    size = Size(barThicknessPx, geometry.thumbLength),
                    cornerRadius = radius,
                )
            }
        }
}
