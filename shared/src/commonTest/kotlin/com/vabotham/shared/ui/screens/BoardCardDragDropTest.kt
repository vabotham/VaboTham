package com.vabotham.shared.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.vabotham.core.Card
import com.vabotham.core.CardView
import com.vabotham.core.Lane
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardCardDragDropTest {
    private val baseIso = "2026-12-27T12:00:00Z"

    private fun lane(id: String, position: String) = Lane(
        id = id,
        boardId = "b1",
        name = id,
        position = position,
        createdAt = baseIso,
        updatedAt = baseIso,
    )

    private fun cardView(
        id: String,
        laneId: String,
        position: String,
        isTemplate: Boolean = false,
        title: String = "Task $id",
    ) = CardView(
        card = Card(
            id = id,
            boardId = "b1",
            laneId = laneId,
            title = title,
            position = position,
            isTemplate = isTemplate,
            createdAt = baseIso,
            updatedAt = baseIso,
        ),
    )

    @Test
    fun adjacentLaneMovesFollowSortedPositionOrder() {
        val lanes = listOf(
            lane("left", "a"),
            lane("middle", "b"),
            lane("right", "c"),
        )

        assertEquals("left", adjacentLaneId(lanes, "middle", -1))
        assertEquals("right", adjacentLaneId(lanes, "middle", 1))
        assertNull(adjacentLaneId(lanes, "left", -1))
        assertNull(adjacentLaneId(lanes, "right", 1))
        assertNull(adjacentLaneId(lanes, "missing", 1))
        assertNull(adjacentLaneId(lanes, "middle", 0))
    }

    @Test
    fun dropTargetIgnoresDraggedAndTemplateCardsAndUsesCardMidpoints() {
        val cards = listOf(
            cardView("a", "l2", "a"),
            cardView("dragged", "l2", "b"),
            cardView("template", "l2", "c", isTemplate = true),
            cardView("b", "l2", "d"),
            cardView("other", "l1", "a"),
        )
        val bounds = mapOf(
            "a" to Rect(0f, 0f, 100f, 100f),
            "dragged" to Rect(0f, 100f, 100f, 200f),
            "template" to Rect(0f, 200f, 100f, 300f),
            "b" to Rect(0f, 300f, 100f, 400f),
        )

        assertEquals(
            CardDropTarget("l2", beforeId = null, afterId = "a"),
            computeCardDropTargetInLane("l2", 49f, "dragged", cards, bounds, "", emptySet()),
        )
        assertEquals(
            CardDropTarget("l2", beforeId = "a", afterId = "b"),
            computeCardDropTargetInLane("l2", 200f, "dragged", cards, bounds, "", emptySet()),
        )
        assertEquals(
            CardDropTarget("l2", beforeId = "b", afterId = null),
            computeCardDropTargetInLane("l2", 450f, "dragged", cards, bounds, "", emptySet()),
        )
    }

    @Test
    fun dropTargetRespectsActiveCardFilter() {
        val cards = listOf(
            cardView("visible", "l1", "a", title = "Visible"),
            cardView("hidden", "l1", "b", title = "Hidden"),
        )
        val bounds = mapOf(
            "visible" to Rect(0f, 0f, 100f, 100f),
            "hidden" to Rect(0f, 100f, 100f, 200f),
        )

        assertEquals(
            CardDropTarget("l1", beforeId = null, afterId = "visible"),
            computeCardDropTargetInLane("l1", 49f, "dragged", cards, bounds, "visible", emptySet()),
        )
    }

    @Test
    fun edgeDragDirectionDetectsAdjacentEdges() {
        val bounds = Rect(0f, 0f, 400f, 800f)
        assertEquals(-1, edgeDragDirection(20f, bounds, 56f, hasPreviousLane = true, hasNextLane = true))
        assertEquals(1, edgeDragDirection(380f, bounds, 56f, hasPreviousLane = true, hasNextLane = true))
        assertEquals(0, edgeDragDirection(200f, bounds, 56f, hasPreviousLane = true, hasNextLane = true))
        assertEquals(0, edgeDragDirection(20f, bounds, 56f, hasPreviousLane = false, hasNextLane = true))
        assertEquals(0, edgeDragDirection(380f, bounds, 56f, hasPreviousLane = true, hasNextLane = false))
        assertEquals(0, edgeDragDirection(-10f, bounds, 56f, hasPreviousLane = true, hasNextLane = true))
        assertEquals(0, edgeDragDirection(410f, bounds, 56f, hasPreviousLane = true, hasNextLane = true))
    }

    @Test
    fun sourceCardDropTargetMatchesNeighborsAroundDraggedCard() {
        val cards = listOf(
            cardView("a", "l1", "a"),
            cardView("dragged", "l1", "b"),
            cardView("b", "l1", "c"),
            cardView("other", "l2", "d"),
        )

        assertEquals(
            CardDropTarget("l1", beforeId = "a", afterId = "b"),
            sourceCardDropTargetInLane("l1", "dragged", cards, "", emptySet()),
        )
        assertEquals(
            CardDropTarget("l1", beforeId = null, afterId = "dragged"),
            sourceCardDropTargetInLane("l1", "a", cards, "", emptySet()),
        )
        assertEquals(
            CardDropTarget("l1", beforeId = null, afterId = null),
            sourceCardDropTargetInLane("l1", "missing", cards, "", emptySet()),
        )
    }

    @Test
    fun dropTargetClampsAfterLastComposedCardWhenLaterCardsAreUncomposed() {
        val cards = listOf(
            cardView("dragged", "l1", "a"),
            cardView("c1", "l1", "b"),
            cardView("c2", "l1", "c"),
            cardView("c3", "l1", "d"),
        )
        val bounds = mapOf(
            "c1" to Rect(0f, 0f, 100f, 100f),
            "c2" to Rect(0f, 100f, 100f, 200f),
            // c3 scrolled below viewport (not yet composed)
        )

        assertEquals(
            CardDropTarget("l1", beforeId = "c2", afterId = "c3"),
            computeCardDropTargetInLane("l1", 250f, "dragged", cards, bounds, "", emptySet()),
        )
    }

    @Test
    fun pagerBoundsContainPointerOnlyInsideInclusiveRect() {
        val bounds = Rect(10f, 20f, 100f, 200f)
        assertTrue(bounds.containsPointer(Offset(10f, 20f)))
        assertTrue(bounds.containsPointer(Offset(100f, 200f)))
        assertFalse(bounds.containsPointer(Offset(9f, 20f)))
        assertFalse(bounds.containsPointer(Offset(50f, 201f)))
    }
}
