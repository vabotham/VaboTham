package com.vabotham.shared.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.vabotham.core.CardView
import com.vabotham.core.Lane
import com.vabotham.core.Validation

internal data class CardDropTarget(
    val laneId: String,
    val beforeId: String?,
    val afterId: String?,
)

internal fun computeCardDropTargetInLane(
    laneId: String,
    pointerY: Float,
    draggedId: String,
    cards: List<CardView>,
    cardBounds: Map<String, Rect>,
    queryLower: String,
    filterTagIds: Set<String>,
): CardDropTarget {
    val visible = cards
        .filter {
            it.card.laneId == laneId && it.card.id != draggedId && !it.card.isTemplate &&
                Validation.cardMatchesFilter(it, queryLower, filterTagIds)
        }
        .sortedBy { it.card.position }
    var insertIndex = visible.size
    var lastComposedIndex = -1
    var foundInsertion = false
    for (i in visible.indices) {
        val b = cardBounds[visible[i].card.id] ?: continue
        lastComposedIndex = i
        if (pointerY < b.center.y) {
            insertIndex = i
            foundInsertion = true
            break
        }
    }
    if (!foundInsertion && lastComposedIndex >= 0) {
        insertIndex = lastComposedIndex + 1
    }
    val beforeId = if (insertIndex > 0) visible[insertIndex - 1].card.id else null
    val afterId = if (insertIndex < visible.size) visible[insertIndex].card.id else null
    return CardDropTarget(laneId, beforeId, afterId)
}

internal fun Rect.containsPointer(pointer: Offset): Boolean =
    pointer.x >= left && pointer.x <= right && pointer.y >= top && pointer.y <= bottom

internal fun adjacentLaneId(lanes: List<Lane>, currentLaneId: String, direction: Int): String? {
    if (direction == 0) return null
    val sorted = lanes.sortedBy { it.position }
    val index = sorted.indexOfFirst { it.id == currentLaneId }
    if (index < 0) return null
    return sorted.getOrNull(index + direction)?.id
}

internal fun edgeDragDirection(
    pointerX: Float,
    pagerBounds: Rect,
    edgeZonePx: Float,
    hasPreviousLane: Boolean,
    hasNextLane: Boolean,
): Int {
    if (pagerBounds.width <= 0f || pointerX < pagerBounds.left || pointerX > pagerBounds.right) return 0
    return when {
        pointerX <= pagerBounds.left + edgeZonePx -> if (hasPreviousLane) -1 else 0
        pointerX >= pagerBounds.right - edgeZonePx -> if (hasNextLane) 1 else 0
        else -> 0
    }
}

internal fun sourceCardDropTargetInLane(
    laneId: String,
    draggedId: String,
    cards: List<CardView>,
    queryLower: String,
    filterTagIds: Set<String>,
): CardDropTarget {
    val visible = cards
        .filter {
            it.card.laneId == laneId && !it.card.isTemplate &&
                Validation.cardMatchesFilter(it, queryLower, filterTagIds)
        }
        .sortedBy { it.card.position }
    val index = visible.indexOfFirst { it.card.id == draggedId }
    val beforeId = if (index > 0) visible[index - 1].card.id else null
    val afterId = if (index >= 0 && index < visible.lastIndex) visible[index + 1].card.id else null
    return CardDropTarget(laneId, beforeId, afterId)
}
